package com.yejing.artvault.desktop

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
        p1.collapsedSidebarKeys = setOf("sec:tags", "w_col:w1")

        val p2 = DesktopPrefs(f)
        assertEquals("masonry", p2.gridViewMode)
        assertEquals(288, p2.sidebarWidth)
        assertEquals(410, p2.inspectorWidth)
        assertFalse(p2.autoPlayGif)
        assertEquals(setOf("sec:tags", "w_col:w1"), p2.collapsedSidebarKeys)
    }

    @Test
    fun `shared core calendar cells and pinyin initial grouping work on pure JVM`() {
        val cells = com.yejing.artvault.buildMonthCalendarCells(java.time.YearMonth.of(2026, 11))
        assertEquals(42, cells.size)
        assertEquals(java.time.LocalDate.of(2026, 11, 1), cells.first().date)

        val grouped = com.yejing.artvault.groupByInitialJvm(listOf("微信", "Camera", "米画师", "99归档")) { it }
        assertEquals(listOf("C", "M", "W", "#"), grouped.map { it.first })
    }
}
