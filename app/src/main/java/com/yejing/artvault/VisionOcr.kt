package com.yejing.artvault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max

/**
 * 纯本地离线 OCR 文字索引引擎（ML Kit Chinese Bundled，支持中/英/日文，不联网、不依赖 GMS）。
 *
 * 索引落在 `filesDir/vision_index/ocr_v1.json`，按主图 `sha256` 键控；
 * 无文字的图片也会写入空字符串 `""` 作为“已扫过”标记，增量扫描时自动跳过。
 */
object VisionOcr {

    private const val INDEX_DIR = "vision_index"
    private const val INDEX_FILE = "ocr_v1.json"
    private const val MAX_DIM = 1600

    private val cache = ConcurrentHashMap<String, String>()
    @Volatile
    private var loaded = false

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
                        cache[sha] = root.optString(sha, "")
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
        cache.forEach { (sha, text) -> o.put(sha, text) }
        writeJsonAtomic(f, o)
    }

    fun textOf(ctx: Context, art: Art): String {
        ensureLoaded(ctx)
        val sha = art.primary?.blob ?: return ""
        return cache[sha].orEmpty()
    }

    fun indexedCount(ctx: Context, arts: List<Art>): Int {
        ensureLoaded(ctx)
        return arts.count { a ->
            val sha = a.primary?.blob
            !sha.isNullOrBlank() && cache.containsKey(sha)
        }
    }

    fun nonEmptyCount(ctx: Context, arts: List<Art>): Int {
        ensureLoaded(ctx)
        return arts.count { a ->
            val sha = a.primary?.blob
            !sha.isNullOrBlank() && !cache[sha].isNullOrBlank()
        }
    }

    fun clear(ctx: Context) {
        cache.clear()
        loaded = true
        runCatching { indexFile(ctx).delete() }
    }

    /**
     * 增量 OCR 扫描：只处理尚未在索引中的主图，每 15 张定期落盘防止中途退出丢失进度。
     */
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
            // 优先原图以保小字清晰度，缺失时回落缩略图
            val file = lib.blob(v)?.takeIf { it.isFile } ?: lib.thumb(v).takeIf { it.isFile } ?: continue
            pending += sha to file
        }
        if (pending.isEmpty()) {
            onProgress(0, 0)
            return@withContext 0
        }

        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        var processed = 0
        var dirty = false
        val total = pending.size
        try {
            for ((idx, pair) in pending.withIndex()) {
                if (shouldStop()) break
                val (sha, file) = pair
                val text = runCatching { recognizeFile(recognizer, file) }.getOrDefault("")
                cache[sha] = text
                processed++
                dirty = true
                if (processed % 15 == 0) {
                    persist(ctx)
                    dirty = false
                }
                if ((idx + 1) % 3 == 0 || idx == total - 1) {
                    onProgress(idx + 1, total)
                }
            }
        } finally {
            if (dirty) persist(ctx)
            runCatching { recognizer.close() }
        }
        processed
    }

    private suspend fun recognizeFile(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        file: File,
    ): String {
        val bmp = decodeBounded(file) ?: return ""
        return try {
            val image = InputImage.fromBitmap(bmp, 0)
            val result = awaitTask(recognizer.process(image))
            result.text
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(800)
        } finally {
            bmp.recycle()
        }
    }

    private fun decodeBounded(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val maxDim = max(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (maxDim / (sample * 2) >= MAX_DIM) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        val curMax = max(raw.width, raw.height)
        if (curMax <= MAX_DIM) return raw
        val scale = MAX_DIM.toFloat() / curMax.toFloat()
        val nw = (raw.width * scale).toInt().coerceAtLeast(1)
        val nh = (raw.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(raw, nw, nh, true).also {
            if (it !== raw) raw.recycle()
        }
    }

    private suspend fun <T> awaitTask(task: com.google.android.gms.tasks.Task<T>): T =
        suspendCancellableCoroutine { cont ->
            task.addOnSuccessListener { res ->
                if (cont.isActive) cont.resume(res)
            }.addOnFailureListener { e ->
                if (cont.isActive) cont.resumeWithException(e)
            }.addOnCanceledListener {
                if (cont.isActive) cont.cancel()
            }
        }
}
