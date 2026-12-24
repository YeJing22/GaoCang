package com.yejing.artvault

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MetadataIntegrityTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.newFolder().apply { File(this, "meta/artworks").mkdirs() } }
    private fun meta(name: String) = File(root, "meta/$name.json")

    @Test fun corruptTablesAreNotNewVaults() {
        for (bad in listOf("{broken", "{}", """{"folders":[{"name":"no id"}]}""")) {
            meta("folders").writeText(bad)
            val folders = FolderBook.load(root)
            assertFalse(folders.ensureSystem())
            assertNull(folders.ensure("新建"))
            assertEquals(bad, meta("folders").readText())
            assertTrue(folders.all.isEmpty())
        }
        meta("tags").writeText("{bad")
        assertNull(TagBook.load(root).ensure("新建"))
        assertEquals("{bad", meta("tags").readText())
        meta("filter_presets").writeText("{bad")
        assertFalse(FilterPresetBook.load(root).upsert("test", Filter(starredOnly = true)))
        assertEquals("{bad", meta("filter_presets").readText())
        meta("taxonomy").writeText("{bad")
        val tax = Taxonomy(meta("taxonomy")).load()
        runCatching { tax.addRole("new", null) }
        assertTrue(tax.roles.isEmpty())
        assertEquals("{bad", meta("taxonomy").readText())
    }

    @Test fun staleBooksNeverReplaceExternalUpdatesOrKeepFailedEntriesInMemory() {
        val left = TagBook.load(root)
        val right = TagBook.load(root)
        val alpha = left.ensure("alpha")!!
        assertNull(right.ensure("beta"))
        assertTrue(right.all.isEmpty())
        assertNotNull(TagBook.load(root).byId(alpha))
        val a = FolderBook.load(root)
        val b = FolderBook.load(root)
        val id = a.ensure("one")!!
        assertNull(b.ensure("two"))
        assertTrue(b.all.isEmpty())
        assertNotNull(FolderBook.load(root).byId(id))
        val artists = ArtistBook.load(root)
        val artist = artists.ensure("one")!!
        val other = ArtistBook.load(root)
        assertTrue(artists.rename(artist, "external"))
        assertFalse(other.rename(artist, "stale"))
        assertFalse(other.delete(artist))
        assertEquals("one", other.byId(artist)?.name)
        assertEquals("external", ArtistBook.load(root).byId(artist)?.name)
    }

    @Test fun rolledBackInlineEntitiesCannotBeReusedByTheNextSave() = runBlocking {
        val tax = Taxonomy(meta("taxonomy")).load()
        val artists = ArtistBook.load(root)
        val tags = TagBook.load(root)
        val folders = FolderBook.load(root)
        val role = tax.addRole("kept", null)
        val ok = OperationJournal.run(root, "edit", "failure") {
            assertNotNull(tags.ensure("draft"))
            assertNotNull(artists.ensure("draft"))
            assertNotNull(folders.ensure("draft"))
            assertTrue(tax.renameRole(role.id, "changed"))
            false
        }
        assertFalse(ok)
        assertTrue(tags.all.isEmpty())
        assertTrue(artists.all.isEmpty())
        assertTrue(folders.all.isEmpty())
        assertEquals("kept", tax.roles.single().name)
        assertTrue(OperationJournal.history(root).isEmpty())
        val id = tags.ensure("draft")
        assertNotNull(id)
        assertNotNull(TagBook.load(root).byId(id))
        assertTrue(tax.renameRole(role.id, "second"))
        assertEquals("second", Taxonomy(meta("taxonomy")).load().roles.single().name)
    }

    @Test fun blockedRecoveryCannotInitializeOrWriteEntityTables() = runBlocking {
        File(root, ".artvault/journal").mkdirs()
        File(root, ".artvault/journal/damaged.json").writeText("{broken")
        OperationJournal.recover(root)
        assertTrue(OperationJournal.isBlocked(root))
        assertFalse(FolderBook.load(root).ensureSystem())
        assertFalse(meta("folders").exists())
        assertNull(TagBook.load(root).ensure("t"))
        assertNull(ArtistBook.load(root).ensure("p"))
    }

    @Test fun wrongFileNameAndConflictArtistsStayOutOfTheBook() {
        val book = ArtistBook.load(root)
        val id = book.ensure("canonical")!!
        meta("artists/$id.sync-conflict-20261223-131517-OTHER").writeText("""{"id":"$id","name":"copy"}""")
        meta("artists/wrong").writeText("""{"id":"$id","name":"wrong"}""")
        val reloaded = ArtistBook.load(root)
        assertEquals(listOf("canonical"), reloaded.all.map { it.name })
        assertFalse(reloaded.delete(id))
        assertTrue(meta("artists/$id").isFile)
    }

    @Test fun avatarReplacementIsOneReversibleActionIncludingTheFirstInstall() = runBlocking {
        val tax = Taxonomy(meta("taxonomy"))
        val id = tax.addRole("test", null).id
        val avatar = tax.avatarTarget(id)!!
        assertTrue(tax.replaceAvatar(id, byteArrayOf(1, 2)))
        assertTrue(tax.replaceAvatar(id, byteArrayOf(3, 4)))
        assertEquals(2, OperationJournal.history(root).size)
        assertNotNull(OperationJournal.undoLatest(root))
        assertArrayEquals(byteArrayOf(1, 2), avatar.readBytes())
        assertNotNull(OperationJournal.undoLatest(root))
        assertFalse(avatar.exists())
        assertNull(Taxonomy(meta("taxonomy")).load().roles.single().avatar)
        assertNotNull(OperationJournal.redoLatest(root))
        assertNotNull(OperationJournal.redoLatest(root))
        assertArrayEquals(byteArrayOf(3, 4), avatar.readBytes())
        assertEquals("avatars/$id.webp", Taxonomy(meta("taxonomy")).load().roles.single().avatar)
    }

    @Test fun staleRoleOrConflictingAvatarCannotReplaceExistingPhoto() = runBlocking {
        val tax = Taxonomy(meta("taxonomy"))
        val id = tax.addRole("test", null).id
        val avatar = tax.avatarTarget(id)!!
        assertTrue(tax.replaceAvatar(id, byteArrayOf(1)))
        val conflict = File(avatar.parentFile, "$id.sync-conflict-test.webp").apply { writeText("other") }
        assertFalse(tax.replaceAvatar(id, byteArrayOf(2)))
        assertTrue(conflict.delete())
        assertTrue(Taxonomy(meta("taxonomy")).load().renameRole(id, "new"))
        assertFalse(tax.replaceAvatar(id, byteArrayOf(3)))
        assertArrayEquals(byteArrayOf(1), avatar.readBytes())
        assertEquals(1, OperationJournal.history(root).size)
    }

    @Test fun roleDeletionUndoRestoresAvatarBytesAndRedoChecksForChanges() = runBlocking {
        val tax = Taxonomy(meta("taxonomy"))
        val id = tax.addRole("test", null).id
        val avatar = tax.avatarTarget(id)!!
        val bytes = byteArrayOf(0, 1, 3, -1, 93, -89)
        avatar.writeBytes(bytes)
        tax.setAvatar(id, "avatars/$id.webp")
        OperationJournal.run(root, "entity", "删角色") { EntityCommands.deleteRole(root, tax, id) }
        assertFalse(avatar.exists())
        assertNotNull(OperationJournal.undoLatest(root))
        assertArrayEquals(bytes, avatar.readBytes())
        assertEquals(id, Taxonomy(meta("taxonomy")).load().roles.single().id)
        avatar.writeText("updated externally")
        assertNull(OperationJournal.redoLatest(root))
        assertEquals("updated externally", avatar.readText())
    }

    @Test fun metadataRoundTripPreservesUnknownKeys() {
        meta("folders").writeText("""{"extra":2,"folders":[{"id":"abc","name":"old","custom":"ok"}]}""")
        val book = FolderBook.load(root)
        assertTrue(book.rename("abc", "new"))
        val doc = JSONObject(meta("folders").readText())
        assertEquals(2, doc.getInt("extra"))
        assertEquals("ok", doc.getJSONArray("folders").getJSONObject(0).getString("custom"))
        assertTrue(newId().matches(Regex("[0-7][0-9A-HJKMNP-TV-Z]{25}")))
    }
}
