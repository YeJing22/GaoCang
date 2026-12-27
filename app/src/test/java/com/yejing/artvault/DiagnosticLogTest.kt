package com.yejing.artvault

import kotlinx.coroutines.runBlocking
import org.json.JSONException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException

class DiagnosticLogTest {
    @get:Rule val tmp = TemporaryFolder()
    private val file get() = File(tmp.root, "diagnostics.log")
    private fun logger() = DiagnosticLog(file, "GaoCang test · API 35")

    @Test fun recoveryAndStorageFailuresUseStableCodesWithoutPrivateMessages() = runBlocking {
        val log = logger()
        log.e("GaoCangRecovery", "private", IOException("private"))
        log.e("GaoCangIO", "private", IOException("ENOSPC private"))
        log.e("GaoCangIO", "private", IOException("private"))
        log.failure("读取", SecurityException("private"), null)
        log.failure("测试", IllegalStateException("private"), null)
        val entries = log.read()
        assertEquals(listOf("GC-9001", "GC-2001", "GC-2003", "GC-2002", "GC-5001"),
            entries.map { it.substringAfter('\n').substringBefore(' ') })
        assertTrue(entries.none { "private" in it })
    }

    @Test fun doctorListsEveryBadFileAndDefersSizeRepairUntilVerificationPasses() = runBlocking {
        val root = tmp.newFolder()
        val dir = File(root, "meta/artworks").apply { mkdirs() }
        val bad = listOf("mxsyv6uh123.json", "${newId()}.json")
        bad.forEach { File(dir, it).writeText("\"private\"") }
        val good = File(dir, "good.json")
        good.writeText("""{"id":"good","versions":[{"id":"v","is_primary":true,"blob":"abcd","ext":"png","w":3024,"h":4032}]}""")
        File(root, "blobs/ab/abcd.png").apply { checkNotNull(parentFile).mkdirs(); writeText("test") }
        File(root, "thumbs/abcd.w640.webp").apply { checkNotNull(parentFile).mkdirs(); writeText("test") }
        suspend fun scan() = inspectVaultCore(root, listOf(checkNotNull(parseArt(good.readText()))),
            ArtistBook.load(root), TagBook.load(root), FolderBook.load(root), Taxonomy(null),
            readBlobSize = { 4032 to 3024 })
        val report = scan()
        assertEquals(bad.toSet(), report.issues.mapNotNull { it.artworkFileName }.toSet())
        assertTrue(report.hasDimMismatch)
        val mismatch = report.issues.single { it.kind == "版本尺寸不符" }
        assertEquals("good", mismatch.artId)
        assertEquals("v", mismatch.versionId)
        assertTrue(report.issues.filter { it.artworkFileName != null }.all { it.artId == null })
        assertFalse(report.safeToRepair)
        assertNull(report.repairPlan)
        assertTrue(report.handlingAdvice("资料未能核验").contains("备份"))
        assertTrue(report.handlingAdvice("版本尺寸不符").contains("重新体检"))
        assertFalse(report.text().contains("private"))
        bad.forEach {
            assertEquals("\"private\"", File(dir, it).readText())
            assertTrue(File(dir, it).renameTo(File(root, it)))
        }
        val after = scan()
        assertTrue(after.safeToRepair)
        assertTrue(after.handlingAdvice("版本尺寸不符").contains("点底部"))
    }

    @Test fun unrelatedMalformedFileStopsPreviewAndIsIdentifiedWithoutCopyingContents() = runBlocking {
        val root = tmp.newFolder()
        val dir = File(root, "meta/artworks").apply { mkdirs() }
        for (id in listOf("A", "B")) {
            File(dir, "$id.json").writeText("""{"id":"$id","versions":[{"blob":"abc","ext":"png"}]}""")
        }
        val log = logger()
        val previous = VaultLog.delegate
        VaultLog.delegate = log
        try {
            assertEquals(2, previewMerge(root, listOf("A", "B"), "A").versionCount)
            assertFalse(file.exists())
            val bad = File(dir, "${newId()}.json").apply { writeText("\"private text\"") }
            val before = dir.listFiles()!!.associate { it.name to it.readText() }
            val error = runCatching { previewMerge(root, listOf("A", "B"), "A") }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains(bad.name))
            assertTrue(error?.cause is JSONException)
            assertEquals(before, dir.listFiles()!!.associate { it.name to it.readText() })
            val entry = log.read().single()
            assertTrue(entry.contains("合并预览") && entry.contains(bad.name))
            assertEquals(VaultProblem.ART_JSON, error?.vaultProblem())
            assertTrue(entry.contains("GC-1001"))
            assertTrue(entry.contains("JSONException") && entry.contains("MergePlan.kt"))
            assertFalse(entry.contains("private text") || entry.contains(root.path))
        } finally {
            VaultLog.delegate = previous
        }
    }

    @Test fun redactsNestedErrorsAndRecognizesLegacyRecords() {
        val cause = JSONException("Value private of type java.lang.String cannot be converted to JSONObject")
        val outer = IOException("/storage/images/my-private.png", cause)
        outer.addSuppressed(IOException("private note"))
        val entry = diagnosticBody("核对稿件", outer, "my-private.json")
        assertFalse(entry.contains("private"))
        assertTrue(entry.contains("读到字符串"))
        assertTrue(diagnosticBody("读取", outer, "mh7l8sg1f4z.json").contains("mh7l8sg1f4z.json"))
    }

    @Test fun onlyErrorsPersistAndDuplicatesDoNotEvictHistory() = runBlocking {
        val log = logger()
        log.d("test", "secret")
        log.w("test", "secret")
        log.failure("取消", CancellationException(), null)
        assertTrue(log.read().isEmpty())
        assertFalse(file.exists())
        val error = IOException("private")
        for (i in 1..15) log.failure("op-$i", error, null)
        val items = log.read()
        assertEquals(12, items.size)
        assertTrue(items.first().contains("op-15"))
        assertTrue(items.last().contains("op-4"))
        repeat(30) { log.failure("op-4", error, null) }
        val updated = log.read()
        assertTrue(updated.first().contains("op-4"))
        assertEquals(items.map { it.substringAfter('\n') }.toSet(), updated.map { it.substringAfter('\n') }.toSet())
        assertEquals(updated, logger().read())
        assertTrue(log.clear())
        assertTrue(logger().read().isEmpty())
    }

    @Test fun failedWritePreservesPreviousReportAndDoesNotBlockFurtherProcessing() = runBlocking {
        val log = logger()
        log.failure("第一次", IOException(), null)
        val before = log.read().single()
        val blocked = File(tmp.root, "diagnostics.log.tmp").apply { mkdir() }
        File(blocked, "occupied").writeText("test")
        log.failure("第二次", IOException(), null)
        assertEquals(before, log.read().single())
        assertTrue(log.clear())
    }
}
