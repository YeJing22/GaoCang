package com.yejing.artvault.browse

import com.yejing.artvault.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AdvancedRulesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.newFolder("advanced").also { File(it, "meta").mkdirs() } }
    private val tax by lazy { Taxonomy(File(root, "meta/taxonomy.json")) }
    private val tags by lazy { TagBook.load(root) }
    private val names by lazy { VaultNames(ArtistBook.load(root), tags) }

    @Test fun interleavedGroupsRetainSourceLocationsAndDuplicateRules() {
        val price = FilterRule.PriceRule()
        val first = FilterRuleGroup(listOf(price), exclude = true)
        val second = FilterRuleGroup(listOf(price, price))
        val groups = listOf(first, second, first, second)
        val sections = groups.ruleSections()
        assertEquals(listOf("条件组 1", "条件组 2", "排除组 1", "排除组 2"), sections.map { it.title })
        assertEquals(listOf(1, 3, 0, 2), sections.map { it.index })
        val target = RuleTarget(sections[1].index, false, 1)
        val changed = target.put(groups, FilterRule.CountRule())
        assertEquals(groups.take(3), changed.take(3))
        assertEquals(listOf(price, FilterRule.CountRule()), changed[3].rules)
        assertEquals(listOf(price, price), groups[3].rules)
        val reduced = target.remove(changed)
        assertEquals(listOf(price), reduced.last().rules)
        assertEquals(listOf(second, first, reduced.last()), RuleTarget(0, true, 0).remove(reduced))
    }

    @Test fun sameGroupRequiresBothConditionsAndSeparateGroupsExcludeEither() {
        val a = tax.addRole("青禾", null).id
        val b = tax.addRole("小满", null).id
        val tag = tags.ensure("公式服")!!
        val pool = (1..5).map { id ->
            Art(id = "$id", title = "", platform = "", priceTotal = null, receivedAt = null, versions = emptyList(),
                roleIds = listOfNotNull(a.takeIf { id != 5 }, b.takeIf { id == 2 || id >= 4 }),
                tagIds = if (id >= 3) listOf(tag) else emptyList())
        }
        fun role(id: String) = FilterRule.RoleRule(RoleRuleKind.IncludeAny, roleIds = listOf(id))
        fun ids(groups: List<FilterRuleGroup>) = Filter(ruleGroups = groups)
            .apply(pool, names, tax, tagBook = tags).map { it.id }.sorted()
        val selected = RuleTarget(null, false).put(emptyList(), role(a))
        val except = RuleTarget(null, true).put(selected, role(b))
        val tagged = FilterRule.TagMatch(tagNames = listOf("公式服"))
        val joined = RuleTarget(1, true).put(except, tagged)
        val split = RuleTarget(null, true).put(except, tagged)
        assertEquals(listOf("1", "2", "3", "4"), ids(selected))
        assertEquals(listOf("1", "2", "3"), ids(joined))
        assertEquals(listOf("1"), ids(split))
        assertEquals(listOf("1", "2", "3"), ids(joined.filter { it.exclude }))
        assertEquals(ids(joined), ids(joined.reversed()))
        assertEquals(1, ids(joined.filterNot { it.exclude }).size - ids(joined).size)
        val groupCounts = joined.ruleSections().map { section ->
            section.hits(joined, ids(joined).size) { ids(it).size }
        }
        assertEquals(listOf(4, 1), groupCounts)
        // 两个排除组都命中 04。每组各匹配 2 件，实际总共剔除 3 件。
        assertEquals(listOf(4, 2, 2), split.ruleSections().map { section ->
            section.hits(split, ids(split).size) { ids(it).size }
        })
        assertNull(split.ruleSections().first().hits(split, null) { fail("invalid draft"); 0 })
        val restored = FilterRuleEngine.decodeGroups(FilterRuleEngine.encodeGroups(joined))
        assertEquals(joined, restored)
    }

    @Test fun moneyKeepsZeroBlankAndMissingDistinct() {
        val price = FilterRule.PriceRule()
        val empty = RuleNumbers("", "99")
        assertNull(empty.applyTo(price))
        assertNull(RuleNumbers("0", "").applyTo(price))
        assertNull(RuleNumbers("100", "99").applyTo(price))
        assertNull(RuleNumbers("0", "99999999999999999999").applyTo(price))
        assertEquals(price.copy(value = 0), RuleNumbers("0", "99").applyTo(price))
        assertEquals(price.copy(value = 0, maxValue = 0), RuleNumbers("0", "0").applyTo(price))
        assertEquals(RuleNumbers("2", "8"), RuleNumbers.from(price.copy(value = 8, maxValue = 2)))
        assertEquals(RuleNumbers("8", "8"), RuleNumbers.from(price.copy(value = 8, maxValue = null)))
        for (kind in listOf(PriceRuleKind.Present, PriceRuleKind.Free, PriceRuleKind.Missing)) {
            val withoutInput = price.copy(kind = kind)
            assertEquals(withoutInput, empty.applyTo(withoutInput))
        }
        assertEquals(3, PriceRuleKind.entries.filterNot { it == PriceRuleKind.Compare }
            .map { price.copy(kind = it).describe(tax, tags).condition }.distinct().size)
    }

    @Test fun countOperandsRespectRangesAndDynamicRoleTargets() {
        val roles = FilterRule.RoleRule(op = NumOp.Between)
        val numbers = RuleNumbers("0", "3")
        assertEquals(roles.copy(value = 0, maxValue = 3), numbers.applyTo(roles))
        assertNull(RuleNumbers("0", "2147483648").applyTo(roles))
        val meta = FilterRule.CountRule(kind = MetaCountKind.ArtistCount, op = NumOp.Gte)
        assertEquals(meta.copy(value = 0, maxValue = null), numbers.applyTo(meta))
        assertNull(RuleNumbers("2147483648", "").applyTo(meta))
        val compare = FilterRule.TagCount(scope = TagScopeKind.All, op = NumOp.Lt, targetKind = TagCountTarget.ActiveRoles)
        for (rule in listOf(compare, roles.copy(kind = RoleRuleKind.IncludeAll), meta.copy(kind = MetaCountKind.SelfMadeOnly))) {
            assertNull(rule.numberOp)
            assertEquals(rule, RuleNumbers("", "").applyTo(rule))
        }
        assertTrue(compare.describe(tax, tags).condition.contains("不含附属"))
    }

    @Test fun incompleteTemplatesAndBrokenExpressionsCannotMasqueradeAsValidFilters() {
        val price = FilterRuleEngine.defaultTemplates(tax, tags).single { it.id == "price_audit" }
        assertTrue(price.groups.hasIncompleteRule(tax, tags))
        tags.ensure("插图")
        val repaired = RuleTarget(0, false, 0).put(price.groups, FilterRule.TagMatch(tagNames = listOf("插图")))
        assertFalse(repaired.hasIncompleteRule(tax, tags))
        val broken = listOf(
            FilterRule.TagMatch(TagMatchMode.ExcludeAny),
            FilterRule.TagCount(scope = TagScopeKind.Picked),
            FilterRule.TagCount(scope = TagScopeKind.Group, groupId = "unavailable"),
            FilterRule.TagCount(scope = TagScopeKind.Pattern, pattern = "[", useRegex = true),
            FilterRule.RoleRule(kind = RoleRuleKind.ExcludeAny),
            FilterRule.RoleRule(kind = RoleRuleKind.IncludeAny, roleIds = listOf("missing")),
            FilterRule.TextRule(op = TextOp.NotContains, pattern = "  "),
            FilterRule.TextRule(op = TextOp.RegexNotMatch, pattern = "("),
        )
        broken.forEach { assertNotNull(it.problem(tax, tags)) }
        assertNull(FilterRule.TextRule(op = TextOp.IsEmpty).problem(tax, tags))
        assertNull(FilterRule.TextRule(op = TextOp.RegexMatch, pattern = "透明|线稿").problem(tax, tags))
        assertNull(FilterRule.TagCount(scope = TagScopeKind.Group, groupId = "").problem(tax, tags))
    }

    @Test fun fullPreviewContainsAllNamesAndExactComparison() {
        val selected = listOf("礼服", "夜景", "单人", "透明底")
        val rule = FilterRule.TagMatch(TagMatchMode.IncludeAll, selected)
        assertTrue(rule.describe(tax, tags).condition.contains("4 项"))
        assertEquals("全含 礼服、夜景、单人、透明底", rule.describe(tax, tags, full = true).condition)
        assertEquals("1–99 元", FilterRule.PriceRule().describe(tax, tags).condition)
        val negative = FilterRule.TextRule(TextFieldKind.VersionLabel, TextOp.NotContains, "草稿")
        assertEquals(RuleLine("版本名", "不含「草稿」"), negative.describe(tax, tags))
    }

    @Test fun rolesWithSameNameShowWorldWithoutChangingIds() {
        val a = tax.addRole("小满", tax.addWorld("北城").id)
        val b = tax.addRole("小满", tax.addWorld("南城").id)
        val selected = FilterRule.RoleRule(RoleRuleKind.IncludeAll, roleIds = listOf(b.id, a.id))
        assertEquals("同框 小满（南城）、小满（北城）", selected.describe(tax, tags).condition)
        assertEquals(listOf(b.id, a.id), selected.roleIds)
    }
}
