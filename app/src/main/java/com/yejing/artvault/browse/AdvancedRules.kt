package com.yejing.artvault.browse

import com.yejing.artvault.*

/** 分区只影响显示。编辑和结果页移除都定位到原列表，旧预设可以交错存放两种组。 */
internal data class RuleSection(val index: Int, val group: FilterRuleGroup, val number: Int) {
    val title: String get() = (if (group.exclude) "排除组" else "条件组") + " $number"
}

internal fun List<FilterRuleGroup>.ruleSections(): List<RuleSection> {
    var include = 0
    var exclude = 0
    return mapIndexedNotNull { index, group ->
        if (group.isEmpty) null
        else RuleSection(index, group, if (group.exclude) ++exclude else ++include)
    }.sortedBy { it.group.exclude }
}

/** 按需查看单组。排除组只统计正向候选中符合这一组的稿件，不把多个组的结果相加。 */
internal fun RuleSection.hits(
    groups: List<FilterRuleGroup>,
    resultCount: Int?,
    countFor: (List<FilterRuleGroup>) -> Int?,
): Int? {
    if (resultCount == null) return null
    if (!group.exclude) return if (groups.size == 1) resultCount else countFor(listOf(group))
    val included = groups.filterNot { it.exclude }
    val candidates = countFor(included) ?: return null
    val remaining = if (included.size + 1 == groups.size) resultCount else countFor(included + group) ?: return null
    return candidates - remaining
}

/** 选择和输入只改编辑器副本。新增组在首条条件完成后才进入四页共享草稿。 */
internal data class RuleTarget(val group: Int?, val exclude: Boolean, val row: Int? = null) {
    fun put(groups: List<FilterRuleGroup>, rule: FilterRule): List<FilterRuleGroup> {
        if (group == null) return groups + FilterRuleGroup(listOf(rule), exclude)
        val old = groups[group]
        val rules = if (row == null) old.rules + rule else old.rules.toMutableList().apply { set(row, rule) }
        return groups.toMutableList().apply { set(group, old.copy(rules = rules)) }
    }

    fun remove(groups: List<FilterRuleGroup>): List<FilterRuleGroup> = groups.mapIndexedNotNull { i, g ->
        if (i != group) g else g.copy(rules = g.rules.filterIndexed { j, _ -> j != row }).takeUnless { it.isEmpty }
    }
}

internal fun List<FilterRuleGroup>.hasIncompleteRule(tax: Taxonomy, tags: TagBook) =
    any { group -> group.rules.any { it.problem(tax, tags) != null } }

/** 总览和完整逻辑使用同一套词。长名单只在总览收起，点进去始终能核对完整内容。 */
internal data class RuleLine(val field: String, val condition: String)

internal fun List<String>.selectionText(full: Boolean = false): String =
    if (full || size <= 3) joinToString("、") else take(2).joinToString("、") + " 等 $size 项"

internal fun Taxonomy.ruleRoleNames(ids: List<String>): List<String> = ids.map { id ->
    val role = roles.firstOrNull { it.id == id } ?: return@map "已删角色"
    if (roles.any { it.id != id && it.name == role.name }) {
        "${role.name}（${worldName(role.worldId) ?: "未归入世界观"}）"
    } else role.name
}

internal fun FilterRule.describe(tax: Taxonomy, tags: TagBook, full: Boolean = false): RuleLine {
    fun compare(unit: String): String {
        val values = RuleNumbers.from(this)
        val op = requireNotNull(numberOp)
        return if (op == NumOp.Between) "${values.low}–${values.high}$unit" else "${op.label} ${values.low}$unit"
    }
    return when (this) {
        is FilterRule.TagMatch -> {
            val modeText = when (mode) {
                TagMatchMode.IncludeAny -> if (tagNames.size == 1) "包含" else "包含任一"
                TagMatchMode.IncludeAll -> "全含"
                TagMatchMode.ExcludeAny -> "均不含"
            }
            RuleLine("标签", "$modeText ${tagNames.selectionText(full)}")
        }
        is FilterRule.TagCount -> {
            val scopeText = when (scope) {
                TagScopeKind.All -> "全部标签"
                TagScopeKind.Group -> if (groupId.isEmpty()) "未分组" else "「${tags.groupById(groupId)?.name ?: "已删分组"}」"
                TagScopeKind.Picked -> tagNames.selectionText(full)
                TagScopeKind.Pattern -> (if (useRegex) "正则" else "名称含") + "「$pattern」"
            }
            val condition = if (targetKind == TagCountTarget.ActiveRoles) {
                "${op.label}出场角色数（不含附属）"
            } else compare(" 个")
            RuleLine("标签数", "$scopeText $condition")
        }
        is FilterRule.RoleRule -> {
            val people = tax.ruleRoleNames(roleIds).selectionText(full)
            when (kind) {
                RoleRuleKind.ActiveCount -> RuleLine("角色数", compare(" 人") + "（不含附属）")
                RoleRuleKind.AllCount -> RuleLine("角色数", compare(" 人") + "（含附属）")
                RoleRuleKind.PetCount -> RuleLine("附属角色", compare(" 个"))
                RoleRuleKind.IncludeAny -> RuleLine("角色", if (roleIds.size == 1) "包含 $people" else "任一出场 $people")
                RoleRuleKind.IncludeAll -> RuleLine("角色", "同框 $people")
                RoleRuleKind.ExcludeAny -> RuleLine("角色", "均不含 $people")
            }
        }
        is FilterRule.PriceRule -> RuleLine("价格", when (kind) {
            PriceRuleKind.Compare -> compare(" 元")
            PriceRuleKind.Present -> "已填（含 0 元）"
            PriceRuleKind.Missing -> "未填"
            PriceRuleKind.Free -> "0 元无偿"
        })
        is FilterRule.TextRule -> RuleLine(field.label, if (op.needsValue) "${op.label}「$pattern」" else op.label)
        is FilterRule.CountRule -> when (kind) {
            MetaCountKind.VersionCount -> RuleLine("版本数", compare(" 版"))
            MetaCountKind.ArtistCount -> RuleLine("画师人数", compare(" 人"))
            MetaCountKind.SelfMadeOnly -> RuleLine("创作方式", "仅自制")
            MetaCountKind.NotSelfMade -> RuleLine("创作方式", "非自制")
        }
    }
}
