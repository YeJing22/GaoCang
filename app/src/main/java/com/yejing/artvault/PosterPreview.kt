package com.yejing.artvault

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlin.math.sqrt

private fun previewBudget() = minOf(36L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 8).toInt().coerceAtLeast(1)

// 给前后两页都留出空间。标准宽度的超长图也不能让一次绘制就挤掉整个缓存。
internal fun posterPreviewWidth(designHeight: Float, budget: Int = previewBudget()): Int {
    val width = sqrt(budget / 8.0 * POSTER_DESIGN_WIDTH / designHeight).toInt() - 1
    val textureWidth = (8192 * POSTER_DESIGN_WIDTH / designHeight).toInt()
    return minOf(width, textureWidth).coerceIn(1, POSTER_PREVIEW_WIDTH)
}

/** 每一份排版独占缓存。离开组合或更改布局时仅解除引用，避免回收仍在绘制的帧。 */
internal class PosterPreviewCache(bytes: Int = previewBudget()) : LruCache<Int, PosterRender>(bytes) {
    override fun sizeOf(key: Int, value: PosterRender) = value.bitmap.allocationByteCount
}

internal data class PosterViewport(val zoom: Float = 1f, val offset: Offset = Offset.Zero) {
    fun move(view: IntSize, aspect: Float, center: Offset, pan: Offset, scale: Float): PosterViewport {
        if (view.width == 0 || view.height == 0) return this
        val next = (zoom * scale).coerceIn(1f, 5f)
        val target = center - (center - offset) * (next / zoom) + pan
        val dx = view.width * (1f - next)
        val dy = view.height - view.width * aspect * next
        val y = if (dy >= 0f) dy / 2f else target.y.coerceIn(dy, 0f)
        return PosterViewport(next, Offset(target.x.coerceIn(dx, 0f), y))
    }
}

internal fun hitTestPosterCell(
    page: PosterPage,
    point: Offset,
    view: IntSize,
    aspect: Float,
    viewport: PosterViewport,
): PosterCell? {
    if (view.width <= 0 || view.height <= 0) return null
    val area = viewport.move(view, aspect, Offset.Zero, Offset.Zero, 1f)
    val drawnWidth = view.width * area.zoom
    if (drawnWidth <= 0f) return null
    val designX = (point.x - area.offset.x) / drawnWidth * POSTER_DESIGN_WIDTH
    val designY = (point.y - area.offset.y) / drawnWidth * POSTER_DESIGN_WIDTH
    return page.cells.firstOrNull { cell ->
        designX in cell.x..(cell.x + cell.width) && designY in cell.y..(cell.y + cell.height)
    }
}

@Composable
internal fun PosterPreview(
    bitmap: Bitmap,
    page: Int,
    pageLayout: PosterPage? = null,
    selectedCellIndex: Int? = null,
    onTapCell: ((PosterCell) -> Unit)? = null,
) {
    val aspect = bitmap.height.toFloat() / bitmap.width
    var view by remember { mutableStateOf(IntSize.Zero) }
    var viewport by remember(bitmap) { mutableStateOf(PosterViewport().move(view, aspect, Offset.Zero, Offset.Zero, 1f)) }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val latestLayout by rememberUpdatedState(pageLayout)
    val latestTap by rememberUpdatedState(onTapCell)
    val highlightColor = Accent
    Box(Modifier.fillMaxSize().clipToBounds()) {
        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = "第 ${page + 1} 页海报预览，单击图片可编辑，双指缩放，双击放大或还原" }
                .onSizeChanged {
                    view = it
                    viewport = viewport.move(it, aspect, Offset.Zero, Offset.Zero, 1f)
                }
                .pointerInput(bitmap) {
                    detectTapGestures(
                        onTap = { point ->
                            val layout = latestLayout ?: return@detectTapGestures
                            val handler = latestTap ?: return@detectTapGestures
                            hitTestPosterCell(layout, point, view, aspect, viewport)?.let(handler)
                        },
                        onDoubleTap = { point ->
                            val now = viewport
                            viewport = now.move(view, aspect, point, Offset.Zero, if (now.zoom > 1f) 1f / now.zoom else 2.5f)
                        },
                    )
                }
                .pointerInput(bitmap) {
                    detectTransformGestures { center, pan, zoom, _ ->
                        viewport = viewport.move(view, aspect, center, pan, zoom)
                    }
                },
        ) {
            val area = viewport.move(IntSize(size.width.toInt(), size.height.toInt()), aspect, Offset.Zero, Offset.Zero, 1f)
            val w = size.width * area.zoom
            val p = area.offset
            drawContext.canvas.nativeCanvas.drawBitmap(bitmap, null, RectF(p.x, p.y, p.x + w, p.y + w * aspect), paint)
            val target = selectedCellIndex?.let { sel -> pageLayout?.cells?.firstOrNull { it.index == sel } }
            if (target != null) {
                val s = w / POSTER_DESIGN_WIDTH
                val topLeft = Offset(p.x + target.x * s, p.y + target.y * s)
                val rectSize = Size(target.width * s, target.height * s)
                val radius = CornerRadius(10f * s, 10f * s)
                drawRoundRect(highlightColor.copy(alpha = 0.14f), topLeft, rectSize, radius)
                drawRoundRect(highlightColor, topLeft, rectSize, radius, style = Stroke(width = 3.dp.toPx()))
            }
        }
        if (viewport.zoom > 1.01f) {
            TextButton(
                onClick = { viewport = PosterViewport().move(view, aspect, Offset.Zero, Offset.Zero, 1f) },
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).background(CardBg, RoundedCornerShape(10.dp)),
            ) {
                Text("${(viewport.zoom * 100).roundToInt()}% · 还原", style = T.label, color = OnMid)
            }
        }
    }
}
