package com.yejing.artvault

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** 60 件限制一张长图，4 张限制一次保存，不限制可供挑选的作品总数。 */
const val POSTER_MAX_SLOTS = 60
const val POSTER_MAX_PAGES = 4
const val POSTER_EXPORT_WIDTH = 2160
const val POSTER_PREVIEW_WIDTH = 864
internal const val POSTER_MAX_HEIGHT = 15800
internal const val POSTER_DESIGN_WIDTH = 1080f

enum class PosterFit(val label: String) { Whole("完整留白"), Crop("居中裁切") }
enum class PosterMat(val label: String) { Paper("随纸张"), Light("浅衬"), Dark("深衬") }

internal data class PosterRequest(
    val arts: List<Art>,
    val filter: Filter,
    val stamp: String? = null,
    val title: String? = null,
) {
    companion object {
        fun fromReview(period: ReviewPeriod, slice: ReviewSlice): PosterRequest {
            val metric = slice.focus.metric
            val role = slice.focus.id?.takeIf { metric == ReviewMetric.Role }
            val artist = slice.focus.id?.takeIf { metric == ReviewMetric.Artist }
            val suffix = when {
                period.month != null -> "月度回顾"
                period.year != null -> "年度回顾"
                else -> "稿件回顾"
            }
            // 私人记账分类（例如单件最高、未记价）不出现在对外图片上。
            val title = if (role != null || artist != null) "${slice.name} · $suffix" else suffix
            return PosterRequest(slice.arts, Filter(roleIds = setOfNotNull(role), artistId = artist), period.stamp, title)
        }
    }
}

/** 只在海报会话里选版、挑图和改顺序，绝不改 Art 或版本主图标识。 */
internal data class PosterPick(val art: Art, val version: Ver? = art.primary, val included: Boolean = true) {
    val id get() = art.id
    val month = art.reviewMonth()
}

internal fun posterPicks(arts: List<Art>): List<PosterPick> = arts.distinctBy { it.id }
    .sortedBy { Dates.sortKey(it.receivedAt).takeUnless { key -> key == Long.MIN_VALUE } ?: Long.MAX_VALUE }
    .map { PosterPick(it) }

internal fun List<PosterPick>.byPosterMonth(group: Boolean) =
    if (group) sortedBy { it.month ?: Int.MAX_VALUE } else this

internal fun List<PosterPick>.pinPosterPick(id: String, group: Boolean): List<PosterPick> {
    val from = indexOfFirst { it.id == id }
    if (from < 0) return this
    val first = if (group) indexOfFirst { it.month == this[from].month } else 0
    return toMutableList().apply { add(first, removeAt(from)) }
}

internal fun posterBatch(page: Int, pageCount: Int): IntRange {
    if (pageCount <= 0) return IntRange.EMPTY
    val start = page.coerceIn(0, pageCount - 1) / POSTER_MAX_PAGES * POSTER_MAX_PAGES
    return start until min(start + POSTER_MAX_PAGES, pageCount)
}

internal data class PosterRatio(val month: Int?, val heightOverWidth: Float)
internal data class PosterCell(val index: Int, val x: Float, val y: Float, val width: Float, val height: Float)
internal data class PosterMonth(val key: Int?, val y: Float, val count: Int)
internal data class PosterPage(
    val cells: List<PosterCell>,
    val months: List<PosterMonth>,
    val bottom: Float,
    val height: Float,
    val start: Int = cells.first().index,
    val end: Int = cells.last().index + 1,
)

/** 以 1080 为统一排版宽度。高度按实际导出分辨率限制，预览只缩放，不重新分页。 */
internal class PosterLayout(
    val columns: Int,
    val style: PosterStyle,
    val fit: PosterFit,
    val groupByMonth: Boolean,
    val width: Int,
    val header: Float,
    maxPixelsHigh: Int = POSTER_MAX_HEIGHT,
) {
    init {
        require(columns in 2..4 && width in 1..POSTER_EXPORT_WIDTH)
    }
    val pad = if (style == PosterStyle.Museum) 66f else 54f
    val gap = if (style == PosterStyle.Polaroid) 26f else 24f
    val frame = if (style == PosterStyle.Polaroid) 14f else 0f
    val chin = if (style == PosterStyle.Polaroid) 46f else 0f
    private val limit = (min(maxPixelsHigh, POSTER_MAX_HEIGHT) - 1) * POSTER_DESIGN_WIDTH / width

    private fun itemRatio(item: PosterRatio): Float =
        item.heightOverWidth.takeIf { it.isFinite() && it > 0f } ?: 1f

    private fun spanFor(ratio: Float, colCount: Int): Int {
        if (fit != PosterFit.Whole || colCount <= 1) return 1
        return when {
            colCount == 2 -> if (ratio < .52f) 2 else 1
            ratio < .36f -> colCount
            ratio < .58f -> 2
            else -> 1
        }
    }

    private fun pickColumn(next: FloatArray, span: Int): Pair<Int, Float> {
        if (span >= next.size) return 0 to next.maxOrNull()!!
        if (span == 1) {
            val col = next.indices.minBy { next[it] }
            return col to next[col]
        }
        var bestCol = 0
        var bestScore = Float.MAX_VALUE
        for (c in 0..(next.size - span)) {
            var top = next[c]
            var lo = next[c]
            for (k in c + 1 until c + span) {
                if (next[k] > top) top = next[k]
                if (next[k] < lo) lo = next[k]
            }
            val score = top + (top - lo) * 0.45f
            if (score < bestScore) {
                bestScore = score
                bestCol = c
            }
        }
        var y = next[bestCol]
        for (k in bestCol + 1 until bestCol + span) if (next[k] > y) y = next[k]
        return bestCol to y
    }

    private fun placeOne(
        index: Int,
        item: PosterRatio,
        next: FloatArray,
        full: Float,
        colW: Float,
        available: Float,
    ): PosterCell? {
        val ratio = itemRatio(item)
        val span = spanFor(ratio, next.size)
        val (col, y) = pickColumn(next, span)
        val aspect = if (fit == PosterFit.Whole) ratio.coerceIn(.25f, 3.25f) else ratio.coerceIn(.55f, 2f)
        val w = when {
            next.size == 1 -> min(full, 1320f / aspect + 2 * frame)
            span >= next.size -> full
            else -> span * colW + (span - 1) * gap
        }
        val x = if (next.size == 1) (POSTER_DESIGN_WIDTH - w) / 2 else pad + col * (colW + gap)
        val h = (w - frame * 2) * aspect + frame + chin
        if (y + h > available) return null
        for (c in col until min(next.size, col + span)) next[c] = y + h + gap
        return PosterCell(index, x, y, w, h)
    }

    private fun place(items: List<PosterRatio>, start: Int, until: Int, available: Float): PosterPage? {
        val cells = ArrayList<PosterCell>()
        val months = ArrayList<PosterMonth>()
        var next = FloatArray(min(columns, items.size - start)) { header }
        val full = POSTER_DESIGN_WIDTH - 2 * pad
        var bottom = header
        var i = start
        while (i < until) {
            val item = items[i]
            val newMonth = groupByMonth && (i == start || item.month != items[i - 1].month)
            val top = bottom + if (i == start) 0f else 32f
            if (newMonth) {
                // 一两件的月份按实际件数分列，避免右侧留下整列空白。
                var count = 1
                while (count < columns && i + count < items.size && items[i + count].month == item.month) count++
                next = FloatArray(count) { top + 78f }
            }
            val colW = (full - (next.size - 1) * gap) / next.size
            val span = spanFor(itemRatio(item), next.size)
            val barrierGap = when {
                next.size < 2 || span == 1 -> 0f
                span >= next.size -> next.maxOrNull()!! - next.minOrNull()!!
                else -> {
                    val (c, y) = pickColumn(next, span)
                    var lo = y
                    for (k in c until c + span) if (next[k] < lo) lo = next[k]
                    y - lo
                }
            }
            // 宽图即将跨列拉齐且前方列高落差大时，在同月后方 4 张内前瞻捞 1–2 张普通图垫平低列。
            // 仅当整个连续区间 [i, clusterEnd) 都能落在本页时才提交，保证页内索引连续无漏图。
            var committedCluster = false
            if (barrierGap > colW * 0.40f) {
                var lookEnd = min(until, i + 5)
                if (groupByMonth) {
                    var mEnd = i + 1
                    while (mEnd < lookEnd && items[mEnd].month == item.month) mEnd++
                    lookEnd = mEnd
                }
                if (lookEnd > i + 1) {
                    val simNext = next.copyOf()
                    val simCells = ArrayList<PosterCell>()
                    val pulled = HashSet<Int>()
                    val maxPulls = min(next.size - 1, 2)
                    var simOk = true
                    repeat(maxPulls) {
                        if (!simOk) return@repeat
                        val (minY, targetY) = if (span >= simNext.size) {
                            simNext.minOrNull()!! to simNext.maxOrNull()!!
                        } else {
                            val (c, yTop) = pickColumn(simNext, span)
                            var lo = yTop
                            for (k in c until c + span) if (simNext[k] < lo) lo = simNext[k]
                            lo to yTop
                        }
                        val curGap = targetY - minY
                        if (curGap <= colW * 0.35f) return@repeat
                        var bestK = -1
                        var bestDiff = curGap * 0.72f
                        for (k in (i + 1) until lookEnd) {
                            if (k in pulled) continue
                            val r = itemRatio(items[k])
                            if (spanFor(r, simNext.size) != 1) continue
                            val hEst = (colW - frame * 2) * r.coerceIn(.25f, 3.25f) + frame + chin
                            val diff = abs((minY + hEst) - targetY)
                            if (diff < bestDiff) {
                                bestDiff = diff
                                bestK = k
                            }
                        }
                        if (bestK > 0) {
                            val placed = placeOne(bestK, items[bestK], simNext, full, colW, available)
                            if (placed == null) simOk = false
                            else {
                                pulled += bestK
                                simCells += placed
                            }
                        }
                    }
                    if (simOk && pulled.isNotEmpty()) {
                        val clusterEnd = pulled.max() + 1
                        val banner = placeOne(i, item, simNext, full, colW, available)
                        if (banner != null) {
                            simCells += banner
                            for (r in (i + 1) until clusterEnd) {
                                if (r in pulled) continue
                                val extra = placeOne(r, items[r], simNext, full, colW, available)
                                if (extra == null) { simOk = false; break }
                                simCells += extra
                            }
                            if (simOk) {
                                if (newMonth) months += PosterMonth(item.month, top, 0)
                                if (groupByMonth) months[months.lastIndex] =
                                    months.last().copy(count = months.last().count + simCells.size)
                                cells += simCells
                                simNext.copyInto(next)
                                for (c in simCells) bottom = max(bottom, c.y + c.height)
                                i = clusterEnd
                                committedCluster = true
                            }
                        }
                    }
                }
            }
            if (committedCluster) continue
            val placed = placeOne(i, item, next, full, colW, available) ?: break
            if (newMonth) months += PosterMonth(item.month, top, 0)
            if (groupByMonth) months[months.lastIndex] = months.last().copy(count = months.last().count + 1)
            cells += placed
            bottom = max(bottom, placed.y + placed.height)
            i++
        }
        return if (cells.isEmpty()) null else PosterPage(cells, months, bottom, bottom, start = start, end = i)
    }

    fun pages(
        items: List<PosterRatio>,
        footerHeight: (start: Int, end: Int) -> Float,
    ): List<PosterPage> {
        val pages = arrayListOf<PosterPage>()
        // 收紧到实际页脚所需高度。页内画师名单只随前缀增长，不会反复增删最后一格。
        fun page(start: Int, end: Int): PosterPage {
            var body = place(items, start, end, limit)
            while (body != null) {
                val foot = footerHeight(start, body.end)
                if (body.bottom + foot <= limit) return body.copy(height = body.bottom + foot)
                val oldEnd = body.end
                body = place(items, start, oldEnd - 1, limit - foot)
                    ?: if (oldEnd > start + 1) place(items, start, start + 1, limit) else null
            }
            throw IllegalArgumentException("海报文字过长或画布空间不足，请缩短标题、关闭部分落款或降低宽度")
        }

        var start = 0
        while (start < items.size) {
            val remaining = items.size - start
            val maxCount = if (groupByMonth) POSTER_MAX_SLOTS else {
                val estimatedPages = ceil(remaining.toDouble() / POSTER_MAX_SLOTS).toInt()
                ceil(remaining.toDouble() / estimatedPages).toInt()
            }
            var current = page(start, min(start + maxCount, items.size))
            val boundary = current.end
            if (groupByMonth && boundary < items.size && items[boundary - 1].month == items[boundary].month) {
                val month = items[boundary].month
                var first = boundary - 1
                while (first > start && items[first - 1].month == month) first--
                if (first > start) {
                    var end = boundary + 1
                    while (end < items.size && items[end].month == month && end - first <= POSTER_MAX_SLOTS) end++
                    // 整月能独立成页就把它留给下一页。月本身过长时允许连续拆分。
                    if (end - first <= POSTER_MAX_SLOTS && page(first, end).end == end) current = page(start, first)
                }
            }
            pages += current
            start = current.end
        }
        // 当高度先于件数到顶，尝试均衡最后两页，避免单张尾页。
        if (!groupByMonth && pages.size >= 2) {
            val a = pages[pages.lastIndex - 1]
            val b = pages.last()
            val mid = (a.start + b.end + 1) / 2
            if (mid < b.start) {
                val first = page(a.start, mid)
                val last = page(mid, b.end)
                if (first.end == mid && last.end == b.end) {
                    pages[pages.lastIndex - 1] = first
                    pages[pages.lastIndex] = last
                }
            }
        }
        return pages
    }
}
