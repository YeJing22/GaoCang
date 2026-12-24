package com.yejing.artvault

import java.util.Locale

/** 收稿所属月份。保留库中记录的日历日期，时区仅用于同一批稿的先后排序。 */
fun Art.reviewMonth(): Int? {
    val text = receivedAt?.trim() ?: return null
    if (Dates.sortKey(text) == Long.MIN_VALUE) return null
    return text.substring(0, 4).toInt() * 100 + text.substring(5, 7).toInt()
}

data class ReviewPeriod(val year: Int? = null, val month: Int? = null, val undated: Boolean = false) {
    init {
        require(month == null || (year != null && month in 1..12))
        require(!undated || year == null)
    }

    val label: String get() = when {
        undated -> "日期未记"
        year == null -> "全部年份"
        month == null -> "${year} 年"
        else -> "${year} 年 ${month} 月"
    }
    val stamp: String? get() = when {
        year == null -> null
        month == null -> year.toString()
        else -> "%04d.%02d".format(Locale.ROOT, year, month)
    }
}

enum class ReviewMetric(val title: String) {
    All("全部稿件"), Paid("付费"), Free("无偿"), Missing("未记价"), SelfMade("自制"),
    Highest("单件最高"), Role("角色"), Unassigned("未归入主角色"), Artist("画师"), NoArtist("待填画师")
}

enum class ReviewSort(val label: String) { Spend("按支出"), Count("按件数"), Average("按均价") }

/** 下钻条件只存语义和实体 ID，编辑或重命名回来后重新解析。 */
data class ReviewFocus(val metric: ReviewMetric, val id: String? = null)

data class ReviewSlice(
    val focus: ReviewFocus,
    val name: String,
    val arts: List<Art>,
    val spend: Long?,
    val paidAverage: Long?,
    val aliases: List<String> = emptyList(),
) {
    val count: Int get() = arts.size
}

private fun slice(
    metric: ReviewMetric,
    arts: List<Art>,
    id: String? = null,
    name: String = metric.title,
    aliases: List<String> = emptyList(),
    price: (Art) -> Long? = { it.priceTotal },
): ReviewSlice {
    var total = 0L
    var recorded = 0
    var paid = 0
    for (art in arts) {
        val amount = price(art) ?: continue
        total += amount
        recorded++
        if (amount != 0L) paid++
    }
    return ReviewSlice(ReviewFocus(metric, id), name, arts, total.takeIf { recorded != 0 },
        if (paid == 0) null else total / paid, aliases)
}

data class ReviewTimeRow(val period: ReviewPeriod, val slice: ReviewSlice)

class ReviewIndex(arts: List<Art>) {
    private val all = arts.filter { it.counted }.distinctBy { it.id }.sortedByDescending { Dates.sortKey(it.receivedAt) }
    private val byMonth = all.groupBy { it.reviewMonth() }
    private val byYear = all.groupBy { it.reviewMonth()?.div(100) }
    val years = byYear.keys.filterNotNull().sortedDescending()
    val hasUndated get() = null in byYear
    val initialPeriod = ReviewPeriod(years.firstOrNull())

    fun works(period: ReviewPeriod): List<Art> = when {
        period.undated -> byYear[null].orEmpty()
        period.year == null -> all
        period.month == null -> byYear[period.year].orEmpty()
        else -> byMonth[period.year * 100 + period.month].orEmpty()
    }

    /** 最近有收稿的月份为右端，空月也占一格。金额缺失和已记录 0 元保持区分。 */
    fun recentMonths(count: Int): List<ReviewTimeRow> {
        val end = byMonth.keys.filterNotNull().maxOrNull() ?: return emptyList()
        val last = java.time.YearMonth.of(end / 100, end % 100)
        return (count - 1 downTo 0).map { offset ->
            val time = last.minusMonths(offset.toLong())
            val p = ReviewPeriod(time.year, time.monthValue)
            ReviewTimeRow(p, slice(ReviewMetric.All, works(p)))
        }
    }

    fun breakdown(period: ReviewPeriod): List<ReviewTimeRow> {
        val periods = when {
            period.undated || period.month != null -> emptyList()
            period.year != null -> (1..12).map { ReviewPeriod(period.year, it) }
            else -> years.map { ReviewPeriod(it) } + if (hasUndated) listOf(ReviewPeriod(undated = true)) else emptyList()
        }
        return periods.map { ReviewTimeRow(it, slice(ReviewMetric.All, works(it))) }
    }
}

/** 每槽计一次。自制是独立属性，可能同时属于无偿或未记价。 */
class ReviewBook(arts: List<Art>, tax: Taxonomy, artists: ArtistBook) {
    private val works = arts.filter { it.counted }.distinctBy { it.id }
    val total = slice(ReviewMetric.All, works)
    val paid = slice(ReviewMetric.Paid, works.filter { it.priceTotal != null && it.priceTotal != 0L })
    val free = slice(ReviewMetric.Free, works.filter { it.priceTotal == 0L })
    val missing = slice(ReviewMetric.Missing, works.filter { it.priceTotal == null })
    val selfMade = slice(ReviewMetric.SelfMade, works.filter { it.selfMade })
    val highest = works.mapNotNull { it.priceTotal }.maxOrNull()?.let { max ->
        slice(ReviewMetric.Highest, works.filter { it.priceTotal == max })
    }
    val noArtist = slice(ReviewMetric.NoArtist, works.filter { !it.selfMade && it.allArtistIds.isEmpty() })
    private val pets = tax.roles.filter { it.pet }.mapTo(hashSetOf()) { it.id }
    val unassigned = slice(ReviewMetric.Unassigned, works.filter { art -> art.roleIds.none { it !in pets } })

    fun amountFor(art: Art, focus: ReviewFocus): Long? {
        val id = focus.id ?: return art.priceTotal
        return when (focus.metric) {
            ReviewMetric.Role -> if (art.priceTotal == null || id in pets) null else art.shareFor(id, pets)
            ReviewMetric.Artist -> art.artistShareFor(id)
            else -> art.priceTotal
        }
    }

    val roles by lazy {
        val people = tax.roles.associateBy { it.id }
        val duplicateNames = tax.roles.filterNot { it.pet }.groupingBy { it.name }.eachCount()
        val matches = linkedMapOf<String, MutableList<Art>>()
        works.forEach { art ->
            // 只有附属角色时绝不调用 shareFor 的旧版兜底逻辑，整个槽归入未分配。
            art.roleIds.distinct().filterNot { it in pets }.forEach { id -> matches.getOrPut(id) { arrayListOf() }.add(art) }
        }
        matches.map { (id, list) ->
            val role = people[id]
            val name = when {
                role == null -> VaultNames.MISSING
                duplicateNames[role.name] == 1 -> role.name
                else -> "${role.name}（${tax.worldName(role.worldId) ?: "未归入世界观"}）"
            }
            val focus = ReviewFocus(ReviewMetric.Role, id)
            slice(ReviewMetric.Role, list, id, name, listOfNotNull(tax.worldName(role?.worldId))) { amountFor(it, focus) }
        }
    }

    val painters by lazy {
        val book = artists.all.associateBy { it.id }
        val matches = linkedMapOf<String, MutableList<Art>>()
        works.forEach { art ->
            art.allArtistIds.distinct().forEach { id -> matches.getOrPut(id) { arrayListOf() }.add(art) }
        }
        matches.map { (id, list) ->
            val artist = book[id]
            val focus = ReviewFocus(ReviewMetric.Artist, id)
            slice(ReviewMetric.Artist, list, id, artist?.name ?: VaultNames.MISSING, artist?.aliases.orEmpty()) { amountFor(it, focus) }
        }
    }

    fun resolve(focus: ReviewFocus): ReviewSlice? = when (focus.metric) {
        ReviewMetric.All -> total
        ReviewMetric.Paid -> paid
        ReviewMetric.Free -> free
        ReviewMetric.Missing -> missing
        ReviewMetric.Highest -> highest
        ReviewMetric.SelfMade -> selfMade
        ReviewMetric.NoArtist -> noArtist
        ReviewMetric.Unassigned -> unassigned
        ReviewMetric.Role -> roles.find { it.focus == focus }
        ReviewMetric.Artist -> painters.find { it.focus == focus }
    }
}

fun List<ReviewSlice>.ranked(query: String, sort: ReviewSort, hidePrices: Boolean): List<ReviewSlice> {
    val key = query.trim()
    val filtered = if (key.isEmpty()) this else filter {
        it.name.contains(key, true) || it.aliases.any { alias -> alias.contains(key, true) }
    }
    // 隐私态下连同件数的次序也不能透露金额。
    val order = when (if (hidePrices) ReviewSort.Count else sort) {
        ReviewSort.Count -> compareByDescending<ReviewSlice> { it.count }
        ReviewSort.Spend -> compareByDescending<ReviewSlice> { it.spend }.thenByDescending { it.count }
        ReviewSort.Average -> compareByDescending<ReviewSlice> { it.paidAverage }.thenByDescending { it.count }
    }
    return filtered.sortedWith(order.thenBy { it.name }.thenBy { it.focus.id })
}
