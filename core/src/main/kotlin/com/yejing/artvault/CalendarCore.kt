package com.yejing.artvault

import java.text.Collator
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

data class CalendarDayCell(
    val date: LocalDate,
    val inCurrentMonth: Boolean,
)

/** 生成周日起始的固定 6×7 = 42 格月历单元，供 Android 与 Desktop 日历组件共用 */
fun buildMonthCalendarCells(ym: YearMonth): List<CalendarDayCell> {
    val firstOfMonth = ym.atDay(1)
    val leadDays = firstOfMonth.dayOfWeek.value % 7 // 周日=0，周一=1..周六=6
    val start = firstOfMonth.minusDays(leadDays.toLong())
    return List(42) { idx ->
        val d = start.plusDays(idx.toLong())
        CalendarDayCell(date = d, inCurrentMonth = YearMonth.from(d) == ym)
    }
}

private val PINYIN_ANCHORS = listOf(
    '阿' to "A", '八' to "B", '擦' to "C", '搭' to "D", '蛾' to "E",
    '发' to "F", '噶' to "G", '哈' to "H", '击' to "J", '喀' to "K",
    '垃' to "L", '妈' to "M", '拿' to "N", '哦' to "O", '啪' to "P",
    '期' to "Q", '然' to "R", '撒' to "S", '塌' to "T", '挖' to "W",
    '昔' to "X", '压' to "Y", '匝' to "Z",
)

/** 纯 JVM 中英文拼音首字母提取（英文 A–Z、中文 GB2312 拼音首字母 A–Z、其余归 `#`） */
fun initialLetterJvm(name: String): String {
    val t = name.trim()
    if (t.isEmpty()) return "#"
    val c = t[0]
    if (c in 'a'..'z' || c in 'A'..'Z') return c.uppercaseChar().toString()
    if (c.code !in 0x4E00..0x9FFF) return "#"
    val collator = Collator.getInstance(Locale.CHINA)
    val s = c.toString()
    if (collator.compare(s, "阿") < 0) return "#"
    for (i in PINYIN_ANCHORS.indices.reversed()) {
        if (collator.compare(s, PINYIN_ANCHORS[i].first.toString()) >= 0) {
            return PINYIN_ANCHORS[i].second
        }
    }
    return "#"
}

/** 按中英文拼音首字母（A–Z 在前，`#` 置末）分组，组内按中文 Collator 升序 */
fun <T> groupByInitialJvm(items: List<T>, nameOf: (T) -> String): List<Pair<String, List<T>>> {
    if (items.isEmpty()) return emptyList()
    val collator = Collator.getInstance(Locale.CHINA)
    val sorted = items.sortedWith { a, b -> collator.compare(nameOf(a), nameOf(b)) }
    val buckets = linkedMapOf<String, MutableList<T>>()
    for (item in sorted) {
        val key = initialLetterJvm(nameOf(item))
        buckets.getOrPut(key) { ArrayList() }.add(item)
    }
    return buckets.entries
        .sortedWith(compareBy<Map.Entry<String, MutableList<T>>> { it.key == "#" }.thenBy { it.key })
        .map { it.key to it.value }
}
