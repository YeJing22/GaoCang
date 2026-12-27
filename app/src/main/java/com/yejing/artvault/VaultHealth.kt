package com.yejing.artvault

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 不存标题、路径、金额、原始报错或上一份稿库的日志。一次反馈只绑定这一回操作。 */
internal class DiagnosticEvent(
    val operation: String,
    val problem: VaultProblem,
    val writeState: String,
    val trace: String?,
    val fileName: String? = null,
    val count: Int? = null,
    val versions: Int? = null,
    val time: LocalDateTime = LocalDateTime.now(),
)

internal fun feedbackText(
    device: String,
    event: DiagnosticEvent?,
    report: HealthReport?,
    at: LocalDateTime = LocalDateTime.now(),
): String = buildString {
    appendLine("稿仓 · 问题反馈")
    appendLine(device)
    appendLine((event?.time ?: at).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
    appendLine("操作  ${event?.operation ?: "一致性检查"}")
    if (event != null) {
        appendLine("${event.problem.code} · ${event.problem.title}")
        if (event.count != null) appendLine("选择  ${event.count} 件 · ${event.versions} 个版本")
        event.fileName?.takeIf(recordName::matches)?.let { appendLine("记录  $it") }
        appendLine("写入  ${event.writeState}")
    }
    if (report != null) {
        appendLine()
        report.fileCount?.let { appendLine("稿件文件  $it 个 JSON") }
        appendLine("本次体检  ${report.artCount} 件稿件 · ${report.blobCount} 个图像文件 · ${report.issues.size} 个问题")
        report.groups(event?.fileName).forEach { (group, issues) ->
            appendLine("${group.problem.code} · ${group.kind} · ${issues.size} 处")
            issues.mapNotNull { it.artworkFileName?.takeIf(recordName::matches) }.take(5)
                .forEach { appendLine("  $it") }
        }
    }
    (event?.trace ?: report?.trace)?.let { appendLine(); append(it) }
}.trimEnd()

internal fun copyFeedback(ctx: Context, event: DiagnosticEvent?, report: HealthReport? = null) {
    val device = (VaultLog.delegate as? DiagnosticLog)?.device ?: ctx.packageName
    val text = feedbackText(device, event, report)
    runCatching {
        checkNotNull(ctx.getSystemService(ClipboardManager::class.java))
            .setPrimaryClip(ClipData.newPlainText("稿仓诊断", text))
    }.onSuccess { toast(ctx, "已复制诊断信息，不含稿件正文和路径") }
        .onFailure { toast(ctx, "无法复制，请检查剪贴板权限") }
}

/** 离开合并页只保留顺序、主稿和来源。价格、称谓与提交计划必须通过新预览重选。 */
internal data class MergeDraft(
    val root: File, val ids: List<String>, val primaryId: String, val source: BatchSource?,
) {
    fun resolve(currentRoot: File?, byId: Map<String, Art>): List<Art>? {
        if (root != currentRoot || ids.size < 2 || primaryId !in ids || ids.distinct().size != ids.size) return null
        return ids.map { byId[it] ?: return null }
    }
}

internal class MergeInspection(val draft: MergeDraft, val event: DiagnosticEvent)

@Composable
internal fun MergeFailureDialog(event: DiagnosticEvent, inspect: () -> Unit, retry: () -> Unit, close: () -> Unit) {
    val ctx = LocalContext.current
    val problem = event.problem
    AlertDialog(
        onDismissRequest = close,
        containerColor = CardBg,
        title = { Text("合并未完成", style = T.titleSm, color = Paper) },
        text = {
            Column {
                Text("${problem.code} · ${problem.title}\n${problem.nextStep()}", style = T.bodySm, color = OnMid)
                TextButton(onClick = { copyFeedback(ctx, event) }) { Text("复制诊断信息", color = Accent) }
            }
        },
        confirmButton = {
            when (problem.category) {
                ProblemCategory.INTEGRITY -> TextButton(onClick = inspect) { Text("进行全库体检", color = Accent) }
                ProblemCategory.RECOVERY -> Unit
                else -> TextButton(onClick = retry) { Text("重新预览", color = Accent) }
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("关闭", color = Muted) } },
    )
}

/** 上次体检的摘要按库隔离。首页只用已有快照，绝不为一条提示扫描原图。 */
internal data class VaultHealth(val unreadable: Int = 0, val conflicts: Boolean = false,
    val lastIssues: Int? = null, val lastBlocked: Boolean = false, val hint: VaultProblem? = null) {
    val notice: String? get() = when {
        conflicts -> "发现同步冲突"
        unreadable > 0 -> "有 $unreadable 份稿件记录未能读取"
        hint != null -> hint.title
        lastBlocked -> "上次体检有资料未能核验"
        else -> null
    }
    val status: String get() = notice ?: when (lastIssues) {
        null -> "未体检"
        0 -> "上次体检通过"
        else -> "上次体检有 $lastIssues 项待核对"
    }
}

internal val LocalVaultHealth = compositionLocalOf { VaultHealth() }

internal fun vaultHealth(stamp: VaultStamp?, ids: Set<String>, last: Pair<Int, Boolean>?, hint: VaultProblem?,
    partial: Set<String> = emptySet()): VaultHealth {
    fun conflict(key: String) = key.contains(".sync-conflict-", ignoreCase = true)
    val conflicts = stamp != null && (stamp.artworks.keys.any(::conflict) ||
        stamp.tables.keys.any(::conflict) || stamp.artists.keys.any(::conflict))
    val unreadable = stamp?.artworks?.keys?.count { !conflict(it) && (it !in ids || it in partial) } ?: partial.size
    return VaultHealth(unreadable, conflicts, last?.first, last?.second == true, hint)
}
