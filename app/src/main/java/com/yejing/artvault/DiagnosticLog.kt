package com.yejing.artvault

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.CancellationException

private const val separator = "\n\n────────\n\n"
private const val limit = 12
private val timestamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
// 0.3 及以前的 Android 记录使用 11 位短 ID。其他文件名可能是私人图片标题。
internal val recordName = Regex("""(?:[0-9A-HJKMNP-TV-Z]{26}|[a-z0-9]{11})\.json""")

internal fun VaultProblem.nextStep(): String = when (this) {
    VaultProblem.RECOVERY -> "请保留原文件和恢复记录，确认存储可用后重新打开稿库核验。"
    VaultProblem.ACCESS -> "请检查稿仓的文件访问权限，再打开稿库重试。"
    VaultProblem.SPACE -> "请在稿库外腾出存储空间后重试，勿删除稿库文件。"
    VaultProblem.IO, VaultProblem.WRITE -> "请确认存储可用、文件可访问，等同步完成后重试。"
    VaultProblem.CONFLICT -> "请在体检中核对冲突副本，确认前保留两份文件。"
    VaultProblem.LINKS -> "请核对关联目标与回收站中依赖这件稿的记录。"
    VaultProblem.PRICE -> "请核对各件实付金额和画师分账后重新预览。"
    VaultProblem.VERSION -> "请在版本管理中核对版本和主图，再重新体检。"
    VaultProblem.CHANGED -> "请刷新稿库，重新核对合并预览。"
    VaultProblem.BACKUP -> "请保留现有备份，检查存储空间和文件权限后重试。"
    VaultProblem.RESCUE, VaultProblem.STALE_RESCUE -> "请保留原文件，重新体检并核对来源。"
    VaultProblem.PROTECTION -> "请勿清理图片，请保留保护记录并复制诊断信息。"
    else -> if (category == ProblemCategory.INTEGRITY) "请进行全库体检，核对异常记录。"
        else "请重试。若仍有问题，可在「我的 → 维护与清理」复制诊断日志。"
}

/** 只保留异常类型和代码位置。JSON、文件系统和媒体异常的 message 可能含整条稿件、路径或 URI。 */
internal fun diagnosticBody(
    operation: String, error: Throwable, record: String? = null,
    problem: VaultProblem = error.vaultProblem(),
): String = buildString {
    appendLine("${problem.code} · ${problem.category.label} · ${problem.title}")
    append(operation)
    if (record != null && recordName.matches(record)) append(" · $record")
    append('\n').append(error.diagnosticTrace())
}.take(4000)

internal fun diagnosticEntry(device: String, body: String): String =
    "${LocalDateTime.now().format(timestamp)} · $device\n$body"

// 日志自身不能走会回调 VaultLog 的写入路径，否则磁盘满时会递归报错。
internal fun writeDiagnostic(file: File, text: String) {
    val tmp = File(file.parentFile, "${file.name}.tmp")
    try {
        tmp.writeText(text)
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally {
        tmp.delete()
    }
}

/** 正常操作不建日志文件。异常才调度后台写入，读、写、清空按提交顺序执行。 */
internal class DiagnosticLog(private val file: File, val device: String) : VaultLogger {
    private val io = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(io)
    private val pending = mutableSetOf<String>()

    override fun e(tag: String, msg: String, err: Throwable?) {
        // 旧调用者的 msg 可能带完整路径，不能写入报告。
        if (err == null) return
        runCatching {
            when (tag) {
                "GaoCangPoster" -> failure("海报导出", err, null)
                "GaoCangRead" -> recordError("读取稿件", err, msg, err.vaultProblem(VaultProblem.ART_JSON))
                "GaoCangRecovery" -> recordError("写入恢复", err, null, VaultProblem.RECOVERY)
                "GaoCangIO" -> recordError("稿库写入", err, null, err.vaultProblem(VaultProblem.WRITE))
                else -> failure("稿库操作", err, null)
            }
        }
    }

    override fun failure(operation: String, error: Throwable, record: String?) =
        recordError(operation, error, record, error.vaultProblem())

    private fun recordError(operation: String, error: Throwable, record: String?, problem: VaultProblem) {
        if (error is CancellationException) return
        val body = diagnosticBody(operation, error, record, problem)
        synchronized(pending) {
            if (pending.size >= 24 || !pending.add(body)) return
        }
        scope.launch {
            try {
                runCatching {
                    val old = entries()
                    val next = listOf(diagnosticEntry(device, body)) +
                        old.filterNot { it.substringAfter('\n') == body }.take(limit - 1)
                    if (next != old) writeDiagnostic(file, next.joinToString(separator))
                }
            } finally {
                synchronized(pending) { pending.remove(body) }
            }
        }
    }

    private fun entries() = if (file.isFile) file.readText().split(separator) else emptyList()

    suspend fun read(): List<String> = withContext(io) { entries() }

    suspend fun clear(): Boolean = withContext(io) {
        runCatching { file.delete() || Files.notExists(file.toPath()) }.getOrDefault(false)
    }
}
