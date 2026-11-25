package com.yejing.artvault

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.yejing.artvault.ui.component.SheetGrip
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

/**
 * 当前组合子树是否处于推拉转场栈顶激活态。
 * 正在向右滑出（Exiting/Popping）或垫在底层视差位（Pushing 背景）的页面此值为 false，
 * 供内部动态挂载的 `BackHandler` 判断，避免滑出收尾 210ms 内误吞下一次返回键。
 */
val LocalPageActive = compositionLocalOf { true }

/** Material 3 Emphasized Decelerate 曲线（FlClash / M3 页面入场同款） */
private val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)

private enum class SlidePhase { Idle, Entering, Exiting, Pushing, Popping }

/**
 * 全屏二级/三级页双向 100% 不透明推拉宿主（无首帧黑屏、无残影、支持跨级双向进退、无视系统动画关闭）：
 *
 * - 支持 [rankOf] 层级深度比较：
 *   - `newRank >= oldRank`（深入下一级二级页 / 同级新开）：新页从右侧 +100% 滑入，旧页在底层 -22% 左移视差压暗；
 *   - `newRank < oldRank`（从三级页退回二级页）：刚关闭的上层页保持快照从 0% 向右滑出，底层二级页从 -22% 归位恢复亮度；
 * - 统一在单一 `layers.forEach { key(keyOf(item)) }` 移动组中渲染前后层，转场收尾切换 Idle 时**不重建、不重测**目标页面；
 * - 组合期同步推导第 0 帧坐标，消除 `LaunchedEffect` 慢一拍导致的闪烁。
 */
@Composable
fun <T : Any> AppSlidePageHost(
    target: T?,
    keyOf: (T) -> String,
    modifier: Modifier = Modifier,
    rankOf: (T) -> Int = { 0 },
    onCoverProgress: ((Float) -> Unit)? = null,
    content: @Composable (T) -> Unit,
) {
    var settled by remember { mutableStateOf<T?>(target) }
    var background by remember { mutableStateOf<T?>(null) }
    var foregroundExiting by remember { mutableStateOf<T?>(null) }
    var phase by remember { mutableStateOf(SlidePhase.Idle) }
    val anim = remember { FloatAnimatable(if (target != null) 1f else 0f) }

    val targetKey = target?.let(keyOf)
    val settledKey = settled?.let(keyOf)

    val frameForeground: T?
    val frameBackground: T?
    val framePhase: SlidePhase
    val frameProgress: Float

    when {
        settledKey == null && target != null -> {
            frameForeground = target
            frameBackground = null
            framePhase = SlidePhase.Entering
            frameProgress = if (phase == SlidePhase.Entering) anim.value else 0f
        }
        settledKey != null && target == null -> {
            frameForeground = foregroundExiting ?: settled
            frameBackground = null
            framePhase = SlidePhase.Exiting
            frameProgress = when (phase) {
                SlidePhase.Entering, SlidePhase.Exiting -> anim.value
                else -> 1f
            }
        }
        settledKey != null && target != null && settledKey != targetKey -> {
            val prev = foregroundExiting ?: settled!!
            val isPop = rankOf(target) < rankOf(prev)
            if (!isPop) {
                frameForeground = target
                frameBackground = background ?: prev
                framePhase = SlidePhase.Pushing
                frameProgress = if (phase == SlidePhase.Pushing) anim.value else 0f
            } else {
                frameForeground = prev
                frameBackground = target
                framePhase = SlidePhase.Popping
                frameProgress = if (phase == SlidePhase.Popping) anim.value else 1f
            }
        }
        else -> {
            if (phase == SlidePhase.Popping && foregroundExiting != null && target != null) {
                frameForeground = foregroundExiting
                frameBackground = target
                framePhase = SlidePhase.Popping
                frameProgress = anim.value
            } else {
                frameForeground = target ?: settled
                frameBackground = background
                framePhase = phase
                frameProgress = if (frameForeground != null && phase == SlidePhase.Idle) 1f else anim.value
            }
        }
    }

    if (target != null && targetKey == settledKey && phase == SlidePhase.Idle) {
        settled = target
    }

    LaunchedEffect(targetKey) {
        val cur = foregroundExiting ?: settled
        val curKey = cur?.let(keyOf)
        when {
            curKey == null && target != null -> {
                settled = target
                background = null
                foregroundExiting = null
                phase = SlidePhase.Entering
                withContext(FixedMotionScale) {
                    anim.snapTo(0f)
                    anim.animateTo(1f, tween(250, easing = EmphasizedDecelerate))
                }
                phase = SlidePhase.Idle
            }
            curKey != null && target == null -> {
                val startP = when (phase) {
                    SlidePhase.Entering, SlidePhase.Exiting -> anim.value
                    else -> 1f
                }
                settled = cur
                background = null
                foregroundExiting = cur
                phase = SlidePhase.Exiting
                withContext(FixedMotionScale) {
                    anim.snapTo(startP)
                    anim.animateTo(0f, tween(210, easing = FastOutSlowInEasing))
                }
                foregroundExiting = null
                settled = null
                phase = SlidePhase.Idle
            }
            curKey != null && target != null && curKey != targetKey -> {
                val isPop = rankOf(target) < rankOf(cur)
                if (!isPop) {
                    background = cur
                    foregroundExiting = null
                    settled = target
                    phase = SlidePhase.Pushing
                    withContext(FixedMotionScale) {
                        anim.snapTo(0f)
                        anim.animateTo(1f, tween(250, easing = EmphasizedDecelerate))
                    }
                    background = null
                    phase = SlidePhase.Idle
                } else {
                    foregroundExiting = cur
                    background = target
                    settled = target
                    phase = SlidePhase.Popping
                    withContext(FixedMotionScale) {
                        anim.snapTo(1f)
                        anim.animateTo(0f, tween(215, easing = FastOutSlowInEasing))
                    }
                    foregroundExiting = null
                    background = null
                    phase = SlidePhase.Idle
                }
            }
        }
    }

    val fg = frameForeground
    if (fg == null) {
        SideEffect { onCoverProgress?.invoke(0f) }
        return
    }
    val p = frameProgress.coerceIn(0f, 1f)
    val coverFraction = when (framePhase) {
        SlidePhase.Entering, SlidePhase.Exiting -> p
        SlidePhase.Pushing, SlidePhase.Popping, SlidePhase.Idle -> 1f
    }
    SideEffect { onCoverProgress?.invoke(coverFraction) }

    val bg = frameBackground?.takeIf { keyOf(it) != keyOf(fg) }
    val layers = if (bg != null) listOf(bg, fg) else listOf(fg)

    BoxWithConstraints(modifier = modifier.clipToBounds()) {
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)

        if (bg == null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.32f * p)),
            )
        }

        layers.forEach { item ->
            val itemKey = keyOf(item)
            val isBg = bg != null && itemKey == keyOf(bg)
            val isTargetLayer = targetKey != null && itemKey == targetKey
            key(itemKey) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = if (isBg) {
                                -widthPx * 0.22f * p
                            } else {
                                widthPx * (1f - p)
                            }
                        },
                ) {
                    CompositionLocalProvider(LocalPageActive provides isTargetLayer) {
                        content(item)
                    }
                    if (isBg) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.24f * p)),
                        )
                    } else if (p < 0.999f) {
                        Box(
                            Modifier
                                .width(12.dp)
                                .fillMaxHeight()
                                .offset(x = (-12).dp)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.22f * p))
                                    )
                                ),
                        )
                    }
                    // 非栈顶目标页（滑出中或垫底视差中）统一吞掉触摸手势，防止连点穿透或误触已关闭控件
                    if (!isTargetLayer) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                                            ev.changes.forEach { it.consume() }
                                        }
                                    }
                                },
                        )
                    }
                }
            }
        }
    }
}

/** 字符串路由便捷重载（供无附加参数的轻量二级页如设置子页、内联选择器使用） */
@Composable
fun AppSlidePageHost(
    activeKey: String?,
    modifier: Modifier = Modifier,
    content: @Composable (String) -> Unit,
) {
    AppSlidePageHost(
        target = activeKey,
        keyOf = { it },
        modifier = modifier,
        content = content,
    )
}

/**
 * 分段子板块按序左右并排平移宿主（用于「分类」3 子板块、「账本」2 子板块）：
 * - 按下标增减方向决定并排滑动方向（切右边板块整体左推，切左边板块整体右推），与弹簧滑块同向呼应；
 * - 统一走 `key(page)` 单列表移动组，动画结束卸载旧板块时新板块零重建、滚动状态不跳变。
 */
@Composable
fun AppDirectionalTabHost(
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit,
) {
    var settled by remember { mutableIntStateOf(selectedIndex) }
    var outgoing by remember { mutableStateOf<Int?>(null) }
    var dir by remember { mutableIntStateOf(1) }
    val anim = remember { FloatAnimatable(1f) }

    val frameIn: Int
    val frameOut: Int?
    val frameDir: Int
    val frameP: Float

    if (selectedIndex != settled) {
        frameIn = selectedIndex
        frameOut = outgoing ?: settled
        frameDir = if (selectedIndex > settled) 1 else -1
        frameP = 0f
    } else {
        frameIn = settled
        frameOut = outgoing
        frameDir = dir
        frameP = if (outgoing != null) anim.value else 1f
    }

    LaunchedEffect(selectedIndex) {
        if (selectedIndex != settled) {
            val prev = outgoing ?: settled
            dir = if (selectedIndex > settled) 1 else -1
            outgoing = prev
            settled = selectedIndex
            withContext(FixedMotionScale) {
                anim.snapTo(0f)
                anim.animateTo(1f, tween(240, easing = EmphasizedDecelerate))
            }
            outgoing = null
        }
    }

    val p = frameP.coerceIn(0f, 1f)
    val pages = if (frameOut != null && frameOut != frameIn) listOf(frameOut, frameIn) else listOf(frameIn)

    BoxWithConstraints(modifier = modifier.clipToBounds()) {
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        pages.forEach { page ->
            val isOut = frameOut != null && page == frameOut
            key(page) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = if (isOut) {
                                -frameDir * widthPx * p
                            } else if (frameOut != null) {
                                frameDir * widthPx * (1f - p)
                            } else {
                                0f
                            }
                        },
                ) {
                    content(page)
                }
            }
        }
    }
}

/**
 * 底部主导航 4 Tab 按序左右并排过渡宿主（专为 2000+ 件稿库零卡顿保活定制）：
 * - 第 0 页（`稿库` [homeContent]）永远常驻在组合树中不卸载，非激活态仅通过 GPU `graphicsLayer` 停靠在屏幕左侧外，
 *   切回稿库第 0 帧直接丝滑拉回，零重组、零网格重测、完整保留滚动进度；
 * - 其余 Tab（`分类 / 账本 / 我的`）按下标大小严丝合缝左右并排推拉，仅由底栏点击触发，不抢内容区横向手势。
 */
@Composable
fun AppMainTabHost(
    selectedTab: Int,
    modifier: Modifier = Modifier,
    homeContent: @Composable () -> Unit,
    otherTabContent: @Composable (Int) -> Unit,
) {
    var settled by remember { mutableIntStateOf(selectedTab) }
    var outgoing by remember { mutableStateOf<Int?>(null) }
    var dir by remember { mutableIntStateOf(1) }
    val anim = remember { FloatAnimatable(1f) }

    val frameIn: Int
    val frameOut: Int?
    val frameDir: Int
    val frameP: Float

    if (selectedTab != settled) {
        frameIn = selectedTab
        frameOut = outgoing ?: settled
        frameDir = if (selectedTab > settled) 1 else -1
        frameP = 0f
    } else {
        frameIn = settled
        frameOut = outgoing
        frameDir = dir
        frameP = if (outgoing != null) anim.value else 1f
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab != settled) {
            val prev = outgoing ?: settled
            dir = if (selectedTab > settled) 1 else -1
            outgoing = prev
            settled = selectedTab
            withContext(FixedMotionScale) {
                anim.snapTo(0f)
                anim.animateTo(1f, tween(250, easing = EmphasizedDecelerate))
            }
            outgoing = null
        }
    }

    val p = frameP.coerceIn(0f, 1f)
    val nonZeroPages = listOfNotNull(
        frameOut?.takeIf { it != 0 },
        frameIn.takeIf { it != 0 },
    ).distinct()

    BoxWithConstraints(modifier = modifier.clipToBounds()) {
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)

        // 常驻稿库层（Tab 0）：纯 RenderNode 位移，永不销毁
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = when {
                        frameIn == 0 && frameOut == null -> 0f
                        frameOut == 0 -> -widthPx * p
                        frameIn == 0 && frameOut != null -> -widthPx * (1f - p)
                        else -> -widthPx * 1.05f
                    }
                },
        ) {
            homeContent()
            if (selectedTab != 0) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                                    ev.changes.forEach { it.consume() }
                                }
                            }
                        },
                )
            }
        }

        // 其余主 Tab（1 分类 / 2 账本 / 3 我的）：按需并排左右推拉
        nonZeroPages.forEach { page ->
            val isOut = frameOut != null && page == frameOut
            val isActiveTarget = page == selectedTab
            key(page) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = if (isOut) {
                                -frameDir * widthPx * p
                            } else if (frameOut != null) {
                                frameDir * widthPx * (1f - p)
                            } else {
                                0f
                            }
                        },
                ) {
                    CompositionLocalProvider(LocalPageActive provides isActiveTarget) {
                        otherTabContent(page)
                    }
                    if (!isActiveTarget) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                                            ev.changes.forEach { it.consume() }
                                        }
                                    }
                                },
                        )
                    }
                }
            }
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

/**
 * 底部抽屉顶部拖拽区作用域：仅在顶部拉手与标题区域响应下拉收起手势，
 * 避免与面板内部滚动列表或拖拽排序手势打架。
 */
class SheetDragHandleScope internal constructor(
    val handleModifier: Modifier,
)

@Composable
private fun <T : Any> BottomSheetLayerContent(
    item: T,
    isActive: Boolean,
    p: Float,
    dragPx: FloatAnimatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable SheetDragHandleScope.(T) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var sheetHeightPx by remember { mutableFloatStateOf(0f) }
    val dragRatio = if (sheetHeightPx > 1f) (dragPx.value / sheetHeightPx).coerceIn(0f, 1f) else 0f
    val effectiveP = (p * (1f - dragRatio)).coerceIn(0f, 1f)

    val handleMod = Modifier.pointerInput(isActive) {
        if (!isActive) return@pointerInput
        detectVerticalDragGestures(
            onDragEnd = {
                if (sheetHeightPx > 1f && dragPx.value > sheetHeightPx * 0.24f) {
                    onDismiss()
                } else {
                    scope.launch {
                        withContext(FixedMotionScale) {
                            dragPx.animateTo(0f, tween(180, easing = FastOutSlowInEasing))
                        }
                    }
                }
            },
            onDragCancel = {
                scope.launch {
                    withContext(FixedMotionScale) {
                        dragPx.animateTo(0f, tween(180, easing = FastOutSlowInEasing))
                    }
                }
            },
            onVerticalDrag = { change, dragAmount ->
                change.consume()
                val next = (dragPx.value + dragAmount).coerceAtLeast(0f)
                scope.launch { dragPx.snapTo(next) }
            },
        )
    }

    Box(modifier.fillMaxSize()) {
        // 渐暗背景遮罩：随弹簧升起/收起以及手指下拉实时渐变，点击空白收起
        Box(
            Modifier
                .fillMaxSize()
                .background(Scrim.copy(alpha = Scrim.alpha * effectiveP))
                .pointerInput(isActive) {
                    detectTapGestures {
                        if (isActive) onDismiss()
                    }
                },
        )

        // 底部面板主体：测量真实像素高度，100% 在 FixedMotionScale 下弹起与滑落
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { if (it.height > 0) sheetHeightPx = it.height.toFloat() }
                .graphicsLayer {
                    val h = if (sheetHeightPx > 0f) sheetHeightPx else size.height
                    translationY = h * (1f - p) + dragPx.value.coerceAtLeast(0f)
                }
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(CardBg)
                .border(
                    width = 1.dp,
                    color = OutlineSoft,
                    shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
                )
                .pointerInput(Unit) { detectTapGestures {} },
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .then(handleMod),
            ) {
                SheetGrip()
            }
            SheetDragHandleScope(handleMod).content(item)
        }

        if (!isActive) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                ev.changes.forEach { it.consume() }
                            }
                        }
                    },
            )
        }
    }
}

/**
 * 树内顶层底部弹性抽屉宿主（供 Root 级 `FilterSheet` / `MergeSheet` 使用）：
 * - 零额外 Android Dialog 窗口开销（消除打开抽屉时的窗口创建停顿与状态栏闪烁）；
 * - 进出双向均在 [FixedMotionScale] 下运行，系统关闭动画时依然具备丝滑弹簧升起与收起过渡；
 * - 动态 `if (target != null)` 注册 `BackHandler`，严格遵循返回键后进先出铁律。
 */
@Composable
fun <T : Any> AppBottomSheetHost(
    target: T?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable SheetDragHandleScope.(T) -> Unit,
) {
    var settled by remember { mutableStateOf<T?>(target) }
    val anim = remember { FloatAnimatable(if (target != null) 1f else 0f) }
    val dragPx = remember { FloatAnimatable(0f) }

    val activeItem: T?
    val frameP: Float
    when {
        settled == null && target != null -> {
            activeItem = target
            frameP = 0f
        }
        settled != null && target == null -> {
            activeItem = settled
            frameP = anim.value
        }
        else -> {
            activeItem = target ?: settled
            frameP = if (target != null && !anim.isRunning && anim.value > 0.99f) 1f else anim.value
        }
    }
    if (target != null && settled != target && !anim.isRunning) {
        settled = target
    }

    LaunchedEffect(target != null) {
        if (target != null) {
            settled = target
            withContext(FixedMotionScale) {
                dragPx.snapTo(0f)
                anim.animateTo(1f, tween(220, easing = EmphasizedDecelerate))
            }
        } else if (settled != null) {
            withContext(FixedMotionScale) {
                anim.animateTo(0f, tween(175, easing = FastOutSlowInEasing))
                dragPx.snapTo(0f)
            }
            settled = null
        }
    }

    if (target != null) {
        BackHandler { onDismiss() }
    }

    val item = activeItem ?: return
    BottomSheetLayerContent(
        item = item,
        isActive = target != null,
        p = frameP,
        dragPx = dragPx,
        onDismiss = onDismiss,
        modifier = modifier,
        content = content,
    )
}

@Composable
fun AppBottomSheetHost(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable SheetDragHandleScope.() -> Unit,
) {
    AppBottomSheetHost(
        target = if (visible) Unit else null,
        onDismiss = onDismiss,
        modifier = modifier,
    ) {
        content()
    }
}

/**
 * 跨层级全屏窗口底部弹性抽屉宿主（供子页面内的 `EntityOrderSheet` 等需要压过外层底栏的场景使用）：
 * 禁用系统窗口默认变暗与硬切动画，全程由 [FixedMotionScale] 驱动遮罩渐隐与抽屉弹簧升降，滑落到底后再销毁窗口。
 */
@Composable
fun <T : Any> AppModalSheetHost(
    target: T?,
    onDismiss: () -> Unit,
    content: @Composable SheetDragHandleScope.(T) -> Unit,
) {
    var settled by remember { mutableStateOf<T?>(target) }
    val anim = remember { FloatAnimatable(if (target != null) 1f else 0f) }
    val dragPx = remember { FloatAnimatable(0f) }

    val activeItem: T?
    val frameP: Float
    when {
        settled == null && target != null -> {
            activeItem = target
            frameP = 0f
        }
        settled != null && target == null -> {
            activeItem = settled
            frameP = anim.value
        }
        else -> {
            activeItem = target ?: settled
            frameP = if (target != null && !anim.isRunning && anim.value > 0.99f) 1f else anim.value
        }
    }
    if (target != null && settled != target && !anim.isRunning) {
        settled = target
    }

    LaunchedEffect(target != null) {
        if (target != null) {
            settled = target
            withContext(FixedMotionScale) {
                dragPx.snapTo(0f)
                anim.animateTo(1f, tween(220, easing = EmphasizedDecelerate))
            }
        } else if (settled != null) {
            withContext(FixedMotionScale) {
                anim.animateTo(0f, tween(175, easing = FastOutSlowInEasing))
                dragPx.snapTo(0f)
            }
            settled = null
        }
    }

    val item = activeItem ?: return
    Dialog(
        onDismissRequest = { if (target != null) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                w.setDimAmount(0f)
                w.setWindowAnimations(0)
            }
        }
        BottomSheetLayerContent(
            item = item,
            isActive = target != null,
            p = frameP,
            dragPx = dragPx,
            onDismiss = onDismiss,
            content = content,
        )
    }
}

@Composable
fun AppModalSheetHost(
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable SheetDragHandleScope.() -> Unit,
) {
    AppModalSheetHost(
        target = if (visible) Unit else null,
        onDismiss = onDismiss,
    ) {
        content()
    }
}

/**
 * 树内居中弹性确认弹窗宿主（进场微弹放大 + 遮罩渐显，退场轻缩淡出，无视系统动画关闭）。
 */
@Composable
fun <T : Any> AppDialogHost(
    target: T?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
    var settled by remember { mutableStateOf<T?>(target) }
    val anim = remember { FloatAnimatable(if (target != null) 1f else 0f) }

    val activeItem: T?
    val frameP: Float
    when {
        settled == null && target != null -> {
            activeItem = target
            frameP = 0f
        }
        settled != null && target == null -> {
            activeItem = settled
            frameP = anim.value
        }
        else -> {
            activeItem = target ?: settled
            frameP = if (target != null && !anim.isRunning && anim.value > 0.99f) 1f else anim.value
        }
    }
    if (target != null && settled != target) {
        settled = target
    }

    LaunchedEffect(target != null) {
        if (target != null) {
            settled = target
            withContext(FixedMotionScale) {
                anim.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 520f))
            }
        } else if (settled != null) {
            withContext(FixedMotionScale) {
                anim.animateTo(0f, tween(155, easing = FastOutSlowInEasing))
            }
            settled = null
        }
    }

    if (target != null) {
        BackHandler { onDismiss() }
    }

    val item = activeItem ?: return
    val p = frameP.coerceIn(0f, 1.08f)
    val alphaP = frameP.coerceIn(0f, 1f)
    val scale = if (target != null) 0.90f + 0.10f * p else 0.94f + 0.06f * alphaP

    Box(
        modifier = modifier.fillMaxSize().imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Scrim.copy(alpha = Scrim.alpha * alphaP))
                .pointerInput(target != null) {
                    detectTapGestures {
                        if (target != null) onDismiss()
                    }
                },
        )
        Box(
            Modifier
                .padding(horizontal = 28.dp)
                .widthIn(max = 360.dp)
                .graphicsLayer {
                    this.alpha = alphaP
                    scaleX = scale
                    scaleY = scale
                }
                .pointerInput(Unit) { detectTapGestures {} },
        ) {
            content(item)
            if (target == null) {
                Box(
                    Modifier
                        .matchParentSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                                    ev.changes.forEach { it.consume() }
                                }
                            }
                        },
                )
            }
        }
    }
}

@Composable
fun AppDialogHost(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    AppDialogHost(
        target = if (visible) Unit else null,
        onDismiss = onDismiss,
        modifier = modifier,
    ) {
        content()
    }
}

/** 统一风格圆角弹窗卡片（配合 [AppDialogHost] 或独立窗口使用） */
@Composable
fun AppDialogCard(
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    confirmColor: Color = Accent,
    dismissText: String? = "取消",
    onDismiss: () -> Unit,
    body: @Composable () -> Unit,
) {
    val confirmInter = remember { MutableInteractionSource() }
    val dismissInter = remember { MutableInteractionSource() }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(24.dp))
            .padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 16.dp),
    ) {
        Text(title, style = T.titleSm, color = Paper)
        Spacer(Modifier.height(12.dp))
        body()
        Spacer(Modifier.height(18.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (dismissText != null) {
                Box(
                    Modifier
                        .pressBounce(dismissInter, pressedScale = 0.92f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(interactionSource = dismissInter, indication = null, onClick = onDismiss)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(dismissText, style = T.body, color = Muted)
                }
                Spacer(Modifier.width(6.dp))
            }
            Box(
                Modifier
                    .pressBounce(confirmInter, pressedScale = 0.92f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(interactionSource = confirmInter, indication = null, onClick = onConfirm)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(confirmText, style = T.body, color = confirmColor, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/**
 * 悬浮小组件独立显隐过渡（替代受系统动画缩放制约的 `AnimatedVisibility`）：
 * 用于底部撤销条、回到顶部圆钮、忙碌遮罩卡片等，进场弹性上浮放大，退场平滑缩隐。
 */
@Composable
fun AppFloatVisibility(
    visible: Boolean,
    modifier: Modifier = Modifier,
    slideOffsetY: Dp = 14.dp,
    startScale: Float = 0.94f,
    content: @Composable () -> Unit,
) {
    var mounted by remember { mutableStateOf(visible) }
    val anim = remember { FloatAnimatable(if (visible) 1f else 0f) }
    val density = LocalDensity.current

    val isShowing = visible || mounted
    val frameP = when {
        !mounted && visible -> 0f
        else -> anim.value
    }

    LaunchedEffect(visible) {
        if (visible) {
            mounted = true
            withContext(FixedMotionScale) {
                anim.animateTo(1f, spring(dampingRatio = 0.80f, stiffness = 480f))
            }
        } else if (mounted) {
            withContext(FixedMotionScale) {
                anim.animateTo(0f, tween(165, easing = FastOutSlowInEasing))
            }
            mounted = false
        }
    }

    if (!isShowing) return
    val p = frameP
    val alphaP = p.coerceIn(0f, 1f)
    val slidePx = with(density) { slideOffsetY.toPx() }
    Box(
        modifier = modifier.graphicsLayer {
            alpha = alphaP
            val s = startScale + (1f - startScale) * p
            scaleX = s
            scaleY = s
            translationY = slidePx * (1f - p)
        },
    ) {
        content()
    }
}
