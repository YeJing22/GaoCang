package com.yejing.artvault

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 只跑纯 Kotlin 状态转移、几何与临时目录读写，不启动 Android。 */
class RoleRelationEditingTest {
    @get:Rule val tmp = TemporaryFolder()

    private val left = Role("a", "小澄", null)
    private val right = Role("b", "阿舟", null)
    private val mentor = RoleRelation("mentor", "a", "b", "师父", true)
    private val student = RoleRelation("student", "b", "a", "徒弟", true)
    private val thought = RoleRelation("idea", "a", "b", "明明想见他。", true, kind = RelationKind.Thought)

    @Test fun sentenceDirectionIsBasedOnIdsNotOpeningOrderOrLinePosition() {
        for ((a, b) in listOf(left to right, right to left)) {
            assertEquals("小澄是阿舟的师父", mentor.sentence(a, b).text)
            assertEquals("阿舟是小澄的徒弟", student.sentence(a, b).text)
            assertEquals("小澄对阿舟的想法是“明明想见他。”", thought.sentence(a, b).text)
            assertEquals("小澄是阿舟的师父", listOf(mentor, thought).connections().single().summary(a, b, true))
            assertEquals("小澄对阿舟的想法", listOf(thought).connections().single().summary(a, b))
        }
        val shared = RoleRelation("friend", "b", "a", "搭档")
        assertEquals("小澄和阿舟是搭档", shared.sentence(left, right).text)
        assertEquals("小澄 → 阿舟  「逃避」", mentor.copy(label = "逃避").sentence(left, right).text)
        assertEquals("小澄和阿舟的关系是“从小带大”", shared.copy(label = "从小带大").sentence(left, right).text)
        val full = left.copy(name = "Eleanor Alexandra Whitmore-Sinclair")
        val other = right.copy(name = "Julian Nathaniel Alexander de Beaumont")
        assertEquals("${full.name} 是 ${other.name} 的师父", mentor.sentence(full, other).text)
    }

    @Test fun togglingTabsSavingAndCancellingKeepsTheOtherDraftAndExistingRecords() {
        val saved = listOf(mentor, student, thought)
        val edited = mentor.copy(label = "老师", note = "原文")
        var state = PairEditor(RelationKind.Identity).start(mentor).change(edited)
        state = state.select(RelationKind.Thought)
        assertEquals(listOf(thought), state.statements(saved))
        val reverse = blankStatement(right, left, RelationKind.Thought)
        state = state.start(reverse).change(reverse.copy(label = "ひみつ。"))
        assertEquals(listOf(thought, reverse), state.statements(saved))
        state = state.select(RelationKind.Identity)
        assertEquals(edited, state.active?.value)
        state = state.start(student).change(student.copy(label = "学生")).finish()
        assertEquals(edited, state.draft(mentor)?.value)
        assertNull(state.draft(student))
        assertTrue(state.dirty)
        state = state.start(mentor).finish()
        assertTrue(state.dirty)
        state = state.select(RelationKind.Thought)
        assertEquals("ひみつ。", state.active?.value?.label)
        state = state.finish()
        assertFalse(state.dirty)
        assertEquals(listOf(thought), state.statements(saved))
        assertEquals("师父", saved[0].label)
    }

    @Test fun fourNewStatementsAndSharedTitleHaveIndependentSlots() {
        val shared = blankStatement(left, right, RelationKind.Identity, shared = true)
        val items = RelationKind.entries.flatMap {
            listOf(blankStatement(left, right, it), blankStatement(right, left, it))
        } + shared
        assertEquals(5, items.map { it.statementKey }.distinct().size)
        var state = PairEditor(RelationKind.Identity)
        items.forEachIndexed { i, item -> state = state.start(item).change(item.copy(label = "内容$i")) }
        assertEquals(3, state.statements(emptyList()).size)
        assertEquals(2, state.select(RelationKind.Thought).statements(emptyList()).size)
        items.forEachIndexed { i, item -> assertEquals("内容$i", state.start(item).active?.value?.label) }
    }

    @Test fun editAndClassifyWithoutChangingTheOtherSideOrCreatingDuplicateNotes() {
        val file = File(tmp.newFolder(), "taxonomy.json")
        val t = Taxonomy(file).load()
        val a = t.addRole("同名", null)
        val b = t.addRole("同名", null)
        val original = t.addRelation(a.id, b.id, "旧词", true, "保留的备注", "dashed")!!
        val other = t.addRelation(b.id, a.id, "徒弟", true)!!
        val move = original.copy(kind = RelationKind.Thought)
        assertTrue(t.saveStatement(original, move))
        assertFalse(t.saveStatement(original, null))
        assertEquals(listOf(move, other), Taxonomy(file).load().relations)
        val blank = blankStatement(a, b, RelationKind.Thought)
        assertFalse(t.saveStatement(blank, blank.copy(label = "旧词", note = "不覆盖")))
        assertFalse(t.saveStatement(move, move.copy(fromId = b.id, toId = a.id)))
        assertTrue(t.saveStatement(move, null))
        assertEquals(listOf(other), Taxonomy(file).load().relations)
        val new = blankStatement(a, b, RelationKind.Identity, shared = true)
        assertTrue(t.saveStatement(new, new.copy(label = "搭档")))
        assertFalse(t.relations.last().directed)
    }

    @Test fun onlySavedTitlesForTheSameDirectionModeAreOffered() {
        val shared = blankStatement(left, right, RelationKind.Identity, shared = true)
        assertTrue(commonRelationWords(emptyList(), mentor).isEmpty())
        assertTrue(commonRelationWords(listOf(mentor, student), shared).isEmpty())
        val pair = RoleRelation("pair", "a", "b", "搭档")
        val saved = listOf(mentor, student, thought, pair, student.copy(id = "other", label = " 徒弟 "),
            mentor.copy(label = "  "), mentor.copy(label = "长\n句"),
            mentor.copy(id = "custom", label = "旅伴", kind = RelationKind.Identity))
        assertEquals(listOf("徒弟", "师父", "旅伴"), commonRelationWords(saved, mentor))
        assertEquals(listOf("搭档"), commonRelationWords(saved, shared))
    }

    @Test fun thoughtsAreNeverSuggestedEvenWhenShortOrAlsoUsedAsTitles() {
        val records = listOf(mentor, thought, thought.copy(label = "暗恋"), thought.copy(label = "师父"))
        assertTrue(commonRelationWords(records, thought).isEmpty())
        assertEquals(listOf("师父"), commonRelationWords(records, mentor))
        assertTrue(commonRelationWords(records.drop(1), mentor).isEmpty())
    }

    @Test fun lineEndpointsAvoidAvatarAndNameAndSupportTapInBothDirections() {
        val a = Offset.Zero
        val b = Offset(0f, 156f)
        val name = IntSize(32, 20)
        val line = graphSegment(a, b, 30f, name, name, 4f)!!
        assertEquals(Offset(0f, 58f), line.start)
        assertEquals(Offset(0f, 122f), line.end)
        assertEquals(7f, line.distance(Offset(7f, 100f)), 0.01f)
        assertEquals(58f, line.distance(a), 0.01f)
        val reverse = graphSegment(b, a, 30f, name, name, 4f)!!
        assertEquals(line.start, reverse.end)
        assertEquals(line.end, reverse.start)
        assertEquals(line.middle, reverse.middle)
        val badge = line.badge(IntSize(62, 16), true, 1f)!!
        val edgeOfLabel = badge.center + Offset(34f, 0f)
        assertTrue(line.distance(edgeOfLabel) > 19f)
        assertTrue(badge.contains(edgeOfLabel))
        assertNull(GraphSegment(a, Offset(28f, 0f)).badge(IntSize(62, 16), true, 1f))
        assertNull(graphSegment(a, a, 30f, name, name, 4f))
    }

    @Test fun focusCentersRequestedIdAndZoomStaysAnchored() {
        val layout = RoleGraphLayout(listOf("a", "b", "c"), setOf("a" to "b", "a" to "c"), "a",
            IntSize(362, 512), 1f)
        val positions = layout.positions()
        assertEquals(Offset.Zero, positions.getValue("a"))
        assertEquals(138f, positions.getValue("b").getDistance(), 0.01f)
        assertEquals(3, layout.copy(focus = null).positions().values.distinct().size)
        val viewport = RoleGraphViewport()
        val point = Offset(35f, 51f)
        viewport.transform(point, Offset.Zero, 1.25f)
        assertEquals(point, viewport.pan + point * viewport.scale)
        viewport.transform(point, Offset(2f, 2f), 50f)
        assertEquals(2.5f, viewport.scale, 0.01f)
        assertEquals(point + Offset(2f, 2f), viewport.pan + point * viewport.scale)
    }

    @Test fun fiveDisconnectedPairsFitPhoneWithFourLineNamesAndTappableLabels() {
        val ids = (0..9).map(Int::toString)
        val links = ids.chunked(2).map { it.first() to it.last() }.toSet()
        val sizes = ids.associateWith { if (it in listOf("2","3")) IntSize(88, 76) else IntSize(26, 19) }
        val layout = RoleGraphLayout(ids, links, null, IntSize(362, 610), 1f, sizes)
        val frame = layout.frame()
        fun screen(id: String) = Offset(181f, 305f) + frame.pan + frame.nodes.getValue(id) * frame.scale
        val radius = 30f * frame.scale.coerceAtLeast(.75f)
        var previous = 0f
        links.forEach { (a, b) ->
            val start = screen(a)
            val end = screen(b)
            assertEquals(start.y, end.y, .01f)
            assertTrue(start.x >= sizes.getValue(a).width / 2f)
            assertTrue(end.x + sizes.getValue(b).width / 2f <= 362)
            assertTrue(start.y - radius > previous)
            previous = end.y + radius + 4f + sizes.getValue(b).height
            val line = graphSegment(start, end, radius, sizes.getValue(a), sizes.getValue(b), 4f)!!
            assertNotNull(line.badge(IntSize(26, 19), true, 1f))
        }
        assertTrue(previous <= 610)
    }

    @Test fun oldCardPreferencePreservesTheRowHeight() {
        assertEquals(58, RoleCardRows.defaultDp)
        assertEquals(63, RoleCardRows.fromOffset(15))
        for (height in 48..64) assertEquals(height, RoleCardRows.fromOffset(RoleCardRows.toOffset(height)))
        assertEquals(48, RoleCardRows.fromOffset(-1))
        assertEquals(64, RoleCardRows.fromOffset(Int.MAX_VALUE))
    }

    @Test fun focusedNamesClearTheThreeRowCardWhileAdjustingTheMinimumHeight() {
        val ids = listOf("a", "b", "c", "d")
        val density = 3.375f
        val viewport = IntSize(1224, 2140)
        val frame = RoleGraphLayout(ids, setOf("a" to "b", "a" to "c", "a" to "d"), "a",
            viewport, density, ids.associateWith { IntSize(88, 64) }).frame()
        val bottom = viewport.height - (20 + 69 + 3 * 64 + 49) * density
        val radius = 30f * density * frame.scale.coerceAtLeast(.75f)
        for (p in frame.nodes.values) {
            val y = viewport.height / 2f + frame.pan.y + p.y * frame.scale
            assertTrue(y - radius >= 0f)
            assertTrue(y + radius + 4 * density + 64 <= bottom)
        }
    }

    @Test fun mixedGroupsFitInPortraitAndRemainDeterministic() {
        val ids = (0..12).map(Int::toString)
        val links = (1..9).map { "0" to it.toString() }.toSet() +
            setOf("1" to "2", "4" to "5", "5" to "6", "10" to "11", "10" to "12")
        val sizes = ids.associateWith { IntSize(124, 64) }
        val frame = RoleGraphLayout(ids, links, null, IntSize(1224, 2060), 3.375f, sizes).frame()
        assertEquals(frame, RoleGraphLayout(ids, links, null, IntSize(1224, 2060), 3.375f, sizes).frame())
        val radius = 30f * 3.375f * frame.scale.coerceAtLeast(.75f)
        val positions = frame.nodes.mapValues { (_, p) -> p * frame.scale + Offset(612f, 1030f) + frame.pan }
        assertEquals(ids.size, positions.size)
        positions.values.forEach { p ->
            assertTrue(p.x in radius..(1224f - radius))
            assertTrue(p.y in radius..(2060f - radius - 78f))
        }
        links.forEach { (a,b) ->
            assertNotNull(graphSegment(positions.getValue(a), positions.getValue(b), radius,
                sizes.getValue(a), sizes.getValue(b), 13.5f))
        }
    }
}
