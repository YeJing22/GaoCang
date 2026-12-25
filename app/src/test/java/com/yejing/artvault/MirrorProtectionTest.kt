package com.yejing.artvault

import android.content.ContextWrapper
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class MirrorProtectionTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.newFolder().apply { File(this, "meta/artworks").mkdirs() } }
    private val lib get() = Library(File(root, "meta/artworks"), File(root, "thumbs"), File(root, "blobs"), false)
    private val ctx = ContextWrapper(null)
    private val manifest get() = File(root, "meta/mirror.json")
    private val rel = "相册/未分类/old.png"
    private fun oldFile() = File(root, rel).apply {
        parentFile!!.mkdirs()
        writeText("original")
        manifest.writeText(JSONObject().put("a:v", rel).toString())
    }
    private fun seed(id: String, value: String) {
        val hash = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
        File(root, "blobs/${hash.take(2)}/$hash.png").apply { parentFile!!.mkdirs(); writeText(value) }
        File(lib.artworksDir, "$id.json").writeText("""{"id":"$id","title":"$id","versions":[{"id":"v","blob":"$hash","ext":"png","is_primary":true}]}""")
    }
    private suspend fun preview(clean: Boolean = false, deep: Boolean = false) =
        Mirror.dryRun(root, lib, lib.load(), Taxonomy(null), FolderBook.load(root), autoCleanExtra = clean, deepHash = deep)
    private suspend fun sync(approved: Mirror.DryRunReport, stop: () -> Boolean = { false }, progress: (Int, Int) -> Unit = {_,_->}) =
        Mirror.syncWithPolicies(ctx, root, lib, approved, onProgress = progress, shouldStop = stop)

    @Test fun previewNeverRewritesManifestAndInvalidRecordsStopDeletion() = runBlocking {
        val old = oldFile()
        val text = manifest.readText()
        assertTrue(old.delete())
        preview()
        assertEquals(text, manifest.readText())
        old.writeText("original")
        File(lib.artworksDir,"a.json").writeText("{damaged")
        assertTrue(runCatching { preview() }.isFailure)
        assertEquals("original", old.readText())
        assertEquals(text, manifest.readText())
    }

    @Test fun changesAfterConfirmationAreNeverDeletedOrOverwritten() = runBlocking {
        val old = oldFile()
        val first = preview(true)
        assertEquals(1, first.totalRemove)
        val stamp = old.lastModified()
        old.writeText("modified")
        old.setLastModified(stamp)
        assertFalse(sync(first).ok)
        assertEquals("modified",old.readText())
        val second = preview(true)
        val late = File(old.parentFile, "late.jpg").apply { writeText("later") }
        assertFalse(sync(second).ok)
        assertTrue(late.exists() && old.exists())
        val fresh = preview(true)
        assertEquals(2, sync(fresh).removed)
        assertFalse(late.exists() || old.exists())
    }

    @Test fun badManifestAndUnexpectedPathsAreRejected() = runBlocking {
        val file = File(root, "meta/safe.json").apply { writeText("keep") }
        for (bad in listOf("{bad", """{"a:v":"meta/safe.json"}""", """{"a:v":"相册/../meta/safe.json"}""")) {
            manifest.writeText(bad)
            assertTrue(runCatching { preview() }.isFailure)
            assertEquals("keep",file.readText())
        }
    }

    @Test fun partialCopyOrCancellationNeverStartsCleanup() = runBlocking {
        val old = oldFile()
        seed("x","a")
        seed("y","b")
        var cancel = false
        val stopped = sync(preview(), { cancel }) {_,_->cancel = true}
        assertTrue(stopped.cancelled)
        assertTrue(old.exists())
        assertEquals(1,stopped.written)
        val plan = preview()
        val block = File(root, plan.toAdd.single())
        block.mkdirs()
        assertFalse(sync(plan).ok)
        assertTrue(old.exists())
    }

    @Test fun folderCleanupSeparatesTwoFoldersSharingOneSanitizedPath() = runBlocking {
        seed("a", "art")
        seed("b", "art2")
        File(root, "meta/folders.json").writeText("""{"folders":[{"id":"f","name":"未:分类"}]}""")
        val source = File(lib.artworksDir, "b.json")
        source.writeText(JSONObject(source.readText()).put("folder_id", "f").toString())
        val initial = preview()
        assertTrue(sync(initial).ok)
        val targets = AlbumManifest.load(root).entries
        val a = File(root, targets.getValue("a:v"))
        val b = File(root, targets.getValue("b:v"))
        assertEquals(a.parent, b.parent)
        assertEquals(mapOf(Mirror.KEY_UNSORTED_ART to 1, "f" to 1),
            Mirror.folderDiskCounts(root, lib.load(), FolderBook.load(root)))
        val plan = Mirror.previewFolderRemoval(root, "f", "未:分类")
        assertEquals(1, plan.size)
        assertEquals(1, Mirror.deleteExtraFiles(ctx, root, plan))
        assertTrue(a.isFile)
        assertFalse(b.exists())
        assertEquals(mapOf("a:v" to targets.getValue("a:v")), AlbumManifest.load(root).entries)
    }

    @Test fun sourceTableChangeDuringCopyOrAfterPreviewStopsRemoval() = runBlocking {
        val old = oldFile()
        seed("x","data")
        val before = manifest.readText()
        val folders = File(root, "meta/folders.json")
        val result = sync(preview()) { _, _ ->
            folders.writeText("""{"folders":[{"id":"f","name":"新目录"}]}""")
        }
        assertFalse(result.ok)
        assertTrue(old.isFile)
        assertEquals(before, manifest.readText())
        val next = preview(true)
        folders.writeText("""{"folders":[{"id":"f","name":"改名"}]}""")
        assertTrue(runCatching { Mirror.deleteExtraFiles(ctx, root, next.removals) }.isFailure)
        assertTrue(old.isFile)
        assertEquals(before, manifest.readText())
    }

    @Test fun quickAndDeepPreviewUseExactlyTheDisplayedOperations() = runBlocking {
        seed("a","ok")
        val initial = preview()
        val target = File(root, initial.toAdd.single())
        assertEquals(1, sync(initial).written)
        target.writeText("NO")
        val quick = preview()
        assertEquals(0,quick.toOverwrite.size)
        assertEquals(0,sync(quick).written)
        assertEquals("NO",target.readText())
        val deep = preview(deep = true)
        assertEquals(1,deep.toOverwrite.size)
        assertEquals(1,sync(deep).written)
        assertEquals("ok",target.readText())
        val singlePass = Mirror.dryRun(root, lib, deepHash = true)
        assertFalse(singlePass.hasChanges)
        assertEquals(1, singlePass.skippedCount)
    }
}
