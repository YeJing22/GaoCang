package com.yejing.artvault.desktop

import com.yejing.artvault.ExternalOrder
import com.yejing.artvault.ImportForm
import com.yejing.artvault.MergeChoices
import com.yejing.artvault.MergePrice
import com.yejing.artvault.OperationJournal
import com.yejing.artvault.previewMerge
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 使用独立的偏好、缓存与日志目录，走桌面窗口实际调用的状态层。 */
class DesktopVaultStateTest {
    @get:Rule val tmp = TemporaryFolder()
    private val data by lazy { tmp.newFolder("desktop") }
    private val root by lazy { vault("one") }
    private val errors = mutableListOf<Throwable>()

    private fun vault(name: String) = tmp.newFolder(name).apply { File(this, "meta/artworks").mkdirs() }

    private fun put(id: String, price: Long?, dir: File = root): File {
        val hash = id.lowercase().repeat(64)
        File(dir, "blobs/${hash.take(2)}/$hash.png").apply { parentFile.mkdirs(); writeText(hash) }
        return File(dir, "meta/artworks/$id.json").apply {
            writeText("""{"id":"$id","rev":1,"title":"$id","price_total":$price,"other":"keep","versions":[{"id":"v$id","blob":"$hash","ext":"png","is_primary":true}]}""")
        }
    }

    private fun journal(dir: File) = File(data, "${dir.name}/local")
    private fun testState(block: suspend DesktopVaultState.() -> Unit) = runBlocking<Unit> {
        val original = OperationJournal.journalRootResolver
        val tasks = SupervisorJob()
        val ctx = Dispatchers.Main + tasks + CoroutineExceptionHandler { _, t -> errors += t }
        try {
            withContext(Dispatchers.Main) {
                val state = DesktopVaultState(
                    DesktopPrefs(File(data, "prefs.json")), CoroutineScope(ctx),
                    cacheDirFor = { File(data, "${it.name}/cache") }, journalDirFor = ::journal,
                )
                state.block()
                errors.firstOrNull()?.let { throw it }
            }
        } finally {
            tasks.cancelAndJoin()
            OperationJournal.journalRootResolver = original
        }
    }

    private suspend fun until(condition: () -> Boolean) {
        withTimeout(10_000L) {
            while (!condition()) {
                errors.firstOrNull()?.let { throw it }
                delay(10)
            }
        }
    }

    private suspend fun DesktopVaultState.openTestVault() {
        openVault(this@DesktopVaultStateTest.root)
        until { lib != null && busyText == null }
    }

    @Test fun recoveryFailureDetachesOldStateAndStopsSystemFolderMigration() = testState {
        put("A", 0)
        openTestVault()
        val broken = vault("broken")
        val wal = File(journal(broken), "journal/failed.json").apply { parentFile.mkdirs(); writeText("{broken") }
        showDeleteConfirmFor = listOf("A")
        openVault(broken)
        until { busyText == null }
        assertTrue(OperationJournal.isBlocked(broken))
        assertEquals("{broken", wal.readText())
        assertFalse(File(broken, "meta/folders.json").exists())
        assertNull(root)
        assertNull(lib)
        assertTrue(arts.isEmpty())
        assertNull(showDeleteConfirmFor)
        assertTrue(toastText.orEmpty().contains("恢复"))
    }

    @Test fun desktopMergeUndoAndRedoAreOneRecordAndNeverUseTheTrash() = testState {
        val a = put("A", 0)
        val b = put("B", 45)
        openTestVault()
        requestMerge(listOf("A", "B"), "B")
        val request = checkNotNull(mergeRequest)
        val plan = previewMerge(checkNotNull(root), request.ids, request.primary)
        mergeSelectedArts(plan, MergeChoices(MergePrice.Sum))
        until { arts.size == 1 && undoHistory.size == 1 }
        assertEquals("B", arts.single().id)
        assertEquals(45L, arts.single().priceTotal)
        assertEquals(2, arts.single().versions.size)
        assertFalse(a.exists())
        assertEquals(0, trashCount)
        undoLatest()
        until { arts.size == 2 && !undoHistory.single().done }
        assertEquals(0L, arts.single { it.id == "A" }.priceTotal)
        assertEquals("keep", JSONObject(a.readText()).getString("other"))
        redoLatest()
        until { arts.size == 1 && undoHistory.single().done }
        assertEquals(0, trashCount)
        assertFalse(a.exists())
        assertEquals("keep", JSONObject(b.readText()).getString("other"))
    }

    @Test fun staleSecondOrderItemRollsBackFirstAndDoesNotMarkOrderPaid() = testState {
        val a = put("A", 0)
        val b = put("B", null)
        val initial = a.readText()
        openTestVault()
        val pair = arts.sortedBy { it.id }
        b.writeText(JSONObject(b.readText()).put("title", "external").toString())
        val revision = dataRevision
        var saved = false
        pairExternalOrderToArts(
            ExternalOrder("order", "paired", "artist", priceTotal = 20L), pair, splitEvenly = true,
        ) { saved = true }
        until { dataRevision > revision }
        assertFalse(saved)
        assertTrue("order" !in matchedOrderIds)
        assertTrue(undoHistory.isEmpty())
        assertTrue(artists.all.isEmpty())
        assertEquals(initial, a.readText())
        assertEquals("external", arts.single { it.id == "B" }.title)
        assertNull(arts.single { it.id == "B" }.priceTotal)
    }

    @Test fun rejectedEntityEditPreservesInputAndReloadsExternalChanges() = testState {
        openTestVault()
        val tagsFile = File(checkNotNull(root), "meta/tags.json")
        tagsFile.writeText("""{"tags":[{"id":"T","name":"external"}]}""")
        var dismissed = false
        val revision = dataRevision
        runEntityAction("新建标签", onSuccess = { dismissed = true }) { tags.ensure("new") }
        until { dataRevision > revision }
        assertFalse(dismissed)
        assertEquals(listOf("external"), tags.all.map { it.name })
        assertTrue(undoHistory.isEmpty())
    }

    @Test fun staleInspectorFormCannotHideAnExternalEdit() = testState {
        val file = put("A", 0)
        openTestVault()
        val old = arts.single()
        val revision = dataRevision
        file.writeText(JSONObject(file.readText()).put("note", "other device").toString())
        editArtAutoSave(old, ImportForm(title = "local"))
        until { dataRevision > revision }
        assertEquals("other device", arts.single().note)
        assertEquals("A", arts.single().title)
        assertEquals(0L, arts.single().priceTotal)
        assertTrue(undoHistory.isEmpty())
        assertEquals(0L, lastAutoSaveAt)
    }

    @Test fun switchingVaultDuringWriteCannotRedirectACommand() = testState {
        openTestVault()
        val second = vault("two")
        put("B", 5, second)
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        var committed = false
        runEntityAction("新建标签", onSuccess = { committed = true }) {
            entered.complete(Unit)
            resume.await()
            tags.ensure("first")
        }
        withTimeout(5_000L) { entered.await() }
        openVault(second)
        assertEquals(this@DesktopVaultStateTest.root, root)
        resume.complete(Unit)
        until { committed && undoHistory.size == 1 }
        assertFalse(File(second, "meta/tags.json").exists())
        openVault(second)
        until { lib != null && busyText == null }
        assertTrue(tags.all.isEmpty())
        assertEquals("B", arts.single().id)
        assertTrue(undoHistory.isEmpty())
    }
}
