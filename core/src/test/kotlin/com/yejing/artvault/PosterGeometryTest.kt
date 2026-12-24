package com.yejing.artvault

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class PosterGeometryTest {
    @Test fun manualOrderingDisablesLookaheadAndPreservesReadingOrderAcrossSpans() {
        val ratios = listOf(1.2f, .38f, 1.1f).map { PosterRatio(202601, it) }
        fun indices(manual: Boolean) = PosterLayout(2, PosterStyle.Editorial, PosterFit.Whole, false, 1080, 500f,
            manualOrder = manual).pages(ratios) { _, _ -> 80f }.single().cells.map { it.index }
        assertEquals(listOf(0,2,1), indices(false))
        assertEquals(listOf(0,1,2), indices(true))
        val rng = Random(981)
        val items = List(500) { PosterRatio(202601 + it / 50, listOf(.25f,.42f,.7f,1.4f,2.5f)[rng.nextInt(5)]) }
        for (cols in 2..4) for (monthly in listOf(false,true)) {
            val pages = PosterLayout(cols, PosterStyle.Museum, PosterFit.Whole, monthly, 2160, 480f,
                manualOrder = true).pages(items) { _, _ -> 150f }
            val reading = pages.flatMap { page -> page.cells.sortedWith(compareBy({it.y},{it.x})) }
            assertEquals(items.indices.toList(), reading.map { it.index })
        }
    }
}
