package com.yejing.artvault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * 为本地覆盖写的文件（如角色头像 `meta/avatars/<id>.webp`）构造带 `lastModified` 戳的 Coil 请求。
 *
 * `java.io.File.equals` 只比路径不比修改时间，直接传 `File` 给 `AsyncImage` 时，
 * 同路径覆盖写盘后底层存活页面（如分类一级页）重组不会触发 Coil 重新加载。
 */
@Composable
internal fun rememberFileImageModel(file: File?): Any? {
    if (file == null) return null
    val ctx = LocalContext.current
    val stamp = file.lastModified()
    return remember(ctx, file.absolutePath, stamp) {
        val key = "${file.absolutePath}:$stamp"
        ImageRequest.Builder(ctx)
            .data(file)
            .memoryCacheKey(key)
            .diskCacheKey(key)
            .build()
    }
}

/**
 * 全局图片加载器。
 *
 * Coil 2.x 的 GIF 解码是可选组件，不显式注册解码器就只解第一帧；
 * Android 9+（API 28+）必须优先使用系统原生 `ImageDecoderDecoder`（兼容所有现代 GIF / 动图 WebP），
 * 避免老旧的 `GifDecoder`（`android.graphics.Movie`）导致部分 GIF 静止或帧率异常。
 *
 * 只注册解码器，不动磁盘缓存策略：网格吃的是 `thumbs/` 的静态 webp（首帧），
 * 只有详情页与看图浮层取原图时才会走动图解码，所以 1813 件不会同时解动图。
 */
fun appImageLoader(ctx: Context): ImageLoader =
    ImageLoader.Builder(ctx)
        .components {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                add(ImageDecoderDecoder.Factory())
            } else {
                add(GifDecoder.Factory())
            }
        }
        .build()

/**
 * 多版本底部胶片条单图合成缓存：
 *
 * 将最多 4 张次版本缩略图在后台 IO 线程降采样后拼成单张 `260×64`（约 64KB）的 [ImageBitmap]，
 * 使每张多版本卡片从「4 个并发 AsyncImage + 4 层 Box/Clip/Border」降为「1 个轻量 Image」，
 * 彻底消除快速滑动网格时的 Compose 重组与 Coil 并发解码掉帧。
 */
internal object FilmstripCache {
    // 最多缓存 240 条合成胶片条（~15 MB 峰值内存，命中后 0ms 直接绘制）
    private val cache = object : LruCache<String, ImageBitmap>(240) {}

    fun getCached(key: String): ImageBitmap? = cache.get(key)

    suspend fun loadOrBuild(key: String, files: List<File>): ImageBitmap? {
        cache.get(key)?.let { return it }
        if (files.isEmpty()) return null
        val built = withContext(Dispatchers.IO) {
            buildStripBitmap(files)
        } ?: return null
        val img = built.asImageBitmap()
        cache.put(key, img)
        return img
    }

    private fun buildStripBitmap(files: List<File>): Bitmap? {
        val count = files.size.coerceAtMost(4)
        if (count <= 0) return null
        // 固定 4 槽横条（宽 260px，高 64px，每格 58×58 + 间隔 6px），透明底仅在有图槽位绘制
        val tile = 58
        val gap = 6
        val pad = 3
        val w = pad * 2 + tile * 4 + gap * 3
        val h = pad * 2 + tile
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val pImg = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val pBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x59FFFFFF
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        val radius = 10f
        val path = Path()
        val rect = RectF()
        val matrix = Matrix()
        var drewAny = false

        for (i in 0 until count) {
            val f = files[i]
            if (!f.isFile) continue
            val bmp = decodeTinySquare(f, tile) ?: continue
            val left = (pad + i * (tile + gap)).toFloat()
            val top = pad.toFloat()
            rect.set(left, top, left + tile, top + tile)
            val save = canvas.save()
            path.reset()
            path.addRoundRect(rect, radius, radius, Path.Direction.CW)
            canvas.clipPath(path)

            val bw = bmp.width.toFloat()
            val bh = bmp.height.toFloat()
            if (bw > 0f && bh > 0f) {
                val sc = max(tile / bw, tile / bh)
                matrix.reset()
                matrix.setScale(sc, sc)
                matrix.postTranslate(left + (tile - bw * sc) * 0.5f, top + (tile - bh * sc) * 0.5f)
                canvas.drawBitmap(bmp, matrix, pImg)
                drewAny = true
            }
            bmp.recycle()
            canvas.restoreToCount(save)
            canvas.drawRoundRect(rect, radius, radius, pBorder)
        }
        if (!drewAny) {
            out.recycle()
            return null
        }
        return out
    }

    private fun decodeTinySquare(file: File, reqPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqPx && bounds.outHeight / (sample * 2) >= reqPx) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }.getOrNull()
    }
}
