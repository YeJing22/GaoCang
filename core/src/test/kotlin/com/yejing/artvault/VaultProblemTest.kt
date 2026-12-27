package com.yejing.artvault

import kotlinx.coroutines.runBlocking
import org.json.JSONException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.AccessDeniedException

class VaultProblemTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun codesAreStableAndSystemErrorsRequireTechnicalEvidence() {
        val codes = VaultProblem.entries.map { it.code }
        assertEquals(codes.size, codes.distinct().size)
        assertTrue(codes.all { it.matches(Regex("GC-[0-9]{4}")) })
        assertEquals("GC-2001", RuntimeException(AccessDeniedException("meta")).vaultProblem().code)
        assertEquals("GC-2002", IOException("write failed: ENOSPC").vaultProblem(VaultProblem.WRITE).code)
        assertEquals("GC-2003", IOException("write failed").vaultProblem(VaultProblem.WRITE).code)
        assertEquals("GC-1101", JSONException("ENOSPC").vaultProblem().code)
        assertEquals("GC-9001", IllegalStateException("JSON EACCES").vaultProblem().code)
        assertEquals("GC-5001", VaultFailure(VaultProblem.RECOVERY, "恢复失败", SecurityException()).vaultProblem().code)
    }

    @Test fun mergeAndDoctorIdentifyTheSameRecordAndCode() = runBlocking {
        val root = tmp.newFolder()
        val dir = ArtworkCommands.dir(root).apply { mkdirs() }
        for (id in listOf("a", "b")) {
            File(dir, "$id.json").writeText("""{"id":"$id","versions":[{"id":"v","blob":"abc","is_primary":true}]}""")
        }
        val lib = Library(dir, File(root, "thumbs"), File(root, "blobs"), false)
        val bad = File(dir, "a.json")
        for ((raw, code) in listOf(
            "\"private\"" to "GC-1001",
            """{"id":"other","versions":[{"blob":"abc"}]}""" to "GC-1002",
            """{"id":"a","versions":["private"]}""" to "GC-1003",
            """{"id":"a","versions":[{"blob":"abc"}],"links":["private"]}""" to "GC-3001",
        )) {
            bad.writeText(raw)
            val failure = runCatching { previewMerge(root, listOf("a", "b"), "b") }.exceptionOrNull()
            assertEquals(code, failure?.vaultProblem()?.code)
            val report = inspectVaultCore(root, lib.load(), ArtistBook.load(root), TagBook.load(root),
                FolderBook.load(root), Taxonomy(null), readBlobSize = { null })
            assertEquals(code, report.issues.single { it.artworkFileName == bad.name }.problem.code)
            assertTrue(report.text(bad.name).contains(code))
            assertFalse(report.text().contains("private"))
            assertFalse(report.safeToRepair)
            assertEquals(raw, bad.readText())
        }
    }

    @Test fun currentFileIsMatchedExactlyAndRecoveryAlwaysTakesPrecedence() {
        val size = HealthIssue("版本尺寸不符", "带背景", "a")
        val count = HealthIssue("稿件文件数与解析数不一致", "372 / 371")
        val conflict = HealthIssue("同步冲突", "meta/tags.json")
        val other = HealthIssue("资料未能核验", "other", artworkFileName = "aa.json", problem = VaultProblem.ART_JSON)
        val target = other.copy(detail = "target", artworkFileName = "a.json")
        val pending = HealthIssue("资料未能核验", "pending", problem = VaultProblem.RECOVERY)
        val report = HealthReport("test", 371, 1095, listOf(size, count, conflict, other, target, pending))
        val groups = report.groups("a.json")
        assertEquals(listOf(HealthPriority.RECOVERY, HealthPriority.CURRENT, HealthPriority.FIRST,
            HealthPriority.FIRST, HealthPriority.RELATED, HealthPriority.LATER), groups.keys.map { it.priority })
        assertEquals(listOf(target), groups.values.elementAt(1))
        assertEquals(report.issues.size, groups.values.sumOf { it.size })
        val text = report.text("a.json")
        assertTrue(text.indexOf("GC-5001") < text.indexOf("target"))
        assertTrue(text.indexOf("target") < text.indexOf("other"))
        assertTrue(text.indexOf("GC-1004") < text.indexOf("GC-1301"))
        assertFalse(report.safeToRepair)
        assertTrue(report.groups("missing.json").none { it.key.priority == HealthPriority.CURRENT })
        assertTrue(report.groups().none { it.key.priority == HealthPriority.CURRENT })
        assertEquals(HealthPriority.FIRST, report.copy(issues = listOf(count)).groups().keys.single().priority)
    }
}
