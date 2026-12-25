package com.yejing.artvault.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.exif.ExifIFD0Directory
import com.yejing.artvault.SimilarCore
import com.yejing.artvault.StoredBlob
import com.yejing.artvault.extOfMimeOrName
import com.yejing.artvault.writeBinaryAtomic
import com.yejing.artvault.storeStreamToBlob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import java.io.File
import java.util.Collections
import kotlin.math.max
import kotlin.math.roundToInt

/** 解码后的媒体结果：支持静态图与多帧 GIF 动图 */
sealed interface LoadedMedia {
    data class Static(val bitmap: ImageBitmap) : LoadedMedia
    data class Animated(val frames: List<ImageBitmap>, val delaysMs: List<Int>) : LoadedMedia
}

/**
 * 基于 Skia (Skiko) + metadata-extractor 的桌面端图像管线：
 * - 原生支持 PNG / JPG / WebP / GIF(含动图) / BMP；
 * - 零外部命令行依赖，原生编码 `.w640.webp` 缩略图与角色 `.webp` 头像；
 * - 双向 128-bit dHash 与 Android 端口径完全一致。
 */
object DesktopImages {

    private const val MAX_THUMB_CACHE = 520
    private val thumbCache: MutableMap<String, ImageBitmap> = Collections.synchronizedMap(
        object : LinkedHashMap<String, ImageBitmap>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
                size > MAX_THUMB_CACHE
        }
    )

    private const val MAX_FULL_CACHE = 24
    private val fullCache: MutableMap<String, LoadedMedia> = Collections.synchronizedMap(
        object : LinkedHashMap<String, LoadedMedia>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LoadedMedia>?): Boolean =
                size > MAX_FULL_CACHE
        }
    )

    private fun cacheKey(f: File): String = "${f.absolutePath}#${f.lastModified()}"

    fun clearMemoryCache() {
        thumbCache.clear()
        fullCache.clear()
    }

    /** 仅读文件头获取原图真实像素宽高（含 JPEG EXIF 方向校正，不解码整图） */
    fun readBlobSize(file: File): Pair<Int, Int>? = runCatching {
        if (!file.isFile) return null
        var w = 0
        var h = 0
        var ori = 1
        runCatching {
            val meta = ImageMetadataReader.readMetadata(file)
            val exif = meta.getFirstDirectoryOfType(ExifIFD0Directory::class.java)
            if (exif != null && exif.containsTag(ExifIFD0Directory.TAG_ORIENTATION)) {
                ori = exif.getInt(ExifIFD0Directory.TAG_ORIENTATION)
            }
        }
        Data.makeFromBytes(file.readBytes()).use { data ->
            Codec.makeFromData(data).use { codec ->
                w = codec.width
                h = codec.height
            }
        }
        if (w <= 0 || h <= 0) return null
        val rotated = ori == 5 || ori == 6 || ori == 7 || ori == 8
        if (rotated) h to w else w to h
    }.getOrNull()

    private fun readExifOrientation(file: File): Int = runCatching {
        val ext = file.extension.lowercase()
        if (ext != "jpg" && ext != "jpeg") return 1
        val meta = ImageMetadataReader.readMetadata(file)
        val exif = meta.getFirstDirectoryOfType(ExifIFD0Directory::class.java)
        if (exif != null && exif.containsTag(ExifIFD0Directory.TAG_ORIENTATION)) {
            exif.getInt(ExifIFD0Directory.TAG_ORIENTATION)
        } else 1
    }.getOrDefault(1)

    private fun applyExifOrientation(src: Image, orientation: Int): Image {
        if (orientation <= 1 || orientation > 8) return src
        val swap = orientation == 5 || orientation == 6 || orientation == 7 || orientation == 8
        val dstW = if (swap) src.height else src.width
        val dstH = if (swap) src.width else src.height
        val surface = Surface.makeRasterN32Premul(dstW, dstH)
        val c = surface.canvas
        c.save()
        when (orientation) {
            2 -> { c.translate(dstW.toFloat(), 0f); c.scale(-1f, 1f) }
            3 -> { c.translate(dstW.toFloat(), dstH.toFloat()); c.rotate(180f) }
            4 -> { c.translate(0f, dstH.toFloat()); c.scale(1f, -1f) }
            5 -> { c.rotate(90f); c.scale(1f, -1f) }
            6 -> { c.translate(dstW.toFloat(), 0f); c.rotate(90f) }
            7 -> { c.translate(dstW.toFloat(), dstH.toFloat()); c.rotate(90f); c.scale(-1f, 1f) }
            8 -> { c.translate(0f, dstH.toFloat()); c.rotate(270f) }
        }
        c.drawImage(src, 0f, 0f)
        c.restore()
        return surface.makeImageSnapshot()
    }

    // 导入对话框的候选图可能是数十张原图。限制并发解码，只留下预览小图。
    private val previewDispatcher = Dispatchers.IO.limitedParallelism(2)

    internal suspend fun importPreview(file: File): ImageBitmap? = withContext(previewDispatcher) {
        runCatching {
            Image.makeFromEncoded(file.readBytes()).use { src ->
                val scale = minOf(1f, 192f / max(src.width, src.height))
                val w = (src.width * scale).roundToInt().coerceAtLeast(1)
                val h = (src.height * scale).roundToInt().coerceAtLeast(1)
                Surface.makeRasterN32Premul(w, h).use { surface ->
                    surface.canvas.drawImageRect(src, Rect.makeWH(w.toFloat(), h.toFloat()))
                    surface.makeImageSnapshot().use { preview ->
                        val oriented = applyExifOrientation(preview, readExifOrientation(file))
                        try {
                            oriented.toComposeImageBitmap()
                        } finally {
                            if (oriented !== preview) oriented.close()
                        }
                    }
                }
            }
        }.getOrNull()
    }

    /** 加载缩略图（网格高频使用，命中 LRU 秒返） */
    suspend fun loadThumb(file: File): ImageBitmap? {
        if (!file.isFile) return null
        val key = cacheKey(file)
        thumbCache[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val bytes = file.readBytes()
                val img = Image.makeFromEncoded(bytes)
                val bmp = img.toComposeImageBitmap()
                thumbCache[key] = bmp
                bmp
            }.getOrNull()
        }
    }

    /** 加载原图或动图（右侧详情/大图灯箱使用） */
    suspend fun loadFull(file: File): LoadedMedia? {
        if (!file.isFile) return null
        val key = cacheKey(file)
        fullCache[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val ext = file.extension.lowercase()
                if (ext == "gif" || ext == "webp") {
                    val data = Data.makeFromBytes(file.readBytes())
                    val codec = Codec.makeFromData(data)
                    val count = codec.frameCount
                    if (count > 1) {
                        val maxFrames = minOf(count, 180)
                        val frames = ArrayList<ImageBitmap>(maxFrames)
                        val delays = ArrayList<Int>(maxFrames)
                        val info = ImageInfo(codec.width, codec.height, ColorType.N32, ColorAlphaType.PREMUL)
                        val canvasBmp = Bitmap().apply { allocPixels(info) }
                        for (i in 0 until maxFrames) {
                            codec.readPixels(canvasBmp, i)
                            val frameImg = Image.makeFromBitmap(canvasBmp)
                            frames += frameImg.toComposeImageBitmap()
                            val d = codec.getFrameInfo(i).duration.coerceIn(20, 2000)
                            delays += d
                        }
                        val anim = LoadedMedia.Animated(frames, delays)
                        fullCache[key] = anim
                        return@runCatching anim
                    }
                }
                val bytes = file.readBytes()
                val raw = Image.makeFromEncoded(bytes)
                val ori = readExifOrientation(file)
                val oriented = if (ori != 1) applyExifOrientation(raw, ori) else raw
                val res = LoadedMedia.Static(oriented.toComposeImageBitmap())
                fullCache[key] = res
                res
            }.getOrNull()
        }
    }

    /** 采样检查图像是否包含真实透明像素（与 Android Import.reallyHasAlpha 口径一致） */
    private fun reallyHasAlpha(img: Image): Boolean {
        val w = img.width
        val h = img.height
        if (w <= 0 || h <= 0) return false
        val bmp = Bitmap()
        bmp.allocPixels(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL))
        val surface = Surface.makeRaster(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL))
        surface.canvas.drawImage(img, 0f, 0f)
        surface.readPixels(bmp, 0, 0)
        val stepX = max(1, w / 24)
        val stepY = max(1, h / 24)
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val a = (bmp.getColor(x, y) ushr 24) and 0xFF
                if (a < 250) return true
                x += stepX
            }
            y += stepY
        }
        return false
    }

    /** 生成最长边 640px 的 `.w640.webp` 缩略图并原子落盘 */
    fun writeThumbWebp(src: Image, dst: File): Boolean = runCatching {
        val m = max(src.width, src.height)
        val scale = if (m > 640) 640f / m else 1f
        val tw = (src.width * scale).roundToInt().coerceAtLeast(1)
        val th = (src.height * scale).roundToInt().coerceAtLeast(1)
        val outImg = if (scale < 1f) {
            val surface = Surface.makeRasterN32Premul(tw, th)
            surface.canvas.drawImageRect(
                src,
                Rect.makeWH(src.width.toFloat(), src.height.toFloat()),
                Rect.makeWH(tw.toFloat(), th.toFloat()),
                SamplingMode.MITCHELL,
                Paint(),
                true,
            )
            surface.makeImageSnapshot()
        } else src
        val encoded = outImg.encodeToData(EncodedImageFormat.WEBP, 82) ?: return@runCatching false
        writeBinaryAtomic(dst) { it.write(encoded.bytes); true }
    }.getOrDefault(false)

    /** 居中方形裁剪生成 512×512 角色头像 `.webp`（支持自定义偏移与缩放） */
    fun encodeAvatarWebp(srcFile: File, cropX: Float = 0f, cropY: Float = 0f, zoom: Float = 1f): ByteArray? =
        runCatching {
            val raw = Image.makeFromEncoded(srcFile.readBytes())
            val ori = readExifOrientation(srcFile)
            val img = if (ori != 1) applyExifOrientation(raw, ori) else raw
            val minSide = minOf(img.width, img.height).toFloat()
            val side = (minSide / zoom.coerceIn(1f, 4f)).coerceAtLeast(16f)
            val maxDx = (img.width - side) / 2f
            val maxDy = (img.height - side) / 2f
            val cx = img.width / 2f + cropX.coerceIn(-1f, 1f) * maxDx
            val cy = img.height / 2f + cropY.coerceIn(-1f, 1f) * maxDy
            val srcRect = Rect.makeXYWH(
                (cx - side / 2f).coerceIn(0f, img.width - side),
                (cy - side / 2f).coerceIn(0f, img.height - side),
                side,
                side,
            )
            val surface = Surface.makeRasterN32Premul(512, 512)
            surface.canvas.drawImageRect(
                img,
                srcRect,
                Rect.makeWH(512f, 512f),
                SamplingMode.MITCHELL,
                Paint(),
                true,
            )
            surface.makeImageSnapshot().encodeToData(EncodedImageFormat.WEBP, 88)?.bytes
        }.getOrNull()

    /**
     * 将本地图片文件流式入仓到 `blobs/` 并生成 `thumbs/<sha>.w640.webp`，返回 [StoredBlob]。
     */
    fun storeLocalFileToVault(root: File, srcFile: File, displayName: String = srcFile.name): StoredBlob {
        val ext = extOfMimeOrName("", displayName)
        val (sha, blobFile) = srcFile.inputStream().use { ins ->
            storeStreamToBlob(root, ext, ins)
        }
        val raw = runCatching { Image.makeFromEncoded(blobFile.readBytes()) }.getOrElse {
            error("桌面端暂不支持解码 .${ext} 格式（可先转为 PNG / WebP / JPG）")
        }
        val ori = readExifOrientation(blobFile)
        val img = if (ori != 1) applyExifOrientation(raw, ori) else raw
        val w = img.width
        val h = img.height
        val alpha = reallyHasAlpha(img)
        val thumbFile = File(File(root, "thumbs"), "$sha.w640.webp")
        if (!thumbFile.isFile) {
            writeThumbWebp(img, thumbFile)
        }
        return StoredBlob(sha = sha, ext = ext, w = w, h = h, alpha = alpha, srcName = displayName)
    }

    /** 为相似图查重计算 128-bit 双向 dHash（与 Android SimilarDetector 算法逐 bit 等价） */
    fun computeDualHash(file: File): SimilarCore.DualHash? = runCatching {
        val img = Image.makeFromEncoded(file.readBytes())
        val hLuma = scaledLuma(img, 9, 8)
        val vLuma = scaledLuma(img, 8, 9)
        SimilarCore.DualHash(
            h = SimilarCore.dHashHorizontal(hLuma),
            v = SimilarCore.dHashVertical(vLuma),
        )
    }.getOrNull()

    private fun scaledLuma(img: Image, tw: Int, th: Int): IntArray {
        val info = ImageInfo(tw, th, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL)
        val surface = Surface.makeRaster(info)
        surface.canvas.drawImageRect(
            img,
            Rect.makeWH(img.width.toFloat(), img.height.toFloat()),
            Rect.makeWH(tw.toFloat(), th.toFloat()),
            SamplingMode.LINEAR,
            Paint(),
            true,
        )
        val bmp = Bitmap().apply { allocPixels(info) }
        surface.readPixels(bmp, 0, 0)
        val argb = IntArray(tw * th)
        var idx = 0
        for (y in 0 until th) {
            for (x in 0 until tw) {
                argb[idx++] = bmp.getColor(x, y)
            }
        }
        return SimilarCore.argbToLuma(argb)
    }
}

/** 异步加载缩略图的轻量 Composable 状态 */
@Composable
fun rememberThumbBitmap(file: File?): ImageBitmap? {
    var bmp by remember(file?.absolutePath, file?.lastModified()) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(file?.absolutePath, file?.lastModified()) {
        bmp = if (file != null && file.isFile) DesktopImages.loadThumb(file) else null
    }
    return bmp
}

/** 异步加载原图（支持 GIF 自动循环播放帧，可通过 autoPlay 控制静帧/播放） */
@Composable
fun rememberFullBitmap(file: File?, autoPlay: Boolean = true): ImageBitmap? {
    var media by remember(file?.absolutePath, file?.lastModified()) { mutableStateOf<LoadedMedia?>(null) }
    var frameIdx by remember(file?.absolutePath) { mutableIntStateOf(0) }

    LaunchedEffect(file?.absolutePath, file?.lastModified()) {
        media = if (file != null && file.isFile) DesktopImages.loadFull(file) else null
        frameIdx = 0
    }

    val anim = media as? LoadedMedia.Animated
    LaunchedEffect(anim, autoPlay) {
        if (autoPlay && anim != null && anim.frames.size > 1) {
            while (true) {
                val d = anim.delaysMs.getOrElse(frameIdx % anim.delaysMs.size) { 80 }
                delay(d.toLong())
                frameIdx = (frameIdx + 1) % anim.frames.size
            }
        } else {
            frameIdx = 0
        }
    }

    return when (val m = media) {
        is LoadedMedia.Static -> m.bitmap
        is LoadedMedia.Animated -> m.frames.getOrNull((if (autoPlay) frameIdx else 0) % m.frames.size)
        null -> null
    }
}

/**
 * 桌面端多版本底部胶片条单图合成缓存（Skia Surface）：
 * 后台 IO 将最多 4 张次版本缩略图合成为单张 512×128 高清 ImageBitmap（单格 116×116）并缓存，
 * 兼顾少列/高分屏清晰度与流畅滚动。
 */
object DesktopFilmstripCache {
    private const val MAX_ENTRIES = 180
    private val cache: MutableMap<String, ImageBitmap> = Collections.synchronizedMap(
        object : LinkedHashMap<String, ImageBitmap>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
                size > MAX_ENTRIES
        }
    )

    fun getCached(key: String): ImageBitmap? = cache[key]

    fun clear() = cache.clear()

    suspend fun loadOrBuild(key: String, files: List<File>): ImageBitmap? {
        cache[key]?.let { return it }
        if (files.isEmpty()) return null
        val built = withContext(Dispatchers.IO) { buildStrip(files) } ?: return null
        cache[key] = built
        return built
    }

    private fun buildStrip(files: List<File>): ImageBitmap? = runCatching {
        val count = files.size.coerceAtMost(4)
        if (count <= 0) return null
        val tile = 116
        val gap = 12
        val pad = 6
        val w = pad * 2 + tile * 4 + gap * 3
        val h = pad * 2 + tile
        val surface = Surface.makeRasterN32Premul(w, h)
        val canvas = surface.canvas
        val imgPaint = Paint().apply { isAntiAlias = true }
        val borderPaint = Paint().apply {
            isAntiAlias = true
            color = 0x59FFFFFF
            mode = org.jetbrains.skia.PaintMode.STROKE
            strokeWidth = 3f
        }
        val radius = 20f
        var drewAny = false

        for (i in 0 until count) {
            val f = files[i]
            if (!f.isFile) continue
            val bytes = runCatching { f.readBytes() }.getOrNull() ?: continue
            val img = runCatching { Image.makeFromEncoded(bytes) }.getOrNull() ?: continue
            img.use { src ->
                val sw = src.width.toFloat()
                val sh = src.height.toFloat()
                if (sw <= 0f || sh <= 0f) return@use
                val left = (pad + i * (tile + gap)).toFloat()
                val top = pad.toFloat()
                val dst = Rect.makeXYWH(left, top, tile.toFloat(), tile.toFloat())
                val rrect = org.jetbrains.skia.RRect.makeXYWH(left, top, tile.toFloat(), tile.toFloat(), radius)

                // CenterCrop 源矩形
                val srcRatio = sw / sh
                val srcRect = if (srcRatio > 1f) {
                    val cropW = sh
                    Rect.makeXYWH((sw - cropW) * 0.5f, 0f, cropW, sh)
                } else {
                    val cropH = sw
                    Rect.makeXYWH(0f, (sh - cropH) * 0.5f, sw, cropH)
                }

                canvas.save()
                canvas.clipRRect(rrect, true)
                canvas.drawImageRect(src, srcRect, dst, SamplingMode.LINEAR, imgPaint, true)
                canvas.restore()
                canvas.drawRRect(rrect, borderPaint)
                drewAny = true
            }
        }
        imgPaint.close()
        borderPaint.close()
        if (!drewAny) {
            surface.close()
            return null
        }
        val snap = surface.makeImageSnapshot()
        surface.close()
        snap.use { it.toComposeImageBitmap() }
    }.getOrNull()
}

@Composable
fun rememberFilmstripBitmap(key: String, files: List<File>): ImageBitmap? {
    var bmp by remember(key) { mutableStateOf(DesktopFilmstripCache.getCached(key)) }
    LaunchedEffect(key) {
        val hit = DesktopFilmstripCache.getCached(key)
        if (hit != null) {
            bmp = hit
        } else if (files.isNotEmpty()) {
            bmp = DesktopFilmstripCache.loadOrBuild(key, files)
        }
    }
    return bmp
}
