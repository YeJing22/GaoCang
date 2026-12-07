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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yejing.artvault.ui.component.EmptyState
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GridScrollBar
import com.yejing.artvault.ui.component.RoundIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 回收站（3 列视觉网格版，与稿库主界面保持统一卡片语言，严格按删除时间倒序排列）。
 *
 * - 槽位 tab：整槽删除、合并时并掉的槽（带「合并」角标，恢复前确认）
 * - 版本 tab：从槽里删掉的单个版本，可一键加回原槽末尾
 * - 点击任意网格卡片弹出预览与「恢复 / 彻底删除」操作框；图片文件永不删除。
 */
@Composable
fun TrashScreen(
    root: File,
    lib: Library,
    names: VaultNames,
    onClose: () -> Unit,
    onChanged: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var items by remember(root) { mutableStateOf<List<TrashEntry>?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    var inspecting by remember { mutableStateOf<TrashEntry?>(null) }
    var confirmOne by remember { mutableStateOf<TrashEntry?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }
    /** 合并来源的槽恢复前要确认：恢复 = 撤销那次合并的一半，会多出一个内容重复的旧槽 */
    var confirmRestore by remember { mutableStateOf<TrashedArt?>(null) }
    /** 加回版本前也确认一下：它进的是版本列表末尾，用户可能以为主图会变 */
    var confirmVer by remember { mutableStateOf<TrashedVersion?>(null) }
    var busy by remember { mutableStateOf(false) }

    val pageTransitioning by rememberUpdatedState(LocalPageTransitioning.current)
    LaunchedEffect(root, refresh) {
        val loaded = withContext(Dispatchers.IO) { Trash(root).list() }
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
    val gridState = rememberLazyGridState()
    LaunchedEffect(tab) { gridState.scrollToItem(0) }

    fun restoreSlot(t: TrashedArt) {
        if (busy) return
        busy = true
        scope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                val ok = withContext(Dispatchers.IO) { Trash(root).restore(t) }
                withContext(Dispatchers.Main.immediate) {
                    busy = false
                    toast(
                        ctx,
                        if (ok) "已恢复" else "恢复失败：库里已有同 id 的稿件（可能刚从别的设备同步回来）",
                    )
                    if (ok) {
                        refresh++
                        onChanged()
                    }
                }
            }
        }
    }

    fun restoreVersion(v: TrashedVersion) {
        if (busy) return
        busy = true
        scope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                val ok = withContext(Dispatchers.IO) { Trash(root).restore(v) }
                withContext(Dispatchers.Main.immediate) {
                    busy = false
                    toast(
                        ctx,
                        if (ok) "已加回「${v.artTitleNow ?: v.artTitle}」" else "恢复失败：所属槽已不在库里",
                    )
                    if (ok) {
                        refresh++
                        onChanged()
                    }
                }
            }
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
            Column(Modifier.weight(1f)) {
                Text("回收站", style = T.titleSm, color = Paper)
                Text(
                    when {
                        loadedItems == null -> "加载中…"
                        loadedItems.isEmpty() -> "空的"
                        else -> "${loadedItems.size} 条记录 · 按删除时间排序 · 图片文件保留"
                    },
                    style = T.micro,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!loadedItems.isNullOrEmpty()) {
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

        // 与「角色库 / 统计」同一套分段控件：槽位 / 版本
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(50))
                .background(CardBg)
                .border(1.dp, OutlineSoft, RoundedCornerShape(50))
                .padding(3.dp),
        ) {
            val tabLabels = if (loadedItems == null) {
                listOf("槽位", "版本")
            } else {
                listOf("槽位 ${slots.size}", "版本 ${versions.size}")
            }
            tabLabels.forEachIndexed { i, label ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (tab == i) AccentC else Color.Transparent)
                        .clickable { tab = i },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = T.bodySm,
                        color = if (tab == i) Accent else Muted,
                        fontWeight = if (tab == i) FontWeight.Medium else FontWeight.Normal,
                    )
                }
            }
        }

        when {
            loadedItems == null -> Spacer(Modifier.fillMaxWidth().weight(1f))
            list.isEmpty() -> {
                Column(Modifier.fillMaxWidth().weight(1f)) {
                    EmptyState(
                        title = if (tab == 0) "没有删除过槽位" else "没有删除过版本",
                        sub = if (tab == 0) {
                            "整槽删除和合并时并掉的旧槽会出现在这里，按删除时间排序，随时可恢复。"
                        } else {
                            "在版本管理里删掉的单个版本会出现在这里，可加回原槽。"
                        },
                    )
                }
            }
            else -> {
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 10.dp,
                            bottom = 24.dp + navBottom,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(list, key = { it.file.absolutePath }) { entry ->
                            TrashGridCard(
                                entry = entry,
                                lib = lib,
                                names = names,
                                onClick = { inspecting = entry },
                            )
                        }
                    }
                    GridScrollBar(
                        state = gridState,
                        bubbleText = { idx ->
                            list.getOrNull(idx)?.deletedAt?.let { formatDelDay(it) }.orEmpty()
                        },
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(bottom = navBottom + 8.dp),
                    )
                }
            }
        }
    }

    // 点击卡片弹出预览与「恢复 / 彻底删除」操作框
    inspecting?.let { entry ->
        TrashInspectDialog(
            entry = entry,
            lib = lib,
            names = names,
            onDismiss = { inspecting = null },
            onRestore = {
                inspecting = null
                when (entry) {
                    is TrashEntry.Slot -> {
                        if (entry.t.viaMerge) confirmRestore = entry.t else restoreSlot(entry.t)
                    }
                    is TrashEntry.Version -> confirmVer = entry.v
                }
            },
            onPurge = {
                inspecting = null
                confirmOne = entry
            },
        )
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
            title = { Text("恢复这个被合并的槽？", style = T.titleSm, color = Paper) },
            text = {
                Text(
                    if (target != null) {
                        "它的图片版本都已经在「$target」里了。恢复会多出一个内容重复的旧槽，" +
                            "和合并后的那件各存一份。\n如果你其实是想找回那几张图，直接去稿库看「$target」就好。"
                    } else {
                        "它原本在合并时被并进了另一个槽，但那个槽现在也已经不在库里了。" +
                            "恢复会得到一个独立的旧槽。"
                    },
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
        val name = when (e) {
            is TrashEntry.Slot ->
                e.t.art?.title?.takeIf { it.isNotBlank() }
                    ?: e.t.art?.let { names.artistsText(it) }
                        ?.takeIf { it.isNotBlank() && it != VaultNames.MISSING }
                    ?: "未命名"
            is TrashEntry.Version -> "「${e.v.artTitleNow ?: e.v.artTitle}」的版本「${e.v.ver.label}」"
        }
        AlertDialog(
            onDismissRequest = { confirmOne = null },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("彻底删除这条记录？", style = T.titleSm, color = Paper) },
            text = {
                Text(
                    "「$name」的元数据会永久删掉，无法再恢复。\n图片文件不会被删。",
                    style = T.bodySm,
                    color = Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmOne = null
                    busy = true
                    scope.launch {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                            val ok = withContext(Dispatchers.IO) { Trash(root).purge(e) }
                            withContext(Dispatchers.Main.immediate) {
                                busy = false
                                toast(ctx, if (ok) "已彻底删除" else "删除失败")
                                if (ok) {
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
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("清空回收站？", style = T.titleSm, color = Paper) },
            text = {
                Text(
                    "将彻底删除全部 ${loadedItems?.size ?: 0} 条回收站记录（无法撤销）。\n图片文件保留不动。",
                    style = T.bodySm,
                    color = Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmEmpty = false
                    busy = true
                    scope.launch {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                            val n = withContext(Dispatchers.IO) { Trash(root).purgeAll() }
                            withContext(Dispatchers.Main.immediate) {
                                busy = false
                                toast(ctx, "已清空 $n 条记录")
                                refresh++
                                onChanged()
                            }
                        }
                    }
                }) { Text("清空", style = T.label, color = Warn, fontWeight = FontWeight.Medium) }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmpty = false }) {
                    Text("取消", style = T.label, color = Muted)
                }
            },
        )
    }
}

/** 3 列网格卡片：与稿库主界面 ArtCard 保持同款 3:4 构图、角标与双行脚注 */
@Composable
private fun TrashGridCard(
    entry: TrashEntry,
    lib: Library,
    names: VaultNames,
    onClick: () -> Unit,
) {
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(12.dp)
    val ver = when (entry) {
        is TrashEntry.Slot -> entry.t.art?.primary
        is TrashEntry.Version -> entry.v.ver
    }
    val thumb = remember(ver?.blob, ver?.ext) {
        ver?.let { lib.thumb(it).takeIf { f -> f.isFile } ?: lib.blob(it) }
    }
    val title = when (entry) {
        is TrashEntry.Slot -> entry.t.art?.title?.takeIf { it.isNotBlank() }
            ?: entry.t.art?.let { names.artistsText(it) }
                ?.takeIf { it.isNotBlank() && it != VaultNames.MISSING }
            ?: "未命名"
        is TrashEntry.Version -> entry.v.ver.label.ifBlank { "未命名版本" }
    }
    val subLine = when (entry) {
        is TrashEntry.Slot -> formatDelShort(entry.deletedAt)
        is TrashEntry.Version -> "${formatDelShort(entry.deletedAt)} · ${entry.v.artTitleNow ?: entry.v.artTitle}"
    }
    val topLeftBadge: Pair<String, Boolean>? = when (entry) {
        is TrashEntry.Slot -> when {
            entry.t.viaMerge -> "合并" to true
            (entry.t.art?.versions?.size ?: 0) > 1 -> "${entry.t.art?.versions?.size} 版" to false
            else -> null
        }
        is TrashEntry.Version -> "版本" to true
    }

    val badgeBg = if (ThemeState.palette.isDark) Ink60 else CardBg.copy(alpha = 0.88f)
    val badgeFg = if (ThemeState.palette.isDark) Color.White else Paper

    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .clip(shape)
                .background(CardBg)
                .border(1.dp, Outline, shape),
        ) {
            if (ver?.hasAlpha == true) CheckerBoard(cell = 8.dp)
            if (thumb != null) {
                AsyncImage(
                    model = ImageRequest.Builder(ctx).data(thumb).size(360).build(),
                    contentDescription = title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (topLeftBadge != null) {
                val (txt, accent) = topLeftBadge
                Text(
                    txt,
                    style = T.micro,
                    color = if (accent) Accent else badgeFg,
                    fontWeight = if (accent) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (accent) AccentC else badgeBg)
                        .border(1.dp, if (accent) AccentC2 else OutlineSoft, RoundedCornerShape(6.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            Text(
                ago(entry.deletedAt),
                style = T.micro,
                color = badgeFg,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(badgeBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(6.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            title,
            style = T.label,
            color = Paper,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            subLine,
            style = T.micro,
            color = Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 网格卡片点击详情弹框：展示预览图 + 元数据 + 恢复/彻底删除 */
@Composable
private fun TrashInspectDialog(
    entry: TrashEntry,
    lib: Library,
    names: VaultNames,
    onDismiss: () -> Unit,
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
    val title = when (entry) {
        is TrashEntry.Slot -> entry.t.art?.title?.takeIf { it.isNotBlank() } ?: "未命名"
        is TrashEntry.Version -> entry.v.ver.label.ifBlank { "未命名版本" }
    }
    val canRestore = when (entry) {
        is TrashEntry.Slot -> true
        is TrashEntry.Version -> entry.v.artExists
    }
    val restoreLabel = when (entry) {
        is TrashEntry.Slot -> if (entry.t.viaMerge) "恢复旧槽" else "恢复到稿库"
        is TrashEntry.Version -> if (entry.v.artExists) "加回原槽" else "原槽已不在"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = T.titleSm,
                    color = Paper,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CHigh)
                        .border(1.dp, Outline, RoundedCornerShape(12.dp)),
                ) {
                    if (ver?.hasAlpha == true) CheckerBoard(cell = 8.dp)
                    if (thumb != null) {
                        AsyncImage(
                            model = ImageRequest.Builder(ctx).data(thumb).size(640).build(),
                            contentDescription = title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                val metaLines = buildList {
                    add("删除时间：${formatDelFull(entry.deletedAt)}（${ago(entry.deletedAt)}）")
                    when (entry) {
                        is TrashEntry.Slot -> {
                            val a = entry.t.art
                            val hidePrices = LocalHidePrices.current
                            if (a != null) {
                                val artist = names.artistsText(a)
                                if (artist.isNotBlank()) add("画师：$artist")
                                if (a.priceTotal != null) add("价格：${if (hidePrices) "¥****" else "¥${a.priceTotal}"}")
                                if (a.versions.size > 1) add("包含：${a.versions.size} 个版本")
                            }
                            if (entry.t.viaMerge) {
                                add("来源：合并并入「${entry.t.mergedIntoTitle ?: "另一槽"}」")
                            }
                        }
                        is TrashEntry.Version -> {
                            add("原属稿件：${entry.v.artTitleNow ?: entry.v.artTitle}")
                            if (!entry.v.artExists) add("状态：所属槽已不在库中，无法直接加回")
                        }
                    }
                }
                Text(metaLines.joinToString("\n"), style = T.micro, color = OnMid)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.s),
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (canRestore) AccentC else CHigh)
                            .border(1.dp, if (canRestore) AccentC2 else OutlineSoft, RoundedCornerShape(10.dp))
                            .clickable(enabled = canRestore, onClick = onRestore),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            restoreLabel,
                            style = T.label,
                            color = if (canRestore) Accent else Muted,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(WarnC)
                            .border(1.dp, Warn.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .clickable(onClick = onPurge),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("彻底删除", style = T.label, color = Warn, fontWeight = FontWeight.Medium)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭", style = T.label, color = Muted) }
        },
    )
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
