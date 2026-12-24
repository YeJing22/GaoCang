package com.yejing.artvault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max

internal class OcrCache(raw: JSONObject = JSONObject()) {
    private data class Record(val text: String, val original: Boolean)
    private val entries = ConcurrentHashMap<String, Record>()

    init {
        raw.keys().forEach { sha ->
            when (val value = raw.opt(sha)) {
                // v1 没有来源，保留已有文本，下一次增量扫描遇到原图时可重新识别。
                is String -> if (value.isNotBlank()) entries[sha] = Record(value, false)
                is JSONObject -> (value.opt("text") as? String)?.let { entries[sha] = Record(it, value.optBoolean("original")) }
            }
        }
    }

    fun text(sha: String): String? = entries[sha]?.text
    fun needs(sha: String, original: Boolean): Boolean {
        val cached = entries[sha] ?: return true
        return original && !cached.original
    }

    suspend fun scan(sha: String, original: Boolean, recognize: suspend () -> String): Boolean = try {
        val text = recognize()
        entries[sha] = Record(text, original)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    fun json() = JSONObject().also { output ->
        entries.forEach { (sha, r) -> output.put(sha, JSONObject().put("text", r.text).put("original", r.original)) }
    }
}

/**
 * 纯本地离线 OCR 文字索引引擎（ML Kit Chinese Bundled，支持中/英/日文，不联网、不依赖 GMS）。
 *
 * 索引落在 `filesDir/vision_index/ocr_v2.json`，按主图 `sha256` 键控；
 * 无文字的图片也会写入空字符串 `""` 作为“已扫过”标记，增量扫描时自动跳过。
 */
object VisionOcr {

    private const val INDEX_DIR = "vision_index"
    private const val INDEX_FILE = "ocr_v2.json"
    private const val MAX_DIM = 1600

    @Volatile private var cache = OcrCache()
    data class ScanResult(val updated: Int, val failed: Int, val persisted: Boolean)
    @Volatile
    private var loaded = false

    private fun indexFile(ctx: Context): File =
        File(File(ctx.filesDir, INDEX_DIR), INDEX_FILE)

    fun ensureLoaded(ctx: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val file = indexFile(ctx)
            val input = if (file.isFile) file else File(file.parentFile, "ocr_v1.json")
            if (input.isFile) runCatching { cache = OcrCache(JSONObject(input.readText())) }
            loaded = true
        }
    }

    private fun persist(ctx: Context): Boolean = writeJsonAtomic(indexFile(ctx), cache.json())

    fun textOf(ctx: Context, art: Art): String {
        ensureLoaded(ctx)
        val sha = art.primary?.blob ?: return ""
        return cache.text(sha).orEmpty()
    }

    fun indexedCount(ctx: Context, arts: List<Art>): Int {
        ensureLoaded(ctx)
        return arts.count { a ->
            val sha = a.primary?.blob
            !sha.isNullOrBlank() && cache.text(sha) != null
        }
    }

    fun nonEmptyCount(ctx: Context, arts: List<Art>): Int {
        ensureLoaded(ctx)
        return arts.count { a ->
            val sha = a.primary?.blob
            !sha.isNullOrBlank() && !cache.text(sha).isNullOrBlank()
        }
    }

    fun clear(ctx: Context): Boolean {
        val next = OcrCache()
        if (!writeJsonAtomic(indexFile(ctx), next.json())) return false
        cache = next
        loaded = true
        File(indexFile(ctx).parentFile, "ocr_v1.json").delete()
        return true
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
    ): ScanResult = withContext(Dispatchers.IO) {
        ensureLoaded(ctx)
        val pending = linkedMapOf<String, Pair<File, Boolean>>()
        var failed = 0
        for (a in arts) {
            ensureActive()
            val v = a.primary ?: continue
            if (v.blob.isBlank() || pending.containsKey(v.blob)) continue
            if (!cache.needs(v.blob, true)) continue
            val original = lib.blob(v)
            if (!cache.needs(v.blob, original != null)) continue
            val file = original ?: lib.thumb(v)
            if (!file.isFile) failed++ else pending[v.blob] = file to (original != null)
        }
        if (pending.isEmpty()) {
            onProgress(0, 0)
            return@withContext ScanResult(0, failed, true)
        }

        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        var updated = 0
        var dirty = false
        val total = pending.size
        try {
            for ((idx, pair) in pending.entries.withIndex()) {
                ensureActive()
                if (shouldStop()) break
                val (file, original) = pair.value
                if (cache.scan(pair.key, original) { recognizeFile(recognizer, file) }) {
                    updated++
                    dirty = true
                    if (updated % 15 == 0) dirty = !persist(ctx)
                } else failed++
                if ((idx + 1) % 3 == 0 || idx == total - 1) onProgress(idx + 1, total)
            }
        } finally {
            if (dirty) dirty = !persist(ctx)
            runCatching { recognizer.close() }
        }
        ScanResult(updated, failed, !dirty)
    }

    private suspend fun recognizeFile(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        file: File,
    ): String {
        val bmp = checkNotNull(decodeBounded(file)) { "无法解码图片" }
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
