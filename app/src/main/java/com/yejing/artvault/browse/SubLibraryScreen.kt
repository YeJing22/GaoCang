package com.yejing.artvault.browse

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yejing.artvault.Accent
import com.yejing.artvault.Art
import com.yejing.artvault.ArtKind
import com.yejing.artvault.CHigh
import com.yejing.artvault.CardBg
import com.yejing.artvault.Dates
import com.yejing.artvault.Filter
import com.yejing.artvault.FolderBook
import com.yejing.artvault.KindFilter
import com.yejing.artvault.Library
import com.yejing.artvault.LocalOpenPoster
import com.yejing.artvault.Muted
import com.yejing.artvault.OnMid
import com.yejing.artvault.Outline
import com.yejing.artvault.OutlineSoft
import com.yejing.artvault.Paper
import com.yejing.artvault.Sort
import com.yejing.artvault.SortDir
import com.yejing.artvault.SortKey
import com.yejing.artvault.Space
import com.yejing.artvault.T
import com.yejing.artvault.UNSORTED_FOLDER
import com.yejing.artvault.toast
import com.yejing.artvault.ui.component.ArtCard
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.EmptyState
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.ListScrollBar
import com.yejing.artvault.ui.component.RoundIconButton
import com.yejing.artvault.ui.component.ScrollToTopButton
import kotlinx.coroutines.launch

/** 副库视图态：首屏 2 列分类封面墙 / 全部副库网格 / 具体分类网格 */
sealed interface SubLibView {
    data object Overview : SubLibView
    data object All : SubLibView
    data class Folder(val folderId: String?) : SubLibView
}

private data class SubLibBucket(
    val folderId: String?,
    val name: String,
    val count: Int,
    val cover: Art?,
)

/**
 * 副库：专门承接所有非稿件内容（朋友赠图、二创、ref、设卡、表格、捏人、制品等）。
 * 首屏为 2 列分类封面墙 + 顶部「全部副库」入口；点进具体分类或全部后展示可多选网格。
 */
@Composable
fun SubLibraryScreen(
    arts: List<Art>,
    folders: FolderBook,
    lib: Library,
    columns: Int,
    onColumns: (Int) -> Unit,
    demo: Boolean,
    view: SubLibView,
    onView: (SubLibView) -> Unit,
    sort: Sort,
    onSort: (Sort) -> Unit,
    onOpenSearch: (String?) -> Unit,
    onOpenFilter: (String?) -> Unit,
    onOpen: (List<Art>, Int, String) -> Unit,
    onOpenVersion: (List<Art>, String, String, String) -> Unit,
    onExpandVersions: ((Art) -> Unit)? = null,
    expandVersions: Boolean = false,
    onAssign: (List<Art>) -> Unit,
    onMerge: (List<Art>) -> Unit,
    onDelete: (List<Art>) -> Unit,
    onExport: (List<Art>) -> Unit,
    onBatchLink: ((List<Art>) -> Unit)? = null,
    onSelectingChange: (Boolean) -> Unit,
    isActiveTab: Boolean = true,
    onBack: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val sel = remember(lib.artworksDir) { SelectionState() }
    val selecting = sel.active
    val dragActive = remember { mutableStateOf(false) }
    val scrollBarEnabled = remember { derivedStateOf { !dragActive.value } }
    var moreMenuOpen by remember { mutableStateOf(false) }

    val nonArts = remember(arts) { arts.filter { it.kind == ArtKind.NonArt } }
    val nonArtVersionTotal = remember(nonArts) { nonArts.sumOf { it.versions.size } }

    // 2 列封面墙数据：每个非稿件分类取最新一张作为封面，若有未分类非稿件则追加「未分类」
    val buckets = remember(nonArts, folders.nonArtFolders) {
        val grouped = nonArts.groupBy { it.folderId ?: UNSORTED_FOLDER }
        val out = ArrayList<SubLibBucket>()
        folders.nonArtFolders.forEach { f ->
            val items = grouped[f.id].orEmpty()
            val cover = items.maxByOrNull { Dates.sortKey(it.receivedAt) }
            out += SubLibBucket(folderId = f.id, name = f.name, count = items.size, cover = cover)
        }
        val unsorted = grouped[UNSORTED_FOLDER].orEmpty()
        if (unsorted.isNotEmpty()) {
            out += SubLibBucket(
                folderId = null,
                name = "未分类",
                count = unsorted.size,
                cover = unsorted.maxByOrNull { Dates.sortKey(it.receivedAt) },
            )
        }
        out
    }

    val activeFolderId: String? = when (view) {
        SubLibView.Overview, SubLibView.All -> null
        is SubLibView.Folder -> view.folderId ?: UNSORTED_FOLDER
    }

    val activeTitle: String = when (view) {
        SubLibView.Overview -> "副库"
        SubLibView.All -> "全部副库"
        is SubLibView.Folder -> if (view.folderId == null) "未分类" else (folders.byId(view.folderId)?.name ?: "副库")
    }

    val shown = remember(nonArts, view, sort) {
        if (view == SubLibView.Overview) return@remember emptyList()
        val base = when (view) {
            SubLibView.All -> nonArts
            is SubLibView.Folder -> if (view.folderId == null) {
                nonArts.filter { it.folderId == null }
            } else {
                nonArts.filter { it.folderId == view.folderId }
            }
            SubLibView.Overview -> emptyList()
        }
        when (sort.key) {
            SortKey.Received -> {
                val (missing, has) = base.partition { Dates.sortKey(it.receivedAt) == Long.MIN_VALUE }
                val s = has.sortedBy { Dates.sortKey(it.receivedAt) }
                (if (sort.dir == SortDir.Desc) s.reversed() else s) + missing
            }
            SortKey.Updated -> {
                val (missing, has) = base.partition { Dates.sortKey(it.updatedAt ?: it.receivedAt) == Long.MIN_VALUE }
                val s = has.sortedBy { Dates.sortKey(it.updatedAt ?: it.receivedAt) }
                (if (sort.dir == SortDir.Desc) s.reversed() else s) + missing
            }
            SortKey.Price -> {
                val (missing, has) = base.partition { it.priceTotal == null }
                val s = has.sortedBy { it.priceTotal!! }
                (if (sort.dir == SortDir.Desc) s.reversed() else s) + missing
            }
        }
    }

    val backlinkCounts = remember(arts) {
        val m = HashMap<String, Int>()
        arts.forEach { a -> a.links.forEach { l -> m[l.targetId] = (m[l.targetId] ?: 0) + 1 } }
        m
    }
    val months = remember(shown) { buildMonths(shown) }
    val browseRows = remember(months, expandVersions, columns) { buildBrowseRows(months, expandVersions, columns) }

    LaunchedEffect(selecting) { onSelectingChange(selecting) }
    LaunchedEffect(selecting) { if (!selecting) dragActive.value = false }
    DisposableEffect(Unit) { onDispose { onSelectingChange(false) } }
    LaunchedEffect(view) { sel.clear() }
    LaunchedEffect(shown) { sel.reconcile(shown) }
    LaunchedEffect(view, sort, columns) {
        if (view != SubLibView.Overview) listState.scrollToItem(0)
    }

    BackHandler(enabled = isActiveTab && selecting) { sel.clear() }
    BackHandler(enabled = isActiveTab && !selecting && view != SubLibView.Overview) { onView(SubLibView.Overview) }
    BackHandler(enabled = isActiveTab && !selecting && view == SubLibView.Overview) { onBack() }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (view == SubLibView.Overview) {
                // ── 首屏顶栏：与图库统一的无 Logo 清爽搜索框 + 筛选 ──
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.s),
                ) {
                    Row(
                        Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(21.dp))
                            .background(CHigh)
                            .clickable { onOpenSearch(null) }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GIcon(GI.Search, Muted, size = 16.dp)
                        Text(
                            "在副库中找角色、赠图、设定",
                            style = T.bodySm,
                            color = Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        Modifier
                            .height(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onOpenFilter(null) }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        GIcon(GI.Tune, Paper, size = 17.dp)
                        Text("筛选", style = T.label, color = Paper, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }

                if (nonArts.isEmpty() && buckets.isEmpty()) {
                    EmptyState(
                        title = "副库还没有内容",
                        sub = "朋友赠图、二创、设卡、表格、制品等非稿件内容会按分类收在这里",
                    )
                } else {
                    val rows = remember(buckets) { buckets.chunked(2) }
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = 118.dp + navBottom,
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // 顶部「全部副库」入口卡
                        item(key = "sublib_all_entry") {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(CardBg)
                                    .border(1.dp, OutlineSoft, RoundedCornerShape(16.dp))
                                    .clickable { onView(SubLibView.All) }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "全部副库",
                                    style = T.titleSm,
                                    color = Paper,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                GIcon(GI.ChevronRight, Muted, size = 18.dp)
                            }
                        }

                        // 2 列分类封面墙
                        itemsIndexed(rows, key = { idx, _ -> "bucket_row_$idx" }) { _, pair ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                pair.forEach { bucket ->
                                    FolderCoverCard(
                                        name = bucket.name,
                                        count = bucket.count,
                                        thumb = bucket.cover?.primary,
                                        lib = lib,
                                        onClick = { onView(SubLibView.Folder(bucket.folderId)) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else {
                // ── 具体分类 / 全部副库网格顶栏 ──
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = if (selecting) 16.dp else 8.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selecting) {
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
                    } else {
                        RoundIconButton(
                            GI.Back,
                            onClick = { onView(SubLibView.Overview) },
                            background = Color.Transparent,
                        )
                        Spacer(Modifier.width(4.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                activeTitle,
                                style = T.titleSm,
                                color = Paper,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${shown.size} 件 · ${shown.sumOf { it.versions.size }} 版",
                                style = T.micro,
                                color = Muted,
                            )
                        }
                        RoundIconButton(
                            icon = GI.Search,
                            onClick = { onOpenSearch(activeFolderId) },
                            background = Color.Transparent,
                            tint = OnMid,
                            size = 36.dp,
                            iconSize = 17.dp,
                        )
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
                            DropdownMenu(
                                expanded = moreMenuOpen,
                                onDismissRequest = { moreMenuOpen = false },
                                containerColor = CHigh,
                            ) {
                                if (shown.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("多选整理", style = T.bodySm, color = Paper) },
                                        onClick = {
                                            moreMenuOpen = false
                                            sel.active = true
                                        },
                                    )
                                }
                                SortKey.entries.forEach { k ->
                                    val active = sort.key == k
                                    DropdownMenuItem(
                                        text = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    if (active) "排序：${sort.label}" else "按${k.label}排序",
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
                                            onSort(if (active) sort.flip() else Sort(k))
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                if (shown.isEmpty()) {
                    EmptyState(
                        title = "这个分类还是空的",
                        sub = "收图时选择这个分类，内容就会自动归到这里",
                        action = "返回副库分类",
                        onAction = { onView(SubLibView.Overview) },
                    )
                } else {
                    val indexById = remember(shown) { shown.withIndex().associate { it.value.id to it.index } }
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
                    val rowMonth = remember(browseRows) { browseRows.map { it.month } }
                    val rowMonthIdx by remember(rowMonth) {
                        derivedStateOf {
                            val last = rowMonth.size - 1
                            if (last < 0) -1 else listState.firstVisibleItemIndex.coerceIn(0, last)
                        }
                    }
                    val density = LocalDensity.current
                    val screenW = LocalConfiguration.current.screenWidthDp.dp
                    val padLeftPx = with(density) { 16.dp.toPx() }
                    val cellWidthPx = with(density) { ((screenW - 32.dp + 12.dp) / columns).toPx() }
                    val detailLabel = if (view == SubLibView.All) "副库" else "副库 · $activeTitle"

                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 0.dp,
                                bottom = 118.dp + navBottom,
                            ),
                            modifier = Modifier
                                .fillMaxSize()
                                .listDragSelect(
                                    state = listState,
                                    cellCount = columns,
                                    isRowKey = { k -> (k as? String)?.let { it.startsWith("r:") || it.startsWith("g:") } == true },
                                    rowOfKey = { k -> rowKeyToIndex[k as? String] },
                                    rowCountOf = { browseRows.size },
                                    padLeftPx = padLeftPx,
                                    cellWidthPx = cellWidthPx,
                                    onStart = { flat ->
                                        dragActive.value = true
                                        sel.beginDrag(flat) { artAtFlat(it) }
                                    },
                                    onUpdate = { flat -> sel.dragTo(flat) { artAtFlat(it) } },
                                    onStop = {
                                        dragActive.value = false
                                        sel.endDrag()
                                    },
                                ),
                        ) {
                            itemsIndexed(
                                browseRows,
                                key = { _, item -> item.key },
                            ) { _, item ->
                                Column {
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
                                                            onLongClick = null,
                                                            onClick = {
                                                                if (selecting) sel.toggle(a)
                                                                else indexById[a.id]?.let { idx -> onOpen(shown, idx, detailLabel) }
                                                            },
                                                        )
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
                                                isLastCleaned = false,
                                                onToggleSelect = { sel.toggle(item.art) },
                                                onOpenDetail = { indexById[item.art.id]?.let { idx -> onOpen(shown, idx, detailLabel) } },
                                                onOpenVersion = { verId -> onOpenVersion(shown, item.art.id, verId, detailLabel) },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        rowMonth.getOrNull(rowMonthIdx)?.let { MonthHeaderOverlay(it.label, it.count, it.spend) }

                        ListScrollBar(
                            state = listState,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(bottom = 96.dp + navBottom),
                            bubbleText = { idx -> rowMonth.getOrNull(idx)?.label.orEmpty() },
                            enabledState = scrollBarEnabled,
                        )
                        ScrollToTopButton(
                            visible = listState.firstVisibleItemIndex > 3,
                            onClick = { scope.launch { listState.scrollToItem(0) } },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 20.dp, bottom = 84.dp + navBottom),
                        )
                    }
                }
            }
        }

        if (selecting) {
            val openPoster = LocalOpenPoster.current
            SelectionActions(
                targets = sel.items,
                onAssign = { onAssign(sel.items) },
                onMerge = { onMerge(sel.items) },
                onDelete = { onDelete(sel.items) },
                onExport = { if (demo) toast(ctx, "演示库不能导出") else onExport(sel.items) },
                onLink = onBatchLink?.let { cb -> { cb(sel.items) } },
                onPoster = openPoster?.let { cb -> { cb(sel.items, Filter(kind = KindFilter.NonArt, sort = sort)) } },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
internal fun FolderCoverCard(
    name: String,
    count: Int,
    thumb: com.yejing.artvault.Ver?,
    lib: Library,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .background(CHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (thumb != null) {
                AsyncImage(
                    model = lib.thumb(thumb),
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                GIcon(GI.Folder, Muted.copy(alpha = 0.55f), size = 28.dp)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                name,
                style = T.bodySm,
                color = if (muted) Muted else Paper,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "$count",
                style = T.micro,
                color = Muted,
            )
        }
    }
}
