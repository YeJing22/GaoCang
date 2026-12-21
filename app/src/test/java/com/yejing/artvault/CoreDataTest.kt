package com.yejing.artvault

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CoreDataTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun sampleArt(
        id: String = "01TEST00000000000000000001",
        title: String = "标题",
        priceTotal: Long? = 100L,
        artistId: String? = "a1",
        selfMade: Boolean = false,
        worldId: String? = "w1",
        folderId: String? = "f1",
        roleIds: List<String> = listOf("r1"),
        receivedAt: String? = "2026-10-01 12:00:00",
        dateGuessed: Boolean = false,
        kind: ArtKind = ArtKind.Artwork,
        versions: List<Ver> = listOf(Ver("v1", "blob1", "成图", "png", 100, 100, false, true)),
    ) = Art(
        id = id,
        title = title,
        note = "",
        receivedAt = receivedAt,
        dateGuessed = dateGuessed,
        updatedAt = null,
        priceTotal = priceTotal,
        platform = "",
        artistId = artistId,
        selfMade = selfMade,
        worldId = worldId,
        folderId = folderId,
        roleIds = roleIds,
        tagIds = emptyList(),
        versions = versions,
        kind = kind,
    )

    @Test
    fun `shareFor splits evenly, gives remainder to first, excludes pets, falls back on pet-only`() {
        val two = sampleArt(priceTotal = 100, roleIds = listOf("A", "B"))
        assertEquals(50L, two.shareFor("A", emptySet()))
        assertEquals(50L, two.shareFor("B", emptySet()))

        val three = sampleArt(priceTotal = 100, roleIds = listOf("A", "B", "C"))
        assertEquals(34L, three.shareFor("A", emptySet()))
        assertEquals(33L, three.shareFor("B", emptySet()))
        assertEquals(33L, three.shareFor("C", emptySet()))

        // C is pet -> denominator drops from 3 to 2, C gets 0
        val cPet = setOf("C")
        assertEquals(50L, three.shareFor("A", cPet))
        assertEquals(50L, three.shareFor("B", cPet))
        assertEquals(0L, three.shareFor("C", cPet))

        // Pet-only artwork falls back to all roles on the artwork (no divide-by-zero)
        val petOnly = sampleArt(priceTotal = 100, roleIds = listOf("C"))
        assertEquals(100L, petOnly.shareFor("C", cPet))

        // Unassigned or null price -> 0
        assertEquals(0L, sampleArt(priceTotal = null, roleIds = listOf("A")).shareFor("A", emptySet()))
        assertEquals(0L, sampleArt(priceTotal = 100, roleIds = emptyList()).shareFor("A", emptySet()))
    }

    @Test
    fun `matchesGap respects zero price, selfMade, and version label heuristics`() {
        val freeSelfMade = sampleArt(priceTotal = 0L, artistId = null, selfMade = true)
        assertFalse(freeSelfMade.matchesGap(Gap.NoPrice))
        assertFalse(freeSelfMade.matchesGap(Gap.NoArtist))

        val missing = sampleArt(priceTotal = null, artistId = null, selfMade = false, folderId = null, worldId = null, roleIds = emptyList(), title = "")
        assertTrue(missing.matchesGap(Gap.NoPrice))
        assertTrue(missing.matchesGap(Gap.NoArtist))
        assertTrue(missing.matchesGap(Gap.NoFolder))
        assertTrue(missing.matchesGap(Gap.NoWorld))
        assertTrue(missing.matchesGap(Gap.NoRole))
        assertTrue(missing.matchesGap(Gap.NoTitle))

        // Distinct default labels (透明底 + 带背景) are valid; duplicate auto labels trigger NoVerLabel
        val okVers = sampleArt(
            versions = listOf(
                Ver("v1", "b1", "带背景", "png", 10, 10, false, true),
                Ver("v2", "b2", "透明底", "png", 10, 10, true, false),
            )
        )
        assertFalse(okVers.matchesGap(Gap.NoVerLabel))

        // Gap.NoTime: 只要 dateGuessed = true（无论是否带时分秒）或 receivedAt 为空均命中；确认后不命中
        assertTrue(sampleArt(receivedAt = "2026-10-01", dateGuessed = true).matchesGap(Gap.NoTime))
        assertTrue(sampleArt(receivedAt = "2026-10-01 18:30:22", dateGuessed = true).matchesGap(Gap.NoTime))
        assertTrue(sampleArt(receivedAt = null, dateGuessed = false).matchesGap(Gap.NoTime))
        assertFalse(sampleArt(receivedAt = "2026-10-01", dateGuessed = false).matchesGap(Gap.NoTime))
        assertFalse(sampleArt(receivedAt = "2026-10-01 18:30:22", dateGuessed = false).matchesGap(Gap.NoTime))

        val dupVers = sampleArt(
            versions = listOf(
                Ver("v1", "b1", "带背景", "png", 10, 10, false, true),
                Ver("v2", "b2", "带背景 2", "png", 10, 10, false, false),
            )
        )
        assertTrue(dupVers.matchesGap(Gap.NoVerLabel))
    }

    @Test
    fun `taxonomy persists pet flag only when true and reorders worlds safely`() {
        val file = File(tmp.newFolder("meta"), "taxonomy.json")
        val tax = Taxonomy(file)
        val w1 = tax.addWorld("世界一")
        val w2 = tax.addWorld("世界二")
        val r1 = tax.addRole("角色甲", w1.id)

        assertTrue(tax.setPet(r1.id, true))
        val jsonOn = JSONObject(file.readText()).getJSONArray("characters").getJSONObject(0)
        assertTrue(jsonOn.optBoolean("pet", false))

        assertTrue(tax.setPet(r1.id, false))
        val jsonOff = JSONObject(file.readText()).getJSONArray("characters").getJSONObject(0)
        assertFalse(jsonOff.has("pet"))

        tax.reorderWorlds(listOf(w2.id, w1.id))
        val reloaded = Taxonomy(file).load()
        assertEquals(listOf(w2.id, w1.id), reloaded.worlds.map { it.id })
        assertFalse(reloaded.roles.first().pet)
    }

    @Test
    fun `dates parse and sortKey handle date and datetime`() {
        assertFalse(Dates.hasTime("2026-10-01"))
        assertTrue(Dates.hasTime("2026-10-01 09:30:00"))
        assertTrue(Dates.sortKey("2026-10-02") > Dates.sortKey("2026-10-01 23:59:59"))
    }

    @Test
    fun `csvExport writes UTF-8 BOM and escapes commas quotes and newlines`() {
        val vault = tmp.newFolder("vault")
        val tax = Taxonomy(File(vault, "meta/taxonomy.json"))
        val w = tax.addWorld("世界观1")
        val r = tax.addRole("角色1", w.id)
        val artists = ArtistBook.load(vault)
        val tags = TagBook.load(vault)
        val folders = FolderBook.load(vault)
        val f = folders.ensure("文件夹1")!!
        val art = sampleArt(
            title = "含,逗号\"引号\"",
            priceTotal = 0L,
            artistId = null,
            selfMade = true,
            worldId = w.id,
            folderId = f,
            roleIds = listOf(r.id),
        ).copy(note = "第一行\n第二行")
        val csv = CsvExport.exportLedger(vault, listOf(art), tax, VaultNames(artists, tags), folders)
        assertTrue(csv.isFile)
        val content = csv.readText(Charsets.UTF_8)
        assertTrue(content.startsWith("\uFEFF收稿日期,标题,"))
        assertTrue(content.contains("\"含,逗号\"\"引号\"\"\""))
        assertTrue(content.contains("\"第一行\n第二行\""))
        assertTrue(content.contains(",0,自制,是,"))
    }

    @Test
    fun `starred parses from json and filters correctly`() {
        val withStar = parseArt(
            """{"id":"a1","title":"星标稿","versions":[{"id":"v1","blob":"b1","ext":"png","w":10,"h":10,"is_primary":true}],"starred":true}"""
        )!!
        val withoutStar = parseArt(
            """{"id":"a2","title":"普通稿","versions":[{"id":"v2","blob":"b2","ext":"png","w":10,"h":10,"is_primary":true}]}"""
        )!!
        assertTrue(withStar.starred)
        assertFalse(withoutStar.starred)

        val vault = tmp.newFolder("star_vault")
        val tax = Taxonomy(File(vault, "meta/taxonomy.json"))
        val names = VaultNames(ArtistBook.load(vault), TagBook.load(vault))
        val f = Filter(starredOnly = true)
        assertEquals(1, f.condCount)
        val res = f.apply(listOf(withStar, withoutStar), names, tax)
        assertEquals(listOf("a1"), res.map { it.id })
    }

    @Test
    fun `filterPresets round-trips unsorted folder and sanitizes dangling refs`() {
        val vault = tmp.newFolder("preset_vault")
        val tax = Taxonomy(File(vault, "meta/taxonomy.json"))
        val w = tax.addWorld("世界观A")
        val r = tax.addRole("角色A", w.id)
        val tags = TagBook.load(vault)
        tags.ensure("立绘")
        val folders = FolderBook.load(vault)

        val orig = Filter(
            worldId = w.id,
            folderId = UNSORTED_FOLDER,
            roleIds = setOf(r.id, "deleted_role"),
            roleMode = RoleMode.Or,
            tags = setOf("立绘", "deleted_tag"),
            gaps = setOf(Gap.NoPrice),
            query = "关键词",
            priceMin = 50L,
            starredOnly = true,
            kind = KindFilter.All,
        )
        val encoded = FilterPresets.encode(listOf(FilterPreset("测试预设", orig)))
        val decoded = FilterPresets.decode(encoded)
        assertEquals(1, decoded.size)
        assertEquals(UNSORTED_FOLDER, decoded[0].filter.folderId)
        assertTrue(decoded[0].filter.starredOnly)
        assertEquals(KindFilter.All, decoded[0].filter.kind)

        val clean = FilterPresets.sanitize(decoded[0].filter, tax, tags, folders)
        assertEquals(w.id, clean.worldId)
        assertEquals(UNSORTED_FOLDER, clean.folderId)
        assertEquals(setOf(r.id), clean.roleIds)
        assertEquals(setOf("立绘"), clean.tags)
        assertEquals("世界观A · 未分类", FilterPresets.autoName(clean, tax, tags, folders))
    }

    @Test
    fun `purge protects live and trash refs, isolates and empties only trash`() = runBlocking {
        val vault = tmp.newFolder("purge_vault")
        val artDir = File(vault, "meta/artworks").apply { mkdirs() }
        val trashSlotDir = File(vault, "meta/artworks/.trash").apply { mkdirs() }
        val trashVerDir = File(vault, "meta/artworks/.trash/versions").apply { mkdirs() }
        val blobsDir = File(vault, "blobs").apply { mkdirs() }
        val thumbsDir = File(vault, "thumbs").apply { mkdirs() }

        fun writeBlob(sha: String) {
            val f = File(blobsDir, "${sha.take(2)}/$sha.png")
            f.parentFile?.mkdirs()
            f.writeBytes(byteArrayOf(1, 2, 3, 4))
            File(thumbsDir, "$sha.w640.webp").writeBytes(byteArrayOf(5, 6))
        }

        val liveSha = "aa1111"
        val trashSlotSha = "bb2222"
        val trashVerSha = "cc3333"
        val orphanSha = "dd4444"
        listOf(liveSha, trashSlotSha, trashVerSha, orphanSha).forEach(::writeBlob)

        File(artDir, "a1.json").writeText(
            """{"id":"a1","versions":[{"id":"v1","blob":"$liveSha","ext":"png","w":10,"h":10,"is_primary":true}]}"""
        )
        File(trashSlotDir, "a2.json").writeText(
            """{"id":"a2","versions":[{"id":"v2","blob":"$trashSlotSha","ext":"png","w":10,"h":10,"is_primary":true}]}"""
        )
        File(trashVerDir, "v3.json").writeText(
            """{"type":"version","art_id":"a1","art_title":"t","version":{"id":"v3","blob":"$trashVerSha","ext":"png","w":10,"h":10,"is_primary":false}}"""
        )

        val lib = Library(artDir, thumbsDir, blobsDir, demo = false)
        val r1 = Purge.scan(vault, lib)
        assertEquals(3, r1.referencedCount)
        assertEquals(1, r1.orphanBlobs.size)
        assertEquals("$orphanSha.png", r1.orphanBlobs.first().name)
        assertEquals(1, r1.orphanThumbs.size)

        val iso = Purge.isolate(vault, r1)
        assertEquals(2, iso.succeeded)
        assertEquals(0, iso.failed)
        assertTrue(File(blobsDir, ".trash/dd/$orphanSha.png").isFile)
        assertTrue(File(thumbsDir, ".trash/$orphanSha.w640.webp").isFile)

        val r2 = Purge.scan(vault, lib)
        assertEquals(0, r2.orphanTotalCount)
        assertEquals(1, r2.isolatedBlobs.size)
        assertEquals(1, r2.isolatedThumbs.size)

        val del = Purge.emptyTrash(vault, r2)
        assertEquals(2, del.succeeded)
        assertEquals(0, del.failed)
        assertFalse(File(blobsDir, ".trash/dd/$orphanSha.png").exists())
        // Live & trash-referenced blobs remain untouched
        assertTrue(File(blobsDir, "aa/$liveSha.png").isFile)
        assertTrue(File(blobsDir, "bb/$trashSlotSha.png").isFile)
        assertTrue(File(blobsDir, "cc/$trashVerSha.png").isFile)
    }

    @Test
    fun `folderBook reorder persists user order and preserves system folders`() {
        val vault = tmp.newFolder("folder_order_vault")
        val fb = FolderBook.load(vault)
        fb.ensureSystem()
        val f1 = fb.ensure("甲")!!
        val f2 = fb.ensure("乙")!!
        val f3 = fb.ensure("丙")!!

        assertTrue(fb.reorder(listOf(f3, f1, f2)))
        val reloaded = FolderBook.load(vault)
        val userIds = reloaded.all.filter { it.system == null }.map { it.id }
        val sysKeys = reloaded.all.mapNotNull { it.system }.toSet()
        assertEquals(listOf(f3, f1, f2), userIds)
        assertEquals(setOf(SYS_NON_ART_DERIVED, SYS_NON_ART_PICREW, SYS_NON_ART_SHEET), sysKeys)
    }

    @Test
    fun `nonArt folder migration preserves legacy ids and defaultLinkLabels match rules`() {
        val vault = tmp.newFolder("nonart_migrate_vault")
        val meta = File(vault, "meta").apply { mkdirs() }
        File(meta, "folders.json").writeText(
            """
            {
              "version": 1,
              "folders": [
                {"id": "f_der", "name": "制品", "system": "derived"},
                {"id": "f_fill", "name": "制图", "system": "fill"}
              ]
            }
            """.trimIndent(),
        )
        val fb = FolderBook.load(vault)
        assertTrue(fb.ensureSystem())
        val reloaded = FolderBook.load(vault)
        assertEquals("制品", reloaded.byId("f_der")?.name)
        assertEquals(SYS_NON_ART_DERIVED, reloaded.byId("f_der")?.system)
        // 旧「制图」原地归入「表格」，id 不变
        assertEquals("表格", reloaded.byId("f_fill")?.name)
        assertEquals(SYS_NON_ART_SHEET, reloaded.byId("f_fill")?.system)
        assertTrue(reloaded.defaultNonArtFolder(SYS_NON_ART_PICREW) != null)

        // 自定义非稿件分类支持新建、改名、删除
        val customId = reloaded.ensureNonArt("周边")!!
        assertTrue(reloaded.byId(customId)!!.isNonArt)
        assertTrue(reloaded.byId(customId)!!.canModify)
        assertTrue(reloaded.rename(customId, "谷子"))
        assertEquals("谷子", reloaded.byId(customId)?.name)
        assertTrue(reloaded.delete(customId))
        assertTrue(reloaded.byId(customId) == null)

        // 默认关系标签规则
        assertEquals(listOf("设定图", "公式立绘"), defaultLinkLabels(ArtKind.Artwork, ArtKind.Artwork))
        assertEquals(listOf("制品", "表格", "捏人"), defaultLinkLabels(ArtKind.Artwork, ArtKind.NonArt))
        assertEquals(listOf("制品", "表格", "捏人"), defaultLinkLabels(ArtKind.NonArt, ArtKind.Artwork))
        assertEquals(emptyList<String>(), defaultLinkLabels(ArtKind.NonArt, ArtKind.NonArt))
    }

    @Test
    fun `taxonomy role relations persist and cascade clean on role delete`() {
        val vault = tmp.newFolder("role_rel_vault")
        val taxFile = File(File(vault, "meta").apply { mkdirs() }, "taxonomy.json")
        val tax = Taxonomy(taxFile).load()
        val w = tax.addWorld("星海")
        val rA = tax.addRole("阿尔法", w.id)
        val rB = tax.addRole("贝塔", w.id)
        val rC = tax.addRole("伽马", null)

        val rel1 = tax.addRelation(rA.id, rB.id, "CP", directed = false, note = "官配")
        val rel2 = tax.addRelation(rA.id, rC.id, "师徒", directed = true)
        assertTrue(rel1 != null && rel2 != null)
        // 禁止自关联
        assertTrue(tax.addRelation(rA.id, rA.id, "CP") == null)

        val reloaded = Taxonomy(taxFile).load()
        assertEquals(2, reloaded.relations.size)
        assertEquals(2, reloaded.relationsOf(rA.id).size)
        assertEquals(1, reloaded.relationsOf(rB.id).size)
        assertEquals("官配", reloaded.relations.first { it.id == rel1!!.id }.note)

        assertTrue(reloaded.updateRelation(rel1!!.id, "挚友", directed = false, note = "青梅竹马"))
        assertEquals("挚友", Taxonomy(taxFile).load().relations.first { it.id == rel1.id }.label)

        // 删除角色 B 时自动清理涉及 B 的关系边
        assertTrue(reloaded.deleteRoleEntity(rB.id))
        val afterDel = Taxonomy(taxFile).load()
        assertEquals(1, afterDel.relations.size)
        assertEquals(rC.id, afterDel.relations.first().toId)
    }

    @Test
    fun `themePreset falls back safely and drives top-level tokens`() {
        assertEquals(ThemePreset.WarmPaper, ThemePreset.fromId(null))
        assertEquals(ThemePreset.WarmPaper, ThemePreset.fromId("unknown_id"))
        assertEquals(ThemePreset.SageMist, ThemePreset.fromId("mist_blue"))
        assertEquals(4, ThemePreset.entries.size)
        assertEquals(
            listOf(ThemePreset.WarmPaper, ThemePreset.SageMist, ThemePreset.AmberNight, ThemePreset.SlateBlue),
            ThemePreset.entries,
        )
        ThemePreset.entries.forEach { p ->
            assertEquals(p, ThemePreset.fromId(p.id))
            ThemeState.apply(p.id)
            assertEquals(p.palette.accent, Accent)
            assertEquals(p.palette.ink, Ink)
        }
        ThemeState.apply(ThemePreset.WarmPaper.id)
    }

    @Test
    fun `operationJournal lastTouchedArtId falls back to previous art after undo`() = runBlocking {
        val vault = tmp.newFolder("undo_last_vault")
        val f1 = File(vault, "meta/artworks/art1.json").apply {
            parentFile?.mkdirs()
            writeText("""{"id":"art1","title":"旧1","versions":[]}""")
        }
        val f2 = File(vault, "meta/artworks/art2.json").apply {
            writeText("""{"id":"art2","title":"旧2","versions":[]}""")
        }
        OperationJournal.run(vault, "art", "改1") {
            writeJsonAtomic(f1, JSONObject("""{"id":"art1","title":"新1","versions":[]}"""))
        }
        Thread.sleep(5)
        OperationJournal.run(vault, "art", "改2") {
            writeJsonAtomic(f2, JSONObject("""{"id":"art2","title":"新2","versions":[]}"""))
        }
        val valid = setOf("art1", "art2")
        assertEquals("art2", OperationJournal.lastTouchedArtId(vault, valid))

        OperationJournal.undoLatest(vault)
        assertEquals("art1", OperationJournal.lastTouchedArtId(vault, valid))
    }

    @Test
    fun `moveVersionsToArt appends to target, preserves primaries, and supports undo`() = runBlocking {
        val vault = tmp.newFolder("move_ver_vault")
        val artDir = File(vault, "meta/artworks").apply { mkdirs() }
        File(artDir, "src1.json").writeText(
            """{"id":"src1","title":"源稿","versions":[
                {"id":"v1","blob":"b1","label":"主图","ext":"png","w":10,"h":10,"is_primary":true},
                {"id":"v2","blob":"b2","label":"拆分版","ext":"png","w":10,"h":10,"is_primary":false}
            ]}"""
        )
        File(artDir, "dst1.json").writeText(
            """{"id":"dst1","title":"目标稿","versions":[
                {"id":"v9","blob":"b9","label":"目标主图","ext":"png","w":10,"h":10,"is_primary":true}
            ]}"""
        )

        val moved = OperationJournal.run(vault, "art", "移入版本") {
            ArtworkCommands.moveVersionsToArt(vault, "src1", "dst1", listOf("v2"))
        }
        assertEquals(1, moved)

        val srcAfter = parseArt(File(artDir, "src1.json").readText())!!
        val dstAfter = parseArt(File(artDir, "dst1.json").readText())!!
        assertEquals(listOf("v1"), srcAfter.versions.map { it.id })
        assertEquals(listOf("v9", "v2"), dstAfter.versions.map { it.id })
        assertEquals("v9", dstAfter.primary?.id)

        OperationJournal.undoLatest(vault)
        val srcUndo = parseArt(File(artDir, "src1.json").readText())!!
        val dstUndo = parseArt(File(artDir, "dst1.json").readText())!!
        assertEquals(listOf("v1", "v2"), srcUndo.versions.map { it.id })
        assertEquals(listOf("v9"), dstUndo.versions.map { it.id })
    }

    @Test
    fun `dates sortKey normalizes UTC and timezone offsets to same instant`() {
        val utc = Dates.sortKey("2026-11-22T08:15:30Z")
        val utcFrac = Dates.sortKey("2026-11-22T08:15:30.456Z")
        val plus8 = Dates.sortKey("2026-11-22T16:15:30+08:00")
        val minus5 = Dates.sortKey("2026-11-22T03:15:30-05:00")
        assertEquals(utc, utcFrac)
        assertEquals(utc, plus8)
        assertEquals(utc, minus5)

        val laterUtc = Dates.sortKey("2026-11-22T08:16:00Z")
        assertTrue(laterUtc > plus8)
        assertEquals(Long.MIN_VALUE, Dates.sortKey(null))
        assertEquals(Long.MIN_VALUE, Dates.sortKey("not-a-date"))
    }

    @Test
    fun `similarDetector dual dHash filters degenerate, checks aspect, and avoids chaining`() {
        // 棋盘/条纹混合结构，确保 128-bit 指纹非退化
        val hBase = SimilarDetector.DualHash(0x0F0F_3333_5555_AAAAuL.toLong(), 0x3333_5555_0F0F_C3C3uL.toLong())
        val hNear = SimilarDetector.DualHash(hBase.h xor 0b111L, hBase.v xor 0b10L) // dist = 4
        val hFar = SimilarDetector.DualHash(hBase.h.inv(), hBase.v.inv()) // dist = 128
        val hFlat = SimilarDetector.DualHash(0L, 0L) // 退化纯色图

        assertEquals(4, SimilarDetector.hamming(hBase, hNear))
        assertEquals(128, SimilarDetector.hamming(hBase, hFar))
        assertTrue(SimilarDetector.isDegenerate(hFlat))
        assertFalse(SimilarDetector.isDegenerate(hBase))

        fun dummy(id: String) = Art(
            id = id,
            title = id,
            artistId = null,
            roleIds = emptyList(),
            tagIds = emptyList(),
            worldId = null,
            folderId = null,
            priceTotal = null,
            receivedAt = "2026-11-22",
            updatedAt = null,
            platform = "",
            note = "",
            versions = emptyList(),
        )

        val groups = SimilarDetector.groupByHash(
            listOf(
                SimilarDetector.Entry(dummy("a"), hBase, aspect = 0.75f),
                SimilarDetector.Entry(dummy("b"), hNear, aspect = 0.76f),
                // 同指纹但宽高比差异极大（横图 vs 竖图），应被宽高比守卫拦掉
                SimilarDetector.Entry(dummy("wide"), hBase, aspect = 1.80f),
                // 退化纯色图两张，不应被聚成假 100% 组
                SimilarDetector.Entry(dummy("flat1"), hFlat, aspect = 1.0f),
                SimilarDetector.Entry(dummy("flat2"), hFlat, aspect = 1.0f),
                SimilarDetector.Entry(dummy("c"), hFar, aspect = 0.75f),
            ),
            maxDistance = 12,
        )
        assertEquals(1, groups.size)
        assertEquals(setOf("a", "b"), groups.first().arts.map { it.id }.toSet())
        assertEquals(4, groups.first().avgDistance)
    }

    @Test
    fun `filter excludedTags excludes single or multiple tags and round-trips in presets`() {
        val vault = tmp.newFolder("filter_vault")
        val tax = Taxonomy(File(vault, "meta/taxonomy.json"))
        val artists = ArtistBook.load(vault)
        val tags = TagBook.load(vault)
        val folders = FolderBook.load(vault)
        val tStand = tags.ensure("立绘")!!
        val tDraft = tags.ensure("草稿")!!
        val tDoodle = tags.ensure("涂鸦")!!
        val names = VaultNames(artists, tags)

        val a1 = sampleArt(id = "01A", title = "立绘成图").copy(tagIds = listOf(tStand))
        val a2 = sampleArt(id = "01B", title = "立绘草稿").copy(tagIds = listOf(tStand, tDraft))
        val a3 = sampleArt(id = "01C", title = "涂鸦").copy(tagIds = listOf(tDoodle))
        val a4 = sampleArt(id = "01D", title = "无标签").copy(tagIds = emptyList())
        val all = listOf(a1, a2, a3, a4)

        // 排除单个标签
        val fSingle = Filter(excludedTags = setOf("草稿"))
        assertEquals(1, fSingle.condCount)
        assertEquals(setOf("01A", "01C", "01D"), fSingle.apply(all, names, tax).map { it.id }.toSet())

        // 排除多个标签（NOR：只要命中任意一个就不展示）
        val fMulti = Filter(excludedTags = setOf("草稿", "涂鸦"))
        assertEquals(setOf("01A", "01D"), fMulti.apply(all, names, tax).map { it.id }.toSet())

        // 复合筛选：包含「立绘」且排除「草稿」
        val fCombo = Filter(tags = setOf("立绘"), excludedTags = setOf("草稿"))
        assertEquals(2, fCombo.condCount)
        assertEquals(listOf("01A"), fCombo.apply(all, names, tax).map { it.id })

        // 预设序列化、自动命名与清理失效标签
        assertEquals("不含 草稿", FilterPresets.autoName(fSingle, tax, tags, folders))
        val encoded = FilterPresets.encode(listOf(FilterPreset("测试", fCombo)))
        val decoded = FilterPresets.decode(encoded)
        assertEquals(1, decoded.size)
        assertEquals(setOf("立绘"), decoded.first().filter.tags)
        assertEquals(setOf("草稿"), decoded.first().filter.excludedTags)

        val cleaned = FilterPresets.sanitize(
            Filter(excludedTags = setOf("草稿", "已删标签")),
            tax,
            tags,
            folders,
        )
        assertEquals(setOf("草稿"), cleaned.excludedTags)
    }

    @Test
    fun `filter excludedRoleIds excludes single or multiple roles and round-trips in presets`() {
        val vault = tmp.newFolder("role_filter_vault")
        val tax = Taxonomy(File(vault, "meta/taxonomy.json"))
        val w = tax.addWorld("世界")
        val rA = tax.addRole("角色A", w.id)
        val rB = tax.addRole("角色B", w.id)
        val rC = tax.addRole("角色C", w.id)
        val names = VaultNames(ArtistBook.load(vault), TagBook.load(vault))
        val tags = TagBook.load(vault)
        val folders = FolderBook.load(vault)

        val a1 = sampleArt(id = "01R1", roleIds = listOf(rA.id))
        val a2 = sampleArt(id = "01R2", roleIds = listOf(rA.id, rB.id))
        val a3 = sampleArt(id = "01R3", roleIds = listOf(rC.id))
        val a4 = sampleArt(id = "01R4", roleIds = emptyList())
        val all = listOf(a1, a2, a3, a4)

        // 排除单个角色
        val fSingle = Filter(excludedRoleIds = setOf(rB.id))
        assertEquals(1, fSingle.condCount)
        assertEquals(setOf("01R1", "01R3", "01R4"), fSingle.apply(all, names, tax).map { it.id }.toSet())

        // 排除多个角色
        val fMulti = Filter(excludedRoleIds = setOf(rB.id, rC.id))
        assertEquals(setOf("01R1", "01R4"), fMulti.apply(all, names, tax).map { it.id }.toSet())

        // 复合筛选：含角色A 且不含角色B
        val fCombo = Filter(roleIds = setOf(rA.id), excludedRoleIds = setOf(rB.id))
        assertEquals(2, fCombo.condCount)
        assertEquals(listOf("01R1"), fCombo.apply(all, names, tax).map { it.id })

        // 预设序列化、自动命名与清理已删角色
        assertEquals("不含 角色B", FilterPresets.autoName(fSingle, tax, tags, folders))
        val decoded = FilterPresets.decode(FilterPresets.encode(listOf(FilterPreset("测试", fCombo))))
        assertEquals(setOf(rA.id), decoded.first().filter.roleIds)
        assertEquals(setOf(rB.id), decoded.first().filter.excludedRoleIds)
        val cleaned = FilterPresets.sanitize(Filter(excludedRoleIds = setOf(rB.id, "deleted_role")), tax, tags, folders)
        assertEquals(setOf(rB.id), cleaned.excludedRoleIds)
    }

    @Test
    fun `tagBook groups persist, reorder, assign, and clear groupId on delete`() {
        val vault = tmp.newFolder("tag_group_vault")
        val book = TagBook.load(vault)
        val g1 = book.addGroup("风格")!!
        val g2 = book.addGroup("构图")!!
        assertEquals(null, book.addGroup("风格")) // 禁止重名

        val t1 = book.ensure("厚涂")!!
        val t2 = book.ensure("立绘")!!
        assertTrue(book.setTagGroup(t1, g1.id))
        assertTrue(book.setTagGroup(t2, g2.id))
        assertTrue(book.renameGroup(g1.id, "画风"))
        assertTrue(book.reorderGroups(listOf(g2.id, g1.id)))

        // 重新从磁盘加载校验持久化
        val reloaded = TagBook.load(vault)
        assertEquals(listOf("构图", "画风"), reloaded.groups.map { it.name })
        assertEquals(g1.id, reloaded.byId(t1)?.groupId)
        assertEquals(g2.id, reloaded.byId(t2)?.groupId)

        // 删除分组后，组内标签回到未分组（groupId == null），标签本身保留
        assertTrue(reloaded.deleteGroup(g1.id))
        val afterDel = TagBook.load(vault)
        assertEquals(listOf("构图"), afterDel.groups.map { it.name })
        assertEquals(null, afterDel.byId(t1)?.groupId)
        assertEquals("厚涂", afterDel.byId(t1)?.name)
        assertEquals(g2.id, afterDel.byId(t2)?.groupId)

        // 批量设置组内成员：t1 移入 g2、t2 移出回未分组
        assertTrue(afterDel.setGroupMembers(g2.id, setOf(t1)))
        val afterBatch = TagBook.load(vault)
        assertEquals(g2.id, afterBatch.byId(t1)?.groupId)
        assertEquals(null, afterBatch.byId(t2)?.groupId)
    }

    @Test
    fun `filter excludedFolderIds excludes unsorted and user folders and round-trips in presets`() {
        val vault = tmp.newFolder("folder_filter_vault")
        val tax = Taxonomy(File(vault, "meta/taxonomy.json"))
        val names = VaultNames(ArtistBook.load(vault), TagBook.load(vault))
        val tags = TagBook.load(vault)
        val folders = FolderBook.load(vault)
        val f1 = folders.ensure("原创")!!
        val f2 = folders.ensure("同人")!!

        val a1 = sampleArt(id = "01F1", folderId = f1)
        val a2 = sampleArt(id = "01F2", folderId = f2)
        val a3 = sampleArt(id = "01F3", folderId = null)
        val all = listOf(a1, a2, a3)

        // 排除未分类
        val fExUnsorted = Filter(excludedFolderIds = setOf(UNSORTED_FOLDER))
        assertEquals(1, fExUnsorted.condCount)
        assertEquals(setOf("01F1", "01F2"), fExUnsorted.apply(all, names, tax).map { it.id }.toSet())

        // 同时排除未分类和原创
        val fExMulti = Filter(excludedFolderIds = setOf(UNSORTED_FOLDER, f1))
        assertEquals(listOf("01F2"), fExMulti.apply(all, names, tax).map { it.id })

        // 预设往返保留 UNSORTED_FOLDER 空串，并清理已删文件夹
        assertEquals("不含 未分类", FilterPresets.autoName(fExUnsorted, tax, tags, folders))
        val decoded = FilterPresets.decode(FilterPresets.encode(listOf(FilterPreset("排文件夹", fExMulti))))
        assertEquals(setOf(UNSORTED_FOLDER, f1), decoded.first().filter.excludedFolderIds)
        val cleaned = FilterPresets.sanitize(
            Filter(excludedFolderIds = setOf(UNSORTED_FOLDER, f1, "deleted_folder")),
            tax,
            tags,
            folders,
        )
        assertEquals(setOf(UNSORTED_FOLDER, f1), cleaned.excludedFolderIds)
    }

    @Test
    fun `merge unions tag_ids from all merged slots preserving primary order`() = runBlocking {
        val vault = tmp.newFolder("merge_tags_vault")
        val artDir = File(vault, "meta/artworks").apply { mkdirs() }
        File(artDir, "01M1.json").writeText(
            """{"id":"01M1","title":"主槽","tag_ids":["t1","t2"],"versions":[{"id":"v1","blob":"b1","label":"正图","ext":"png","w":10,"h":10,"is_primary":true}]}"""
        )
        File(artDir, "01M2.json").writeText(
            """{"id":"01M2","title":"副槽","tag_ids":["t2","t3"],"versions":[{"id":"v2","blob":"b2","label":"差分","ext":"png","w":10,"h":10,"is_primary":true}]}"""
        )
        val res = ArtworkCommands.merge(vault, listOf("01M1", "01M2"), primaryId = "01M1")
        assertTrue(res.ok)
        val mergedJson = JSONObject(File(artDir, "01M1.json").readText())
        val tagArr = mergedJson.getJSONArray("tag_ids")
        val tagIds = (0 until tagArr.length()).map { tagArr.getString(it) }
        assertEquals(listOf("t1", "t2", "t3"), tagIds)
    }

    @Test
    fun `folderBatchScan guards self dirs, ignores noise, counts non-images, prunes vault, and maps subfolders`() {
        val parent = tmp.newFolder("pictures_root")
        val vault = File(parent, "ArtVault").apply { VaultLocator.initVault(this) }
        File(vault, "相册/测试").mkdirs()
        File(vault, "blobs/aa").apply { mkdirs(); File(this, "aa11.png").writeBytes(byteArrayOf(1, 2)) }

        // 1. 自身与内部目录防呆拦截
        assertTrue(checkForbiddenScanSource(vault, vault) != null)
        assertTrue(checkForbiddenScanSource(File(vault, "blobs"), vault) != null)
        assertTrue(checkForbiddenScanSource(File(vault, "blobs/aa"), vault) != null)
        assertTrue(checkForbiddenScanSource(File(vault, "相册/测试"), vault) != null)
        assertEquals(null, checkForbiddenScanSource(parent, vault))

        // 2. 构造混合测试源目录（含散图、两级子目录、隐藏目录、系统噪音文件、.psd/.zip 非图片、以及库目录子树）
        File(parent, "loose.png").writeBytes(byteArrayOf(1, 2, 3))
        File(parent, ".nomedia").createNewFile()
        File(parent, "Thumbs.db").writeBytes(byteArrayOf(9))
        File(parent, "desktop.ini").writeBytes(byteArrayOf(9))
        File(parent, "工程1.psd").writeBytes(byteArrayOf(4, 5))
        File(parent, "工程2.psd").writeBytes(byteArrayOf(4, 5))
        File(parent, "打包.zip").writeBytes(byteArrayOf(6, 7))

        val subNormal = File(parent, "奇幻企划/精草").apply { mkdirs() }
        File(subNormal, "01.jpg").writeBytes(byteArrayOf(10, 11))
        val subDerived = File(parent, "制品").apply { mkdirs() }
        File(subDerived, "badge.webp").writeBytes(byteArrayOf(12, 13))
        val hiddenDir = File(parent, ".stversions").apply { mkdirs() }
        File(hiddenDir, "old.png").writeBytes(byteArrayOf(99))

        // 不含子文件夹：只扫出根目录 loose.png，跳过子目录图片但仍统计根目录非图片
        val flat = preScanLocalFolder(parent, vault, includeSubdirs = false, supportAvif = true)
        assertEquals(1, flat.images.size)
        assertEquals(null, flat.images.first().firstSubdir)
        assertEquals(3, flat.nonImageCount)

        // 含子文件夹：自动剪枝跳过 vault 子树与 .stversions，忽略 .nomedia/Thumbs.db/desktop.ini
        val rec = preScanLocalFolder(parent, vault, includeSubdirs = true, supportAvif = true)
        assertEquals(3, rec.images.size)
        val byName = rec.images.associate { it.file.name to it.firstSubdir }
        assertEquals(null, byName["loose.png"])
        assertEquals("奇幻企划", byName["01.jpg"]) // 二级子目录仍归入第一级子目录名
        assertEquals("制品", byName["badge.webp"])
        assertEquals(setOf("奇幻企划", "制品"), rec.subDirNames)
        assertEquals(3, rec.nonImageCount)
        assertEquals(listOf("psd" to 2, "zip" to 1), rec.nonImageExtCounts)

        // 3. 子目录归档映射：散图/未分类 -> null；「制品」命中系统非稿件分类 -> NonArt；普通目录 -> 新建普通归档
        val folders = FolderBook.load(vault).also { it.ensureSystem() }
        val fallbackId = folders.ensure("默认箱")!!

        assertEquals(ArtKind.Artwork to fallbackId, resolveSubfolderMapping(null, mapSubfolder = true, fallbackFolderId = fallbackId, folders = folders))
        assertEquals(ArtKind.Artwork to null, resolveSubfolderMapping("未分类", mapSubfolder = true, fallbackFolderId = fallbackId, folders = folders))

        val (derKind, derFid) = resolveSubfolderMapping("制品", mapSubfolder = true, fallbackFolderId = fallbackId, folders = folders)
        assertEquals(ArtKind.NonArt, derKind)
        assertEquals(folders.defaultNonArtFolder(SYS_NON_ART_DERIVED)?.id, derFid)

        val (artKind, artFid) = resolveSubfolderMapping("奇幻企划", mapSubfolder = true, fallbackFolderId = fallbackId, folders = folders)
        assertEquals(ArtKind.Artwork, artKind)
        assertTrue(artFid != null && folders.byId(artFid)?.isNonArt == false)

        // 4. 扩展名归一化兼容 heif / avif
        assertEquals("heic", extOfMimeOrName("image/heif", "photo.HEIF"))
        assertEquals("avif", extOfMimeOrName("image/avif", "art.avif"))
        assertEquals("avif", extOfMimeOrName("", "art.AVIF"))

        // 5. 自绘月历固定 42 格（周日起始）边界校验
        val nov2026 = com.yejing.artvault.ui.component.buildCalendarCells(java.time.YearMonth.of(2026, 11))
        assertEquals(42, nov2026.size)
        // 2026-11-01 恰为周日 -> 首格即为 11-01 且 inCurrentMonth = true
        assertEquals(java.time.LocalDate.of(2026, 11, 1), nov2026.first().date)
        assertTrue(nov2026.first().inCurrentMonth)
        assertFalse(nov2026.last().inCurrentMonth)

        val feb2024 = com.yejing.artvault.ui.component.buildCalendarCells(java.time.YearMonth.of(2024, 2))
        assertEquals(42, feb2024.size)
        assertEquals(29, feb2024.count { it.inCurrentMonth })

        // 6. 拦截 Android/data 等卸载即清空目录，放行正常公共目录（含名字带 Android 的普通目录）
        assertTrue(isUnsafeAppScopedPath(File("/storage/emulated/0/Android/data/com.yejing.artvault/files")))
        assertTrue(isUnsafeAppScopedPath(File("/storage/emulated/0/android/media/com.tencent.mm")))
        assertTrue(isUnsafeAppScopedPath(File("/data/user/0/com.yejing.artvault/files")))
        assertFalse(isUnsafeAppScopedPath(File("/storage/emulated/0/ArtVault")))
        assertFalse(isUnsafeAppScopedPath(File("/storage/emulated/0/Pictures/AndroidArt")))

        // 7. 冷启动清理过期 .staging/*.part 残片，保留新鲜正在写入的分片
        val staging = File(vault, "blobs/.staging").apply { mkdirs() }
        val stalePart = File(staging, "in.old.part").apply {
            writeBytes(byteArrayOf(1, 2))
            setLastModified(1_000_000L)
        }
        val freshPart = File(staging, "in.fresh.part").apply {
            writeBytes(byteArrayOf(3, 4))
            setLastModified(9_900_000L)
        }
        assertEquals(1, cleanStaleStagingParts(vault, maxAgeMs = 3_600_000L, nowMs = 10_000_000L))
        assertFalse(stalePart.exists())
        assertTrue(freshPart.exists())
    }

    @Test
    fun `batch assign clears world, removes specific roles and tags without ghost entities, and supports undo`() = runBlocking {
        val vault = tmp.newFolder("batch_remove_vault")
        val tax = Taxonomy(File(vault, "meta/taxonomy.json"))
        val w1 = tax.addWorld("苍穹界")
        val rA = tax.addRole("阿绫", w1.id)
        val rB = tax.addRole("白夜", w1.id)
        val rC = tax.addRole("赤霄", w1.id)
        val artists = ArtistBook.load(vault)
        val tags = TagBook.load(vault)
        val tStand = tags.ensure("立绘")!!
        val tDraft = tags.ensure("草稿")!!
        val tBg = tags.ensure("带背景")!!

        val artDir = File(vault, "meta/artworks").apply { mkdirs() }
        File(artDir, "01A.json").writeText(
            """{"id":"01A","title":"双人草稿","world_id":"${w1.id}","character_ids":["${rA.id}","${rB.id}"],"tag_ids":["$tStand","$tDraft"],"versions":[{"id":"v1","blob":"b1","label":"主图","ext":"png","w":10,"h":10,"is_primary":true}]}"""
        )
        File(artDir, "01B.json").writeText(
            """{"id":"01B","title":"单人成图","world_id":"${w1.id}","character_ids":["${rB.id}","${rC.id}"],"tag_ids":["$tStand","$tBg"],"versions":[{"id":"v2","blob":"b2","label":"主图","ext":"png","w":10,"h":10,"is_primary":true}]}"""
        )

        // 空的 Add / Remove 视为无实质改动（isEmpty = true），而 Clear / 清空世界观立即可执行
        assertTrue(AssignPatch(roleMode = FieldMode.Remove, roleIds = emptyList()).isEmpty)
        assertTrue(AssignPatch(tagMode = FieldMode.Remove, tags = emptyList()).isEmpty)
        assertFalse(AssignPatch(worldId = "").isEmpty)
        assertFalse(AssignPatch(roleMode = FieldMode.Clear).isEmpty)
        assertFalse(AssignPatch(tagMode = FieldMode.Clear).isEmpty)

        // 1. 批量清空世界观 + 移除指定角色 rB + 移除指定标签「草稿」（附带一个不存在的名字，确认不会新建幽灵标签实体）
        val tagCountBefore = tags.all.size
        OperationJournal.run(vault, "art", "批量移除字段") {
            ArtworkCommands.assign(
                root = vault,
                ids = listOf("01A", "01B"),
                patch = AssignPatch(
                    worldId = "",
                    roleMode = FieldMode.Remove,
                    roleIds = listOf(rB.id),
                    tagMode = FieldMode.Remove,
                    tags = listOf("草稿", "根本不存在的标签"),
                ),
                artists = artists,
                tags = tags,
                tax = tax,
            )
        }
        assertEquals(tagCountBefore, tags.all.size)
        assertEquals(null, tags.byName("根本不存在的标签"))

        val aAfter = parseArt(File(artDir, "01A.json").readText())!!
        val bAfter = parseArt(File(artDir, "01B.json").readText())!!
        assertEquals(null, aAfter.worldId)
        assertEquals(null, bAfter.worldId)
        assertEquals(listOf(rA.id), aAfter.roleIds)
        assertEquals(listOf(rC.id), bAfter.roleIds)
        assertEquals(listOf(tStand), aAfter.tagIds)
        assertEquals(listOf(tStand, tBg), bAfter.tagIds)

        // 2. 撤销应完整还原世界观、角色与标签
        OperationJournal.undoLatest(vault)
        val aUndo = parseArt(File(artDir, "01A.json").readText())!!
        val bUndo = parseArt(File(artDir, "01B.json").readText())!!
        assertEquals(w1.id, aUndo.worldId)
        assertEquals(listOf(rA.id, rB.id), aUndo.roleIds)
        assertEquals(listOf(tStand, tDraft), aUndo.tagIds)
        assertEquals(listOf(rB.id, rC.id), bUndo.roleIds)

        // 3. 批量一键清空全部角色与全部标签
        ArtworkCommands.assign(
            root = vault,
            ids = listOf("01A", "01B"),
            patch = AssignPatch(roleMode = FieldMode.Clear, tagMode = FieldMode.Clear),
            artists = artists,
            tags = tags,
            tax = tax,
        )
        assertTrue(parseArt(File(artDir, "01A.json").readText())!!.roleIds.isEmpty())
        assertTrue(parseArt(File(artDir, "01A.json").readText())!!.tagIds.isEmpty())
        assertTrue(parseArt(File(artDir, "01B.json").readText())!!.roleIds.isEmpty())
        assertTrue(parseArt(File(artDir, "01B.json").readText())!!.tagIds.isEmpty())
    }

    @Test
    fun `media picker native image ordering and alphabetical bucket grouping`() {
        // 1. 有效时间：DATE_TAKEN（含秒级脏数据折算）优先 -> DATE_MODIFIED * 1000 -> DATE_ADDED * 1000
        assertEquals(1_730_000_000_000L, effectiveMediaTimeMs(takenMs = 1_730_000_000_000L, modifiedSec = 1_700_000_000L, addedSec = 1_750_000_000L))
        assertEquals(1_720_000_000_000L, effectiveMediaTimeMs(takenMs = 1_720_000_000L, modifiedSec = 1_700_000_000L, addedSec = 1_750_000_000L))
        // 关键防退化：无 EXIF 的 PNG 即使刚被重扫导致 DATE_ADDED 最新，也按 DATE_MODIFIED 排，与原生图库一致
        assertEquals(1_700_000_000_000L, effectiveMediaTimeMs(takenMs = 0L, modifiedSec = 1_700_000_000L, addedSec = 1_760_000_000L))
        assertEquals(1_760_000_000_000L, effectiveMediaTimeMs(takenMs = 0L, modifiedSec = 0L, addedSec = 1_760_000_000L))

        val entries = listOf(
            Triple(10L, "微信", 2_000L),
            Triple(12L, "Pictures", 2_000L),
            Triple(9L, "Camera", 3_000L),
            Triple(15L, "米画师", 1_000L),
            Triple(16L, "123备份", 500L),
        )

        // 2. 同秒多图按 _ID 倒序稳定打平
        val sorted = entries.sortedWith(
            compareByDescending<Triple<Long, String, Long>> { it.third }.thenByDescending { it.first }
        )
        assertEquals(listOf(9L, 12L, 10L, 15L, 16L), sorted.map { it.first })

        // 3. 文件夹按首字母 A–Z 升序排列（中英文按拼音首字母混排，数字/符号置末 `#`），不再按张数乱跳
        val grouped = groupByInitial(sorted.map { it.second }.distinct()) { it }
        assertEquals(listOf("C", "M", "P", "W", "#"), grouped.map { it.first })
        assertEquals("Camera", grouped[0].second.single())
        assertEquals("米画师", grouped[1].second.single())
        assertEquals("Pictures", grouped[2].second.single())
        assertEquals("微信", grouped[3].second.single())
        assertEquals("123备份", grouped[4].second.single())
    }
}
