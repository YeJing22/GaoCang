package com.yejing.artvault

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
    /** true = 当前条目主动指向它（出链）；false = 它主动指向当前条目（反向链接） */
    val outgoing: Boolean,
)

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
    onConfirm: (List<ArtLink>) -> Unit,
) {
    BackHandler { onClose() }
    val ctx = LocalContext.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val sourceIds = remember(sourceArts) { sourceArts.mapTo(HashSet()) { it.id } }
    val sourceRoles = remember(sourceArts) { sourceArts.flatMapTo(HashSet()) { it.roleIds } }
    val primarySourceKind = remember(sourceArts) {
        if (sourceArts.all { it.kind == ArtKind.NonArt }) ArtKind.NonArt else ArtKind.Artwork
    }
    // 已有出链（单条模式时标出「已关联」）
    val existingTargetIds = remember(sourceArts) {
        if (sourceArts.size == 1) sourceArts.first().links.mapTo(HashSet()) { it.targetId }
        else emptySet()
    }

    var pickerFilter by remember { mutableStateOf(Filter(kind = KindFilter.All)) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var headerCollapsed by remember { mutableStateOf(false) }
    var pickedIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var labelInput by remember { mutableStateOf("") }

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

    val allById = remember(allArts) { allArts.associateBy { it.id } }
    val pickedArts = remember(pickedIds, allById) { pickedIds.mapNotNull { allById[it] } }
    val poolWithoutSelf = remember(allArts, sourceIds) { allArts.filter { it.id !in sourceIds } }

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

    // 候选列表：走统一的 Filter.apply（搜索 + 类型 + 筛选抽屉条件 + 排序）
    val candidates = remember(poolWithoutSelf, pickerFilter, names, tax) {
        pickerFilter.apply(poolWithoutSelf, names, tax)
    }

    // 同角色推荐行：搜索框为空且未启用额外筛选时，置顶同角色条目，1 秒直达
    val suggested = remember(candidates, sourceRoles, query, extraFilterCount) {
        if (query.isNotBlank() || extraFilterCount > 0 || sourceRoles.isEmpty()) emptyList()
        else candidates.filter { a -> a.roleIds.any { it in sourceRoles } }.take(16)
    }

    val gridState = rememberLazyGridState()
    var initialLocated by remember { mutableStateOf(false) }
    // 首次进入自动定位到当前稿件所在的时间位置（而不是从稿库顶部慢慢翻）；后续改筛选/搜索才回顶
    LaunchedEffect(candidates, pickerFilter) {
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

    fun togglePick(id: String) {
        pickedIds = if (id in pickedIds) pickedIds - id else pickedIds + id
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
            Column(Modifier.weight(1f)) {
                Text(
                    if (sourceArts.size > 1) "批量关联 · ${sourceArts.size} 件" else "关联条目",
                    style = T.titleSm,
                    color = Paper,
                )
                Text(
                    "稿件与非稿件任意互通，可一次勾选多张",
                    style = T.micro,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(CardBg)
                    .border(0.8.dp, Outline, RoundedCornerShape(50))
                    .clickable { headerCollapsed = !headerCollapsed }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    if (headerCollapsed) "展开 ▼" else "收起 ▲",
                    style = T.micro,
                    color = OnMid,
                )
            }
            Spacer(Modifier.width(6.dp))
            val canConfirm = pickedIds.isNotEmpty()
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (canConfirm) Accent else CHigh)
                    .clickable(enabled = canConfirm) {
                        val lbl = labelInput.trim()
                        onConfirm(pickedIds.map { ArtLink(it, lbl) })
                    }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(
                    if (canConfirm) "确定 (${pickedIds.size})" else "确定",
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("关系标签", style = T.micro, color = Muted)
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
                    val badge = if (a.kind == ArtKind.NonArt) folders.byId(a.folderId)?.name ?: "非稿件" else null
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
                            .clickable { togglePick(a.id) },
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
                    modifier = Modifier.fillMaxSize(),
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
                                .clickable { togglePick(a.id) },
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
                    Text(
                        labelInput.trim().ifBlank { "普通关联" },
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
                                .clickable { togglePick(a.id) },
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

    if (showFilterSheet) {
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
@OptIn(ExperimentalLayoutApi::class)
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
    onEditOutgoingLabel: (anchorId: String, targetId: String, newLabel: String) -> Unit = { _, _, _ -> },
    onExport: (List<Art>) -> Unit = {},
) {
    BackHandler { onClose() }
    val ctx = LocalContext.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val allById = remember(allArts) { allArts.associateBy { it.id } }
    var editingLabelTarget by remember(anchorArt.id) { mutableStateOf<ResolvedLink?>(null) }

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
    val allResolved = remember(outgoing, backlinks) {
        (outgoing + backlinks).sortedByDescending { Dates.sortKey(it.art.receivedAt) }
    }

    // 方向筛选：0 = 全部，1 = 出链，2 = 反向链接
    var dirTab by remember(anchorArt.id) { mutableIntStateOf(0) }
    var selectedLabel by remember(anchorArt.id) { mutableStateOf<String?>(null) }

    val dirFiltered = remember(allResolved, outgoing, backlinks, dirTab) {
        when (dirTab) {
            1 -> outgoing.sortedByDescending { Dates.sortKey(it.art.receivedAt) }
            2 -> backlinks.sortedByDescending { Dates.sortKey(it.art.receivedAt) }
            else -> allResolved
        }
    }
    val labelCounts = remember(dirFiltered) {
        dirFiltered.groupingBy { it.label.ifBlank { "未标关系" } }.eachCount()
            .entries.sortedByDescending { it.value }
            .map { it.key to it.value }
    }
    val shown = remember(dirFiltered, selectedLabel) {
        val lbl = selectedLabel ?: return@remember dirFiltered
        dirFiltered.filter { it.label.ifBlank { "未标关系" } == lbl }
    }

    val gridState = rememberLazyGridState()
    LaunchedEffect(dirTab, selectedLabel) { gridState.scrollToItem(0) }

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
                Text(
                    "$kindTag · 出链 ${outgoing.size} · 反向链接 ${backlinks.size}",
                    style = T.micro,
                    color = Muted,
                )
            }
        }

        // 方向分段控件
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(50))
                .background(CardBg)
                .border(1.dp, OutlineSoft, RoundedCornerShape(50))
                .padding(3.dp),
        ) {
            listOf(
                "全部 ${allResolved.size}",
                "出链 ${outgoing.size}",
                "反向链接 ${backlinks.size}",
            ).forEachIndexed { idx, label ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(32.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (dirTab == idx) AccentC else Color.Transparent)
                        .clickable {
                            dirTab = idx
                            selectedLabel = null
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = T.micro,
                        color = if (dirTab == idx) Accent else Muted,
                        fontWeight = if (dirTab == idx) FontWeight.Medium else FontWeight.Normal,
                    )
                }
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
                    items(shown, key = { "${it.outgoing}_${it.art.id}" }) { item ->
                        val a = item.art
                        val pv = a.primary
                        val dirArrow = if (item.outgoing) "→" else "←"
                        val badgeText = if (item.label.isNotBlank()) "$dirArrow ${item.label}" else dirArrow
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onOpenArt(a.id) },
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
                                    item.label.isNotBlank() -> "$dirArrow ${item.label}"
                                    item.outgoing && root != null -> "→ 设标签"
                                    else -> dirArrow
                                }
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
                                            if (item.outgoing && root != null) {
                                                Modifier.clickable { editingLabelTarget = item }
                                            } else Modifier
                                        )
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                                if (item.outgoing && root != null) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Ink60)
                                            .clickable { onRemoveOutgoing(anchorArt.id, a.id) },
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
        EditLinkLabelDialog(
            fromArt = anchorArt,
            toArt = link.art,
            initialLabel = link.label,
            allArts = allArts,
            onDismiss = { editingLabelTarget = null },
            onConfirm = { newLabel ->
                editingLabelTarget = null
                onEditOutgoingLabel(anchorArt.id, link.art.id, newLabel)
            },
        )
    }
}

/** 修改已有出链的关系标签弹窗（详情页出链卡与关联视图共用） */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditLinkLabelDialog(
    fromArt: Art,
    toArt: Art,
    initialLabel: String,
    allArts: List<Art>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var input by remember(initialLabel) { mutableStateOf(initialLabel) }
    val builtins = remember(fromArt.kind, toArt.kind) { defaultLinkLabels(fromArt.kind, toArt.kind) }
    val customPool = remember(allArts, builtins) { customLinkLabelPool(allArts, builtins.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("修改关系标签", style = T.titleSm, color = Paper) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "${fromArt.title.ifBlank { "未命名" }}  →  ${toArt.title.ifBlank { "未命名" }}",
                    style = T.micro,
                    color = Muted,
                    maxLines = 2,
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
                    if (input.isEmpty()) Text("留空即为普通关联", style = T.micro, color = Muted)
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it.take(16) },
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
                            val sel = input.trim() == tag
                            Text(
                                tag,
                                style = T.micro,
                                color = if (sel) OnAccent else OnMid,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (sel) Accent else CHigh)
                                    .border(0.8.dp, if (sel) Accent else Outline, RoundedCornerShape(50))
                                    .clickable { input = if (sel) "" else tag }
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(input.trim()) }) {
                Text("保存", style = T.body, color = Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = T.body, color = Muted)
            }
        },
    )
}

/** 多选态恰好选中 2 件稿件时点「关联」弹出的快速互链弹窗 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinkTwoArtsDialog(
    artA: Art,
    artB: Art,
    lib: Library,
    allArts: List<Art>,
    onDismiss: () -> Unit,
    onConfirm: (fromId: String, toId: String, label: String) -> Unit,
) {
    val ctx = LocalContext.current
    var swapped by remember(artA.id, artB.id) { mutableStateOf(false) }
    val from = if (swapped) artB else artA
    val to = if (swapped) artA else artB
    var label by remember(artA.id, artB.id) { mutableStateOf("") }
    val builtins = remember(from.kind, to.kind) { defaultLinkLabels(from.kind, to.kind) }
    val customPool = remember(allArts, builtins) { customLinkLabelPool(allArts, builtins.toSet()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("关联这两件条目", style = T.titleSm, color = Paper) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        Text(from.title.ifBlank { "未命名" }, style = T.micro, color = Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("→", style = T.titleSm, color = Accent)
                        Text(
                            "互换",
                            style = T.micro,
                            color = OnMid,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(CHigh)
                                .border(0.8.dp, Outline, RoundedCornerShape(50))
                                .clickable { swapped = !swapped }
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
                        Text(to.title.ifBlank { "未命名" }, style = T.micro, color = Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                Text("关系标签（选填）", style = T.micro, color = Muted)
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
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(from.id, to.id, label.trim()) }) {
                Text("建立关联", style = T.body, color = Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = T.body, color = Muted)
            }
        },
    )
}
