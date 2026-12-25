package com.yejing.artvault

// 范围由 Root 中的查询、色卡、批次与库共同限定。只保存次序，绝不持有旧稿件对象。
internal class GapQueue(initial: List<Art>) {
    private var order = initial.map { it.id }
    var hadMatches = order.isNotEmpty()
        private set

    fun contains(id: String) = id in order

    // 组合时同步解析，避免消失的队列项先走一次「关联查看」单件回退。
    // 不属于旧队列的 ID（例如关联稿件）保持不变。
    fun detailAfter(current: String?, ids: Set<String>): String? = nextPendingId(order, current, ids)

    // 在详情和网格都已按旧顺序得到目标后，才提交新顺序。
    fun refresh(current: String?, ids: Set<String>): String? {
        val next = if (current != null && contains(current)) detailAfter(current, ids) else null
        order = ids.toList()
        hadMatches = hadMatches || order.isNotEmpty()
        return next
    }
}

internal fun nextPendingId(order: List<String>, current: String?, ids: Set<String>): String? {
    if (current == null || current in ids) return current
    val index = order.indexOf(current)
    if (index < 0) return current
    return order.drop(index + 1).firstOrNull { it in ids }
        ?: order.take(index).lastOrNull { it in ids }
        ?: ids.firstOrNull()
}

internal fun Art.pendingGaps(selected: Set<Gap>, scope: ArtKind = ArtKind.Artwork): List<Gap> =
    Gap.entries.filter { it in selected && matchesGap(it, scope) }

internal fun detailQueueGaps(
    gaps: Set<Gap>, inReview: Boolean, scoped: Boolean, inResults: Boolean, demo: Boolean,
): Set<Gap> = if (!inReview && !scoped && inResults && !demo) gaps else emptySet()

internal enum class BatchSource { Library, Folder, Role, Artist, Review }

internal data class BatchRefresh(
    val root: java.io.File,
    val targets: List<Art>,
    val successes: Set<String>,
    val entityFailure: String? = null,
    val source: BatchSource = BatchSource.Library,
    val requestId: Long = 0L,
) {
    fun belongsTo(dir: java.io.File?, origin: BatchSource, request: Long): Boolean =
        dir == root && source == origin && requestId == request

    fun review(latest: List<Art>): BatchReview {
        val byId = latest.associateBy { it.id }
        val pending = targets.filterNot { it.id in successes }
        val remaining = pending.mapNotNull { byId[it.id] }
        val conflicts = pending.count { old -> byId[old.id]?.let { it.revision != old.revision } == true }
        val kindChanged = pending.any { old -> byId[old.id]?.let { it.kind != old.kind } == true }
        return BatchReview(remaining, conflicts, pending.size - remaining.size, kindChanged)
    }
}

internal data class BatchReview(
    val remaining: List<Art>, val conflicts: Int, val missing: Int, val kindChanged: Boolean,
) {
    val summary get() = listOfNotNull(
        "资料已变动 $conflicts 件".takeIf { conflicts > 0 },
        "写入失败 ${remaining.size - conflicts} 件".takeIf { remaining.size > conflicts },
        "无法读取 $missing 件".takeIf { missing > 0 },
        "类型变化，请重新选择操作".takeIf { kindChanged },
    ).joinToString(" · ")
}
