package com.yejing.artvault

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.request.ImageRequest
import java.io.File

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
