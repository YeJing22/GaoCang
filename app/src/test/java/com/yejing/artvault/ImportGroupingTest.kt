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
        forms: List<ImportForm>,
        known: Set<String> = emptySet(),
    ): Pair<ImportResult, List<Art>> {
        val root = temp.newFolder()
        check(VaultLocator.initVault(root))
        require(plan.works == forms.size)
        val saved = commitPerWorkForms(
            root,
            plan.groups(stored).zip(forms),
            ArtistBook.load(root),
            TagBook.load(root),
            known,
            Taxonomy(File(root, "meta/taxonomy.json")).load(),
        ) { checkNotNull(it) { "图片读取失败" } }
        val result = saved.result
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
            listOf(
                ImportForm(
                    title = "春",
                    priceTotal = 201,
                    artists = listOf("甲", "乙"),
                    artistPrices = mapOf("甲" to 200L, "乙" to 1L),
                    tags = listOf("庭院"),
                ),
                ImportForm(title = "赠图", priceTotal = 0L),
                ImportForm(title = "未记价"),
            ),
        )
        assertEquals(3, result.done)
        assertEquals(4, result.versions)
        assertEquals(listOf(201L, 0L, null), works.map { it.priceTotal })
        assertEquals(listOf("春", "赠图", "未记价"), works.map { it.title })
        assertEquals(listOf("白底", "透明底"), works.first().versions.map { it.label })
        assertEquals(frames.map { it.sha }, works.flatMap { it.versions }.map { it.blob })
        assertEquals(4, works.flatMap { it.versions }.map { it.id }.toSet().size)
        for (work in works) {
            assertTrue(work.versions.first().isPrimary)
            assertEquals(1, work.versions.count { it.isPrimary })
        }
        val first = works.first()
        assertEquals(2, first.allArtistIds.size)
        assertEquals(listOf(200L, 1L), first.allArtistIds.map { first.artistPrices[it] })
        assertEquals(1, first.tagIds.size)
        assertTrue(works.drop(1).all { it.artistPrices.isEmpty() && it.tagIds.isEmpty() })
    }

    @Test fun aMissingOrDuplicateFrameNeverMergesUnrelatedWork() {
        val frames = listOf(null, frame('a'), frame('a'), frame('b'), frame('c'), frame('d'))
        val (result, works) = commit(
            ImportGrouping(6, setOf(0, 2, 3, 4)),
            frames,
            listOf(13L, 20L, 30L, 7L).map { ImportForm(priceTotal = it) },
            setOf(frame('b').sha),
        )
        assertEquals(2, result.done)
        assertEquals(1, result.failed)
        assertEquals(2, result.skipped)
        assertEquals(listOf(13L, 7L), works.map { it.priceTotal })
        assertEquals(listOf(frame('a').sha, frame('c').sha), works.map { it.primary?.blob })
        assertEquals(listOf(1, 2), works.map { it.versions.size })
    }

    @Test fun noRecordsForDuplicatesAndNullRemainsDistinctFromFree() {
        val first = frame('f')
        val single = ImportGrouping.separate(1)
        val (dup, empty) = commit(single, listOf(first), listOf(ImportForm()), setOf(first.sha))
        assertTrue(empty.isEmpty())
        assertEquals(1, dup.skipped)
        assertEquals(0L, commit(single, listOf(first), listOf(ImportForm(priceTotal = 0))).second.single().priceTotal)
        assertNull(commit(single, listOf(first), listOf(ImportForm())).second.single().priceTotal)
        val gift = commit(
            single,
            listOf(first),
            listOf(ImportForm(kind = ArtKind.NonArt, priceTotal = 55L, artist = "赠图画师", platform = "不应登记")),
        ).second.single()
        assertFalse(gift.counted)
        assertNotNull(gift.artistId)
        assertTrue(gift.artistPrices.isEmpty())
        assertNull(gift.priceTotal)
        assertNull(gift.folderId)
        assertTrue(gift.platform.isBlank())
    }

    @Test fun successfulWorksKeepOriginalFormAndLinkAfterFailedAndSkippedGroups() {
        val root = temp.newFolder()
        check(VaultLocator.initVault(root))
        val frames = listOf(null, frame('a'), frame('b'), frame('c'))
        val entries = frames.mapIndexed { i, blob ->
            listOf(blob) to ImportForm(
                priceTotal = listOf(111L, 222L, 0L, null)[i],
                links = listOf(ArtLink("ref-$i", "服设")),
            )
        }
        val saved = commitPerWorkForms(
            root, entries, ArtistBook.load(root), TagBook.load(root), setOf(frame('a').sha),
        ) { checkNotNull(it) }
        assertEquals(1, saved.result.failed)
        assertEquals(1, saved.result.skipped)
        assertEquals(listOf(2, 3), saved.createdByIndex.keys.toList())
        assertEquals(saved.result.createdIds, saved.createdByIndex.values.toList())
        assertEquals(0L, saved.entered)
        saved.createdByIndex.forEach { (i, id) ->
            val art = checkNotNull(readSavedArt(root, id))
            assertEquals(entries[i].second.priceTotal, art.priceTotal)
            assertEquals(entries[i].second.links, art.links)
        }
    }
}
