package com.yejing.artvault.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.yejing.artvault.Art
import com.yejing.artvault.ArtKind
import com.yejing.artvault.Dates
import com.yejing.artvault.FolderBook
import com.yejing.artvault.FolderImportOptions
import com.yejing.artvault.FolderScanSummary
import com.yejing.artvault.ImportForm
import com.yejing.artvault.MergeChoices
import com.yejing.artvault.MergeEdge
import com.yejing.artvault.MergePreview
import com.yejing.artvault.MergePrice
import com.yejing.artvault.previewMerge
import com.yejing.artvault.KindFilter
import com.yejing.artvault.SYS_NON_ART_DERIVED
import com.yejing.artvault.SYS_NON_ART_PICREW
import com.yejing.artvault.SYS_NON_ART_SHEET
import com.yejing.artvault.VerEdit
import com.yejing.artvault.artistPool
import com.yejing.artvault.formatFileSize
import com.yejing.artvault.inferInverseLinkLabel
import com.yejing.artvault.linkPairPresets
import com.yejing.artvault.preScanLocalFolder
import com.yejing.artvault.singleSideLinkLabels
import com.yejing.artvault.tagPool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
private fun DModalCard(
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    widthDp: Int = 620,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(widthDp.dp)
                .glassModalSurface(shape = RoundedCornerShape(18.dp))
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = Paper, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    if (!subtitle.isNullOrBlank()) {
                        Text(subtitle, color = Muted, fontSize = 12.sp)
                    }
                }
                DIconButton(DI.Close, onClick = onDismiss)
            }
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

// ── 1. 拖拽 / Ctrl+V / 选图入库工作台（全面接入日历时间、分组选签与画师选择弹窗） ──

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopImportDialog(
    state: DesktopVaultState,
    files: List<File>,
    onDismiss: () -> Unit,
) {
    val canAppend = state.focusedArt != null
    var mode by remember {
        mutableStateOf(
            if (files.size > 1) DesktopImportMode.MultiVersion else DesktopImportMode.Separate
        )
    }
    var kind by remember { mutableStateOf(ArtKind.Artwork) }
    var title by remember { mutableStateOf("") }
    var artistList by remember { mutableStateOf<List<String>>(emptyList()) }
    var shareTexts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var selfMade by remember { mutableStateOf(false) }
    var priceStr by remember { mutableStateOf("") }
    var platform by remember { mutableStateOf("") }
    var worldId by remember { mutableStateOf<String?>(null) }
    var folderId by remember { mutableStateOf<String?>(null) }
    var roleIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var chosenTags by remember { mutableStateOf<List<String>>(emptyList()) }
    var note by remember { mutableStateOf("") }
    val guessedDate = remember(files) {
        val ms = files.firstOrNull()?.lastModified()?.takeIf { it > 0 }
        if (ms != null) {
            Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
        } else Dates.now()
    }
    var receivedAt by remember { mutableStateOf(guessedDate) }
    var dateTouched by remember { mutableStateOf(false) }

    var showDatePicker by remember { mutableStateOf(false) }
    var showArtistPicker by remember { mutableStateOf(false) }
    var showTagPicker by remember { mutableStateOf(false) }

    val artistPoolList = remember(state.arts, state.artists.all) { artistPool(state.arts, state.artists) }
    val tagPoolList = remember(state.arts, state.tags.all) { tagPool(state.arts, state.tags) }

    DModalCard(
        title = "图片入库工作台 (${files.size} 张)",
        subtitle = "自动流式计算 SHA-256 去重并生成 .w640.webp 缩略图",
        onDismiss = onDismiss,
        widthDp = 680,
    ) {
        Column(
            modifier = Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(files) { f ->
                    val bmp = rememberThumbBitmap(f)
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(74.dp)) {
                        Box(
                            Modifier.size(72.dp).clip(RoundedCornerShape(8.dp)).background(CHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (bmp != null) {
                                Image(bmp, f.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                        }
                        Text(f.name, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            DSectionLabel("入库方式")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DChip(DesktopImportMode.Separate.label, mode == DesktopImportMode.Separate) { mode = DesktopImportMode.Separate }
                if (files.size > 1) {
                    DChip(DesktopImportMode.MultiVersion.label, mode == DesktopImportMode.MultiVersion) { mode = DesktopImportMode.MultiVersion }
                }
                if (canAppend) {
                    DChip("追加到「${state.focusedArt!!.title.ifBlank { "当前稿件" }}」", mode == DesktopImportMode.AppendToSelected) {
                        mode = DesktopImportMode.AppendToSelected
                    }
                }
            }

            if (mode != DesktopImportMode.AppendToSelected) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DChip("普通稿件", kind == ArtKind.Artwork) {
                        kind = ArtKind.Artwork
                        folderId = null
                    }
                    DChip("非稿件（制品/捏人/表格）", kind == ArtKind.NonArt) {
                        kind = ArtKind.NonArt
                        folderId = state.folders.defaultNonArtFolder()?.id
                    }
                }

                DTextField(title, { title = it }, "标题（选填）")

                if (kind == ArtKind.Artwork) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DTextField(
                            value = priceStr,
                            onValueChange = { priceStr = it.filter(Char::isDigit) },
                            placeholder = if (mode == DesktopImportMode.Separate && files.size > 1) "本批总价（元，自动均摊）" else "价格（元，0=免费）",
                            modifier = Modifier.weight(1f),
                        )
                        DTextField(platform, { platform = it }, "平台（如 米画师）", modifier = Modifier.weight(1f))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(CHigh)
                            .border(1.dp, Outline, RoundedCornerShape(8.dp))
                            .clickable { showArtistPicker = true }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val disp = when {
                            selfMade -> "画师：自制"
                            artistList.isNotEmpty() -> "画师：${artistList.joinToString(" / ")}"
                            else -> "点击选择或新建画师（支持多人合作）…"
                        }
                        Text(disp, color = if (!selfMade && artistList.isEmpty()) Muted else Paper, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                        DIcon(DI.ChevronDown, Muted, size = 14.dp)
                    }
                    if (!selfMade && artistList.size >= 2) {
                        DesktopArtistSharesCard(
                            artists = artistList,
                            shareTexts = shareTexts,
                            totalPriceText = priceStr,
                            onShareChange = { nm, digits ->
                                val next = if (digits.isEmpty()) shareTexts - nm else shareTexts + (nm to digits)
                                shareTexts = next
                                val filled = artistList.mapNotNull { n -> next[n]?.toLongOrNull() }
                                if (filled.size == artistList.size && priceStr.isBlank()) {
                                    priceStr = filled.sum().toString()
                                }
                            },
                            onSplitEvenly = {
                                val t = priceStr.trim().toLongOrNull() ?: return@DesktopArtistSharesCard
                                shareTexts = com.yejing.artvault.splitMoneyEvenly(t, artistList).mapValues { it.value.toString() }
                            },
                            onSyncTotalFromSum = { sum -> priceStr = sum.toString() },
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CHigh)
                            .border(1.dp, Outline, RoundedCornerShape(8.dp))
                            .clickable { showDatePicker = true }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DIcon(DI.Calendar, Accent, size = 14.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("收稿时间：$receivedAt", color = Paper, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                        Text(if (dateTouched) "已确认" else "文件推断", color = if (dateTouched) Mint else Amber, fontSize = 11.sp)
                    }
                    if (!dateTouched) {
                        DChip("就是这个", selected = true, accentColor = Amber) { dateTouched = true }
                    }
                }

                if (state.tax.worlds.isNotEmpty()) {
                    DSectionLabel("世界观")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        DChip("未分", worldId == null) { worldId = null }
                        state.tax.worlds.forEach { w -> DChip(w.name, worldId == w.id) { worldId = w.id } }
                    }
                }

                val availFolders = if (kind == ArtKind.NonArt) state.folders.nonArtFolders else state.folders.artworkFolders
                if (availFolders.isNotEmpty()) {
                    DSectionLabel(if (kind == ArtKind.NonArt) "非稿件分类" else "归档文件夹")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (kind == ArtKind.Artwork) DChip("未分类", folderId == null) { folderId = null }
                        availFolders.forEach { f -> DChip(f.name, folderId == f.id) { folderId = f.id } }
                    }
                }

                if (state.tax.roles.isNotEmpty()) {
                    DSectionLabel("角色")
                    DesktopWorldRolePicker(
                        tax = state.tax,
                        activeWorldId = worldId,
                        selectedRoleIds = roleIds.toSet(),
                        onToggleRole = { r ->
                            roleIds = if (r.id in roleIds) roleIds - r.id else roleIds + r.id
                        },
                    )
                }

                DSectionLabel("标签")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(CHigh)
                        .border(1.dp, Outline, RoundedCornerShape(8.dp))
                        .clickable { showTagPicker = true }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (chosenTags.isEmpty()) "点击打开分组折叠选签器（选填）…" else chosenTags.joinToString("、") { "#$it" },
                        color = if (chosenTags.isEmpty()) Muted else Accent,
                        fontSize = 12.5.sp,
                        modifier = Modifier.weight(1f),
                    )
                    DIcon(DI.ChevronDown, Muted, size = 14.dp)
                }

                DTextField(note, { note = it }, "备注（选填）")
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            DButton("取消", onClick = onDismiss)
            Spacer(Modifier.width(8.dp))
            DButton("开始入库", primary = true, onClick = {
                val curShareMap = if (!selfMade && artistList.size >= 2) {
                    artistList.mapNotNull { nm -> shareTexts[nm]?.trim()?.toLongOrNull()?.let { nm to it } }.toMap()
                } else emptyMap()
                val form = ImportForm(
                    worldId = worldId,
                    folderId = folderId,
                    roleIds = roleIds,
                    title = title,
                    artist = if (selfMade) "" else artistList.firstOrNull().orEmpty(),
                    artists = if (selfMade) emptyList() else artistList,
                    artistPrices = curShareMap,
                    selfMade = selfMade,
                    platform = platform,
                    note = note,
                    priceTotal = priceStr.trim().takeIf { it.isNotEmpty() }?.toLongOrNull(),
                    receivedAt = receivedAt.ifBlank { Dates.now() },
                    dateGuessed = !dateTouched,
                    tags = chosenTags,
                    kind = kind,
                )
                state.importLocalFiles(files, mode, form, state.focusedArt?.id) { res ->
                    val msg = buildString {
                        if (mode == DesktopImportMode.MultiVersion && res.done > 0) append("已入库 1 件（${res.versions} 个版本）")
                        else if (res.done > 0) append("已入库 ${res.done} 项")
                        if (res.skipped > 0) append(" · 跳过重复 ${res.skipped} 张")
                        if (res.failed > 0) append(" · 失败 ${res.failed} 张(${res.firstError.orEmpty()})")
                    }.ifBlank { "没有新图片需要入库" }
                    state.showToast(msg)
                }
                onDismiss()
            })
        }
    }

    if (showDatePicker) {
        DesktopDateTimeDialog(
            initial = receivedAt,
            onDismiss = { showDatePicker = false },
            onConfirm = {
                receivedAt = it
                dateTouched = true
                showDatePicker = false
            },
        )
    }

    if (showArtistPicker) {
        DesktopMultiArtistPickerDialog(
            pool = artistPoolList,
            artists = state.artists,
            current = if (selfMade) emptyList() else artistList,
            selfMade = selfMade,
            onDismiss = { showArtistPicker = false },
            onConfirm = { picked ->
                artistList = picked
                shareTexts = shareTexts.filterKeys { it in picked }
                selfMade = false
                showArtistPicker = false
            },
            onSelectSelfMade = {
                artistList = emptyList()
                shareTexts = emptyMap()
                selfMade = true
                showArtistPicker = false
            },
        )
    }

    if (showTagPicker) {
        DesktopTagPickerDialog(
            pool = tagPoolList,
            tags = state.tags,
            current = chosenTags,
            tax = state.tax,
            activeRoleIds = roleIds.toSet(),
            autoFoldIrrelevantRoles = state.autoFoldRoleTagGroups,
            onDismiss = { showTagPicker = false },
            onConfirm = { chosenTags = it; showTagPicker = false },
        )
    }
}

// ── 2. 本地文件夹递归批量扫描工作台（与 Android FolderBatchImport 完整对齐） ──

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopFolderScanDialog(
    state: DesktopVaultState,
    srcDir: File,
    onDismiss: () -> Unit,
) {
    var includeSubdirs by remember { mutableStateOf(true) }
    var mapSubfolder by remember { mutableStateOf(true) }
    var useFileNameAsTitle by remember { mutableStateOf(false) }
    var fallbackFolderId by remember { mutableStateOf<String?>(null) }
    var worldId by remember { mutableStateOf<String?>(null) }
    var artist by remember { mutableStateOf("") }
    var selfMade by remember { mutableStateOf(false) }
    var chosenTags by remember { mutableStateOf<List<String>>(emptyList()) }

    var scanning by remember { mutableStateOf(true) }
    var summary by remember { mutableStateOf<FolderScanSummary?>(null) }
    var askNonImageConfirm by remember { mutableStateOf(false) }
    var showArtistPicker by remember { mutableStateOf(false) }
    var showTagPicker by remember { mutableStateOf(false) }

    val artistPoolList = remember(state.arts, state.artists.all) { artistPool(state.arts, state.artists) }
    val tagPoolList = remember(state.arts, state.tags.all) { tagPool(state.arts, state.tags) }

    LaunchedEffect(srcDir, includeSubdirs) {
        scanning = true
        summary = withContext(Dispatchers.IO) {
            preScanLocalFolder(
                srcDir = srcDir,
                vaultRoot = state.root,
                includeSubdirs = includeSubdirs,
                // 桌面端 Skia 解码管线支持 PNG/JPG/WebP/GIF/BMP，把不支持的格式归入非图片防呆统计
                supportAvif = false,
            )
        }
        scanning = false
    }

    fun startImport(sum: FolderScanSummary) {
        val opts = FolderImportOptions(
            includeSubdirs = includeSubdirs,
            mapSubfolderToArchive = includeSubdirs && mapSubfolder,
            useFileNameAsTitle = useFileNameAsTitle,
            fallbackFolderId = fallbackFolderId,
            worldId = worldId,
            artist = artist,
            selfMade = selfMade,
            tags = chosenTags,
        )
        state.importScannedFolderBatch(sum, opts) { res ->
            val msg = buildString {
                append("扫描完成：新增 ${res.done} 件")
                if (res.skipped > 0) append(" · 跳过已在库 ${res.skipped} 张")
                if (res.failed > 0) append(" · 失败 ${res.failed} 张(${res.firstError.orEmpty()})")
            }
            state.showToast(msg)
        }
        onDismiss()
    }

    DModalCard(
        title = "批量扫描文件夹 · ${srcDir.name}",
        subtitle = srcDir.absolutePath,
        onDismiss = onDismiss,
        widthDp = 620,
    ) {
        Column(
            modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 扫描统计卡片
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(CHigh)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val sum = summary
                if (scanning || sum == null) {
                    Text("正在扫描目录结构…", color = OnMid, fontSize = 12.5.sp)
                } else {
                    Text(
                        "共发现图片 ${sum.images.size} 张（合计 ${formatFileSize(sum.totalImageBytes).ifBlank { "0 B" }}）",
                        color = if (sum.images.isNotEmpty()) Accent else Warn,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (sum.subDirNames.isNotEmpty()) {
                        Text(
                            "包含 ${sum.subDirNames.size} 个一级子文件夹：${sum.subDirNames.take(8).joinToString("、")}${if (sum.subDirNames.size > 8) " 等" else ""}",
                            color = OnMid,
                            fontSize = 11.5.sp,
                        )
                    }
                    if (sum.nonImageCount > 0) {
                        Text(
                            "另有 ${sum.nonImageCount} 个非图片文件（${sum.extSummary()}），入库时将安全跳过且不改动源目录",
                            color = Amber,
                            fontSize = 11.5.sp,
                        )
                    }
                }
            }

            // 扫描与归档规则
            DSectionLabel("扫描与目录归档策略")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DChip(if (includeSubdirs) "✓ 包含所有子文件夹" else "仅扫当前层目录", selected = includeSubdirs) {
                    includeSubdirs = !includeSubdirs
                }
                if (includeSubdirs) {
                    DChip(
                        if (mapSubfolder) "✓ 按一级子目录名自动建/归入归档文件夹" else "不按子目录自动归档",
                        selected = mapSubfolder,
                    ) {
                        mapSubfolder = !mapSubfolder
                    }
                }
                DChip(if (useFileNameAsTitle) "✓ 用文件名作标题" else "标题留空待整理", selected = useFileNameAsTitle) {
                    useFileNameAsTitle = !useFileNameAsTitle
                }
            }
            if (includeSubdirs && mapSubfolder) {
                Text(
                    "说明：子目录名为「制品 / 捏人 / 表格」或已有非稿件分类名时自动归入非稿件；「未分类」或根目录散图归入下方默认归档。",
                    color = Muted,
                    fontSize = 11.sp,
                )
            }

            // 默认归档文件夹（散图或未开子目录映射时生效）
            DSectionLabel(if (includeSubdirs && mapSubfolder) "根目录散图的默认归档" else "统一归入归档文件夹")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                DChip("未分类", fallbackFolderId == null) { fallbackFolderId = null }
                state.folders.artworkFolders.forEach { f ->
                    DChip(f.name, fallbackFolderId == f.id) { fallbackFolderId = f.id }
                }
            }

            if (state.tax.worlds.isNotEmpty()) {
                DSectionLabel("统一赋予世界观（选填）")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    DChip("不指定", worldId == null) { worldId = null }
                    state.tax.worlds.forEach { w -> DChip(w.name, worldId == w.id) { worldId = w.id } }
                }
            }

            DSectionLabel("统一画师与标签（选填）")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(CHigh)
                        .border(1.dp, Outline, RoundedCornerShape(8.dp))
                        .clickable { showArtistPicker = true }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val disp = when {
                        selfMade -> "画师：自制"
                        artist.isNotBlank() -> "画师：$artist"
                        else -> "选择画师（不填）"
                    }
                    Text(disp, color = if (!selfMade && artist.isBlank()) Muted else Paper, fontSize = 12.sp, modifier = Modifier.weight(1f))
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(CHigh)
                        .border(1.dp, Outline, RoundedCornerShape(8.dp))
                        .clickable { showTagPicker = true }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (chosenTags.isEmpty()) "选择标签（不填）" else chosenTags.joinToString("、") { "#$it" },
                        color = if (chosenTags.isEmpty()) Muted else Accent,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        val sum = summary
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            DButton("取消", onClick = onDismiss)
            Spacer(Modifier.width(8.dp))
            DButton(
                text = if (sum != null && sum.images.isNotEmpty()) "导入 ${sum.images.size} 张图片" else "无可导入图片",
                primary = true,
                enabled = !scanning && sum != null && sum.images.isNotEmpty(),
                onClick = {
                    val s = sum ?: return@DButton
                    if (s.nonImageCount > 0) {
                        askNonImageConfirm = true
                    } else {
                        startImport(s)
                    }
                },
            )
        }
    }

    // 非图片文件防呆二次确认弹窗
    if (askNonImageConfirm && summary != null) {
        val s = summary!!
        DModalCard(
            title = "检测到非图片文件",
            subtitle = "所选目录内含有 ${s.nonImageCount} 个非图片文件（${s.extSummary()}）。稿仓将自动忽略它们且绝不修改源目录，仅复制导入识别到的 ${s.images.size} 张图片。",
            onDismiss = { askNonImageConfirm = false },
            widthDp = 440,
        ) {
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                DButton("返回调整", onClick = { askNonImageConfirm = false })
                Spacer(Modifier.width(8.dp))
                DButton("确认仅导入图片 (${s.images.size} 张)", primary = true, onClick = {
                    askNonImageConfirm = false
                    startImport(s)
                })
            }
        }
    }

    if (showArtistPicker) {
        DesktopArtistPickerDialog(
            pool = artistPoolList,
            artists = state.artists,
            current = artist,
            selfMade = selfMade,
            onDismiss = { showArtistPicker = false },
            onSelectArtist = { artist = it; selfMade = false; showArtistPicker = false },
            onSelectSelfMade = { artist = ""; selfMade = true; showArtistPicker = false },
            onClear = { artist = ""; selfMade = false; showArtistPicker = false },
        )
    }

    if (showTagPicker) {
        DesktopTagPickerDialog(
            pool = tagPoolList,
            tags = state.tags,
            current = chosenTags,
            tax = state.tax,
            onDismiss = { showTagPicker = false },
            onConfirm = { chosenTags = it; showTagPicker = false },
        )
    }
}

// ── 3. 版本管理弹窗（含追加 / 拆出为独立新稿 / 并入其他已有稿件） ──────────────

@Composable
fun DesktopVersionManagerDialog(
    state: DesktopVaultState,
    artId: String,
    onDismiss: () -> Unit,
) {
    val art = state.arts.firstOrNull { it.id == artId } ?: return
    val edits = remember(art.id, art.versions) {
        mutableStateListOf<VerEdit>().apply {
            art.versions.sortedByDescending { it.isPrimary }.forEachIndexed { idx, v ->
                add(VerEdit(blob = v.blob, label = v.label, uid = v.id.ifBlank { "${v.blob}_$idx" }, id = v.id))
            }
        }
    }
    var splitPicks by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pickingMoveTarget by remember { mutableStateOf(false) }

    if (pickingMoveTarget && splitPicks.isNotEmpty() && splitPicks.size < art.versions.size) {
        DesktopMoveVersionsTargetModal(
            state = state,
            srcArt = art,
            verIds = splitPicks.toList(),
            onBack = { pickingMoveTarget = false },
            onConfirmTarget = { dstArtId ->
                state.moveVersionsToExistingArt(art.id, dstArtId, splitPicks.toList())
                onDismiss()
            },
        )
        return
    }

    DModalCard(
        title = "版本管理 · ${art.title.ifBlank { "未命名" }}",
        subtitle = "调整版本名称、排序、主图，或勾选部分版本拆出为新稿 / 并入其他已有稿件",
        onDismiss = onDismiss,
        widthDp = 680,
    ) {
        LazyColumn(
            modifier = Modifier.heightIn(max = 390.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(edits, key = { _, e -> e.uid }) { idx, e ->
                val ver = art.versions.firstOrNull { it.id == e.id || it.blob == e.blob }
                val blobFile = ver?.let { state.lib?.blob(it) }
                val thumb = ver?.let { state.lib?.thumb(it)?.takeIf { f -> f.isFile } ?: blobFile }
                val bmp = rememberThumbBitmap(thumb)
                val metaLine = remember(ver, blobFile) {
                    if (ver == null) ""
                    else buildList {
                        if (ver.w > 0 && ver.h > 0) add("${ver.w}×${ver.h}")
                        if (ver.ext.isNotBlank()) add(ver.ext.uppercase())
                        if (ver.hasAlpha) add("透明底")
                        blobFile?.takeIf { it.isFile }?.length()?.let { len ->
                            formatFileSize(len).takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }.joinToString(" · ")
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CHigh)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(54.dp).clip(RoundedCornerShape(6.dp)).background(CardBg)) {
                        if (bmp != null) Image(bmp, e.label, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        DTextField(
                            value = e.label,
                            onValueChange = { edits[idx] = e.copy(label = it) },
                            placeholder = "版本名（如：带背景 / 透明底 / 无字）",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (metaLine.isNotEmpty()) {
                            Text(metaLine, color = Muted, fontSize = 10.5.sp, maxLines = 1)
                        }
                    }
                    DChip(if (idx == 0) "主图★" else "设主图", idx == 0) {
                        if (idx > 0) {
                            val item = edits.removeAt(idx)
                            edits.add(0, item)
                        }
                    }
                    DButton("↑", enabled = idx > 0, onClick = {
                        val item = edits.removeAt(idx)
                        edits.add(idx - 1, item)
                    })
                    DButton("↓", enabled = idx < edits.lastIndex, onClick = {
                        val item = edits.removeAt(idx)
                        edits.add(idx + 1, item)
                    })
                    if (edits.size > 1 && e.id.isNotBlank()) {
                        val picked = e.id in splitPicks
                        DChip(if (picked) "已勾选" else "勾选", picked) {
                            splitPicks = if (picked) splitPicks - e.id else splitPicks + e.id
                        }
                    }
                    DIconButton(
                        icon = DI.Trash,
                        tint = if (edits.size > 1) Warn else Muted,
                        onClick = {
                            if (edits.size > 1) {
                                splitPicks = splitPicks - e.id
                                edits.removeAt(idx)
                            }
                        },
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        val canMoveOrSplit = splitPicks.isNotEmpty() && splitPicks.size < art.versions.size && splitPicks.size < edits.size
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DButton("+ 追加新版本", onClick = {
                val picked = DesktopOsActions.pickImageFiles("选择要追加的版本图片")
                if (picked.isNotEmpty()) {
                    state.importLocalFiles(picked, DesktopImportMode.AppendToSelected, ImportForm(), art.id) { res ->
                        state.showToast("已追加 ${res.done} 个版本" + if (res.skipped > 0) "（跳过重复 ${res.skipped}）" else "")
                    }
                    onDismiss()
                }
            })
            if (canMoveOrSplit) {
                DButton("拆出为新稿 (${splitPicks.size})", onClick = {
                    state.splitVersionsOut(art.id, splitPicks.toList())
                    onDismiss()
                })
                DButton("并入其他稿件 (${splitPicks.size})…", onClick = {
                    pickingMoveTarget = true
                })
            }
            Spacer(Modifier.weight(1f))
            DButton("取消", onClick = onDismiss)
            DButton("保存", primary = true, onClick = {
                val hasDeletion = edits.size < art.versions.size
                state.saveVersions(art, edits.toList(), 0, hasDeletion)
                onDismiss()
            })
        }
    }
}

@Composable
private fun DesktopMoveVersionsTargetModal(
    state: DesktopVaultState,
    srcArt: Art,
    verIds: List<String>,
    onBack: () -> Unit,
    onConfirmTarget: (dstArtId: String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var kindFilter by remember { mutableStateOf(KindFilter.All) }
    var sameRoleOnly by remember { mutableStateOf(false) }
    var targetArtId by remember { mutableStateOf<String?>(null) }

    val srcRoles = remember(srcArt.roleIds) { srcArt.roleIds.toHashSet() }
    val poolWithoutSelf = remember(state.arts, srcArt.id) { state.arts.filter { it.id != srcArt.id } }
    val sameRoleCount = remember(poolWithoutSelf, srcRoles) {
        if (srcRoles.isEmpty()) 0 else poolWithoutSelf.count { a -> a.roleIds.any { it in srcRoles } }
    }

    val candidates = remember(poolWithoutSelf, query, kindFilter, sameRoleOnly, srcRoles) {
        val q = query.trim().lowercase()
        poolWithoutSelf.asSequence()
            .filter { a ->
                (kindFilter == KindFilter.All ||
                    (kindFilter == KindFilter.Artwork && a.kind == ArtKind.Artwork) ||
                    (kindFilter == KindFilter.NonArt && a.kind == ArtKind.NonArt)) &&
                    (!sameRoleOnly || srcRoles.isEmpty() || a.roleIds.any { it in srcRoles }) &&
                    (q.isEmpty() || state.names.searchText(a, state.tax).contains(q))
            }
            .sortedByDescending { Dates.sortKey(it.receivedAt) }
            .take(160)
            .toList()
    }

    val selectedTarget = remember(targetArtId, state.arts) {
        targetArtId?.let { id -> state.arts.firstOrNull { it.id == id } }
    }
    val srcName = srcArt.title.ifBlank { "未命名" }

    DModalCard(
        title = "将 ${verIds.size} 个版本并入其他稿件",
        subtitle = if (selectedTarget != null) {
            "即将从「$srcName」移入「${selectedTarget.title.ifBlank { "未命名" }}」（源稿保留剩余 ${srcArt.versions.size - verIds.size} 版，可按 Ctrl+Z 撤销）"
        } else {
            "选择要接收这 ${verIds.size} 个版本的目标条目（源稿「$srcName」仍保留其余 ${srcArt.versions.size - verIds.size} 个版本）"
        },
        onDismiss = onBack,
        widthDp = 700,
    ) {
        DTextField(query, { query = it }, "搜索目标标题、角色、画师、标签…", modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            KindFilter.entries.forEach { k ->
                DChip(k.label, kindFilter == k) { kindFilter = k }
            }
            if (sameRoleCount > 0) {
                DChip("同角色 ($sameRoleCount)", sameRoleOnly) { sameRoleOnly = !sameRoleOnly }
            }
        }

        Spacer(Modifier.height(10.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.fillMaxWidth().height(350.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 8.dp),
        ) {
            items(candidates, key = { it.id }) { a ->
                val sel = a.id == targetArtId
                val sameRole = srcRoles.isNotEmpty() && a.roleIds.any { it in srcRoles }
                val pv = a.primary
                val tf = pv?.let { state.lib?.thumb(it)?.takeIf { f -> f.isFile } ?: state.lib?.blob(it) }
                val bmp = rememberThumbBitmap(tf)
                val badgeText = when {
                    a.kind == ArtKind.NonArt -> state.folders.byId(a.folderId)?.name ?: "非稿件"
                    !sameRoleOnly && sameRole -> "同角色"
                    else -> null
                }
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (sel) AccentC else CHigh)
                        .border(if (sel) 2.dp else 1.dp, if (sel) Accent else OutlineSoft, RoundedCornerShape(10.dp))
                        .clickable { targetArtId = if (sel) null else a.id }
                        .padding(6.dp),
                ) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(Ink)) {
                        if (bmp != null) Image(bmp, a.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        if (badgeText != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(4.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Ink60)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    badgeText,
                                    color = if (badgeText == "同角色") Amber else Paper,
                                    fontSize = 9.5.sp,
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Ink60)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            Text("${a.versions.size}版", color = Paper, fontSize = 9.5.sp)
                        }
                        if (sel) {
                            DCheckCircle(
                                checked = true,
                                onClick = { targetArtId = null },
                                size = 18.dp,
                                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(a.title.ifBlank { "未命名" }, color = Paper, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Dates.datePart(a.receivedAt), color = Muted, fontSize = 10.sp)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            DButton("← 返回版本列表", onClick = onBack)
            Spacer(Modifier.width(8.dp))
            DButton(
                text = if (selectedTarget == null) "请选择目标条目" else "确认并入「${selectedTarget.title.ifBlank { "未命名" }}」",
                primary = true,
                enabled = selectedTarget != null,
                onClick = { selectedTarget?.let { onConfirmTarget(it.id) } },
            )
        }
    }
}

// ── 4. 合并多件稿件为多版本对话框 ────────────────────────────────────────

@Composable
fun DesktopMergeDialog(state: DesktopVaultState, onDismiss: () -> Unit) {
    val root = state.root ?: return
    val request = state.mergeRequest ?: return
    var primaryId by remember(request) { mutableStateOf(request.primary) }
    var preview by remember(root, request, primaryId, state.dataRevision) { mutableStateOf<MergePreview?>(null) }
    var error by remember(root, request, primaryId, state.dataRevision) { mutableStateOf<String?>(null) }
    LaunchedEffect(root, request, primaryId, state.dataRevision) {
        try {
            preview = previewMerge(root, request.ids, primaryId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "稿件已变动，请重新选择"
        }
    }
    val plan = preview
    val targets = remember(request, plan) {
        val byId = (plan?.arts ?: state.arts).associateBy { it.id }
        request.ids.mapNotNull { byId[it] }
    }
    var price by remember(plan) { mutableStateOf<MergePrice?>(null) }
    var manual by remember(plan) { mutableStateOf("") }
    var labels by remember(plan) { mutableStateOf<Map<MergeEdge, String>>(emptyMap()) }
    val hide = state.hidePrices
    fun money(value: Long?) = if (hide) "金额已隐藏" else value?.let { "¥$it" } ?: "未记价"
    val missingLabels = plan?.conflicts?.keys?.count { it !in labels } ?: 0
    val instruction = when {
        plan == null -> null
        plan.needsPriceChoice && price == null -> "请选择实付金额"
        missingLabels > 0 -> "还有 $missingLabels 处关联称谓待选"
        else -> null
    }
    val ready = plan != null && instruction == null
    val listState = rememberLazyListState()
    DModalCard(
        title = "合并 ${request.ids.size} 件稿件为多版本",
        subtitle = if (plan == null) "核对稿件与关联" else
            buildString {
                append("共 ${plan.versionCount} 个版本")
                if (plan.externalCount > 0) append("，另有 ${plan.externalCount} 件关联将更新")
                append("。合并可整组撤销。")
            },
        onDismiss = onDismiss,
        widthDp = 560,
    ) {
        Text("选择主稿，保留其标题和角色，合并标签、画师与关联", color = OnMid, fontSize = 12.5.sp)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 410.dp)) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(targets, key = { it.id }) { a ->
                    val sel = a.id == primaryId
                    val thumb = a.primary?.let { state.lib?.thumb(it)?.takeIf { f -> f.isFile } ?: state.lib?.blob(it) }
                    val bmp = rememberThumbBitmap(thumb)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) AccentC else CHigh)
                            .border(1.dp, if (sel) Accent else OutlineSoft, RoundedCornerShape(8.dp))
                            .clickable { primaryId = a.id }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).background(Ink)) {
                            if (bmp != null) Image(bmp, a.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                        Text(
                            a.title.ifBlank { "未命名" },
                            color = if (sel) Accent else Paper,
                            fontSize = 13.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                        Text("${a.versions.size} 版 · ${money(a.priceTotal)}", color = Muted, fontSize = 11.5.sp)
                    }
                }
                if (plan == null) {
                    item { Text(error ?: "正在核对稿件…", color = if (error == null) OnMid else Warn, fontSize = 13.sp) }
                } else {
                    if (plan.needsPriceChoice) {
                        item {
                            Text("核对实付金额", color = Paper, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                                modifier = Modifier.padding(top = 10.dp))
                            MergeChoiceRow("合计各笔 · ${money(plan.sum)}", price == MergePrice.Sum) {
                                manual = ""
                                price = MergePrice.Sum
                            }
                        }
                        items(plan.priced) { item ->
                            val option = MergePrice.From(item.id)
                            MergeChoiceRow("只记「${item.title.ifBlank { item.id.takeLast(6) }}」 · ${money(item.priceTotal)}", price == option) {
                                manual = ""
                                price = option
                            }
                        }
                        if (plan.artistIds.size <= 1 && !hide) item {
                            DTextField(manual, { next ->
                                if (next.all { it in '0'..'9' }) {
                                    manual = next
                                    price = next.toLongOrNull()?.let { MergePrice.Manual(it) }
                                }
                            }, "也可以手填实付金额（整数元）", modifier = Modifier.fillMaxWidth())
                        }
                    } else item {
                        Text("合并金额 · ${money(plan.sum)}", color = OnMid, fontSize = 12.sp)
                    }
                    for ((edge, options) in plan.conflicts) {
                        item {
                            Text("${plan.names[edge.fromId]} → ${plan.names[edge.toId]} · 选择保留称谓",
                                fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Paper,
                                modifier = Modifier.padding(top = 10.dp))
                            options.forEach { label ->
                                MergeChoiceRow(label, labels[edge] == label) { labels = labels + (edge to label) }
                            }
                        }
                    }
                }
            }
            Box(Modifier.matchParentSize()) {
                DVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(instruction.orEmpty(), color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f).padding(end = 8.dp))
            DButton("取消", onClick = onDismiss)
            Spacer(Modifier.width(8.dp))
            DButton("确认合并", primary = true, enabled = ready, onClick = {
                if (plan != null && ready) {
                    state.mergeSelectedArts(plan, MergeChoices(price, labels))
                    onDismiss()
                }
            })
        }
    }
}

@Composable
private fun MergeChoiceRow(label: String, selected: Boolean, select: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = SemanticsRole.RadioButton, onClick = select).padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(16.dp).border(1.5.dp, if (selected) Accent else Muted, CircleShape), contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.size(8.dp).background(Accent, CircleShape))
        }
        Text(label, color = if (selected) Accent else OnMid, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
    }
}

// ── 5. 两步式双向关联工作台 + 双卡片实时角标预览与成对关系弹窗 ──────────────────

private fun desktopInferCreatePairLabels(
    sources: List<Art>,
    targets: List<Art>,
    folders: FolderBook,
): Pair<String, String> {
    if (sources.isEmpty() || targets.isEmpty()) return "" to ""
    val srcAllArtwork = sources.all { it.kind == ArtKind.Artwork }
    val srcAllNonArt = sources.all { it.kind == ArtKind.NonArt }
    val dstAllArtwork = targets.all { it.kind == ArtKind.Artwork }
    val dstAllNonArt = targets.all { it.kind == ArtKind.NonArt }

    fun nonArtRole(items: List<Art>): String? {
        val flds = items.mapNotNull { it.folderId?.let(folders::byId) }.distinctBy { it.id }
        val f = flds.singleOrNull() ?: return null
        return when {
            f.system == SYS_NON_ART_DERIVED || f.name == "制品" -> "制品"
            f.system == SYS_NON_ART_SHEET || f.name == "表格" -> "表格"
            f.system == SYS_NON_ART_PICREW || f.name == "捏人" -> "捏人"
            else -> null
        }
    }

    if (srcAllArtwork && dstAllNonArt) {
        nonArtRole(targets)?.let { role -> return "原图" to role }
    } else if (srcAllNonArt && dstAllArtwork) {
        nonArtRole(sources)?.let { role -> return role to "原图" }
    }
    return "" to ""
}

private fun desktopCustomLinkPool(arts: List<Art>, exclude: Set<String>): List<String> =
    arts.asSequence()
        .flatMap { it.links.asSequence() }
        .map { it.label.trim() }
        .filter { it.isNotEmpty() && it !in exclude }
        .groupingBy { it }
        .eachCount()
        .entries
        .sortedByDescending { it.value }
        .map { it.key }
        .take(12)

@Composable
fun DesktopLinkPickerDialog(
    state: DesktopVaultState,
    srcIds: List<String>,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var kindFilter by remember { mutableStateOf(KindFilter.All) }
    var sameRoleOnly by remember { mutableStateOf(false) }
    var refOnly by remember { mutableStateOf(false) }
    var pickedTargetIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var step by remember { mutableIntStateOf(0) }

    val srcSet = remember(srcIds) { srcIds.toSet() }
    val srcArts = remember(srcIds, state.arts) { state.arts.filter { it.id in srcSet } }
    val srcRoles = remember(srcArts) { srcArts.flatMapTo(HashSet()) { it.roleIds } }

    val existingLinkedIds = remember(srcArts, state.arts) {
        if (srcArts.size == 1) {
            val sid = srcArts.first().id
            val out = srcArts.first().links.mapTo(HashSet()) { it.targetId }
            state.arts.forEach { a ->
                if (a.links.any { it.targetId == sid }) out += a.id
            }
            out
        } else emptySet()
    }

    val refSheetIds = remember(state.arts) {
        val refLabels = setOf("设定图", "公式立绘", "服设")
        val set = HashSet<String>()
        state.arts.forEach { a ->
            a.links.forEach { l -> if (l.label in refLabels) set.add(l.targetId) }
        }
        set
    }

    val poolWithoutSelf = remember(state.arts, srcSet) { state.arts.filter { it.id !in srcSet } }
    val sameRoleCount = remember(poolWithoutSelf, srcRoles) {
        if (srcRoles.isEmpty()) 0 else poolWithoutSelf.count { a -> a.roleIds.any { it in srcRoles } }
    }

    val candidates = remember(poolWithoutSelf, query, kindFilter, sameRoleOnly, refOnly, srcRoles, refSheetIds) {
        val q = query.trim().lowercase()
        poolWithoutSelf.asSequence()
            .filter { a ->
                (kindFilter == KindFilter.All ||
                    (kindFilter == KindFilter.Artwork && a.kind == ArtKind.Artwork) ||
                    (kindFilter == KindFilter.NonArt && a.kind == ArtKind.NonArt)) &&
                    (!sameRoleOnly || srcRoles.isEmpty() || a.roleIds.any { it in srcRoles }) &&
                    (!refOnly || a.id in refSheetIds) &&
                    (q.isEmpty() || state.names.searchText(a, state.tax).contains(q))
            }
            .sortedByDescending { Dates.sortKey(it.receivedAt) }
            .take(160)
            .toList()
    }

    val pickedArts = remember(pickedTargetIds, state.arts) {
        state.arts.filter { it.id in pickedTargetIds }
    }

    if (step == 1 && srcArts.isNotEmpty() && pickedArts.isNotEmpty()) {
        val (initLeft, initRight) = remember(srcArts, pickedArts, state.folders) {
            desktopInferCreatePairLabels(srcArts, pickedArts, state.folders)
        }
        DesktopLinkRelationModal(
            state = state,
            sourceArts = srcArts,
            targetArts = pickedArts,
            initialLeftLabel = initLeft,
            initialRightLabel = initRight,
            title = "设置双向关联标签",
            confirmText = "建立双向关联",
            dismissText = "← 返回选图",
            onDismiss = { step = 0 },
            onConfirm = { leftLabelForSrc, rightLabelForDst ->
                state.linkBidirectionalArts(
                    srcIds = srcIds,
                    dstIds = pickedArts.map { it.id },
                    labelForDst = rightLabelForDst,
                    labelForSrc = leftLabelForSrc,
                )
                onDismiss()
            },
        )
        return
    }

    val srcTitle = if (srcArts.size == 1) "「${srcArts.first().title.ifBlank { "未命名" }}」" else "已选 ${srcArts.size} 件条目"
    val allVisiblePicked = remember(candidates, pickedTargetIds) {
        candidates.isNotEmpty() && candidates.all { it.id in pickedTargetIds }
    }

    DModalCard(
        title = "选择关联目标",
        subtitle = "为 $srcTitle 挑选要建立双向关联的槽位，选好后下一步设置两边身份标签",
        onDismiss = onDismiss,
        widthDp = 720,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            DTextField(query, { query = it }, "搜索目标标题、角色、画师、标签…", modifier = Modifier.weight(1f))
            if (candidates.isNotEmpty()) {
                DChip(if (allVisiblePicked) "取消全选" else "全选当前", allVisiblePicked) {
                    val visIds = candidates.mapTo(HashSet()) { it.id }
                    pickedTargetIds = if (allVisiblePicked) pickedTargetIds - visIds else pickedTargetIds + visIds
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            KindFilter.entries.forEach { k ->
                DChip(k.label, kindFilter == k) { kindFilter = k }
            }
            if (sameRoleCount > 0) {
                DChip("同角色 ($sameRoleCount)", sameRoleOnly) { sameRoleOnly = !sameRoleOnly }
            }
            if (refSheetIds.isNotEmpty()) {
                DChip("设定图", refOnly) { refOnly = !refOnly }
            }
        }

        Spacer(Modifier.height(10.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.fillMaxWidth().height(360.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 8.dp),
        ) {
            items(candidates, key = { it.id }) { a ->
                val sel = a.id in pickedTargetIds
                val already = a.id in existingLinkedIds
                val sameRole = srcRoles.isNotEmpty() && a.roleIds.any { it in srcRoles }
                val pv = a.primary
                val tf = pv?.let { state.lib?.thumb(it)?.takeIf { f -> f.isFile } ?: state.lib?.blob(it) }
                val bmp = rememberThumbBitmap(tf)
                val badgeText = when {
                    a.kind == ArtKind.NonArt -> state.folders.byId(a.folderId)?.name ?: "非稿件"
                    !sameRoleOnly && sameRole -> "同角色"
                    else -> null
                }
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (sel) AccentC else CHigh)
                        .border(if (sel) 2.dp else 1.dp, if (sel) Accent else OutlineSoft, RoundedCornerShape(10.dp))
                        .clickable {
                            pickedTargetIds = if (sel) pickedTargetIds - a.id else pickedTargetIds + a.id
                        }
                        .padding(6.dp),
                ) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(Ink)) {
                        if (bmp != null) Image(bmp, a.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        if (badgeText != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(4.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Ink60)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    badgeText,
                                    color = if (badgeText == "同角色") Amber else Paper,
                                    fontSize = 9.5.sp,
                                )
                            }
                        }
                        if (sel) {
                            DCheckCircle(
                                checked = true,
                                onClick = { pickedTargetIds = pickedTargetIds - a.id },
                                size = 18.dp,
                                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                            )
                        } else if (already) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MintC)
                                    .border(0.8.dp, Mint, RoundedCornerShape(4.dp))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            ) {
                                Text("已关联", color = Mint, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(a.title.ifBlank { "未命名" }, color = Paper, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Dates.datePart(a.receivedAt), color = Muted, fontSize = 10.sp)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                if (pickedTargetIds.isEmpty()) "点击卡片勾选一个或多个目标条目"
                else "已选 ${pickedTargetIds.size} 件目标",
                color = if (pickedTargetIds.isEmpty()) Muted else Accent,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
            )
            DButton("取消", onClick = onDismiss)
            Spacer(Modifier.width(8.dp))
            DButton(
                text = if (pickedTargetIds.isEmpty()) "下一步" else "下一步：设关系标签 (${pickedTargetIds.size}) ›",
                primary = true,
                enabled = pickedTargetIds.isNotEmpty(),
                onClick = { step = 1 },
            )
        }
    }
}

/** 桌面端双槽直连 / 编辑已有双向关联标签弹窗 */
@Composable
fun DesktopLinkPairDialog(
    state: DesktopVaultState,
    artAId: String,
    artBId: String,
    onDismiss: () -> Unit,
) {
    val artA = remember(artAId, state.arts) { state.arts.firstOrNull { it.id == artAId } }
    val artB = remember(artBId, state.arts) { state.arts.firstOrNull { it.id == artBId } }
    if (artA == null || artB == null) {
        LaunchedEffect(artAId, artBId) { onDismiss() }
        return
    }
    val existingBInA = artA.links.firstOrNull { it.targetId == artB.id }?.label
    val existingAInB = artB.links.firstOrNull { it.targetId == artA.id }?.label
    val isEditing = existingBInA != null || existingAInB != null
    val (initLeft, initRight) = remember(artA, artB, state.folders) {
        if (isEditing) {
            val left = existingAInB ?: inferInverseLinkLabel(existingBInA.orEmpty(), artA, state.folders).orEmpty()
            val right = existingBInA ?: inferInverseLinkLabel(existingAInB.orEmpty(), artB, state.folders).orEmpty()
            left to right
        } else {
            desktopInferCreatePairLabels(listOf(artA), listOf(artB), state.folders)
        }
    }
    DesktopLinkRelationModal(
        state = state,
        sourceArts = listOf(artA),
        targetArts = listOf(artB),
        initialLeftLabel = initLeft,
        initialRightLabel = initRight,
        title = if (isEditing) "修改双向关联标签" else "关联这两件条目",
        confirmText = if (isEditing) "保存标签" else "建立双向关联",
        dismissText = "取消",
        onDismiss = onDismiss,
        onConfirm = { leftLabelForA, rightLabelForB ->
            state.linkBidirectionalArts(
                srcIds = listOf(artA.id),
                dstIds = listOf(artB.id),
                labelForDst = rightLabelForB,
                labelForSrc = leftLabelForA,
            )
            onDismiss()
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopLinkRelationModal(
    state: DesktopVaultState,
    sourceArts: List<Art>,
    targetArts: List<Art>,
    initialLeftLabel: String,
    initialRightLabel: String,
    title: String,
    confirmText: String,
    dismissText: String,
    onDismiss: () -> Unit,
    onConfirm: (leftLabelForSources: String, rightLabelForTargets: String) -> Unit,
) {
    if (sourceArts.isEmpty() || targetArts.isEmpty()) return
    val firstLeft = sourceArts.first()
    val firstRight = targetArts.first()
    val leftKind = remember(sourceArts) {
        if (sourceArts.all { it.kind == ArtKind.NonArt }) ArtKind.NonArt else ArtKind.Artwork
    }
    val rightKind = remember(targetArts) {
        if (targetArts.all { it.kind == ArtKind.NonArt }) ArtKind.NonArt else ArtKind.Artwork
    }

    var leftLabel by remember(firstLeft.id, firstRight.id, initialLeftLabel) { mutableStateOf(initialLeftLabel) }
    var rightLabel by remember(firstLeft.id, firstRight.id, initialRightLabel) { mutableStateOf(initialRightLabel) }
    var activeSide by remember(firstLeft.id, firstRight.id) { mutableIntStateOf(1) }

    val pairPresets = remember(leftKind, rightKind) { linkPairPresets(leftKind, rightKind) }
    val singleBuiltins = remember(leftKind, rightKind, activeSide) {
        if (activeSide == 0) singleSideLinkLabels(targetKind = leftKind, viewerKind = rightKind)
        else singleSideLinkLabels(targetKind = rightKind, viewerKind = leftKind)
    }
    val singleCustom = remember(state.arts, singleBuiltins) {
        desktopCustomLinkPool(state.arts, singleBuiltins.toSet())
    }

    val leftTitle = if (sourceArts.size == 1) firstLeft.title.ifBlank { "未命名" } else "当前源 ${sourceArts.size} 件"
    val rightTitle = if (targetArts.size == 1) firstRight.title.ifBlank { "未命名" } else "所选目标 ${targetArts.size} 件"
    val leftKindText = if (sourceArts.size == 1 && firstLeft.kind == ArtKind.NonArt) {
        state.folders.byId(firstLeft.folderId)?.name ?: "非稿件"
    } else if (leftKind == ArtKind.NonArt) "非稿件" else "稿件"
    val rightKindText = if (targetArts.size == 1 && firstRight.kind == ArtKind.NonArt) {
        state.folders.byId(firstRight.folderId)?.name ?: "非稿件"
    } else if (rightKind == ArtKind.NonArt) "非稿件" else "稿件"

    val lTrim = leftLabel.trim()
    val rTrim = rightLabel.trim()
    val summaryText = when {
        lTrim.isEmpty() && rTrim.isEmpty() -> "双向普通关联（两边均不挂角标文字，可互相点击跳转与双图对照）"
        lTrim == rTrim -> "双向对等关联：两边互相显示「$rTrim」"
        else -> "在左图看右图显示「${rTrim.ifEmpty { "无标签" }}」 · 在右图看左图显示「${lTrim.ifEmpty { "无标签" }}」"
    }

    DModalCard(
        title = title,
        subtitle = summaryText,
        onDismiss = onDismiss,
        widthDp = 620,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DesktopLinkSideCard(
                state = state,
                art = firstLeft,
                count = sourceArts.size,
                titleText = leftTitle,
                subText = leftKindText,
                inputValue = leftLabel,
                placeholder = "左图身份（可留空）",
                active = activeSide == 0,
                onSelectSide = { activeSide = 0 },
                onLabelChange = {
                    activeSide = 0
                    leftLabel = it.take(16)
                },
                modifier = Modifier.weight(1f),
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("⇄", color = Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                DChip("互换标签", false) {
                    val tmp = leftLabel
                    leftLabel = rightLabel
                    rightLabel = tmp
                }
            }

            DesktopLinkSideCard(
                state = state,
                art = firstRight,
                count = targetArts.size,
                titleText = rightTitle,
                subText = rightKindText,
                inputValue = rightLabel,
                placeholder = "右图身份（可留空）",
                active = activeSide == 1,
                onSelectSide = { activeSide = 1 },
                onLabelChange = {
                    activeSide = 1
                    rightLabel = it.take(16)
                },
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(12.dp))
        Text("成对快捷预设（再点一次已选预设可对调左右身份）：", color = Muted, fontSize = 11.5.sp)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            pairPresets.forEach { preset ->
                val exactMatch = lTrim == preset.leftLabel && rTrim == preset.rightLabel
                val flippedMatch = !preset.isSymmetric && lTrim == preset.rightLabel && rTrim == preset.leftLabel
                val sel = exactMatch || flippedMatch
                val chipText = if (flippedMatch) "${preset.rightLabel} ⇄ ${preset.leftLabel}" else preset.chipText
                DChip(chipText, selected = sel) {
                    when {
                        exactMatch && !preset.isSymmetric -> {
                            leftLabel = preset.rightLabel
                            rightLabel = preset.leftLabel
                        }
                        exactMatch && preset.isSymmetric -> {
                            leftLabel = ""
                            rightLabel = ""
                        }
                        else -> {
                            leftLabel = preset.leftLabel
                            rightLabel = preset.rightLabel
                        }
                    }
                }
            }
            DChip("无标签", selected = lTrim.isEmpty() && rTrim.isEmpty()) {
                leftLabel = ""
                rightLabel = ""
            }
        }

        val singleChips = singleBuiltins + singleCustom
        if (singleChips.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                "单侧微调词 → 填入${if (activeSide == 0) "左框（$leftTitle）" else "右框（$rightTitle）"}：",
                color = Muted,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val curVal = if (activeSide == 0) lTrim else rTrim
                singleChips.forEach { tag ->
                    val sel = curVal == tag
                    DChip(tag, selected = sel, accentColor = Mint) {
                        val next = if (sel) "" else tag
                        if (activeSide == 0) leftLabel = next else rightLabel = next
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            DButton(dismissText, onClick = onDismiss)
            Spacer(Modifier.width(8.dp))
            DButton(
                text = confirmText,
                primary = true,
                onClick = { onConfirm(leftLabel.trim(), rightLabel.trim()) },
            )
        }
    }
}

@Composable
private fun DesktopLinkSideCard(
    state: DesktopVaultState,
    art: Art,
    count: Int,
    titleText: String,
    subText: String,
    inputValue: String,
    placeholder: String,
    active: Boolean,
    onSelectSide: () -> Unit,
    onLabelChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val badgeTrim = inputValue.trim()
    val pv = art.primary
    val tf = pv?.let { state.lib?.thumb(it)?.takeIf { f -> f.isFile } ?: state.lib?.blob(it) }
    val bmp = rememberThumbBitmap(tf)

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(CHigh)
            .border(1.5.dp, if (active) Accent else OutlineSoft, RoundedCornerShape(12.dp))
            .clickable { onSelectSide() }
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(width = 92.dp, height = 112.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Ink)
                .border(1.dp, OutlineSoft, RoundedCornerShape(8.dp)),
        ) {
            if (bmp != null) {
                Image(bmp, titleText, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (badgeTrim.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Ink60)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(badgeTrim, color = Accent, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            if (count > 1) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Ink60)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text("${count}件", color = Paper, fontSize = 10.sp)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(titleText, color = Paper, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subText, color = Muted, fontSize = 10.5.sp, maxLines = 1)
        Spacer(Modifier.height(8.dp))
        DTextField(
            value = inputValue,
            onValueChange = onLabelChange,
            placeholder = placeholder,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ── 6. 移入回收站确认弹窗 ────────────────────────────────────────────────

@Composable
fun DesktopDeleteConfirmDialog(
    count: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    DModalCard(
        title = "移入回收站",
        subtitle = "即将把 $count 件条目移入库内回收站（blobs/ 原图文件永不删除，随时可在回收站无损恢复）",
        onDismiss = onDismiss,
        widthDp = 430,
    ) {
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            DButton("取消", onClick = onDismiss)
            Spacer(Modifier.width(8.dp))
            DButton("移入回收站", danger = true, onClick = {
                onConfirm()
                onDismiss()
            })
        }
    }
}
