package com.yejing.artvault

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.SectionLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class AlbumSession {
    var exportingCsv by mutableStateOf(false)
    var verifying by mutableStateOf(false)
    var verifyReport by mutableStateOf<Mirror.VerifyReport?>(null)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AlbumExportSettingsPage(
    root: File?,
    mirrorBusy: Boolean,
    mirrorCount: Int,
    mirrorDone: Int,
    mirrorTotal: Int,
    mirrorPolicies: Map<String, MirrorFolderPolicy>,
    mirrorAutoCleanExtra: Boolean,
    onMirrorAutoCleanExtra: (Boolean) -> Unit,
    onOpenMirrorRules: () -> Unit,
    onOpenMirrorPreview: () -> Unit,
    onRefreshMirrorCount: () -> Unit,
    nameFields: List<String>,
    lib: Library?,
    arts: List<Art>,
    tax: Taxonomy?,
    folders: FolderBook?,
    names: VaultNames?,
    scope: kotlinx.coroutines.CoroutineScope,
    session: AlbumSession,
    editNames: () -> Unit,
    back: () -> Unit,
) {
    val ctx = LocalContext.current
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    var diskTick by remember { mutableIntStateOf(0) }
    var confirmCleanExtra by remember(root) { mutableStateOf<Mirror.RemovalPlan?>(null) }
    var cleaningExtra by remember { mutableStateOf(false) }
    var confirmTemp by remember { mutableStateOf<TempExport.Stats?>(null) }
    var clearingTemp by remember { mutableStateOf(false) }
    val tempStats by produceState(TempExport.Stats(), diskTick) {
        value = TempExport.stats(ctx)
    }

    // 打开页面只读相册，显式点「刷新磁盘状态」才对账。

    val plannedTotal = remember(arts, mirrorPolicies) {
        arts.sumOf { a ->
            when (Mirror.effectivePolicy(Mirror.folderKeyOf(a), a.kind == ArtKind.NonArt, mirrorPolicies)) {
                MirrorFolderPolicy.ALL_VERSIONS -> a.versions.size
                MirrorFolderPolicy.PRIMARY_ONLY -> if (a.primary != null) 1 else 0
                MirrorFolderPolicy.EXCLUDE -> 0
            }
        }
    }
    val exportedByKind by produceState(0 to 0, root, arts, mirrorCount, mirrorBusy, diskTick) {
        value = if (root == null) 0 to 0 else withContext(Dispatchers.IO) {
            Mirror.exportedCountsByKind(root, arts)
        }
    }
    val artExported = exportedByKind.first
    val nonArtExported = exportedByKind.second
    val totalExported = artExported + nonArtExported
    val unexported = (plannedTotal - totalExported).coerceAtLeast(0)
    val progressFrac = if (plannedTotal > 0) (totalExported.toFloat() / plannedTotal).coerceIn(0f, 1f) else 0f
    val folderBreakdown by produceState(emptyList<Pair<String, Int>>(), root, mirrorCount, mirrorBusy, diskTick) {
        value = if (root == null) emptyList() else withContext(Dispatchers.IO) { Mirror.folderCounts(root) }
    }
    val activeFields = remember(nameFields) { Mirror.fieldsOf(nameFields) }
    val previewName = remember(activeFields) {
        activeFields.joinToString("_") { it.sample }.let { if (it.isBlank()) "（空）" else "$it.png" }
    }
    val ruleSummary = remember(folders?.all, mirrorPolicies) {
        val fBook = folders
        if (fBook == null) "管理规则"
        else {
            val keys = fBook.artworkFolders.map { it.id to false } +
                (Mirror.KEY_UNSORTED_ART to false) +
                fBook.nonArtFolders.map { it.id to true }
            var allN = 0
            var priN = 0
            var excN = 0
            keys.forEach { (k, nonArt) ->
                when (Mirror.effectivePolicy(k, nonArt, mirrorPolicies)) {
                    MirrorFolderPolicy.ALL_VERSIONS -> allN++
                    MirrorFolderPolicy.PRIMARY_ONLY -> priN++
                    MirrorFolderPolicy.EXCLUDE -> excN++
                }
            }
            buildList {
                if (allN > 0) add("全版 $allN")
                if (priN > 0) add("仅主图 $priN")
                if (excN > 0) add("不导 $excN")
            }.joinToString(" · ").ifEmpty { "默认" }
        }
    }

    ProfileSubPage(
        title = "相册与导出",
        subtitle = "按文件夹三态管理导出范围，先预览变更再同步",
        onBack = back,
    ) {
        // 同步概览卡
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(CardBg)
                .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("同步到相册", style = T.body, color = Paper, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                if (root != null) {
                    Text(
                        "刷新磁盘状态",
                        style = T.micro,
                        color = Accent,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(AccentC)
                            .clickable {
                                scope.launch {
                                    val dropped = withContext(Dispatchers.IO) { Mirror.reconcileManifest(root) }
                                    diskTick++
                                    onRefreshMirrorCount()
                                    toast(
                                        ctx,
                                        if (dropped > 0) "已同步磁盘状态，剔除 $dropped 条已手动删除记录"
                                        else "磁盘状态已是最新",
                                    )
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("计划内已导出 / 计划总数", style = T.micro, color = Muted)
                Spacer(Modifier.weight(1f))
                Text("$totalExported / $plannedTotal", style = T.num, color = Paper)
            }
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(CHigh),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progressFrac)
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(Mint),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProfileMetricCell("已导稿件", "$artExported", Mint, Modifier.weight(1f))
                ProfileMetricCell("待补导", "$unexported", if (unexported > 0) Amber else Paper, Modifier.weight(1f))
                ProfileMetricCell("已导非稿件", "$nonArtExported", OnMid, Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            val btnLabel = when {
                mirrorBusy && mirrorTotal > 0 -> "正在同步 ($mirrorDone / $mirrorTotal)…"
                mirrorBusy -> "正在准备同步…"
                else -> "预览变更并同步到相册"
            }
            com.yejing.artvault.ui.component.PrimaryButton(
                text = btnLabel,
                loading = mirrorBusy,
                enabled = !mirrorBusy && root != null,
                onClick = onOpenMirrorPreview,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "先进入全屏变更预览确认新增、覆盖与清理清单，再开始写入；原图与缩略图不动，只写「相册/」目录。",
                style = T.micro,
                color = Muted,
            )
        }

        SectionLabel("导出策略与清理")
        SubGroupCard {
            SettingRow(
                "导出范围与文件夹规则",
                sub = "按文件夹独立设置「全部版本 / 仅主图 / 不导出」",
                trailing = { ValuePill("$ruleSummary ›") },
                enabled = folders != null,
                onClick = if (folders != null) onOpenMirrorRules else null,
            )
            SubGroupDivider()
            SettingRow(
                "同步时自动清理多余文件",
                sub = mirrorCleanupHint(mirrorAutoCleanExtra),
                trailing = { CompactSwitch(checked = mirrorAutoCleanExtra) },
                onClick = { onMirrorAutoCleanExtra(!mirrorAutoCleanExtra) },
            )
            SubGroupDivider()
            SettingRow(
                "清空临时导出副本",
                sub = "只清理本机登记在「Pictures/${TempExport.DIR_NAME}」下的置顶发图副本（物理直删，不进最近删除）",
                trailing = {
                    ValuePill(
                        when {
                            clearingTemp -> "清理中…"
                            tempStats.count > 0 -> "${tempStats.count} 张 · ${TempExport.formatBytes(tempStats.totalBytes)}"
                            else -> "暂无副本"
                        }
                    )
                },
                enabled = !clearingTemp && tempStats.count > 0,
                onClick = if (!clearingTemp && tempStats.count > 0) ({ confirmTemp = tempStats }) else null,
            )
        }
        confirmTemp?.let { confirmed ->
            TempClearDialog(confirmed, dismiss = { confirmTemp = null }) {
                clearingTemp = true
                scope.launch {
                    try {
                        val removed = TempExport.clearConfirmed(ctx, confirmed)
                        toast(ctx, "已清理 $removed 张，保留 ${confirmed.count - removed} 张")
                    } finally {
                        clearingTemp = false
                        diskTick++
                    }
                }
            }
        }

        SectionLabel("镜像清单 · meta/mirror.json")
        SubGroupCard {
            ProfileKvRow("记录条数", "$mirrorCount 条（artId:verId → 相对路径）")
            SubGroupDivider()
            ProfileKvRow("相册根目录", "相册/")
            SubGroupDivider()
            ProfileKvRow("覆盖文件夹", "${folderBreakdown.size} 个")
        }
        if (folderBreakdown.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CardBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                folderBreakdown.forEach { (dirName, cnt) ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(dirName, style = T.bodySm, color = Paper, modifier = Modifier.weight(1f))
                        Text("$cnt 个文件", style = T.num, color = OnMid)
                    }
                }
            }
        }

        SectionLabel("文件名字段 · 至少留 1 个")
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(CardBg)
                .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                .padding(16.dp),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                activeFields.forEach { f ->
                    ChipPill(f.label, selected = true, onClick = { editNames() })
                }
                ChipPill("调整字段 / 顺序", onClick = { editNames() })
            }
            Spacer(Modifier.height(12.dp))
            Text("预览", style = T.micro, color = Muted)
            Spacer(Modifier.height(4.dp))
            Text(previewName, style = T.num, color = Paper)
            Spacer(Modifier.height(6.dp))
            Text("可自定义字段与顺序；改完要重新同步一次。", style = T.micro, color = Muted)
        }

        SectionLabel("核对与导出")
        SubGroupCard {
            if (root != null && lib != null && tax != null && folders != null) {
                val vr = session.verifyReport
                SettingRow(
                    "校验相册",
                    sub = "按内容哈希核对已导出文件并扫描多余旧文件，只读不改动",
                    trailing = {
                        ValuePill(
                            text = when {
                                session.verifying -> "校验中…"
                                vr != null && vr.clean -> "全部一致 (${vr.ok}) ›"
                                vr != null -> "异常 ${vr.mismatch.size + vr.missing.size + vr.extra.size} 处 ›"
                                else -> "开始校验 ›"
                            },
                            warn = vr != null && !vr.clean,
                        )
                    },
                    enabled = !session.verifying && !mirrorBusy,
                    onClick = if (!session.verifying && !mirrorBusy) {
                        {
                            session.verifying = true
                            scope.launch {
                                val result = runCatching {
                                    withContext(Dispatchers.IO) {
                                        val fresh = albumSources(root)
                                        Mirror.verify(root, lib, fresh.arts, fresh.tax, fresh.folders,
                                            fields = Mirror.fieldsOf(nameFields), policies = mirrorPolicies)
                                    }
                                }
                                session.verifying = false
                                val r = result.getOrElse {
                                    VaultLog.failure("相册校验", it)
                                    session.verifyReport = null
                                    toast(ctx, it.message ?: "无法核验，请先体检")
                                    return@launch
                                }
                                session.verifyReport = r
                                diskTick++
                                onRefreshMirrorCount()
                                toast(
                                    ctx,
                                    if (r.clean) "校验通过：${r.ok} 个文件全部一致"
                                    else "一致 ${r.ok} · 不一致 ${r.mismatch.size} · 缺失 ${r.missing.size} · 多余 ${r.extra.size}",
                                )
                            }
                        }
                    } else null,
                )
                SubGroupDivider()
            }
            SettingRow(
                "导出账单 CSV",
                sub = "到库根目录 · UTF-8 BOM，Excel 可直接打开",
                trailing = { ValuePill(if (session.exportingCsv) "导出中…" else "导出 ›") },
                enabled = root != null && tax != null && folders != null && names != null && !session.exportingCsv,
                onClick = if (root != null && tax != null && folders != null && names != null && !session.exportingCsv) {
                    {
                        session.exportingCsv = true
                        scope.launch {
                            val res = runCatching {
                                withContext(Dispatchers.IO) {
                                    CsvExport.exportLedger(root, arts, tax, names, folders)
                                }
                            }
                            session.exportingCsv = false
                            res.onSuccess { f -> toast(ctx, "已导出：${f.name}") }
                                .onFailure { e ->
                                    VaultLog.failure("账单导出", e)
                                    toast(ctx, "导出失败：${e.message ?: "未知错误"}")
                                }
                        }
                    }
                } else null,
            )
        }

        // 详细校验报告卡（点击「校验相册」后原地展开完整明细）
        session.verifyReport?.let { vr ->
            SectionLabel("相册校验报告 · 共核对 ${vr.total} 个文件")
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CardBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (vr.clean) "全部一致" else "发现 ${vr.mismatch.size + vr.missing.size + vr.extra.size} 处差异",
                        style = T.body,
                        color = if (vr.clean) Mint else Paper,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.weight(1f))
                    ProfileMiniBadge(
                        text = if (vr.clean) "通过" else "需关注",
                        fg = if (vr.clean) Mint else Warn,
                        bg = if (vr.clean) MintC else WarnC,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ProfileMiniBadge("一致 ${vr.ok}", Mint, MintC)
                    if (vr.mismatch.isNotEmpty()) ProfileMiniBadge("内容不一致 ${vr.mismatch.size}", Warn, WarnC)
                    if (vr.missing.isNotEmpty()) ProfileMiniBadge("缺失 ${vr.missing.size}", Amber, AmberC)
                    if (vr.extra.isNotEmpty()) ProfileMiniBadge("多余文件 ${vr.extra.size}", OnMid, CHigh)
                    if (vr.unchecked > 0) ProfileMiniBadge("仅比大小 ${vr.unchecked}", OnMid, CHigh)
                }
                if (vr.clean) {
                    Text(
                        "所有计划导出的文件均存在且 SHA-256 哈希与库内原图完全一致，相册目录内无多余残留文件。",
                        style = T.micro,
                        color = Muted,
                    )
                } else {
                    if (vr.mismatch.isNotEmpty()) {
                        VerifyIssueListBlock("内容不一致（长度或哈希不符）", vr.mismatch, Warn)
                    }
                    if (vr.missing.isNotEmpty()) {
                        VerifyIssueListBlock("缺失文件（尚未导出或已被外部删除）", vr.missing, Amber)
                    }
                    if (vr.extra.isNotEmpty()) {
                        VerifyIssueListBlock("相册多余文件（不在当前导出计划内）", vr.extra, OnMid)
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ChipPill("复制完整报告") {
                        clip.setText(androidx.compose.ui.text.AnnotatedString(vr.text()))
                        toast(ctx, "已复制相册校验报告")
                    }
                    if (!vr.clean && !mirrorBusy && root != null && (vr.mismatch.isNotEmpty() || vr.missing.isNotEmpty())) {
                        ChipPill("预览并同步修复", selected = true, onClick = onOpenMirrorPreview)
                    }
                    if (vr.extra.isNotEmpty() && vr.cleanup != null && !mirrorBusy && root != null) {
                        ChipPill("清理这 ${vr.extra.size} 个多余文件") {
                            confirmCleanExtra = vr.cleanup
                        }
                    }
                }
            }
        }

        confirmCleanExtra?.let { extraPaths ->
            AlertDialog(
                onDismissRequest = { if (!cleaningExtra) confirmCleanExtra = null },
                containerColor = CardBg,
                shape = RoundedCornerShape(24.dp),
                title = { Text("清理 ${extraPaths.size} 个多余文件？", style = T.titleSm, color = Paper) },
                text = {
                    AlbumRemovalDetails(extraPaths)
                },
                confirmButton = {
                    TextButton(
                        enabled = !cleaningExtra,
                        onClick = {
                            val r = root ?: return@TextButton
                            cleaningExtra = true
                            scope.launch {
                                val result = runCatching { Mirror.deleteExtraFiles(ctx, r, extraPaths) }
                                cleaningExtra = false
                                confirmCleanExtra = null
                                session.verifyReport = null
                                diskTick++
                                onRefreshMirrorCount()
                                result.onSuccess { toast(ctx, "已清理 $it 个多余文件") }
                                    .onFailure { toast(ctx, it.message ?: "请重新核对相册") }
                            }
                        },
                    ) {
                        Text(if (cleaningExtra) "清理中…" else "彻底清理", style = T.label, color = Warn, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(enabled = !cleaningExtra, onClick = { confirmCleanExtra = null }) {
                        Text("取消", style = T.label, color = Muted)
                    }
                },
            )
        }
        Spacer(Modifier.height(Space.m))
        Text(
            "「同步到相册」会把库内所有图片写到「相册/<文件夹>/」，图按收稿日期设时间；未分文件夹的会进「未分类」。" +
                "blobs / thumbs 已用 .nomedia 藏起来，不会混进图库。",
            style = T.micro,
            color = Muted,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}
