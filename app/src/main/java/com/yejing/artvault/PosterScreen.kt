package com.yejing.artvault

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.PrimaryButton
import com.yejing.artvault.ui.component.RoundIconButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 生成海报配置与实时预览页：
 * - 底部常驻实时区：模板风格、列数、主题底色（切换即实时重绘并持久化记住）
 * - 二级弹窗「内容设置」：年份/标题、角色头像、角色名、按月分隔、底部水印（仅点「确定」后一次性重绘）
 */
@Composable
fun PosterScreen(
    arts: List<Art>,
    lib: Library,
    tax: Taxonomy,
    filter: Filter,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = remember(ctx) { Prefs(ctx) }
    val petLabel = remember(prefs) { prefs.petLabel }
    val scope = rememberCoroutineScope()
    val appPalette = ThemeState.palette
    val pages = remember(arts) { splitPosterPages(arts) }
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

    // 实时样式区（持久化记忆）
    var style by remember {
        mutableStateOf(
            runCatching { PosterStyle.valueOf(prefs.posterStyle) }.getOrDefault(PosterStyle.Editorial)
        )
    }
    var columns by remember { mutableIntStateOf(prefs.posterColumns) }
    var theme by remember {
        mutableStateOf(
            runCatching { PosterTheme.valueOf(prefs.posterTheme) }.getOrDefault(PosterTheme.FollowApp)
        )
    }

    // 二级弹窗内的内容与开关项（仅点「确定并渲染」后生效并触发重绘）
    var groupByMonth by remember { mutableStateOf(prefs.posterGroupByMonth) }
    var showWatermark by remember { mutableStateOf(prefs.posterShowWatermark) }
    var showAvatars by remember { mutableStateOf(prefs.posterShowAvatars) }
    var showRoleNames by remember { mutableStateOf(prefs.posterShowRoleNames) }
    var includePets by remember { mutableStateOf(prefs.posterIncludePets) }
    var swapDualRoles by remember { mutableStateOf(prefs.posterSwapDualRoles) }

    val defaults = remember(arts, filter, tax, includePets, swapDualRoles) {
        defaultPosterHeader(arts, filter, tax, includePets = includePets, swapDualRoles = swapDualRoles)
    }
    val initialDefaults = remember(arts, filter, tax) {
        defaultPosterHeader(arts, filter, tax, includePets = prefs.posterIncludePets, swapDualRoles = prefs.posterSwapDualRoles)
    }
    var bigTime by remember(initialDefaults) { mutableStateOf(initialDefaults.bigTime) }
    var title by remember(initialDefaults) { mutableStateOf(initialDefaults.title) }

    var showSettingsDialog by remember { mutableStateOf(false) }

    // 弹窗打开时优先收弹窗，否则关闭海报页
    BackHandler {
        if (showSettingsDialog) showSettingsDialog = false else onClose()
    }

    var previewBmp by remember { mutableStateOf<Bitmap?>(null) }
    var renderingPreview by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableStateOf<String?>(null) }
    var savedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }

    val resolvedColors = remember(theme, appPalette) { resolvePosterColors(theme, appPalette) }

    val baseConfig = remember(
        style, columns, theme, resolvedColors,
        groupByMonth, showWatermark, showAvatars, showRoleNames,
        bigTime, title, defaults,
    ) {
        PosterConfig(
            style = style,
            columns = columns,
            theme = theme,
            colors = resolvedColors,
            groupByMonth = groupByMonth,
            showWatermark = showWatermark,
            showAvatars = showAvatars,
            showRoleNames = showRoleNames,
            bigTime = bigTime.trim(),
            title = title.trim(),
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

    LaunchedEffect(activePageArts, previewConfig) {
        savedUris = emptyList()
        renderingPreview = true
        delay(80)
        val bmp = runCatching {
            renderPosterBitmap(
                arts = activePageArts,
                lib = lib,
                config = previewConfig,
                outputWidth = POSTER_PREVIEW_WIDTH,
            )
        }.getOrNull()
        val old = previewBmp
        previewBmp = bmp
        if (old != null && old !== bmp && !old.isRecycled) {
            old.recycle()
        }
        renderingPreview = false
    }

    DisposableEffect(Unit) {
        onDispose {
            val old = previewBmp
            previewBmp = null
            if (old != null && !old.isRecycled) old.recycle()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Ink)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // 顶栏：返回 + 标题 + 右上角「内容设置」按钮
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIconButton(GI.Back, onClick = onClose, size = 38.dp, iconSize = 18.dp)
                Spacer(Modifier.width(Space.m))
                Text(
                    "生成海报",
                    style = T.title,
                    color = Paper,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AccentC)
                        .border(1.dp, AccentC2, RoundedCornerShape(50))
                        .clickable { showSettingsDialog = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    GIcon(GI.Tune, Accent, size = 14.dp)
                    Text(
                        "内容设置",
                        style = T.label,
                        color = Accent,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            // 超出 4 张（240 件）上限提示条
            if (arts.size > POSTER_MAX_TOTAL_SLOTS) {
                Text(
                    "当前筛选共 ${arts.size} 件，超出 $POSTER_MAX_PAGES 张海报上限（$POSTER_MAX_TOTAL_SLOTS 件），已按当前排序收录前 $POSTER_MAX_TOTAL_SLOTS 件并均分为 $POSTER_MAX_PAGES 张。",
                    style = T.micro,
                    color = Accent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AccentC)
                        .border(1.dp, AccentC2, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }

            // 多页自动均分时的分页预览切换条
            if (pageCount > 1) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    pages.forEachIndexed { idx, pArts ->
                        ChipPill(
                            text = "第 ${idx + 1} 张",
                            badge = "${pArts.size}",
                            selected = safePage == idx,
                        ) {
                            currentPage = idx
                        }
                    }
                }
            }

            // 实时滚动预览区
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(CHigh)
                    .border(1.dp, Outline, RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = previewBmp
                if (bmp != null && !bmp.isRecycled) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "海报预览",
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp)),
                        )
                    }
                } else if (!renderingPreview) {
                    Text("当前筛选没有可展示的主图", style = T.label, color = Muted)
                }
                if (renderingPreview) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(50))
                            .background(CardBg.copy(alpha = 0.92f))
                            .border(1.dp, Outline, RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CircularProgressIndicator(Modifier.size(12.dp), color = Accent, strokeWidth = 1.8.dp)
                            Text("渲染中…", style = T.micro, color = OnMid, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }

            // 底部常驻实时区：单行三栏下拉控制（风格 / 列数 / 底色）+ 底部生成按钮，为上方海报预览留出更大画幅
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(CardBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoleSelector(
                        title = style.label,
                        modifier = Modifier.weight(1f),
                        active = true,
                        description = "海报风格，${style.label}",
                    ) {
                        PosterStyle.entries.map { st ->
                            RoleOption(st.label, selected = style == st) {
                                style = st
                                prefs.posterStyle = st.name
                            }
                        }
                    }
                    GraphDivider()
                    RoleSelector(
                        title = "${columns}列",
                        modifier = Modifier.weight(0.8f),
                        active = false,
                        description = "海报列数，${columns}列",
                    ) {
                        listOf(2, 3, 4).map { c ->
                            RoleOption("${c}列", selected = columns == c) {
                                columns = c
                                prefs.posterColumns = c
                            }
                        }
                    }
                    GraphDivider()
                    RoleSelector(
                        title = theme.label,
                        modifier = Modifier.weight(1f),
                        active = theme != PosterTheme.FollowApp,
                        description = "海报底色，${theme.label}",
                    ) {
                        PosterTheme.entries.map { t ->
                            RoleOption(t.label, selected = theme == t) {
                                theme = t
                                prefs.posterTheme = t.name
                            }
                        }
                    }
                }

                // 底部保存 / 分享按钮行
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val btnText = when {
                        exporting && exportProgress != null -> exportProgress!!
                        savedUris.isNotEmpty() && pageCount > 1 -> "已保存全部 $pageCount 张 · 重新生成"
                        savedUris.isNotEmpty() -> "已保存到相册 · 重新生成"
                        pageCount > 1 -> "生成并保存全部 $pageCount 张"
                        else -> "生成并保存到相册"
                    }
                    PrimaryButton(
                        text = btnText,
                        loading = exporting,
                        enabled = cappedCount > 0 && !exporting,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            scope.launch {
                                exporting = true
                                val uris = ArrayList<Uri>(pageCount)
                                val batchStamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
                                try {
                                    var startNo = 1
                                    for ((idx, pageArts) in pages.withIndex()) {
                                        exportProgress = if (pageCount > 1) "正在生成 ${idx + 1}/$pageCount…" else "正在生成…"
                                        val pageCfg = baseConfig.copy(
                                            pageIndex = idx + 1,
                                            pageCount = pageCount,
                                            startItemNumber = startNo,
                                        )
                                        val fullBmp = renderPosterBitmap(
                                            arts = pageArts,
                                            lib = lib,
                                            config = pageCfg,
                                            outputWidth = POSTER_EXPORT_WIDTH,
                                        )
                                        if (fullBmp != null) {
                                            try {
                                                val suffix = if (pageCount > 1) "_p${idx + 1}" else ""
                                                savePosterToGallery(ctx, fullBmp, batchStamp, suffix)?.let { uris += it }
                                            } finally {
                                                fullBmp.recycle()
                                            }
                                        }
                                        startNo += pageArts.size
                                    }
                                } finally {
                                    exporting = false
                                    exportProgress = null
                                }
                                if (uris.isNotEmpty()) {
                                    savedUris = uris
                                    val msg = if (pageCount > 1) {
                                        "已保存 ${uris.size}/$pageCount 张海报到相册 Pictures/GaoCang"
                                    } else {
                                        "已保存到相册 Pictures/GaoCang"
                                    }
                                    toast(ctx, msg)
                                } else {
                                    toast(ctx, "生成失败，请重试")
                                }
                            }
                        },
                    )
                    if (savedUris.isNotEmpty()) {
                        Box(
                            Modifier
                                .height(50.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(AccentC)
                                .border(1.dp, AccentC2, RoundedCornerShape(14.dp))
                                .clickable {
                                    val send = if (savedUris.size == 1) {
                                        Intent(Intent.ACTION_SEND).apply {
                                            type = "image/jpeg"
                                            putExtra(Intent.EXTRA_STREAM, savedUris.first())
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                    } else {
                                        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                            type = "image/jpeg"
                                            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(savedUris))
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                    }
                                    runCatching {
                                        ctx.startActivity(Intent.createChooser(send, "分享海报"))
                                    }
                                }
                                .padding(horizontal = 18.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                if (savedUris.size > 1) "分享(${savedUris.size})" else "分享",
                                style = T.body,
                                color = Accent,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }

        // 二级设置弹窗：编辑文字与显示开关，仅点击「确定并渲染」后才一次性重新渲染
        if (showSettingsDialog) {
            PosterSettingsDialog(
                arts = arts,
                filter = filter,
                tax = tax,
                petLabel = petLabel,
                initBigTime = bigTime,
                initTitle = title,
                initShowAvatars = showAvatars,
                initShowRoleNames = showRoleNames,
                initIncludePets = includePets,
                initSwapDualRoles = swapDualRoles,
                initGroupByMonth = groupByMonth,
                initShowWatermark = showWatermark,
                onDismiss = { showSettingsDialog = false },
                onConfirm = { nextTime, nextTitle, nextAvatars, nextNames, nextPets, nextSwap, nextMonth, nextWatermark ->
                    bigTime = nextTime
                    title = nextTitle
                    showAvatars = nextAvatars
                    showRoleNames = nextNames
                    includePets = nextPets
                    swapDualRoles = nextSwap
                    groupByMonth = nextMonth
                    showWatermark = nextWatermark
                    prefs.posterShowAvatars = nextAvatars
                    prefs.posterShowRoleNames = nextNames
                    prefs.posterIncludePets = nextPets
                    prefs.posterSwapDualRoles = nextSwap
                    prefs.posterGroupByMonth = nextMonth
                    prefs.posterShowWatermark = nextWatermark
                    showSettingsDialog = false
                },
            )
        }
    }
}

@Composable
private fun PosterSettingsDialog(
    arts: List<Art>,
    filter: Filter,
    tax: Taxonomy,
    petLabel: String,
    initBigTime: String,
    initTitle: String,
    initShowAvatars: Boolean,
    initShowRoleNames: Boolean,
    initIncludePets: Boolean,
    initSwapDualRoles: Boolean,
    initGroupByMonth: Boolean,
    initShowWatermark: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (
        bigTime: String,
        title: String,
        showAvatars: Boolean,
        showRoleNames: Boolean,
        includePets: Boolean,
        swapDualRoles: Boolean,
        groupByMonth: Boolean,
        showWatermark: Boolean,
    ) -> Unit,
) {
    var draftTime by remember { mutableStateOf(initBigTime) }
    var draftTitle by remember { mutableStateOf(initTitle) }
    var draftAvatars by remember { mutableStateOf(initShowAvatars) }
    var draftNames by remember { mutableStateOf(initShowRoleNames) }
    var draftPets by remember { mutableStateOf(initIncludePets) }
    var draftSwap by remember { mutableStateOf(initSwapDualRoles) }
    var draftMonth by remember { mutableStateOf(initGroupByMonth) }
    var draftWatermark by remember { mutableStateOf(initShowWatermark) }

    val draftPreviewMeta = remember(arts, filter, tax, draftPets, draftSwap) {
        defaultPosterHeader(arts, filter, tax, includePets = draftPets, swapDualRoles = draftSwap)
    }
    val avatarCount = draftPreviewMeta.avatarFiles.size + draftPreviewMeta.extraAvatarCount
    val roleCount = draftPreviewMeta.roleNames.size
    val isDualRoles = draftPreviewMeta.avatarFiles.size == 2 && draftPreviewMeta.extraAvatarCount == 0

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x88141210))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .imePadding()
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(CardBg)
                .border(1.dp, Outline, RoundedCornerShape(20.dp))
                .pointerInput(Unit) { detectTapGestures { /* 拦截防穿透到遮罩 */ } }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            Text(
                "海报内容设置",
                style = T.title,
                color = Paper,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(14.dp))

            // 年份/时间 + 标题输入框
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(0.38f)) {
                    Text("时间大标", style = T.micro, color = Muted)
                    Spacer(Modifier.height(5.dp))
                    PosterTextField(
                        value = draftTime,
                        onValueChange = { draftTime = it },
                        placeholder = "如 2026",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Column(Modifier.weight(0.62f)) {
                    Text("海报标题", style = T.micro, color = Muted)
                    Spacer(Modifier.height(5.dp))
                    PosterTextField(
                        value = draftTitle,
                        onValueChange = { draftTitle = it },
                        placeholder = "留空则不显示",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Ink)
                    .padding(horizontal = 14.dp, vertical = 2.dp),
            ) {
                SettingRow(
                    when {
                        avatarCount > 2 -> "显示角色头像（$avatarCount 人头像栈）"
                        avatarCount == 2 -> "显示角色头像（双人对称）"
                        else -> "显示角色头像"
                    },
                    trailing = { CompactSwitch(checked = draftAvatars) },
                    onClick = { draftAvatars = !draftAvatars },
                )
                if (draftAvatars && isDualRoles) {
                    val dualHint = if (draftPreviewMeta.roleNames.size >= 2) {
                        "左：${draftPreviewMeta.roleNames[0]}  ·  右：${draftPreviewMeta.roleNames[1]}"
                    } else null
                    HairLine(color = OutlineSoft)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { draftSwap = !draftSwap }
                            .padding(vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "互换双人头像左右",
                                style = T.body,
                                color = Paper,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (dualHint != null) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    dualHint,
                                    style = T.micro,
                                    color = Muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.width(Space.s))
                        CompactSwitch(checked = draftSwap)
                    }
                }
                HairLine(color = OutlineSoft)
                SettingRow(
                    if (roleCount > 0) "显示角色名（$roleCount 位）" else "显示角色名",
                    trailing = { CompactSwitch(checked = draftNames) },
                    onClick = { draftNames = !draftNames },
                )
                HairLine(color = OutlineSoft)
                SettingRow(
                    "包含${petLabel}角色",
                    trailing = { CompactSwitch(checked = draftPets) },
                    onClick = { draftPets = !draftPets },
                )
                HairLine(color = OutlineSoft)
                SettingRow(
                    "按月分隔时间轴",
                    trailing = { CompactSwitch(checked = draftMonth) },
                    onClick = { draftMonth = !draftMonth },
                )
                HairLine(color = OutlineSoft)
                SettingRow(
                    "显示底部水印落款",
                    trailing = { CompactSwitch(checked = draftWatermark) },
                    onClick = { draftWatermark = !draftWatermark },
                )
            }

            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CHigh)
                        .border(1.dp, Outline, RoundedCornerShape(12.dp))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("取消", style = T.body, color = OnMid, maxLines = 1, softWrap = false)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Accent)
                        .clickable {
                            onConfirm(
                                draftTime,
                                draftTitle,
                                draftAvatars,
                                draftNames,
                                draftPets,
                                draftSwap,
                                draftMonth,
                                draftWatermark,
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "确定并渲染",
                        style = T.body,
                        color = OnAccent,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun PosterTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Ink)
            .border(1.dp, Outline, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            Text(placeholder, style = T.label, color = Muted, maxLines = 1)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = T.label.copy(color = Paper),
            cursorBrush = SolidColor(Accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
