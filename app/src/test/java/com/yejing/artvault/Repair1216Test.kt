package com.yejing.artvault

import com.yejing.artvault.browse.preview
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Repair1216Test {
    @get:Rule val tmp = TemporaryFolder()
    private val root get() = tmp.root
    private val lib get() = Library(File(root, "meta/artworks"), File(root, "thumbs"), File(root, "blobs"), false)
    private fun file(id: String) = File(lib.artworksDir, "$id.json")
    private fun seed(id: String, vararg hashes: String, edit: (JSONObject) -> Unit = {}): Art {
        val versions = JSONArray()
        hashes.forEachIndexed { i, sha ->
            versions.put(JSONObject().put("id", "v$i").put("label", "L$i").put("blob", sha)
                .put("ext", "png").put("is_primary", i == 0).put("unknown", i))
        }
        val o = JSONObject().put("id", id).put("rev", 5).put("versions", versions)
        edit(o)
        assertTrue(ArtworkCommands.commit(root, id, o, bumpRev = false))
        return readSavedArt(root, id)!!
    }
    private fun edit(v: Ver) = VerEdit(v.blob, v.label, v.id, v.id)
    private fun blob(sha: String, contents: String) = File(root, "blobs/${sha.take(2)}/$sha.png").apply {
        parentFile!!.mkdirs()
        writeText(contents)
    }

    @Test fun staleRenameCannotRemoveNewVersionEvenWhenRevisionWasReused() = runBlocking {
        val old = seed("a", "aa")
        val current = seed("a", "aa", "bb")
        assertFalse(applyVersionEdits(root, "a", listOf(edit(old.versions.first()).copy(label = "new")), 0, expected = old))
        assertFalse(applyVersionEdits(root, "a", listOf(edit(old.versions.first())), 0, expected = current))
        assertFalse(applyVersionEdits(root, "a", current.versions.map(::edit), 0, expected = current.copy(revision = 4)))
        assertEquals(current, readSavedArt(root, "a"))
        assertTrue(Trash(root).list().isEmpty())
    }

    @Test fun sharedBlobKeepsVersionIdentityAndMetadataThroughDeleteAndRestore() = runBlocking {
        val a = seed("a", "aa", "aa")
        assertTrue(applyVersionEdits(root, "a", listOf(edit(a.versions.last())), 0, expected = a, allowDelete = true))
        val kept = JSONObject(file("a").readText()).getJSONArray("versions").getJSONObject(0)
        assertEquals("v1", kept.getString("id"))
        assertEquals(1, kept.getInt("unknown"))
        val trash = Trash(root)
        val entry = (trash.list().single() as TrashEntry.Version).v
        assertEquals("v0", entry.ver.id)
        assertTrue(trash.restore(entry))
        assertEquals(listOf("v1", "v0"), readSavedArt(root, "a")!!.versions.map { it.id })
    }

    @Test fun blockedTrashPreventsDeletion() = runBlocking {
        val a = seed("a", "aa", "bb")
        File(lib.artworksDir, ".trash").writeText("blocked")
        val original = file("a").readText()
        assertFalse(applyVersionEdits(root, "a", listOf(edit(a.versions.first())), 0, expected = a, allowDelete = true))
        assertEquals(original, file("a").readText())
    }

    @Test fun interruptedVersionDeletionReconcilesOnlyMissingVersions() {
        seed("a", "aa")
        val dir = File(lib.artworksDir, ".trash/versions").apply { mkdirs() }
        for (id in listOf("v0", "v1")) {
            val version = JSONObject().put("id", id).put("blob", "aa")
            File(dir, "a.$id.pending").writeText(JSONObject().put("type","version")
                .put("art_id", "a").put("version", version).toString())
        }
        val trash = Trash(root)
        assertEquals(0 to 1, trash.fastCounts())
        assertEquals("v1", (trash.list().single() as TrashEntry.Version).v.ver.id)
    }

    @Test fun unchangedArtistAndPriceRetainSharesAndDoNotBumpRevision() = runBlocking {
        val book = ArtistBook.load(root)
        val ids = listOf("A", "B").map { book.ensure(it)!! }
        val shares = mapOf(ids.first() to 200L, ids.last() to 101L)
        val a = seed("a", "aa") { putArtistsToJson(it, ids, shares); it.put("price_total", 301) }
        val b = seed("b", "bb")
        val tags = TagBook.load(root)
        val patch = AssignPatch(artists = listOf("A", "B"), priceTotal = 301)
        val preview = patch.preview(listOf(a, b), book, tags)
        assertEquals(1, preview.unchanged)
        assertEquals(0, preview.clearedShares)
        val original = file("a").readText()
        assertEquals(2, ArtworkCommands.assign(root, listOf("a", "b"), patch, book, tags))
        assertEquals(original, file("a").readText())
        assertEquals(ids, readSavedArt(root, "b")!!.allArtistIds)
        val reversed = patch.copy(artists = listOf("B", "A"))
        ArtworkCommands.assign(root, listOf("a"), reversed, book, tags)
        assertEquals(shares, readSavedArt(root, "a")!!.artistPrices)
        assertEquals(1, patch.copy(artists = listOf("A")).preview(listOf(a), book, tags).clearedShares)
        assertEquals(1, patch.copy(priceTotal = 0).preview(listOf(a), book, tags).clearedShares)
    }

    @Test fun failedEntityCreationLeavesWholeBatchUntouched() = runBlocking {
        val ids = (1..9).map { seed("a$it", "aa") { o -> o.put("tag_ids", JSONArray().put("prev")) }.id }
        val before = ids.map { file(it).readText() }
        val artists = ArtistBook.load(root, readOnly = true)
        val tags = TagBook.load(root, readOnly = true)
        for (patch in listOf(AssignPatch(artists = listOf("X")), AssignPatch(tagMode = FieldMode.Replace, tags = listOf("Y")))) {
            assertEquals(0, ArtworkCommands.assign(root, ids, patch, artists, tags))
            assertEquals(before, ids.map { file(it).readText() })
        }
        assertNull(artists.byName("X"))
        assertNull(tags.byName("Y"))
    }

    @Test fun cleanupUsesSuccessfulNewBlobsOnlyAndSkipsChangedSource() = runBlocking {
        val old = seed("old", "aa", "bb")
        val concurrent = seed("changed", "aa")
        seed("changed", "aa", "cc")
        seed("new", "aa")
        blob("aa", "ok")
        val matches = old.versions.mapIndexed { i, v -> DupMatch(old, v, i) } +
            DupMatch(concurrent, concurrent.versions.first(), 0)
        ImportResult(0, 2).cleanReplacedVersions(root, matches, null)
        assertEquals(old, readSavedArt(root, "old"))
        val result = ImportResult(1, 1, createdIds = listOf("new")).cleanReplacedVersions(root, matches, null)
        assertEquals(2, result.retainedDuplicates)
        assertEquals("bb", readSavedArt(root, "old")!!.versions.single().blob)
        assertEquals(2, readSavedArt(root, "changed")!!.versions.size)
    }

    @Test fun appendDoesNotTreatPreexistingTargetVersionsAsNew() = runBlocking {
        val a = seed("old", "aa")
        val b = seed("remove", "bb")
        val target = seed("target", "aa", "bb")
        listOf("aa","bb").forEach { blob(it, "ok") }
        val matches = listOf(a, b, target).map { DupMatch(it, it.versions.first(), 0) }
        val result = ImportResult(1, 0, appendedVersionIds = setOf("v1")).cleanReplacedVersions(root, matches, null, "target")
        assertEquals(1, result.retainedDuplicates)
        assertEquals(a, readSavedArt(root, "old"))
        assertEquals(target, readSavedArt(root, "target"))
        assertFalse(file("remove").exists())
    }

    @Test fun separateExportsReserveExistingNamesAndVerifyEqualLengthContent() {
        val sha = MessageDigest.getInstance("SHA-256").digest("good".toByteArray()).joinToString("") { "%02x".format(it) }
        blob(sha, "good")
        val a = seed("a", sha)
        val b = seed("b", sha)
        fun plan(art: Art) = Mirror.plan(root, lib, listOf(art), Taxonomy(null), FolderBook.load(root)).single()
        val first = plan(a)
        val dst = File(root, first.rel)
        dst.parentFile!!.mkdirs()
        dst.writeText("old!")
        assertNotEquals(first.rel, plan(b).rel)
        File(root, "meta/mirror.json").writeText(JSONObject().put(first.key, first.rel).toString())
        assertNotEquals(first.rel, plan(b).rel)
        assertEquals(first.rel, plan(a).rel)
        assertTrue(Mirror.place(root, plan(a), null))
        assertEquals("good", dst.readText())
        assertFalse(Mirror.place(root, plan(a), null))
    }

    @Test fun originalMissingNeverUsesThumbnail() {
        val a = seed("a", "aa")
        val thumb = lib.thumb(a.versions.single())
        thumb.parentFile!!.mkdirs()
        thumb.writeText("thumb")
        val item = Mirror.plan(root, lib, listOf(a), Taxonomy(null), FolderBook.load(root)).single()
        assertFalse(item.src.isFile)
        assertNotEquals(thumb, item.src)
    }

    @Test fun searchScopeChangesOnlyTheDraftUntilApplied() {
        val arts = listOf(seed("a", "aa"), seed("b", "bb"))
        val applied = QueryDraft(Filter(), null, batchOnly = true)
        val draft = applied.copy(batchOnly = false)
        assertEquals(arts, draft.scope(arts, setOf("a")))
        assertEquals(listOf(arts.first()), applied.scope(arts, setOf("a")))
    }

    @Test fun oldSnapshotAndUnverifiedPendingCannotBeClobberedByAnotherDelete() = runBlocking {
        val art = seed("a", "aa", "bb")
        val before = file("a").readText()
        val dir = File(lib.artworksDir, ".trash/versions").apply { mkdirs() }
        val target = File(dir, "a.v1.json").apply { writeText("previous") }
        assertFalse(applyVersionEdits(root, "a", listOf(edit(art.versions.first())), 0, expected = art, allowDelete = true))
        assertEquals("previous", target.readText())
        assertEquals(before, file("a").readText())
        val pending = File(dir, "a.v1.pending")
        pending.writeText("""{"type":"version","art_id":"a","version":{"id":"v1","blob":"other"}}""")
        Trash(root).fastCounts()
        assertTrue(pending.exists())
        assertEquals("previous", target.readText())
    }

    @Test fun failedSnapshotPublicationKeepsPendingUntilRetry() {
        seed("a", "aa")
        val dir = File(lib.artworksDir, ".trash/versions").apply { mkdirs() }
        val target = File(dir, "a.v1.json").apply { mkdir() }
        val pending = File(dir, "a.v1.pending")
        pending.writeText("""{"type":"version","art_id":"a","version":{"id":"v1","blob":"bb"}}""")
        val trash = Trash(root)
        assertTrue(trash.list().isEmpty())
        assertTrue(pending.isFile)
        assertTrue(target.delete())
        assertEquals("v1", (trash.list().single() as TrashEntry.Version).v.ver.id)
        assertFalse(pending.exists())
    }

    @Test fun temporaryCleanupAcceptsOnlyExactRegisteredRows() {
        val path = "Pictures/稿仓临时/"
        val token = "22:test.png"
        fun eligible(p: String = path, owner: String = "app", saved: String? = token) =
            TempExport.eligible(p, owner, "app", saved, token)
        assertTrue(eligible())
        assertFalse(eligible("DCIM/稿仓临时/"))
        assertFalse(eligible("Pictures/稿仓临时备份/"))
        assertFalse(eligible(path + "sub/"))
        assertFalse(eligible(owner = "other"))
        assertFalse(eligible(saved = null))
        assertFalse(eligible(saved = "21:test.png"))
    }
}
