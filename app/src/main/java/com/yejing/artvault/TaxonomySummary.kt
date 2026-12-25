package com.yejing.artvault

/** 分类页与排序面板共享同一份件数和封面。只在这一份稿件列表第一次进入分类页时计算。 */
internal class TaxonomySummary(arts: List<Art>) {
    data class Folder(val count: Int, val cover: Ver?)

    val worlds: Map<String?, Int>
    val artistCounts: Map<String, Int>
    val artistSpending: Map<String, Long>
    val tags: Map<String, Int>

    private val ordinary: Map<String?, Folder>
    private val all: Map<String?, Folder>
    private val unfiledExtras: Folder

    private fun List<Art>.summary() = Folder(size, maxByOrNull { Dates.sortKey(it.receivedAt) }?.primary)

    init {
        val counted = arts.countedOnly()
        worlds = counted.groupingBy { it.worldId }.eachCount()
        val artists = mutableMapOf<String, Int>()
        val spending = mutableMapOf<String, Long>()
        val tagCounts = mutableMapOf<String, Int>()
        for (art in arts) {
            for (id in art.allArtistIds) {
                artists[id] = artists.getOrDefault(id, 0) + 1
            }
        }
        for (art in counted) {
            for (id in art.allArtistIds) {
                art.artistShareFor(id)?.let { spending[id] = spending.getOrDefault(id, 0L) + it }
            }
            for (id in art.tagIds) tagCounts[id] = tagCounts.getOrDefault(id, 0) + 1
        }
        artistCounts = artists
        artistSpending = spending
        tags = tagCounts

        val grouped = arts.groupBy { it.folderId }
        ordinary = grouped.mapValues { it.value.countedOnly().summary() }
        all = grouped.mapValues { it.value.summary() }
        unfiledExtras = grouped[null].orEmpty().filterNot { it.counted }.summary()
    }

    // 具名副库文件夹允许混放。未分类按稿库、副库分别统计，和 FolderScreen 的初始范围一致。
    fun folder(id: String?, nonArt: Boolean) = when {
        !nonArt -> ordinary[id]
        id != null -> all[id]
        else -> unfiledExtras
    } ?: Folder(0, null)
}
