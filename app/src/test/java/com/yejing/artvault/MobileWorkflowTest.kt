package com.yejing.artvault

import com.yejing.artvault.browse.BrowseRow
import com.yejing.artvault.browse.SelectionState
import com.yejing.artvault.browse.buildBrowseRows
import com.yejing.artvault.browse.buildMonths
import com.yejing.artvault.browse.effectiveSelectionMode
import com.yejing.artvault.browse.preview
import com.yejing.artvault.browse.toggleAllGaps
import com.yejing.artvault.browse.toggleFolderIncludeExclude
import com.yejing.artvault.browse.toggleIncludeExclude
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MobileWorkflowTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun json(id: String) = """{"id":"$id","rev":4,"keep":123,"versions":[{"id":"one","blob":"a"},{"id":"two","blob":"b","is_primary":true}]}"""
    private fun art(id: String) = parseArt(json(id))!!

    @Test fun partialGapSelectionTogglesAllThenNone() {
        val all = toggleAllGaps(setOf(Gap.NoPrice))
        assertEquals(Gap.entries.toSet(), all)
        assertTrue(toggleAllGaps(all).isEmpty())
        assertEquals(all, toggleAllGaps(emptySet()))
        val items = listOf(art("a"), art("b").copy(kind = ArtKind.NonArt))
        assertEquals(1, items.gapCount(all))
    }

    @Test fun inlineTagsRequireExplicitClear() {
        for (mode in listOf(FieldMode.Add, FieldMode.Remove, FieldMode.Replace)) {
            assertTrue(AssignPatch(tagMode = effectiveSelectionMode(mode, emptyList())).isEmpty)
            assertEquals(mode, effectiveSelectionMode(mode, listOf("标签")))
        }
        assertEquals(FieldMode.Clear, effectiveSelectionMode(FieldMode.Clear, emptyList()))
    }

    @Test fun inlineRoleEditorRequiresExplicitClear() {
        for (mode in listOf(FieldMode.Add, FieldMode.Remove, FieldMode.Replace)) {
            val untouched = AssignPatch(roleMode = effectiveSelectionMode(mode, emptySet()))
            assertTrue(untouched.isEmpty)
            assertEquals(mode, effectiveSelectionMode(mode, setOf("role")))
        }
        assertEquals(FieldMode.Clear, effectiveSelectionMode(FieldMode.Clear, emptySet()))
    }

    @Test fun rolePickerSearchAndRemovalRespectStableIds() {
        val worlds = listOf(World("a", "春"), World("b", "秋"))
        val roles = listOf(Role("1", "青禾", "a"), Role("2", "青禾", "b"), Role("3", "叶", null))
        assertEquals(setOf("a", "b"), roleGroups(roles, worlds, null, "青禾").keys)
        assertEquals(listOf(roles[1]), roleGroups(roles, worlds, null, "秋")["b"])
        assertEquals(listOf(roles[2]), roleGroups(roles, worlds, null, "未归入")[null])
        assertEquals(listOf(roles[0]), roleGroups(roles, worlds, setOf("1"), "青禾").values.flatten())
        assertTrue(roleGroups(roles, worlds, emptySet(), "").isEmpty())
    }

    @Test fun batchPreviewKeepsOtherFieldsWhenOnlyChangingRoles() {
        val targets = listOf(art("a").copy(roleIds = listOf("one"), worldId = "world"), art("b"))
        val artists = ArtistBook.load(null)
        val tags = TagBook.load(null)
        val remove = AssignPatch(roleMode = FieldMode.Remove, roleIds = listOf("one"))
        assertEquals(listOf(targets.first()), remove.preview(targets, artists, tags).overwrites)
        assertEquals(1, remove.copy(roleMode = FieldMode.Add).preview(targets, artists, tags).additions)
        assertEquals(0, remove.copy(roleMode = FieldMode.Skip).preview(targets, artists, tags).changes)
        assertEquals(1, AssignPatch(worldId = "").preview(targets, artists, tags).changes)
    }

    @Test fun orderSurvivesRefreshAndRemoval() {
        val source = ResultSession(listOf("D", "A", "F"))
        val items = listOf(art("A").copy(title = "edited"), art("D"), art("E"))
        val result = source.resolve(items)
        assertEquals(listOf("D", "A"), result.map { it.id })
        assertEquals("edited", result.last().title)
    }

    @Test fun exportUsesIdentityAfterReorder() {
        val a = art("A")
        val session = DetailSession()
        assertEquals("two", session.current(a)?.versionId)
        session.versions[a.id] = "one"
        val target = session.current(a)!!
        assertEquals(1, target.indexIn(a.copy(versions = a.versions.reversed())))
        assertEquals(-1, target.indexIn(a.copy(versions = a.versions.drop(1))))
        assertEquals(-1, target.indexIn(art("B")))
    }

    @Test fun previewRecognizesClearAndZeroWithoutCreatingTags() {
        val artists = ArtistBook.load(null)
        val tags = TagBook.load(null)
        val items = listOf(art("a"), art("b").copy(priceTotal = 0), art("c").copy(priceTotal = 1, folderId = "f"))
        val price = AssignPatch(priceTotal = 0).preview(items, artists, tags)
        assertEquals(1, price.additions)
        assertEquals(1, price.unchanged)
        assertEquals(listOf(items.last()), price.overwrites)
        assertEquals(1, AssignPatch(folderId = "").preview(items, artists, tags).changes)
        assertEquals(3, AssignPatch(tagMode = FieldMode.Add, tags = listOf("new")).preview(items, artists, tags).changes)
        assertTrue(tags.all.isEmpty())
    }

    @Test fun queueKeepsMultipleGapsAndSkipsCompletedItems() {
        val gaps = setOf(Gap.NoArtist, Gap.NoPrice)
        val a = art("a")
        val b = art("b").copy(selfMade = true)
        val c = art("c").copy(priceTotal = 0, selfMade = true)
        assertEquals(listOf(Gap.NoArtist, Gap.NoPrice), a.pendingGaps(gaps))
        assertEquals(listOf(Gap.NoPrice), b.pendingGaps(gaps))
        assertTrue(c.pendingGaps(gaps).isEmpty())
        assertTrue(a.copy(kind = ArtKind.NonArt).pendingGaps(gaps).isEmpty())
        val queue = GapQueue(listOf(a, b))
        val partial = a.copy(selfMade = true)
        assertEquals("a", queue.refresh("a", setOf(partial.id, b.id)))
        assertEquals("b", queue.refresh("a", setOf(b.id)))
        assertNull(queue.refresh("b", emptySet()))
        assertTrue(queue.hadMatches)
        assertFalse(GapQueue(emptyList()).hadMatches)
    }

    @Test fun queueUsesOldNeighboursWhenSeveralItemsDisappear() {
        val (a, b, c, d) = listOf("a", "b", "c", "d").map(::art)
        val queue = GapQueue(listOf(a, b, c, d))
        assertEquals("d", queue.refresh("b", setOf(a.id, d.id)))
        assertEquals("a", queue.refresh("d", setOf(a.id)))
        assertNull(queue.refresh("unrelated", setOf(a.id)))
    }

    @Test fun completingThirdItemResolvesBeforePagerReceivesNewList() {
        val queue = GapQueue(listOf("a", "b", "c", "d", "e").map(::art))
        val remaining = linkedSetOf("a", "b", "d", "e")
        val visible = queue.detailAfter("c", remaining)
        assertEquals("d", visible)
        assertEquals(2, remaining.indexOf(visible))
        assertEquals(visible, queue.refresh("c", remaining))
        assertEquals("d", queue.detailAfter(visible, remaining))
        assertEquals("e", queue.detailAfter("d", setOf("a", "b", "e")))
        assertEquals("b", queue.detailAfter("e", setOf("a", "b")))
        assertEquals("linked", queue.detailAfter("linked", remaining))
        assertNull(queue.detailAfter("d", emptySet()))
    }

    @Test fun versionGapFlagsAmbiguousNamesWithoutSelectingAVersion() {
        val a = art("a")
        val first = a.versions.first().copy(label = "透明底")
        val second = a.versions.last().copy(label = "带背景")
        assertFalse(a.copy(versions = listOf(first, second)).matchesGap(Gap.NoVerLabel))
        for (label in listOf("版本 2", "", "透明底 2")) {
            val ambiguous = second.copy(label = label)
            val result = a.copy(versions = listOf(first, ambiguous))
            assertTrue(result.matchesGap(Gap.NoVerLabel))
            assertFalse(a.copy(versions = listOf(ambiguous)).matchesGap(Gap.NoVerLabel))
        }
    }

    @Test fun retryScopeUsesOnlyLatestReadableUnsuccessfulIds() {
        val targets = listOf("ok", "conflict", "missing", "failed").map(::art)
        val fresh = targets[1].copy(revision = 7, title = "changed")
        val review = BatchRefresh(tmp.root, targets, setOf("ok")).review(
            listOf(targets.last(), art("other"), fresh, targets.first()))
        assertEquals(listOf(fresh, targets.last()), review.remaining)
        assertEquals(1, review.conflicts)
        assertEquals(1, review.missing)
        assertFalse(review.kindChanged)
        assertTrue(BatchRefresh(tmp.root, targets, emptySet()).review(
            listOf(fresh.copy(kind = ArtKind.NonArt))).kindChanged)
    }

    @Test fun confirmedRetryWritesOnlyTheConflictAndChecksRevisionAgain() = runBlocking {
        val root = tmp.newFolder()
        val dir = File(root, "meta/artworks").apply { mkdirs() }
        val targets = List(3) { art(newId()) }
        fun file(a: Art) = File(dir, "${a.id}.json")
        targets.forEach { file(it).writeText(json(it.id)) }
        val conflict = targets[1]
        fun externalChange(rev: Long) {
            file(conflict).writeText(JSONObject(json(conflict.id)).put("rev", rev).put("title", "手机外修改").toString())
        }
        suspend fun attempt(items: List<Art>): BatchReview {
            val success = mutableSetOf<String>()
            ArtworkCommands.assignReviewed(root, items.map { it.id }, AssignPatch(priceTotal = 0),
                ArtistBook.load(root), TagBook.load(root), null, items.associate { it.id to it.revision },
                { success.add(it) })
            return BatchRefresh(root, items, success).review(targets.map { parseArt(file(it).readText())!! })
        }
        externalChange(5)
        val first = attempt(targets)
        assertEquals(listOf(conflict.id), first.remaining.map { it.id })
        assertEquals(5L, first.remaining.single().revision)
        externalChange(6)
        val second = attempt(first.remaining)
        assertEquals(1, second.conflicts)
        assertTrue(attempt(second.remaining).remaining.isEmpty())
        assertEquals(listOf(5L, 7L, 5L), targets.map { parseArt(file(it).readText())!!.revision })
        assertEquals("手机外修改", parseArt(file(conflict).readText())!!.title)
    }

    @Test fun gridRestoresAnchorAndKeepsOriginalBrowsingOrder() {
        val grid = GridSession()
        val items = listOf(art("a"), art("b"), art("c"))
        grid.open(items, "c", 1, 42)
        val sorted = listOf(items[1], items[2], items[0])
        assertEquals(items, grid.resolve(sorted))
        assertEquals(0 to 42, grid.returnPosition(sorted))
        grid.visit("a")
        assertEquals(2 to 0, grid.returnPosition(sorted))
        assertEquals(0 to 0, grid.returnPosition(sorted.take(2)))
        grid.finish()
        assertNull(grid.returnPosition(items))
    }

    @Test fun gridSessionsKeepVersionsAndOffsetsLocal() {
        val role = GridSession()
        val artist = GridSession()
        role.detail.versions["a"] = "one"
        role.detail.scrolls["a"] = 120
        assertEquals("two", artist.detail.current(art("a"))?.versionId)
        assertNull(artist.detail.scrolls["a"])
        role.open(listOf(art("a")), "a", 0, 0)
        assertTrue(role.detail.versions.isEmpty())
        assertTrue(role.detail.scrolls.isEmpty())
    }

    @Test fun exportKeepsVersionIdentityEvenWithSharedBlob() {
        val a = art("a")
        val same = a.copy(versions = a.versions.map { it.copy(blob = "a") })
        val selection = ExportSelection(same, listOf("two", "one"))
        assertEquals(listOf("two", "one"), selection.resolve(same.copy(versions = same.versions.reversed()))?.map { it.id })
        assertNull(selection.resolve(a))
        assertNull(selection.resolve(null))
        assertNull(selection.resolve(same.copy(versions = same.versions.take(1))))
        assertNull(selection.copy(ids = listOf("one", "one")).resolve(same))
        assertNull(selection.copy(ids = emptyList()).resolve(same))
        assertNull(selection.copy(ids = listOf("one"), whole = true).resolve(same))
    }

    @Test fun exportScopeMatchesEntryPoint() {
        val folders = FolderBook.load(null)
        val a = art("a")
        val detail = ExportOptions("detail", listOf(a), folders, currentId = "one")
        assertEquals(listOf("one"), detail.temporary(false).selections.single().ids)
        assertEquals(2, detail.temporary(true).count)
        val batch = ExportOptions("batch", listOf(a, art("b")), folders)
        assertEquals(listOf("two", "two"), batch.temporary.selections.flatMap { it.ids })
        assertEquals(4, batch.archive.count)
        val picked = ExportOptions("selected", listOf(a), folders, selectedIds = listOf("one"))
        assertFalse(picked.allowAll)
        assertEquals(picked.archive.selections, picked.temporary(true).selections)
    }

    private val stored = listOf("a", "b", "c").map { StoredBlob(it.repeat(64), "png", 20, 20, false, "$it.png") }

    @Test fun receiptOnlyCountsSuccessfulFormsWithoutRepricingOtherWorks() {
        val root = tmp.newFolder()
        val artists = ArtistBook.load(root)
        val entries = stored.zip(listOf(525L, 300L, 1L)) { blob, price ->
            listOf(blob) to ImportForm(priceTotal = price)
        }
        val saved = commitPerWorkForms(root, entries, artists, TagBook.load(root), setOf(stored.first().sha)) { it }
        val receipt = ImportReceipt.load(root, saved.result, saved.entered, artists)
        assertEquals(listOf(300L, 1L), receipt.lines.map { it.price })
        assertEquals(301L, saved.entered)
        assertEquals(301L, receipt.total)
        assertFalse(receipt.mismatch)
        assertFalse(receipt.summary(true).contains("301"))
        assertTrue(ImportReceipt.load(root, saved.result, 300, artists).mismatch)
        assertEquals(2, ImportReceipt.load(tmp.newFolder(), saved.result, 301, artists).unread)
    }

    @Test fun receiptExcludesUnpricedWorksAndNonArtFromEnteredAmount() {
        val root = tmp.newFolder()
        val artists = ArtistBook.load(root)
        val entries = listOf(
            stored.take(1) to ImportForm(priceTotal = null),
            stored.drop(1) to ImportForm(kind = ArtKind.NonArt, priceTotal = 9),
        )
        val saved = commitPerWorkForms(root, entries, artists, TagBook.load(root), emptySet()) { it }
        val receipt = ImportReceipt.load(root, saved.result, saved.entered, artists)
        assertEquals(2, saved.result.done)
        assertNull(saved.entered)
        assertNull(receipt.total)
        assertEquals(1, receipt.unpriced)
        assertFalse(receipt.warning)
    }

    @Test fun receiptCountsVersionSetOnceWithArtistShares() {
        val root = tmp.newFolder()
        val artists = ArtistBook.load(root)
        val form = ImportForm(priceTotal = 301, artists = listOf("A", "B"), artistPrices = mapOf("A" to 200L, "B" to 101L))
        val saved = commitPerWorkForms(root, listOf(stored to form), artists, TagBook.load(root), emptySet()) { it }
        val receipt = ImportReceipt.load(root, saved.result, saved.entered, artists)
        assertEquals(301L, receipt.total)
        assertEquals(3, receipt.lines.single().versions)
        assertEquals(listOf(200L, 101L), receipt.lines.single().shares.map { it.second })
        assertFalse(receipt.warning)
    }

    @Test fun receiptDistinguishesFreeFromUnpriced() {
        for (price in listOf(0L, null)) {
            val root = tmp.newFolder()
            val artists = ArtistBook.load(root)
            val saved = commitPerWorkForms(
                root, listOf(stored.take(1) to ImportForm(priceTotal = price)), artists, TagBook.load(root), emptySet(),
            ) { it }
            assertEquals(price, saved.entered)
            val receipt = ImportReceipt.load(root, saved.result, saved.entered, artists)
            assertEquals(price, receipt.total)
            assertEquals(if (price == null) 1 else 0, receipt.unpriced)
        }
    }

    @Test fun conflictsDoNotOverwriteAndSuccessIdsAreExact() = runBlocking {
        for (count in listOf(3, 12)) {
            val root = tmp.newFolder()
            val dir = File(root, "meta/artworks").apply { mkdirs() }
            val ids = (1..count).map { newId() }
            ids.forEach { File(dir, "$it.json").writeText(json(it)) }
            val success = ConcurrentHashMap.newKeySet<String>()
            val n = ArtworkCommands.assignReviewed(root, ids, AssignPatch(priceTotal = 0),
                ArtistBook.load(root), TagBook.load(root), null,
                ids.associateWith { if (it == ids.first()) 3L else 4L }, { success.add(it) })
            assertEquals(count - 1, n)
            assertEquals(ids.drop(1).toSet(), success)
            assertEquals(json(ids.first()), File(dir, "${ids.first()}.json").readText())
            val updated = JSONObject(File(dir, "${ids.last()}.json").readText())
            assertEquals(123, updated.getInt("keep"))
            assertEquals(0, updated.getInt("price_total"))
            assertEquals(5, updated.getInt("rev"))
        }
    }

    private fun artWithVersions(id: String, count: Int): Art {
        val base = art(id)
        val vers = (1..count).map { i ->
            base.versions.first().copy(id = "$id-v$i", label = "版$i", isPrimary = i == 1)
        }
        return base.copy(versions = vers)
    }

    @Test fun expandedMultiSelectCountsArtworksAndVersions() {
        val a = artWithVersions("A", 3)
        val b = artWithVersions("B", 2)
        val sel = SelectionState()
        sel.active = true
        sel.toggle(a)
        assertEquals(1, sel.count)
        assertEquals(3, sel.versionCount)
        sel.setAll(listOf(a, b))
        assertEquals(2, sel.count)
        assertEquals(5, sel.versionCount)
        assertEquals(setOf("A", "B"), sel.items.map { it.id }.toSet())
        sel.clear()
        assertFalse(sel.active)
        assertEquals(0, sel.count)
        assertEquals(0, sel.versionCount)
    }

    @Test fun dragAcrossExpandedVersionSlotsDeduplicatesAndShrinksSafely() {
        val a = artWithVersions("A", 3)
        val b = artWithVersions("B", 2)
        val slots = listOf(a, a, a, b, b, b)
        val artAt: (Int) -> Art? = { slots.getOrNull(it) }
        val sel = SelectionState()

        sel.beginDrag(0, artAt)
        sel.dragTo(2, artAt)
        assertEquals(1, sel.count)
        assertEquals(3, sel.versionCount)

        sel.dragTo(4, artAt)
        assertEquals(2, sel.count)
        assertEquals(5, sel.versionCount)

        // 往回拖但仍在 B 的占位槽内，B 必须保持选中
        sel.dragTo(3, artAt)
        assertEquals(2, sel.count)
        assertEquals(5, sel.versionCount)

        // 完全离开 B、仍在 A 的占位槽内，仅取消 B
        sel.dragTo(1, artAt)
        assertEquals(1, sel.count)
        assertEquals(3, sel.versionCount)
        assertEquals(listOf("A"), sel.items.map { it.id })
        sel.endDrag()
    }

    @Test fun folderBatchReceiptListsOnlyCreatedIdsAndReturnsNullOnZeroSuccess() {
        val root = tmp.newFolder()
        val dir = File(root, "meta/artworks").apply { mkdirs() }
        val artists = ArtistBook.load(root)
        val id1 = newId()
        val id2 = newId()
        File(dir, "$id1.json").writeText(json(id1))
        File(dir, "$id2.json").writeText(json(id2))

        val partial = FolderBatchResult(
            done = 2,
            skipped = 1,
            failed = 0,
            cancelled = true,
            createdIds = listOf(id1, id2),
        )
        val receipt = ImportReceipt.fromFolderBatch(root, partial, artists)
        assertNotNull(receipt)
        assertEquals(listOf(id1, id2), receipt!!.lines.map { it.id })
        assertEquals(2, receipt.result.done)

        val zero = FolderBatchResult(
            done = 0,
            skipped = 3,
            failed = 0,
            cancelled = false,
            createdIds = emptyList(),
        )
        assertNull(ImportReceipt.fromFolderBatch(root, zero, artists))
    }

    @Test fun filterIncludeExcludeModesStayMutuallyExclusive() {
        val (inc1, exc1) = toggleIncludeExclude("r1", includeMode = true, emptySet(), emptySet())
        assertEquals(setOf("r1"), inc1)
        assertTrue(exc1.isEmpty())

        // 切换到排除模式勾选同一项：自动从包含移除并进入排除
        val (inc2, exc2) = toggleIncludeExclude("r1", includeMode = false, inc1, exc1)
        assertTrue(inc2.isEmpty())
        assertEquals(setOf("r1"), exc2)

        // 再切回包含模式勾选同一项：自动从排除移除并回到包含
        val (inc3, exc3) = toggleIncludeExclude("r1", includeMode = true, inc2, exc2)
        assertEquals(setOf("r1"), inc3)
        assertTrue(exc3.isEmpty())

        // 归档文件夹：单选包含 + 多选排除互斥
        val (fInc1, fExc1) = toggleFolderIncludeExclude("f1", includeMode = true, null, emptySet())
        assertEquals("f1", fInc1)
        val (fInc2, fExc2) = toggleFolderIncludeExclude("f1", includeMode = false, fInc1, fExc1)
        assertNull(fInc2)
        assertEquals(setOf("f1"), fExc2)
        val (fInc3, fExc3) = toggleFolderIncludeExclude("f2", includeMode = false, fInc2, fExc2)
        assertNull(fInc3)
        assertEquals(setOf("f1", "f2"), fExc3)
        val (fInc4, fExc4) = toggleFolderIncludeExclude("f1", includeMode = true, fInc3, fExc3)
        assertEquals("f1", fInc4)
        assertEquals(setOf("f2"), fExc4)
    }

    @Test fun searchToEditAndReturnPreservesOrderAndAnchorRow() {
        val root = tmp.newFolder()
        val dir = File(root, "meta/artworks").apply { mkdirs() }
        val tax = Taxonomy(null)
        val ids = listOf(newId(), newId(), newId())
        val initialArts = listOf(
            JSONObject(json(ids[0])).put("title", "青禾立绘").put("received_at", "2026-11-10").put("price_total", 300),
            JSONObject(json(ids[1])).put("title", "白露半身").put("received_at", "2026-11-08").put("price_total", 200),
            JSONObject(json(ids[2])).put("title", "青禾双人").put("received_at", "2026-11-05").put("price_total", 500),
        )
        ids.forEachIndexed { idx, id -> File(dir, "$id.json").writeText(initialArts[idx].toString()) }

        // 1. 搜索筛选出包含「青禾」的两件并冻结浏览顺序
        val loaded0 = ids.map { readSavedArt(root, it)!! }
        val names = VaultNames(ArtistBook.load(root), TagBook.load(root))
        val searchResults = Filter(query = "青禾").apply(loaded0, names, tax)
        assertEquals(listOf(ids[0], ids[2]), searchResults.map { it.id })

        val session = ResultSession(searchResults.map { it.id }, entryId = ids[0])
        val grid = GridSession()
        grid.open(searchResults, ids[0], first = 0, scroll = 0)

        // 2. 详情页翻到第二件并真实写盘编辑（修改标题与 0 元价格）
        grid.visit(ids[2])
        val targetJson = JSONObject(File(dir, "${ids[2]}.json").readText())
            .put("title", "青禾双人-已编辑")
            .put("price_total", 0)
        assertTrue(ArtworkCommands.commit(root, ids[2], targetJson, tax))

        // 3. 返回后按冻结顺序重读实体，并能正确定位到编辑后的那件
        val reloaded = ids.map { readSavedArt(root, it)!! }
        val resolved = session.resolve(reloaded)
        assertEquals(listOf(ids[0], ids[2]), resolved.map { it.id })
        assertEquals("青禾双人-已编辑", resolved.last().title)
        assertEquals(0L, resolved.last().priceTotal)

        val ret = grid.returnPosition(resolved)
        assertEquals(1 to 0, ret)
        val rows = buildBrowseRows(buildMonths(resolved), expandVersions = false, columns = 2)
        assertTrue(rows.single().containsArt(ids[2]))
    }

    @Test fun expandedBrowseRowsKeepMonthTotalsAndSingleMultiMix() {
        val single1 = artWithVersions("s1", 1).copy(receivedAt = "2026-12-10", priceTotal = 0)
        val multi = artWithVersions("m1", 3).copy(receivedAt = "2026-12-09", priceTotal = null)
        val single2 = artWithVersions("s2", 1).copy(receivedAt = "2026-12-08", priceTotal = null)
        val unpricedMonth = artWithVersions("u1", 1).copy(receivedAt = "2026-11-01", priceTotal = null)

        val months = buildMonths(listOf(single1, multi, single2, unpricedMonth))
        assertEquals(2, months.size)
        // 0 元是有效价格，该月合计应为 0L；全月未填价应为 null
        assertEquals(0L, months[0].spend)
        assertNull(months[1].spend)

        val rows = buildBrowseRows(months, expandVersions = true, columns = 3)
        assertEquals(4, rows.size)
        assertTrue(rows[0] is BrowseRow.ArtGridRow && rows[0].isMonthFirst && rows[0].containsArt("s1"))
        assertTrue(rows[1] is BrowseRow.ExpandedArtGroup && !rows[1].isMonthFirst && rows[1].containsArt("m1"))
        assertTrue(rows[2] is BrowseRow.ArtGridRow && !rows[2].isMonthFirst && rows[2].containsArt("s2"))
        assertTrue(rows[3] is BrowseRow.ArtGridRow && rows[3].isMonthFirst && rows[3].containsArt("u1"))
    }

    @Test fun exportPlanRejectsDisappearedOrMutatedTargetBeforeCommit() {
        val root = tmp.newFolder()
        val dir = File(root, "meta/artworks").apply { mkdirs() }
        val id = newId()
        val file = File(dir, "$id.json")
        file.writeText(json(id))

        val snapshot = readSavedArt(root, id)!!
        val wholeSel = ExportSelection(snapshot, snapshot.versions.map { it.id }, whole = true)
        assertEquals(2, wholeSel.resolve(readSavedArt(root, id))?.size)

        // 原图 blob 被替换时拒绝
        val mutatedBlob = JSONObject(json(id)).apply {
            getJSONArray("versions").getJSONObject(0).put("blob", "replaced_sha")
        }
        file.writeText(mutatedBlob.toString())
        assertNull(wholeSel.resolve(readSavedArt(root, id)))

        // 目标文件被删除消失时拒绝
        assertTrue(file.delete())
        assertNull(readSavedArt(root, id))
        assertNull(wholeSel.resolve(readSavedArt(root, id)))
    }

    @Test fun quarantineTracksOriginAndSupportsRestoreToOriginalOrNewArt() = runBlocking {
        val root = tmp.newFolder()
        val artDir = File(root, "meta/artworks").apply { mkdirs() }
        val sha1 = "a1".repeat(32)
        val sha2 = "b2".repeat(32)
        val blob1 = File(root, "blobs/a1/$sha1.png").apply { parentFile?.mkdirs(); writeBytes(ByteArray(32) { 1 }) }
        val blob2 = File(root, "blobs/b2/$sha2.png").apply { parentFile?.mkdirs(); writeBytes(ByteArray(24) { 2 }) }
        val artId = newId()
        // 槽位初始有两个版本，删除版本 2 进回收站，再永久删除回收站条目 -> 产生溯源线索
        val ver2Obj = JSONObject().put("id", "v2").put("blob", sha2).put("label", "草稿").put("ext", "png").put("w", 800).put("h", 600)
        val artJson = JSONObject()
            .put("id", artId)
            .put("title", "青岚立绘")
            .put("versions", org.json.JSONArray().put(JSONObject().put("id", "v1").put("blob", sha1).put("ext", "png").put("is_primary", true)))
        File(artDir, "$artId.json").writeText(artJson.toString())

        val verTrashDir = File(root, "meta/artworks/.trash/versions").apply { mkdirs() }
        val verTrashFile = File(verTrashDir, "v2.json")
        verTrashFile.writeText(
            JSONObject()
                .put("type", "version")
                .put("art_id", artId)
                .put("art_title", "青岚立绘")
                .put("version", ver2Obj)
                .toString(),
        )
        assertEquals(1, Trash(root).purgeAll())

        val lib = Library(File(root, "meta/artworks"), File(root, "thumbs"), File(root, "blobs"), demo = false)
        val report = Purge.scan(root, lib)
        assertEquals(listOf(blob2), report.orphanBlobs)
        assertEquals(1, Purge.isolate(root, report).succeeded)
        assertFalse(blob2.exists())

        // 隔离区列表能读出原槽位标题、版本名、原因，并识别原槽位仍在库里
        val qItems = Purge.listQuarantine(root)
        assertEquals(1, qItems.size)
        val item = qItems.single()
        assertEquals(sha2, item.sha)
        assertEquals("青岚立绘", item.hint?.artTitle)
        assertEquals("草稿", item.hint?.versionLabel)
        assertEquals("青岚立绘", item.originalArtTitleNow)

        // 挂回原槽位：原图回到 blobs/，且原稿件版本数恢复为 2
        assertTrue(Purge.restoreToOriginalArt(root, item))
        assertTrue(blob2.isFile)
        assertTrue(Purge.listQuarantine(root).isEmpty())
        val restoredArt = readSavedArt(root, artId)!!
        assertEquals(2, restoredArt.versions.size)
        assertTrue(restoredArt.versions.any { it.blob == sha2 && it.label == "草稿" })

        // 再测另建新稿：直接放一张无来源孤儿图进隔离区并搬回新建
        val sha3 = "c3".repeat(32)
        val isolated3 = File(root, "blobs/.trash/c3/$sha3.jpg").apply { parentFile?.mkdirs(); writeBytes(ByteArray(16) { 3 }) }
        val q2 = Purge.listQuarantine(root)
        assertEquals(1, q2.size)
        assertNull(q2.single().originalArtTitleNow)
        val newArtId = Purge.restoreAsNewArt(root, q2.single())
        assertNotNull(newArtId)
        assertFalse(isolated3.exists())
        assertTrue(File(root, "blobs/c3/$sha3.jpg").isFile)
        assertEquals(sha3, readSavedArt(root, newArtId!!)!!.primary!!.blob)
        assertTrue(blob1.isFile)
    }
}
