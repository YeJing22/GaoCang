package com.yejing.artvault.browse

import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yejing.artvault.Art
import com.yejing.artvault.Dates

/**
 * 稿库选择集。唯一真源是一个 `SnapshotStateMap<id, Art>`。
 *
 * 为什么不用 `mutableStateListOf`：卡片的 `selected` 每帧都要问一次「我在不在里面」，
 * 列表版的 `any { it.id == a.id }` 是 O(n)。选中几百件、屏幕上几十张卡时，每帧就是几万次比较，
 * 拖选跨月滚动直接掉帧（勾号追不上滚动的根因）。
 * 换成 map 之后查找 O(1)，且 `dragTo` 只增删差异项，不再 `clear + addAll` 整表重建。
 */
internal class SelectionState {
    private val map = mutableStateMapOf<String, Art>()
    var active by mutableStateOf(false)

    /** 选中项快照。读它会订阅整张表，所以只在需要的地方取。 */
    val items: List<Art> get() = map.values.toList()

    val count: Int get() = map.size

    val versionCount: Int get() = map.values.sumOf { it.versions.size }

    /**
     * 每张卡自己的「选中与否」。
     *
     * 为什么不能直接读 `map.containsKey(id)`：那读的是整张表，任何一项变化都会让**所有**卡片
     * 的 items lambda 失效并重组 —— 拖选划过几百张时，每帧都在重排整屏，勾号自然追不上手指。
     * `derivedStateOf` 会把它折成单个 Boolean 的通知：只有这一张的选中态真的翻了，它才重组。
     */
    private val flags = HashMap<String, State<Boolean>>()

    fun selectedFlag(id: String): State<Boolean> =
        flags.getOrPut(id) { derivedStateOf { map.containsKey(id) } }

    fun has(a: Art) = map.containsKey(a.id)

    fun toggle(a: Art) {
        if (map.remove(a.id) == null) map[a.id] = a
    }

    fun setAll(list: List<Art>) {
        map.clear()
        list.forEach { map[it.id] = it }
    }

    fun clear() {
        map.clear()
        active = false
        anchor = -1
        base = emptyMap()
        lastFlat = -1
        rangeArts.clear()
        rangeCounts.clear()
        curLo = -1
        curHi = -1
    }

    // ── 拖选：起点、基线、当前区间 ──
    private var anchor = -1
    private var base: Map<String, Art> = emptyMap()
    private var lastFlat = -1

    /** 当前区间 [curLo, curHi] 里被选中的项，按 flat 记 — 收缩时靠它反查 id，不必再算 artAt */
    private val rangeArts = HashMap<Int, Art>()

    /** 同一稿件在当前拖选区间内占用的格数（摊开版本块占多格，完全离开区间后才取消选中） */
    private val rangeCounts = HashMap<String, Int>()
    private var curLo = -1
    private var curHi = -1

    fun beginDrag(flat: Int, artAt: (Int) -> Art?) {
        val a = artAt(flat) ?: return
        anchor = flat
        lastFlat = flat
        base = HashMap(map)
        rangeArts.clear()
        rangeCounts.clear()
        rangeArts[flat] = a
        rangeCounts[a.id] = 1
        curLo = flat
        curHi = flat
        map.putIfAbsent(a.id, a)
        active = true
    }

    /**
     * 每次移动**重算区间语义**，但只改差异 —— 往回拖会取消刚划过的那些。
     */
    fun dragTo(flat: Int, artAt: (Int) -> Art?) {
        if (anchor < 0 || flat == lastFlat) return
        lastFlat = flat
        val newLo = minOf(anchor, flat)
        val newHi = maxOf(anchor, flat)

        fun removeSlot(i: Int) {
            val gone = rangeArts.remove(i) ?: return
            val left = (rangeCounts[gone.id] ?: 1) - 1
            if (left <= 0) {
                rangeCounts.remove(gone.id)
                if (!base.containsKey(gone.id)) map.remove(gone.id)
            } else {
                rangeCounts[gone.id] = left
            }
        }
        fun addSlot(i: Int) {
            val a = artAt(i) ?: return
            rangeArts[i] = a
            rangeCounts[a.id] = (rangeCounts[a.id] ?: 0) + 1
            map[a.id] = a
        }

        // 收缩：离开区间的项。拖选开始前就选中的（base）不动。
        if (curLo < newLo) {
            for (i in curLo until newLo) removeSlot(i)
        }
        if (newHi < curHi) {
            for (i in (newHi + 1)..curHi) removeSlot(i)
        }
        // 扩展：新进入区间的项
        if (newLo < curLo) {
            for (i in newLo until curLo) addSlot(i)
        }
        if (newHi > curHi) {
            for (i in (curHi + 1)..newHi) addSlot(i)
        }
        curLo = newLo
        curHi = newHi
    }

    fun endDrag() {
        anchor = -1
        base = emptyMap()
        lastFlat = -1
        rangeArts.clear()
        rangeCounts.clear()
        curLo = -1
        curHi = -1
    }

    /** 写盘之后：把已经不存在的剔除，并把存活项换成新实例。 */
    fun reconcile(all: List<Art>) {
        if (map.isEmpty()) return
        val byId = all.associateBy { it.id }
        map.keys.toList().forEach { if (it !in byId) map.remove(it) }
        map.keys.toList().forEach { id -> byId[id]?.let { if (map[id] !== it) map[id] = it } }
        if (map.isEmpty()) active = false
    }
}

/** 一个月份的卡片块：切行、气泡文案、冻结浮层都从这里取。 */
internal data class MonthBlock(
    val key: String,
    val label: String,
    val count: Int,
    /** 该月已记价格合计。**全月都没填价时为 null**（不显示），不要退化成 ¥0 ——
     * 0 是有效价格（免费稿），拿它表示「没数据」会让账读错 */
    val spend: Long?,
    val arts: List<Art>,
)

internal fun monthKeyOf(a: Art): String =
    Dates.parse(a.receivedAt)?.let { "%04d-%02d".format(it.year, it.monthValue) } ?: "unknown"

internal fun monthLabelOf(a: Art): String =
    Dates.parse(a.receivedAt)?.let { "${it.year} 年 ${it.monthValue} 月" } ?: "日期未知"

/** 依赖 `shown` 已按收稿时间排序：同一月的稿必然相邻。 */
internal fun buildMonths(arts: List<Art>): List<MonthBlock> {
    val out = ArrayList<MonthBlock>(12)
    var i = 0
    while (i < arts.size) {
        val key = monthKeyOf(arts[i])
        var j = i
        var sum = 0L
        var priced = 0
        while (j < arts.size && monthKeyOf(arts[j]) == key) {
            arts[j].priceTotal?.let { sum += it; priced++ }
            j++
        }
        out += MonthBlock(key, monthLabelOf(arts[i]), j - i, if (priced > 0) sum else null, arts.subList(i, j))
        i = j
    }
    return out
}

/** 稿库列表行：普通多列网格行，或「摊开版本」模式下独占一组的完整多版本圆角框。 */
internal sealed interface BrowseRow {
    val key: String
    val month: MonthBlock
    val isMonthFirst: Boolean
    fun containsArt(id: String): Boolean

    data class ArtGridRow(
        override val key: String,
        override val month: MonthBlock,
        override val isMonthFirst: Boolean,
        val arts: List<Art>,
    ) : BrowseRow {
        override fun containsArt(id: String): Boolean = arts.any { it.id == id }
    }

    data class ExpandedArtGroup(
        override val key: String,
        override val month: MonthBlock,
        override val isMonthFirst: Boolean,
        val art: Art,
    ) : BrowseRow {
        override fun containsArt(id: String): Boolean = art.id == id
    }
}

internal fun buildBrowseRows(months: List<MonthBlock>, expandVersions: Boolean, columns: Int): List<BrowseRow> {
    val out = ArrayList<BrowseRow>(months.size * 4)
    if (!expandVersions) {
        months.forEach { m ->
            m.arts.chunked(columns).forEachIndexed { idx, chunk ->
                out += BrowseRow.ArtGridRow(
                    key = "r:${chunk.first().id}",
                    month = m,
                    isMonthFirst = idx == 0,
                    arts = chunk,
                )
            }
        }
        return out
    }
    months.forEach { m ->
        var isFirst = true
        val pendingSingles = ArrayList<Art>(columns)
        fun flushSingles() {
            if (pendingSingles.isEmpty()) return
            val chunk = pendingSingles.toList()
            pendingSingles.clear()
            out += BrowseRow.ArtGridRow(
                key = "r:${chunk.first().id}",
                month = m,
                isMonthFirst = isFirst,
                arts = chunk,
            )
            isFirst = false
        }
        m.arts.forEach { a ->
            if (a.versions.size > 1) {
                flushSingles()
                out += BrowseRow.ExpandedArtGroup(
                    key = "g:${a.id}",
                    month = m,
                    isMonthFirst = isFirst,
                    art = a,
                )
                isFirst = false
            } else {
                pendingSingles += a
                if (pendingSingles.size == columns) flushSingles()
            }
        }
        flushSingles()
    }
    return out
}
