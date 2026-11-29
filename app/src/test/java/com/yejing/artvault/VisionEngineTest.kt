package com.yejing.artvault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionEngineTest {

    @Test
    fun colorExtractIgnoresTransparentAndFindsDominant() {
        val red = 0xFFE03030.toInt()
        val transparent = 0x0000FF00
        val pixels = IntArray(100) { i -> if (i < 60) transparent else red }
        val colors = VisionColor.extractFromPixels(pixels)
        assertEquals(1, colors.size)
        assertEquals(1.0f, colors[0].ratio, 0.01f)
        val redSwatch = VisionColor.swatchById("red")!!
        val blueSwatch = VisionColor.swatchById("blue")!!
        val deRed = VisionColor.deltaE(colors[0].lab, redSwatch.lab)
        val deBlue = VisionColor.deltaE(colors[0].lab, blueSwatch.lab)
        assertTrue("Expected red closer than blue: deRed=$deRed, deBlue=$deBlue", deRed < 20f && deRed < deBlue)
    }

    @Test
    fun displayTagMapsBuiltinChineseAndCustomAlias() {
        assertEquals("樱花", VisionTagger.displayTag("cherry_blossoms"))
        assertEquals("表情差分", VisionTagger.displayTag("expression_chart", "表情差分 表情表"))
        assertEquals("custom tag", VisionTagger.displayTag("custom_tag"))
    }
}
