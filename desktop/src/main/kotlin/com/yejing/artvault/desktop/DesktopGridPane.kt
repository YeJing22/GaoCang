package com.yejing.artvault.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.Art
import com.yejing.artvault.Dates
import com.yejing.artvault.Filter
import com.yejing.artvault.FilterPreset
import com.yejing.artvault.FilterPresets
import com.yejing.artvault.Gap
import com.yejing.artvault.KindFilter
import com.yejing.artvault.Sort
import com.yejing.artvault.SortDir
import com.yejing.artvault.SortKey
import com.yejing.artvault.UNSORTED_FOLDER
import com.yejing.artvault.tagPool
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private sealed interface GridRow {
    data class MonthHeader(val ym: String, val count: Int) : GridRow
    data class Card(val art: Art) : GridRow
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopGridPane(
    state: DesktopVaultState,
    searchFocusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val visibleArts = remember(state.arts, state.filter, state.nav, state.dataRevision) {
        state.filteredArts
    }
    var showFilterPanel by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()

    val rows = remember(visibleArts, state.filter.sort) {
        val out = ArrayList<GridRow>(visibleArts.size + 24)
        if (state.filter.sort.key == SortKey.Received) {
            val grouped = visibleArts.groupBy { a ->
                val d = Dates.datePart(a.receivedAt)
                if (d.length >= 7 && d[4] == '-') d.substring(0, 7) else "未记录日期"
            }
            grouped.forEach { (ym, list) ->
                out += GridRow.MonthHeader(ym, list.size)
                list.forEach { out += GridRow.Card(it) }
            }
        } else {
            visibleArts.forEach { out += GridRow.Card(it) }
        }
        out
    }

    // 排序/筛选大变化时回到顶部（遵循 AGENTS.md：防止 LazyVerticalGrid 锚定旧 key 飞走）
    LaunchedEffect(state.filter.sort, state.nav, state.filter.worldId, state.filter.folderId, state.filter.kind) {
        gridState.scrollToItem(0)
    }

    Column(modifier.fillMaxSize().background(Ink)) {
        // ── 顶部工具条 ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardBg)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DTextField(
                value = state.filter.query,
                onValueChange = { q -> state.filter = state.filter.copy(query = q) },
                placeholder = "搜索标题 / 画师 / 角色 / 标签 / 备注 (Ctrl+F)…",
                modifier = Modifier.weight(1f).focusRequester(searchFocusRequester),
            )

            // 类型切换
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                KindFilter.entries.forEach { k ->
                    DChip(
                        text = k.label,
                        selected = state.filter.kind == k,
                        onClick = { state.filter = state.filter.copy(kind = k) },
                    )
                }
            }

            // 排序切换
            var sortMenu by remember { mutableStateOf(false) }
            Box {
                DButton(
                    text = state.filter.sort.short,
                    onClick = { sortMenu = true },
                )
                DropdownMenu(
                    expanded = sortMenu,
                    onDismissRequest = { sortMenu = false },
                    modifier = Modifier.background(CardBg),
                ) {
                    SortKey.entries.forEach { key ->
                        DropdownMenuItem(
                            text = {
                                val cur = state.filter.sort.key == key
                                Text(
                                    text = if (cur) "${key.label} (${if (state.filter.sort.dir == SortDir.Desc) "降序" else "升序"})" else key.label,
                                    color = if (cur) Accent else Paper,
                                    fontSize = 13.sp,
                                )
                            },
                            onClick = {
                                sortMenu = false
                                state.filter = state.filter.withSort(
                                    if (state.filter.sort.key == key) state.filter.sort.flip()
                                    else Sort(key, SortDir.Desc)
                                )
                            },
                        )
                    }
                }
            }

            // 高级筛选开关
            val condCount = state.filter.condCount
            DChip(
                text = if (condCount > 0) "筛选 ($condCount)" else "筛选",
                selected = showFilterPanel || condCount > 0,
                onClick = { showFilterPanel = !showFilterPanel },
            )

            // 列数滑杆
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.width(110.dp)) {
                Text("${state.gridColumns}列", color = Muted, fontSize = 11.5.sp)
                Slider(
                    value = state.gridColumns.toFloat(),
                    onValueChange = { state.updateGridColumns(it.roundToInt()) },
                    valueRange = 3f..8f,
                    steps = 4,
                    colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                    modifier = Modifier.weight(1f).height(24.dp),
                )
            }

            DButton(
                text = "入库",
                icon = DI.Plus,
                primary = true,
                onClick = {
                    val picked = DesktopOsActions.pickImageFiles()
                    if (picked.isNotEmpty()) state.pendingImportFiles = picked
                },
            )

            DIconButton(
                icon = DI.Undo,
                tint = if (state.undoHistory.any { it.done }) Paper else Muted,
                onClick = { state.undoLatest() },
            )
            DIconButton(
                icon = DI.Redo,
                tint = if (state.undoHistory.any { !it.done }) Paper else Muted,
                onClick = { state.redoLatest() },
            )
            DChip(
                text = if (state.inspectorOpen) "收起右侧" else "展开右侧",
                selected = state.inspectorOpen,
                onClick = { state.toggleInspector() },
            )
        }

        Box(Modifier.fillMaxWidth().height(1.dp).background(OutlineSoft))

        // ── 待整理缺口快捷条 ──
        if (state.nav == DesktopNav.ToClean) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CardBg)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DChip(
                    text = "全部缺口",
                    selected = state.filter.gaps.isEmpty() || state.filter.gaps.size == Gap.entries.size,
                    onClick = { state.filter = state.filter.copy(gaps = emptySet()) },
                )
                Gap.entries.forEach { gap ->
                    val on = gap in state.filter.gaps
                    DChip(
                        text = gap.label,
                        selected = on,
                        onClick = {
                            val next = if (on) state.filter.gaps - gap else state.filter.gaps + gap
                            state.filter = state.filter.copy(gaps = next)
                        },
                    )
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(OutlineSoft))
        }

        // ── 可折叠多维筛选面板 ──
        if (showFilterPanel) {
            DesktopFilterBar(state = state)
            Box(Modifier.fillMaxWidth().height(1.dp).background(OutlineSoft))
        }

        // ── 多选批量动作条 ──
        if (state.selectedIds.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AccentC)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "已选 ${state.selectedIds.size} 件",
                    color = Accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(4.dp))
                DButton("合并多版本", icon = DI.Merge, onClick = { state.showMergeDialog = true })
                DButton("批量关联", icon = DI.Link, onClick = { state.showLinkDialogFor = state.selectedIds.toList() })
                DButton(
                    "移入回收站",
                    icon = DI.Trash,
                    danger = true,
                    onClick = { state.showDeleteConfirmFor = state.selectedIds.toList() },
                )
                Spacer(Modifier.weight(1f))
                DButton("全选 (${visibleArts.size})", onClick = { state.selectAllVisible() })
                DButton("取消多选", onClick = { state.clearSelection() })
            }
        }

        // ── 统计摘要行 + 上次整理定位 ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val totalSpend = remember(visibleArts) { visibleArts.mapNotNull { it.priceTotal }.sum() }
            Text(
                text = "共 ${visibleArts.size} 件 · 已记金额 ¥$totalSpend · 支持拖入图片或 Ctrl+V 粘贴入库",
                color = Muted,
                fontSize = 11.5.sp,
            )
            Spacer(Modifier.weight(1f))
            val lastId = state.prefs.lastCleanedId
            if (lastId != null && visibleArts.any { it.id == lastId }) {
                Text(
                    text = "定位上次整理",
                    color = Accent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            state.selectedIds = setOf(lastId)
                            state.anchorId = lastId
                            val idx = rows.indexOfFirst { it is GridRow.Card && it.art.id == lastId }
                            if (idx >= 0) scope.launch { gridState.animateScrollToItem(idx) }
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            if (!state.filter.isEmpty) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "重置筛选",
                    color = Warn,
                    fontSize = 11.5.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { state.filter = Filter(sort = state.filter.sort) }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        // ── 主网格区域 ──
        if (visibleArts.isEmpty()) {
            DEmptyState(
                title = if (state.arts.isEmpty()) "稿仓还是空的" else "当前条件下没有匹配的稿件",
                subtitle = if (state.arts.isEmpty()) "直接把图片拖进窗口，或按 Ctrl+V 粘贴图片即可入库" else "试试放宽筛选条件或清空搜索词",
                actionLabel = if (state.arts.isEmpty()) "选择图片入库" else "清空筛选",
                onAction = {
                    if (state.arts.isEmpty()) {
                        val picked = DesktopOsActions.pickImageFiles()
                        if (picked.isNotEmpty()) state.pendingImportFiles = picked
                    } else {
                        state.filter = Filter(sort = state.filter.sort)
                    }
                },
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(state.gridColumns),
                state = gridState,
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                items(
                    items = rows,
                    key = { row ->
                        when (row) {
                            is GridRow.MonthHeader -> "hdr:${row.ym}"
                            is GridRow.Card -> "art:${row.art.id}"
                        }
                    },
                    span = { row ->
                        when (row) {
                            is GridRow.MonthHeader -> GridItemSpan(maxLineSpan)
                            is GridRow.Card -> GridItemSpan(1)
                        }
                    },
                ) { row ->
                    when (row) {
                        is GridRow.MonthHeader -> {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(row.ym, color = Paper, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.width(8.dp))
                                Text("${row.count} 件", color = Muted, fontSize = 11.5.sp)
                            }
                        }
                        is GridRow.Card -> {
                            DesktopArtCard(
                                art = row.art,
                                state = state,
                                selected = row.art.id in state.selectedIds,
                                onSelect = { ctrl, shift ->
                                    state.clickArt(row.art.id, ctrl, shift, visibleArts)
                                },
                                onDoubleClick = {
                                    val pIdx = row.art.versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0)
                                    state.openLightbox(row.art.id, pIdx)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DesktopArtCard(
    art: Art,
    state: DesktopVaultState,
    selected: Boolean,
    onSelect: (ctrl: Boolean, shift: Boolean) -> Unit,
    onDoubleClick: () -> Unit,
) {
    val primary = art.primary
    val thumbFile = remember(primary?.blob, state.lib) {
        primary?.let { v -> state.lib?.thumb(v)?.takeIf { it.isFile } ?: state.lib?.blob(v) }
    }
    val bmp = rememberThumbBitmap(thumbFile)
    var contextMenuOpen by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(CardBg)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) Accent else OutlineSoft,
                shape = RoundedCornerShape(10.dp),
            )
            .onPointerEvent(PointerEventType.Press) { event ->
                val isRight = event.button == PointerButton.Secondary
                if (isRight) {
                    if (art.id !in state.selectedIds) onSelect(false, false)
                    contextMenuOpen = true
                } else if (event.button == PointerButton.Primary) {
                    val ctrl = event.keyboardModifiers.isCtrlPressed
                    val shift = event.keyboardModifiers.isShiftPressed
                    onSelect(ctrl, shift)
                }
            }
            .pointerInput(art.id) {
                detectTapGestures(onDoubleTap = { onDoubleClick() })
            },
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(CHigh),
            ) {
                if (primary?.hasAlpha == true) {
                    CheckerBoard(Modifier.fillMaxSize(), tileDp = 9.dp)
                }
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = art.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("加载中", color = Muted, fontSize = 11.sp)
                    }
                }

                // 左上角星标
                if (art.starred) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Ink60),
                        contentAlignment = Alignment.Center,
                    ) {
                        DIcon(DI.Star, Amber, size = 12.dp, filled = true)
                    }
                }

                // 右上角多版本角标
                if (art.versions.size > 1) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Ink60)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text("${art.versions.size}版", color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                    }
                }

                // 左下角价格胶囊
                if (art.priceTotal != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Ink60)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text("¥${art.priceTotal}", color = Color(0xFFFFDFAA), fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                    }
                }

                // 右下角选中勾
                if (selected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        DIcon(DI.Check, OnAccent, size = 12.dp)
                    }
                }
            }

            Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                Text(
                    text = art.title.ifBlank { "未命名" },
                    color = Paper,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val artistLabel = when {
                    art.selfMade -> "自制"
                    art.artistId != null -> state.names.artist(art.artistId)
                    else -> ""
                }
                val sub = listOfNotNull(
                    artistLabel.takeIf { it.isNotBlank() },
                    Dates.datePart(art.receivedAt).takeIf { it != "未记录" },
                ).joinToString(" · ")
                Text(
                    text = sub.ifBlank { "未填画师" },
                    color = Muted,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 右键快捷菜单
        DropdownMenu(
            expanded = contextMenuOpen,
            onDismissRequest = { contextMenuOpen = false },
            modifier = Modifier.background(CardBg),
        ) {
            DropdownMenuItem(
                text = { Text("大图查看 (Space)", color = Paper, fontSize = 12.5.sp) },
                onClick = {
                    contextMenuOpen = false
                    onDoubleClick()
                },
            )
            DropdownMenuItem(
                text = { Text("在资源管理器中显示原图", color = Paper, fontSize = 12.5.sp) },
                onClick = {
                    contextMenuOpen = false
                    val f = primary?.let { state.lib?.image(it) }
                    if (f != null) DesktopOsActions.revealInExplorer(f)
                },
            )
            DropdownMenuItem(
                text = { Text("复制原图到剪贴板", color = Paper, fontSize = 12.5.sp) },
                onClick = {
                    contextMenuOpen = false
                    val f = primary?.let { state.lib?.image(it) }
                    if (f != null && DesktopOsActions.copyImageToClipboard(f)) {
                        state.showToast("已复制原图到剪贴板")
                    }
                },
            )
            DropdownMenuItem(
                text = { Text(if (art.starred) "取消星标" else "设为星标 (S)", color = Paper, fontSize = 12.5.sp) },
                onClick = {
                    contextMenuOpen = false
                    state.toggleStar(art)
                },
            )
            DropdownMenuItem(
                text = { Text("版本管理 (${art.versions.size})", color = Paper, fontSize = 12.5.sp) },
                onClick = {
                    contextMenuOpen = false
                    state.showVersionManagerFor = art.id
                },
            )
            DropdownMenuItem(
                text = { Text("移入回收站", color = Warn, fontSize = 12.5.sp) },
                onClick = {
                    contextMenuOpen = false
                    val targets = if (art.id in state.selectedIds) state.selectedIds.toList() else listOf(art.id)
                    state.showDeleteConfirmFor = targets
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopFilterBar(state: DesktopVaultState) {
    val f = state.filter
    var presets by remember { mutableStateOf(state.prefs.filterPresets) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CardBg)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 世界观
        if (state.tax.worlds.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("世界观", color = Muted, fontSize = 11.5.sp, modifier = Modifier.width(48.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    DChip("全部", f.worldId == null) { state.filter = f.copy(worldId = null) }
                    state.tax.worlds.forEach { w ->
                        DChip(w.name, f.worldId == w.id) {
                            state.filter = f.copy(worldId = if (f.worldId == w.id) null else w.id)
                        }
                    }
                }
            }
        }

        // 归档文件夹
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("归档", color = Muted, fontSize = 11.5.sp, modifier = Modifier.width(48.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                DChip("全部", f.folderId == null) { state.filter = f.copy(folderId = null) }
                DChip("未分类", f.folderId == UNSORTED_FOLDER) {
                    state.filter = f.copy(folderId = if (f.folderId == UNSORTED_FOLDER) null else UNSORTED_FOLDER)
                }
                state.folders.all.forEach { fld ->
                    DChip(fld.name, f.folderId == fld.id) {
                        state.filter = f.copy(folderId = if (f.folderId == fld.id) null else fld.id)
                    }
                }
            }
        }

        // 角色（支持同框/任一）
        if (state.tax.roles.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.width(48.dp)) {
                    Text("角色", color = Muted, fontSize = 11.5.sp)
                    if (f.roleIds.size >= 2) {
                        Text(
                            f.roleMode.short,
                            color = Accent,
                            fontSize = 10.5.sp,
                            modifier = Modifier.clickable { state.filter = f.copy(roleMode = f.roleMode.next()) },
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    state.tax.roles.take(24).forEach { r ->
                        val on = r.id in f.roleIds
                        DChip(r.name, on) {
                            state.filter = f.copy(roleIds = if (on) f.roleIds - r.id else f.roleIds + r.id)
                        }
                    }
                }
            }
        }

        // 高频标签
        val topTags = remember(state.arts, state.tags.all) { tagPool(state.arts, state.tags).take(18) }
        if (topTags.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("标签", color = Muted, fontSize = 11.5.sp, modifier = Modifier.width(48.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    topTags.forEach { (name, cnt) ->
                        val on = name in f.tags
                        DChip("$name ($cnt)", on) {
                            state.filter = f.copy(tags = if (on) f.tags - name else f.tags + name)
                        }
                    }
                }
            }
        }

        // 筛选预设保存与读取
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("预设", color = Muted, fontSize = 11.5.sp, modifier = Modifier.width(48.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                presets.forEach { p ->
                    DChip(p.name, false) {
                        state.filter = FilterPresets.sanitize(p.filter, state.tax, state.tags, state.folders)
                            .withSort(state.filter.sort)
                    }
                }
                if (!f.isEmpty) {
                    DChip("+ 保存当前为预设", true) {
                        val name = FilterPresets.autoName(f, state.tax, state.tags, state.folders)
                        val next = (presets.filterNot { it.name == name } + FilterPreset(name, f)).takeLast(FilterPresets.MAX)
                        presets = next
                        state.prefs.filterPresets = next
                        state.showToast("已保存预设「$name」")
                    }
                }
            }
        }
    }
}
