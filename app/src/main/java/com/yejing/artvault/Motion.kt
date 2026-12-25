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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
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
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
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

/**
 * 当前页面是否正处于转场动画飞行中（Entering / Exiting / Pushing / Popping）。
 * 数据量大的页面（回收站、操作历史、角色/画师/文件夹页）可据此把重型网格挂载或 IO 结果上屏
 * 推迟到 ~240ms 滑入落地那一帧，避免滑行途中主线程布局抢帧导致掉帧。
 */
val LocalPageTransitioning = compositionLocalOf { false }

/**
 * 底层视差进度状态持有者：只在 `Modifier.graphicsLayer`（绘制/图层阶段）中读取，
 * 彻底避免转场期间每帧触发外层 `Root()` 重组（此前每帧 120Hz 重组 Root 是大数据页掉帧的主因）。
 */
class CoverProgressState(initial: Float = 0f) {
    var value by mutableFloatStateOf(initial)
}

/** Material 3 Emphasized Decelerate 曲线（FlClash / M3 页面入场同款） */
private val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)

private enum class SlidePhase { Idle, Entering, Exiting, Pushing, Popping }

/**
 * 全屏二级/三级页双向 100% 不透明推拉宿主（零逐帧重组、无首帧黑屏、无残影、支持跨级双向进退、无视系统动画关闭）：
 *
 * - 全程仅在 `graphicsLayer` / `drawBehind` 阶段读取动画进度，动画飞行期间 **0 次组合重建**，
 *   去除 `BoxWithConstraints` 子组合开销，大幅降低大数据页进出掉帧；
 * - 支持 [rankOf] 层级深度比较与单列表移动组 `layers.forEach { key(...) }`，收尾切 Idle 零重建。
 */
@Composable
fun <T : Any> AppSlidePageHost(
    target: T?,
    keyOf: (T) -> String,
    modifier: Modifier = Modifier,
    rankOf: (T) -> Int = { 0 },
    coverState: CoverProgressState? = null,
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
    val progressProvider: () -> Float

    when {
        settledKey == null && target != null -> {
            frameForeground = target
            frameBackground = null
            framePhase = SlidePhase.Entering
            progressProvider = { if (phase == SlidePhase.Entering) anim.value.coerceIn(0f, 1f) else 0f }
        }
        settledKey != null && target == null -> {
            frameForeground = foregroundExiting ?: settled
            frameBackground = null
            framePhase = SlidePhase.Exiting
            progressProvider = {
                when (phase) {
                    SlidePhase.Entering, SlidePhase.Exiting -> anim.value.coerceIn(0f, 1f)
                    else -> if (settled == null) 0f else 1f
                }
            }
        }
        settledKey != null && target != null && settledKey != targetKey -> {
            val prev = foregroundExiting ?: settled!!
            val isPop = rankOf(target) < rankOf(prev)
            if (!isPop) {
                frameForeground = target
                frameBackground = background ?: prev
                framePhase = SlidePhase.Pushing
                progressProvider = { if (phase == SlidePhase.Pushing) anim.value.coerceIn(0f, 1f) else 0f }
            } else {
                frameForeground = prev
                frameBackground = target
                framePhase = SlidePhase.Popping
                progressProvider = { if (phase == SlidePhase.Popping) anim.value.coerceIn(0f, 1f) else 1f }
            }
        }
        else -> {
            if (phase == SlidePhase.Popping && foregroundExiting != null && target != null) {
                frameForeground = foregroundExiting
                frameBackground = target
                framePhase = SlidePhase.Popping
                progressProvider = { anim.value.coerceIn(0f, 1f) }
            } else {
                frameForeground = target ?: settled
                frameBackground = background
                framePhase = phase
                progressProvider = {
                    if (frameForeground != null && phase == SlidePhase.Idle) 1f
                    else anim.value.coerceIn(0f, 1f)
                }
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
                withContext(FixedMotionScale) {
                    anim.snapTo(0f)
                    coverState?.value = 0f
                    settled = target
                    background = null
                    foregroundExiting = null
                    phase = SlidePhase.Entering
                    anim.animateTo(1f, tween(240, easing = EmphasizedDecelerate)) {
                        coverState?.value = value.coerceIn(0f, 1f)
                    }
                }
                coverState?.value = 1f
                phase = SlidePhase.Idle
            }
            curKey != null && target == null -> {
                val startP = when (phase) {
                    SlidePhase.Entering, SlidePhase.Exiting -> anim.value
                    else -> 1f
                }
                withContext(FixedMotionScale) {
                    anim.snapTo(startP)
                    coverState?.value = startP.coerceIn(0f, 1f)
                    settled = cur
                    background = null
                    foregroundExiting = cur
                    phase = SlidePhase.Exiting
                    anim.animateTo(0f, tween(200, easing = FastOutSlowInEasing)) {
                        coverState?.value = value.coerceIn(0f, 1f)
                    }
                }
                coverState?.value = 0f
                foregroundExiting = null
                settled = null
                phase = SlidePhase.Idle
            }
            curKey != null && target != null && curKey != targetKey -> {
                val isPop = rankOf(target) < rankOf(cur)
                if (!isPop) {
                    withContext(FixedMotionScale) {
                        anim.snapTo(0f)
                        coverState?.value = 1f
                        background = cur
                        foregroundExiting = null
                        settled = target
                        phase = SlidePhase.Pushing
                        anim.animateTo(1f, tween(240, easing = EmphasizedDecelerate))
                    }
                    background = null
                    phase = SlidePhase.Idle
                } else {
                    withContext(FixedMotionScale) {
                        anim.snapTo(1f)
                        coverState?.value = 1f
                        foregroundExiting = cur
                        background = target
                        settled = target
                        phase = SlidePhase.Popping
                        anim.animateTo(0f, tween(205, easing = FastOutSlowInEasing))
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
        SideEffect { coverState?.value = 0f }
        return
    }
    val isTransitioning = framePhase != SlidePhase.Idle
    val bg = frameBackground?.takeIf { keyOf(it) != keyOf(fg) }
    val layers = if (bg != null) listOf(bg, fg) else listOf(fg)

    Box(modifier = modifier.clipToBounds()) {
        if (bg == null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val p = progressProvider()
                        if (p > 0.001f) {
                            drawRect(Color.Black.copy(alpha = 0.32f * p))
                        }
                    },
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
                            val p = progressProvider()
                            translationX = if (isBg) {
                                -size.width * 0.22f * p
                            } else {
                                size.width * (1f - p)
                            }
                        },
                ) {
                    CompositionLocalProvider(
                        LocalPageActive provides isTargetLayer,
                        LocalPageTransitioning provides isTransitioning,
                    ) {
                        content(item)
                    }
                    if (isBg) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .drawBehind {
                                    val p = progressProvider()
                                    if (p > 0.001f) {
                                        drawRect(Color.Black.copy(alpha = 0.24f * p))
                                    }
                                },
                        )
                    } else if (isTransitioning) {
                        Box(
                            Modifier
                                .width(12.dp)
                                .fillMaxHeight()
                                .offset(x = (-12).dp)
                                .drawBehind {
                                    val p = progressProvider()
                                    if (p > 0.001f && p < 0.999f) {
                                        drawRect(
                                            Brush.horizontalGradient(
                                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.22f * p))
                                            )
                                        )
                                    }
                                },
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
 * 分段子板块按序左右并排平移宿主（零逐帧重组，纯图层相位平移）：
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
    val progressProvider: () -> Float

    if (selectedIndex != settled) {
        frameIn = selectedIndex
        frameOut = outgoing ?: settled
        frameDir = if (selectedIndex > settled) 1 else -1
        progressProvider = { 0f }
    } else {
        frameIn = settled
        frameOut = outgoing
        frameDir = dir
        progressProvider = { if (outgoing != null) anim.value.coerceIn(0f, 1f) else 1f }
    }

    LaunchedEffect(selectedIndex) {
        if (selectedIndex != settled) {
            val prev = outgoing ?: settled
            withContext(FixedMotionScale) {
                anim.snapTo(0f)
                dir = if (selectedIndex > settled) 1 else -1
                outgoing = prev
                settled = selectedIndex
                anim.animateTo(1f, tween(230, easing = EmphasizedDecelerate))
            }
            outgoing = null
        }
    }

    val pages = if (frameOut != null && frameOut != frameIn) listOf(frameOut, frameIn) else listOf(frameIn)

    Box(modifier = modifier.clipToBounds()) {
        pages.forEach { page ->
            val isOut = frameOut != null && page == frameOut
            key(page) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = progressProvider()
                            translationX = if (isOut) {
                                -frameDir * size.width * p
                            } else if (frameOut != null) {
                                frameDir * size.width * (1f - p)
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
 * 底部主导航 4 Tab 按序左右并排过渡宿主（零逐帧重组 + 2000+ 件稿库常驻 GPU 停靠）：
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
    val progressProvider: () -> Float

    if (selectedTab != settled) {
        frameIn = selectedTab
        frameOut = outgoing ?: settled
        frameDir = if (selectedTab > settled) 1 else -1
        progressProvider = { 0f }
    } else {
        frameIn = settled
        frameOut = outgoing
        frameDir = dir
        progressProvider = { if (outgoing != null) anim.value.coerceIn(0f, 1f) else 1f }
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab != settled) {
            val prev = outgoing ?: settled
            withContext(FixedMotionScale) {
                anim.snapTo(0f)
                dir = if (selectedTab > settled) 1 else -1
                outgoing = prev
                settled = selectedTab
                anim.animateTo(1f, tween(240, easing = EmphasizedDecelerate))
            }
            outgoing = null
        }
    }

    val nonZeroPages = listOfNotNull(
        frameOut?.takeIf { it != 0 },
        frameIn.takeIf { it != 0 },
    ).distinct()

    Box(modifier = modifier.clipToBounds()) {
        // 常驻稿库层（Tab 0）：纯 RenderNode 图层相位位移，零逐帧重组
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = progressProvider()
                    translationX = when {
                        frameIn == 0 && frameOut == null -> 0f
                        frameOut == 0 -> -size.width * p
                        frameIn == 0 && frameOut != null -> -size.width * (1f - p)
                        else -> -size.width * 1.05f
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
                            val p = progressProvider()
                            translationX = if (isOut) {
                                -frameDir * size.width * p
                            } else if (frameOut != null) {
                                frameDir * size.width * (1f - p)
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
    dots: List<Boolean> = emptyList(),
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
        if (selectedIndex >= 0) Box(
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
                val sel = selectedIndex >= 0 && idx == clamped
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            label,
                            style = T.label,
                            color = txtColor,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                        if (dots.getOrNull(idx) == true) {
                            Box(
                                Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(Accent),
                            )
                        }
                    }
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

private class DropdownPlacementState {
    var upward: Boolean = false
    var alignEnd: Boolean = true
}

private val LocalDropdownMenuActive = compositionLocalOf { true }

/**
 * 全局统一风格的轻微弹出菜单（替代原生 `DropdownMenu`）：
 * - 全程在 [FixedMotionScale] 下运行，系统关闭过渡动画时仍具备跟手的轻弹缩放与柔顺收回；
 * - 按锚点在屏幕中的实际位置自动决定向上/向下展开与左/右对齐，缩放原点精准落在弹出角上；
 * - 统一 `CardBg` 底色 + `OutlineSoft` 细边 + `16dp` 圆角 + 防裁切柔和阴影。
 */
@Composable
fun AppDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = CardBg,
    borderColor: Color = OutlineSoft,
    shape: RoundedCornerShape = RoundedCornerShape(16.dp),
    minWidth: Dp = 148.dp,
    maxWidth: Dp = 264.dp,
    maxHeight: Dp = 360.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    var mounted by remember { mutableStateOf(expanded) }
    val anim = remember { FloatAnimatable(0f) }
    val placement = remember { DropdownPlacementState() }
    val density = LocalDensity.current

    val isShowing = expanded || mounted
    val frameP = when {
        !mounted && expanded -> 0f
        else -> anim.value
    }

    LaunchedEffect(expanded) {
        if (expanded) {
            mounted = true
            withContext(FixedMotionScale) {
                anim.animateTo(1f, spring(dampingRatio = 0.80f, stiffness = 560f))
            }
        } else if (mounted) {
            withContext(FixedMotionScale) {
                anim.animateTo(0f, tween(125, easing = FastOutSlowInEasing))
            }
            mounted = false
        }
    }

    if (!isShowing) return

    val positionProvider = remember(density) {
        val gapPx = with(density) { 4.dp.roundToPx() }
        val shadowPadPx = with(density) { 8.dp.roundToPx() }
        val edgePx = with(density) { 4.dp.roundToPx() }
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val spaceBelow = windowSize.height - edgePx - (anchorBounds.bottom + gapPx - shadowPadPx)
                val spaceAbove = (anchorBounds.top - gapPx + shadowPadPx) - edgePx
                val upward = spaceBelow < popupContentSize.height && spaceAbove > spaceBelow
                val rawY = if (upward) {
                    anchorBounds.top - gapPx + shadowPadPx - popupContentSize.height
                } else {
                    anchorBounds.bottom + gapPx - shadowPadPx
                }
                val maxY = (windowSize.height - edgePx - popupContentSize.height).coerceAtLeast(edgePx)
                val y = rawY.coerceIn(edgePx, maxY)

                val alignEnd = (anchorBounds.left + anchorBounds.right) >= windowSize.width
                val rawX = if (alignEnd) {
                    anchorBounds.right + shadowPadPx - popupContentSize.width
                } else {
                    anchorBounds.left - shadowPadPx
                }
                val maxX = (windowSize.width - edgePx - popupContentSize.width).coerceAtLeast(edgePx)
                val x = rawX.coerceIn(edgePx, maxX)

                placement.upward = upward
                placement.alignEnd = alignEnd
                return IntOffset(x, y)
            }
        }
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = { if (expanded) onDismissRequest() },
        properties = PopupProperties(
            focusable = true,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        val p = frameP.coerceIn(0f, 1.15f)
        val alphaP = (p * 1.45f).coerceIn(0f, 1f)
        val scale = 0.90f + 0.10f * p
        val upShiftPx = with(density) { 9.dp.toPx() }
        val downShiftPx = with(density) { 7.dp.toPx() }
        Box(
            Modifier
                .padding(8.dp)
                .graphicsLayer {
                    alpha = alphaP
                    scaleX = scale
                    scaleY = scale
                    translationY = (1f - p) * if (placement.upward) upShiftPx else -downShiftPx
                    transformOrigin = TransformOrigin(
                        pivotFractionX = if (placement.alignEnd) 0.92f else 0.08f,
                        pivotFractionY = if (placement.upward) 1f else 0f,
                    )
                },
        ) {
            CompositionLocalProvider(LocalDropdownMenuActive provides expanded) {
                Column(
                    modifier = Modifier
                        .width(IntrinsicSize.Max)
                        .widthIn(min = minWidth, max = maxWidth)
                        .heightIn(max = maxHeight)
                        .then(modifier)
                        .shadow(
                            elevation = 10.dp,
                            shape = shape,
                            ambientColor = Color.Black.copy(alpha = 0.18f),
                            spotColor = Color.Black.copy(alpha = 0.24f),
                        )
                        .clip(shape)
                        .background(containerColor)
                        .border(0.9.dp, borderColor, shape)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 5.dp),
                    content = content,
                )
            }
        }
    }
}

/** 与 [AppDropdownMenu] 配套的菜单项，统一高度、内边距、图标间距与退场防连点保护。 */
@Composable
fun AppDropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
) {
    val interactive = LocalDropdownMenuActive.current && enabled
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 5.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = interactive, onClick = onClick)
            .padding(contentPadding)
            .heightIn(min = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(Modifier.width(10.dp))
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            text()
        }
        if (trailingIcon != null) {
            Spacer(Modifier.width(10.dp))
            trailingIcon()
        }
    }
}
