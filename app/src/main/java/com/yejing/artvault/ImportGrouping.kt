package com.yejing.artvault

/** 有序选图的显式切分方案：每一个切分点（cut）代表一件新作品的起点。 */
internal data class ImportGrouping(val size: Int, val cuts: Set<Int>) {
    init {
        require(size > 0 && 0 in cuts && cuts.all { it in 0 until size })
    }

    val works: Int get() = cuts.size
    val boundaries: List<Int> = cuts.sorted() + size

    fun toggle(index: Int): ImportGrouping {
        require(index in 1 until size)
        return copy(cuts = if (index in cuts) cuts - index else cuts + index)
    }

    fun <T> groups(items: List<T>): List<List<T>> {
        require(items.size == size)
        return boundaries.zipWithNext { start, end -> items.subList(start, end) }
    }

    companion object {
        fun separate(count: Int) = ImportGrouping(count, (0 until count).toSet())
        fun together(count: Int) = ImportGrouping(count, setOf(0))
    }
}

internal data class FrameHint(val name: String, val width: Int, val height: Int)

private val differenceSuffix = Regex(
    "(?:[ _()（）【】.-]*(透明(?:底|背景)?|白底|黑底|无背景|有背景|带背景|线稿|上色|成图|差分[0-9]*|transparent|white|lineart)[)）】]*)$",
    RegexOption.IGNORE_CASE,
)

/**
 * 仅对相邻、尺寸相同且去掉常见差分后缀后主干一致的文件给出合并建议；
 * 绝不擅自自动合并，需用户主动点选「按文件名试分」确认。
 */
internal fun suggestGrouping(items: List<FrameHint>): ImportGrouping? {
    if (items.size < 2) return null
    val cuts = mutableSetOf(0)
    fun base(item: FrameHint) = item.name.substringBeforeLast('.').trim().lowercase()
    var previous = base(items.first())
    for (i in 1 until items.size) {
        val a = items[i - 1]
        val b = items[i]
        val name = base(b)
        val stem = previous.replace(differenceSuffix, "").trim()
        val pair = a.width > 0 && a.height > 0 && a.width == b.width && a.height == b.height &&
            previous != name && stem.isNotBlank() && stem == name.replace(differenceSuffix, "").trim()
        if (!pair) cuts.add(i)
        previous = name
    }
    return if (cuts.size == items.size) null else ImportGrouping(items.size, cuts)
}
