package com.yejing.artvault.ui.component

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yejing.artvault.Accent
import com.yejing.artvault.Ink
import com.yejing.artvault.Muted
import com.yejing.artvault.T
import kotlinx.coroutines.launch

internal enum class ScrollHintStyle {
    /** 底部主色纤细滚动条（带圆角贴合与延伸渐隐）+ 柔和边缘淡出 */
    Rail,
    /** 柔和边缘淡出 + 可滚出侧的极轻小箭头（‹ / ›），不占底部高度 */
    EdgeArrows,
}

/**
 * 横向可滚动提示（纯绘制阶段实时跟随，0 帧延迟，不抢任何触摸事件）：
 * - [ScrollHintStyle.Rail]：无灰底轨，仅绘 1.6dp 纤细主色滑块；[cornerRadius] > 0 时沿圆角内壁弯折延伸并向上渐隐。
 * - [ScrollHintStyle.EdgeArrows]：在可滚出的一侧绘制边缘淡出 + 极轻小箭头。
 */
private fun Modifier.horizontalScrollHint(
    fadeColor: Color,
    cornerRadius: Dp,
    style: ScrollHintStyle,
    range: () -> Pair<Float, Float>,
): Modifier = composed {
    val accent = Accent
    val arrowColor = Muted.copy(alpha = 0.68f)
    val railPath = remember { Path() }
    val thumbPath = remember { Path() }
    val arrowPath = remember { Path() }
    val measure = remember { PathMeasure() }

    drawWithContent {
        drawContent()
        val (offset, overflow) = range()
        if (overflow <= 1f || size.width <= 0f || size.height <= 0f) return@drawWithContent

        val fadeDistPx = 40.dp.toPx()
        val leftAlpha = (offset / fadeDistPx).coerceIn(0f, 1f)
        val rightAlpha = ((overflow - offset) / fadeDistPx).coerceIn(0f, 1f)

        // 1. 两侧位置驱动连续渐显（Progressive Alpha，消除 1px 硬开关闪现）
        val fadeW = (if (style == ScrollHintStyle.EdgeArrows) 26.dp else 20.dp).toPx()
            .coerceAtMost(size.width * 0.24f)
        if (leftAlpha > 0.005f) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(fadeColor.copy(alpha = leftAlpha), fadeColor.copy(alpha = 0f)),
                    startX = 0f,
                    endX = fadeW,
                ),
                topLeft = Offset.Zero,
                size = Size(fadeW, size.height),
            )
        }
        if (rightAlpha > 0.005f) {
            val startX = size.width - fadeW
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(fadeColor.copy(alpha = 0f), fadeColor.copy(alpha = rightAlpha)),
                    startX = startX,
                    endX = size.width,
                ),
                topLeft = Offset(startX, 0f),
                size = Size(fadeW, size.height),
            )
        }

        if (style == ScrollHintStyle.EdgeArrows) {
            val cy = size.height * 0.5f
            val aw = 4.dp.toPx()
            val ah = 4.dp.toPx()
            val edgePad = 3.dp.toPx()
            val slidePx = 3.dp.toPx()
            val arrowStroke = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val lArr = ((leftAlpha - 0.15f) / 0.85f).coerceIn(0f, 1f)
            val rArr = ((rightAlpha - 0.15f) / 0.85f).coerceIn(0f, 1f)
            if (lArr > 0.005f) {
                val lx = edgePad - (1f - lArr) * slidePx
                arrowPath.reset()
                arrowPath.moveTo(lx + aw, cy - ah)
                arrowPath.lineTo(lx, cy)
                arrowPath.lineTo(lx + aw, cy + ah)
                drawPath(arrowPath, color = arrowColor.copy(alpha = arrowColor.alpha * lArr), style = arrowStroke)
            }
            if (rArr > 0.005f) {
                val rx = size.width - edgePad + (1f - rArr) * slidePx
                arrowPath.reset()
                arrowPath.moveTo(rx - aw, cy - ah)
                arrowPath.lineTo(rx, cy)
                arrowPath.lineTo(rx - aw, cy + ah)
                drawPath(arrowPath, color = arrowColor.copy(alpha = arrowColor.alpha * rArr), style = arrowStroke)
            }
            return@drawWithContent
        }

        // 2. 柔和主色滑块（实时跟手，无灰底轨；调参定稿：climb=2.0dp, fadeSoft=50%, strokeW=2.0dp, maxAlpha=0.55）
        val strokeW = 2.0.dp.toPx()
        val maxAlpha = 0.55f
        val visibleRatio = (size.width / (size.width + overflow)).coerceIn(0.12f, 0.72f)
        val ratio = (offset / overflow).coerceIn(0f, 1f)

        if (cornerRadius > 0.dp) {
            val pad = strokeW * 0.5f + 0.6.dp.toPx()
            val r = (cornerRadius.toPx() - pad).coerceIn(2f, minOf(size.width * 0.25f, size.height * 0.45f))
            val climb = 2.0.dp.toPx().coerceAtMost((size.height - pad * 2f - r).coerceAtLeast(0f))
            val yBottom = size.height - pad
            val yArcStart = yBottom - r
            val yTopEnd = (yArcStart - climb).coerceAtLeast(pad)

            railPath.reset()
            railPath.moveTo(pad, yTopEnd)
            railPath.lineTo(pad, yArcStart)
            railPath.arcTo(
                rect = Rect(pad, yBottom - 2f * r, pad + 2f * r, yBottom),
                startAngleDegrees = 180f,
                sweepAngleDegrees = -90f,
                forceMoveTo = false,
            )
            railPath.lineTo(size.width - pad - r, yBottom)
            railPath.arcTo(
                rect = Rect(size.width - pad - 2f * r, yBottom - 2f * r, size.width - pad, yBottom),
                startAngleDegrees = 90f,
                sweepAngleDegrees = -90f,
                forceMoveTo = false,
            )
            railPath.lineTo(size.width - pad, yTopEnd)

            measure.setPath(railPath, forceClosed = false)
            val totalLen = measure.length
            if (totalLen <= 0f) return@drawWithContent

            val thumbLen = (totalLen * visibleRatio * 0.72f).coerceIn(
                28.dp.toPx().coerceAtMost(totalLen),
                totalLen * 0.58f,
            )
            val start = (totalLen - thumbLen) * ratio
            thumbPath.reset()
            measure.getSegment(start, start + thumbLen, thumbPath, startWithMoveTo = true)

            val brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to accent.copy(alpha = 0f),
                    0.50f to accent.copy(alpha = maxAlpha * 0.36f),
                    1f to accent.copy(alpha = maxAlpha),
                ),
                startY = yTopEnd,
                endY = yBottom,
            )
            drawPath(
                path = thumbPath,
                brush = brush,
                style = Stroke(width = strokeW, cap = StrokeCap.Round),
            )
        } else {
            val w = (size.width * visibleRatio * 0.65f).coerceIn(22.dp.toPx().coerceAtMost(size.width), size.width * 0.55f)
            val x = (size.width - w) * ratio
            drawRoundRect(
                color = accent.copy(alpha = maxAlpha),
                topLeft = Offset(x, size.height - strokeW),
                size = Size(w, strokeW),
                cornerRadius = CornerRadius(strokeW),
            )
        }
    }
}

internal fun Modifier.scrollHint(
    state: ScrollState,
    fadeColor: Color = Ink,
    cornerRadius: Dp = 0.dp,
    style: ScrollHintStyle = ScrollHintStyle.Rail,
) = horizontalScrollHint(fadeColor, cornerRadius, style) {
    state.value.toFloat() to if (state.maxValue == Int.MAX_VALUE) 0f else state.maxValue.toFloat()
}

// 建档缩略图等宽。用真实单元宽度及间距推导内容范围，避免加载所有图片。
internal fun Modifier.scrollHint(
    state: LazyListState,
    fadeColor: Color = Ink,
    cornerRadius: Dp = 0.dp,
    style: ScrollHintStyle = ScrollHintStyle.Rail,
) = horizontalScrollHint(fadeColor, cornerRadius, style) {
    val layout = state.layoutInfo
    val step = (layout.visibleItemsInfo.firstOrNull()?.size ?: 0) + layout.mainAxisItemSpacing
    val total = step * layout.totalItemsCount - layout.mainAxisItemSpacing
    (state.firstVisibleItemIndex * step + state.firstVisibleItemScrollOffset).toFloat() to
        (total - layout.viewportSize.width).toFloat()
}

@Composable
internal fun SlidingTabs(labels: List<String>, pager: PagerState, modified: List<Boolean> = emptyList()) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val widths = remember(labels) { mutableStateMapOf<Int, Int>() }
    val selected = pager.currentPage
    val viewport = scroll.viewportSize
    LaunchedEffect(selected, viewport, widths.toMap()) {
        if (viewport > 0 && widths.size == labels.size) {
            val start = (0 until selected).sumOf { widths[it] ?: 0 }
            val end = start + (widths[selected] ?: 0)
            if (start < scroll.value || end > scroll.value + viewport) {
                scroll.animateScrollTo(((start + end - viewport) / 2).coerceIn(0, scroll.maxValue))
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp)
            .horizontalScroll(scroll).selectableGroup().padding(bottom = 5.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val active = selected == index
            Box(Modifier.onSizeChanged { widths[index] = it.width }
                .selectable(active, role = Role.Tab) { scope.launch { pager.animateScrollToPage(index) } }
                .heightIn(min = 48.dp).padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
                Text(label, color = if (active) Accent else Muted, style = T.body,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.padding(vertical = 10.dp), maxLines = 1)
                if (active) Box(Modifier.align(Alignment.BottomCenter).width(26.dp).height(3.dp).background(Accent, CircleShape))
                if (modified.getOrNull(index) == true) Box(Modifier.align(Alignment.TopEnd)
                    .offset(x = 7.dp, y = 6.dp).size(6.dp).background(Accent, CircleShape))
            }
        }
    }
}
