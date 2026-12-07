package com.yejing.artvault.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.yejing.artvault.ArtKind
import com.yejing.artvault.ArtLink
import com.yejing.artvault.Dates
import com.yejing.artvault.FolderImportOptions
import com.yejing.artvault.FolderScanSummary
import com.yejing.artvault.ImportForm
import com.yejing.artvault.KindFilter
import com.yejing.artvault.VerEdit
import com.yejing.artvault.artistPool
import com.yejing.artvault.defaultLinkLabels
import com.yejing.artvault.formatFileSize
import com.yejing.artvault.preScanLocalFolder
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
    content: @Composable () -> Unit,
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

// ── 3. 版本管理弹窗 ──────────────────────────────────────────────────────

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

    DModalCard(
        title = "版本管理 · ${art.title.ifBlank { "未命名" }}",
        subtitle = "调整版本名称、排序、主图，或拆出版本 / 追加新版本",
        onDismiss = onDismiss,
        widthDp = 640,
    ) {
        LazyColumn(
            modifier = Modifier.heightIn(max = 380.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(edits, key = { _, e -> e.uid }) { idx, e ->
                val ver = art.versions.firstOrNull { it.id == e.id || it.blob == e.blob }
                val thumb = ver?.let { state.lib?.thumb(it)?.takeIf { f -> f.isFile } ?: state.lib?.blob(it) }
                val bmp = rememberThumbBitmap(thumb)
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
                    DTextField(
                        value = e.label,
                        onValueChange = { edits[idx] = e.copy(label = it) },
                        placeholder = "版本名",
                        modifier = Modifier.weight(1f),
                    )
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
                        DChip(if (picked) "已勾拆" else "拆出", picked) {
                            splitPicks = if (picked) splitPicks - e.id else splitPicks + e.id
                        }
                    }
                    DIconButton(
                        icon = DI.Trash,
                        tint = if (edits.size > 1) Warn else Muted,
                        onClick = {
                            if (edits.size > 1) {
                                edits.removeAt(idx)
                            }
                        },
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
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
            if (splitPicks.isNotEmpty() && splitPicks.size < art.versions.size) {
                DButton("拆出已勾 (${splitPicks.size})", onClick = {
                    state.splitVersionsOut(art.id, splitPicks.toList())
                    onDismiss()
                })
            }
            Spacer(Modifier.weight(1f))
            DButton("取消", onClick = onDismiss)
            DButton("保存", primary = true, onClick = {
                val hasDeletion = edits.size < art.versions.size
                state.saveVersions(art.id, edits.toList(), 0, hasDeletion)
                onDismiss()
            })
        }
    }
}

// ── 4. 合并多件稿件为多版本对话框 ────────────────────────────────────────

@Composable
fun DesktopMergeDialog(state: DesktopVaultState, onDismiss: () -> Unit) {
    val targets = remember(state.selectedIds, state.arts) {
        val set = state.selectedIds
        state.arts.filter { it.id in set }
    }
    if (targets.size < 2) return
    var primaryId by remember { mutableStateOf(targets.first().id) }
    val totalVersions = targets.sumOf { it.versions.size }
    val totalPrice = targets.mapNotNull { it.priceTotal }.sum()

    val hide = state.hidePrices
    DModalCard(
        title = "合并 ${targets.size} 件稿件为多版本",
        subtitle = "合并后共 $totalVersions 个版本，金额合计 ${if (hide) "¥****" else "¥$totalPrice"}，自动并集所有标签与关联；其余原槽移入回收站",
        onDismiss = onDismiss,
        widthDp = 540,
    ) {
        Text("选择保留哪一件作为主槽（保留其标题、画师与角色）：", color = OnMid, fontSize = 12.5.sp)
        Spacer(Modifier.height(8.dp))
        LazyColumn(modifier = Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    Text("${a.versions.size}版 · ${a.priceTotal?.let { if (hide) "¥****" else "¥$it" } ?: "无价"}", color = Muted, fontSize = 11.5.sp)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            DButton("取消", onClick = onDismiss)
            Spacer(Modifier.width(8.dp))
            DButton("确认合并", primary = true, onClick = {
                state.mergeSelectedArts(targets.map { it.id }, primaryId)
                onDismiss()
            })
        }
    }
}

// ── 5. 缩略图多选双向关联工作台（统一无箭头「A 是 B 的…」主从预览） ──────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopLinkPickerDialog(
    state: DesktopVaultState,
    srcIds: List<String>,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var kindFilter by remember { mutableStateOf(KindFilter.All) }
    var label by remember { mutableStateOf("设定图") }
    var reverseDirection by remember { mutableStateOf(false) }
    var bidirectional by remember { mutableStateOf(false) }
    var reverseLabel by remember { mutableStateOf("正稿") }
    var pickedTargetIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val srcSet = remember(srcIds) { srcIds.toSet() }
    val srcArts = remember(srcIds, state.arts) { state.arts.filter { it.id in srcSet } }
    val srcRoles = remember(srcArts) { srcArts.flatMapTo(HashSet()) { it.roleIds } }

    val candidates = remember(state.arts, query, kindFilter, srcSet, srcRoles) {
        val q = query.trim().lowercase()
        state.arts.asSequence()
            .filter { a ->
                a.id !in srcSet &&
                    (kindFilter == KindFilter.All ||
                        (kindFilter == KindFilter.Artwork && a.kind == ArtKind.Artwork) ||
                        (kindFilter == KindFilter.NonArt && a.kind == ArtKind.NonArt)) &&
                    (q.isEmpty() || state.names.searchText(a, state.tax).contains(q))
            }
            // 同角色智能置顶
            .sortedWith(
                compareByDescending<com.yejing.artvault.Art> { a -> a.roleIds.any { it in srcRoles } }
                    .thenByDescending { Dates.sortKey(it.receivedAt) }
            )
            .take(80)
            .toList()
    }

    val fromKind = if (srcArts.all { it.kind == ArtKind.NonArt }) ArtKind.NonArt else ArtKind.Artwork
    val firstTarget = state.arts.firstOrNull { it.id == pickedTargetIds.firstOrNull() }
    val toKind = firstTarget?.kind ?: ArtKind.Artwork
    val presetLabels = remember(fromKind, toKind, reverseDirection) {
        val a = if (reverseDirection) toKind else fromKind
        val b = if (reverseDirection) fromKind else toKind
        defaultLinkLabels(a, b).ifEmpty { listOf("设定图", "公式立绘", "制品", "表格", "捏人") }
    }
    val revPresetLabels = remember(fromKind, toKind, reverseDirection, label) {
        val a = if (reverseDirection) fromKind else toKind
        val b = if (reverseDirection) toKind else fromKind
        val base = defaultLinkLabels(a, b)
        if (label.trim() in setOf("设定图", "公式立绘") && "正稿" !in base) listOf("正稿") + base
        else base.ifEmpty { listOf("正稿", "设定图", "制品", "衍生") }
    }

    val srcPreviewName = if (srcArts.size == 1) srcArts.first().title.ifBlank { "当前条目" } else "已选 ${srcArts.size} 件"
    val dstPreviewName = when (pickedTargetIds.size) {
        0 -> "目标条目"
        1 -> state.arts.firstOrNull { it.id == pickedTargetIds.first() }?.title?.ifBlank { "未命名" } ?: "目标条目"
        else -> "所选 ${pickedTargetIds.size} 件目标"
    }
    val fwdPreview = if (!reverseDirection) {
        "「$dstPreviewName」是「$srcPreviewName」的「${label.ifBlank { "普通关联" }}」"
    } else {
        "「$srcPreviewName」是「$dstPreviewName」的「${label.ifBlank { "普通关联" }}」"
    }
    val revPreview = if (!reverseDirection) {
        "「$srcPreviewName」是「$dstPreviewName」的「${reverseLabel.ifBlank { "普通关联" }}」"
    } else {
        "「$dstPreviewName」是「$srcPreviewName」的「${reverseLabel.ifBlank { "普通关联" }}」"
    }

    DModalCard(
        title = "建立关联",
        subtitle = if (bidirectional) "$fwdPreview\n双向：$revPreview" else fwdPreview,
        onDismiss = onDismiss,
        widthDp = 680,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            DTextField(query, { query = it }, "搜索目标标题、角色、画师、标签…", modifier = Modifier.weight(1f))
            KindFilter.entries.forEach { k ->
                DChip(k.label, kindFilter == k) { kindFilter = k }
            }
        }
        Spacer(Modifier.height(8.dp))
        // 方向切换 + 双向标签开关（与手机端 LinksScreen 完全对齐）
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DChip("所选是本稿的…", selected = !reverseDirection) { reverseDirection = false }
            DChip("本稿是所选的…", selected = reverseDirection) { reverseDirection = true }
            DChip("双向标签", selected = bidirectional, accentColor = Mint) { bidirectional = !bidirectional }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (reverseDirection) "本稿是所选的：" else "所选是本稿的：", color = Muted, fontSize = 11.5.sp)
            DTextField(label, { label = it.take(16) }, "留空为普通关联", modifier = Modifier.width(135.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                presetLabels.forEach { p -> DChip(p, label == p) { label = p } }
            }
        }
        if (bidirectional) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (reverseDirection) "所选是本稿的：" else "本稿是所选的：", color = Mint, fontSize = 11.5.sp)
                DTextField(reverseLabel, { reverseLabel = it.take(16) }, "反向标签（可留空）", modifier = Modifier.width(135.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    revPresetLabels.forEach { p -> DChip(p, reverseLabel == p, accentColor = Mint) { reverseLabel = p } }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.fillMaxWidth().height(280.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 8.dp),
        ) {
            items(candidates, key = { it.id }) { a ->
                val sel = a.id in pickedTargetIds
                val sameRole = a.roleIds.any { it in srcRoles }
                val pv = a.primary
                val tf = pv?.let { state.lib?.thumb(it)?.takeIf { f -> f.isFile } ?: state.lib?.blob(it) }
                val bmp = rememberThumbBitmap(tf)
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
                        if (sameRole) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(4.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Ink60)
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            ) {
                                Text("同角色", color = Amber, fontSize = 9.5.sp)
                            }
                        }
                        if (sel) {
                            DCheckCircle(checked = true, onClick = { pickedTargetIds = pickedTargetIds - a.id }, size = 18.dp, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp))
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
            DButton("取消", onClick = onDismiss)
            Spacer(Modifier.width(8.dp))
            DButton(
                text = if (pickedTargetIds.isEmpty()) "请选择目标条目" else if (bidirectional) "建立双向关联 (${pickedTargetIds.size})" else "建立关联 (${pickedTargetIds.size})",
                primary = true,
                enabled = pickedTargetIds.isNotEmpty(),
                onClick = {
                    val additions = pickedTargetIds.map { ArtLink(it, label.trim()) }
                    state.addLinksToArts(
                        srcIds = srcIds,
                        additions = additions,
                        reverseDirection = reverseDirection,
                        bidirectional = bidirectional,
                        reverseLabel = if (bidirectional) reverseLabel.trim() else null,
                    )
                    onDismiss()
                },
            )
        }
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
