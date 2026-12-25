package com.yejing.artvault.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class ReviewPage(val title: String) { Time("时间"), Roles("角色"), Artists("画师") }

internal class DesktopReviewState {
    var period by mutableStateOf<ReviewPeriod?>(null)
        private set
    var page by mutableStateOf(ReviewPage.Time)
    var focus by mutableStateOf<ReviewFocus?>(null)
    var sort by mutableStateOf(ReviewSort.Spend)
    var roleSearch by mutableStateOf("")
    var artistSearch by mutableStateOf("")
    private val positions = mutableMapOf<ReviewPage, LazyListState>()
    fun position() = positions.getOrPut(page) { LazyListState() }

    fun select(value: ReviewPeriod) {
        if (period == value) return
        period = value
        focus = null
        positions.clear()
    }
}

private fun yuan(value: Long?) = value?.let { "¥" + String.format(java.util.Locale.US, "%,d", it) } ?: "未记价"

@Composable
fun DesktopStatsView(state: DesktopVaultState) {
    val ui = state.activeTab.review
    val index = remember(state.arts) { ReviewIndex(state.arts) }
    val period = ui.period ?: index.initialPeriod
    val book = remember(index, period, state.tax, state.artists, state.dataRevision) {
        ReviewBook(index.works(period), state.tax, state.artists)
    }
    val hide = state.hidePrices
    val focus = ui.focus
    val detail = focus?.let { book.resolve(it) }
    val coroutine = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    LaunchedEffect(focus, hide, detail) {
        if (focus != null && (detail == null || hide && focus.metric == ReviewMetric.Highest)) ui.focus = null
    }
    Column(Modifier.fillMaxSize().background(Ink).padding(horizontal = 22.dp, vertical = 18.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (focus != null) DIconButton(DI.Back, onClick = { ui.focus = null })
            Text(if (focus == null) "回顾" else detail?.name.orEmpty(), fontSize = 22.sp, fontWeight = FontWeight.Bold,
                color = Paper, maxLines = 1)
            ReviewPeriodPicker(index, period, ui::select)
            DButton(if (hide) "显示金额" else "隐藏金额", icon = if (hide) DI.EyeOff else DI.Eye, onClick = state::toggleHidePrices)
            if (focus == null) DButton(if (exporting) "正在生成…" else "本期账单 CSV", enabled = !exporting && !hide && book.total.count > 0,
                icon = DI.Receipt, onClick = {
                    val root = state.root ?: return@DButton
                    val tax = state.tax
                    val names = state.names
                    val folders = state.folders
                    exporting = true
                    coroutine.launch {
                        try {
                            val out = withContext(Dispatchers.IO) {
                                CsvExport.exportLedger(root, book.total.arts, tax, names, folders)
                            }
                            state.showToast("已导出${period.label}账单 · ${book.total.count} 件")
                            DesktopOsActions.revealInExplorer(out)
                        } catch (e: java.util.concurrent.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            state.showToast(e.message ?: "账单导出失败")
                        } finally {
                            exporting = false
                        }
                    }
                })
        }
        Spacer(Modifier.height(18.dp))
        if (focus != null) {
            if (detail != null && !(hide && focus.metric == ReviewMetric.Highest)) {
                ReviewDetailList(state, book, detail, hide)
            }
            return@Column
        }
        val scroll = ui.position()
        val persons = when (ui.page) {
            ReviewPage.Roles -> book.roles
            ReviewPage.Artists -> book.painters
            ReviewPage.Time -> emptyList()
        }
        val search = if (ui.page == ReviewPage.Roles) ui.roleSearch else ui.artistSearch
        val sort = if (hide) ReviewSort.Count else ui.sort
        val ranked = remember(persons, search, sort, hide) { persons.ranked(search, sort, hide) }
        val breakdown = remember(index, period) { index.breakdown(period) }
        val open: (ReviewSlice) -> Unit = { if (it.count > 0) ui.focus = it.focus }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp), state = scroll,
                verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                item("overview") { ReviewSummary(book, hide, open) }
                item("sections") {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        GlassSegmented(ReviewPage.entries.map { it.title }, ui.page.ordinal,
                            { ui.page = ReviewPage.entries[it] }, Modifier.width(248.dp))
                        if (ui.page != ReviewPage.Time) {
                            DTextField(search, {
                                if (ui.page == ReviewPage.Roles) ui.roleSearch = it else ui.artistSearch = it
                                coroutine.launch { scroll.scrollToItem(0) }
                            }, if (ui.page == ReviewPage.Roles) "搜索角色、世界观" else "搜索画师、别名", Modifier.width(186.dp))
                            if (hide) Text("按件数", color = Muted, fontSize = 12.sp)
                            else ReviewSort.entries.forEach { order ->
                                DChip(order.label, selected = order == sort) { ui.sort = order }
                            }
                        }
                    }
                }
                if (book.total.count == 0) {
                    item { DEmptyState("这段时间没有收稿", "试试切换年份或查看日期未记的稿件") }
                } else if (ui.page == ReviewPage.Time) {
                    if (breakdown.isNotEmpty()) item("chart") { ReviewChart(breakdown, hide, ui::select) }
                    items(breakdown.filter { it.slice.count > 0 }.reversed(), key = { it.period.label }) { row ->
                        ReviewListRow(row.period.label, row.slice, hide, null) { ui.select(row.period) }
                    }
                    if (breakdown.isEmpty()) {
                        items(book.total.arts, key = { it.id }) { art ->
                            ReviewArtRow(state, art, book.total, art.priceTotal, hide)
                        }
                    }
                } else {
                    if (search.isBlank()) {
                        val other = if (ui.page == ReviewPage.Roles) listOf(book.unassigned) else listOf(book.noArtist, book.selfMade)
                        items(other.filter { it.count > 0 }, key = { it.focus.metric }) { row ->
                            ReviewListRow(row.name, row, hide, null) { open(row) }
                        }
                    }
                    if (ranked.isEmpty() && search.isNotBlank()) item { DEmptyState("没有匹配的${ui.page.title}") }
                    val max = ranked.firstOrNull()?.metric(sort)?.coerceAtLeast(1L) ?: 1L
                    items(ranked, key = { it.focus.id!! }) { row ->
                        ReviewListRow(row.name, row, hide, row.metric(sort).toFloat() / max) { open(row) }
                    }
                }
            }
            DVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

private fun ReviewSlice.metric(sort: ReviewSort): Long = when (sort) {
    ReviewSort.Spend -> spend ?: 0
    ReviewSort.Count -> count.toLong()
    ReviewSort.Average -> paidAverage ?: 0
}

@Composable
private fun ReviewPeriodPicker(index: ReviewIndex, selected: ReviewPeriod, pick: (ReviewPeriod) -> Unit) {
    var yearsOpen by remember { mutableStateOf(false) }
    var monthsOpen by remember { mutableStateOf(false) }
    Box {
        DButton(when {
            selected.undated -> "日期未记"
            selected.year == null -> "全部年份"
            else -> "${selected.year} 年"
        }, icon = DI.Calendar, onClick = { yearsOpen = true })
        DropdownMenu(yearsOpen, { yearsOpen = false }, modifier = Modifier.background(CardBg)) {
            val choices = listOf(ReviewPeriod()) + index.years.map { ReviewPeriod(it) } +
                if (index.hasUndated) listOf(ReviewPeriod(undated = true)) else emptyList()
            choices.forEach { item ->
                DropdownMenuItem(text = { Text(item.label, color = Paper, fontSize = 13.sp) }, onClick = {
                    yearsOpen = false
                    pick(item)
                })
            }
        }
    }
    if (selected.year != null) Box {
        DButton(selected.month?.let { "$it 月" } ?: "全年", icon = DI.ChevronDown, onClick = { monthsOpen = true })
        DropdownMenu(monthsOpen, { monthsOpen = false }, modifier = Modifier.background(CardBg)) {
            val year = ReviewPeriod(selected.year)
            DropdownMenuItem(text = { Text("全年", color = Paper) }, onClick = { monthsOpen = false; pick(year) })
            for (row in index.breakdown(year)) DropdownMenuItem(
                text = { Text("${row.period.month} 月  ·  ${row.slice.count} 件", color = if (row.slice.count > 0) Paper else Muted, fontSize = 12.sp) },
                enabled = row.slice.count > 0, onClick = { monthsOpen = false; pick(row.period) })
        }
    }
}

private fun Modifier.reviewPanel() = clip(RoundedCornerShape(14.dp)).background(CardBg)
    .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp))

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewSummary(book: ReviewBook, hide: Boolean, open: (ReviewSlice) -> Unit) {
    val total = book.total
    Column(Modifier.fillMaxWidth().reviewPanel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = 4,
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            @Composable fun metric(name: String, value: String, src: ReviewSlice, color: Color) {
                Column(Modifier.weight(1f).widthIn(min = 136.dp).clip(RoundedCornerShape(9.dp))
                    .clickable(enabled = src.count > 0) { open(src) }.padding(horizontal = 8.dp, vertical = 4.dp)) {
                    Text(name, color = Muted, fontSize = 12.sp)
                    Text(value, color = color, fontSize = if (value.length > 11) 18.sp else 23.sp, fontWeight = FontWeight.Bold)
                }
            }
            metric("收稿", "${total.count} 件", total, if (hide) Accent else Paper)
            if (!hide) {
                metric("本期支出", yuan(total.spend), total, Accent)
                metric("付费均价", total.paidAverage?.let(::yuan) ?: "—", book.paid, Paper)
                book.highest?.let { top -> metric("单件最高", yuan(top.arts.first().priceTotal), top, Paper) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(book.total, book.paid, book.free, book.missing, book.selfMade).forEach { part ->
                DChip("${part.name}  ${part.count}", part == total) { open(part) }
            }
        }
    }
}

@Composable
private fun ReviewChart(rows: List<ReviewTimeRow>, hide: Boolean, select: (ReviewPeriod) -> Unit) {
    val max = rows.maxOf { if (hide) it.slice.count.toLong() else it.slice.spend ?: 0 }.coerceAtLeast(1L)
    Column(Modifier.fillMaxWidth().reviewPanel().padding(16.dp)) {
        Text(if (hide) "收稿件数" else "收稿支出", color = Paper, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Spacer(Modifier.height(8.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cell = (maxWidth / rows.size).coerceIn(52.dp, 144.dp)
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.Bottom) {
                rows.forEach { row ->
                    val slice = row.slice
                    val amount = if (hide) slice.count.toLong() else slice.spend
                    val h = if (slice.count == 0 || amount == null) 0f else (amount.toFloat() / max).coerceIn(.025f, 1f)
                    Column(Modifier.width(cell).clip(RoundedCornerShape(6.dp)).clickable(enabled = slice.count != 0) {
                        select(row.period)
                    }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                        Text(when {
                            slice.count == 0 -> ""
                            hide -> "${slice.count} 件"
                            amount == null -> "未记"
                            else -> yuan(amount)
                        }, color = OnMid, fontSize = 10.5.sp)
                        Spacer(Modifier.height(5.dp))
                        Box(Modifier.width(cell * .6f).height((112f * h).dp.coerceAtLeast(2.dp))
                            .background(if (h > 0f) Accent else OutlineSoft, RoundedCornerShape(5.dp)))
                        Spacer(Modifier.height(7.dp))
                        Text(row.period.month?.let { "$it 月" } ?: row.period.label, fontSize = 11.sp, color = Muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewListRow(title: String, row: ReviewSlice, hide: Boolean, ratio: Float?, open: () -> Unit) {
    Column(Modifier.fillMaxWidth().reviewPanel().clickable(onClick = open).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, color = Paper, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text("${row.count} 件", color = OnMid, fontSize = 12.sp)
            if (!hide) {
                Text("付费均价 " + (row.paidAverage?.let(::yuan) ?: "—"), color = Muted, fontSize = 11.5.sp)
                Text(yuan(row.spend), color = Paper, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            DIcon(DI.ChevronRight, Muted, size = 14.dp)
        }
        if (ratio != null) {
            Spacer(Modifier.height(9.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).background(CHigh, RoundedCornerShape(4.dp))) {
                Box(Modifier.fillMaxWidth(ratio.coerceIn(0f, 1f)).fillMaxHeight().background(Accent, RoundedCornerShape(4.dp)))
            }
        }
    }
}

@Composable
private fun ReviewDetailList(state: DesktopVaultState, book: ReviewBook, slice: ReviewSlice, hide: Boolean) {
    val scroll = remember(slice.focus) { LazyListState() }
    val caption = when (slice.focus.metric) {
        ReviewMetric.Role -> "分摊"
        ReviewMetric.Artist -> "分账"
        else -> "支出"
    }
    Text("${slice.count} 件" + if (hide) "" else "   ·   $caption ${yuan(slice.spend)}",
        color = OnMid, fontSize = 13.sp, modifier = Modifier.padding(bottom = 14.dp))
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp), state = scroll, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(slice.arts, key = { it.id }) { art -> ReviewArtRow(state, art, slice, book.amountFor(art, slice.focus), hide) }
        }
        DVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun ReviewArtRow(state: DesktopVaultState, art: Art, source: ReviewSlice, amount: Long?, hide: Boolean) {
    val thumb = art.primary?.let { state.lib?.thumb(it) }
    val image = rememberThumbBitmap(thumb)
    Row(Modifier.fillMaxWidth().reviewPanel().clickable { state.openLightbox(art.id, order = source.arts) }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)).background(CHigh)) {
            if (image != null) Image(image, art.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(art.title.ifBlank { "未命名" }, color = Paper, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOf(Dates.datePart(art.receivedAt), if (art.selfMade) "自制" else state.names.artistsText(art))
                .filter { it.isNotBlank() }.joinToString("  ·  "), color = Muted, fontSize = 12.sp)
        }
        if (!hide) {
            if (amount != art.priceTotal) Text("整件 ${yuan(art.priceTotal)}", color = Muted, fontSize = 11.sp)
            Text(yuan(amount), color = Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        DIcon(DI.ChevronRight, Muted, size = 14.dp)
    }
}
