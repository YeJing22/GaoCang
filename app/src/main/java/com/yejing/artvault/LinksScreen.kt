package com.yejing.artvault

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import com.dragselectcompose.core.gridDragSelect
import com.dragselectcompose.core.rememberDragSelectState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yejing.artvault.browse.FilterSheet
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.EmptyState
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.GridScrollBar
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.RoundIconButton
import com.yejing.artvault.ui.component.monthBubbleLabel
import java.io.File

/** 一条解析后的双向关联展示项（用于详情页与关联视图） */
data class ResolvedLink(
    val art: Art,
    val label: String,
    /** true = 当前条目主动指向它（出链）；false = 它主动指向当前条目（单向反链） */
    val outgoing: Boolean,
)

/**
 * 站在当前条目视角，按对方 id 合并去重所有关联条目（每张对方稿件永远只出现 1 次）：
 * - 若当前条目已主动指向对方（出链），优先展示出链标签，不再因双向链接重复显示；
 * - 否则展示对方指向当前条目的单向标签。
 */
internal fun mergeResolvedLinks(
    outgoing: List<ResolvedLink>,
    backlinks: List<ResolvedLink>,
): List<ResolvedLink> {
    val outIds = outgoing.mapTo(HashSet()) { it.art.id }
    val uniqueBack = backlinks.filter { it.art.id !in outIds }
    return (outgoing + uniqueBack).sortedByDescending { Dates.sortKey(it.art.receivedAt) }
}

/** 从全库汇总历史用过的自定义关系标签（按频次倒序，排除默认内置词） */
internal fun customLinkLabelPool(arts: List<Art>, exclude: Set<String>): List<String> =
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

/**
 * 全屏「快速关联选择器」（参考 Eagle / Pixcall / Obsidian Quick Switcher）：
 * - 智能推荐行：同角色条目自动置顶，0 打字 1 秒点选；
 * - 顶部实时多关键词搜索 + 类型切换（全部 / 稿件 / 非稿件）+ 完整筛选抽屉（世界观 / 文件夹 / 角色 / 标签 / 时间 / 星标 / 排序）；
 * - 关系标签栏：按两端类型自动切换预置胶囊（稿件↔稿件：设定图/公式立绘；稿件↔非稿件：制品/表格/捏人；非稿件↔非稿件：无内置）+ 自定义输入；
 * - 3 列多选网格 + 底部已选队列，同时支持单条关联与批量关联。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArtLinkPicker(
    sourceArts: List<Art>,
    allArts: List<Art>,
    lib: Library,
    tax: Taxonomy,
    names: VaultNames,
    tags: TagBook,
    folders: FolderBook,
    prefs: Prefs,
    onClose: () -> Unit,
    onConfirm: (links: List<ArtLink>, reverse: Boolean, reverseLabel: String?) -> Unit,
) {
    BackHandler { onClose() }
    val ctx = LocalContext.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val sourceIds = remember(sourceArts) { sourceArts.mapTo(HashSet()) { it.id } }
    val sourceRoles = remember(sourceArts) { sourceArts.flatMapTo(HashSet()) { it.roleIds } }
    val primarySourceKind = remember(sourceArts) {
        if (sourceArts.all { it.kind == ArtKind.NonArt }) ArtKind.NonArt else ArtKind.Artwork
    }
    var reverseDirection by remember(sourceArts) { mutableStateOf(false) }
    var bidirectional by remember(sourceArts) { mutableStateOf(false) }
    // 已有出链/反链（单条模式时标出「已关联」，随方向切换同步刷新）
    val existingTargetIds = remember(sourceArts, allArts, reverseDirection) {
        if (sourceArts.size == 1) {
            val sid = sourceArts.first().id
            if (!reverseDirection) {
                sourceArts.first().links.mapTo(HashSet()) { it.targetId }
            } else {
                allArts.filter { a -> a.links.any { it.targetId == sid } }.mapTo(HashSet()) { it.id }
            }
        } else emptySet()
    }

    var pickerFilter by remember { mutableStateOf(Filter(kind = KindFilter.All)) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var headerCollapsed by remember { mutableStateOf(false) }
    var refOnly by remember { mutableStateOf(false) }
    val drag = rememberDragSelectState<Art>(compareSelector = { it.id })
    val pickedArts = drag.selected
    val pickedIds = remember(pickedArts) { pickedArts.mapTo(HashSet()) { it.id } }
    var labelInput by remember { mutableStateOf("") }
    var reverseLabelInput by remember { mutableStateOf("") }

    val query = pickerFilter.query
    val kindTab = pickerFilter.kind
    // 除关键词与类型外的额外筛选条件数（用于「筛选」胶囊徽标）
    val extraFilterCount = remember(pickerFilter) {
        listOf(
            pickerFilter.worldId != null,
            pickerFilter.folderId != null,
            pickerFilter.roleIds.isNotEmpty(),
            pickerFilter.tags.isNotEmpty(),
            pickerFilter.gaps.isNotEmpty(),
            pickerFilter.priceMin != null || pickerFilter.priceMax != null,
            pickerFilter.dateFrom != null || pickerFilter.dateTo != null,
            pickerFilter.starredOnly,
        ).count { it }
    }

    val poolWithoutSelf = remember(allArts, sourceIds) { allArts.filter { it.id !in sourceIds } }
    // 全库已被当作「设定图 / 公式立绘」关联指向的母图集合，用于推荐置顶与「仅设定图」一键筛选
    val refSheetIds = remember(allArts) {
        val refLabels = setOf("设定图", "公式立绘")
        val set = HashSet<String>()
        allArts.forEach { a ->
            a.links.forEach { l -> if (l.label in refLabels) set.add(l.targetId) }
        }
        set
    }

    // 按两端类型决定预置默认关系标签（严格遵循用户规则）：
    // - 稿件 ↔ 稿件：设定图 / 公式立绘
    // - 稿件 ↔ 非稿件：制品 / 表格 / 捏人
    // - 非稿件 ↔ 非稿件：不内置任何默认字段
    val inferredTargetKind = remember(pickedArts, kindTab, primarySourceKind) {
        when {
            pickedArts.isNotEmpty() -> {
                val allNonArt = pickedArts.all { it.kind == ArtKind.NonArt }
                val allArtwork = pickedArts.all { it.kind == ArtKind.Artwork }
                when {
                    allArtwork -> ArtKind.Artwork
                    allNonArt -> ArtKind.NonArt
                    else -> if (primarySourceKind == ArtKind.Artwork) ArtKind.NonArt else ArtKind.Artwork
                }
            }
            kindTab == KindFilter.Artwork -> ArtKind.Artwork
            kindTab == KindFilter.NonArt -> ArtKind.NonArt
            else -> primarySourceKind
        }
    }
    val builtinLabels = remember(primarySourceKind, inferredTargetKind) {
        defaultLinkLabels(primarySourceKind, inferredTargetKind)
    }
    val customHistory = remember(allArts, builtinLabels) {
        customLinkLabelPool(allArts, builtinLabels.toSet())
    }
    val revBuiltinLabels = remember(inferredTargetKind, primarySourceKind, labelInput) {
        val base = defaultLinkLabels(inferredTargetKind, primarySourceKind)
        if (labelInput.trim() in setOf("设定图", "公式立绘") && "正稿" !in base) listOf("正稿") + base
        else base
    }
    val revCustomHistory = remember(allArts, revBuiltinLabels) {
        customLinkLabelPool(allArts, revBuiltinLabels.toSet())
    }

    // 候选列表：走统一的 Filter.apply（搜索 + 类型 + 筛选抽屉条件 + 排序），支持「仅设定图」快捷过滤
    val candidates = remember(poolWithoutSelf, pickerFilter, names, tax, refOnly, refSheetIds) {
        val base = pickerFilter.apply(poolWithoutSelf, names, tax)
        if (refOnly) base.filter { it.id in refSheetIds } else base
    }

    // 同角色推荐行：搜索框为空且未启用额外筛选时，置顶同角色条目，其中已有设定图/立绘母图排最前
    val suggested = remember(candidates, sourceRoles, query, extraFilterCount, refSheetIds) {
        if (query.isNotBlank() || extraFilterCount > 0 || sourceRoles.isEmpty()) emptyList()
        else candidates
            .filter { a -> a.roleIds.any { it in sourceRoles } }
            .sortedByDescending { if (it.id in refSheetIds) 1 else 0 }
            .take(16)
    }

    val gridState = drag.gridState
    var initialLocated by remember { mutableStateOf(false) }
    // 首次进入自动定位到当前稿件所在的时间位置（而不是从稿库顶部慢慢翻）；后续改筛选/搜索才回顶
    LaunchedEffect(candidates, pickerFilter, refOnly) {
        if (!initialLocated) {
            initialLocated = true
            val anchor = sourceArts.firstOrNull()
            if (anchor != null && candidates.isNotEmpty()) {
                val anchorKey = Dates.sortKey(anchor.receivedAt)
                if (anchorKey != Long.MIN_VALUE) {
                    val idx = candidates.indexOfFirst { Dates.sortKey(it.receivedAt) <= anchorKey }
                    if (idx > 0) {
                        gridState.scrollToItem((idx - 3).coerceAtLeast(0))
                    }
                }
            }
        } else {
            gridState.scrollToItem(0)
        }
    }

    fun togglePick(art: Art) {
        if (drag.isSelected(art)) drag.removeSelected(art) else drag.addSelected(art)
    }
    val allCandidatesPicked = remember(candidates, pickedIds) {
        candidates.isNotEmpty() && candidates.all { it.id in pickedIds }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .pointerInput(Unit) { detectTapGestures {} }
            .imePadding(),
    ) {
        // 顶栏
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(GI.Close, onClick = onClose, background = Color.Transparent)
            Spacer(Modifier.width(Space.xs))
            Text(
                if (sourceArts.size > 1) "批量关联 · ${sourceArts.size} 件" else "关联条目",
                style = T.titleSm,
                color = Paper,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (candidates.isNotEmpty()) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (allCandidatesPicked) AccentC else CardBg)
                        .border(0.8.dp, if (allCandidatesPicked) AccentC2 else Outline, RoundedCornerShape(50))
                        .clickable {
                            if (allCandidatesPicked) {
                                val cIds = candidates.mapTo(HashSet()) { it.id }
                                drag.updateSelected(pickedArts.filter { it.id !in cIds })
                            } else {
                                drag.updateSelected((pickedArts + candidates).distinctBy { it.id })
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                ) {
                    Text(
                        if (allCandidatesPicked) "取消全选" else "全选",
                        style = T.micro,
                        color = if (allCandidatesPicked) Accent else OnMid,
                    )
                }
                Spacer(Modifier.width(5.dp))
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(CardBg)
                    .border(0.8.dp, Outline, RoundedCornerShape(50))
                    .clickable { headerCollapsed = !headerCollapsed }
                    .padding(horizontal = 9.dp, vertical = 6.dp),
            ) {
                Text(
                    if (headerCollapsed) "展开 ▼" else "收起 ▲",
                    style = T.micro,
                    color = OnMid,
                )
            }
            Spacer(Modifier.width(5.dp))
            val canConfirm = pickedArts.isNotEmpty()
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (canConfirm) Accent else CHigh)
                    .clickable(enabled = canConfirm) {
                        val lbl = labelInput.trim()
                        val revLbl = if (bidirectional) reverseLabelInput.trim() else null
                        onConfirm(pickedArts.map { ArtLink(it.id, lbl) }, reverseDirection, revLbl)
                    }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(
                    if (canConfirm) "确定 (${pickedArts.size})" else "确定",
                    style = T.label,
                    color = if (canConfirm) OnAccent else Muted,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // 可折叠顶部搜索 / 筛选 / 标签 / 同角色推荐窗格（收起后网格几乎占满全屏）
        AnimatedVisibility(visible = !headerCollapsed) {
        Column {
        // 搜索栏 + 类型快速切换
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CardBg)
                    .border(1.dp, Outline, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("⌕", style = T.titleSm, color = Muted)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text("搜标题 / 角色 / 画师 / 标签（空格多词）", style = T.bodySm, color = Muted, maxLines = 1)
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { pickerFilter = pickerFilter.copy(query = it) },
                        singleLine = true,
                        textStyle = T.bodySm.copy(color = Paper),
                        cursorBrush = SolidColor(Accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotEmpty()) {
                    Text(
                        "清空",
                        style = T.micro,
                        color = Muted,
                        modifier = Modifier.clickable { pickerFilter = pickerFilter.copy(query = "") }.padding(horizontal = 4.dp),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KindFilter.entries.forEach { kf ->
                    ChipPill(kf.label, selected = kindTab == kf) { pickerFilter = pickerFilter.copy(kind = kf) }
                }
                Spacer(Modifier.weight(1f))
                if (refSheetIds.isNotEmpty()) {
                    ChipPill("设定图", selected = refOnly) { refOnly = !refOnly }
                }
                ChipPill(
                    text = if (extraFilterCount > 0) "筛选 · $extraFilterCount" else "筛选",
                    selected = extraFilterCount > 0,
                ) { showFilterSheet = true }
            }

            // 关系标签选择区（按两端类型动态切换内置胶囊 + 自定义输入）
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CardBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            ) {
                if (sourceArts.size == 1) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        ChipPill("所选是本稿的…", selected = !reverseDirection) { reverseDirection = false }
                        ChipPill("本稿是所选的…", selected = reverseDirection) { reverseDirection = true }
                        Spacer(Modifier.weight(1f))
                        ChipPill("双向标签", selected = bidirectional) { bidirectional = !bidirectional }
                    }
                    Spacer(Modifier.height(7.dp))
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("批量关联", style = T.micro, color = Muted, modifier = Modifier.weight(1f))
                        ChipPill("双向标签", selected = bidirectional) { bidirectional = !bidirectional }
                    }
                    Spacer(Modifier.height(7.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            sourceArts.size > 1 -> "所选是这批稿的"
                            reverseDirection -> "本稿是所选的"
                            else -> "所选是本稿的"
                        },
                        style = T.micro,
                        color = Accent,
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Ink)
                            .border(0.8.dp, Outline, RoundedCornerShape(8.dp))
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                    ) {
                        if (labelInput.isEmpty()) {
                            Text(
                                if (builtinLabels.isEmpty()) "选填自定义标签（留空为普通关联）"
                                else "点下方胶囊或自定义（留空为普通关联）",
                                style = T.micro,
                                color = Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = labelInput,
                            onValueChange = { labelInput = it.take(16) },
                            singleLine = true,
                            textStyle = T.micro.copy(color = Paper),
                            cursorBrush = SolidColor(Accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (labelInput.isNotEmpty()) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "清除",
                            style = T.micro,
                            color = Muted,
                            modifier = Modifier.clickable { labelInput = "" },
                        )
                    }
                }
                val chips = builtinLabels + customHistory
                if (chips.isNotEmpty()) {
                    Spacer(Modifier.height(7.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        chips.forEach { tag ->
                            val sel = labelInput.trim() == tag
                            Text(
                                tag,
                                style = T.micro,
                                color = if (sel) OnAccent else OnMid,
                                fontWeight = if (sel) FontWeight.Medium else FontWeight.Normal,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (sel) Accent else CHigh)
                                    .border(0.8.dp, if (sel) Accent else Outline, RoundedCornerShape(50))
                                    .clickable { labelInput = if (sel) "" else tag }
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
                if (bidirectional) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when {
                                reverseDirection -> "所选是本稿的"
                                sourceArts.size > 1 -> "这批稿是所选的"
                                else -> "本稿是所选的"
                            },
                            style = T.micro,
                            color = Mint,
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Ink)
                                .border(0.8.dp, Outline, RoundedCornerShape(8.dp))
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                        ) {
                            if (reverseLabelInput.isEmpty()) {
                                Text(
                                    "选填（如：正稿）",
                                    style = T.micro,
                                    color = Muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = reverseLabelInput,
                                onValueChange = { reverseLabelInput = it.take(16) },
                                singleLine = true,
                                textStyle = T.micro.copy(color = Paper),
                                cursorBrush = SolidColor(Mint),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (reverseLabelInput.isNotEmpty()) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "清除",
                                style = T.micro,
                                color = Muted,
                                modifier = Modifier.clickable { reverseLabelInput = "" },
                            )
                        }
                    }
                    val revChips = revBuiltinLabels + revCustomHistory
                    if (revChips.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            revChips.forEach { tag ->
                                val sel = reverseLabelInput.trim() == tag
                                Text(
                                    tag,
                                    style = T.micro,
                                    color = if (sel) OnAccent else OnMid,
                                    fontWeight = if (sel) FontWeight.Medium else FontWeight.Normal,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (sel) Mint else CHigh)
                                        .border(0.8.dp, if (sel) Mint else Outline, RoundedCornerShape(50))
                                        .clickable { reverseLabelInput = if (sel) "" else tag }
                                        .padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 同角色推荐行
        if (suggested.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                "同角色推荐（点选即关联）",
                style = T.micro,
                color = Accent,
                modifier = Modifier.padding(horizontal = 18.dp),
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(suggested, key = { "sug_${it.id}" }) { a ->
                    val picked = a.id in pickedIds
                    val already = a.id in existingTargetIds
                    val pv = a.primary
                    val badge = when {
                        a.kind == ArtKind.NonArt -> folders.byId(a.folderId)?.name ?: "非稿件"
                        a.id in refSheetIds -> "设定"
                        else -> null
                    }
                    Box(
                        Modifier
                            .size(width = 74.dp, height = 92.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CardBg)
                            .border(
                                width = if (picked) 2.dp else 0.8.dp,
                                color = if (picked) Accent else Outline,
                                shape = RoundedCornerShape(10.dp),
                            )
                            .clickable { togglePick(a) },
                    ) {
                        if (pv != null) {
                            AsyncImage(
                                model = ImageRequest.Builder(ctx).data(lib.thumb(pv)).size(220).build(),
                                contentDescription = a.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        if (badge != null) {
                            Text(
                                badge,
                                style = T.micro,
                                color = Paper,
                                maxLines = 1,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(4.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Ink60)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                        if (picked || already) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(if (picked) Accent else Mint),
                                contentAlignment = Alignment.Center,
                            ) {
                                GIcon(GI.Check, OnAccent, size = 11.dp, strokeWidth = 2.4f)
                            }
                        }
                        Text(
                            a.title.ifBlank { "未命名" },
                            style = T.micro,
                            color = Paper,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .background(Ink60)
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        }
        }
        HairLine(color = OutlineSoft)

        // 3 列候选网格
        if (candidates.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                EmptyState(title = "没有匹配的条目", sub = "试试换个关键词或切换「全部 / 稿件 / 非稿件」")
            }
        } else {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    state = gridState,
                    modifier = Modifier
                        .fillMaxSize()
                        .gridDragSelect(items = candidates, state = drag),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 10.dp,
                        bottom = (if (pickedArts.isNotEmpty()) 96.dp else 20.dp) + navBottom,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(candidates, key = { it.id }) { a ->
                        val picked = a.id in pickedIds
                        val already = a.id in existingTargetIds
                        val pv = a.primary
                        val badge = if (a.kind == ArtKind.NonArt) folders.byId(a.folderId)?.name ?: "非稿件" else null
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { togglePick(a) }
                                .pointerInput(Unit) {
                                    // 长按拖选抬手时消费 up，避免把刚拖选中的那张又点取消
                                    awaitEachGesture {
                                        var down: PointerInputChange? = null
                                        while (down == null) {
                                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                                            down = ev.changes.firstOrNull { it.pressed && !it.previousPressed }
                                        }
                                        val t0 = android.os.SystemClock.uptimeMillis()
                                        while (true) {
                                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!ch.pressed) {
                                                if (android.os.SystemClock.uptimeMillis() - t0 >= viewConfiguration.longPressTimeoutMillis) {
                                                    ch.consume()
                                                }
                                                break
                                            }
                                        }
                                    }
                                },
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(3f / 4f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CardBg)
                                    .border(
                                        width = if (picked) 2.dp else 0.8.dp,
                                        color = if (picked) Accent else Outline,
                                        shape = RoundedCornerShape(10.dp),
                                    ),
                            ) {
                                if (pv != null) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(ctx).data(lib.thumb(pv)).size(320).build(),
                                        contentDescription = a.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                if (badge != null) {
                                    Text(
                                        badge,
                                        style = T.micro,
                                        color = Paper,
                                        maxLines = 1,
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(5.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Ink60)
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                picked -> Accent
                                                already -> Mint
                                                else -> Ink60
                                            }
                                        )
                                        .border(1.2.dp, Paper70, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (picked || already) {
                                        GIcon(GI.Check, OnAccent, size = 12.dp, strokeWidth = 2.4f)
                                    }
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                a.title.ifBlank { "未命名" },
                                style = T.micro,
                                color = Paper,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                GridScrollBar(
                    state = gridState,
                    bubbleText = { idx -> monthBubbleLabel(candidates, idx) },
                    modifier = Modifier.align(Alignment.CenterEnd).padding(bottom = navBottom + 8.dp),
                )
            }
        }

        // 底部已选预览条
        if (pickedArts.isNotEmpty()) {
            HairLine(color = OutlineSoft)
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(CardBg)
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp + navBottom),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("已选 ${pickedArts.size}", style = T.label, color = Paper, fontWeight = FontWeight.Medium)
                    val lbl = labelInput.trim()
                    val revLbl = reverseLabelInput.trim()
                    val bottomSummary = when {
                        bidirectional -> "双向：${lbl.ifBlank { "关联" }} / ${revLbl.ifBlank { "关联" }}"
                        lbl.isNotBlank() && sourceArts.size == 1 ->
                            if (reverseDirection) "本稿是所选的「$lbl」" else "所选是本稿的「$lbl」"
                        lbl.isNotBlank() -> "所选是这批稿的「$lbl」"
                        else -> "普通关联"
                    }
                    Text(
                        bottomSummary,
                        style = T.micro,
                        color = Accent,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(12.dp))
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(pickedArts, key = { "pick_${it.id}" }) { a ->
                        val pv = a.primary
                        Box(
                            Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(CHigh)
                                .border(1.dp, Accent, RoundedCornerShape(8.dp))
                                .clickable { togglePick(a) },
                        ) {
                            if (pv != null) {
                                AsyncImage(
                                    model = ImageRequest.Builder(ctx).data(lib.thumb(pv)).size(160).build(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    AppModalSheetHost(
        visible = showFilterSheet,
        onDismiss = { showFilterSheet = false },
    ) {
        FilterSheet(
            arts = poolWithoutSelf,
            tax = tax,
            names = names,
            tags = tags,
            folders = folders,
            prefs = prefs,
            init = pickerFilter,
            onApply = {
                pickerFilter = it
                showFilterSheet = false
            },
            onDismiss = { showFilterSheet = false },
        )
    }
}

/**
 * 正式全屏「关联视图」二级页：
 * 从任意设定图 / 公式立绘 / 稿件 / 非稿件一键展开，查看所有出链与反向链接，
 * 支持按方向（全部 / 出链 / 反向链接）与关系标签筛选、3 列网格浏览、点击进详情连续翻看，
 * 以及直接添加新关联或解除出链。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun LinksScreen(
    anchorArt: Art,
    allArts: List<Art>,
    lib: Library,
    tax: Taxonomy,
    names: VaultNames,
    folders: FolderBook,
    root: File?,
    onClose: () -> Unit,
    onOpenArt: (String) -> Unit,
    onAddLinks: (String) -> Unit,
    onRemoveOutgoing: (anchorId: String, targetId: String) -> Unit,
    onEditLink: (origFromId: String, origToId: String, newLabel: String, swapDirection: Boolean, reverseLabel: String?) -> Unit = { _, _, _, _, _ -> },
    onExport: (List<Art>) -> Unit = {},
) {
    BackHandler { onClose() }
    val ctx = LocalContext.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val allById = remember(allArts) { allArts.associateBy { it.id } }
    var editingLabelTarget by remember(anchorArt.id) { mutableStateOf<ResolvedLink?>(null) }
    var pendingUnlink by remember(anchorArt.id) { mutableStateOf<ResolvedLink?>(null) }

    val outgoing = remember(anchorArt, allById) {
        anchorArt.links.mapNotNull { l ->
            allById[l.targetId]?.let { ResolvedLink(it, l.label, outgoing = true) }
        }
    }
    val backlinks = remember(anchorArt.id, allArts) {
        allArts.mapNotNull { a ->
            val hit = a.links.firstOrNull { it.targetId == anchorArt.id }
            if (hit != null) ResolvedLink(a, hit.label, outgoing = false) else null
        }
    }
    val mergedLinks = remember(outgoing, backlinks) {
        mergeResolvedLinks(outgoing, backlinks)
    }

    // 类型筛选：全部 / 稿件 / 非稿件；排序：0 = 最新，1 = 最早，2 = 画师
    var kindTab by remember(anchorArt.id) { mutableStateOf(KindFilter.All) }
    var sortMode by remember(anchorArt.id) { mutableIntStateOf(0) }
    var selectedLabel by remember(anchorArt.id) { mutableStateOf<String?>(null) }

    val kindFiltered = remember(mergedLinks, kindTab) {
        when (kindTab) {
            KindFilter.All -> mergedLinks
            KindFilter.Artwork -> mergedLinks.filter { it.art.kind == ArtKind.Artwork }
            KindFilter.NonArt -> mergedLinks.filter { it.art.kind == ArtKind.NonArt }
        }
    }
    val labelCounts = remember(kindFiltered) {
        kindFiltered.groupingBy { it.label.ifBlank { "未标关系" } }.eachCount()
            .entries.sortedByDescending { it.value }
            .map { it.key to it.value }
    }
    val shown = remember(kindFiltered, selectedLabel, sortMode, names) {
        val base = selectedLabel?.let { lbl ->
            kindFiltered.filter { it.label.ifBlank { "未标关系" } == lbl }
        } ?: kindFiltered
        when (sortMode) {
            1 -> base.sortedBy { Dates.sortKey(it.art.receivedAt) }
            2 -> base.sortedWith(
                compareBy<ResolvedLink> { names.artist(it.art.artistId).ifBlank { "\uFFFF" } }
                    .thenByDescending { Dates.sortKey(it.art.receivedAt) }
            )
            else -> base.sortedByDescending { Dates.sortKey(it.art.receivedAt) }
        }
    }

    val gridState = rememberLazyGridState()
    LaunchedEffect(kindTab, selectedLabel, sortMode) { gridState.scrollToItem(0) }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        // 顶栏
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(GI.Back, onClick = onClose, background = Color.Transparent)
            Spacer(Modifier.width(Space.xs))
            Text("关联视图", style = T.titleSm, color = Paper, modifier = Modifier.weight(1f))
            if (shown.isNotEmpty() && root != null) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(CardBg)
                        .border(1.dp, Outline, RoundedCornerShape(50))
                        .clickable { onExport(shown.map { it.art }.distinctBy { it.id }) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text("导出 ${shown.size}", style = T.micro, color = OnMid)
                }
                Spacer(Modifier.width(6.dp))
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(AccentC)
                    .border(1.dp, AccentC2, RoundedCornerShape(50))
                    .clickable { onAddLinks(anchorArt.id) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text("＋关联", style = T.label, color = Accent, fontWeight = FontWeight.Medium)
            }
        }

        // 中心锚点信息卡
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(CardBg)
                .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val pv = anchorArt.primary
            Box(
                Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CHigh),
            ) {
                if (pv != null) {
                    AsyncImage(
                        model = ImageRequest.Builder(ctx).data(lib.thumb(pv)).size(200).build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    anchorArt.title.ifBlank { "未命名" },
                    style = T.body,
                    color = Paper,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                val kindTag = if (anchorArt.kind == ArtKind.NonArt) {
                    folders.byId(anchorArt.folderId)?.name ?: "非稿件"
                } else "稿件"
                val artworkCount = remember(mergedLinks) { mergedLinks.count { it.art.kind == ArtKind.Artwork } }
                Text(
                    "$kindTag · 共 ${mergedLinks.size} 条关联 · 正稿 $artworkCount",
                    style = T.micro,
                    color = Muted,
                )
            }
        }

        // 类型过滤（全部 / 稿件 / 非稿件）+ 排序（最新 / 最早 / 画师）
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KindFilter.entries.forEach { kf ->
                ChipPill(kf.label, selected = kindTab == kf) {
                    kindTab = kf
                    selectedLabel = null
                }
            }
            Spacer(Modifier.weight(1f))
            val sortLabel = when (sortMode) {
                1 -> "最早"
                2 -> "画师"
                else -> "最新"
            }
            ChipPill("排序·$sortLabel", selected = sortMode != 0) {
                sortMode = (sortMode + 1) % 3
            }
        }

        // 关系标签筛选胶囊条
        if (labelCounts.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item {
                    ChipPill("全部关系", selected = selectedLabel == null) { selectedLabel = null }
                }
                items(labelCounts, key = { it.first }) { (lbl, cnt) ->
                    ChipPill("$lbl $cnt", selected = selectedLabel == lbl) {
                        selectedLabel = if (selectedLabel == lbl) null else lbl
                    }
                }
            }
        }

        if (shown.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                EmptyState(
                    title = "暂无关联条目",
                    sub = "点右上角「＋关联」把设定图、公式立绘、制品、捏人或表格连起来",
                )
            }
        } else {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = 24.dp + navBottom,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(shown, key = { it.art.id }) { item ->
                        val a = item.art
                        val pv = a.primary
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = { onOpenArt(a.id) },
                                    onLongClick = if (root != null) ({ editingLabelTarget = item }) else null,
                                ),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(3f / 4f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CardBg)
                                    .border(0.8.dp, Outline, RoundedCornerShape(10.dp)),
                            ) {
                                if (pv != null) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(ctx).data(lib.thumb(pv)).size(360).build(),
                                        contentDescription = a.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                val badgeDisplay = when {
                                    item.label.isNotBlank() -> item.label
                                    root != null -> "设标签"
                                    else -> ""
                                }
                                if (badgeDisplay.isNotBlank()) {
                                    Text(
                                        badgeDisplay,
                                        style = T.micro,
                                        color = if (item.outgoing) Accent else Mint,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(5.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (ThemeState.palette.isDark) Ink60 else CardBg.copy(alpha = 0.92f))
                                            .then(
                                                if (root != null) {
                                                    Modifier.clickable { editingLabelTarget = item }
                                                } else Modifier
                                            )
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                                if (root != null) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Ink60)
                                            .clickable { pendingUnlink = item },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        GIcon(GI.Close, Paper, size = 11.dp, strokeWidth = 2.2f)
                                    }
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                a.title.ifBlank { "未命名" },
                                style = T.micro,
                                color = Paper,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                GridScrollBar(
                    state = gridState,
                    bubbleText = { idx -> monthBubbleLabel(shown.map { it.art }, idx) },
                    modifier = Modifier.align(Alignment.CenterEnd).padding(bottom = navBottom + 8.dp),
                )
            }
        }
    }

    editingLabelTarget?.let { link ->
        val origFrom = if (link.outgoing) anchorArt else link.art
        val origTo = if (link.outgoing) link.art else anchorArt
        val existingRev = origTo.links.firstOrNull { it.targetId == origFrom.id }
        LinkTwoArtsDialog(
            artA = origFrom,
            artB = origTo,
            lib = lib,
            allArts = allArts,
            initialLabel = link.label,
            initialReverseLabel = existingRev?.label,
            title = "修改关系",
            confirmText = "保存",
            onDismiss = { editingLabelTarget = null },
            onConfirm = { newFromId, _, newLabel, revLabel ->
                editingLabelTarget = null
                onEditLink(origFrom.id, origTo.id, newLabel, newFromId != origFrom.id, revLabel)
            },
        )
    }

    pendingUnlink?.let { link ->
        ConfirmUnlinkDialog(
            fromArt = anchorArt,
            toArt = link.art,
            label = link.label,
            onDismiss = { pendingUnlink = null },
            onConfirm = {
                pendingUnlink = null
                onRemoveOutgoing(anchorArt.id, link.art.id)
            },
        )
    }
}

/** 取消关联二次确认弹窗（详情页出链卡与关联视图共用） */
@Composable
fun ConfirmUnlinkDialog(
    fromArt: Art,
    toArt: Art,
    label: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("取消关联？", style = T.titleSm, color = Paper) },
        text = {
            val fromName = fromArt.title.ifBlank { "未命名" }
            val toName = toArt.title.ifBlank { "未命名" }
            val msg = if (label.isNotBlank()) {
                "确定解除「$toName」是「$fromName」的「$label」这条关联吗？此操作可从操作历史撤销。"
            } else {
                "确定解除「$toName」与「$fromName」的关联吗？此操作可从操作历史撤销。"
            }
            Text(
                msg,
                style = T.bodySm,
                color = OnMid,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("取消关联", style = T.body, color = Warn)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("保留", style = T.body, color = Muted)
            }
        },
    )
}

/** 双缩略图 + 方向说明 + 双向不同标签弹窗（新建双稿互链 & 修改已有正/反向关联共用） */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinkTwoArtsDialog(
    artA: Art,
    artB: Art,
    lib: Library,
    allArts: List<Art>,
    initialLabel: String = "",
    /** 非 null 表示默认开启双向模式并回填反向（artB → artA）标签 */
    initialReverseLabel: String? = null,
    title: String = "关联这两件条目",
    confirmText: String = "建立关联",
    onDismiss: () -> Unit,
    onConfirm: (fromId: String, toId: String, label: String, reverseLabel: String?) -> Unit,
) {
    val ctx = LocalContext.current
    var swapped by remember(artA.id, artB.id) { mutableStateOf(false) }
    val from = if (swapped) artB else artA
    val to = if (swapped) artA else artB
    var label by remember(artA.id, artB.id, initialLabel) { mutableStateOf(initialLabel) }
    var bidirectional by remember(artA.id, artB.id, initialReverseLabel) {
        mutableStateOf(initialReverseLabel != null)
    }
    var reverseLabel by remember(artA.id, artB.id, initialReverseLabel) {
        mutableStateOf(initialReverseLabel.orEmpty())
    }
    val builtins = remember(from.kind, to.kind) { defaultLinkLabels(from.kind, to.kind) }
    val customPool = remember(allArts, builtins) { customLinkLabelPool(allArts, builtins.toSet()) }
    val revBuiltins = remember(to.kind, from.kind, label) {
        val base = defaultLinkLabels(to.kind, from.kind)
        if (label.trim() in setOf("设定图", "公式立绘") && "正稿" !in base) listOf("正稿") + base
        else base
    }
    val revCustomPool = remember(allArts, revBuiltins) { customLinkLabelPool(allArts, revBuiltins.toSet()) }
    val fromName = from.title.ifBlank { "未命名" }
    val toName = to.title.ifBlank { "未命名" }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text(title, style = T.titleSm, color = Paper) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 左侧显示主语（to），右侧显示所属（from），从左到右自然读作「左图 是 右图 的 …」
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CHigh),
                        ) {
                            to.primary?.let { pv ->
                                AsyncImage(
                                    model = ImageRequest.Builder(ctx).data(lib.thumb(pv)).size(200).build(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(toName, style = T.micro, color = Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(if (bidirectional) "互为" else "是…的", style = T.micro, color = Accent)
                        Text(
                            "互换",
                            style = T.micro,
                            color = OnMid,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(CHigh)
                                .border(0.8.dp, Outline, RoundedCornerShape(50))
                                .clickable {
                                    swapped = !swapped
                                    if (bidirectional) {
                                        val tmp = label
                                        label = reverseLabel
                                        reverseLabel = tmp
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CHigh),
                        ) {
                            from.primary?.let { pv ->
                                AsyncImage(
                                    model = ImageRequest.Builder(ctx).data(lib.thumb(pv)).size(200).build(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(fromName, style = T.micro, color = Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                // 方向含义明文说明，消除「谁是谁的设定图」歧义
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Ink)
                        .border(0.8.dp, OutlineSoft, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val fwdText = if (label.trim().isNotBlank()) {
                        "「$toName」是「$fromName」的「${label.trim()}」"
                    } else {
                        "「$toName」是「$fromName」的关联条目"
                    }
                    Text(fwdText, style = T.micro, color = Accent)
                    if (bidirectional) {
                        val revText = if (reverseLabel.trim().isNotBlank()) {
                            "「$fromName」是「$toName」的「${reverseLabel.trim()}」"
                        } else {
                            "「$fromName」是「$toName」的关联条目"
                        }
                        Text(revText, style = T.micro, color = Mint)
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "「$toName」是「$fromName」的",
                        style = T.micro,
                        color = Accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    ChipPill("双向标签", selected = bidirectional) { bidirectional = !bidirectional }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Ink)
                        .border(0.8.dp, Outline, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                ) {
                    if (label.isEmpty()) Text("点下方胶囊或自定义（留空为普通关联）", style = T.micro, color = Muted)
                    BasicTextField(
                        value = label,
                        onValueChange = { label = it.take(16) },
                        singleLine = true,
                        textStyle = T.bodySm.copy(color = Paper),
                        cursorBrush = SolidColor(Accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                val chips = builtins + customPool
                if (chips.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        chips.forEach { tag ->
                            val sel = label.trim() == tag
                            Text(
                                tag,
                                style = T.micro,
                                color = if (sel) OnAccent else OnMid,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (sel) Accent else CHigh)
                                    .border(0.8.dp, if (sel) Accent else Outline, RoundedCornerShape(50))
                                    .clickable { label = if (sel) "" else tag }
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                if (bidirectional) {
                    Text(
                        "「$fromName」是「$toName」的",
                        style = T.micro,
                        color = Mint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Ink)
                            .border(0.8.dp, Outline, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                    ) {
                        if (reverseLabel.isEmpty()) Text("例如：正稿 / 衍生 / 对应立绘", style = T.micro, color = Muted)
                        BasicTextField(
                            value = reverseLabel,
                            onValueChange = { reverseLabel = it.take(16) },
                            singleLine = true,
                            textStyle = T.bodySm.copy(color = Paper),
                            cursorBrush = SolidColor(Mint),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    val revChips = revBuiltins + revCustomPool
                    if (revChips.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            revChips.forEach { tag ->
                                val sel = reverseLabel.trim() == tag
                                Text(
                                    tag,
                                    style = T.micro,
                                    color = if (sel) OnAccent else OnMid,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (sel) Mint else CHigh)
                                        .border(0.8.dp, if (sel) Mint else Outline, RoundedCornerShape(50))
                                        .clickable { reverseLabel = if (sel) "" else tag }
                                        .padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        from.id,
                        to.id,
                        label.trim(),
                        if (bidirectional) reverseLabel.trim() else null,
                    )
                },
            ) {
                Text(confirmText, style = T.body, color = Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = T.body, color = Muted)
            }
        },
    )
}
