package com.yejing.artvault

import android.content.ContextWrapper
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
}
