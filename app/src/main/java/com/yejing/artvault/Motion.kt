package com.yejing.artvault

import androidx.compose.animation.Animatable
import androidx.compose.animation.core.Animatable as FloatAnimatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 独立于系统「动画程序时长缩放」的动效引擎（借鉴 FlClash / Material 3 Expressive 手感）：
 *
 * Android 开发者选项关闭所有系统过渡动画（ANIMATOR_DURATION_SCALE = 0x）时，
 * Compose 默认的 animate*AsState / AnimatedVisibility 会全部瞬间跳变（0ms）。
 * 本文件所有原语统一在 [FixedMotionScale]（scaleFactor = 1f）下驱动 [Animatable]，
 * 保证即使系统关闭了全部过渡动画，App 内部依然拥有丝滑的物理弹簧与淡入淡出。
 */
object FixedMotionScale : MotionDurationScale {
    override val scaleFactor: Float = 1f
}

/** 通用跟手弹簧：轻微回弹、利落收尾 */
val MotionSpring: AnimationSpec<Float> = spring(
    dampingRatio = 0.78f,
    stiffness = 460f,
)

/** 较柔和的弹性（用于滑块 / 胶囊切换） */
val GlideSpring: AnimationSpec<Float> = spring(
    dampingRatio = 0.80f,
    stiffness = 380f,
)

/** 不受系统动画缩放影响的 Float 状态动画 */
@Composable
fun rememberAppFloatAsState(
    targetValue: Float,
    animationSpec: AnimationSpec<Float> = MotionSpring,
): State<Float> {
    val anim = remember { FloatAnimatable(targetValue) }
    LaunchedEffect(targetValue) {
        withContext(FixedMotionScale) {
            anim.animateTo(targetValue, animationSpec)
        }
    }
    return anim.asState()
}

/** 不受系统动画缩放影响的 Dp 状态动画 */
@Composable
fun rememberAppDpAsState(
    targetValue: Dp,
    animationSpec: AnimationSpec<Float> = MotionSpring,
): State<Dp> {
    val raw by rememberAppFloatAsState(targetValue.value, animationSpec)
    return remember { derivedStateOf { raw.dp } }
}

/** 不受系统动画缩放影响的 Color 状态动画 */
@Composable
fun rememberAppColorAsState(
    targetValue: Color,
    durationMillis: Int = 220,
): State<Color> {
    val anim = remember { Animatable(targetValue) }
    LaunchedEffect(targetValue) {
        withContext(FixedMotionScale) {
            anim.animateTo(targetValue, tween(durationMillis, easing = FastOutSlowInEasing))
        }
    }
    return anim.asState()
}

/**
 * 轻按缩放回弹 + 可选轻触觉反馈（FlClash 卡片/按钮按压手感）。
 * 仅观察 InteractionSource，不消费手势，不会抢占滚动或长按。
 */
fun Modifier.pressBounce(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.92f,
    hapticOnPress: Boolean = false,
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(pressed) {
        if (pressed && hapticOnPress) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    val scale by rememberAppFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 750f),
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Material 3 Emphasized Decelerate 曲线（FlClash / M3 页面入场同款） */
private val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)

/**
 * 全屏二级页双向滑入/滑出过渡宿主（无首帧黑屏、进出皆有动画、无视系统动画关闭）：
 * - 进入（null → key）：新页面从右侧顺滑切入（不铺黑底，底层页面保持可见并轻度压暗）；
 * - 退出（key → null）：旧页面保留 200ms 向右滑出淡隐，顺滑露出底层页面；
 * - 同级切换（A → B，如详情 → 编辑）：旧页面留在下方不动，新页面从右侧覆盖滑入，彻底杜绝闪回稿库主屏与黑屏。
 */
@Composable
fun AppSlidePageHost(
    activeKey: String?,
    modifier: Modifier = Modifier,
    content: @Composable (String) -> Unit,
) {
    val density = LocalDensity.current
    var curKey by remember { mutableStateOf<String?>(activeKey) }
    var prevKey by remember { mutableStateOf<String?>(null) }
    var exiting by remember { mutableStateOf(false) }
    val progress = remember { FloatAnimatable(if (activeKey != null) 1f else 0f) }

    LaunchedEffect(activeKey) {
        if (activeKey == curKey && !exiting) return@LaunchedEffect
        val old = curKey
        when {
            // 进入：null → B
            old == null && activeKey != null -> {
                prevKey = null
                curKey = activeKey
                exiting = false
                withContext(FixedMotionScale) {
                    progress.snapTo(0f)
                    progress.animateTo(1f, tween(240, easing = EmphasizedDecelerate))
                }
            }
            // 退出：B → null
            old != null && activeKey == null -> {
                prevKey = null
                exiting = true
                withContext(FixedMotionScale) {
                    progress.animateTo(0f, tween(200, easing = FastOutSlowInEasing))
                }
                curKey = null
                exiting = false
            }
            // 同级切换：A → B（如详情 → 编辑 / 编辑 → 详情）
            old != null && activeKey != null -> {
                prevKey = old
                curKey = activeKey
                exiting = false
                withContext(FixedMotionScale) {
                    progress.snapTo(0f)
                    progress.animateTo(1f, tween(230, easing = EmphasizedDecelerate))
                }
                prevKey = null
            }
        }
    }

    val slidePx = with(density) { 84.dp.toPx() }
    val showing = curKey ?: return
    val p = progress.value

    Box(modifier = modifier) {
        // 轻度压暗遮罩（绝不用 100% 纯黑底板，彻底消除首帧黑屏）
        if (prevKey == null) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.26f * p)),
            )
        }
        // 同级切换期间保留上一页在底层，防止详情→编辑时透出稿库主屏
        prevKey?.let { pk ->
            Box(Modifier.matchParentSize()) {
                content(pk)
            }
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    translationX = slidePx * (1f - p)
                    // 进入时从 0.72 开始淡入，避免首帧全透黑闪；退出时自然淡到 0
                    alpha = if (exiting) p else (0.72f + 0.28f * p)
                },
        ) {
            content(showing)
        }
    }
}

/**
 * Tab 内容切换轻过渡（用于底栏 Tab / 统计子 Tab）：不铺黑底，仅轻柔上浮 + 淡入。
 */
@Composable
fun AppTransitionContainer(
    key: Any?,
    modifier: Modifier = Modifier,
    liftDp: Dp = 10.dp,
    startScale: Float = 0.985f,
    durationMillis: Int = 200,
    animateOnMount: Boolean = false,
    backdropColor: Color = Color.Transparent,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val alpha = remember { FloatAnimatable(if (animateOnMount) 0.6f else 1f) }
    val progress = remember { FloatAnimatable(if (animateOnMount) 0f else 1f) }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(key) {
        if (!initialized) {
            initialized = true
            if (!animateOnMount) return@LaunchedEffect
        }
        withContext(FixedMotionScale) {
            alpha.snapTo(0.6f)
            progress.snapTo(0f)
            launch { alpha.animateTo(1f, tween(durationMillis, easing = FastOutSlowInEasing)) }
            launch { progress.animateTo(1f, tween(durationMillis, easing = EmphasizedDecelerate)) }
        }
    }

    val liftPx = with(density) { liftDp.toPx() }
    Box(
        modifier = modifier.then(
            if (backdropColor.alpha > 0f) Modifier.background(backdropColor) else Modifier
        ),
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    this.alpha = alpha.value
                    val p = progress.value
                    val s = startScale + (1f - startScale) * p
                    scaleX = s
                    scaleY = s
                    translationY = liftPx * (1f - p)
                },
        ) {
            content()
        }
    }
}

/**
 * 仪表盘数字滚轮过渡（统计页年份/维度切换时，金额与件数轻柔上滑淡入）。
 */
@Composable
fun AppRollingNumber(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    maxLines: Int = 1,
) {
    val density = LocalDensity.current
    val anim = remember { FloatAnimatable(1f) }
    var prev by remember { mutableStateOf(text) }

    LaunchedEffect(text) {
        if (text == prev) return@LaunchedEffect
        prev = text
        withContext(FixedMotionScale) {
            anim.snapTo(0f)
            anim.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
        }
    }

    val slidePx = with(density) { 10.dp.toPx() }
    Text(
        text = text,
        style = style,
        color = color,
        fontWeight = fontWeight,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.graphicsLayer {
            val p = anim.value
            alpha = 0.25f + 0.75f * p
            translationY = slidePx * (1f - p)
        },
    )
}

/**
 * FlClash 风格弹性滑块分段控件：选中背景药丸带物理弹簧滑移，不受系统动画开关影响。
 */
@Composable
fun AppSpringSegmentBar(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
) {
    if (labels.isEmpty()) return
    val clamped = selectedIndex.coerceIn(0, labels.lastIndex)
    val animatedIndex by rememberAppFloatAsState(clamped.toFloat(), GlideSpring)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(14.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp))
            .padding(3.dp),
    ) {
        val segW = maxWidth / labels.size
        val density = LocalDensity.current
        // 弹性滑块底板
        Box(
            Modifier
                .offset { IntOffset((animatedIndex * with(density) { segW.toPx() }).roundToInt(), 0) }
                .width(segW)
                .fillMaxHeight()
                .clip(RoundedCornerShape(11.dp))
                .background(AccentC)
                .border(0.8.dp, AccentC2, RoundedCornerShape(11.dp)),
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            labels.forEachIndexed { idx, label ->
                val sel = idx == clamped
                val txtColor by rememberAppColorAsState(if (sel) Accent else Muted, 180)
                val interaction = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(11.dp))
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                        ) { onSelect(idx) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = T.label,
                        color = txtColor,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
