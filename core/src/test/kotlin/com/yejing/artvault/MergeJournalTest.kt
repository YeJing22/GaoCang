package com.yejing.artvault

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MergeJournalTest {
    @get:Rule val tmp = TemporaryFolder()

    private val vault by lazy { tmp.newFolder().also { check(VaultLocator.initVault(it)) } }
    private val live get() = ArtworkCommands.dir(vault)
    private fun file(id: String) = File(live, "$id.json")
    private fun art(id: String) = checkNotNull(parseArt(file(id).readText()))
    private fun blob(sha: String) = File(vault, "blobs/${sha.take(2)}/$sha.png")
    private val journal get() = File(vault, ".artvault/journal")
    private val history get() = OperationJournal.history(vault)
    private fun snapshot() = live.jsonRecords().associate { it.name to it.readText() }

    private fun put(
        id: String, price: Long? = null, sha: String = id.lowercase().repeat(64),
        configure: JSONObject.() -> Unit = {},
    ) {
        blob(sha).apply { parentFile.mkdirs(); writeText(sha) }
        val v = JSONObject().put("id", "v$id").put("blob", sha).put("ext", "png")
            .put("label", "差分").put("is_primary", true).put("vendor", "extra-$id")
        val o = JSONObject().put("id", id).put("rev", 1).put("title", id)
            .put("versions", JSONArray().put(v)).put("price_total", price ?: JSONObject.NULL)
            .put("unknown", "保留-$id").apply(configure)
        check(ArtworkCommands.commit(vault, id, o, bumpRev = false))
    }

    private fun JSONObject.links(vararg refs: Pair<String, String>) {
        val array = JSONArray()
        for ((id, label) in refs) {
            array.put(JSONObject().put("target_id", id).put("label", label).put("extra", "x"))
        }
        put("links", array)
    }

    private suspend fun join(from: String = "A", to: String = "B") = mergeArts(vault, listOf(from, to), to)

    @Test fun mergeIsOneStepAndRestoresSourcesTargetBothDirectionsAndUnknownFields() = runBlocking {
        File(vault, "meta/tags.json").writeText("""{"tags":[{"id":"X"},{"id":"Y"}]}""")
        put("A", 120) {
            put("tag_ids", JSONArray().put("X").put("Y"))
            links("B" to "成图", "C" to "服设")
        }
        put("B", 280) {
            put("tag_ids", JSONArray().put("Y"))
            links("A" to "差分", "C" to "草稿")
        }
        put("C") { links("A" to "设定", "B" to "正稿") }
        put("D") { put("source_art_id", "A") }
        val original = snapshot()
        val p = previewMerge(vault, listOf("A", "B"), "B")
        assertTrue(p.needsPriceChoice)
        assertEquals(2, p.externalCount)
        assertEquals(2, p.conflicts.size)
        assertFalse(join().ok)
        assertFalse(mergeArts(vault, p, MergeChoices(MergePrice.Sum)).ok)
        assertEquals(original, snapshot())
        val picks = mapOf(MergeEdge("B", "C") to "服设", MergeEdge("C", "B") to "正稿")
        val result = mergeArts(vault, p, MergeChoices(MergePrice.Sum, picks))
        assertTrue(result.error, result.ok)
        assertEquals(4, history.single().changes.size)
        assertEquals(0 to 0, Trash(vault).fastCounts())
        assertFalse(file("A").exists())
        assertEquals(400L, art("B").priceTotal)
        assertEquals(listOf("Y", "X"), art("B").tagIds)
        assertEquals(listOf("差分", "差分 2"), art("B").versions.map { it.label })
        assertEquals(listOf("vB", "vA"), art("B").versions.map { it.id })
        assertEquals(listOf(ArtLink("C", "服设")), art("B").links)
        assertEquals(listOf(ArtLink("B", "正稿")), art("C").links)
        assertEquals(listOf(ArtLink("B", "原图")), art("D").links)
        assertEquals("x", JSONObject(file("C").readText()).getJSONArray("links").getJSONObject(0).getString("extra"))
        assertEquals("extra-A", JSONObject(file("B").readText()).getJSONArray("versions").getJSONObject(1).getString("vendor"))
        assertNotNull(OperationJournal.undoIfLatest(vault, history.single().id))
        assertEquals(120L, art("A").priceTotal)
        assertEquals(280L, art("B").priceTotal)
        assertEquals(listOf("Y"), art("B").tagIds)
        assertEquals(listOf("A", "B"), art("C").links.map { it.targetId })
        assertEquals("A", JSONObject(file("D").readText()).getString("source_art_id"))
        for (id in listOf("A", "B", "C", "D")) {
            assertEquals("保留-$id", JSONObject(file(id).readText()).getString("unknown"))
        }
        assertNotNull(OperationJournal.redoLatest(vault))
        assertEquals(400L, art("B").priceTotal)
        assertFalse(file("A").exists())
        assertTrue(history.single().done)
        assertTrue(journal.listFiles().orEmpty().isEmpty())
    }

    @Test fun freeMissingSamePaymentAndExplicitPriceRemainDistinct() = runBlocking {
        put("A", 0)
        put("B")
        assertTrue(join().ok)
        assertEquals(0L, art("B").priceTotal)
        assertNotNull(OperationJournal.undoLatest(vault))
        assertNull(art("B").priceTotal)
        put("A", 180)
        put("B", 180)
        val p = previewMerge(vault, listOf("A", "B"), "B")
        assertTrue(mergeArts(vault, p, MergeChoices(MergePrice.From("A"))).ok)
        assertEquals(180L, art("B").priceTotal)
        assertNotNull(OperationJournal.undoLatest(vault))
        val next = previewMerge(vault, listOf("A", "B"), "B")
        assertFalse(mergeArts(vault, next, MergeChoices(MergePrice.Manual(-1))).ok)
        assertTrue(mergeArts(vault, next, MergeChoices(MergePrice.Manual(190))).ok)
        assertEquals(190L, art("B").priceTotal)
        assertEquals(1, history.size)
        assertNull(OperationJournal.redoLatest(vault))
    }

    @Test fun multiArtistTotalsFollowThePaymentSelection() = runBlocking {
        for (id in listOf("x", "y")) {
            File(vault, "meta/artists/$id.json").writeText(JSONObject().put("id", id).toString())
        }
        put("A", 100) { put("artist_id", "x") }
        put("B", 200) { put("artist_id", "y") }
        suspend fun choose(choice: MergePrice): Art {
            val p = previewMerge(vault, listOf("A", "B"), "B")
            val result = mergeArts(vault, p, MergeChoices(choice))
            assertTrue(result.error, result.ok)
            return art("B")
        }
        assertEquals(mapOf("x" to 100L, "y" to 200L), choose(MergePrice.Sum).artistPrices)
        assertNotNull(OperationJournal.undoLatest(vault))
        val only = choose(MergePrice.From("A"))
        assertEquals(100L, only.priceTotal)
        assertEquals(mapOf("x" to 100L, "y" to 0L), only.artistPrices)
    }

    @Test fun consecutiveMergesUndoRedoInDependencyOrderAndKeepFiveSteps() = runBlocking {
        put("A")
        put("B")
        put("D")
        assertTrue(join().ok)
        val firstId = history.single().id
        assertTrue(join("B", "D").ok)
        assertNull(OperationJournal.undoIfLatest(vault, firstId))
        assertNotNull(OperationJournal.undoLatest(vault))
        assertTrue(file("B").isFile)
        assertNotNull(OperationJournal.undoLatest(vault))
        assertEquals(firstId, OperationJournal.redoTarget(history)?.id)
        assertTrue(file("A").isFile)
        assertNotNull(OperationJournal.redoLatest(vault))
        assertTrue(file("B").isFile)
        assertNotNull(OperationJournal.redoLatest(vault))
        assertEquals(3, art("D").versions.size)
        assertNull(art("D").priceTotal)
        repeat(10) {
            assertNotNull(OperationJournal.undoLatest(vault))
            assertNotNull(OperationJournal.redoLatest(vault))
        }
        assertEquals(2, history.size)
        assertNotNull(OperationJournal.undoLatest(vault))
        val retired = history.first().id
        repeat(6) { i ->
            OperationJournal.run(vault, "edit", "改名 $i") {
                assertTrue(ArtworkCommands.commit(vault, "D", JSONObject(file("D").readText()).put("title", "稿件$i")))
            }
        }
        assertEquals(OperationJournal.KEEP, history.size)
        assertTrue(history.none { it.kind == "merge" || it.id == retired })
        assertNull(OperationJournal.redoLatest(vault))
        assertEquals(5, File(vault, ".artvault/undo").jsonRecords().size)
    }

    @Test fun stalePreviewLateEditAndReusedIdFailWithoutPartialRestore() = runBlocking {
        put("A")
        put("B")
        val p = previewMerge(vault, listOf("A", "B"), "B")
        put("C") { links("A" to "原图") }
        val changed = snapshot()
        val stale = mergeArts(vault, p, MergeChoices())
        assertFalse(stale.ok)
        assertEquals(VaultProblem.CHANGED, stale.problem)
        assertEquals(changed, snapshot())
        assertTrue(join().ok)
        val goodC = file("C").readText()
        put("C") { put("extra", "later") }
        val edited = snapshot()
        var why = ""
        assertNull(OperationJournal.undoLatest(vault) { why = it })
        assertTrue(why.isNotEmpty())
        assertEquals(edited, snapshot())
        file("C").writeText(goodC)
        put("A", 50)
        val reused = snapshot()
        assertNull(OperationJournal.undoLatest(vault))
        assertEquals(reused, snapshot())
        assertTrue(history.single().done)
    }

    @Test fun journalBeforeFirstMutationCanRecoverAnInterruptedMergeOrRecognizeACommit() = runBlocking {
        put("A")
        put("B")
        put("C") { links("A" to "原图") }
        val initial = snapshot()
        var guard = ""
        val result = mergeArts(vault, listOf("A", "B"), "B") { done, _ ->
            if (done == 1) guard = journal.jsonRecords().single().readText()
        }
        assertTrue(result.error, result.ok)
        val merged = snapshot()
        val rec = history.single()
        val wal = File(journal, "${rec.id}.json")
        assertEquals(3, JSONObject(guard).getJSONArray("changes").length())
        wal.writeText(guard) // 完成记录已写入，清理前退出
        assertEquals(0, OperationJournal.recover(vault))
        assertEquals(merged, snapshot())
        assertFalse(wal.exists())
        check(File(vault, ".artvault/undo/${rec.id}.json").delete())
        wal.writeText(guard) // 主槽、来源都已经改完，完成记录尚未发布
        assertEquals(1, OperationJournal.recover(vault))
        assertEquals(initial, snapshot())
        assertFalse(wal.exists())
        assertEquals(0, OperationJournal.recover(vault))
    }

    @Test fun failuresAtEachWriteRollBackExactOriginalAndPublishNothing() = runBlocking {
        put("A")
        put("B")
        put("C") { links("A" to "原图") }
        val initial = snapshot()
        for (i in 1..3) {
            val result = mergeArts(vault, listOf("A", "B"), "B") { done, _ ->
                if (i == done) error("模拟中断")
            }
            assertFalse(result.ok)
            assertEquals(initial, snapshot())
            assertTrue(history.isEmpty())
            assertFalse(OperationJournal.recoveryPending(vault))
        }
    }

    @Test fun noWritableHistoryOrOrphanedVersionMeansNoCommit() = runBlocking {
        put("A")
        put("B")
        val baseline = snapshot()
        val block = File(vault, ".artvault/undo").apply { parentFile.mkdirs(); writeText("无法新建历史目录") }
        assertFalse(join().ok)
        assertEquals(baseline, snapshot())
        check(block.delete())
        val pending = File(live, ".trash/versions/A.v0.json").apply {
            parentFile.mkdirs()
            writeText("""{"type":"version","art_id":"A","version":{"id":"v0","blob":"x1"}}""")
        }
        assertFalse(join().ok)
        assertEquals(baseline, snapshot())
        assertTrue(pending.exists())
    }

    @Test fun missingEntityOrOriginalNeverRestoresDanglingReferences() = runBlocking {
        val taxonomy = File(vault, "meta/taxonomy.json")
        val tax = """{"worlds":[],"characters":[{"id":"OC","name":"甲"}]}"""
        taxonomy.writeText(tax)
        put("A") { put("character_ids", JSONArray().put("OC")) }
        put("B")
        assertTrue(join().ok)
        val merged = snapshot()
        taxonomy.writeText("""{"worlds":[],"characters":[]}""")
        assertNull(OperationJournal.undoLatest(vault))
        assertEquals(merged, snapshot())
        taxonomy.writeText(tax)
        check(blob("a".repeat(64)).delete())
        assertNull(OperationJournal.undoLatest(vault))
        assertEquals(merged, snapshot())
    }

    @Test fun shareOneBlobAndRetainVersionIdentitiesThroughRepeatedUndo() = runBlocking {
        val sha = "f".repeat(64)
        put("A", sha = sha)
        put("B", sha = sha) { getJSONArray("versions").getJSONObject(0).put("id", "vA") }
        assertTrue(join().ok)
        val ids = art("B").versions.map { it.id }
        assertEquals(2, ids.distinct().size)
        assertNotNull(OperationJournal.undoLatest(vault))
        assertEquals("vA", art("A").primary?.id)
        assertEquals("vA", art("B").primary?.id)
        assertNotNull(OperationJournal.redoLatest(vault))
        assertEquals(ids, art("B").versions.map { it.id })
        assertEquals(sha, blob(sha).readText())
    }

    @Test fun ordinaryDeletionCannotBeBypassedWithUndo() = runBlocking {
        put("A")
        put("B")
        assertTrue(join().ok)
        assertTrue(deleteArts(vault, listOf("B")).ok)
        assertNull(OperationJournal.undoLatest(vault))
        assertEquals(1, history.size)
        assertEquals(1, Trash(vault).count())
        assertTrue(live.jsonRecords().isEmpty())
        val t = (Trash(vault).list().single() as TrashEntry.Slot).t
        assertTrue(Trash(vault).restore(t))
        assertNotNull(OperationJournal.undoLatest(vault))
        assertEquals(2, live.jsonRecords().size)
        assertEquals(0, Trash(vault).count())
    }

    private val library get() = Library(live, File(vault, "thumbs"), File(vault, "blobs"), demo = false)

    @Test fun legacyMergeSourceIsNotAPurgeTargetAndStillProtectsSharedBlob() = runBlocking {
        put("A")
        put("B")
        val trashDir = File(live, ".trash").apply { mkdirs() }
        val legacy = File(trashDir, "legacy.json")
        legacy.writeText(JSONObject(file("A").readText()).put("id", "legacy")
            .put("deleted_via", "merge").put("merged_into", "B").toString())
        assertTrue(deleteArts(vault, listOf("A")).ok)
        val trash = Trash(vault)
        assertEquals(1 to 0, trash.deletedCounts())
        assertEquals(1, trash.mergeSources().size)
        val entries = trash.deleted()
        val preview = trash.reclaimPreview(entries, library)
        assertEquals(0, preview.freedBlobs)
        assertTrue(deleteArts(vault, listOf("B")).ok)
        assertEquals(1, trash.purgeConfirmed(entries, library, preview).removedRecords)
        assertTrue(legacy.isFile)
        assertTrue(blob("a".repeat(64)).isFile)
        assertEquals(1, trash.deleted().size)
        assertEquals(0, trash.purgeAndReclaim(trash.mergeSources().single(), library).removedRecords)
        assertEquals(1, trash.purgeAllAndReclaim(library).removedRecords)
        assertTrue(legacy.isFile)
        assertEquals(0, trash.deleted().size)
        assertEquals(0, Purge.scan(vault, library).orphanTotalCount)
    }

    @Test fun stalePurgePreviewAndDamagedRecordsNeverDeleteUnverifiedImages() = runBlocking {
        put("A")
        assertTrue(deleteArts(vault, listOf("A")).ok)
        val trash = Trash(vault)
        val entry = trash.deleted().single()
        val preview = trash.reclaimPreview(listOf(entry), library)
        assertEquals(1, preview.freedBlobs)
        entry.file.appendText(" ")
        assertEquals(0, trash.purgeAndReclaim(entry, library, preview).removedRecords)
        assertTrue(entry.file.exists())
        val fresh = trash.deleted().single()
        File(live, ".trash/versions/broken.json").apply { parentFile.mkdirs(); writeText("!") }
        assertTrue(Purge.scan(vault, library).incomplete)
        assertTrue(trash.reclaimPreview(listOf(fresh), library).incomplete)
        val result = trash.purgeAndReclaim(fresh, library, preview)
        assertEquals(0, result.freedBlobs)
        assertTrue(result.incomplete)
        assertTrue(blob("a".repeat(64)).isFile)
    }

    @Test fun confirmedPermanentDeletionExpiresOnlyDependentHistory() = runBlocking {
        put("A")
        put("B")
        put("C")
        OperationJournal.run(vault, "edit", "改标题") {
            assertTrue(ArtworkCommands.commit(vault, "C", JSONObject(file("C").readText()).put("title", "改名")))
        }
        assertTrue(join().ok)
        assertTrue(deleteArts(vault, listOf("B")).ok)
        val trash = Trash(vault)
        val entries = trash.deleted()
        val p = trash.reclaimPreview(entries, library)
        assertEquals(1, p.affectedSteps)
        assertEquals(2, p.freedBlobs)
        assertEquals(2, trash.purgeConfirmed(entries, library, p).freedBlobs)
        assertEquals("edit", history.single().kind)
        assertNotNull(OperationJournal.undoLatest(vault))
        assertEquals("C", art("C").title)
        assertFalse(file("B").exists())
    }

    @Test fun unknownRecoveryStateRemainsOnDiskAndBlocksCleanup() = runBlocking {
        put("A")
        put("B")
        val guard = File(journal, "damaged.json").apply { parentFile.mkdirs(); writeText("{") }
        assertEquals(0, OperationJournal.recover(vault))
        assertTrue(OperationJournal.recoveryPending(vault))
        assertFalse(join().ok)
        assertTrue(Purge.scan(vault, library).incomplete)
        assertTrue(guard.isFile)
        assertTrue(file("A").exists() && file("B").exists())
    }

    @Test fun isolationRechecksNewReferencesAfterScan() = runBlocking {
        val sha = "f".repeat(64)
        blob(sha).apply { parentFile.mkdirs(); writeText("image") }
        val report = Purge.scan(vault, library)
        assertEquals(1, report.orphanBlobs.size)
        put("A", sha = sha)
        assertEquals(0, Purge.isolate(vault, report).succeeded)
        assertTrue(blob(sha).isFile)
    }

    private fun fakeCrashDuringReplay(redo: Boolean, complete: Boolean) {
        val next = history.first().copy(done = redo)
        val tx = JournalTransaction.prepare(vault, next, initial = false)
        val pending = JSONObject().put("version", 1).put("transaction", true)
            .put("initial", false).put("id", next.id).put("kind", next.kind)
            .put("done", redo).put("at", next.at).put("label", next.label)
            .put("changes", JSONArray().also { list ->
                tx.forEach { c ->
                    list.put(JSONObject().put("path", c.path)
                        .put("before", c.before ?: JSONObject.NULL).put("after", c.after ?: JSONObject.NULL))
                }
            })
        File(journal, "${next.id}.json").writeText(pending.toString())
        JournalTransaction.apply(vault, if (complete) tx else tx.take(1), merge = true) { _, _ -> }
        if (complete) {
            val historyFile = File(vault, ".artvault/undo/${next.id}.json")
            historyFile.writeText(JSONObject(historyFile.readText()).put("done", redo).toString())
        }
    }

    @Test fun crashDuringUndoOrRedoRestoresTheCorrectSideOfTheCommit() = runBlocking {
        put("A")
        put("B")
        assertTrue(join().ok)
        for (redo in listOf(false, true)) {
            val before = snapshot()
            fakeCrashDuringReplay(redo, complete = false)
            assertEquals(1, OperationJournal.recover(vault))
            assertEquals(before, snapshot())
            assertEquals(!redo, history.single().done)
            fakeCrashDuringReplay(redo, complete = true)
            val after = snapshot()
            assertEquals(0, OperationJournal.recover(vault))
            assertEquals(after, snapshot())
            assertEquals(redo, history.single().done)
            assertEquals(!redo, file("A").exists())
            assertFalse(OperationJournal.recoveryPending(vault))
        }
    }

    @Test fun changedDuringRecoveryCannotBeOverwrittenOrPurged() = runBlocking {
        put("A")
        put("B")
        assertTrue(join().ok)
        fakeCrashDuringReplay(redo = false, complete = false)
        val interrupted = snapshot()
        file("B").writeText(JSONObject(file("B").readText()).put("note", "外部新编辑").toString())
        assertEquals(0, OperationJournal.recover(vault))
        assertTrue(OperationJournal.isBlocked(vault))
        assertTrue(journal.jsonRecords().isNotEmpty())
        assertEquals("外部新编辑", art("B").note)
        assertTrue(Purge.scan(vault, library).incomplete)
        file("B").writeText(interrupted.getValue("B.json"))
        assertEquals(1, OperationJournal.recover(vault))
        assertFalse(OperationJournal.isBlocked(vault))
        assertFalse(OperationJournal.recoveryPending(vault))
        assertEquals(2, art("B").versions.size)
    }

    @Test fun cannotUndoOlderEditOverANewerMergeAndRedoPicksFirstUndone() = runBlocking {
        put("A")
        put("B")
        OperationJournal.run(vault, "edit", "第一次改名") {
            check(ArtworkCommands.commit(vault, "A", JSONObject(file("A").readText()).put("title", "A2")))
        }
        val edit = history.single().id
        assertTrue(join().ok)
        assertNull(OperationJournal.undoIfLatest(vault, edit))
        assertNotNull(OperationJournal.undoLatest(vault))
        assertEquals("A2", art("A").title)
        assertNotNull(OperationJournal.undoIfLatest(vault, edit))
        assertEquals("A", art("A").title)
        assertEquals(edit, OperationJournal.redoLatest(vault)?.id)
        assertEquals("A2", art("A").title)
        assertNotNull(OperationJournal.redoLatest(vault))
        assertFalse(file("A").exists())
    }

    @Test fun malformedSelectionOrCorruptedThirdPartyFileStopsBeforeMutation() = runBlocking {
        put("A")
        put("B")
        assertFalse(join("A", "A").ok)
        assertFalse(mergeArts(vault, listOf("A", "B"), "not-selected").ok)
        val p = previewMerge(vault, listOf("A", "B"), "B")
        file("C").writeText("!")
        val original = snapshot()
        assertFalse(mergeArts(vault, p, MergeChoices()).ok)
        assertEquals(original, snapshot())
        assertTrue(history.isEmpty())
    }

    @Test fun deletingAnUnchangedLinkTargetAlsoExpiresItsDependentMerge() = runBlocking {
        put("A") { links("C" to "服设") }
        put("B")
        put("C")
        assertTrue(join().ok)
        assertEquals(2, history.single().changes.size)
        assertTrue(deleteArts(vault, listOf("C")).ok)
        val trash = Trash(vault)
        val entries = trash.deleted()
        val preview = trash.reclaimPreview(entries, library)
        assertEquals(1, preview.affectedSteps)
        assertEquals(1, trash.purgeConfirmed(entries, library, preview).removedRecords)
        assertTrue(history.isEmpty())
        assertNull(OperationJournal.undoLatest(vault))
    }

    @Test fun multiSourceMergeCountsOnceAndCollapsesIncomingLinksWithoutLosingOriginals() = runBlocking {
        put("A") { links("B" to "对图") }
        put("B") { links("A" to "对图") }
        put("C", 0)
        put("D") { links("A" to "稿件", "C" to "稿件") }
        val result = mergeArts(vault, listOf("C", "A", "B"), "B")
        assertTrue(result.error, result.ok)
        assertEquals(2, result.mergedIn)
        assertEquals(1, history.size)
        assertEquals("B", OperationJournal.lastTouchedArtId(vault, setOf("D", "B")))
        assertEquals(0L, art("B").priceTotal)
        assertTrue(art("B").links.isEmpty())
        assertEquals(listOf("vB", "vC", "vA"), art("B").versions.map { it.id })
        assertEquals(listOf(ArtLink("B", "稿件")), art("D").links)
        assertNotNull(OperationJournal.undoLatest(vault))
        assertEquals(listOf("A", "C"), art("D").links.map { it.targetId })
        assertEquals(listOf("A"), art("B").links.map { it.targetId })
        assertEquals(listOf("B"), art("A").links.map { it.targetId })
    }

    @Test fun stalePriceFromTheSamePreviewCannotBeUsedAfterRevision() = runBlocking {
        put("A", 10)
        put("B", 20)
        val preview = previewMerge(vault, listOf("A", "B"), "B")
        check(ArtworkCommands.commit(vault, "A", JSONObject(file("A").readText()).put("price_total", 30)))
        val newer = snapshot()
        assertFalse(mergeArts(vault, preview, MergeChoices(MergePrice.Sum)).ok)
        assertEquals(newer, snapshot())
        assertTrue(history.isEmpty())
    }
}
