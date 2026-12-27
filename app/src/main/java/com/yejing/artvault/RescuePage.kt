package com.yejing.artvault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yejing.artvault.ui.component.PrimaryButton
import com.yejing.artvault.ui.component.SectionLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
private fun RescueThumb(lib: Library, version: Ver, large: Boolean = false) {
    val bounds = if (large) Modifier.size(116.dp, 146.dp) else Modifier.size(58.dp, 74.dp)
    Box(bounds.clip(RoundedCornerShape(10.dp)).background(CHigh)) {
        if (version.hasAlpha) CheckerBoard(cell = 8.dp)
        AsyncImage(model = lib.thumb(version), contentDescription = version.label,
            contentScale = if (large) ContentScale.Fit else ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun RescueCandidateRow(candidate: RescueCandidate, lib: Library, enabled: Boolean, select: () -> Unit) {
    val art = candidate.art
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = select).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        art.primary?.let { RescueThumb(lib, it) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(art.title.ifBlank { "未命名" }, style = T.body, color = Paper, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${candidate.source.label} · ${candidate.label}", style = T.micro, color = Accent)
            Text("${art.versions.size} 个版本 · 修订 ${art.revision}", style = T.micro, color = OnMid)
            candidate.at?.let { Text(backupTime(it), style = T.micro, color = Muted) }
        }
        Text("核对 ›", style = T.bodySm, color = Accent)
    }
}

@Composable
private fun RescueDetails(plan: RescuePreview, lib: Library, tax: Taxonomy, artists: ArtistBook,
    tags: TagBook, folders: FolderBook) {
    val art = plan.restored
    val source = plan.candidate
    val hidden = LocalHidePrices.current
    val amount = when {
        art.priceTotal == null -> "未填"
        hidden -> "金额已隐藏"
        else -> "¥${art.priceTotal}"
    }
    Text(art.title.ifBlank { "未命名" }, style = T.titleSm, color = Paper)
    Text(listOfNotNull(source.source.label, source.label, source.at?.let(::backupTime)).joinToString(" · "),
        color = Accent, style = T.bodySm, modifier = Modifier.padding(top = 6.dp))
    SectionLabel("已核对原图 · ${art.versions.size} 个版本")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(art.versions, key = { it.id }) { v ->
            Column(Modifier.width(116.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                RescueThumb(lib, v, large = true)
                Text((if (v.isPrimary) "主图 · " else "") + v.label.ifBlank { "未命名" }, style = T.micro,
                    color = if (v.isPrimary) Accent else OnMid, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    SectionLabel("将恢复的资料")
    val fields = listOf(
        "画师" to if (art.selfMade) "自制" else art.allArtistIds.joinToString("、") { artists.byId(it)?.name ?: it },
        "金额" to amount,
        "收稿日期" to art.receivedAt,
        "世界观" to tax.worldName(art.worldId),
        "角色" to art.roleIds.joinToString("、") { tax.roleName(it) ?: it },
        "归档" to folders.byId(art.folderId)?.name,
        "标签" to art.tagIds.joinToString("、") { tags.byId(it)?.name ?: it },
        "关联" to "${art.links.size} 件",
        "备注" to art.note,
    )
    SubGroupCard {
        fields.forEachIndexed { index, (key, text) ->
            if (index != 0) SubGroupDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(key, style = T.bodySm, color = Muted, modifier = Modifier.width(80.dp))
                Text(text?.takeIf { it.isNotBlank() } ?: "未填", style = T.bodySm, color = Paper, modifier = Modifier.weight(1f))
            }
        }
    }
    plan.notices.forEach { Text(it, color = Amber, style = T.bodySm, modifier = Modifier.padding(top = 10.dp)) }
    Text("请核对主图和版本是否完整。恢复前会自动备份整个 meta，保留异常原件。恢复只替换这份记录，不改动原图和其他稿件。", style = T.bodySm,
        color = OnMid, modifier = Modifier.padding(top = 12.dp))
}

/** 保持体检在下层。只读查找、校验预览和最终写入分开，切库后整页和预览一同失效。 */
@Composable
internal fun RescuePage(
    session: BackupSession, issue: HealthIssue, lib: Library, tax: Taxonomy, artists: ArtistBook,
    tags: TagBook, folders: FolderBook, onChanged: () -> Unit, onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var search by remember(session, issue) { mutableStateOf<RescueSearch?>(null) }
    var plan by remember { mutableStateOf<RescuePreview?>(null) }
    var receipt by remember { mutableStateOf<VaultBackup?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var errorEvent by remember { mutableStateOf<DiagnosticEvent?>(null) }
    var manualMessage by remember { mutableStateOf<String?>(null) }
    var dirty by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val ctx = androidx.compose.ui.platform.LocalContext.current

    suspend fun runStep(label: String, block: suspend () -> Unit) {
        if (busy != null) return
        busy = label
        error = null
        errorEvent = null
        try {
            block()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            val failure = careFailure(e, VaultProblem.RESCUE)
            VaultLog.failure(label, failure, issue.artworkFileName)
            val problem = failure.problem
            error = failure.userMessage()
            errorEvent = DiagnosticEvent(label, problem, "本次操作未确认成功，请重新核对",
                e.diagnosticTrace(), issue.artworkFileName)
            if (problem == VaultProblem.RECOVERY) onChanged()
        } finally { busy = null }
    }
    LaunchedEffect(session, issue, retry) {
        runStep("查找可恢复记录") { search = session.rescue.find(issue) }
    }
    fun leave() {
        if (busy != null) return
        if (dirty) onChanged()
        onClose()
    }
    fun back() {
        if (busy != null) return
        if (plan != null) {
            plan = null
            error = null
            errorEvent = null
            retry++
        } else leave()
    }
    key(plan, receipt) {
        ProfileSubPage(
            title = when { receipt != null -> "恢复完成"; plan != null -> "核对恢复内容"; else -> "稿件救援" },
            subtitle = issue.artworkFileName.orEmpty(),
            onBack = ::back,
            bottomBar = {
                Column {
                    if (error != null) {
                        Text(error.orEmpty(), color = Warn, style = T.bodySm, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { copyFeedback(ctx, errorEvent) }) { Text("复制诊断信息", color = Accent) }
                    }
                    when {
                        busy != null -> PrimaryButton(busy.orEmpty() + "…", enabled = false, onClick = {})
                        error != null -> PrimaryButton("重新体检", onClick = { onChanged(); onClose() })
                        receipt != null -> PrimaryButton("重新体检", onClick = ::leave)
                        plan != null -> PrimaryButton("恢复这份记录", onClick = { confirm = true })
                        else -> PrimaryButton("返回体检", onClick = ::leave)
                    }
                }
            },
        ) {
            val result = search
            val preview = plan
            when {
                receipt != null -> {
                    Text("稿件已恢复并核验", style = T.titleSm, color = Mint)
                    Text("已另存恢复前的完整元数据。请重新体检，再确认版本、画师与金额。若发现选错，可在编辑前撤回。", style = T.bodySm,
                        color = OnMid, modifier = Modifier.padding(vertical = 12.dp))
                    TextButton(onClick = { confirm = true }, enabled = busy == null) { Text("撤回这次恢复", color = Warn) }
                    Text("以后也可以在「我的 → 维护与清理 → 元数据备份」中找到恢复前备份。", color = Muted, style = T.micro)
                }
                preview != null -> RescueDetails(preview, lib, tax, artists, tags, folders)
                else -> {
                    Text("按稿件编号在本机查找，只读检查不会改动文件。点击一份来源核对原图与资料，确认后才会写入。", style = T.bodySm, color = OnMid)
                    SectionLabel("可核对的记录 · ${result?.candidates?.size ?: 0} 份")
                    if (result != null && result.candidates.isNotEmpty()) {
                        SubGroupCard {
                            result.candidates.forEachIndexed { index, candidate ->
                                if (index > 0) SubGroupDivider()
                                RescueCandidateRow(candidate, lib, busy == null) {
                                    scope.launch {
                                        runStep("核验原图与关联") { plan = session.rescue.preview(issue, candidate) }
                                    }
                                }
                            }
                        }
                    } else if (busy == null) {
                        Text("暂时找不到可用的完整记录。请保留原件，核对其他设备和旧备份，或返回体检分享异常文件副本。", color = Amber, style = T.bodySm)
                    }
                    result?.notices?.forEach { Text(it, style = T.bodySm, color = Amber, modifier = Modifier.padding(top = 8.dp)) }
                    Text("查找范围包括原文件、元数据备份、本机最近 5 步历史、回收站整件快照和缓存。相同内容只显示一次。", style = T.micro, color = Muted, modifier = Modifier.padding(top = 10.dp))
                    TextButton(onClick = { retry++ }, enabled = busy == null) { Text("重新查找", color = Accent) }
                    SectionLabel("保留原始资料")
                    Text("手动备份会把当前 meta 原样存为 ZIP，放在稿库的「稿仓备份」目录。包含私人资料，可能随库同步，不含原图。", color = OnMid, style = T.bodySm)
                    TextButton(onClick = {
                        scope.launch {
                            runStep("手动备份") {
                                val copy = session.backups.manual()
                                session.refresh++
                                manualMessage = "已备份 ${copy.fileCount} 个文件 · ${formatFileSize(copy.size)}"
                            }
                        }
                    }, enabled = busy == null) { Text("手动备份元数据", color = Accent) }
                    manualMessage?.let { Text(it, style = T.micro, color = Mint) }
                }
            }
        }
    }
    if (busy != null) BackHandler { }
    val chosen = plan
    val latest = receipt
    if (confirm && latest != null) {
        UndoRescueDialog(latest, dismiss = { confirm = false }) {
            confirm = false
            scope.launch {
                runStep("撤回恢复") {
                    session.rescue.undo(latest)
                    session.refresh++
                    toast(ctx, "已还原原始文件，正在重新体检")
                    onChanged()
                    onClose()
                }
            }
        }
    } else if (confirm && chosen != null) {
        AlertDialog(
            onDismissRequest = { confirm = false }, containerColor = CardBg,
            title = { Text("确认替换这份异常记录？", style = T.titleSm, color = Paper) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${issue.artworkFileName}\n${chosen.candidate.source.label} · ${chosen.restored.versions.size} 个版本", style = T.bodySm, color = Paper)
                    chosen.notices.forEach { Text(it, style = T.bodySm, color = Amber) }
                    Text("请先暂停跨设备同步。备份和校验成功后才会替换，旧版本可能缺少近期修改。恢复前备份只存于本机，卸载后将丢失。", style = T.bodySm, color = OnMid)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    scope.launch {
                        runStep("备份并恢复") {
                            receipt = session.rescue.restore(chosen)
                            plan = null
                            dirty = true
                            session.refresh++
                        }
                    }
                }) { Text("确认恢复", color = Accent) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消", color = Muted) } },
        )
    }
}
