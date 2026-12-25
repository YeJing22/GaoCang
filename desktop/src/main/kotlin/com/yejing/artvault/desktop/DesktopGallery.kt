package com.yejing.artvault.desktop

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yejing.artvault.*
import com.yejing.artvault.browse.numberOp
import com.yejing.artvault.browse.problem

/** 工作台各视角有自己的滚动位置。只在改变检索条件或排序时重置，切标签和刷新数据不重置。 */
internal class GalleryScroll(val filter: Filter) {
    val grid = LazyGridState()
    val masonry = LazyStaggeredGridState()
    val table = LazyListState()
    val tableHorizontal = androidx.compose.foundation.ScrollState(0)
    var reveal by mutableStateOf<String?>(null)
    var cursor: String? = null
}

internal fun DesktopWorkspaceTab.query(
    all: List<Art>,
    names: VaultNames,
    tax: Taxonomy,
    tags: TagBook,
    references: Set<String>,
    draft: Filter = filter,
    folders: FolderBook? = null,
): List<Art> {
    val gapScope = draft.gapKind(folders, scope.defaultKindFilter)
    val source = if (nav == DesktopNav.Gallery && !draft.hasExplicitKind) {
        all.filterByGalleryScope(scope, all, references)
    } else all
    val effective = when (nav) {
        DesktopNav.ToClean -> draft.copy(
            gaps = draft.gaps.ifEmpty { gapScope.organizableGaps() },
            kind = if (gapScope == ArtKind.NonArt) KindFilter.NonArt else KindFilter.Artwork,
        )
        DesktopNav.Starred -> draft.copy(starredOnly = true, kind = if (draft.hasExplicitKind) draft.kind else KindFilter.All)
        DesktopNav.Gallery -> if (draft.hasExplicitKind) draft else draft.copy(kind = KindFilter.All)
        else -> draft
    }
    return effective.apply(source, names, tax, tagBook = tags, gapScope = gapScope)
}

/** 单选包含和多选排除互斥。选另一类目录时不能让默认类型把整个目录挡住。 */
internal fun Filter.folderChoice(id: String, nonArt: Boolean, scope: GalleryScope, exclude: Boolean): Filter {
    if (exclude) return copy(
        folderId = folderId?.takeUnless { it == id },
        excludedFolderIds = if (id in excludedFolderIds) excludedFolderIds - id else excludedFolderIds + id,
    )
    val selected = copy(folderId = id, excludedFolderIds = excludedFolderIds - id)
    val current = if (hasExplicitKind) kind else scope.defaultKindFilter
    return when {
        id == UNSORTED_FOLDER -> selected
        nonArt && (current == KindFilter.Artwork || current == KindFilter.Showcase && !hasExplicitKind) ->
            selected.chooseKind(KindFilter.NonArt)
        !nonArt && current == KindFilter.NonArt -> selected.chooseKind(KindFilter.Artwork)
        else -> selected
    }
}

internal fun Art.isReference(referenceIds: Set<String>): Boolean = reference || id in referenceIds

internal fun Filter.rangeProblem(): String? {
    val min = priceMin
    val max = priceMax
    if (min != null && max != null && min > max) return "最低价不能高于最高价"
    val from = Dates.startOfDay(dateFrom)
    val to = Dates.startOfDay(dateTo)
    if (from != null && to != null && from > to) return "起始日期不能晚于截止日期"
    return null
}

/** 编辑时用负数表示用户刚清空的数值，禁止以 0 元静默提交。 */
internal fun FilterRule.inputProblem(tax: Taxonomy, tags: TagBook): String? {
    problem(tax, tags)?.let { return it }
    val op = numberOp ?: return null
    val (low, high) = when (this) {
        is FilterRule.PriceRule -> value to maxValue
        is FilterRule.TagCount -> value.toLong() to maxValue?.toLong()
        is FilterRule.RoleRule -> value.toLong() to maxValue?.toLong()
        is FilterRule.CountRule -> value.toLong() to maxValue?.toLong()
        else -> return null
    }
    if (low < 0) return "请填写数值"
    if (op == NumOp.Between) {
        if (high == null || high < 0) return "请填写上限"
        if (low > high) return "上限不能低于下限"
    }
    return null
}

/** 展示时先满足后排除，编辑与命中数始终用原位置，避免重排后点错组。 */
internal data class DesktopRuleSection(val index: Int, val group: FilterRuleGroup, val ordinal: Int) {
    val title get() = (if (group.exclude) "排除组 " else "满足组 ") + ordinal
}

internal fun List<FilterRuleGroup>.sections(): List<DesktopRuleSection> {
    val (negative, positive) = indices.partition { this[it].exclude }
    return listOf(positive, negative).flatMap { set ->
        set.mapIndexed { i, index -> DesktopRuleSection(index, this[index], i + 1) }
    }
}

internal fun List<FilterRuleGroup>.firstProblem(tax: Taxonomy, tags: TagBook): String? {
    for (section in sections()) {
        for ((row, rule) in section.group.rules.withIndex()) {
            rule.inputProblem(tax, tags)?.let { return "${section.title} · 条件 ${row + 1}  $it" }
        }
    }
    return null
}

// 输入中的空白只用于草稿。在金额/计数条件切去非数值模式后，不把占位值留到预设里。
internal fun FilterRule.forApply(): FilterRule {
    if (numberOp != null) return this
    return when (this) {
        is FilterRule.PriceRule -> copy(value = value.coerceAtLeast(0), maxValue = maxValue?.takeIf { it >= 0 })
        is FilterRule.TagCount -> copy(value = value.coerceAtLeast(0), maxValue = maxValue?.takeIf { it >= 0 })
        is FilterRule.RoleRule -> copy(value = value.coerceAtLeast(0), maxValue = maxValue?.takeIf { it >= 0 })
        is FilterRule.CountRule -> copy(value = value.coerceAtLeast(0), maxValue = maxValue?.takeIf { it >= 0 })
        else -> this
    }
}

internal data class DesktopRulePreview(val total: Int, val included: Int, val hits: List<Int>)

internal fun previewDesktopRules(
    base: List<Art>, groups: List<FilterRuleGroup>, context: FilterRuleEngine.EvalContext,
): DesktopRulePreview {
    val hits = IntArray(groups.size)
    val active = groups.indices.filter { groups[it].rules.isNotEmpty() }
    val (negative, positive) = active.partition { groups[it].exclude }
    var candidates = 0
    var total = 0
    for (art in base) {
        var included = positive.isEmpty()
        for (i in positive) if (FilterRuleEngine.matchesGroup(art, groups[i], context)) {
            hits[i]++
            included = true
        }
        if (!included) continue
        candidates++
        var excluded = false
        for (i in negative) if (FilterRuleEngine.matchesGroup(art, groups[i], context)) {
            hits[i]++
            excluded = true
        }
        if (!excluded) total++
    }
    return DesktopRulePreview(total, candidates, hits.toList())
}

// 版本重排后跟随原版本，被删除时回到主图。
internal fun Art.versionPosition(versionId: String?): Int =
    versions.indexOfFirst { it.id.isNotBlank() && it.id == versionId }.takeIf { it >= 0 }
        ?: versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0)

internal fun Ver.canvasKey(): Any =
    if (w > 0 && h > 0) w.toDouble() / h else blob
