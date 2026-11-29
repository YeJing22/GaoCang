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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import com.yejing.artvault.Art
import com.yejing.artvault.ArtKind
import com.yejing.artvault.ArtistLink
import com.yejing.artvault.AssignPatch
import com.yejing.artvault.Dates
import com.yejing.artvault.FieldMode
import com.yejing.artvault.ImportForm
import com.yejing.artvault.artistPool
import com.yejing.artvault.formatFileSize
import com.yejing.artvault.tagPool

/**
 * 右侧常驻智能上下文检查器（Inspector）：
 * - 未选中：展示库概览与桌面端高效键鼠速查；
 * - 单选：桌面原生**即时自动保存**（点选胶囊/日期立即落盘，文本框失焦或回车自动落盘，切图绝不丢改动，配合 Ctrl+Z 秒撤）；
 * - 多选：TagStudio / Allusion 风格聚合检查器（直观列出共有/部分含有的角色与标签，点 `×` 一键剥离，下方完整批量赋值表单）。
 */
@Composable
fun DesktopInspectorPane(
    state: DesktopVaultState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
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
    val counted = remember(state.arts) { state.arts.count { it.kind == ArtKind.Artwork } }
    val nonArt = state.arts.size - counted
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("详情检查器", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "当前库含普通稿件 $counted 件、非稿件 $nonArt 件。\n单击任意卡片即在此即时编辑属性（无需手动点保存），多选自动切换为聚合批量工作台。",
            color = Muted,
            fontSize = 12.sp,
        )

        DSectionLabel("桌面键鼠高效操作速查")
        val tips = listOf(
            "左键拉框拖拽" to "橡皮筋框选多张稿件（贴边自动滚屏）",
            "左上角勾选框" to "单手纯鼠标点击累加/取消多选",
            "Ctrl / Shift + 点" to "跳选多张 / 连续区间多选",
            "Ctrl + A / Esc" to "全选当前筛选结果 / 清空多选",
            "Ctrl + K" to "全局快速跳转任意角色/画师/标签/工具",
            "Alt + 点侧边栏" to "直接将该角色/标签/文件夹设为排除条件",
            "Space / 双击" to "大图灯箱（滚轮以光标为中心缩放）",
            "← → / ↑ ↓" to "网格游走选图；灯箱内翻稿与切版本",
            "Ctrl + Z / Y" to "撤销 / 重做最近修改",
            "拖入文件夹" to "递归扫描入库并按一级子目录自动归档",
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
                    Text(k, color = Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(108.dp))
                    Text(v, color = OnMid, fontSize = 11.sp)
                }
            }
        }
    }
}

private data class InspectorResolvedLink(
    val other: Art,
    val label: String,
    val outgoing: Boolean,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SingleArtInspector(state: DesktopVaultState, art: Art) {
    var verIdx by remember(art.id, art.versions.size) {
        mutableIntStateOf(art.versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0))
    }
    val ver = art.versions.getOrNull(verIdx.coerceIn(0, (art.versions.size - 1).coerceAtLeast(0)))
    val imgFile = remember(ver?.blob, ver?.ext, state.lib) { ver?.let { state.lib?.image(it) } }
    val bmp = rememberFullBitmap(imgFile, autoPlay = state.autoPlayGif)

    val origTitle = art.title
    val origArtist = remember(art.id, art.artistId, state.artists.all) { state.names.artistName(art.artistId).orEmpty() }
    val origPriceStr = remember(art.id, art.priceTotal) { art.priceTotal?.toString().orEmpty() }
    val origPlatform = art.platform
    val origNote = art.note
    val currentTags = remember(art.id, art.tagIds, state.tags.all) { state.names.tagsOf(art.tagIds) }

    // 仅文本输入框维护草稿态（失焦或按 Enter 即对比原值自动提交）
    var titleDraft by remember(art.id, origTitle) { mutableStateOf(origTitle) }
    var priceDraft by remember(art.id, origPriceStr) { mutableStateOf(origPriceStr) }
    var platformDraft by remember(art.id, origPlatform) { mutableStateOf(origPlatform) }
    var noteDraft by remember(art.id, origNote) { mutableStateOf(origNote) }

    var showDatePicker by remember { mutableStateOf(false) }
    var showTagPicker by remember { mutableStateOf(false) }
    var showArtistPicker by remember { mutableStateOf(false) }

    val artistPoolList = remember(state.arts, state.artists.all) { artistPool(state.arts, state.artists) }
    val tagPoolList = remember(state.arts, state.tags.all) { tagPool(state.arts, state.tags) }
    val artistHome = remember(art.artistId, state.artists.all) { state.names.artistHome(art.artistId) }

    fun buildBaseForm(
        nextTitle: String = titleDraft,
        nextArtist: String = origArtist,
        nextSelfMade: Boolean = art.selfMade,
        nextPrice: Long? = priceDraft.trim().takeIf { it.isNotEmpty() }?.toLongOrNull(),
        nextPlatform: String = platformDraft,
        nextNote: String = noteDraft,
        nextReceivedAt: String = art.receivedAt ?: Dates.now(),
        nextDateGuessed: Boolean = art.dateGuessed,
        nextWorldId: String? = art.worldId,
        nextFolderId: String? = art.folderId,
        nextRoleIds: List<String> = art.roleIds,
        nextTags: List<String> = currentTags,
    ): ImportForm = ImportForm(
        worldId = nextWorldId,
        folderId = nextFolderId,
        roleIds = nextRoleIds,
        title = nextTitle,
        artist = if (nextSelfMade) "" else nextArtist,
        selfMade = nextSelfMade,
        platform = nextPlatform,
        note = nextNote,
        priceTotal = nextPrice,
        receivedAt = nextReceivedAt.ifBlank { Dates.now() },
        dateGuessed = nextDateGuessed,
        tags = nextTags,
        kind = art.kind,
        links = art.links,
    )

    fun flushTextDraftsIfDirty(label: String = "编辑稿件文本") {
        val textDirty = titleDraft.trim() != origTitle.trim() ||
            priceDraft.trim() != origPriceStr.trim() ||
            platformDraft.trim() != origPlatform.trim() ||
            noteDraft.trim() != origNote.trim()
        if (textDirty) {
            state.editArtAutoSave(art.id, buildBaseForm(), label)
        }
    }

    // 切换选中另一张稿件导致本实例卸载时，若输入框有未失焦的文字修改，自动落盘绝不丢数据
    val latestFlush by rememberUpdatedState(::flushTextDraftsIfDirty)
    DisposableEffect(art.id) {
        onDispose { latestFlush("切换自动保存") }
    }

    // 双向关联（按对方 ID 合并去重，统一使用「A 是 B 的…」无箭头句式）
    val mergedLinks = remember(art.id, art.links, state.arts) {
        val byId = state.arts.associateBy { it.id }
        val outList = art.links.mapNotNull { l ->
            byId[l.targetId]?.let { InspectorResolvedLink(it, l.label, outgoing = true) }
        }
        val outIds = outList.mapTo(HashSet()) { it.other.id }
        val backList = state.arts.mapNotNull { src ->
            if (src.id == art.id || src.id in outIds) null
            else src.links.firstOrNull { it.targetId == art.id }?.let { l ->
                InspectorResolvedLink(src, l.label, outgoing = false)
            }
        }
        outList + backList
    }

    Column(Modifier.fillMaxSize()) {
        // ── 顶部栏 + 即时自动保存状态指示 ──
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = if (art.kind == ArtKind.NonArt) "非稿件详情" else "稿件详情",
                color = Paper,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (state.lastAutoSaveAt > 0L) "✓ 已自动保存" else "即时自动保存",
                color = if (state.lastAutoSaveAt > 0L) Mint else Muted,
                fontSize = 10.5.sp,
                modifier = Modifier.weight(1f),
                maxLines = 1,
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
            // ── 预览图（单击进入大图灯箱） ──
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(206.dp)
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
                            color = Color.White,
                            fontSize = 10.sp,
                        )
                    }
                }
            }

            // ── 版本条与文件操作 ──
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
                DButton("复制原图", modifier = Modifier.weight(1f), onClick = {
                    if (imgFile != null && DesktopOsActions.copyImageToClipboard(imgFile)) {
                        state.showToast("已复制原图到剪贴板")
                    }
                })
                DButton("大图", onClick = { state.openLightbox(art.id, verIdx) })
            }

            // ── 标题（回车或失焦自动存） ──
            DSectionLabel("标题")
            DTextField(
                value = titleDraft,
                onValueChange = { titleDraft = it },
                placeholder = "输入标题（回车或失焦自动保存）",
                onCommit = { flushTextDraftsIfDirty("修改标题") },
            )

            // ── 普通稿件专属：价格 / 平台 / 画师弹窗选择 ──
            if (art.kind == ArtKind.Artwork) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        DSectionLabel("价格 ¥ (0=免费)")
                        DTextField(
                            value = priceDraft,
                            onValueChange = { priceDraft = it.filter(Char::isDigit) },
                            placeholder = "未记价",
                            onCommit = { flushTextDraftsIfDirty("修改价格") },
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        DSectionLabel("约稿平台")
                        DTextField(
                            value = platformDraft,
                            onValueChange = { platformDraft = it },
                            placeholder = "如 米画师 / 私约",
                            onCommit = { flushTextDraftsIfDirty("修改平台") },
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    DSectionLabel("画师", Modifier.weight(1f))
                    if (artistHome != null) {
                        DChip(ArtistLink.label(artistHome) + " ↗", false) {
                            DesktopOsActions.openUrlInBrowser(artistHome)
                        }
                    }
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
                        art.selfMade -> "自制"
                        origArtist.isNotBlank() -> origArtist
                        else -> "点击选择或新建画师…"
                    }
                    Text(
                        disp,
                        color = if (!art.selfMade && origArtist.isBlank()) Muted else Paper,
                        fontSize = 12.5.sp,
                        modifier = Modifier.weight(1f),
                    )
                    DIcon(DI.ChevronDown, Muted, size = 14.dp)
                }
            }

            // ── 收稿时间（统一日历时间弹窗 + 待矫时「就是这个」一键确认） ──
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DSectionLabel("收稿时间", Modifier.weight(1f))
                if (art.dateGuessed) {
                    DChip("推断时间 · 就是这个", selected = true, accentColor = Amber) {
                        val confirmed = art.receivedAt?.takeIf { it.isNotBlank() } ?: Dates.now()
                        state.editArtAutoSave(
                            art.id,
                            buildBaseForm(nextReceivedAt = confirmed, nextDateGuessed = false),
                            "确认收稿时间",
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(CHigh)
                    .border(1.dp, if (art.dateGuessed) Amber.copy(alpha = 0.6f) else Outline, RoundedCornerShape(8.dp))
                    .clickable { showDatePicker = true }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DIcon(DI.Calendar, if (art.dateGuessed) Amber else Accent, size = 14.dp)
                Spacer(Modifier.width(7.dp))
                Text(
                    art.receivedAt?.ifBlank { "未记录日期" } ?: "未记录日期",
                    color = Paper,
                    fontSize = 12.5.sp,
                    modifier = Modifier.weight(1f),
                )
                if (art.dateGuessed) {
                    Text("待确认", color = Amber, fontSize = 10.5.sp)
                }
            }

            // ── 世界观（点选即存） ──
            DSectionLabel("世界观")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                DChip("未分", art.worldId == null) {
                    if (art.worldId != null) {
                        state.editArtAutoSave(art.id, buildBaseForm(nextWorldId = null), "清空世界观")
                    }
                }
                state.tax.worlds.forEach { w ->
                    val on = art.worldId == w.id
                    DChip(w.name, on) {
                        val nextW = if (on) null else w.id
                        state.editArtAutoSave(art.id, buildBaseForm(nextWorldId = nextW), "修改世界观")
                    }
                }
            }

            // ── 归档文件夹 / 非稿件分类（点选即存） ──
            DSectionLabel(if (art.kind == ArtKind.NonArt) "非稿件分类" else "归档文件夹")
            val availFolders = if (art.kind == ArtKind.NonArt) state.folders.nonArtFolders else state.folders.artworkFolders
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (art.kind == ArtKind.Artwork) {
                    DChip("未分类", art.folderId == null) {
                        if (art.folderId != null) {
                            state.editArtAutoSave(art.id, buildBaseForm(nextFolderId = null), "设为未分类")
                        }
                    }
                }
                availFolders.forEach { f ->
                    val on = art.folderId == f.id
                    DChip(f.name, on) {
                        val nextF = if (on && art.kind == ArtKind.Artwork) null else f.id
                        if (nextF != art.folderId) {
                            state.editArtAutoSave(art.id, buildBaseForm(nextFolderId = nextF), "修改归档文件夹")
                        }
                    }
                }
            }

            // ── 角色（优先展示当前世界观角色，跨世界观已选角色也完整保留显示，点选即存） ──
            val candidateRoles = remember(art.worldId, art.roleIds, state.tax.roles) {
                if (art.worldId == null) state.tax.roles
                else {
                    val inWorld = state.tax.rolesOf(art.worldId)
                    val crossWorld = state.tax.roles.filter { it.id in art.roleIds && it.worldId != art.worldId }
                    (inWorld + crossWorld).distinctBy { it.id }
                }
            }
            DSectionLabel("角色 (${art.roleIds.size})")
            if (candidateRoles.isEmpty()) {
                Text("暂无可选角色，可在左侧世界观树右键新建", color = Muted, fontSize = 11.5.sp)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    candidateRoles.forEach { r ->
                        val on = r.id in art.roleIds
                        DChip(r.name, on) {
                            val nextR = if (on) art.roleIds - r.id else art.roleIds + r.id
                            state.editArtAutoSave(art.id, buildBaseForm(nextRoleIds = nextR), "修改角色")
                        }
                    }
                }
            }

            // ── 结构化标签胶囊 + 分组折叠选签弹窗（点 × 即删、确认即存） ──
            Row(verticalAlignment = Alignment.CenterVertically) {
                DSectionLabel("标签 (${currentTags.size})", Modifier.weight(1f))
                DChip("+ 选择 / 新建标签", false) { showTagPicker = true }
            }
            if (currentTags.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(CHigh)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(8.dp))
                        .clickable { showTagPicker = true }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text("暂无标签，点击打开分组折叠选签器…", color = Muted, fontSize = 12.sp)
                }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    currentTags.forEach { tName ->
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(AccentC)
                                .border(1.dp, Accent.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                .padding(start = 8.dp, end = 5.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("#$tName", color = Accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                "×",
                                color = Accent,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable {
                                        val nextT = currentTags - tName
                                        state.editArtAutoSave(art.id, buildBaseForm(nextTags = nextT), "移除标签「$tName」")
                                    }
                                    .padding(horizontal = 3.dp),
                            )
                        }
                    }
                }
            }

            // ── 备注（失焦或 Ctrl+Enter 自动存） ──
            DSectionLabel("备注")
            DTextField(
                value = noteDraft,
                onValueChange = { noteDraft = it },
                placeholder = "自由备注（参与全局搜索，失焦或 Ctrl+Enter 保存）",
                singleLine = false,
                minHeight = 60.dp,
                onCommit = { flushTextDraftsIfDirty("修改备注") },
            )

            // ── 双向关联（统一无箭头「A 是 B 的…」文案） ──
            Row(verticalAlignment = Alignment.CenterVertically) {
                DSectionLabel("双向关联 (${mergedLinks.size})", Modifier.weight(1f))
                DChip("+ 添加关联", false) { state.showLinkDialogFor = listOf(art.id) }
            }
            mergedLinks.forEach { item ->
                val otherTitle = item.other.title.ifBlank { "未命名" }
                val relText = item.label.ifBlank { "关联条目" }
                val sentence = if (item.outgoing) {
                    "本稿 是「$otherTitle」的 $relText"
                } else {
                    "「$otherTitle」是 本稿 的 $relText"
                }
                val otherThumb = item.other.primary?.let { v -> state.lib?.thumb(v)?.takeIf { it.isFile } ?: state.lib?.blob(v) }
                val otherBmp = rememberThumbBitmap(otherThumb)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(CHigh)
                        .clickable {
                            state.selectedIds = linkedSetOf(item.other.id)
                            state.anchorId = item.other.id
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(32.dp).clip(RoundedCornerShape(5.dp)).background(Ink)) {
                        if (otherBmp != null) {
                            Image(otherBmp, otherTitle, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }
                    Text(
                        sentence,
                        color = Paper,
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    DIconButton(DI.Close, size = 20.dp, iconSize = 11.dp, onClick = {
                        if (item.outgoing) {
                            state.removeLinkFromArt(art.id, item.other.id)
                        } else {
                            state.removeLinkFromArt(item.other.id, art.id)
                        }
                    })
                }
            }

            Spacer(Modifier.height(6.dp))
            DButton(
                text = if (art.kind == ArtKind.Artwork) "转为非稿件" else "转回普通稿件",
                onClick = { state.convertKind(art, toNonArt = art.kind == ArtKind.Artwork, folderId = null) },
            )
            Spacer(Modifier.height(10.dp))
        }
    }

    if (showDatePicker) {
        DesktopDateTimeDialog(
            initial = art.receivedAt,
            onDismiss = { showDatePicker = false },
            onConfirm = { picked ->
                showDatePicker = false
                state.editArtAutoSave(
                    art.id,
                    buildBaseForm(nextReceivedAt = picked, nextDateGuessed = false),
                    "修改收稿时间",
                )
            },
        )
    }

    if (showTagPicker) {
        DesktopTagPickerDialog(
            pool = tagPoolList,
            tags = state.tags,
            current = currentTags,
            onDismiss = { showTagPicker = false },
            onConfirm = { picked ->
                showTagPicker = false
                if (picked != currentTags) {
                    state.editArtAutoSave(art.id, buildBaseForm(nextTags = picked), "修改标签")
                }
            },
        )
    }

    if (showArtistPicker) {
        DesktopArtistPickerDialog(
            pool = artistPoolList,
            artists = state.artists,
            current = origArtist,
            selfMade = art.selfMade,
            onDismiss = { showArtistPicker = false },
            onSelectArtist = { name ->
                showArtistPicker = false
                state.editArtAutoSave(
                    art.id,
                    buildBaseForm(nextArtist = name, nextSelfMade = false),
                    "修改画师为「$name」",
                )
            },
            onSelectSelfMade = {
                showArtistPicker = false
                state.editArtAutoSave(
                    art.id,
                    buildBaseForm(nextArtist = "", nextSelfMade = true),
                    "设为自制",
                )
            },
            onClear = {
                showArtistPicker = false
                state.editArtAutoSave(
                    art.id,
                    buildBaseForm(nextArtist = "", nextSelfMade = false),
                    "清空画师",
                )
            },
        )
    }
}

// ── 多选聚合检查器（TagStudio / Allusion 风格：一键剥离已有项 + 全字段批量赋值） ──

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BatchAssignInspector(state: DesktopVaultState) {
    val ids = remember(state.selectedIds) { state.selectedIds.toList() }
    val pickedArts = remember(ids, state.arts) {
        val set = ids.toSet()
        state.arts.filter { it.id in set }
    }
    val totalSpend = remember(pickedArts) { pickedArts.mapNotNull { it.priceTotal }.sum() }
    val allArtwork = remember(pickedArts) { pickedArts.all { it.kind == ArtKind.Artwork } }
    val allNonArt = remember(pickedArts) { pickedArts.isNotEmpty() && pickedArts.all { it.kind == ArtKind.NonArt } }

    // 聚合所选条目中已存在的角色与标签频次（方便直接点 × 一键批量移除！）
    val presentRoles = remember(pickedArts, state.tax.roles) {
        val counts = LinkedHashMap<String, Int>()
        pickedArts.forEach { a -> a.roleIds.distinct().forEach { rid -> counts[rid] = (counts[rid] ?: 0) + 1 } }
        counts.entries.mapNotNull { (rid, cnt) -> state.tax.roles.firstOrNull { it.id == rid }?.let { it to cnt } }
    }
    val presentTags = remember(pickedArts, state.tags.all) {
        val counts = LinkedHashMap<String, Int>()
        pickedArts.forEach { a ->
            a.tagIds.distinct().forEach { tid ->
                state.tags.byId(tid)?.name?.let { name -> counts[name] = (counts[name] ?: 0) + 1 }
            }
        }
        counts.entries.map { it.key to it.value }
    }

    var worldId by remember { mutableStateOf<String?>(null) }
    var folderId by remember { mutableStateOf<String?>(null) }
    var roleMode by remember { mutableStateOf(FieldMode.Skip) }
    var roleIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var tagMode by remember { mutableStateOf(FieldMode.Skip) }
    var chosenTags by remember { mutableStateOf<List<String>>(emptyList()) }
    var artistStr by remember { mutableStateOf("") }
    var artistTouched by remember { mutableStateOf(false) }
    var setSelfMade by remember { mutableStateOf<Boolean?>(null) }
    var priceStr by remember { mutableStateOf("") }
    var platformStr by remember { mutableStateOf("") }
    var dateStr by remember { mutableStateOf("") }

    var showTagPicker by remember { mutableStateOf(false) }
    var showArtistPicker by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }

    val fullTagPool = remember(state.arts, state.tags.all) { tagPool(state.arts, state.tags) }
    val fullArtistPool = remember(state.arts, state.artists.all) { artistPool(state.arts, state.artists) }
    val presentRoleIdSet = remember(presentRoles) { presentRoles.mapTo(LinkedHashSet()) { it.first.id } }

    val candidateRoles = remember(worldId, roleMode, state.tax, presentRoleIdSet) {
        when {
            roleMode == FieldMode.Remove -> state.tax.roles.filter { it.id in presentRoleIdSet }
            worldId.isNullOrEmpty() -> state.tax.roles
            else -> state.tax.rolesOf(worldId)
        }
    }

    val draftPatch = AssignPatch(
        worldId = worldId,
        folderId = folderId,
        roleMode = roleMode,
        roleIds = roleIds.toList(),
        tagMode = tagMode,
        tags = chosenTags,
        artist = when {
            setSelfMade == true -> ""
            artistTouched -> artistStr.trim()
            else -> null
        },
        selfMade = setSelfMade,
        platform = platformStr.trim().takeIf { it.isNotEmpty() },
        receivedAt = dateStr.trim().takeIf { it.isNotEmpty() },
        priceTotal = priceStr.trim().takeIf { it.isNotEmpty() }?.toLongOrNull(),
    )

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "已多选 ${ids.size} 件",
                color = Paper,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            DChip("退出多选", false) { state.clearSelection() }
        }
        Text(
            "合计已记金额 ¥$totalSpend · 未选项目保持原值不动",
            color = Muted,
            fontSize = 11.5.sp,
        )
        Spacer(Modifier.height(8.dp))

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // ── 快捷剥离区：直接展示这批稿件含有的角色/标签/世界观，点一下立即批量去掉 ──
            if (presentRoles.isNotEmpty() || presentTags.isNotEmpty() || pickedArts.any { it.worldId != null }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CHigh)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("所选条目含有的字段（点 × 立即批量去掉）", color = OnMid, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (pickedArts.any { it.worldId != null }) {
                            DChip("清世界观", false) {
                                state.applyBatchAssign(ids, AssignPatch(worldId = ""))
                            }
                        }
                    }
                    if (presentRoles.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            presentRoles.forEach { (r, cnt) ->
                                QuickRemovePill(
                                    label = "${r.name} ($cnt/${ids.size})",
                                    onRemove = {
                                        state.applyBatchAssign(ids, AssignPatch(roleMode = FieldMode.Remove, roleIds = listOf(r.id)))
                                    },
                                )
                            }
                        }
                    }
                    if (presentTags.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            presentTags.forEach { (tName, cnt) ->
                                QuickRemovePill(
                                    label = "#$tName ($cnt/${ids.size})",
                                    onRemove = {
                                        state.applyBatchAssign(ids, AssignPatch(tagMode = FieldMode.Remove, tags = listOf(tName)))
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // ── 组合批量赋值表单 ──
            DSectionLabel("世界观")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                DChip("不改", worldId == null) { worldId = null }
                DChip("清空", worldId == "") { worldId = if (worldId == "") null else "" }
                state.tax.worlds.forEach { w ->
                    DChip(w.name, worldId == w.id) { worldId = if (worldId == w.id) null else w.id }
                }
            }

            if (allArtwork) {
                DSectionLabel("归档文件夹")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    DChip("不改", folderId == null) { folderId = null }
                    DChip("未分类", folderId == "") { folderId = if (folderId == "") null else "" }
                    state.folders.artworkFolders.forEach { f ->
                        DChip(f.name, folderId == f.id) { folderId = if (folderId == f.id) null else f.id }
                    }
                }
            } else if (allNonArt && state.folders.nonArtFolders.isNotEmpty()) {
                DSectionLabel("非稿件分类")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    DChip("不改", folderId == null) { folderId = null }
                    state.folders.nonArtFolders.forEach { f ->
                        DChip(f.name, folderId == f.id) { folderId = if (folderId == f.id) null else f.id }
                    }
                }
            }

            DSectionLabel("角色")
            BatchModeChips(roleMode) { next ->
                roleMode = next
                when (next) {
                    FieldMode.Skip, FieldMode.Clear -> roleIds = emptySet()
                    FieldMode.Remove -> roleIds = roleIds.intersect(presentRoleIdSet)
                    else -> Unit
                }
            }
            if (roleMode == FieldMode.Clear) {
                Text("将清空所选条目的全部角色", color = Warn, fontSize = 11.sp)
            } else if (roleMode != FieldMode.Skip) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    candidateRoles.forEach { r ->
                        val on = r.id in roleIds
                        DChip(r.name, on) { roleIds = if (on) roleIds - r.id else roleIds + r.id }
                    }
                }
            }

            DSectionLabel("标签")
            BatchModeChips(tagMode) { next ->
                tagMode = next
                when (next) {
                    FieldMode.Skip, FieldMode.Clear -> chosenTags = emptyList()
                    FieldMode.Remove -> {
                        val valid = presentTags.mapTo(HashSet()) { it.first }
                        chosenTags = chosenTags.filter { it in valid }
                    }
                    else -> Unit
                }
            }
            if (tagMode == FieldMode.Clear) {
                Text("将清空所选条目的全部标签", color = Warn, fontSize = 11.sp)
            } else if (tagMode != FieldMode.Skip) {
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
                    val label = if (chosenTags.isEmpty()) {
                        if (tagMode == FieldMode.Remove) "点击选择要移除的标签…" else "点击选择或新建标签（支持分组折叠）…"
                    } else {
                        chosenTags.joinToString("、") { "#$it" }
                    }
                    Text(label, color = if (chosenTags.isEmpty()) Muted else Accent, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    DIcon(DI.ChevronDown, Muted, size = 14.dp)
                }
            }

            if (allArtwork) {
                DSectionLabel("画师 / 价格 / 平台")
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
                    val artistDisp = when {
                        setSelfMade == true -> "设为：自制"
                        artistTouched && artistStr.isBlank() -> "清空画师"
                        artistTouched -> "画师：$artistStr"
                        else -> "画师：不改（点击选择）"
                    }
                    Text(artistDisp, color = if (!artistTouched && setSelfMade == null) Muted else Paper, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    if (artistTouched || setSelfMade != null) {
                        Text("重置", color = Muted, fontSize = 11.sp, modifier = Modifier.clickable {
                            artistTouched = false; artistStr = ""; setSelfMade = null
                        })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DTextField(priceStr, { priceStr = it.filter(Char::isDigit) }, "单件价格 ¥ (不改)", modifier = Modifier.weight(1f))
                    DTextField(platformStr, { platformStr = it }, "平台 (不改)", modifier = Modifier.weight(1f))
                }
            }

            DSectionLabel("统一收稿时间")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(CHigh)
                    .border(1.dp, Outline, RoundedCornerShape(8.dp))
                    .clickable { showDatePicker = true }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DIcon(DI.Calendar, Muted, size = 14.dp)
                Spacer(Modifier.width(6.dp))
                Text(dateStr.ifBlank { "不改（点击打开日历时间选择）" }, color = if (dateStr.isBlank()) Muted else Paper, fontSize = 12.sp, modifier = Modifier.weight(1f))
                if (dateStr.isNotBlank()) {
                    Text("重置", color = Muted, fontSize = 11.sp, modifier = Modifier.clickable { dateStr = "" })
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        DButton(
            text = if (draftPatch.isEmpty) "在上方选择要批量修改的项" else "应用批量修改 (${ids.size} 件)",
            primary = true,
            enabled = !draftPatch.isEmpty,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                state.applyBatchAssign(ids, draftPatch)
                // 应用后重置补丁草稿，防止重复误点
                worldId = null; folderId = null
                roleMode = FieldMode.Skip; roleIds = emptySet()
                tagMode = FieldMode.Skip; chosenTags = emptyList()
                artistTouched = false; artistStr = ""; setSelfMade = null
                priceStr = ""; platformStr = ""; dateStr = ""
            },
        )
    }

    if (showTagPicker) {
        val isRem = tagMode == FieldMode.Remove
        DesktopTagPickerDialog(
            pool = if (isRem) presentTags else fullTagPool,
            tags = state.tags,
            current = chosenTags,
            title = if (isRem) "选择要移除的标签" else "选择批量标签",
            onlyFromPool = isRem,
            allowCreate = !isRem,
            onDismiss = { showTagPicker = false },
            onConfirm = {
                chosenTags = it
                showTagPicker = false
            },
        )
    }

    if (showArtistPicker) {
        DesktopArtistPickerDialog(
            pool = fullArtistPool,
            artists = state.artists,
            current = artistStr,
            selfMade = setSelfMade == true,
            clearLabel = "清空画师",
            onDismiss = { showArtistPicker = false },
            onSelectArtist = { name ->
                artistStr = name; artistTouched = true; setSelfMade = false
                showArtistPicker = false
            },
            onSelectSelfMade = {
                artistStr = ""; artistTouched = false; setSelfMade = true
                showArtistPicker = false
            },
            onClear = {
                artistStr = ""; artistTouched = true; setSelfMade = false
                showArtistPicker = false
            },
        )
    }

    if (showDatePicker) {
        DesktopDateTimeDialog(
            initial = dateStr.ifBlank { Dates.now() },
            onDismiss = { showDatePicker = false },
            onConfirm = {
                dateStr = it
                showDatePicker = false
            },
        )
    }
}

@Composable
private fun QuickRemovePill(label: String, onRemove: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(CardBg)
            .border(1.dp, Outline, RoundedCornerShape(7.dp))
            .padding(start = 7.dp, end = 5.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, color = Paper, fontSize = 11.sp)
        Text(
            "×",
            color = Warn,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .clickable(onClick = onRemove)
                .padding(horizontal = 3.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BatchModeChips(mode: FieldMode, onChange: (FieldMode) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        DChip("不改", mode == FieldMode.Skip) { onChange(FieldMode.Skip) }
        DChip("追加", mode == FieldMode.Add) { onChange(FieldMode.Add) }
        DChip("移除", mode == FieldMode.Remove) { onChange(FieldMode.Remove) }
        DChip("覆盖", mode == FieldMode.Replace) { onChange(FieldMode.Replace) }
        DChip("清空", mode == FieldMode.Clear, excluded = mode == FieldMode.Clear) { onChange(FieldMode.Clear) }
    }
}
