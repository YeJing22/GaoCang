package com.yejing.artvault

import android.content.Context
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember

internal data class QueryDraft(val filter: Filter, val colorId: String?, val batchOnly: Boolean = false) {
    fun scope(all: List<Art>, batch: Set<String>): List<Art> =
        if (batchOnly) all.filter { it.id in batch } else all

    fun galleryResults(
        ctx: Context, screen: Screen, names: VaultNames, source: List<Art>, scope: GalleryScope,
    ): List<Art> {
        val (scoped, effective) = resolveHomeSourceAndFilter(source, screen.arts, scope, filter, screen.index.references.keys)
        return copy(filter = effective).results(ctx, screen, names, scoped)
    }

    private fun results(ctx: Context, screen: Screen, names: VaultNames, source: List<Art>): List<Art> {
        val matches = filter.apply(source, names, screen.tax, tagBook = screen.tags, gapScope = filter.gapKind(screen.folders)) { art ->
            VisionOcr.textOf(ctx, art)
        }
        val color = VisionColor.swatchById(colorId) ?: return matches
        return VisionColor.matchAndSort(ctx, matches, color)
    }
}

// 详情打开时冻结顺序，编辑后重新读取实体，已删除的稿件不再进入翻页范围。
internal class ResultSession(private val ids: List<String>, val entryId: String? = null) {
    fun resolve(latest: List<Art>): List<Art> {
        val byId = latest.associateBy { it.id }
        return ids.mapNotNull(byId::get)
    }
}

internal class DetailSession {
    val scrolls = HashMap<String, Int>()
    val versions = HashMap<String, String>()
    fun current(art: Art): ExportRequest? {
        val id = versions[art.id]?.takeIf { id -> art.versions.any { it.id == id } }
            ?: art.primary?.id ?: return null
        return ExportRequest(art.id, id)
    }
}

// 每个分类入口独立保存返回位置，网格重排后用 ID 重找对应行。
internal class GridSession {
    // 该会话由 Root 按库和画师 ID 持有，页面被编辑或批量赋值替换时保留筛选。
    internal val excludeSubLibrary = androidx.compose.runtime.mutableStateOf(false)
    val detail = DetailSession()
    private var order: List<String> = emptyList()
    private var firstId: String? = null
    private var offset = 0
    private var opened: String? = null
    private var viewed: String? = null

    fun open(items: List<Art>, id: String, first: Int, scroll: Int) {
        detail.scrolls.clear()
        detail.versions.clear()
        order = items.map { it.id }
        firstId = order.getOrNull(first)
        offset = scroll
        opened = id
        viewed = id
    }

    fun visit(id: String) { viewed = id }

    // 归档详情同样按打开时的次序接续，编辑返回后不依赖旧下标。
    fun nextPending(id: String, latest: List<Art>): String? =
        nextPendingId(order, id, latest.mapTo(linkedSetOf()) { it.id })

    fun resolve(latest: List<Art>): List<Art> =
        if (order.isEmpty()) latest else ResultSession(order).resolve(latest)

    fun returnPosition(items: List<Art>): Pair<Int, Int>? {
        if (opened == null) return null
        val at = items.indexOfFirst { it.id == viewed }
        if (viewed != opened && at >= 0) return at to 0
        val first = items.indexOfFirst { it.id == firstId }
        if (first >= 0 && at >= 0) return first to offset
        if (at >= 0) return at to 0
        val live = items.mapTo(hashSetOf()) { it.id }
        val fallback = order.drop(order.indexOf(viewed).coerceAtLeast(0)).firstOrNull { it in live }
            ?: order.lastOrNull { it in live } ?: return null
        return items.indexOfFirst { it.id == fallback } to 0
    }

    fun finish() {
        order = emptyList()
        opened = null
        viewed = null
    }
}

@Composable
internal fun GridSession.detailItems(
    items: List<Art>, openId: String?, grid: LazyGridState, close: () -> Unit,
): List<Art> {
    val result = remember(this, items, openId != null) { if (openId == null) items else resolve(items) }
    LaunchedEffect(this, openId, result) {
        if (openId != null) {
            if (result.none { it.id == openId }) close() else visit(openId)
        } else {
            returnPosition(items)?.let { (index, offset) -> grid.scrollToItem(index, offset) }
            finish()
        }
    }
    return result
}

internal data class ExportRequest(val artId: String, val versionId: String) {
    fun indexIn(art: Art) = if (art.id != artId) -1 else art.versions.indexOfFirst { it.id == versionId }
}

internal fun Art.requestAt(index: Int) = versions.getOrNull(index)?.let { ExportRequest(id, it.id) }
