package com.yejing.artvault.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.yejing.artvault.Art
import com.yejing.artvault.Dates
import com.yejing.artvault.Filter
import com.yejing.artvault.Library
import com.yejing.artvault.Taxonomy
import com.yejing.artvault.Ver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Random
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.roundToInt

private const val D_POSTER_MAX_SLOTS = 60
private const val D_POSTER_MAX_PAGES = 4
private const val D_POSTER_MAX_TOTAL = D_POSTER_MAX_SLOTS * D_POSTER_MAX_PAGES
private const val D_POSTER_PREVIEW_W = 640
private const val D_POSTER_EXPORT_W = 2160
private const val D_POSTER_MAX_H_1080 = 15800

enum class DesktopPosterStyle(val label: String) {
    Editorial("独立杂志"),
    Polaroid("拍立得"),
    Museum("美术馆"),
}

enum class DesktopPosterTheme(val label: String) {
    FollowApp("当前主题"),
    WarmPaper("宣纸暖砂"),
    PureWhite("纯白画纸"),
    DarkGallery("暗夜黑金"),
}

private data class DPosterColors(
    val isDark: Boolean,
    val bg: Color,
    val card: Color,
    val paper: Color,
    val muted: Color,
    val accent: Color,
    val line: Color,
    val border: Color,
)

private fun resolveDPosterColors(theme: DesktopPosterTheme): DPosterColors = when (theme) {
    DesktopPosterTheme.FollowApp -> {
        val p = DesktopThemeState.palette
        DPosterColors(
            isDark = p.isDark,
            bg = Color(p.ink.toArgb(), true),
            card = Color(p.cardBg.toArgb(), true),
            paper = Color(p.paper.toArgb(), true),
            muted = Color(p.muted.toArgb(), true),
            accent = Color(p.accent.toArgb(), true),
            line = Color(p.outline.toArgb(), true),
            border = if (p.isDark) Color(255, 255, 255, 42) else Color(31, 28, 24, 26),
        )
    }
    DesktopPosterTheme.WarmPaper -> DPosterColors(
        isDark = false,
        bg = Color(0xF5, 0xF1, 0xEA),
        card = Color(0xFF, 0xFF, 0xFF),
        paper = Color(0x1D, 0x1A, 0x16),
        muted = Color(0x85, 0x7C, 0x70),
        accent = Color(0xB9, 0x6B, 0x22),
        line = Color(0xD5, 0xCC, 0xBE),
        border = Color(0x1D, 0x1A, 0x16, 26),
    )
    DesktopPosterTheme.PureWhite -> DPosterColors(
        isDark = false,
        bg = Color(0xFF, 0xFF, 0xFF),
        card = Color(0xF7, 0xF6, 0xF4),
        paper = Color(0x1B, 0x1B, 0x1D),
        muted = Color(0x8F, 0x90, 0x96),
        accent = Color(0xC9, 0x7A, 0x24),
        line = Color(0xE8, 0xE6, 0xE2),
        border = Color(0, 0, 0, 20),
    )
    DesktopPosterTheme.DarkGallery -> DPosterColors(
        isDark = true,
        bg = Color(0x12, 0x11, 0x10),
        card = Color(0x20, 0x1D, 0x1A),
        paper = Color(0xF3, 0xEC, 0xE0),
        muted = Color(0x8D, 0x83, 0x76),
        accent = Color(0xD8, 0xA8, 0x62),
        line = Color(0x36, 0x31, 0x2B),
        border = Color(0xD8, 0xA8, 0x62, 54),
    )
}

private data class DPosterHeaderDefaults(
    val bigTime: String,
    val title: String,
    val avatarFiles: List<File>,
    val extraAvatarCount: Int,
    val roleNames: List<String>,
)

private data class DPosterConfig(
    val style: DesktopPosterStyle,
    val columns: Int,
    val colors: DPosterColors,
    val groupByMonth: Boolean,
    val showWatermark: Boolean,
    val showAvatars: Boolean,
    val showRoleNames: Boolean,
    val bigTime: String,
    val title: String,
    val avatarFiles: List<File>,
    val extraAvatarCount: Int,
    val roleNames: List<String>,
    val pageIndex: Int = 1,
    val pageCount: Int = 1,
    val startItemNumber: Int = 1,
)

private val D_MONTH_EN = arrayOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")

private fun splitDesktopPosterPages(arts: List<Art>): List<List<Art>> {
    val capped = arts.take(D_POSTER_MAX_TOTAL)
    if (capped.isEmpty()) return emptyList()
    val pageCount = ((capped.size + D_POSTER_MAX_SLOTS - 1) / D_POSTER_MAX_SLOTS).coerceIn(1, D_POSTER_MAX_PAGES)
    val base = capped.size / pageCount
    val rem = capped.size % pageCount
    val out = ArrayList<List<Art>>(pageCount)
    var off = 0
    for (p in 0 until pageCount) {
        val len = base + if (p < rem) 1 else 0
        out += capped.subList(off, off + len)
        off += len
    }
    return out
}

private fun deriveDesktopPosterHeader(
    arts: List<Art>,
    filter: Filter,
    tax: Taxonomy,
    includePets: Boolean,
    swapDualRoles: Boolean,
): DPosterHeaderDefaults {
    val capped = arts.take(D_POSTER_MAX_TOTAL)
    val freq = LinkedHashMap<String, Int>()
    for (a in capped) {
        for (rid in a.roleIds) freq[rid] = (freq[rid] ?: 0) + 1
    }
    val orderedIds = buildList {
        filter.roleIds.forEach { if (it !in this) add(it) }
        freq.entries.sortedByDescending { it.value }.forEach { (id, _) -> if (id !in this) add(id) }
    }
    val roleMap = tax.roles.associateBy { it.id }
    val allResolved = orderedIds.mapNotNull { roleMap[it] }
    val filtered = if (includePets) allResolved else allResolved.filterNot { it.pet }
    val resolved = if (swapDualRoles && filtered.size == 2) listOf(filtered[1], filtered[0]) else filtered
    val allAvatars = resolved.mapNotNull { r -> tax.avatarFile(r)?.takeIf { it.isFile } }
    val shown = allAvatars.take(5)
    val extra = (allAvatars.size - shown.size).coerceAtLeast(0)
    val names = resolved.map { it.name }.filter { it.isNotBlank() }.distinct()

    val parsed = capped.mapNotNull { Dates.parse(it.receivedAt) }.sorted()
    val firstD = parsed.firstOrNull()
    val lastD = parsed.lastOrNull()
    val sameMonth = firstD != null && lastD != null && firstD.year == lastD.year && firstD.monthValue == lastD.monthValue
    val sameYear = firstD != null && lastD != null && firstD.year == lastD.year

    val bigTime = when {
        sameMonth -> "%04d.%02d".format(firstD.year, firstD.monthValue)
        sameYear -> "%04d".format(firstD.year)
        firstD != null && lastD != null -> "${firstD.year}–${lastD.year}"
        else -> "ARCHIVE"
    }
    val suffix = when {
        sameMonth -> "月度稿件合集"
        sameYear -> "年度稿件合集"
        else -> "稿件合集"
    }
    val title = if (resolved.size == 1) "${resolved.first().name} · $suffix" else suffix
    return DPosterHeaderDefaults(bigTime, title, shown, extra, names)
}

/**
 * 桌面端大屏左右分栏「生成海报」全窗口工作台。
 */
@Composable
fun DesktopPosterOverlay(
    arts: List<Art>,
    filter: Filter,
    state: DesktopVaultState,
    onDismiss: () -> Unit,
) {
    val prefs = state.prefs
    val scope = rememberCoroutineScope()
    val pages = remember(arts) { splitDesktopPosterPages(arts) }
    val pageCount = pages.size
    val cappedCount = remember(pages) { pages.sumOf { it.size } }
    var currentPage by remember(pages) { mutableIntStateOf(0) }
    val safePage = currentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
    val activePageArts = pages.getOrNull(safePage).orEmpty()
    val activeStartNo = remember(pages, safePage) {
        var n = 1
        for (i in 0 until safePage) n += pages[i].size
        n
    }

    var style by remember {
        mutableStateOf(runCatching { DesktopPosterStyle.valueOf(prefs.posterStyle) }.getOrDefault(DesktopPosterStyle.Editorial))
    }
    var columns by remember { mutableIntStateOf(prefs.posterColumns) }
    var theme by remember {
        mutableStateOf(runCatching { DesktopPosterTheme.valueOf(prefs.posterTheme) }.getOrDefault(DesktopPosterTheme.FollowApp))
    }
    var groupByMonth by remember { mutableStateOf(prefs.posterGroupByMonth) }
    var showWatermark by remember { mutableStateOf(prefs.posterShowWatermark) }
    var showAvatars by remember { mutableStateOf(prefs.posterShowAvatars) }
    var showRoleNames by remember { mutableStateOf(prefs.posterShowRoleNames) }
    var includePets by remember { mutableStateOf(prefs.posterIncludePets) }
    var swapDualRoles by remember { mutableStateOf(prefs.posterSwapDualRoles) }

    val defaults = remember(arts, filter, state.tax, includePets, swapDualRoles) {
        deriveDesktopPosterHeader(arts, filter, state.tax, includePets, swapDualRoles)
    }
    val initDefaults = remember(arts, filter, state.tax) {
        deriveDesktopPosterHeader(arts, filter, state.tax, prefs.posterIncludePets, prefs.posterSwapDualRoles)
    }
    var bigTimeDraft by remember(initDefaults) { mutableStateOf(initDefaults.bigTime) }
    var titleDraft by remember(initDefaults) { mutableStateOf(initDefaults.title) }
    var appliedTime by remember(initDefaults) { mutableStateOf(initDefaults.bigTime) }
    var appliedTitle by remember(initDefaults) { mutableStateOf(initDefaults.title) }
    var renderTick by remember { mutableIntStateOf(0) }

    var previewImg by remember { mutableStateOf<ImageBitmap?>(null) }
    var rendering by remember { mutableStateOf(false) }
    var busyAction by remember { mutableStateOf<String?>(null) }

    val colors = remember(theme, DesktopThemeState.palette) { resolveDPosterColors(theme) }
    val baseConfig = remember(
        style, columns, colors, groupByMonth, showWatermark, showAvatars, showRoleNames,
        appliedTime, appliedTitle, defaults,
    ) {
        DPosterConfig(
            style = style,
            columns = columns,
            colors = colors,
            groupByMonth = groupByMonth,
            showWatermark = showWatermark,
            showAvatars = showAvatars,
            showRoleNames = showRoleNames,
            bigTime = appliedTime.trim(),
            title = appliedTitle.trim(),
            avatarFiles = defaults.avatarFiles,
            extraAvatarCount = defaults.extraAvatarCount,
            roleNames = defaults.roleNames,
        )
    }
    val previewConfig = remember(baseConfig, safePage, pageCount, activeStartNo) {
        baseConfig.copy(
            pageIndex = safePage + 1,
            pageCount = pageCount.coerceAtLeast(1),
            startItemNumber = activeStartNo,
        )
    }

    LaunchedEffect(activePageArts, previewConfig, renderTick) {
        val lib = state.lib ?: return@LaunchedEffect
        rendering = true
        delay(80)
        val bi = runCatching {
            renderDesktopPosterBuffered(activePageArts, lib, previewConfig, D_POSTER_PREVIEW_W)
        }.getOrNull()
        previewImg = bi?.toComposeImageBitmap()
        rendering = false
    }

    val isDualRoles = defaults.avatarFiles.size == 2 && defaults.extraAvatarCount == 0

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(45f)
            .background(ComposeColor(0xDC12100E))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .padding(28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(20.dp))
                .background(Ink)
                .border(1.dp, Outline, RoundedCornerShape(20.dp))
                .pointerInput(Unit) { detectTapGestures { /* 拦截防穿透 */ } },
        ) {
            // ── 左侧 350dp 配置面板 ──
            Column(
                modifier = Modifier
                    .width(356.dp)
                    .fillMaxHeight()
                    .background(CardBg)
                    .border(1.dp, OutlineSoft)
                    .padding(18.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("生成海报", color = Paper, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(
                        if (pageCount > 1) "$cappedCount 件 · $pageCount 张" else "$cappedCount 件",
                        color = Accent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(AccentC)
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    DIconButton(DI.Close, tint = OnMid, size = 28.dp, iconSize = 15.dp, onClick = onDismiss)
                }

                if (arts.size > D_POSTER_MAX_TOTAL) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "当前共 ${arts.size} 件，超出 4 张上限（240 件），已按当前排序取前 240 件均分为 4 张。",
                        color = Accent,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(AccentC)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }

                Spacer(Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 模板风格
                    PosterGroupTitle("海报风格")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DesktopPosterStyle.entries.forEach { st ->
                            PosterChip(st.label, style == st) {
                                style = st
                                prefs.posterStyle = st.name
                            }
                        }
                    }

                    // 列数
                    PosterGroupTitle("列数（固定 2160p 无损 PNG 导出）")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(2, 3, 4).forEach { c ->
                            PosterChip("${c}列", columns == c) {
                                columns = c
                                prefs.posterColumns = c
                            }
                        }
                    }

                    // 底色主题
                    PosterGroupTitle("主题底色")
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DesktopPosterTheme.entries.forEach { t ->
                            PosterChip(t.label, theme == t) {
                                theme = t
                                prefs.posterTheme = t.name
                            }
                        }
                    }

                    // 刊头文字（手动点应用后重绘）
                    PosterGroupTitle("刊头文字")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DesktopPosterInput(bigTimeDraft, { bigTimeDraft = it }, "年份/月份", Modifier.weight(0.38f))
                        DesktopPosterInput(titleDraft, { titleDraft = it }, "海报标题", Modifier.weight(0.62f))
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(AccentC)
                            .clickable {
                                appliedTime = bigTimeDraft
                                appliedTitle = titleDraft
                                renderTick++
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text("应用文字并重新渲染", color = Accent, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                    }

                    // 细节开关
                    PosterGroupTitle("角色与版面细节")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Ink)
                            .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        PosterToggleRow(
                            title = when {
                                defaults.avatarFiles.size + defaults.extraAvatarCount > 2 ->
                                    "显示角色头像（${defaults.avatarFiles.size + defaults.extraAvatarCount} 人头像栈）"
                                isDualRoles -> "显示角色头像（双人对称）"
                                else -> "显示角色头像"
                            },
                            checked = showAvatars,
                            onToggle = {
                                showAvatars = !showAvatars
                                prefs.posterShowAvatars = showAvatars
                            },
                        )
                        if (showAvatars && isDualRoles) {
                            val hint = if (defaults.roleNames.size >= 2) {
                                "左：${defaults.roleNames[0]}  ·  右：${defaults.roleNames[1]}"
                            } else null
                            PosterToggleRow(
                                title = "互换双人头像左右",
                                sub = hint,
                                checked = swapDualRoles,
                                onToggle = {
                                    swapDualRoles = !swapDualRoles
                                    prefs.posterSwapDualRoles = swapDualRoles
                                },
                            )
                        }
                        PosterToggleRow(
                            title = if (defaults.roleNames.isNotEmpty()) "显示角色名（${defaults.roleNames.size} 位）" else "显示角色名",
                            checked = showRoleNames,
                            onToggle = {
                                showRoleNames = !showRoleNames
                                prefs.posterShowRoleNames = showRoleNames
                            },
                        )
                        PosterToggleRow(
                            title = "包含附属角色",
                            checked = includePets,
                            onToggle = {
                                includePets = !includePets
                                prefs.posterIncludePets = includePets
                            },
                        )
                        PosterToggleRow(
                            title = "按月分隔时间轴",
                            checked = groupByMonth,
                            onToggle = {
                                groupByMonth = !groupByMonth
                                prefs.posterGroupByMonth = groupByMonth
                            },
                        )
                        PosterToggleRow(
                            title = "显示底部水印落款",
                            checked = showWatermark,
                            onToggle = {
                                showWatermark = !showWatermark
                                prefs.posterShowWatermark = showWatermark
                            },
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                // 底部动作按钮：复制到剪贴板 + 导出保存
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (busyAction == null && cappedCount > 0) AccentC else CHigh)
                            .border(1.dp, AccentC2, RoundedCornerShape(10.dp))
                            .clickable(enabled = busyAction == null && cappedCount > 0) {
                                val lib = state.lib ?: return@clickable
                                appliedTime = bigTimeDraft
                                appliedTitle = titleDraft
                                val cfg = previewConfig.copy(bigTime = bigTimeDraft.trim(), title = titleDraft.trim())
                                scope.launch {
                                    busyAction = "正在复制到剪贴板…"
                                    val ok = try {
                                        val full = renderDesktopPosterBuffered(activePageArts, lib, cfg, D_POSTER_EXPORT_W)
                                        if (full != null) copyBufferedImageToClipboard(full) else false
                                    } finally {
                                        busyAction = null
                                    }
                                    state.showToast(if (ok) "已复制第 ${safePage + 1} 张海报到剪贴板（可直接 Ctrl+V 粘贴）" else "复制失败")
                                }
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (pageCount > 1) "复制第 ${safePage + 1} 张到剪贴板" else "复制到剪贴板 (可直接粘贴)",
                            color = Accent,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (busyAction == null && cappedCount > 0) Accent else CHigh)
                            .clickable(enabled = busyAction == null && cappedCount > 0) {
                                val lib = state.lib ?: return@clickable
                                appliedTime = bigTimeDraft
                                appliedTitle = titleDraft
                                val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
                                val chosen = pickPosterSaveTarget(pageCount, stamp) ?: return@clickable
                                scope.launch {
                                    busyAction = "正在导出海报…"
                                    var saved = 0
                                    var lastFile: File? = null
                                    try {
                                        var startNo = 1
                                        for ((idx, pArts) in pages.withIndex()) {
                                            busyAction = if (pageCount > 1) "正在导出 ${idx + 1}/$pageCount…" else "正在导出…"
                                            val cfg = baseConfig.copy(
                                                bigTime = bigTimeDraft.trim(),
                                                title = titleDraft.trim(),
                                                pageIndex = idx + 1,
                                                pageCount = pageCount,
                                                startItemNumber = startNo,
                                            )
                                            val full = renderDesktopPosterBuffered(pArts, lib, cfg, D_POSTER_EXPORT_W)
                                            if (full != null) {
                                                val dst = if (pageCount == 1) {
                                                    if (chosen.name.lowercase().endsWith(".png")) chosen
                                                    else File(chosen.parentFile, "${chosen.name}.png")
                                                } else {
                                                    File(chosen, "GaoCang_poster_${stamp}_p${idx + 1}.png")
                                                }
                                                withContext(Dispatchers.IO) { saveBufferedImagePng(full, dst) }
                                                saved++
                                                lastFile = dst
                                            }
                                            startNo += pArts.size
                                        }
                                    } finally {
                                        busyAction = null
                                    }
                                    if (saved > 0) {
                                        state.showToast(if (pageCount > 1) "已导出 $saved 张无损 PNG 海报到 ${chosen.name}" else "已保存海报：${lastFile?.name}")
                                        lastFile?.let { DesktopOsActions.revealInExplorer(it) }
                                    } else {
                                        state.showToast("导出失败")
                                    }
                                }
                            }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            busyAction ?: if (pageCount > 1) "导出全部 $pageCount 张超清 PNG" else "导出超清海报 PNG",
                            color = OnAccent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // ── 右侧大尺寸实时滚动预览区 ──
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(CHigh)
                    .padding(16.dp),
            ) {
                if (pageCount > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        pages.forEachIndexed { idx, pArts ->
                            PosterChip("第 ${idx + 1} 张 (${pArts.size} 件)", safePage == idx) {
                                currentPage = idx
                            }
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Ink)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    val img = previewImg
                    if (img != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Image(
                                bitmap = img,
                                contentDescription = "海报预览",
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier
                                    .width(560.dp)
                                    .clip(RoundedCornerShape(12.dp)),
                            )
                        }
                    } else if (!rendering) {
                        Text("暂无可渲染的主图", color = Muted, fontSize = 13.sp)
                    }
                    if (rendering) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(CardBg.copy(alpha = 0.92f))
                                .border(1.dp, Outline, RoundedCornerShape(999.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(13.dp), color = Accent, strokeWidth = 2.dp)
                            Text("渲染预览…", color = OnMid, fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PosterGroupTitle(text: String) {
    Text(text, color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun PosterChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) Accent else Ink)
            .border(1.dp, if (selected) Accent else Outline, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
    ) {
        Text(
            text = text,
            color = if (selected) OnAccent else OnMid,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun DesktopPosterInput(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier) {
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Ink)
            .border(1.dp, Outline, RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) Text(placeholder, color = Muted, fontSize = 12.sp, maxLines = 1)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = Paper, fontSize = 12.sp),
            cursorBrush = SolidColor(Accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun PosterToggleRow(title: String, checked: Boolean, sub: String? = null, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Paper, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) {
                Spacer(Modifier.height(2.dp))
                Text(sub, color = Muted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            if (checked) "开" else "关",
            color = if (checked) OnAccent else Muted,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(if (checked) Accent else CHigh)
                .padding(horizontal = 9.dp, vertical = 2.dp),
        )
    }
}

private fun pickPosterSaveTarget(pageCount: Int, stamp: String): File? {
    val chooser = JFileChooser()
    return if (pageCount == 1) {
        chooser.dialogTitle = "保存超清海报 (PNG)"
        chooser.selectedFile = File("GaoCang_poster_$stamp.png")
        chooser.fileFilter = FileNameExtensionFilter("PNG 无损图片 (*.png)", "png")
        if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    } else {
        chooser.dialogTitle = "选择保存 $pageCount 张系列海报的目录"
        chooser.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }
}

private fun copyBufferedImageToClipboard(image: BufferedImage): Boolean = runCatching {
    val transferable = object : Transferable {
        override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(DataFlavor.imageFlavor)
        override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = flavor == DataFlavor.imageFlavor
        override fun getTransferData(flavor: DataFlavor): Any {
            if (flavor != DataFlavor.imageFlavor) throw UnsupportedFlavorException(flavor)
            return image
        }
    }
    Toolkit.getDefaultToolkit().systemClipboard.setContents(transferable, null)
    true
}.getOrDefault(false)

private fun saveBufferedImagePng(img: BufferedImage, dst: File) {
    dst.parentFile?.mkdirs()
    ImageIO.write(img, "png", dst)
}

// =====================================================================
// Java2D + Skia 离线渲染管线（支持 WebP / PNG / JPG / GIF 静态首帧）
// =====================================================================

private fun decodeFileToBufferedImage(file: File): BufferedImage? = runCatching {
    val bytes = file.readBytes()
    val skiaImg = SkiaImage.makeFromEncoded(bytes)
    skiaImg.use { img ->
        val w = img.width
        val h = img.height
        if (w <= 0 || h <= 0) return@runCatching null
        val bmp = org.jetbrains.skia.Bitmap()
        bmp.allocN32Pixels(w, h)
        if (!img.readPixels(bmp, 0, 0)) return@runCatching null
        val raw = bmp.readPixels(
            org.jetbrains.skia.ImageInfo(w, h, org.jetbrains.skia.ColorType.BGRA_8888, org.jetbrains.skia.ColorAlphaType.UNPREMUL),
            w * 4, 0, 0,
        ) ?: return@runCatching null
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val pixels = IntArray(w * h)
        var p = 0
        for (i in pixels.indices) {
            val b = raw[p].toInt() and 0xFF
            val g = raw[p + 1].toInt() and 0xFF
            val r = raw[p + 2].toInt() and 0xFF
            val a = raw[p + 3].toInt() and 0xFF
            pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
            p += 4
        }
        out.setRGB(0, 0, w, h, pixels, 0, w)
        out
    }
}.getOrNull()

private data class DPosterItem(
    val file: File,
    val aspectHOverW: Float,
    val monthKey: String,
    val monthTitle: String,
)

private data class DPlacedTile(
    val index: Int,
    val item: DPosterItem,
    val rect: Rectangle2D.Float,
    val imgRect: Rectangle2D.Float,
)

private data class DMonthBanner(val title: String, val countText: String, val y: Float)

private suspend fun renderDesktopPosterBuffered(
    arts: List<Art>,
    lib: Library,
    config: DPosterConfig,
    outputWidth: Int,
): BufferedImage? = withContext(Dispatchers.Default) {
    val capped = arts.take(D_POSTER_MAX_SLOTS)
    if (capped.isEmpty()) return@withContext null

    val scale = outputWidth / 1080f
    val maxH = (D_POSTER_MAX_H_1080 * scale).roundToInt().coerceAtLeast(1200)
    val cols = config.columns.coerceIn(2, 4)
    val pad = if (config.style == DesktopPosterStyle.Museum) 66f * scale else 54f * scale
    val gap = if (config.style == DesktopPosterStyle.Polaroid) 26f * scale else 24f * scale
    val colW = (outputWidth - pad * 2f - gap * (cols - 1)) / cols

    val useOriginals = outputWidth >= 2000
    val items = ArrayList<DPosterItem>(capped.size)
    for (art in capped) {
        coroutineContext.ensureActive()
        val v = art.primary ?: continue
        val f = if (useOriginals) {
            lib.image(v).takeIf { it.isFile } ?: lib.thumb(v).takeIf { it.isFile } ?: continue
        } else {
            lib.thumb(v).takeIf { it.isFile } ?: lib.image(v).takeIf { it.isFile } ?: continue
        }
        val ratio = readDesktopAspect(f, v)
        val dt = Dates.parse(art.receivedAt)
        val mKey = dt?.let { "%04d-%02d".format(it.year, it.monthValue) } ?: "unknown"
        val mTitle = dt?.let { "%02d %s · %04d".format(it.monthValue, D_MONTH_EN[it.monthValue - 1], it.year) } ?: "日期未知"
        items += DPosterItem(f, ratio.coerceIn(0.55f, 2.0f), mKey, mTitle)
    }
    if (items.isEmpty()) return@withContext null

    val activeAvatars = if (config.showAvatars) config.avatarFiles.filter { it.isFile } else emptyList()
    val hasAvatars = activeAvatars.isNotEmpty()
    val roleLine = if (config.showRoleNames && config.roleNames.isNotEmpty()) {
        val s = config.roleNames.take(5).joinToString(" · ")
        if (config.roleNames.size > 5) "$s 等" else s
    } else ""

    val headerH = when (config.style) {
        DesktopPosterStyle.Editorial -> {
            var h = 110f * scale
            if (config.bigTime.isNotBlank()) h += 164f * scale
            if (hasAvatars || config.title.isNotBlank()) h += if (activeAvatars.size >= 2) 156f * scale else 96f * scale
            if (roleLine.isNotEmpty()) h += 42f * scale
            h + 64f * scale
        }
        DesktopPosterStyle.Polaroid -> 290f * scale + if (roleLine.isNotEmpty()) 42f * scale else 0f
        DesktopPosterStyle.Museum -> 344f * scale + if (roleLine.isNotEmpty()) 42f * scale else 0f
    }
    val monthBannerH = 78f * scale
    val footerH = if (config.showWatermark) {
        when (config.style) {
            DesktopPosterStyle.Editorial -> 166f * scale
            DesktopPosterStyle.Museum -> 160f * scale
            DesktopPosterStyle.Polaroid -> 136f * scale
        }
    } else if (config.style == DesktopPosterStyle.Museum) 76f * scale else 58f * scale

    val polSide = 14f * scale
    val polChin = 46f * scale
    val placements = ArrayList<DPlacedTile>(items.size)
    val banners = ArrayList<DMonthBanner>()
    var curY = headerH
    var gIdx = 0

    fun layoutMasonry(chunk: List<DPosterItem>, startY: Float): Float {
        val colY = FloatArray(cols) { startY }
        for (item in chunk) {
            var best = 0
            for (c in 1 until cols) if (colY[c] < colY[best]) best = c
            val x = pad + best * (colW + gap)
            val y = colY[best]
            if (config.style == DesktopPosterStyle.Polaroid) {
                val imgW = (colW - polSide * 2f).coerceAtLeast(24f)
                val imgH = imgW * item.aspectHOverW
                val cardH = polSide + imgH + polChin
                if (y + cardH + footerH > maxH) continue
                val cr = Rectangle2D.Float(x, y, colW, cardH)
                val ir = Rectangle2D.Float(x + polSide, y + polSide, imgW, imgH)
                placements += DPlacedTile(gIdx++, item, cr, ir)
                colY[best] = y + cardH + gap
            } else {
                val h = colW * item.aspectHOverW
                if (y + h + footerH > maxH) continue
                val r = Rectangle2D.Float(x, y, colW, h)
                placements += DPlacedTile(gIdx++, item, r, r)
                colY[best] = y + h + gap
            }
        }
        val deep = colY.maxOrNull() ?: startY
        return if (deep > startY) deep - gap else startY
    }

    if (config.groupByMonth) {
        var i = 0
        while (i < items.size) {
            val key = items[i].monthKey
            var j = i
            while (j < items.size && items[j].monthKey == key) j++
            val grp = items.subList(i, j)
            if (curY + monthBannerH + colW * 0.6f + footerH > maxH) break
            banners += DMonthBanner(items[i].monthTitle, "${grp.size} 件", curY)
            curY += monthBannerH
            curY = layoutMasonry(grp, curY) + 32f * scale
            i = j
        }
        if (banners.isNotEmpty()) curY -= 32f * scale
    } else {
        curY = layoutMasonry(items, curY)
    }

    val totalH = (curY + footerH).roundToInt().coerceIn((420 * scale).roundToInt(), maxH)
    val out = BufferedImage(outputWidth, totalH, BufferedImage.TYPE_INT_ARGB)
    val g = out.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)

    val th = config.colors
    g.color = th.bg
    g.fillRect(0, 0, outputWidth, totalH)

    // 纸纹微颗粒
    drawDesktopGrain(g, outputWidth, totalH, if (th.isDark) 7 else 9)

    if (config.style == DesktopPosterStyle.Museum) {
        drawDesktopMuseumFrame(g, outputWidth.toFloat(), totalH.toFloat(), scale, th.accent)
    }

    when (config.style) {
        DesktopPosterStyle.Editorial -> drawDesktopEditorialHeader(
            g, outputWidth.toFloat(), pad, headerH, scale, th,
            config.bigTime, config.title, activeAvatars, config.extraAvatarCount, roleLine,
            config.pageIndex, config.pageCount,
        )
        DesktopPosterStyle.Polaroid -> drawDesktopPolaroidHeader(
            g, outputWidth.toFloat(), pad, scale, th,
            config.bigTime, config.title, activeAvatars, config.extraAvatarCount, roleLine,
        )
        DesktopPosterStyle.Museum -> drawDesktopMuseumHeader(
            g, outputWidth.toFloat(), pad, headerH, scale, th,
            config.bigTime, config.title, activeAvatars, config.extraAvatarCount, roleLine,
            config.pageIndex, config.pageCount,
        )
    }

    // 月份分隔
    if (banners.isNotEmpty()) {
        val fMonth = Font("Georgia", Font.BOLD, (30f * scale).roundToInt().coerceAtLeast(10))
        val fCnt = Font("Microsoft YaHei", Font.PLAIN, (22f * scale).roundToInt().coerceAtLeast(9))
        for (b in banners) {
            val baseY = b.y + 40f * scale
            g.font = fMonth
            g.color = th.paper
            g.drawString(b.title, pad, baseY)
            val mw = g.fontMetrics.stringWidth(b.title)
            g.font = fCnt
            g.color = th.muted
            g.drawString(b.countText, pad + mw + 16f * scale, baseY - 1f * scale)
            g.color = th.line
            g.stroke = BasicStroke(1.5f * scale)
            g.drawLine(pad.roundToInt(), (b.y + 58f * scale).roundToInt(), (outputWidth - pad).roundToInt(), (b.y + 58f * scale).roundToInt())
        }
    }

    // 逐格绘制瀑布流主图
    val cornerR = when (config.style) {
        DesktopPosterStyle.Editorial -> 12f * scale
        DesktopPosterStyle.Polaroid -> 6f * scale
        DesktopPosterStyle.Museum -> 14f * scale
    }
    val fPolNum = Font("Georgia", Font.ITALIC, (18f * scale).roundToInt().coerceAtLeast(9))
    for (tile in placements) {
        coroutineContext.ensureActive()
        val cr = tile.rect
        val ir = tile.imgRect
        // 柔和底阴影
        val shCol = if (th.isDark) Color(0, 0, 0, 96) else Color(28, 24, 18, 30)
        g.color = shCol
        g.fill(RoundRectangle2D.Float(cr.x + 2f * scale, cr.y + 6f * scale, cr.width, cr.height, cornerR, cornerR))

        g.color = if (config.style == DesktopPosterStyle.Polaroid) Color(0xFF, 0xFD, 0xFA) else th.card
        g.fill(RoundRectangle2D.Float(cr.x, cr.y, cr.width, cr.height, cornerR, cornerR))

        val bmp = decodeFileToBufferedImage(tile.item.file)
        val oldClip = g.clip
        g.clip = if (config.style == DesktopPosterStyle.Polaroid) ir else RoundRectangle2D.Float(ir.x, ir.y, ir.width, ir.height, cornerR, cornerR)
        g.color = th.card
        g.fill(ir)
        if (bmp != null) drawDesktopCenterCrop(g, bmp, ir)
        g.clip = oldClip

        g.stroke = BasicStroke(1.8f * scale)
        if (config.style == DesktopPosterStyle.Polaroid) {
            g.color = Color(0, 0, 0, 22)
            g.draw(ir)
            g.font = fPolNum
            g.color = Color(0xA5, 0x9C, 0x90)
            val num = "No.%02d".format(config.startItemNumber + tile.index)
            val nw = g.fontMetrics.stringWidth(num)
            g.drawString(num, cr.x + cr.width - polSide - nw, cr.y + cr.height - 15f * scale)
        } else {
            g.color = when (config.style) {
                DesktopPosterStyle.Editorial -> if (th.isDark) Color(255, 255, 255, 38) else Color(255, 255, 255, 175)
                DesktopPosterStyle.Museum -> Color(th.accent.red, th.accent.green, th.accent.blue, 74)
                else -> th.border
            }
            g.draw(RoundRectangle2D.Float(cr.x, cr.y, cr.width, cr.height, cornerR, cornerR))
        }
    }

    // 页脚
    if (config.showWatermark) {
        when (config.style) {
            DesktopPosterStyle.Editorial -> drawDesktopEditorialFooter(g, outputWidth.toFloat(), totalH.toFloat(), pad, scale, th)
            DesktopPosterStyle.Polaroid -> {
                val txt = if (config.pageCount > 1) "—  GAOCANG ARCHIVE  ·  %02d / %02d  —".format(config.pageIndex, config.pageCount)
                else "—  GAOCANG ARCHIVE  —"
                g.font = Font("Georgia", Font.PLAIN, (20f * scale).roundToInt().coerceAtLeast(9))
                g.color = th.muted
                val w = g.fontMetrics.stringWidth(txt)
                g.drawString(txt, (outputWidth - w) / 2f, totalH - 54f * scale)
            }
            DesktopPosterStyle.Museum -> {
                val fy = totalH - 92f * scale
                g.color = Color(th.accent.red, th.accent.green, th.accent.blue, 110)
                g.stroke = BasicStroke(1.5f * scale)
                g.drawLine(pad.roundToInt(), (fy - 18f * scale).roundToInt(), (outputWidth - pad).roundToInt(), (fy - 18f * scale).roundToInt())
                val txt = "GAOCANG GALLERY · CURATED EDITION"
                g.font = Font("Georgia", Font.PLAIN, (19f * scale).roundToInt().coerceAtLeast(9))
                g.color = th.muted
                val w = g.fontMetrics.stringWidth(txt)
                g.drawString(txt, (outputWidth - w) / 2f, fy + 16f * scale)
            }
        }
    }

    g.dispose()
    out
}

private fun drawDesktopEditorialHeader(
    g: Graphics2D, w: Float, pad: Float, headerH: Float, scale: Float, th: DPosterColors,
    bigTime: String, title: String, avatars: List<File>, extra: Int, roleLine: String,
    pageIndex: Int, pageCount: Int,
) {
    g.color = Color(th.paper.red, th.paper.green, th.paper.blue, 210)
    g.stroke = BasicStroke(2.5f * scale)
    g.drawLine(pad.roundToInt(), (48f * scale).roundToInt(), (w - pad).roundToInt(), (48f * scale).roundToInt())

    g.font = Font("Microsoft YaHei", Font.BOLD, (18f * scale).roundToInt().coerceAtLeast(9))
    g.color = th.muted
    g.drawString("GAOCANG ARCHIVE", pad, 76f * scale)
    val rTag = if (pageCount > 1) "PART %02d / %02d".format(pageIndex, pageCount) else "COLLECTION"
    val rw = g.fontMetrics.stringWidth(rTag)
    g.drawString(rTag, w - pad - rw, 76f * scale)

    g.color = th.line
    g.stroke = BasicStroke(1.5f * scale)
    g.drawLine(pad.roundToInt(), (92f * scale).roundToInt(), (w - pad).roundToInt(), (92f * scale).roundToInt())

    var cy = 104f * scale
    if (bigTime.isNotBlank()) {
        g.font = Font("Georgia", Font.BOLD, (148f * scale).roundToInt().coerceAtLeast(24))
        g.color = th.paper
        val fit = ellipsizeDesktop(bigTime, g, w - pad * 2f)
        val tw = g.fontMetrics.stringWidth(fit)
        g.drawString(fit, (w - tw) / 2f, cy + 132f * scale)
        cy += 164f * scale
    }

    val fTitle = Font("Microsoft YaHei", Font.BOLD, (40f * scale).roundToInt().coerceAtLeast(14))
    g.font = fTitle
    g.color = th.paper
    if (avatars.size == 1 && title.isNotBlank()) {
        val avSize = 72f * scale
        val gap = 20f * scale
        val tStr = ellipsizeDesktop(title, g, w - pad * 2f - avSize - gap)
        val tw = g.fontMetrics.stringWidth(tStr)
        val sx = (w - (avSize + gap + tw)) / 2f
        drawDesktopCircleAvatar(g, avatars.first(), sx, cy + 6f * scale, avSize, th.accent, 4f * scale)
        g.font = fTitle
        g.color = th.paper
        g.drawString(tStr, sx + avSize + gap, cy + 56f * scale)
        cy += 96f * scale
    } else {
        if (avatars.isNotEmpty()) {
            val avSize = 74f * scale
            drawDesktopAvatarStack(g, avatars, extra, w / 2f, cy + avSize / 2f + 4f * scale, avSize, th)
            cy += avSize + 24f * scale
        }
        if (title.isNotBlank()) {
            g.font = fTitle
            g.color = th.paper
            val tStr = ellipsizeDesktop(title, g, w - pad * 2f)
            val tw = g.fontMetrics.stringWidth(tStr)
            g.drawString(tStr, (w - tw) / 2f, cy + 40f * scale)
            cy += 60f * scale
        }
    }

    if (roleLine.isNotEmpty()) {
        g.font = Font("Microsoft YaHei", Font.PLAIN, (22f * scale).roundToInt().coerceAtLeast(10))
        g.color = th.muted
        val s = ellipsizeDesktop(roleLine, g, w - pad * 2f)
        val sw = g.fontMetrics.stringWidth(s)
        g.drawString(s, (w - sw) / 2f, cy + 28f * scale)
    }

    g.color = Color(th.paper.red, th.paper.green, th.paper.blue, 210)
    g.stroke = BasicStroke(2.5f * scale)
    g.drawLine(pad.roundToInt(), (headerH - 34f * scale).roundToInt(), (w - pad).roundToInt(), (headerH - 34f * scale).roundToInt())
    g.color = th.line
    g.stroke = BasicStroke(1.5f * scale)
    g.drawLine(pad.roundToInt(), (headerH - 26f * scale).roundToInt(), (w - pad).roundToInt(), (headerH - 26f * scale).roundToInt())
}

private fun drawDesktopPolaroidHeader(
    g: Graphics2D, w: Float, pad: Float, scale: Float, th: DPosterColors,
    bigTime: String, title: String, avatars: List<File>, extra: Int, roleLine: String,
) {
    val rightRes = when {
        avatars.isEmpty() -> 0f
        avatars.size == 1 -> 210f * scale
        avatars.size == 2 && extra == 0 -> 320f * scale
        else -> 280f * scale
    }
    val maxLW = (w - pad * 2f - rightRes).coerceAtLeast(200f * scale)
    var cy = 62f * scale
    if (bigTime.isNotBlank()) {
        g.font = Font("Georgia", Font.BOLD, (116f * scale).roundToInt().coerceAtLeast(22))
        g.color = th.accent
        g.drawString(ellipsizeDesktop(bigTime, g, maxLW), pad, cy + 96f * scale)
        cy += 126f * scale
    }
    if (title.isNotBlank()) {
        g.font = Font("Microsoft YaHei", Font.BOLD, (38f * scale).roundToInt().coerceAtLeast(13))
        g.color = th.paper
        g.drawString(ellipsizeDesktop(title, g, maxLW), pad + 4f * scale, cy + 40f * scale)
        cy += 56f * scale
    }
    if (roleLine.isNotEmpty()) {
        g.font = Font("Microsoft YaHei", Font.PLAIN, (22f * scale).roundToInt().coerceAtLeast(10))
        g.color = th.muted
        g.drawString(ellipsizeDesktop(roleLine, g, maxLW), pad + 4f * scale, cy + 26f * scale)
    }

    if (avatars.size == 1) {
        drawDesktopTiltedPolaroid(g, avatars.first(), w - pad - 156f * scale, 56f * scale, 140f * scale, scale, -5.0)
    } else if (avatars.size == 2 && extra == 0) {
        val imgS = 112f * scale
        val pw = imgS + 20f * scale
        val rx = w - pad - pw - 8f * scale
        val lx = rx - pw - 14f * scale
        drawDesktopTiltedPolaroid(g, avatars[0], lx, 68f * scale, imgS, scale, -6.5)
        drawDesktopTiltedPolaroid(g, avatars[1], rx, 62f * scale, imgS, scale, 6.5)
    } else if (avatars.size >= 2) {
        val avS = 72f * scale
        val sw = dAvatarStackWidth(avatars.size, extra, avS)
        drawDesktopAvatarStack(g, avatars, extra, w - pad - sw / 2f, 148f * scale, avS, th)
    }
}

private fun drawDesktopMuseumHeader(
    g: Graphics2D, w: Float, pad: Float, headerH: Float, scale: Float, th: DPosterColors,
    bigTime: String, title: String, avatars: List<File>, extra: Int, roleLine: String,
    pageIndex: Int, pageCount: Int,
) {
    g.font = Font("Microsoft YaHei", Font.BOLD, (18f * scale).roundToInt().coerceAtLeast(9))
    g.color = th.accent
    val tag = if (pageCount > 1) "EXHIBITION / PART %02d OF %02d".format(pageIndex, pageCount) else "EXHIBITION / ARCHIVE"
    g.drawString(tag, pad, 88f * scale)

    val rightRes = when {
        avatars.isEmpty() -> 0f
        avatars.size == 1 -> 186f * scale
        avatars.size == 2 && extra == 0 -> 332f * scale
        else -> 280f * scale
    }
    val maxLW = (w - pad * 2f - rightRes).coerceAtLeast(200f * scale)
    var cy = 104f * scale
    if (bigTime.isNotBlank()) {
        g.font = Font("Georgia", Font.BOLD, (132f * scale).roundToInt().coerceAtLeast(22))
        g.color = th.paper
        g.drawString(ellipsizeDesktop(bigTime, g, maxLW), pad, cy + 114f * scale)
        cy += 142f * scale
    }
    if (title.isNotBlank()) {
        g.font = Font("Microsoft YaHei", Font.BOLD, (38f * scale).roundToInt().coerceAtLeast(13))
        g.color = th.accent
        g.drawString(ellipsizeDesktop(title, g, maxLW), pad + 2f * scale, cy + 40f * scale)
        cy += 56f * scale
    }
    if (roleLine.isNotEmpty()) {
        g.font = Font("Microsoft YaHei", Font.PLAIN, (22f * scale).roundToInt().coerceAtLeast(10))
        g.color = th.muted
        g.drawString(ellipsizeDesktop(roleLine, g, maxLW), pad + 2f * scale, cy + 26f * scale)
    }

    val ringCol = Color(th.accent.red, th.accent.green, th.accent.blue, 115)
    if (avatars.size == 1) {
        val avS = 144f * scale
        val ax = w - pad - avS
        val ay = 108f * scale
        g.color = ringCol
        g.stroke = BasicStroke(1.5f * scale)
        g.draw(Ellipse2D.Float(ax - 11f * scale, ay - 11f * scale, avS + 22f * scale, avS + 22f * scale))
        drawDesktopCircleAvatar(g, avatars.first(), ax, ay, avS, th.accent, 4.5f * scale)
    } else if (avatars.size == 2 && extra == 0) {
        val avS = 132f * scale
        val gap = 32f * scale
        val rx = w - pad - avS - 8f * scale
        val lx = rx - avS - gap
        val ay = 114f * scale
        for ((idx, f) in avatars.withIndex()) {
            val ax = if (idx == 0) lx else rx
            g.color = ringCol
            g.stroke = BasicStroke(1.5f * scale)
            g.draw(Ellipse2D.Float(ax - 9f * scale, ay - 9f * scale, avS + 18f * scale, avS + 18f * scale))
            drawDesktopCircleAvatar(g, f, ax, ay, avS, th.accent, 4.2f * scale)
        }
    } else if (avatars.size >= 2) {
        val avS = 72f * scale
        val sw = dAvatarStackWidth(avatars.size, extra, avS)
        drawDesktopAvatarStack(g, avatars, extra, w - pad - sw / 2f, 178f * scale, avS, th)
    }

    val divY = headerH - 40f * scale
    g.color = ringCol
    g.stroke = BasicStroke(1.5f * scale)
    g.drawLine(pad.roundToInt(), divY.roundToInt(), (w / 2f - 20f * scale).roundToInt(), divY.roundToInt())
    g.drawLine((w / 2f + 20f * scale).roundToInt(), divY.roundToInt(), (w - pad).roundToInt(), divY.roundToInt())
    val r = 7f * scale
    val diamond = Path2D.Float().apply {
        moveTo(w / 2f, divY - r)
        lineTo(w / 2f + r, divY)
        lineTo(w / 2f, divY + r)
        lineTo(w / 2f - r, divY)
        closePath()
    }
    g.color = Color(th.accent.red, th.accent.green, th.accent.blue, 225)
    g.fill(diamond)
}

private fun drawDesktopMuseumFrame(g: Graphics2D, w: Float, h: Float, scale: Float, accent: Color) {
    val m = 28f * scale
    g.color = Color(accent.red, accent.green, accent.blue, 110)
    g.stroke = BasicStroke(1.5f * scale)
    g.draw(Rectangle2D.Float(m, m, w - m * 2f, h - m * 2f))
    val cLen = 26f * scale
    g.color = Color(accent.red, accent.green, accent.blue, 235)
    g.stroke = BasicStroke(4f * scale)
    val pts = arrayOf(
        floatArrayOf(m, m, 1f, 1f),
        floatArrayOf(w - m, m, -1f, 1f),
        floatArrayOf(m, h - m, 1f, -1f),
        floatArrayOf(w - m, h - m, -1f, -1f),
    )
    for (p in pts) {
        g.drawLine(p[0].roundToInt(), p[1].roundToInt(), (p[0] + p[2] * cLen).roundToInt(), p[1].roundToInt())
        g.drawLine(p[0].roundToInt(), p[1].roundToInt(), p[0].roundToInt(), (p[1] + p[3] * cLen).roundToInt())
    }
}

private fun drawDesktopEditorialFooter(g: Graphics2D, w: Float, h: Float, pad: Float, scale: Float, th: DPosterColors) {
    val fy = h - 108f * scale
    g.color = th.line
    g.stroke = BasicStroke(1.5f * scale)
    g.drawLine(pad.roundToInt(), (fy - 22f * scale).roundToInt(), (w - pad).roundToInt(), (fy - 22f * scale).roundToInt())
    g.font = Font("Microsoft YaHei", Font.BOLD, (18f * scale).roundToInt().coerceAtLeast(9))
    g.color = th.muted
    g.drawString("CURATED WITH GAOCANG", pad, fy + 10f * scale)
    g.font = Font("Microsoft YaHei", Font.PLAIN, (22f * scale).roundToInt().coerceAtLeast(10))
    g.color = th.paper
    g.drawString("稿仓 · 个人收藏画册", pad, fy + 44f * scale)

    val barW = 166f * scale
    val barH = 52f * scale
    var cx = w - pad - barW
    val barY = fy - 4f * scale
    val pat = intArrayOf(2, 1, 3, 1, 1, 2, 1, 3, 2, 1, 1, 2, 3, 1, 2, 1, 1, 3, 1, 2, 1, 2)
    val unit = barW / (pat.sum() + pat.size)
    g.color = Color(th.paper.red, th.paper.green, th.paper.blue, 195)
    for (i in pat.indices) {
        val bw = max(1.5f, pat[i] * unit)
        g.fill(Rectangle2D.Float(cx, barY, bw, barH))
        cx += (pat[i] + if (i % 3 == 0) 1.2f else 0.9f) * unit
    }
}

private fun dAvatarStackWidth(shown: Int, extra: Int, size: Float): Float {
    val total = shown + if (extra > 0) 1 else 0
    if (total <= 0) return 0f
    val step = if (total == 2) size * 1.18f else size * 0.72f
    return size + (total - 1) * step
}

private fun drawDesktopAvatarStack(
    g: Graphics2D, files: List<File>, extra: Int, centerX: Float, centerY: Float, size: Float, th: DPosterColors,
) {
    val total = files.size + if (extra > 0) 1 else 0
    val totalW = dAvatarStackWidth(files.size, extra, size)
    val step = if (total == 2) size * 1.18f else size * 0.72f
    var left = centerX - totalW / 2f
    val top = centerY - size / 2f
    val ringW = size * 0.065f
    for (f in files) {
        g.color = th.bg
        g.fill(Ellipse2D.Float(left - ringW, top - ringW, size + ringW * 2f, size + ringW * 2f))
        drawDesktopCircleAvatar(g, f, left, top, size, th.accent, ringW * 0.75f)
        left += step
    }
    if (extra > 0) {
        g.color = th.bg
        g.fill(Ellipse2D.Float(left - ringW, top - ringW, size + ringW * 2f, size + ringW * 2f))
        g.color = th.card
        g.fill(Ellipse2D.Float(left, top, size, size))
        g.color = th.accent
        g.stroke = BasicStroke(ringW * 0.75f)
        g.draw(Ellipse2D.Float(left, top, size, size))
        g.font = Font("Microsoft YaHei", Font.BOLD, (size * 0.36f).roundToInt().coerceAtLeast(10))
        val txt = "+$extra"
        val fm = g.fontMetrics
        g.drawString(txt, left + (size - fm.stringWidth(txt)) / 2f, centerY + (fm.ascent - fm.descent) / 2f)
    }
}

private fun drawDesktopTiltedPolaroid(g: Graphics2D, file: File, x: Float, y: Float, imgSize: Float, scale: Float, angleDeg: Double) {
    val b = 10f * scale
    val chin = 28f * scale
    val pw = imgSize + b * 2f
    val ph = imgSize + b + chin
    val oldTx = g.transform
    g.rotate(Math.toRadians(angleDeg), (x + pw / 2f).toDouble(), (y + ph / 2f).toDouble())
    g.color = Color(30, 24, 18, 42)
    g.fill(RoundRectangle2D.Float(x + 2f * scale, y + 7f * scale, pw, ph, 5f * scale, 5f * scale))
    g.color = Color(0xFF, 0xFD, 0xFA)
    g.fill(RoundRectangle2D.Float(x, y, pw, ph, 5f * scale, 5f * scale))
    val ir = Rectangle2D.Float(x + b, y + b, imgSize, imgSize)
    val bmp = decodeFileToBufferedImage(file)
    if (bmp != null) {
        val oc = g.clip
        g.clip = ir
        drawDesktopCenterCrop(g, bmp, ir)
        g.clip = oc
    }
    g.transform = oldTx

    // 和纸胶带
    val tapeTx = g.transform
    val tw = (imgSize * 0.44f).coerceAtLeast(44f * scale)
    val th = 19f * scale
    val tx = x + pw / 2f - tw / 2f
    val ty = y - 6f * scale
    g.rotate(Math.toRadians(if (angleDeg < 0.0) 6.0 else -6.0), (tx + tw / 2f).toDouble(), (ty + th / 2f).toDouble())
    g.color = Color(0xD8, 0xC6, 0xA8, 168)
    g.fill(Rectangle2D.Float(tx, ty, tw, th))
    g.transform = tapeTx
}

private fun drawDesktopCircleAvatar(g: Graphics2D, file: File, x: Float, y: Float, size: Float, border: Color, borderW: Float) {
    val bmp = decodeFileToBufferedImage(file) ?: return
    val ell = Ellipse2D.Float(x, y, size, size)
    val oc = g.clip
    g.clip = ell
    drawDesktopCenterCrop(g, bmp, Rectangle2D.Float(x, y, size, size))
    g.clip = oc
    g.color = border
    g.stroke = BasicStroke(borderW)
    g.draw(ell)
}

private fun drawDesktopCenterCrop(g: Graphics2D, bmp: BufferedImage, dst: Rectangle2D.Float) {
    val bw = bmp.width.toFloat()
    val bh = bmp.height.toFloat()
    if (bw <= 0f || bh <= 0f) return
    val sc = max(dst.width / bw, dst.height / bh)
    val dw = bw * sc
    val dh = bh * sc
    val dx = dst.x + (dst.width - dw) * 0.5f
    val dy = dst.y + (dst.height - dh) * 0.5f
    g.drawImage(bmp, dx.roundToInt(), dy.roundToInt(), dw.roundToInt(), dh.roundToInt(), null)
}

private fun drawDesktopGrain(g: Graphics2D, w: Int, h: Int, maxAlpha: Int) {
    val t = 128
    val tile = BufferedImage(t, t, BufferedImage.TYPE_INT_ARGB)
    val rng = Random(2026)
    val px = IntArray(t * t)
    for (i in px.indices) {
        val v = rng.nextInt(256)
        val a = rng.nextInt(maxAlpha + 1)
        px[i] = (a shl 24) or (v shl 16) or (v shl 8) or v
    }
    tile.setRGB(0, 0, t, t, px, 0, t)
    val oldComp = g.composite
    g.composite = AlphaComposite.SrcOver
    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            g.drawImage(tile, x, y, null)
            x += t
        }
        y += t
    }
    g.composite = oldComp
}

private fun readDesktopAspect(file: File, ver: Ver): Float {
    if (ver.w > 0 && ver.h > 0) return ver.h.toFloat() / ver.w.toFloat()
    val sz = DesktopImages.readBlobSize(file)
    return if (sz != null && sz.first > 0 && sz.second > 0) sz.second.toFloat() / sz.first.toFloat() else 4f / 3f
}

private fun ellipsizeDesktop(text: String, g: Graphics2D, maxW: Float): String {
    val fm = g.fontMetrics
    if (maxW <= 0f || fm.stringWidth(text) <= maxW) return text
    val el = "…"
    val ew = fm.stringWidth(el)
    var end = text.length
    while (end > 0 && fm.stringWidth(text.substring(0, end)) + ew > maxW) end--
    return if (end <= 0) el else text.substring(0, end) + el
}
