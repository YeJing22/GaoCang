package com.yejing.artvault.desktop

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.io.File
import java.util.Collections

/**
 * 液态玻璃材质与 L0 多彩氛围光引擎（纯 Skia 绘制，零外部模糊库依赖，千张稿件满帧）：
 * - L0 环境层：3 团柔和彩色光斑 Mesh Gradient + 选中稿件 w640 缩略图大半径高斯模糊（420ms 平滑淡入）；
 * - L1 悬浮玻璃板：半透明清透磨砂底 + 45° 液态斜向光泽 + 镜面高光顶边 + 外层柔阴影（侧栏 / 检查器）；
 * - L2 液态浮层：更明亮通透的折射玻璃 + 强高光边缘 + 深投影（悬浮工具胶囊 / 多选浮坞 / 确认弹窗）。
 */
object DesktopAmbientCache {
    private val cache: MutableMap<String, ImageBitmap> = Collections.synchronizedMap(
        object : LinkedHashMap<String, ImageBitmap>(18, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean = size > 18
        }
    )

    fun loadBlurredAmbient(file: File): ImageBitmap? {
        val key = file.absolutePath
        cache[key]?.let { return it }
        val bmp = runCatching {
            val bytes = file.readBytes()
            val src = org.jetbrains.skia.Image.makeFromEncoded(bytes)
            val dstW = 160
            val dstH = 160
            val surface = Surface.makeRasterN32Premul(dstW, dstH)
            val paint = Paint().apply {
                imageFilter = ImageFilter.makeBlur(20f, 20f, FilterTileMode.CLAMP)
            }
            surface.canvas.drawImageRect(
                src,
                Rect.makeWH(src.width.toFloat(), src.height.toFloat()),
                Rect.makeXYWH(-14f, -14f, (dstW + 28).toFloat(), (dstH + 28).toFloat()),
                paint,
            )
            val result = surface.makeImageSnapshot().toComposeImageBitmap()
            paint.close()
            src.close()
            surface.close()
            result
        }.getOrNull() ?: return null
        cache[key] = bmp
        return bmp
    }

    fun clear() = cache.clear()
}

/** L0 环境层：多彩液态光斑 Mesh Gradient + 选中稿件模糊氛围光（让 L1/L2 玻璃板透出真实层次感） */
@Composable
fun AmbientBackdrop(
    thumbFile: File?,
    isDark: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    var ambientBmp by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(thumbFile?.absolutePath) {
        ambientBmp = if (thumbFile != null && thumbFile.isFile) {
            withContext(Dispatchers.IO) { DesktopAmbientCache.loadBlurredAmbient(thumbFile) }
        } else {
            null
        }
    }

    val baseBg = if (isDark) Color(0xFF0A0E17) else Color(0xFFECE7DF)
    val orb1 = accent.copy(alpha = if (isDark) 0.36f else 0.34f)
    val orb2 = (if (isDark) Color(0xFF5BC8A8) else Color(0xFF5FA8D3)).copy(alpha = if (isDark) 0.28f else 0.28f)
    val orb3 = (if (isDark) Color(0xFFB0A6FF) else Color(0xFFE5989B)).copy(alpha = if (isDark) 0.26f else 0.26f)

    Box(modifier.fillMaxSize().background(baseBg)) {
        // 3 团液态光球构成色彩流动环境底
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orb1, Color.Transparent),
                    center = Offset(size.width * 0.14f, size.height * 0.18f),
                    radius = size.maxDimension * 0.52f,
                ),
                radius = size.maxDimension * 0.52f,
                center = Offset(size.width * 0.14f, size.height * 0.18f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orb2, Color.Transparent),
                    center = Offset(size.width * 0.86f, size.height * 0.24f),
                    radius = size.maxDimension * 0.48f,
                ),
                radius = size.maxDimension * 0.48f,
                center = Offset(size.width * 0.86f, size.height * 0.24f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orb3, Color.Transparent),
                    center = Offset(size.width * 0.52f, size.height * 0.88f),
                    radius = size.maxDimension * 0.55f,
                ),
                radius = size.maxDimension * 0.55f,
                center = Offset(size.width * 0.52f, size.height * 0.88f),
            )
        }

        // 选中稿件模糊色光交叉淡入（不再盖厚白罩，直接透出画面色彩氛围）
        Crossfade(
            targetState = ambientBmp,
            animationSpec = tween(durationMillis = 420),
            modifier = Modifier.fillMaxSize(),
        ) { bmp ->
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = if (isDark) 0.36f else 0.30f,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/**
 * 液态玻璃 L1 / L2 表面修饰符：
 * - 外层柔和浮起投影（L1 也有轻量悬浮感，L2 投影更深）；
 * - 清透磨砂半透明底 + 45° 液态斜向镜面光泽渐变；
 * - 顶亮底柔的折射玻璃边框（highlighted 时融入强调色流光）。
 */
@Composable
fun Modifier.glassSurface(
    level: Int = 1,
    shape: Shape = RoundedCornerShape(16.dp),
    highlighted: Boolean = false,
    elevation: Dp = if (level >= 2) 18.dp else 8.dp,
    opaque: Boolean = false,
): Modifier {
    val isDark = DesktopThemeState.isDark
    val fill = if (opaque) {
        CardBg.copy(alpha = 1f)
    } else if (level >= 2) {
        GlassL2
    } else {
        GlassL1
    }
    val sheenBrush = Brush.linearGradient(
        colors = if (isDark) {
            listOf(
                Color.White.copy(alpha = if (opaque) 0.05f else if (level >= 2) 0.14f else 0.08f),
                Color.Transparent,
                Accent.copy(alpha = if (highlighted) 0.12f else 0.03f),
            )
        } else {
            listOf(
                Color.White.copy(alpha = if (opaque) 0.22f else if (level >= 2) 0.55f else 0.36f),
                Color.White.copy(alpha = 0.04f),
                Accent.copy(alpha = if (highlighted) 0.10f else 0.02f),
            )
        },
    )
    val rimBrush = Brush.verticalGradient(
        0f to if (highlighted) Accent.copy(alpha = 0.75f) else if (opaque) Outline else GlassRimTop,
        0.5f to if (opaque) OutlineSoft else if (isDark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.55f),
        1f to if (opaque) OutlineSoft else GlassLine,
    )
    val shadowColor = if (opaque && isDark) Color(0x88000000) else GlassShadow
    return this
        .then(
            if (elevation > 0.dp) {
                Modifier.shadow(
                    elevation = elevation,
                    shape = shape,
                    ambientColor = shadowColor,
                    spotColor = shadowColor,
                )
            } else Modifier
        )
        .clip(shape)
        .background(fill)
        .background(sheenBrush)
        .border(if (opaque) 1.dp else 1.2.dp, rimBrush, shape)
}

/**
 * 液态玻璃 L3 模态弹窗专用材质：
 * Desktop 的 `Dialog` 直接叠在未模糊的网格/检查器之上，若使用 L1/L2 低不透明度会透出锐利底图干扰阅读；
 * L3 采用高不透明度磨砂底色（~96%）+ 45° 液态斜向镜面光泽 + 顶亮底柔折射玻璃边框 + 24dp 深层悬浮阴影，
 * 在遮蔽杂乱底图的同时完整保留液态玻璃的光泽与层次感。
 */
@Composable
fun Modifier.glassModalSurface(
    shape: Shape = RoundedCornerShape(18.dp),
    highlighted: Boolean = false,
    elevation: Dp = 24.dp,
): Modifier {
    val isDark = DesktopThemeState.isDark
    val baseFill = if (isDark) Color(0xF619202E) else Color(0xF6FCF9F4)
    val sheenBrush = Brush.linearGradient(
        colors = if (isDark) {
            listOf(
                Color.White.copy(alpha = 0.11f),
                Color.White.copy(alpha = 0.02f),
                Accent.copy(alpha = if (highlighted) 0.14f else 0.05f),
            )
        } else {
            listOf(
                Color.White.copy(alpha = 0.60f),
                Color.White.copy(alpha = 0.08f),
                Accent.copy(alpha = if (highlighted) 0.12f else 0.04f),
            )
        },
    )
    val rimBrush = Brush.verticalGradient(
        0f to if (highlighted) Accent.copy(alpha = 0.80f) else GlassRimTop,
        0.45f to if (isDark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.65f),
        1f to GlassLine,
    )
    val shadowColor = if (isDark) Color(0xB3000000) else GlassShadow
    return this
        .shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = shadowColor,
            spotColor = shadowColor,
        )
        .clip(shape)
        .background(baseFill)
        .background(sheenBrush)
        .border(1.2.dp, rimBrush, shape)
}

/** 液态玻璃药丸分段选择器（用于中央视图切换与右侧检查器 信息/分类/关联 分段页） */
@Composable
fun GlassSegmented(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icons: List<DI>? = null,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(CHigh)
            .border(0.8.dp, GlassLine, RoundedCornerShape(999.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { idx, text ->
            val active = idx == selectedIndex
            Row(
                modifier = Modifier
                    .then(if (icons == null) Modifier.weight(1f) else Modifier)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (active) GlassL2 else Color.Transparent)
                    .then(
                        if (active) Modifier.border(1.dp, GlassRimTop, RoundedCornerShape(999.dp)) else Modifier
                    )
                    .clickable { onSelect(idx) }
                    .padding(horizontal = if (icons == null) 8.dp else 9.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                icons?.getOrNull(idx)?.let { ic ->
                    DIcon(ic, if (active) Accent else Muted, size = 13.dp, filled = active)
                }
                if (text.isNotEmpty()) {
                    Text(
                        text = text,
                        color = if (active) Paper else OnMid,
                        fontSize = 11.5.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 桌面端顶部常驻液态玻璃多标签页工作台栏（36dp 高，支持中键/×关闭、右键菜单、Ctrl+T 新建画布页） */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopWorkspaceTabBar(
    state: DesktopVaultState,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .glassSurface(level = 1, shape = RoundedCornerShape(12.dp), elevation = 4.dp)
            .padding(horizontal = 5.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            state.tabs.forEach { tab ->
                val active = tab.id == state.activeTabId
                val closeable = state.canCloseTab(tab.id)
                val title = state.tabTitle(tab)
                var menuOpen by remember(tab.id) { mutableStateOf(false) }

                Box {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (active) CardBg else Color.Transparent)
                            .then(
                                if (active) Modifier.border(1.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(9.dp))
                                else Modifier.border(1.dp, Color.Transparent, RoundedCornerShape(9.dp))
                            )
                            .onPointerEvent(PointerEventType.Press) { ev ->
                                when {
                                    ev.buttons.isTertiaryPressed -> if (closeable) state.closeTab(tab.id)
                                    ev.buttons.isSecondaryPressed -> menuOpen = true
                                }
                            }
                            .clickable { state.selectTab(tab.id) }
                            .padding(start = 9.dp, end = if (closeable) 5.dp else 9.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        DIcon(tab.nav.icon, if (active) Accent else Muted, size = 12.5.dp, filled = active)
                        Text(
                            text = title,
                            color = if (active) Paper else OnMid,
                            fontSize = 11.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 170.dp),
                        )
                        if (closeable) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .clickable { state.closeTab(tab.id) }
                                    .padding(horizontal = 3.dp, vertical = 1.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("×", color = if (active) OnMid else Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        modifier = Modifier.background(if (DesktopThemeState.isDark) Color(0xF619202E) else Color(0xF6FCF9F4)),
                    ) {
                        if (tab.nav.isGridWorkspace) {
                            DropdownMenuItem(
                                text = { Text("复制此画布到新标签页", color = Paper, fontSize = 12.sp) },
                                onClick = {
                                    menuOpen = false
                                    state.openNewGalleryTab(tab.nav, tab.filter)
                                },
                            )
                        }
                        if (closeable) {
                            DropdownMenuItem(
                                text = { Text("关闭此标签页 (Ctrl+W)", color = Paper, fontSize = 12.sp) },
                                onClick = {
                                    menuOpen = false
                                    state.closeTab(tab.id)
                                },
                            )
                        }
                        if (state.tabs.size > 1) {
                            DropdownMenuItem(
                                text = { Text("关闭其他标签页", color = Warn, fontSize = 12.sp) },
                                onClick = {
                                    menuOpen = false
                                    state.selectTab(tab.id)
                                    val others = state.tabs.map { it.id }.filter { it != tab.id }
                                    others.forEach { if (state.canCloseTab(it)) state.closeTab(it) }
                                },
                            )
                        }
                    }
                }
            }
        }

        // 右侧「＋」按钮：新建画布工作台标签页 (Ctrl+T)
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(CHigh)
                .clickable { state.openNewGalleryTab() }
                .padding(horizontal = 7.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            DIcon(DI.Plus, Accent, size = 12.dp)
            Text("新画布", color = OnMid, fontSize = 11.sp)
        }
    }
}
