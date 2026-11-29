package com.yejing.artvault.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import com.yejing.artvault.Art
import com.yejing.artvault.ArtKind
import com.yejing.artvault.Dates
import com.yejing.artvault.Filter
import com.yejing.artvault.FilterPreset
import com.yejing.artvault.FilterPresets
import com.yejing.artvault.Gap
import com.yejing.artvault.KindFilter
import com.yejing.artvault.SYS_NON_ART_DERIVED
import com.yejing.artvault.Sort
import com.yejing.artvault.SortDir
import com.yejing.artvault.SortKey
import com.yejing.artvault.UNSORTED_FOLDER
import com.yejing.artvault.checkForbiddenScanSource
import com.yejing.artvault.counted
import com.yejing.artvault.groupByInitialJvm
import com.yejing.artvault.tagPool
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 计算橡皮筋框选矩形命中的可见稿件 ID 列表（保持网格可见顺序，纯函数便于单测） */
internal fun computeMarqueeHitIds(
    dragRect: Rect,
    cardBounds: Map<String, Rect>,
    orderedVisibleIds: List<String>,
): List<String> {
    if (dragRect.width <= 1f && dragRect.height <= 1f) return emptyList()
    return orderedVisibleIds.filter { id ->
        val r = cardBounds[id] ?: return@filter false
        dragRect.overlaps(r)
    }
}

private sealed interface GridRow {
    data class MonthHeader(val ym: String, val count: Int, val spend: Long) : GridRow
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
    val visibleIds = remember(visibleArts) { visibleArts.map { it.id } }

    // 统计每件条目被关联（入链 + 出链）的总数，在卡片右下角展示关联角标
    val linkCounts = remember(state.arts) {
        val m = HashMap<String, Int>()
        state.arts.forEach { a ->
            if (a.links.isNotEmpty()) m[a.id] = (m[a.id] ?: 0) + a.links.size
            a.links.forEach { l -> m[l.targetId] = (m[l.targetId] ?: 0) + 1 }
        }
        m
    }

    var showFilterPanel by remember { mutableStateOf(false) }
    var showBatchConvertNonArt by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val staggeredState = rememberLazyStaggeredGridState()
    val scope = rememberCoroutineScope()

    val rows = remember(visibleArts, state.filter.sort) {
        val out = ArrayList<GridRow>(visibleArts.size + 24)
        if (state.filter.sort.key == SortKey.Received) {
            val grouped = visibleArts.groupBy { a ->
                val d = Dates.datePart(a.receivedAt)
                if (d.length >= 7 && d[4] == '-') d.substring(0, 7) else "未记录日期"
            }
            grouped.forEach { (ym, list) ->
                val spend = list.mapNotNull { it.priceTotal }.sum()
                out += GridRow.MonthHeader(ym, list.size, spend)
                list.forEach { out += GridRow.Card(it) }
            }
        } else {
            visibleArts.forEach { out += GridRow.Card(it) }
        }
        out
    }

    // 排序/筛选大变化时回到顶部（遵循 AGENTS.md：防止网格锚定旧 key 飞走）
    LaunchedEffect(state.filter.sort, state.nav, state.filter.worldId, state.filter.folderId, state.filter.kind) {
        gridState.scrollToItem(0)
        staggeredState.scrollToItem(0)
    }

    // 橡皮筋拉框（Marquee）状态
    val cardBounds = remember { HashMap<String, Rect>() }
    var containerOrigin by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var marqueeRect by remember { mutableStateOf<Rect?>(null) }
    var autoScrollSpeed by remember { mutableStateOf(0f) }

    LaunchedEffect(autoScrollSpeed, marqueeRect != null) {
        if (marqueeRect != null && autoScrollSpeed != 0f) {
            while (true) {
                if (state.gridViewMode == DesktopGridViewMode.Masonry) {
                    staggeredState.scrollBy(autoScrollSpeed)
                } else {
                    gridState.scrollBy(autoScrollSpeed)
                }
                delay(16)
            }
        }
    }

    Column(modifier.fillMaxSize().background(Ink)) {
        // ── 顶部工作台工具条 ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardBg)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            DTextField(
                value = state.filter.query,
                onValueChange = { q -> state.filter = state.filter.copy(query = q) },
                placeholder = "搜索标题 / 画师 / 角色 / 标签 / 备注 (Ctrl+F)…",
                modifier = Modifier.weight(1f).focusRequester(searchFocusRequester),
            )

            // 稿件类型切换
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                KindFilter.entries.forEach { k ->
                    DChip(
                        text = k.label,
                        selected = state.filter.kind == k,
                        onClick = { state.filter = state.filter.copy(kind = k) },
                    )
                }
            }

            // 顶栏「多选模式」开关（兼顾数位板 / 触控板连续点选）
            DChip(
                text = if (state.selectedIds.size > 1) "多选 (${state.selectedIds.size})" else "多选",
                selected = state.multiSelectMode || state.selectedIds.size > 1,
                onClick = {
                    if (state.multiSelectMode) {
                        state.multiSelectMode = false
                    } else {
                        state.multiSelectMode = true
                    }
                },
            )

            // 高级筛选开关
            val condCount = state.filter.condCount
            DChip(
                text = if (condCount > 0) "筛选 ($condCount)" else "筛选",
                selected = showFilterPanel || condCount > 0,
                onClick = { showFilterPanel = !showFilterPanel },
            )

            // 排序下拉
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
                                    fontSize = 12.5.sp,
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

            // 三种网格视图比例切换（方格 / 全图 / 瀑布流）
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(CHigh)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(8.dp))
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                DesktopGridViewMode.entries.forEach { m ->
                    val active = state.gridViewMode == m
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) CardBg else Color.Transparent)
                            .clickable { state.updateGridViewMode(m) }
                            .padding(horizontal = 7.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        DIcon(m.icon, if (active) Accent else Muted, size = 13.dp, filled = active)
                        Text(m.label, color = if (active) Accent else OnMid, fontSize = 11.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }

            // 列数滑杆
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.width(98.dp)) {
                Text("${state.gridColumns}列", color = Muted, fontSize = 11.sp)
                Slider(
                    value = state.gridColumns.toFloat(),
                    onValueChange = { state.updateGridColumns(it.roundToInt()) },
                    valueRange = 2f..10f,
                    steps = 7,
                    colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                    modifier = Modifier.weight(1f).height(22.dp),
                )
            }

            // 入库与批量扫文件夹双入口
            var importMenu by remember { mutableStateOf(false) }
            Box {
                DButton(
                    text = "入库 ▾",
                    icon = DI.Plus,
                    primary = true,
                    onClick = { importMenu = true },
                )
                DropdownMenu(
                    expanded = importMenu,
                    onDismissRequest = { importMenu = false },
                    modifier = Modifier.background(CardBg),
                ) {
                    DropdownMenuItem(
                        text = { Text("选择图片文件入库…", color = Paper, fontSize = 12.5.sp) },
                        onClick = {
                            importMenu = false
                            val picked = DesktopOsActions.pickImageFiles()
                            if (picked.isNotEmpty()) state.pendingImportFiles = picked
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("批量扫描本地文件夹（含子目录归档）…", color = Accent, fontSize = 12.5.sp) },
                        onClick = {
                            importMenu = false
                            val dir = DesktopOsActions.pickDirectory("选择待扫描导入的图片文件夹")
                            if (dir != null) {
                                val err = checkForbiddenScanSource(dir, state.root)
                                if (err != null) state.showToast(err)
                                else state.pendingScanFolder = dir
                            }
                        },
                    )
                }
            }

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
                text = if (state.inspectorOpen) "检查器" else "展开右侧",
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
                    .padding(horizontal = 14.dp, vertical = 7.dp),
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

        // ── 可折叠高级多维筛选面板（含排除角色、三态排除标签、标签分组折叠、日期与价格区间） ──
        if (showFilterPanel) {
            DesktopFilterBar(state = state)
            Box(Modifier.fillMaxWidth().height(1.dp).background(OutlineSoft))
        }

        // ── 顶部激活筛选摘要与操作提示行 ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val totalSpend = remember(visibleArts) { visibleArts.mapNotNull { it.priceTotal }.sum() }
            Text(
                text = "共 ${visibleArts.size} 件 · 金额 ¥$totalSpend · 支持左键拉框多选、左上角勾选、拖入图片/文件夹入库",
                color = Muted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val lastId = state.prefs.lastCleanedId
            if (lastId != null && visibleArts.any { it.id == lastId }) {
                Text(
                    text = "定位上次修改",
                    color = Accent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            state.selectedIds = linkedSetOf(lastId)
                            state.anchorId = lastId
                            if (state.gridViewMode == DesktopGridViewMode.Masonry) {
                                val idx = visibleArts.indexOfFirst { it.id == lastId }
                                if (idx >= 0) scope.launch { staggeredState.animateScrollToItem(idx) }
                            } else {
                                val idx = rows.indexOfFirst { it is GridRow.Card && it.art.id == lastId }
                                if (idx >= 0) scope.launch { gridState.animateScrollToItem(idx) }
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            if (!state.filter.isEmpty) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "清空筛选",
                    color = Warn,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { state.filter = Filter(sort = state.filter.sort) }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        // ── 中央画布（支持橡皮筋拉框框选 + 悬浮批量动作坞） ──
        if (visibleArts.isEmpty()) {
            DEmptyState(
                title = if (state.arts.isEmpty()) "稿仓还是空的" else "当前条件下没有匹配的条目",
                subtitle = if (state.arts.isEmpty()) "直接把图片或文件夹拖进窗口，或按 Ctrl+V 粘贴图片即可入库" else "试试放宽筛选条件或点击右上角清空筛选",
                actionLabel = if (state.arts.isEmpty()) "扫描文件夹入库" else "清空筛选",
                onAction = {
                    if (state.arts.isEmpty()) {
                        DesktopOsActions.pickDirectory("选择待导入的图片文件夹")?.let { dir ->
                            val err = checkForbiddenScanSource(dir, state.root)
                            if (err != null) state.showToast(err) else state.pendingScanFolder = dir
                        }
                    } else {
                        state.filter = Filter(sort = state.filter.sort)
                    }
                },
            )
        } else {
            val density = LocalDensity.current
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        containerOrigin = coords.positionInWindow()
                        containerSize = coords.size
                    }
                    // 在父层捕获左键拖拽超过 6px 即启动橡皮筋框选（Marquee），短点放行给内部卡片
                    .pointerInput(visibleIds) {
                        val slop = 7f
                        awaitEachGesture {
                            var startPos: Offset? = null
                            var additive = false
                            while (startPos == null) {
                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                if (ev.buttons.isPrimaryPressed && ev.changes.any { it.pressed && !it.previousPressed }) {
                                    startPos = ev.changes.first().position
                                    additive = ev.keyboardModifiers.isCtrlPressed || ev.keyboardModifiers.isShiftPressed || state.multiSelectMode
                                } else if (ev.changes.all { !it.pressed }) {
                                    return@awaitEachGesture
                                }
                            }
                            val origin = startPos!!
                            val baseSel = state.selectedIds
                            var draggingMarquee = false

                            while (true) {
                                val pass = if (draggingMarquee) PointerEventPass.Initial else PointerEventPass.Main
                                val ev = awaitPointerEvent(pass)
                                val ch = ev.changes.firstOrNull() ?: break
                                if (!ch.pressed) {
                                    if (draggingMarquee) {
                                        ch.consume()
                                    } else if (!ch.isConsumed) {
                                        // 点击网格空白区域（卡片未消费）→ 退出多选
                                        val hitAnyCard = cardBounds.values.any { it.contains(ch.position) }
                                        if (!hitAnyCard && !additive && state.selectedIds.size > 1) {
                                            state.clearSelection()
                                        }
                                    }
                                    break
                                }
                                val cur = ch.position
                                if (!draggingMarquee && hypot((cur.x - origin.x).toDouble(), (cur.y - origin.y).toDouble()) > slop) {
                                    draggingMarquee = true
                                }
                                if (draggingMarquee) {
                                    ch.consume()
                                    val rect = Rect(
                                        left = min(origin.x, cur.x),
                                        top = min(origin.y, cur.y),
                                        right = max(origin.x, cur.x),
                                        bottom = max(origin.y, cur.y),
                                    )
                                    marqueeRect = rect
                                    val hits = computeMarqueeHitIds(rect, cardBounds, visibleIds)
                                    state.applyMarqueeSelection(baseSel, hits, additive)

                                    val h = containerSize.height.toFloat()
                                    autoScrollSpeed = when {
                                        cur.y < 36f -> -16f
                                        h > 80f && cur.y > h - 36f -> 16f
                                        else -> 0f
                                    }
                                }
                            }
                            marqueeRect = null
                            autoScrollSpeed = 0f
                        }
                    },
            ) {
                val bottomPad = if (state.selectedIds.size > 1 || state.multiSelectMode) 82.dp else 24.dp

                if (state.gridViewMode == DesktopGridViewMode.Masonry) {
                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(state.gridColumns),
                        state = staggeredState,
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = bottomPad),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalItemSpacing = 10.dp,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(visibleArts, key = { "ms_${it.id}" }) { art ->
                            DesktopArtCard(
                                art = art,
                                state = state,
                                viewMode = DesktopGridViewMode.Masonry,
                                linkCount = linkCounts[art.id] ?: 0,
                                selected = art.id in state.selectedIds,
                                onPositionedInWindow = { pos, sz ->
                                    cardBounds[art.id] = Rect(pos - containerOrigin, sz.toSize())
                                },
                                onDisposed = { cardBounds.remove(art.id) },
                                onSelect = { ctrl, shift -> state.clickArt(art.id, ctrl, shift, visibleArts) },
                                onToggleCheck = { state.toggleSelectSingle(art.id) },
                                onDoubleClick = {
                                    val pIdx = art.versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0)
                                    state.openLightbox(art.id, pIdx)
                                },
                            )
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(state.gridColumns),
                        state = gridState,
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = bottomPad),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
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
                                        Text(
                                            "${row.count} 件" + if (row.spend > 0) " · ¥${row.spend}" else "",
                                            color = Muted,
                                            fontSize = 11.5.sp,
                                        )
                                    }
                                }
                                is GridRow.Card -> {
                                    DesktopArtCard(
                                        art = row.art,
                                        state = state,
                                        viewMode = state.gridViewMode,
                                        linkCount = linkCounts[row.art.id] ?: 0,
                                        selected = row.art.id in state.selectedIds,
                                        onPositionedInWindow = { pos, sz ->
                                            cardBounds[row.art.id] = Rect(pos - containerOrigin, sz.toSize())
                                        },
                                        onDisposed = { cardBounds.remove(row.art.id) },
                                        onSelect = { ctrl, shift -> state.clickArt(row.art.id, ctrl, shift, visibleArts) },
                                        onToggleCheck = { state.toggleSelectSingle(row.art.id) },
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

                // 橡皮筋选框视觉层
                marqueeRect?.let { r ->
                    val wDp = with(density) { r.width.toDp() }
                    val hDp = with(density) { r.height.toDp() }
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
                            .size(wDp, hDp)
                            .background(Accent.copy(alpha = 0.16f))
                            .border(1.5.dp, Accent, RoundedCornerShape(4.dp)),
                    )
                }

                // 底部居中悬浮批量动作坞（已选 ≥ 2 件或开启多选模式时浮出）
                if (state.selectedIds.size > 1 || state.multiSelectMode) {
                    val selList = remember(state.selectedIds) { state.selectedIds.toList() }
                    val selArts = remember(state.selectedIds, state.arts) {
                        state.arts.filter { it.id in state.selectedIds }
                    }
                    val selSpend = remember(selArts) { selArts.mapNotNull { it.priceTotal }.sum() }
                    val hasArtwork = remember(selArts) { selArts.any { it.kind == ArtKind.Artwork } }

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 14.dp, start = 16.dp, end = 16.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(CardBg.copy(alpha = 0.97f))
                            .border(1.5.dp, Accent.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "已选 ${selList.size} 件" + if (selSpend > 0) " · ¥$selSpend" else "",
                            color = Accent,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        if (selList.size >= 2) {
                            DButton("合并版本", icon = DI.Merge, onClick = { state.showMergeDialog = true })
                        }
                        if (selList.isNotEmpty()) {
                            DButton("批量关联", icon = DI.Link, onClick = { state.showLinkDialogFor = selList })
                            if (hasArtwork && state.folders.nonArtFolders.isNotEmpty()) {
                                DButton("转非稿件", onClick = { showBatchConvertNonArt = true })
                            }
                            DButton(
                                "移入回收站",
                                icon = DI.Trash,
                                danger = true,
                                onClick = { state.showDeleteConfirmFor = selList },
                            )
                        }
                        DButton("全选 (${visibleArts.size})", onClick = { state.selectAllVisible() })
                        DButton("退出多选", onClick = { state.clearSelection() })
                    }
                }
            }
        }
    }

    if (showBatchConvertNonArt) {
        val selArtworkIds = remember(state.selectedIds, state.arts) {
            state.arts.filter { it.id in state.selectedIds && it.kind == ArtKind.Artwork }.map { it.id }
        }
        val pricedCount = remember(state.selectedIds, state.arts) {
            state.arts.count { it.id in state.selectedIds && it.kind == ArtKind.Artwork && it.priceTotal != null }
        }
        var targetFid by remember {
            mutableStateOf(state.folders.defaultNonArtFolder(SYS_NON_ART_DERIVED)?.id ?: state.folders.nonArtFolders.firstOrNull()?.id)
        }
        Dialog(onDismissRequest = { showBatchConvertNonArt = false }) {
            Column(
                modifier = Modifier
                    .width(440.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(CardBg)
                    .border(1.dp, Outline, RoundedCornerShape(16.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("批量转为非稿件 (${selArtworkIds.size} 件)", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(
                    buildString {
                        append("保留世界观、角色、标签、备注、时间与双向关联；不再计入约稿花费统计。")
                        if (pricedCount > 0) append("\n注意：其中 $pricedCount 件记有价格，转换后价格将清空（可按 Ctrl+Z 撤销）。")
                    },
                    color = OnMid,
                    fontSize = 12.sp,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.folders.nonArtFolders.forEach { f ->
                        DChip(f.name, selected = targetFid == f.id) { targetFid = f.id }
                    }
                }
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    DButton("取消", onClick = { showBatchConvertNonArt = false })
                    Spacer(Modifier.width(8.dp))
                    DButton("确认转换", primary = true, enabled = targetFid != null, onClick = {
                        val fid = targetFid ?: return@DButton
                        state.batchConvertToNonArt(selArtworkIds, fid)
                        showBatchConvertNonArt = false
                    })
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
    viewMode: DesktopGridViewMode,
    linkCount: Int,
    selected: Boolean,
    onPositionedInWindow: (Offset, IntSize) -> Unit,
    onDisposed: () -> Unit,
    onSelect: (ctrl: Boolean, shift: Boolean) -> Unit,
    onToggleCheck: () -> Unit,
    onDoubleClick: () -> Unit,
) {
    val primary = art.primary
    val thumbFile = remember(primary?.blob, state.lib) {
        primary?.let { v -> state.lib?.thumb(v)?.takeIf { it.isFile } ?: state.lib?.blob(v) }
    }
    val bmp = rememberThumbBitmap(thumbFile)
    var contextMenuOpen by remember { mutableStateOf(false) }
    var hovered by remember { mutableStateOf(false) }
    var lastPrimaryClickMs by remember { mutableStateOf(0L) }

    DisposableEffect(art.id) {
        onDispose { onDisposed() }
    }

    val aspect = remember(primary?.w, primary?.h, viewMode) {
        if (viewMode == DesktopGridViewMode.Masonry && primary != null && primary.w > 0 && primary.h > 0) {
            (primary.w.toFloat() / primary.h.toFloat()).coerceIn(0.45f, 2.2f)
        } else {
            1f
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                onPositionedInWindow(coords.positionInWindow(), coords.size)
            }
            .clip(RoundedCornerShape(10.dp))
            .background(CardBg)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = when {
                    selected -> Accent
                    hovered -> Outline
                    else -> OutlineSoft
                },
                shape = RoundedCornerShape(10.dp),
            )
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .onPointerEvent(PointerEventType.Press) { event ->
                if (event.button == PointerButton.Secondary) {
                    if (art.id !in state.selectedIds) onSelect(false, false)
                    contextMenuOpen = true
                }
            }
            .onPointerEvent(PointerEventType.Release) { event ->
                // 子组件（左上角勾选框 clickable）或父容器（橡皮筋拉框 Marquee）已消费事件时不触发卡片单选
                if (event.button == PointerButton.Primary && event.changes.none { it.isConsumed }) {
                    val ctrl = event.keyboardModifiers.isCtrlPressed
                    val shift = event.keyboardModifiers.isShiftPressed
                    val now = System.currentTimeMillis()
                    if (!ctrl && !shift && !state.multiSelectMode && now - lastPrimaryClickMs in 1..320) {
                        lastPrimaryClickMs = 0L
                        onDoubleClick()
                    } else {
                        lastPrimaryClickMs = now
                        onSelect(ctrl, shift)
                    }
                }
            },
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
                    .background(CHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (primary?.hasAlpha == true && (viewMode != DesktopGridViewMode.Crop || bmp != null)) {
                    CheckerBoard(Modifier.fillMaxSize(), tileDp = 9.dp)
                }
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = art.title,
                        contentScale = if (viewMode == DesktopGridViewMode.Fit) ContentScale.Fit else ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text("加载中", color = Muted, fontSize = 11.sp)
                }

                // 左上角：悬停 / 多选态显示可直接单手点击累加多选的勾选框；常态下显示星标
                val showCheckbox = selected || hovered || state.multiSelectMode
                Row(
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showCheckbox) {
                        DCheckCircle(
                            checked = selected,
                            onClick = onToggleCheck,
                            size = 21.dp,
                        )
                    }
                    if (art.starred) {
                        Box(
                            modifier = Modifier
                                .size(21.dp)
                                .clip(CircleShape)
                                .background(Ink60),
                            contentAlignment = Alignment.Center,
                        ) {
                            DIcon(DI.Star, Amber, size = 11.5.dp, filled = true)
                        }
                    }
                }

                // 右上角：非稿件分类角标 + 多版本角标
                Row(
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (art.kind == ArtKind.NonArt) {
                        val catName = state.folders.byId(art.folderId)?.name ?: "非稿件"
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Ink60)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(catName, color = Mint, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (art.versions.size > 1) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Ink60)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text("${art.versions.size}版", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                // 左下角：价格胶囊（严守 AGENTS.md：0 元也是合法免费稿，用 != null）
                if (art.priceTotal != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Ink60)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            if (art.priceTotal == 0L) "免费" else "¥${art.priceTotal}",
                            color = Color(0xFFFFDFAA),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                // 右下角：双向关联角标（一眼认出服设母图或有衍生关联的稿件）
                if (linkCount > 0) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Ink60)
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        DIcon(DI.Link, Color.White, size = 10.5.dp)
                        Text("$linkCount", color = Color.White, fontSize = 10.sp)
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
                    art.kind == ArtKind.NonArt -> state.folders.byId(art.folderId)?.name ?: "非稿件"
                    art.selfMade -> "自制"
                    art.artistId != null -> state.names.artist(art.artistId)
                    else -> ""
                }
                val dateTxt = Dates.datePart(art.receivedAt).takeIf { it != "未记录" }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = listOfNotNull(
                            artistLabel.takeIf { it.isNotBlank() },
                            dateTxt,
                        ).joinToString(" · ").ifBlank { "未填画师" },
                        color = Muted,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (art.counted && (art.dateGuessed || art.receivedAt.isNullOrBlank())) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(Amber),
                        )
                    }
                }
            }
        }

        // 右键上下文菜单
        DropdownMenu(
            expanded = contextMenuOpen,
            onDismissRequest = { contextMenuOpen = false },
            modifier = Modifier.background(CardBg),
        ) {
            DropdownMenuItem(
                text = { Text("大图灯箱查看 (Space)", color = Paper, fontSize = 12.5.sp) },
                onClick = {
                    contextMenuOpen = false
                    onDoubleClick()
                },
            )
            DropdownMenuItem(
                text = { Text(if (selected) "取消选中此项" else "加入多选", color = Accent, fontSize = 12.5.sp) },
                onClick = {
                    contextMenuOpen = false
                    onToggleCheck()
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
                text = { Text(if (art.starred) "取消星标 (S)" else "设为星标 (S)", color = Paper, fontSize = 12.5.sp) },
                onClick = {
                    contextMenuOpen = false
                    state.toggleStar(art)
                },
            )
            DropdownMenuItem(
                text = { Text("管理版本 (${art.versions.size})…", color = Paper, fontSize = 12.5.sp) },
                onClick = {
                    contextMenuOpen = false
                    state.showVersionManagerFor = art.id
                },
            )
            DropdownMenuItem(
                text = { Text("添加关联…", color = Paper, fontSize = 12.5.sp) },
                onClick = {
                    contextMenuOpen = false
                    val targets = if (art.id in state.selectedIds) state.selectedIds.toList() else listOf(art.id)
                    state.showLinkDialogFor = targets
                },
            )
            DropdownMenuItem(
                text = { Text("移入回收站 (Del)", color = Warn, fontSize = 12.5.sp) },
                onClick = {
                    contextMenuOpen = false
                    val targets = if (art.id in state.selectedIds) state.selectedIds.toList() else listOf(art.id)
                    state.showDeleteConfirmFor = targets
                },
            )
        }
    }
}

// ── 高级筛选面板（对齐 App FilterSheet：排除角色/排除标签/标签分组折叠/日期日历/价格区间） ──

@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun DesktopFilterBar(state: DesktopVaultState) {
    val f = state.filter
    var presets by remember { mutableStateOf(state.prefs.filterPresets) }
    var roleExcludeTapMode by remember { mutableStateOf(false) }
    var collapsedTagGroups by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pickingDateBound by remember { mutableStateOf<Boolean?>(null) } // true=from, false=to

    var minPriceStr by remember(f.priceMin) { mutableStateOf(f.priceMin?.toString().orEmpty()) }
    var maxPriceStr by remember(f.priceMax) { mutableStateOf(f.priceMax?.toString().orEmpty()) }

    val tagCounts = remember(state.arts, state.tags.all) { tagPool(state.arts, state.tags).toMap() }
    val groupedTags = remember(state.tags.all, state.tags.groups, tagCounts) {
        if (state.tags.groups.isNotEmpty()) {
            val byGid = state.tags.all.groupBy { it.groupId }
            buildList {
                state.tags.groups.forEach { g ->
                    val list = byGid[g.id].orEmpty().sortedByDescending { tagCounts[it.name] ?: 0 }
                    if (list.isNotEmpty()) add(Triple("grp:${g.id}", g.name, list))
                }
                val ungrouped = byGid[null].orEmpty().sortedByDescending { tagCounts[it.name] ?: 0 }
                if (ungrouped.isNotEmpty()) add(Triple("grp:__ungrouped__", "未分组", ungrouped))
            }
        } else {
            val top = state.tags.all.sortedByDescending { tagCounts[it.name] ?: 0 }
            if (top.size <= 28) {
                if (top.isEmpty()) emptyList() else listOf(Triple("all", "全部标签", top))
            } else {
                groupByInitialJvm(top) { it.name }.map { (ltr, list) -> Triple("ltr:$ltr", ltr, list) }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(270.dp)
            .background(CardBg)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 世界观
            if (state.tax.worlds.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("世界观", color = Muted, fontSize = 11.5.sp, modifier = Modifier.width(64.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        DChip("不限", f.worldId == null) { state.filter = f.copy(worldId = null) }
                        state.tax.worlds.forEach { w ->
                            DChip(w.name, f.worldId == w.id) {
                                state.filter = f.copy(worldId = if (f.worldId == w.id) null else w.id)
                            }
                        }
                    }
                }
            }

            // 归档文件夹（点一次包含，再点排除，第三次清空；或 Alt+点直接排除）
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("归档目录", color = Muted, fontSize = 11.5.sp, modifier = Modifier.width(64.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    DChip("不限", f.folderId == null && f.excludedFolderIds.isEmpty()) {
                        state.filter = f.copy(folderId = null, excludedFolderIds = emptySet())
                    }
                    val allFlds = listOf(UNSORTED_FOLDER to "未分类") + state.folders.all.map { it.id to it.name }
                    allFlds.forEach { (fid, fname) ->
                        val inc = f.folderId == fid
                        val exc = fid in f.excludedFolderIds
                        DChip(
                            text = if (exc) "不含 $fname" else fname,
                            selected = inc,
                            excluded = exc,
                        ) {
                            state.filter = when {
                                inc -> f.copy(folderId = null, excludedFolderIds = f.excludedFolderIds + fid)
                                exc -> f.copy(excludedFolderIds = f.excludedFolderIds - fid)
                                else -> f.copy(folderId = fid, excludedFolderIds = f.excludedFolderIds - fid)
                            }
                        }
                    }
                }
            }

            // 角色（支持同框/任一 + 包含/排除模式切换）
            if (state.tax.roles.isNotEmpty()) {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(Modifier.width(64.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("角色", color = Muted, fontSize = 11.5.sp)
                        DChip(if (roleExcludeTapMode) "点选排除" else "点选包含", selected = roleExcludeTapMode, excluded = roleExcludeTapMode) {
                            roleExcludeTapMode = !roleExcludeTapMode
                        }
                        if (f.roleIds.size >= 2) {
                            DChip(f.roleMode.short, true) { state.filter = f.copy(roleMode = f.roleMode.next()) }
                        }
                    }
                    val candidateRoles = if (f.worldId != null) state.tax.rolesOf(f.worldId) else state.tax.roles
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        candidateRoles.forEach { r ->
                            val inc = r.id in f.roleIds
                            val exc = r.id in f.excludedRoleIds
                            DChip(
                                text = if (exc) "不含 ${r.name}" else r.name,
                                selected = inc,
                                excluded = exc,
                            ) {
                                state.filter = if (roleExcludeTapMode) {
                                    f.copy(
                                        roleIds = f.roleIds - r.id,
                                        excludedRoleIds = if (exc) f.excludedRoleIds - r.id else f.excludedRoleIds + r.id,
                                    )
                                } else {
                                    f.copy(
                                        roleIds = if (inc) f.roleIds - r.id else f.roleIds + r.id,
                                        excludedRoleIds = f.excludedRoleIds - r.id,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 标签（支持分组折叠 + 三态切换：不限 → 包含 → 排除 → 不限）
            if (groupedTags.isNotEmpty()) {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(Modifier.width(64.dp)) {
                        Text("标签", color = Muted, fontSize = 11.5.sp)
                        Text("点2次排除", color = Muted, fontSize = 9.5.sp)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        groupedTags.forEach { (gKey, gTitle, tList) ->
                            val collapsed = gKey in collapsedTagGroups
                            val activeInGrp = tList.count { it.name in f.tags || it.name in f.excludedTags }
                            if (groupedTags.size > 1 || state.tags.groups.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            collapsedTagGroups = if (collapsed) collapsedTagGroups - gKey else collapsedTagGroups + gKey
                                        }
                                        .padding(vertical = 2.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(if (collapsed) "▸" else "▾", color = Muted, fontSize = 10.5.sp)
                                    Spacer(Modifier.width(4.dp))
                                    Text(gTitle, color = Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.width(5.dp))
                                    Text("${tList.size}", color = Muted, fontSize = 10.5.sp)
                                    if (activeInGrp > 0) {
                                        Spacer(Modifier.width(6.dp))
                                        Text("已选 $activeInGrp", color = Accent, fontSize = 10.sp)
                                    }
                                }
                            }
                            if (!collapsed) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    tList.forEach { t ->
                                        val cnt = tagCounts[t.name] ?: 0
                                        val inc = t.name in f.tags
                                        val exc = t.name in f.excludedTags
                                        DChip(
                                            text = (if (exc) "不含 #${t.name}" else "#${t.name}") + if (cnt > 0) " ($cnt)" else "",
                                            selected = inc,
                                            excluded = exc,
                                        ) {
                                            state.filter = when {
                                                inc -> f.copy(tags = f.tags - t.name, excludedTags = f.excludedTags + t.name)
                                                exc -> f.copy(excludedTags = f.excludedTags - t.name)
                                                else -> f.copy(tags = f.tags + t.name, excludedTags = f.excludedTags - t.name)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 日期区间 + 价格区间
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("日期/价格", color = Muted, fontSize = 11.5.sp, modifier = Modifier.width(64.dp))
                DChip(f.dateFrom?.let { "自 $it" } ?: "起始日期…", selected = f.dateFrom != null) {
                    pickingDateBound = true
                }
                Text("~", color = Muted, fontSize = 12.sp)
                DChip(f.dateTo?.let { "至 $it" } ?: "截止日期…", selected = f.dateTo != null) {
                    pickingDateBound = false
                }
                if (f.dateFrom != null || f.dateTo != null) {
                    DChip("清日期", false) { state.filter = f.copy(dateFrom = null, dateTo = null) }
                }

                Spacer(Modifier.width(12.dp))
                DTextField(
                    value = minPriceStr,
                    onValueChange = {
                        minPriceStr = it.filter(Char::isDigit)
                        state.filter = state.filter.copy(priceMin = minPriceStr.toLongOrNull())
                    },
                    placeholder = "最低 ¥",
                    modifier = Modifier.width(84.dp),
                )
                Text("~", color = Muted, fontSize = 12.sp)
                DTextField(
                    value = maxPriceStr,
                    onValueChange = {
                        maxPriceStr = it.filter(Char::isDigit)
                        state.filter = state.filter.copy(priceMax = maxPriceStr.toLongOrNull())
                    },
                    placeholder = "最高 ¥",
                    modifier = Modifier.width(84.dp),
                )
            }

            // 筛选预设保存与读取
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("快捷预设", color = Muted, fontSize = 11.5.sp, modifier = Modifier.width(64.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    presets.forEach { p ->
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(CHigh)
                                .border(1.dp, OutlineSoft, RoundedCornerShape(8.dp)),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                p.name,
                                color = Paper,
                                fontSize = 11.5.sp,
                                modifier = Modifier
                                    .clickable {
                                        state.filter = FilterPresets.sanitize(p.filter, state.tax, state.tags, state.folders)
                                            .withSort(state.filter.sort)
                                    }
                                    .padding(start = 9.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            )
                            Text(
                                "×",
                                color = Muted,
                                fontSize = 11.5.sp,
                                modifier = Modifier
                                    .clickable {
                                        val next = presets.filterNot { it.name == p.name }
                                        presets = next
                                        state.prefs.filterPresets = next
                                    }
                                    .padding(end = 7.dp, start = 2.dp),
                            )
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

    pickingDateBound?.let { isFrom ->
        DesktopDateTimeDialog(
            initial = if (isFrom) f.dateFrom else f.dateTo,
            title = if (isFrom) "选择起始日期" else "选择截止日期",
            dateOnly = true,
            onDismiss = { pickingDateBound = null },
            onConfirm = { picked ->
                state.filter = if (isFrom) f.copy(dateFrom = picked) else f.copy(dateTo = picked)
                pickingDateBound = null
            },
        )
    }
}
