package com.yejing.artvault

import org.json.JSONArray
import java.io.File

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

internal fun splitImportPrice(total: Long?, count: Int, index: Int): Long? {
    require(count > 0 && index in 0 until count)
    if (total == null) return null
    return total / count + if (index == 0) total % count else 0L
}

/**
 * 合作画师多件分摊：保证每位画师的总额精确守恒，且每件作品各画师之和等于该件总价。
 */
internal fun distributeArtistAmounts(shares: Map<String, Long>, count: Int): List<Map<String, Long>> {
    require(count > 0)
    if (shares.isEmpty() || count == 1) return List(count) { shares }
    val out = List(count) { linkedMapOf<String, Long>() }
    val remainders = shares.values.sumOf { it % count }
    val full = remainders - remainders % count
    var cursor = 0L
    for ((id, amount) in shares) {
        val base = amount / count
        out.forEach { it[id] = base }
        repeat((amount % count).toInt()) {
            val work = if (cursor < full) (cursor % count).toInt() else 0
            out[work][id] = out[work].getValue(id) + 1
            cursor++
        }
    }
    return out
}

/**
 * 在解码失败或去重跳过时严格保持组边界，绝不把跨切分点的两张无关图片误并到同一件。
 */
internal fun commitGroupedImport(
    root: File,
    plan: ImportGrouping,
    stored: List<StoredBlob?>,
    form: ImportForm,
    artists: ArtistBook,
    tags: TagBook,
    knownBlobs: Set<String>,
    tax: Taxonomy?,
    initialError: String? = null,
): ImportResult {
    val seen = hashSetOf<String>()
    var skipped = 0
    val failedInit = stored.count { it == null }
    var failed = failedInit
    var firstError = initialError
    val works = plan.groups(stored).mapNotNull { group ->
        group.filterNotNull().filter { blob ->
            val keep = blob.sha !in knownBlobs && seen.add(blob.sha)
            if (!keep) skipped++
            keep
        }.takeIf { it.isNotEmpty() }
    }
    if (works.isEmpty()) return ImportResult(0, failed, firstError, skipped)

    val (artistIds, shares) = resolveFormArtists(form, artists)
    if (!form.selfMade && form.kind == ArtKind.Artwork && form.effectiveArtistNames.any { artists.byName(it) == null }) {
        return ImportResult(0, failed + works.size, "无法保存画师档案", skipped)
    }
    val tagIds = form.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().map {
        tags.ensure(it) ?: return ImportResult(0, failed + works.size, "无法保存标签", skipped)
    }
    val perArtist = distributeArtistAmounts(shares, works.size)
    val created = mutableListOf<String>()
    var savedVersions = 0
    val now = Dates.now()
    works.forEachIndexed { i, group ->
        runCatching {
            val versions = JSONArray()
            group.forEachIndexed { j, blob ->
                val label = if (group.size > 1 || (plan.size > 1 && plan.works == 1)) versionLabelForName(blob.srcName) else null
                versions.put(blob.toVersionJson(primary = j == 0, label = label))
            }
            val id = newId()
            val row = newArtJson(
                id,
                form,
                artistIds.firstOrNull(),
                tagIds,
                now,
                splitImportPrice(form.priceTotal, works.size, i),
                versions,
                artistIds,
                perArtist[i],
            )
            check(ArtworkCommands.commit(root, id, row, tax, bumpRev = false)) { "写盘失败" }
            savedVersions += group.size
            created += id
        }.onFailure {
            failed++
            if (firstError == null) firstError = it.message ?: "写入失败"
        }
    }
    return ImportResult(
        done = created.size,
        failed = failed,
        firstError = firstError,
        skipped = skipped,
        versions = if (plan.works == plan.size) 0 else savedVersions,
        createdIds = created,
    )
}
