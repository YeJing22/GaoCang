package com.yejing.artvault.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import com.yejing.artvault.Art
import com.yejing.artvault.ArtKind
import com.yejing.artvault.Dates
import com.yejing.artvault.Filter
import com.yejing.artvault.FilterPresets
import com.yejing.artvault.GalleryScope
import com.yejing.artvault.organizableGaps
import com.yejing.artvault.KindFilter
import com.yejing.artvault.SYS_NON_ART_DERIVED
import com.yejing.artvault.Sort
import com.yejing.artvault.SortDir
import com.yejing.artvault.SortKey
import com.yejing.artvault.UNSORTED_FOLDER
import com.yejing.artvault.checkForbiddenScanSource
import com.yejing.artvault.counted
import com.yejing.artvault.formatDisplayMoney
import com.yejing.artvault.groupByInitialJvm
import com.yejing.artvault.tagPool
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
private fun FilterTokenPill(text: String, onRemove: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(AccentC)
            .clickable(onClick = onRemove)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(text, color = Accent, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Text("×", color = Accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
    }
}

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
    data class MonthHeader(val ym: String, val count: Int, val spend: Long?) : GridRow
    data class Card(val art: Art) : GridRow
    data class ExpandedGroup(val art: Art) : GridRow
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
fun DesktopGridPane(
    state: DesktopVaultState,
    searchFocusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    controlsInset: Dp = 0.dp,
) {
    val visibleArts = state.filteredArts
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

    val activeTab = state.activeTab
    val showFilterPanel = activeTab.showFilterPanel
    var showBatchConvertNonArt by remember { mutableStateOf(false) }
    var toArtwork by remember { mutableStateOf<List<Art>?>(null) }
    val scroll = activeTab.scroll()
    val gridState = scroll.grid
    val staggeredState = scroll.masonry
    LaunchedEffect(activeTab.focusSearch) {
        if (activeTab.focusSearch) {
            searchFocusRequester.requestFocus()
            activeTab.focusSearch = false
        }
    }

    val rows = remember(visibleArts, state.filter.sort, state.expandVersions) {
        val out = ArrayList<GridRow>(visibleArts.size + 24)
        fun appendArt(a: Art) {
            if (state.expandVersions && a.versions.size > 1) out += GridRow.ExpandedGroup(a)
            else out += GridRow.Card(a)
        }
        if (state.filter.sort.key == SortKey.Received) {
            val grouped = visibleArts.groupBy { a ->
                val d = Dates.datePart(a.receivedAt)
                if (d.length >= 7 && d[4] == '-') d.substring(0, 7) else "未记录日期"
            }
            grouped.forEach { (ym, list) ->
                val spend = list.filter { it.counted }.mapNotNull { it.priceTotal }.takeIf { it.isNotEmpty() }?.sum()
                out += GridRow.MonthHeader(ym, list.size, spend)
                list.forEach { appendArt(it) }
            }
        } else {
            visibleArts.forEach { appendArt(it) }
        }
        out
    }

    // 按 ID 定位，避免月份分隔行、展开的版本和编辑后重新排序造成偏移。
    LaunchedEffect(scroll, scroll.reveal, state.lightboxArtId, state.gridViewMode) {
        val id = scroll.reveal ?: return@LaunchedEffect
        if (state.lightboxArtId != null) return@LaunchedEffect
        val index = visibleIds.indexOf(id)
        if (index >= 0) when (state.gridViewMode) {
            DesktopGridViewMode.Masonry -> {
                val layout = staggeredState.layoutInfo
                val cell = layout.visibleItemsInfo.firstOrNull { it.index == index }
                if (cell == null || cell.offset.y < 0 || cell.offset.y + cell.size.height > layout.viewportEndOffset - layout.afterContentPadding) {
                    staggeredState.scrollToItem(index)
                }
            }
            DesktopGridViewMode.Table -> {
                val layout = scroll.table.layoutInfo
                val cell = layout.visibleItemsInfo.firstOrNull { it.index == index }
                if (cell == null || cell.offset < 0 || cell.offset + cell.size > layout.viewportEndOffset - layout.afterContentPadding) {
                    scroll.table.scrollToItem(index)
                }
            }
            else -> {
                val position = rows.indexOfFirst {
                    (it is GridRow.Card && it.art.id == id) || (it is GridRow.ExpandedGroup && it.art.id == id)
                }
                val layout = gridState.layoutInfo
                val cell = layout.visibleItemsInfo.firstOrNull { it.index == position }
                if (position >= 0 && (cell == null || cell.offset.y < 0 ||
                    cell.offset.y + cell.size.height > layout.viewportEndOffset - layout.afterContentPadding)) {
                    gridState.scrollToItem(position)
                }
            }
        }
        if (scroll.reveal == id) scroll.reveal = null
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

    val headerDensity = LocalDensity.current
    var floatingTopPad by remember { mutableStateOf(98.dp) }

    Box(modifier.fillMaxSize()) {
        // ── 顶部真正悬浮于滚动画布之上的液态玻璃工具胶囊（L2 + zIndex 置顶） ──
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { floatingTopPad = with(headerDensity) { it.height.toDp() + 5.dp } }
                .zIndex(10f),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 940.dp)
                        .fillMaxWidth()
                        .glassSurface(level = 2, shape = RoundedCornerShape(999.dp), elevation = 14.dp)
                        .padding(start = 14.dp, end = 7.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    DIcon(DI.Search, Muted, size = 15.dp)

                    // 搜索框内嵌筛选令牌（类型 / 角色 / 标签 / 文件夹）+ 无框透明搜索输入
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                    if (state.filter.hasExplicitKind) {
                        FilterTokenPill(state.filter.kind.label) { state.filter = state.filter.chooseKind(null) }
                    }
                    state.filter.artistId?.let { id ->
                        FilterTokenPill(if (id == com.yejing.artvault.SELF_MADE_ARTIST) "自制" else state.artists.byId(id)?.name ?: "画师档案缺失") {
                            state.filter = state.filter.copy(artistId = null)
                        }
                    }
                    if (state.filter.starredOnly) FilterTokenPill("只看星标") { state.filter = state.filter.copy(starredOnly = false) }
                    if (state.filter.requireAnyPet || state.filter.excludePets) {
                        FilterTokenPill(if (state.filter.requireAnyPet) "含任意附属" else "不含附属") {
                            state.filter = state.filter.copy(requireAnyPet = false, excludePets = false)
                        }
                    }
                    state.filter.excludedFolderIds.forEach { id ->
                        FilterTokenPill("排除 " + (state.folders.byId(id)?.name ?: "未分类")) {
                            state.filter = state.filter.copy(excludedFolderIds = state.filter.excludedFolderIds - id)
                        }
                    }
                        state.filter.folderId?.let { fid ->
                            val fn = if (fid == UNSORTED_FOLDER) "未分类" else state.folders.byId(fid)?.name ?: "归档"
                            FilterTokenPill("📁 $fn") { state.filter = state.filter.copy(folderId = null) }
                        }
                        state.filter.worldId?.let { wid ->
                            val wn = state.tax.worldName(wid) ?: "世界观"
                            FilterTokenPill(wn) { state.filter = state.filter.copy(worldId = null) }
                        }
                        state.filter.roleIds.take(2).forEach { rid ->
                            val rn = state.tax.roleName(rid) ?: "角色"
                            FilterTokenPill("@$rn") { state.filter = state.filter.copy(roleIds = state.filter.roleIds - rid) }
                        }
                        state.filter.tags.take(2).forEach { t ->
                            FilterTokenPill("#$t") { state.filter = state.filter.copy(tags = state.filter.tags - t) }
                        }

                        var searchFocused by remember { mutableStateOf(false) }
                        DisposableEffect(Unit) {
                            onDispose {
                                if (searchFocused) {
                                    DesktopTextFocusTracker.activeCount = (DesktopTextFocusTracker.activeCount - 1).coerceAtLeast(0)
                                }
                            }
                        }
                        Box(
                            modifier = Modifier.widthIn(min = 140.dp).weight(1f, fill = false),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (state.filter.query.isEmpty()) {
                                Text(
                                    "搜索标题、画师、标签 (${visibleArts.size}件)…",
                                    color = Muted,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = state.filter.query,
                                onValueChange = { q -> state.filter = state.filter.copy(query = q) },
                                singleLine = true,
                                textStyle = TextStyle(color = Paper, fontSize = 12.5.sp),
                                cursorBrush = SolidColor(Accent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(searchFocusRequester)
                                    .onFocusChanged { st ->
                                        if (st.isFocused != searchFocused) {
                                            searchFocused = st.isFocused
                                            if (st.isFocused) DesktopTextFocusTracker.activeCount++
                                            else DesktopTextFocusTracker.activeCount = (DesktopTextFocusTracker.activeCount - 1).coerceAtLeast(0)
                                        }
                                    },
                            )
                        }
                    }

                    if (!state.filter.isEmpty) {
                        DIconButton(
                            icon = DI.Close,
                            tint = Muted,
                            size = 24.dp,
                            iconSize = 12.dp,
                            onClick = { state.filter = Filter(sort = state.filter.sort) },
                        )
                    }

                    // 筛选面板展开钮
                    val condCount = state.filter.condCount
                    DIconButton(
                        icon = DI.Filter,
                        tint = if (showFilterPanel || condCount > 0) Accent else OnMid,
                        bg = if (showFilterPanel || condCount > 0) AccentC else Color.Transparent,
                        size = 28.dp,
                        iconSize = 14.5.dp,
                        onClick = { activeTab.showFilterPanel = !activeTab.showFilterPanel },
                    )

                    // 四视图图标分段胶囊（方格 / 全图 / 瀑布流 / 表格）
                    GlassSegmented(
                        labels = listOf("", "", "", ""),
                        icons = DesktopGridViewMode.entries.map { it.icon },
                        selectedIndex = DesktopGridViewMode.entries.indexOf(state.gridViewMode),
                        onSelect = { state.updateGridViewMode(DesktopGridViewMode.entries[it]) },
                    )

                    // 排序下拉
                    var sortMenu by remember { mutableStateOf(false) }
                    Box {
                        DChip(
                            text = state.filter.sort.short,
                            selected = false,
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

                    // 主操作：入库
                    var importMenu by remember { mutableStateOf(false) }
                    Box {
                        DButton(
                            text = "入库",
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
                                    if (picked.isNotEmpty()) state.beginImport(picked)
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

                    // 一级直达按钮：展开/收起右侧检查器（不再折叠在二级菜单里）
                    DIconButton(
                        icon = DI.SidebarCollapse,
                        bg = if (state.inspectorOpen) AccentC else CHigh,
                        tint = if (state.inspectorOpen) Accent else OnMid,
                        size = 28.dp,
                        iconSize = 15.dp,
                        onClick = { state.toggleInspector() },
                    )

                    // 次要收纳菜单（⋯）：类型 / 列数 +/- 兜底 / 多选模式 / 撤销重做 / 隐藏金额
                    var moreMenu by remember { mutableStateOf(false) }
                    Box {
                        DIconButton(
                            icon = DI.More,
                            tint = OnMid,
                            size = 28.dp,
                            iconSize = 15.dp,
                            onClick = { moreMenu = true },
                        )
                        DropdownMenu(
                            expanded = moreMenu,
                            onDismissRequest = { moreMenu = false },
                            modifier = Modifier.background(CardBg),
                        ) {
                        if (state.nav != DesktopNav.ToClean) {
                            DropdownMenuItem(
                                text = { Text("跟随当前视角", color = if (!state.filter.hasExplicitKind) Accent else Paper, fontSize = 12.sp) },
                                onClick = { moreMenu = false; state.filter = state.filter.chooseKind(null) },
                            )
                            KindFilter.entries.forEach { k ->
                                val chosen = state.filter.hasExplicitKind && state.filter.kind == k
                                DropdownMenuItem(
                                    text = { Text("类型 · ${k.label}${if (chosen) " ✓" else ""}", color = if (chosen) Accent else Paper, fontSize = 12.sp) },
                                    onClick = { moreMenu = false; state.filter = state.filter.chooseKind(k) },
                                )
                            }
                        }
                            if (state.gridViewMode != DesktopGridViewMode.Table) {
                                DropdownMenuItem(
                                    text = { Text("网格放大 / 减少列数 (${state.gridColumns} → ${(state.gridColumns - 1).coerceAtLeast(2)} 列)", color = Paper, fontSize = 12.sp) },
                                    onClick = { state.updateGridColumns(state.gridColumns - 1, showHud = true) },
                                )
                                DropdownMenuItem(
                                    text = { Text("网格缩小 / 增加列数 (${state.gridColumns} → ${(state.gridColumns + 1).coerceAtMost(10)} 列)", color = Paper, fontSize = 12.sp) },
                                    onClick = { state.updateGridColumns(state.gridColumns + 1, showHud = true) },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "显示多版本胶片条 (≤6列)${if (state.showFilmstrip) " ✓" else ""}",
                                            color = if (state.showFilmstrip) Accent else Paper,
                                            fontSize = 12.sp,
                                        )
                                    },
                                    onClick = { state.toggleShowFilmstrip() },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "摊开多版本槽位${if (state.expandVersions) " ✓" else ""}",
                                            color = if (state.expandVersions) Accent else Paper,
                                            fontSize = 12.sp,
                                        )
                                    },
                                    onClick = {
                                        moreMenu = false
                                        state.toggleExpandVersions()
                                        if (state.expandVersions && state.gridViewMode == DesktopGridViewMode.Masonry) {
                                            state.updateGridViewMode(DesktopGridViewMode.Fit)
                                        }
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(if (state.isMultiSelectLocked) "退出多选模式…" else "开启多选模式", color = Paper, fontSize = 12.sp) },
                                onClick = {
                                    moreMenu = false
                                    if (state.isMultiSelectLocked) state.requestExitMultiSelect()
                                    else state.enterMultiSelectMode()
                                },
                            )
                            val lastId = state.prefs.lastCleanedId
                            if (lastId != null && visibleArts.any { it.id == lastId }) {
                                DropdownMenuItem(
                                    text = { Text("定位上次修改的稿件", color = Accent, fontSize = 12.sp) },
                                    onClick = {
                                        moreMenu = false
                                        state.focusArtIfUnlocked(lastId)
                                        scroll.reveal = lastId
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("撤销 (Ctrl+Z)", color = if (state.undoHistory.any { it.done }) Paper else Muted, fontSize = 12.sp) },
                                onClick = { moreMenu = false; state.undoLatest() },
                            )
                            DropdownMenuItem(
                                text = { Text("重做 (Ctrl+Y)", color = if (state.undoHistory.any { !it.done }) Paper else Muted, fontSize = 12.sp) },
                                onClick = { moreMenu = false; state.redoLatest() },
                            )
                            DropdownMenuItem(
                                text = { Text(if (state.hidePrices) "显示金额 (关闭防窥)" else "隐藏全部金额 (¥****)", color = Amber, fontSize = 12.sp) },
                                onClick = { moreMenu = false; state.toggleHidePrices() },
                            )
                            DropdownMenuItem(
                                text = { Text(if (state.inspectorOpen) "隐藏右侧检查器 (I)" else "展开右侧检查器 (I)", color = Paper, fontSize = 12.sp) },
                                onClick = { moreMenu = false; state.toggleInspector() },
                            )
                        }
                    }
                }
            }

            Column(Modifier.fillMaxWidth().padding(end = controlsInset)) {
                // ── 待整理缺口快捷条 ──
                if (state.nav == DesktopNav.Gallery) GalleryScopeLine(state, visibleArts.size)
                if (state.nav == DesktopNav.ToClean) {
                    val available = state.gapScope.organizableGaps()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                            .background(Ink.copy(alpha = 0.96f), RoundedCornerShape(10.dp))
                            .horizontalScroll(rememberScrollState()).padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DChip(
                            text = if (state.gapScope == ArtKind.NonArt) "副库 · 全部缺口" else "稿件 · 全部缺口",
                            selected = state.filter.gaps.isEmpty() || state.filter.gaps == available,
                            onClick = { state.filter = state.filter.copy(gaps = emptySet()) },
                        )
                        available.forEach { gap ->
                            val on = gap in state.filter.gaps
                            DChip(
                                text = gap.label,
                                selected = on,
                                onClick = {
                                    val next = if (state.filter.gaps == available) setOf(gap) else if (on) state.filter.gaps - gap else state.filter.gaps + gap
                                    state.filter = state.filter.copy(gaps = next)
                                },
                            )
                        }
                    }
                }

                // ── 可折叠高级多维筛选面板 ──
                if (showFilterPanel) {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).glassSurface(level = 2, shape = RoundedCornerShape(14.dp), elevation = 10.dp)) {
                        androidx.compose.runtime.key(state.activeTabId) { DesktopFilterBar(state = state) }
                    }
                }
            }
        }

        // ── 中央全高画布（滚动时彩色稿件直接从悬浮玻璃工具胶囊底下穿过） ──
        if (visibleArts.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(top = floatingTopPad, end = controlsInset)) {
                DEmptyState(
                    title = if (state.arts.isEmpty()) "稿仓还是空的" else "当前条件下没有匹配的条目",
                    subtitle = if (state.arts.isEmpty()) "直接把图片或文件夹拖进窗口，或按 Ctrl+V 粘贴图片即可入库" else if (state.filter.isEmpty) "当前视角下暂时没有作品" else "试试放宽筛选条件或清空筛选",
                    actionLabel = if (state.arts.isEmpty())  "扫描文件夹入库" else if (state.filter.isEmpty) "查看全部" else "清空筛选",
                    onAction = {
                        if (state.arts.isEmpty()) {
                            DesktopOsActions.pickDirectory("选择待导入的图片文件夹")?.let { dir ->
                                val err = checkForbiddenScanSource(dir, state.root)
                                if (err != null) state.showToast(err) else state.pendingScanFolder = dir
                            }
                        } else {
                            if (state.filter.isEmpty) state.switchScope(GalleryScope.All)
                            else state.filter = Filter(sort = state.filter.sort)
                        }
                    },
                )
            }
        } else {
            val density = LocalDensity.current
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coords ->
                        containerOrigin = coords.positionInWindow()
                        containerSize = coords.size
                    }
                    // Ctrl + 滚轮缩放网格列数（Initial 阶段提前拦截并消费滚轮，绝不让下方画布随之滚动）
                    .onPointerEvent(PointerEventType.Scroll, pass = PointerEventPass.Initial) { ev ->
                        if (ev.keyboardModifiers.isCtrlPressed && state.gridViewMode != DesktopGridViewMode.Table) {
                            val dy = ev.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                            if (dy != 0f) {
                                ev.changes.forEach { it.consume() }
                                val step = if (dy > 0f) 1 else -1
                                state.updateGridColumns(state.gridColumns + step, showHud = true)
                            }
                        }
                    }
                    // 智能手势分流：
                    // 0) 右侧 26dp 滚动条区域：直接放行，绝不与拖拽滚动条抢手势；
                    // 1) Alt + 拖拽：让位给系统原生 AWT DragSource，直接把原图文件拖到微信/QQ/PS；
                    // 2) 在卡片上按下并拖动 >7px：启动 Pixcall 跨栏拖拽归档（拖到左侧资源树即归类）；
                    // 3) 在卡片空白间隙按下并拖动 >7px：启动橡皮筋拉框多选（Marquee）；
                    // 4) 轻点 (<7px)：不消费，交给卡片自身响应单选 / 悬停勾选 / 双击灯箱。
                    .pointerInput(visibleIds, state.gridViewMode) {
                        if (state.gridViewMode == DesktopGridViewMode.Table) return@pointerInput
                        val slop = 7f
                        val scrollbarGutterPx = with(density) { 26.dp.toPx() }
                        awaitEachGesture {
                            var startPos: Offset? = null
                            var additive = false
                            while (startPos == null) {
                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                if (ev.buttons.isPrimaryPressed && ev.changes.any { it.pressed && !it.previousPressed }) {
                                    if (ev.keyboardModifiers.isAltPressed) return@awaitEachGesture
                                    val pos = ev.changes.first().position
                                    if (pos.x >= size.width - scrollbarGutterPx) return@awaitEachGesture
                                    startPos = pos
                                    additive = ev.keyboardModifiers.isCtrlPressed || ev.keyboardModifiers.isShiftPressed || state.isMultiSelectLocked
                                } else if (ev.changes.all { !it.pressed }) {
                                    return@awaitEachGesture
                                }
                            }
                            val origin = startPos
                            val hitCardId = cardBounds.entries.firstOrNull { it.value.contains(origin) }?.key
                            val baseSel = state.selectedIds
                            var draggingMarquee = false
                            var draggingCards = false

                            while (true) {
                                val pass = if (draggingMarquee || draggingCards) PointerEventPass.Initial else PointerEventPass.Main
                                val ev = awaitPointerEvent(pass)
                                val ch = ev.changes.firstOrNull() ?: break
                                if (!ch.pressed) {
                                    when {
                                        draggingCards -> {
                                            ch.consume()
                                            state.finishInternalCardDrag()
                                        }
                                        draggingMarquee -> {
                                            ch.consume()
                                        }
                                        !ch.isConsumed -> {
                                            val hitAnyCard = cardBounds.values.any { it.contains(ch.position) }
                                            if (!hitAnyCard && !additive && state.selectedIds.size > 1) {
                                                state.clearSelection()
                                            }
                                        }
                                    }
                                    break
                                }
                                val cur = ch.position
                                val moved = hypot((cur.x - origin.x).toDouble(), (cur.y - origin.y).toDouble()) > slop
                                if (moved && !draggingMarquee && !draggingCards) {
                                    if (hitCardId != null) {
                                        draggingCards = true
                                        state.draggingArtIds = if (hitCardId in state.selectedIds) state.selectedIds else linkedSetOf(hitCardId)
                                    } else {
                                        draggingMarquee = true
                                    }
                                }
                                if (draggingCards) {
                                    ch.consume()
                                    state.dragCursorInWindow = containerOrigin + cur
                                } else if (draggingMarquee) {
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
                            if (state.draggingArtIds.isNotEmpty()) state.draggingArtIds = emptySet()
                        }
                    },
            ) {
                val bottomPad = if (state.selectedIds.size > 1 || state.multiSelectMode) 82.dp else 24.dp

                when (state.gridViewMode) {
                    DesktopGridViewMode.Table -> {
                        Box(Modifier.fillMaxSize().padding(top = floatingTopPad)) {
                            DesktopTableView(
                                state = state,
                                visibleArts = visibleArts,
                                bottomPad = bottomPad,
                            )
                        }
                    }
                    DesktopGridViewMode.Masonry -> {
                        LazyVerticalStaggeredGrid(
                            columns = StaggeredGridCells.Fixed(state.gridColumns),
                            state = staggeredState,
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = floatingTopPad, bottom = bottomPad),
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
                    }
                    else -> {
                        Box(Modifier.fillMaxSize()) {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(state.gridColumns),
                                state = gridState,
                                contentPadding = PaddingValues(start = 12.dp, end = 16.dp, top = floatingTopPad, bottom = bottomPad),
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
                                        is GridRow.ExpandedGroup -> "exp:${row.art.id}"
                                    }
                                },
                                span = { row ->
                                    when (row) {
                                        is GridRow.MonthHeader -> GridItemSpan(maxLineSpan)
                                        is GridRow.Card -> GridItemSpan(1)
                                        is GridRow.ExpandedGroup -> GridItemSpan(maxLineSpan)
                                    }
                                },
                            ) { row ->
                                when (row) {
                                    is GridRow.MonthHeader -> {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 6.dp, bottom = 2.dp)
                                                .glassSurface(level = 1, shape = RoundedCornerShape(10.dp))
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(row.ym, color = Paper, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                "${row.count} 件" + if (row.spend != null) " · ${if (state.hidePrices) "¥****" else "¥${row.spend}"}" else "",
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
                                    is GridRow.ExpandedGroup -> {
                                        DesktopExpandedGroupCard(
                                            art = row.art,
                                            state = state,
                                            columns = state.gridColumns.coerceAtLeast(4),
                                            selected = row.art.id in state.selectedIds,
                                            onSelectArt = { state.clickArt(row.art.id, false, false, visibleArts) },
                                            onOpenVersion = { verIdx ->
                                                state.openLightbox(row.art.id, verIdx)
                                            },
                                        )
                                    }
                                }
                            }
                            }
                            DVerticalScrollbar(
                                state = gridState,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                                    .padding(top = floatingTopPad, bottom = bottomPad, end = 2.dp),
                            )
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

                // 右下角 Ctrl+滚轮缩放列数短暂玻璃提示
                state.zoomToastText?.let { zt ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = 16.dp)
                            .glassSurface(level = 2, shape = RoundedCornerShape(999.dp), elevation = 10.dp)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(zt, color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // 底部居中液态玻璃多选浮坞（L2，精简为最多 5 个动作，次要操作收进 ⋯）
        if (state.selectedIds.size > 1 || state.multiSelectMode) {
            val selList = remember(state.selectedIds) { state.selectedIds.toList() }
            val selArts = remember(state.selectedIds, state.arts) {
                state.arts.filter { it.id in state.selectedIds }
            }
            val selSpend = remember(selArts) { selArts.filter { it.counted }.mapNotNull { it.priceTotal }.takeIf { it.isNotEmpty() }?.sum() }
            val hasArtwork = remember(selArts) { selArts.any { it.kind == ArtKind.Artwork } }
            val hasSubLibrary = selArts.any { !it.counted }
            val hiddenCount = selList.size - visibleArts.count { it.id in state.selectedIds }
            var dockMore by remember { mutableStateOf(false) }

            BoxWithConstraints(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(start = 12.dp, end = controlsInset + 12.dp, bottom = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                val compact = maxWidth < 396.dp
                val wide = maxWidth >= 565.dp
                Row(
                    modifier = Modifier
                        .glassSurface(level = 2, shape = RoundedCornerShape(999.dp), highlighted = true, elevation = 16.dp)
                        .padding(start = 14.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        modifier = Modifier.weight(1f, fill = false), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        text = buildString {
                            append("已选 ${selList.size} 件")
                            if (hiddenCount > 0) append(" · 范围外 $hiddenCount")
                            if (wide && selSpend != null) append(if (state.hidePrices) " · ¥****" else " · ¥$selSpend")
                        },
                        color = Accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (!compact && selList.size == 2) {
                        DButton("对照", icon = DI.Columns, onClick = { state.openDualCompare(selList[0], selList[1]) })
                    }
                    if (!compact && selList.size >= 2) {
                        DButton("合并", icon = DI.Merge, onClick = { state.requestMerge(state.selectedIds) })
                    }
                    if (!compact && selList.isNotEmpty()) {
                        DButton("复制文件", onClick = {
                            state.copyOriginals(selArts)
                        })
                        if (wide) Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(AccentC)
                                .onPointerEvent(PointerEventType.Press) { state.externalDragHandleArmed = true }
                                .onPointerEvent(PointerEventType.Release) { state.externalDragHandleArmed = false }
                                .onPointerEvent(PointerEventType.Exit) {
                                    if (!it.buttons.isPrimaryPressed) state.externalDragHandleArmed = false
                                }
                                .padding(horizontal = 11.dp, vertical = 7.dp),
                        ) {
                            Text("📤 拖出", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Box {
                        DIconButton(DI.More, tint = OnMid, size = 28.dp, iconSize = 15.dp, onClick = { dockMore = true })
                        DropdownMenu(expanded = dockMore, onDismissRequest = { dockMore = false }, modifier = Modifier.background(CardBg)) {
                            DropdownMenuItem(
                                enabled = visibleArts.isNotEmpty(),
                                text = { Text("全选当前 (${visibleArts.size} 件)", color = Paper, fontSize = 12.sp) },
                                onClick = { dockMore = false; state.selectAllVisible() },
                            )
                            if (selList.isNotEmpty()) {
                                if (compact) {
                                    if (selList.size == 2) DropdownMenuItem(
                                        text = { Text("并排对照", color = Paper, fontSize = 12.sp) },
                                        onClick = { dockMore = false; state.openDualCompare(selList[0], selList[1]) },
                                    )
                                    if (selList.size >= 2) DropdownMenuItem(
                                        text = { Text("合并…", color = Paper, fontSize = 12.sp) },
                                        onClick = { dockMore = false; state.requestMerge(state.selectedIds) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("复制原图文件", color = Paper, fontSize = 12.sp) },
                                        onClick = { dockMore = false; state.copyOriginals(selArts) },
                                    )
                                }
                                if (hiddenCount in 1 until selList.size) DropdownMenuItem(
                                    text = { Text("只保留当前可见的选择", color = Paper, fontSize = 12.sp) },
                                    onClick = { dockMore = false; state.keepVisibleSelection() },
                                )
                                val markStar = selArts.any { !it.starred }
                                val markReference = selArts.any { !it.reference }
                                DropdownMenuItem(
                                    text = { Text(if (markStar) "批量设为星标" else "批量取消星标", color = Paper, fontSize = 12.sp) },
                                    onClick = { dockMore = false; state.markSelection(selArts, false, markStar) },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (markReference) "批量设为常用参考" else "批量取消常用参考", color = Paper, fontSize = 12.sp) },
                                    onClick = { dockMore = false; state.markSelection(selArts, true, markReference) },
                                )
                                if (hasSubLibrary) DropdownMenuItem(
                                    text = { Text("批量转为稿件…", color = Paper, fontSize = 12.sp) },
                                    onClick = { dockMore = false; toArtwork = selArts.filterNot { it.counted } },
                                )
                                if (selList.size == 2) {
                                    DropdownMenuItem(
                                        text = { Text("互相关联这 2 件…", color = Accent, fontSize = 12.sp) },
                                        onClick = {
                                            dockMore = false
                                            state.showLinkPairFor = selList[0] to selList[1]
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (selList.size == 2) "关联到其他条目…" else "批量建立双向关联…",
                                            color = Paper,
                                            fontSize = 12.sp,
                                        )
                                    },
                                    onClick = { dockMore = false; state.showLinkDialogFor = selList },
                                )
                                if (hasArtwork && state.folders.nonArtFolders.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("批量转入副库…", color = Paper, fontSize = 12.sp) },
                                        onClick = { dockMore = false; showBatchConvertNonArt = true },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("移入回收站 (${selList.size} 件)", color = Warn, fontSize = 12.sp) },
                                    onClick = { dockMore = false; state.showDeleteConfirmFor = selList },
                                )
                            }
                        }
                    }
                    DButton("退出多选", danger = true, compact = true, onClick = { state.requestExitMultiSelect() })
                }
            }
        }
    }

    toArtwork?.let { selected ->
        ConvertToArtworkDialog(state, selected) { toArtwork = null }
    }
    if (showBatchConvertNonArt) {
        val selArtworks = remember(state.selectedIds, state.arts) {
            state.arts.filter { it.id in state.selectedIds && it.kind == ArtKind.Artwork }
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
                    .glassModalSurface(shape = RoundedCornerShape(16.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("批量转为非稿件 (${selArtworks.size} 件)", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(
                    buildString {
                        append("保留世界观、角色、画师、标签、备注、时间与双向关联；不再计入约稿花费统计。")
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
                        val folder = state.folders.byId(fid) ?: return@DButton
                        state.batchConvertToNonArt(selArtworks, folder)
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
            .clip(RoundedCornerShape(12.dp))
            .background(CHigh)
            .then(
                if (selected) Modifier.border(2.dp, Accent, RoundedCornerShape(12.dp))
                else Modifier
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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspect),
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

            // 左上角：悬停 / 多选态显示勾选框；常态下仅显示星标
            val showCheckbox = selected || hovered || state.multiSelectMode
            Row(
                modifier = Modifier.align(Alignment.TopStart).padding(7.dp),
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

            if (art.isReference(state.references.keys)) {
                Text(if (art.reference) "常用" else "设定", color = OnAccent, fontSize = 10.5.sp, modifier = Modifier
                    .align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(6.dp)).background(Accent)
                    .padding(horizontal = 6.dp, vertical = 2.dp))
            }
            // 右上角：非稿件分类 / 多版本 / 关联角标
            Row(
                modifier = Modifier.align(Alignment.TopEnd).padding(7.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (art.kind == ArtKind.NonArt) {
                    val catName = state.folders.byId(art.folderId)?.name ?: "非稿件"
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Ink60)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(catName, color = Mint, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (art.versions.size > 1) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (hovered) Accent.copy(alpha = 0.92f) else Ink60)
                            .clickable { state.expandedVersionsArtId = art.id }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text("${art.versions.size}版", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    }
                }
                if (linkCount > 0) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Ink60)
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        DIcon(DI.Link, Color.White, size = 10.dp)
                        Text("$linkCount", color = Color.White, fontSize = 10.sp)
                    }
                }
            }

            // 底部多版本胶片条：仅在开启开关、列数 <= 6、且未悬停未选中时显示（与悬停信息条严格互斥）
            val filmVersions = remember(art.versions, primary?.id, state.showFilmstrip, state.gridColumns) {
                if (state.showFilmstrip && state.gridColumns <= 6 && art.versions.size > 1) {
                    art.versions.filter { it.id != primary?.id }.take(4)
                } else emptyList()
            }
            val showFilm = filmVersions.isNotEmpty() && !hovered && !selected
            AnimatedVisibility(
                visible = showFilm,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(6.dp),
            ) {
                val stripKey = remember(filmVersions) { filmVersions.joinToString("|") { it.blob } }
                val stripFiles = remember(filmVersions, state.lib) {
                    val lib = state.lib ?: return@remember emptyList()
                    filmVersions.map { v -> lib.thumb(v).takeIf { it.isFile } ?: lib.image(v) }
                }
                val stripBmp = rememberFilmstripBitmap(stripKey, stripFiles)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(260f / 64f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xB8181512))
                        .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(8.dp))
                        .clickable { state.expandedVersionsArtId = art.id },
                ) {
                    if (stripBmp != null) {
                        Image(
                            bitmap = stripBmp,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            // 底部液态玻璃信息条：常态纯图不遮挡，仅在悬停或选中时渐显（标题 / 画师 / 价格）
            val artistLabel = when {
                art.kind == ArtKind.NonArt -> state.folders.byId(art.folderId)?.name ?: "非稿件"
                art.selfMade -> "自制"
                art.allArtistIds.isNotEmpty() -> state.names.artistsText(art)
                else -> ""
            }
            AnimatedVisibility(
                visible = hovered || selected,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(6.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassSurface(level = 2, shape = RoundedCornerShape(9.dp), elevation = 6.dp)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = art.title.ifBlank { "未命名" },
                        color = Paper,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = artistLabel.ifBlank { Dates.datePart(art.receivedAt) },
                            color = OnMid,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (art.priceTotal != null) {
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = formatDisplayMoney(art.priceTotal, state.hidePrices, zeroLabel = "无偿"),
                                color = if (art.priceTotal == 0L && !state.hidePrices) Mint else Accent,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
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
            if (art.versions.size > 1) {
                DropdownMenuItem(
                    text = { Text("展开全部版本 (${art.versions.size} 版)", color = Accent, fontSize = 12.5.sp) },
                    onClick = {
                        contextMenuOpen = false
                        state.expandedVersionsArtId = art.id
                    },
                )
            }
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
                    state.revealOriginal(primary)
                },
            )
            DropdownMenuItem(
                text = { Text("双图并排对照审稿 (C)", color = Paper, fontSize = 12.5.sp) },
                onClick = {
                    contextMenuOpen = false
                    val sel = state.selectedIds.toList()
                    if (sel.size >= 2) state.openDualCompare(sel[0], sel[1]) else state.openDualCompare(art.id)
                },
            )
            DropdownMenuItem(
                text = { Text("📌 弹出置顶参考贴图小窗", color = Paper, fontSize = 12.5.sp) },
                onClick = {
                    contextMenuOpen = false
                    val pIdx = art.versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0)
                    state.pinArtWindow(art.id, pIdx)
                },
            )
            DropdownMenuItem(
                text = { Text("复制原图文件到剪贴板 (Ctrl+C)", color = Paper, fontSize = 12.5.sp) },
                onClick = {
                    contextMenuOpen = false
                    val targets = if (art.id in state.selectedIds && state.selectedIds.size > 1) {
                        state.arts.filter { it.id in state.selectedIds }
                    } else listOf(art)
                    state.copyOriginals(targets)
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
                text = { Text(if (art.reference) "取消常用参考" else "设为常用参考", color = Paper, fontSize = 12.5.sp) },
                onClick = { contextMenuOpen = false; state.markSelection(listOf(art), true, !art.reference) },
            )
            DropdownMenuItem(
                text = { Text("管理版本 (${art.versions.size})…", color = Paper, fontSize = 12.5.sp) },
                onClick = {
                    contextMenuOpen = false
                    state.showVersionManagerFor = art.id
                },
            )
            if (art.id in state.selectedIds && state.selectedIds.size == 2) {
                DropdownMenuItem(
                    text = { Text("互相关联这 2 件…", color = Accent, fontSize = 12.5.sp) },
                    onClick = {
                        contextMenuOpen = false
                        val two = state.selectedIds.toList()
                        if (two.size == 2) state.showLinkPairFor = two[0] to two[1]
                    },
                )
            }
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
    val presets = remember(state.filterPresets, state.dataRevision) { state.filterPresets.all }
    var savePresetDialog by remember { mutableStateOf(false) }
    var presetNameInput by remember { mutableStateOf("") }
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

    val filterScroll = rememberScrollState()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(286.dp)
            .background(CardBg)
            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(end = 10.dp)
                .verticalScroll(filterScroll),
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

            // 画师、附属角色、标签逻辑和文件夹范围
            GalleryCriteria(state)

            // 角色（支持同框/任一 + 包含/排除模式切换）
            if (state.tax.roles.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("角色", color = Muted, fontSize = 11.5.sp, modifier = Modifier.width(64.dp))
                    Box(Modifier.weight(1f)) {
                        DesktopWorldRolePicker(
                            tax = state.tax, activeWorldId = f.worldId, selectedRoleIds = f.roleIds,
                            excludedRoleIds = f.excludedRoleIds, allowExclusion = true,
                            onConfirm = { state.filter = f.copy(roleIds = it.included, excludedRoleIds = it.excluded) },
                        )
                    }
                    if (f.roleIds.isNotEmpty()) {
                        DChip(f.roleMode.short, true) { state.filter = f.copy(roleMode = f.roleMode.next()) }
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
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        val digits = it.filter(Char::isDigit)
                        if (digits.isNotEmpty() && digits.toLongOrNull() == null) {
                            state.showToast("金额超出范围")
                            return@DTextField
                        }
                        minPriceStr = digits
                        state.filter = state.filter.copy(priceMin = minPriceStr.toLongOrNull())
                    },
                    placeholder = "最低 ¥",
                    modifier = Modifier.width(84.dp),
                )
                Text("~", color = Muted, fontSize = 12.sp)
                DTextField(
                    value = maxPriceStr,
                    onValueChange = {
                        val digits = it.filter(Char::isDigit)
                        if (digits.isNotEmpty() && digits.toLongOrNull() == null) {
                            state.showToast("金额超出范围")
                            return@DTextField
                        }
                        maxPriceStr = digits
                        state.filter = state.filter.copy(priceMax = maxPriceStr.toLongOrNull())
                    },
                    placeholder = "最高 ¥",
                    modifier = Modifier.width(84.dp),
                )
            }

            f.rangeProblem()?.let { Text(it, color = Warn, fontSize = 12.sp) }

            // 高级条件（紧凑摘要 + 独立条件构建弹窗入口）
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("高级条件", color = Muted, fontSize = 11.5.sp, modifier = Modifier.width(64.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    val activeGroups = f.activeRuleGroups
                    activeGroups.sections().forEach { section ->
                        val g = section.group
                        val sum = com.yejing.artvault.FilterRuleEngine.summarizeGroup(g, state.tax, state.tags)
                        DChip("${section.title} · $sum", selected = !g.exclude, excluded = g.exclude) {
                            state.showAdvancedFilterDialog = true
                        }
                    }
                    DChip(
                        text = if (activeGroups.isEmpty()) "＋ 添加高级条件…" else "编辑条件 (${activeGroups.size}组)…",
                        selected = activeGroups.isNotEmpty(),
                    ) {
                        state.showAdvancedFilterDialog = true
                    }
                    if (activeGroups.isNotEmpty()) {
                        DChip("清除高级条件", excluded = true) {
                            state.filter = f.copy(ruleGroups = emptyList())
                        }
                    }
                }
            }

            // 筛选预设保存与读取（随库同步至 meta/filter_presets.json）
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
                                    .clickable { state.applyFilterPreset(p) }
                                    .padding(start = 9.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            )
                            Text(
                                "×",
                                color = Muted,
                                fontSize = 11.5.sp,
                                modifier = Modifier
                                    .clickable { state.deleteFilterPreset(p.name) }
                                    .padding(end = 7.dp, start = 2.dp),
                            )
                        }
                    }
                    if (!f.isEmpty) {
                        DChip("+ 保存当前为预设", true) {
                            presetNameInput = FilterPresets.autoName(f, state.tax, state.tags, state.folders)
                            savePresetDialog = true
                        }
                    }
                }
            }
        }
        DVerticalScrollbar(filterScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }

    if (savePresetDialog) {
        Dialog(onDismissRequest = { savePresetDialog = false }) {
            Column(
                modifier = Modifier
                    .width(400.dp)
                    .glassModalSurface(shape = RoundedCornerShape(16.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("保存筛选预设", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("预设会随库同步至 meta/filter_presets.json，在手机与桌面端共用。", color = Muted, fontSize = 11.5.sp)
                DTextField(
                    value = presetNameInput,
                    onValueChange = { presetNameInput = it },
                    placeholder = "输入预设名称（如：疑似填错价）",
                    modifier = Modifier.fillMaxWidth(),
                    onCommit = {
                        if (presetNameInput.isNotBlank()) {
                            state.saveFilterPreset(presetNameInput, f)
                            savePresetDialog = false
                        }
                    },
                )
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    DButton("取消", onClick = { savePresetDialog = false })
                    Spacer(Modifier.width(8.dp))
                    DButton(
                        text = "保存",
                        primary = true,
                        enabled = presetNameInput.isNotBlank(),
                        onClick = {
                            state.saveFilterPreset(presetNameInput, f)
                            savePresetDialog = false
                        },
                    )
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

/**
 * 桌面端「摊开多版本」分组框：跨整行平铺该槽全部版本，边框四周留足内边距不切文字，
 * 点击任意版本直接进入灯箱定位该版，点击「管理版本」直达版本拆分/管理弹窗。
 */
@Composable
private fun DesktopExpandedGroupCard(
    art: Art,
    state: DesktopVaultState,
    columns: Int,
    selected: Boolean,
    onSelectArt: () -> Unit,
    onOpenVersion: (Int) -> Unit,
) {
    val cols = columns.coerceIn(3, 8)
    val primaryId = art.primary?.id
    val indexedOrdered = remember(art.versions, primaryId) {
        val withIdx = art.versions.mapIndexed { i, v -> i to v }
        val pri = withIdx.firstOrNull { it.second.id == primaryId }
        val rest = withIdx.filter { it.second.id != primaryId }
        if (pri != null) listOf(pri) + rest else withIdx
    }
    val rows = remember(indexedOrdered, cols) { indexedOrdered.chunked(cols) }
    val groupShape = RoundedCornerShape(14.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(groupShape)
            .background(AccentC.copy(alpha = 0.38f))
            .border(if (selected) 2.dp else 1.dp, if (selected) Accent else AccentC2, groupShape)
            .padding(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onSelectArt)
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = art.title.ifBlank { "未命名" },
                color = Paper,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (art.priceTotal != null) {
                Text(
                    text = formatDisplayMoney(art.priceTotal, state.hidePrices, zeroLabel = "无偿"),
                    color = if (art.priceTotal == 0L && !state.hidePrices) Mint else Accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Text(
                text = "${art.versions.size} 版",
                color = Accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(CardBg)
                    .border(1.dp, AccentC2, RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
            Text(
                text = "管理版本",
                color = OnMid,
                fontSize = 11.sp,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(CardBg)
                    .border(1.dp, Outline, RoundedCornerShape(6.dp))
                    .clickable { state.showVersionManagerFor = art.id }
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        Spacer(Modifier.height(10.dp))

        rows.forEachIndexed { rIdx, chunk ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = if (rIdx < rows.lastIndex) 10.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                chunk.forEachIndexed { cIdx, (origIdx, ver) ->
                    val globalPos = rIdx * cols + cIdx
                    val isPri = ver.id == primaryId
                    val verName = ver.label.ifBlank { if (isPri) "主图" else "版本 ${globalPos + 1}" }
                    val thumb = state.lib?.let { lib -> lib.thumb(ver).takeIf { it.isFile } ?: lib.image(ver) }
                    val bmp = rememberThumbBitmap(thumb)
                    val tileShape = RoundedCornerShape(10.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onOpenVersion(origIdx) },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(3f / 4f)
                                .clip(tileShape)
                                .background(CardBg)
                                .border(if (isPri) 1.5.dp else 1.dp, if (isPri) Accent else Outline, tileShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (ver.hasAlpha) CheckerBoard(Modifier.fillMaxSize(), tileDp = 8.dp)
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = verName,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Text(
                                text = if (isPri) "主图" else "${globalPos + 1}",
                                color = if (isPri) OnAccent else Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (isPri) Accent.copy(alpha = 0.92f) else Ink60)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = verName,
                            color = OnMid,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                    }
                }
                repeat(cols - chunk.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * 桌面端全窗口灰底多版本展开浮层：点击卡片右上角 `N版` 徽标或胶片条弹出，
 * 铺开该槽全部版本的缩略图，点任意一版直达灯箱对应版本。
 */
@Composable
fun DesktopVersionExpandOverlay(
    art: Art,
    state: DesktopVaultState,
    onDismiss: () -> Unit,
) {
    val primaryId = art.primary?.id
    val indexedOrdered = remember(art.versions, primaryId) {
        val withIdx = art.versions.mapIndexed { i, v -> i to v }
        val pri = withIdx.firstOrNull { it.second.id == primaryId }
        val rest = withIdx.filter { it.second.id != primaryId }
        if (pri != null) listOf(pri) + rest else withIdx
    }
    val cols = when {
        indexedOrdered.size <= 3 -> indexedOrdered.size.coerceAtLeast(2)
        indexedOrdered.size <= 6 -> 3
        else -> 4
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(40f)
            .background(Color(0xD9141210))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .padding(36.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 960.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xF51E1B18))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                .pointerInput(Unit) { detectTapGestures { /* 拦截防点穿关闭 */ } }
                .padding(20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = art.title.ifBlank { "未命名" },
                        color = Color(0xFFF6F3EE),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "共 ${indexedOrdered.size} 个版本 · 点击任意版本在大图灯箱查看",
                        color = Color(0xFFB5ACA0),
                        fontSize = 12.sp,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(AccentC)
                            .clickable {
                                onDismiss()
                                state.showVersionManagerFor = art.id
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Text("管理 / 拆分版本", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.14f))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Text("收起 (Esc)", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(indexedOrdered.size, key = { indexedOrdered[it].second.id }) { idx ->
                    val (origIdx, ver) = indexedOrdered[idx]
                    val isPri = ver.id == primaryId
                    val verName = ver.label.ifBlank { if (isPri) "主图" else "版本 ${idx + 1}" }
                    val thumb = state.lib?.let { lib -> lib.thumb(ver).takeIf { it.isFile } ?: lib.image(ver) }
                    val bmp = rememberThumbBitmap(thumb)
                    val shape = RoundedCornerShape(12.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                state.openLightbox(art.id, origIdx)
                            },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(3f / 4f)
                                .clip(shape)
                                .background(Color(0xFF282420))
                                .border(if (isPri) 1.5.dp else 1.dp, if (isPri) Accent else Color.White.copy(alpha = 0.16f), shape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (ver.hasAlpha) CheckerBoard(Modifier.fillMaxSize(), tileDp = 10.dp)
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = verName,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Text(
                                text = if (isPri) "主图" else "${idx + 1}",
                                color = if (isPri) OnAccent else Color.White,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(7.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isPri) Accent.copy(alpha = 0.92f) else Ink60)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = verName,
                            color = Color(0xFFEBE4DA),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
