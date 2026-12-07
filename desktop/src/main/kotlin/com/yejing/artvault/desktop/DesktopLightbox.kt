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
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
 * - 「锁定缩放」默认开启：同稿件多版本间按 `1..9` / `↑↓` 切换时完全保留当前放大倍率与平移坐标，方便 300% 检视画师修脸/改色微差；
 * - 「拉帘对比」：多版本稿件可开启竖向分割线左右拖动逐像素比对任意两版；
 * - 「置顶贴图」：一键弹出独立置顶悬浮参考窗。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopLightbox(state: DesktopVaultState) {
    val artId = state.lightboxArtId ?: return
    val art = state.arts.firstOrNull { it.id == artId } ?: return
    val versions = art.versions
    if (versions.isEmpty()) return

    val vIdx = state.lightboxVersionIdx.coerceIn(0, versions.lastIndex)
    val ver = versions[vIdx]
    val imgFile = remember(ver.blob, ver.ext, state.lib) { state.lib?.image(ver) }
    val bmp = rememberFullBitmap(imgFile, autoPlay = state.autoPlayGif)

    // 锁定视口：key 仅绑在 artId 上，同稿切版本时默认保留 scale & offset！
    var lockViewport by remember { mutableStateOf(true) }
    var scale by remember(artId) { mutableFloatStateOf(1f) }
    var offset by remember(artId) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var showChecker by remember(artId) { mutableStateOf(ver.hasAlpha) }

    // 左右拉帘版本对比状态
    var splitCompareOn by remember(artId) { mutableStateOf(false) }
    var compareVerIdx by remember(artId, versions.size) {
        mutableIntStateOf((if (versions.size > 1 && vIdx == 0) 1 else 0).coerceIn(0, versions.lastIndex))
    }
    var curtainRatio by remember(artId) { mutableFloatStateOf(0.5f) }

    val compareVer = if (splitCompareOn && versions.size >= 2) {
        versions.getOrNull(compareVerIdx.coerceIn(0, versions.lastIndex))
    } else null
    val compareFile = remember(compareVer?.blob, compareVer?.ext, state.lib) {
        compareVer?.let { state.lib?.image(it) }
    }
    val compareBmp = rememberFullBitmap(compareFile, autoPlay = state.autoPlayGif)

    val visibleList = state.filteredArts
    val curIdx = visibleList.indexOfFirst { it.id == artId }

    fun clampOffset(raw: Offset, s: Float): Offset {
        if (s <= 1.001f || viewport.width == 0 || viewport.height == 0) return Offset.Zero
        val maxX = viewport.width * (s - 1f) / 2f + 80f
        val maxY = viewport.height * (s - 1f) / 2f + 80f
        return Offset(raw.x.coerceIn(-maxX, maxX), raw.y.coerceIn(-maxY, maxY))
    }

    LaunchedEffect(artId, vIdx) {
        if (!lockViewport) {
            scale = 1f
            offset = Offset.Zero
        }
        if (ver.hasAlpha) showChecker = true
        if (splitCompareOn && compareVerIdx == vIdx && versions.size >= 2) {
            compareVerIdx = if (vIdx == 0) 1 else 0
        }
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
                .padding(top = 52.dp, bottom = 68.dp)
                .clipToBounds()
                .onSizeChanged { viewport = it }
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
                .pointerInput(artId) {
                    detectDragGestures { change, dragAmount ->
                        if (scale > 1.001f) {
                            change.consume()
                            offset = clampOffset(offset + dragAmount, scale)
                        }
                    }
                }
                .pointerInput(artId) {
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
                Text("正在解码原图…", color = Color(0xFFB0B7C5), fontSize = 13.sp)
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
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(52.dp)
                .background(Color(0xCC11151E))
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text(
                text = art.title.ifBlank { "未命名" },
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (curIdx >= 0) {
                Text("${curIdx + 1} / ${visibleList.size}", color = Color(0xFF9BA3B5), fontSize = 12.sp)
            }
            val sizeStr = imgFile?.takeIf { it.isFile }?.length()?.let(::formatFileSize).orEmpty()
            Text(
                text = "${ver.w}×${ver.h} · ${ver.ext.uppercase()} ${if (sizeStr.isNotEmpty()) "· $sizeStr" else ""} · ${(scale * 100).toInt()}%",
                color = Color(0xFF9BA3B5),
                fontSize = 12.sp,
            )
            Spacer(Modifier.weight(1f))

            if (versions.size >= 2) {
                DChip(
                    text = if (lockViewport) "🔒 锁视口切版" else "切版复位",
                    selected = lockViewport,
                ) { lockViewport = !lockViewport }
                DChip(
                    text = "拉帘对比",
                    selected = splitCompareOn,
                ) {
                    splitCompareOn = !splitCompareOn
                    if (splitCompareOn && compareVerIdx == vIdx) {
                        compareVerIdx = if (vIdx == 0) 1 else 0
                    }
                }
            }
            DChip("双图并排", selected = false) {
                state.lightboxArtId = null
                state.openDualCompare(art.id)
            }
            DChip("📌 置顶贴图", selected = false) {
                state.pinArtWindow(art.id, vIdx)
            }
            DChip("棋盘格", selected = showChecker) { showChecker = !showChecker }
            DChip("100%", selected = false) { scale = 1f; offset = Offset.Zero }
            DIconButton(
                icon = DI.Star,
                tint = if (art.starred) Amber else Color.White,
                filled = art.starred,
                onClick = { state.toggleStar(art) },
            )
            DButton("定位原图", icon = DI.FolderOpen, onClick = {
                imgFile?.let(DesktopOsActions::revealInExplorer)
            })
            DButton("复制原图", onClick = {
                val n = DesktopOsActions.copyArtsToClipboard(listOf(art), state.lib)
                if (n > 0) state.showToast("已复制原图文件到剪贴板")
            })
            DButton("另存副本", onClick = {
                if (imgFile != null) {
                    val base = listOfNotNull(
                        Dates.datePart(art.receivedAt).takeIf { it != "未记录" },
                        art.title.takeIf { it.isNotBlank() },
                        ver.label.takeIf { it.isNotBlank() },
                    ).joinToString("_").ifBlank { art.id }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    val saved = DesktopOsActions.saveFileCopyDialog(imgFile, "$base.${ver.ext}")
                    if (saved != null) state.showToast("已另存到：${saved.name}")
                }
            })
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
                                    .clickable { compareVerIdx = idx }
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
            DButton("管理版本", icon = DI.Layers, onClick = {
                state.showVersionManagerFor = art.id
            })
        }
    }
}
