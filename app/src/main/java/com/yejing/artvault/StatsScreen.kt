package com.yejing.artvault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dragselectcompose.core.gridDragSelect
import com.dragselectcompose.core.rememberDragSelectState
import com.yejing.artvault.browse.RolePortrait
import com.yejing.artvault.browse.SelectionActions
import com.yejing.artvault.ui.component.*
import kotlinx.coroutines.launch
import java.util.Locale

/** Root 持有一次回顾会话。进入详情、编辑或海报时，保留原范围、检索文字和列表位置。 */
internal class ReviewSession {
    var tab by mutableIntStateOf(0)
    var period by mutableStateOf<ReviewPeriod?>(null)
    var drill by mutableStateOf<ReviewDrill?>(null)
    val time = LazyListState()
    var chartByCount by mutableStateOf(false)
    var monthAnchor: String? = null
    val roles = ReviewRanking()
    val artists = ReviewRanking()

    fun select(next: ReviewPeriod) {
        if (next == period) return
        period = next
        monthAnchor = null
        time.requestScrollToItem(0)
        roles.list.requestScrollToItem(0)
        artists.list.requestScrollToItem(0)
    }
}

internal class ReviewRanking {
    var query by mutableStateOf("")
    var sort by mutableStateOf(ReviewSort.Spend)
    val list = LazyListState()
}

internal class ReviewDrill(val period: ReviewPeriod, val focus: ReviewFocus) {
    val grid = LazyGridState()
    val session = GridSession()
}

private fun money(value: Long?): String = value?.let { "¥" + String.format(Locale.US, "%,d", it) } ?: "—"

private typealias OpenReviewWork = (List<Art>, String, String, Boolean) -> Unit

@Composable
internal fun StatsScreen(
    arts: List<Art>,
    tax: Taxonomy,
    lib: Library,
    artists: ArtistBook,
    state: ReviewSession,
    columns: Int,
    hidePrices: Boolean = LocalHidePrices.current,
    asTopTab: Boolean = false,
    restoreIds: Set<String>? = null,
    onRestored: () -> Unit = {},
    isTopActive: Boolean = true,
    onToggleHidePrices: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenArt: OpenReviewWork,
    onPoster: (ReviewPeriod, ReviewSlice) -> Unit,
    onAssign: ((List<Art>) -> Unit)? = null,
    onMerge: ((List<Art>) -> Unit)? = null,
    onDelete: ((List<Art>) -> Unit)? = null,
    onExport: ((List<Art>) -> Unit)? = null,
    onBack: () -> Unit,
) {
    val index = rememberArtworkIndex(arts).review
    val current = state.period ?: index.initialPeriod
    LaunchedEffect(index) { if (state.period == null) state.period = index.initialPeriod }
    val drill = state.drill
    val period = drill?.period ?: current
    val book = remember(index, period, tax.roles, tax.worlds, artists.all) {
        ReviewBook(index.works(period), tax, artists)
    }
    fun back() { if (state.drill != null) state.drill = null else onBack() }
    // 一级 Tab 模式下返回键交由 MainActivity 根部统一仲裁（避免覆盖层在上方时双层 BackHandler 竞争）。
    if (LocalPageActive.current && !asTopTab) BackHandler { back() }

    if (drill != null) {
        val slice = book.resolve(drill.focus)
        ReviewGallery(
            drill = drill,
            slice = slice,
            book = book,
            lib = lib,
            columns = columns,
            hidden = hidePrices,
            restoreIds = restoreIds,
            onRestored = onRestored,
            isTopActive = isTopActive,
            back = ::back,
            toggle = onToggleHidePrices,
            openArtist = onOpenArtist,
            openArt = onOpenArt,
            poster = onPoster,
            onAssign = onAssign,
            onMerge = onMerge,
            onDelete = onDelete,
            onExport = onExport,
        )
        return
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listBottomPad = if (asTopTab) {
        com.yejing.artvault.ui.component.bottomBarClearance(navBottom) + 40.dp + navBottom
    } else 30.dp
    val pager = rememberPagerState(initialPage = state.tab) { 3 }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    LaunchedEffect(pager.settledPage) { state.tab = pager.settledPage }
    fun open(p: ReviewPeriod, slice: ReviewSlice) {
        if (slice.count == 0) return
        focusManager.clearFocus()
        state.tab = pager.currentPage
        state.drill = ReviewDrill(p, slice.focus)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .then(if (asTopTab) Modifier else Modifier.navigationBarsPadding())
            .imePadding(),
    ) {
        if (asTopTab) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("回顾", style = T.display, color = Paper, modifier = Modifier.weight(1f))
                AmountToggle(hidePrices, onToggleHidePrices)
            }
        } else {
            PageHeading("回顾", ::back) { AmountToggle(hidePrices, onToggleHidePrices) }
        }
        EditionTabs(listOf("时间", "角色", "画师"), pager.targetPage) { tab ->
            focusManager.clearFocus()
            scope.launch { pager.animateScrollToPage(tab) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            RoleSelector(
                title = current.year?.let { "$it 年" } ?: current.label,
                description = "选择年份", modifier = Modifier.widthIn(max = 108.dp),
            ) {
                buildList {
                    add(RoleOption("全部年份", current.year == null && !current.undated) { state.select(ReviewPeriod()) })
                    index.years.forEach { year ->
                        add(RoleOption("$year 年", current.year == year) { state.select(ReviewPeriod(year)) })
                    }
                    if (index.hasUndated) add(RoleOption("日期未记", current.undated) { state.select(ReviewPeriod(undated = true)) })
                }
            }
            if (current.year != null) {
                GraphDivider()
                RoleSelector(
                    title = current.month?.let { "$it 月" } ?: "全年",
                    modifier = Modifier.widthIn(max = 80.dp), description = "选择月份", active = current.month != null,
                ) {
                    listOf(RoleOption("全年", current.month == null) { state.select(ReviewPeriod(current.year)) }) +
                        (1..12).map { month ->
                            val p = ReviewPeriod(current.year, month)
                            RoleOption("$month 月", current.month == month, detail = "${index.works(p).size} 件") {
                                state.select(p)
                            }
                        }
                }
            }
            Spacer(Modifier.weight(1f))
            if (book.total.count != 0) {
                TextButton(
                    onClick = { onPoster(current, book.total) },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.semantics { contentDescription = "用${current.label}的全部稿件做海报" },
                ) {
                    if (LocalDensity.current.fontScale <= 1.2f) {
                        GIcon(GI.Image, Accent, size = 17.dp)
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(if (pager.targetPage == 0) "做海报" else "本期海报", color = Accent, style = T.bodySm)
                }
            }
        }
        HorizontalPager(pager, modifier = Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.Top) { tab ->
            when {
                book.total.count == 0 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(if (index.works(ReviewPeriod()).isEmpty()) "还没有普通稿件" else "这段时间还没有收稿",
                        style = T.body, color = OnMid)
                }
                tab == 0 -> ReviewTimeline(
                    book, current, remember(index, current) { index.breakdown(current) }, state, hidePrices,
                    lib, columns, listBottomPad, onOpenArt, ::open, onPoster,
                )
                else -> RankingTab(
                    book, tax, if (tab == 1) state.roles else state.artists, tab == 1, hidePrices, listBottomPad,
                    open = { open(current, it) }, poster = { onPoster(current, it) },
                )
            }
        }
    }
}

@Composable
private fun AmountToggle(hidden: Boolean, toggle: () -> Unit) {
    TextButton(onClick = toggle) { Text(if (hidden) "显示金额" else "隐藏金额", color = OnMid, style = T.bodySm) }
}

@Composable
private fun ReviewTimeline(
    book: ReviewBook,
    period: ReviewPeriod,
    rows: List<ReviewTimeRow>,
    state: ReviewSession,
    hidden: Boolean,
    lib: Library,
    columns: Int,
    bottomPadding: androidx.compose.ui.unit.Dp,
    openArt: OpenReviewWork,
    open: (ReviewPeriod, ReviewSlice) -> Unit,
    poster: (ReviewPeriod, ReviewSlice) -> Unit,
) {
    val byCount = hidden || state.chartByCount
    val cols = columns.coerceIn(2, 4)
    val visibleRows = remember(rows) {
        val populated = rows.filter { it.slice.count != 0 }
        if (period.year != null) populated.asReversed() else populated
    }
    LaunchedEffect(book.total.arts, cols) {
        val id = state.monthAnchor ?: return@LaunchedEffect
        state.monthAnchor = null
        val at = book.total.arts.indexOfFirst { it.id == id }
        if (at >= 0 && rows.isEmpty()) state.time.scrollToItem(2 + at / cols)
    }
    LazyColumn(Modifier.fillMaxSize(), state = state.time, contentPadding = PaddingValues(bottom = bottomPadding)) {
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp)).background(CardBg)) {
                Row(Modifier.fillMaxWidth().clickable { open(period, book.total) }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(if (hidden) "收稿总数" else "累计支出", style = T.bodySm, color = OnMid)
                        val total = if (hidden) "${book.total.count} 件" else book.total.spend?.let { money(it) } ?: "未记价"
                        Text(total, style = T.display.copy(fontSize = when {
                            total.length > 14 -> 18.sp
                            total.length > 9 -> 24.sp
                            else -> 31.sp
                        }, fontFeatureSettings = "tnum"), color = Paper)
                    }
                    Text(if (hidden) "看稿" else "${book.total.count} 件", color = Accent, style = T.body)
                    GIcon(GI.ChevronRight, Accent, size = 16.dp)
                }
                HairLine(Modifier.padding(horizontal = 16.dp), OutlineSoft)
                Row(Modifier.fillMaxWidth()) {
                    listOf(book.paid, book.free, book.missing, book.selfMade).forEach { part ->
                        val self = part.focus.metric == ReviewMetric.SelfMade
                        Column(Modifier.weight(if (self) 1.27f else 1f).clickable(enabled = part.count != 0) { open(period, part) }
                            .padding(horizontal = 4.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (self && LocalDensity.current.fontScale <= 1.5f) "其中自制" else part.focus.metric.title,
                                style = T.bodySm, color = OnMid)
                            Text("${part.count} 件", style = T.body, fontWeight = FontWeight.Medium, color = Paper)
                        }
                    }
                }
                if (!hidden) {
                    HairLine(Modifier.padding(horizontal = 16.dp), OutlineSoft)
                    Row(Modifier.fillMaxWidth()) {
                        MoneyLink("付费均价", book.total.paidAverage, Modifier.weight(1f)) { open(period, book.paid) }
                        MoneyLink("单件最高", book.highest?.arts?.firstOrNull()?.priceTotal, Modifier.weight(1f)) {
                            book.highest?.let { open(period, it) }
                        }
                    }
                }
            }
        }
        if (rows.isNotEmpty()) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (period.year == null) "按年回顾" else "每月收稿", style = T.titleSm, color = Paper, modifier = Modifier.weight(1f))
                        if (period.year != null && !hidden) {
                            RoleSelector(if (byCount) "按件数" else "按支出", Modifier.widthIn(max = 92.dp), description = "月度图表指标") {
                                listOf(
                                    RoleOption("按支出", selected = !byCount) { state.chartByCount = false },
                                    RoleOption("按件数", selected = byCount) { state.chartByCount = true },
                                )
                            }
                        } else Text(if (hidden) "件数" else "件数 / 支出", style = T.label, color = OnMid)
                    }
                    if (period.year != null) MonthChart(rows, byCount) { state.select(it) }
                }
            }
            items(visibleRows, key = { it.period.label }) { row ->
                val part = row.slice
                val name = row.period.month?.let { "$it 月" } ?: row.period.label
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clickable(role = SemanticRole.Button, onClickLabel = "查看稿件") { open(row.period, part) }
                        .heightIn(min = 54.dp).padding(start = 16.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(name, color = Paper, style = T.body, modifier = Modifier.widthIn(min = if (period.year == null) 86.dp else 56.dp))
                        Text("${part.count} 件", color = OnMid, style = T.bodySm)
                        if (!hidden) Box(Modifier.weight(1f).padding(start = 8.dp), contentAlignment = Alignment.CenterEnd) {
                            Text(part.spend?.let { money(it) } ?: "未记价", style = T.numLg,
                                color = if (part.spend == null) Muted else Paper)
                        }
                    }
                    Box(Modifier.padding(end = 6.dp)) { PosterAction(row.period.label) { poster(row.period, part) } }
                }
                HairLine(Modifier.padding(horizontal = 16.dp), color = OutlineSoft)
            }
        } else {
            item { Text("本期稿件", style = T.titleSm, color = Paper, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 12.dp)) }
            items(book.total.arts.chunked(cols), key = { it.first().id }) { group ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    group.forEach { art ->
                        ReviewCard(art, lib, art.priceTotal, hidden, Modifier.weight(1f)) { expand ->
                            openArt(book.total.arts, art.id, period.label, expand)
                        }
                    }
                    repeat(cols - group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun MonthChart(rows: List<ReviewTimeRow>, byCount: Boolean, select: (ReviewPeriod) -> Unit) {
    val values = rows.map { if (byCount) it.slice.count.toLong() else it.slice.spend ?: 0L }
    val max = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp), verticalAlignment = Alignment.Bottom) {
        rows.forEachIndexed { index, row ->
            val hasArt = row.slice.count != 0
            val value = values[index]
            val label = if (byCount || !hasArt) "${row.slice.count} 件" else row.slice.spend?.let { money(it) } ?: "未记价"
            Column(
                Modifier.weight(1f).clickable(enabled = hasArt, role = SemanticRole.Button) { select(row.period) }
                    .semantics(mergeDescendants = true) { contentDescription = "${row.period.label}，$label" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.height(68.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.width(12.dp).height(if (value == 0L) 3.dp else (64f * value / max).coerceAtLeast(5f).dp)
                        .background(if (hasArt) Accent else Outline, RoundedCornerShape(3.dp)))
                }
                Spacer(Modifier.height(6.dp))
                Text((index + 1).toString(), color = if (hasArt) Paper else Muted, style = T.label,
                    modifier = Modifier.clearAndSetSemantics {})
            }
        }
    }
}

@Composable
private fun MoneyLink(title: String, amount: Long?, modifier: Modifier, click: () -> Unit) {
    Column(modifier.clickable(enabled = amount != null, onClick = click).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, style = T.bodySm, color = OnMid)
        Text(money(amount), style = T.numLg, fontWeight = FontWeight.Medium, color = Paper)
    }
}

@Composable
private fun PosterAction(label: String, click: () -> Unit) {
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).semantics { contentDescription = "生成${label}海报" }
        .clickable(role = SemanticRole.Button, onClick = click), contentAlignment = Alignment.Center) {
        GIcon(GI.Image, OnMid, size = 19.dp)
    }
}

@Composable
private fun RankingTab(
    book: ReviewBook, tax: Taxonomy, state: ReviewRanking, roles: Boolean,
    hidden: Boolean, bottomPadding: androidx.compose.ui.unit.Dp, open: (ReviewSlice) -> Unit, poster: (ReviewSlice) -> Unit,
) {
    val people = if (roles) book.roles else book.painters
    val ranked = remember(people, state.sort, state.query, hidden) { people.ranked(state.query, state.sort, hidden) }
    val extras = if (roles) listOf(book.unassigned) else listOf(book.noArtist, book.selfMade)
    val others = extras.filter { it.count != 0 && it.name.contains(state.query.trim(), true) }
    val byId = remember(tax.roles) { tax.roles.associateBy { it.id } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FullScreenSearchBar(state.query, {
                state.query = it
                state.list.requestScrollToItem(0)
            }, when {
                LocalDensity.current.fontScale > 1.15f -> if (roles) "搜角色" else "搜画师"
                roles -> "角色或世界观"
                else -> "画师或别名"
            }, Modifier.weight(1f))
            if (!hidden) RoleSelector(state.sort.label, Modifier.widthIn(max = 94.dp), active = true) {
                ReviewSort.entries.map { sort ->
                    RoleOption(sort.label, sort == state.sort) {
                        state.sort = sort
                        state.list.requestScrollToItem(0)
                    }
                }
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = state.list, contentPadding = PaddingValues(bottom = bottomPadding)) {
            item {
                val heading = if (roles) "角色分摊" else "画师份额"
                Text(if (hidden) "按件数 · ${ranked.size} 位" else "$heading · ${ranked.size} 位", style = T.label, color = OnMid,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp))
            }
            items(others, key = { it.focus.metric.name }) { part ->
                RankingRow(part, null, null, tax, hidden, open, poster)
            }
            itemsIndexed(ranked, key = { _, row -> "person:${row.focus.id}" }) { i, part ->
                RankingRow(part, i + 1, if (roles) byId[part.focus.id] else null, tax, hidden, open, poster)
            }
            if (others.isEmpty() && ranked.isEmpty()) item {
                Text("没有匹配的记录", style = T.body, color = Muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 22.dp))
            }
        }
    }
}

@Composable
private fun RankingRow(
    part: ReviewSlice, rank: Int?, role: Role?, tax: Taxonomy, hidden: Boolean,
    open: (ReviewSlice) -> Unit, poster: (ReviewSlice) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable { open(part) }.heightIn(min = 66.dp)
            .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (rank != null) Text(rank.toString(), style = T.num, color = Muted, modifier = Modifier.widthIn(min = 20.dp))
            if (role != null) RolePortrait(tax = tax, role = role, modifier = Modifier.size(38.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(part.name, style = T.body, color = Paper, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text("${part.count} 件", style = T.bodySm, color = OnMid)
                }
                if (!hidden) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(part.spend?.let { money(it) } ?: "未记价", style = T.numLg, color = OnMid)
                        if (rank != null) part.paidAverage?.let {
                            Text("付费均价 ${money(it)}", style = T.bodySm, color = OnMid)
                        }
                    }
                }
            }
        }
        Box(Modifier.padding(end = 6.dp)) { PosterAction(part.name) { poster(part) } }
    }
    HairLine(Modifier.padding(horizontal = 16.dp), color = OutlineSoft)
}

@Composable
private fun ReviewGallery(
    drill: ReviewDrill,
    slice: ReviewSlice?,
    book: ReviewBook,
    lib: Library,
    columns: Int,
    hidden: Boolean,
    restoreIds: Set<String>?,
    onRestored: () -> Unit,
    isTopActive: Boolean,
    back: () -> Unit,
    toggle: () -> Unit,
    openArtist: (String) -> Unit,
    openArt: OpenReviewWork,
    poster: (ReviewPeriod, ReviewSlice) -> Unit,
    onAssign: ((List<Art>) -> Unit)?,
    onMerge: ((List<Art>) -> Unit)?,
    onDelete: ((List<Art>) -> Unit)?,
    onExport: ((List<Art>) -> Unit)?,
) {
    val list = slice?.arts.orEmpty()
    val name = if (drill.focus.metric == ReviewMetric.All) drill.period.label else slice?.name ?: drill.focus.metric.title
    val canSelect = onAssign != null && onMerge != null && onDelete != null
    val drag = rememberDragSelectState<Art>(compareSelector = { it.id })
    val gridState = drag.gridState
    val selection = drag.selected
    val selecting = canSelect && drag.inSelectionMode
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LaunchedEffect(drill) { drag.disableSelectionMode() }
    LaunchedEffect(list) { drag.reconcile(list) }
    LaunchedEffect(drill, restoreIds, isTopActive) {
        if (!isTopActive) return@LaunchedEffect
        val ids = restoreIds ?: return@LaunchedEffect
        val remaining = list.filter { it.id in ids }
        if (remaining.isEmpty()) drag.disableSelectionMode() else drag.updateSelected(remaining)
        onRestored()
    }
    LaunchedEffect(drill, list, isTopActive) {
        if (!isTopActive) return@LaunchedEffect
        drill.session.returnPosition(list)?.let { (index, offset) -> gridState.scrollToItem(index, offset) }
        drill.session.finish()
    }
    if (selecting && isTopActive) {
        BackHandler { drag.disableSelectionMode() }
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize()) {
            if (selecting) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundIconButton(GI.Close, onClick = { drag.disableSelectionMode() }, background = androidx.compose.ui.graphics.Color.Transparent)
                    Spacer(Modifier.width(Space.s))
                    Text("已选 ${selection.size} 件", style = T.title, color = Paper, maxLines = 1, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        if (selection.size == list.size) drag.disableSelectionMode() else drag.updateSelected(list)
                    }) {
                        Text(if (selection.size == list.size) "全不选" else "全选", style = T.bodySm, color = Accent)
                    }
                }
            } else {
                PageHeading("回顾", back) {
                    if (drill.focus.metric == ReviewMetric.Artist && drill.focus.id != null) {
                        TextButton(onClick = { drill.focus.id?.let(openArtist) }) { Text("画师档案", style = T.bodySm, color = OnMid) }
                    }
                    AmountToggle(hidden, toggle)
                }
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(name, style = T.titleSm, color = Paper, fontWeight = FontWeight.SemiBold)
                Text(buildString {
                    if (drill.focus.metric != ReviewMetric.All) append("${drill.period.label} · ")
                    append("${list.size} 件")
                    if (!hidden && slice != null) {
                        val label = when (drill.focus.metric) {
                            ReviewMetric.Role -> "分摊"
                            ReviewMetric.Artist -> "份额"
                            else -> "合计"
                        }
                        append(" · $label ${money(slice.spend)}")
                    }
                }, style = T.bodySm, color = OnMid)
            }
            if (list.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("此范围暂无稿件", color = OnMid, style = T.body)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns.coerceIn(2, 4)),
                    state = gridState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .then(if (canSelect) Modifier.gridDragSelect(items = list, state = drag) else Modifier),
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = 6.dp,
                        bottom = if (selecting) 104.dp + navBottom else 6.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    gridItems(list, key = { it.id }) { art ->
                        val isSel = selecting && drag.isSelected(art)
                        ReviewCard(
                            art = art,
                            lib = lib,
                            amount = book.amountFor(art, drill.focus),
                            hidden = hidden,
                            selecting = selecting,
                            selected = isSel,
                        ) { expand ->
                            if (selecting) {
                                if (drag.isSelected(art)) drag.removeSelected(art) else drag.addSelected(art)
                            } else {
                                drill.session.open(list, art.id, gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
                                openArt(list, art.id, name, expand)
                            }
                        }
                    }
                }
                if (!selecting) {
                    PrimaryButton(
                        "用这 ${list.size} 件做海报",
                        { if (slice != null) poster(drill.period, slice) },
                        Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
        }
        if (selecting) {
            SelectionActions(
                targets = selection,
                onAssign = { onAssign(selection) },
                onMerge = { onMerge(selection) },
                onDelete = { onDelete(selection) },
                onExport = onExport?.let { cb -> { cb(selection) } },
                onPoster = {
                    if (selection.isNotEmpty() && slice != null) {
                        poster(drill.period, slice.copy(arts = selection))
                    }
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/** 复用图库的缩略图与版本条。金额用本次回顾的口径，原 Art 始终不变。 */
@Composable
private fun ReviewCard(
    art: Art,
    lib: Library,
    amount: Long?,
    hidden: Boolean,
    modifier: Modifier = Modifier,
    selecting: Boolean = false,
    selected: Boolean = false,
    open: (expand: Boolean) -> Unit,
) {
    Column(modifier) {
        val showTitle = LocalShowCardTitle.current
        CompositionLocalProvider(LocalHidePrices provides true, LocalShowCardTitle provides false) {
            ArtCard(
                art = art,
                lib = lib,
                selecting = selecting,
                selected = selected,
                onLongClick = null,
                onClick = { open(false) },
                onExpandVersions = if (selecting) null else ({ open(true) }),
            )
        }
        if (showTitle || !hidden) {
            Column(Modifier.fillMaxWidth().clickable { open(false) }.padding(horizontal = 2.dp, vertical = 6.dp)) {
                if (showTitle) Text(art.title.ifBlank { "未命名" }, style = T.label, color = OnMid)
                if (!hidden) Text(amount?.let { money(it) } ?: "未记价", style = T.bodySm, color = if (amount == null) Muted else Accent)
            }
        }
    }
}
