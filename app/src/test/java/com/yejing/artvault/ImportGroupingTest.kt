package com.yejing.artvault

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ImportGroupingTest {
    @get:Rule val temp = TemporaryFolder()

    private fun frame(ch: Char, title: String = "稿件") =
        StoredBlob(ch.toString().repeat(64), "png", 320, 480, true, "$title.png")

    private fun commit(
        plan: ImportGrouping,
        stored: List<StoredBlob?>,
        form: ImportForm,
        known: Set<String> = emptySet(),
    ): Pair<ImportResult, List<Art>> {
        val root = temp.newFolder()
        check(VaultLocator.initVault(root))
        val result = commitGroupedImport(
            root,
            plan,
            stored,
            form,
            ArtistBook.load(root),
            TagBook.load(root),
            known,
            Taxonomy(File(root, "meta/taxonomy.json")).load(),
        )
        return result to result.createdIds.map { id ->
            val json = JSONObject(File(root, "meta/artworks/$id.json").readText())
            assertEquals(id, json.getString("id"))
            assertNotNull(Dates.parse(json.getString("created_at")))
            checkNotNull(parseArt(File(root, "meta/artworks/$id.json").readText()))
        }
    }

    @Test fun boundariesNeverDiscardOrReorderFiles() {
        val frames = listOf("白底", "透明底", "赠图", "小稿")
        val initial = ImportGrouping.separate(4)
        val planned = initial.toggle(1)
        assertEquals(3, planned.works)
        assertEquals(frames, planned.groups(frames).flatten())
        assertEquals(listOf(2, 1, 1), planned.groups(frames).map { it.size })
        assertEquals(initial, planned.toggle(1))
        assertEquals(listOf(frames), ImportGrouping.together(4).groups(frames))
        assertThrows(IllegalArgumentException::class.java) { planned.toggle(0) }
        assertThrows(IllegalArgumentException::class.java) { planned.groups(frames.take(3)) }
    }

    @Test fun suggestionsMatchOnlyAdjacentVariantsWithKnownEqualSize() {
        fun hint(name: String, h: Int = 60) = FrameHint(name, 50, h)
        val hints = listOf(hint("花园_白底.jpg"), hint("花园（透明底）.png"), hint("独立作品.png"), hint("花园_线稿.png"))
        assertEquals(setOf(0, 2, 3), suggestGrouping(hints)?.cuts)
        assertNull(suggestGrouping(listOf(hint("花园_白底.jpg"), hint("花园_透明底.png", 61))))
        assertNull(suggestGrouping(listOf(hint("白底.png"), hint("透明底.png"))))
        assertNull(suggestGrouping(listOf(hint("花园.jpg"), hint("花园.png"))))
        assertNull(suggestGrouping(listOf(hint("A.png", 0), hint("A_透明.png", 0))))
    }

    @Test fun mixedGroupsRoundTripToNormalizedSlotsAndExactAmounts() {
        val frames = listOf(frame('a', "白底"), frame('b', "透明底"), frame('c'), frame('d'))
        val (result, works) = commit(
            ImportGrouping.separate(4).toggle(1),
            frames,
            ImportForm(
                title = "春",
                priceTotal = 4,
                artists = listOf("甲", "乙"),
                artistPrices = mapOf("甲" to 2L, "乙" to 2L),
                tags = listOf("庭院"),
            ),
        )
        assertEquals(3, result.done)
        assertEquals(4, result.versions)
        assertEquals(listOf(2L, 1L, 1L), works.map { it.priceTotal })
        assertEquals(listOf("白底", "透明底"), works.first().versions.map { it.label })
        assertEquals(frames.map { it.sha }, works.flatMap { it.versions }.map { it.blob })
        assertEquals(4, works.flatMap { it.versions }.map { it.id }.toSet().size)
        for (work in works) {
            assertTrue(work.versions.first().isPrimary)
            assertEquals(1, work.versions.count { it.isPrimary })
            assertEquals(work.priceTotal, work.artistPrices.values.sum())
            assertEquals(2, work.allArtistIds.size)
            assertEquals(1, work.tagIds.size)
        }
    }

    @Test fun aMissingOrDuplicateFrameNeverMergesUnrelatedWork() {
        val frames = listOf(null, frame('a'), frame('a'), frame('b'), frame('c'), frame('d'))
        val (result, works) = commit(
            ImportGrouping(6, setOf(0, 2, 3, 4)),
            frames,
            ImportForm(priceTotal = 13L),
            setOf(frame('b').sha),
        )
        assertEquals(2, result.done)
        assertEquals(1, result.failed)
        assertEquals(2, result.skipped)
        assertEquals(listOf(7L, 6L), works.map { it.priceTotal })
        assertEquals(listOf(frame('a').sha, frame('c').sha), works.map { it.primary?.blob })
        assertEquals(listOf(1, 2), works.map { it.versions.size })
    }

    @Test fun noRecordsForDuplicatesAndNullRemainsDistinctFromFree() {
        val first = frame('f')
        val single = ImportGrouping.separate(1)
        val (dup, empty) = commit(single, listOf(first), ImportForm(), setOf(first.sha))
        assertTrue(empty.isEmpty())
        assertEquals(1, dup.skipped)
        assertEquals(0L, commit(single, listOf(first), ImportForm(priceTotal = 0)).second.single().priceTotal)
        assertNull(commit(single, listOf(first), ImportForm()).second.single().priceTotal)
        val gift = commit(
            single,
            listOf(first),
            ImportForm(kind = ArtKind.NonArt, priceTotal = 55L, artist = "不应登记", platform = "不应登记"),
        ).second.single()
        assertFalse(gift.counted)
        assertNull(gift.artistId)
        assertNull(gift.priceTotal)
        assertNull(gift.folderId)
        assertTrue(gift.platform.isBlank())
    }

    @Test fun roundingKeepsArtistAndWorkTotalsEvenWithRemainders() {
        for (n in 1..13) for (a in 0L..15L) for (b in 0L..15L) {
            val shares = linkedMapOf("a" to a, "b" to b, "c" to 9L)
            val distributed = distributeArtistAmounts(shares, n)
            shares.forEach { (id, value) -> assertEquals(value, distributed.sumOf { it.getValue(id) }) }
            distributed.forEachIndexed { i, row ->
                assertEquals(splitImportPrice(a + b + 9, n, i), row.values.sum())
            }
        }
        assertNull(splitImportPrice(null, 1, 0))
        assertEquals(Long.MAX_VALUE, (0..2).sumOf { splitImportPrice(Long.MAX_VALUE, 3, it)!! })
    }
}
