package com.yejing.artvault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cbrt
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 纯本地色卡找图引擎：基于缩略图采样 + 简化 K-Means 聚类提取每张图的前 5 个主色（RGB + 占比），
 * 通过 CIELAB ΔE76 色差计算稿件与目标色卡的相似度。
 *
 * 缓存落在设备本地 `filesDir/vision_index/color_v1.json`，按主图 `sha256` 键控，
 * 不触碰库内 `meta/` 数据契约，可随时清空重建。
 */
object VisionColor {

    private const val INDEX_DIR = "vision_index"
    private const val INDEX_FILE = "color_v1.json"
    private const val SAMPLE_SIZE = 48
    private const val TOP_COLORS = 5

    data class Swatch(
        val id: String,
        val label: String,
        val rgb: Int,
        /** 允许命中的最大 CIELAB 色差阈值 */
        val maxDeltaE: Float = 36f,
    ) {
        val lab: Lab = rgbToLab(rgb)
    }

    data class Lab(val l: Float, val a: Float, val b: Float)

    data class ExtractedColor(
        val rgb: Int,
        /** 该主色在有效像素中的占比（0..1） */
        val ratio: Float,
    ) {
        val lab: Lab = rgbToLab(rgb)
    }

    /** 12 枚画稿常用色卡：覆盖色相环 + 粉/棕/黑白灰 */
    val PRESET_SWATCHES: List<Swatch> = listOf(
        Swatch("red", "红", 0xFFE04848.toInt(), 36f),
        Swatch("pink", "粉", 0xFFF28CB1.toInt(), 34f),
        Swatch("orange", "橙", 0xFFEF8A3E.toInt(), 36f),
        Swatch("yellow", "黄", 0xFFF2CF4E.toInt(), 36f),
        Swatch("green", "绿", 0xFF56B870.toInt(), 38f),
        Swatch("cyan", "青", 0xFF42B8C4.toInt(), 36f),
        Swatch("blue", "蓝", 0xFF4B84E8.toInt(), 38f),
        Swatch("purple", "紫", 0xFF9366DC.toInt(), 38f),
        Swatch("brown", "棕", 0xFF8C5A3C.toInt(), 34f),
        Swatch("white", "白", 0xFFF5F5F2.toInt(), 24f),
        Swatch("gray", "灰", 0xFF8E9199.toInt(), 24f),
        Swatch("black", "黑", 0xFF1F2128.toInt(), 26f),
    )

    private val cache = ConcurrentHashMap<String, List<ExtractedColor>>()
    @Volatile
    private var loaded = false

    fun swatchById(id: String?): Swatch? =
        if (id == null) null else PRESET_SWATCHES.firstOrNull { it.id == id }

    private fun indexFile(ctx: Context): File =
        File(File(ctx.filesDir, INDEX_DIR), INDEX_FILE)

    fun ensureLoaded(ctx: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val f = indexFile(ctx)
            if (f.isFile) {
                runCatching {
                    val root = JSONObject(f.readText())
                    val keys = root.keys()
                    while (keys.hasNext()) {
                        val sha = keys.next()
                        val arr = root.optJSONArray(sha) ?: continue
                        val list = ArrayList<ExtractedColor>(arr.length())
                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONObject(i) ?: continue
                            val rgb = item.optInt("c", 0)
                            val ratio = item.optDouble("r", 0.0).toFloat()
                            if (ratio > 0f) list += ExtractedColor(rgb, ratio)
                        }
                        if (list.isNotEmpty()) cache[sha] = list
                    }
                }
            }
            loaded = true
        }
    }

    private fun persist(ctx: Context) {
        val f = indexFile(ctx)
        f.parentFile?.mkdirs()
        val o = JSONObject()
        cache.forEach { (sha, colors) ->
            val arr = JSONArray()
            colors.forEach { c ->
                arr.put(JSONObject().put("c", c.rgb).put("r", c.ratio.toDouble()))
            }
            o.put(sha, arr)
        }
        writeJsonAtomic(f, o)
    }

    fun indexedCount(ctx: Context, arts: List<Art>): Int {
        ensureLoaded(ctx)
        return arts.count { a ->
            val sha = a.primary?.blob
            !sha.isNullOrBlank() && cache.containsKey(sha)
        }
    }

    fun clear(ctx: Context) {
        cache.clear()
        loaded = true
        runCatching { indexFile(ctx).delete() }
    }

    /** 增量扫描缺失颜色指纹的稿件 */
    suspend fun buildIndex(
        ctx: Context,
        arts: List<Art>,
        lib: Library,
        shouldStop: () -> Boolean = { false },
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Int = withContext(Dispatchers.IO) {
        ensureLoaded(ctx)
        val pending = ArrayList<Pair<String, File>>()
        val seen = HashSet<String>()
        for (a in arts) {
            val v = a.primary ?: continue
            val sha = v.blob
            if (sha.isBlank() || cache.containsKey(sha) || !seen.add(sha)) continue
            val file = lib.thumb(v).takeIf { it.isFile } ?: lib.blob(v)?.takeIf { it.isFile } ?: continue
            pending += sha to file
        }
        if (pending.isEmpty()) {
            onProgress(0, 0)
            return@withContext 0
        }
        var added = 0
        val total = pending.size
        for ((idx, pair) in pending.withIndex()) {
            if (shouldStop()) break
            val (sha, file) = pair
            val extracted = runCatching { extractFromFile(file) }.getOrNull()
            if (!extracted.isNullOrEmpty()) {
                cache[sha] = extracted
                added++
            }
            if ((idx + 1) % 25 == 0 || idx == total - 1) {
                onProgress(idx + 1, total)
            }
        }
        if (added > 0) persist(ctx)
        added
    }

    /**
     * 按目标色卡筛选并按匹配度（综合 CIELAB 色差与主色占比）从高到低排序。
     */
    fun matchAndSort(ctx: Context, arts: List<Art>, swatch: Swatch): List<Art> {
        ensureLoaded(ctx)
        val target = swatch.lab
        val maxDe = swatch.maxDeltaE
        val scored = ArrayList<Pair<Art, Float>>()
        for (a in arts) {
            val sha = a.primary?.blob ?: continue
            val colors = cache[sha] ?: continue
            var bestScore = Float.MAX_VALUE
            for (c in colors) {
                if (c.ratio < 0.04f) continue
                val de = deltaE(target, c.lab)
                if (de <= maxDe) {
                    // 占比越大的主色略微加分（等效色差最多减 6），保证主色调图排在点缀色图前面
                    val weighted = de - (c.ratio.coerceIn(0f, 0.5f) * 12f)
                    if (weighted < bestScore) bestScore = weighted
                }
            }
            if (bestScore < Float.MAX_VALUE) {
                scored += a to bestScore
            }
        }
        return scored.sortedBy { it.second }.map { it.first }
    }

    internal fun extractFromFile(file: File): List<ExtractedColor> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val maxDim = max(bounds.outWidth, bounds.outHeight)
        val sample = if (maxDim > SAMPLE_SIZE * 2) maxDim / SAMPLE_SIZE else 1
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample.coerceAtLeast(1)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return emptyList()
        val bmp = if (raw.width > SAMPLE_SIZE || raw.height > SAMPLE_SIZE) {
            val scale = SAMPLE_SIZE.toFloat() / max(raw.width, raw.height).toFloat()
            val nw = (raw.width * scale).toInt().coerceAtLeast(1)
            val nh = (raw.height * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(raw, nw, nh, true).also {
                if (it !== raw) raw.recycle()
            }
        } else {
            raw
        }
        val pixels = IntArray(bmp.width * bmp.height)
        bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        bmp.recycle()
        return extractFromPixels(pixels)
    }

    /**
     * 从 ARGB 像素数组提取前 [TOP_COLORS] 个代表色：
     * 1. 跳过半透明/透明像素（避免 PNG 透明底污染主色）
     * 2. 使用 4-bit 量化桶（4096 桶）快速统计频次，再将相邻色合并到前 5 簇，极速且确定性可测。
     */
    internal fun extractFromPixels(pixels: IntArray): List<ExtractedColor> {
        val counts = HashMap<Int, Int>(256)
        val sumR = HashMap<Int, Long>(256)
        val sumG = HashMap<Int, Long>(256)
        val sumB = HashMap<Int, Long>(256)
        var valid = 0

        for (px in pixels) {
            val a = (px ushr 24) and 0xFF
            if (a < 128) continue
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val key = ((r ushr 4) shl 8) or ((g ushr 4) shl 4) or (b ushr 4)
            counts[key] = (counts[key] ?: 0) + 1
            sumR[key] = (sumR[key] ?: 0L) + r
            sumG[key] = (sumG[key] ?: 0L) + g
            sumB[key] = (sumB[key] ?: 0L) + b
            valid++
        }
        if (valid == 0) return emptyList()

        // 取出像素数最多的候选桶并按色差合并过近的桶
        val sortedBuckets = counts.entries.sortedByDescending { it.value }
        val clusters = ArrayList<Cluster>(TOP_COLORS)

        for ((key, cnt) in sortedBuckets) {
            val r = (sumR[key]!! / cnt).toInt()
            val g = (sumG[key]!! / cnt).toInt()
            val b = (sumB[key]!! / cnt).toInt()
            val rgb = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            val lab = rgbToLab(rgb)

            var merged = false
            for (cl in clusters) {
                if (deltaE(cl.lab, lab) < 18f) {
                    cl.add(r, g, b, cnt)
                    merged = true
                    break
                }
            }
            if (!merged && clusters.size < TOP_COLORS) {
                clusters += Cluster(r.toLong() * cnt, g.toLong() * cnt, b.toLong() * cnt, cnt)
            }
        }

        return clusters
            .sortedByDescending { it.count }
            .map { cl ->
                val r = (cl.rSum / cl.count).toInt().coerceIn(0, 255)
                val g = (cl.gSum / cl.count).toInt().coerceIn(0, 255)
                val b = (cl.bSum / cl.count).toInt().coerceIn(0, 255)
                val rgb = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                ExtractedColor(rgb = rgb, ratio = cl.count.toFloat() / valid.toFloat())
            }
    }

    private class Cluster(
        var rSum: Long,
        var gSum: Long,
        var bSum: Long,
        var count: Int,
    ) {
        var lab: Lab = computeLab()
            private set

        fun add(r: Int, g: Int, b: Int, cnt: Int) {
            rSum += r.toLong() * cnt
            gSum += g.toLong() * cnt
            bSum += b.toLong() * cnt
            count += cnt
            lab = computeLab()
        }

        private fun computeLab(): Lab {
            val r = (rSum / count).toInt().coerceIn(0, 255)
            val g = (gSum / count).toInt().coerceIn(0, 255)
            val b = (bSum / count).toInt().coerceIn(0, 255)
            return rgbToLab((0xFF shl 24) or (r shl 16) or (g shl 8) or b)
        }
    }

    internal fun rgbToLab(rgb: Int): Lab {
        val sr = ((rgb ushr 16) and 0xFF) / 255.0
        val sg = ((rgb ushr 8) and 0xFF) / 255.0
        val sb = (rgb and 0xFF) / 255.0

        val r = if (sr > 0.04045) ((sr + 0.055) / 1.055).pow(2.4) else sr / 12.92
        val g = if (sg > 0.04045) ((sg + 0.055) / 1.055).pow(2.4) else sg / 12.92
        val b = if (sb > 0.04045) ((sb + 0.055) / 1.055).pow(2.4) else sb / 12.92

        // D65 白点参考
        val x = (r * 0.4124564 + g * 0.3575761 + b * 0.1804375) / 0.95047
        val y = (r * 0.2126729 + g * 0.7151522 + b * 0.0721750) / 1.00000
        val z = (r * 0.0193339 + g * 0.1191920 + b * 0.9503041) / 1.08883

        fun f(t: Double): Double = if (t > 0.008856) cbrt(t) else (7.787 * t) + (16.0 / 116.0)

        val fx = f(x)
        val fy = f(y)
        val fz = f(z)

        val l = (116.0 * fy - 16.0).toFloat()
        val a = (500.0 * (fx - fy)).toFloat()
        val bLab = (200.0 * (fy - fz)).toFloat()
        return Lab(l, a, bLab)
    }

    internal fun deltaE(c1: Lab, c2: Lab): Float {
        val dl = c1.l - c2.l
        val da = c1.a - c2.a
        val db = c1.b - c2.b
        return sqrt(dl * dl + da * da + db * db)
    }
}
