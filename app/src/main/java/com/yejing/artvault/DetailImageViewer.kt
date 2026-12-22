package com.yejing.artvault

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.RoundIconButton
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val VIEWER_INSET_X = 8.dp
private val VIEWER_INSET_Y = 6.dp

/**
 * 看图浮层：全屏黑底，双指缩放 / 放大后单指平移 / 双击切换 / 单击退出。
 *
 * 遮罩铺满并吞掉所有触摸 —— 不做这一步的话点空白会穿到下面的长页上（那里有「编辑」「删除」）。
 * 缩放那套写法原样搬自旧详情页（累积量不吸附、centroid 锚点、`seenMulti` 防 Pager 抽搐），
 * 别改成 `transformable`，也别加阈值吸附。
 */
@Composable
internal fun ImageViewer(
    art: Art,
    lib: Library,
    startVersionId: String,
    bg: BgMode,
    onClose: () -> Unit,
    onVersionChanged: (String) -> Unit,
    onExportVersion: (String) -> Unit,
) {
    val versions = art.versions
    if (versions.isEmpty()) {
        LaunchedEffect(art.id) { onClose() }
        return
    }

    val viewport = remember(art.id) {
        VersionViewport(art.id, versions[art.viewerIndex(startVersionId)])
    }
    // 重排时重新定位当前版本，原版本消失则回到主图。页码不跨越版本列表变更。
    val order = remember(versions) {
        val ids = hashSetOf<String>()
        versions.mapIndexed { i, v ->
            if (v.id.isNotBlank() && ids.add(v.id)) v.id else "legacy:${v.blob}:$i"
        }
    }
    val vPager = key(art.id, order) {
        rememberPagerState(art.viewerIndex(viewport.version.id)) { versions.size }
    }
    val scope = key(vPager) { rememberCoroutineScope() }
    val rawScale = viewport.rawScale
    val offset = viewport.offset
    val zoomed = rawScale.floatValue >= ZOOM_ON
    val scale = if (zoomed) rawScale.floatValue else 1f
    var pinching by remember(vPager) { mutableStateOf(false) }
    var draggingPage by remember(vPager) { mutableStateOf(false) }
    val current = vPager.currentPage.coerceIn(versions.indices)
    val settled by remember(art, vPager) {
        derivedStateOf {
            art.viewerAtRest(
                vPager.currentPage, vPager.settledPage, vPager.currentPageOffsetFraction,
                moving = draggingPage || vPager.isScrollInProgress,
            )
        }
    }
    LaunchedEffect(vPager, settled) {
        val target = settled ?: return@LaunchedEffect
        viewport.settle(art, target)
        onVersionChanged(target.id)
    }

    fun toggleZoom() {
        if (rawScale.floatValue >= ZOOM_ON) viewport.reset()
        else {
            rawScale.floatValue = 2.6f
            offset.value = Offset.Zero
        }
    }

    // 新版独立评估高清档位。即使倍率没有变化，上一版的请求和加载状态也不能沿用。
    var hdTier by remember(vPager, versions[current].id, versions[current].blob) { mutableFloatStateOf(1f) }

    // 放大后按倍率解一张更大的整图（方案 B）。三条设计取舍：
    //
    // 1. **只升不降**：同一次缩放里降档，会把已经在显示的高清层撤掉换成小的，
    //    观感是"越放大越糊"。只有缩回 1x 才归零。
    // 2. **档位离散**：双指缩放时 scale 每帧都在变，连续换档等于连续解码。
    //    取四个档（2 / 3 / 4.5 / 6），一次缩放最多换 3 次。
    // 3. **手势停下来才解**：pinching 期间不动，防止边缩边抢 IO。
    LaunchedEffect(vPager, settled, viewport.version, scale, pinching) {
        if (pinching || settled == null || settled != viewport.version) return@LaunchedEffect
        if (scale < HD_MIN_SCALE) {
            hdTier = 1f
            return@LaunchedEffect
        }
        delay(HD_DEBOUNCE_MS)
        val wanted = when {
            scale < 2.2f -> 2f
            scale < 3.2f -> 3f
            scale < 5f -> 4.5f
            else -> 6f
        }
        if (wanted > hdTier) hdTier = wanted
    }

    val imagePadding = with(LocalDensity.current) {
        IntSize(VIEWER_INSET_X.roundToPx() * 2, VIEWER_INSET_Y.roundToPx() * 2)
    }
    Box(Modifier.fillMaxSize().background(Color(0xFF040406)).onSizeChanged { viewport.resize(it, imagePadding) }) {
        HorizontalPager(
            state = vPager,
            // 任务卡 D §1.1：手势 Box 在上层，已把整条 hit path 抢走，pager 本来就收不到手指，
            // 原参数是死参数。false = 明确由手势层 dispatchRawDelta 推位移（不要"修好"它）。
            userScrollEnabled = false,
            key = { order[it] },
            modifier = Modifier.fillMaxSize(),
        ) { i ->
            val ver = versions[i]
            // 不等比例时，从目标出现的第一帧就显示完整画面，不等副作用执行。
            val share = zoomed && viewport.canDisplay(art, ver)
            Box(Modifier.fillMaxSize()) {
                BgLayer(bg)
                key(ver.id, ver.blob, ver.ext) {
                    ArtView(
                        ver = ver,
                        lib = lib,
                        scale = if (share) scale else 1f,
                        offset = if (share) offset.value else Offset.Zero,
                        hdScale = if (share && i == current) hdTier else 1f,
                    )
                }
            }
        }

        // 手势层：缩放/平移。单指未放大时不消费，把点击让给下面那层
        Box(
            Modifier
                .matchParentSize()
                .pointerInput(vPager) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        // 任务卡 D §2.1：松手按"起手页 ± 1"算目标。用松手瞬间的 currentPage 会一次翻两版
                        // （dispatchRawDelta 拖过一半时 currentPage 已经变了）。
                        val startPage = vPager.currentPage
                        var dxAcc = 0f
                        var dyAcc = 0f
                        var horizontal = false
                        var seenMulti = false
                        do {
                            val ev = awaitPointerEvent()
                            val n = ev.changes.count { it.pressed }
                            if (n >= 2) {
                                if (!seenMulti) {
                                    seenMulti = true
                                    pinching = true
                                    // 拖到半页再加第二指时，立即回到起手版本缩放。
                                    if (horizontal || vPager.isScrollInProgress) {
                                        scope.launch { vPager.scrollToPage(startPage) }
                                    }
                                }
                                val zoom = ev.calculateZoom()
                                val pan = ev.calculatePan()
                                val centroid = ev.calculateCentroid()
                                if (zoom != 1f || pan != Offset.Zero) {
                                    val old = rawScale.floatValue
                                    val next = (old * zoom).coerceIn(1f, 8f)
                                    rawScale.floatValue = next
                                    if (next >= ZOOM_ON) {
                                        val c = centroid - Offset(
                                            viewport.viewSize.width / 2f,
                                            viewport.viewSize.height / 2f,
                                        )
                                        val k = next / old
                                        offset.value = viewport.clamp(c - (c - offset.value) * k + pan, next)
                                    }
                                }
                                ev.changes.forEach { it.consume() }
                            } else if (rawScale.floatValue >= ZOOM_ON) {
                                val pan = ev.calculatePan()
                                if (pan != Offset.Zero) {
                                    offset.value = viewport.clamp(offset.value + pan, rawScale.floatValue)
                                    ev.changes.forEach { it.consume() }
                                }
                            } else if (!seenMulti && versions.size > 1) {
                                // 任务卡 D §2.1：1x 单指，认横向就推 pager；放在缩放/放大平移两条之后，
                                // 放大态必须优先走平移；!seenMulti = 双指缩放抬成单指后不能接着翻版本。
                                // 纵向不动、点击不动——点击交给下面的 detectTapGestures。
                                val ch = ev.changes.firstOrNull { it.pressed } ?: ev.changes.firstOrNull()
                                if (ch != null) {
                                    val pdx = ch.position.x - ch.previousPosition.x
                                    val pdy = ch.position.y - ch.previousPosition.y
                                    dxAcc += pdx
                                    dyAcc += pdy
                                    if (!horizontal && abs(dxAcc) > viewConfiguration.touchSlop && abs(dxAcc) > abs(dyAcc)) {
                                        horizontal = true
                                        draggingPage = true
                                    }
                                    if (horizontal) {
                                        ch.consume()
                                        vPager.dispatchRawDelta(-pdx)
                                    }
                                }
                            }
                        } while (ev.changes.any { it.pressed })
                        pinching = false
                        // 任务卡 D §2.1 边界 1/3/4：!seenMulti；不做"拖够 1/3"门槛（会回弹，是负反馈）；
                        // coerceIn 不越界（第一版右滑 / 最后一版左滑原地不动，且 consume 已让 tap 作废，不会 onClose）。
                        // AlwaysAnimate：用户手机关了系统动画，280ms 的位移必须挂它才看得见（§1.3）。
                        if (horizontal && !seenMulti && versions.size > 1 && rawScale.floatValue < ZOOM_ON) {
                            val towardNext = if (dxAcc < 0) 1 else -1
                            val target = (startPage + towardNext).coerceIn(0, versions.lastIndex)
                            scope.launch(AlwaysAnimate) {
                                vPager.animateScrollToPage(
                                    target,
                                    animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                                )
                            }
                        }
                        draggingPage = false
                        if (rawScale.floatValue < ZOOM_ON) viewport.reset()
                    }
                }
                // 单击退出 / 双击缩放
                .pointerInput(vPager) {
                    detectTapGestures(
                        onTap = { onClose() },
                        onDoubleTap = { toggleZoom() },
                    )
                },
        )

        // 顶栏：关闭 + 版本页码
        val isDark = ThemeState.palette.isDark
        val btnBg = if (isDark) PanelVeil else CardBg.copy(alpha = 0.88f)
        val chipBg = if (isDark) Color.Black.copy(alpha = 0.55f) else CardBg.copy(alpha = 0.88f)
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 12.dp, end = 16.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(
                icon = GI.Close,
                onClick = onClose,
                background = btnBg,
                tint = Paper,
                size = 36.dp,
                iconSize = 16.dp,
            )
            Spacer(Modifier.width(10.dp))
            if (versions.size > 1) {
                Text(
                    "${vPager.currentPage + 1} / ${versions.size}",
                    style = T.numLg,
                    color = Paper70,
                )
            }
            Spacer(Modifier.weight(1f))
            // 任务卡 D §2.3：复用 GI.External，不新增图标；导出的是当前页这一个版本
            RoundIconButton(
                icon = GI.External,
                modifier = Modifier.alpha(if (settled == null) 0.45f else 1f),
                onClick = {
                    settled?.let { onExportVersion(it.id) }
                },
                background = btnBg,
                tint = Paper,
                size = 36.dp,
                iconSize = 17.dp,
            )
        }

        // 底部版本胶片条（Filmstrip）+ 浮动版本名提示。声明在手势层之后 = 在上层才不被挡。
        if (versions.size >= 2) {
            val ctx = LocalContext.current
            val filmState = rememberLazyListState()
            var hintOn by remember { mutableStateOf(true) }
            val cur = current
            LaunchedEffect(vPager, settled) {
                if (settled == null) return@LaunchedEffect
                hintOn = true
                delay(1600)
                hintOn = false
            }
            // 两张都在眼前时不要挪动胶片，方便在同两个位置反复点选。
            LaunchedEffect(vPager, settled) {
                if (settled == null) return@LaunchedEffect
                val index = vPager.settledPage
                val layout = filmState.layoutInfo
                val visible = layout.visibleItemsInfo.any {
                    it.index == index && it.offset >= layout.viewportStartOffset &&
                        it.offset + it.size <= layout.viewportEndOffset
                }
                if (!visible) withContext(AlwaysAnimate) {
                    filmState.animateScrollToItem((index - 1).coerceAtLeast(0))
                }
            }
            AppFloatVisibility(
                visible = hintOn && !zoomed,
                slideOffsetY = 0.dp,
                startScale = 1f,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 78.dp),
            ) {
                val v = versions[cur]
                val name = v.label.ifBlank { "版本 ${cur + 1}" }
                Text(
                    (if (v.isPrimary) "★ " else "") + "$name · ${cur + 1}/${versions.size}",
                    style = T.label,
                    color = Paper,
                    modifier = Modifier
                        .background(chipBg, RoundedCornerShape(50))
                        .border(1.dp, Outline, RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            // 放大后单指专用于平移，胶片条仍可直接切版本。
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                LazyRow(
                    state = filmState,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .height(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(chipBg)
                        .border(1.dp, Outline, RoundedCornerShape(14.dp)),
                ) {
                    itemsIndexed(versions, key = { idx, _ -> order[idx] }) { k, v ->
                        // 在 item 内部直接读取 vPager.currentPage，避免 LazyRow 复用 item 时跳过重组导致外框丢失
                        val curPage = vPager.currentPage.coerceIn(0, versions.lastIndex)
                        val active = k == curPage
                        val thumb = remember(v.blob, v.ext) {
                            lib.thumb(v).takeIf { it.isFile } ?: lib.blob(v)
                        }
                        val tileShape = RoundedCornerShape(8.dp)
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(tileShape)
                                .background(CardBg)
                                .alpha(if (active) 1f else 0.68f)
                                .clickable(enabled = !pinching && !draggingPage) {
                                    if (k != vPager.currentPage || vPager.isScrollInProgress) {
                                        scope.launch(AlwaysAnimate) {
                                            if (rawScale.floatValue >= ZOOM_ON) {
                                                // 局部比对直接换图，不横移，也不切到中途的异比例版本。
                                                vPager.scrollToPage(k)
                                            } else {
                                                vPager.animateScrollToPage(
                                                    k,
                                                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                                                )
                                            }
                                        }
                                    }
                                },
                        ) {
                            AsyncImage(
                                model = remember(ctx, thumb) { ImageRequest.Builder(ctx).data(thumb).size(160).build() },
                                contentDescription = v.label.ifBlank { "版本 ${k + 1}" },
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            // 描边叠在图片之上，避免被 AsyncImage 内容遮挡或抗锯齿吞边
                            Box(
                                Modifier
                                    .matchParentSize()
                                    .border(
                                        width = if (active) 2.5.dp else 1.dp,
                                        color = if (active) Accent else Outline,
                                        shape = tileShape,
                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtView(
    ver: Ver,
    lib: Library,
    scale: Float,
    offset: Offset,
    /** 1f = 只用屏幕级原图；>1f = 叠加一张按倍率解的更大整图 */
    hdScale: Float,
) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(horizontal = VIEWER_INSET_X, vertical = VIEWER_INSET_Y)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
    ) {
        ProgressiveArtImage(
            ver = ver,
            lib = lib,
            modifier = Modifier.fillMaxSize(),
            hdScale = hdScale,
        )
    }
}

private const val HD_MIN_SCALE = 1.5f
private const val HD_DEBOUNCE_MS = 160L
