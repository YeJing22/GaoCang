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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.EmptyState
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.RoundIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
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
 * 同时维护进程内内存缓存：进详情页再返回时直接同步渲染，零进度条闪烁、不丢滚动位置。
 */
object SimilarDetector {

    private const val CACHE_FILE = "dhash_cache_v2.json"
    private const val IGNORED_FILE = "similar_ignored_v1.json"

    /** 进程内内存指纹缓存，避免从详情页返回时重读磁盘并闪现进度条 */
    private val memCache = ConcurrentHashMap<String, DualHash>()
    @Volatile
    var hasScanned: Boolean = false
        private set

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
        /** 组唯一键（用于持久化「忽略此组」与保持组内选中态） */
        val key: String = arts.map { it.id }.sorted().joinToString("|")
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

    /** 已有内存缓存时，立即同步映射出当前 `arts` 的指纹列表（返回 null 表示尚未做过扫描） */
    fun snapshotEntries(arts: List<Art>): List<Entry>? {
        if (!hasScanned) return null
        val out = ArrayList<Entry>(arts.size)
        for (art in arts) {
            val v = art.primary ?: continue
            if (v.blob.isBlank()) continue
            val dh = memCache[v.blob] ?: continue
            val aspect = if (v.w > 0 && v.h > 0) v.w.toFloat() / v.h.toFloat() else 0f
            out += Entry(art = art, hash = dh, aspect = aspect)
        }
        return out
    }

    /** 清除内存与磁盘指纹缓存（供「重扫」按钮使用） */
    fun clearCache(ctx: Context) {
        memCache.clear()
        hasScanned = false
        runCatching { File(ctx.cacheDir, CACHE_FILE).delete() }
    }

    /** 读取本地忽略组列表 */
    fun loadIgnored(ctx: Context): Set<String> {
        val f = File(ctx.cacheDir, IGNORED_FILE)
        if (!f.isFile) return emptySet()
        return runCatching {
            val arr = JSONArray(f.readText())
            buildSet {
                for (i in 0 until arr.length()) {
                    arr.optString(i, "").takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }.getOrDefault(emptySet())
    }

    /** 新增一个忽略组并写盘 */
    fun addIgnored(ctx: Context, groupKey: String): Set<String> {
        val next = loadIgnored(ctx) + groupKey
        saveIgnored(ctx, next)
        return next
    }

    /** 恢复所有已忽略组 */
    fun clearIgnored(ctx: Context): Set<String> {
        runCatching { File(ctx.cacheDir, IGNORED_FILE).delete() }
        return emptySet()
    }

    private fun saveIgnored(ctx: Context, keys: Set<String>) {
        runCatching {
            val f = File(ctx.cacheDir, IGNORED_FILE)
            val arr = JSONArray()
            keys.forEach { arr.put(it) }
            val tmp = File(f.parentFile, "${f.name}.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(f)) {
                tmp.copyTo(f, overwrite = true)
                tmp.delete()
            }
        }
    }

    /** 为全库稿件主图计算（或从本地/内存缓存秒读）128-bit 双向 dHash */
    suspend fun computeAll(
        ctx: Context,
        arts: List<Art>,
        lib: Library,
        onProgress: (done: Int, total: Int) -> Unit,
    ): List<Entry> = withContext(Dispatchers.IO) {
        val cacheFile = File(ctx.cacheDir, CACHE_FILE)
        if (memCache.isEmpty()) {
            memCache.putAll(loadCache(cacheFile))
        }
        var dirty = false
        val total = arts.size
        val out = ArrayList<Entry>(total)
        for ((i, art) in arts.withIndex()) {
            val v = art.primary
            if (v != null && v.blob.isNotBlank()) {
                val cached = memCache[v.blob]
                val hash = if (cached != null) {
                    cached
                } else {
                    val file = lib.thumb(v).takeIf { it.isFile } ?: lib.blob(v)
                    val computed = file?.let { computeFileDualHash(it) }
                    if (computed != null) {
                        memCache[v.blob] = computed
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
        if (dirty) saveCache(cacheFile, memCache)
        hasScanned = true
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

/** 提升到 Root 保存的相似图页会话状态，跨详情页往返不丢滚动进度与选中项 */
class SimilarViewState {
    var scrollIndex: Int = 0
    var scrollOffset: Int = 0
    var picks by mutableStateOf<Map<String, String>>(emptyMap())
}

private fun formatFileBytes(bytes: Long): String = formatFileSize(bytes).ifBlank { "未知大小" }

/**
 * 相似 / 重复图检测全屏二级页（参考 Pixcall 扫描重复文件插件）。
 *
 * - 首次全量扫描后指纹进入内存 + 磁盘双层缓存：从详情页返回零进度条闪烁、精确保持滚动位置；
 * - 点卡片选中「要保留的那一份」，点缩略图「查看」角标进详情页；
 * - 组底提供「忽略此组」（可恢复）与「保留此份（删其余 X 件）」（其余进回收站，实时刷新）。
 */
@Composable
fun SimilarScreen(
    arts: List<Art>,
    lib: Library,
    folders: FolderBook,
    threshold: Int,
    onThreshold: (Int) -> Unit,
    viewState: SimilarViewState,
    onOpenArt: (String) -> Unit,
    onKeepArt: (keep: Art, others: List<Art>) -> Unit,
    onMergeGroup: (primary: Art, groupArts: List<Art>) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }

    val ctx = LocalContext.current
    var scanNonce by remember { mutableIntStateOf(0) }
    var done by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(arts.size) }
    // 已有内存缓存时首帧即同步拿到 entries，不再闪一帧进度条
    var entries by remember { mutableStateOf(SimilarDetector.snapshotEntries(arts)) }
    var ignored by remember { mutableStateOf(SimilarDetector.loadIgnored(ctx)) }
    var confirmKeep by remember { mutableStateOf<Pair<Art, List<Art>>?>(null) }
    var confirmMerge by remember { mutableStateOf<Pair<Art, List<Art>>?>(null) }

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = viewState.scrollIndex,
        initialFirstVisibleItemScrollOffset = viewState.scrollOffset,
    )
    DisposableEffect(listState) {
        onDispose {
            viewState.scrollIndex = listState.firstVisibleItemIndex
            viewState.scrollOffset = listState.firstVisibleItemScrollOffset
        }
    }

    LaunchedEffect(arts, scanNonce) {
        val snap = if (scanNonce == 0) SimilarDetector.snapshotEntries(arts) else null
        if (snap != null) {
            entries = snap
        }
        done = 0
        total = arts.size
        entries = SimilarDetector.computeAll(ctx, arts, lib) { d, t ->
            done = d
            total = t
        }
    }

    val allGroups = remember(entries, threshold) {
        entries?.let { SimilarDetector.groupByHash(it, maxDistance = threshold) }
    }
    val groups = remember(allGroups, ignored) {
        allGroups?.filterNot { it.key in ignored }
    }
    val ignoredCount = remember(allGroups, groups) {
        if (allGroups == null || groups == null) 0 else (allGroups.size - groups.size).coerceAtLeast(0)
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
                viewState.scrollIndex = 0
                viewState.scrollOffset = 0
                viewState.picks = emptyMap()
                scanNonce++
            }
        }

        // 灵敏度切换 + 恢复已忽略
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
            if (ignoredCount > 0 || ignored.isNotEmpty()) {
                val n = if (ignoredCount > 0) ignoredCount else ignored.size
                Text(
                    "恢复已忽略 ($n)",
                    style = T.micro,
                    color = Accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AccentC)
                        .border(1.dp, AccentC2, RoundedCornerShape(50))
                        .clickable { ignored = SimilarDetector.clearIgnored(ctx) }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                )
            } else {
                Text("点卡片选主稿", style = T.micro, color = Muted)
            }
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
                title = "没有待处理的疑似重复图",
                sub = if (ignored.isNotEmpty()) "部分相似组已被忽略，可点右上角「恢复已忽略」重新查看"
                else "当前灵敏度下未检出相似或压缩重图，可切换「宽松」重试",
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(Space.m),
            ) {
                itemsIndexed(groups, key = { _, g -> g.key }) { idx, g ->
                    val pickedId = viewState.picks[g.key]?.takeIf { pid -> g.arts.any { it.id == pid } }
                    val pickedArt = pickedId?.let { pid -> g.arts.firstOrNull { it.id == pid } }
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
                                val isPicked = a.id == pickedId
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
                                        .background(if (isPicked) AccentC else CHigh)
                                        .border(
                                            width = if (isPicked) 2.dp else 1.dp,
                                            color = if (isPicked) Accent else Outline,
                                            shape = RoundedCornerShape(12.dp),
                                        )
                                        .clickable {
                                            viewState.picks = if (isPicked) {
                                                viewState.picks - g.key
                                            } else {
                                                viewState.picks + (g.key to a.id)
                                            }
                                        }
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
                                        // 左上角选中标记
                                        if (isPicked) {
                                            Box(
                                                Modifier
                                                    .align(Alignment.TopStart)
                                                    .padding(5.dp)
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(Accent),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                GIcon(GI.Check, OnAccent, size = 12.dp, strokeWidth = 2.4f)
                                            }
                                        }
                                        // 右上角「查看」入口：直达详情页，不改当前选中态
                                        Text(
                                            "查看",
                                            style = T.micro,
                                            color = Paper,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(4.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(CardBg.copy(alpha = 0.90f))
                                                .border(1.dp, Outline, RoundedCornerShape(6.dp))
                                                .clickable { onOpenArt(a.id) }
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                        if (a.versions.size > 1) {
                                            Text(
                                                "${a.versions.size} 版",
                                                style = T.micro,
                                                color = Paper,
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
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

                        Spacer(Modifier.height(10.dp))
                        // 组底操作栏：忽略 / 合并到此份（合成多版本）/ 仅保留此份（其余进回收站）
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Space.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CHigh)
                                    .border(1.dp, Outline, RoundedCornerShape(10.dp))
                                    .clickable {
                                        viewState.picks = viewState.picks - g.key
                                        ignored = SimilarDetector.addIgnored(ctx, g.key)
                                    }
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("忽略", style = T.label, color = OnMid)
                            }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (pickedArt != null) AccentC else CHigh)
                                    .border(
                                        1.dp,
                                        if (pickedArt != null) AccentC2 else Outline,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable(enabled = pickedArt != null) {
                                        val primary = pickedArt ?: return@clickable
                                        if (g.arts.size >= 2) confirmMerge = primary to g.arts
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (pickedArt != null) "合并到此份" else "选主稿后可合并",
                                    style = T.label,
                                    color = if (pickedArt != null) Accent else Muted,
                                    fontWeight = if (pickedArt != null) FontWeight.Medium else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (pickedArt != null) WarnC else CHigh)
                                    .border(
                                        1.dp,
                                        if (pickedArt != null) Warn.copy(alpha = 0.35f) else Outline,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable(enabled = pickedArt != null) {
                                        val keep = pickedArt ?: return@clickable
                                        val others = g.arts.filter { it.id != keep.id }
                                        if (others.isNotEmpty()) confirmKeep = keep to others
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (pickedArt != null) "仅保留此份" else "选主稿后可删余",
                                    style = T.label,
                                    color = if (pickedArt != null) Warn else Muted,
                                    fontWeight = if (pickedArt != null) FontWeight.Medium else FontWeight.Normal,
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

    confirmKeep?.let { (keep, others) ->
        val keepName = keep.title.ifBlank { "未命名" }
        AlertDialog(
            onDismissRequest = { confirmKeep = null },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("保留「$keepName」？", style = T.titleSm, color = Paper) },
            text = {
                Text(
                    "其余 ${others.size} 件将移入回收站，可在「我的 → 回收站」找回；图片原文件不会删除。",
                    style = T.micro,
                    color = Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmKeep = null
                    onKeepArt(keep, others)
                }) { Text("确认保留并删除其余", style = T.body, color = Warn) }
            },
            dismissButton = {
                TextButton(onClick = { confirmKeep = null }) {
                    Text("取消", style = T.body, color = Muted)
                }
            },
        )
    }

    confirmMerge?.let { (primary, groupArts) ->
        val keepName = primary.title.ifBlank { "未命名" }
        val othersCount = (groupArts.size - 1).coerceAtLeast(1)
        AlertDialog(
            onDismissRequest = { confirmMerge = null },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("合并为「$keepName」？", style = T.titleSm, color = Paper) },
            text = {
                Text(
                    "其余 $othersCount 件稿件的版本将全部并入此稿（保留其元数据与主图），被并掉的槽位会移入回收站，可随时找回。",
                    style = T.micro,
                    color = Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmMerge = null
                    onMergeGroup(primary, groupArts)
                }) { Text("确认合并", style = T.body, color = Accent) }
            },
            dismissButton = {
                TextButton(onClick = { confirmMerge = null }) {
                    Text("取消", style = T.body, color = Muted)
                }
            },
        )
    }
}

/**
 * 导入去重冲突弹窗：完整展示重复图片所在槽位的类型（稿件/非稿件）、标题、版本、完整日期、尺寸大小与归档目录（全部自动换行不截断），
 * 支持点击卡片直接跳转查看该条目的详情页，并提供「强制入库」「删重并入库」「取消」三个决策按钮。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DuplicateConflictDialog(
    hits: List<DupHit>,
    lib: Library,
    folders: FolderBook,
    onOpenArt: ((artId: String) -> Unit)? = null,
    onForceImport: () -> Unit,
    onDeleteAndImport: () -> Unit,
    onCancel: () -> Unit,
) {
    val ctx = LocalContext.current
    val allMatches = remember(hits) {
        hits.flatMap { h -> h.matches.map { m -> h.item to m } }
    }
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 480.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(CardBg)
                .border(1.dp, OutlineSoft, RoundedCornerShape(24.dp))
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    if (hits.size == 1) "这张图片已经在库里了" else "这 ${hits.size} 张图片已经在库里了",
                    style = T.titleSm,
                    color = Paper,
                )
                Text(
                    "已匹配 ${allMatches.size} 处。删重时先入库，仅将成功替换的旧版本移入回收站。",
                    style = T.micro,
                    color = Muted,
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(Space.s),
            ) {
                itemsIndexed(allMatches) { _, (_, match) ->
                    val a = match.art
                    val v = match.ver
                    val isNonArt = a.kind == ArtKind.NonArt
                    val thumb = remember(v.blob, v.ext) {
                        lib.thumb(v).takeIf { f -> f.isFile } ?: lib.blob(v)
                    }
                    val fileSizeText = remember(v.blob, v.ext) {
                        formatFileBytes(lib.blob(v)?.length() ?: 0L)
                    }
                    val folderName = remember(a.folderId, folders) {
                        a.folderId?.let { folders.byId(it)?.name } ?: "未分类"
                    }
                    val verBadge = buildString {
                        if (v.isPrimary) append("★ 主图")
                        else append("第 ${match.verIndex + 1} 版")
                        if (v.label.isNotBlank()) append(" · ${v.label}")
                    }
                    val specText = buildString {
                        if (v.w > 0 && v.h > 0) append("${v.w}×${v.h} · ")
                        append(fileSizeText)
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(CHigh)
                            .border(1.dp, Outline, RoundedCornerShape(14.dp))
                            .then(
                                if (onOpenArt != null) Modifier.clickable { onOpenArt(a.id) }
                                else Modifier
                            )
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CardBg),
                            ) {
                                AsyncImage(
                                    model = ImageRequest.Builder(ctx).data(thumb).size(220).build(),
                                    contentDescription = a.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = if (isNonArt) "非稿件" else "稿件",
                                        style = T.micro,
                                        color = if (isNonArt) Mint else Accent,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (isNonArt) Mint.copy(alpha = 0.16f) else AccentC)
                                            .padding(horizontal = 6.dp, vertical = 1.dp),
                                    )
                                    Text(
                                        text = a.title.ifBlank { "未命名" },
                                        style = T.label,
                                        color = Paper,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                                Text(
                                    text = verBadge,
                                    style = T.micro,
                                    color = Accent,
                                )
                                Text(
                                    text = Dates.display(a.receivedAt),
                                    style = T.micro,
                                    color = Muted,
                                )
                                Text(
                                    text = specText,
                                    style = T.micro,
                                    color = OnMid,
                                )
                            }
                        }

                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "📁 $folderName",
                                style = T.micro,
                                color = OnMid,
                                modifier = Modifier.weight(1f),
                            )
                            if (onOpenArt != null) {
                                Text(
                                    text = "查看详情 ›",
                                    style = T.micro,
                                    color = Accent,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(AccentC)
                                        .border(1.dp, AccentC2, RoundedCornerShape(50))
                                        .clickable { onOpenArt(a.id) }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }

            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AccentC)
                            .border(1.dp, AccentC2, RoundedCornerShape(10.dp))
                            .clickable(onClick = onForceImport),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("强制入库", style = T.label, color = Accent, fontWeight = FontWeight.Medium)
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(WarnC)
                            .border(1.dp, Warn.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .clickable(onClick = onDeleteAndImport),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("删重并入库", style = T.label, color = Warn, fontWeight = FontWeight.Medium)
                    }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CHigh)
                        .border(1.dp, Outline, RoundedCornerShape(10.dp))
                        .clickable(onClick = onCancel),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("取消", style = T.label, color = OnMid)
                }
            }
        }
    }
}
