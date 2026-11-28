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
}
