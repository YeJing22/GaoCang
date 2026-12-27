package com.yejing.artvault

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ArtworkRescueTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.newFolder("vault").also { check(VaultLocator.initVault(it)) } }
    private val privateDir by lazy { tmp.newFolder("private") }
    private val cache by lazy { tmp.newFolder("cache") }
    private val dir get() = ArtworkCommands.dir(root)
    private val target get() = File(dir, "a.json")
    private val journal get() = File(root, ".artvault/journal")
    private val backups by lazy { VaultBackups(root, privateDir) }
    private val service by lazy { ArtworkRescue(backups, cache) }
    private val img = "unchanged content".toByteArray()
    private val sha = img.recordDigest()
    private val blob by lazy { File(root, "blobs/${sha.take(2)}/$sha.png").apply {
        checkNotNull(parentFile).mkdirs(); writeBytes(img)
    } }
    private val bad = byteArrayOf(-1, 0, -2, 34, 0)

    private fun good(title: String = "未命名"): String {
        check(blob.isFile)
        return """{"id":"a","title":"$title","note":"保留备注","price_total":0,"rev":4,
            "unknown":{"inside":[1,2]},"tag_ids":[],"artist_id":null,
            "versions":[{"id":"ver1","ext":"png","blob":"$sha","is_primary":true,"vendor":"外部字段","label":"带背景"}]}"""
    }

    private fun issue(): HealthIssue {
        val bytes = target.readBytes()
        return HealthIssue("资料未能核验", "异常", artworkFileName = target.name,
            failedRecord = FailedRecord(bytes.size.toLong(), bytes.recordDigest()), problem = VaultProblem.ART_JSON)
    }

    private suspend fun example(raw: String = good()): RescueCandidate {
        target.writeText(raw)
        backups.manual()
        target.writeBytes(bad)
        return service.find(issue()).candidates.single()
    }

    @Test fun restoresOneRecordPreservesUnknownKeysAndCanReturnToExactBytesAfterRestart() = runBlocking {
        val other = File(dir, "b.json").apply { writeText("unrelated") }
        val candidate = example()
        val plan = service.preview(issue(), candidate)
        assertEquals("带背景", plan.restored.primary?.label)
        assertEquals(0L, plan.restored.priceTotal)
        assertArrayEquals(bad, target.readBytes())
        val backup = service.restore(plan)
        assertEquals(BackupKind.BEFORE, backup.kind)
        assertArrayEquals(bad, backups.artwork(backup, "a"))
        val restored = JSONObject(target.readText())
        assertEquals("保留备注", restored.getString("note"))
        assertTrue(restored.isNull("artist_id"))
        assertEquals(2, restored.getJSONObject("unknown").getJSONArray("inside").getInt(1))
        assertEquals("外部字段", restored.getJSONArray("versions").getJSONObject(0).getString("vendor"))
        assertEquals(5, restored.getInt("rev"))
        assertTrue(OperationJournal.history(root).isEmpty())
        assertFalse(OperationJournal.recoveryPending(root))
        assertTrue(VaultChanges.take(root).fullReload)
        val fresh = ArtworkRescue(VaultBackups(root, privateDir), cache)
        val receipt = backups.list().copies.single { it.kind == BackupKind.BEFORE }
        assertTrue(fresh.canUndo(receipt))
        val after = target.readBytes()
        fresh.undo(receipt)
        assertArrayEquals(bad, target.readBytes())
        assertEquals("unrelated", other.readText())
        assertArrayEquals(img, blob.readBytes())
        assertTrue(VaultChanges.take(root).fullReload)
        assertFalse(fresh.canUndo(receipt))
        assertArrayEquals(after, backups.artwork(backups.list().copies.single { it.kind == BackupKind.UNDO }, "a"))
        assertTrue(fresh.find(issue()).candidates.any { it.art.revision == 5L })
        assertNull(protectedBlobs(root))
    }

    @Test fun staleIssueChangedSourceOrMissingImageNeverInstallsThePlan() = runBlocking {
        val candidate = example()
        val issue = issue()
        val plan = service.preview(issue, candidate)
        target.writeText("newer")
        assertTrue(runCatching { service.restore(plan) }.isFailure)
        assertEquals("newer", target.readText())
        target.writeBytes(bad)
        blob.writeText("changed content")
        assertTrue(runCatching { service.restore(plan) }.isFailure)
        assertArrayEquals(bad, target.readBytes())
        blob.writeBytes(img)
        backups.list().copies.single { it.kind == BackupKind.MANUAL }.file.writeText("damaged")
        assertTrue(runCatching { service.restore(plan) }.isFailure)
        assertArrayEquals(bad, target.readBytes())
        assertFalse(OperationJournal.recoveryPending(root))
    }

    @Test fun refusesDanglingReferencesBadPricesAndNewerChangesAfterRestore() = runBlocking {
        val candidate = example()
        val plan = service.preview(issue(), candidate)
        File(dir, "a.sync-conflict-1.json").writeText("copy")
        assertTrue(runCatching { service.restore(plan) }.isFailure)
        assertArrayEquals(bad, target.readBytes())
        assertTrue(File(dir, "a.sync-conflict-1.json").delete())
        val result = service.restore(plan)
        val latest = good("来自另一台设备")
        target.writeText(latest)
        assertFalse(service.canUndo(result))
        assertTrue(runCatching { service.undo(result) }.isFailure)
        assertEquals(latest, target.readText())
        for (untrusted in listOf(JSONObject(good()).put("price_total", -1),
            JSONObject(good()).put("artist_id", "missing"),
            JSONObject(good()).put("source_art_id", "missing"),
            JSONObject(good()).put("album", 1).put("artist_prices", JSONObject().put("ghost", 800)))) {
            target.writeText(JSONObject.quote(untrusted.toString()))
            val wrapped = service.find(issue()).candidates.single { it.source == RescueSource.WRAPPED }
            assertTrue(runCatching { service.preview(issue(), wrapped) }.isFailure)
        }
    }

    @Test fun wrappedHistoryTrashAndCacheAreIndependentSourcesAndDiscoveryDoesNotConsumeThem() = runBlocking {
        target.writeText(good("初始"))
        OperationJournal.run(root, "art", "改名") {
            ArtworkCommands.commit(root, "a", JSONObject(good("修改")))
        }
        val history = OperationJournal.history(root)
        val trash = File(dir, ".trash/a.json").apply {
            checkNotNull(parentFile).mkdirs()
            writeText(JSONObject(good("回收")).put("merged_into", "previous").put("deleted_via","merge").toString())
        }
        val trashText = trash.readText()
        target.writeText(good("缓存"))
        LibraryCache.save(cache, root, dir, listOf(checkNotNull(parseArt(target.readText()))))
        target.writeText(JSONObject.quote(good("包裹")))
        val old = target.readBytes()
        val result = service.find(issue())
        assertEquals(setOf("初始", "修改", "回收", "缓存", "包裹"), result.candidates.map { it.art.title }.toSet())
        assertArrayEquals(old, target.readBytes())
        val cached = service.preview(issue(), result.candidates.first { it.source == RescueSource.CACHE })
        assertTrue(cached.notices.any { it.contains("扩展字段") })
        assertFalse(cached.replacement.contains("file_mark"))
        val recovered = service.preview(issue(), result.candidates.first { it.source == RescueSource.TRASH })
        assertFalse(recovered.replacement.contains("merged_into"))
        service.restore(recovered)
        assertEquals(trashText, trash.readText())
        assertEquals(history, OperationJournal.history(root))
        assertEquals("回收", checkNotNull(parseArt(target.readText())).title)
    }

    @Test fun validTargetOrMismatchedIdIsNeverReplacedEvenWithForgedIssue() = runBlocking {
        target.writeText(good())
        assertTrue(runCatching { service.find(issue()) }.isFailure)
        target.writeText(JSONObject(good()).put("id", "b").toString())
        assertTrue(runCatching { service.find(issue()) }.isFailure)
        assertTrue(runCatching { service.find(issue().copy(artworkFileName = "../a.json")) }.isFailure)
        assertEquals("b", JSONObject(target.readText()).getString("id"))
    }

    private suspend fun writePlan(): RescueWrite {
        val plan = service.preview(issue(), service.find(issue()).candidates.single())
        val next = plan.replacement.toByteArray()
        return RescueWrite(RepairGuard("a", bad.recordDigest(), next.recordDigest()), bad, next, false)
    }

    @Test fun failureAfterReplaceRollsBackButNeverOverwritesConcurrentChange() = runBlocking {
        example()
        val write = writePlan()
        assertTrue(runCatching { OperationJournal.installRescue(root, write) { error("模拟校验失败") } }.isFailure)
        assertArrayEquals(bad, target.readBytes())
        assertFalse(OperationJournal.recoveryPending(root))
        val different = good("其他设备")
        assertTrue(runCatching {
            OperationJournal.installRescue(root, write) { target.writeText(different); error("模拟同步") }
        }.isFailure)
        assertEquals(different, target.readText())
        assertTrue(OperationJournal.isBlocked(root))
        assertTrue(OperationJournal.recoveryPending(root))
        assertNull(protectedBlobs(root))
        OperationJournal.recover(root)
        assertEquals(different, target.readText())
        assertTrue(OperationJournal.recoveryPending(root))
        assertTrue(journal.listFiles().orEmpty().isNotEmpty())
        target.writeBytes(bad)
        OperationJournal.recover(root)
        assertFalse(OperationJournal.recoveryPending(root))
    }

    @Test fun interruptedAtomicExchangeIsVerifiedInBothDirections() = runBlocking {
        example()
        val plan = writePlan()
        journal.mkdirs()
        for (write in listOf(plan, plan.reverse())) {
            for (state in listOf(write.before, write.after)) {
                val name = "rescue-${newId()}"
                val marker = File(journal, "$name.json").apply { writeText(write.marker(name)) }
                target.writeBytes(state)
                assertTrue(OperationJournal.recoveryPending(root))
                assertNull(protectedBlobs(root))
                assertEquals(1, OperationJournal.recover(root))
                assertFalse(marker.exists())
                assertArrayEquals(state, target.readBytes())
            }
        }
    }

    @Test fun dependencyDisappearingAfterInstallRollsBackOriginalBytes() = runBlocking {
        example()
        val write = writePlan()
        assertTrue(runCatching { OperationJournal.installRescue(root, write) { blob.writeText("changed") } }.isFailure)
        assertArrayEquals(bad, target.readBytes())
        assertFalse(OperationJournal.recoveryPending(root))
        assertEquals("changed", blob.readText())
    }

    @Test fun olderSnapshotDoesNotExposeUnknownBlobsToEitherCleanupPath() = runBlocking {
        val candidate = example()
        val unknown = "not in old snapshot".toByteArray()
        val hash = unknown.recordDigest()
        val orphan = File(root, "blobs/${hash.take(2)}/$hash.png").apply {
            checkNotNull(parentFile).mkdirs(); writeBytes(unknown)
        }
        val lib = Library(dir, File(root,"thumbs"), File(root,"blobs"), false)
        val removed = File(dir, ".trash/b.json").apply {
            checkNotNull(parentFile).mkdirs()
            writeText(JSONObject(good().replace(sha, hash)).put("id", "b").toString())
        }
        val plan = service.preview(issue(), candidate)
        service.restore(plan)
        assertEquals(setOf(hash), rescueProtectedBlobs(root))
        val trash = Trash(root)
        val entries = trash.deleted()
        assertEquals(1, entries.size)
        val preview = trash.reclaimPreview(entries, lib)
        assertEquals(0, preview.freedBlobs)
        assertEquals(0, trash.purgeConfirmed(entries, lib, preview).freedBlobs)
        assertFalse(removed.exists())
        assertArrayEquals(unknown, orphan.readBytes())
        assertTrue(Purge.scan(root, lib).orphanBlobs.isEmpty())
        File(root, ".artvault/rescue-protection").listFiles()!!.single().writeText("damaged")
        assertTrue(Purge.scan(root, lib).incomplete)
    }

    @Test fun undecodableBytesDoNotAllowOverwritingAnotherIdentity() = runBlocking {
        val data = good("title").replace("\"id\":\"a\"", "\"id\":\"b\"").toByteArray()
        data[data.indexOf('t'.code.toByte())] = -1
        target.writeBytes(data)
        assertTrue(runCatching { service.find(issue()) }.isFailure)
        assertArrayEquals(data, target.readBytes())
        target.writeText(JSONObject.quote(JSONObject(good()).put("id", "b").toString()))
        assertTrue(runCatching { service.find(issue()) }.isFailure)
    }

    @Test fun restoringOlderBackupDoesNotConsumeNewerCacheEvenAfterSwitchAndUndo() = runBlocking {
        target.writeText(good("旧记录"))
        backups.manual()
        target.writeText(good("更近期的缓存"))
        LibraryCache.save(cache, root, dir, listOf(checkNotNull(parseArt(target.readText()))))
        target.writeBytes(bad)
        val other = tmp.newFolder("other").also { check(VaultLocator.initVault(it)) }
        val second = File(ArtworkCommands.dir(other), target.name)
        second.writeText(good("另一份库"))
        LibraryCache.save(cache, other, second.parentFile!!, listOf(checkNotNull(parseArt(second.readText()))))
        val initial = service.find(issue()).candidates
        assertEquals(listOf("旧记录", "更近期的缓存"), initial.map { it.art.title })
        val receipt = service.restore(service.preview(issue(), initial.first()))
        LibraryCache.save(cache, root, dir, listOf(checkNotNull(parseArt(target.readText()))))
        service.undo(receipt)
        val after = service.find(issue()).candidates
        assertTrue(after.any { it.source == RescueSource.CACHE && it.art.title == "更近期的缓存" })
        assertFalse(after.any { it.art.title == "另一份库" })
    }

    @Test fun partialChangedRowsCannotReplaceGoodCache() = runBlocking {
        target.writeText(good("完整记录"))
        val lib = Library(dir, File(root, "thumbs"), File(root, "blobs"), false)
        LibraryCache.open(cache, root, lib, true)
        val raw = JSONObject(good("部分记录"))
        raw.getJSONArray("versions").put("bad")
        target.writeText(raw.toString())
        val loaded = LibraryCache.open(cache, root, lib, true)
        assertEquals(setOf("a"), loaded.partial)
        assertEquals("部分记录", loaded.arts.single().title)
        assertEquals("完整记录", service.find(issue()).candidates.single().art.title)
        LibraryCache.save(cache, root, dir, loaded.arts)
        assertEquals("完整记录", service.find(issue()).candidates.single().art.title)
    }

    @Test fun damagedLiveDuplicateCannotDestroyIsolatedBlobOrThumbnail() = runBlocking {
        val isolated = File(root, "blobs/.trash/${sha.take(2)}/$sha.png").apply {
            checkNotNull(parentFile).mkdirs(); writeBytes(img)
        }
        val isolatedThumb = File(root, "thumbs/.trash/$sha.w640.webp").apply {
            checkNotNull(parentFile).mkdirs(); writeText("isolated")
        }
        val item = Purge.listQuarantine(root).single()
        blob.writeBytes(byteArrayOf())
        assertNull(Purge.restoreAsNewArt(root, item))
        assertArrayEquals(img, isolated.readBytes())
        assertEquals("isolated", isolatedThumb.readText())
        blob.writeBytes(img)
        val currentThumb = File(root, "thumbs/$sha.w640.webp").apply { writeText("newer") }
        assertNull(Purge.restoreAsNewArt(root, item))
        assertArrayEquals(img, isolated.readBytes())
        assertEquals("isolated", isolatedThumb.readText())
        assertEquals("newer", currentThumb.readText())
        currentThumb.writeText("isolated")
        assertNotNull(Purge.restoreAsNewArt(root, item))
        assertFalse(isolated.exists())
        assertFalse(isolatedThumb.exists())
        assertArrayEquals(img, blob.readBytes())
    }
}
