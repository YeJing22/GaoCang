package com.yejing.artvault

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Shizuku 辅助拉起「屏幕取字」无障碍服务：
 *
 * 解决国产 ROM（MIUI / HyperOS / ColorOS / OriginOS 等）在划掉 App 后自动关闭无障碍服务的问题。
 * 通过 Shizuku 的 shell 权限增量修改 `enabled_accessibility_services`（绝不覆盖用户已开启的其他无障碍服务），
 * 实现「一键开启」和「启动稿仓时自动恢复悬浮球」。
 */
object ShizukuSense {
    const val REQ_CODE = 1042

    enum class Status {
        /** 未检测到 Shizuku 服务（未安装或未启动） */
        Unavailable,
        /** Shizuku 正在运行，但尚未授予稿仓权限 */
        NeedPermission,
        /** Shizuku 已运行且已授权 */
        Ready,
    }

    fun status(): Status = runCatching {
        if (!Shizuku.pingBinder()) return Status.Unavailable
        if (Shizuku.isPreV11()) return Status.Unavailable
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            Status.Ready
        } else {
            Status.NeedPermission
        }
    }.getOrDefault(Status.Unavailable)

    fun requestPermission() {
        runCatching {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                Shizuku.requestPermission(REQ_CODE)
            }
        }
    }

    private fun componentFlat(ctx: Context): String =
        ComponentName(ctx, ScreenSenseService::class.java).flattenToString()

    /** 通过 Shizuku 增量启用本应用的无障碍服务，保留系统里其他已启用的无障碍服务 */
    suspend fun enableScreenSense(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        if (status() != Status.Ready) return@withContext false
        val target = componentFlat(ctx)
        val curRaw = runShell("settings get secure enabled_accessibility_services")?.trim().orEmpty()
        val existing = if (curRaw.isEmpty() || curRaw == "null") {
            emptyList()
        } else {
            curRaw.split(':').map { it.trim() }.filter { it.isNotEmpty() }
        }
        val next = if (target in existing) existing else existing + target
        val joined = next.joinToString(":")
        val ok1 = runShell("settings put secure enabled_accessibility_services '$joined'") != null
        val ok2 = runShell("settings put secure accessibility_enabled 1") != null
        ok1 && ok2
    }

    /** 通过 Shizuku 仅关闭本应用的无障碍服务，不影响其他无障碍服务 */
    suspend fun disableScreenSense(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        if (status() != Status.Ready) return@withContext false
        val target = componentFlat(ctx)
        val curRaw = runShell("settings get secure enabled_accessibility_services")?.trim().orEmpty()
        val existing = if (curRaw.isEmpty() || curRaw == "null") {
            emptyList()
        } else {
            curRaw.split(':').map { it.trim() }.filter { it.isNotEmpty() && it != target }
        }
        val cmd = if (existing.isEmpty()) {
            "settings delete secure enabled_accessibility_services"
        } else {
            "settings put secure enabled_accessibility_services '${existing.joinToString(":")}'"
        }
        runShell(cmd) != null
    }

    private fun runShell(cmd: String): String? = runCatching {
        val binder = Shizuku.getBinder() ?: return null
        val svc = IShizukuService.Stub.asInterface(binder) ?: return null
        val proc = svc.newProcess(arrayOf("sh", "-c", cmd), null, null) ?: return null
        try {
            val out = BufferedReader(
                InputStreamReader(android.os.ParcelFileDescriptor.AutoCloseInputStream(proc.inputStream)),
            ).use { it.readText() }
            val code = proc.waitFor()
            if (code == 0) out else null
        } finally {
            runCatching { proc.destroy() }
        }
    }.getOrNull()
}
