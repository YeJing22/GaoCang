package com.yejing.artvault.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 桌面端强调色（与日间玻璃 / 夜间玻璃自由搭配）。
 */
enum class DesktopAccent(
    val id: String,
    val label: String,
    val light: Color,
    val dark: Color,
) {
    Amber("amber", "焦糖琥珀", Color(0xFFC97A24), Color(0xFFF2B45E)),
    Indigo("indigo", "晴岚靛蓝", Color(0xFF3E62C4), Color(0xFF7FA3D4)),
    Mint("mint", "翠微薄荷", Color(0xFF218A6B), Color(0xFF5BC8A8)),
    Lilac("lilac", "暮紫丁香", Color(0xFF6F5FD6), Color(0xFFB0A6FF)),
    Rose("rose", "绯红玫瑰", Color(0xFFC84B66), Color(0xFFF08CA0)),
    ;

    companion object {
        fun fromId(id: String?): DesktopAccent =
            entries.firstOrNull { it.id == id } ?: Amber
    }
}

/**
 * 液态玻璃主题色板（日间玻璃 / 夜间玻璃 × 任意强调色动态生成）。
 */
data class DesktopPalette(
    val isDark: Boolean,
    val ink: Color,
    val cardBg: Color,
    val cHigh: Color,
    val outline: Color,
    val outlineSoft: Color,
    val paper: Color,
    val onMid: Color,
    val muted: Color,
    val accent: Color,
    val accentC: Color,
    val accentC2: Color,
    val onAccent: Color,
    val lilac: Color,
    val mint: Color,
    val mintC: Color,
    val warn: Color,
    val warnC: Color,
    val amber: Color,
    val amberC: Color,
    val ink60: Color,
    val scrim: Color,
    val checkerA: Color,
    val checkerB: Color,
    val chartColors: List<Color>,
    // ── Liquid Glass 专属材质层 Token ──
    val glassL1: Color,
    val glassL2: Color,
    val glassRimTop: Color,
    val glassLine: Color,
    val glassShadow: Color,
    val canvasVeil: Color,
)

/** 保留旧枚举名以兼容既有配置迁移与调用方 */
enum class DesktopThemePreset(val id: String, val label: String, val isDark: Boolean, val accent: DesktopAccent) {
    WarmPaper("warm_paper", "日间 · 琥珀", false, DesktopAccent.Amber),
    MistBlue("mist_blue", "日间 · 靛蓝", false, DesktopAccent.Indigo),
    AmberNight("amber_night", "夜间 · 琥珀", true, DesktopAccent.Amber),
    SlateBlue("slate_blue", "夜间 · 靛蓝", true, DesktopAccent.Indigo),
    ;

    companion object {
        fun fromId(id: String?): DesktopThemePreset =
            entries.firstOrNull { it.id == id } ?: WarmPaper
    }
}

private fun buildGlassPalette(isDark: Boolean, accentChoice: DesktopAccent): DesktopPalette {
    val acc = if (isDark) accentChoice.dark else accentChoice.light
    return if (!isDark) {
        DesktopPalette(
            isDark = false,
            ink = Color(0xFFF3EFE9),
            cardBg = Color(0xD9FFFFFF),
            cHigh = Color(0x143C2D1E),
            outline = Color(0x223C2D1E),
            outlineSoft = Color(0x143C2D1E),
            paper = Color(0xFF1F1B17),
            onMid = Color(0xFF5D544B),
            muted = Color(0xFF8C8277),
            accent = acc,
            accentC = acc.copy(alpha = 0.15f),
            accentC2 = acc.copy(alpha = 0.26f),
            onAccent = Color(0xFFFFFFFF),
            lilac = Color(0xFF7466D8),
            mint = Color(0xFF218A6B),
            mintC = Color(0x1F218A6B),
            warn = Color(0xFFD14D4D),
            warnC = Color(0x1CD14D4D),
            amber = Color(0xFFB86B1A),
            amberC = Color(0x1AB86B1A),
            ink60 = Color(0xA6161411),
            scrim = Color(0x6E181410),
            checkerA = Color(0xFFE8E2D9),
            checkerB = Color(0xFFF4F0EA),
            chartColors = listOf(
                acc, Color(0xFF258F70), Color(0xFF5A7BC8),
                Color(0xFF8A8075), Color(0xFFB86F52), Color(0xFF4F93A0),
            ),
            glassL1 = Color(0x88FFFFFF),
            glassL2 = Color(0xB8FFFFFF),
            glassRimTop = Color(0xF0FFFFFF),
            glassLine = Color(0x283C2D1E),
            glassShadow = Color(0x2E281C10),
            canvasVeil = Color(0x00FFFFFF),
        )
    } else {
        DesktopPalette(
            isDark = true,
            ink = Color(0xFF0B0E14),
            cardBg = Color(0xCC171C27),
            cHigh = Color(0x18FFFFFF),
            outline = Color(0x28FFFFFF),
            outlineSoft = Color(0x18FFFFFF),
            paper = Color(0xFFEEF1F7),
            onMid = Color(0xFFA8B0C0),
            muted = Color(0xFF757E92),
            accent = acc,
            accentC = acc.copy(alpha = 0.22f),
            accentC2 = acc.copy(alpha = 0.34f),
            onAccent = Color(0xFF14110B),
            lilac = Color(0xFFB0A6FF),
            mint = Color(0xFF5BC8A8),
            mintC = Color(0x1F5BC8A8),
            warn = Color(0xFFF08C8C),
            warnC = Color(0x1FF08C8C),
            amber = Color(0xFFF2B45E),
            amberC = Color(0x1AF2B45E),
            ink60 = Color(0xB3090B10),
            scrim = Color(0xBF04060A),
            checkerA = Color(0xFF171D28),
            checkerB = Color(0xFF11161F),
            chartColors = listOf(
                acc, Color(0xFF5BC8A8), Color(0xFF6E8FE0),
                Color(0xFF8A93A8), Color(0xFFC98F6A), Color(0xFF6FB3C0),
            ),
            glassL1 = Color(0x88151B28),
            glassL2 = Color(0xBA20283A),
            glassRimTop = Color(0x4AFFFFFF),
            glassLine = Color(0x24FFFFFF),
            glassShadow = Color(0x8A000000),
            canvasVeil = Color(0x00000000),
        )
    }
}

object DesktopThemeState {
    var isDark by mutableStateOf(false)
    var accentChoice by mutableStateOf(DesktopAccent.Amber)
    val palette: DesktopPalette
        get() = buildGlassPalette(isDark, accentChoice)
}

val Ink: Color get() = DesktopThemeState.palette.ink
val CardBg: Color get() = DesktopThemeState.palette.cardBg
val CHigh: Color get() = DesktopThemeState.palette.cHigh
val Outline: Color get() = DesktopThemeState.palette.outline
val OutlineSoft: Color get() = DesktopThemeState.palette.outlineSoft
val Paper: Color get() = DesktopThemeState.palette.paper
val OnMid: Color get() = DesktopThemeState.palette.onMid
val Muted: Color get() = DesktopThemeState.palette.muted
val Accent: Color get() = DesktopThemeState.palette.accent
val AccentC: Color get() = DesktopThemeState.palette.accentC
val AccentC2: Color get() = DesktopThemeState.palette.accentC2
val OnAccent: Color get() = DesktopThemeState.palette.onAccent
val Mint: Color get() = DesktopThemeState.palette.mint
val MintC: Color get() = DesktopThemeState.palette.mintC
val Warn: Color get() = DesktopThemeState.palette.warn
val WarnC: Color get() = DesktopThemeState.palette.warnC
val Amber: Color get() = DesktopThemeState.palette.amber
val AmberC: Color get() = DesktopThemeState.palette.amberC
val Ink60: Color get() = DesktopThemeState.palette.ink60
val Scrim: Color get() = DesktopThemeState.palette.scrim
val ChartColors: List<Color> get() = DesktopThemeState.palette.chartColors
val GlassL1: Color get() = DesktopThemeState.palette.glassL1
val GlassL2: Color get() = DesktopThemeState.palette.glassL2
val GlassRimTop: Color get() = DesktopThemeState.palette.glassRimTop
val GlassLine: Color get() = DesktopThemeState.palette.glassLine
val GlassShadow: Color get() = DesktopThemeState.palette.glassShadow
val CanvasVeil: Color get() = DesktopThemeState.palette.canvasVeil

@Composable
fun GaoCangDesktopTheme(content: @Composable () -> Unit) {
    val p = DesktopThemeState.palette
    val scheme = if (p.isDark) {
        darkColorScheme(
            primary = p.accent,
            onPrimary = p.onAccent,
            background = p.ink,
            onBackground = p.paper,
            surface = Color(0xFF181E2B),
            onSurface = p.paper,
            surfaceVariant = Color(0xFF222A3A),
            onSurfaceVariant = p.onMid,
            outline = p.outline,
            error = p.warn,
        )
    } else {
        lightColorScheme(
            primary = p.accent,
            onPrimary = p.onAccent,
            background = p.ink,
            onBackground = p.paper,
            surface = Color(0xFFFAF8F4),
            onSurface = p.paper,
            surfaceVariant = Color(0xFFEDE8E0),
            onSurfaceVariant = p.onMid,
            outline = p.outline,
            error = p.warn,
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** 透明底棋盘格（复用与 Android 相同的双色节奏） */
@Composable
fun CheckerBoard(modifier: Modifier = Modifier, tileDp: Dp = 12.dp) {
    val a = DesktopThemeState.palette.checkerA
    val b = DesktopThemeState.palette.checkerB
    Canvas(modifier) {
        val step = tileDp.toPx().coerceAtLeast(4f)
        drawRect(a)
        var y = 0f
        var row = 0
        while (y < size.height) {
            var x = if (row % 2 == 0) step else 0f
            while (x < size.width) {
                drawRect(b, topLeft = Offset(x, y), size = Size(step, step))
                x += step * 2f
            }
            y += step
            row++
        }
    }
}

/** 轻量矢量图标（沿用 Android 24 网格手绘风格） */
enum class DI {
    Grid, Star, Tag, Stats, Folder, Person, Graph, Similar, Doctor, Trash, History,
    Search, Plus, Close, Check, Back, Forward, FolderOpen, External, Refresh, Undo, Redo, Merge, Link, Layers,
    Calendar, MultiSelect, FitBox, Masonry, ChevronDown, ChevronRight, Edit, Filter, Command,
    Table, Eye, EyeOff, Pin, Split, Columns, Receipt,
    Settings, Toolbox, SidebarCollapse, More, Sun, Moon,
}

@Composable
fun DIcon(
    icon: DI,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    filled: Boolean = false,
) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 24f
        val sw = 1.75f * s
        val st = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, Offset(x1 * s, y1 * s), Offset(x2 * s, y2 * s), sw, StrokeCap.Round)
        fun rrect(x: Float, y: Float, w: Float, h: Float, r: Float, fill: Boolean = false) =
            drawRoundRect(tint, Offset(x * s, y * s), Size(w * s, h * s), CornerRadius(r * s, r * s), style = if (fill) Fill else st)
        fun circle(cx: Float, cy: Float, r: Float, fill: Boolean = false) =
            drawCircle(tint, r * s, Offset(cx * s, cy * s), style = if (fill) Fill else st)

        when (icon) {
            DI.Grid -> {
                rrect(3f, 3f, 7.5f, 7.5f, 2f, fill = filled)
                rrect(13.5f, 3f, 7.5f, 7.5f, 2f, fill = filled)
                rrect(3f, 13.5f, 7.5f, 7.5f, 2f, fill = filled)
                rrect(13.5f, 13.5f, 7.5f, 7.5f, 2f, fill = filled)
            }
            DI.Star -> {
                val p = Path().apply {
                    moveTo(12f * s, 2.8f * s)
                    lineTo(14.8f * s, 8.6f * s)
                    lineTo(21.2f * s, 9.5f * s)
                    lineTo(16.6f * s, 14f * s)
                    lineTo(17.7f * s, 20.4f * s)
                    lineTo(12f * s, 17.4f * s)
                    lineTo(6.3f * s, 20.4f * s)
                    lineTo(7.4f * s, 14f * s)
                    lineTo(2.8f * s, 9.5f * s)
                    lineTo(9.2f * s, 8.6f * s)
                    close()
                }
                drawPath(p, tint, style = if (filled) Fill else st)
            }
            DI.Tag -> {
                val p = Path().apply {
                    moveTo(12f * s, 3.5f * s); lineTo(20f * s, 3.5f * s); lineTo(20f * s, 11.5f * s)
                    lineTo(11.5f * s, 20f * s); lineTo(3.5f * s, 12f * s); close()
                }
                drawPath(p, tint, style = st)
                circle(16.2f, 7.8f, 1.4f, fill = true)
            }
            DI.Stats -> {
                rrect(3.5f, 13f, 3.2f, 7f, 1.2f, fill = true)
                rrect(9f, 9f, 3.2f, 11f, 1.2f, fill = true)
                rrect(14.5f, 11.5f, 3.2f, 8.5f, 1.2f, fill = true)
                rrect(19.5f, 4.5f, 2.5f, 15.5f, 1.2f, fill = true)
            }
            DI.Folder, DI.FolderOpen -> {
                val p = Path().apply {
                    moveTo(3f * s, 6f * s); lineTo(9.5f * s, 6f * s); lineTo(11.5f * s, 8.5f * s)
                    lineTo(21f * s, 8.5f * s); lineTo(21f * s, 19f * s); lineTo(3f * s, 19f * s); close()
                }
                drawPath(p, tint, style = st)
            }
            DI.Person -> {
                circle(12f, 8f, 3.6f)
                val p = Path().apply {
                    moveTo(4.5f * s, 20f * s)
                    cubicTo(5.5f * s, 14.5f * s, 18.5f * s, 14.5f * s, 19.5f * s, 20f * s)
                }
                drawPath(p, tint, style = st)
            }
            DI.Graph -> {
                circle(6f, 7f, 2.5f); circle(18f, 7f, 2.5f); circle(12f, 18f, 2.5f)
                line(8.5f, 7f, 15.5f, 7f); line(7.2f, 9.2f, 10.8f, 15.8f); line(16.8f, 9.2f, 13.2f, 15.8f)
            }
            DI.Similar -> {
                rrect(3.5f, 5f, 11f, 11f, 2f)
                rrect(9.5f, 8.5f, 11f, 11f, 2f)
            }
            DI.Doctor -> {
                rrect(4f, 4f, 16f, 16f, 4f)
                line(12f, 8f, 12f, 16f); line(8f, 12f, 16f, 12f)
            }
            DI.Trash -> {
                line(4f, 7f, 20f, 7f); line(9f, 4f, 15f, 4f)
                rrect(6f, 7f, 12f, 13f, 1.5f)
                line(10f, 11f, 10f, 16.5f); line(14f, 11f, 14f, 16.5f)
            }
            DI.History -> {
                circle(12f, 12f, 8f)
                line(12f, 7.5f, 12f, 12f); line(12f, 12f, 15.5f, 14f)
            }
            DI.Search -> {
                circle(10.5f, 10.5f, 6.5f); line(15.5f, 15.5f, 20.5f, 20.5f)
            }
            DI.Plus -> {
                line(12f, 5f, 12f, 19f); line(5f, 12f, 19f, 12f)
            }
            DI.Close -> {
                line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f)
            }
            DI.Check -> {
                line(5f, 12.5f, 10f, 17.5f); line(10f, 17.5f, 19.5f, 7f)
            }
            DI.Back -> {
                line(15f, 5f, 8f, 12f); line(8f, 12f, 15f, 19f)
            }
            DI.Forward -> {
                line(9f, 5f, 16f, 12f); line(16f, 12f, 9f, 19f)
            }
            DI.External -> {
                line(14f, 4f, 20f, 4f); line(20f, 4f, 20f, 10f); line(11f, 13f, 20f, 4f)
                val p = Path().apply {
                    moveTo(19f * s, 14f * s); lineTo(19f * s, 19.5f * s)
                    lineTo(4.5f * s, 19.5f * s); lineTo(4.5f * s, 5f * s); lineTo(10f * s, 5f * s)
                }
                drawPath(p, tint, style = st)
            }
            DI.Refresh -> {
                circle(12f, 12f, 7.2f)
                line(16.5f, 6.5f, 20f, 6.5f); line(20f, 6.5f, 20f, 10f)
            }
            DI.Undo -> {
                line(5f, 9f, 14.5f, 9f); line(5f, 9f, 9f, 5f); line(5f, 9f, 9f, 13f)
                val p = Path().apply {
                    moveTo(14.5f * s, 9f * s)
                    cubicTo(20f * s, 9f * s, 20f * s, 18f * s, 14f * s, 18f * s)
                    lineTo(8f * s, 18f * s)
                }
                drawPath(p, tint, style = st)
            }
            DI.Redo -> {
                line(19f, 9f, 9.5f, 9f); line(19f, 9f, 15f, 5f); line(19f, 9f, 15f, 13f)
                val p = Path().apply {
                    moveTo(9.5f * s, 9f * s)
                    cubicTo(4f * s, 9f * s, 4f * s, 18f * s, 10f * s, 18f * s)
                    lineTo(16f * s, 18f * s)
                }
                drawPath(p, tint, style = st)
            }
            DI.Merge -> {
                line(6f, 5f, 12f, 12f); line(18f, 5f, 12f, 12f); line(12f, 12f, 12f, 20f)
            }
            DI.Link -> {
                rrect(3f, 8.5f, 9f, 7f, 3.5f); rrect(12f, 8.5f, 9f, 7f, 3.5f)
            }
            DI.Layers -> {
                val p1 = Path().apply {
                    moveTo(12f * s, 4f * s); lineTo(20.5f * s, 9f * s)
                    lineTo(12f * s, 14f * s); lineTo(3.5f * s, 9f * s); close()
                }
                drawPath(p1, tint, style = st)
                line(3.5f, 14f, 12f, 19f); line(12f, 19f, 20.5f, 14f)
            }
            DI.Calendar -> {
                rrect(3.5f, 5f, 17f, 15.5f, 2.5f)
                line(3.5f, 9.5f, 20.5f, 9.5f)
                line(8f, 3f, 8f, 6.5f); line(16f, 3f, 16f, 6.5f)
            }
            DI.MultiSelect -> {
                rrect(3.5f, 3.5f, 12f, 12f, 2.2f, fill = filled)
                line(6.5f, 9.8f, 9f, 12.2f); line(9f, 12.2f, 13f, 7.2f)
                line(18.5f, 8f, 18.5f, 18.5f); line(8f, 18.5f, 18.5f, 18.5f)
            }
            DI.FitBox -> {
                rrect(3f, 5f, 18f, 14f, 2.2f)
                rrect(7f, 7.5f, 10f, 9f, 1.2f, fill = filled)
            }
            DI.Masonry -> {
                rrect(3f, 3f, 8f, 10.5f, 1.8f, fill = filled)
                rrect(13f, 3f, 8f, 6.5f, 1.8f, fill = filled)
                rrect(3f, 16f, 8f, 5f, 1.8f, fill = filled)
                rrect(13f, 12f, 8f, 9f, 1.8f, fill = filled)
            }
            DI.ChevronDown -> {
                line(6f, 9.5f, 12f, 15.5f); line(12f, 15.5f, 18f, 9.5f)
            }
            DI.ChevronRight -> {
                line(9.5f, 6f, 15.5f, 12f); line(15.5f, 12f, 9.5f, 18f)
            }
            DI.Edit -> {
                val p = Path().apply {
                    moveTo(15.5f * s, 4.5f * s); lineTo(19.5f * s, 8.5f * s)
                    lineTo(9f * s, 19f * s); lineTo(4.5f * s, 19.5f * s); lineTo(5f * s, 15f * s); close()
                }
                drawPath(p, tint, style = st)
            }
            DI.Filter -> {
                line(4f, 6f, 20f, 6f); line(7f, 12f, 17f, 12f); line(10f, 18f, 14f, 18f)
            }
            DI.Command -> {
                circle(7.5f, 7.5f, 2.5f); circle(16.5f, 7.5f, 2.5f)
                circle(7.5f, 16.5f, 2.5f); circle(16.5f, 16.5f, 2.5f)
                rrect(7.5f, 7.5f, 9f, 9f, 0.5f)
            }
            DI.Table -> {
                rrect(3f, 4f, 18f, 16f, 2f)
                line(3f, 9.2f, 21f, 9.2f); line(3f, 14.5f, 21f, 14.5f)
                line(9.5f, 4f, 9.5f, 20f); line(15.5f, 4f, 15.5f, 20f)
            }
            DI.Eye, DI.EyeOff -> {
                val p = Path().apply {
                    moveTo(2.5f * s, 12f * s)
                    cubicTo(6f * s, 6f * s, 18f * s, 6f * s, 21.5f * s, 12f * s)
                    cubicTo(18f * s, 18f * s, 6f * s, 18f * s, 2.5f * s, 12f * s)
                    close()
                }
                drawPath(p, tint, style = st)
                circle(12f, 12f, 2.6f, fill = filled)
                if (icon == DI.EyeOff) line(4f, 20f, 20f, 4f)
            }
            DI.Pin -> {
                val p = Path().apply {
                    moveTo(8f * s, 4f * s); lineTo(16f * s, 4f * s)
                    lineTo(15f * s, 10.5f * s); lineTo(18f * s, 13.5f * s)
                    lineTo(6f * s, 13.5f * s); lineTo(9f * s, 10.5f * s); close()
                }
                drawPath(p, tint, style = if (filled) Fill else st)
                line(12f, 13.5f, 12f, 20.5f)
            }
            DI.Split -> {
                rrect(3f, 4.5f, 18f, 15f, 2.2f)
                line(12f, 3f, 12f, 21f)
                line(8.5f, 10f, 6.5f, 12f); line(6.5f, 12f, 8.5f, 14f)
                line(15.5f, 10f, 17.5f, 12f); line(17.5f, 12f, 15.5f, 14f)
            }
            DI.Columns -> {
                rrect(3f, 4.5f, 8f, 15f, 2f)
                rrect(13f, 4.5f, 8f, 15f, 2f)
            }
            DI.Receipt -> {
                val p = Path().apply {
                    moveTo(5f * s, 3.5f * s); lineTo(19f * s, 3.5f * s)
                    lineTo(19f * s, 20.5f * s); lineTo(16f * s, 18.5f * s)
                    lineTo(13f * s, 20.5f * s); lineTo(10f * s, 18.5f * s)
                    lineTo(7f * s, 20.5f * s); lineTo(5f * s, 18.5f * s); close()
                }
                drawPath(p, tint, style = st)
                line(8.5f, 8.5f, 15.5f, 8.5f); line(8.5f, 12.5f, 15.5f, 12.5f)
            }
            DI.Settings -> {
                circle(12f, 12f, 3.2f)
                circle(12f, 12f, 7.2f)
                line(12f, 2.5f, 12f, 4.8f); line(12f, 19.2f, 12f, 21.5f)
                line(2.5f, 12f, 4.8f, 12f); line(19.2f, 12f, 21.5f, 12f)
            }
            DI.Toolbox -> {
                rrect(3.5f, 7.5f, 17f, 12.5f, 2.5f)
                rrect(8.5f, 4f, 7f, 3.5f, 1.5f)
                line(3.5f, 12.5f, 20.5f, 12.5f)
                line(10.5f, 12.5f, 10.5f, 15f); line(13.5f, 12.5f, 13.5f, 15f)
            }
            DI.SidebarCollapse -> {
                rrect(3f, 4f, 18f, 16f, 2.5f)
                line(9f, 4f, 9f, 20f)
                line(15.5f, 9.5f, 13f, 12f); line(13f, 12f, 15.5f, 14.5f)
            }
            DI.More -> {
                circle(6f, 12f, 1.5f, fill = true)
                circle(12f, 12f, 1.5f, fill = true)
                circle(18f, 12f, 1.5f, fill = true)
            }
            DI.Sun -> {
                circle(12f, 12f, 4.2f, fill = filled)
                line(12f, 3f, 12f, 5.2f); line(12f, 18.8f, 12f, 21f)
                line(3f, 12f, 5.2f, 12f); line(18.8f, 12f, 21f, 12f)
                line(5.6f, 5.6f, 7.2f, 7.2f); line(16.8f, 16.8f, 18.4f, 18.4f)
                line(18.4f, 5.6f, 16.8f, 7.2f); line(7.2f, 16.8f, 5.6f, 18.4f)
            }
            DI.Moon -> {
                val p = Path().apply {
                    moveTo(15.5f * s, 4.5f * s)
                    cubicTo(9f * s, 4.5f * s, 5f * s, 10f * s, 6.5f * s, 15.5f * s)
                    cubicTo(8f * s, 20.5f * s, 15f * s, 21f * s, 19.5f * s, 16.5f * s)
                    cubicTo(14.5f * s, 17.5f * s, 10.5f * s, 14f * s, 11.5f * s, 9.5f * s)
                    cubicTo(12f * s, 7f * s, 13.8f * s, 5.5f * s, 15.5f * s, 4.5f * s)
                    close()
                }
                drawPath(p, tint, style = if (filled) Fill else st)
            }
        }
    }
}
