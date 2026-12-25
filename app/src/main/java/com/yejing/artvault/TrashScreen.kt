package com.yejing.artvault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.produceState
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yejing.artvault.browse.RuleSheet
import com.yejing.artvault.ui.component.EmptyState
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GridScrollBar
import com.yejing.artvault.ui.component.PrimaryButton
import com.yejing.artvault.ui.component.RoundIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 回收站只展示主动删除。旧版合并来源从操作历史单独打开，没有清空入口。 */
@Composable
fun TrashScreen(
    root: File,
    lib: Library,
    names: VaultNames,
    onClose: () -> Unit,
    onChanged: () -> Unit,
    onOpenArt: (String) -> Unit = {},
    legacyOnly: Boolean = false,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var items by remember(root) { mutableStateOf<List<TrashEntry>?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    var inspecting by remember { mutableStateOf<TrashEntry?>(null) }
    var confirmOne by remember { mutableStateOf<TrashEntry?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }
    /** 取回旧来源不能自动复原主槽及其关联，先提示重复计价风险。 */
    var confirmRestore by remember { mutableStateOf<TrashedArt?>(null) }
    /** 加回版本前也确认一下：它进的是版本列表末尾，用户可能以为主图会变 */
    var confirmVer by remember { mutableStateOf<TrashedVersion?>(null) }
    var busy by remember { mutableStateOf(false) }

    val pageTransitioning by rememberUpdatedState(LocalPageTransitioning.current)
    LaunchedEffect(root, refresh) {
        val loaded = withContext(Dispatchers.IO) {
            if (legacyOnly) Trash(root).mergeSources() else Trash(root).deleted()
        }
        if (pageTransitioning) {
            snapshotFlow { pageTransitioning }.first { !it }
        }
        items = loaded
    }

    BackHandler { if (!busy) onClose() }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val loadedItems = items
    val slots = remember(loadedItems) {
        loadedItems.orEmpty().filterIsInstance<TrashEntry.Slot>().sortedByDescending { it.deletedAt }
    }
    val versions = remember(loadedItems) {
        loadedItems.orEmpty().filterIsInstance<TrashEntry.Version>().sortedByDescending { it.deletedAt }
    }
    val list = if (tab == 0) slots else versions
    val listState = rememberLazyListState()
    LaunchedEffect(tab) { listState.scrollToItem(0) }

    var pendingRestore by remember(root) { mutableStateOf<RestorePlan?>(null) }

    fun finishRestore(result: RestoreResult) {
        busy = false
        toast(ctx, result.message)
        refresh++
        if (result != RestoreResult.Changed) onChanged()
    }

    fun restoreSlot(t: TrashedArt, approved: RestorePlan? = null) {
        if (busy) return
        busy = true
        scope.launch {
            val trash = Trash(root)
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val plan = approved ?: trash.previewRestore(t)
                    if (approved == null && plan.missing.isNotEmpty()) plan to null
                    else plan to trash.restore(plan)
                }
            }
            busy = false
            outcome.onSuccess { (plan, result) ->
                if (result == null) pendingRestore = plan else finishRestore(result)
            }.onFailure { toast(ctx, it.message ?: "暂时无法核验回收记录") }
        }
    }

    fun restoreVersion(v: TrashedVersion) {
        if (busy) return
        busy = true
        scope.launch {
            finishRestore(withContext(Dispatchers.IO) { Trash(root).restoreVersion(v) })
        }
    }

    AppModalSheetHost(target = pendingRestore, onDismiss = { pendingRestore = null }) { plan ->
        RuleSheet(
            title = "部分资料已不存在",
            close = { pendingRestore = null },
            footer = {
                Column(
                    Modifier.padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PrimaryButton(
                        text = "移除失效引用并恢复",
                        onClick = {
                            pendingRestore = null
                            restoreSlot(plan.entry, plan)
                        },
                    )
                    TextButton(
                        onClick = { pendingRestore = null },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("暂不恢复", style = T.bodySm, color = OnMid)
                    }
                }
            },
        ) {
            Text(
                "缺少${plan.missing.joinToString("、")}。继续恢复会移除这些失效引用，并保留其余资料；也可以先取消，等同步完成后再试。",
                style = T.bodySm,
                color = OnMid,
            )
        }
    }

    Column(Modifier.fillMaxSize().background(Ink)) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(GI.Back, onClick = { if (!busy) onClose() }, background = Color.Transparent)
            Spacer(Modifier.width(Space.xs))
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(if (legacyOnly) "旧版合并来源" else "回收站", style = T.titleSm, color = Paper)
                if (!loadedItems.isNullOrEmpty()) {
                    Text("${loadedItems.size}", style = T.micro, color = Muted)
                }
            }
            if (!legacyOnly && !loadedItems.isNullOrEmpty()) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(WarnC)
                        .border(1.dp, Warn.copy(alpha = 0.35f), RoundedCornerShape(50))
                        .clickable(enabled = !busy) { confirmEmpty = true }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text("清空", style = T.label, color = Warn, fontWeight = FontWeight.Medium)
                }
            }
        }

        val tabLabels = if (loadedItems == null) {
            listOf("整件", "单版本")
        } else {
            listOf("整件 ${slots.size}", "单版本 ${versions.size}")
        }
        if (!legacyOnly) AppSpringSegmentBar(
            labels = tabLabels,
            selectedIndex = tab,
            onSelect = { tab = it },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            height = 40.dp,
        )

        when {
            loadedItems == null -> Spacer(Modifier.fillMaxWidth().weight(1f))
            list.isEmpty() -> {
                Column(Modifier.fillMaxWidth().weight(1f)) {
                    EmptyState(
                        title = if (legacyOnly) "没有旧版合并来源" else if (tab == 0) "没有删除过槽位" else "没有删除过版本",
                        sub = if (legacyOnly) {
                            "新合并可从本机操作历史撤销。"
                        } else if (tab == 0) {
                            "主动删除的整件稿件会出现在这里。"
                        } else {
                            "在版本管理里删掉的单个版本会出现在这里，可加回原槽。"
                        },
                    )
                }
            }
            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 10.dp,
                        bottom = 24.dp + navBottom,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(list, key = { it.file.absolutePath }) { entry ->
                        TrashListCard(
                            entry = entry,
                            lib = lib,
                            names = names,
                            busy = busy,
                            onPreview = { inspecting = entry },
                            onOpenArt = onOpenArt,
                            onRestore = {
                                when (entry) {
                                    is TrashEntry.Slot -> {
                                        if (entry.t.viaMerge) confirmRestore = entry.t else restoreSlot(entry.t)
                                    }
                                    is TrashEntry.Version -> confirmVer = entry.v
                                }
                            },
                            onPurge = { confirmOne = entry },
                        )
                    }
                }
            }
        }
    }

    // 点击卡片左侧缩略图弹出全屏大图预览（与隔离区预览一致）
    inspecting?.let { entry ->
        val ver = when (entry) {
            is TrashEntry.Slot -> entry.t.art?.primary
            is TrashEntry.Version -> entry.v.ver
        }
        val fullFile = remember(ver?.blob, ver?.ext) {
            ver?.let { lib.image(it).takeIf { f -> f.isFile } ?: lib.thumb(it).takeIf { f -> f.isFile } }
        }
        val title = when (entry) {
            is TrashEntry.Slot -> entry.t.art?.title?.takeIf { it.isNotBlank() } ?: "未命名"
            is TrashEntry.Version -> entry.v.ver.label.ifBlank { "未命名版本" }
        }
        Dialog(
            onDismissRequest = { inspecting = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.92f))
                    .clickable { inspecting = null },
                contentAlignment = Alignment.Center,
            ) {
                if (fullFile != null) {
                    AsyncImage(
                        model = fullFile,
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 64.dp, horizontal = 8.dp),
                    )
                }
                Row(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundIconButton(
                        GI.Back,
                        onClick = { inspecting = null },
                        tint = Color.White,
                        background = Color.White.copy(alpha = 0.14f),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        title,
                        style = T.bodySm,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    confirmVer?.let { v ->
        AlertDialog(
            onDismissRequest = { confirmVer = null },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("加回「${v.ver.label}」？", style = T.titleSm, color = Paper) },
            text = {
                Text(
                    "会加到「${v.artTitleNow ?: v.artTitle}」版本列表的末尾，主图不变。\n" +
                        "想调整顺序或换主图，去详情页的「版本管理」。",
                    style = T.bodySm,
                    color = Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmVer = null
                    restoreVersion(v)
                }) { Text("加回", style = T.label, color = Accent, fontWeight = FontWeight.Medium) }
            },
            dismissButton = {
                TextButton(onClick = { confirmVer = null }) {
                    Text("取消", style = T.label, color = Muted)
                }
            },
        )
    }

    confirmRestore?.let { t ->
        val target = t.mergedIntoTitle
        AlertDialog(
            onDismissRequest = { confirmRestore = null },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("取回来源副本？", style = T.titleSm, color = Paper) },
            text = {
                Text(
                    (target?.let { "曾并入「$it」。" } ?: "未找到原合并目标。") +
                        "仅取回来源，主稿、金额和关联不会随之还原。图片和费用可能重复，请逐项核对。",
                    style = T.bodySm,
                    color = Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestore = null
                    restoreSlot(t)
                }) { Text("仍然恢复", style = T.label, color = Accent, fontWeight = FontWeight.Medium) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRestore = null }) {
                    Text("算了", style = T.label, color = Muted)
                }
            },
        )
    }

    confirmOne?.let { e ->
        val ver = when (e) {
            is TrashEntry.Slot -> e.t.art?.primary
            is TrashEntry.Version -> e.v.ver
        }
        val thumb = remember(ver?.blob, ver?.ext) {
            ver?.let { lib.thumb(it).takeIf { f -> f.isFile } ?: lib.blob(it) }
        }
        val name = when (e) {
            is TrashEntry.Slot ->
                e.t.art?.title?.takeIf { it.isNotBlank() }
                    ?: e.t.art?.let { names.artistsText(it) }
                        ?.takeIf { it.isNotBlank() && it != VaultNames.MISSING }
                    ?: "未命名"
            is TrashEntry.Version -> "「${e.v.artTitleNow ?: e.v.artTitle}」· ${e.v.ver.label}"
        }
        val preview by produceState<TrashReclaimPreview?>(null, root, e) {
            value = withContext(Dispatchers.IO) { Trash(root).reclaimPreview(listOf(e), lib) }
        }
        AlertDialog(
            onDismissRequest = { confirmOne = null },
            containerColor = CardBg,
            shape = RoundedCornerShape(22.dp),
            title = { Text("彻底删除？", style = T.titleSm, color = Paper) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier
                                .size(width = 56.dp, height = 74.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CHigh)
                                .border(0.8.dp, Outline, RoundedCornerShape(10.dp)),
                        ) {
                            if (ver?.hasAlpha == true) CheckerBoard(cell = 6.dp)
                            if (thumb != null) {
                                AsyncImage(
                                    model = ImageRequest.Builder(ctx).data(thumb).size(240).build(),
                                    contentDescription = name,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(name, style = T.bodySm, color = Paper, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val p = preview
                            Text(
                                when {
                                    p == null -> "正在计算可释放空间…"
                                    p.incomplete -> "引用核验不完整，将保留原图"
                                    p.freedBytes > 0L -> "永久删除并释放 ${formatFileSize(p.freedBytes)}"
                                    p.sharedLiveArts.isNotEmpty() -> "原图仍被其他作品共用，仅删除记录"
                                    else -> "将永久删除，无法恢复"
                                },
                                style = T.micro,
                                color = if (p != null && p.freedBytes > 0L) Warn else Muted,
                            )
                        }
                    }
                    preview?.takeIf { it.affectedSteps > 0 }?.let {
                        Text("将同时移除 ${it.affectedSteps} 步依赖此记录的本机历史", style = T.micro, color = Warn)
                    }
                    val sourceLinks = buildList<Pair<String, String>> {
                        if (e is TrashEntry.Version && e.v.artExists) {
                            add("原属稿件：${e.v.artTitleNow ?: e.v.artTitle}" to e.v.artId)
                        } else if (e is TrashEntry.Slot && e.t.viaMerge && e.t.mergedInto != null && e.t.mergedIntoTitle != null) {
                            add("并入目标：${e.t.mergedIntoTitle}" to e.t.mergedInto!!)
                        }
                        preview?.sharedLiveArts.orEmpty().forEach { (aid, title) ->
                            if (none { it.second == aid }) add("共用原图：$title" to aid)
                        }
                    }.take(3)
                    sourceLinks.forEach { (label, aid) ->
                        TrashSourceLinkText(label = label) {
                            confirmOne = null
                            onOpenArt(aid)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = preview != null, onClick = {
                    val confirmed = preview ?: return@TextButton
                    confirmOne = null
                    busy = true
                    scope.launch {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                            val res = withContext(Dispatchers.IO) { Trash(root).purgeAndReclaim(e, lib, confirmed) }
                            withContext(Dispatchers.Main.immediate) {
                                busy = false
                                val msg = when {
                                    res.removedRecords == 0 -> "条目已变化或无法核验，请刷新后重试"
                                    res.incomplete -> "已删除记录，引用核验不完整，保留原图"
                                    res.freedBytes > 0L -> "已彻底删除，释放 ${formatFileSize(res.freedBytes)}"
                                    res.keptSharedBlobs > 0 -> "已彻底删除（原图仍被共用，已保留）"
                                    else -> "已彻底删除"
                                }
                                toast(ctx, msg)
                                if (res.removedRecords > 0) {
                                    refresh++
                                    onChanged()
                                }
                            }
                        }
                    }
                }) { Text("彻底删除", style = T.label, color = Warn, fontWeight = FontWeight.Medium) }
            },
            dismissButton = {
                TextButton(onClick = { confirmOne = null }) {
                    Text("取消", style = T.label, color = Muted)
                }
            },
        )
    }

    if (confirmEmpty) {
        val allEntries = loadedItems.orEmpty()
        val emptyPreview by produceState<TrashReclaimPreview?>(null, root, allEntries) {
            value = withContext(Dispatchers.IO) { Trash(root).reclaimPreview(allEntries, lib) }
        }
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            containerColor = CardBg,
            shape = RoundedCornerShape(22.dp),
            title = { Text("清空回收站（${allEntries.size} 项）？", style = T.titleSm, color = Paper) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(allEntries, key = { it.file.absolutePath }) { entry ->
                            val v = when (entry) {
                                is TrashEntry.Slot -> entry.t.art?.primary
                                is TrashEntry.Version -> entry.v.ver
                            }
                            val tf = remember(v?.blob, v?.ext) {
                                v?.let { lib.thumb(it).takeIf { f -> f.isFile } ?: lib.blob(it) }
                            }
                            Box(
                                Modifier
                                    .size(width = 52.dp, height = 68.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CHigh)
                                    .border(0.8.dp, Outline, RoundedCornerShape(8.dp))
                                    .clickable {
                                        confirmEmpty = false
                                        inspecting = entry
                                    },
                            ) {
                                if (v?.hasAlpha == true) CheckerBoard(cell = 5.dp)
                                if (tf != null) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(ctx).data(tf).size(200).build(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    }
                    val p = emptyPreview
                    if (p != null && p.affectedSteps > 0) {
                        Text("将同时移除 ${p.affectedSteps} 步依赖这些记录的本机历史", style = T.micro, color = Warn)
                    }
                    Text(
                        when {
                            p == null -> "正在计算可释放空间…"
                            p.incomplete -> "引用核验不完整，将保留原图"
                            p.freedBytes > 0L -> "永久删除全部记录，并释放 ${formatFileSize(p.freedBytes)}（被其他作品共用的原图自动保留）。点上方缩略图可逐张查看。"
                            else -> "永久删除全部记录（原图仍被其他作品共用，自动保留）。"
                        },
                        style = T.micro,
                        color = Muted,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = emptyPreview != null, onClick = {
                    val confirmed = emptyPreview ?: return@TextButton
                    confirmEmpty = false
                    busy = true
                    scope.launch {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                            val res = withContext(Dispatchers.IO) { Trash(root).purgeConfirmed(allEntries, lib, confirmed) }
                            withContext(Dispatchers.Main.immediate) {
                                busy = false
                                val msg = if (res.removedRecords == 0) {
                                    "条目已变化或无法核验，请刷新后重试"
                                } else if (res.incomplete) {
                                    "已清理 ${res.removedRecords} 项，引用核验不完整，保留原图"
                                } else if (res.freedBytes > 0L) {
                                    "已清空 ${res.removedRecords} 项，释放 ${formatFileSize(res.freedBytes)}"
                                } else {
                                    "已清空 ${res.removedRecords} 项"
                                }
                                toast(ctx, msg)
                                refresh++
                                onChanged()
                            }
                        }
                    }
                }) { Text("清空并释放", style = T.label, color = Warn, fontWeight = FontWeight.Medium) }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmpty = false }) {
                    Text("取消", style = T.label, color = Muted)
                }
            },
        )
    }
}

/** 统一沿用隔离区/体检页的超链接样式：主色加粗带下划线，一眼可点 */
@Composable
private fun TrashSourceLinkText(label: String, onClick: () -> Unit) {
    Text(
        label,
        style = T.bodySm.copy(textDecoration = TextDecoration.Underline),
        color = Accent,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 3.dp),
    )
}

/** 回收站横向卡片（与隔离区 QuarantineCard 1:1 对齐）：左侧 64×80 缩略图点开大图，右侧加粗下划线标题直达原稿，底部恢复/彻底删除 */
@Composable
private fun TrashListCard(
    entry: TrashEntry,
    lib: Library,
    names: VaultNames,
    busy: Boolean,
    onPreview: () -> Unit,
    onOpenArt: (String) -> Unit,
    onRestore: () -> Unit,
    onPurge: () -> Unit,
) {
    val ctx = LocalContext.current
    val ver = when (entry) {
        is TrashEntry.Slot -> entry.t.art?.primary
        is TrashEntry.Version -> entry.v.ver
    }
    val thumb = remember(ver?.blob, ver?.ext) {
        ver?.let { lib.thumb(it).takeIf { f -> f.isFile } ?: lib.blob(it) }
    }
    val fileSize by produceState("", ver?.blob, ver?.ext) {
        value = withContext(Dispatchers.IO) {
            val n = ver?.let { lib.blob(it)?.length() } ?: 0L
            if (n > 0L) formatFileSize(n) else ""
        }
    }
    val title = when (entry) {
        is TrashEntry.Slot -> entry.t.art?.title?.takeIf { it.isNotBlank() }
            ?: entry.t.art?.let { names.artistsText(it) }
                ?.takeIf { it.isNotBlank() && it != VaultNames.MISSING }
            ?: "未命名"
        is TrashEntry.Version -> entry.v.artTitleNow ?: entry.v.artTitle
    }
    val originArtId: String? = when (entry) {
        is TrashEntry.Version -> entry.v.artId.takeIf { entry.v.artExists }
        is TrashEntry.Slot -> entry.t.mergedInto?.takeIf { entry.t.viaMerge && entry.t.mergedIntoTitle != null }
    }
    val badgeText: String? = when (entry) {
        is TrashEntry.Slot -> when {
            entry.t.viaMerge -> "合并旧槽"
            (entry.t.art?.versions?.size ?: 0) > 1 -> "${entry.t.art?.versions?.size} 版"
            else -> null
        }
        is TrashEntry.Version -> entry.v.ver.label.ifBlank { "单版本" }
    }
    val reasonText = when (entry) {
        is TrashEntry.Slot -> when {
            entry.t.viaMerge && entry.t.mergedIntoTitle != null -> "已并入「${entry.t.mergedIntoTitle}」"
            entry.t.viaMerge -> "合并产生"
            else -> entry.t.art?.let { names.artistsText(it) }?.takeIf { it.isNotBlank() && it != VaultNames.MISSING } ?: "整件删除"
        }
        is TrashEntry.Version -> if (entry.v.artExists) "单版本删除" else "原稿已不在"
    }
    val canRestore = when (entry) {
        is TrashEntry.Slot -> entry.t.art != null
        is TrashEntry.Version -> entry.v.artExists
    }
    val restoreLabel = when (entry) {
        is TrashEntry.Slot -> if (entry.t.viaMerge) "取回来源副本" else "恢复到稿库"
        is TrashEntry.Version -> if (entry.v.artExists) "加回原稿" else "原稿已不在"
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(width = 68.dp, height = 88.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CHigh)
                    .border(0.8.dp, Outline, RoundedCornerShape(10.dp))
                    .clickable(onClick = onPreview),
            ) {
                if (ver?.hasAlpha == true) CheckerBoard(cell = 8.dp)
                if (thumb != null) {
                    AsyncImage(
                        model = ImageRequest.Builder(ctx).data(thumb).size(240).build(),
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                if (originArtId != null) {
                    Text(
                        title,
                        style = T.bodySm.copy(textDecoration = TextDecoration.Underline),
                        color = Accent,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onOpenArt(originArtId) },
                    )
                } else {
                    Text(
                        title,
                        style = T.bodySm,
                        color = Paper,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (badgeText != null) {
                        Text(
                            badgeText,
                            style = T.micro,
                            color = Accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(AccentC)
                                .padding(horizontal = 7.dp, vertical = 1.dp),
                        )
                    }
                    Text(
                        reasonText,
                        style = T.micro,
                        color = OnMid,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val spec = buildList {
                    ver?.ext?.uppercase()?.takeIf { it.isNotBlank() }?.let { add(it) }
                    if (ver != null && ver.w > 0 && ver.h > 0) add("${ver.w}×${ver.h}")
                    if (fileSize.isNotBlank()) add(fileSize)
                }.joinToString(" · ")
                if (spec.isNotBlank()) {
                    Text(spec, style = T.micro, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    "${formatDelFull(entry.deletedAt)} · ${ago(entry.deletedAt)}",
                    style = T.micro,
                    color = Muted,
                    maxLines = 1,
                )
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (canRestore) AccentC else CHigh)
                    .border(0.8.dp, if (canRestore) AccentC2 else OutlineSoft, RoundedCornerShape(10.dp))
                    .clickable(enabled = !busy && canRestore, onClick = onRestore)
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    restoreLabel,
                    style = T.micro,
                    color = if (canRestore) Accent else Muted,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (entry !is TrashEntry.Slot || !entry.t.viaMerge) Box(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(WarnC)
                    .border(0.8.dp, Warn.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .clickable(enabled = !busy, onClick = onPurge)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("彻底删除", style = T.micro, color = Warn, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** 「今天 / 昨天 / N 天前」 */
private fun ago(ms: Long): String {
    val days = (System.currentTimeMillis() - ms) / 86_400_000L
    return when {
        days <= 0 -> "今天"
        days == 1L -> "昨天"
        days < 30 -> "$days 天前"
        else -> "${days / 30} 个月前"
    }
}

private fun formatDelShort(ms: Long): String =
    runCatching { SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(ms)) }.getOrDefault("")

private fun formatDelFull(ms: Long): String =
    runCatching { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms)) }.getOrDefault("")

private fun formatDelDay(ms: Long): String =
    runCatching { SimpleDateFormat("yyyy 年 M 月 d 日", Locale.US).format(Date(ms)) }.getOrDefault("")
