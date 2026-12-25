package com.yejing.artvault

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WriteOutcomesTest {
    @get:Rule val temp = TemporaryFolder()
    private val root by lazy { temp.newFolder().apply { File(this, "meta/artworks").mkdirs() } }
    private val live get() = File(root, "meta/artworks")
    private fun seed(id: String, build: JSONObject.() -> Unit = {}): File {
        val v = JSONObject().put("id", "v$id").put("blob", "pic$id").put("ext", "png").put("is_primary", true)
        val row = JSONObject().put("id", id).put("title", id).put("rev", 1).put("versions", JSONArray().put(v)).apply(build)
        return File(live, "$id.json").apply { writeText(row.toString(2)) }
    }

    @Test fun failureToResolveFormEntitiesKeepsOriginal() = runBlocking {
        val f = seed("slot")
        val raw = f.readText()
        File(root, "meta/artists").writeText("blocked")
        File(root, "meta/tags.json").mkdirs()
        val artists = ArtistBook.load(root)
        val tags = TagBook.load(root)
        for (form in listOf(ImportForm(artist = "unknown"), ImportForm(tags = listOf("new")))) {
            assertFalse(ArtworkCommands.edit(root, "slot", form, artists, tags))
            assertEquals(raw, f.readText())
        }
    }

    @Test fun unreadableArtworkAbortsEntityDeleteAndPartialTagEdits() = runBlocking {
        val tags = TagBook.load(root)
        val id = tags.ensure("test")!!
        val liveA = seed("a") { put("tag_ids", JSONArray().put(id)) }
        val before = liveA.readText()
        File(live, "bad.json").writeText("{bad")
        runCatching { EntityCommands.deleteTag(root, tags, id) }
        assertEquals(before, liveA.readText())
        assertNotNull(tags.byId(id))
        assertNotNull(TagBook.load(root).byId(id))
    }

    @Test fun mergeArtistPreservesSharesIncludingImplicitOnes() = runBlocking {
        val book = ArtistBook.load(root)
        val (a, b, c) = listOf("A", "B", "C").map { book.ensure(it)!! }
        val art = seed("a") {
            put("artist_id", a).put("artist_ids", JSONArray().put(a).put(b).put(c))
            put("price_total", 100).put("artist_prices", JSONObject().put(a, 20))
        }
        val free = seed("free") {
            put("artist_id", a).put("artist_ids", JSONArray().put(a).put(b).put(c)).put("price_total", 0)
        }
        assertEquals(2, EntityCommands.mergeArtist(root, book, a, b))
        assertEquals(60L, parseArt(art.readText())!!.artistShareFor(b))
        assertEquals(40L, parseArt(art.readText())!!.artistShareFor(c))
        assertEquals(0L, parseArt(free.readText())!!.artistShareFor(b))
        assertNull(book.byId(a))
        assertNotNull(OperationJournal.undoLatest(root))
        assertEquals(20L, parseArt(art.readText())!!.artistShareFor(a))
        assertNotNull(ArtistBook.load(root).byId(a))
    }

    @Test fun failedTwoWayLinkCannotLeaveForwardEdge() = runBlocking {
        val a = seed("a")
        val b = seed("b")
        val before = listOf(a, b).map { it.readText() }
        val n = runCatching {
            ArtworkCommands.linkBidirectional(root, listOf("a"), listOf("b", "gone"), "原图", "制品")
        }.getOrDefault(0)
        assertEquals(0, n)
        assertEquals(before, listOf(a, b).map { it.readText() })
    }

    @Test fun modifyingLinkKeepsUnknownFieldsAndOtherTargets() = runBlocking {
        val a = seed("a") {
            put("links", JSONArray()
                .put(JSONObject().put("target_id", "b").put("label", "old").put("source", 9))
                .put(JSONObject().put("target_id", "c").put("source", 42)))
        }
        seed("b")
        seed("c")
        assertEquals(2, ArtworkCommands.linkBidirectional(root, listOf("a"), listOf("b"), "new", "reverse"))
        val rows = JSONObject(a.readText()).getJSONArray("links")
        assertEquals(9, rows.getJSONObject(0).getInt("source"))
        assertEquals("new", rows.getJSONObject(0).getString("label"))
        assertEquals(42, rows.getJSONObject(1).getInt("source"))
    }

    @Test fun compatibilityMergePreservesLateEditAndReportsPartialRollback() = runBlocking {
        val primary = seed("a")
        val source = seed("b")
        val result = ArtworkCommands.merge(root, listOf("a","b"), "a") { done, _ ->
            if (done == 1) {
                source.writeText(JSONObject(source.readText()).put("title", "from sync").toString())
                primary.writeText(JSONObject(primary.readText()).put("title", "external").toString())
            }
        }
        assertFalse(result.ok)
        assertFalse(result.error.orEmpty().contains("已全部还原"))
        assertEquals("external", parseArt(primary.readText())!!.title)
        assertEquals("from sync", parseArt(source.readText())!!.title)
    }

    @Test fun cannotReuseNewRecordIdOrTruncateFailureTarget() {
        val f = seed("a")
        val raw = f.readText()
        assertFalse(ArtworkCommands.commit(root, "a", JSONObject(raw).put("title","new"), createOnly=true))
        assertEquals(raw, f.readText())
        val image = File(root,"avatar.webp").apply { writeText("old") }
        assertFalse(writeBinaryAtomic(image) { it.write(byteArrayOf(1,2));false })
        assertEquals("old",image.readText())
        assertFalse(writeBinaryAtomic(image) { true })
        assertEquals("old",image.readText())
        assertTrue(root.listFiles()!!.none { it.extension == "tmp" })
    }

    @Test fun importingAnOccupiedSlotAllocatesANewIdAndSkipsNoMetadata() {
        val file = seed("existing")
        val old = file.readText()
        val id = ArtworkImporter(root, null).create(JSONObject(old).put("title", "other"))
        assertEquals(26, id.length)
        assertEquals(old, file.readText())
        assertEquals("other", parseArt(File(live, "$id.json").readText())!!.title)
    }

    @Test fun folderImportStopsOnMissingFallbackBadTagAndUnwritableFolders() {
        val folders = FolderBook.load(root).also { it.ensureSystem() }
        val artists = ArtistBook.load(root)
        val tags = TagBook.load(root)
        val tax = Taxonomy(File(root, "meta/taxonomy.json")).load()
        val slot = ScannedImageFile(File(root, "sample.png"), null)
        val blob = StoredBlob("sample", "png", 210, 154, false, "sample.png")
        fun attempt(opts: FolderImportOptions, item: ScannedImageFile = slot) = runCatching {
            FolderArtworkImporter(root, opts, artists, tags, folders, tax).create(item, blob, "2026-10-01")
        }
        assertTrue(attempt(FolderImportOptions(fallbackFolderId = "gone")).isFailure)
        val id = checkNotNull(tags.ensure("draft"))
        File(root, "meta/tags.json").writeText("{broken")
        assertTrue(attempt(FolderImportOptions(tags = listOf("draft"))).isFailure)
        assertTrue(attempt(FolderImportOptions(tags = listOf("new"))).isFailure)
        assertNotNull(tags.byId(id))
        File(root,"meta/folders.json").writeText("{broken")
        assertTrue(attempt(FolderImportOptions(), slot.copy(firstSubdir = "new folder")).isFailure)
        assertTrue(live.jsonRecords().isEmpty())
    }

    @Test fun mappedFolderAndAppendKeepArtworkIdentityVersionIdsAndFreePrice() {
        val folders = FolderBook.load(root).also { it.ensureSystem() }
        val artists = ArtistBook.load(root)
        val tags = TagBook.load(root)
        val tax = Taxonomy(File(root, "meta/taxonomy.json")).load()
        val blob = StoredBlob("sample", "png", 210, 154, false, "草稿.png")
        val item = ScannedImageFile(File(root, blob.srcName), "看板")
        val options = FolderImportOptions(artist = "画师", tags = listOf("插画"), useFileNameAsTitle = true)
        val id = FolderArtworkImporter(root, options, artists, tags, folders, tax).create(item, blob, "2026-10-01")
        val file = File(live, "$id.json")
        val art = checkNotNull(parseArt(file.readText()))
        assertEquals(folders.byName("看板")!!.id, art.folderId)
        assertEquals(artists.byName("画师")!!.id, art.artistId)
        assertEquals(listOf(tags.byName("插画")!!.id), art.tagIds)
        assertTrue(ArtworkCommands.commit(root, id, JSONObject(file.readText()).put("price_total", 0)))
        val result = commitStoredAppendedVersions(root, id, listOf(blob.copy(sha = "another")), setOf(blob.sha), labelFromFile = false)
        val updated = checkNotNull(parseArt(file.readText()))
        assertEquals(0L, updated.priceTotal)
        assertEquals(setOf(updated.versions.last().id), result.appendedVersionIds)
        assertEquals("带背景", updated.versions.last().label)
        assertEquals(art.versions.single().id, updated.primary!!.id)
        val before = file.readText()
        assertEquals(0, commitStoredAppendedVersions(root,id,listOf(blob),emptySet()).done)
        assertEquals(before, file.readText())
    }

    @Test fun hiddenMissingEntitiesCannotDisappearWhenEditingATitle() = runBlocking {
        val artists = ArtistBook.load(root)
        val tags = TagBook.load(root)
        for (field in listOf("tag_ids", "artist_id")) {
            val f = seed("a") {
                if (field == "tag_ids") put(field, JSONArray().put("missing")) else put(field, "missing")
            }
            val raw = f.readText()
            val outcome = ArtworkCommands.editWithOutcome(root, "a", ImportForm(title = "new"), artists, tags, expected = parseArt(raw))
            assertFalse(outcome.ok)
            assertTrue(outcome.error.orEmpty().contains("一致性检查"))
            assertFalse(ArtworkCommands.edit(root, "a", ImportForm(title = "new"), artists, tags, expected = parseArt(raw)))
            assertEquals(raw, f.readText())
        }
    }

    @Test fun splitAndMoveRequireTheEntireSelectionAndRollbackWithoutAUiWrapper() = runBlocking {
        val source = seed("a") {
            getJSONArray("versions").put(JSONObject().put("id", "extra").put("blob", "bb").put("ext", "png"))
        }
        val target = seed("b")
        val before = listOf(source, target).map { it.readText() }
        val selection = listOf("extra", "noLongerHere")
        assertNull(ArtworkCommands.splitVersions(root, "a", selection))
        assertEquals(0, ArtworkCommands.moveVersionsToArt(root, "a", "b", selection))
        assertEquals(before, listOf(source, target).map { it.readText() })
        val conflict = File(live, "a.sync-conflict-D.json").apply { writeText(source.readText()) }
        assertTrue(runCatching { ArtworkCommands.splitVersions(root, "a", listOf("extra")) }.isFailure)
        assertTrue(runCatching { ArtworkCommands.moveVersionsToArt(root, "a", "b", listOf("extra")) }.isFailure)
        assertEquals(before, listOf(source, target).map { it.readText() })
        assertTrue(OperationJournal.history(root).isEmpty())
        assertTrue(conflict.delete())
        assertEquals(2, live.jsonRecords().size)
        val created = checkNotNull(ArtworkCommands.splitVersions(root, "a", listOf("extra")))
        assertEquals(2, OperationJournal.history(root).single().changes.size)
        assertTrue(File(live,"$created.json").isFile)
        assertNotNull(OperationJournal.undoLatest(root))
        assertEquals(2, live.jsonRecords().size)
        assertEquals(2, parseArt(source.readText())!!.versions.size)
    }

    @Test fun failedCsvWriteIsNotSuccess() {
        val blocked = File(root, "blocker").apply { writeText("not a folder") }
        assertThrows(Exception::class.java) {
            CsvExport.exportLedger(root, emptyList(), Taxonomy(null), VaultNames(ArtistBook.load(root), TagBook.load(root)),
                FolderBook.load(root), File(blocked, "result.csv"))
        }
    }

    @Test fun nonArtSupportsOptionalArtistsAndPreservesThemAcrossConversion() = runBlocking {
        val artists = ArtistBook.load(root)
        val tags = TagBook.load(root)
        val folders = FolderBook.load(root).also { it.ensureSystem() }
        val nonArtFolder = checkNotNull(folders.ensureNonArt("企划赠图"))
        val artFolder = checkNotNull(folders.ensure("正稿归档"))
        val f = seed("g") {
            put("kind", ArtKind.NonArt.wire)
            put("folder_id", nonArtFolder)
        }
        val emptyNonArt = checkNotNull(parseArt(f.readText()))
        assertFalse(emptyNonArt.matchesGap(Gap.NoArtist))
        assertTrue(ArtworkCommands.edit(root, "g", ImportForm(
            title = "赠图",
            artist = "老师A",
            artists = listOf("老师A"),
            folderId = nonArtFolder,
            kind = ArtKind.NonArt,
        ), artists, tags))
        val withArtist = checkNotNull(parseArt(f.readText()))
        val artistId = checkNotNull(artists.byName("老师A")?.id)
        assertEquals(listOf(artistId), withArtist.allArtistIds)
        assertNull(withArtist.priceTotal)
        assertEquals("", withArtist.platform)
        assertEquals(1, ArtworkCommands.assign(root, listOf("g"), AssignPatch(artists = listOf("老师B"), selfMade = false, priceTotal = 200L), artists, tags))
        val assigned = checkNotNull(parseArt(f.readText()))
        val artistB = checkNotNull(artists.byName("老师B")?.id)
        assertEquals(listOf(artistB), assigned.allArtistIds)
        assertNull(assigned.priceTotal)
        assertTrue(ArtworkCommands.convertToArtwork(root, "g", artFolder))
        val asArtwork = checkNotNull(parseArt(f.readText()))
        assertEquals(ArtKind.Artwork, asArtwork.kind)
        assertEquals(artFolder, asArtwork.folderId)
        assertEquals(listOf(artistB), asArtwork.allArtistIds)
        assertTrue(ArtworkCommands.commit(root, "g", JSONObject(f.readText()).put("price_total", 300).put("platform", "米画师")))
        assertTrue(ArtworkCommands.convertToNonArt(root, "g", nonArtFolder))
        val backToNonArt = checkNotNull(parseArt(f.readText()))
        assertEquals(ArtKind.NonArt, backToNonArt.kind)
        assertEquals(nonArtFolder, backToNonArt.folderId)
        assertEquals(listOf(artistB), backToNonArt.allArtistIds)
        assertNull(backToNonArt.priceTotal)
        assertEquals("", backToNonArt.platform)
    }
}
