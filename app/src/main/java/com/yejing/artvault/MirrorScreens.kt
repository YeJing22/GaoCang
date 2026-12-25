package com.yejing.artvault

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.PrimaryButton
import com.yejing.artvault.ui.component.RoundIconButton
import com.yejing.artvault.ui.component.SectionLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

private data class FolderRuleRow(
    val key: String,
    val name: String,
    val isNonArt: Boolean,
    val artCount: Int,
    val allVerCount: Int,
)

/**
 * 导出范围与文件夹三态规则管理页（全屏）：
 * 为每个稿件文件夹（含未分类）与非稿件分类独立设置「全部版本 / 仅主图 / 不导出」，
 * 并支持对设为「不导出」但相册仍有旧文件的目录一键移出相册（直接 File.delete，不进最近删除）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MirrorRulesScreen(
    root: File?,
    arts: List<Art>,
    folders: FolderBook,
    policies: Map<String, MirrorFolderPolicy>,
    onPoliciesChange: (Map<String, MirrorFolderPolicy>) -> Unit,
    onDiskChanged: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var diskTick by remember { mutableIntStateOf(0) }
    var clearingFolder by remember(root) { mutableStateOf<Pair<String, Mirror.RemovalPlan>?>(null) }
    var busyClear by remember { mutableStateOf(false) }

    val artRows = remember(arts, folders.all) {
        val grouped = arts.filter { it.counted }.groupBy { Mirror.folderKeyOf(it) }
        val list = ArrayList<FolderRuleRow>()
        folders.artworkFolders.forEach { f ->
            val a = grouped[f.id].orEmpty()
            list += FolderRuleRow(f.id, f.name, false, a.size, a.sumOf { it.versions.size })
        }
        val unsorted = grouped[Mirror.KEY_UNSORTED_ART].orEmpty()
        list += FolderRuleRow(
            Mirror.KEY_UNSORTED_ART,
            "未分类",
            false,
            unsorted.size,
            unsorted.sumOf { it.versions.size },
        )
        list
    }

    val nonArtRows = remember(arts, folders.all) {
        val grouped = arts.filter { !it.counted }.groupBy { Mirror.folderKeyOf(it) }
        val list = ArrayList<FolderRuleRow>()
        folders.nonArtFolders.forEach { f ->
            val a = grouped[f.id].orEmpty()
            list += FolderRuleRow(f.id, f.name, true, a.size, a.sumOf { it.versions.size })
        }
        val unsorted = grouped[Mirror.KEY_UNSORTED_NON_ART].orEmpty()
        if (unsorted.isNotEmpty()) {
            list += FolderRuleRow(
                Mirror.KEY_UNSORTED_NON_ART,
                "非稿件",
                true,
                unsorted.size,
                unsorted.sumOf { it.versions.size },
            )
        }
        list
    }

    val diskCounts by produceState<Map<String, Int>>(emptyMap(), root, arts, folders, diskTick) {
        value = if (root == null) emptyMap() else withContext(Dispatchers.IO) {
            Mirror.folderDiskCounts(root, arts, folders)
        }
    }

    fun reviewRemoval(row: FolderRuleRow) {
        val r = root ?: return
        if (busyClear) return
        busyClear = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { Mirror.previewFolderRemoval(r, row.key, row.name) } }
                .onSuccess { if (it.isEmpty()) toast(ctx, "没有已核验的导出文件") else clearingFolder = row.name to it }
                .onFailure { toast(ctx, it.message ?: "无法核对这个目录") }
            busyClear = false
        }
    }

    fun setPolicy(key: String, policy: MirrorFolderPolicy) {
        onPoliciesChange(policies + (key to policy))
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(GI.Back, onClick = onClose, background = Color.Transparent)
            Spacer(Modifier.width(Space.xxs))
            Column(Modifier.weight(1f)) {
                Text("导出范围与文件夹规则", style = T.titleSm, color = Paper)
                Text(
                    "按文件夹设「全部版本 / 仅主图 / 不导出」· 新建稿件夹默认全导",
                    style = T.micro,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HairLine(color = OutlineSoft)

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = 28.dp + navBottom),
        ) {
            // 快捷预设
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ChipPill("稿件全部导全版") {
                    val next = LinkedHashMap(policies)
                    artRows.forEach { next[it.key] = MirrorFolderPolicy.ALL_VERSIONS }
                    onPoliciesChange(next)
                }
                ChipPill("稿件全部仅主图") {
                    val next = LinkedHashMap(policies)
                    artRows.forEach { next[it.key] = MirrorFolderPolicy.PRIMARY_ONLY }
                    onPoliciesChange(next)
                }
                if (nonArtRows.isNotEmpty()) {
                    ChipPill("非稿件全部不导") {
                        val next = LinkedHashMap(policies)
                        nonArtRows.forEach { next[it.key] = MirrorFolderPolicy.EXCLUDE }
                        onPoliciesChange(next)
                    }
                }
            }

            SectionLabel("稿件文件夹（含未分类）")
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                artRows.forEach { row ->
                    val pol = Mirror.effectivePolicy(row.key, false, policies)
                    val diskN = diskCounts[row.key] ?: 0
                    FolderPolicyCard(
                        row = row,
                        policy = pol,
                        diskCount = diskN,
                        onSelect = { setPolicy(row.key, it) },
                        onClearDisk = if (root != null && pol == MirrorFolderPolicy.EXCLUDE && diskN > 0) {
                            { reviewRemoval(row) }
                        } else null,
                    )
                }
            }

            if (nonArtRows.isNotEmpty()) {
                SectionLabel("非稿件分类（默认不导出）")
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    nonArtRows.forEach { row ->
                        val pol = Mirror.effectivePolicy(row.key, true, policies)
                        val diskN = diskCounts[row.key] ?: 0
                        FolderPolicyCard(
                            row = row,
                            policy = pol,
                            diskCount = diskN,
                            onSelect = { setPolicy(row.key, it) },
                            onClearDisk = if (root != null && pol == MirrorFolderPolicy.EXCLUDE && diskN > 0) {
                                { reviewRemoval(row) }
                            } else null,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                "说明：手动单张或多选「导出到相册」不受上述规则限制，始终导出你显式选中的全部版本。",
                style = T.micro,
                color = Muted,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }

    clearingFolder?.let { (dirName, plan) ->
        AlertDialog(
            onDismissRequest = { if (!busyClear) clearingFolder = null },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("将「$dirName」移出相册？", style = T.titleSm, color = Paper) },
            text = {
                AlbumRemovalDetails(plan)
            },
            confirmButton = {
                TextButton(
                    enabled = !busyClear,
                    onClick = {
                        val r = root ?: return@TextButton
                        busyClear = true
                        scope.launch {
                            val result = runCatching { Mirror.deleteExtraFiles(ctx, r, plan) }
                            busyClear = false
                            clearingFolder = null
                            diskTick++
                            onDiskChanged()
                            result.onSuccess { toast(ctx, "已清理「$dirName」的 $it 个相册文件") }
                                .onFailure { toast(ctx, it.message ?: "请重新核对文件") }
                        }
                    },
                ) {
                    Text(if (busyClear) "清理中…" else "彻底移出", style = T.label, color = Warn, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(enabled = !busyClear, onClick = { clearingFolder = null }) {
                    Text("取消", style = T.label, color = Muted)
                }
            },
        )
    }
}

@Composable
private fun FolderPolicyCard(
    row: FolderRuleRow,
    policy: MirrorFolderPolicy,
    diskCount: Int,
    onSelect: (MirrorFolderPolicy) -> Unit,
    onClearDisk: (() -> Unit)?,
) {
    val planned = when (policy) {
        MirrorFolderPolicy.ALL_VERSIONS -> row.allVerCount
        MirrorFolderPolicy.PRIMARY_ONLY -> row.artCount
        MirrorFolderPolicy.EXCLUDE -> 0
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(row.name, style = T.body, color = Paper, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(
                    "${row.artCount} 件 · ${row.allVerCount} 版  |  相册已有 $diskCount · 计划 $planned",
                    style = T.micro,
                    color = Muted,
                )
            }
            if (onClearDisk != null) {
                Text(
                    "移出相册 ($diskCount)",
                    style = T.micro,
                    color = Warn,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(WarnC)
                        .clickable(onClick = onClearDisk)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(CHigh)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MirrorFolderPolicy.entries.forEach { p ->
                val active = p == policy
                val activeBg = when {
                    !active -> Color.Transparent
                    p == MirrorFolderPolicy.EXCLUDE -> WarnC
                    p == MirrorFolderPolicy.PRIMARY_ONLY -> AccentC
                    else -> MintC
                }
                val activeFg = when {
                    !active -> Muted
                    p == MirrorFolderPolicy.EXCLUDE -> Warn
                    p == MirrorFolderPolicy.PRIMARY_ONLY -> Accent
                    else -> Mint
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(activeBg)
                        .clickable { onSelect(p) }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        p.label,
                        style = T.micro,
                        color = activeFg,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}

/**
 * 同步前变更预览（Dry-Run）全屏页：
 * - 默认快速预演（存在 + 字节大小），顶栏提供「深度哈希复核」按需校验内容 SHA-256；
 * - 顶部 4 项核心汇总 + 按文件夹变更汇总 + 可折叠明细分组（含禁用文件夹标红警示）；
 * - 底部固定「确认开始同步」主按钮。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MirrorPreviewScreen(
    root: File,
    lib: Library,
    fields: List<Mirror.NameField>,
    policies: Map<String, MirrorFolderPolicy>,
    autoCleanExtra: Boolean,
    onAutoCleanExtraChange: (Boolean) -> Unit,
    onOpenRules: () -> Unit,
    onConfirmSync: (Mirror.DryRunReport) -> Unit,
    onClose: () -> Unit,
) {
    val stopFlag = remember { AtomicBoolean(false) }
    BackHandler {
        stopFlag.set(true)
        onClose()
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { stopFlag.set(true) }
    }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var deepHash by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(true) }
    var hashDone by remember { mutableIntStateOf(0) }
    var hashTotal by remember { mutableIntStateOf(0) }
    var report by remember { mutableStateOf<Mirror.DryRunReport?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(root, fields, policies, autoCleanExtra, deepHash) {
        stopFlag.set(false)
        running = true
        report = null
        errorText = null
        hashDone = 0
        hashTotal = 0
        val res = runCatching {
            withContext(Dispatchers.IO) {
                Mirror.dryRun(
                    root = root,
                    lib = lib,
                    fields = fields,
                    policies = policies,
                    autoCleanExtra = autoCleanExtra,
                    deepHash = deepHash,
                    onProgress = { d, t ->
                        hashDone = d
                        hashTotal = t
                    },
                    shouldStop = { stopFlag.get() },
                )
            }
        }
        val err = res.exceptionOrNull()
        if (err is kotlinx.coroutines.CancellationException) throw err
        report = res.getOrNull()
        errorText = err?.let { it.message ?: it::class.simpleName }
        running = false
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIconButton(
                    GI.Back,
                    onClick = {
                        stopFlag.set(true)
                        onClose()
                    },
                    background = Color.Transparent,
                )
                Spacer(Modifier.width(Space.xxs))
                Column(Modifier.weight(1f)) {
                    Text("同步前变更预览", style = T.titleSm, color = Paper)
                    Text(
                        if (deepHash) "深度 SHA-256 哈希复核模式" else "快速预演（文件存在与字节大小）",
                        style = T.micro,
                        color = Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!running && !deepHash) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "深度哈希复核",
                        style = T.micro,
                        color = Accent,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(AccentC)
                            .clickable { deepHash = true }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                    )
                }
            }
            HairLine(color = OutlineSoft)

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 14.dp, bottom = 124.dp + navBottom),
            ) {
                // 清理策略实时切换条
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(CardBg)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !running) { onAutoCleanExtraChange(!autoCleanExtra) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("同步时自动清理多余文件", style = T.bodySm, color = Paper, fontWeight = FontWeight.Medium)
                            Text(
                                mirrorCleanupHint(autoCleanExtra),
                                style = T.micro,
                                color = Muted,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        CompactSwitch(checked = autoCleanExtra)
                    }
                    HairLine(color = OutlineSoft)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenRules)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("调整文件夹导出规则", style = T.micro, color = Accent, modifier = Modifier.weight(1f))
                        Text("前往 ›", style = T.micro, color = Accent, fontWeight = FontWeight.Medium)
                    }
                }

                Spacer(Modifier.height(12.dp))

                val r = report
                when {
                    running -> {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(CardBg)
                                .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(28.dp), color = Accent, strokeWidth = 2.5.dp)
                            Text(
                                when {
                                    deepHash && hashTotal > 0 -> "正在逐张计算 SHA-256… $hashDone / $hashTotal"
                                    deepHash -> "正在准备深度哈希复核…"
                                    else -> "正在扫描磁盘与计算变更…"
                                },
                                style = T.bodySm,
                                color = Paper,
                            )
                            if (deepHash && hashTotal > 0) {
                                val frac = (hashDone.toFloat() / hashTotal).coerceIn(0f, 1f)
                                Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(CHigh)) {
                                    Box(Modifier.fillMaxWidth(frac).height(6.dp).clip(CircleShape).background(Accent))
                                }
                            }
                        }
                    }

                    errorText != null || r == null -> {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(WarnC)
                                .padding(14.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("同步已暂停", style = T.body, color = Warn, fontWeight = FontWeight.SemiBold)
                                Text(errorText ?: "无法核验当前稿库，请重新体检", style = T.bodySm, color = OnMid)
                            }
                        }
                    }

                    else -> {
                        // 顶部 4 项统计汇总
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PreviewStatCard("新导出", "${r.toAdd.size}", Mint, Modifier.weight(1f))
                            PreviewStatCard("覆盖更新", "${r.toOverwrite.size}", Accent, Modifier.weight(1f))
                            PreviewStatCard("跳过最新", "${r.skippedCount}", OnMid, Modifier.weight(1f))
                            PreviewStatCard("将清理", "${r.totalRemove}", if (r.totalRemove > 0) Warn else Muted, Modifier.weight(1f))
                        }

                        if (!r.hasChanges) {
                            Spacer(Modifier.height(12.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MintC)
                                    .border(1.dp, Mint.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                                    .padding(14.dp),
                            ) {
                                Text(
                                    "当前相册已与计划完全一致（共 ${r.expectedTotal} 个文件），无需写入或清理。",
                                    style = T.bodySm,
                                    color = Mint,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }

                        // 按文件夹变更汇总
                        if (r.folderSummaries.isNotEmpty()) {
                            SectionLabel("按文件夹变更汇总")
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(CardBg)
                                    .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                r.folderSummaries.forEachIndexed { idx, fs ->
                                    if (idx > 0) HairLine(color = OutlineSoft)
                                    Row(
                                        Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(fs.dirName, style = T.bodySm, color = Paper, fontWeight = FontWeight.Medium)
                                                if (fs.disabledFolder) {
                                                    Text(
                                                        "已设不导",
                                                        style = T.micro,
                                                        color = Warn,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(WarnC)
                                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.height(2.dp))
                                            val summary = buildList {
                                                if (fs.addCount > 0) add("新增 ${fs.addCount}")
                                                if (fs.overwriteCount > 0) add("覆盖 ${fs.overwriteCount}")
                                                if (fs.removeCount > 0) add("清理 ${fs.removeCount}")
                                                if (fs.skipCount > 0) add("跳过 ${fs.skipCount}")
                                            }.joinToString(" · ")
                                            Text(summary, style = T.micro, color = if (fs.removeCount > 0 && fs.disabledFolder) Warn else Muted)
                                        }
                                    }
                                }
                            }
                        }

                        // 明细分组（可折叠）
                        if (r.hasChanges) {
                            SectionLabel("文件变更明细")
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (r.toRemoveDisabled.isNotEmpty()) {
                                    PreviewCollapsibleGroup(
                                        title = "因关闭文件夹将被移出相册",
                                        paths = r.toRemoveDisabled,
                                        accent = Warn,
                                        badgeBg = WarnC,
                                        defaultExpanded = true,
                                    )
                                }
                                if (r.toAdd.isNotEmpty()) {
                                    PreviewCollapsibleGroup(
                                        title = "新导出文件",
                                        paths = r.toAdd,
                                        accent = Mint,
                                        badgeBg = MintC,
                                        defaultExpanded = r.toAdd.size <= 20,
                                    )
                                }
                                if (r.toOverwrite.isNotEmpty()) {
                                    PreviewCollapsibleGroup(
                                        title = "覆盖更新（大小或哈希不符）",
                                        paths = r.toOverwrite,
                                        accent = Accent,
                                        badgeBg = AccentC,
                                        defaultExpanded = true,
                                    )
                                }
                                if (r.toRemoveOther.isNotEmpty()) {
                                    PreviewCollapsibleGroup(
                                        title = "其他待清理旧文件 / 多余残留",
                                        paths = r.toRemoveOther,
                                        accent = Warn,
                                        badgeBg = WarnC,
                                        defaultExpanded = r.toRemoveOther.size <= 20,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 底部固定操作栏
        val r = report
        if (!running && r != null) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Ink.copy(alpha = 0.95f))
                    .padding(horizontal = 16.dp)
                    .padding(top = 10.dp, bottom = 20.dp + navBottom),
            ) {
                val btnText = when {
                    !r.hasChanges -> "已是最新，重新校验"
                    r.totalRemove > 0 -> "确认同步（+${r.toAdd.size + r.toOverwrite.size} / 清理 ${r.totalRemove}）"
                    else -> "确认开始同步（写入 ${r.toAdd.size + r.toOverwrite.size} 个）"
                }
                PrimaryButton(
                    text = btnText,
                    container = if (r.totalRemove > 0) Warn else Accent,
                    onClick = { onConfirmSync(r) },
                )
            }
        }
    }
}

@Composable
private fun PreviewStatCard(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        Text(value, style = T.titleSm, color = valueColor, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(label, style = T.micro, color = Muted)
    }
}

internal fun mirrorCleanupHint(enabled: Boolean): String = if (enabled) {
    "也会清理相册内的清单外文件和停用归档的导出副本。删除不进「最近删除」。"
} else {
    "只清理预览列出的旧导出，保留清单外文件。删除不进「最近删除」。"
}

@Composable
private fun AlbumFileList(paths: List<String>) {
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(paths) { index, path ->
            Text("${index + 1}. $path", style = T.micro, color = OnMid)
        }
    }
}

@Composable
internal fun AlbumRemovalDetails(plan: Mirror.RemovalPlan) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("以下 ${plan.size} 个相册文件将永久删除，不进入系统「最近删除」。稿库原图保留。", style = T.bodySm, color = OnMid)
        Box(Modifier.weight(1f, fill = false)) {
            AlbumFileList(remember(plan.files) { plan.files.keys.toList() })
        }
    }
}

@Composable
internal fun AlbumPathsButton(title: String, paths: List<String>) {
    var open by remember(title, paths) { mutableStateOf(false) }
    Text("查看全部 ${paths.size} 个文件", color = Accent, style = T.label,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { open = true }.padding(vertical = 10.dp))
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text(title, style = T.titleSm, color = Paper) },
            text = { AlbumFileList(paths) },
            confirmButton = {
                TextButton(onClick = { open = false }) { Text("关闭", color = Accent, style = T.label) }
            },
        )
    }
}

@Composable
private fun PreviewCollapsibleGroup(
    title: String,
    paths: List<String>,
    accent: Color,
    badgeBg: Color,
    defaultExpanded: Boolean,
) {
    var expanded by remember(title, paths.size) { mutableStateOf(defaultExpanded) }
    val chevronRot by rememberAppFloatAsState(if (expanded) 90f else 0f, MotionSpring)
    val showLimit = 10
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardBg)
            .border(1.dp, if (accent == Warn) Warn.copy(alpha = 0.35f) else OutlineSoft, RoundedCornerShape(16.dp))
            .animateContentSize(androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 420f))
            .padding(14.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "▸",
                style = T.bodySm,
                color = Muted,
                modifier = Modifier.graphicsLayer { rotationZ = chevronRot },
            )
            Spacer(Modifier.width(6.dp))
            Text(title, style = T.bodySm, color = Paper, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(
                "${paths.size} 个",
                style = T.micro,
                color = accent,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(badgeBg)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            HairLine(color = OutlineSoft)
            Spacer(Modifier.height(6.dp))
            if (paths.size > showLimit) AlbumPathsButton(title, paths)
            paths.take(showLimit).forEach { rel ->
                Text(
                    "· $rel",
                    style = T.micro,
                    color = OnMid,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }
    }
}
