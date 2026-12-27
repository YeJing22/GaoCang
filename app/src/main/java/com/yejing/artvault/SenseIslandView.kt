package com.yejing.artvault

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.exp

internal data class IslandColors(
    val isDark: Boolean,
    val surface: Int,
    val border: Int,
    val borderArmed: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textMuted: Int,
    val accent: Int,
    val accentSoft: Int,
    val onAccent: Int,
    val chipBg: Int,
    val mint: Int,
    val warn: Int,
)

internal fun ThemePreset.toIslandColors(): IslandColors {
    val p = palette
    val baseBg = p.cardBg.toArgb()
    val alphaBg = Color.argb(
        if (p.isDark) 0xF0 else 0xF5,
        Color.red(baseBg),
        Color.green(baseBg),
        Color.blue(baseBg),
    )
    return IslandColors(
        isDark = p.isDark,
        surface = alphaBg,
        border = p.outline.toArgb(),
        borderArmed = p.accentC2.toArgb(),
        textPrimary = p.paper.toArgb(),
        textSecondary = p.onMid.toArgb(),
        textMuted = p.muted.toArgb(),
        accent = p.accent.toArgb(),
        accentSoft = p.accentC.toArgb(),
        onAccent = p.onAccent.toArgb(),
        chipBg = p.cHigh.toArgb(),
        mint = p.mint.toArgb(),
        warn = p.warn.toArgb(),
    )
}

internal enum class IslandFeedbackTone { Normal, Success, Warn }

internal data class IslandActionItem(
    val label: String,
    val primary: Boolean = false,
    val muted: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * 主题联动「灵动岛」风格悬浮胶囊：
 * - 收起态：精致圆角药丸（状态圆点 + 简洁文案 + 微提示），支持自由拖动与长按快抓；
 * - 展开态：弹簧展开为紧凑功能条（如「取字 / 回稿仓 / 隐藏」或「记此稿 / 隐藏」），点外自动缩回；
 * - 反馈态：原地胶囊内播报识别结果，彻底摆脱国产 ROM 吞掉服务 Toast 的问题；
 * - 动画由 [Choreographer] 帧时钟驱动，无视系统「动画时长缩放 = 0」设置。
 */
internal class SenseIslandView(
    context: Context,
    private val onTapCollapsed: () -> Unit,
    private val onLongPressCollapsed: () -> Unit,
    private val onOutsideTap: () -> Unit,
    private val onDragMove: (dx: Int, dy: Int) -> Unit,
    private val onDragEnd: () -> Unit,
) : FrameLayout(context) {

    enum class Mode { Collapsed, Expanded, Feedback }

    private val d = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * d).toInt()

    var mode: Mode = Mode.Collapsed
        private set

    private var palette: IslandColors = ThemePreset.WarmPaper.toIslandColors()
    private var armed: Boolean = false

    private val cardBg = GradientDrawable()
    private val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = cardBg
        elevation = dp(8f).toFloat()
        clipToOutline = true
    }

    // ── 收起态 / 反馈态单行药丸 ──
    private val pillRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
    }
    private val dotBg = GradientDrawable().apply { shape = GradientDrawable.OVAL }
    private val statusDot = View(context).apply {
        background = dotBg
        layoutParams = LinearLayout.LayoutParams(dp(8f), dp(8f))
    }
    private val pillLabel = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            marginStart = dp(7f)
        }
    }
    private val pillChevron = TextView(context).apply {
        text = "▾"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            marginStart = dp(5f)
        }
    }

    // ── 展开态功能面板 ──
    private val expandedBox = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(10f), dp(9f), dp(10f), dp(9f))
        visibility = View.GONE
    }
    private val headerRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4f), 0, dp(2f), dp(7f))
        visibility = View.GONE
    }
    private val headerDotBg = GradientDrawable().apply { shape = GradientDrawable.OVAL }
    private val headerDot = View(context).apply {
        background = headerDotBg
        layoutParams = LinearLayout.LayoutParams(dp(6.5f), dp(6.5f))
    }
    private val headerLabel = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(6f)
            marginEnd = dp(6f)
        }
    }
    private val headerClose = TextView(context).apply {
        text = "×"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        gravity = Gravity.CENTER
        setPadding(dp(6f), dp(1f), dp(6f), dp(1f))
        visibility = View.GONE
    }
    private val actionsRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    // ── 帧时钟物理弹簧（无视系统动画缩放） ──
    private var animStartNs = 0L
    private var animRunning = false
    private val animDurationMs = 230f
    private val choreographer = Choreographer.getInstance()
    private val animFrame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!animRunning) return
            val elapsedMs = ((frameTimeNanos - animStartNs) / 1_000_000f).coerceAtLeast(0f)
            val t = (elapsedMs / animDurationMs).coerceIn(0f, 1f)
            // 轻微过冲的阻尼弹簧曲线，贴近灵动岛弹性
            val spring = if (t >= 1f) 1f else {
                1f - (exp(-6.2 * t) * kotlin.math.cos(7.5 * t)).toFloat()
            }
            val scX = 0.88f + 0.12f * spring
            val scY = 0.86f + 0.14f * spring
            card.scaleX = scX
            card.scaleY = scY
            card.alpha = (0.55f + 0.45f * (t * 1.6f).coerceIn(0f, 1f))
            if (t < 1f) {
                choreographer.postFrameCallback(this)
            } else {
                animRunning = false
                card.scaleX = 1f
                card.scaleY = 1f
                card.alpha = 1f
            }
        }
    }

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private val touchSlop = dp(8f).toFloat()

    init {
        clipChildren = false
        clipToPadding = false
        val pad = dp(8f)
        setPadding(pad, pad, pad, pad)

        pillRow.addView(statusDot)
        pillRow.addView(pillLabel)
        pillRow.addView(pillChevron)

        headerRow.addView(headerDot)
        headerRow.addView(headerLabel)
        headerRow.addView(headerClose)
        expandedBox.addView(headerRow)
        expandedBox.addView(actionsRow)

        card.addView(pillRow)
        card.addView(expandedBox)
        addView(
            card,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT),
        )

        pillRow.setOnTouchListener { _, e -> handlePillTouch(e) }
        applyCardSurface()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE && mode == Mode.Expanded) {
            onOutsideTap()
            return true
        }
        return super.onTouchEvent(event)
    }

    private fun handlePillTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                lastX = e.rawX
                lastY = e.rawY
                dragging = false
                card.scaleX = 0.96f
                card.scaleY = 0.96f
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val totalDx = e.rawX - downX
                val totalDy = e.rawY - downY
                if (!dragging && (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop)) {
                    dragging = true
                    card.scaleX = 1f
                    card.scaleY = 1f
                }
                if (dragging) {
                    val stepDx = (e.rawX - lastX).toInt()
                    val stepDy = (e.rawY - lastY).toInt()
                    if (stepDx != 0 || stepDy != 0) {
                        lastX = e.rawX
                        lastY = e.rawY
                        onDragMove(stepDx, stepDy)
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                card.scaleX = 1f
                card.scaleY = 1f
                if (dragging) {
                    dragging = false
                    onDragEnd()
                } else {
                    val held = e.eventTime - e.downTime
                    if (held > 650 && mode == Mode.Collapsed) {
                        onLongPressCollapsed()
                    } else if (mode == Mode.Collapsed || mode == Mode.Feedback) {
                        onTapCollapsed()
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                card.scaleX = 1f
                card.scaleY = 1f
                if (dragging) {
                    dragging = false
                    onDragEnd()
                }
                return true
            }
        }
        return false
    }

    fun applyTheme(newColors: IslandColors) {
        palette = newColors
        applyCardSurface()
        pillLabel.setTextColor(palette.textPrimary)
        pillChevron.setTextColor(palette.textMuted)
        headerLabel.setTextColor(palette.textSecondary)
        headerClose.setTextColor(palette.textMuted)
    }

    fun showCollapsed(label: String, isArmed: Boolean, animate: Boolean = false) {
        mode = Mode.Collapsed
        armed = isArmed
        pillRow.visibility = View.VISIBLE
        expandedBox.visibility = View.GONE
        pillLabel.text = label
        pillLabel.setTextColor(palette.textPrimary)
        pillChevron.visibility = View.VISIBLE
        pillChevron.setTextColor(palette.textMuted)
        dotBg.setColor(if (isArmed) palette.mint else palette.accent)
        applyCardSurface()
        if (animate) triggerSpring()
    }

    fun showFeedback(message: String, tone: IslandFeedbackTone) {
        mode = Mode.Feedback
        pillRow.visibility = View.VISIBLE
        expandedBox.visibility = View.GONE
        pillLabel.text = message
        pillLabel.setTextColor(
            when (tone) {
                IslandFeedbackTone.Success -> palette.mint
                IslandFeedbackTone.Warn -> palette.warn
                IslandFeedbackTone.Normal -> palette.textPrimary
            },
        )
        pillChevron.visibility = View.GONE
        dotBg.setColor(
            when (tone) {
                IslandFeedbackTone.Success -> palette.mint
                IslandFeedbackTone.Warn -> palette.warn
                IslandFeedbackTone.Normal -> palette.accent
            },
        )
        applyCardSurface()
        triggerSpring()
    }

    fun showExpanded(
        headerText: String?,
        onClearHeader: (() -> Unit)?,
        actions: List<IslandActionItem>,
        isArmed: Boolean,
        animate: Boolean = true,
    ) {
        mode = Mode.Expanded
        armed = isArmed
        pillRow.visibility = View.GONE
        expandedBox.visibility = View.VISIBLE

        if (!headerText.isNullOrBlank()) {
            headerRow.visibility = View.VISIBLE
            headerDotBg.setColor(if (isArmed) palette.mint else palette.accent)
            headerLabel.text = headerText
            headerLabel.setTextColor(palette.textSecondary)
            if (onClearHeader != null) {
                headerClose.visibility = View.VISIBLE
                headerClose.setTextColor(palette.textMuted)
                headerClose.setOnClickListener { onClearHeader() }
            } else {
                headerClose.visibility = View.GONE
                headerClose.setOnClickListener(null)
            }
        } else {
            headerRow.visibility = View.GONE
        }

        actionsRow.removeAllViews()
        actions.forEachIndexed { idx, item ->
            val btn = TextView(context).apply {
                text = item.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.create(
                    Typeface.DEFAULT,
                    if (item.primary) Typeface.BOLD else Typeface.NORMAL,
                )
                gravity = Gravity.CENTER
                maxLines = 1
                setTextColor(
                    when {
                        item.primary -> palette.onAccent
                        item.muted -> palette.textSecondary
                        else -> palette.textPrimary
                    },
                )
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12f).toFloat()
                    setColor(if (item.primary) palette.accent else palette.chipBg)
                }
                setPadding(dp(13f), dp(8f), dp(13f), dp(8f))
                setOnClickListener { item.onClick() }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    if (idx > 0) marginStart = dp(7f)
                }
            }
            actionsRow.addView(btn)
        }
        applyCardSurface()
        if (animate) triggerSpring()
    }

    private fun applyCardSurface() {
        val radius = if (mode == Mode.Expanded) dp(20f).toFloat() else dp(18f).toFloat()
        val strokeW = dp(if (armed) 1.25f else 1f).coerceAtLeast(1)
        val strokeColor = if (armed) palette.borderArmed else palette.border
        cardBg.apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(palette.surface)
            setStroke(strokeW, strokeColor)
        }
    }

    fun cancelAnimations() {
        animRunning = false
        choreographer.removeFrameCallback(animFrame)
    }

    private fun triggerSpring() {
        cancelAnimations()
        animStartNs = System.nanoTime()
        animRunning = true
        card.scaleX = 0.88f
        card.scaleY = 0.86f
        card.alpha = 0.65f
        choreographer.postFrameCallback(animFrame)
    }
}
