package com.yejing.artvault.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.yejing.artvault.Art
import com.yejing.artvault.ArtKind
import com.yejing.artvault.ArtistLink
import com.yejing.artvault.AssignPatch
import com.yejing.artvault.Dates
import com.yejing.artvault.FieldMode
import com.yejing.artvault.ImportForm
import com.yejing.artvault.artistPool
import com.yejing.artvault.formatFileSize
import com.yejing.artvault.tagList
import com.yejing.artvault.tagPool
import com.yejing.artvault.toggleTag

/**
 * 右侧常驻检查器（Inspector）：
 * - 未选中：展示库概览与快捷键速查；
 * - 单选：预览 + 版本条 + 全字段内联编辑 + 双向关联 + 原生资源管理器定位；
 * - 多选：自动切换为批量赋值工作台。
 */
@Composable
fun DesktopInspectorPane(
    state: DesktopVaultState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(340.dp)
            .fillMaxHeight()
            .background(CardBg)
            .padding(14.dp),
    ) {
        when {
            state.selectedIds.size > 1 -> BatchAssignInspector(state)
            state.focusedArt != null -> SingleArtInspector(state, state.focusedArt!!)
            else -> IdleVaultInspector(state)
        }
    }
}

@Composable
private fun IdleVaultInspector(state: DesktopVaultState) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("详情检查器", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text("点击左侧任意稿件即可在此直接查看与内联编辑元数据，双击或按 Space 进入大图灯箱。", color = Muted, fontSize = 12.sp)

        DSectionLabel("快捷键速查")
        val tips = listOf(
            "Space / 双击" to "大图灯箱看图（滚轮缩放）",
            "← / →" to "灯箱内切换上一件 / 下一件",
            "1 ~ 9 / ↑ ↓" to "秒切当前槽位的不同版本",
            "Ctrl + V" to "粘贴剪贴板图片直接入库",
            "拖入文件" to "将图片拖进窗口立即入库",
            "Ctrl / Shift + 点" to "多选 / 区间连选批量整理",
            "Ctrl + Z / Y" to "撤销 / 重做最近一次修改",
            "S" to "快速切换星标收藏",
            "Ctrl + Shift + R" to "在资源管理器中定位原图",
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(CHigh)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            tips.forEach { (k, v) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(k, color = Accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(106.dp))
                    Text(v, color = OnMid, fontSize = 11.5.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SingleArtInspector(state: DesktopVaultState, art: Art) {
    var verIdx by remember(art.id, art.versions.size) {
        mutableIntStateOf(art.versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0))
    }
    val ver = art.versions.getOrNull(verIdx.coerceIn(0, (art.versions.size - 1).coerceAtLeast(0)))
    val imgFile = remember(ver?.blob, ver?.ext, state.lib) { ver?.let { state.lib?.image(it) } }
    val bmp = rememberFullBitmap(imgFile)

    // 内联编辑草稿态（随 art.id 与 dataRevision 重置）
    var title by remember(art.id, state.dataRevision) { mutableStateOf(art.title) }
    var artistStr by remember(art.id, state.dataRevision) { mutableStateOf(state.names.artistName(art.artistId).orEmpty()) }
    var selfMade by remember(art.id, state.dataRevision) { mutableStateOf(art.selfMade) }
    var priceStr by remember(art.id, state.dataRevision) { mutableStateOf(art.priceTotal?.toString().orEmpty()) }
    var platform by remember(art.id, state.dataRevision) { mutableStateOf(art.platform) }
    var receivedAt by remember(art.id, state.dataRevision) { mutableStateOf(art.receivedAt.orEmpty()) }
    var dateTouched by remember(art.id, state.dataRevision) { mutableStateOf(false) }
    var worldId by remember(art.id, state.dataRevision) { mutableStateOf(art.worldId) }
    var folderId by remember(art.id, state.dataRevision) { mutableStateOf(art.folderId) }
    var roleIds by remember(art.id, state.dataRevision) { mutableStateOf(art.roleIds) }
    var tagStr by remember(art.id, state.dataRevision) { mutableStateOf(state.names.tagsText(art.tagIds)) }
    var note by remember(art.id, state.dataRevision) { mutableStateOf(art.note) }

    val artistSuggestions = remember(state.arts, state.artists.all) { artistPool(state.arts, state.artists).take(10) }
    val tagSuggestions = remember(state.arts, state.tags.all) { tagPool(state.arts, state.tags).take(14) }
    val artistHome = remember(art.artistId, state.artists.all) { state.names.artistHome(art.artistId) }

    // 双向关联：出链 + 内存倒排入链
    val backlinks = remember(art.id, state.arts) {
        state.arts.filter { other -> other.id != art.id && other.links.any { it.targetId == art.id } }
    }

    Column(Modifier.fillMaxSize()) {
        // ── 顶部操作栏 ──
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = if (art.kind == ArtKind.NonArt) "非稿件详情" else "稿件详情",
                color = Paper,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            DIconButton(
                icon = DI.Star,
                tint = if (art.starred) Amber else Muted,
                filled = art.starred,
                onClick = { state.toggleStar(art) },
            )
            DIconButton(
                icon = DI.FolderOpen,
                tint = Paper,
                onClick = { imgFile?.let(DesktopOsActions::revealInExplorer) },
            )
            DIconButton(
                icon = DI.Trash,
                tint = Warn,
                onClick = { state.showDeleteConfirmFor = listOf(art.id) },
            )
        }

        Spacer(Modifier.height(8.dp))

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // ── 预览图（点开大图灯箱） ──
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CHigh)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
                    .clickable { state.openLightbox(art.id, verIdx) },
                contentAlignment = Alignment.Center,
            ) {
                if (ver?.hasAlpha == true) CheckerBoard(Modifier.fillMaxSize(), tileDp = 10.dp)
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = art.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (ver != null) {
                    val sz = imgFile?.takeIf { it.isFile }?.length()?.let(::formatFileSize).orEmpty()
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Ink60)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            "${ver.w}×${ver.h} ${ver.ext.uppercase()} $sz".trim(),
                            color = androidx.compose.ui.graphics.Color.White,
                            fontSize = 10.sp,
                        )
                    }
                }
            }

            // ── 多版本切换 + 快捷文件操作 ──
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                art.versions.forEachIndexed { idx, v ->
                    DChip(
                        text = "${v.label.ifBlank { "版本${idx + 1}" }}${if (v.isPrimary) "★" else ""}",
                        selected = idx == verIdx,
                        onClick = { verIdx = idx },
                    )
                }
                DChip("管理版本…", false) { state.showVersionManagerFor = art.id }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                DButton("定位原图", icon = DI.FolderOpen, modifier = Modifier.weight(1f), onClick = {
                    imgFile?.let(DesktopOsActions::revealInExplorer)
                })
                DButton("复制图片", modifier = Modifier.weight(1f), onClick = {
                    if (imgFile != null && DesktopOsActions.copyImageToClipboard(imgFile)) {
                        state.showToast("已复制原图到剪贴板")
                    }
                })
                DButton("看图", icon = DI.External, onClick = {
                    imgFile?.let(DesktopOsActions::openWithSystemDefault)
                })
            }

            // ── 内联元数据表单 ──
            DSectionLabel("标题")
            DTextField(title, { title = it }, "稿件标题")

            if (art.kind == ArtKind.Artwork) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        DSectionLabel("价格 (元，0=免费)")
                        DTextField(priceStr, { priceStr = it.filter(Char::isDigit) }, "未填")
                    }
                    Column(Modifier.weight(1f)) {
                        DSectionLabel("平台")
                        DTextField(platform, { platform = it }, "如 米画师 / 私约")
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    DSectionLabel("画师", Modifier.weight(1f))
                    DChip("自制", selected = selfMade) {
                        selfMade = !selfMade
                        if (selfMade) artistStr = ""
                    }
                    if (artistHome != null) {
                        Spacer(Modifier.width(6.dp))
                        DChip(ArtistLink.label(artistHome) + " ↗", false) {
                            DesktopOsActions.openUrlInBrowser(artistHome)
                        }
                    }
                }
                if (!selfMade) {
                    DTextField(artistStr, { artistStr = it }, "输入画师名（保存时自动建档）")
                    if (artistSuggestions.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            artistSuggestions.forEach { (name, _) ->
                                DChip(name, selected = artistStr.trim() == name) {
                                    artistStr = name
                                    selfMade = false
                                }
                            }
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                DSectionLabel("收稿时间", Modifier.weight(1f))
                if (art.dateGuessed && !dateTouched) {
                    DChip("推断时间 · 点此确认", selected = true, accentColor = Amber) {
                        dateTouched = true
                        if (!Dates.hasTime(receivedAt) && receivedAt.length >= 10) {
                            receivedAt = "${receivedAt.take(10)} 12:00:00"
                        }
                    }
                }
            }
            DTextField(
                value = receivedAt,
                onValueChange = { receivedAt = it; dateTouched = true },
                placeholder = "yyyy-MM-dd HH:mm:ss",
            )

            DSectionLabel("世界观")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                DChip("未分", worldId == null) { worldId = null }
                state.tax.worlds.forEach { w ->
                    DChip(w.name, worldId == w.id) { worldId = if (worldId == w.id) null else w.id }
                }
            }

            DSectionLabel(if (art.kind == ArtKind.NonArt) "非稿件分类" else "归档文件夹")
            val availFolders = if (art.kind == ArtKind.NonArt) state.folders.nonArtFolders else state.folders.artworkFolders
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (art.kind == ArtKind.Artwork) {
                    DChip("未分类", folderId == null) { folderId = null }
                }
                availFolders.forEach { f ->
                    DChip(f.name, folderId == f.id) { folderId = if (folderId == f.id) null else f.id }
                }
            }

            DSectionLabel("角色 (${roleIds.size})")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                state.tax.roles.forEach { r ->
                    val on = r.id in roleIds
                    DChip(r.name, on) {
                        roleIds = if (on) roleIds - r.id else roleIds + r.id
                    }
                }
            }

            DSectionLabel("标签（空格分隔）")
            DTextField(tagStr, { tagStr = it }, "如 立绘 头像 双人")
            if (tagSuggestions.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val curTags = tagList(tagStr).toSet()
                    tagSuggestions.forEach { (t, _) ->
                        DChip(t, selected = t in curTags) { tagStr = toggleTag(tagStr, t) }
                    }
                }
            }

            DSectionLabel("备注")
            DTextField(note, { note = it }, "自由备注（参与全局搜索）", singleLine = false, minHeight = 62.dp)

            // ── 双向关联 ──
            Row(verticalAlignment = Alignment.CenterVertically) {
                DSectionLabel("双向关联 (${art.links.size + backlinks.size})", Modifier.weight(1f))
                DChip("+ 添加关联", false) { state.showLinkDialogFor = listOf(art.id) }
            }
            art.links.forEach { link ->
                val target = state.arts.firstOrNull { it.id == link.targetId }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(CHigh)
                        .clickable {
                            if (target != null) {
                                state.selectedIds = setOf(target.id)
                                state.anchorId = target.id
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("→ ${link.label.ifBlank { "关联" }}：", color = Accent, fontSize = 11.5.sp)
                    Text(
                        target?.title?.ifBlank { "未命名" } ?: "已删/缺失(${link.targetId.take(6)})",
                        color = Paper,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    DIconButton(DI.Close, size = 20.dp, iconSize = 11.dp, onClick = {
                        state.removeLinkFromArt(art.id, link.targetId)
                    })
                }
            }
            backlinks.forEach { src ->
                val lbl = src.links.firstOrNull { it.targetId == art.id }?.label.orEmpty()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(CHigh)
                        .clickable {
                            state.selectedIds = setOf(src.id)
                            state.anchorId = src.id
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("← ${lbl.ifBlank { "被关联" }}：", color = Mint, fontSize = 11.5.sp)
                    Text(
                        src.title.ifBlank { "未命名" },
                        color = Paper,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DButton(
                    text = if (art.kind == ArtKind.Artwork) "转为非稿件" else "转为普通稿件",
                    onClick = { state.convertKind(art, toNonArt = art.kind == ArtKind.Artwork, folderId = null) },
                )
            }
            Spacer(Modifier.height(10.dp))
        }

        // ── 底部保存栏 ──
        Box(Modifier.fillMaxWidth().height(1.dp).background(OutlineSoft))
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            DButton(
                text = "保存修改",
                primary = true,
                modifier = Modifier.weight(1f),
                onClick = {
                    val priceVal = priceStr.trim().takeIf { it.isNotEmpty() }?.toLongOrNull()
                    val form = ImportForm(
                        worldId = worldId,
                        folderId = folderId,
                        roleIds = roleIds,
                        title = title,
                        artist = if (selfMade) "" else artistStr,
                        selfMade = selfMade,
                        platform = platform,
                        note = note,
                        priceTotal = priceVal,
                        receivedAt = receivedAt.ifBlank { Dates.now() },
                        dateGuessed = if (dateTouched) false else art.dateGuessed,
                        tags = tagList(tagStr),
                        kind = art.kind,
                        links = art.links,
                    )
                    state.editArt(art.id, form)
                },
            )
            DButton("大图", onClick = { state.openLightbox(art.id, verIdx) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BatchAssignInspector(state: DesktopVaultState) {
    val ids = state.selectedIds.toList()
    val pickedArts = remember(ids, state.arts) {
        val set = ids.toSet()
        state.arts.filter { it.id in set }
    }
    val totalSpend = remember(pickedArts) { pickedArts.mapNotNull { it.priceTotal }.sum() }

    var worldId by remember { mutableStateOf<String?>(null) }
    var folderId by remember { mutableStateOf<String?>(null) }
    var roleMode by remember { mutableStateOf(FieldMode.Skip) }
    var roleIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var tagMode by remember { mutableStateOf(FieldMode.Skip) }
    var tagStr by remember { mutableStateOf("") }
    var artistStr by remember { mutableStateOf("") }
    var artistEnabled by remember { mutableStateOf(false) }
    var setSelfMade by remember { mutableStateOf<Boolean?>(null) }
    var priceStr by remember { mutableStateOf("") }
    var platformStr by remember { mutableStateOf("") }
    var dateStr by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        Text("批量赋值 (${ids.size} 件)", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text("仅修改你填选的字段，未勾选的字段保持原样 · 已选合计 ¥$totalSpend", color = Muted, fontSize = 11.5.sp)
        Spacer(Modifier.height(8.dp))

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DSectionLabel("世界观（不选则不动）")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DChip("不改", worldId == null) { worldId = null }
                DChip("清空", worldId == "") { worldId = "" }
                state.tax.worlds.forEach { w ->
                    DChip(w.name, worldId == w.id) { worldId = w.id }
                }
            }

            DSectionLabel("归档文件夹（不选则不动）")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DChip("不改", folderId == null) { folderId = null }
                DChip("未分类", folderId == "") { folderId = "" }
                state.folders.artworkFolders.forEach { f ->
                    DChip(f.name, folderId == f.id) { folderId = f.id }
                }
            }

            DSectionLabel("角色（模式：${roleMode.name}）")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DChip("不动", roleMode == FieldMode.Skip) { roleMode = FieldMode.Skip }
                DChip("追加", roleMode == FieldMode.Add) { roleMode = FieldMode.Add }
                DChip("移除", roleMode == FieldMode.Remove) { roleMode = FieldMode.Remove }
                DChip("替换", roleMode == FieldMode.Replace) { roleMode = FieldMode.Replace }
                DChip("清空", roleMode == FieldMode.Clear) { roleMode = FieldMode.Clear; roleIds = emptyList() }
            }
            if (roleMode != FieldMode.Skip && roleMode != FieldMode.Clear) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    state.tax.roles.forEach { r ->
                        val on = r.id in roleIds
                        DChip(r.name, on) { roleIds = if (on) roleIds - r.id else roleIds + r.id }
                    }
                }
            }

            DSectionLabel("标签（模式：${tagMode.name}）")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DChip("不动", tagMode == FieldMode.Skip) { tagMode = FieldMode.Skip }
                DChip("追加", tagMode == FieldMode.Add) { tagMode = FieldMode.Add }
                DChip("移除", tagMode == FieldMode.Remove) { tagMode = FieldMode.Remove }
                DChip("替换", tagMode == FieldMode.Replace) { tagMode = FieldMode.Replace }
                DChip("清空", tagMode == FieldMode.Clear) { tagMode = FieldMode.Clear; tagStr = "" }
            }
            if (tagMode != FieldMode.Skip && tagMode != FieldMode.Clear) {
                DTextField(tagStr, { tagStr = it }, "空格分隔多个标签")
            }

            DSectionLabel("画师 / 自制")
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DChip("不动", !artistEnabled && setSelfMade == null) { artistEnabled = false; setSelfMade = null }
                DChip("指定画师", artistEnabled) { artistEnabled = true; setSelfMade = false }
                DChip("设为自制", setSelfMade == true) { artistEnabled = false; setSelfMade = true }
            }
            if (artistEnabled) {
                DTextField(artistStr, { artistStr = it }, "输入画师名（留空=清空画师）")
            }

            DSectionLabel("单件价格 / 平台 / 确认日期（留空则不动）")
            DTextField(priceStr, { priceStr = it.filter(Char::isDigit) }, "每件价格（元）")
            DTextField(platformStr, { platformStr = it }, "平台（如 米画师）")
            DTextField(dateStr, { dateStr = it }, "收稿时间 yyyy-MM-dd HH:mm:ss")
        }

        Spacer(Modifier.height(8.dp))
        DButton(
            text = "应用批量赋值 (${ids.size} 件)",
            primary = true,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val patch = AssignPatch(
                    worldId = worldId,
                    folderId = folderId,
                    roleMode = roleMode,
                    roleIds = roleIds,
                    tagMode = tagMode,
                    tags = tagList(tagStr),
                    artist = if (setSelfMade == true) "" else if (artistEnabled) artistStr else null,
                    selfMade = setSelfMade,
                    platform = platformStr.trim().takeIf { it.isNotEmpty() },
                    receivedAt = dateStr.trim().takeIf { it.isNotEmpty() },
                    priceTotal = priceStr.trim().takeIf { it.isNotEmpty() }?.toLongOrNull(),
                )
                if (patch.isEmpty) {
                    state.showToast("尚未选择任何要修改的字段")
                } else {
                    state.applyBatchAssign(ids, patch)
                }
            },
        )
    }
}
