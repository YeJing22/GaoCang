package com.yejing.artvault.desktop

import com.yejing.artvault.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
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

    @Test fun phoneSideLibraryArtistsSurviveDesktopEditsAndFolderMoves() = testState {
        val f = put("A", null)
        val dir = this@DesktopVaultStateTest.root
        val id = checkNotNull(com.yejing.artvault.ArtistBook.load(dir).ensure("画师"))
        f.writeText(JSONObject(f.readText()).put("kind","non_art").put("artist_id", id).toString())
        openTestVault()
        toggleStar(arts.single())
        until { arts.single().starred }
        assertEquals(id, arts.single().artistId)
        editArtAutoSave(arts.single(), ImportForm(title = "新标题", artist = "画师", note = "来自桌面",
            kind = com.yejing.artvault.ArtKind.NonArt, priceTotal = 200L))
        until { arts.single().note == "来自桌面" }
        val folder = folders.nonArtFolders.first()
        batchConvertToNonArt(arts, folder)
        until { arts.single().folderId == folder.id }
        assertEquals(id, arts.single().artistId)
        assertNull(arts.single().priceTotal)
        assertEquals("keep", JSONObject(f.readText()).getString("other"))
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
    private fun DesktopVaultState.confirm() {
        val request = checkNotNull(pendingConfirm)
        pendingConfirm = null
        request.onConfirm()
    }

    @Test fun newTabsStartAtShowcaseAndPreserveCrossScopeSelectionAndPresetFolderKind() = testState {
        put("A", 0)
        val b = put("B", null)
        val c = put("C", null)
        val dir = this@DesktopVaultStateTest.root
        val side = checkNotNull(FolderBook.load(dir).ensureNonArt("资料"))
        for (file in listOf(b, c)) file.writeText(JSONObject(file.readText())
            .put("kind", "non_art").put("folder_id", side).put("starred", file == c).toString())
        openTestVault()
        assertEquals(setOf("A", "C"), filteredArts.map { it.id }.toSet())
        selectAllVisible()
        switchScope(GalleryScope.SubLibrary)
        assertEquals(setOf("A", "C"), selectedIds)
        assertEquals(setOf("B", "C"), filteredArts.map { it.id }.toSet())
        keepVisibleSelection()
        assertEquals(setOf("C"), selectedIds)
        assertTrue(isMultiSelectLocked)
        val first = activeTab
        openNewGalleryTab()
        assertEquals(GalleryScope.Showcase, activeTab.scope)
        assertTrue(selectedIds.isEmpty())
        assertEquals(setOf("C"), first.selectedIds)
        focusFolder(side, nonArt = true)
        assertEquals(KindFilter.NonArt, filter.kind)
        saveFilterPreset("副库资料")
        val preset = filterPresets.all.single { it.name == "副库资料" }
        openGridView(DesktopNav.Starred)
        applyFilterPreset(preset)
        assertEquals(DesktopNav.Gallery, nav)
        assertEquals(setOf("B", "C"), filteredArts.map { it.id }.toSet())
        applyFilterPreset(FilterPreset("旧版", Filter(folderId = side)), openInNewTab = true)
        assertEquals(setOf("B", "C"), filteredArts.map { it.id }.toSet())
    }

    @Test fun missingPresetTermsNeverSilentlyWidenTheCurrentSelection() = testState {
        put("A", 0)
        openTestVault()
        val before = Filter(query = "原筛选")
        filter = before
        val broken = Filter(query = "A", ruleGroups = listOf(FilterRuleGroup(listOf(
            FilterRule.TagMatch(tagNames = listOf("已删除")),
            FilterRule.PriceRule(PriceRuleKind.Free),
        ))))
        applyFilterPreset(FilterPreset("失效", broken))
        assertEquals(before, filter)
        assertTrue(showAdvancedFilterDialog)
        assertEquals(broken.ruleGroups, repairingPreset?.filter?.ruleGroups)
        closeAdvancedFilter()
        assertNull(repairingPreset)
        saveFilterPreset("失效", broken)
        assertTrue(filterPresets.all.none { it.name == "失效" })
        applyFilterPreset(FilterPreset("普通条件", Filter(query = "A", folderId = "missing")))
        assertNotNull(pendingConfirm)
        assertEquals(before, filter)
        confirm()
        assertEquals("A", filter.query)
        assertNull(filter.folderId)
    }

    @Test fun batchStarsAndReferencesBypassHistoryAndViewerNavigationKeepsItsOwnOrder() = testState {
        put("A", null)
        put("B", 0)
        put("C", 99)
        openTestVault()
        val order = listOf(byId.getValue("C"), byId.getValue("A"))
        markSelection(order, reference = false, on = true)
        until { arts.count { it.starred } == 2 }
        markSelection(order, reference = true, on = true)
        until { arts.count { it.reference } == 2 }
        switchScope(GalleryScope.Reference)
        assertEquals(setOf("C", "A"), filteredArts.map { it.id }.toSet())
        openLightbox("C", order = order)
        filter = Filter(query = "does-not-match")
        assertTrue(filteredArts.isEmpty())
        navigateLightbox(1)
        assertEquals("A", lightboxArtId)
        assertEquals(0, lightboxVersionIdx)
        markSelection(order, reference = true, on = false)
        until { arts.none { it.reference } }
        assertEquals(listOf("C", "A"), lightboxArts.map { it.id })
        assertTrue(undoHistory.isEmpty())
    }

    @Test fun assignmentUsesTheRevisionsReviewedByTheUserAndSelectsOnlyFailedItems() = testState {
        val a = put("A", 90)
        val b = put("B", 10)
        openTestVault()
        selectAllVisible()
        val snapshot = arts
        b.writeText(JSONObject(b.readText()).put("rev", 2).put("price_total", 27).toString())
        applyBatchAssign(snapshot, AssignPatch(priceTotal = 0))
        until { byId["A"]?.priceTotal == 0L && byId["B"]?.priceTotal == 27L }
        assertEquals(setOf("B"), selectedIds)
        assertTrue(isMultiSelectLocked)
        assertEquals(1, undoHistory.size)
        assertEquals("keep", JSONObject(a.readText()).getString("other"))
        undoLatest()
        until { byId["A"]?.priceTotal == 90L }
        assertEquals(27L, byId["B"]?.priceTotal)
    }

    @Test fun movingMixedSelectionIntoArchiveRestoresArtworkKindAndPreservesOrdinaryPrice() = testState {
        put("A", 0)
        val b = put("B", null)
        b.writeText(JSONObject(b.readText()).put("kind", "non_art").toString())
        openTestVault()
        switchScope(GalleryScope.All)
        selectAllVisible()
        val destination = SidebarDropTarget.ArchiveFolder(null, "未分类")
        sidebarDropBounds[destination] = Rect(0f, 0f, 50f, 50f)
        draggingArtIds = selectedIds
        dragCursorInWindow = Offset(10f, 10f)
        finishInternalCardDrag()
        assertTrue(pendingConfirm?.message.orEmpty().contains("1 件副库"))
        assertFalse(byId.getValue("B").counted)
        confirm()
        until { arts.all { it.counted } && undoHistory.size == 1 }
        assertEquals(0L, byId.getValue("A").priceTotal)
        assertNull(byId.getValue("B").priceTotal)
        undoLatest()
        until { byId["B"]?.kind == ArtKind.NonArt }
        assertEquals(0L, byId.getValue("A").priceTotal)
    }

    @Test fun groupedFilesKeepAmountsDespiteDuplicatesBrokenFilesAndMissingPrice() = testState {
        fun picture(index: Int) = File(tmp.root, "work-$index.png").apply {
            org.jetbrains.skia.Surface.makeRasterN32Premul(16, 20).use { canvas ->
                canvas.canvas.clear(org.jetbrains.skia.Color.makeRGB(index * 20, 140, 120))
                canvas.makeImageSnapshot().use { image ->
                    image.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.use { writeBytes(it.bytes) }
                }
            }
        }
        val first = picture(1)
        openTestVault()
        var result: ImportResult? = null
        importGroupedFiles(listOf(
            listOf(first, picture(2)) to ImportForm(title = "两版", priceTotal = 60),
            listOf(first) to ImportForm(title = "重复", priceTotal = 900),
            listOf(File(tmp.root, "missing.png")) to ImportForm(title = "缺图", priceTotal = 123),
            listOf(picture(3)) to ImportForm(title = "免费", priceTotal = 0),
            listOf(picture(4)) to ImportForm(title = "未填写"),
        )) { result = it }
        until { result != null && arts.size == 3 }
        assertEquals(1, result?.skipped)
        assertEquals(1, result?.failed)
        val receipt = checkNotNull(pendingImportReceipt)
        assertEquals(listOf("两版", "免费", "未填写"), receipt.lines.map { it.title })
        assertEquals(2, receipt.lines.first().versions)
        assertEquals(listOf(60L, 0L, null), receipt.lines.map { it.price })
        assertEquals(60L, receipt.entered)
        assertEquals(60L, receipt.total)
        assertFalse(receipt.summary(true).contains("60"))
        assertEquals(1, receipt.unpriced)
        assertEquals(arts.map { it.id }.toSet(), selectedIds)
    }

    @Test fun confirmedTrashPurgeProtectsSharedOriginalsOldMergesAndNewArrivals() = testState {
        val a = put("A", 0)
        val b = put("B", null)
        val sha = "a".repeat(64)
        b.writeText(b.readText().replace("b".repeat(64), sha))
        val dir = this@DesktopVaultStateTest.root
        val legacy = File(dir, "meta/artworks/.trash/M.json").apply {
            parentFile.mkdirs()
            writeText(JSONObject(a.readText()).put("id", "M").put("deleted_via", "merge").toString())
        }
        openTestVault()
        deleteArtSlots(listOf("A"))
        until { arts.size == 1 && trashCount == 1 }
        val trash = Trash(dir)
        requestTrashPurge(trash.mergeSources())
        assertNull(pendingConfirm)
        val entry = trash.deleted().single()
        requestTrashPurge(listOf(entry))
        until { pendingConfirm != null }
        assertTrue(pendingConfirm!!.message.contains("共用"))
        assertTrue(entry.file.isFile)
        val arrived = File(entry.file.parentFile, "C.json").apply {
            writeText(JSONObject(entry.file.readText()).put("id", "C").toString())
        }
        confirm()
        until { !entry.file.exists() && busyText == null }
        assertTrue(legacy.exists())
        assertTrue(arrived.exists())
        assertTrue(File(dir, "blobs/aa/$sha.png").isFile)
        assertTrue(undoHistory.isEmpty())
    }
    @Test fun unrelatedEditDoesNotMoveUndatedArtworkIntoTodaysReview() = testState {
        val file = put("A", 0)
        openTestVault()
        val before = checkNotNull(byId["A"])
        assertNull(before.receivedAt)
        editArtAutoSave(before, ImportForm(title = "只改标题", priceTotal = 0, receivedAt = before.receivedAt.orEmpty()))
        until { byId["A"]?.title == "只改标题" }
        assertNull(byId["A"]?.receivedAt)
        assertFalse(JSONObject(file.readText()).has("received_at"))
        assertEquals(listOf("A"), ReviewIndex(arts).works(ReviewPeriod(undated = true)).map { it.id })
        val next = byId.getValue("A")
        editArtAutoSave(next, ImportForm(title = next.title, priceTotal = 0, receivedAt = "2026-02-04"))
        until { byId["A"]?.receivedAt == "2026-02-04" }
        assertEquals(0L, byId["A"]?.priceTotal)
        assertTrue(ReviewIndex(arts).works(ReviewPeriod(undated = true)).isEmpty())
    }
    @Test fun completingASubLibraryGapAdvancesOnlyTheOriginalSingleSelection() = testState {
        val folder = checkNotNull(FolderBook.load(this@DesktopVaultStateTest.root).ensureNonArt("资料"))
        put("A", 0)
        for (id in listOf("B", "C", "D")) {
            val f = put(id, null)
            f.writeText(JSONObject(f.readText()).put("folder_id", folder).put("kind", "non_art").toString())
        }
        openTestVault()
        switchScope(GalleryScope.SubLibrary)
        openGridView(DesktopNav.ToClean)
        filter = filter.copy(gaps = setOf(Gap.NoArtist))
        assertEquals(ArtKind.NonArt, gapScope)
        val queue = filteredArts
        assertEquals(3, queue.size)
        fun complete(a: Art) = editArtAutoSave(a, ImportForm(
            title = a.title, receivedAt = a.receivedAt.orEmpty(), folderId = a.folderId,
            kind = a.kind, artist = "画师",
        ))
        focusArtIfUnlocked(queue[0].id)
        complete(queue[0])
        until { filteredArts.size == 2 }
        assertEquals(setOf(queue[1].id), selectedIds)
        val tab = activeTab
        complete(queue[1])
        openNewGalleryTab()
        focusArtIfUnlocked("A")
        until { byId.getValue(queue[1].id).allArtistIds.isNotEmpty() }
        assertEquals(setOf("A"), selectedIds)
        assertEquals(setOf(queue[1].id), tab.selectedIds)
        selectTab(tab.id)
        focusArtIfUnlocked(queue[2].id)
        complete(queue[2])
        until { filteredArts.isEmpty() }
        assertTrue(selectedIds.isEmpty())
        openGridView(DesktopNav.Gallery)
        assertEquals(3, filteredArts.size)
        assertEquals(0L, byId.getValue("A").priceTotal)
    }
    @Test fun reorderKeepsCurrentVersionAndDeletingItOnlyTouchesTheTrash() = testState {
        val file = put("A", 0)
        val row = JSONObject(file.readText())
        val alternate = JSONObject().put("id", "alternate").put("blob", "b".repeat(64)).put("ext", "png")
            .put("label", "透明").put("future_version_key", 44)
        row.getJSONArray("versions").put(alternate)
        file.writeText(row.toString())
        openTestVault()
        val first = arts.single()
        val secondIndex = first.versions.indexOfFirst { it.id == "alternate" }
        openLightbox(first.id, secondIndex)
        val edits = first.versions.map { VerEdit(it.blob, it.label, it.id, it.id) }
        var committed = false
        saveVersions(first, edits, primaryIndex = secondIndex, hasDeletion = false) { committed = true }
        until { committed && arts.single().primary?.id == "alternate" }
        assertEquals("alternate", lightboxArt!!.versions[lightboxVersionIdx].id)
        assertEquals(1, undoHistory.size)
        assertEquals(44, JSONObject(file.readText()).getJSONArray("versions").getJSONObject(0).getInt("future_version_key"))
        val current = arts.single()
        val kept = edits.filterNot { it.id == "alternate" }
        saveVersions(current, kept, primaryIndex = 0, hasDeletion = true)
        until { arts.single().versions.size == 1 && trashCount == 1 }
        assertEquals(1, undoHistory.size)
        assertEquals(0, lightboxVersionIdx)
        assertEquals("vA", lightboxArt!!.versions[lightboxVersionIdx].id)
        val entry = Trash(checkNotNull(root)).deleted().single() as TrashEntry.Version
        assertEquals("alternate", entry.v.ver.id)
        assertEquals(44, entry.v.versionJson.getInt("future_version_key"))
    }

    @Test fun staleVersionEditorDoesNotCloseOrOverwriteTheNewRevision() = testState {
        val file = put("A", 91)
        openTestVault()
        val old = arts.single()
        val ver = checkNotNull(old.primary)
        val changed = JSONObject(file.readText()).put("rev", 12).put("title", "另一台设备").toString()
        file.writeText(changed)
        var closed = false
        saveVersions(old, listOf(VerEdit(ver.blob, "新名字", ver.id, ver.id)), 0, false) { closed = true }
        until { arts.single().revision == 12L }
        assertFalse(closed)
        assertEquals(changed, file.readText())
        assertEquals(0, trashCount)
    }
    @Test fun keyboardNavigationFollowsIdsAndProtectedSelectionsOnlyGrow() = testState {
        put("A", 2)
        put("B", 0)
        put("C", null)
        put("D", 1)
        openTestVault()
        val list = filteredArts
        moveGridSelectionByKey(1, false)
        assertEquals(list.first().id, activeTab.scroll().reveal)
        repeat(2) { moveGridSelectionByKey(1, true) }
        assertEquals(list.take(3).map { it.id }.toSet(), selectedIds)
        assertEquals(list[2].id, activeTab.scroll().reveal)
        moveGridSelectionByKey(-1, true)
        assertEquals(3, selectedIds.size)
        moveGridSelectionByKey(1, false)
        assertEquals(3, selectedIds.size)
        assertEquals(list[1].id, activeTab.scroll().reveal)
        filter = Filter(query = "B")
        assertNull(activeTab.scroll().reveal)
        assertEquals(3, selectedIds.size)
    }
}
