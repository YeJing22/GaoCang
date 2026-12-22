package com.yejing.artvault

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TrashReclaimTest {

    private fun makeVault(): Pair<File, Library> {
        val root = Files.createTempDirectory("gaocang_trash_reclaim_").toFile()
        val artworks = File(root, "meta/artworks").apply { mkdirs() }
        val thumbs = File(root, "thumbs").apply { mkdirs() }
        val blobs = File(root, "blobs").apply { mkdirs() }
        File(artworks, ".trash/versions").mkdirs()
        return root to Library(artworksDir = artworks, thumbsDir = thumbs, blobsDir = blobs, demo = false)
    }

    private fun writeBlobAndThumb(lib: Library, sha: String, ext: String = "png", size: Int = 1024): Pair<File, File> {
        val sub = File(lib.blobsDir, sha.take(2)).apply { mkdirs() }
        val blob = File(sub, "$sha.$ext").apply { writeBytes(ByteArray(size) { 1 }) }
        val thumb = File(lib.thumbsDir, "$sha.w640.webp").apply { writeBytes(ByteArray(128) { 2 }) }
        return blob to thumb
    }

    private fun writeArtJson(dir: File, id: String, title: String, sha: String, ext: String = "png"): File {
        val ver = JSONObject()
            .put("id", "v_$id")
            .put("blob", sha)
            .put("label", "原图")
            .put("ext", ext)
            .put("w", 100)
            .put("h", 100)
            .put("is_primary", true)
        val obj = JSONObject()
            .put("id", id)
            .put("title", title)
            .put("kind", "artwork")
            .put("versions", JSONArray().put(ver))
        return File(dir, "$id.json").apply { writeText(obj.toString()) }
    }

    @Test
    fun purgeAndReclaim_deletesUnreferencedBlobAndThumb() {
        val (root, lib) = makeVault()
        val sha = "aa11223344556677889900"
        val (blob, thumb) = writeBlobAndThumb(lib, sha, size = 2048)
        writeArtJson(File(root, "meta/artworks/.trash"), "ART1", "已删草稿", sha)

        val trash = Trash(root)
        val entry = trash.list().single()
        val preview = trash.reclaimPreview(listOf(entry), lib)
        assertEquals(1, preview.freedBlobs)
        assertEquals(2048L + 128L, preview.freedBytes)
        assertTrue(preview.sharedLiveArts.isEmpty())

        val res = trash.purgeAndReclaim(entry, lib)
        assertEquals(1, res.removedRecords)
        assertEquals(1, res.freedBlobs)
        assertEquals(2048L + 128L, res.freedBytes)
        assertEquals(0, res.keptSharedBlobs)
        assertFalse(blob.exists())
        assertFalse(thumb.exists())
    }

    @Test
    fun purgeAndReclaim_keepsBlobSharedByLiveArtworkAndReportsOwner() {
        val (root, lib) = makeVault()
        val sha = "bb11223344556677889900"
        val (blob, thumb) = writeBlobAndThumb(lib, sha, size = 4096)
        writeArtJson(File(root, "meta/artworks"), "LIVE1", "正式稿件", sha)
        writeArtJson(File(root, "meta/artworks/.trash"), "OLD1", "合并旧槽", sha)

        val trash = Trash(root)
        val entry = trash.list().single()
        val preview = trash.reclaimPreview(listOf(entry), lib)
        assertEquals(0, preview.freedBlobs)
        assertEquals(0L, preview.freedBytes)
        assertEquals(listOf("LIVE1" to "正式稿件"), preview.sharedLiveArts)

        val res = trash.purgeAndReclaim(entry, lib)
        assertEquals(1, res.removedRecords)
        assertEquals(0, res.freedBlobs)
        assertEquals(1, res.keptSharedBlobs)
        assertTrue(blob.exists())
        assertTrue(thumb.exists())
    }

    @Test
    fun purgeAndReclaim_abortsBlobDeletionIfAnyLiveJsonIsCorrupted() {
        val (root, lib) = makeVault()
        val sha = "cc11223344556677889900"
        val (blob, _) = writeBlobAndThumb(lib, sha)
        File(root, "meta/artworks/BROKEN.json").writeText("{not valid json")
        writeArtJson(File(root, "meta/artworks/.trash"), "TRASH1", "旧稿", sha)

        val trash = Trash(root)
        val entry = trash.list().single()
        val res = trash.purgeAndReclaim(entry, lib)
        assertEquals(1, res.removedRecords)
        assertEquals(0, res.freedBlobs)
        assertTrue(blob.exists())
    }
}
