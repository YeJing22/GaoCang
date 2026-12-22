package com.yejing.artvault

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RoleConnectionTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun fixture(vararg rows: JSONObject): File {
        val f = File(tmp.newFolder(), "taxonomy.json")
        val base = JSONObject().put("version", 1).put("extra", "unrelated")
            .put("characters", JSONArray().apply {
                listOf("a", "b", "c").forEach {
                    put(JSONObject().put("id", it).put("name", "同名").put("extra", 42))
                }
            })
            .put("relations", JSONArray().apply { rows.forEach { put(it) } })
        f.writeText(base.toString())
        return f
    }

    private fun legacy() = JSONObject()
        .put("from_id", "a").put("to_id", "b").put("label", "旧词")
        .put("directed", true).put("line_style", "double").put("note", "原备注")
        .put("extra", "keep").put("kind", JSONObject.NULL)

    @Test fun samePairCanHaveFourIndependentSentencesAndOneGraphEdge() {
        val file = fixture()
        val t = Taxonomy(file).load()
        val thought = t.addRelation("b", "a", "师父", true, kind = RelationKind.Thought)!!
        val identity = t.addRelation("a", "b", "师父", true, "春天", "dashed", RelationKind.Identity)!!
        t.addRelation("b", "a", "徒弟", true, kind = RelationKind.Identity)!!
        val long = "想说的话".repeat(100) + "\n次の行です。"
        val incoming = t.addRelation("a", "b", long, true, kind = RelationKind.Thought)!!
        val reloaded = Taxonomy(file).load()
        assertEquals(4, reloaded.relations.size)
        assertEquals(long, reloaded.relations.single { it.id == incoming.id }.label)
        val connection = reloaded.relations.connections().single()
        assertEquals(identity, connection.primary)
        assertEquals("dashed", connection.lineStyle)
        assertTrue(connection.directed)
        assertEquals("a", connection.fromId)
        assertEquals("b", connection.toId)
        assertEquals("b", connection.otherId("a"))
        assertEquals("a", connection.otherId("b"))
        val filters = reloaded.relations.relationFilters().toMap()
        assertEquals(3, filters.size)
        assertEquals(1, filters[thought.facet])
        assertNull(thought.facet.label)
        val onlyThoughts = reloaded.relations.connections(thought.facet).single()
        assertFalse(onlyThoughts.directed)
        assertEquals("想法", onlyThoughts.label)
        val student = reloaded.relations.connections(RelationFacet(RelationKind.Identity, "徒弟")).single()
        assertEquals("b", student.fromId)
        assertEquals("徒弟", student.label)
        assertTrue(reloaded.deleteRelation(identity.id))
        assertEquals(listOf(thought, incoming), reloaded.relations.filter { it.category == RelationKind.Thought })
        assertTrue(reloaded.deleteRoleEntity("a"))
        assertTrue(Taxonomy(file).load().relations.isEmpty())
    }

    @Test fun knownAndMissingIdsSurviveEditingOneLegacyRowWithoutRebuildingOtherData() {
        val other = legacy().put("id", "other").put("from_id", "c").put("note", JSONObject.NULL)
        val invalid = JSONObject().put("opaque", "untouched")
        val file = fixture(legacy(), invalid, other)
        val before = file.readText()
        val original = Taxonomy(file).load()
        val t = original.copyForRelationEdit()
        val old = t.relations.first()
        assertEquals(before, file.readText())
        assertNull(old.kind)
        assertEquals(RelationKind.Identity, old.category)
        assertEquals("", t.relations.last().note)
        assertTrue(t.updateRelation(old.id, old.label, true, old.note, old.lineStyle, kind = RelationKind.Thought))
        assertEquals(old, original.relations.first())
        val doc = JSONObject(file.readText())
        assertEquals("unrelated", doc.getString("extra"))
        assertEquals(42, doc.getJSONArray("characters").getJSONObject(0).getInt("extra"))
        val rows = doc.getJSONArray("relations")
        assertEquals(3, rows.length())
        assertEquals("keep", rows.getJSONObject(0).getString("extra"))
        assertEquals("thought", rows.getJSONObject(0).getString("kind"))
        assertEquals("untouched", rows.getJSONObject(1).getString("opaque"))
        assertTrue(rows.getJSONObject(2).isNull("kind"))
        assertEquals(old.copy(kind = RelationKind.Thought), Taxonomy(file).load().relations.first())
        assertTrue(t.updateRelation(old.id, "新内容", true, "", "solid"))
        assertTrue(t.deleteRelation("other"))
        assertEquals(listOf(old.copy(kind = RelationKind.Thought, label = "新内容", note = "", lineStyle = "solid")),
            Taxonomy(file).load().relations)
    }

    @Test fun missingFileInvalidTargetUnconfirmedChangesAndDuplicateEditsDoNotOverwriteAnything() {
        val file = fixture()
        val t = Taxonomy(file).load()
        val ab = t.addRelation("a", "b", "师父", true, kind = RelationKind.Identity)!!
        val alt = t.addRelation("a", "b", "前辈", true, kind = RelationKind.Identity)!!
        val snapshot = t.copyForRelationEdit()
        val before = file.readText()
        assertNull(t.addRelation("a", "a", "自环", true))
        assertNull(t.addRelation("a", "missing", "不存在"))
        assertNull(t.addRelation("a", "b", "不知是谁", false, kind = RelationKind.Thought))
        assertFalse(t.updateRelation(alt.id, ab.label, true, ""))
        assertFalse(t.updateRelation(alt.id, "  ", true, ""))
        assertFalse(t.updateRelation(alt.id, "前辈", false, "", kind = RelationKind.Thought))
        assertFalse(t.updateRelation(alt.id, "前辈", true, "", toId = "a"))
        assertEquals(before, file.readText())
        val new = t.addRelation("a", "c", "朋友")!!
        val actual = file.readText()
        assertFalse(snapshot.deleteRelation(ab.id))
        assertFalse(snapshot.updateRelation(ab.id, "修改", true, ""))
        assertNull(snapshot.addRelation("a", "c", "其他"))
        assertEquals(actual, file.readText())
        assertEquals(listOf(ab, alt), snapshot.relations)
        assertEquals(listOf(ab, alt, new), Taxonomy(file).load().relations)
        assertTrue(file.delete())
        assertFalse(t.deleteRelation(new.id))
        assertEquals(listOf(ab, alt, new), t.relations)
        assertFalse(file.exists())
    }

    @Test fun sharedAndDirectionalRecordsRemainDistinctAndThoughtsNeverImplyReciprocity() {
        val file = fixture()
        val t = Taxonomy(file).load()
        val shared = t.addRelation("b", "a", "搭档")!!
        assertEquals(shared, t.addRelation("a", "b", " 搭档 ", kind = RelationKind.Identity))
        val a = t.addRelation("a", "b", "搭档", true, kind = RelationKind.Thought)!!
        assertEquals(a, t.addRelation("a", "b", "搭档", true, kind = RelationKind.Thought))
        val same = t.addRelation("a", "b", "搭档", true, kind = RelationKind.Identity)!!
        assertEquals(3, t.relations.size)
        assertEquals(1, t.relations.relationFilters().toMap()[same.facet])
        assertFalse(t.relations.connections().single().directed)
        assertFalse(t.updateRelation(same.id, "搭档", true, "", kind = RelationKind.Thought))
        assertTrue(t.deleteRelation(shared.id))
        assertTrue(t.deleteRelation(same.id))
        val extra = t.addRelation("a", "b", "信赖", true, kind = RelationKind.Thought)!!
        val connection = t.relations.connections().single()
        assertTrue(connection.directed)
        assertEquals("想法", connection.label)
        assertEquals("b", connection.otherId("a"))
        t.renameRole("b", "改名")
        assertEquals(listOf(a, extra), Taxonomy(file).load().relations)
    }

    @Test fun newTaxonomySupportsAddingRolesAndRepeatedWritesIncludingLastDeletion() {
        val file = File(tmp.newFolder(), "taxonomy.json")
        val t = Taxonomy(file).load()
        val a = t.addRole("同名", null)
        val b = t.addRole("同名", null)
        val rel = t.addRelation(a.id, b.id, "很长很长很长很长的标签", true)!!
        assertEquals("身份", t.relations.connections().single().label)
        assertTrue(t.deleteRelation(rel.id))
        assertFalse(JSONObject(file.readText()).has("relations"))
        assertNotNull(t.addRelation(a.id, b.id, "同学"))
        assertEquals("同学", Taxonomy(file).load().relations.single().label)
    }
}
