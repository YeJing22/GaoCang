package com.yejing.artvault

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MaintenanceSafetyTest {
    @get:Rule val temp = TemporaryFolder()
    private val root by lazy { temp.newFolder().apply { File(this, "meta/artworks").mkdirs() } }
    private val tax by lazy { Taxonomy(File(root, "meta/taxonomy.json")).load() }
    private val lib get() = Library(ArtworkCommands.dir(root), File(root, "thumbs"), File(root, "blobs"), false)
    private fun seed(id: String, tag: String? = null, target: String? = null): File {
        val v = JSONObject().put("id", "v").put("blob", "pic$id").put("ext", "png").put("is_primary", true)
        val body = JSONObject().put("id", id).put("title", "稿件 $id").put("versions", JSONArray().put(v))
        if (tag != null) body.put("tag_ids", JSONArray().put(tag))
        if (target != null) body.put("links", JSONArray().put(JSONObject().put("target_id", target)))
        return File(lib.artworksDir, "$id.json").apply { writeText(body.toString()) }
    }
    private suspend fun scan() = inspectVaultCore(root, lib.load(), ArtistBook.load(root), TagBook.load(root),
        FolderBook.load(root), tax, { null })

    @Test fun catalogScanReportsAllConflictsAndKeepsBadTables() = runBlocking {
        val f = seed("a")
        val copy = File(lib.artworksDir, "a.sync-conflict-20261223-172045-XYZ.json").apply { writeText(f.readText()) }
        val other = File(root, "meta/tags.sync-conflict-20261223-172044-DEV.json").apply { writeText("{}") }
        val corrupt = File(root,"meta/tags.json").apply { writeText("{") }
        val report = scan()
        assertTrue(report.text().contains(copy.name))
        assertTrue(report.text().contains(other.name))
        assertTrue(report.text().contains(corrupt.name))
        assertFalse(report.safeToRepair)
        assertEquals("{", corrupt.readText())
    }

    @Test fun conflictReportExplainsDifferingFieldsWithoutCopyingPrivateValues() = runBlocking {
        val a = seed("a")
        val before = a.readText()
        val raw = JSONObject(before).put("price_total", 98523).put("note", "private words").toString()
        val copy = File(lib.artworksDir, "a.sync-conflict-20261223-172045-XYZ.json").apply { writeText(raw) }
        val detail = scan().issues.single { it.kind == "同步冲突" }.detail
        assertTrue(detail.contains(copy.name) && detail.contains("价格") && detail.contains("备注"))
        assertFalse(detail.contains("98523") || detail.contains("private words"))
        assertEquals(raw, copy.readText())
        assertEquals(before, a.readText())
    }

    @Test fun cleanupUsesFreshSourceAndRefusesChangedConfirmation() = runBlocking {
        val tags = TagBook.load(root)
        tags.ensure("kept")
        val f = seed("a", "dead", "b")
        val plan = checkNotNull(scan().repairPlan)
        assertTrue(plan.summary.contains("稿件 a"))
        val before = f.readText()
        seed("b")
        assertTrue(runCatching { applyReferenceRepair(root, plan) }.isFailure)
        assertEquals(before, f.readText())
        val fresh = checkNotNull(scan().repairPlan)
        assertEquals(1, applyReferenceRepair(root, fresh))
        val result = parseArt(f.readText())!!
        assertTrue(result.tagIds.isEmpty())
        assertEquals("b", result.links.single().targetId)
        assertNotNull(OperationJournal.undoLatest(root))
        assertEquals(listOf("dead"), parseArt(f.readText())!!.tagIds)
    }

    @Test fun staleUiCannotPurgeNewTargetsOrMissingTable() = runBlocking {
        val oldTags = TagBook.load(root)
        seed("a")
        val old = lib.load()
        val tag = TagBook.load(root).ensure("new")!!
        seed("b")
        val a = seed("a", tag, "b")
        val before = a.readText()
        runCatching { purgeDanglingRefs(root, old, ArtistBook.load(root), oldTags, FolderBook.load(root), tax) }
        assertEquals(before, a.readText())
        assertTrue(File(root, "meta/tags.json").delete())
        assertNull(scan().repairPlan)
        assertEquals(before, a.readText())
    }

    @Test fun restoreWithoutAnEntityRequiresExplicitResolutionAndPreservesTheSnapshot() = runBlocking {
        val tags = TagBook.load(root)
        val id = tags.ensure("gone")!!
        seed("a", id)
        ArtworkCommands.delete(root, listOf("a"))
        EntityCommands.deleteTag(root, tags, id)
        val trash = Trash(root)
        val t = (trash.deleted().single() as TrashEntry.Slot).t
        assertFalse(trash.restore(t))
        assertTrue(t.file.exists())
        val plan = trash.previewRestore(t)
        assertTrue(plan.missing.single().contains("标签"))
        assertEquals(RestoreResult.Restored, trash.restore(plan))
        assertTrue(lib.load().single().tagIds.isEmpty())
        assertFalse(t.file.exists())
    }
}
