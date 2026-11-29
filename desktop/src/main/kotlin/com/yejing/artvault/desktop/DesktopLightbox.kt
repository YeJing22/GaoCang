package com.yejing.artvault.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.Dates
import com.yejing.artvault.formatFileSize
import kotlin.math.pow

/**
 * 全窗口大图灯箱：
 * - 鼠标滚轮以光标位置为锚点缩放（沿用 AGENTS.md centroid 公式 `offset' = c - (c - offset) * k`）；
 * - 放大后左键拖动平移，双击在 1x 与 2.4x 之间切换；
 * - 透明底棋盘格一键开关，方便检查立绘透明边缘；
 * - 底部版本条支持 `1..9` / `↑↓` 秒切，顶部支持 `← →` 翻稿、「在资源管理器中显示」「复制原图」「另存副本」。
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

    var scale by remember(artId, vIdx) { mutableFloatStateOf(1f) }
    var offset by remember(artId, vIdx) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var showChecker by remember(artId, vIdx) { mutableStateOf(ver.hasAlpha) }

    val visibleList = state.filteredArts
    val curIdx = visibleList.indexOfFirst { it.id == artId }

    fun clampOffset(raw: Offset, s: Float): Offset {
        if (s <= 1.001f || viewport.width == 0 || viewport.height == 0) return Offset.Zero
        val maxX = viewport.width * (s - 1f) / 2f + 80f
        val maxY = viewport.height * (s - 1f) / 2f + 80f
        return Offset(raw.x.coerceIn(-maxX, maxX), raw.y.coerceIn(-maxY, maxY))
    }

    LaunchedEffect(artId, vIdx) {
        scale = 1f
        offset = Offset.Zero
    }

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
                        val nextScale = (scale * factor).coerceIn(1f, 10f)
                        val k = nextScale / scale
                        val nextOffset = if (nextScale <= 1.001f) Offset.Zero else clampOffset(c - (c - offset) * k, nextScale)
                        scale = nextScale
                        offset = nextOffset
                    }
                }
                .pointerInput(artId, vIdx) {
                    detectDragGestures { change, dragAmount ->
                        if (scale > 1.001f) {
                            change.consume()
                            offset = clampOffset(offset + dragAmount, scale)
                        }
                    }
                }
                .pointerInput(artId, vIdx) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.05f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.4f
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
            horizontalArrangement = Arrangement.spacedBy(8.dp),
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

            DChip("棋盘格", selected = showChecker) { showChecker = !showChecker }
            DChip("复位 100%", selected = false) { scale = 1f; offset = Offset.Zero }
            DIconButton(
                icon = DI.Star,
                tint = if (art.starred) Amber else Color.White,
                filled = art.starred,
                onClick = { state.toggleStar(art) },
            )
            DButton("定位原图", icon = DI.FolderOpen, onClick = {
                imgFile?.let(DesktopOsActions::revealInExplorer)
            })
            DButton("复制图片", onClick = {
                if (imgFile != null && DesktopOsActions.copyImageToClipboard(imgFile)) {
                    state.showToast("已复制原图到剪贴板")
                }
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

        // ── 底部版本切换条 ──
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
            Text("版本 (${versions.size})", color = Color(0xFF9BA3B5), fontSize = 12.sp)
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                versions.forEachIndexed { idx, v ->
                    val active = idx == vIdx
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) Accent else Color(0xFF1E2432))
                            .border(1.dp, if (active) Accent else Color(0xFF333D52), RoundedCornerShape(8.dp))
                            .clickable { state.lightboxVersionIdx = idx }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${idx + 1}. ${v.label.ifBlank { "版本 ${idx + 1}" }}${if (v.isPrimary) " ★" else ""}",
                            color = if (active) OnAccent else Color.White,
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
            DButton("管理版本", icon = DI.Layers, onClick = {
                state.showVersionManagerFor = art.id
            })
        }
    }
}
