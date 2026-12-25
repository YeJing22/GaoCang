package com.yejing.artvault.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.Dates
import com.yejing.artvault.formatFileSize
import java.awt.Cursor
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 大屏专业审稿灯箱（Lightbox + 锁定视口版本微差检视 + 左右拉帘像素级对比 + 一键置顶贴图）：
 * - 鼠标滚轮以光标位置为锚点缩放（沿用 AGENTS.md centroid 公式 `offset' = c - (c - offset) * k`）；
 * - 锁定视口时保留同构图差分的倍率与中心，异构图自动复位。
 * - 「拉帘对比」：多版本稿件可开启竖向分割线左右拖动逐像素比对任意两版；
 * - 「置顶贴图」：一键弹出独立置顶悬浮参考窗。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopLightbox(state: DesktopVaultState) {
    val artId = state.lightboxArtId ?: return
    val art = state.lightboxArt ?: return
    val versions = art.versions
    if (versions.isEmpty()) return

    val vIdx = state.lightboxVersionIdx.coerceIn(0, versions.lastIndex)
    val ver = versions[vIdx]
    val original = remember(ver, state.lib, state.dataRevision) { state.lib?.blob(ver) }
    val imgFile = original ?: state.lib?.thumb(ver)
    val bmp = rememberFullBitmap(imgFile, autoPlay = state.autoPlayGif)

    var lockViewport by remember { mutableStateOf(true) }
    val canvas = if (lockViewport) ver.canvasKey() else ver.id to ver.blob
    var scale by remember(artId, canvas) { mutableFloatStateOf(1f) }
    var offset by remember(artId, canvas) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var showChecker by remember(artId) { mutableStateOf(ver.hasAlpha) }

    // 左右拉帘版本对比状态
    var splitCompareOn by remember(artId) { mutableStateOf(false) }
    var compareId by remember(artId) { mutableStateOf(versions.firstOrNull { it.id != ver.id }?.id) }
    val compareVerIdx = versions.indexOfFirst { it.id == compareId && it.id != ver.id }.takeIf { it >= 0 }
        ?: versions.indices.firstOrNull { it != vIdx } ?: 0
    var curtainRatio by remember(artId) { mutableFloatStateOf(0.5f) }

    val compareVer = if (splitCompareOn && versions.size >= 2) {
        versions.getOrNull(compareVerIdx.coerceIn(0, versions.lastIndex))
    } else null
    val compareFile = remember(compareVer?.blob, compareVer?.ext, state.lib) {
        compareVer?.let { state.lib?.image(it) }
    }
    val compareBmp = rememberFullBitmap(compareFile, autoPlay = state.autoPlayGif)

    val visibleList = state.lightboxArts
    val curIdx = visibleList.indexOfFirst { it.id == artId }

    fun clampOffset(raw: Offset, s: Float) = clampPan(raw, s, viewport, fitSize(viewport, ver))

    LaunchedEffect(artId, ver.id) {
        if (ver.hasAlpha) showChecker = true
        if (versions.size < 2) splitCompareOn = false
    }

    val density = LocalDensity.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xEE0B0D12))
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        // ── 画布区域 ──
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 58.dp, bottom = 68.dp)
                .clipToBounds()
                .onSizeChanged { next ->
                    val oldFit = fitSize(viewport, ver)
                    val newFit = fitSize(next, ver)
                    viewport = next
                    if (oldFit.width > 0 && newFit.width > 0) {
                        offset = clampOffset(offset * (newFit.width.toFloat() / oldFit.width), scale)
                    }
                }
                .onPointerEvent(PointerEventType.Scroll) { event ->
                    val deltaY = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                    if (deltaY != 0f) {
                        val pos = event.changes.first().position
                        val center = Offset(viewport.width / 2f, viewport.height / 2f)
                        val c = pos - center
                        val factor = 1.18f.pow(-deltaY)
                        val nextScale = (scale * factor).coerceIn(1f, 12f)
                        val k = nextScale / scale
                        val nextOffset = if (nextScale <= 1.001f) Offset.Zero else clampOffset(c - (c - offset) * k, nextScale)
                        scale = nextScale
                        offset = nextOffset
                    }
                }
                .pointerInput(artId, canvas) {
                    detectDragGestures { change, dragAmount ->
                        if (scale > 1.001f) {
                            change.consume()
                            offset = clampOffset(offset + dragAmount, scale)
                        }
                    }
                }
                .pointerInput(artId, canvas) {
                    detectTapGestures(
                        onDoubleTap = { tapPos ->
                            if (scale > 1.05f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                val center = Offset(viewport.width / 2f, viewport.height / 2f)
                                val c = tapPos - center
                                val nextScale = 2.5f
                                scale = nextScale
                                offset = clampOffset(c - c * nextScale, nextScale)
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            if (showChecker) {
                CheckerBoard(Modifier.fillMaxSize(), tileDp = 14.dp)
            }
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = art.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        },
                )
            } else {
                Text(if (imgFile?.isFile == true) "正在解码图片…" else "原图和缩略图均未同步", color = Color(0xFFB0B7C5), fontSize = 13.sp)
            }

            // 左右拉帘对比叠加层（右侧裁剪区渲染对比版本 B）
            if (splitCompareOn && compareBmp != null && viewport.width > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithContent {
                            clipRect(left = size.width * curtainRatio) {
                                this@drawWithContent.drawContent()
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (showChecker) CheckerBoard(Modifier.fillMaxSize(), tileDp = 14.dp)
                    Image(
                        bitmap = compareBmp,
                        contentDescription = "对比版本",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            },
                    )
                }

                // 可左右拖动的拉帘分割线与标签（外层 Box 为 Center 对齐，此处必须显式 TopStart/CenterStart，否则 offset 会再叠加半屏宽度错落到最右侧）
                val ewCursor = remember { PointerIcon(Cursor(Cursor.E_RESIZE_CURSOR)) }
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset {
                            val xPx = (viewport.width * curtainRatio).roundToInt() - with(density) { 16.dp.roundToPx() }
                            IntOffset(xPx, 0)
                        }
                        .width(32.dp)
                        .fillMaxHeight()
                        .pointerHoverIcon(ewCursor)
                        .pointerInput(viewport.width) {
                            detectHorizontalDragGestures { ch, dx ->
                                ch.consume()
                                if (viewport.width > 0) {
                                    curtainRatio = (curtainRatio + dx / viewport.width.toFloat()).coerceIn(0.03f, 0.97f)
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.width(2.dp).fillMaxHeight().background(Accent))
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Accent)
                            .border(1.5.dp, Color.White, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("◀▶", color = OnAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // 左右版本浮标
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xCC11151E))
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("左：${ver.label.ifBlank { "版本${vIdx + 1}" }}", color = Color.White, fontSize = 11.5.sp)
                    Text("|", color = Accent, fontSize = 11.5.sp)
                    Text("右：${compareVer?.label?.ifBlank { "版本${compareVerIdx + 1}" }.orEmpty()}", color = Amber, fontSize = 11.5.sp)
                }
            }

            // 左右翻稿浮钮
            if (curIdx > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 16.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x9911151E))
                        .clickable { state.navigateLightbox(-1) }
                        .padding(10.dp),
                ) {
                    DIcon(DI.Back, Color.White, size = 20.dp)
                }
            }
            if (curIdx in 0 until visibleList.lastIndex) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 16.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x9911151E))
                        .clickable { state.navigateLightbox(1) }
                        .padding(10.dp),
                ) {
                    DIcon(DI.Forward, Color.White, size = 20.dp)
                }
            }
        }

        // ── 顶部栏 ──
        var actions by remember(artId) { mutableStateOf(false) }
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(58.dp)
                .background(Color(0xF111151E)).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(art.title.ifBlank { "未命名" }, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(buildList {
                    if (curIdx >= 0) add("${curIdx + 1} / ${visibleList.size}")
                    if (original == null) add(if (imgFile?.isFile == true) "仅有缩略图" else "原图未同步")
                    else add("${ver.w} × ${ver.h}  ${ver.ext.uppercase()}  ${formatFileSize(original.length())}")
                    add("${(scale * 100).roundToInt()}%")
                }.joinToString("   ·   "), color = Color(0xFFB9C0CF), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (versions.size >= 2) {
                ViewerTool("锁视口", lockViewport) { lockViewport = !lockViewport }
                ViewerTool("拉帘", splitCompareOn) {
                    splitCompareOn = !splitCompareOn
                    if (splitCompareOn && compareVerIdx == vIdx) compareId = versions.firstOrNull { it.id != ver.id }?.id
                }
            }
            ViewerTool(if (art.reference) "常用参考" else "设为参考", art.reference) {
                state.markSelection(listOf(art), true, !art.reference)
            }
            DIconButton(icon = DI.Star, tint = if (art.starred) Amber else Color.White, filled = art.starred,
                onClick = { state.toggleStar(art) })
            if (original != null) ViewerTool("复制原图") { state.copyOriginals(listOf(art), ver) }
            Box {
                DIconButton(icon = DI.More, tint = Color.White, onClick = { actions = true })
                DropdownMenu(actions, { actions = false }, modifier = Modifier.background(CardBg)) {
                    @Composable fun action(label: String, enabled: Boolean = true, run: () -> Unit) {
                        DropdownMenuItem(text = { Text(label, color = if (enabled) Paper else Muted, fontSize = 13.sp) },
                            enabled = enabled, onClick = { actions = false; run() })
                    }
                    action("双图并排") {
                        state.lightboxArtId = null
                        state.openDualCompare(art.id, versionId = ver.id)
                    }
                    action("置顶当前版本") { state.pinArtWindow(art.id, vIdx) }
                    action(if (showChecker) "关闭棋盘格" else "显示棋盘格") { showChecker = !showChecker }
                    action("恢复适应窗口") { scale = 1f; offset = Offset.Zero }
                    action("定位当前版本原图", original != null) { state.revealOriginal(ver) }
                    action("另存当前版本", original != null) {
                        if (original != null) {
                            val base = listOfNotNull(
                                Dates.datePart(art.receivedAt).takeIf { it != "未记录" },
                                art.title.takeIf { it.isNotBlank() }, ver.label.takeIf { it.isNotBlank() },
                            ).joinToString("_").ifBlank { art.id }.replace(Regex("""[\\/:*?"<>|]"""), "_")
                            runCatching { DesktopOsActions.saveFileCopyDialog(original, "$base.${ver.ext}", state.root) }
                                .onSuccess { saved -> if (saved != null) state.showToast("已另存到 ${saved.name}") }
                                .onFailure { state.showToast(it.message ?: "另存失败") }
                        }
                    }
                }
            }
            DIconButton(icon = DI.Close, tint = Color.White, onClick = { state.lightboxArtId = null })
        }

        // ── 底部版本切换条（拉帘对比开启时右键/副钮可选右侧对比版） ──
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(68.dp)
                .background(Color(0xCC11151E))
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                if (splitCompareOn) "左键切左图 · 点「右」选对比图" else "版本 (${versions.size})",
                color = Color(0xFF9BA3B5),
                fontSize = 12.sp,
            )
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                versions.forEachIndexed { idx, v ->
                    val activeLeft = idx == vIdx
                    val activeRight = splitCompareOn && idx == compareVerIdx
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (activeLeft) Accent else Color(0xFF1E2432))
                            .border(
                                width = if (activeLeft || activeRight) 1.5.dp else 1.dp,
                                color = when {
                                    activeLeft -> Accent
                                    activeRight -> Amber
                                    else -> Color(0xFF333D52)
                                },
                                shape = RoundedCornerShape(8.dp),
                            )
                            .clickable { state.lightboxVersionIdx = idx }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "${idx + 1}. ${v.label.ifBlank { "版本 ${idx + 1}" }}${if (v.isPrimary) " ★" else ""}",
                            color = if (activeLeft) OnAccent else Color.White,
                            fontSize = 12.sp,
                            fontWeight = if (activeLeft) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        if (splitCompareOn && !activeLeft) {
                            Text(
                                text = if (activeRight) "右✓" else "设右",
                                color = if (activeRight) Amber else Color(0xFFB0B7C5),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0x55000000))
                                    .clickable { compareId = v.id }
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
            ViewerTool("管理版本") { state.showVersionManagerFor = art.id }
        }
    }
}

/** 适配后的真实图像尺寸决定可平移范围，窄长图不能平移出空白。 */
internal fun fitSize(area: IntSize, ver: com.yejing.artvault.Ver): IntSize {
    if (ver.w <= 0 || ver.h <= 0 || area.width <= 0 || area.height <= 0) return area
    val fit = minOf(area.width.toDouble() / ver.w, area.height.toDouble() / ver.h)
    return IntSize((ver.w * fit).roundToInt(), (ver.h * fit).roundToInt())
}

internal fun clampPan(raw: Offset, scale: Float, area: IntSize, fitted: IntSize): Offset {
    if (scale <= 1.001f || area.width == 0 || area.height == 0) return Offset.Zero
    val maxX = ((fitted.width * scale - area.width) / 2f).coerceAtLeast(0f)
    val maxY = ((fitted.height * scale - area.height) / 2f).coerceAtLeast(0f)
    return Offset(raw.x.coerceIn(-maxX, maxX), raw.y.coerceIn(-maxY, maxY))
}

@Composable
internal fun ViewerTool(text: String, active: Boolean = false, onClick: () -> Unit) {
    Text(text, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1,
        color = if (active) OnAccent else Color.White,
        modifier = Modifier.clip(RoundedCornerShape(9.dp))
            .background(if (active) Accent else Color.White.copy(alpha = .12f))
            .clickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 8.dp))
}
