package com.yejing.artvault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yejing.artvault.ui.component.ChipPill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

/**
 * 纯本地感知哈希（64-bit dHash）相似图 / 压缩重复图检测。
 *
 * - 只读 `thumbs/` 或 `blobs/`，指纹缓存在设备 `cacheDir/dhash_cache_v1.json`，不修改 `meta/` 契约。
 * - 内容寻址的 blob SHA 不可变，因此每张图只需算一次 dHash，后续扫描几乎瞬时完成。
 */
object SimilarDetector {

    private const val CACHE_FILE = "dhash_cache_v1.json"

    data class SimilarGroup(
        val arts: List<Art>,
        /** 组内最小汉明距离（0 = 几乎完全一致，越小越相似） */
        val minDistance: Int,
    ) {
        val similarityPct: Int get() = (((64 - minDistance).coerceIn(0, 64) / 64.0) * 100.0).roundToInt()
    }

    /** 64-bit dHash：输入 9×8 灰度数组（行优先，长度 72），输出横向梯度指纹 */
    internal fun dHashFromLuma(luma9x8: IntArray): Long {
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

    /** 汉明距离（0..64） */
    fun hamming(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    /** 用并查集按汉明距离阈值聚类，返回含 ≥2 件稿件的相似组（按最相似排序） */
    internal fun groupByDHash(
        items: List<Pair<Art, Long>>,
        maxDistance: Int,
        cap: Int = 80,
    ): List<SimilarGroup> {
        val n = items.size
        if (n < 2) return emptyList()
        val parent = IntArray(n) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            var c = x
            while (parent[c] != r) {
                val nxt = parent[c]
                parent[c] = r
                c = nxt
            }
            return r
        }
        val minDistByRoot = HashMap<Int, Int>()
        for (i in 0 until n) {
            val hi = items[i].second
            for (j in i + 1 until n) {
                val d = hamming(hi, items[j].second)
                if (d <= maxDistance) {
                    val ri = find(i)
                    val rj = find(j)
                    if (ri != rj) {
                        parent[rj] = ri
                        val prev = minOf(
                            minDistByRoot[ri] ?: d,
                            minDistByRoot[rj] ?: d,
                            d,
                        )
                        minDistByRoot[ri] = prev
                    } else {
                        val cur = minDistByRoot[ri]
                        if (cur == null || d < cur) minDistByRoot[ri] = d
                    }
                }
            }
        }
        val buckets = LinkedHashMap<Int, MutableList<Art>>()
        for (i in 0 until n) {
            val r = find(i)
            buckets.getOrPut(r) { ArrayList() }.add(items[i].first)
        }
        return buckets.entries
            .asSequence()
            .filter { it.value.size >= 2 }
            .map { (root, list) ->
                SimilarGroup(
                    arts = list.sortedByDescending { Dates.sortKey(it.receivedAt) },
                    minDistance = minDistByRoot[root] ?: maxDistance,
                )
            }
            .sortedWith(compareBy<SimilarGroup> { it.minDistance }.thenByDescending { it.arts.size })
            .take(cap)
            .toList()
    }

    /** 为全库稿件主图计算（或从本地缓存读取）dHash */
    suspend fun computeAll(
        ctx: Context,
        arts: List<Art>,
        lib: Library,
        onProgress: (done: Int, total: Int) -> Unit,
    ): List<Pair<Art, Long>> = withContext(Dispatchers.IO) {
        val cacheFile = File(ctx.cacheDir, CACHE_FILE)
        val cache = loadCache(cacheFile)
        var dirty = false
        val total = arts.size
        val out = ArrayList<Pair<Art, Long>>(total)
        for ((i, art) in arts.withIndex()) {
            val v = art.primary
            if (v != null && v.blob.isNotBlank()) {
                val cached = cache[v.blob]
                val hash = if (cached != null) {
                    cached
                } else {
                    val file = lib.thumb(v).takeIf { it.isFile } ?: lib.blob(v)
                    val computed = file?.let { computeFileDHash(it) }
                    if (computed != null) {
                        cache[v.blob] = computed
                        dirty = true
                    }
                    computed
                }
                if (hash != null) out += art to hash
            }
            if (i % 12 == 0 || i == total - 1) {
                withContext(Dispatchers.Main) { onProgress(i + 1, total) }
            }
        }
        if (dirty) saveCache(cacheFile, cache)
        out
    }

    private fun computeFileDHash(file: File): Long? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        var sample = 1
        while (w / sample > 256 && h / sample > 256) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        val small = Bitmap.createScaledBitmap(decoded, 9, 8, true)
        if (small !== decoded) decoded.recycle()
        val pixels = IntArray(72)
        small.getPixels(pixels, 0, 9, 0, 0, 9, 8)
        small.recycle()
        val luma = IntArray(72) { idx ->
            val p = pixels[idx]
            val a = (p ushr 24) and 0xFF
            val r0 = (p ushr 16) and 0xFF
            val g0 = (p ushr 8) and 0xFF
            val b0 = p and 0xFF
            // 透明像素混入中性灰 128，避免透明底与实色底产生无意义噪声
            val r = (r0 * a + 128 * (255 - a)) / 255
            val g = (g0 * a + 128 * (255 - a)) / 255
            val b = (b0 * a + 128 * (255 - a)) / 255
            (77 * r + 150 * g + 29 * b) shr 8
        }
        dHashFromLuma(luma)
    }.getOrNull()

    private fun loadCache(file: File): MutableMap<String, Long> {
        val out = HashMap<String, Long>(2048)
        if (!file.isFile) return out
        runCatching {
            val o = JSONObject(file.readText())
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                out[k] = o.optLong(k)
            }
        }
        return out
    }

    private fun saveCache(file: File, cache: Map<String, Long>) {
        runCatching {
            val o = JSONObject()
            cache.forEach { (k, v) -> o.put(k, v) }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
    }
}

@Composable
internal fun SimilarDialog(
    arts: List<Art>,
    lib: Library,
    onOpenArt: (String) -> Unit,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    var done by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(arts.size) }
    var hashes by remember { mutableStateOf<List<Pair<Art, Long>>?>(null) }
    var threshold by remember { mutableIntStateOf(6) }

    LaunchedEffect(arts) {
        hashes = null
        done = 0
        total = arts.size
        hashes = SimilarDetector.computeAll(ctx, arts, lib) { d, t ->
            done = d
            total = t
        }
    }

    val groups = remember(hashes, threshold) {
        hashes?.let { SimilarDetector.groupByDHash(it, maxDistance = threshold) }
    }

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = {
            Column {
                Text("相似 / 重复图检测", style = T.titleSm, color = Paper)
                Spacer(Modifier.height(2.dp))
                Text(
                    when {
                        groups == null -> "正在本地计算图片指纹…"
                        groups.isEmpty() -> "已扫描 ${hashes?.size ?: 0} 件，未发现疑似重复图"
                        else -> "发现 ${groups.size} 组疑似相似 / 压缩重图 · 点缩略图直达详情"
                    },
                    style = T.micro,
                    color = Muted,
                )
            }
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                if (groups == null) {
                    val progress = if (total > 0) done.toFloat() / total else 0f
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = Accent,
                        trackColor = CHigh,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("$done / $total", style = T.num, color = Muted)
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChipPill("严格", selected = threshold == 4) { threshold = 4 }
                        ChipPill("标准", selected = threshold == 6) { threshold = 6 }
                        ChipPill("宽松", selected = threshold == 8) { threshold = 8 }
                    }
                    Spacer(Modifier.height(Space.m))
                    if (groups.isEmpty()) {
                        Text(
                            "没有找到高于当前阈值的相似图。可尝试切换到「宽松」重新聚类。",
                            style = T.bodySm,
                            color = Muted,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                            verticalArrangement = Arrangement.spacedBy(Space.m),
                        ) {
                            itemsIndexed(groups) { idx, g ->
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(CHigh)
                                        .border(1.dp, Outline, RoundedCornerShape(14.dp))
                                        .padding(10.dp),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            "第 ${idx + 1} 组 · ${g.arts.size} 件",
                                            style = T.label,
                                            color = Paper,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            "相似度 ~${g.similarityPct}%",
                                            style = T.micro,
                                            color = Accent,
                                        )
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        g.arts.forEach { a ->
                                            val pv = a.primary
                                            val thumb = remember(pv?.blob, pv?.ext) {
                                                pv?.let { lib.thumb(it).takeIf { f -> f.isFile } ?: lib.blob(it) }
                                            }
                                            Column(
                                                Modifier
                                                    .width(86.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(CardBg)
                                                    .border(1.dp, Outline, RoundedCornerShape(10.dp))
                                                    .clickable { onOpenArt(a.id) }
                                                    .padding(5.dp),
                                            ) {
                                                Box(
                                                    Modifier
                                                        .size(76.dp)
                                                        .clip(RoundedCornerShape(7.dp))
                                                        .background(CHigh),
                                                ) {
                                                    AsyncImage(
                                                        model = ImageRequest.Builder(ctx).data(thumb).size(200).build(),
                                                        contentDescription = a.title,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.size(76.dp),
                                                    )
                                                }
                                                Spacer(Modifier.height(4.dp))
                                                Text(
                                                    a.title.ifBlank { "未命名" },
                                                    style = T.micro,
                                                    color = Paper,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    pv?.let { "${it.w}×${it.h}" } ?: "",
                                                    style = T.micro,
                                                    color = Muted,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) {
                Text("关闭", style = T.body, color = Accent)
            }
        },
    )
}
