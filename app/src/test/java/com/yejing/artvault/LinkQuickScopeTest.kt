package com.yejing.artvault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkQuickScopeTest {

    private fun art(
        id: String,
        receivedAt: String? = null,
        roleIds: List<String> = emptyList(),
        artistId: String? = null,
        artistIds: List<String> = emptyList(),
        selfMade: Boolean = false,
        kind: ArtKind = ArtKind.Artwork,
    ) = Art(
        id = id,
        title = id,
        receivedAt = receivedAt,
        priceTotal = null,
        platform = "",
        artistId = artistId,
        artistIds = artistIds,
        selfMade = selfMade,
        roleIds = roleIds,
        versions = emptyList(),
        kind = kind,
    )

    @Test
    fun sameArtistMatchesSingleCollabNonArtAndSelfMade() {
        val src = art("src", artistId = "a1", artistIds = listOf("a1", "a2"))
        val ctx = LinkQuickContext.from(listOf(src), emptySet())
        val scope = LinkQuickScope(sameArtistOnly = true)

        assertTrue(ctx.matches(art("single", artistId = "a1"), scope))
        assertTrue(ctx.matches(art("collab", artistIds = listOf("a3", "a2")), scope))
        assertTrue(ctx.matches(art("nonArt", artistId = "a2", kind = ArtKind.NonArt), scope))
        assertFalse(ctx.matches(art("other", artistId = "a3"), scope))
        assertFalse(ctx.matches(art("none"), scope))
        assertFalse(ctx.matches(art("self", selfMade = true), scope))

        val selfCtx = LinkQuickContext.from(listOf(art("srcSelf", selfMade = true)), emptySet())
        assertTrue(selfCtx.matches(art("otherSelf", selfMade = true), scope))
        assertFalse(selfCtx.matches(art("commissioned", artistId = "a1"), scope))
    }

    @Test
    fun sameDayAndWithin3DaysHandleTimesMonthYearAndNullDates() {
        val src = art("src", receivedAt = "2027-01-01 22:30:00")
        val ctx = LinkQuickContext.from(listOf(src), emptySet())
        val sameDay = LinkQuickScope(dateScope = LinkDateScope.SameDay)
        val within3 = LinkQuickScope(dateScope = LinkDateScope.Within3Days)

        val daySameDateOnly = art("sameDateOnly", receivedAt = "2027-01-01")
        val daySameMorning = art("sameMorning", receivedAt = "2027-01-01 00:05:00")
        val dayMinus3 = art("minus3", receivedAt = "2026-12-29 08:00:00")
        val dayMinus4 = art("minus4", receivedAt = "2026-12-28 23:59:59")
        val dayPlus3 = art("plus3", receivedAt = "2027-01-04 23:59:59")
        val dayPlus4 = art("plus4", receivedAt = "2027-01-05 00:00:00")
        val noDate = art("noDate", receivedAt = null)

        assertTrue(ctx.matches(daySameDateOnly, sameDay))
        assertTrue(ctx.matches(daySameMorning, sameDay))
        assertFalse(ctx.matches(dayMinus3, sameDay))
        assertFalse(ctx.matches(dayPlus3, sameDay))
        assertFalse(ctx.matches(noDate, sameDay))

        assertTrue(ctx.matches(daySameDateOnly, within3))
        assertTrue(ctx.matches(dayMinus3, within3))
        assertTrue(ctx.matches(dayPlus3, within3))
        assertFalse(ctx.matches(dayMinus4, within3))
        assertFalse(ctx.matches(dayPlus4, within3))
        assertFalse(ctx.matches(noDate, within3))
    }

    @Test
    fun combinedQuickScopeAndSelectorTitleFormatting() {
        val src = art("src", receivedAt = "2026-03-01", roleIds = listOf("r1"), artistId = "a1")
        val ctx = LinkQuickContext.from(listOf(src), setOf("ref1"))

        val combo = LinkQuickScope(
            sameRoleOnly = true,
            sameArtistOnly = true,
            dateScope = LinkDateScope.Within3Days,
        )
        assertTrue(ctx.matches(art("ok", receivedAt = "2026-02-26", roleIds = listOf("r1"), artistId = "a1"), combo))
        assertFalse(ctx.matches(art("wrongRole", receivedAt = "2026-02-26", roleIds = listOf("r2"), artistId = "a1"), combo))
        assertFalse(ctx.matches(art("wrongArtist", receivedAt = "2026-02-26", roleIds = listOf("r1"), artistId = "a2"), combo))
        assertFalse(ctx.matches(art("tooOld", receivedAt = "2026-02-25", roleIds = listOf("r1"), artistId = "a1"), combo))

        assertEquals("快捷范围", LinkQuickScope().selectorTitle())
        assertEquals("同画师", LinkQuickScope(sameArtistOnly = true).selectorTitle())
        assertEquals("同日", LinkQuickScope(dateScope = LinkDateScope.SameDay).selectorTitle())
        assertEquals("前后3天", LinkQuickScope(dateScope = LinkDateScope.Within3Days).selectorTitle())
        assertEquals("同画师·同日", LinkQuickScope(sameArtistOnly = true, dateScope = LinkDateScope.SameDay).selectorTitle())
        assertEquals("快捷 · 2项", LinkQuickScope(sameRoleOnly = true, dateScope = LinkDateScope.Within3Days).selectorTitle())
        assertEquals("快捷 · 3项", combo.selectorTitle())
    }
}
