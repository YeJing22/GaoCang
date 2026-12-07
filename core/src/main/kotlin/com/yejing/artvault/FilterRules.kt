package com.yejing.artvault

import org.json.JSONArray
import org.json.JSONObject

/* ────────────────────────────────────────────────────────────────
 * 高级筛选条件积木（两层条件组：组内 AND，多组之间 OR）。
 *
 * 覆盖 5 类积木：
 * 1. TagCount  — 按标签分组 / 关键词或正则 / 指定标签 / 全部标签计数（可比固定值或有效角色数）
 * 2. RoleRule  — 有效角色数(不含附属) / 全部角色数 / 附属角色数 / 包含或排除指定角色
 * 3. PriceRule — 金额比较（含区间 1~99 自动避开 0 元无偿）、未填、已填、0元无偿
 * 4. TextRule  — 标题 / 备注 / 版本名 / 平台 / 画师名 包含/不含/正则/为空
 * 5. CountRule — 版本数量 / 合作画师人数 / 自制与否
 * ──────────────────────────────────────────────────────────────── */

enum class NumOp(val symbol: String, val label: String) {
    Eq("=", "等于"),
    Ne("≠", "不等于"),
    Gte("≥", "至少"),
    Lte("≤", "至多"),
    Gt(">", "大于"),
    Lt("<", "小于"),
    Between("介于", "介于"),
    ;

    fun test(actual: Long, target: Long, maxTarget: Long? = null): Boolean = when (this) {
        Eq -> actual == target
        Ne -> actual != target
        Gte -> actual >= target
        Lte -> actual <= target
        Gt -> actual > target
        Lt -> actual < target
        Between -> {
            val hi = maxTarget ?: target
            actual in minOf(target, hi)..maxOf(target, hi)
        }
    }
}

enum class TagMatchMode(val label: String) {
    IncludeAny("包含任一"),
    IncludeAll("同时包含"),
    ExcludeAny("不包含"),
}

enum class TagScopeKind(val label: String) {
    Group("标签分组"),
    Pattern("名称/正则"),
    Picked("指定标签"),
    All("全部标签"),
}

enum class TagCountTarget(val label: String) {
    Number("数字"),
    ActiveRoles("出场角色数(不含附属)"),
}

enum class RoleRuleKind(val label: String) {
    ActiveCount("有效角色数(不含附属)"),
    AllCount("全部角色数"),
    PetCount("附属角色数"),
    IncludeAny("包含任一角色"),
    IncludeAll("同时包含角色"),
    ExcludeAny("不含以下角色"),
}

enum class PriceRuleKind(val label: String) {
    Compare("金额比较"),
    Missing("未填价格"),
    Present("已填价格(含0元)"),
    Free("0元无偿稿"),
}

enum class TextFieldKind(val label: String) {
    Title("标题"),
    Note("备注"),
    VersionLabel("版本名"),
    Platform("平台"),
    ArtistName("画师名"),
}

enum class TextOp(val label: String) {
    Contains("包含"),
    NotContains("不含"),
    RegexMatch("匹配正则"),
    RegexNotMatch("不匹配正则"),
    IsEmpty("为空"),
    NotEmpty("非空"),
}

enum class MetaCountKind(val label: String) {
    VersionCount("版本数"),
    ArtistCount("画师人数"),
    SelfMadeOnly("仅自制"),
    NotSelfMade("非自制"),
}

sealed interface FilterRule {
    /** 标签存在性（最常用：包含任一 / 同时包含 / 不包含，避免用「= 0」表达排除） */
    data class TagMatch(
        val mode: TagMatchMode = TagMatchMode.IncludeAny,
        val tagNames: List<String> = emptyList(),
    ) : FilterRule

    data class TagCount(
        val scope: TagScopeKind = TagScopeKind.Group,
        /** scope == Group 时：TagGroup.id；空串表示「未分组」 */
        val groupId: String = "",
        /** scope == Pattern 时：普通包含关键词或正则表达式 */
        val pattern: String = "",
        val useRegex: Boolean = false,
        /** scope == Picked 时：选中的标签名列表 */
        val tagNames: List<String> = emptyList(),
        val op: NumOp = NumOp.Eq,
        val targetKind: TagCountTarget = TagCountTarget.Number,
        val value: Int = 1,
        val maxValue: Int? = null,
    ) : FilterRule

    data class RoleRule(
        val kind: RoleRuleKind = RoleRuleKind.ActiveCount,
        val op: NumOp = NumOp.Gte,
        val value: Int = 2,
        val maxValue: Int? = null,
        val roleIds: List<String> = emptyList(),
    ) : FilterRule

    data class PriceRule(
        val kind: PriceRuleKind = PriceRuleKind.Compare,
        val op: NumOp = NumOp.Between,
        val value: Long = 1L,
        val maxValue: Long? = 99L,
    ) : FilterRule

    data class TextRule(
        val field: TextFieldKind = TextFieldKind.Title,
        val op: TextOp = TextOp.Contains,
        val pattern: String = "",
    ) : FilterRule

    data class CountRule(
        val kind: MetaCountKind = MetaCountKind.VersionCount,
        val op: NumOp = NumOp.Gte,
        val value: Int = 2,
        val maxValue: Int? = null,
    ) : FilterRule
}

data class FilterRuleGroup(
    val rules: List<FilterRule> = emptyList(),
    /** true 表示「但排除 (AND NOT)」条件组：同时满足本组全部条件的稿件将从结果中剔除 */
    val exclude: Boolean = false,
) {
    val isEmpty: Boolean get() = rules.isEmpty()
}

data class FilterRuleTemplate(
    val id: String,
    val title: String,
    val subtitle: String,
    val groups: List<FilterRuleGroup>,
)

object FilterRuleEngine {

    /** 编译正则（默认忽略大小写）；语法错误返回 failure，不抛出崩溃 */
    fun compileRegex(pattern: String): Result<Regex> {
        if (pattern.isEmpty()) return Result.failure(IllegalArgumentException("正则表达式为空"))
        return runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }
    }

    /** 预览某条「名称/正则」标签规则当前命中了库里哪些标签，返回 (命中标签名列表, 正则错误文案或 null) */
    fun previewMatchingTags(rule: FilterRule.TagCount, tags: TagBook?): Pair<List<String>, String?> {
        if (tags == null) return emptyList<String>() to null
        val p = rule.pattern.trim()
        if (p.isEmpty()) return emptyList<String>() to null
        return if (rule.useRegex) {
            val res = compileRegex(p)
            val rx = res.getOrNull() ?: return emptyList<String>() to (res.exceptionOrNull()?.message?.lineSequence()?.firstOrNull() ?: "正则语法错误")
            tags.all.filter { rx.containsMatchIn(it.name) }.map { it.name } to null
        } else {
            tags.all.filter { it.name.contains(p, ignoreCase = true) }.map { it.name } to null
        }
    }

    /** 预计算一次筛选所需的只读查找表，避免对每件稿件重复编译正则与建集合 */
    class EvalContext(
        val tax: Taxonomy,
        val names: VaultNames,
        val tags: TagBook?,
        groups: List<FilterRuleGroup>,
    ) {
        val petIds: Set<String> = tax.roles.filter { it.pet }.mapTo(HashSet()) { it.id }
        val tagById: Map<String, TagEntity> = tags?.all?.associateBy { it.id }.orEmpty()
        private val regexCache = HashMap<String, Regex?>()

        init {
            groups.forEach { g ->
                g.rules.forEach { r ->
                    when (r) {
                        is FilterRule.TagCount -> if (r.scope == TagScopeKind.Pattern && r.useRegex) {
                            val p = r.pattern.trim()
                            if (p.isNotEmpty() && !regexCache.containsKey(p)) {
                                regexCache[p] = compileRegex(p).getOrNull()
                            }
                        }
                        is FilterRule.TextRule -> if (r.op == TextOp.RegexMatch || r.op == TextOp.RegexNotMatch) {
                            val p = r.pattern.trim()
                            if (p.isNotEmpty() && !regexCache.containsKey(p)) {
                                regexCache[p] = compileRegex(p).getOrNull()
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }

        fun regexOf(pattern: String): Regex? {
            val p = pattern.trim()
            if (p.isEmpty()) return null
            return regexCache.getOrPut(p) { compileRegex(p).getOrNull() }
        }
    }

    fun matchesGroups(art: Art, groups: List<FilterRuleGroup>, ctx: EvalContext): Boolean {
        val active = groups.filter { it.rules.isNotEmpty() }
        if (active.isEmpty()) return true
        val pos = active.filterNot { it.exclude }
        val exc = active.filter { it.exclude }
        val posOk = pos.isEmpty() || pos.any { matchesGroup(art, it, ctx) }
        if (!posOk) return false
        return exc.none { matchesGroup(art, it, ctx) }
    }

    fun matchesGroup(art: Art, group: FilterRuleGroup, ctx: EvalContext): Boolean {
        if (group.rules.isEmpty()) return true
        return group.rules.all { matchesRule(art, it, ctx) }
    }

    fun matchesRule(art: Art, rule: FilterRule, ctx: EvalContext): Boolean = when (rule) {
        is FilterRule.TagMatch -> evalTagMatch(art, rule, ctx)
        is FilterRule.TagCount -> evalTagCount(art, rule, ctx)
        is FilterRule.RoleRule -> evalRoleRule(art, rule, ctx)
        is FilterRule.PriceRule -> evalPriceRule(art, rule)
        is FilterRule.TextRule -> evalTextRule(art, rule, ctx)
        is FilterRule.CountRule -> evalCountRule(art, rule)
    }

    private fun evalTagMatch(art: Art, rule: FilterRule.TagMatch, ctx: EvalContext): Boolean {
        val wanted = rule.tagNames.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (wanted.isEmpty()) return rule.mode == TagMatchMode.ExcludeAny
        val artTagNames = art.tagIds.mapNotNull { ctx.tagById[it]?.name }.toSet()
        return when (rule.mode) {
            TagMatchMode.IncludeAny -> wanted.any { it in artTagNames }
            TagMatchMode.IncludeAll -> wanted.all { it in artTagNames }
            TagMatchMode.ExcludeAny -> wanted.none { it in artTagNames }
        }
    }

    private fun evalTagCount(art: Art, rule: FilterRule.TagCount, ctx: EvalContext): Boolean {
        val entities = art.tagIds.distinct().mapNotNull { ctx.tagById[it] }
        val hitCount: Long = when (rule.scope) {
            TagScopeKind.All -> entities.size.toLong()
            TagScopeKind.Group -> {
                val targetGid = rule.groupId.takeIf { it.isNotEmpty() }
                entities.count { it.groupId == targetGid }.toLong()
            }
            TagScopeKind.Pattern -> {
                val p = rule.pattern.trim()
                if (p.isEmpty()) return false
                if (rule.useRegex) {
                    val rx = ctx.regexOf(p) ?: return false
                    entities.count { rx.containsMatchIn(it.name) }.toLong()
                } else {
                    entities.count { it.name.contains(p, ignoreCase = true) }.toLong()
                }
            }
            TagScopeKind.Picked -> {
                val wanted = rule.tagNames.toSet()
                if (wanted.isEmpty()) 0L
                else entities.count { it.name in wanted }.toLong()
            }
        }
        val target: Long = when (rule.targetKind) {
            TagCountTarget.Number -> rule.value.toLong()
            TagCountTarget.ActiveRoles -> art.roleIds.count { it !in ctx.petIds }.toLong()
        }
        val hi: Long? = if (rule.targetKind == TagCountTarget.Number) rule.maxValue?.toLong() else null
        return rule.op.test(hitCount, target, hi)
    }

    private fun evalRoleRule(art: Art, rule: FilterRule.RoleRule, ctx: EvalContext): Boolean = when (rule.kind) {
        RoleRuleKind.ActiveCount -> {
            val c = art.roleIds.count { it !in ctx.petIds }.toLong()
            rule.op.test(c, rule.value.toLong(), rule.maxValue?.toLong())
        }
        RoleRuleKind.AllCount -> {
            rule.op.test(art.roleIds.size.toLong(), rule.value.toLong(), rule.maxValue?.toLong())
        }
        RoleRuleKind.PetCount -> {
            val c = art.roleIds.count { it in ctx.petIds }.toLong()
            rule.op.test(c, rule.value.toLong(), rule.maxValue?.toLong())
        }
        RoleRuleKind.IncludeAny -> rule.roleIds.isNotEmpty() && art.roleIds.any { it in rule.roleIds }
        RoleRuleKind.IncludeAll -> rule.roleIds.isNotEmpty() && art.roleIds.toSet().containsAll(rule.roleIds)
        RoleRuleKind.ExcludeAny -> rule.roleIds.isEmpty() || art.roleIds.none { it in rule.roleIds }
    }

    private fun evalPriceRule(art: Art, rule: FilterRule.PriceRule): Boolean {
        val p = art.priceTotal
        return when (rule.kind) {
            PriceRuleKind.Missing -> p == null
            PriceRuleKind.Present -> p != null
            PriceRuleKind.Free -> p == 0L
            PriceRuleKind.Compare -> p != null && rule.op.test(p, rule.value, rule.maxValue)
        }
    }

    private fun evalTextRule(art: Art, rule: FilterRule.TextRule, ctx: EvalContext): Boolean {
        val p = rule.pattern.trim()
        if (rule.field == TextFieldKind.VersionLabel) {
            val labels = art.versions.map { it.label.trim() }
            return when (rule.op) {
                TextOp.IsEmpty -> labels.all { it.isEmpty() }
                TextOp.NotEmpty -> labels.any { it.isNotEmpty() }
                TextOp.Contains -> p.isNotEmpty() && labels.any { it.contains(p, ignoreCase = true) }
                TextOp.NotContains -> p.isEmpty() || labels.all { !it.contains(p, ignoreCase = true) }
                TextOp.RegexMatch -> {
                    val rx = ctx.regexOf(p) ?: return false
                    labels.any { rx.containsMatchIn(it) }
                }
                TextOp.RegexNotMatch -> {
                    val rx = ctx.regexOf(p) ?: return false
                    labels.all { !rx.containsMatchIn(it) }
                }
            }
        }
        val text = when (rule.field) {
            TextFieldKind.Title -> art.title.trim()
            TextFieldKind.Note -> art.note.trim()
            TextFieldKind.Platform -> art.platform.trim()
            TextFieldKind.ArtistName -> if (art.selfMade) "自制" else ctx.names.artistsText(art)
            TextFieldKind.VersionLabel -> ""
        }
        return when (rule.op) {
            TextOp.IsEmpty -> text.isEmpty()
            TextOp.NotEmpty -> text.isNotEmpty()
            TextOp.Contains -> p.isNotEmpty() && text.contains(p, ignoreCase = true)
            TextOp.NotContains -> p.isEmpty() || !text.contains(p, ignoreCase = true)
            TextOp.RegexMatch -> {
                val rx = ctx.regexOf(p) ?: return false
                rx.containsMatchIn(text)
            }
            TextOp.RegexNotMatch -> {
                val rx = ctx.regexOf(p) ?: return false
                !rx.containsMatchIn(text)
            }
        }
    }

    private fun evalCountRule(art: Art, rule: FilterRule.CountRule): Boolean = when (rule.kind) {
        MetaCountKind.VersionCount -> rule.op.test(art.versions.size.toLong(), rule.value.toLong(), rule.maxValue?.toLong())
        MetaCountKind.ArtistCount -> rule.op.test(art.allArtistIds.size.toLong(), rule.value.toLong(), rule.maxValue?.toLong())
        MetaCountKind.SelfMadeOnly -> art.selfMade
        MetaCountKind.NotSelfMade -> !art.selfMade
    }

    // ── 可读摘要（供筛选面板摘要卡片与预设自动命名复用） ───────────────

    fun summarizeRule(rule: FilterRule, tax: Taxonomy, tags: TagBook?): String = when (rule) {
        is FilterRule.TagMatch -> {
            val who = if (rule.tagNames.isEmpty()) "未选标签"
            else rule.tagNames.take(3).joinToString("·") { "#$it" } +
                if (rule.tagNames.size > 3) "等${rule.tagNames.size}项" else ""
            "标签${rule.mode.label} $who"
        }
        is FilterRule.TagCount -> {
            val scopeTxt = when (rule.scope) {
                TagScopeKind.All -> "全部标签"
                TagScopeKind.Group -> {
                    if (rule.groupId.isEmpty()) "[未分组]标签"
                    else "[${tags?.groupById(rule.groupId)?.name ?: "已删分组"}]标签"
                }
                TagScopeKind.Pattern -> {
                    val mode = if (rule.useRegex) "正则" else "含"
                    "标签($mode「${rule.pattern.ifBlank { "…" }}」)"
                }
                TagScopeKind.Picked -> {
                    if (rule.tagNames.isEmpty()) "指定标签"
                    else rule.tagNames.take(2).joinToString("·") { "#$it" } +
                        if (rule.tagNames.size > 2) "等${rule.tagNames.size}项" else ""
                }
            }
            val cmpTxt = when {
                rule.targetKind == TagCountTarget.ActiveRoles -> "${rule.op.symbol} 出场角色数"
                rule.op == NumOp.Between -> "介于 ${rule.value}~${rule.maxValue ?: rule.value}"
                else -> "${rule.op.symbol} ${rule.value}"
            }
            "$scopeTxt $cmpTxt"
        }
        is FilterRule.RoleRule -> when (rule.kind) {
            RoleRuleKind.ActiveCount, RoleRuleKind.AllCount, RoleRuleKind.PetCount -> {
                val cmp = if (rule.op == NumOp.Between) "介于 ${rule.value}~${rule.maxValue ?: rule.value}" else "${rule.op.symbol} ${rule.value}"
                "${rule.kind.label} $cmp"
            }
            RoleRuleKind.IncludeAny, RoleRuleKind.IncludeAll, RoleRuleKind.ExcludeAny -> {
                val rNames = rule.roleIds.mapNotNull { tax.roleName(it) }
                val who = if (rNames.isEmpty()) "未选" else rNames.take(2).joinToString("·") + if (rNames.size > 2) "等" else ""
                "${rule.kind.label} $who"
            }
        }
        is FilterRule.PriceRule -> when (rule.kind) {
            PriceRuleKind.Missing -> "价格未填"
            PriceRuleKind.Present -> "价格已填"
            PriceRuleKind.Free -> "0元无偿"
            PriceRuleKind.Compare -> {
                if (rule.op == NumOp.Between) "价格 ¥${rule.value}~¥${rule.maxValue ?: rule.value}"
                else "价格 ${rule.op.symbol} ¥${rule.value}"
            }
        }
        is FilterRule.TextRule -> when (rule.op) {
            TextOp.IsEmpty, TextOp.NotEmpty -> "${rule.field.label}${rule.op.label}"
            else -> "${rule.field.label}${rule.op.label}「${rule.pattern.ifBlank { "…" }}」"
        }
        is FilterRule.CountRule -> when (rule.kind) {
            MetaCountKind.SelfMadeOnly, MetaCountKind.NotSelfMade -> rule.kind.label
            MetaCountKind.VersionCount, MetaCountKind.ArtistCount -> {
                val cmp = if (rule.op == NumOp.Between) "介于 ${rule.value}~${rule.maxValue ?: rule.value}" else "${rule.op.symbol} ${rule.value}"
                "${rule.kind.label} $cmp"
            }
        }
    }

    fun summarizeGroup(group: FilterRuleGroup, tax: Taxonomy, tags: TagBook?): String =
        group.rules.joinToString(" 且 ") { summarizeRule(it, tax, tags) }

    /** 把整套两级条件组翻译成一句自然语言，供构建器顶部实时预览 */
    fun summarizeGroupsNatural(groups: List<FilterRuleGroup>, tax: Taxonomy, tags: TagBook?): String {
        val active = groups.filter { it.rules.isNotEmpty() }
        if (active.isEmpty()) return "暂未添加高级条件"
        val pos = active.filterNot { it.exclude }
        val exc = active.filter { it.exclude }
        val sb = StringBuilder()
        if (pos.isNotEmpty()) {
            sb.append("筛选：")
            sb.append(
                pos.joinToString(" 或 ") { g ->
                    val s = summarizeGroup(g, tax, tags)
                    if (pos.size > 1 && g.rules.size > 1) "($s)" else s
                }
            )
        } else {
            sb.append("筛选：全部稿件")
        }
        if (exc.isNotEmpty()) {
            sb.append("；但排除：")
            sb.append(
                exc.joinToString(" 或 ") { g ->
                    val s = summarizeGroup(g, tax, tags)
                    if (exc.size > 1 || g.rules.size > 1) "($s)" else s
                }
            )
        }
        return sb.toString()
    }

    /** 3 个高频常用场景模板（自动带入库内已有角色/分组/标签，点击后可再微调参数） */
    fun defaultTemplates(tax: Taxonomy, tags: TagBook): List<FilterRuleTemplate> {
        val nonPetRoles = tax.roles.filterNot { it.pet }
        val rA = nonPetRoles.getOrNull(0) ?: tax.roles.getOrNull(0)
        val rB = nonPetRoles.getOrNull(1) ?: tax.roles.getOrNull(1)
        val outfitGrp = tags.groups.firstOrNull { it.name.contains("服") } ?: tags.groups.firstOrNull()
        val officialTag = tags.all.firstOrNull { it.name.contains("公式") || it.name.contains("服") }?.name
        val comboTag = tags.all.firstOrNull { it.name.contains("组合") }?.name
        val illustTag = tags.all.firstOrNull { it.name.contains("插图") || it.name.contains("插画") }?.name
        val standTag = tags.all.firstOrNull { it.name.contains("立绘") }?.name

        val tRoleException = FilterRuleTemplate(
            id = "role_outfit_exc",
            title = "角色漏标服装（含双人例外）",
            subtitle = "含某角色且服装分组=0，但排除同框指定角色且含公式服",
            groups = listOf(
                FilterRuleGroup(
                    rules = listOf(
                        FilterRule.RoleRule(
                            kind = RoleRuleKind.IncludeAny,
                            roleIds = listOfNotNull(rA?.id),
                        ),
                        FilterRule.TagCount(
                            scope = if (outfitGrp != null) TagScopeKind.Group else TagScopeKind.Pattern,
                            groupId = outfitGrp?.id.orEmpty(),
                            pattern = if (outfitGrp == null) "服" else "",
                            op = NumOp.Eq,
                            value = 0,
                        ),
                    ),
                    exclude = false,
                ),
                FilterRuleGroup(
                    rules = listOf(
                        FilterRule.RoleRule(
                            kind = RoleRuleKind.IncludeAny,
                            roleIds = listOfNotNull(rB?.id),
                        ),
                        FilterRule.TagMatch(
                            mode = TagMatchMode.IncludeAny,
                            tagNames = listOfNotNull(officialTag),
                        ),
                    ),
                    exclude = true,
                ),
            ),
        )

        val tMultiRoleOutfit = FilterRuleTemplate(
            id = "multi_role_outfit",
            title = "多人 / 组合页服装标不足",
            subtitle = "服装类标签数少于出场角色数（自动忽略附属角色）",
            groups = listOf(
                FilterRuleGroup(
                    rules = buildList {
                        if (comboTag != null) {
                            add(FilterRule.TagMatch(TagMatchMode.IncludeAny, listOf(comboTag)))
                        } else {
                            add(FilterRule.RoleRule(RoleRuleKind.ActiveCount, op = NumOp.Gte, value = 2))
                        }
                        add(
                            FilterRule.TagCount(
                                scope = TagScopeKind.Pattern,
                                pattern = "服",
                                useRegex = false,
                                op = NumOp.Lt,
                                targetKind = TagCountTarget.ActiveRoles,
                            )
                        )
                    },
                    exclude = false,
                ),
            ),
        )

        val tPriceAudit = FilterRuleTemplate(
            id = "price_audit",
            title = "疑似填错价自查",
            subtitle = "按标签分档查低价稿件（1~99 自动避开 ¥0 无偿稿）",
            groups = buildList {
                add(
                    FilterRuleGroup(
                        rules = listOf(
                            FilterRule.TagMatch(TagMatchMode.IncludeAny, listOfNotNull(illustTag)),
                            FilterRule.PriceRule(PriceRuleKind.Compare, op = NumOp.Between, value = 1L, maxValue = 99L),
                        ),
                        exclude = false,
                    )
                )
                if (standTag != null) {
                    add(
                        FilterRuleGroup(
                            rules = listOf(
                                FilterRule.TagMatch(TagMatchMode.IncludeAny, listOf(standTag)),
                                FilterRule.PriceRule(PriceRuleKind.Compare, op = NumOp.Between, value = 1L, maxValue = 149L),
                            ),
                            exclude = false,
                        )
                    )
                }
            },
        )

        return listOf(tRoleException, tMultiRoleOutfit, tPriceAudit)
    }

    // ── JSON 编解码与实体引用清理 ───────────────────────────────────────

    fun encodeGroups(groups: List<FilterRuleGroup>): JSONArray {
        val arr = JSONArray()
        groups.filter { it.rules.isNotEmpty() }.forEach { g ->
            val rArr = JSONArray()
            g.rules.forEach { r -> rArr.put(encodeRule(r)) }
            val go = JSONObject().put("rules", rArr)
            if (g.exclude) go.put("exclude", true)
            arr.put(go)
        }
        return arr
    }

    fun decodeGroups(arr: JSONArray?): List<FilterRuleGroup> {
        if (arr == null) return emptyList()
        val out = ArrayList<FilterRuleGroup>(arr.length())
        for (i in 0 until arr.length()) {
            val go = arr.optJSONObject(i) ?: continue
            val rArr = go.optJSONArray("rules") ?: continue
            val rules = ArrayList<FilterRule>(rArr.length())
            for (j in 0 until rArr.length()) {
                val ro = rArr.optJSONObject(j) ?: continue
                decodeRule(ro)?.let { rules += it }
            }
            if (rules.isNotEmpty()) out += FilterRuleGroup(rules, exclude = go.optBoolean("exclude", false))
        }
        return out
    }

    private fun encodeRule(r: FilterRule): JSONObject = when (r) {
        is FilterRule.TagMatch -> JSONObject()
            .put("type", "tag_match")
            .put("mode", r.mode.name)
            .put("tagNames", JSONArray().also { a -> r.tagNames.forEach { a.put(it) } })
        is FilterRule.TagCount -> JSONObject()
            .put("type", "tag_count")
            .put("scope", r.scope.name)
            .put("groupId", r.groupId)
            .put("pattern", r.pattern)
            .put("useRegex", r.useRegex)
            .put("tagNames", JSONArray().also { a -> r.tagNames.forEach { a.put(it) } })
            .put("op", r.op.name)
            .put("targetKind", r.targetKind.name)
            .put("value", r.value)
            .apply { if (r.maxValue != null) put("maxValue", r.maxValue) }
        is FilterRule.RoleRule -> JSONObject()
            .put("type", "role")
            .put("kind", r.kind.name)
            .put("op", r.op.name)
            .put("value", r.value)
            .apply { if (r.maxValue != null) put("maxValue", r.maxValue) }
            .put("roleIds", JSONArray().also { a -> r.roleIds.forEach { a.put(it) } })
        is FilterRule.PriceRule -> JSONObject()
            .put("type", "price")
            .put("kind", r.kind.name)
            .put("op", r.op.name)
            .put("value", r.value)
            .apply { if (r.maxValue != null) put("maxValue", r.maxValue) }
        is FilterRule.TextRule -> JSONObject()
            .put("type", "text")
            .put("field", r.field.name)
            .put("op", r.op.name)
            .put("pattern", r.pattern)
        is FilterRule.CountRule -> JSONObject()
            .put("type", "count")
            .put("kind", r.kind.name)
            .put("op", r.op.name)
            .put("value", r.value)
            .apply { if (r.maxValue != null) put("maxValue", r.maxValue) }
    }

    private fun decodeRule(o: JSONObject): FilterRule? = runCatching {
        when (o.strOrNull("type")) {
            "tag_match" -> FilterRule.TagMatch(
                mode = o.strOrNull("mode")?.let { runCatching { TagMatchMode.valueOf(it) }.getOrNull() } ?: TagMatchMode.IncludeAny,
                tagNames = o.strList("tagNames"),
            )
            "tag_count" -> FilterRule.TagCount(
                scope = o.strOrNull("scope")?.let { runCatching { TagScopeKind.valueOf(it) }.getOrNull() } ?: TagScopeKind.Group,
                groupId = if (o.isNull("groupId")) "" else o.optString("groupId", ""),
                pattern = if (o.isNull("pattern")) "" else o.optString("pattern", ""),
                useRegex = o.optBoolean("useRegex", false),
                tagNames = o.strList("tagNames"),
                op = o.strOrNull("op")?.let { runCatching { NumOp.valueOf(it) }.getOrNull() } ?: NumOp.Eq,
                targetKind = o.strOrNull("targetKind")?.let { runCatching { TagCountTarget.valueOf(it) }.getOrNull() } ?: TagCountTarget.Number,
                value = o.optInt("value", 1),
                maxValue = if (o.has("maxValue") && !o.isNull("maxValue")) o.optInt("maxValue") else null,
            )
            "role" -> FilterRule.RoleRule(
                kind = o.strOrNull("kind")?.let { runCatching { RoleRuleKind.valueOf(it) }.getOrNull() } ?: RoleRuleKind.ActiveCount,
                op = o.strOrNull("op")?.let { runCatching { NumOp.valueOf(it) }.getOrNull() } ?: NumOp.Gte,
                value = o.optInt("value", 2),
                maxValue = if (o.has("maxValue") && !o.isNull("maxValue")) o.optInt("maxValue") else null,
                roleIds = o.strList("roleIds"),
            )
            "price" -> FilterRule.PriceRule(
                kind = o.strOrNull("kind")?.let { runCatching { PriceRuleKind.valueOf(it) }.getOrNull() } ?: PriceRuleKind.Compare,
                op = o.strOrNull("op")?.let { runCatching { NumOp.valueOf(it) }.getOrNull() } ?: NumOp.Between,
                value = o.optLong("value", 1L),
                maxValue = if (o.has("maxValue") && !o.isNull("maxValue")) o.optLong("maxValue") else null,
            )
            "text" -> FilterRule.TextRule(
                field = o.strOrNull("field")?.let { runCatching { TextFieldKind.valueOf(it) }.getOrNull() } ?: TextFieldKind.Title,
                op = o.strOrNull("op")?.let { runCatching { TextOp.valueOf(it) }.getOrNull() } ?: TextOp.Contains,
                pattern = if (o.isNull("pattern")) "" else o.optString("pattern", ""),
            )
            "count" -> FilterRule.CountRule(
                kind = o.strOrNull("kind")?.let { runCatching { MetaCountKind.valueOf(it) }.getOrNull() } ?: MetaCountKind.VersionCount,
                op = o.strOrNull("op")?.let { runCatching { NumOp.valueOf(it) }.getOrNull() } ?: NumOp.Gte,
                value = o.optInt("value", 2),
                maxValue = if (o.has("maxValue") && !o.isNull("maxValue")) o.optInt("maxValue") else null,
            )
            else -> null
        }
    }.getOrNull()

    fun sanitizeGroups(
        groups: List<FilterRuleGroup>,
        tax: Taxonomy,
        tags: TagBook,
    ): List<FilterRuleGroup> {
        val validGroupIds = tags.groups.mapTo(HashSet()) { it.id }
        val validTagNames = tags.all.mapTo(HashSet()) { it.name }
        val validRoleIds = tax.roles.mapTo(HashSet()) { it.id }
        return groups.mapNotNull { g ->
            val clean = g.rules.mapNotNull { r ->
                when (r) {
                    is FilterRule.TagMatch -> {
                        val kept = r.tagNames.filter { it in validTagNames }
                        if (kept.isEmpty()) null else r.copy(tagNames = kept)
                    }
                    is FilterRule.TagCount -> when (r.scope) {
                        TagScopeKind.Group -> if (r.groupId.isEmpty() || r.groupId in validGroupIds) r else null
                        TagScopeKind.Picked -> {
                            val kept = r.tagNames.filter { it in validTagNames }
                            if (kept.isEmpty()) null else r.copy(tagNames = kept)
                        }
                        else -> r
                    }
                    is FilterRule.RoleRule -> when (r.kind) {
                        RoleRuleKind.IncludeAny, RoleRuleKind.IncludeAll, RoleRuleKind.ExcludeAny -> {
                            val kept = r.roleIds.filter { it in validRoleIds }
                            if (kept.isEmpty()) null else r.copy(roleIds = kept)
                        }
                        else -> r
                    }
                    else -> r
                }
            }
            if (clean.isEmpty()) null else FilterRuleGroup(clean, exclude = g.exclude)
        }
    }
}
