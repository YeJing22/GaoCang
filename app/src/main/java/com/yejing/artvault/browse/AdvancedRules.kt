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

internal val RoleRuleKind.isPeople: Boolean
    get() = this == RoleRuleKind.IncludeAny || this == RoleRuleKind.IncludeAll || this == RoleRuleKind.ExcludeAny

internal val TextOp.isRegex: Boolean get() = this == TextOp.RegexMatch || this == TextOp.RegexNotMatch
internal val TextOp.needsValue: Boolean get() = this != TextOp.IsEmpty && this != TextOp.NotEmpty

internal val FilterRule.numberOp: NumOp?
    get() = when (this) {
        is FilterRule.TagCount -> op.takeIf { targetKind == TagCountTarget.Number }
        is FilterRule.RoleRule -> op.takeUnless { kind.isPeople }
        is FilterRule.PriceRule -> op.takeIf { kind == PriceRuleKind.Compare }
        is FilterRule.CountRule -> op.takeIf { kind == MetaCountKind.ArtistCount || kind == MetaCountKind.VersionCount }
        else -> null
    }

/** 字符串保留正在输入的空值；0 是有效的金额或数量。旧区间按引擎的闭区间语义展示。 */
internal data class RuleNumbers(val low: String, val high: String) {
    fun applyTo(rule: FilterRule): FilterRule? {
        val op = rule.numberOp ?: return rule
        val a = low.toLongOrNull()?.takeIf { it >= 0 } ?: return null
        val b = if (op == NumOp.Between) high.toLongOrNull()?.takeIf { it >= a } ?: return null else null
        if (rule is FilterRule.PriceRule) return rule.copy(value = a, maxValue = b)
        if (a > Int.MAX_VALUE || (b != null && b > Int.MAX_VALUE)) return null
        return when (rule) {
            is FilterRule.TagCount -> rule.copy(value = a.toInt(), maxValue = b?.toInt())
            is FilterRule.RoleRule -> rule.copy(value = a.toInt(), maxValue = b?.toInt())
            is FilterRule.CountRule -> rule.copy(value = a.toInt(), maxValue = b?.toInt())
            else -> rule
        }
    }

    fun error(rule: FilterRule): String {
        if (low.isBlank()) return "请输入数值"
        val start = low.toLongOrNull() ?: return "数值超出范围"
        if (rule.numberOp == NumOp.Between) {
            if (high.isBlank()) return "请输入上限"
            val end = high.toLongOrNull() ?: return "数值超出范围"
            if (end < start) return "上限不能低于下限"
        }
        return "数值超出范围"
    }

    companion object {
        fun from(rule: FilterRule): RuleNumbers {
            val (a, b) = when (rule) {
                is FilterRule.TagCount -> rule.value.toLong() to rule.maxValue?.toLong()
                is FilterRule.RoleRule -> rule.value.toLong() to rule.maxValue?.toLong()
                is FilterRule.PriceRule -> rule.value to rule.maxValue
                is FilterRule.CountRule -> rule.value.toLong() to rule.maxValue?.toLong()
                else -> return RuleNumbers("", "")
            }
            if (rule.numberOp != NumOp.Between) return RuleNumbers(a.toString(), b?.toString().orEmpty())
            val end = b ?: a
            return RuleNumbers(minOf(a, end).toString(), maxOf(a, end).toString())
        }
    }
}

/** 空标签、空角色与非法正则在正向和排除条件下含义不同，不能把未完成的规则当成有效的零命中。 */
internal fun FilterRule.problem(tax: Taxonomy, tags: TagBook): String? {
    fun checkTags(values: List<String>) = when {
        values.isEmpty() -> "请选择标签"
        values.any { name -> tags.all.none { it.name == name } } -> "部分标签已失效，请重新选择"
        else -> null
    }
    fun checkText(text: String, regex: Boolean): String? {
        if (text.isBlank()) return if (regex) "请输入正则表达式" else "请输入匹配内容"
        if (!regex) return null
        val error = FilterRuleEngine.compileRegex(text.trim()).exceptionOrNull() ?: return null
        return "正则有误 · " + error.message.orEmpty().lineSequence().first().take(64)
    }
    return when (this) {
        is FilterRule.TagMatch -> checkTags(tagNames)
        is FilterRule.TagCount -> when (scope) {
            TagScopeKind.Group -> if (groupId.isNotEmpty() && tags.groupById(groupId) == null) "请重新选择标签分组" else null
            TagScopeKind.Picked -> checkTags(tagNames)
            TagScopeKind.Pattern -> checkText(pattern, useRegex)
            TagScopeKind.All -> null
        }
        is FilterRule.RoleRule -> when {
            !kind.isPeople -> null
            roleIds.isEmpty() -> "请选择角色"
            roleIds.any { tax.roleName(it) == null } -> "部分角色已失效，请重新选择"
            else -> null
        }
        is FilterRule.TextRule -> if (op.needsValue) checkText(pattern, op.isRegex) else null
        else -> null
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
