package com.yejing.artvault

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class VaultBackupsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.newFolder("库 空格") }
    private val local by lazy { tmp.newFolder("private") }
    private val backups by lazy { VaultBackups(root, local) }
    private val art by lazy { File(root, "meta/artworks/a.json").apply { checkNotNull(parentFile).mkdirs() } }
    private fun write(title: String) {
        art.writeText("""{"id":"a","title":"$title","versions":[{"id":"v1","blob":"test","ext":"png","is_primary":true}],"future":{"preserve":1}}""")
    }

    @Test fun manualSnapshotIsExactEvenWhenDataIsUnreadableAndNeverIncludesImagesOrLogs() = runBlocking {
        art.writeBytes(byteArrayOf(0, -1, -2, 0))
        for (file in listOf("meta/avatars/a.webp", "meta/artworks/.trash/versions/test.json",
            "meta/future/x.bin", "blobs/ab/abc.png", ".artvault/undo/file.json", "thumbs/abc.webp")) {
            File(root, file).apply { checkNotNull(parentFile).mkdirs(); writeBytes(byteArrayOf(4, 5)) }
        }
        val result = backups.manual()
        assertEquals(4, result.fileCount)
        assertEquals(BackupKind.MANUAL, result.kind)
        backups.verify(result)
        val raw = art.readBytes()
        assertArrayEquals(raw, backups.artwork(result, "a"))
        ZipFile(result.file).use { zip ->
            val paths = zip.entries().asSequence().map { it.name }.toSet()
            assertEquals(setOf("meta/artworks/a.json", "meta/artworks/.trash/versions/test.json",
                "meta/avatars/a.webp", "meta/future/x.bin", "gaocang-backup.json"), paths)
        }
        assertTrue(runCatching { backups.artwork(result, "../../a") }.isFailure)
        assertTrue(runCatching { backups.automatic() }.isFailure)
        assertEquals(1, backups.list().copies.size)
        assertArrayEquals(raw, art.readBytes())
        assertFalse(backups.manualDirectory.listFiles().orEmpty().any { it.extension == "tmp" })
    }

    @Test fun automaticIsOncePerDayOnlyOnChangeAndKeepsLastSevenGoodCopies() = runBlocking {
        val day = 86_400_000L
        write("first")
        val manual = backups.manual()
        val once = (1..3).map { async { backups.automatic(day) } }.awaitAll()
        assertEquals(1, once.count { it != null })
        assertNull(backups.automatic(2 * day))
        for (i in 2..10) {
            write("version$i")
            assertNotNull(backups.automatic(i * day))
            assertNull(backups.automatic(i * day + 1))
        }
        val saved = backups.list().copies.filter { it.kind == BackupKind.AUTO }
        assertEquals((10L downTo 4L).map { it * day }, saved.map { it.at })
        assertTrue(manual.file.isFile)
        assertArrayEquals(art.readBytes(), backups.artwork(saved.first(), "a"))
        art.writeText("\"\"")
        assertTrue(runCatching { backups.automatic(11 * day) }.isFailure)
        assertEquals(8, backups.list().copies.size)
        assertTrue(saved.all { it.file.isFile })
    }

    @Test fun corruptOrForeignBackupIsNeverUsedOrDeleted() = runBlocking {
        write("one")
        val manual = backups.manual()
        val other = tmp.newFolder("another")
        val foreign = VaultBackups(other, local)
        val copied = File(foreign.manualDirectory.apply { mkdirs() }, manual.file.name)
        manual.file.copyTo(copied)
        assertEquals(1, foreign.list().unreadable)
        assertTrue(foreign.list().copies.isEmpty())
        assertTrue(runCatching { foreign.artwork(manual, "a") }.isFailure)
        manual.file.writeText("broken")
        assertTrue(runCatching { backups.verify(manual) }.isFailure)
        assertEquals(1, backups.list().unreadable)
        assertEquals("broken", manual.file.readText())
        assertTrue(copied.isFile)
    }

    @Test fun missingVersionIdentityAndMalformedEncodingDoNotRotateKnownGoodBackup() = runBlocking {
        write("first")
        val original = art.readBytes()
        val good = checkNotNull(backups.automatic(1_000L))
        for (i in 1..9) {
            write("title$i")
            art.writeText(art.readText().replace("\"is_primary\":true", "\"is_primary\":false"))
            assertTrue(runCatching { backups.automatic((i + 1) * 86_400_000L) }.isFailure)
        }
        val malformed = original.copyOf()
        malformed[malformed.indexOf('f'.code.toByte())] = -1
        art.writeBytes(malformed)
        assertTrue(runCatching { backups.automatic(20 * 86_400_000L) }.isFailure)
        assertEquals(1, backups.list().copies.size)
        assertArrayEquals(original, backups.artwork(good, "a"))
    }

    @Test fun exportPreservesExactSnapshotAndCannotBeUsedAsUndoAuthority() = runBlocking {
        write("original")
        val data = art.readBytes()
        val guard = RepairGuard("a", data.recordDigest(), "updated".toByteArray().recordDigest())
        val before = backups.protect(guard, false)
        write("newer")
        val saved = backups.export(before)
        assertEquals(BackupKind.EXPORT, saved.kind)
        assertEquals(backups.manualDirectory, saved.file.parentFile)
        assertArrayEquals(before.file.readBytes(), saved.file.readBytes())
        assertArrayEquals(data, backups.artwork(saved, "a"))
        assertTrue(art.readText().contains("newer"))
        val listed = backups.list().copies.single { it.file == saved.file }
        assertNull(listed.guard)
        assertFalse(ArtworkRescue(backups, local).canUndo(listed))
    }
}
