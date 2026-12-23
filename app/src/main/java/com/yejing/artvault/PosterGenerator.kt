package com.yejing.artvault

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.core.graphics.withRotation
import androidx.core.graphics.withSave
import androidx.core.graphics.withTranslation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.Random
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class PosterStyle(val label: String) {
    Editorial("独立杂志"),
    Polaroid("拍立得"),
    Museum("美术馆"),
}

enum class PosterTheme(val label: String) {
    FollowApp("当前主题"),
    WarmPaper("宣纸暖砂"),
    PureWhite("纯白画纸"),
    DarkGallery("暗夜黑金"),
}

data class PosterColors(
    val isDark: Boolean,
    val bg: Int,
    val card: Int,
    val paper: Int,
    val muted: Int,
    val accent: Int,
    val line: Int,
    val border: Int,
)

fun resolvePosterColors(theme: PosterTheme, appPalette: ThemePalette): PosterColors = when (theme) {
    PosterTheme.FollowApp -> PosterColors(
        isDark = appPalette.isDark,
        bg = appPalette.ink.toArgb(),
        card = appPalette.cardBg.toArgb(),
        paper = appPalette.paper.toArgb(),
        muted = appPalette.muted.toArgb(),
        accent = appPalette.accent.toArgb(),
        line = appPalette.outline.toArgb(),
        border = if (appPalette.isDark) 0x29FFFFFF else 0x1A1F1C18,
    )
    PosterTheme.WarmPaper -> PosterColors(
        isDark = false,
        bg = 0xFFF5F1EA.toInt(),
        card = 0xFFFFFFFF.toInt(),
        paper = 0xFF1D1A16.toInt(),
        muted = 0xFF857C70.toInt(),
        accent = 0xFFB96B22.toInt(),
        line = 0xFFD5CCBE.toInt(),
        border = 0x1A1D1A16,
    )
    PosterTheme.PureWhite -> PosterColors(
        isDark = false,
        bg = 0xFFFFFFFF.toInt(),
        card = 0xFFF7F6F4.toInt(),
        paper = 0xFF1B1B1D.toInt(),
        muted = 0xFF8F9096.toInt(),
        accent = 0xFFC97A24.toInt(),
        line = 0xFFE8E6E2.toInt(),
        border = 0x14000000,
    )
    PosterTheme.DarkGallery -> PosterColors(
        isDark = true,
        bg = 0xFF121110.toInt(),
        card = 0xFF201D1A.toInt(),
        paper = 0xFFF3ECE0.toInt(),
        muted = 0xFF8D8376.toInt(),
        accent = 0xFFD8A862.toInt(),
        line = 0xFF36312B.toInt(),
        border = 0x33D8A862,
    )
}

/** 样式与展示项记在本机。标题和时间允许明确留空，只在本次海报里生效。 */
internal data class PosterOptions(
    val style: PosterStyle = PosterStyle.Editorial,
    val theme: PosterTheme = PosterTheme.FollowApp,
    val columns: Int = 2,
    val width: Int = POSTER_EXPORT_WIDTH,
    val fit: PosterFit = PosterFit.Whole,
    val mat: PosterMat = PosterMat.Paper,
    val groupByMonth: Boolean = false,
    val showWatermark: Boolean = true,
    val showAvatars: Boolean = true,
    val showRoleNames: Boolean = false,
    val includePets: Boolean = false,
    val swapDualRoles: Boolean = false,
    val showCount: Boolean = true,
    val showDates: Boolean = false,
    val showCredits: Boolean = false,
    val time: String? = null,
    val title: String? = null,
)

data class PosterHeaderDefaults(
    val bigTime: String,
    val title: String,
    val avatarFiles: List<File>,
    val extraAvatarCount: Int,
    val roleNames: List<String>,
)

private val MONTH_EN = arrayOf(
    "JAN", "FEB", "MAR", "APR", "MAY", "JUN",
    "JUL", "AUG", "SEP", "OCT", "NOV", "DEC",
)

/** 根据当前筛选条件与结果列表，自动推导海报头图（时间标识、标题、多角色头像栈与角色名） */
fun defaultPosterHeader(
    arts: List<Art>,
    filter: Filter,
    tax: Taxonomy,
    includePets: Boolean = false,
    swapDualRoles: Boolean = false,
    portrait: (Role) -> File? = { tax.avatarFile(it) },
): PosterHeaderDefaults {
    // 统计全部出场角色频次；若筛选指定了角色则优先排在最前
    val roleFreq = LinkedHashMap<String, Int>()
    for (a in arts) {
        for (rid in a.roleIds) {
            roleFreq[rid] = (roleFreq[rid] ?: 0) + 1
        }
    }
    val orderedRoleIds = buildList {
        filter.roleIds.forEach { if (it in roleFreq && it !in this) add(it) }
        roleFreq.entries.sortedByDescending { it.value }.forEach { (id, _) ->
            if (id !in this) add(id)
        }
    }
    val roleMap = tax.roles.associateBy { it.id }
    val allResolved = orderedRoleIds.mapNotNull { roleMap[it] }
    val filteredRoles = if (includePets) allResolved else allResolved.filterNot { it.pet }
    val resolvedRoles = if (swapDualRoles && filteredRoles.size == 2) {
        listOf(filteredRoles[1], filteredRoles[0])
    } else {
        filteredRoles
    }
    val allAvatars = resolvedRoles.mapNotNull { r -> portrait(r)?.takeIf { it.isFile } }
    val shownAvatars = allAvatars.take(5)
    val extraAvatarCount = (allAvatars.size - shownAvatars.size).coerceAtLeast(0)
    val roleNames = resolvedRoles.map { it.name }.filter { it.isNotBlank() }.distinct()

    val months = arts.mapNotNull { it.reviewMonth() }
    val firstD = months.minOrNull()
    val lastD = months.maxOrNull()
    val sameMonth = firstD != null && lastD != null &&
        firstD == lastD
    val sameYear = firstD != null && lastD != null && firstD / 100 == lastD / 100

    val bigTime = when {
        sameMonth -> "%04d.%02d".format(Locale.ROOT, firstD / 100, firstD % 100)
        sameYear -> "%04d".format(Locale.ROOT, firstD / 100)
        firstD != null && lastD != null -> "${firstD / 100}–${lastD / 100}"
        else -> "ARCHIVE"
    }

    val titleSuffix = when {
        sameMonth -> "月度稿件合集"
        sameYear -> "年度稿件合集"
        else -> "稿件合集"
    }
    val title = when {
        resolvedRoles.size == 1 -> "${resolvedRoles.first().name} · $titleSuffix"
        else -> titleSuffix
    }

    return PosterHeaderDefaults(
        bigTime = bigTime,
        title = title,
        avatarFiles = shownAvatars,
        extraAvatarCount = extraAvatarCount,
        roleNames = roleNames,
    )
}

internal data class PosterPlan(
    val lib: Library,
    val options: PosterOptions,
    val colors: PosterColors,
    val header: PosterHeading,
    val sources: List<PosterPick>,
    val layout: PosterLayout,
    val pages: List<PosterPage>,
    val footers: List<PosterFooter>,
) {
    val batchCount: Int get() = (pages.size + POSTER_MAX_PAGES - 1) / POSTER_MAX_PAGES
}

internal data class PosterRender(val bitmap: Bitmap, val fallbackCount: Int, val missing: List<Int>)

private fun typeset(
    text: String, width: Float, size: Float, color: Int, bold: Boolean = false,
    serif: Boolean = false, center: Boolean = false, minimum: Float = size,
): StaticLayout? {
    if (text.isBlank()) return null
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        this.color = color
        typeface = Typeface.create(if (serif) Typeface.SERIF else Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
        textSize = size
    }
    val measured = paint.measureText(text)
    if (measured > width && minimum < size) paint.textSize = max(minimum, size * (width - 2) / measured)
    return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt())
        .setAlignment(if (center) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
        .setIncludePad(true).setLineSpacing(0f, 1.04f)
        .setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
        .build()
}

private fun StaticLayout.drawAt(canvas: Canvas, x: Float, y: Float) {
    canvas.withTranslation(x, y) { this@drawAt.draw(this) }
}

/** 刊头先排文字再定高，头像占位与实际头像栈同宽。所有坐标均使用同一份设计稿。 */
internal class PosterHeading(
    private val config: PosterOptions,
    private val th: PosterColors,
    private val info: PosterHeaderDefaults,
    private val pad: Float,
) {
    private val editorial = config.style == PosterStyle.Editorial
    private val museum = config.style == PosterStyle.Museum
    private val avatars = if (config.showAvatars) info.avatarFiles else emptyList()
    private val extra = info.extraAvatarCount
    private val reserve = when {
        editorial || avatars.isEmpty() -> 0f
        avatars.size == 1 -> 206f
        avatars.size == 2 && extra == 0 -> 344f
        else -> avatarStackWidth(avatars.size, extra, 72f) + 40f
    }
    private val full = POSTER_DESIGN_WIDTH - pad * 2
    private val time = typeset(info.bigTime, full - reserve, if (editorial) 138f else 120f,
        if (config.style == PosterStyle.Polaroid) th.accent else th.paper, bold = true, serif = true,
        center = editorial, minimum = 58f)
    private val title = typeset(info.title, full - reserve, 42f, if (museum) th.accent else th.paper,
        bold = true, center = editorial, minimum = 34f)
    private val roles = if (config.showRoleNames) typeset(info.roleNames.joinToString("  ·  "), full, 26f, th.muted,
        center = editorial) else null
    private val avatarHeight = if (avatars.isEmpty()) 0f else if (editorial) 100f else 186f
    private val start = when {
        editorial -> 112f
        museum -> 106f
        else -> 62f
    }
    private val titleTop = start + (time?.height ?: 0) + (if (editorial) avatarHeight else 0f)
    private val roleTop = max(titleTop + (title?.height ?: 0), start + avatarHeight) + if (roles != null) 12f else 0f
    val height = roleTop + (roles?.height ?: 0) + if (editorial || museum) 68f else 42f

    fun draw(canvas: Canvas, index: Int, count: Int) {
        val w = POSTER_DESIGN_WIDTH
        val fine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = th.line; strokeWidth = 1.5f }
        val strong = Paint(fine).apply { color = th.paper; strokeWidth = 2.5f }
        val caption = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (museum) th.accent else th.muted
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = .13f
        }
        if (editorial) {
            canvas.drawLine(pad, 48f, w - pad, 48f, strong)
            canvas.drawText("GAOCANG ARCHIVE", pad, 78f, caption)
            canvas.drawLine(pad, 94f, w - pad, 94f, fine)
            canvas.drawLine(pad, height - 35f, w - pad, height - 35f, strong)
            canvas.drawLine(pad, height - 27f, w - pad, height - 27f, fine)
        } else if (museum) {
            canvas.drawText("EXHIBITION  /  ARCHIVE", pad, 85f, caption)
            val y = height - 38f
            fine.color = withAlpha(th.accent, 145)
            canvas.drawLine(pad, y, w / 2 - 22f, y, fine)
            canvas.drawLine(w / 2 + 22f, y, w - pad, y, fine)
            canvas.withRotation(45f, w / 2, y) {
                drawRect(w / 2 - 6, y - 6, w / 2 + 6, y + 6, caption)
            }
        }
        if (count > 1) {
            caption.textAlign = Paint.Align.RIGHT
            val y = if (editorial) 78f else if (museum) 85f else 45f
            canvas.drawText("PART %02d / %02d".format(Locale.ROOT, index + 1, count), w - pad, y, caption)
        }
        time?.drawAt(canvas, pad, start)
        title?.drawAt(canvas, pad, titleTop)
        roles?.drawAt(canvas, pad, roleTop)
        if (avatars.isEmpty()) return
        val cy = start + (roleTop - start) / 2
        when {
            editorial -> drawAvatarStack(canvas, avatars, extra, w / 2, titleTop - 50f, 76f, th)
            avatars.size > 2 || extra != 0 -> {
                val stackWidth = avatarStackWidth(avatars.size, extra, 72f)
                drawAvatarStack(canvas, avatars, extra, w - pad - stackWidth / 2, cy, 72f, th)
            }
            museum -> {
                val size = if (avatars.size == 1) 144f else 128f
                avatars.forEachIndexed { i, file ->
                    val x = w - pad - size - 10f - (avatars.lastIndex - i) * (size + 32f)
                    val ring = Paint(fine).apply { style = Paint.Style.STROKE }
                    canvas.drawOval(x - 9f, cy - size / 2 - 9f, x + size + 9f, cy + size / 2 + 9f, ring)
                    drawCircleAvatar(canvas, file, x, cy - size / 2, size, th.accent, 4f)
                }
            }
            else -> {
                val size = if (avatars.size == 1) 134f else 112f
                avatars.forEachIndexed { i, file ->
                    val x = w - pad - size - 30f - (avatars.lastIndex - i) * (size + 40f)
                    drawTiltedMiniPolaroid(canvas, file, x, cy - (size + 38f) / 2, size, 1f,
                        if (i == 0) -5f else 5f, th)
                }
            }
        }
    }
}

internal class PosterFooter(
    val details: String,
    val creditNames: List<String>,
    private val config: PosterOptions,
    private val th: PosterColors,
    private val pad: Float,
) {
    private val width = POSTER_DESIGN_WIDTH - 2 * pad
    private val centeredStyle = config.style != PosterStyle.Editorial
    private val info = typeset(
        details, width, 24f, withAlpha(th.paper, if (th.isDark) 216 else 210),
        bold = true, center = centeredStyle,
    )
    private val namePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = withAlpha(th.paper, if (th.isDark) 216 else 208)
        textSize = 23f
        typeface = Typeface.DEFAULT
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = withAlpha(if (config.style == PosterStyle.Polaroid) th.accent else th.muted, 155)
        textSize = 23f
        typeface = Typeface.DEFAULT
    }
    private val museumHeadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = th.accent
        textSize = 19f
        letterSpacing = 0.18f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    private val polaroidHeadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = th.accent
        textSize = 21f
        letterSpacing = 0.10f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.SERIF
    }
    private val editorialMicroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = th.accent
        textSize = 17f
        letterSpacing = 0.16f
        typeface = Typeface.DEFAULT_BOLD
    }
    private val editorialTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = th.paper
        textSize = 22f
        typeface = Typeface.DEFAULT_BOLD
    }
    private val dotText = "·"
    private val dotPad = 12f
    private val dotWidth = dotPaint.measureText(dotText)
    private val sepWidth = dotWidth + dotPad * 2f
    private val lineStep = 38f
    private val creditMaxWidth = when (config.style) {
        PosterStyle.Editorial -> width * 0.76f
        PosterStyle.Museum -> width * 0.92f
        PosterStyle.Polaroid -> width * 0.90f
    }
    internal val creditLines: List<List<String>> = if (creditNames.isEmpty()) emptyList() else {
        val clipped = creditNames.map { raw ->
            if (namePaint.measureText(raw) <= creditMaxWidth) raw
            else TextUtils.ellipsize(raw, namePaint, creditMaxWidth, TextUtils.TruncateAt.END).toString()
        }
        wrapCreditLines(clipped, creditMaxWidth, sepWidth, namePaint::measureText)
    }

    // 用字体实际 ascent/descent 算视觉高度，确保上下留白与垂直居中严格对齐。
    private val nameAscent = -namePaint.fontMetrics.ascent
    private val nameDescent = namePaint.fontMetrics.descent
    private val namesVisualHeight = if (creditLines.isEmpty()) 0f
        else nameAscent + (creditLines.size - 1) * lineStep + nameDescent

    private val editorialLeftStep = 30f
    private val editorialLeftAscent = -editorialMicroPaint.fontMetrics.ascent
    private val editorialLeftHeight = editorialLeftAscent + editorialLeftStep + editorialTitlePaint.fontMetrics.descent
    private val editorialPadV = 34f

    private val museumHeadTopGap = 20f
    private val museumHeadHeight = -museumHeadPaint.fontMetrics.ascent + museumHeadPaint.fontMetrics.descent
    private val museumBodyGap = 18f

    private val polaroidHeadTopGap = 28f
    private val polaroidHeadHeight = -polaroidHeadPaint.fontMetrics.ascent + polaroidHeadPaint.fontMetrics.descent
    private val polaroidBodyGap = 18f

    private val creditsHeight = if (creditLines.isEmpty()) 0f else when (config.style) {
        PosterStyle.Editorial -> editorialPadV * 2f + max(editorialLeftHeight, namesVisualHeight)
        PosterStyle.Museum -> museumHeadTopGap + museumHeadHeight + museumBodyGap + namesVisualHeight
        PosterStyle.Polaroid -> polaroidHeadTopGap + polaroidHeadHeight + polaroidBodyGap + namesVisualHeight
    }
    private val topGap = when {
        info == null && creditLines.isEmpty() -> 0f
        info == null && config.style == PosterStyle.Museum -> 42f
        else -> 36f
    }
    private val betweenGap = if (info != null && creditLines.isNotEmpty()) 26f else 0f
    private val base = when {
        !config.showWatermark -> when (config.style) {
            PosterStyle.Museum -> 70f
            PosterStyle.Editorial -> if (creditLines.isNotEmpty()) 20f else 54f
            PosterStyle.Polaroid -> 52f
        }
        config.style == PosterStyle.Editorial -> if (creditLines.isNotEmpty()) 130f else 166f
        config.style == PosterStyle.Museum -> if (creditLines.isNotEmpty()) 118f else 128f
        else -> if (creditLines.isNotEmpty()) 112f else 128f
    }
    val height = base + topGap + (info?.height?.toFloat() ?: 0f) + betweenGap + creditsHeight

    fun draw(canvas: Canvas, page: PosterPage) {
        var y = page.bottom + topGap
        info?.let {
            it.drawAt(canvas, pad, y)
            y += it.height + betweenGap
        }
        if (creditLines.isNotEmpty()) drawCredits(canvas, y)
        if (!config.showWatermark) return
        if (config.style == PosterStyle.Editorial) {
            drawEditorialFooter(canvas, POSTER_DESIGN_WIDTH, page.height, pad, 1f, th)
        } else {
            val label = if (config.style == PosterStyle.Museum) "GAOCANG GALLERY  ·  CURATED EDITION" else "—  GAOCANG ARCHIVE  —"
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = th.muted
                textSize = 20f
                letterSpacing = .14f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.SERIF
            }
            canvas.drawText(label, POSTER_DESIGN_WIDTH / 2, page.height - 60f, p)
        }
    }

    private fun drawCredits(canvas: Canvas, top: Float) {
        val centerX = POSTER_DESIGN_WIDTH / 2f
        when (config.style) {
            PosterStyle.Museum -> {
                val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(th.accent, 180)
                    strokeWidth = 2.5f
                    strokeCap = Paint.Cap.ROUND
                }
                canvas.drawLine(centerX - 28f, top, centerX + 28f, top, barPaint)
                val headBaseline = top + museumHeadTopGap - museumHeadPaint.fontMetrics.ascent
                canvas.drawText("ARTISTS  ·  画师鸣谢", centerX, headBaseline, museumHeadPaint)
                val namesFirstBaseline = top + museumHeadTopGap + museumHeadHeight + museumBodyGap + nameAscent
                creditLines.forEachIndexed { idx, line ->
                    drawCreditLine(canvas, line, pad, namesFirstBaseline + idx * lineStep, centered = true, centerX = centerX)
                }
            }
            PosterStyle.Editorial -> {
                val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(th.paper, 195)
                    strokeWidth = 1.5f
                }
                canvas.drawLine(pad, top, POSTER_DESIGN_WIDTH - pad, top, rulePaint)
                // 左右两栏都在两条分割线之间的区域内垂直居中。
                val bandCenterY = top + creditsHeight / 2f
                val leftTop = bandCenterY - editorialLeftHeight / 2f
                canvas.drawText("CREDITS", pad, leftTop + editorialLeftAscent, editorialMicroPaint)
                canvas.drawText("画师鸣谢", pad, leftTop + editorialLeftAscent + editorialLeftStep, editorialTitlePaint)
                val rightX = pad + width * 0.24f
                val rightFirstBaseline = bandCenterY - namesVisualHeight / 2f + nameAscent
                creditLines.forEachIndexed { idx, line ->
                    drawCreditLine(canvas, line, rightX, rightFirstBaseline + idx * lineStep, centered = false, centerX = centerX)
                }
            }
            PosterStyle.Polaroid -> {
                val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = th.line
                    strokeWidth = 1.5f
                    style = Paint.Style.STROKE
                    pathEffect = DashPathEffect(floatArrayOf(9f, 9f), 0f)
                }
                val dashPath = Path().apply {
                    moveTo(pad, top)
                    lineTo(POSTER_DESIGN_WIDTH - pad, top)
                }
                canvas.drawPath(dashPath, dashPaint)
                val headBaseline = top + polaroidHeadTopGap - polaroidHeadPaint.fontMetrics.ascent
                canvas.drawText("Thanks to  ·  画师鸣谢", centerX, headBaseline, polaroidHeadPaint)
                val namesFirstBaseline = top + polaroidHeadTopGap + polaroidHeadHeight + polaroidBodyGap + nameAscent
                creditLines.forEachIndexed { idx, line ->
                    drawCreditLine(canvas, line, pad, namesFirstBaseline + idx * lineStep, centered = true, centerX = centerX)
                }
            }
        }
    }

    private fun drawCreditLine(
        canvas: Canvas,
        line: List<String>,
        leftX: Float,
        baselineY: Float,
        centered: Boolean,
        centerX: Float,
    ) {
        var total = 0f
        for (i in line.indices) {
            if (i > 0) total += sepWidth
            total += namePaint.measureText(line[i])
        }
        var x = if (centered) centerX - total / 2f else leftX
        for (i in line.indices) {
            if (i > 0) {
                x += dotPad
                canvas.drawText(dotText, x, baselineY, dotPaint)
                x += dotWidth + dotPad
            }
            canvas.drawText(line[i], x, baselineY, namePaint)
            x += namePaint.measureText(line[i])
        }
    }
}

internal fun posterDetails(picks: List<PosterPick>, config: PosterOptions): String = buildList {
    if (config.showCount) add("共 ${picks.size} 件")
    if (config.showDates) {
        val dates = picks.mapNotNull { item ->
            item.art.receivedAt?.takeIf { Dates.sortKey(it) != Long.MIN_VALUE }?.trim()?.take(10)?.replace('-', '.')
        }
        val first = dates.minOrNull()
        val last = dates.maxOrNull()
        if (first != null && last != null) add(if (first == last) first else "$first — $last")
    }
}.joinToString("    /    ")

internal fun posterCreditNames(picks: List<PosterPick>, names: VaultNames): List<String> =
    picks.flatMap { it.art.allArtistIds }.distinct().mapNotNull(names::artistName).filter { it.isNotBlank() }

/** 按画师名逐词测宽折行，保证分隔圆点只出现在同行名字之间，绝不悬挂在行尾。 */
internal fun wrapCreditLines(
    names: List<String>,
    maxWidth: Float,
    sepWidth: Float,
    measure: (String) -> Float,
): List<List<String>> {
    if (names.isEmpty()) return emptyList()
    val lines = ArrayList<List<String>>()
    var current = ArrayList<String>()
    var currentWidth = 0f
    for (name in names) {
        val w = measure(name)
        if (current.isEmpty()) {
            current.add(name)
            currentWidth = w
        } else if (currentWidth + sepWidth + w <= maxWidth) {
            current.add(name)
            currentWidth += sepWidth + w
        } else {
            lines.add(current)
            current = arrayListOf(name)
            currentWidth = w
        }
    }
    if (current.isNotEmpty()) lines.add(current)
    return lines
}

/** 由本机堆上限约束单张工作位图。额外保留解码、画布、预览缓存和应用其余页面的空间。 */
internal fun posterHeightLimit(width: Int, heap: Long = Runtime.getRuntime().maxMemory()): Int {
    val budget = min(112L * 1024 * 1024, heap / 3)
    return min(POSTER_MAX_HEIGHT.toLong(), budget / (width * 4L)).toInt()
}

internal suspend fun preparePoster(
    selected: List<PosterPick>, lib: Library, names: VaultNames,
    options: PosterOptions, colors: PosterColors, header: PosterHeaderDefaults,
): PosterPlan = withContext(Dispatchers.Default) {
    require(selected.isNotEmpty()) { "请先选择要收录的稿件" }
    // 正常版本自带宽高。调列数或换模板时，不为全年的每件稿反复访问原图目录。
    val ratios = selected.map { pick ->
        coroutineContext.ensureActive()
        val version = pick.version
        PosterRatio(pick.month, if (version == null) 1f else readAspectHOverW(lib, version))
    }
    val pad = if (options.style == PosterStyle.Museum) 66f else 54f
    val heading = PosterHeading(options, colors, header, pad)
    val layout = PosterLayout(options.columns, options.style, options.fit, options.groupByMonth,
        options.width, heading.height, posterHeightLimit(options.width))
    val details = posterDetails(selected, options)
    val footers = mutableMapOf<List<String>, PosterFooter>()
    fun footer(start: Int, end: Int): PosterFooter {
        val creditNames = if (options.showCredits) posterCreditNames(selected.subList(start, end), names) else emptyList()
        return footers.getOrPut(creditNames) { PosterFooter(details, creditNames, options, colors, pad) }
    }
    val pages = layout.pages(ratios) { start, end ->
        coroutineContext.ensureActive()
        footer(start, end).height
    }
    PosterPlan(lib, options, colors, heading, selected, layout, pages, pages.map { footer(it.start, it.end) })
}

private fun drawMonths(canvas: Canvas, page: PosterPage, layout: PosterLayout, th: PosterColors) {
    val monthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = th.paper
        textSize = 31f
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    val countPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = th.muted
        textSize = 23f
        textAlign = Paint.Align.RIGHT
    }
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = th.line; strokeWidth = 1.5f }
    for (month in page.months) {
        val label = month.key?.let { key ->
            "%02d  %s  /  %04d".format(Locale.ROOT, key % 100, MONTH_EN[key % 100 - 1], key / 100)
        } ?: "日期未记"
        val end = POSTER_DESIGN_WIDTH - layout.pad
        canvas.drawText(label, layout.pad, month.y + 39f, monthPaint)
        canvas.drawText("${month.count} 件", end, month.y + 39f, countPaint)
        canvas.drawLine(layout.pad, month.y + 57f, end, month.y + 57f, line)
    }
}

/** 逐格解码，渲染完成后才交出整页。预览用缩略图，导出按实际画格尺寸从原图降采样。 */
internal suspend fun renderPosterPage(
    plan: PosterPlan,
    pageIndex: Int,
    preview: Boolean,
): PosterRender {
    val options = plan.options
    val page = plan.pages[pageIndex]
    val width = if (preview) posterPreviewWidth(page.height) else options.width
    val scale = width / POSTER_DESIGN_WIDTH
    val layout = plan.layout
    val th = plan.colors
    val height = ceil(page.height * scale).toInt()
    require(height in 1..POSTER_MAX_HEIGHT)
    val out = createBitmap(width, height)
    try {
        val canvas = Canvas(out)
        canvas.drawColor(th.bg)
        drawSubtleGrain(canvas, width, height, if (th.isDark) 7 else 9)
        canvas.scale(scale, scale)
        val polaroid = options.style == PosterStyle.Polaroid
        if (options.style == PosterStyle.Museum) drawMuseumFrame(canvas, POSTER_DESIGN_WIDTH, page.height, 1f, th.accent)
        plan.header.draw(canvas, pageIndex, plan.pages.size)
        drawMonths(canvas, page, layout, th)
        val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (polaroid && !th.isDark) 0xFFFFFDFA.toInt() else th.card
            setShadowLayer(12f, 0f, 6f, if (th.isDark) 0x77000000 else 0x241C1814)
        }
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (options.style == PosterStyle.Museum) withAlpha(th.accent, 75) else th.border
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        val number = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = th.muted
            textSize = 20f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        }
        val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val mat = Paint()
        val path = Path()
        val missing = arrayListOf<Int>()
        var fallback = 0
        for (cell in page.cells) {
            coroutineContext.ensureActive()
            val source = plan.sources[cell.index]
            val card = RectF(cell.x, cell.y, cell.x + cell.width, cell.y + cell.height)
            val target = RectF(card.left + layout.frame, card.top + layout.frame, card.right - layout.frame, card.bottom - layout.chin)
            val reqW = ceil(target.width() * scale).toInt()
            val reqH = ceil(target.height() * scale).toInt()
            val whole = options.fit == PosterFit.Whole
            val bitmap = source.version?.let { ver ->
                fun original() = plan.lib.blob(ver)?.let { decodeSampledBitmap(it, reqW, reqH, whole) }
                fun thumbnail() = decodeSampledBitmap(plan.lib.thumb(ver), reqW, reqH, whole)
                if (preview) thumbnail() ?: original() else original() ?: thumbnail()?.also { fallback++ }
            }
            try {
                val radius = if (polaroid) 5f else 9f
                canvas.drawRoundRect(card, radius, radius, frame)
                canvas.withSave {
                    if (polaroid) canvas.clipRect(target) else {
                        path.reset()
                        path.addRoundRect(target, radius, radius, Path.Direction.CW)
                        canvas.clipPath(path)
                    }
                    mat.color = when (options.mat) {
                        PosterMat.Paper -> if (polaroid) th.bg else th.card
                        PosterMat.Light -> 0xFFF7F6F3.toInt()
                        PosterMat.Dark -> 0xFF252628.toInt()
                    }
                    canvas.drawRect(target, mat)
                    if (bitmap == null) {
                        missing += cell.index + 1
                        val label = Paint(number).apply {
                            textAlign = Paint.Align.CENTER
                            textSize = 23f
                            color = if (options.mat == PosterMat.Dark) 0xFFFFFFFF.toInt() else th.muted
                        }
                        canvas.drawText("第 ${cell.index + 1} 件不可用", target.centerX(), target.centerY(), label)
                    } else {
                        drawFitted(canvas, bitmap, target, imagePaint, whole)
                    }
                }
                if (polaroid) {
                    canvas.drawRect(target, border)
                    canvas.drawText("No.%02d".format(Locale.ROOT, cell.index + 1), target.right, card.bottom - 15f, number)
                } else canvas.drawRoundRect(card, radius, radius, border)
            } finally {
                bitmap?.recycle()
            }
        }
        coroutineContext.ensureActive()
        plan.footers[pageIndex].draw(canvas, page)
        return PosterRender(out, fallback, missing)
    } catch (failure: Throwable) {
        out.recycle()
        throw failure
    }
}

private fun readAspectHOverW(lib: Library, ver: Ver): Float {
    if (ver.w > 0 && ver.h > 0) return ver.h.toFloat() / ver.w
    val file = lib.thumb(ver).takeIf { it.isFile } ?: lib.blob(ver) ?: return 1f
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, opts)
    return if (opts.outWidth > 0 && opts.outHeight > 0) opts.outHeight.toFloat() / opts.outWidth else 1f
}

private fun decodeSampledBitmap(file: File, reqW: Int, reqH: Int, whole: Boolean = false): Bitmap? {
    return try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            val sx = reqW.toDouble() / w
            val sy = reqH.toDouble() / h
            val scale = minOf(1.0, if (whole) min(sx, sy) else max(sx, sy), sqrt(6_000_000.0 / w / h))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSize(max(1, ceil(w * scale).toInt()), max(1, ceil(h * scale).toInt()))
        }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

private fun drawFitted(canvas: Canvas, bitmap: Bitmap, dst: RectF, paint: Paint, whole: Boolean) {
    val sx = dst.width() / bitmap.width
    val sy = dst.height() / bitmap.height
    val scale = if (whole) min(sx, sy) else max(sx, sy)
    val matrix = Matrix().apply {
        setScale(scale, scale)
        postTranslate(dst.centerX() - bitmap.width * scale / 2, dst.centerY() - bitmap.height * scale / 2)
    }
    canvas.drawBitmap(bitmap, matrix, paint)
}

private fun drawCenterCrop(canvas: Canvas, bmp: Bitmap, dst: RectF, paint: Paint) =
    drawFitted(canvas, bmp, dst, paint, whole = false)

// 刊头按 1080 设计，头像至少为最宽导出保留足够的像素。
private fun decodePosterAvatar(file: File, size: Float): Bitmap? {
    val pixels = (size * POSTER_EXPORT_WIDTH / POSTER_DESIGN_WIDTH).roundToInt().coerceAtLeast(64)
    return decodeSampledBitmap(file, pixels, pixels)
}

private fun drawCircleAvatar(
    canvas: Canvas,
    file: File,
    x: Float,
    y: Float,
    size: Float,
    borderColor: Int,
    borderWidth: Float,
) {
    val bmp = decodePosterAvatar(file, size) ?: return
    val rect = RectF(x, y, x + size, y + size)
    try {
        canvas.withClip(Path().apply { addOval(rect, Path.Direction.CW) }) {
            drawCenterCrop(canvas, bmp, rect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        }
    } finally {
        bmp.recycle()
    }
    val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = borderColor
        style = Paint.Style.STROKE
        strokeWidth = borderWidth
    }
    canvas.drawOval(rect, bp)
}

private fun drawMuseumFrame(canvas: Canvas, w: Float, h: Float, scale: Float, accentColor: Int) {
    val m = 28f * scale
    val pThin = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = withAlpha(accentColor, 110)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * scale
    }
    canvas.drawRect(m, m, w - m, h - m, pThin)

    val cLen = 26f * scale
    val pCorner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = withAlpha(accentColor, 235)
        strokeWidth = 4f * scale
    }
    val corners = arrayOf(
        floatArrayOf(m, m, 1f, 1f),
        floatArrayOf(w - m, m, -1f, 1f),
        floatArrayOf(m, h - m, 1f, -1f),
        floatArrayOf(w - m, h - m, -1f, -1f),
    )
    for (c in corners) {
        canvas.drawLine(c[0], c[1], c[0] + c[2] * cLen, c[1], pCorner)
        canvas.drawLine(c[0], c[1], c[0], c[1] + c[3] * cLen, pCorner)
    }
}

private fun drawEditorialFooter(
    canvas: Canvas,
    w: Float,
    h: Float,
    pad: Float,
    scale: Float,
    th: PosterColors,
) {
    val fy = h - 108f * scale
    val pLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = th.line
        strokeWidth = 1.5f * scale
    }
    canvas.drawLine(pad, fy - 22f * scale, w - pad, fy - 22f * scale, pLine)

    val pMicro = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = th.muted
        textSize = 18f * scale
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        letterSpacing = 0.14f
    }
    canvas.drawText("CURATED WITH GAOCANG", pad, fy + 10f * scale, pMicro)

    val pBrand = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = th.paper
        textSize = 22f * scale
    }
    canvas.drawText("稿仓 · 个人收藏画册", pad, fy + 44f * scale, pBrand)

    // 右下角纯矢量复古条形码
    val barW = 166f * scale
    val barH = 52f * scale
    val barX = w - pad - barW
    val barY = fy - 4f * scale
    val pattern = intArrayOf(2, 1, 3, 1, 1, 2, 1, 3, 2, 1, 1, 2, 3, 1, 2, 1, 1, 3, 1, 2, 1, 2)
    val totalUnits = pattern.sum() + pattern.size
    val unit = barW / totalUnits
    val pBar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(th.paper, 195) }
    var cx = barX
    for (i in pattern.indices) {
        val bw = max(1.5f, pattern[i] * unit)
        canvas.drawRect(cx, barY, cx + bw, barY + barH, pBar)
        cx += (pattern[i] + if (i % 3 == 0) 1.2f else 0.9f) * unit
    }
}

private fun avatarStackWidth(shownCount: Int, extraCount: Int, size: Float): Float {
    val totalNodes = shownCount + if (extraCount > 0) 1 else 0
    if (totalNodes <= 0) return 0f
    // 双人圆形头像并排留缝、不互相遮挡；3 人及以上使用紧凑重叠头像栈
    val step = if (totalNodes == 2) size * 1.18f else size * 0.72f
    return size + (totalNodes - 1) * step
}

/** 绘制 2 人并排无遮挡圆形头像，或 3~5 人重叠圆形头像栈（超 5 人末尾补 +N 圆形徽章） */
private fun drawAvatarStack(
    canvas: Canvas,
    files: List<File>,
    extraCount: Int,
    centerX: Float,
    centerY: Float,
    size: Float,
    th: PosterColors,
) {
    val totalNodes = files.size + if (extraCount > 0) 1 else 0
    val totalW = avatarStackWidth(files.size, extraCount, size)
    val step = if (totalNodes == 2) size * 1.18f else size * 0.72f
    var left = centerX - totalW / 2f
    val top = centerY - size / 2f
    val ringW = size * 0.065f

    for (f in files) {
        // 先画一圈背景色隔离环，让重叠边界清晰干净
        val bgRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = th.bg }
        canvas.drawOval(RectF(left - ringW, top - ringW, left + size + ringW, top + size + ringW), bgRing)
        drawCircleAvatar(canvas, f, left, top, size, th.accent, ringW * 0.75f)
        left += step
    }

    if (extraCount > 0) {
        val bgRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = th.bg }
        canvas.drawOval(RectF(left - ringW, top - ringW, left + size + ringW, top + size + ringW), bgRing)
        val circleRect = RectF(left, top, left + size, top + size)
        canvas.drawOval(circleRect, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = th.card })
        canvas.drawOval(
            circleRect,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = th.accent
                style = Paint.Style.STROKE
                strokeWidth = ringW * 0.75f
            },
        )
        val pPlus = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = th.accent
            textSize = size * 0.36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val fm = pPlus.fontMetrics
        val textY = centerY - (fm.ascent + fm.descent) / 2f
        canvas.drawText("+$extraCount", left + size / 2f, textY, pPlus)
    }
}

private fun drawTiltedMiniPolaroid(
    canvas: Canvas,
    file: File,
    x: Float,
    y: Float,
    imgSize: Float,
    scale: Float,
    angleDeg: Float,
    palette: PosterColors,
) {
    val b = 10f * scale
    val chin = 28f * scale
    val pw = imgSize + b * 2f
    val ph = imgSize + b + chin
    canvas.withRotation(angleDeg, x + pw / 2f, y + ph / 2f) {
        val pFrame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (palette.isDark) palette.card else 0xFFFFFDFA.toInt()
            setShadowLayer(14f * scale, 0f, 8f * scale, 0x331E1812)
        }
        canvas.drawRoundRect(RectF(x, y, x + pw, y + ph), 5f * scale, 5f * scale, pFrame)

        val imgRect = RectF(x + b, y + b, x + b + imgSize, y + b + imgSize)
        val bmp = decodePosterAvatar(file, imgSize)
        if (bmp != null) {
            try {
                canvas.withClip(imgRect) {
                    drawCenterCrop(canvas, bmp, imgRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                }
            } finally {
                bmp.recycle()
            }
        }
    }

    // 顶部斜贴一截半透明和纸胶带（角度与拍立得对称反向）
    val tw = (imgSize * 0.44f).coerceAtLeast(44f * scale)
    val th = 19f * scale
    val tx = x + pw / 2f - tw / 2f
    val ty = y - 6f * scale
    canvas.withRotation(if (angleDeg < 0f) 6f else -6f, tx + tw / 2f, ty + th / 2f) {
        drawRect(tx, ty, tx + tw, ty + th, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(palette.accent, if (palette.isDark) 92 else 72)
        })
    }
}

private fun drawSubtleGrain(canvas: Canvas, w: Int, h: Int, maxAlpha: Int) {
    val tileSize = 128
    val tile = createBitmap(tileSize, tileSize)
    val rng = Random(2026)
    val pixels = IntArray(tileSize * tileSize)
    for (i in pixels.indices) {
        val v = rng.nextInt(256)
        val a = rng.nextInt(maxAlpha + 1)
        pixels[i] = (a shl 24) or (v shl 16) or (v shl 8) or v
    }
    tile.setPixels(pixels, 0, tileSize, 0, 0, tileSize, tileSize)
    val p = Paint()
    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            canvas.drawBitmap(tile, x.toFloat(), y.toFloat(), p)
            x += tileSize
        }
        y += tileSize
    }
    tile.recycle()
}

private fun withAlpha(argb: Int, alpha: Int): Int =
    (argb and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)

/** 将生成的海报保存到系统公共相册 Pictures/GaoCang/，返回可供系统分享的 MediaStore Uri */
suspend fun savePosterToGallery(
    ctx: Context,
    bitmap: Bitmap,
    batchStamp: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")),
    pageSuffix: String = "",
): Uri = withContext(Dispatchers.IO) {
    val name = "GaoCang_poster_${batchStamp}${pageSuffix}.jpg"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/GaoCang")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val resolver = ctx.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("无法在相册创建图片")
    try {
        resolver.openOutputStream(uri)?.use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 96, out)) {
                throw IOException("海报编码失败")
            }
        } ?: throw IOException("无法写入系统相册")
        coroutineContext.ensureActive()
        val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        if (resolver.update(uri, done, null, null) != 1) throw IOException("相册写入未完成")
        uri
    } catch (error: Throwable) {
        runCatching { resolver.delete(uri, null, null) }
        throw error
    }
}
