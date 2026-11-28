package com.yejing.artvault

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 纯 JVM 128-bit 双向感知哈希（横向 9×8 + 纵向 8×9 dHash）核心算法与缓存存取。
 * 图像解码由各平台（Android BitmapFactory / Desktop Skia）分别提供灰度采样即可复用全部聚类与缓存逻辑。
 */
object SimilarCore {

    data class DualHash(val h: Long, val v: Long) {
        val totalBitsSet: Int get() = java.lang.Long.bitCount(h) + java.lang.Long.bitCount(v)
        fun encode(): String = "${java.lang.Long.toHexString(h)}:${java.lang.Long.toHexString(v)}"
        companion object {
            fun decode(s: String): DualHash? {
                val p = s.indexOf(':')
                if (p <= 0 || p >= s.lastIndex) return null
                return runCatching {
                    DualHash(
                        java.lang.Long.parseUnsignedLong(s.substring(0, p), 16),
                        java.lang.Long.parseUnsignedLong(s.substring(p + 1), 16),
                    )
                }.getOrNull()
            }
        }
    }

    data class Entry(
        val art: Art,
        val hash: DualHash,
        val aspect: Float,
    )

    data class SimilarGroup(
        val arts: List<Art>,
        val avgDistance: Int,
    ) {
        val key: String = arts.map { it.id }.sorted().joinToString("|")
        val similarityPct: Int get() = (((128 - avgDistance).coerceIn(0, 128) / 128.0) * 100.0).roundToInt()
    }

    fun dHashHorizontal(luma9x8: IntArray): Long {
        require(luma9x8.size >= 72)
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            val row = y * 9
            for (x in 0 until 8) {
                if (luma9x8[row + x] > luma9x8[row + x + 1]) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return hash
    }

    fun dHashVertical(luma8x9: IntArray): Long {
        require(luma8x9.size >= 72)
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            val row = y * 8
            val nextRow = (y + 1) * 8
            for (x in 0 until 8) {
                if (luma8x9[row + x] > luma8x9[nextRow + x]) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return hash
    }

    /** 将 ARGB 像素数组转为灰度数组（透明像素混入中性灰 128） */
    fun argbToLuma(pixels: IntArray): IntArray = IntArray(pixels.size) { idx ->
        val p = pixels[idx]
        val a = (p ushr 24) and 0xFF
        val r0 = (p ushr 16) and 0xFF
        val g0 = (p ushr 8) and 0xFF
        val b0 = p and 0xFF
        val r = (r0 * a + 128 * (255 - a)) / 255
        val g = (g0 * a + 128 * (255 - a)) / 255
        val b = (b0 * a + 128 * (255 - a)) / 255
        (77 * r + 150 * g + 29 * b) shr 8
    }

    fun hamming(a: DualHash, b: DualHash): Int =
        java.lang.Long.bitCount(a.h xor b.h) + java.lang.Long.bitCount(a.v xor b.v)

    fun isDegenerate(dh: DualHash): Boolean {
        val bits = dh.totalBitsSet
        return bits < 6 || bits > 122
    }

    private fun aspectCompatible(a: Float, b: Float): Boolean {
        if (a <= 0f || b <= 0f) return true
        val ratio = max(a / b, b / a)
        return ratio <= 1.20f
    }

    fun groupByHash(
        rawItems: List<Entry>,
        maxDistance: Int,
        cap: Int = 80,
    ): List<SimilarGroup> {
        val items = rawItems.filterNot { isDegenerate(it.hash) }
        val n = items.size
        if (n < 2) return emptyList()

        val adj = Array(n) { ArrayList<Pair<Int, Int>>() }
        for (i in 0 until n) {
            val ei = items[i]
            for (j in i + 1 until n) {
                val ej = items[j]
                if (!aspectCompatible(ei.aspect, ej.aspect)) continue
                val d = hamming(ei.hash, ej.hash)
                if (d <= maxDistance) {
                    adj[i].add(j to d)
                    adj[j].add(i to d)
                }
            }
        }

        val order = (0 until n)
            .filter { adj[it].isNotEmpty() }
            .sortedWith(
                compareBy<Int> { adj[it].minOf { p -> p.second } }
                    .thenByDescending { adj[it].size }
            )
        val assigned = BooleanArray(n)
        val out = ArrayList<SimilarGroup>()
        val pairTolerance = maxDistance + 4

        for (seed in order) {
            if (assigned[seed]) continue
            val members = ArrayList<Int>()
            members.add(seed)
            val candidates = adj[seed].sortedBy { it.second }
            for ((cand, _) in candidates) {
                if (assigned[cand]) continue
                val fitsAll = members.all { m ->
                    aspectCompatible(items[m].aspect, items[cand].aspect) &&
                        hamming(items[m].hash, items[cand].hash) <= pairTolerance
                }
                if (fitsAll) members.add(cand)
            }
            if (members.size >= 2) {
                members.forEach { assigned[it] = true }
                var sumDist = 0
                var pairs = 0
                for (a in 0 until members.size) {
                    for (b in a + 1 until members.size) {
                        sumDist += hamming(items[members[a]].hash, items[members[b]].hash)
                        pairs++
                    }
                }
                val avgDist = if (pairs > 0) (sumDist.toDouble() / pairs).roundToInt() else maxDistance
                out += SimilarGroup(
                    arts = members.map { items[it].art }.sortedByDescending { Dates.sortKey(it.receivedAt) },
                    avgDistance = avgDist,
                )
            }
        }

        return out
            .sortedWith(compareBy<SimilarGroup> { it.avgDistance }.thenByDescending { it.arts.size })
            .take(cap)
    }

    fun loadCache(file: File): MutableMap<String, DualHash> {
        val out = HashMap<String, DualHash>(2048)
        if (!file.isFile) return out
        runCatching {
            val o = JSONObject(file.readText(Charsets.UTF_8))
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                DualHash.decode(o.optString(k))?.let { dh -> out[k] = dh }
            }
        }
        return out
    }

    fun saveCache(file: File, cache: Map<String, DualHash>) {
        runCatching {
            val o = JSONObject()
            cache.forEach { (k, v) -> o.put(k, v.encode()) }
            writeRawAtomic(file, o.toString())
        }
    }

    fun loadIgnored(file: File): Set<String> {
        if (!file.isFile) return emptySet()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildSet {
                for (i in 0 until arr.length()) {
                    arr.optString(i, "").takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }.getOrDefault(emptySet())
    }

    fun saveIgnored(file: File, keys: Set<String>) {
        runCatching {
            val arr = JSONArray()
            keys.forEach { arr.put(it) }
            writeRawAtomic(file, arr.toString())
        }
    }
}
