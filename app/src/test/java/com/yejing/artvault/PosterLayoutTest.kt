package com.yejing.artvault

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.random.Random

class PosterLayoutTest {
    @get:Rule val temp = TemporaryFolder()
    private val v1 = Ver("first", "aa", "主图", "png", 400, 1200, true, true)
    private val v2 = Ver("next", "bb", "背景", "png", 1200, 400, false, false)
    private fun art(id: String, date: String?) = Art(
        id, "稿件$id", receivedAt = date, priceTotal = null, platform = "", versions = listOf(v1, v2)
    )

    private fun layout(group: Boolean, width: Int = 1080) =
        PosterLayout(4, PosterStyle.Editorial, PosterFit.Whole, group, width, 420f)

    @Test fun selectionIsChronologicalAndNeverMutatesSlotOrVersionOrder() {
        val arts = listOf(art("u", null), art("b","2026-03-01"), art("a","2025-10-29"), art("x","2026-03-15"))
        val picks = posterPicks(arts + arts.first())
        assertEquals(listOf("a","b","x","u"), picks.map { it.id })
        assertEquals(listOf("a","x","b","u"), picks.pinPosterPick("x", true).map { it.id })
        assertEquals(listOf("x","a","b","u"), picks.pinPosterPick("x", false).map { it.id })
        val staged = picks.map { if (it.id == "b") it.copy(version = v2) else it.copy(included = it.id != "x") }
        assertEquals(listOf("a", "b", "u"), staged.filter { it.included }.map { it.id })
        assertEquals("next", staged[1].version?.id)
        assertEquals("first", arts[1].primary?.id)
        assertEquals(listOf(v1, v2), arts[1].versions)
        assertTrue(picks.all { it.included })
    }

    @Test fun monthEdgesAndOversizedMonths() {
        fun items(month: Int?, n: Int) = List(n) { PosterRatio(month, 1f) }
        val sequence = items(202601, 42) + items(202602, 36) + items(202603, 21)
        val grouped = layout(true).pages(sequence) { _, _ -> 120f }
        assertEquals(listOf(42, 57), grouped.map { it.cells.size })
        assertEquals(listOf(202602, 202603), grouped.last().months.map { it.key })
        val oversized = layout(true).pages(items(202602, 133) + items(null, 1)) { _, _ -> 120f }
        assertEquals(listOf(60, 60, 14), oversized.map { it.cells.size })
        assertEquals(null, oversized.last().months.last().key)
        assertEquals(134, oversized.sumOf { p -> p.months.sumOf { it.count } })
        assertEquals(listOf(31,30), layout(false).pages(items(202601, 61)) { _, _ -> 80f }.map { it.cells.size })
    }

    @Test fun allPagesReachableAcrossFourPageBatches() {
        val pages = layout(false).pages(List(511) { PosterRatio(null, 1f) }) { _, _ -> 120f }
        assertEquals(9, pages.size)
        val ranges = pages.indices.step(4).map { posterBatch(it, pages.size) }
        assertEquals(listOf(4,4,1), ranges.map { it.count() })
        assertEquals(pages.indices.toList(), ranges.flatMap { it.toList() })
        assertEquals((0 until 511).toList(), pages.flatMap { page -> page.cells.map { it.index } })
        assertEquals(4..7, posterBatch(6, pages.size))
        assertTrue(posterBatch(0, 0).isEmpty())
    }

    @Test fun printableWidthHeightAndMixedAspectsNeverDropAnything() {
        val random = Random(821)
        for (style in PosterStyle.entries) for (group in listOf(true, false)) {
            for (columns in 2..4) for (fit in PosterFit.entries) for (width in listOf(1080,1440,2160)) {
                val ratios = List(287) { i ->
                    PosterRatio(202601 + i / 35, listOf(.08f, .42f, .8f, 1f, 1.6f, 2.6f, 8.5f)[random.nextInt(7)])
                }
                val model = PosterLayout(columns, style, fit, group, width, 635f, 9000)
                val pages = model.pages(ratios) { start, end -> 190f + (end - start) * 4f }
                assertEquals(ratios.indices.toList(), pages.flatMap { p -> p.cells.map { it.index } }.sorted())
                var expectedStart = 0
                pages.forEach { p ->
                    assertEquals(expectedStart, p.start)
                    assertEquals((p.start until p.end).toList(), p.cells.map { it.index }.sorted())
                    expectedStart = p.end
                    assertTrue(p.cells.size in 1..60)
                    assertTrue(p.height * width / POSTER_DESIGN_WIDTH <= 9000)
                    assertTrue(p.cells.all { cell ->
                        cell.y >= 635f && cell.y + cell.height <= p.bottom &&
                            cell.x >= model.pad && cell.x + cell.width <= POSTER_DESIGN_WIDTH - model.pad + .01f
                    })
                    if (group) assertEquals(p.cells.size, p.months.sumOf { it.count })
                    for ((i, a) in p.cells.withIndex()) for (b in p.cells.drop(i + 1)) {
                        assertTrue(a.x + a.width <= b.x || b.x + b.width <= a.x || a.y + a.height <= b.y || b.y + b.height <= a.y)
                    }
                }
                assertEquals(ratios.size, expectedStart)
            }
        }
    }

    @Test fun hugeTextIsAnExplicitFailureNotAnEmptyPicture() {
        val model = PosterLayout(2, PosterStyle.Editorial, PosterFit.Whole, false, 2160, 8000f)
        assertThrows(IllegalArgumentException::class.java) {
            model.pages(listOf(PosterRatio(null, 1f))) { _, _ -> 120f }
        }
        assertTrue(model.pages(emptyList()) { _, _ -> 200f }.isEmpty())
    }

    @Test fun aSparseMonthUsesTheWholeRowAndTheNextBannerClearsIt() {
        val model = layout(true)
        val page = model.pages(listOf(PosterRatio(202605, 1f), PosterRatio(202606, 1f),
            PosterRatio(202606, 1f), PosterRatio(null, 8f))) { _, _ -> 100f }.single()
        val single = page.cells.first()
        assertEquals(POSTER_DESIGN_WIDTH - 2 * model.pad, single.width, .001f)
        assertEquals(POSTER_DESIGN_WIDTH / 2, page.cells.last().let { it.x + it.width / 2 }, .001f)
        assertTrue(page.months[1].y > single.y + single.height)
        assertEquals(page.cells[1].y, page.cells[2].y, .001f)
        assertTrue(page.cells[1].width > 400f)
    }

    @Test fun exportAndPairOfPreviewsFitRespectiveBudgets() {
        for (heap in listOf(128L, 256L, 512L).map { it * 1024 * 1024 }) {
            for (width in listOf(1080, 1440, 2160)) {
                val height = posterHeightLimit(width, heap)
                assertTrue(height <= POSTER_MAX_HEIGHT)
                assertTrue(width * height * 4L <= heap / 3)
                val budget = minOf(heap / 8, 36L * 1024 * 1024).toInt()
                val designHeight = height * POSTER_DESIGN_WIDTH / width
                val preview = posterPreviewWidth(designHeight, budget)
                val previewHeight = kotlin.math.ceil(preview * designHeight / POSTER_DESIGN_WIDTH).toInt()
                assertTrue(previewHeight <= 8192)
                assertTrue(2L * preview * previewHeight * 4 <= budget)
            }
        }
    }

    @Test fun captionsAndCreditsOnlyUseIncludedWorksAndNeverRevealPrice() {
        val root = temp.newFolder()
        val artists = ArtistBook.load(root)
        val a = artists.ensure("风铃")!!
        val b = artists.ensure("茶花")!!
        val names = VaultNames(artists, TagBook.load(root))
        val works = listOf(art("x", "2026-05-02").copy(artistIds = listOf(a,b)), art("y", "2026-03-01").copy(artistId = b))
        val options = PosterOptions(showCount = true, showDates = true, showCredits = true)
        assertEquals("共 2 件    /    2026.03.01 — 2026.05.02", posterDetails(works.map { PosterPick(it) }, options))
        assertEquals(listOf("风铃", "茶花"), posterCreditNames(works.map { PosterPick(it) }, names))
        val wrapped = wrapCreditLines(listOf("画师甲", "画师乙", "非常长的画师丙", "丁"), maxWidth = 100f, sepWidth = 10f) { it.length * 14f }
        assertEquals(listOf(listOf("画师甲", "画师乙"), listOf("非常长的画师丙"), listOf("丁")), wrapped)
        assertTrue(wrapped.all { it.isNotEmpty() })
        val slice = ReviewSlice(ReviewFocus(ReviewMetric.Highest), "单件最高", works, 999999, 999999)
        val request = PosterRequest.fromReview(ReviewPeriod(2026, 5), slice)
        assertEquals("月度回顾", request.title)
        assertEquals("2026.05", request.stamp)
        assertEquals(works, request.arts)
    }

    @Test fun smartMasonrySpansTwoAndFillsGapBeforeBannerWithoutCrossingMonths() {
        val model = PosterLayout(3, PosterStyle.Museum, PosterFit.Whole, false, 1080, 200f)
        // 0: 极长竖图拉高第0列, 1/2: 较短方图, 3: 特宽横幅(0.33), 4/5: 横幅后短方图可被前瞻拉来垫平第1/2列
        val ratios = listOf(
            PosterRatio(202606, 2.3f),
            PosterRatio(202606, 1.0f),
            PosterRatio(202606, 1.0f),
            PosterRatio(202606, 0.33f),
            PosterRatio(202606, 1.1f),
            PosterRatio(202606, 1.0f),
            PosterRatio(202606, 0.45f), // 中宽图在3列应跨2列，而非独占3列
        )
        val page = model.pages(ratios) { _, _ -> 100f }.single()
        val full = POSTER_DESIGN_WIDTH - 2 * model.pad
        val colW = (full - 2 * model.gap) / 3f
        val banner = page.cells.first { it.index == 3 }
        val midWide = page.cells.first { it.index == 6 }
        assertEquals(full, banner.width, 0.01f)
        assertEquals(colW * 2f + model.gap, midWide.width, 0.01f)
        // 第 4 或 5 件应被前瞻垫到横幅上方
        assertTrue(page.cells.any { (it.index == 4 || it.index == 5) && it.y + it.height <= banner.y + 0.01f })

        // 按月分隔时，绝不能把下个月的图拉到上个月的横幅上方
        val monthly = PosterLayout(3, PosterStyle.Museum, PosterFit.Whole, true, 1080, 200f)
        val crossMonth = listOf(
            PosterRatio(202605, 2.3f),
            PosterRatio(202605, 1.0f),
            PosterRatio(202605, 1.0f),
            PosterRatio(202605, 0.33f),
            PosterRatio(202606, 1.0f),
        )
        val mPage = monthly.pages(crossMonth) { _, _ -> 100f }.single()
        val mayBanner = mPage.cells.first { it.index == 3 }
        val juneItem = mPage.cells.first { it.index == 4 }
        assertTrue(juneItem.y > mayBanner.y + mayBanner.height)
    }

    @Test fun previewHitTestMatchesZoomedAndPannedCells() {
        val page = PosterPage(
            cells = listOf(
                PosterCell(0, 66f, 200f, 460f, 500f),
                PosterCell(1, 550f, 200f, 460f, 500f),
            ),
            months = emptyList(),
            bottom = 700f,
            height = 1080f,
        )
        val view = IntSize(540, 540)
        // 1x 缩放：540px 宽对应 1080 设计宽，比例 0.5
        assertEquals(0, hitTestPosterCell(page, Offset(150f, 200f), view, 1f, PosterViewport())?.index)
        assertEquals(1, hitTestPosterCell(page, Offset(380f, 200f), view, 1f, PosterViewport())?.index)
        assertNull(hitTestPosterCell(page, Offset(20f, 20f), view, 1f, PosterViewport()))
        // 2x 缩放平移至右上象限：offset = (-540, 0)，此时屏幕 x=250 对应设计 x = (250 + 540)/1080 * 1080 = 790
        val zoomed = PosterViewport(zoom = 2f, offset = Offset(-540f, 0f))
        assertEquals(1, hitTestPosterCell(page, Offset(250f, 400f), view, 1f, zoomed)?.index)
    }

    @Test fun previewKeepsPinchCenterAndClampsBothAxes() {
        val view = IntSize(300, 600)
        val center = Offset(150f, 300f)
        val zoomed = PosterViewport().move(view, 4f, center, Offset.Zero, 2f)
        assertEquals(Offset(-150f, -300f), zoomed.offset)
        assertEquals(Offset(-300f, -1800f), zoomed.move(view, 4f, center, Offset(-900f,-3500f),1f).offset)
        assertEquals(PosterViewport(),zoomed.move(view,4f,center,Offset.Zero,.5f))
        assertEquals(150f,PosterViewport().move(view,1f,center,Offset.Zero,1f).offset.y)
    }
}
