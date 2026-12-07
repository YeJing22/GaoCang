package com.yejing.artvault

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Random
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.roundToInt

/** 单张海报最多收录的槽位数（防止超长图 OOM 或被社交平台过度压缩） */
const val POSTER_MAX_SLOTS = 60

/** 最多支持连续生成的系列海报张数 */
const val POSTER_MAX_PAGES = 4

/** 系列海报总槽位上限（4 张 × 60 件 = 240 件） */
const val POSTER_MAX_TOTAL_SLOTS = POSTER_MAX_SLOTS * POSTER_MAX_PAGES

/** 将稿件列表按最多 4 页、每页最多 60 件自动均分（避免尾页只剩零星几张） */
fun splitPosterPages(arts: List<Art>): List<List<Art>> {
    val capped = arts.take(POSTER_MAX_TOTAL_SLOTS)
    if (capped.isEmpty()) return emptyList()
    val pageCount = ((capped.size + POSTER_MAX_SLOTS - 1) / POSTER_MAX_SLOTS).coerceIn(1, POSTER_MAX_PAGES)
    val base = capped.size / pageCount
    val rem = capped.size % pageCount
    val pages = ArrayList<List<Art>>(pageCount)
    var offset = 0
    for (p in 0 until pageCount) {
        val len = base + if (p < rem) 1 else 0
        pages += capped.subList(offset, offset + len)
        offset += len
    }
    return pages
}

/** 高清输出宽度（px） */
const val POSTER_EXPORT_WIDTH = 1080

/** 预览输出宽度（px） */
const val POSTER_PREVIEW_WIDTH = 540

/** 总高度硬安全线（避免触及部分机型 GPU 纹理 16384px 上限） */
private const val POSTER_MAX_HEIGHT = 15800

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

data class PosterConfig(
    val style: PosterStyle = PosterStyle.Editorial,
    val columns: Int = 2,
    val theme: PosterTheme = PosterTheme.FollowApp,
    val colors: PosterColors = resolvePosterColors(PosterTheme.WarmPaper, ThemePreset.WarmPaper.palette),
    val groupByMonth: Boolean = false,
    val showWatermark: Boolean = true,
    val showAvatars: Boolean = true,
    val showRoleNames: Boolean = false,
    val bigTime: String = "",
    val title: String = "稿件合集",
    val avatarFiles: List<File> = emptyList(),
    val extraAvatarCount: Int = 0,
    val roleNames: List<String> = emptyList(),
    val pageIndex: Int = 1,
    val pageCount: Int = 1,
    val startItemNumber: Int = 1,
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
): PosterHeaderDefaults {
    val capped = arts.take(POSTER_MAX_TOTAL_SLOTS)

    // 统计全部出场角色频次；若筛选指定了角色则优先排在最前
    val roleFreq = LinkedHashMap<String, Int>()
    for (a in capped) {
        for (rid in a.roleIds) {
            roleFreq[rid] = (roleFreq[rid] ?: 0) + 1
        }
    }
    val orderedRoleIds = buildList {
        filter.roleIds.forEach { if (it !in this) add(it) }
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
    val allAvatars = resolvedRoles.mapNotNull { r -> tax.avatarFile(r)?.takeIf { it.isFile } }
    val shownAvatars = allAvatars.take(5)
    val extraAvatarCount = (allAvatars.size - shownAvatars.size).coerceAtLeast(0)
    val roleNames = resolvedRoles.map { it.name }.filter { it.isNotBlank() }.distinct()

    val parsedDates = capped.mapNotNull { Dates.parse(it.receivedAt) }.sorted()
    val firstD = parsedDates.firstOrNull()
    val lastD = parsedDates.lastOrNull()
    val sameMonth = firstD != null && lastD != null &&
        firstD.year == lastD.year && firstD.monthValue == lastD.monthValue
    val sameYear = firstD != null && lastD != null && firstD.year == lastD.year

    val bigTime = when {
        sameMonth -> "%04d.%02d".format(firstD.year, firstD.monthValue)
        sameYear -> "%04d".format(firstD.year)
        firstD != null && lastD != null -> "${firstD.year}–${lastD.year}"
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

private data class PosterItem(
    val art: Art,
    val file: File,
    val aspectHOverW: Float,
    val monthKey: String,
    val monthTitle: String,
)

private data class PlacedTile(
    val index: Int,
    val item: PosterItem,
    val rect: RectF,
    val imgRect: RectF,
)

private data class MonthBanner(
    val title: String,
    val countText: String,
    val y: Float,
)

/**
 * 后台离屏 Canvas 渲染 3 套高海报感瀑布流长图（独立杂志 / 拍立得 / 美术馆）。
 * 强制只画每个槽位的主图，无标题/金额/角标；逐张降采样解码并立即 recycle，避免 OOM。
 */
suspend fun renderPosterBitmap(
    arts: List<Art>,
    lib: Library,
    config: PosterConfig,
    outputWidth: Int = POSTER_EXPORT_WIDTH,
    onProgress: ((done: Int, total: Int) -> Unit)? = null,
): Bitmap? = withContext(Dispatchers.Default) {
    val capped = arts.take(POSTER_MAX_TOTAL_SLOTS)
    if (capped.isEmpty()) return@withContext null

    val scale = outputWidth / 1080f
    val maxH = (POSTER_MAX_HEIGHT * scale).roundToInt().coerceAtLeast(1200)
    val cols = config.columns.coerceIn(2, 4)
    val pad = when (config.style) {
        PosterStyle.Museum -> 66f * scale
        else -> 54f * scale
    }
    val gap = when (config.style) {
        PosterStyle.Polaroid -> 26f * scale
        else -> 24f * scale
    }
    val colW = (outputWidth - pad * 2f - gap * (cols - 1)) / cols

    val items = ArrayList<PosterItem>(capped.size)
    for (art in capped) {
        coroutineContext.ensureActive()
        val v = art.primary ?: continue
        val file = lib.thumb(v).takeIf { it.isFile } ?: lib.blob(v)?.takeIf { it.isFile } ?: continue
        val ratio = readAspectHOverW(file, v)
        val dt = Dates.parse(art.receivedAt)
        val mKey = dt?.let { "%04d-%02d".format(it.year, it.monthValue) } ?: "unknown"
        val mTitle = dt?.let { "%02d %s · %04d".format(it.monthValue, MONTH_EN[it.monthValue - 1], it.year) } ?: "日期未知"
        items += PosterItem(
            art = art,
            file = file,
            aspectHOverW = ratio.coerceIn(0.55f, 2.0f),
            monthKey = mKey,
            monthTitle = mTitle,
        )
    }
    if (items.isEmpty()) return@withContext null

    val activeAvatars = if (config.showAvatars) config.avatarFiles.filter { it.isFile } else emptyList()
    val hasAvatars = activeAvatars.isNotEmpty()
    val roleNameLine = if (config.showRoleNames && config.roleNames.isNotEmpty()) {
        val shown = config.roleNames.take(5).joinToString(" · ")
        if (config.roleNames.size > 5) "$shown 等" else shown
    } else ""
    val hasRoleNameLine = roleNameLine.isNotEmpty()

    val headerH = when (config.style) {
        PosterStyle.Editorial -> {
            var h = 110f * scale // top masthead bar
            if (config.bigTime.isNotBlank()) h += 164f * scale
            if (hasAvatars || config.title.isNotBlank()) {
                h += if (activeAvatars.size >= 2) 156f * scale else 96f * scale
            }
            if (hasRoleNameLine) h += 42f * scale
            h + 64f * scale
        }
        PosterStyle.Polaroid -> {
            var h = 290f * scale
            if (hasRoleNameLine) h += 42f * scale
            h
        }
        PosterStyle.Museum -> {
            var h = 344f * scale
            if (hasRoleNameLine) h += 42f * scale
            h
        }
    }

    val monthBannerH = 78f * scale
    val footerH = if (config.showWatermark) {
        when (config.style) {
            PosterStyle.Editorial -> 166f * scale
            PosterStyle.Museum -> 160f * scale
            PosterStyle.Polaroid -> 136f * scale
        }
    } else {
        when (config.style) {
            PosterStyle.Museum -> 76f * scale
            else -> 58f * scale
        }
    }

    val polaroidSide = 14f * scale
    val polaroidChin = 46f * scale
    val placements = ArrayList<PlacedTile>(items.size)
    val banners = ArrayList<MonthBanner>()
    var curY = headerH
    var globalIdx = 0

    fun layoutMasonry(chunk: List<PosterItem>, startY: Float): Float {
        val colY = FloatArray(cols) { startY }
        for (item in chunk) {
            var bestCol = 0
            for (c in 1 until cols) {
                if (colY[c] < colY[bestCol]) bestCol = c
            }
            val x = pad + bestCol * (colW + gap)
            val y = colY[bestCol]
            if (config.style == PosterStyle.Polaroid) {
                val imgW = (colW - polaroidSide * 2f).coerceAtLeast(24f)
                val imgH = imgW * item.aspectHOverW
                val cardH = polaroidSide + imgH + polaroidChin
                if (y + cardH + footerH > maxH) continue
                val cardRect = RectF(x, y, x + colW, y + cardH)
                val imgRect = RectF(x + polaroidSide, y + polaroidSide, x + polaroidSide + imgW, y + polaroidSide + imgH)
                placements += PlacedTile(globalIdx++, item, cardRect, imgRect)
                colY[bestCol] = y + cardH + gap
            } else {
                val h = colW * item.aspectHOverW
                if (y + h + footerH > maxH) continue
                val rect = RectF(x, y, x + colW, y + h)
                placements += PlacedTile(globalIdx++, item, rect, rect)
                colY[bestCol] = y + h + gap
            }
        }
        val deepest = colY.maxOrNull() ?: startY
        return if (deepest > startY) deepest - gap else startY
    }

    if (config.groupByMonth) {
        var i = 0
        while (i < items.size) {
            val key = items[i].monthKey
            var j = i
            while (j < items.size && items[j].monthKey == key) j++
            val group = items.subList(i, j)
            if (curY + monthBannerH + colW * 0.6f + footerH > maxH) break
            banners += MonthBanner(items[i].monthTitle, "${group.size} 件", curY)
            curY += monthBannerH
            curY = layoutMasonry(group, curY) + 32f * scale
            i = j
        }
        if (banners.isNotEmpty()) curY -= 32f * scale
    } else {
        curY = layoutMasonry(items, curY)
    }

    val totalH = (curY + footerH).roundToInt().coerceIn((420 * scale).roundToInt(), maxH)

    val out = Bitmap.createBitmap(outputWidth, totalH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val th = config.colors
    canvas.drawColor(th.bg)

    // 铺一层极克制的纸张/胶片微颗粒（消除平涂数码感）
    drawSubtleGrain(canvas, outputWidth, totalH, if (th.isDark) 7 else 9)

    // 外框装饰（美术馆模板独有）
    if (config.style == PosterStyle.Museum) {
        drawMuseumFrame(canvas, outputWidth.toFloat(), totalH.toFloat(), scale, th.accent)
    }

    // 绘制各模板专属刊头
    when (config.style) {
        PosterStyle.Editorial -> drawEditorialHeader(
            canvas, outputWidth.toFloat(), pad, headerH, scale, th,
            config.bigTime, config.title, activeAvatars, config.extraAvatarCount, roleNameLine,
            config.pageIndex, config.pageCount,
        )
        PosterStyle.Polaroid -> drawPolaroidHeader(
            canvas, outputWidth.toFloat(), pad, scale, th,
            config.bigTime, config.title, activeAvatars, config.extraAvatarCount, roleNameLine,
        )
        PosterStyle.Museum -> drawMuseumHeader(
            canvas, outputWidth.toFloat(), pad, headerH, scale, th,
            config.bigTime, config.title, activeAvatars, config.extraAvatarCount, roleNameLine,
            config.pageIndex, config.pageCount,
        )
    }

    // 月份分隔标头
    if (banners.isNotEmpty()) {
        val pMonth = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = th.paper
            textSize = 30f * scale
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val pCnt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = th.muted
            textSize = 22f * scale
        }
        val pRule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = th.line
            strokeWidth = 1.5f * scale
        }
        for (b in banners) {
            val baseY = b.y + 40f * scale
            canvas.drawText(b.title, pad, baseY, pMonth)
            val mw = pMonth.measureText(b.title)
            canvas.drawText(b.countText, pad + mw + 16f * scale, baseY - 1f * scale, pCnt)
            canvas.drawLine(pad, b.y + 58f * scale, outputWidth - pad, b.y + 58f * scale, pRule)
        }
    }

    // 逐格绘制瀑布流主图（画完即 recycle，零 OOM）
    val cornerR = when (config.style) {
        PosterStyle.Editorial -> 9f * scale
        PosterStyle.Polaroid -> 5f * scale
        PosterStyle.Museum -> 11f * scale
    }
    val pShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (config.style == PosterStyle.Polaroid) 0xFFFFFDFA.toInt() else th.card
        val shadowCol = if (th.isDark) 0x80000000.toInt() else 0x261C1814
        setShadowLayer(14f * scale, 0f, 7f * scale, shadowCol)
    }
    val pCardBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = th.card }
    val pBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = when (config.style) {
            PosterStyle.Editorial -> if (th.isDark) 0x26FFFFFF else 0xB3FFFFFF.toInt()
            PosterStyle.Polaroid -> 0x16000000
            PosterStyle.Museum -> withAlpha(th.accent, 72)
        }
        style = Paint.Style.STROKE
        strokeWidth = 2f * scale
    }
    val pImg = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val pPolNum = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFA59C90.toInt()
        textSize = 18f * scale
        typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        textAlign = Paint.Align.RIGHT
    }
    val path = Path()
    val totalTiles = placements.size

    for ((idx, tile) in placements.withIndex()) {
        coroutineContext.ensureActive()
        val cardRect = tile.rect
        val imgRect = tile.imgRect
        val tw = imgRect.width().roundToInt().coerceAtLeast(1)
        val thPx = imgRect.height().roundToInt().coerceAtLeast(1)
        val bmp = decodeSampledBitmap(tile.item.file, tw, thPx)

        // 先画带柔影的卡片底板
        canvas.drawRoundRect(cardRect, cornerR, cornerR, pShadow)

        // 再裁剪并画主图
        val save = canvas.save()
        path.reset()
        if (config.style == PosterStyle.Polaroid) {
            path.addRect(imgRect, Path.Direction.CW)
        } else {
            path.addRoundRect(imgRect, cornerR, cornerR, Path.Direction.CW)
        }
        canvas.clipPath(path)
        canvas.drawRect(imgRect, pCardBg)
        if (bmp != null) {
            drawCenterCrop(canvas, bmp, imgRect, pImg)
            bmp.recycle()
        }
        canvas.restoreToCount(save)

        if (config.style == PosterStyle.Polaroid) {
            canvas.drawRect(imgRect, pBorder)
            val num = "No.%02d".format(config.startItemNumber + tile.index)
            canvas.drawText(num, cardRect.right - polaroidSide, cardRect.bottom - 15f * scale, pPolNum)
        } else {
            canvas.drawRoundRect(cardRect, cornerR, cornerR, pBorder)
        }
        onProgress?.invoke(idx + 1, totalTiles)
    }

    // 页脚落款
    if (config.showWatermark) {
        when (config.style) {
            PosterStyle.Editorial -> drawEditorialFooter(canvas, outputWidth.toFloat(), totalH.toFloat(), pad, scale, th)
            PosterStyle.Polaroid -> {
                val pFoot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = th.muted
                    textSize = 20f * scale
                    typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
                    letterSpacing = 0.16f
                    textAlign = Paint.Align.CENTER
                }
                val footTxt = if (config.pageCount > 1) {
                    "—  GAOCANG ARCHIVE  ·  %02d / %02d  —".format(config.pageIndex, config.pageCount)
                } else {
                    "—  GAOCANG ARCHIVE  —"
                }
                canvas.drawText(footTxt, outputWidth / 2f, totalH - 54f * scale, pFoot)
            }
            PosterStyle.Museum -> {
                val fy = totalH - 92f * scale
                val pRule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(th.accent, 110)
                    strokeWidth = 1.5f * scale
                }
                canvas.drawLine(pad, fy - 18f * scale, outputWidth - pad, fy - 18f * scale, pRule)
                val pFoot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = th.muted
                    textSize = 19f * scale
                    typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
                    letterSpacing = 0.18f
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("GAOCANG GALLERY · CURATED EDITION", outputWidth / 2f, fy + 16f * scale, pFoot)
            }
        }
    }

    out
}

private fun drawEditorialHeader(
    canvas: Canvas,
    w: Float,
    pad: Float,
    headerH: Float,
    scale: Float,
    th: PosterColors,
    bigTime: String,
    title: String,
    avatars: List<File>,
    extraAvatars: Int,
    roleNameLine: String,
    pageIndex: Int,
    pageCount: Int,
) {
    // 顶部双细线杂志刊头栏
    val pTopLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = withAlpha(th.paper, 210)
        strokeWidth = 2.5f * scale
    }
    val pHairLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = th.line
        strokeWidth = 1.5f * scale
    }
    canvas.drawLine(pad, 48f * scale, w - pad, 48f * scale, pTopLine)

    val pMicro = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = th.muted
        textSize = 18f * scale
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        letterSpacing = 0.16f
    }
    canvas.drawText("GAOCANG ARCHIVE", pad, 76f * scale, pMicro)
    val rightMicro = Paint(pMicro).apply { textAlign = Paint.Align.RIGHT }
    val rightTag = if (pageCount > 1) "PART %02d / %02d".format(pageIndex, pageCount) else "COLLECTION"
    canvas.drawText(rightTag, w - pad, 76f * scale, rightMicro)
    canvas.drawLine(pad, 92f * scale, w - pad, 92f * scale, pHairLine)

    var cy = 104f * scale
    if (bigTime.isNotBlank()) {
        val pYear = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = th.paper
            textSize = 148f * scale
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val fitText = ellipsize(bigTime, pYear, w - pad * 2f)
        canvas.drawText(fitText, w / 2f, cy + 132f * scale, pYear)
        cy += 164f * scale
    }

    val pTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = th.paper
        textSize = 40f * scale
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    if (avatars.size == 1 && title.isNotBlank()) {
        // 单角色：头像 + 标题并排居中
        val avSize = 72f * scale
        val gap = 20f * scale
        val maxTw = w - pad * 2f - avSize - gap
        val tStr = ellipsize(title, pTitle, maxTw)
        val tw = pTitle.measureText(tStr)
        val startX = (w - (avSize + gap + tw)) / 2f
        drawCircleAvatar(canvas, avatars.first(), startX, cy + 6f * scale, avSize, th.accent, 4f * scale)
        canvas.drawText(tStr, startX + avSize + gap, cy + 56f * scale, pTitle)
        cy += 96f * scale
    } else {
        // 多角色头像栈 或 纯标题：上下居中叠排
        if (avatars.isNotEmpty()) {
            val avSize = 74f * scale
            drawAvatarStack(canvas, avatars, extraAvatars, w / 2f, cy + avSize / 2f + 4f * scale, avSize, th)
            cy += avSize + 24f * scale
        }
        if (title.isNotBlank()) {
            pTitle.textAlign = Paint.Align.CENTER
            canvas.drawText(ellipsize(title, pTitle, w - pad * 2f), w / 2f, cy + 40f * scale, pTitle)
            cy += 60f * scale
        }
    }

    if (roleNameLine.isNotEmpty()) {
        val pRoles = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = th.muted
            textSize = 22f * scale
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(ellipsize(roleNameLine, pRoles, w - pad * 2f), w / 2f, cy + 28f * scale, pRoles)
    }

    // 底部双线收口
    canvas.drawLine(pad, headerH - 34f * scale, w - pad, headerH - 34f * scale, pTopLine)
    canvas.drawLine(pad, headerH - 26f * scale, w - pad, headerH - 26f * scale, pHairLine)
}

private fun drawPolaroidHeader(
    canvas: Canvas,
    w: Float,
    pad: Float,
    scale: Float,
    th: PosterColors,
    bigTime: String,
    title: String,
    avatars: List<File>,
    extraAvatars: Int,
    roleNameLine: String,
) {
    val rightReserve = when {
        avatars.isEmpty() -> 0f
        avatars.size == 1 -> 210f * scale
        avatars.size == 2 && extraAvatars == 0 -> 320f * scale
        else -> 280f * scale
    }
    val maxLeftW = (w - pad * 2f - rightReserve).coerceAtLeast(200f * scale)

    var cy = 62f * scale
    if (bigTime.isNotBlank()) {
        val pYear = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = th.accent
            textSize = 116f * scale
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        canvas.drawText(ellipsize(bigTime, pYear, maxLeftW), pad, cy + 96f * scale, pYear)
        cy += 126f * scale
    }
    if (title.isNotBlank()) {
        val pTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = th.paper
            textSize = 38f * scale
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(ellipsize(title, pTitle, maxLeftW), pad + 4f * scale, cy + 40f * scale, pTitle)
        cy += 56f * scale
    }
    if (roleNameLine.isNotEmpty()) {
        val pRoles = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = th.muted
            textSize = 22f * scale
        }
        canvas.drawText(ellipsize(roleNameLine, pRoles, maxLeftW), pad + 4f * scale, cy + 26f * scale, pRoles)
    }

    // 右上角：1人单枚倾斜拍立得；2人对称微倾双拍立得（左右可选）；3人起退出拍立得改为圆形头像栈
    if (avatars.size == 1) {
        drawTiltedMiniPolaroid(canvas, avatars.first(), w - pad - 156f * scale, 56f * scale, 140f * scale, scale, angleDeg = -5f)
    } else if (avatars.size == 2 && extraAvatars == 0) {
        val imgS = 112f * scale
        val b = 10f * scale
        val pw = imgS + b * 2f
        val rightX = w - pad - pw - 8f * scale
        val leftX = rightX - pw - 14f * scale
        drawTiltedMiniPolaroid(canvas, avatars[0], leftX, 68f * scale, imgS, scale, angleDeg = -6.5f)
        drawTiltedMiniPolaroid(canvas, avatars[1], rightX, 62f * scale, imgS, scale, angleDeg = 6.5f)
    } else if (avatars.size >= 2) {
        val avSize = 72f * scale
        val stackW = avatarStackWidth(avatars.size, extraAvatars, avSize)
        drawAvatarStack(canvas, avatars, extraAvatars, w - pad - stackW / 2f, 148f * scale, avSize, th)
    }
}

private fun drawMuseumHeader(
    canvas: Canvas,
    w: Float,
    pad: Float,
    headerH: Float,
    scale: Float,
    th: PosterColors,
    bigTime: String,
    title: String,
    avatars: List<File>,
    extraAvatars: Int,
    roleNameLine: String,
    pageIndex: Int,
    pageCount: Int,
) {
    val pMicro = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = th.accent
        textSize = 18f * scale
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        letterSpacing = 0.18f
    }
    val microTag = if (pageCount > 1) "EXHIBITION / PART %02d OF %02d".format(pageIndex, pageCount) else "EXHIBITION / ARCHIVE"
    canvas.drawText(microTag, pad, 88f * scale, pMicro)

    val rightReserve = when {
        avatars.isEmpty() -> 0f
        avatars.size == 1 -> 186f * scale
        avatars.size == 2 && extraAvatars == 0 -> 332f * scale
        else -> 280f * scale
    }
    val maxLeftW = (w - pad * 2f - rightReserve).coerceAtLeast(200f * scale)

    var cy = 104f * scale
    if (bigTime.isNotBlank()) {
        val pYear = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = th.paper
            textSize = 132f * scale
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        canvas.drawText(ellipsize(bigTime, pYear, maxLeftW), pad, cy + 114f * scale, pYear)
        cy += 142f * scale
    }
    if (title.isNotBlank()) {
        val pTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = th.accent
            textSize = 38f * scale
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(ellipsize(title, pTitle, maxLeftW), pad + 2f * scale, cy + 40f * scale, pTitle)
        cy += 56f * scale
    }
    if (roleNameLine.isNotEmpty()) {
        val pRoles = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = th.muted
            textSize = 22f * scale
        }
        canvas.drawText(ellipsize(roleNameLine, pRoles, maxLeftW), pad + 2f * scale, cy + 26f * scale, pRoles)
    }

    if (avatars.size == 1) {
        val avSize = 144f * scale
        val ax = w - pad - avSize
        val ay = 108f * scale
        val pOuterRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(th.accent, 115)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * scale
        }
        canvas.drawOval(RectF(ax - 11f * scale, ay - 11f * scale, ax + avSize + 11f * scale, ay + avSize + 11f * scale), pOuterRing)
        drawCircleAvatar(canvas, avatars.first(), ax, ay, avSize, th.accent, 4.5f * scale)
    } else if (avatars.size == 2 && extraAvatars == 0) {
        // 双人保持与单人接近的大尺寸双金环徽章，并排留缝不遮挡
        val avSize = 132f * scale
        val pairGap = 32f * scale
        val rightAx = w - pad - avSize - 8f * scale
        val leftAx = rightAx - avSize - pairGap
        val ay = 114f * scale
        val pOuterRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(th.accent, 115)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * scale
        }
        for ((idx, f) in avatars.withIndex()) {
            val ax = if (idx == 0) leftAx else rightAx
            canvas.drawOval(RectF(ax - 9f * scale, ay - 9f * scale, ax + avSize + 9f * scale, ay + avSize + 9f * scale), pOuterRing)
            drawCircleAvatar(canvas, f, ax, ay, avSize, th.accent, 4.2f * scale)
        }
    } else if (avatars.size >= 2) {
        val avSize = 72f * scale
        val stackW = avatarStackWidth(avatars.size, extraAvatars, avSize)
        drawAvatarStack(canvas, avatars, extraAvatars, w - pad - stackW / 2f, 178f * scale, avSize, th)
    }

    // 中心菱形金色分隔线
    val divY = headerH - 40f * scale
    val pLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = withAlpha(th.accent, 115)
        strokeWidth = 1.5f * scale
    }
    canvas.drawLine(pad, divY, w / 2f - 20f * scale, divY, pLine)
    canvas.drawLine(w / 2f + 20f * scale, divY, w - pad, divY, pLine)
    val diamond = Path().apply {
        val r = 7f * scale
        moveTo(w / 2f, divY - r)
        lineTo(w / 2f + r, divY)
        lineTo(w / 2f, divY + r)
        lineTo(w / 2f - r, divY)
        close()
    }
    canvas.drawPath(diamond, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(th.accent, 225) })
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
    angleDeg: Float = -5f,
) {
    val b = 10f * scale
    val chin = 28f * scale
    val pw = imgSize + b * 2f
    val ph = imgSize + b + chin
    val save = canvas.save()
    canvas.rotate(angleDeg, x + pw / 2f, y + ph / 2f)

    val pFrame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFDFA.toInt()
        setShadowLayer(14f * scale, 0f, 8f * scale, 0x331E1812)
    }
    canvas.drawRoundRect(RectF(x, y, x + pw, y + ph), 5f * scale, 5f * scale, pFrame)

    val imgRect = RectF(x + b, y + b, x + b + imgSize, y + b + imgSize)
    val bmp = decodeSampledBitmap(file, imgSize.roundToInt().coerceAtLeast(64), imgSize.roundToInt().coerceAtLeast(64))
    if (bmp != null) {
        val s2 = canvas.save()
        canvas.clipRect(imgRect)
        drawCenterCrop(canvas, bmp, imgRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        bmp.recycle()
        canvas.restoreToCount(s2)
    }
    canvas.restoreToCount(save)

    // 顶部斜贴一截半透明和纸胶带（角度与拍立得对称反向）
    val tapeSave = canvas.save()
    val tw = (imgSize * 0.44f).coerceAtLeast(44f * scale)
    val th = 19f * scale
    val tx = x + pw / 2f - tw / 2f
    val ty = y - 6f * scale
    canvas.rotate(if (angleDeg < 0f) 6f else -6f, tx + tw / 2f, ty + th / 2f)
    canvas.drawRect(tx, ty, tx + tw, ty + th, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xA8D8C6A8.toInt() })
    canvas.restoreToCount(tapeSave)
}

private fun drawSubtleGrain(canvas: Canvas, w: Int, h: Int, maxAlpha: Int) {
    val tileSize = 128
    val tile = Bitmap.createBitmap(tileSize, tileSize, Bitmap.Config.ARGB_8888)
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
): Uri? = withContext(Dispatchers.IO) {
    val name = "GaoCang_poster_${batchStamp}${pageSuffix}.jpg"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/GaoCang")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val resolver = ctx.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
    try {
        resolver.openOutputStream(uri)?.use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)) {
                throw IllegalStateException("Bitmap compress failed")
            }
        } ?: throw IllegalStateException("Cannot open output stream")
        val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        resolver.update(uri, done, null, null)
        uri
    } catch (_: Throwable) {
        runCatching { resolver.delete(uri, null, null) }
        null
    }
}

private fun readAspectHOverW(file: File, ver: Ver): Float {
    if (ver.w > 0 && ver.h > 0) return ver.h.toFloat() / ver.w.toFloat()
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, opts)
    return if (opts.outWidth > 0 && opts.outHeight > 0) {
        opts.outHeight.toFloat() / opts.outWidth.toFloat()
    } else {
        4f / 3f
    }
}

private fun decodeSampledBitmap(file: File, reqW: Int, reqH: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= reqW && bounds.outHeight / (sample * 2) >= reqH) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }.getOrNull()
}

private fun drawCenterCrop(canvas: Canvas, bmp: Bitmap, dst: RectF, paint: Paint) {
    val bw = bmp.width.toFloat()
    val bh = bmp.height.toFloat()
    if (bw <= 0f || bh <= 0f) return
    val scale = max(dst.width() / bw, dst.height() / bh)
    val dx = dst.left + (dst.width() - bw * scale) * 0.5f
    val dy = dst.top + (dst.height() - bh * scale) * 0.5f
    val m = Matrix().apply {
        setScale(scale, scale)
        postTranslate(dx, dy)
    }
    canvas.drawBitmap(bmp, m, paint)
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
    val px = size.roundToInt().coerceAtLeast(64)
    val bmp = decodeSampledBitmap(file, px, px) ?: return
    val rect = RectF(x, y, x + size, y + size)
    val save = canvas.save()
    val clip = Path().apply { addOval(rect, Path.Direction.CW) }
    canvas.clipPath(clip)
    drawCenterCrop(canvas, bmp, rect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    bmp.recycle()
    canvas.restoreToCount(save)
    val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = borderColor
        style = Paint.Style.STROKE
        strokeWidth = borderWidth
    }
    canvas.drawOval(rect, bp)
}

private fun ellipsize(text: String, paint: Paint, maxW: Float): String {
    if (maxW <= 0f || paint.measureText(text) <= maxW) return text
    val ellipsis = "…"
    val ew = paint.measureText(ellipsis)
    var end = text.length
    while (end > 0 && paint.measureText(text, 0, end) + ew > maxW) end--
    return if (end <= 0) ellipsis else text.substring(0, end) + ellipsis
}
