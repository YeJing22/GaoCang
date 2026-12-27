package com.yejing.artvault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailSplitLayoutTest {

    @Test
    fun bothShortLeaveBothUncappedAndCenterDividerInGap() {
        val (leftMax, rightMax) = computeDynamicSplitWidths(budget = 300, leftNatural = 100, rightNatural = 70)
        assertTrue(leftMax >= 100)
        assertTrue(rightMax >= 70)
        assertEquals(300, leftMax + rightMax)

        // totalWidth = 320, left = 100, divider = 2, right = 70 -> rightX = 250, gapSpan = 150 -> dividerX = 100 + 74 = 174
        val (divX, rightX) = computeDynamicSplitPlacement(totalWidth = 320, leftWidth = 100, dividerWidth = 2, rightWidth = 70)
        assertEquals(250, rightX)
        assertEquals(174, divX)
        // 竖线左右空隙相等（±1px 整数取整）
        val leftGap = divX - 100
        val rightGap = rightX - (divX + 2)
        assertEquals(leftGap, rightGap)
    }

    @Test
    fun longFolderBorrowsUnusedSpaceFromShortWorld() {
        // 即使文件夹远超 50%（220 > 150），只要总宽未超 300 就完全不截断
        val (l1, r1) = computeDynamicSplitWidths(budget = 300, leftNatural = 220, rightNatural = 70)
        assertTrue(l1 >= 220)
        assertTrue(r1 >= 70)

        // 文件夹超长（280），世界观较短（70 <= 35% of 300 = 105）→ 世界观完整显示，剩余 230 全给文件夹
        val (l2, r2) = computeDynamicSplitWidths(budget = 300, leftNatural = 280, rightNatural = 70)
        assertEquals(230, l2)
        assertEquals(70, r2)
    }

    @Test
    fun shortFolderLendsSpaceToLongWorldAndBothLongUseBiasedFloor() {
        // 文件夹短（80 <= 65% of 300 = 195），世界观超长（260）→ 文件夹完整 80，世界观吃下 220
        val (l1, r1) = computeDynamicSplitWidths(budget = 300, leftNatural = 80, rightNatural = 260)
        assertEquals(80, l1)
        assertEquals(220, r1)

        // 两边都超长 → 按 65% / 35% 分配，双方保底
        val (l2, r2) = computeDynamicSplitWidths(budget = 300, leftNatural = 260, rightNatural = 180, leftBias = 0.65f)
        assertEquals(195, l2)
        assertEquals(105, r2)
    }

    @Test
    fun zeroBudgetDoesNotProduceNegativeWidths() {
        assertEquals(0 to 0, computeDynamicSplitWidths(budget = 0, leftNatural = 100, rightNatural = 80))
        assertEquals(0 to 0, computeDynamicSplitWidths(budget = -10, leftNatural = 100, rightNatural = 80))
    }
}
