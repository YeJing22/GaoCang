package com.yejing.artvault

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.*
import org.junit.Test

class VersionViewportTest {
    private fun version(id: String, w: Int, h: Int, blob: String = id) =
        Ver(id, blob, id, "png", w, h, hasAlpha = true, isPrimary = false)

    private val a = version("a", 1600, 2400).copy(isPrimary = true)
    private val b = version("b", 2400, 1600)
    private val c = version("c", 800, 1200)
    private val art = Art(
        id = "slot", title = "示例", receivedAt = null, priceTotal = null, platform = "", artistId = null,
        versions = listOf(a, b, c),
    )
    private val padding = IntSize(16, 12)
    private val screen = IntSize(362, 738)
    private val local = Offset(71.125f, -140.75f)

    private fun zoomed(start: Ver = a, zoom: Float = 2.6f) =
        VersionViewport(art.id, start).apply {
            resize(screen, padding)
            rawScale.floatValue = zoom
            offset.value = local
        }

    private fun assertReset(viewport: VersionViewport) {
        assertEquals(1f, viewport.rawScale.floatValue, 0f)
        assertEquals(Offset.Zero, viewport.offset.value)
    }

    @Test fun matchingCanvasRequiresPositiveExactDimensionsAndUsesLongProducts() {
        assertTrue(a.sameCanvas(c))
        assertTrue(a.sameCanvas(a.copy(id = "another")))
        assertFalse(a.sameCanvas(b))
        assertFalse(version("x", 3508, 2480).sameCanvas(version("y", 3508, 2479)))
        assertFalse(version("x", 0, 0).sameCanvas(version("y", 0, 0)))
        assertFalse(version("x", -20, -30).sameCanvas(c))
        // 两个乘积相差 2^32，使用 Int 相乘会误判相等。
        assertFalse(version("x", 65537, 65536).sameCanvas(version("y", 1, 65536)))
        assertTrue(version("x", 200000, 300000).sameCanvas(a))
    }

    @Test fun skippingALandscapeVersionKeepsTheOriginalCenterWithoutDrift() {
        for (scale in listOf(2.6f, 8f)) {
            val viewport = zoomed(zoom = scale)
            repeat(250) {
                assertFalse(viewport.canDisplay(art, b))
                assertTrue(viewport.canDisplay(art, c))
                viewport.settle(art, c)
                assertEquals("c", viewport.version.id)
                assertEquals(local, viewport.offset.value)
                viewport.settle(art, a)
            }
            assertEquals(scale, viewport.rawScale.floatValue, 0f)
            assertEquals(local, viewport.offset.value)
        }
    }

    @Test fun actuallyStoppingOnAnIncompatibleVersionClearsTheOldPose() {
        val v = zoomed()
        v.settle(art, b)
        assertReset(v)
        v.settle(art, c)
        assertReset(v)
    }

    @Test fun onlyASettledVersionCanBeComparedOrExported() {
        val v = zoomed()
        assertNull(art.viewerAtRest(1, 1, 0f, moving = true))
        assertNull(art.viewerAtRest(1, 1, 0.4f, moving = false))
        assertNull(art.viewerAtRest(1, 0, 0f, moving = false))
        assertNull(art.viewerAtRest(99, 99, 0f, moving = false))
        val target = checkNotNull(art.viewerAtRest(2, 2, 0f, moving = false))
        v.settle(art, target)
        assertEquals("c", v.version.id)
        assertEquals(local, v.offset.value)
    }

    @Test fun changingTheSourceWhileSwitchingCannotReuseTheOldGeometry() {
        val v = zoomed()
        val changed = art.copy(versions = listOf(a.copy(w = 2400, h = 1600), c))
        v.settle(changed, c)
        assertReset(v)
    }

    @Test fun unchangedVersionAndCancelledSwipeLeaveZoomAlone() {
        val v = zoomed()
        assertFalse(v.canDisplay(art, b))
        v.settle(art, a.copy(label = "重命名"))
        assertEquals(local, v.offset.value)
        assertEquals(2.6f, v.rawScale.floatValue, 0f)
        v.reset()
        v.settle(art, c)
        assertReset(v)
    }

    @Test fun sharedImageBytesDoNotReplaceVersionIdentity() {
        val variant = a.copy(id = "different", label = "另一种用途", isPrimary = false)
        val work = art.copy(versions = listOf(a, variant))
        val v = zoomed()
        v.settle(work, variant)
        assertEquals(local, v.offset.value)
        val session = DetailSession()
        session.versions[work.id] = v.version.id
        val request = checkNotNull(session.current(work))
        assertEquals(1, request.indexIn(work))
        assertEquals(0, request.indexIn(work.copy(versions = work.versions.reversed())))
        assertEquals(-1, request.indexIn(work.copy(versions = listOf(a))))
    }

    @Test fun reorderedVersionsFindTheSelectedIdAndDeletedVersionFallsBackToPrimary() {
        val v = zoomed(c)
        val reordered = art.copy(versions = listOf(c, a, b))
        assertEquals(0, reordered.viewerIndex(v.version.id))
        v.settle(reordered, reordered.versions[0])
        assertEquals(local, v.offset.value)
        val missing = art.copy(versions = listOf(b, a))
        val index = missing.viewerIndex(v.version.id)
        assertEquals(1, index)
        v.settle(missing, missing.versions[index])
        assertReset(v)
    }

    @Test fun differentWorkReplacedFileOrMissingDimensionsDoNotInheritThePose() {
        val v = zoomed()
        v.settle(art.copy(id = "other"), c)
        assertReset(v)
        for (target in listOf(a.copy(blob = "replacement"), c.copy(w = 0), c.copy(h = -1), c.copy(id = ""))) {
            val session = zoomed()
            session.settle(art.copy(versions = listOf(a, target)), target)
            assertReset(session)
        }
    }

    @Test fun resizingPreservesImageCenterUsingThePaddedFitRectangle() {
        val v = zoomed()
        // 346 × 726 的内容框宽度受限，变为 800 × 600 后高度受限。实际图宽从 346 变为 400。
        v.resize(IntSize(816, 612), padding)
        assertEquals(local.x / 346f, v.offset.value.x / 400f, 0.00001f)
        assertEquals(local.y / 519f, v.offset.value.y / 600f, 0.00001f)
        v.settle(art, c)
        v.resize(screen, padding)
        assertEquals(local.x, v.offset.value.x, 0.001f)
        assertEquals(local.y, v.offset.value.y, 0.001f)
    }

    @Test fun zoomedEdgesReclampWhenTheWindowShrinks() {
        val v = zoomed(zoom = 8f)
        v.offset.value = v.clamp(Offset(5000f, -5000f), 8f)
        assertEquals(Offset(1267f, -2583f), v.offset.value)
        v.settle(art, c)
        assertEquals(Offset(1267f, -2583f), v.offset.value)
        v.resize(IntSize(362, 350), padding)
        assertTrue(v.offset.value.x <= 1267f)
        assertEquals(-1225f, v.offset.value.y, 0.001f)
        assertEquals(Offset.Zero, v.clamp(local, 1f))
    }
}
