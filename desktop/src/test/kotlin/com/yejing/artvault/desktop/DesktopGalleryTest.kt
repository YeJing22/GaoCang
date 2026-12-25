package com.yejing.artvault.desktop

import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.geometry.Offset
import com.yejing.artvault.*
import com.yejing.artvault.browse.effectiveSelectionMode
import com.yejing.artvault.browse.preview
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopGalleryTest {
    @get:Rule val tmp = TemporaryFolder()
    private val tax = Taxonomy(null)
    private val artists by lazy { ArtistBook.load(tmp.root) }
    private val tags by lazy { TagBook.load(tmp.root) }
    private val names by lazy { VaultNames(artists, tags) }
    private val primary = Ver("p", "p", "", "png", 200, 400, false, true)
    private val work = Art("a", "冬日", receivedAt = "2026-01-03", priceTotal = 0, platform = "", versions = listOf(primary))
    private val side = work.copy(id = "s", kind = ArtKind.NonArt, folderId = "sub", priceTotal = null)
    private val items = listOf(
        work.copy(links = listOf(ArtLink("b", "设定图"))),
        work.copy(id = "b", title = "夏日", priceTotal = 99),
        side.copy(reference = true),
        side.copy(id = "t", starred = true),
    )

    private fun DesktopWorkspaceTab.ids() =
        query(items, names, tax, tags, referenceLinkStats(items).keys).map { it.id }.toSet()

    @Test fun showcaseManualAndLinkedReferencesAndExplicitScopeAreDistinct() {
        val tab = DesktopWorkspaceTab("start")
        assertEquals(GalleryScope.Showcase, tab.scope)
        assertEquals(setOf("a", "b", "t"), tab.ids())
        tab.scope = GalleryScope.Reference
        assertEquals(setOf("b", "s"), tab.ids())
        tab.scope = GalleryScope.All
        assertEquals(items.size, tab.ids().size)
        tab.scope = GalleryScope.SubLibrary
        assertEquals(setOf("s", "t"), tab.ids())
        tab.filter = Filter().chooseKind(KindFilter.Artwork)
        assertEquals(setOf("a", "b"), tab.ids())
        tab.filter = Filter()
        tab.nav = DesktopNav.Starred
        assertEquals(setOf("t"), tab.ids())
        tab.nav = DesktopNav.ToClean
        assertEquals(setOf("s", "t"), tab.ids())
        tab.scope = GalleryScope.Showcase
        assertEquals(setOf("a", "b"), tab.ids())
    }

    @Test fun selectingASubfolderIncludesUnstarredEntriesAndPreservesDeliberateShowcase() {
        val tab = DesktopWorkspaceTab("one")
        tab.filter = Filter(excludedFolderIds = setOf("sub")).folderChoice("sub", true, tab.scope, false)
        assertEquals(KindFilter.NonArt, tab.filter.kind)
        assertTrue(tab.filter.excludedFolderIds.isEmpty())
        assertEquals(setOf("s", "t"), tab.ids())
        tab.filter = Filter().chooseKind(KindFilter.Showcase).folderChoice("sub", true, tab.scope, false)
        assertEquals(setOf("t"), tab.ids())
        tab.filter = tab.filter.folderChoice("sub", true, tab.scope, true)
        assertNull(tab.filter.folderId)
        assertEquals(setOf("a", "b"), tab.ids())
        tab.filter = Filter().chooseKind(KindFilter.NonArt).folderChoice("main", false, tab.scope, false)
        assertEquals(KindFilter.Artwork, tab.filter.kind)
    }

    @Test fun positionsBelongToViewAndTabAndResetWhenTheQueryChanges() {
        val tab = DesktopWorkspaceTab("first")
        val first = tab.scroll()
        tab.scope = GalleryScope.SubLibrary
        assertNotSame(first, tab.scroll())
        tab.scope = GalleryScope.Showcase
        assertSame(first, tab.scroll())
        assertNotSame(first, DesktopWorkspaceTab("second").scroll())
        tab.filter = Filter(query = "changed")
        assertNotSame(first, tab.scroll())
        val review = tab.review
        val position = review.position()
        review.page = ReviewPage.Artists
        assertNotSame(position, review.position())
        review.page = ReviewPage.Time
        assertSame(position, review.position())
    }

    @Test fun exclusionsOnlyCountPositiveCandidatesAndUnionDoesNotDoubleCount() {
        val all = FilterRuleGroup(listOf(FilterRule.PriceRule(PriceRuleKind.Present)))
        val free = FilterRuleGroup(listOf(FilterRule.PriceRule(PriceRuleKind.Free)))
        val matching = FilterRuleGroup(listOf(FilterRule.TextRule(pattern = "冬日")), exclude = true)
        val groups = listOf(all, free, matching, matching)
        val context = FilterRuleEngine.EvalContext(tax, names, tags, groups)
        val result = previewDesktopRules(items, groups, context)
        assertEquals(2, result.included)
        assertEquals(listOf(2, 1, 1, 1), result.hits)
        assertEquals(1, result.total)
        val tab = DesktopWorkspaceTab("tab", initialFilter = Filter(ruleGroups = groups))
        assertEquals(setOf("b"), tab.ids())
    }

    @Test fun badRulesDoNotSilentlyBecomeZeroOrWidenTheResults() {
        val zero = FilterRule.PriceRule(op = NumOp.Eq, value = 0)
        assertNull(zero.inputProblem(tax, tags))
        assertNotNull(zero.copy(value = -1).inputProblem(tax, tags))
        assertNotNull(zero.copy(op = NumOp.Between, value = 9, maxValue = 0).inputProblem(tax, tags))
        assertNotNull(FilterRule.TextRule(op = TextOp.RegexNotMatch, pattern = "[").inputProblem(tax, tags))
        assertNotNull(FilterRule.TagMatch(tagNames = listOf("已删")).inputProblem(tax, tags))
        assertNotNull(Filter(priceMin = 1, priceMax = 0).rangeProblem())
        assertNotNull(Filter(dateFrom = "2026-04-01", dateTo = "2026-03-01").rangeProblem())
    }

    @Test fun batchPreviewUsesTheSameFieldIntentAsMobileAndNeverCreatesEntities() {
        val target = work.copy(roleIds = listOf("r"), tagIds = listOf("t"))
        val empty = effectiveSelectionMode(FieldMode.Replace, emptyList())
        assertEquals(FieldMode.Skip, empty)
        assertEquals(FieldMode.Clear, effectiveSelectionMode(FieldMode.Clear, emptyList()))
        assertTrue(AssignPatch(roleMode = empty, tagMode = empty).isEmpty)
        val add = AssignPatch(tagMode = FieldMode.Add, tags = listOf("未建"))
        assertEquals(1, add.preview(listOf(target), artists, tags).additions)
        assertNull(tags.byName("未建"))
        val clear = AssignPatch(roleMode = FieldMode.Clear).preview(listOf(target, work), artists, tags)
        assertEquals(listOf(target), clear.overwrites)
        assertEquals(1, clear.unchanged)
        assertEquals(1, AssignPatch(priceTotal = 0).preview(listOf(work, side, work.copy(priceTotal = null)), artists, tags).changes)
    }

    @Test fun versionsFollowIdsAndTheViewportOnlySurvivesEqualAspectRatios() {
        val other = primary.copy(id = "second", blob = "different", w = 500, h = 1000, isPrimary = false)
        val before = work.copy(versions = listOf(primary, other))
        val after = before.copy(versions = before.versions.reversed())
        assertEquals(1, before.versionPosition("second"))
        assertEquals(0, after.versionPosition("second"))
        assertEquals(1, after.versionPosition("deleted"))
        assertEquals(primary.canvasKey(), other.canvasKey())
        assertNotEquals(primary.canvasKey(), other.copy(w = 501).canvasKey())
        assertEquals(IntSize(300, 600), fitSize(IntSize(900, 600), primary))
        val area = IntSize(900, 600)
        assertEquals(Offset(0f, 300f), clampPan(Offset(1000f, 1000f), 2f, area, fitSize(area, primary)))
        assertEquals(Offset.Zero, clampPan(Offset(22f, -40f), 1f, area, fitSize(area, primary)))
    }

    @Test fun movingAndRegroupingFramesKeepsFormsBoundToFirstImage() {
        val files = (1..4).map { tmp.newFile("$it.png") }
        val plan = DesktopImportPlan(files)
        plan.grouped = true
        plan.current.apply {
            title = "一"
            artistList = listOf("甲", "乙")
            shareTexts = mapOf("甲" to "8", "乙" to "0")
            priceStr = "8"
            receivedAt = "2026-03-04"
            dateTouched = true
            chosenTags = listOf("新标签")
        }
        plan.select(1)
        plan.current.apply { title = "二"; priceStr = "0"; receivedAt = "2026-05-06" }
        plan.copyPrevious()
        assertTrue(plan.current.shareTexts.isEmpty())
        assertEquals(listOf("新标签"), plan.current.chosenTags)
        plan.changeGrouping(plan.grouping.toggle(1))
        assertEquals(0, plan.page)
        assertEquals(3, plan.grouping.works)
        assertEquals("一", plan.current.title)
        plan.changeGrouping(ImportGrouping.separate(4))
        plan.move(1, 0)
        val entries = plan.entries()
        assertEquals(files[1], entries.first().first.single())
        assertEquals("二", entries.first().second.title)
        assertEquals("2026-05-06", entries.first().second.receivedAt)
        assertEquals(listOf(0L, 8L, null, null), entries.map { it.second.priceTotal })
        plan.current.priceStr = "1234567890123456789012"
        plan.select(3)
        assertEquals(0, plan.problem()?.first)
    }
    @Test fun inclusionAndExclusionStayDisjointAcrossWorldsAndKeepSelectionOrder() {
        val own = RoleSelection(linkedSetOf("r1", "r2"), setOf("pet"))
        val joint = own.toggle("r1", true).toggle("pet", false).toggle("r3", false)
        assertEquals(listOf("r2", "pet", "r3"), joint.included.toList())
        assertEquals(setOf("r1"), joint.excluded)
        assertEquals(emptySet<String>(), joint.toggle("r1", true).excluded)
        assertEquals(setOf("r1", "r2"), own.included)
    }
    @Test fun groupDisplayOrderMapsToOriginalIndicesAndInactiveNumbersStayOffDisk() {
        val exclude = FilterRuleGroup(listOf(FilterRule.TextRule(pattern = "A")), exclude = true)
        val positive = FilterRuleGroup(listOf(FilterRule.CountRule()))
        val sections = listOf(exclude, positive, exclude, positive).sections()
        assertEquals(listOf(1, 3, 0, 2), sections.map { it.index })
        assertEquals(listOf("满足组 1", "满足组 2", "排除组 1", "排除组 2"), sections.map { it.title })
        val free = FilterRule.PriceRule(PriceRuleKind.Free, value = -1, maxValue = -1).forApply() as FilterRule.PriceRule
        assertEquals(0L, free.value)
        assertNull(free.maxValue)
    }
}
