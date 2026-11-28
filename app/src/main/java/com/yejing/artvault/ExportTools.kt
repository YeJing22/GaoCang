package com.yejing.artvault

import android.content.Context
import android.os.Build
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 纯本地崩溃日志记录：App 无联网权限，捕获未处理异常写入私有目录，方便用户在「我的 → 数据」查看或复制提 Issue。
 */
object CrashLog {
    private val installed = AtomicBoolean(false)
    private fun file(ctx: Context): File = File(ctx.applicationContext.filesDir, "crash_last.log")

    fun install(ctx: Context) {
        if (!installed.compareAndSet(false, true)) return
        val appCtx = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val ver = runCatching {
                    appCtx.packageManager.getPackageInfo(appCtx.packageName, 0).versionName
                }.getOrNull() ?: "unknown"
                val ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                val body = buildString {
                    appendLine("Time: $ts")
                    appendLine("App: ${appCtx.packageName} v$ver")
                    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (API ${Build.VERSION.SDK_INT})")
                    appendLine("Thread: ${thread.name}")
                    appendLine()
                    append(throwable.stackTraceToString())
                }
                file(appCtx).writeText(body, Charsets.UTF_8)
            }
            prev?.uncaughtException(thread, throwable)
        }
    }

    fun read(ctx: Context): String? = runCatching {
        file(ctx).takeIf { it.isFile }?.readText(Charsets.UTF_8)?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun clear(ctx: Context) {
        runCatching { file(ctx).delete() }
    }
}
