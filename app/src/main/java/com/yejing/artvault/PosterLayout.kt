package com.yejing.artvault

// 选图、选版和入口仅属于本次会话。平台无关的分页与坐标计算见 core/PosterGeometry.kt。
enum class PosterMat(val label: String) { Paper("随纸张"), Light("浅衬"), Dark("深衬") }

internal data class PosterRequest(
    val arts: List<Art>,
    val filter: Filter,
    val stamp: String? = null,
    val title: String? = null,
) {
    companion object {
        fun fromReview(period: ReviewPeriod, arts: List<Art>): PosterRequest =
            fromReview(period, ReviewSlice(ReviewFocus(ReviewMetric.All), ReviewMetric.All.title, arts, null, null))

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

internal fun List<PosterPick>.manuallyOrdered(original: List<PosterPick>, group: Boolean): Boolean {
    val current = byPosterMonth(group)
    val initial = original.byPosterMonth(group)
    return current.indices.any { i -> current[i].id != initial[i].id }
}
