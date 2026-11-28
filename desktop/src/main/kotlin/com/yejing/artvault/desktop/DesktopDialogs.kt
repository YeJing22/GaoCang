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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.yejing.artvault.ArtKind
import com.yejing.artvault.ArtLink
import com.yejing.artvault.Dates
import com.yejing.artvault.ImportForm
import com.yejing.artvault.VerEdit
import com.yejing.artvault.defaultLinkLabels
import com.yejing.artvault.tagList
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
                .clip(RoundedCornerShape(14.dp))
                .background(CardBg)
                .border(1.dp, Outline, RoundedCornerShape(14.dp))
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

/** 拖拽 / Ctrl+V / 选图入库工作台 */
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
    var artist by remember { mutableStateOf("") }
    var selfMade by remember { mutableStateOf(false) }
    var priceStr by remember { mutableStateOf("") }
    var platform by remember { mutableStateOf("") }
    var worldId by remember { mutableStateOf<String?>(null) }
    var folderId by remember { mutableStateOf<String?>(null) }
    var roleIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var tagStr by remember { mutableStateOf("") }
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

    DModalCard(
        title = "图片入库工作台 (${files.size} 张)",
        subtitle = "自动流式计算 SHA-256 去重并生成 .w640.webp 缩略图",
        onDismiss = onDismiss,
        widthDp = 660,
    ) {
        Column(
            modifier = Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 预览条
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

            // 入库模式
            DSectionLabel("入库方式")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    DChip("普通稿件", kind == ArtKind.Artwork) { kind = ArtKind.Artwork }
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        DTextField(
                            value = if (selfMade) "自制" else artist,
                            onValueChange = { if (!selfMade) artist = it },
                            placeholder = "画师名（自动关联或建档）",
                            modifier = Modifier.weight(1f),
                        )
                        DChip("自制", selfMade) { selfMade = !selfMade }
                    }
                }

                DTextField(receivedAt, { receivedAt = it; dateTouched = true }, "收稿时间 yyyy-MM-dd HH:mm:ss")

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
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        state.tax.roles.forEach { r ->
                            val on = r.id in roleIds
                            DChip(r.name, on) { roleIds = if (on) roleIds - r.id else roleIds + r.id }
                        }
                    }
                }

                DTextField(tagStr, { tagStr = it }, "标签（空格分隔）")
                DTextField(note, { note = it }, "备注（选填）")
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            DButton("取消", onClick = onDismiss)
            Spacer(Modifier.width(8.dp))
            DButton("开始入库", primary = true, onClick = {
                val form = ImportForm(
                    worldId = worldId,
                    folderId = folderId,
                    roleIds = roleIds,
                    title = title,
                    artist = if (selfMade) "" else artist,
                    selfMade = selfMade,
                    platform = platform,
                    note = note,
                    priceTotal = priceStr.trim().takeIf { it.isNotEmpty() }?.toLongOrNull(),
                    receivedAt = receivedAt.ifBlank { Dates.now() },
                    dateGuessed = !dateTouched,
                    tags = tagList(tagStr),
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
}

/** 版本管理弹窗（重命名 / 上下排序 / 设主图 / 追加新版本 / 拆出为新稿 / 删版进回收站） */
@Composable
fun DesktopVersionManagerDialog(
    state: DesktopVaultState,
    artId: String,
    onDismiss: () -> Unit,
) {
    val art = state.arts.firstOrNull { it.id == artId } ?: return
    val edits = remember(art.id, art.versions) {
        mutableStateListOf<VerEdit>().apply {
            art.versions.forEachIndexed { idx, v ->
                add(VerEdit(blob = v.blob, label = v.label, uid = v.id.ifBlank { "${v.blob}_$idx" }, id = v.id))
            }
        }
    }
    var primaryIdx by remember(art.id, art.versions) {
        mutableIntStateOf(art.versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0))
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
                    DChip(if (idx == primaryIdx) "主图★" else "设主图", idx == primaryIdx) { primaryIdx = idx }
                    DButton("↑", enabled = idx > 0, onClick = {
                        val item = edits.removeAt(idx)
                        edits.add(idx - 1, item)
                        if (primaryIdx == idx) primaryIdx = idx - 1
                        else if (primaryIdx == idx - 1) primaryIdx = idx
                    })
                    DButton("↓", enabled = idx < edits.lastIndex, onClick = {
                        val item = edits.removeAt(idx)
                        edits.add(idx + 1, item)
                        if (primaryIdx == idx) primaryIdx = idx + 1
                        else if (primaryIdx == idx + 1) primaryIdx = idx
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
                                if (primaryIdx >= edits.size) primaryIdx = edits.lastIndex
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
                state.saveVersions(art.id, edits.toList(), primaryIdx.coerceIn(0, edits.lastIndex), hasDeletion)
                onDismiss()
            })
        }
    }
}

/** 合并多件稿件为多版本对话框 */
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

    DModalCard(
        title = "合并 ${targets.size} 件稿件为多版本",
        subtitle = "合并后共 $totalVersions 个版本，金额合计 ¥$totalPrice；其余原槽自动移入回收站",
        onDismiss = onDismiss,
        widthDp = 520,
    ) {
        Text("选择保留哪一件作为主槽（保留其标题、画师、标签与角色）：", color = OnMid, fontSize = 12.5.sp)
        Spacer(Modifier.height(8.dp))
        LazyColumn(modifier = Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(targets, key = { it.id }) { a ->
                val sel = a.id == primaryId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (sel) AccentC else CHigh)
                        .border(1.dp, if (sel) Accent else OutlineSoft, RoundedCornerShape(8.dp))
                        .clickable { primaryId = a.id }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        a.title.ifBlank { "未命名" },
                        color = if (sel) Accent else Paper,
                        fontSize = 13.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    Text("${a.versions.size}版 · ${a.priceTotal?.let { "¥$it" } ?: "无价"}", color = Muted, fontSize = 11.5.sp)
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

/** 双向关联选择器对话框 */
@Composable
fun DesktopLinkPickerDialog(
    state: DesktopVaultState,
    srcIds: List<String>,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("设定图") }
    val srcSet = remember(srcIds) { srcIds.toSet() }
    val candidates = remember(state.arts, query, srcSet) {
        val q = query.trim().lowercase()
        state.arts.filter { a ->
            a.id !in srcSet && (q.isEmpty() || state.names.searchText(a, state.tax).contains(q))
        }.take(40)
    }
    var pickedId by remember { mutableStateOf<String?>(null) }
    val presetLabels = remember(srcIds, pickedId) {
        val fromKind = state.arts.firstOrNull { it.id == srcIds.firstOrNull() }?.kind ?: ArtKind.Artwork
        val toKind = state.arts.firstOrNull { it.id == pickedId }?.kind ?: ArtKind.Artwork
        defaultLinkLabels(fromKind, toKind).ifEmpty { listOf("设定图", "公式立绘", "制品", "表格", "捏人") }
    }

    DModalCard(
        title = "添加关联 (${srcIds.size} 件)",
        subtitle = "关联采用单边出链，详情页自动双向展示",
        onDismiss = onDismiss,
        widthDp = 560,
    ) {
        DTextField(query, { query = it }, "搜索目标稿件/非稿件的标题、角色、画师…")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("关系标签", color = Muted, fontSize = 12.sp)
            DTextField(label, { label = it }, "如 设定图 / 制品", modifier = Modifier.width(140.dp))
            presetLabels.forEach { p -> DChip(p, label == p) { label = p } }
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(modifier = Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            items(candidates, key = { it.id }) { a ->
                val sel = a.id == pickedId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (sel) AccentC else CHigh)
                        .clickable { pickedId = a.id }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        a.title.ifBlank { "未命名" },
                        color = if (sel) Accent else Paper,
                        fontSize = 12.5.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Text(Dates.datePart(a.receivedAt), color = Muted, fontSize = 11.sp)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            DButton("取消", onClick = onDismiss)
            Spacer(Modifier.width(8.dp))
            DButton("确认关联", primary = true, enabled = pickedId != null, onClick = {
                pickedId?.let { tid -> state.addLinksToArts(srcIds, listOf(ArtLink(tid, label))) }
                onDismiss()
            })
        }
    }
}

/** 移入回收站确认弹窗 */
@Composable
fun DesktopDeleteConfirmDialog(
    count: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    DModalCard(
        title = "移入回收站",
        subtitle = "即将把 $count 件稿件移入库内回收站（blobs/ 原图文件永不删除，随时可无损恢复）",
        onDismiss = onDismiss,
        widthDp = 420,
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
