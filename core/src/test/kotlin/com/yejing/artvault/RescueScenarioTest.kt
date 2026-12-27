package com.yejing.artvault

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 用独立生成的记录复现 372 份 JSON、371 件可见、1095 个图像文件的反馈。 */
class RescueScenarioTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun damagedUnselectedRecordCanBeRescuedAndMergeRecheckedWithoutAnyImageMutation() = runBlocking {
        val vault = tmp.newFolder("test")
        check(VaultLocator.initVault(vault))
        val lib = Library(ArtworkCommands.dir(vault), File(vault, "thumbs"), File(vault, "blobs"), false)
        val ids = List(372) { newId() }
        val pictures = mutableListOf<File>()
        val files = ids.mapIndexed { index, id ->
            val versions = JSONArray()
            repeat(if (index < 351) 3 else 2) { v ->
                val bytes = "test-image-$index-$v".toByteArray()
                val hash = bytes.recordDigest()
                val original = File(vault, "blobs/${hash.take(2)}/$hash.png")
                checkNotNull(original.parentFile).mkdirs()
                original.writeBytes(bytes)
                File(vault, "thumbs/$hash.w640.webp").writeBytes(bytes)
                pictures.add(original)
                val swapped = index == 42 && v == 1
                versions.put(JSONObject().put("id", newId()).put("blob", hash).put("ext", "png")
                    .put("label", if (swapped) "带背景" else "未命名").put("is_primary", v == 0)
                    .put("w", if (swapped) 3024 else 4032).put("h", if (swapped) 4032 else 3024))
            }
            File(lib.artworksDir, "$id.json").apply {
                writeText(JSONObject().put("id", id).put("versions", versions).put("price_total", 0)
                    .put("vendor", JSONObject().put("private", index)).toString())
            }
        }
        suspend fun scan() = inspectVaultCore(vault, lib.load(), ArtistBook.load(vault), TagBook.load(vault),
            FolderBook.load(vault), Taxonomy(File(vault, "meta/taxonomy.json")).load(), { 4032 to 3024 })
        val backups = VaultBackups(vault, tmp.newFolder("private"))
        val cache = tmp.newFolder("cache")
        val auto = checkNotNull(backups.automatic())
        val bad = files.last()
        val others = files.dropLast(1).associateWith { it.readText() }
        bad.writeText("\"\"")
        val failure = runCatching { previewMerge(vault, ids.take(2), ids[1]) }.exceptionOrNull()
        assertEquals("GC-1001", failure?.vaultProblem()?.code)
        val report = scan()
        assertEquals(371, report.artCount)
        assertEquals(372, report.fileCount)
        assertEquals(1095, report.blobCount)
        assertEquals(listOf("GC-1001", "GC-1004", "GC-1301"), report.groups(bad.name).keys.map { it.problem.code })
        val issue = report.issues.single { it.artworkFileName == bad.name }
        val service = ArtworkRescue(backups, cache)
        val candidate = service.find(issue).candidates.single()
        val preview = service.preview(issue, candidate)
        assertEquals(2, preview.restored.versions.size)
        assertEquals(0L, preview.restored.priceTotal)
        assertEquals("\"\"", bad.readText())
        val receipt = service.restore(preview)
        assertTrue(service.canUndo(receipt))
        val recovered = scan()
        assertEquals(372, recovered.artCount)
        assertEquals(VaultProblem.SIZE, recovered.issues.single().problem)
        assertTrue(recovered.safeToRepair)
        val newPreview = previewMerge(vault, ids.take(2), ids[1])
        assertEquals(6, newPreview.versionCount)
        assertEquals(ids[1], newPreview.primaryId)
        assertEquals(371, JSONObject(bad.readText()).getJSONObject("vendor").getInt("private"))
        assertTrue(others.all { (f, text) -> f.readText() == text })
        assertTrue(pictures.all { it.readBytes().recordDigest() == it.nameWithoutExtension })
        assertTrue(OperationJournal.history(vault).isEmpty())
        backups.verify(auto)
    }
}
