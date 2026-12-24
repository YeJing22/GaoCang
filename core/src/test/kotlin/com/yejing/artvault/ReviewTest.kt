package com.yejing.artvault

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ReviewTest {
    @get:Rule val temp = TemporaryFolder()
    private val root by lazy { temp.newFolder().apply { File(this, "meta").mkdirs() } }
    private val tax by lazy { Taxonomy(File(root, "meta/taxonomy.json")) }
    private val artists by lazy { ArtistBook.load(root) }
    private fun art(id: String, price: Long?, date: String? = "2026-03-20") =
        Art(id, id, receivedAt = date, priceTotal = price, platform = "", versions = emptyList())

    @Test fun datesAndUnknownDoNotMixAndNonArtNeverCounts() {
        val sample = listOf(art("a", 120, "2026-03-31 23:59:59"), art("b", 0, "2026-04-01T15:20:30Z"),
            art("c", null, "2025-03-01"), art("d", 30, null), art("e", 100, "bad"),
            art("f", 9999, "2030-01-01").copy(kind = ArtKind.NonArt, starred = true))
        val data = ReviewIndex(sample)
        assertEquals(listOf(2026, 2025), data.years)
        assertEquals(ReviewPeriod(2026), data.initialPeriod)
        assertEquals(12, data.breakdown(data.initialPeriod).size)
        assertEquals("a", data.works(ReviewPeriod(2026, 3)).single().id)
        assertEquals(0L, data.breakdown(data.initialPeriod)[3].slice.spend)
        assertNull(data.breakdown(data.initialPeriod)[1].slice.spend)
        assertEquals(130L, data.breakdown(ReviewPeriod()).last().slice.spend)
        assertEquals(250L, data.breakdown(ReviewPeriod()).sumOf { it.slice.spend ?: 0 })
        assertEquals(5, data.works(ReviewPeriod()).size)
        assertTrue(ReviewIndex(emptyList()).years.isEmpty())
    }

    @Test fun monthlyCountsAreIndependentOfPaidAndFreePrices() {
        val data = ReviewIndex(listOf(art("a", 0, "2025-12-30"), art("b", null, "2026-02-02"),
            art("c", 15, "2026-02-06"), art("d", 35, "2026-02-08").copy(kind = ArtKind.NonArt)))
        val rows = data.recentMonths(3)
        assertEquals(listOf(12, 1, 2), rows.map { it.period.month })
        assertEquals(listOf(1, 0, 2), rows.map { it.slice.count })
        assertEquals(listOf(0L, null, 15L), rows.map { it.slice.spend })
        assertTrue(ReviewIndex(emptyList()).recentMonths(12).isEmpty())
    }

    @Test fun totalsAndPaidMeanCountSlotsAndRetainTies() {
        val same = art("a", 150)
        val book = ReviewBook(listOf(same, same, art("b", 150), art("c", 0),
            art("d", null).copy(selfMade = true), art("e", 9999).copy(kind = ArtKind.NonArt)), tax, artists)
        assertEquals(4, book.total.count)
        assertEquals(300L, book.total.spend)
        assertEquals(150L, book.total.paidAverage)
        assertEquals(2, book.paid.count)
        assertEquals(2, book.highest!!.count)
        assertEquals(1, book.free.count)
        assertEquals(1, book.missing.count)
        assertEquals(1, book.selfMade.count)
        assertEquals(3, book.noArtist.count)
        assertNull(ReviewBook(listOf(art("x", null)), tax, artists).total.spend)
        assertNull(ReviewBook(listOf(art("x", 0)), tax, artists).total.paidAverage)
    }

    @Test fun roleSharesReconcileIncludingPetOnlyAndMissingPrice() {
        val a = tax.addRole("甲", null).id
        val b = tax.addRole("乙", null).id
        val pet = tax.addRole("附属", null).id.also { tax.setPet(it, true) }
        val book = ReviewBook(listOf(
            art("dual", 101).copy(roleIds = listOf(pet, a, b)),
            art("missing", null).copy(roleIds = listOf(b)),
            art("pet", 30).copy(roleIds = listOf(pet)),
            art("none", 20),
        ), tax, artists)
        assertEquals(2, book.roles.size)
        book.roles.forEach { role ->
            assertEquals(role.spend, role.arts.mapNotNull { book.amountFor(it, role.focus) }.sum())
        }
        assertEquals(51L, book.resolve(ReviewFocus(ReviewMetric.Role, a))!!.spend)
        assertEquals(50L, book.resolve(ReviewFocus(ReviewMetric.Role, b))!!.spend)
        assertNull(book.resolve(ReviewFocus(ReviewMetric.Role, pet)))
        assertEquals(50L, book.unassigned.spend)
        assertEquals(listOf("pet", "none"), book.unassigned.arts.map { it.id })
        assertEquals(book.total.spend, book.roles.sumOf { it.spend ?: 0 } + book.unassigned.spend!!)
    }

    @Test fun artistSplitAndPrivacySorting() {
        val a = artists.ensure("A")!!
        val b = artists.ensure("B")!!
        val book = ReviewBook(listOf(art("ab", 101).copy(artistIds = listOf(a, b), artistPrices = mapOf(a to 21)),
            art("gift", 0).copy(artistId = a), art("unpriced", null).copy(artistId = b)), tax, artists)
        assertEquals(80L, book.painters.ranked("", ReviewSort.Spend, false).first().spend)
        assertEquals(21L, book.painters.ranked("a", ReviewSort.Average, false).single().paidAverage)
        assertEquals("A", book.painters.ranked("", ReviewSort.Spend, true).first().name)
        assertEquals("A", book.painters.ranked("", ReviewSort.Average, true).first().name)
        assertEquals(3, book.total.count)
        assertTrue(book.painters.all { it.count == 2 })
        book.painters.forEach { painter ->
            assertEquals(painter.spend, painter.arts.mapNotNull { book.amountFor(it, painter.focus) }.sum())
        }
    }
}
