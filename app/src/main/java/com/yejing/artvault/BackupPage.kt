package com.yejing.artvault

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.yejing.artvault.ui.component.PrimaryButton
import com.yejing.artvault.ui.component.SectionLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal class BackupSession(ctx: Context, root: File, val key: String) {
    val backups = VaultBackups(root, ctx.noBackupFilesDir)
    val rescue = ArtworkRescue(backups, ctx.cacheDir)
    private val prefs = Prefs(ctx)
    var automatic by mutableStateOf(prefs.automaticBackup(key))
        private set
    var lastAttempt by mutableLongStateOf(0L)
    var autoMessage by mutableStateOf<String?>(null)
    var refresh by mutableIntStateOf(0)
    fun toggle() {
        automatic = !automatic
        prefs.setAutomaticBackup(key, automatic)
        lastAttempt = 0L
        autoMessage = null
    }
}

internal val LocalBackupSession = compositionLocalOf<BackupSession?> { null }

/** 首屏加载后延迟尝试。不阻塞打开稿库，切库或关闭开关会取消排队的任务。 */
@Composable
internal fun AutomaticMetadataBackup(session: BackupSession?, health: VaultHealth, activeTick: Int) {
    val pause = health.conflicts || health.unreadable > 0
    LaunchedEffect(session, session?.automatic, pause, activeTick) {
        if (session == null || !session.automatic) return@LaunchedEffect
        if (pause) {
            session.autoMessage = "资料需要核对，自动备份已暂停。可先手动备份原件。"
            session.lastAttempt = 0L
            return@LaunchedEffect
        }
        if (System.currentTimeMillis() - session.lastAttempt in 0 until 60_000L) return@LaunchedEffect
        delay(3000)
        session.lastAttempt = System.currentTimeMillis()
        try {
            session.autoMessage = null
            if (session.backups.automatic() != null) session.refresh++
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            VaultLog.failure("自动备份元数据", careFailure(e))
            session.autoMessage = "本次自动备份未完成，旧备份已保留。请核对空间、权限和体检结果。"
        }
    }
}

internal fun backupTime(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))

internal fun careFailure(e: Exception, fallback: VaultProblem = VaultProblem.BACKUP): VaultFailure {
    if (e is VaultFailure) return e
    val problem = e.vaultProblem(fallback)
    return VaultFailure(problem, problem.nextStep(), e)
}

internal fun VaultFailure.userMessage(): String = "${problem.code} · ${message ?: problem.nextStep()}"

/** 启动恢复被阻止时也能先把现状复制出来。不会删除保护记录，也不会触发恢复。 */
@Composable
internal fun EmergencyBackup(session: BackupSession?, retry: () -> Unit, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val incident = remember(session) {
        DiagnosticEvent("启动恢复", VaultProblem.RECOVERY, "未能核验，已暂停打开稿库",
            session?.backups?.root?.let(OperationJournal::blockedTrace))
    }
    var busy by remember(session) { mutableStateOf(false) }
    var result by remember(session) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("上次操作尚未恢复") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("GC-5001 · 已暂停打开稿库。请勿删除任何文件或恢复记录。确认存储可用，等同步结束后重试。")
                TextButton(onClick = { copyFeedback(ctx, incident) }) { Text("复制诊断信息") }
                Text("可先将当前 meta 原样备份到稿库的「稿仓备份」目录。它不含原图和事务日志，请另存完整稿库。")
                if (session != null) TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            result = "已备份到 ${session.backups.manual().file.absolutePath}"
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            val failure = careFailure(e)
                            VaultLog.failure("应急备份", failure)
                            result = failure.userMessage()
                        } finally { busy = false }
                    }
                }) { Text(if (busy) "正在备份…" else "先备份元数据") }
                result?.let { Text(it) }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = retry) { Text("重试恢复") } },
        dismissButton = { TextButton(enabled = !busy, onClick = close) { Text("关闭") } },
    )
}

@Composable
internal fun BackupPage(
    session: BackupSession,
    onChanged: () -> Unit,
    onCheck: () -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var catalog by remember(session) { mutableStateOf<BackupList?>(null) }
    var message by remember(session) { mutableStateOf<String?>(null) }
    var busy by remember(session) { mutableStateOf<String?>(null) }
    var selected by remember(session) { mutableStateOf<Pair<VaultBackup, Boolean>?>(null) }
    var pendingUndo by remember(session) { mutableStateOf<VaultBackup?>(null) }
    LaunchedEffect(session, session.refresh) {
        catalog = session.backups.list()
    }
    fun showCopy(copy: VaultBackup) {
        if (busy != null) return
        if (copy.kind != BackupKind.BEFORE) {
            selected = copy to false
            return
        }
        busy = "正在核对稿件…"
        scope.launch {
            try {
                selected = copy to session.rescue.canUndo(copy)
            } finally {
                busy = null
            }
        }
    }
    fun execute(label: String, operation: suspend () -> String) {
        if (busy != null) return
        selected = null
        message = null
        busy = label
        scope.launch {
            try {
                message = operation()
                session.refresh++
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                val failure = careFailure(e)
                VaultLog.failure(label, failure)
                message = failure.userMessage()
                if (e.vaultProblem() == VaultProblem.RECOVERY) onChanged()
            } finally { busy = null }
        }
    }
    ProfileSubPage(
        title = "元数据备份",
        subtitle = "保留稿件资料、档案、头像和回收记录",
        onBack = { if (busy == null) onBack() },
        bottomBar = {
            Column {
                message?.let {
                    Text(it, style = T.bodySm, color = Paper, modifier = Modifier.padding(bottom = 10.dp))
                }
                PrimaryButton(text = busy ?: "立即手动备份", enabled = busy == null, onClick = {
                    execute("正在备份元数据…") {
                        val copy = session.backups.manual()
                        "已保存到稿库的「稿仓备份」文件夹 · ${copy.fileCount} 个文件 · ${formatFileSize(copy.size)}"
                    }
                })
            }
        },
    ) {
        val latest = catalog?.copies?.firstOrNull { it.kind == BackupKind.AUTO }
        SubGroupCard {
            SettingRow("自动备份", sub = if (latest == null) "本机最多保留 7 份" else "最近一次  ${backupTime(latest.at)}",
                onClick = session::toggle, trailing = { CompactSwitch(session.automatic) })
        }
        Spacer(Modifier.height(10.dp))
        Text("使用稿库时，内容有变化且距上次备份满 24 小时才会自动保存。自动和恢复前后的备份仅在本机，卸载应用会丢失。", style = T.bodySm, color = OnMid)
        session.autoMessage?.let { Text(it, color = Amber, style = T.bodySm, modifier = Modifier.padding(top = 8.dp)) }
        SectionLabel("手动备份")
        Text("ZIP 原样保存当前 meta 文件夹，包含可能已有异常的记录。文件放在稿库的「稿仓备份」目录，若开启同步可能随库同步。含私人信息，请妥善保管。", style = T.bodySm, color = OnMid)
        Text("不含原图、缩略图和本机操作历史。换机或卸载前请另存完整稿库。", color = Amber,
            style = T.bodySm, modifier = Modifier.padding(top = 6.dp))
        TextButton(onClick = onCheck, enabled = busy == null) { Text("到稿库体检查找可恢复记录 ›", color = Accent) }
        SectionLabel("备份记录 · ${catalog?.copies?.size ?: 0} 份")
        if ((catalog?.unreadable ?: 0) > 0) Text("有 ${catalog?.unreadable} 份备份或目录无法核验，已保留原件。", color = Warn, style = T.bodySm)
        val copies = catalog?.copies
        if (copies.isNullOrEmpty()) {
            Text(if (copies == null) "正在读取…" else "还没有备份。可先保存一份当前资料。", color = Muted, style = T.bodySm)
        } else {
            SubGroupCard {
                copies.forEachIndexed { index, copy ->
                    if (index != 0) SubGroupDivider()
                    SettingRow(copy.kind.label, sub = "${backupTime(copy.at)} · ${copy.fileCount} 个文件",
                        enabled = busy == null, onClick = if (busy == null) ({ showCopy(copy) }) else null,
                        trailing = { ValuePill("${formatFileSize(copy.size)} ›") })
                }
            }
        }
    }
    if (busy != null) BackHandler { }
    selected?.let { (copy, canUndo) ->
        AlertDialog(
            onDismissRequest = { selected = null },
            containerColor = CardBg,
            title = { Text(copy.kind.label, style = T.titleSm, color = Paper) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${backupTime(copy.at)}\n${copy.fileCount} 个文件 · ${formatFileSize(copy.size)}", style = T.bodySm, color = OnMid)
                    if (copy.kind.portable) {
                        Text(copy.file.absolutePath, style = T.micro, color = Muted)
                        TextButton(onClick = {
                            clip.setText(AnnotatedString(copy.file.absolutePath)); toast(ctx, "已复制备份路径")
                        }) { Text("复制备份路径", color = Accent) }
                    } else {
                        Text("保存在本机。可将这份快照另存到稿库，卸载应用后仍能保留。", style = T.bodySm, color = OnMid)
                    }
                    if (copy.kind == BackupKind.BEFORE) {
                        Text("稿件编号  ${copy.repairedId}", style = T.micro, color = Muted)
                        if (canUndo) TextButton(onClick = { selected = null; pendingUndo = copy }) {
                            Text("撤回这次恢复", color = Warn)
                        } else Text("稿件与恢复时不同，无法直接撤回。", style = T.micro, color = Muted)
                    }
                    if (!copy.kind.portable) {
                        Text("另存的 ZIP 含私人资料，可能随稿库同步。", style = T.micro, color = Muted)
                        TextButton(onClick = {
                            execute("正在另存备份…") {
                                val exported = session.backups.export(copy)
                                "已另存到「稿仓备份」文件夹 · ${formatFileSize(exported.size)}"
                            }
                        }) { Text("另存到稿库", color = Accent) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    execute("正在校验备份…") {
                        session.backups.verify(copy)
                        "备份内容与保存时一致，共核对 ${copy.fileCount} 个文件。"
                    }
                }) { Text("校验备份", color = Accent) }
            },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("关闭", color = Muted) } },
        )
    }
    pendingUndo?.let { copy ->
        UndoRescueDialog(copy, dismiss = { pendingUndo = null }) {
            pendingUndo = null
            execute("正在撤回恢复…") {
                session.rescue.undo(copy)
                onChanged()
                "已撤回，原异常记录已还原。当前内容另存为撤回前备份。"
            }
        }
    }
}

@Composable
internal fun UndoRescueDialog(copy: VaultBackup, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss, containerColor = CardBg,
        title = { Text("撤回这次恢复？", color = Paper, style = T.titleSm) },
        text = { Text("将先备份当前资料，再把 ${copy.repairedId}.json 恢复到原来的异常状态。此稿件可能再次无法显示，合并也可能受阻。不会删除原图。", style = T.bodySm, color = OnMid) },
        confirmButton = { TextButton(onClick = confirm) { Text("确认撤回", color = Warn) } },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消", color = Muted) } },
    )
}
