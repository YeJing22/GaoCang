package com.yejing.artvault

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MobileCloseoutTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.newFolder().also { File(it, "meta/artworks").mkdirs() } }
    private val artists by lazy { ArtistBook.load(root) }
    private val tags by lazy { TagBook.load(root) }
    private val folders by lazy { FolderBook.load(root).also { it.ensureSystem() } }
    private fun file(id: String) = File(root, "meta/artworks/$id.json")
    private fun read(id: String) = checkNotNull(parseArt(file(id).readText()))
    private fun seed(id: String, configure: JSONObject.() -> Unit = {}): Art {
        val data = JSONObject("""{"id":"$id","title":"原稿","rev":2,"versions":[{"id":"v","blob":"aa","ext":"png","is_primary":true}]}""")
        data.configure()
        check(ArtworkCommands.commit(root, id, data, bumpRev = false, createOnly = true))
        return read(id)
    }

    @Test fun failedFormAndFailedBatchUndoTheirInlineEntities() = runBlocking {
        val art = seed("a")
        File(root, "meta/tags.json").writeText("{bad")
        val result = OperationJournal.run(root, "edit", "编辑") {
            updateArtworkOutcome(root, "a", ImportForm(artist = "甲", tags = listOf("新标签")), artists, tags, expected = art)
        }
        assertFalse(result.ok)
        assertNotNull(result.error)
        assertTrue(artists.all.isEmpty() && ArtistBook.load(root).all.isEmpty())
        assertEquals(art, read("a"))
        assertTrue(OperationJournal.history(root).isEmpty())
        File(root, "meta/tags.json").writeText("""{"tags":[]}""")
        val currentTags = TagBook.load(root)
        File(root, "meta/artists/broken.json").apply { parentFile.mkdirs(); writeText("{") }
        val count = ArtworkCommands.assign(root, listOf("a"), AssignPatch(
            artists = listOf("甲"), tagMode = FieldMode.Add, tags = listOf("新标签"),
        ), artists, currentTags)
        assertEquals(0, count)
        assertTrue(currentTags.all.isEmpty() && TagBook.load(root).all.isEmpty())
        assertTrue(OperationJournal.history(root).isEmpty())
    }

    @Test fun onlySuccessfulBatchRowsMayKeepNewEntities() = runBlocking {
        seed("a")
        seed("b")
        val patch = AssignPatch(artists = listOf("甲"), tags = listOf("画"), tagMode = FieldMode.Add)
        val successes = mutableSetOf<String>()
        suspend fun assign(rev: Long) = ArtworkCommands.assignReviewed(
            root, listOf("a", "b"), patch, artists, tags, null, mapOf("a" to rev, "b" to 1L), { successes += it },
        )
        assertEquals(0, assign(1))
        assertTrue(artists.all.isEmpty() && tags.all.isEmpty() && OperationJournal.history(root).isEmpty())
        assertEquals(1, assign(2))
        assertEquals(setOf("a"), successes)
        assertEquals(listOf(tags.all.single().id), read("a").tagIds)
        assertEquals(artists.all.single().id, read("a").artistId)
        assertNull(read("b").artistId)
        assertNotNull(OperationJournal.undoLatest(root))
        assertTrue(ArtistBook.load(root).all.isEmpty() && TagBook.load(root).all.isEmpty())
    }

    @Test fun rejectedConversionRollsBackDraftAndChecksFreshFolderAndRevision() = runBlocking {
        val a = seed("a")
        val extra = folders.ensureNonArt("赠图")!!
        val regular = folders.ensure("插画")!!
        val oldFolder = folders.byId(extra)
        assertTrue(folders.rename(extra, "赠图集"))
        assertFalse(ArtworkCommands.convertToNonArt(root, "a", extra, expected = a, expectedFolder = oldFolder))
        assertFalse(ArtworkCommands.convertToNonArt(root, "a", regular, expected = a))
        assertTrue(folders.delete(extra))
        val ok = OperationJournal.run(root, "convert", "编辑并转换") {
            val edit = updateArtworkOutcome(root, "a", ImportForm(title = "草稿", artist = "乙"), artists, tags, expected = a)
            check(edit.ok)
            ArtworkCommands.convertToNonArt(root, "a", extra, expected = edit.saved)
        }
        assertFalse(ok)
        assertTrue(artists.all.isEmpty())
        assertEquals(a, read("a"))
        assertTrue(OperationJournal.history(root).isEmpty())
        val destination = folders.defaultNonArtFolder()!!
        file("a").writeText(JSONObject(file("a").readText()).put("price_total", 350).toString())
        assertFalse(ArtworkCommands.convertToNonArt(root, "a", destination.id, expected = a))
        assertEquals(350L, read("a").priceTotal)
        assertTrue(ArtworkCommands.convertToNonArt(root, "a", destination.id, expected = read("a")))
        val b = read("a")
        assertFalse(ArtworkCommands.convertToArtwork(root, "a", destination.id, expected = b))
        assertFalse(ArtworkCommands.convertToArtwork(root, "a", regular, expected = a))
        assertTrue(ArtworkCommands.convertToArtwork(root, "a", regular, expected = b))
    }

    @Test fun collaboratorRemovalSubtractsOnlyThatShareAndIsReversible() = runBlocking {
        val ids = listOf("甲","乙","丙").map { artists.ensure(it)!! }
        fun put(id: String, price: Long?, shares: List<Long>) = seed(id) {
            putArtistsToJson(this, ids, ids.zip(shares).toMap())
            put("price_total", price ?: JSONObject.NULL)
        }
        val affected = listOf(
            put("explicit", 100, listOf(20,30,50)), put("implicit", 101, emptyList()),
            put("mixed", 101, listOf(20)), put("free", 0, emptyList()), put("unknown", null, emptyList()),
            seed("solo") { put("artist_id", ids.first()); put("price_total", 100) },
            seed("extra") { put("kind", "non_art"); put("artist_id", ids.first()) },
        )
        val message = EntityCommands.artistDeletionSummary(affected, ids.first(), false)
        assertTrue(message.contains("1 件副库") && message.contains("¥75"))
        assertFalse(EntityCommands.artistDeletionSummary(affected, ids.first(), true).contains('¥'))
        assertEquals(7, EntityCommands.deleteArtist(root, artists, ids.first(), affected))
        assertEquals(80L, read("explicit").priceTotal)
        assertEquals(66L, read("implicit").priceTotal)
        assertEquals(81L, read("mixed").priceTotal)
        assertEquals(0L, read("free").priceTotal)
        assertNull(read("unknown").priceTotal)
        assertEquals(100L, read("solo").priceTotal)
        assertNull(read("extra").artistId)
        affected.take(5).forEach { original ->
            val current = read(original.id)
            ids.drop(1).forEach { assertEquals(original.artistShareFor(it), current.artistShareFor(it)) }
        }
        assertNotNull(OperationJournal.undoLatest(root))
        assertEquals(100L, read("explicit").priceTotal)
        assertEquals(20L, read("explicit").artistShareFor(ids.first()))
        assertNotNull(OperationJournal.redoLatest(root))
        assertEquals(80L, read("explicit").priceTotal)
    }

    @Test fun externalChangeAfterArtistDeletePreviewStopsRepricing() = runBlocking {
        val ids = listOf("甲", "乙").map { artists.ensure(it)!! }
        val a = seed("a") { putArtistsToJson(this, ids, emptyMap()); put("price_total", 50) }
        file("a").writeText(JSONObject(file("a").readText()).put("price_total", 120).toString())
        assertTrue(runCatching { EntityCommands.deleteArtist(root, artists, ids.first(), listOf(a)) }.isFailure)
        assertEquals(120L, read("a").priceTotal)
        assertEquals(ids, read("a").allArtistIds)
        val unused = artists.ensure("无引用")!!
        assertEquals(0, EntityCommands.deleteArtist(root, artists, unused, emptyList()))
        assertNull(ArtistBook.load(root).byId(unused))
    }

    @Test fun mappedSubLibraryPreservesArtistsAndNeverAcceptsBilling() = runBlocking {
        val tax = Taxonomy(File(root, "meta/taxonomy.json")).load()
        fun add(options: FolderImportOptions): Art {
            val importer = FolderArtworkImporter(root, options, artists, tags, folders, tax)
            return read(importer.create(ScannedImageFile(File(root, "sample.png"), "制品"),
                StoredBlob(newId(), "png", 1, 1, false, "sample.png"), "2026-01-01"))
        }
        val art = add(FolderImportOptions(artist = "甲", tags = listOf("标签")))
        assertEquals(ArtKind.NonArt, art.kind)
        assertEquals(artists.byName("甲")!!.id, art.artistId)
        assertTrue(add(FolderImportOptions(selfMade = true)).selfMade)
        assertTrue(ArtworkCommands.setStarred(root, art.id, true))
        assertEquals(art.artistId, read(art.id).artistId)
        assertTrue(ArtworkCommands.edit(root, art.id, ImportForm(
            kind = ArtKind.NonArt, artist = "甲", priceTotal = 200, platform = "平台",
        ), artists, tags, expected = art))
        assertNull(read(art.id).priceTotal)
        assertEquals("", read(art.id).platform)
        assertTrue(read(art.id).starred)
    }
}
