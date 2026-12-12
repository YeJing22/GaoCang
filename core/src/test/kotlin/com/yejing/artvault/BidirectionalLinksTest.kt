package com.yejing.artvault

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BidirectionalLinksTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun writeArtJson(
        root: File,
        id: String,
        title: String,
        kind: String? = null,
        links: List<ArtLink> = emptyList(),
        legacySourceArtId: String? = null,
    ) {
        val dir = File(root, "meta/artworks").apply { mkdirs() }
        val o = JSONObject()
            .put("id", id)
            .put("title", title)
            .put(
                "versions",
                JSONArray().put(
                    JSONObject()
                        .put("id", "v_$id")
                        .put("blob", "ab123456")
                        .put("label", "原图")
                        .put("ext", "png")
                        .put("w", 100)
                        .put("h", 100)
                        .put("has_alpha", false)
                        .put("is_primary", true)
                )
            )
        if (kind != null) o.put("kind", kind)
        if (links.isNotEmpty()) {
            o.put(
                "links",
                JSONArray().also { arr ->
                    links.forEach { l ->
                        arr.put(JSONObject().put("target_id", l.targetId).apply {
                            if (l.label.isNotBlank()) put("label", l.label)
                        })
                    }
                }
            )
        }
        if (legacySourceArtId != null) {
            o.put("source_art_id", legacySourceArtId)
        }
        File(dir, "$id.json").writeText(o.toString(), Charsets.UTF_8)
    }

    @Test
    fun `inferInverseLinkLabel and formatBacklinkDisplayLabel prevent backwards badge confusion`() {
        assertEquals("正稿", inferInverseLinkLabel("草稿"))
        assertEquals("正稿", inferInverseLinkLabel("设定图"))
        assertEquals("正稿", inferInverseLinkLabel("公式立绘"))
        assertEquals("正稿", inferInverseLinkLabel("赠图"))
        assertEquals("原图", inferInverseLinkLabel("制品"))
        assertEquals("原图", inferInverseLinkLabel("二创"))
        assertEquals("对图", inferInverseLinkLabel("对图"))
        assertEquals("同批次", inferInverseLinkLabel("同批次"))
        assertEquals("", inferInverseLinkLabel(""))

        // Ambiguous parent label ("正稿") cannot guess whether source is 草稿 / 设定图 / 赠图
        assertNull(inferInverseLinkLabel("正稿"))
        assertEquals("← 正稿", formatBacklinkDisplayLabel("正稿"))
        assertEquals("正稿", formatBacklinkDisplayLabel("草稿"))
    }

    @Test
    fun `linkBidirectional and unlinkBidirectional write and remove both sides atomically`() = runBlocking {
        val vault = tmp.newFolder("vault_bidir")
        writeArtJson(vault, "art_main", "立绘正稿")
        writeArtJson(vault, "art_draft", "草稿构图")

        val changed = ArtworkCommands.linkBidirectional(
            root = vault,
            srcIds = listOf("art_main"),
            dstIds = listOf("art_draft"),
            labelForDst = "草稿",
            labelForSrc = "正稿",
        )
        assertEquals(2, changed)

        val lib = Library(File(vault, "meta/artworks"), File(vault, "thumbs"), File(vault, "blobs"), demo = false)
        val loaded = lib.load().associateBy { it.id }
        assertEquals(listOf(ArtLink("art_draft", "草稿")), loaded.getValue("art_main").links)
        assertEquals(listOf(ArtLink("art_main", "正稿")), loaded.getValue("art_draft").links)

        assertTrue(ArtworkCommands.unlinkBidirectional(vault, "art_draft", "art_main"))
        val afterUnlink = lib.load().associateBy { it.id }
        assertTrue(afterUnlink.getValue("art_main").links.isEmpty())
        assertTrue(afterUnlink.getValue("art_draft").links.isEmpty())
    }

    @Test
    fun `doctor detects and repairs legacy one-way links and source_art_id`() = runBlocking {
        val vault = tmp.newFolder("vault_doctor_links")
        File(vault, "blobs/ab").apply { mkdirs() }.let { File(it, "ab123456.png").writeBytes(byteArrayOf(1, 2, 3)) }
        File(vault, "thumbs").apply { mkdirs() }.let { File(it, "ab123456.w640.webp").writeBytes(byteArrayOf(1, 2, 3)) }

        writeArtJson(vault, "a_main", "摸鱼夏日祭", links = listOf(ArtLink("a_draft", "草稿")))
        writeArtJson(vault, "a_draft", "草稿页")
        writeArtJson(vault, "a_badge", "吧唧制品", kind = "derived", legacySourceArtId = "a_main")

        val lib = Library(File(vault, "meta/artworks"), File(vault, "thumbs"), File(vault, "blobs"), demo = false)
        val folders = FolderBook.load(vault).also { it.ensureSystem() }
        val artists = ArtistBook.load(vault)
        val tags = TagBook.load(vault)
        val tax = Taxonomy(File(vault, "meta/taxonomy.json")).load()

        val beforeArts = lib.load()
        val beforeById = beforeArts.associateBy { it.id }
        // Legacy derived item reads source_art_id as pointing to "原图"
        assertEquals(listOf(ArtLink("a_main", "原图")), beforeById.getValue("a_badge").links)

        val report1 = inspectVaultCore(vault, beforeArts, artists, tags, folders, tax, readBlobSize = { 100 to 100 })
        assertTrue(report1.hasOneWayLinks)

        val repaired = repairOneWayLinks(vault, beforeArts, folders, tax)
        assertTrue(repaired >= 2)

        val afterArts = lib.load()
        val afterById = afterArts.associateBy { it.id }
        assertEquals(listOf(ArtLink("a_main", "正稿")), afterById.getValue("a_draft").links)
        assertTrue(ArtLink("a_badge", "制品") in afterById.getValue("a_main").links)
        assertFalse(File(vault, "meta/artworks/a_badge.json").readText().contains("source_art_id"))

        val report2 = inspectVaultCore(vault, afterArts, artists, tags, folders, tax, readBlobSize = { 100 to 100 })
        assertFalse(report2.hasOneWayLinks)
    }
}
