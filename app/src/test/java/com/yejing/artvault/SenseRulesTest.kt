package com.yejing.artvault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SenseRulesTest {

    private fun node(
        text: String,
        id: String = "",
        x: Int = 0,
        y: Int = 0,
        w: Int = 200,
        h: Int = 40,
    ) = SenseNode(text = text, desc = "", id = id, cls = "TextView", x = x, y = y, w = w, h = h, click = false)

    @Test
    fun extractsMihuashiDetailByResourceIds() {
        val screen = SenseScreen(
            pkg = "com.qixin.mihuas",
            nodes = listOf(
                node("✧ 加急 ✧ 秋日私服立绘", id = "com.qixin.mihuas:id/detailMenuEntityName", y = 100),
                node("8f3a2b1c_final.png", id = "com.qixin.mihuas:id/detailMenuFileName", y = 160),
                node("✨ 甜瓜茄子", id = "com.qixin.mihuas:id/detailMenuCooperateName", y = 220),
                node("¥ 1,280.00", id = "com.qixin.mihuas:id/detailMenuPriceNum", y = 280),
                node("2026-12-16 16:59", id = "com.qixin.mihuas:id/detailMenuUploadTime", y = 340),
            ),
        )
        val draft = SenseRules.best(screen)
        assertNotNull(draft)
        // 纯英文哈希文件名自动退回到清洗装饰符后的企划名
        assertEquals("加急 秋日私服立绘", draft!!.title)
        assertEquals("甜瓜茄子", draft.artist)
        assertEquals(1280L, draft.price)
        assertEquals("2026-12-16 16:59", draft.receivedAt)
        assertEquals("米画师", draft.platform)
    }

    @Test
    fun extractsMihuashiDetailByRowLabelFallbackAndPrefersChineseFilename() {
        val screen = SenseScreen(
            pkg = "com.qixin.mihuas",
            nodes = listOf(
                node("文件名称", x = 20, y = 100, w = 140),
                node("宝可梦全身无背景.png", x = 220, y = 100, w = 360),
                node("合作画师", x = 20, y = 160, w = 140),
                node("画师小花", x = 220, y = 160, w = 200),
                node("合作稿酬", x = 20, y = 220, w = 140),
                node("0元", x = 220, y = 220, w = 120),
                node("上传时间", x = 20, y = 280, w = 140),
                node("成稿阶段", x = 220, y = 280, w = 140),
                node("2026年12月5日 09:08", x = 380, y = 280, w = 280),
            ),
        )
        val draft = SenseRules.best(screen)
        assertNotNull(draft)
        assertEquals("宝可梦全身无背景", draft!!.title)
        assertEquals("画师小花", draft.artist)
        assertEquals(0L, draft.price)
        assertEquals("2026-12-05 09:08", draft.receivedAt)
    }

    @Test
    fun rejectsUnrelatedAppScreens() {
        val screen = SenseScreen(
            pkg = "com.example.other",
            nodes = listOf(node("价格"), node("100")),
        )
        assertNull(SenseRules.best(screen))
    }

    @Test
    fun filledFieldLabelsRespectArtworkVsNonArtAndHandoffTargets() {
        val draft = SenseDraft(
            source = "米画师 · 稿件详情",
            platform = "米画师",
            title = "赠图",
            artist = "老师A",
            price = 320L,
            receivedAt = "2026-12-20 12:30",
        )
        assertEquals(listOf("标题", "画师", "价格", "平台", "时间"), draft.filledFieldLabels(isArtwork = true))
        assertEquals(listOf("标题", "画师", "时间"), draft.filledFieldLabels(isArtwork = false))

        SenseHandoff.clearTarget()
        val captureTarget = SenseTarget.CaptureDraft("content://media/1", "建档第 1 件")
        SenseHandoff.arm(captureTarget, temporary = true)
        assertEquals(captureTarget, SenseHandoff.activeTarget())
        assertEquals(captureTarget, SenseHandoff.takeTarget())
        assertNull(SenseHandoff.activeTarget())
        SenseHandoff.autoHideAfterForm = false
    }
}
