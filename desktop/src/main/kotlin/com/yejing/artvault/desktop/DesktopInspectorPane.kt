package com.yejing.artvault.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.Art
import com.yejing.artvault.counted
import com.yejing.artvault.ArtKind
import com.yejing.artvault.Gap
import com.yejing.artvault.matchesGap
import com.yejing.artvault.ArtistLink
import com.yejing.artvault.AssignPatch
import com.yejing.artvault.Dates
import com.yejing.artvault.FieldMode
import com.yejing.artvault.ImportForm
import com.yejing.artvault.artistPool
import com.yejing.artvault.browse.effectiveSelectionMode
import com.yejing.artvault.browse.preview
import com.yejing.artvault.formatDisplayMoney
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
            .glassSurface(level = 2, shape = RoundedCornerShape(20.dp), elevation = 18.dp, opaque = true)
            .pointerInput(Unit) { detectTapGestures {} }
            .padding(14.dp),
    ) {
        when {
            state.selectedIds.isNotEmpty() && state.isMultiSelectLocked -> androidx.compose.runtime.key(state.activeTabId) { BatchAssignInspector(state) }
            state.focusedArt != null -> SingleArtInspector(state, state.focusedArt!!)
            else -> IdleVaultInspector(state)
        }
    }
}

@Composable
private fun IdleVaultInspector(state: DesktopVaultState) {
    val counted = remember(state.arts) { state.arts.count { it.kind == ArtKind.Artwork } }
    val nonArt = state.arts.size - counted
    val scrollState = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(scrollState).padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("详情检查器", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            DIconButton(DI.SidebarCollapse, tint = Muted, size = 26.dp, iconSize = 13.5.dp, onClick = { state.toggleInspector() })
        }
        Text(
            "当前库含普通稿件 $counted 件、非稿件 $nonArt 件。\n单击任意卡片即在此即时编辑属性（无需手动点保存），多选自动切换为聚合批量工作台。",
            color = Muted,
            fontSize = 12.sp,
        )

        DSectionLabel("桌面键鼠高效操作速查")
        val tips = listOf(
            "拖卡片至左侧树" to "直接归入文件夹 / 世界观 / 角色 / 标签",
            "Ctrl + C" to "复制原图文件（微信/QQ/PS 直接 Ctrl+V 粘贴）",
            "Alt + 拖拽卡片" to "将干净文件名的原图直接拖入外部软件",
            "空白处拉框" to "橡皮筋框选多张稿件（贴边自动滚屏）",
            "表格视图 Enter↓" to "像 Excel 一样回车/上下键连续录账改标题",
            "Space / 双击" to "审稿灯箱（锁缩放切版本 / 左右拉帘对比）",
            "C 键 / 📌贴图" to "双图并排对照审稿 / 独立置顶参考贴图小窗",
            "Ctrl + K" to "全局快速跳转任意角色/画师/标签/对账工具",
            "Alt + 点侧边栏" to "将该角色/标签/文件夹设为排除条件",
            "Ctrl + Z / Y" to "撤销 / 重做最近修改",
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
                    Text(k, color = Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(120.dp), maxLines = 1)
                    Text(v, color = OnMid, fontSize = 11.sp)
                }
            }
        }
        }
        DVerticalScrollbar(scrollState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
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
    var versionId by remember(art.id) { mutableStateOf(art.primary?.id) }
    val verIdx = art.versionPosition(versionId)
    val ver = art.versions.getOrNull(verIdx)
    val original = remember(ver, state.lib, state.dataRevision) { ver?.let { state.lib?.blob(it) } }
    val imgFile = original ?: ver?.let { state.lib?.thumb(it) }
    val bmp = rememberFullBitmap(imgFile, autoPlay = state.autoPlayGif)

    val origTitle = art.title
    val origArtists = remember(art.id, art.allArtistIds, state.artists.all) {
        state.names.artistNamesOf(art.allArtistIds)
    }
    val origSharesMap = remember(art.id, art.allArtistIds, art.artistPrices, state.artists.all) {
        art.allArtistIds.mapNotNull { id ->
            val n = state.names.artistName(id)
            val p = art.artistPrices[id]
            if (n != null && p != null) n to p else null
        }.toMap()
    }
    val origPriceStr = remember(art.id, art.priceTotal) { art.priceTotal?.toString().orEmpty() }
    val origPlatform = art.platform
    val origNote = art.note
    val currentTags = remember(art.id, art.tagIds, state.tags.all) { state.names.tagsOf(art.tagIds) }

    // 文本与日期草稿态（支持实时修改 + 底部显式「保存」按钮确认写盘；切图自动落盘绝不回滚刚改好的日期）
    val origReceivedAt = art.receivedAt.orEmpty()
    var titleDraft by remember(art.id, origTitle) { mutableStateOf(origTitle) }
    var priceDraft by remember(art.id, origPriceStr) { mutableStateOf(origPriceStr) }
    var sharesDraft by remember(art.id, origSharesMap) {
        mutableStateOf(origSharesMap.mapValues { it.value.toString() })
    }
    var platformDraft by remember(art.id, origPlatform) { mutableStateOf(origPlatform) }
    var noteDraft by remember(art.id, origNote) { mutableStateOf(origNote) }
    var dateDraft by remember(art.id, origReceivedAt) { mutableStateOf(origReceivedAt) }
    var dateGuessedDraft by remember(art.id, art.dateGuessed) { mutableStateOf(art.dateGuessed) }

    var showDatePicker by remember { mutableStateOf(false) }
    var showTagPicker by remember { mutableStateOf(false) }
    var showArtistPicker by remember { mutableStateOf(false) }

    val artistPoolList = remember(state.arts, state.artists.all) { artistPool(state.arts, state.artists) }
    val tagPoolList = remember(state.arts, state.tags.all) { tagPool(state.arts, state.tags) }
    val artistHomes = remember(art.allArtistIds, state.artists.all) {
        art.allArtistIds.mapNotNull { id ->
            val h = state.names.artistHome(id)
            val n = state.names.artistName(id)
            if (h != null && n != null) n to h else null
        }
    }
    val curSharesParsed = if (!art.selfMade && origArtists.size >= 2) {
        origArtists.mapNotNull { n -> sharesDraft[n]?.trim()?.toLongOrNull()?.let { n to it } }.toMap()
    } else emptyMap()

    fun buildBaseForm(
        nextTitle: String = titleDraft,
        nextArtists: List<String> = origArtists,
        nextArtistPrices: Map<String, Long> = curSharesParsed,
        nextSelfMade: Boolean = art.selfMade,
        nextPrice: Long? = priceDraft.trim().takeIf { it.isNotEmpty() }?.toLongOrNull(),
        nextPlatform: String = platformDraft,
        nextNote: String = noteDraft,
        nextReceivedAt: String = dateDraft,
        nextDateGuessed: Boolean = dateGuessedDraft,
        nextWorldId: String? = art.worldId,
        nextFolderId: String? = art.folderId,
        nextRoleIds: List<String> = art.roleIds,
        nextTags: List<String> = currentTags,
    ): ImportForm = ImportForm(
        worldId = nextWorldId,
        folderId = nextFolderId,
        roleIds = nextRoleIds,
        title = nextTitle,
        artist = if (nextSelfMade) "" else nextArtists.firstOrNull().orEmpty(),
        artists = if (nextSelfMade) emptyList() else nextArtists,
        artistPrices = if (nextSelfMade || nextArtists.size < 2) emptyMap() else nextArtistPrices.filterKeys { it in nextArtists },
        selfMade = nextSelfMade,
        platform = nextPlatform,
        note = nextNote,
        priceTotal = nextPrice,
        receivedAt = nextReceivedAt,
        dateGuessed = nextDateGuessed,
        tags = nextTags,
        kind = art.kind,
        links = art.links,
    )

    val isDirty = titleDraft.trim() != origTitle.trim() ||
        priceDraft.trim() != origPriceStr.trim() ||
        curSharesParsed != origSharesMap ||
        platformDraft.trim() != origPlatform.trim() ||
        noteDraft.trim() != origNote.trim() ||
        dateDraft.trim() != origReceivedAt.trim() ||
        dateGuessedDraft != art.dateGuessed

    fun flushTextDraftsIfDirty(label: String = "编辑稿件文本") {
        if (isDirty) {
            state.editArtAutoSave(art, buildBaseForm(), label)
        }
    }

    // 切换选中另一张稿件导致本实例卸载时，若输入框有未失焦的文字修改，自动落盘绝不丢数据
    val latestFlush by rememberUpdatedState(::flushTextDraftsIfDirty)
    DisposableEffect(art.id) {
        onDispose { latestFlush("切换自动保存") }
    }

    // 双向关联（按对方 ID 合并去重；历史未补齐单向反链自动反推身份，杜绝主从倒置）
    val mergedLinks = remember(art.id, art.links, state.arts, state.folders) {
        val byId = state.arts.associateBy { it.id }
        val outList = art.links.mapNotNull { l ->
            byId[l.targetId]?.let { InspectorResolvedLink(it, l.label, outgoing = true) }
        }
        val outIds = outList.mapTo(HashSet()) { it.other.id }
        val backList = state.arts.mapNotNull { src ->
            if (src.id == art.id || src.id in outIds) null
            else src.links.firstOrNull { it.targetId == art.id }?.let { l ->
                val disp = com.yejing.artvault.formatBacklinkDisplayLabel(l.label, src, state.folders)
                InspectorResolvedLink(src, disp, outgoing = false)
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
                text = if (art.kind == ArtKind.NonArt) "副库作品" else "稿件详情",
                color = Paper,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = when {
                    isDirty -> "● 未保存"
                    state.lastAutoSaveAt > 0L -> "✓ 已写盘"
                    else -> "可编辑"
                },
                color = when {
                    isDirty -> Amber
                    state.lastAutoSaveAt > 0L -> Mint
                    else -> Muted
                },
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
            if (original != null) DIconButton(
                icon = DI.FolderOpen,
                tint = Paper,
                onClick = { state.revealOriginal(ver) },
            )
            DIconButton(
                icon = DI.Trash,
                tint = Warn,
                onClick = { state.showDeleteConfirmFor = listOf(art.id) },
            )
            DIconButton(
                icon = DI.SidebarCollapse,
                tint = Muted,
                size = 26.dp,
                iconSize = 13.5.dp,
                onClick = { state.toggleInspector() },
            )
        }

        Spacer(Modifier.height(8.dp))

        if (state.filter.gaps.singleOrNull() == Gap.NoArtist && art.matchesGap(Gap.NoArtist, state.gapScope)) {
            DButton("填画师", { showArtistPicker = true }, modifier = Modifier.fillMaxWidth(), primary = true, icon = DI.Person)
            Spacer(Modifier.height(8.dp))
        }
        val singleScroll = rememberScrollState()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(singleScroll).padding(end = 10.dp),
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
                    val sz = original?.length()?.let(::formatFileSize) ?: if (imgFile?.isFile == true) "仅缩略图" else "原图未同步"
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

            // ── 版本条与文件操作（版本较多时自动换行，含「管理版本…」） ──
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                art.versions.forEachIndexed { idx, v ->
                    DChip(
                        text = "${v.label.ifBlank { "版本${idx + 1}" }}${if (v.isPrimary) "★" else ""}",
                        selected = idx == verIdx,
                        onClick = { versionId = v.id },
                    )
                }
                DChip("管理版本…", false) { state.showVersionManagerFor = art.id }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                DButton("定位", icon = DI.FolderOpen, compact = true, enabled = original != null, onClick = {
                    state.revealOriginal(ver)
                })
                DButton("复制文件", compact = true, enabled = original != null, onClick = {
                    if (ver != null) state.copyOriginals(listOf(art), ver)
                })
                DButton(if (art.reference) "取消参考" else "设为参考", compact = true, onClick = {
                    state.markSelection(listOf(art), true, !art.reference)
                })
                DButton("📌 贴图", compact = true, onClick = { state.pinArtWindow(art.id, verIdx) })
                DButton("对照", compact = true, onClick = { state.openDualCompare(art.id, versionId = art.versions.getOrNull(verIdx)?.id) })
            }

            Spacer(Modifier.height(4.dp))
            // ── 液态玻璃三段式检查器页签（切图自动记住上次所在页签，单页不超一屏） ──
            GlassSegmented(
                labels = listOf("信息", "分类", "关联 (${mergedLinks.size})"),
                selectedIndex = state.inspectorTab,
                onSelect = { state.updateInspectorTab(it) },
                modifier = Modifier.fillMaxWidth(),
            )

            if (state.inspectorTab == 0) {
            // ── 标题（回车或失焦自动存） ──
            DSectionLabel("标题")
            DTextField(
                value = titleDraft,
                onValueChange = { titleDraft = it },
                placeholder = "输入标题（回车或失焦自动保存）",
                commitOnBlur = true,
                onCommit = { flushTextDraftsIfDirty("修改标题") },
            )

            // ── 普通稿件专属：价格 / 平台 ──
            if (art.kind == ArtKind.Artwork) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        DSectionLabel(if (state.hidePrices) "价格 ¥ (已隐藏)" else "价格 ¥ (0=免费)")
                        if (state.hidePrices) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CHigh)
                                    .border(1.dp, Outline, RoundedCornerShape(8.dp))
                                    .clickable { state.toggleHidePrices() }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                            ) {
                                Text(
                                    formatDisplayMoney(art.priceTotal, hidePrices = true),
                                    color = Muted,
                                    fontSize = 12.5.sp,
                                )
                            }
                        } else {
                            DTextField(
                                value = priceDraft,
                                onValueChange = { text ->
                                val digits = text.filter(Char::isDigit)
                                if (digits.isBlank() || digits.toLongOrNull() != null) priceDraft = digits
                                else state.showToast("金额超出范围")
                            },
                                placeholder = "未记价",
                                commitOnBlur = true,
                                onCommit = { flushTextDraftsIfDirty("修改价格") },
                            )
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        DSectionLabel("约稿平台")
                        DTextField(
                            value = platformDraft,
                            onValueChange = { platformDraft = it },
                            placeholder = "如 米画师 / 私约",
                            commitOnBlur = true,
                            onCommit = { flushTextDraftsIfDirty("修改平台") },
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                DSectionLabel(
                    if (origArtists.size >= 2 && !art.selfMade) "画师（合作 ${origArtists.size} 人）" else "画师",
                    Modifier.weight(1f),
                )
                artistHomes.take(2).forEach { (nm, home) ->
                    val chipLbl = if (origArtists.size >= 2) "$nm·${ArtistLink.label(home)}↗" else "${ArtistLink.label(home)} ↗"
                    DChip(chipLbl, false) {
                        DesktopOsActions.openUrlInBrowser(home)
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
                    origArtists.isNotEmpty() -> origArtists.joinToString(" / ")
                    else -> "点击选择或新建画师（支持多人合作）…"
                }
                Text(
                    disp,
                    color = if (!art.selfMade && origArtists.isEmpty()) Muted else Paper,
                    fontSize = 12.5.sp,
                    modifier = Modifier.weight(1f),
                )
                DIcon(DI.ChevronRight, Muted, size = 14.dp)
            }
            if (art.kind == ArtKind.Artwork && !art.selfMade && origArtists.size >= 2) {
                DesktopArtistSharesCard(
                    artists = origArtists,
                    shareTexts = sharesDraft,
                    totalPriceText = priceDraft,
                    hidePrices = state.hidePrices,
                    commitOnBlur = true,
                    onShareChange = { nm, digits ->
                        sharesDraft = if (digits.isEmpty()) sharesDraft - nm else sharesDraft + (nm to digits)
                    },
                    onShareCommit = { flushTextDraftsIfDirty("修改合作画师分账") },
                    onSplitEvenly = {
                        val total = priceDraft.trim().toLongOrNull() ?: return@DesktopArtistSharesCard
                        val even = com.yejing.artvault.splitMoneyEvenly(total, origArtists)
                        sharesDraft = even.mapValues { it.value.toString() }
                        state.editArtAutoSave(
                            art,
                            buildBaseForm(nextArtistPrices = even),
                            "均摊合作画师金额",
                        )
                    },
                    onSyncTotalFromSum = { sum ->
                        priceDraft = sum.toString()
                        state.editArtAutoSave(
                            art,
                            buildBaseForm(nextPrice = sum),
                            "同步分账合计到总价",
                        )
                    },
                )
            }

            // ── 收稿时间（统一日历时间弹窗 + 待矫时「就是这个」一键确认） ──
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DSectionLabel("收稿时间", Modifier.weight(1f))
                if (dateGuessedDraft && dateDraft.isNotBlank()) {
                    DChip("推断时间 · 就是这个", selected = true, accentColor = Amber) {
                        val confirmed = dateDraft
                        dateDraft = confirmed
                        dateGuessedDraft = false
                        state.editArtAutoSave(
                            art,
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
                    .border(1.dp, if (dateGuessedDraft) Amber.copy(alpha = 0.6f) else Outline, RoundedCornerShape(8.dp))
                    .clickable { showDatePicker = true }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DIcon(DI.Calendar, if (dateGuessedDraft) Amber else Accent, size = 14.dp)
                Spacer(Modifier.width(7.dp))
                Text(
                    dateDraft.ifBlank { "未记录日期" },
                    color = Paper,
                    fontSize = 12.5.sp,
                    modifier = Modifier.weight(1f),
                )
                if (dateGuessedDraft) {
                    Text("待确认", color = Amber, fontSize = 10.5.sp)
                }
            }

            Spacer(Modifier.height(8.dp))
            DButton(
                text = if (art.kind == ArtKind.Artwork) "转为非稿件" else "转回普通稿件",
                onClick = {
                    val toNonArt = art.kind == ArtKind.Artwork
                    val priceNote = if (toNonArt && art.priceTotal != null) {
                        "\n注意：该稿当前记有价格 ${formatDisplayMoney(art.priceTotal, state.hidePrices)}，转为非稿件后价格将被清空（可按 Ctrl+Z 撤销）。"
                    } else "\n随时可按 Ctrl+Z 撤销。"
                    state.requestConfirm(
                        title = if (toNonArt) "转为非稿件" else "转回普通稿件",
                        message = if (toNonArt) {
                            "将「${art.title.ifBlank { "未命名" }}」转为非稿件（不再计入约稿件数与回顾花费）。$priceNote"
                        } else {
                            "将「${art.title.ifBlank { "未命名" }}」转回普通稿件并计入回顾统计。$priceNote"
                        },
                        confirmLabel = if (toNonArt) "确认转换" else "确认转回",
                        danger = toNonArt && art.priceTotal != null,
                    ) {
                        state.convertKind(art, toNonArt = toNonArt, folderId = null)
                    }
                },
            )
            } // end inspectorTab == 0

            if (state.inspectorTab == 1) {
            // ── 世界观（点选即存） ──
            DSectionLabel("世界观")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                DChip("未分", art.worldId == null) {
                    if (art.worldId != null) {
                        state.editArtAutoSave(art, buildBaseForm(nextWorldId = null), "清空世界观")
                    }
                }
                state.tax.worlds.forEach { w ->
                    val on = art.worldId == w.id
                    DChip(w.name, on) {
                        val nextW = if (on) null else w.id
                        state.editArtAutoSave(art, buildBaseForm(nextWorldId = nextW), "修改世界观")
                    }
                }
            }

            // ── 归档文件夹 / 非稿件分类（点选即存） ──
            DSectionLabel(if (art.kind == ArtKind.NonArt) "副库文件夹" else "归档文件夹")
            val availFolders = if (art.kind == ArtKind.NonArt) state.folders.nonArtFolders else state.folders.artworkFolders
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (art.kind == ArtKind.Artwork) {
                    DChip("未分类", art.folderId == null) {
                        if (art.folderId != null) {
                            state.editArtAutoSave(art, buildBaseForm(nextFolderId = null), "设为未分类")
                        }
                    }
                }
                availFolders.forEach { f ->
                    val on = art.folderId == f.id
                    DChip(f.name, on) {
                        val nextF = if (on && art.kind == ArtKind.Artwork) null else f.id
                        if (nextF != art.folderId) {
                            state.editArtAutoSave(art, buildBaseForm(nextFolderId = nextF), "修改归档文件夹")
                        }
                    }
                }
            }

            // ── 角色（跨世界观选择，确认后一次保存） ──
            DSectionLabel("角色 (${art.roleIds.size})")
            if (state.tax.roles.isEmpty()) {
                Text("暂无可选角色，可在左侧世界观树右键新建", color = Muted, fontSize = 11.5.sp)
            } else {
                DesktopWorldRolePicker(
                    tax = state.tax,
                    activeWorldId = art.worldId,
                    selectedRoleIds = art.roleIds.toSet(),
                    contextKey = art.id,
                    onConfirm = { roles ->
                        state.editArtAutoSave(art, buildBaseForm(nextRoleIds = roles.included.toList()), "修改角色")
                    },
                )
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
                                        state.editArtAutoSave(art, buildBaseForm(nextTags = nextT), "移除标签「$tName」")
                                    }
                                    .padding(horizontal = 3.dp),
                            )
                        }
                    }
                }
            }
            } // end inspectorTab == 1

            if (state.inspectorTab == 2) {
            // ── 备注（失焦或 Ctrl+Enter 自动存） ──
            DSectionLabel("备注")
            DTextField(
                value = noteDraft,
                onValueChange = { noteDraft = it },
                placeholder = "自由备注（参与全局搜索，失焦或 Ctrl+Enter 保存）",
                singleLine = false,
                minHeight = 60.dp,
                commitOnBlur = true,
                onCommit = { flushTextDraftsIfDirty("修改备注") },
            )

            // ── 双向关联（对方在当前条目眼里的身份角标 + 点击角标直接修改成对关系） ──
            Row(verticalAlignment = Alignment.CenterVertically) {
                DSectionLabel("双向关联 (${mergedLinks.size})", Modifier.weight(1f))
                DChip("+ 添加关联", false) { state.showLinkDialogFor = listOf(art.id) }
            }
            mergedLinks.forEach { item ->
                val otherTitle = item.other.title.ifBlank { "未命名" }
                val badgeText = item.label.trim()
                val subDesc = if (badgeText.isNotEmpty()) {
                    "是本条目的「$badgeText」"
                } else {
                    "双向普通关联（点击右侧「设标签」补充身份）"
                }
                val otherThumb = item.other.primary?.let { v -> state.lib?.thumb(v)?.takeIf { it.isFile } ?: state.lib?.blob(v) }
                val otherBmp = rememberThumbBitmap(otherThumb)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(CHigh)
                        .clickable {
                            if (state.isMultiSelectLocked) {
                                state.toggleSelectSingle(item.other.id)
                            } else {
                                state.focusArtIfUnlocked(item.other.id)
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(5.dp)).background(Ink)) {
                        if (otherBmp != null) {
                            Image(otherBmp, otherTitle, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            otherTitle,
                            color = Paper,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            subDesc,
                            color = Muted,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    DChip(
                        badgeText.ifEmpty { "设标签" },
                        selected = badgeText.isNotEmpty(),
                        accentColor = if (item.outgoing) Accent else Mint,
                    ) {
                        state.showLinkPairFor = art.id to item.other.id
                    }
                    DChip("对照", false) { state.openDualCompare(item.other.id, art.id) }
                    DIconButton(DI.Close, size = 20.dp, iconSize = 11.dp, onClick = {
                        state.requestConfirm(
                            title = "解除双向关联",
                            message = "确认解除「${art.title.ifBlank { "未命名" }}」与「$otherTitle」之间的双向关联吗？（可按 Ctrl+Z 撤销）",
                            confirmLabel = "确认解除",
                            danger = true,
                        ) {
                            state.removeLinkFromArt(art.id, item.other.id)
                        }
                    })
                }
            }
            } // end inspectorTab == 2
            Spacer(Modifier.height(10.dp))
            }
            DVerticalScrollbar(singleScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }

        Spacer(Modifier.height(8.dp))
        DButton(
            text = if (isDirty) "保存修改" else "无待保存修改",
            primary = isDirty, enabled = isDirty && !state.writing,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                state.editArt(art, buildBaseForm(), "保存稿件信息")
            },
        )
    }

    if (showDatePicker) {
        DesktopDateTimeDialog(
            initial = dateDraft.ifBlank { art.receivedAt },
            onDismiss = { showDatePicker = false },
            onConfirm = { picked ->
                showDatePicker = false
                dateDraft = picked
                dateGuessedDraft = false
                state.editArt(
                    art,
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
            tax = state.tax,
            activeRoleIds = art.roleIds.toSet(),
            autoFoldIrrelevantRoles = state.autoFoldRoleTagGroups,
            onDismiss = { showTagPicker = false },
            onConfirm = { picked ->
                showTagPicker = false
                if (picked != currentTags) {
                    state.editArtAutoSave(art, buildBaseForm(nextTags = picked), "修改标签")
                }
            },
        )
    }

    if (showArtistPicker) {
        DesktopMultiArtistPickerDialog(
            pool = artistPoolList,
            artists = state.artists,
            current = if (art.selfMade) emptyList() else origArtists,
            selfMade = art.selfMade,
            onDismiss = { showArtistPicker = false },
            onConfirm = { picked ->
                showArtistPicker = false
                sharesDraft = sharesDraft.filterKeys { it in picked }
                state.editArtAutoSave(
                    art,
                    buildBaseForm(
                        nextArtists = picked,
                        nextArtistPrices = curSharesParsed.filterKeys { it in picked },
                        nextSelfMade = false,
                    ),
                    if (picked.isEmpty()) "清空画师" else "修改画师为「${picked.joinToString(" / ")}」",
                )
            },
            onSelectSelfMade = {
                showArtistPicker = false
                sharesDraft = emptyMap()
                state.editArtAutoSave(
                    art,
                    buildBaseForm(nextArtists = emptyList(), nextArtistPrices = emptyMap(), nextSelfMade = true),
                    "设为自制",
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
    val totalSpend = remember(pickedArts) {
        pickedArts.filter { it.counted }.mapNotNull { it.priceTotal }.takeIf { it.isNotEmpty() }?.sum()
    }
    val hidden = remember(state.selectedIds, state.filteredArts) {
        ids.size - state.filteredArts.count { it.id in state.selectedIds }
    }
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
    var artistList by remember { mutableStateOf<List<String>>(emptyList()) }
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

    val draftPatch = AssignPatch(
        worldId = worldId,
        folderId = folderId?.takeIf { id ->
            if (id.isEmpty()) allArtwork else state.folders.byId(id)?.isNonArt == allNonArt && (allArtwork || allNonArt)
        },
        roleMode = effectiveSelectionMode(roleMode, roleIds),
        roleIds = roleIds.toList(),
        tagMode = effectiveSelectionMode(tagMode, chosenTags),
        tags = chosenTags,
        artist = if (setSelfMade == true) "" else null,
        artists = when {
            setSelfMade == true -> emptyList()
            artistTouched -> artistList
            else -> null
        },
        selfMade = setSelfMade,
        platform = platformStr.trim().takeIf { allArtwork && it.isNotEmpty() },
        receivedAt = dateStr.trim().takeIf { it.isNotEmpty() },
        priceTotal = priceStr.trim().takeIf { allArtwork && it.isNotEmpty() }?.toLongOrNull(),
    )

    val preview = remember(draftPatch, pickedArts, state.artists, state.tags, state.dataRevision) {
        draftPatch.preview(pickedArts, state.artists, state.tags)
    }
    val badPrice = allArtwork && priceStr.isNotBlank() && draftPatch.priceTotal == null
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "已多选 ${ids.size} 件",
                color = Paper,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            DChip("退出多选", excluded = true) { state.requestExitMultiSelect() }
            DIconButton(DI.SidebarCollapse, tint = Muted, size = 26.dp, iconSize = 13.5.dp, onClick = { state.toggleInspector() })
        }
        Text(
            (if (totalSpend == null) "未记金额" else "合计 ${if (state.hidePrices) "¥****" else "¥$totalSpend"}") +
                if (hidden > 0) " · 含当前不可见的 $hidden 件" else " · 未选字段保持不变",
            color = Muted,
            fontSize = 11.5.sp,
        )
        Spacer(Modifier.height(8.dp))

        // 多选叠放缩略图扇形预览（最多展示前 5 张）
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy((-14).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            pickedArts.take(5).forEach { a ->
                val pv = a.primary
                val tf = pv?.let { state.lib?.thumb(it)?.takeIf { f -> f.isFile } ?: state.lib?.blob(it) }
                val tbmp = rememberThumbBitmap(tf)
                Box(
                    modifier = Modifier
                        .size(width = 50.dp, height = 62.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CHigh)
                        .border(2.dp, GlassL2, RoundedCornerShape(10.dp)),
                ) {
                    if (tbmp != null) Image(tbmp, a.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            if (pickedArts.size > 5) {
                Spacer(Modifier.width(20.dp))
                Text("+${pickedArts.size - 5}", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        val batchScroll = rememberScrollState()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(batchScroll).padding(end = 10.dp),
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
                        Text("所选条目的字段（点 × 确认移除）", color = OnMid, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (pickedArts.any { it.worldId != null }) {
                            DChip("清世界观", false) {
                                state.requestConfirm(
                                    title = "批量清空世界观 (${ids.size} 件)",
                                    message = "将清空所选 ${ids.size} 件条目的世界观归属（不会影响角色或图片，可按 Ctrl+Z 撤销）。",
                                    confirmLabel = "确认清空",
                                    danger = true,
                                ) {
                                    state.applyBatchAssign(pickedArts, AssignPatch(worldId = ""))
                                }
                            }
                        }
                    }
                    if (presentRoles.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            presentRoles.forEach { (r, cnt) ->
                                QuickRemovePill(
                                    label = "${r.name} ($cnt/${ids.size})",
                                    onRemove = {
                                        state.requestConfirm(
                                            title = "批量移除角色「${r.name}」",
                                            message = "将从所选 $cnt 件包含该角色的条目中移除「${r.name}」（可按 Ctrl+Z 撤销）。",
                                            confirmLabel = "确认移除",
                                            danger = true,
                                        ) {
                                            state.applyBatchAssign(pickedArts, AssignPatch(roleMode = FieldMode.Remove, roleIds = listOf(r.id)))
                                        }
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
                                        state.requestConfirm(
                                            title = "批量移除标签「#$tName」",
                                            message = "将从所选 $cnt 件包含该标签的条目中移除「#$tName」（可按 Ctrl+Z 撤销）。",
                                            confirmLabel = "确认移除",
                                            danger = true,
                                        ) {
                                            state.applyBatchAssign(pickedArts, AssignPatch(tagMode = FieldMode.Remove, tags = listOf(tName)))
                                        }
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
                DSectionLabel("副库文件夹")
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
                DesktopWorldRolePicker(
                    tax = state.tax,
                    activeWorldId = worldId?.takeIf { it.isNotEmpty() },
                    selectedRoleIds = roleIds,
                    allowedRoleIds = if (roleMode == FieldMode.Remove) presentRoleIdSet else null,
                    contextKey = roleMode,
                    onConfirm = { roleIds = it.included },
                )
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
                    DIcon(DI.ChevronRight, Muted, size = 14.dp)
                }
            }

            DSectionLabel(if (allArtwork) "画师 / 价格 / 平台" else "画师")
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
                    artistTouched && artistList.isEmpty() -> "清空画师"
                    artistTouched -> "画师：${artistList.joinToString(" / ")}"
                    else -> "画师：不改（点击选择，支持多选合作）"
                }
                Text(artistDisp, color = if (!artistTouched && setSelfMade == null) Muted else Paper, fontSize = 12.sp, modifier = Modifier.weight(1f))
                if (artistTouched || setSelfMade != null) {
                    Text("重置", color = Muted, fontSize = 11.sp, modifier = Modifier.clickable {
                        artistTouched = false; artistList = emptyList(); setSelfMade = null
                    })
                }
            }
            if (allArtwork) {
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
            DVerticalScrollbar(batchScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }

        Spacer(Modifier.height(8.dp))
        if (badPrice || !draftPatch.isEmpty) {
            Text(
                if (badPrice) "金额超出范围" else preview.summary,
                color = if (badPrice || preview.clearedShares > 0) Warn else OnMid,
                fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        DButton(
            text = when {
                draftPatch.isEmpty -> "请选择要修改的字段"
                preview.changes == 0 -> "所选条目已符合条件"
                else -> "核对修改 · ${preview.changes} 件"
            },
            primary = true,
            enabled = !badPrice && preview.changes > 0 && pickedArts.size == ids.size,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                fun FieldMode.action() = when (this) {
                    FieldMode.Skip -> "保持"
                    FieldMode.Add -> "追加"
                    FieldMode.Remove -> "移除"
                    FieldMode.Replace -> "覆盖"
                    FieldMode.Clear -> "清空"
                }
                val summaryLines = buildList {
                    draftPatch.worldId?.let { add(if (it.isEmpty()) "清空世界观" else "世界观 → ${state.tax.worldName(it) ?: it}") }
                    draftPatch.folderId?.let { add(if (it.isEmpty()) "归档 → 未分类" else "归档 → ${state.folders.byId(it)?.name ?: it}") }
                    if (draftPatch.hasRoleChange) add("${draftPatch.roleMode.action()}角色 " +
                        roleIds.joinToString("、") { id -> state.tax.roles.find { it.id == id }?.name ?: id })
                    if (draftPatch.hasTagChange) add("${draftPatch.tagMode.action()}标签 " + chosenTags.joinToString("、"))
                    if (setSelfMade == true) add("画师 → 自制") else if (artistTouched) add(if (artistList.isEmpty()) "清空画师" else "画师 → ${artistList.joinToString(" / ")}")
                    draftPatch.priceTotal?.let { add("单件价格 → " + if (state.hidePrices) "¥****" else "¥$it") }
                    draftPatch.platform?.let { add("平台 → $it") }
                    draftPatch.receivedAt?.let { add("收稿时间 → $it") }
                }.joinToString("\n")
                state.requestConfirm(
                    title = "核对批量修改 · 共 ${ids.size} 件",
                    message = buildString {
                        append(preview.summary)
                        if (hidden > 0) append("\n包含当前视角外的 $hidden 件。")
                        append("\n\n$summaryLines")
                        if (preview.overwrites.isNotEmpty()) {
                            append("\n\n将覆盖或移除已有值的稿件\n")
                            append(preview.overwrites.joinToString("、", limit = 12, truncated = "…") { it.title.ifBlank { "未命名" } })
                        }
                        append("\n\n可按 Ctrl+Z 撤销，核对后被其他设备改动的稿件将跳过。")
                    },
                    confirmLabel = "应用修改 · ${preview.changes} 件",
                    danger = preview.clearedShares > 0,
                ) {
                    state.applyBatchAssign(pickedArts, draftPatch) {
                        worldId = null; folderId = null
                        roleMode = FieldMode.Skip; roleIds = emptySet()
                        tagMode = FieldMode.Skip; chosenTags = emptyList()
                        artistTouched = false; artistList = emptyList(); setSelfMade = null
                        priceStr = ""; platformStr = ""; dateStr = ""
                    }
                }
            },
        )
    }

    if (showTagPicker) {
        val isRem = tagMode == FieldMode.Remove
        val effRoles = when (roleMode) {
            FieldMode.Replace -> roleIds
            FieldMode.Clear -> emptySet()
            FieldMode.Add -> presentRoleIdSet + roleIds
            FieldMode.Remove -> presentRoleIdSet - roleIds
            FieldMode.Skip -> presentRoleIdSet
        }
        DesktopTagPickerDialog(
            pool = if (isRem) presentTags else fullTagPool,
            tags = state.tags,
            current = chosenTags,
            title = if (isRem) "选择要移除的标签" else "选择批量标签",
            onlyFromPool = isRem,
            allowCreate = !isRem,
            tax = state.tax,
            activeRoleIds = effRoles,
            autoFoldIrrelevantRoles = !isRem && state.autoFoldRoleTagGroups,
            onDismiss = { showTagPicker = false },
            onConfirm = {
                chosenTags = it
                showTagPicker = false
            },
        )
    }

    if (showArtistPicker) {
        DesktopMultiArtistPickerDialog(
            pool = fullArtistPool,
            artists = state.artists,
            current = if (setSelfMade == true) emptyList() else artistList,
            selfMade = setSelfMade == true,
            clearLabel = "清空画师",
            onDismiss = { showArtistPicker = false },
            onConfirm = { picked ->
                artistList = picked; artistTouched = true; setSelfMade = false
                showArtistPicker = false
            },
            onSelectSelfMade = {
                artistList = emptyList(); artistTouched = false; setSelfMade = true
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
