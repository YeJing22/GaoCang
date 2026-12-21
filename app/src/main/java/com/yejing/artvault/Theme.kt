package com.yejing.artvault

import androidx.compose.animation.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlinx.coroutines.withContext

/**
 * 完整主题色板契约。
 * 所有顶层色值 token（`Ui.kt`）均由此派生，切换 [ThemePreset] 时全应用自动重组。
 */
data class ThemePalette(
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
    val ink50: Color,
    val grip: Color,
    val scrim: Color,
    val panelVeil: Color,
    val paper70: Color,
    val checkerA: Color,
    val checkerB: Color,
    val rimBrush: Brush,
    val chartColors: List<Color>,
)

/**
 * 4 套预设主题（2 套浅色 + 2 套深色）。
 */
enum class ThemePreset(
    val id: String,
    val label: String,
    val sub: String,
    val palette: ThemePalette,
) {
    WarmPaper(
        id = "warm_paper",
        label = "宣纸暖砂",
        sub = "浅色 · 宣纸米白底 + 焦糖琥珀",
        palette = ThemePalette(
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
            ink50 = Color(0x80191612),
            grip = Color(0xFFD2C9BC),
            scrim = Color(0x73181410),
            panelVeil = Color(0x66191612),
            paper70 = Color(0xB31F1C18),
            checkerA = Color(0xFFEAE4DA),
            checkerB = Color(0xFFF5F2EC),
            rimBrush = Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.05f),
                1f to Color.Black.copy(alpha = 0.08f),
            ),
            chartColors = listOf(
                Color(0xFFC97A24),
                Color(0xFF258F70),
                Color(0xFF5A7BC8),
                Color(0xFF8A8075),
                Color(0xFFB86F52),
                Color(0xFF4F93A0),
            ),
        ),
    ),

    SageMist(
        id = "sage_mist",
        label = "松烟青雾",
        sub = "浅色 · 温和灰绿底 + 松青碧",
        palette = ThemePalette(
            isDark = false,
            ink = Color(0xFFEEF2EF),
            cardBg = Color(0xFFF9FBF9),
            cHigh = Color(0xFFE2EAE5),
            outline = Color(0xFFCBD7D0),
            outlineSoft = Color(0xFFDCE5DF),
            paper = Color(0xFF182622),
            onMid = Color(0xFF475C55),
            muted = Color(0xFF758A83),
            accent = Color(0xFF2B7A68),
            accentC = Color(0xFFDDEEE9),
            accentC2 = Color(0xFFB5D8CE),
            onAccent = Color(0xFFFFFFFF),
            lilac = Color(0xFF6864C4),
            mint = Color(0xFF248569),
            mintC = Color(0x1F248569),
            warn = Color(0xFFC94F4F),
            warnC = Color(0x1EC94F4F),
            amber = Color(0xFFC4712D),
            amberC = Color(0x1AC4712D),
            ink60 = Color(0x9414201C),
            ink50 = Color(0x8014201C),
            grip = Color(0xFFBCCBC3),
            scrim = Color(0x73101A17),
            panelVeil = Color(0x6614201C),
            paper70 = Color(0xB3182622),
            checkerA = Color(0xFFDFE7E2),
            checkerB = Color(0xFFEEF3F0),
            rimBrush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.55f),
                1f to Color(0xFF182622).copy(alpha = 0.08f),
            ),
            chartColors = listOf(
                Color(0xFF2B7A68),
                Color(0xFF3A8A94),
                Color(0xFFC4712D),
                Color(0xFF6C827B),
                Color(0xFFB86D62),
                Color(0xFF5F79B5),
            ),
        ),
    ),

    AmberNight(
        id = "amber_night",
        label = "夜色琥珀",
        sub = "深色 · 深蓝墨底 + 暖琥珀",
        palette = ThemePalette(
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
            ink50 = Color(0x80090B10),
            grip = Color(0xFF2A3242),
            scrim = Color(0xCC040506),
            panelVeil = Color(0x4D090B10),
            paper70 = Color(0xB3EEF0F6),
            checkerA = Color(0xFF161C26),
            checkerB = Color(0xFF11161E),
            rimBrush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.08f),
                0.5f to Color.White.copy(alpha = 0.028f),
                1f to Color.White.copy(alpha = 0.045f),
            ),
            chartColors = listOf(
                Color(0xFFF2B45E),
                Color(0xFF5BC8A8),
                Color(0xFF6E8FE0),
                Color(0xFF8A93A8),
                Color(0xFFC98F6A),
                Color(0xFF6FB3C0),
            ),
        ),
    ),

    SlateBlue(
        id = "slate_blue",
        label = "暮岚灰蓝",
        sub = "深色 · 柔和灰蓝底 + 雾灰蓝",
        palette = ThemePalette(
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
            ink50 = Color(0x800B0E14),
            grip = Color(0xFF2F3A4D),
            scrim = Color(0xCC05070B),
            panelVeil = Color(0x4D0B0E14),
            paper70 = Color(0xB3EAEFF6),
            checkerA = Color(0xFF19202D),
            checkerB = Color(0xFF121822),
            rimBrush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.08f),
                0.5f to Color.White.copy(alpha = 0.028f),
                1f to Color.White.copy(alpha = 0.045f),
            ),
            chartColors = listOf(
                Color(0xFF7FA3D4),
                Color(0xFF63BFA4),
                Color(0xFFDFB374),
                Color(0xFF8B98B0),
                Color(0xFFC28E7A),
                Color(0xFF6EA8B8),
            ),
        ),
    ),
    ;

    companion object {
        fun fromId(id: String?): ThemePreset = when (id) {
            "mist_blue" -> SageMist
            else -> entries.firstOrNull { it.id == id } ?: WarmPaper
        }
    }
}

/** 全局可观察主题状态：切换 [preset] 后 Compose 会自动重组所有读取 token 的界面。 */
object ThemeState {
    var preset by mutableStateOf(ThemePreset.WarmPaper)

    /** 主题切换 300ms 过渡期间的插值色板；静止时为 null（零额外开销） */
    internal var transitionPalette by mutableStateOf<ThemePalette?>(null)

    val palette: ThemePalette get() = transitionPalette ?: preset.palette

    fun apply(id: String?) {
        preset = ThemePreset.fromId(id)
    }

    /** 带平滑过渡的主题切换：同步锁住当前色板作为起点，消除切换首帧的 1 帧闪屏 */
    fun select(next: ThemePreset) {
        if (next == preset) return
        transitionPalette = palette
        preset = next
    }
}

/**
 * 挂载在根界面一次：监听 [ThemeState.preset] 变化，在 [FixedMotionScale] 下做 300ms 色彩平滑晕染。
 * 静止时不产生任何重组或动画开销。
 */
@Composable
fun ThemeAnimator() {
    val target = ThemeState.preset
    var settled by remember { mutableStateOf(target) }
    val progress = remember { androidx.compose.animation.core.Animatable(1f) }

    LaunchedEffect(target) {
        if (target == settled) return@LaunchedEffect
        val from = ThemeState.transitionPalette ?: settled.palette
        val to = target.palette
        withContext(FixedMotionScale) {
            progress.snapTo(0f)
            progress.animateTo(
                1f,
                tween(durationMillis = 320, easing = FastOutSlowInEasing),
            ) {
                val f = value
                ThemeState.transitionPalette = to.copy(
                    ink = lerp(from.ink, to.ink, f),
                    cardBg = lerp(from.cardBg, to.cardBg, f),
                    cHigh = lerp(from.cHigh, to.cHigh, f),
                    outline = lerp(from.outline, to.outline, f),
                    outlineSoft = lerp(from.outlineSoft, to.outlineSoft, f),
                    paper = lerp(from.paper, to.paper, f),
                    onMid = lerp(from.onMid, to.onMid, f),
                    muted = lerp(from.muted, to.muted, f),
                    accent = lerp(from.accent, to.accent, f),
                    accentC = lerp(from.accentC, to.accentC, f),
                    accentC2 = lerp(from.accentC2, to.accentC2, f),
                    onAccent = lerp(from.onAccent, to.onAccent, f),
                    lilac = lerp(from.lilac, to.lilac, f),
                    mint = lerp(from.mint, to.mint, f),
                    mintC = lerp(from.mintC, to.mintC, f),
                    warn = lerp(from.warn, to.warn, f),
                    warnC = lerp(from.warnC, to.warnC, f),
                    amber = lerp(from.amber, to.amber, f),
                    amberC = lerp(from.amberC, to.amberC, f),
                    ink60 = lerp(from.ink60, to.ink60, f),
                    ink50 = lerp(from.ink50, to.ink50, f),
                    grip = lerp(from.grip, to.grip, f),
                    scrim = lerp(from.scrim, to.scrim, f),
                    panelVeil = lerp(from.panelVeil, to.panelVeil, f),
                    paper70 = lerp(from.paper70, to.paper70, f),
                    checkerA = lerp(from.checkerA, to.checkerA, f),
                    checkerB = lerp(from.checkerB, to.checkerB, f),
                )
            }
        }
        ThemeState.transitionPalette = null
        settled = target
    }
}
