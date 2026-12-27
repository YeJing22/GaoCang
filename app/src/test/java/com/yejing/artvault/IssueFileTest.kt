package com.yejing.artvault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class IssueFileTest {
    @get:Rule val temp = TemporaryFolder()
    private val cache by lazy { temp.newFolder("cache") }
    private val root by lazy { temp.newFolder("我宝之画") }
    private val dir by lazy { ArtworkCommands.dir(root).apply { mkdirs() } }
    private val record by lazy { File(dir, "mxsyv6uh123.json") }

    private suspend fun scan(): HealthIssue {
        val report = inspectVaultCore(root, emptyList(), ArtistBook.load(root), TagBook.load(root),
            FolderBook.load(root), Taxonomy(null), readBlobSize = { null })
        return report.issues.single { it.artworkFileName == record.name }
    }

    @Test fun sharesOnlySelectedBytesEvenWhenJsonIsNotUtf8() = runBlocking {
        val original = byteArrayOf(0, -1, 0, 1, 3)
        record.writeBytes(original)
        File(dir, "another.json").writeText("private")
        val issue = scan()
        val copy = prepareIssueCopy(root, issue, cache)
        assertEquals(record.name, copy.name)
        assertArrayEquals(original, copy.readBytes())
        assertEquals(listOf(copy), cache.walk().filter { it.isFile }.toList())
        record.writeText("newer")
        assertArrayEquals(original, copy.readBytes())
        assertThrows(IllegalStateException::class.java) { prepareIssueCopy(root, issue, cache) }
        assertEquals("newer", record.readText())
        assertEquals(listOf(copy), cache.walk().filter { it.isFile }.toList())
    }

    @Test fun unreadableMissingConflictedOrUnverifiedFilesCannotBeShared() = runBlocking {
        record.writeText("\"\"")
        val issue = scan()
        val outside = File(root, "outside.json").apply { writeText(record.readText()) }
        val conflict = File(dir, "a.sync-conflict-20270101.json").apply { writeText(record.readText()) }
        listOf(
            issue.copy(failedRecord = null),
            issue.copy(kind = "原图缺失"),
            issue.copy(artworkFileName = "../../outside.json"),
            issue.copy(artworkFileName = outside.absolutePath),
            issue.copy(artworkFileName = conflict.name),
        ).forEach { bad ->
            assertTrue(runCatching { prepareIssueCopy(root, bad, cache) }.isFailure)
        }
        assertTrue(record.renameTo(File(root, "gone.json")))
        assertTrue(runCatching { prepareIssueCopy(root, issue, cache) }.isFailure)
        assertTrue(cache.walk().none { it.isFile })
        assertEquals("\"\"", outside.readText())
    }

    @Test fun cleanupOnlyRemovesExpiredCopiesAndLeavesOriginalUntouched() = runBlocking {
        record.writeText("\"\"")
        val issue = scan()
        val old = prepareIssueCopy(root, issue, cache)
        val newer = prepareIssueCopy(root, issue, cache)
        val unrelated = File(cache, "other.json").apply { writeText("keep") }
        val now = System.currentTimeMillis()
        assertTrue(checkNotNull(old.parentFile).setLastModified(now - 86_500_000L))
        expireIssueCopies(cache, now)
        assertFalse(old.exists())
        assertTrue(newer.isFile)
        assertEquals("keep", unrelated.readText())
        assertEquals("\"\"", record.readText())
    }
}
