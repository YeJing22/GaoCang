package com.yejing.artvault

import android.content.ContextWrapper
import com.yejing.artvault.browse.toggleAllGaps
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ScopeRegressionTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root get() = tmp.root
    private fun item(id: String, nonArt: Boolean = false, ref: Boolean = false) =
        Art(id, id, receivedAt = "2026-01-0$id", priceTotal = null, platform = "", versions = emptyList(),
            kind = if (nonArt) ArtKind.NonArt else ArtKind.Artwork, reference = ref, starred = true)
    private val all = listOf(item("1"), item("2", true), item("3", ref = true), item("4", true, true))
    private val screen by lazy {
        Screen(all, Library(File(root,"meta/artworks"),File(root,"thumbs"),null,true), true, false, root,
            Taxonomy(null), ArtistBook.load(root), TagBook.load(root), FolderBook.load(root))
    }

    @Test fun taxonomyKeepsKindsSeparateInUnfiledAndPreservesFreeArtistPrices() {
        fun v(id: String) = Ver(id, id, "", "png", 1, 1, false, true)
        val first = item("1").copy(worldId = "w", artistId = "artist", priceTotal = 0L,
            versions = listOf(v("v1")), tagIds = listOf("t"))
        val newer = item("3").copy(versions = listOf(v("v3")))
        val extra = item("4", nonArt = true).copy(worldId = "w", versions = listOf(v("v4")))
        val summary = ArtworkIndex(listOf(first, extra, newer)).taxonomy
        assertEquals(1, summary.worlds["w"])
        assertEquals(0L, summary.artistSpending["artist"])
        assertEquals(1, summary.tags["t"])
        assertEquals(2, summary.folder(null, nonArt = false).count)
        assertEquals("v3", summary.folder(null, nonArt = false).cover?.id)
        assertEquals("v4", summary.folder(null, nonArt = true).cover?.id)
    }

    @Test fun previewAppliedAndPresetsReturnTheSameOrderedIds() {
        val names = VaultNames(screen.artists, screen.tags)
        for (scope in GalleryScope.entries) for (kind in listOf(null) + KindFilter.entries) for (batch in listOf(false,true)) {
            val f = Filter(starredOnly = true).chooseKind(kind)
            val draft = QueryDraft(f,null,batch)
            val items = draft.scope(all,setOf("1","2","4"))
            val preview = draft.galleryResults(ContextWrapper(null),screen,names,items,scope)
            val effective = if (kind == null) items.filterByGalleryScope(scope, all) else items.filter(kind::accepts)
            assertEquals(effective.map { it.id }.sortedDescending(),preview.map { it.id })
            val preset = FilterPresets.decode(FilterPresets.encode(listOf(FilterPreset("example", f)))).single().filter
            assertEquals(f,preset)
            val fromDisk = draft.copy(filter=preset).galleryResults(ContextWrapper(null),screen,names,items,scope)
            assertEquals(preview.map { it.id },fromDisk.map { it.id })
        }
    }

    @Test fun subLibraryFoldersSurviveSearchPreviewExclusionAndPresetReload() {
        val folders = FolderBook.load(root).also { it.ensureSystem() }
        val custom = folders.ensureNonArt("纪念品")!!
        val builtin = folders.defaultNonArtFolder()!!.id
        val regular = folders.ensure("正稿")!!
        val data = listOf(
            item("1").copy(folderId = regular),
            item("2", true).copy(folderId = builtin, starred = false),
            item("3", true).copy(folderId = custom, starred = false),
            item("4", true).copy(folderId = custom, starred = true),
        )
        val s = screen.copy(arts = data, folders = folders)
        val kind = com.yejing.artvault.browse.folderScopeChange(KindFilter.Showcase, true, true)
        assertEquals(KindFilter.NonArt, kind)
        assertNull(com.yejing.artvault.browse.folderScopeChange(KindFilter.Showcase, false, true))
        assertNull(com.yejing.artvault.browse.folderScopeChange(KindFilter.All, true, true))
        val f = Filter(folderId = custom, excludedFolderIds = setOf(builtin)).chooseKind(kind)
        assertTrue(FilterPresetBook.load(root).upsert("副库归档", f))
        val loaded = FilterPresets.sanitize(FilterPresetBook.load(root).all.single().filter, s.tax, s.tags, folders, s.artists)
        assertEquals(f, loaded)
        fun ids(filter: Filter) = QueryDraft(filter, null).galleryResults(
            ContextWrapper(null), s, s.names, data, GalleryScope.Showcase).map { it.id }
        assertEquals(listOf("4", "3"), ids(loaded))
        assertEquals(listOf("2"), ids(loaded.copy(folderId = null, excludedFolderIds = setOf(custom))))
        assertEquals(listOf("4"), ids(loaded.chooseKind(KindFilter.Showcase)))
    }

    @Test fun explicitArtOnlyPresetDoesNotBecomeEmpty() {
        assertTrue(FilterPresetBook.load(root).upsert("仅稿件",Filter().chooseKind(KindFilter.Artwork)))
        val f = FilterPresetBook.load(root).all.single().filter
        assertFalse(f.isEmpty)
        assertTrue(f.hasExplicitKind)
        assertTrue(f.chooseKind(null).isEmpty)
        assertFalse(FilterPresets.decode("""[{"name":"旧预设","kind":"Artwork"}]""").single().filter.hasExplicitKind)
    }

    @Test fun requirePetIsNeverANoopForAnEmptyTaxonomy() {
        assertTrue(Filter(requireAnyPet=true).apply(all, VaultNames(screen.artists, screen.tags),screen.tax).isEmpty())
    }

    @Test fun reviewAndScopedDetailsCannotInheritTheHomeQueue() {
        val selected = setOf(Gap.NoVerLabel)
        assertEquals(selected, detailQueueGaps(selected, false, false, true, false))
        assertTrue(detailQueueGaps(selected,true,false,true,false).isEmpty())
        assertTrue(detailQueueGaps(selected,false,true,true,false).isEmpty())
        assertTrue(detailQueueGaps(selected,false,false,false,false).isEmpty())
        assertTrue(detailQueueGaps(selected,false,false,true,true).isEmpty())
    }

    @Test fun assignmentResultsBelongToOneRequestAndOneOrigin() {
        val result = BatchRefresh(root, all, setOf("1","4"), source=BatchSource.Review, requestId=8)
        assertTrue(result.belongsTo(root, BatchSource.Review, 8))
        assertFalse(result.belongsTo(root, BatchSource.Library, 8))
        assertFalse(result.belongsTo(root, BatchSource.Review, 9))
        assertFalse(result.belongsTo(tmp.newFolder(), BatchSource.Review, 8))
        assertEquals(listOf("2","3"), result.review(all).remaining.map { it.id })
    }
    @Test fun subLibraryGapsStayInTheChosenScopeAndNeverTreatMissingPriceAsWorkToDo() {
        val s = screen.copy(arts = listOf(
            item("1"),
            item("2", true).copy(starred = false),
            item("3", true).copy(selfMade = true),
            item("4", true).copy(artistId = "p"),
            item("5", true).copy(artistIds = listOf("p", "q")),
        ))
        val filter = Filter(gaps = setOf(Gap.NoArtist))
        fun ids(f: Filter, scope: GalleryScope) = QueryDraft(f, null)
            .galleryResults(ContextWrapper(null), s, s.names, s.arts, scope).map { it.id }
        assertEquals(listOf("2"), ids(filter, GalleryScope.SubLibrary))
        val pinned = filter.forGapPreset(ArtKind.NonArt)
        val reopened = FilterPresets.decode(FilterPresets.encode(listOf(FilterPreset("待填", pinned)))).single().filter
        assertEquals(listOf("2"), ids(reopened, GalleryScope.Showcase))
        assertEquals(filter, filter.forGapPreset(ArtKind.Artwork))
        assertTrue(Filter().forGapPreset(ArtKind.NonArt).isEmpty)
        assertEquals(listOf("2"), ids(filter.chooseKind(KindFilter.NonArt), GalleryScope.Showcase))
        assertEquals(listOf("1"), ids(filter, GalleryScope.Showcase))
        assertEquals(listOf("1"), ids(filter, GalleryScope.All))
        assertEquals(listOf("1"), ids(filter.chooseKind(KindFilter.Artwork), GalleryScope.SubLibrary))
        assertTrue(ids(filter.copy(gaps = setOf(Gap.NoPrice)), GalleryScope.SubLibrary).isEmpty())
        assertEquals(1, s.arts.gapCount(filter.gaps, ArtKind.NonArt))
        assertEquals(1, s.arts.gapCount(filter.gaps))
        val available = ArtKind.NonArt.organizableGaps()
        assertEquals(Gap.entries.toSet() - Gap.NoPrice, available)
        assertEquals(available, toggleAllGaps(setOf(Gap.NoRole), available))
        assertTrue(toggleAllGaps(available, available).isEmpty())
        val sub = s.arts[1].copy(title = "", receivedAt = null,
            versions = listOf(Ver("a","a","","png",100,100,false,true), Ver("b","b","","png",100,100,false,false)))
        assertEquals(available, sub.pendingGaps(Gap.entries.toSet(), sub.kind).toSet())
        assertEquals(1, listOf(sub).gapCount(available, ArtKind.NonArt))
    }

    @Test fun subLibraryQueueRespectsFolderLockBatchSelectionAndSavedFilter() {
        val folders = screen.folders.also { it.ensureSystem() }
        val fid = checkNotNull(folders.ensureNonArt("纪念品"))
        val other = checkNotNull(folders.defaultNonArtFolder()?.id)
        val data = listOf(
            item("1"),
            item("2", true).copy(folderId = fid, starred = false),
            item("3", true).copy(folderId = fid),
            item("4", true).copy(folderId = other),
            item("5", true),
            item("6", true).copy(folderId = fid, selfMade = true),
        )
        val s = screen.copy(arts = data, folders = folders)
        val filter = Filter(folderId = fid, gaps = setOf(Gap.NoArtist), kind = KindFilter.NonArt)
        val stored = FilterPresets.decode(FilterPresets.encode(listOf(FilterPreset("副库待填", filter)))).single().filter
        val query = QueryDraft(stored, null)
        val preview = query.galleryResults(ContextWrapper(null), s, s.names, data, GalleryScope.Showcase)
        val gapSource = query.copy(filter = stored.copy(gaps = emptySet())).galleryResults(
            ContextWrapper(null), s, s.names, data, GalleryScope.Showcase)
        assertEquals(listOf("3","2"), preview.map { it.id })
        assertEquals(preview, gapSource.matchingGaps(stored.gaps, stored.gapKind(folders, KindFilter.Showcase)))
        assertEquals(2, gapSource.gapCount(stored.gaps, ArtKind.NonArt))
        val batch = query.copy(batchOnly = true)
        val inBatch = batch.scope(data, setOf("2","4","5"))
        assertEquals(listOf("2"), batch.galleryResults(ContextWrapper(null), s, s.names, inBatch, GalleryScope.All).map { it.id })
        val folderFilter = filter.copy(kind = folderLockedKind(fid, true, folders)!!)
        assertEquals(ArtKind.NonArt, folderFilter.gapKind(folders))
        assertEquals(preview, folderFilter.apply(data, s.names, s.tax, tagBook = s.tags, gapScope = folderFilter.gapKind(folders)))
        val unfiled = Filter(folderId = UNSORTED_FOLDER, kind = KindFilter.NonArt, gaps = setOf(Gap.NoFolder))
        assertEquals(listOf("5"), unfiled.apply(data, s.names, s.tax).map { it.id })
        assertEquals(listOf("1"), unfiled.copy(kind = KindFilter.Artwork).apply(data, s.names, s.tax).map { it.id })
    }

    @Test fun actualArtistSaveAdvancesBothGalleryAndFolderQueuesByIdAndStopsAtTheEnd() = runBlocking {
        val folders = screen.folders.also { it.ensureSystem() }
        val fid = checkNotNull(folders.ensureNonArt("资料"))
        val filter = Filter(kind = KindFilter.NonArt, folderId = fid, gaps = setOf(Gap.NoArtist))
        val artist = screen.artists
        val lib = Library(File(root, "meta/artworks").apply { mkdirs() }, File(root,"thumbs"), File(root,"blobs"), false)
        val files = (1..3).map { n ->
            File(root,"meta/artworks/A$n.json").apply {
                writeText("""{"id":"A$n","kind":"non_art","folder_id":"$fid","title":"图$n","rev":1,"extra":91,"versions":[{"id":"v$n","blob":"${"a".repeat(64)}","ext":"png","is_primary":true}]}""")
            }
        }
        suspend fun refresh() = filter.apply(lib.load(), screen.names, screen.tax, tagBook = screen.tags)
        val initial = refresh()
        assertEquals(3, initial.size)
        val first = initial.first()
        val gallery = GapQueue(initial)
        val folder = GridSession().apply { open(initial, first.id, 0, 0) }
        fun ids(rows: List<Art>) = rows.mapTo(linkedSetOf()) { it.id }
        assertEquals(first.id, gallery.detailAfter(first.id, ids(initial)))
        assertEquals(first.id, folder.nextPending(first.id, initial))
        val selector = detailQueueGaps(filter.gaps, false, false, true, false)
        for ((n, art) in initial.withIndex()) {
            assertEquals(listOf(Gap.NoArtist), art.pendingGaps(selector, art.kind))
            val form = ImportForm(title = art.title, kind = art.kind, folderId = fid, receivedAt = "",
                artist = if (n == 1) "" else "画师$n", selfMade = n == 1)
            val result = updateArtworkOutcome(root, art.id, form, artist, screen.tags, screen.tax, expected = art)
            assertTrue(result.error.orEmpty(), result.ok)
            val latest = refresh()
            val next = initial.getOrNull(n + 1)?.id
            assertEquals(next, gallery.detailAfter(art.id, ids(latest)))
            assertEquals(next, gallery.refresh(art.id, ids(latest)))
            assertEquals(next, folder.nextPending(art.id, latest))
            val saved = checkNotNull(readSavedArt(root, art.id))
            assertEquals(fid, saved.folderId)
            assertEquals(ArtKind.NonArt, saved.kind)
            assertTrue(saved.matchesGap(Gap.NoTime, saved.kind))
            assertFalse(saved.matchesGap(Gap.NoArtist, saved.kind))
            assertNull(saved.priceTotal)
        }
        assertTrue(files.all { JSONObject(it.readText()).getInt("extra") == 91 })
        assertTrue(refresh().isEmpty())
    }
}
