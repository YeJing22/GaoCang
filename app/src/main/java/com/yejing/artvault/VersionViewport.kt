package com.yejing.artvault

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.min

/** 只作显示和手势分流的阈值。双指还在移动时不能丢掉小于阈值的累积量。 */
internal const val ZOOM_ON = 1.05f

/** 导入时已处理显示方向。用整数交叉相乘，保留一像素的比例差。 */
internal fun Ver.sameCanvas(other: Ver): Boolean =
    w > 0 && h > 0 && other.w > 0 && other.h > 0 &&
        w.toLong() * other.h == h.toLong() * other.w

/** 重排看 ID，删除后优先选主图，不能沿用旧下标。 */
internal fun Art.viewerIndex(versionId: String): Int =
    versions.indexOfFirst { it.id == versionId && versionId.isNotBlank() }.takeIf { it >= 0 }
        ?: versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0)

/** 手动推页时 Pager 可能暂时报告空闲。拖动、动画与半页中的版本都不能作为比对起点。 */
internal fun Art.viewerAtRest(page: Int, settledPage: Int, fraction: Float, moving: Boolean): Ver? =
    if (!moving && page == settledPage && abs(fraction) < 0.001f) versions.getOrNull(page) else null

/** 只跟随本次全屏查看中已经停稳的版本。翻页经过的版本不能在这里提交。 */
internal class VersionViewport(private val artId: String, initial: Ver) {
    var version by mutableStateOf(initial)
        private set
    val rawScale = mutableFloatStateOf(1f)
    val offset = mutableStateOf(Offset.Zero)
    var viewSize by mutableStateOf(IntSize.Zero)
        private set
    private var imageArea = IntSize.Zero

    fun reset() {
        rawScale.floatValue = 1f
        offset.value = Offset.Zero
    }

    fun clamp(o: Offset, s: Float): Offset {
        if (s < ZOOM_ON) return Offset.Zero
        if (viewSize.width == 0 || viewSize.height == 0) return o
        val maxX = viewSize.width * (s - 1f) / 2f
        val maxY = viewSize.height * (s - 1f) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    // 同一 Fit 容器中，等比例图片的显示矩形相同。倍率和像素偏移原样复用，
    // 等价于保持 u = 0.5 - dx / (scale * fitWidth)，也避免反复切换引入浮点漂移。
    fun canDisplay(art: Art, target: Ver): Boolean {
        if (art.id != artId) return false
        val from = version
        if (from.id == target.id) {
            return from.blob == target.blob && from.w == target.w && from.h == target.h
        }
        return from.id.isNotBlank() && target.id.isNotBlank() && from.sameCanvas(target) &&
            art.versions.any { it.id == from.id && it.blob == from.blob && it.w == from.w && it.h == from.h }
    }

    fun settle(art: Art, target: Ver) {
        if (!canDisplay(art, target)) reset()
        version = target
    }

    /** 窗口改变大小时，先扣除图层内边距，再按适配后的宽高还原同一画面中心。 */
    fun resize(size: IntSize, padding: IntSize) {
        val old = imageArea
        viewSize = size
        val next = IntSize((size.width - padding.width).coerceAtLeast(0), (size.height - padding.height).coerceAtLeast(0))
        if (next.width == 0 || next.height == 0 || next == old) return
        imageArea = next
        if (old == IntSize.Zero || rawScale.floatValue < ZOOM_ON) return
        if (version.w <= 0 || version.h <= 0) {
            reset()
            return
        }
        fun fit(area: IntSize) = min(area.width.toDouble() / version.w, area.height.toDouble() / version.h)
        offset.value = clamp(offset.value * (fit(next) / fit(old)).toFloat(), rawScale.floatValue)
    }
}
