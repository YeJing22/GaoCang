package com.yejing.artvault

/** 筛选身份时按原标签查找。想法只提供一种筛选项，正文不进入图谱或筛选条。 */
data class RelationFacet(val kind: RelationKind, val label: String?)

val RoleRelation.facet: RelationFacet
    get() = RelationFacet(category, label.takeIf { category == RelationKind.Identity })

/**
 * 图上、列表和角色页用同一个方向和摘要。仅用于展示，绝不能把摘要写回 relations。
 * 保持原始记录顺序，优先第一条称谓。只有两人都写了想法且没有称谓时才隐藏想法箭头。
 */
data class RoleConnection(val primary: RoleRelation, val directed: Boolean) {
    val key = pairKey(primary.fromId, primary.toId)
    val fromId get() = primary.fromId
    val toId get() = primary.toId
    val lineStyle get() = primary.lineStyle
    val label: String get() = when {
        primary.category == RelationKind.Thought -> "想法"
        primary.label.codePointCount(0, primary.label.length) > 6 || primary.label.any { it.isISOControl() } -> "身份"
        else -> primary.label
    }

    fun otherId(roleId: String): String = if (fromId == roleId) toId else fromId
}

fun List<RoleRelation>.connections(filter: RelationFacet? = null): List<RoleConnection> =
    asSequence().filter { filter == null || it.facet == filter }
        .groupBy { pairKey(it.fromId, it.toId) }.values.map { records ->
            val first = records.firstOrNull { it.category == RelationKind.Identity } ?: records.first()
            val mutual = first.category == RelationKind.Thought && records.any { it.fromId != first.fromId }
            RoleConnection(first, directed = first.directed && !mutual)
        }

fun List<RoleRelation>.relationFilters(): List<Pair<RelationFacet, Int>> =
    distinctBy { it.facet to pairKey(it.fromId, it.toId) }
        .groupingBy { it.facet }.eachCount().toList().sortedByDescending { it.second }
