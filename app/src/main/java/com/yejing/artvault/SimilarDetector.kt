package com.yejing.artvault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.EmptyState
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.RoundIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 纯本地 128-bit 双向感知哈希（横向 9×8 + 纵向 8×9 dHash）相似图 / 压缩重复图检测。
 *
 * 相比旧版 64-bit 单向 dHash + 并查集传递链：
 * 1. 横向 + 纵向双轴共 128 bit，大幅降低构图巧合导致的误报；
 * 2. 过滤近纯色/极低梯度退化指纹（全 0 或全 1 附近），避免大量纯底图塌缩成假 100% 组；
 * 3. 加入宽高比守卫（相差 >20% 不视为压缩重图），避免缩放到方形后横图竖图误碰；
 * 4. 用紧致锚点聚类替代并查集传递链，彻底杜绝 A~B~C~D 滚雪球成几十件无关大组。
 *
 * 指纹持久化在设备本地 `cacheDir/dhash_cache_v2.json`（不修改 `meta/` 契约），
 * 首次全量扫描后，后续打开或编辑/删除返回均为增量秒刷。
 */
object SimilarDetector {

    private const val CACHE_FILE = "dhash_cache_v2.json"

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
        /** 主图宽高比（未知则为 0f） */
        val aspect: Float,
    )

    data class SimilarGroup(
        val arts: List<Art>,
        /** 组内平均两两汉明距离（0..128） */
        val avgDistance: Int,
    ) {
        val similarityPct: Int get() = (((128 - avgDistance).coerceIn(0, 128) / 128.0) * 100.0).roundToInt()
    }

    /** 横向 64-bit dHash：输入 9×8 灰度数组（长度 72） */
    internal fun dHashHorizontal(luma9x8: IntArray): Long {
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

    /** 纵向 64-bit dHash：输入 8×9 灰度数组（长度 72） */
    internal fun dHashVertical(luma8x9: IntArray): Long {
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

    /** 128-bit 汉明距离（0..128） */
    fun hamming(a: DualHash, b: DualHash): Int =
        java.lang.Long.bitCount(a.h xor b.h) + java.lang.Long.bitCount(a.v xor b.v)

    /** 退化指纹判定：极少或极多置位通常对应纯色/近空白图，不参与模糊聚类 */
    internal fun isDegenerate(dh: DualHash): Boolean {
        val bits = dh.totalBitsSet
        return bits < 6 || bits > 122
    }

    private fun aspectCompatible(a: Float, b: Float): Boolean {
        if (a <= 0f || b <= 0f) return true
        val ratio = max(a / b, b / a)
        return ratio <= 1.20f
    }

    /**
     * 紧致锚点聚类（非传递链）：
     * - 组内每个成员必须与种子距离 ≤ [maxDistance]；
     * - 且与组内已有每个成员距离 ≤ [maxDistance] + 4 且宽高比兼容。
     * 彻底杜绝单链传递滚雪球出几十件无关稿件。
     */
    internal fun groupByHash(
        rawItems: List<Entry>,
        maxDistance: Int,
        cap: Int = 80,
    ): List<SimilarGroup> {
        val items = rawItems.filterNot { isDegenerate(it.hash) }
        val n = items.size
        if (n < 2) return emptyList()

        // 1. 收集所有满足阈值与宽高比约束的相似边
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

        // 2. 按最紧密邻居优先生成紧致团（clique-like），不传递扩张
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

    /** 清除本地指纹缓存（供「重扫」按钮使用） */
    fun clearCache(ctx: Context) {
        runCatching { File(ctx.cacheDir, CACHE_FILE).delete() }
    }

    /** 为全库稿件主图计算（或从本地缓存秒读）128-bit 双向 dHash */
    suspend fun computeAll(
        ctx: Context,
        arts: List<Art>,
        lib: Library,
        onProgress: (done: Int, total: Int) -> Unit,
    ): List<Entry> = withContext(Dispatchers.IO) {
        val cacheFile = File(ctx.cacheDir, CACHE_FILE)
        val cache = loadCache(cacheFile)
        var dirty = false
        val total = arts.size
        val out = ArrayList<Entry>(total)
        for ((i, art) in arts.withIndex()) {
            val v = art.primary
            if (v != null && v.blob.isNotBlank()) {
                val cached = cache[v.blob]
                val hash = if (cached != null) {
                    cached
                } else {
                    val file = lib.thumb(v).takeIf { it.isFile } ?: lib.blob(v)
                    val computed = file?.let { computeFileDualHash(it) }
                    if (computed != null) {
                        cache[v.blob] = computed
                        dirty = true
                    }
                    computed
                }
                if (hash != null) {
                    val aspect = if (v.w > 0 && v.h > 0) v.w.toFloat() / v.h.toFloat() else 0f
                    out += Entry(art = art, hash = hash, aspect = aspect)
                }
            }
            if (i % 16 == 0 || i == total - 1) {
                withContext(Dispatchers.Main) { onProgress(i + 1, total) }
            }
        }
        if (dirty) saveCache(cacheFile, cache)
        out
    }

    private fun computeFileDualHash(file: File): DualHash? = runCatching {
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
        val hHash = scaledLuma(decoded, 9, 8).let(::dHashHorizontal)
        val vHash = scaledLuma(decoded, 8, 9).let(::dHashVertical)
        decoded.recycle()
        DualHash(hHash, vHash)
    }.getOrNull()

    private fun scaledLuma(src: Bitmap, tw: Int, th: Int): IntArray {
        val small = Bitmap.createScaledBitmap(src, tw, th, true)
        val pixels = IntArray(tw * th)
        small.getPixels(pixels, 0, tw, 0, 0, tw, th)
        if (small !== src) small.recycle()
        return IntArray(pixels.size) { idx ->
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
    }

    private fun loadCache(file: File): MutableMap<String, DualHash> {
        val out = HashMap<String, DualHash>(2048)
        if (!file.isFile) return out
        runCatching {
            val o = JSONObject(file.readText())
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                DualHash.decode(o.optString(k))?.let { dh -> out[k] = dh }
            }
        }
        return out
    }

    private fun saveCache(file: File, cache: Map<String, DualHash>) {
        runCatching {
            val o = JSONObject()
            cache.forEach { (k, v) -> o.put(k, v.encode()) }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
    }
}

private fun formatFileBytes(bytes: Long): String {
    if (bytes <= 0L) return "未知大小"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    return String.format(Locale.US, "%.2f MB", kb / 1024.0)
}

/**
 * 相似 / 重复图检测全屏二级页（参考 Pixcall 扫描重复文件插件）。
 *
 * - 首次全量扫描后指纹落盘缓存，后续随时打开或从详情页删/合并后返回都会基于最新 `arts` 实时刷新；
 * - 每张候选卡片展示标题、时间、尺寸、原图大小与归属文件夹，点卡片直达详情页整理。
 */
@Composable
fun SimilarScreen(
    arts: List<Art>,
    lib: Library,
    folders: FolderBook,
    threshold: Int,
    onThreshold: (Int) -> Unit,
    onOpenArt: (String) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }

    val ctx = LocalContext.current
    var scanNonce by remember { mutableIntStateOf(0) }
    var done by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(arts.size) }
    var entries by remember { mutableStateOf<List<SimilarDetector.Entry>?>(null) }

    LaunchedEffect(arts, scanNonce) {
        done = 0
        total = arts.size
        entries = SimilarDetector.computeAll(ctx, arts, lib) { d, t ->
            done = d
            total = t
        }
    }

    val groups = remember(entries, threshold) {
        entries?.let { SimilarDetector.groupByHash(it, maxDistance = threshold) }
    }
    val totalDupArts = remember(groups) { groups?.sumOf { it.arts.size } ?: 0 }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .navigationBarsPadding(),
    ) {
        // 顶栏
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(GI.Back, onClick = onClose, background = Color.Transparent)
            Spacer(Modifier.width(Space.xxs))
            Column(Modifier.weight(1f)) {
                Text("相似 / 重复图", style = T.titleSm, color = Paper)
                Text(
                    when {
                        groups == null -> "正在扫描 $done / $total…"
                        groups.isEmpty() -> "已扫描 ${entries?.size ?: 0} 件 · 未发现疑似重图"
                        else -> "共 ${groups.size} 组 · $totalDupArts 件疑似相似或压缩重图"
                    },
                    style = T.micro,
                    color = Muted,
                )
            }
            ChipPill("重扫") {
                SimilarDetector.clearCache(ctx)
                entries = null
                scanNonce++
            }
        }

        // 灵敏度切换 + 实时说明
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChipPill("严格", selected = threshold == 8) { onThreshold(8) }
            ChipPill("标准", selected = threshold == 12) { onThreshold(12) }
            ChipPill("宽松", selected = threshold == 16) { onThreshold(16) }
            Spacer(Modifier.weight(1f))
            Text("点卡片进详情整理", style = T.micro, color = Muted)
        }

        if (groups == null) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val progress = if (total > 0) done.toFloat() / total else 0f
                Text("正在计算本地图像指纹…", style = T.body, color = Paper)
                Spacer(Modifier.height(Space.m))
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = Accent,
                    trackColor = CHigh,
                )
                Spacer(Modifier.height(Space.s))
                Text(
                    "$done / $total · 首次全量计算后会自动缓存，后续进入秒开",
                    style = T.micro,
                    color = Muted,
                )
            }
        } else if (groups.isEmpty()) {
            EmptyState(
                title = "没有发现疑似重复图",
                sub = "当前灵敏度下未检出相似或压缩重图，可切换「宽松」重试",
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(Space.m),
            ) {
                itemsIndexed(groups, key = { idx, g -> "${idx}_${g.arts.first().id}" }) { idx, g ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(CardBg)
                            .border(1.dp, Outline, RoundedCornerShape(16.dp))
                            .padding(12.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "第 ${idx + 1} 组 · ${g.arts.size} 件",
                                style = T.bodySm,
                                color = Paper,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "相似度 ~${g.similarityPct}%",
                                style = T.micro,
                                color = Accent,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(AccentC)
                                    .border(1.dp, AccentC2, RoundedCornerShape(50))
                                    .padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            g.arts.forEach { a ->
                                val pv = a.primary
                                val thumb = remember(pv?.blob, pv?.ext) {
                                    pv?.let { lib.thumb(it).takeIf { f -> f.isFile } ?: lib.blob(it) }
                                }
                                val fileSizeText = remember(pv?.blob, pv?.ext) {
                                    val f = pv?.let { lib.blob(it) }
                                    formatFileBytes(f?.length() ?: 0L)
                                }
                                val folderName = remember(a.folderId, folders) {
                                    a.folderId?.let { folders.byId(it)?.name } ?: "未分类"
                                }
                                Column(
                                    Modifier
                                        .width(156.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(CHigh)
                                        .border(1.dp, Outline, RoundedCornerShape(12.dp))
                                        .clickable { onOpenArt(a.id) }
                                        .padding(7.dp),
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(120.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(CardBg),
                                    ) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(ctx).data(thumb).size(320).build(),
                                            contentDescription = a.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        if (a.versions.size > 1) {
                                            Text(
                                                "${a.versions.size} 版",
                                                style = T.micro,
                                                color = Paper,
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(4.dp)
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(CardBg.copy(alpha = 0.88f))
                                                    .border(1.dp, Outline, RoundedCornerShape(6.dp))
                                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        a.title.ifBlank { "未命名" },
                                        style = T.label,
                                        color = Paper,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        Dates.display(a.receivedAt),
                                        style = T.micro,
                                        color = Muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        buildString {
                                            if (pv != null && pv.w > 0 && pv.h > 0) {
                                                append("${pv.w}×${pv.h} · ")
                                            }
                                            append(fileSizeText)
                                        },
                                        style = T.micro,
                                        color = OnMid,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "📁 $folderName",
                                        style = T.micro,
                                        color = Muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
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
