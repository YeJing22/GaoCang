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
 * 与 Android 端完全一致的 4 套主题色板（宣纸暖砂 / 晴岚雾蓝 / 夜色琥珀 / 暮岚灰蓝）。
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
)

enum class DesktopThemePreset(
    val id: String,
    val label: String,
    val sub: String,
    val palette: DesktopPalette,
) {
    WarmPaper(
        id = "warm_paper",
        label = "宣纸暖砂",
        sub = "浅色 · 宣纸米白底 + 焦糖琥珀",
        palette = DesktopPalette(
            isDark = false,
            ink = Color(0xFFF6F3EE),
            cardBg = Color(0xFFFFFFFF),
            cHigh = Color(0xFFEDE8DF),
            outline = Color(0xFFDFD8CC),
            outlineSoft = Color(0xFFEAE4DA),
            paper = Color(0xFF1F1C18),
            onMid = Color(0xFF5B544B),
            muted = Color(0xFF8E8579),
            accent = Color(0xFFC97A24),
            accentC = Color(0xFFF9ECDC),
            accentC2 = Color(0xFFEBD0AE),
            onAccent = Color(0xFFFFFFFF),
            lilac = Color(0xFF7466D8),
            mint = Color(0xFF258F70),
            mintC = Color(0x1F258F70),
            warn = Color(0xFFD14D4D),
            warnC = Color(0x1CD14D4D),
            amber = Color(0xFFB86B1A),
            amberC = Color(0x1AB86B1A),
            ink60 = Color(0x99191612),
            scrim = Color(0x88181410),
            checkerA = Color(0xFFEAE4DA),
            checkerB = Color(0xFFF5F2EC),
            chartColors = listOf(
                Color(0xFFC97A24), Color(0xFF258F70), Color(0xFF5A7BC8),
                Color(0xFF8A8075), Color(0xFFB86F52), Color(0xFF4F93A0),
            ),
        ),
    ),
    MistBlue(
        id = "mist_blue",
        label = "晴岚雾蓝",
        sub = "浅色 · 雾灰蓝底 + 晴岚靛蓝",
        palette = DesktopPalette(
            isDark = false,
            ink = Color(0xFFDCE4EE),
            cardBg = Color(0xFFE9EFF6),
            cHigh = Color(0xFFD2DCE9),
            outline = Color(0xFFBAC7D8),
            outlineSoft = Color(0xFFCBD5E3),
            paper = Color(0xFF182233),
            onMid = Color(0xFF44536B),
            muted = Color(0xFF6E7E96),
            accent = Color(0xFF3E62C4),
            accentC = Color(0xFFD4E0F5),
            accentC2 = Color(0xFFAFC4EA),
            onAccent = Color(0xFFFFFFFF),
            lilac = Color(0xFF6A5EC9),
            mint = Color(0xFF1F8A6E),
            mintC = Color(0x1F1F8A6E),
            warn = Color(0xFFC94B57),
            warnC = Color(0x1CC94B57),
            amber = Color(0xFFB47222),
            amberC = Color(0x1AB47222),
            ink60 = Color(0x94141C2A),
            scrim = Color(0x88101824),
            checkerA = Color(0xFFCFD9E6),
            checkerB = Color(0xFFE2E9F2),
            chartColors = listOf(
                Color(0xFF3E62C4), Color(0xFF1F8A6E), Color(0xFFB47222),
                Color(0xFF667791), Color(0xFFB66D63), Color(0xFF448CA6),
            ),
        ),
    ),
    AmberNight(
        id = "amber_night",
        label = "夜色琥珀",
        sub = "深色 · 深蓝墨底 + 暖琥珀",
        palette = DesktopPalette(
            isDark = true,
            ink = Color(0xFF090B10),
            cardBg = Color(0xFF11151E),
            cHigh = Color(0xFF191F2C),
            outline = Color(0xFF232A38),
            outlineSoft = Color(0xFF161B26),
            paper = Color(0xFFEEF0F6),
            onMid = Color(0xFF9BA3B5),
            muted = Color(0xFF5E6678),
            accent = Color(0xFFF2B45E),
            accentC = Color(0xFF2B2217),
            accentC2 = Color(0xFF4A3822),
            onAccent = Color(0xFF1A1206),
            lilac = Color(0xFFB0A6FF),
            mint = Color(0xFF5BC8A8),
            mintC = Color(0x1A5BC8A8),
            warn = Color(0xFFF08C8C),
            warnC = Color(0x1FF09A9A),
            amber = Color(0xFFF2B45E),
            amberC = Color(0x1AF2B45E),
            ink60 = Color(0x99090B10),
            scrim = Color(0xCC040506),
            checkerA = Color(0xFF161C26),
            checkerB = Color(0xFF11161E),
            chartColors = listOf(
                Color(0xFFF2B45E), Color(0xFF5BC8A8), Color(0xFF6E8FE0),
                Color(0xFF8A93A8), Color(0xFFC98F6A), Color(0xFF6FB3C0),
            ),
        ),
    ),
    SlateBlue(
        id = "slate_blue",
        label = "暮岚灰蓝",
        sub = "深色 · 柔和灰蓝底 + 雾灰蓝",
        palette = DesktopPalette(
            isDark = true,
            ink = Color(0xFF0B0E14),
            cardBg = Color(0xFF131822),
            cHigh = Color(0xFF1B2230),
            outline = Color(0xFF273142),
            outlineSoft = Color(0xFF1A212E),
            paper = Color(0xFFEAEFF6),
            onMid = Color(0xFF9AA6BA),
            muted = Color(0xFF636F84),
            accent = Color(0xFF7FA3D4),
            accentC = Color(0xFF1A2434),
            accentC2 = Color(0xFF2D3D56),
            onAccent = Color(0xFF0D1522),
            lilac = Color(0xFFB0A6FF),
            mint = Color(0xFF63BFA4),
            mintC = Color(0x1F63BFA4),
            warn = Color(0xFFE38E8E),
            warnC = Color(0x1FE38E8E),
            amber = Color(0xFFDFB374),
            amberC = Color(0x1ADFB374),
            ink60 = Color(0x990B0E14),
            scrim = Color(0xCC05070B),
            checkerA = Color(0xFF19202D),
            checkerB = Color(0xFF121822),
            chartColors = listOf(
                Color(0xFF7FA3D4), Color(0xFF63BFA4), Color(0xFFDFB374),
                Color(0xFF8B98B0), Color(0xFFC28E7A), Color(0xFF6EA8B8),
            ),
        ),
    ),
    ;

    companion object {
        fun fromId(id: String?): DesktopThemePreset =
            entries.firstOrNull { it.id == id } ?: WarmPaper
    }
}

object DesktopThemeState {
    var preset by mutableStateOf(DesktopThemePreset.WarmPaper)
    val palette: DesktopPalette get() = preset.palette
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

@Composable
fun GaoCangDesktopTheme(content: @Composable () -> Unit) {
    val p = DesktopThemeState.palette
    val scheme = if (p.isDark) {
        darkColorScheme(
            primary = p.accent,
            onPrimary = p.onAccent,
            background = p.ink,
            onBackground = p.paper,
            surface = p.cardBg,
            onSurface = p.paper,
            surfaceVariant = p.cHigh,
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
            surface = p.cardBg,
            onSurface = p.paper,
            surfaceVariant = p.cHigh,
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
        }
    }
}
