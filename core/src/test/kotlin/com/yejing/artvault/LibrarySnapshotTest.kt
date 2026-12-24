package com.yejing.artvault

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LibrarySnapshotTest {
    @get:Rule val temp = TemporaryFolder()
    private val root by lazy { temp.newFolder().apply { File(this, "meta/artworks").mkdirs() } }
    private val dir get() = ArtworkCommands.dir(root)
    private val lib get() = Library(dir, File(root,"thumbs"),File(root,"blobs"),false)
    private val cache by lazy {temp.newFolder()}
    private fun seed(id: String) = File(dir,"$id.json").apply {
        writeText("""{"id":"$id","title":"$id","rev":3,"price_total":0,"versions":[{"id":"v$id","blob":"pic$id","ext":"png"}]}""")
    }

    @Test fun staleIncompleteOrDamagedSnapshotsNeverCountAsComplete() = runBlocking {
        seed("a")
        val first = lib.load()
        seed("b")
        LibraryCache.save(cache,root,dir,first)
        assertNull(LibraryCache.tryLoad(cache,root,dir))
        val all = lib.load()
        LibraryCache.save(cache,root,dir,all)
        assertEquals(all, LibraryCache.tryLoad(cache,root,dir))
        val cached = cache.listFiles()!!.single()
        val truncated = JSONObject(cached.readText())
        truncated.getJSONArray("arts").remove(0)
        cached.writeText(truncated.toString())
        assertNull(LibraryCache.tryLoad(cache,root,dir))
        LibraryCache.save(cache,root,dir,all)
        val stamp = dir.lastModified()
        File(dir,"a.json").writeText("{bad")
        dir.setLastModified(stamp)
        assertNull(LibraryCache.tryLoad(cache,root,dir))
        assertEquals(listOf("b"), lib.load().map { it.id })
    }

    @Test fun coldOpenReusesOnlyRowsStillVerifiedAgainstTheSelectedDirectory() = runBlocking {
        seed("keep")
        val changed = seed("edit")
        val removed = seed("gone")
        val cold = LibraryCache.open(cache, root, lib, useCache = true)
        assertEquals(0, cold.reused)
        assertEquals(3, LibraryCache.open(cache, root, lib, true).reused)
        val oldTime = dir.lastModified()
        changed.writeText(JSONObject(changed.readText()).put("title", "new name")
            .put("received_at", "2026-12-24").toString())
        assertTrue(removed.delete())
        seed("added")
        dir.setLastModified(oldTime)
        val next = LibraryCache.open(cache, root, lib, true)
        assertEquals(1, next.reused)
        assertEquals(lib.load(), next.arts)
        assertEquals("new name", next.arts.first().title)
        assertEquals(next.arts, LibraryCache.tryLoad(cache, root, dir))
        assertEquals(3, LibraryCache.open(cache, root, lib, true).reused)
        assertEquals(0, LibraryCache.open(cache, root, lib, false).reused)
    }

    @Test fun changedUnreadableFileAndConflictNeverResurrectCachedRows() = runBlocking {
        seed("keep")
        val broken = seed("bad")
        LibraryCache.open(cache, root, lib, true)
        val saved = cache.listFiles()!!.single()
        val before = saved.readText()
        File(dir,"keep.sync-conflict-device.json").writeText(broken.readText())
        broken.writeText("{")
        val loaded = LibraryCache.open(cache, root, lib, true)
        assertEquals(listOf("keep"), loaded.arts.map { it.id })
        assertEquals(before, saved.readText())
        assertNull(LibraryCache.tryLoad(cache, root, dir))
        assertNull(protectedBlobs(root))
    }

    @Test fun earlierStampCannotMakeUpdatedFileLookLikeACacheHit() = runBlocking {
        val file = seed("one")
        val stamp = vaultStamp(root)
        LibraryCache.open(cache, root, lib, true)
        file.writeText(JSONObject(file.readText()).put("title","edited externally").toString())
        assertEquals("edited externally", LibraryCache.load(cache,root,lib,true,stamp).single().title)
        assertNull(LibraryCache.tryLoad(cache,root,dir))
    }

    @Test fun partialRefreshPreservesUnchangedInstancesAndFindsSimultaneousAdditions() = runBlocking {
        seed("a")
        seed("b")
        val before = lib.load()
        val b = before.single { it.id == "b" }
        ArtworkCommands.setStarred(root,"a",true)
        seed("c")
        val next = lib.loadChanges(before,setOf("a"))
        assertEquals(setOf("a","b","c"), next.map { it.id }.toSet())
        assertTrue(next.single { it.id=="a" }.starred)
        assertSame(b,next.single { it.id=="b" })
    }

    @Test fun unrelatedEntitiesInvalidateResumeSignature() {
        seed("a")
        val initial = vaultStamp(root)
        TagBook.load(root).ensure("new")
        assertNotEquals(initial,vaultStamp(root))
        val updated = vaultStamp(root)
        ArtistBook.load(root).ensure("artist")
        assertNotEquals(updated,vaultStamp(root))
    }

    @Test fun independentLibrariesCannotConsumeOneAnothersChanges() = runBlocking {
        seed("x")
        val second = temp.newFolder()
        val another = File(second,"meta/artworks/y.json").apply {parentFile.mkdirs()}
        another.writeText(seed("y").readText())
        ArtworkCommands.setStarred(root,"x",true)
        ArtworkCommands.setStarred(second,"y",true)
        assertEquals(setOf("x"),VaultChanges.take(root).ids)
        assertEquals(setOf("y"),VaultChanges.take(second).flagsOnly)
        assertTrue(VaultChanges.take(second).ids.isEmpty())
    }

    @Test fun repeatedLargeSearchReusesTheEntireActiveSnapshotAndDropsRenamedEntities() {
        val book = ArtistBook.load(root)
        val id = book.ensure("first")!!
        val names = VaultNames(book,TagBook.load(root))
        val tax = Taxonomy(null)
        val arts = List(10000) { Art("id$it","item $it",receivedAt = null, priceTotal = null, platform="", artistId=id, versions=emptyList()) }
        names.bind(arts, tax)
        val first = arts.map { names.searchText(it,tax) }
        arts.forEachIndexed { index, art -> assertSame(first[index],names.searchText(art,tax)) }
        book.rename(id,"second")
        names.bind(arts,tax)
        assertTrue(names.searchText(arts.first(),tax).contains("second"))
    }
}
