package com.yejing.artvault

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VaultIntegrityTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.newFolder().also { File(it, "meta/artworks").mkdirs() } }
    private val live get() = ArtworkCommands.dir(root)
    private val library get() = Library(live, File(root, "thumbs"), File(root, "blobs"), false)
    private fun seed(id: String, title: String = id, build: JSONObject.() -> Unit = {}): File {
        val v = JSONObject().put("id", "v$id").put("blob", "pic$id").put("ext", "png").put("is_primary", true).put("sort", 0)
        val o = JSONObject().put("id", id).put("title", title).put("rev", 1).put("versions", JSONArray().put(v)).apply(build)
        return File(live, "$id.json").apply { writeText(o.toString(2)) }
    }

    @Test fun conflictCopyCannotReplaceCanonicalOrReleaseItsOriginal() = runBlocking {
        val canonical = seed("a")
        val before = canonical.readText()
        val copy = File(live, "a.sync-conflict-20261223-101010-DEV1234.json")
        val other = JSONObject(before).put("title", "second").put("tag_ids", JSONArray().put("tag"))
        other.getJSONArray("versions").getJSONObject(0).put("blob", "unique")
        copy.writeText(other.toString())
        val result = runCatching { ArtworkCommands.stripRef(root, "tag_ids", "tag") }
        assertEquals(0, result.getOrDefault(0))
        assertEquals(before, canonical.readText())
        assertEquals(other.toString(), copy.readText())
        assertEquals(listOf("a"), library.load().map { it.title })
        assertNull(protectedBlobs(root))
    }

    @Test fun conflictsBlockWritesAndUndoForThatTargetWhileOtherFlagsRemainUsable() = runBlocking {
        val a = seed("a")
        seed("b")
        OperationJournal.run(root,"art","改标题") {
            assertTrue(ArtworkCommands.commit(root, "a", JSONObject(a.readText()).put("title", "edited")))
        }
        val before = a.readText()
        File(live, "a.sync-conflict-one.json").writeText(before)
        assertFalse(ArtworkCommands.setStarred(root, "a", true))
        assertTrue(ArtworkCommands.setStarred(root, "b", true))
        assertFalse(ArtworkCommands.delete(root, listOf("a")).ok)
        assertNull(OperationJournal.undoLatest(root))
        assertEquals(before, a.readText())
        assertTrue(OperationJournal.history(root).single().done)
    }

    @Test fun unresolvedJournalBlocksDirectUpdatesEvenBeforeStartupRecovery() = runBlocking {
        val a = seed("a")
        val original = a.readText()
        val pending = File(root, ".artvault/journal/interrupted.json").apply { parentFile.mkdirs(); writeText("{") }
        assertFalse(ArtworkCommands.setReference(root, "a", true))
        FolderBook.load(root).ensureSystem()
        assertFalse(File(root, "meta/folders.json").exists())
        assertEquals(original, a.readText())
        assertEquals("{", pending.readText())
    }

    @Test fun malformedArrayOrVersionCanBeViewedButCannotBeNormalizedAway() = runBlocking {
        val a = seed("a")
        val original = a.readText()
        val samples = listOf(
            JSONObject(original).put("tag_ids", "tag"),
            JSONObject(original).put("artist_ids", JSONArray().put(3)),
            JSONObject(original).put("links", JSONArray().put(JSONObject().put("label","unknown"))),
            JSONObject(original).apply { getJSONArray("versions").put("bad row") },
            JSONObject(original).apply { getJSONArray("versions").getJSONObject(0).put("ext", "../bad") },
        )
        for (o in samples) {
            a.writeText(o.toString())
            assertTrue(runCatching { verifiedArtworks(root) }.isFailure)
            assertFalse(ArtworkCommands.setStarred(root, "a", true))
            assertEquals(o.toString(), a.readText())
        }
    }

    @Test fun invalidIdentityCannotBeWrittenAndStaleWriteCannotLoseFlags() = runBlocking {
        val f = seed("a")
        val old = f.readText()
        assertFalse(ArtworkCommands.commit(root, "b", JSONObject(old)))
        assertTrue(ArtworkCommands.setStarred(root, "a", true))
        assertFalse(ArtworkCommands.commit(root, "a", JSONObject(old).put("reference", true)))
        assertFalse(ArtworkCommands.commit(root, "a", JSONObject(old).put("reference", true), origText = old))
        assertTrue(ArtworkCommands.setReference(root, "a", true))
        val result = parseArt(f.readText())!!
        assertTrue(result.starred && result.reference)
        assertEquals(3L, result.revision)
    }

    @Test fun concurrentUnrelatedFlagStaysOutOfUndo() = runBlocking {
        val a = seed("a")
        val b = seed("b")
        val start = CompletableDeferred<Unit>()
        val other = launch(Dispatchers.Default) {
            start.await()
            check(ArtworkCommands.setStarred(root, "b", true))
        }
        OperationJournal.run(root, "edit", "rename") {
            withContextIO { check(ArtworkCommands.commit(root, "a", JSONObject(a.readText()).put("title", "edited"))) }
            start.complete(Unit)
            other.join()
        }
        assertEquals(listOf("meta/artworks/a.json"), OperationJournal.history(root).single().changes.map { it.path })
        assertNotNull(OperationJournal.undoLatest(root))
        assertTrue(parseArt(b.readText())!!.starred)
        assertEquals("a", parseArt(a.readText())!!.title)
    }

    private suspend fun withContextIO(block: () -> Unit) = kotlinx.coroutines.withContext(Dispatchers.IO) { block() }

    @Test fun unavailableJournalStopsTheBusinessWrite() = runBlocking {
        val a = seed("a")
        val before = a.readText()
        runCatching {
            OperationJournal.run(root, "edit", "rename") {
                File(root, ".artvault").mkdirs()
                File(root, ".artvault/journal").writeText("not a directory")
                ArtworkCommands.commit(root, "a", JSONObject(before).put("title", "edited"))
            }
        }
        assertEquals(before, a.readText())
        assertTrue(OperationJournal.history(root).isEmpty())
    }

    @Test fun interruptedMultiWriteCanRecoverTheFirstValue() = runBlocking {
        val a = seed("a")
        val b = seed("b")
        val initial = listOf(a, b).map { it.readText() }
        val protected = linkedMapOf<File, String>()
        val interrupted = linkedMapOf<File, String>()
        val failure = runCatching {
            OperationJournal.run(root, "edit", "several") {
                listOf(a,b,a).forEachIndexed { i, f ->
                    assertTrue(ArtworkCommands.commit(root, f.nameWithoutExtension, JSONObject(f.readText()).put("title", "edit$i")))
                }
                File(root, ".artvault/journal").jsonRecords().forEach { protected[it] = it.readText() }
                listOf(a,b).forEach { interrupted[it] = it.readText() }
                error("simulated crash")
            }
        }
        assertTrue(failure.isFailure)
        assertEquals(initial, listOf(a,b).map { it.readText() })
        assertTrue(protected.isNotEmpty())
        (protected + interrupted).forEach { (f,s) -> f.writeText(s) }
        assertEquals(1, OperationJournal.recover(root))
        assertEquals(initial, listOf(a,b).map { it.readText() })
        assertFalse(OperationJournal.isBlocked(root))
    }
}
