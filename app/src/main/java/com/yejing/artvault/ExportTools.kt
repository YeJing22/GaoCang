package com.yejing.artvault

import android.app.Application
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

class GaoCangApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val version = runCatching {
            val info = packageManager.getPackageInfo(packageName, 0)
            "v${info.versionName} (${info.longVersionCode})"
        }.getOrDefault("unknown")
        val device = "$packageName $version · ${Build.MANUFACTURER} ${Build.MODEL} · API ${Build.VERSION.SDK_INT}"
        VaultLog.delegate = DiagnosticLog(File(noBackupFilesDir, "diagnostics.log"), device)
        CrashLog.install(this, device)
        CoroutineScope(Dispatchers.IO).launch { runCatching { expireIssueCopies(cacheDir) } }
    }
}

/** 崩溃需在进程退出前落盘，独立保留最近一次，避免被后续可恢复的错误挤掉。 */
object CrashLog {
    private fun file(ctx: Context) = File(ctx.noBackupFilesDir, "crash_last.log")
    private fun legacy(ctx: Context) = File(ctx.filesDir, "crash_last.log")

    fun install(ctx: Context, device: String) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val body = diagnosticBody("应用崩溃", throwable)
                synchronized(this) { writeDiagnostic(file(ctx), diagnosticEntry(device, body)) }
            }
            prev?.uncaughtException(thread, throwable)
        }
    }

    fun read(ctx: Context): String? = runCatching {
        (file(ctx).takeIf { it.isFile } ?: legacy(ctx)).takeIf { it.isFile }?.readText()?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun clear(ctx: Context): Boolean = runCatching {
        listOf(legacy(ctx), file(ctx)).all { !it.exists() || it.delete() }
    }.getOrDefault(false)
}
