package com.yejing.artvault.browse

import com.yejing.artvault.*

val RoleRuleKind.isPeople: Boolean
    get() = this == RoleRuleKind.IncludeAny || this == RoleRuleKind.IncludeAll || this == RoleRuleKind.ExcludeAny

val TextOp.isRegex: Boolean get() = this == TextOp.RegexMatch || this == TextOp.RegexNotMatch
val TextOp.needsValue: Boolean get() = this != TextOp.IsEmpty && this != TextOp.NotEmpty

val FilterRule.numberOp: NumOp?
    get() = when (this) {
        is FilterRule.TagCount -> op.takeIf { targetKind == TagCountTarget.Number }
        is FilterRule.RoleRule -> op.takeUnless { kind.isPeople }
        is FilterRule.PriceRule -> op.takeIf { kind == PriceRuleKind.Compare }
        is FilterRule.CountRule -> op.takeIf { kind == MetaCountKind.ArtistCount || kind == MetaCountKind.VersionCount }
        else -> null
    }

/** 字符串保留正在输入的空值；0 是有效的金额或数量。旧区间按引擎的闭区间语义展示。 */
data class RuleNumbers(val low: String, val high: String) {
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
fun FilterRule.problem(tax: Taxonomy, tags: TagBook): String? {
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
