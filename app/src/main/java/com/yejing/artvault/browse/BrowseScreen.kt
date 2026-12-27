package com.yejing.artvault.browse

import com.yejing.artvault.ui.component.ScrollHintStyle
import com.yejing.artvault.ui.component.scrollHint
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yejing.artvault.Space
import com.yejing.artvault.Accent
import com.yejing.artvault.AccentC
import com.yejing.artvault.AccentC2
import com.yejing.artvault.Amber
import com.yejing.artvault.AmberC
import com.yejing.artvault.Art
import com.yejing.artvault.ArtKind
import com.yejing.artvault.CHigh
import com.yejing.artvault.CardBg
import com.yejing.artvault.AppDropdownMenu
import com.yejing.artvault.AppDropdownMenuItem
import com.yejing.artvault.CheckerBoard
import com.yejing.artvault.Dates
import com.yejing.artvault.KindFilter
import com.yejing.artvault.Outline
import com.yejing.artvault.OutlineSoft
import com.yejing.artvault.Muted
import com.yejing.artvault.Filter
import com.yejing.artvault.GalleryScope
import com.yejing.artvault.Gap
import com.yejing.artvault.GlideSpring
import com.yejing.artvault.ReferenceLinkStat
import com.yejing.artvault.rememberAppColorAsState
import com.yejing.artvault.rememberAppFloatAsState
import com.yejing.artvault.Ink
import com.yejing.artvault.Library
import com.yejing.artvault.Mint
import com.yejing.artvault.OnAccent
import com.yejing.artvault.OnMid
import com.yejing.artvault.Paper
import com.yejing.artvault.Sort
import com.yejing.artvault.SortDir
import com.yejing.artvault.SortKey
import com.yejing.artvault.T
import com.yejing.artvault.Taxonomy
import com.yejing.artvault.WarnC
import com.yejing.artvault.toast
import com.yejing.artvault.ui.component.ArtCard
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.JumpLink
import com.yejing.artvault.ui.component.EmptyState
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.GaoActionBar
import com.yejing.artvault.ui.component.ListScrollBar
import com.yejing.artvault.ui.component.RoundIconButton
import com.yejing.artvault.ui.component.ScrollToTopButton
import kotlinx.coroutines.launch

/**
 * 稿库首屏：大标题 + 筛选条固定，网格独立滚动。
 * 网格列数和拖选索引共用同一配置。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BrowseScreen(
    finishedQueue: Boolean,
    searchAnchor: String?,
    onAnchored: () -> Unit,
    completedBatch: Set<String>?,
    onBatchConsumed: () -> Unit,
    presets: List<com.yejing.artvault.FilterPreset>,
    onClearAll: () -> Unit,
    colorId: String?,
    onClearColor: () -> Unit,
    hasBatch: Boolean,
    onReceipt: () -> Unit,
    batchOnly: Boolean,
    onBatch: () -> Unit,
    arts: List<Art>,
    shown: List<Art>,
    lib: Library,
    tax: Taxonomy,
    tags: com.yejing.artvault.TagBook? = null,
    allCount: Int = arts.size,
    demo: Boolean,
    hasPerm: Boolean,
    filter: Filter,
    columns: Int,
    onColumns: (Int) -> Unit = {},
    onFilter: (Filter) -> Unit,
    onOpenFilter: () -> Unit,
    /** 点搜索框：直接进全屏搜索态（输入法立刻弹），不再借道筛选面板 */
    onOpenSearch: () -> Unit,
    onGrant: () -> Unit,
    onPickRoot: () -> Unit,
    onOpen: (Int) -> Unit,
    onAssign: (List<Art>) -> Unit,
    onMerge: (List<Art>) -> Unit,
    onDelete: (List<Art>) -> Unit,
    onBatchLink: ((List<Art>) -> Unit)? = null,
    /** 多选导出：只往「相册」目录复制副本，不动库数据 */
    onExport: (List<Art>) -> Unit,
    onSelectingChange: (Boolean) -> Unit,
    healthNotice: String? = null,
    onCheckVault: () -> Unit = {},
    onHideNotice: () -> Unit = {},
    /**
     * 选稿模式（取字套用 / 关联原稿 / 转为制品）：网格里点哪张就是选哪张。
     *
     * 提示条画在**流式布局里**（标题下方），不做悬浮层 —— 以前是 `align(TopCenter)` 的浮层，
     * 直接盖在「稿库」大标题上，两个文字叠在一起（2026-11-22 用户报的）。
     * 选稿是短暂状态，把内容整体下移一条横幅的代价可以接受。
     */
    pickHint: String? = null,
    onCancelPick: () -> Unit = {},
    /** 最近一次修改/编辑的稿件 id；用于「上次修改」快速定位 */
    lastCleanedId: String? = null,
    /** 最近一次设为星标的稿件 id；用于「最近星标」快速定位 */
    lastStarredId: String? = null,
    /** 当前是否位于稿库 Tab（保活在组合树中时，切到别的 Tab 需关闭本页 BackHandler） */
    isActiveTab: Boolean = true,
    /** 空库快速建库入口：打开本地文件夹批量扫描 */
    onOpenFolderScan: (() -> Unit)? = null,
    /** 点击多版本卡片底部胶片条：原地弹出全屏灰底多版本展开浮层 */
    onExpandVersions: ((Art) -> Unit)? = null,
    /** 摊开版本模式下点击指定版本：打开详情页并定位到该版本 id */
    onOpenVersion: ((String, String) -> Unit)? = null,
    /** 是否全局摊开多版本槽位（由「我的」页面控制） */
    expandVersions: Boolean = false,
    /** 图库首屏四视角：展厅（默认） / 参考 / 副库 / 全部 */
    galleryScope: GalleryScope = GalleryScope.Showcase,
    onGalleryScope: (GalleryScope) -> Unit = {},
    /** 从「主界面 → 副库」快捷跳转「分类 → 文件夹 → 副库」 */
    onOpenSubLibFolders: (() -> Unit)? = null,
    /** 全库「设定图/公式立绘/服设」关联统计（用于参考视角标注来历） */
    referenceLinkStats: Map<String, ReferenceLinkStat> = emptyMap(),
) {
    // 滑动多选的状态归库管：网格必须用它的 gridState，否则库算命中/自动滚时用的是另一份滚动位置。
    // compareSelector 用 id：Art 是 data class，但每次重载都是新实例，靠 equals 也能过；
    // 用 id 是为了「刷新后仍认得同一件」这件事与字段变化解耦。
    val ctx = LocalContext.current
    // 稿库用 LazyColumn：月标头要冻结，而官方 stickyHeader 只支持列表不支持网格。
    // 选择态见下方 Selection（拖动连选由 listDragSelect 提供）。
    val sel = remember(lib.artworksDir) { SelectionState() }
    val color = com.yejing.artvault.VisionColor.swatchById(colorId)
    // 三个视角各自持有独立的 LazyListState：
    // 1) 彻底避免从长列表（稿件/展厅）切到短列表（参考）时第一帧越界、第二帧才回顶导致的闪屏；
    // 2) 切去「参考」拿完设定图再切回「稿件」，停留在刚才翻到的位置不丢失。
    val scopeListStates = remember(lib.artworksDir) {
        GalleryScope.entries.associateWith { androidx.compose.foundation.lazy.LazyListState() }
    }
    val listState = scopeListStates.getValue(galleryScope)
    val backlinkCounts = remember(arts) {
        val m = HashMap<String, Int>()
        arts.forEach { a -> a.links.forEach { l -> m[l.targetId] = (m[l.targetId] ?: 0) + 1 } }
        m
    }
    // 手指还按着在拖选时为 true：这段时间滚动条要被禁掉。
    // 否则第二根手指把列表滚走、拖选那根手指的位置没变，选区就停在原处，看起来是「滚了但没多选」。
    // 用 State 对象而不是 Boolean：拖选时主线程忙，重组会推迟，Boolean 传下去会慢一拍
    val dragActive = remember { mutableStateOf(false) }
    // 滚动条的「可用」是「不在拖选」——之前直接把 dragActive 传下去，语义整个反了：
    // 拖选时滚动条反而能用、松手后反而锁死。这里显式取反，别再靠脑子记。
    val scrollBarEnabled = remember { androidx.compose.runtime.derivedStateOf { !dragActive.value } }
    val scope = rememberCoroutineScope()
    val selecting = sel.active

    // 头部/胶囊/版本数是「当前列表范围」的口径，必须跟着图库视角与类型筛选走
    val scopeArts = remember(arts, filter.kind, filter.explicitKind, galleryScope, referenceLinkStats) {
        if (filter.hasExplicitKind) {
            when (filter.kind) {
                KindFilter.Artwork -> arts.filter { it.kind == ArtKind.Artwork }
                KindFilter.Showcase -> arts.filter { it.kind == ArtKind.Artwork || it.starred }
                KindFilter.NonArt -> arts.filter { it.kind == ArtKind.NonArt }
                KindFilter.All -> arts
            }
        } else {
            when (galleryScope) {
                GalleryScope.Showcase -> arts.filter { it.kind == ArtKind.Artwork || it.starred }
                GalleryScope.Reference -> arts.filter { it.reference || it.id in referenceLinkStats }
                GalleryScope.SubLibrary -> arts.filter { it.kind == ArtKind.NonArt }
                GalleryScope.All -> arts
            }
        }
    }
    // 版本总数与世界观数：筛选开启时实时反映筛选结果（shown），未筛选时保持全库口径
    val versionTotal = remember(shown) { shown.sumOf { it.versions.size } }
    val worldCount = remember(shown, filter.isEmpty, tax.worlds) {
        if (filter.isEmpty) tax.worlds.size else shown.mapNotNull { it.worldId }.toSet().size
    }

    LaunchedEffect(selecting) { onSelectingChange(selecting) }
    // 退出多选时一定要把「正在拖」的标记放掉，否则滚动条会一直是禁用态
    LaunchedEffect(selecting) { if (!selecting) dragActive.value = false }
    // 页面被销毁时一定要把「多选」状态报回去，否则底栏和 FAB 会一直藏着
    DisposableEffect(Unit) { onDispose { onSelectingChange(false) } }
    BackHandler(enabled = isActiveTab && selecting) { sel.clear() }

    // 写了盘回来（合并/赋值/删除）后，选择集里可能已经有不存在的条目。
    // 库自带 reconcile：按 compareSelector 对上，并顺手换成新实例（否则详情页拿到的是旧数据）。
    LaunchedEffect(shown) { sel.reconcile(shown) }
    LaunchedEffect(completedBatch) {
        completedBatch?.let { ids ->
            if (sel.active) {
                val remaining = sel.items.filterNot { it.id in ids }
                if (remaining.isEmpty()) sel.clear() else sel.setAll(remaining)
            }
            onBatchConsumed()
        }
    }

    // P1-4 量测：每次列表内容变化都记一下当前锚点，用来判断「写入后跳回顶部」是哪一种成因
    LaunchedEffect(shown) {
        android.util.Log.d(
            "GaoCangPerf",
            "shown size=${shown.size} first=${listState.firstVisibleItemIndex} off=${listState.firstVisibleItemScrollOffset} selecting=${selecting}",
        )
    }

    // 排序/筛选一变，LazyGrid 会锚定旧 key 导致视图飞到末尾，这里强制回顶。
    // 同时清空选择，否则会选中一堆看不见的稿子。
    var moreMenuOpen by remember { mutableStateOf(false) }
    var pendingJumpId by remember { mutableStateOf<String?>(null) }
    val months = remember(shown, colorId) {
        if (color == null) buildMonths(shown)
        else listOf(MonthBlock("color", "${color.label} · 相似度", shown.size, null, shown))
    }
    val browseRows = remember(months, expandVersions, columns) { buildBrowseRows(months, expandVersions, columns) }
    // 每行是否是当月第一行：第一行自身带 MonthTitleSlot（高度 = MonthHeaderH），无需额外偏移；
    // 非首行跳转时要往下留出 MonthHeaderH + 8dp，避免卡片顶部被冻结月标头遮挡。
    val rowIsMonthFirst = remember(browseRows) { browseRows.map { it.isMonthFirst } }
    val density0 = androidx.compose.ui.platform.LocalDensity.current
    val jumpOffsetPx = remember(density0) { with(density0) { -(MonthHeaderH + 8.dp).roundToPx() } }
    val hasCleaned = remember(lastCleanedId, arts) { lastCleanedId != null && arts.any { it.id == lastCleanedId } }
    val cleanedRowIdx = remember(lastCleanedId, browseRows) {
        lastCleanedId?.let { id -> browseRows.indexOfFirst { it.containsArt(id) } }?.takeIf { it >= 0 }
    }
    val hasStarred = remember(lastStarredId, arts) {
        lastStarredId != null && arts.any { it.id == lastStarredId && it.starred }
    }
    val starredRowIdx = remember(lastStarredId, browseRows) {
        lastStarredId?.let { id -> browseRows.indexOfFirst { it.containsArt(id) } }?.takeIf { it >= 0 }
    }
    LaunchedEffect(filter, colorId, batchOnly, columns) {
        if (pendingJumpId == null && searchAnchor == null) listState.scrollToItem(0)
        sel.clear()
    }
    // 切换顶栏视角时清掉多选态，避免停留在「已选 0 件」的空动作条，同时保留各视角独立滚动位置。
    LaunchedEffect(galleryScope) { sel.clear() }
    LaunchedEffect(galleryScope) {
        sel.clear()
    }
    LaunchedEffect(searchAnchor, browseRows) {
        if (searchAnchor != null) {
            val row = browseRows.indexOfFirst { it.containsArt(searchAnchor) }
            if (row >= 0) listState.scrollToItem(row, if (rowIsMonthFirst[row]) 0 else jumpOffsetPx)
            onAnchored()
        }
    }
    LaunchedEffect(pendingJumpId, browseRows) {
        val target = pendingJumpId ?: return@LaunchedEffect
        val idx = browseRows.indexOfFirst { it.containsArt(target) }
        if (idx >= 0) {
            val offset = if (rowIsMonthFirst.getOrElse(idx) { false }) 0 else jumpOffsetPx
            listState.scrollToItem(idx, offset)
            pendingJumpId = null
        }
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val jumpLastCleaned: (() -> Unit)? = if (hasCleaned) {
        {
            val idx = cleanedRowIdx
            if (idx != null) {
                val offset = if (rowIsMonthFirst.getOrElse(idx) { false }) 0 else jumpOffsetPx
                scope.launch { listState.scrollToItem(idx, offset) }
            } else {
                pendingJumpId = lastCleanedId
                onClearAll()
            }
        }
    } else null
    val jumpLastStarred: (() -> Unit)? = if (hasStarred) {
        {
            val idx = starredRowIdx
            if (idx != null) {
                val offset = if (rowIsMonthFirst.getOrElse(idx) { false }) 0 else jumpOffsetPx
                scope.launch { listState.scrollToItem(idx, offset) }
            } else {
                pendingJumpId = lastStarredId
                onClearAll()
            }
        }
    } else null

    // 动作条浮在网格上方（而不是占 Column 的一行）：
    // 占位会让网格在进出多选时高度变化 30dp 上下，加上底栏同时出现/消失，看起来就是「闪一下」。
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        if (selecting) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (sel.count > 0) "已选 ${sel.count} 件 · ${sel.versionCount} 版" else "已选 0 件",
                        style = T.display,
                        color = Paper,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(Space.xs))
                    Text("多选模式 · 长按后滑动可连续多选", style = T.label, color = Muted)
                }
                RoundIconButton(GI.Close, onClick = { sel.clear() }, background = Color.Transparent)
                Spacer(Modifier.width(Space.xs))
                ChipPill("全选", onClick = { sel.setAll(shown) })
            }
        } else {
            // ── 第一行：无 Logo 纯净搜索框 + 右侧「筛选」 ──
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.s),
            ) {
                Row(
                    Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(21.dp))
                        .background(CHigh)
                        .clickable(onClick = onOpenSearch)
                        .padding(start = 14.dp, end = if (filter.query.isNotBlank()) 8.dp else 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GIcon(GI.Search, Muted, size = 16.dp)
                    Text(
                        filter.query.ifBlank { "找角色、画师、标签" },
                        style = T.bodySm,
                        color = if (filter.query.isNotBlank()) Paper else Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (filter.query.isNotBlank()) {
                        Box(
                            Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable { onFilter(filter.copy(query = "")) },
                            contentAlignment = Alignment.Center,
                        ) {
                            GIcon(GI.Close, Muted, size = 13.dp)
                        }
                    }
                }
                val hasCond = filter.condCount > 0
                Row(
                    Modifier
                        .height(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (hasCond) AccentC else Color.Transparent)
                        .clickable(onClick = onOpenFilter)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    GIcon(GI.Tune, if (hasCond) Accent else Paper, size = 17.dp)
                    Text(
                        if (hasCond) "筛选 ${filter.condCount}" else "筛选",
                        style = T.label,
                        color = if (hasCond) Accent else Paper,
                        fontWeight = if (hasCond) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }

            if (demo) {
                DemoBanner(hasPerm = hasPerm, onGrant = onGrant, onPick = onPickRoot)
            }

            // ── 第二行：极简短细线 Tab（稿件 · 参考 · 展厅）+ 留白 + 列数切换 + 更多 ──
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GalleryScopeTabs(
                    selected = galleryScope,
                    onSelect = { sc ->
                        if (galleryScope != sc) onGalleryScope(sc)
                        else if (!filter.isEmpty || batchOnly || color != null) onClearAll()
                    },
                )
                Spacer(Modifier.weight(1f))
                RoundIconButton(
                    icon = if (columns == 2) GI.Columns2 else GI.Columns3,
                    onClick = { onColumns(if (columns == 2) 3 else 2) },
                    background = Color.Transparent,
                    tint = OnMid,
                    size = 36.dp,
                    iconSize = 18.dp,
                )
                Box {
                    RoundIconButton(
                        icon = GI.More,
                        onClick = { moreMenuOpen = true },
                        background = Color.Transparent,
                        tint = OnMid,
                        size = 36.dp,
                        iconSize = 18.dp,
                    )
                    AppDropdownMenu(
                        expanded = moreMenuOpen,
                        onDismissRequest = { moreMenuOpen = false },
                    ) {
                        if (pickHint == null && shown.isNotEmpty()) {
                            AppDropdownMenuItem(
                                text = { Text("多选整理", style = T.bodySm, color = Paper) },
                                onClick = {
                                    moreMenuOpen = false
                                    sel.active = true
                                },
                            )
                        }
                        if (galleryScope == GalleryScope.SubLibrary && onOpenSubLibFolders != null) {
                            AppDropdownMenuItem(
                                text = { Text("按副库分类查看", style = T.bodySm, color = Accent) },
                                onClick = {
                                    moreMenuOpen = false
                                    onOpenSubLibFolders()
                                },
                            )
                        }
                        if (galleryScope != GalleryScope.Reference || filter.starredOnly) {
                            AppDropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "只看星标",
                                            style = T.bodySm,
                                            color = if (filter.starredOnly) Accent else Paper,
                                        )
                                        if (filter.starredOnly) {
                                            Spacer(Modifier.width(Space.s))
                                            GIcon(GI.Check, Accent, size = 14.dp)
                                        }
                                    }
                                },
                                onClick = {
                                    moreMenuOpen = false
                                    onFilter(filter.copy(starredOnly = !filter.starredOnly))
                                },
                            )
                        }
                        SortKey.entries.forEach { k ->
                            val active = filter.sort.key == k
                            AppDropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            if (active) "排序：${filter.sort.label}" else "按${k.label}排序",
                                            style = T.bodySm,
                                            color = if (active) Accent else OnMid,
                                        )
                                        if (active) {
                                            Spacer(Modifier.width(Space.s))
                                            GIcon(GI.Check, Accent, size = 14.dp)
                                        }
                                    }
                                },
                                onClick = {
                                    moreMenuOpen = false
                                    onFilter(filter.withSort(if (active) filter.sort.flip() else Sort(k)))
                                },
                            )
                        }
                        if (jumpLastCleaned != null) {
                            AppDropdownMenuItem(
                                text = { Text("跳到上次修改", style = T.bodySm, color = OnMid) },
                                onClick = {
                                    moreMenuOpen = false
                                    jumpLastCleaned()
                                },
                            )
                        }
                        if (jumpLastStarred != null) {
                            AppDropdownMenuItem(
                                text = { Text("跳到最近星标", style = T.bodySm, color = OnMid) },
                                onClick = {
                                    moreMenuOpen = false
                                    jumpLastStarred()
                                },
                            )
                        }
                    }
                }
            }
        }

        if (pickHint != null && !selecting) {
            PickBanner(pickHint, onCancelPick)
        }
        if (!selecting && pickHint == null && healthNotice != null && !demo) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 6.dp)
                    .clip(RoundedCornerShape(12.dp)).background(AmberC),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f).clickable(onClick = onCheckVault).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(healthNotice, style = T.bodySm, color = Paper,
                        modifier = Modifier.weight(1f).padding(end = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("去体检 ›", style = T.bodySm, color = Accent)
                }
                Text("关闭", style = T.micro, color = Muted,
                    modifier = Modifier.clickable(onClick = onHideNotice).padding(12.dp))
            }
        }

        // ── 活跃条件/队列提示条：平时无条件时完全不占位，保持首屏清爽 ──
        val hasActiveBar = !selecting && (
            filter.gaps.isNotEmpty() ||
                hasBatch ||
                color != null ||
                filter.starredOnly ||
                filter.condCount > 0
            )
        if (hasActiveBar) {
            val activeScroll = rememberScrollState()
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
                    .scrollHint(activeScroll, style = ScrollHintStyle.EdgeArrows)
                    .horizontalScroll(activeScroll),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (filter.gaps.isNotEmpty()) {
                    ChipPill(
                        "${filter.gaps.singleOrNull()?.label ?: "待整理"} (${shown.size}) ×",
                        selected = true,
                    ) { onFilter(filter.copy(gaps = emptySet())) }
                }
                if (hasBatch) ChipPill("整理这批", selected = batchOnly, onClick = onBatch)
                if (hasBatch && batchOnly) ChipPill("入库明细", onClick = onReceipt)
                if (color != null) ChipPill("${color.label} ×", selected = true, onClick = onClearColor)
                if (filter.hasExplicitKind) {
                    ChipPill("${filter.kind.label} ×", selected = true) {
                        onFilter(filter.copy(kind = KindFilter.Artwork, explicitKind = false))
                    }
                }
                if (filter.starredOnly) {
                    ChipPill("星标 ×", selected = true) { onFilter(filter.copy(starredOnly = false)) }
                }
                if (filter.condCount > 0 || batchOnly || color != null) {
                    ChipPill("清空筛选", onClick = onClearAll)
                }
            }
        }

        if (shown.isEmpty()) {
            EmptyState(
                title = when {
                    finishedQueue -> "本组已完成"
                    filter.gaps.isNotEmpty() -> "当前范围没有待补项"
                    galleryScope == GalleryScope.Reference && filter.isEmpty && color == null && !batchOnly -> "还没有常用参考或设定图"
                    galleryScope == GalleryScope.SubLibrary && filter.isEmpty && color == null && !batchOnly -> "副库还是空的"
                    filter.isEmpty && color == null && !batchOnly -> "这个库还是空的"
                    else -> "没有符合条件的稿件"
                },
                sub = when {
                    finishedQueue -> "所选缺口已全部补齐"
                    galleryScope == GalleryScope.Reference && filter.isEmpty -> "在任意作品详情页点右上角书签即可加入常用参考，关联为设定图/服设的作品也会自动出现在这里"
                    galleryScope == GalleryScope.SubLibrary && filter.isEmpty -> "可将制品、赠图、捏人、设卡等非稿件收纳到这里"
                    arts.isEmpty() -> "从相册选图建档，或扫描本地文件夹批量建库"
                    else -> "可以放宽条件或返回当前视角全部内容"
                },
                action = when {
                    filter.gaps.isNotEmpty() -> "返回原范围"
                    !filter.isEmpty || color != null || batchOnly -> "清空筛选"
                    galleryScope != GalleryScope.Showcase -> "返回展厅"
                    !demo && onOpenFolderScan != null -> "扫描本地文件夹建库"
                    else -> null
                },
                onAction = when {
                    filter.gaps.isNotEmpty() -> ({ onFilter(filter.copy(gaps = emptySet())) })
                    !filter.isEmpty || color != null || batchOnly -> onClearAll
                    galleryScope != GalleryScope.Showcase -> ({ onGalleryScope(GalleryScope.Showcase) })
                    !demo && onOpenFolderScan != null -> onOpenFolderScan
                    else -> null
                },
            )
        } else {
            val indexById = remember(shown) { shown.withIndex().associate { it.value.id to it.index } }

            // 拖选的索引空间：所有行拉平，flat = row * columns + col（跨月份连续；摊开多版本块整行归属同一稿件）
            val rowKeyToIndex = remember(browseRows) {
                browseRows.withIndex().associate { it.value.key to it.index }
            }
            val artAtFlat: (Int) -> Art? = { flat ->
                when (val row = browseRows.getOrNull(flat / columns)) {
                    is BrowseRow.ArtGridRow -> row.arts.getOrNull(flat % columns)
                    is BrowseRow.ExpandedArtGroup -> row.art
                    null -> null
                }
            }

            // 每行属于哪个月。列表里**不再有标头 item**（冻结标头改成浮层原地替换），
            // 所以列表下标 = 行号，这张表的长度就等于行数，气泡与冻结标头都查它。
            val rowMonth = remember(browseRows) { browseRows.map { it.month } }
            val rowMonthIdx by remember(rowMonth, listState) {
                androidx.compose.runtime.derivedStateOf {
                    val last = rowMonth.size - 1
                    if (last < 0) -1 else listState.firstVisibleItemIndex.coerceIn(0, last)
                }
            }

            // 命中换算要的两个像素值（LazyListItemInfo 只给高度，宽度得自己算）
            val density = androidx.compose.ui.platform.LocalDensity.current
            val screenW = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp
            val padLeftPx = with(density) { 16.dp.toPx() }
            val cellWidthPx = with(density) { ((screenW - 32.dp + 12.dp) / columns).toPx() }

            Box(Modifier.fillMaxWidth().weight(1f)) {
                key(galleryScope) {
                val dragMod = if (pickHint == null) {
                    Modifier.listDragSelect(
                        state = listState,
                        cellCount = columns,
                        isRowKey = { k -> (k as? String)?.let { it.startsWith("r:") || it.startsWith("g:") } == true },
                        rowOfKey = { k -> rowKeyToIndex[k as? String] },
                        rowCountOf = { browseRows.size },
                        padLeftPx = padLeftPx,
                        cellWidthPx = cellWidthPx,
                        onStart = { flat ->
                            dragActive.value = true
                            android.util.Log.d("GaoCangGesture", "dragStart")
                            sel.beginDrag(flat) { artAtFlat(it) }
                        },
                        onUpdate = { flat -> sel.dragTo(flat) { artAtFlat(it) } },
                        onStop = {
                            dragActive.value = false
                            android.util.Log.d("GaoCangGesture", "dragStop")
                            sel.endDrag()
                        },
                    )
                } else {
                    Modifier
                }
                LazyColumn(
                    state = listState,
                    // 顶部不再留白：每个月的标题是真实 item，第一个月那份就压在浮层底下
                    // （两者位置、字号完全一致，滚起来是无缝的），多余留白反而让首屏少一行卡
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 0.dp,
                        bottom = com.yejing.artvault.ui.component.bottomBarClearance(navBottom) + 40.dp + navBottom,
                    ),
                    modifier = Modifier
                        .fillMaxSize()
                        .then(dragMod),
                ) {
                    itemsIndexed(
                        browseRows,
                        key = { _, item -> item.key },
                    ) { _, item ->
                        Column {
                            // 每月开头一条真实标题（自带分割线）。
                            if (item.isMonthFirst) MonthTitleSlot(item.month.label, item.month.count, item.month.spend)
                            when (item) {
                                is BrowseRow.ArtGridRow -> {
                                    Row(
                                        Modifier.fillMaxWidth().padding(bottom = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        item.arts.forEach { a ->
                                            Box(Modifier.weight(1f)) {
                                                ArtCard(
                                                    art = a,
                                                    lib = lib,
                                                    selecting = selecting,
                                                    selected = sel.selectedFlag(a.id).value,
                                                    backlinkCount = backlinkCounts[a.id] ?: 0,
                                                    onExpandVersions = onExpandVersions?.let { cb -> { cb(a) } },
                                                    modifier = Modifier.fillMaxWidth(),
                                                    // 长按交给 listDragSelect（它用 detectDragGesturesAfterLongPress 独占），
                                                    // 这里必须 null，否则两边抢 500ms 超时。
                                                    onLongClick = null,
                                                    onClick = {
                                                        if (selecting) sel.toggle(a) else indexById[a.id]?.let(onOpen)
                                                    },
                                                )
                                                if (a.id == lastCleanedId && !selecting) {
                                                    Text(
                                                        "上次修改",
                                                        style = T.micro,
                                                        color = OnAccent,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        modifier = Modifier
                                                            .align(Alignment.TopStart)
                                                            .padding(5.dp)
                                                            .clip(RoundedCornerShape(50))
                                                            .background(Accent.copy(alpha = 0.92f))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                                    )
                                                } else if (galleryScope == GalleryScope.Reference && !selecting) {
                                                    val linked = a.id in referenceLinkStats
                                                    val badge = when {
                                                        a.reference && linked -> "参考 · 设定"
                                                        a.reference -> "参考"
                                                        else -> "设定"
                                                    }
                                                    Text(
                                                        badge,
                                                        style = T.micro,
                                                        color = if (a.reference) Mint else Accent,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        modifier = Modifier
                                                            .align(Alignment.TopStart)
                                                            .padding(5.dp)
                                                            .clip(RoundedCornerShape(50))
                                                            .background(CardBg.copy(alpha = 0.92f))
                                                            .border(0.6.dp, Outline, RoundedCornerShape(50))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                        }
                                        repeat(columns - item.arts.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                                is BrowseRow.ExpandedArtGroup -> {
                                    ExpandedVersionGroupCard(
                                        art = item.art,
                                        columns = columns,
                                        lib = lib,
                                        selecting = selecting,
                                        selected = sel.selectedFlag(item.art.id).value,
                                        isLastCleaned = item.art.id == lastCleanedId && !selecting,
                                        onToggleSelect = { sel.toggle(item.art) },
                                        onOpenDetail = { indexById[item.art.id]?.let(onOpen) },
                                        onOpenVersion = { verId ->
                                            if (onOpenVersion != null) onOpenVersion(item.art.id, verId)
                                            else indexById[item.art.id]?.let(onOpen)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // 冻结月标头：不推、不位移，跨月时文字原地淡入替换（华为相册的做法）。
                // 内容滚到 0..44 这一段会被它整块盖住，所以不需要再算「顶出位移」。
                rowMonth.getOrNull(rowMonthIdx)?.let { MonthHeaderOverlay(it.label, it.count, it.spend) }

                // 右缘滚动条：扣掉底栏高度，否则拖到底时 thumb 会沉到导航面板后面。
                // 先声明 = 画在回顶按钮下面（不会被那颗圆钮挡住）。
                ListScrollBar(
                    state = listState,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(bottom = com.yejing.artvault.ui.component.bottomBarClearance(navBottom) + 20.dp + navBottom),
                    bubbleText = { idx -> rowMonth.getOrNull(idx)?.label.orEmpty() },
                    enabledState = scrollBarEnabled,
                )
                ScrollToTopButton(
                    visible = remember(listState) { androidx.compose.runtime.derivedStateOf { listState.firstVisibleItemIndex > 3 } }.value,
                    // 直接跳，不是模拟滑回去：两千件 animate 会滚好几秒、一路丢帧。
                    // 原生相册也是瞬时归位，不做缓动。
                    onClick = { scope.launch { listState.scrollToItem(0) } },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 20.dp, bottom = com.yejing.artvault.ui.component.bottomBarClearance(navBottom) + 10.dp + navBottom),
                )
                }
            }
        }

    }

    // 这里曾经放过一个「覆盖全列表、拖选时吞掉新手指」的拦截层。已删除：
    // Compose 的命中测试里，同层兄弟只有最上面的那个能进入 hit path，
    // 这个 matchParentSize 的 Box 虽然不消费事件，却把整条路径抢走了 ——
    // 列表、按钮、滚动条全部收不到事件，整页失灵。
    // 结论：不能用覆盖层做「只观察不拦截」，跨节点的手势仲裁只能靠状态传递。

    // 多选时底部换成动作条，替代被隐藏的底部导航 + FAB（浮层，不参与列布局）
    if (selecting) {
        val openPoster = com.yejing.artvault.LocalOpenPoster.current
        SelectionActions(
            targets = sel.items,
            onAssign = { onAssign(sel.items) },
            onMerge = { onMerge(sel.items) },
            onDelete = { onDelete(sel.items) },
            onExport = { if (demo) toast(ctx, "演示库不能导出") else onExport(sel.items) },
            onLink = onBatchLink?.let { cb -> { cb(sel.items) } },
            onPoster = openPoster?.let { cb -> { cb(sel.items, filter) } },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
    }
}

@Composable
internal fun SelectionActions(
    targets: List<Art>,
    onAssign: () -> Unit,
    onMerge: () -> Unit,
    onDelete: () -> Unit,
    onExport: (() -> Unit)? = null,
    onLink: (() -> Unit)? = null,
    onPoster: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // 和底部导航共用同一块底板（BottomNav.kt 的 BarShell），所以进出多选时网格不跳。
    // 以前这里自己画渐变 + fixedHeight 补偿，是为了对齐另一条导航条；现在两边同高，补偿可以删了。
    val convert = com.yejing.artvault.LocalConvertSelection.current
    val batchFlag = com.yejing.artvault.LocalBatchFlag.current
    val allStarred = targets.isNotEmpty() && targets.all { it.starred }
    val allReference = targets.isNotEmpty() && targets.all { it.reference }
    val artworkTargets = targets.filter { it.kind == ArtKind.Artwork }
    val nonArtTargets = targets.filter { it.kind == ArtKind.NonArt }
    GaoActionBar(
        count = targets.size,
        onAssign = onAssign,
        onConvert = if (convert != null && artworkTargets.isNotEmpty()) {
            { convert(com.yejing.artvault.ConvertRequest(artworkTargets, toArtwork = false)) }
        } else null,
        onConvertToArtwork = if (convert != null && nonArtTargets.isNotEmpty()) {
            { convert(com.yejing.artvault.ConvertRequest(nonArtTargets, toArtwork = true)) }
        } else null,
        onMerge = onMerge,
        onExport = onExport,
        onDelete = onDelete,
        onLink = onLink,
        onPoster = onPoster,
        onStar = batchFlag?.let { cb -> { cb(targets, com.yejing.artvault.BatchFlag.Star, !allStarred) } },
        starLabel = if (allStarred) "取消星标" else "设为星标",
        starActive = !allStarred,
        onReference = batchFlag?.let { cb -> { cb(targets, com.yejing.artvault.BatchFlag.Reference, !allReference) } },
        referenceLabel = if (allReference) "移出常用参考" else "设为常用参考",
        referenceActive = !allReference,
        modifier = modifier,
    )
}

@Composable
internal fun ActionButton(
    text: String,
    enabled: Boolean,
    primary: Boolean,
    danger: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .height(46.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(
                when {
                    !enabled -> CardBg
                    primary -> Accent
                    danger -> WarnC
                    else -> CHigh
                }
            )
            .border(
                1.dp,
                when {
                    !enabled -> OutlineSoft
                    primary -> Accent
                    danger -> com.yejing.artvault.Warn.copy(alpha = 0.35f)
                    else -> Outline
                },
                RoundedCornerShape(15.dp),
            )
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = T.body,
            color = when {
                !enabled -> Muted
                primary -> OnAccent
                danger -> com.yejing.artvault.Warn
                else -> Paper
            },
            fontWeight = if (primary && enabled) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun GalleryScopeTabs(
    selected: GalleryScope,
    onSelect: (GalleryScope) -> Unit,
) {
    val entries = GalleryScope.entries
    val selectedIdx = entries.indexOf(selected).coerceAtLeast(0)
    val lefts = remember(entries.size) { androidx.compose.runtime.mutableStateListOf<Float>().apply { repeat(entries.size) { add(0f) } } }
    val widths = remember(entries.size) { androidx.compose.runtime.mutableStateListOf<Float>().apply { repeat(entries.size) { add(0f) } } }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val insetPx = with(density) { 10.dp.toPx() }
    val minBarPx = with(density) { 18.dp.toPx() }

    val targetW = (widths.getOrElse(selectedIdx) { 0f } - insetPx * 2f).coerceAtLeast(minBarPx)
    val targetX = lefts.getOrElse(selectedIdx) { 0f } + (widths.getOrElse(selectedIdx) { 0f } - targetW) / 2f
    val hasMeasured = widths.getOrElse(selectedIdx) { 0f } > 0f

    val animX by rememberAppFloatAsState(targetX, GlideSpring)
    val animW by rememberAppFloatAsState(targetW, GlideSpring)

    Box(Modifier.height(36.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxHeight(),
        ) {
            entries.forEachIndexed { idx, sc ->
                val isSel = idx == selectedIdx
                val textColor by rememberAppColorAsState(if (isSel) Paper else Muted, 160)
                Box(
                    Modifier
                        .onGloballyPositioned { coords ->
                            lefts[idx] = coords.positionInParent().x
                            widths[idx] = coords.size.width.toFloat()
                        }
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelect(sc) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        sc.label,
                        fontSize = 15.sp,
                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                        color = textColor,
                        maxLines = 1,
                    )
                }
            }
        }
        if (hasMeasured) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .offset { IntOffset(animX.roundToInt(), 0) }
                    .width(with(density) { animW.toDp() })
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Paper),
            )
        }
    }
}

@Composable
private fun Header(
    total: Int,
    allTotal: Int = total,
    batchOnly: Boolean = false,
    colorActive: Boolean = false,
    onSelect: (() -> Unit)?,
    /** 全库版本总数。印在副标题里，取代原来那句「N 个世界观」独占一行的信息量 */
    versionTotal: Int,
    worldCount: Int,
    demo: Boolean,
    hasPerm: Boolean,
    onGrant: () -> Unit,
    onPickRoot: () -> Unit,
    /**
     * 多选态只换标题那一块的内容，不动整页结构。
     * 普通态是单行 36dp、多选态是两行 ≈59dp，所以进多选时网格会下移约 23dp——
     * 这是有意的：多选时列表本来就会重排，不必为 23dp 保留一段空白。
     */
    selecting: Boolean = false,
    selectedCount: Int = 0,
    selectedVersionCount: Int = 0,
    onExitSelection: () -> Unit = {},
    onSelectAll: () -> Unit = {},
    filterCount: Int = 0,
    searchBarExpanded: Boolean = false,
    onToggleSearchBar: () -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                if (selecting) {
                    Text(
                        if (selectedCount > 0) "已选 $selectedCount 件 · $selectedVersionCount 版" else "已选 0 件",
                        style = T.display,
                        color = Paper,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(Space.xs))
                    Text("多选模式 · 长按后滑动可连续多选", style = T.label, color = Muted)
                } else {
                // V3（2026-11-20）：标题和件数合成一行。
                // 以前件数在标题下面单独占一行（display 36 + 6 + label 17 ≈ 59dp），
                // 省下这 23dp，等于把手机屏最上沿多让出 1/8 屏给卡片。
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("图库", style = T.display, color = Paper)
                    Spacer(Modifier.width(Space.m))
                    Box(
                        Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(if (demo) Accent else Mint)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            demo -> "演示数据 · $total 件"
                            batchOnly -> "本批 $total/$allTotal 件 · $versionTotal 版"
                            filterCount > 0 || colorActive -> "当前 $total/$allTotal 件 · $versionTotal 版"
                            else -> "全库 $total 件 · $versionTotal 版 · $worldCount 世界观"
                        },
                        style = T.label,
                        color = if (demo) Accent else Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                }
            }
            if (selecting) {
                RoundIconButton(GI.Close, onClick = onExitSelection, background = Color.Transparent)
                Spacer(Modifier.width(Space.xs))
                ChipPill("全选", onClick = onSelectAll)
            } else {
                if (onSelect != null) ChipPill("选择", onClick = onSelect)
                Spacer(Modifier.width(Space.xs))
                val active = filterCount > 0 || searchBarExpanded
                Row(
                    Modifier
                        .height(32.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (active) AccentC else CardBg)
                        .border(1.dp, if (active) AccentC2 else Outline, RoundedCornerShape(50))
                        .clickable(onClick = onToggleSearchBar)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    GIcon(GI.Tune, if (active) Accent else OnMid, size = 14.dp)
                    if (filterCount > 0) {
                        Text(
                            "$filterCount",
                            style = T.micro,
                            color = Accent,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                    GIcon(
                        GI.ChevronDown,
                        if (active) Accent else Muted,
                        size = 13.dp,
                        modifier = Modifier.graphicsLayer { rotationZ = if (searchBarExpanded) 180f else 0f },
                    )
                }
            }
        }

        if (demo) {
            DemoBanner(hasPerm = hasPerm, onGrant = onGrant, onPick = onPickRoot)
        }
    }
}

@Composable
private fun PickBanner(text: String, onCancel: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(AccentC)
            .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = T.label, color = Accent, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(Space.s))
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onCancel)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Text("取消", style = T.micro, color = Muted)
        }
    }
}

@Composable
private fun DemoBanner(hasPerm: Boolean, onGrant: () -> Unit, onPick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(AccentC)
            .border(1.dp, AccentC2, RoundedCornerShape(14.dp))
            .padding(start = 14.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (hasPerm) "现在看的是演示数据，选一个库目录就能接管" else "先授权「所有文件访问」，再选库目录",
            style = T.label,
            color = Accent,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(Space.s))
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(Accent)
                .clickable(onClick = if (hasPerm) onPick else onGrant)
                .padding(horizontal = 13.dp, vertical = 7.dp),
        ) {
            Text(
                if (hasPerm) "选择库" else "去授权",
                style = T.label,
                color = OnAccent,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
internal fun FilterRow(
    f: Filter,
    shortcuts: @Composable () -> Unit = {},
    onGaps: (() -> Unit)? = null,
    onAll: (() -> Unit)? = null,
    customOrder: Boolean = false,
    onExitCustomOrder: (() -> Unit)? = null,
    onOpen: () -> Unit,
    onChange: (Filter) -> Unit,
    /**
     * 首屏那排状态胶囊（全部 / 待整理 N）。
     *
     * V3（2026-11-20）把世界观胶囊撤了：库里就两个世界观，占着一整行横向空间不值当，
     * 选世界观走筛选面板；这一行只留「是不是只看待整理」这个高频开关。
     * 文件夹二级页要放改名/删除，不显示胶囊。
     */
    showStatusChips: Boolean = false,
    /** 是否显示旧版「全部 / 待整理」胶囊；图库首屏已改为三视角胶囊，不再常驻待整理 */
    showLegacyStatusChips: Boolean = true,
    /** 「全部」胶囊右侧的全库件数 */
    totalCount: Int = 0,
    /** 「待整理」胶囊右侧的件数（全库口径，不随当前筛选跳动） */
    gapCount: Int = 0,
    /** 快速跳到上次修改的稿件位置（null = 暂无记录，不显示） */
    onJumpLastCleaned: (() -> Unit)? = null,
    /** 快速跳到最近一次设为星标的稿件位置（null = 暂无记录，不显示） */
    onJumpLastStarred: (() -> Unit)? = null,
    /** 关掉胶囊后追加到行尾的动作（文件夹页放 改名 / 删除） */
    trailing: (@Composable () -> Unit)? = null,
    /** 稿库把「筛选」入口提到常驻搜索框里了，这里就不再画那颗圆钮，避免两个入口打同一个面板 */
    showTune: Boolean = true,
    /**
     * 多选态下整行锁死。
     *
     * 多选时改筛选会把选择集和当前列表拆开（选了 20 件，一点世界观只剩 3 件可见，动作用到谁就不清了），
     * 所以这里不响应任何触摸；但**保留占位不整块隐藏**——高度一变下面的网格就会跟着跳。
     * 表达方式照 Material 的 disabled：降对比 + 吞事件，而不是把按钮搬走。
     */
    enabled: Boolean = true,
) {
    Box(Modifier.fillMaxWidth()) {
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.38f)
            // 右边距 16 与网格对齐：之前是 12，排序胶囊的右沿比缩略图多出 4dp，看着像没对齐
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 「筛选」是开面板，跳世界观胶囊是即时切换 —— 两种语义不该长成同一种胶囊。
        // 收成圆形按钮之后，有筛选条件时整颗变主色底，一眼能看出「有东西被筛掉了」。
        if (showTune) {
            // 和右边的排序钮同形（12dp 圆角矩形）。两枚钮一圆一方并排，看着像版本没对齐。
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (f.condCount > 0) AccentC else CardBg)
                    .border(1.dp, if (f.condCount > 0) AccentC2 else Outline, RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpen),
                contentAlignment = Alignment.Center,
            ) {
                GIcon(GI.Tune, if (f.condCount > 0) Accent else OnMid, size = 17.dp)
            }
        }

        if (showStatusChips) {
            val shortcutScroll = rememberScrollState()
            Row(
                // 4 位数件数（如 1731 / 1687）在 360dp 屏或放大字号下总宽会超过剩余宽度，
                // 必须允许横向滚动，否则第三枚「上次整理」胶囊会被挤出或裁掉。
                modifier = Modifier
                    .weight(1f)
                    .padding(start = if (showTune) Space.s else 0.dp, end = Space.s)
                    .scrollHint(shortcutScroll, style = ScrollHintStyle.EdgeArrows)
                    .horizontalScroll(shortcutScroll),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showLegacyStatusChips) {
                    ChipPill(
                        "全部",
                        selected = f.isEmpty && !customOrder,
                    ) {
                        // 「全部」= 把这一排能表达的条件都放掉（世界观是面板里的，也一并清）
                        onAll?.invoke() ?: onChange(f.copy(worldId = null, roleIds = emptySet(), gaps = emptySet()))
                    }
                    ChipPill(
                        f.gaps.singleOrNull()?.label ?: "待整理",
                        selected = f.gaps.isNotEmpty(),
                    ) {
                        onGaps?.invoke() ?: onChange(f.copy(gaps = if (f.gaps.isEmpty()) Gap.entries.toSet() else emptySet()))
                    }
                }
                shortcuts()
                if (onJumpLastCleaned != null || onJumpLastStarred != null) {
                    // 竖向细分隔线：把左侧「筛选切换」和右侧「一键定位」分成两组语义
                    Box(
                        Modifier
                            .padding(horizontal = 2.dp)
                            .width(1.dp)
                            .height(16.dp)
                            .background(Outline),
                    )
                }
                if (onJumpLastCleaned != null) {
                    JumpLink("上次修改", icon = GI.Locate, onClick = onJumpLastCleaned)
                }
                if (onJumpLastStarred != null) {
                    JumpLink("最近星标", icon = GI.Star, onClick = onJumpLastStarred)
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        if (!customOrder) {
            SortPill(f = f, onChange = onChange)
        } else if (onExitCustomOrder != null) {
            ChipPill("退出相似度", selected = true, onClick = onExitCustomOrder)
        }
        trailing?.invoke()
    }
    if (!enabled) {
        // 后声明的兄弟节点盖在上面 → 命中测试先轮到它 → 点按和横向滚动都被吃掉。
        // 里面 awaitPointerEvent 是挂起点，不会像 scrollBy 那样把主线程占死。
        Box(
            Modifier.matchParentSize().pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            },
        )
    }
    }
}

@Composable
internal fun SortPill(f: Filter, onChange: (Filter) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // 排序不是筛选条件，所以不做「选中」高亮；只有偏离默认（收稿时间新→旧）时才点亮，
    // 让「我现在看到的顺序被我改过」这件事有痕迹。方向由图标旋转表达（升序 = 整枚转 180°）。
    val custom = f.sort != Sort()
    val asc = f.sort.dir == SortDir.Asc
    Box {
        // V1（2026-11-20）：从圆形改成 12dp 圆角矩形，和搜索框、「筛选」按钮同一套形状语言。
        // 圆形钮在这个头部里只有它一个，看着像从别的页面漏过来的。
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (custom) AccentC else CardBg)
                .border(1.dp, if (custom) AccentC2 else Outline, RoundedCornerShape(12.dp))
                .clickable { open = true }
                .graphicsLayer { rotationZ = if (asc) 180f else 0f },
            contentAlignment = Alignment.Center,
        ) {
            GIcon(GI.Sort, if (custom) Accent else OnMid, size = 17.dp)
        }
        AppDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SortKey.entries.forEach { k ->
                val active = f.sort.key == k
                AppDropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                // 当前字段直接显示「新→旧 / 旧→新」，再点一次就是翻转
                                if (active) f.sort.label else k.label,
                                style = T.bodySm,
                                color = if (active) Accent else OnMid,
                            )
                            if (active) {
                                Spacer(Modifier.width(Space.s))
                                GIcon(GI.Check, Accent, size = 14.dp)
                            }
                        }
                    },
                    onClick = {
                        onChange(f.withSort(if (active) f.sort.flip() else Sort(k)))
                        open = false
                    },
                )
            }
        }
    }
}

/**
 * 选择集。唯一真源是一个 `SnapshotStateMap<id, Art>`。
 *
 * 为什么不用 `mutableStateListOf`：卡片的 `selected` 每帧都要问一次「我在不在里面」，
 * 列表版的 `any { it.id == a.id }` 是 O(n)。选中几百件、屏幕上几十张卡时，每帧就是几万次比较，
 * 拖选跨月滚动直接掉帧（勾号追不上滚动的根因）。
 * 换成 map 之后查找 O(1)，且 `dragTo` 只增删差异项，不再 `clear + addAll` 整表重建。
 */
/** 列表里的月标题槽。 */
@Composable
internal fun MonthTitleSlot(label: String, count: Int, spend: Long?) {
    Box(Modifier.fillMaxWidth().height(MonthHeaderH + 10.dp)) {
        MonthHeader(label, count, spend)
    }
}

/**
 * 冻结月标头（浮层）。
 *
 * 和系统 `stickyHeader` 的差别就在这：`stickyHeader` 是「下一个月把上一个**推**出去」，
 * 视觉上是一条实体被另一条顶走；这里是**文字原地替换** —— 位置一像素不动，
 * 跨月时只有文字换掉，接近华为相册的手感。
 *
 * 下面接 10dp 渐变而不是硬切，卡片是「从标头下面淡出」而不是被切断。
 */
@Composable
internal fun MonthHeaderOverlay(label: String, count: Int, spend: Long?) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(MonthHeaderH + 10.dp)
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to Ink,
                    (MonthHeaderH.value / (MonthHeaderH + 10.dp).value) to Ink,
                    1f to Ink.copy(alpha = 0f),
                ),
            ),
    ) {
        val headerAlpha = remember { androidx.compose.animation.core.Animatable(1f) }
        var prevLabel by remember { mutableStateOf(label) }
        LaunchedEffect(label) {
            if (label != prevLabel) {
                prevLabel = label
                kotlinx.coroutines.withContext(com.yejing.artvault.FixedMotionScale) {
                    headerAlpha.snapTo(0.45f)
                    headerAlpha.animateTo(1f, androidx.compose.animation.core.tween(130))
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(MonthHeaderH)
                .graphicsLayer { alpha = headerAlpha.value }
                .padding(horizontal = 16.dp),
        ) {
            MonthHeader(label, count, spend)
        }
    }
}

/** 月标头高度。冻结浮层与列表顶部留白都用它，必须一致。 */
private val MonthHeaderH = 34.dp

@Composable
private fun MonthHeader(label: String, count: Int, spend: Long?) {
    val hidePrices = com.yejing.artvault.LocalHidePrices.current
    Column(
        Modifier.fillMaxWidth().height(MonthHeaderH),
        verticalArrangement = Arrangement.Bottom,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(
                label,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = Paper,
                letterSpacing = (-0.2).sp,
            )
            Spacer(Modifier.weight(1f))
            // 月度支出（R6）：和底栏「账本」同一套心智 —— 翻到哪个月就知道那个月花了多少。
            // 该月一件都没记价时 spend 为 null，只留件数，不印 ¥0。
            Text(
                if (spend != null) "$count 件 · ${if (hidePrices) "¥****" else "¥$spend"}" else "$count 件",
                style = T.micro,
                color = if (spend != null) Accent else Muted,
                maxLines = 1,
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(OutlineSoft))
    }
}

/**
 * 「摊开版本」模式下的多版本分组框：同槽全部版本平铺在同一个圆角暖色容器内，
 * 四周留足内边距避免边框切到文字，标题与价格单行防挤压换行。
 */
@Composable
internal fun ExpandedVersionGroupCard(
    art: Art,
    columns: Int,
    lib: Library,
    selecting: Boolean,
    selected: Boolean,
    isLastCleaned: Boolean,
    onToggleSelect: () -> Unit,
    onOpenDetail: () -> Unit,
    onOpenVersion: (String) -> Unit,
) {
    val primaryId = art.primary?.id
    val ordered = remember(art.versions, primaryId) {
        val pri = art.versions.firstOrNull { it.id == primaryId }
        val rest = art.versions.filter { it.id != primaryId }
        if (pri != null) listOf(pri) + rest else art.versions
    }
    val rows = remember(ordered, columns) { ordered.chunked(columns) }
    val hidePrices = com.yejing.artvault.LocalHidePrices.current
    val title = art.title.ifBlank { "未命名" }
    val price = art.priceTotal
    val groupShape = RoundedCornerShape(14.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
            .clip(groupShape)
            .background(if (selecting && selected) AccentC.copy(alpha = 0.72f) else AccentC.copy(alpha = 0.45f))
            .border(if (selecting && selected) 1.5.dp else 1.dp, if (selecting && selected) Accent else AccentC2, groupShape)
            .padding(10.dp),
    ) {
        // 顶部标题栏：左标题（省略号）+ 右价格/版本数（不换行），多选时切换选中，普通态进入详情
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = if (selecting) onToggleSelect else onOpenDetail)
                .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                style = T.label,
                fontWeight = FontWeight.SemiBold,
                color = Paper,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isLastCleaned) {
                Text(
                    text = "上次修改",
                    style = T.micro,
                    color = OnAccent,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Accent.copy(alpha = 0.92f))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
            if (price != null) {
                if (hidePrices) {
                    Text("¥****", style = T.num, color = Muted, maxLines = 1, softWrap = false)
                } else if (price == 0L) {
                    Text("无偿", style = T.micro, color = Mint, maxLines = 1, softWrap = false)
                } else {
                    Text("¥$price", style = T.num, color = Accent, maxLines = 1, softWrap = false)
                }
            }
            Text(
                text = "${ordered.size} 版",
                style = T.micro,
                color = Accent,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(CardBg)
                    .border(0.8.dp, AccentC2, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Spacer(Modifier.height(8.dp))

        // 3 列平铺该槽全部版本
        rows.forEachIndexed { rIdx, rowVers ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = if (rIdx < rows.lastIndex) 10.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowVers.forEachIndexed { cIdx, ver ->
                    val globalIdx = rIdx * columns + cIdx
                    val isPri = ver.id == primaryId
                    val verLabel = ver.label.ifBlank { if (isPri) "主图" else "版本 ${globalIdx + 1}" }
                    val tileShape = RoundedCornerShape(10.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { if (selecting) onToggleSelect() else onOpenVersion(ver.id) },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(3f / 4f)
                                .clip(tileShape)
                                .background(Brush.linearGradient(listOf(CHigh, CardBg)))
                                .border(
                                    width = if (selecting && selected) 1.8.dp else if (isPri) 1.5.dp else 0.8.dp,
                                    color = if (selecting && selected) Accent else if (isPri) Accent else Outline,
                                    shape = tileShape,
                                ),
                        ) {
                            if (ver.hasAlpha) CheckerBoard(cell = 8.dp)
                            AsyncImage(
                                model = lib.thumb(ver),
                                contentDescription = verLabel,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (selecting) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(5.dp)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) Accent else Ink.copy(alpha = 0.55f))
                                        .border(1.2.dp, if (selected) Accent else Paper.copy(alpha = 0.85f), CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) GIcon(GI.Check, OnAccent, size = 12.dp)
                                }
                            }
                            if (isPri) {
                                Text(
                                    text = "主图",
                                    style = T.micro,
                                    color = OnAccent,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(5.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Accent.copy(alpha = 0.92f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            } else {
                                Text(
                                    text = "${globalIdx + 1}",
                                    style = T.micro,
                                    color = Paper,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(5.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(CardBg.copy(alpha = 0.88f))
                                        .border(0.6.dp, Outline, RoundedCornerShape(5.dp))
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = verLabel,
                            style = T.micro,
                            color = OnMid,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                    }
                }
                repeat(columns - rowVers.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
