package com.yejing.artvault.desktop

import com.yejing.artvault.browse.preview
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DesktopImagesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `skia stores png to blob, writes w640 webp thumb, reads size and computes dual dHash`() {
        val vault = tmp.newFolder("desktop_img_vault")
        com.yejing.artvault.VaultLocator.initVault(vault)

        // 生成一张 1000x500 带透明背景与几何图案的 PNG
        val surface = Surface.makeRasterN32Premul(1000, 500)
        val c = surface.canvas
        c.clear(Color.TRANSPARENT)
        c.drawRect(Rect.makeXYWH(100f, 50f, 350f, 400f), Paint().apply { color = Color.makeRGB(201, 122, 36) })
        c.drawRect(Rect.makeXYWH(520f, 120f, 360f, 260f), Paint().apply { color = Color.makeRGB(37, 143, 112) })
        val pngBytes = surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
        val srcPng = File(tmp.root, "带背景测试.png").apply { writeBytes(pngBytes) }

        val stored = DesktopImages.storeLocalFileToVault(vault, srcPng)
        assertEquals("png", stored.ext)
        assertEquals(1000, stored.w)
        assertEquals(500, stored.h)
        assertTrue(stored.alpha)

        val thumb = File(vault, "thumbs/${stored.sha}.w640.webp")
        assertTrue(thumb.isFile)
        val thumbSize = DesktopImages.readBlobSize(thumb)
        assertEquals(640 to 320, thumbSize)

        val blob = File(vault, "blobs/${stored.sha.take(2)}/${stored.sha}.png")
        assertTrue(blob.isFile)
        assertEquals(1000 to 500, DesktopImages.readBlobSize(blob))

        val hash = DesktopImages.computeDualHash(thumb)
        assertNotNull(hash)
        assertFalse(com.yejing.artvault.SimilarCore.isDegenerate(hash!!))
    }

    @Test
    fun `marquee hit test preserves visible order and ignores tiny click jitter`() {
        val bounds = mapOf(
            "a1" to androidx.compose.ui.geometry.Rect(10f, 10f, 110f, 110f),
            "a2" to androidx.compose.ui.geometry.Rect(130f, 10f, 230f, 110f),
            "a3" to androidx.compose.ui.geometry.Rect(250f, 10f, 350f, 110f),
            "a4" to androidx.compose.ui.geometry.Rect(10f, 130f, 110f, 230f),
        )
        val order = listOf("a1", "a2", "a3", "a4")

        // 零尺寸抖动不命中
        assertEquals(emptyList<String>(), computeMarqueeHitIds(androidx.compose.ui.geometry.Rect(50f, 50f, 50.5f, 50.5f), bounds, order))

        // 横跨第一排前两张与第二排第一张
        val drag = androidx.compose.ui.geometry.Rect(60f, 60f, 180f, 160f)
        assertEquals(listOf("a1", "a2", "a4"), computeMarqueeHitIds(drag, bounds, order))
    }

    @Test
    fun `desktop prefs persists view mode, split widths, gif toggle and collapsed tree keys`() {
        val f = File(tmp.root, "prefs_test.json")
        val p1 = DesktopPrefs(f)
        p1.gridViewMode = "masonry"
        p1.sidebarWidth = 288
        p1.inspectorWidth = 410
        p1.autoPlayGif = false
        p1.hidePrices = true
        p1.matchedOrderIds = setOf("ord_1", "ord_2")
        p1.collapsedSidebarKeys = setOf("sec:tags", "w_col:w1")

        val p2 = DesktopPrefs(f)
        assertEquals("masonry", p2.gridViewMode)
        assertEquals(288, p2.sidebarWidth)
        assertEquals(410, p2.inspectorWidth)
        assertFalse(p2.autoPlayGif)
        assertTrue(p2.hidePrices)
        assertEquals(setOf("ord_1", "ord_2"), p2.matchedOrderIds)
        assertEquals(setOf("sec:tags", "w_col:w1"), p2.collapsedSidebarKeys)
        assertEquals(DesktopGridViewMode.Table, DesktopGridViewMode.fromId("table"))

        // 验证液态玻璃偏好持久化（日夜模式、强调色、侧栏图标轨、检查器记忆页签）
        p2.isDarkTheme = true
        p2.accentId = DesktopAccent.Indigo.id
        p2.sidebarCollapsed = true
        p2.inspectorTab = 2
        val p3 = DesktopPrefs(f)
        assertTrue(p3.isDarkTheme)
        assertEquals(DesktopAccent.Indigo.id, p3.accentId)
        assertTrue(p3.sidebarCollapsed)
        assertEquals(2, p3.inspectorTab)
    }

    @Test
    fun `prepareNamedExportFiles creates clean human-readable filenames without touching vault blobs`() {
        val vault = tmp.newFolder("export_test_vault")
        com.yejing.artvault.VaultLocator.initVault(vault)
        val surface = Surface.makeRasterN32Premul(64, 64)
        surface.canvas.clear(Color.makeRGB(120, 80, 200))
        val pngBytes = surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
        val srcPng = File(tmp.root, "raw.png").apply { writeBytes(pngBytes) }
        val stored = DesktopImages.storeLocalFileToVault(vault, srcPng)

        val lib = com.yejing.artvault.Library(
            File(vault, "meta/artworks"),
            File(vault, "thumbs"),
            File(vault, "blobs"),
            demo = false,
        )
        val ver = com.yejing.artvault.Ver(
            id = "v1", blob = stored.sha, label = "透明底", ext = "png",
            w = 64, h = 64, hasAlpha = false, isPrimary = true,
        )
        val art1 = com.yejing.artvault.Art(
            id = "01JTEST01", title = "阿绫:中秋贺图", receivedAt = "2026-09-15",
            priceTotal = null, platform = "", versions = listOf(ver),
        )
        val art2 = com.yejing.artvault.Art(
            id = "01JTEST02", title = "阿绫:中秋贺图", receivedAt = "2026-09-15",
            priceTotal = null, platform = "", versions = listOf(ver),
        )
        val dir = tmp.newFolder("transfers")
        val exported = DesktopOsActions.prepareNamedExportFiles(listOf(art1, art2), lib, directory = dir)
        assertEquals(2, exported.size)
        assertEquals("2026-09-15_阿绫_中秋贺图.png", exported[0].name)
        assertEquals("2026-09-15_阿绫_中秋贺图_2.png", exported[1].name)
        assertTrue(exported.all { it.isFile && it.length() == pngBytes.size.toLong() })
        exported.first().writeText("edited by another application")
        assertTrue(lib.blob(ver)!!.readBytes().contentEquals(pngBytes))
        assertTrue(exported.last().readBytes().contentEquals(pngBytes))
        val other = ver.copy(id = "v2", blob = "e".repeat(64), label = "背景版", isPrimary = false)
        val multiple = art1.copy(versions = listOf(ver, other))
        lib.thumb(other).apply { parentFile.mkdirs(); writeBytes(pngBytes) }
        assertTrue(DesktopOsActions.prepareNamedExportFiles(listOf(multiple), lib, other, dir).isEmpty())
        val alt = File(vault, "blobs/ee/${other.blob}.png").apply { parentFile.mkdirs(); writeText("alternative") }
        val extra = DesktopOsActions.prepareNamedExportFiles(listOf(multiple), lib, other, dir).single()
        assertTrue(extra.name.endsWith("_背景版.png"))
        assertEquals(alt.readText(), extra.readText())
        assertNotNull(kotlinx.coroutines.runBlocking { DesktopImages.importPreview(srcPng) })
    }

    @Test
    fun `shared core calendar cells and pinyin initial grouping work on pure JVM`() {
        val cells = com.yejing.artvault.buildMonthCalendarCells(java.time.YearMonth.of(2026, 11))
        assertEquals(42, cells.size)
        assertEquals(java.time.LocalDate.of(2026, 11, 1), cells.first().date)

        val grouped = com.yejing.artvault.groupByInitialJvm(listOf("微信", "Camera", "米画师", "99归档")) { it }
        assertEquals(listOf("C", "M", "W", "#"), grouped.map { it.first })
    }

    @Test
    fun `batch preview matches core split preservation rules`() {
        val vault = tmp.newFolder("split_warn_vault")
        com.yejing.artvault.VaultLocator.initVault(vault)
        val artists = com.yejing.artvault.ArtistBook.load(vault)
        val a1 = artists.ensure("画师甲")!!
        val a2 = artists.ensure("画师乙")!!
        val art = com.yejing.artvault.Art(
            id = "01JSPLIT01",
            title = "双人合作稿",
            receivedAt = "2026-12-01",
            priceTotal = 300L,
            platform = "米画师",
            artistId = a1,
            artistIds = listOf(a1, a2),
            artistPrices = mapOf(a1 to 200L, a2 to 100L),
            versions = emptyList(),
        )

        val tags = com.yejing.artvault.TagBook.load(vault)
        // 相同画师集合（仅调换顺序）+ 相同价格 → 不清除分账
        assertEquals(
            0,
            com.yejing.artvault.AssignPatch(artists = listOf("画师乙", "画师甲"), priceTotal = 300L).preview(listOf(art), artists, tags).clearedShares,
        )
        // 改变画师集合 → 清除分账
        assertEquals(
            1,
            com.yejing.artvault.AssignPatch(artists = listOf("画师甲")).preview(listOf(art), artists, tags).clearedShares,
        )
        // 改变总价 → 清除分账
        assertEquals(
            1,
            com.yejing.artvault.AssignPatch(priceTotal = 350L).preview(listOf(art), artists, tags).clearedShares,
        )
        // 设为自制 → 清除分账
        assertEquals(
            1,
            com.yejing.artvault.AssignPatch(selfMade = true).preview(listOf(art), artists, tags).clearedShares,
        )
    }

    @Test
    fun `desktop filmstrip builds 512x128 hi-res bitmap`() {
        val surface = Surface.makeRasterN32Premul(200, 200)
        surface.canvas.clear(Color.makeRGB(80, 140, 120))
        val pngBytes = surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
        val f1 = File(tmp.root, "fs1.png").apply { writeBytes(pngBytes) }
        val f2 = File(tmp.root, "fs2.png").apply { writeBytes(pngBytes) }

        val bmp = kotlinx.coroutines.runBlocking {
            DesktopFilmstripCache.loadOrBuild("test_hires_strip", listOf(f1, f2))
        }
        assertNotNull(bmp)
        assertEquals(512, bmp!!.width)
        assertEquals(128, bmp.height)
    }
    @Test fun mixedDropKeepsUserFilesAndPrunesInternalImages() {
        val parent = tmp.newFolder("photos")
        val root = File(parent, "vault").apply { mkdirs() }
        val file = File(parent, "art.jpg").apply { writeText("test") }
        val internal = File(root, "thumbs/preview.webp").apply { parentFile.mkdirs(); writeText("thumb") }
        val blobs = File(root, "blobs").apply { mkdirs() }
        File(blobs, "shared.png").writeText("original")
        val more = File(parent, "more").apply { mkdirs() }
        val second = File(more, "another.png").apply { writeText("second") }
        val result = DesktopOsActions.resolveImportSources(listOf(file, internal, parent, more, blobs), root)
        assertEquals(setOf(file.canonicalFile, second.canonicalFile), result.images.toSet())
        assertNotNull(result.warning)
        assertEquals(more, DesktopOsActions.resolveImportSources(listOf(more), root).folder)
        assertNotNull(DesktopOsActions.resolveImportSources(listOf(root), root).warning)
        assertTrue(DesktopOsActions.resolveImportSources(listOf(internal), root).images.isEmpty())
    }
}
