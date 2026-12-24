package com.yejing.artvault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class SimilarityGroupingTest {
    private fun item(id: Int, hash: SimilarCore.DualHash) = SimilarCore.Entry(
        Art(id.toString(), "sample", receivedAt = null, priceTotal = null, platform = "", versions = emptyList()), hash, 1f)

    @Test fun ignoringEarlyGroupsDoesNotHideLaterOnes() = runBlocking {
        val rng = Random(65)
        val pairs = (0..82).flatMap {
            val hash = SimilarCore.DualHash(rng.nextLong(), rng.nextLong())
            listOf(item(it * 2,hash),item(it * 2 + 1,hash))
        }
        val all = SimilarCore.groupInBackground(pairs, 0)
        assertEquals(83, all.size)
        assertEquals(80, SimilarCore.groupByHash(pairs, 0).size)
        assertEquals(3, all.drop(80).size)
        assertEquals(SimilarCore.groupByHash(pairs, 0), all.take(80))
    }

    @Test fun denseGroupPreservesEveryMemberWithoutChainExpansion() = runBlocking {
        val base=SimilarCore.DualHash(0x5555555555555555, 0x1111111111111111)
        val dense=List(520){item(it,base)}
        val groups=SimilarCore.groupInBackground(dense, 2)
        assertEquals(520,groups.single().arts.size)
        assertEquals(100,groups.single().similarityPct)
        val chain = List(5) { i -> item(i,base.copy(h = base.h xor ((1L shl (4*i))-1))) }
        assertTrue(SimilarCore.groupByHash(chain, 4).all { it.arts.size <= 3 })
    }
}
