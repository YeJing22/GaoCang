package com.yejing.artvault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.dragselectcompose.core.gridDragSelect
import com.dragselectcompose.core.rememberDragSelectState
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
    /** 当前页缩略图角标实际展示的文案（若是未补齐的旧单向反链，已自动转换为反推身份词或 `← 原词`） */
    val label: String,
    /** true = 当前条目已存有指向对方的出链；false = 仅对方单向指向当前条目（历史遗留待补齐） */
    val outgoing: Boolean,
    /** 盘上原始记录的 label（编辑旧单向反链时用于精准还原对方视角标签） */
    val rawLabel: String = label,
)

/**
 * 站在当前条目视角，按对方 id 合并去重所有关联条目（每张对方稿件永远只出现 1 次）：
 * - 若当前条目已有出链，直接展示出链标签；
 * - 若为尚未补齐双向的历史单向反链，自动反推对方身份（如 草稿→正稿、制品→原图，未知词标 `← 标签`），杜绝主从倒置。
 */
internal fun mergeResolvedLinks(
    outgoing: List<ResolvedLink>,
    backlinks: List<ResolvedLink>,
    folders: FolderBook? = null,
): List<ResolvedLink> {
    val outIds = outgoing.mapTo(HashSet()) { it.art.id }
    val uniqueBack = backlinks
        .filter { it.art.id !in outIds }
        .map { b ->
            b.copy(
                label = formatBacklinkDisplayLabel(b.rawLabel, b.art, folders),
                rawLabel = b.rawLabel,
            )
        }
    return (outgoing + uniqueBack).sortedByDescending { Dates.sortKey(it.art.receivedAt) }
}

/** 编辑已有双向/历史单向关联时，还原左图（[self]）与右图（`link.art`）各自的身份标签。 */
internal fun resolveEditInitialLabels(
    self: Art,
    link: ResolvedLink,
    folders: FolderBook? = null,
): Pair<String, String> {
    val other = link.art
    return if (link.outgoing) {
        val rightLbl = link.rawLabel
        val existingBack = other.links.firstOrNull { it.targetId == self.id }?.label
        val leftLbl = existingBack ?: inferInverseLinkLabel(rightLbl, self, folders).orEmpty()
        leftLbl to rightLbl
    } else {
        // 历史单向反链：other 指向 self 且标 self 为 rawLabel → self 的身份就是 rawLabel
        val leftLbl = link.rawLabel
        val rightLbl = inferInverseLinkLabel(leftLbl, other, folders).orEmpty()
        leftLbl to rightLbl
    }
}

/** 新建关联弹窗的智能默认标签：仅在「稿件 ↔ 明确分类的非稿件（制品/表格/捏人）」时自动预填，其余留空由用户点选成对胶囊。 */
internal fun inferCreateInitialLabels(
    sources: List<Art>,
    targets: List<Art>,
    folders: FolderBook? = null,
): Pair<String, String> {
    if (sources.isEmpty() || targets.isEmpty() || folders == null) return "" to ""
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

/** 关联选择器里的快捷时间窗口（与同角色 / 同画师 / 设定图正交组合，自身两项互斥） */
internal enum class LinkDateScope(val label: String) {
    None(""),
    SameDay("同日"),
    Within3Days("前后3天"),
}

/** 关联选择器的「快捷范围」状态 */
internal data class LinkQuickScope(
    val sameRoleOnly: Boolean = false,
    val sameArtistOnly: Boolean = false,
    val dateScope: LinkDateScope = LinkDateScope.None,
    val refOnly: Boolean = false,
) {
    val activeLabels: List<String>
        get() = buildList {
            if (sameRoleOnly) add("同角色")
            if (sameArtistOnly) add("同画师")
            if (dateScope != LinkDateScope.None) add(dateScope.label)
            if (refOnly) add("设定图")
        }

    val active: Boolean
        get() = sameRoleOnly || sameArtistOnly || dateScope != LinkDateScope.None || refOnly

    fun selectorTitle(): String {
        val labels = activeLabels
        return when (labels.size) {
            0 -> "快捷范围"
            1 -> labels.first()
            2 -> {
                val joined = labels.joinToString("·")
                if (joined.length <= 7) joined else "快捷 · 2项"
            }
            else -> "快捷 · ${labels.size}项"
        }
    }
}

internal fun artEpochDay(receivedAt: String?): Long? =
    Dates.parse(receivedAt)?.toLocalDate()?.toEpochDay()

internal data class LinkQuickContext(
    val sourceRoles: Set<String>,
    val sourceArtists: Set<String>,
    val sourceHasSelfMade: Boolean,
    val sourceDays: Set<Long>,
    val refSheetIds: Set<String>,
) {
    fun isSameRole(art: Art): Boolean =
        sourceRoles.isNotEmpty() && art.roleIds.any { it in sourceRoles }

    fun isSameArtist(art: Art): Boolean =
        (sourceArtists.isNotEmpty() && art.allArtistIds.any { it in sourceArtists }) ||
            (sourceHasSelfMade && art.selfMade)

    fun isSameDay(day: Long?): Boolean =
        day != null && day in sourceDays

    fun isWithin3Days(day: Long?): Boolean =
        day != null && sourceDays.any { kotlin.math.abs(it - day) <= 3L }

    fun matches(art: Art, scope: LinkQuickScope, day: Long? = artEpochDay(art.receivedAt)): Boolean {
        if (scope.sameRoleOnly && !isSameRole(art)) return false
        if (scope.sameArtistOnly && !isSameArtist(art)) return false
        when (scope.dateScope) {
            LinkDateScope.None -> Unit
            LinkDateScope.SameDay -> if (!isSameDay(day)) return false
            LinkDateScope.Within3Days -> if (!isWithin3Days(day)) return false
        }
        if (scope.refOnly && art.id !in refSheetIds) return false
        return true
    }

    companion object {
        fun from(sourceArts: List<Art>, refSheetIds: Set<String>): LinkQuickContext = LinkQuickContext(
            sourceRoles = sourceArts.flatMapTo(HashSet()) { it.roleIds },
            sourceArtists = sourceArts.flatMapTo(HashSet()) { it.allArtistIds },
            sourceHasSelfMade = sourceArts.any { it.selfMade },
            sourceDays = sourceArts.mapNotNullTo(HashSet()) { artEpochDay(it.receivedAt) },
            refSheetIds = refSheetIds,
        )
    }
}

/**
 * 全屏「两步式关联选择器」：
 * - 第一步（纯粹选图）：紧凑搜索框 + 单行下拉筛选栏（类型 / 快捷范围：同角色·同画师·同日·前后3天·设定图 / 筛选）+ 全屏 3 列多选网格；
 * - 第二步（弹窗定身份）：点「下一步 (N)」弹出 [LinkRelationDialog]，并排预览左右缩略图角标并一键套用成对预设，
 *   彻底解决顶栏拥挤与收起后漏填标签的问题，且所有关联统一强制双向写入。
 */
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
    /**
     * [targetIds] 为所选目标槽位 id；
     * [labelForTargets] 为目标槽位在源槽位眼里的身份（写入 `source.links`）；
     * [labelForSources] 为源槽位在目标槽位眼里的身份（写入 `target.links`）。
     */
    onConfirm: (targetIds: List<String>, labelForTargets: String, labelForSources: String) -> Unit,
) {
    var showRelationStep by remember { mutableStateOf(false) }
    BackHandler {
        if (showRelationStep) showRelationStep = false else onClose()
    }
    val ctx = LocalContext.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val sourceIds = remember(sourceArts) { sourceArts.mapTo(HashSet()) { it.id } }

    // 已与当前源条目建立关联的条目（单条模式时标出薄荷绿「已关联」对勾）
    val existingLinkedIds = remember(sourceArts, allArts) {
        if (sourceArts.size == 1) {
            val sid = sourceArts.first().id
            val out = sourceArts.first().links.mapTo(HashSet()) { it.targetId }
            allArts.forEach { a ->
                if (a.links.any { it.targetId == sid }) out += a.id
            }
            out
        } else emptySet()
    }

    var pickerFilter by remember { mutableStateOf(Filter(kind = KindFilter.All)) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var quickScope by remember { mutableStateOf(LinkQuickScope()) }
    val drag = rememberDragSelectState<Art>(compareSelector = { it.id })
    val pickedArts = drag.selected
    val pickedIds = remember(pickedArts) { pickedArts.mapTo(HashSet()) { it.id } }

    val query = pickerFilter.query
    val kindTab = pickerFilter.kind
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
    val refSheetIds = remember(allArts) {
        val refLabels = setOf("设定图", "公式立绘", "服设")
        val set = HashSet<String>()
        allArts.forEach { a ->
            a.links.forEach { l -> if (l.label in refLabels) set.add(l.targetId) }
        }
        set
    }
    val quickCtx = remember(sourceArts, refSheetIds) { LinkQuickContext.from(sourceArts, refSheetIds) }
    val dayById = remember(poolWithoutSelf) {
        poolWithoutSelf.associate { it.id to artEpochDay(it.receivedAt) }
    }
    val sameRoleCount = remember(poolWithoutSelf, quickCtx) {
        if (quickCtx.sourceRoles.isEmpty()) 0 else poolWithoutSelf.count { quickCtx.isSameRole(it) }
    }
    val sameArtistCount = remember(poolWithoutSelf, quickCtx) {
        if (quickCtx.sourceArtists.isEmpty() && !quickCtx.sourceHasSelfMade) 0
        else poolWithoutSelf.count { quickCtx.isSameArtist(it) }
    }
    val sameDayCount = remember(poolWithoutSelf, quickCtx, dayById) {
        if (quickCtx.sourceDays.isEmpty()) 0
        else poolWithoutSelf.count { quickCtx.isSameDay(dayById[it.id]) }
    }
    val within3DaysCount = remember(poolWithoutSelf, quickCtx, dayById) {
        if (quickCtx.sourceDays.isEmpty()) 0
        else poolWithoutSelf.count { quickCtx.isWithin3Days(dayById[it.id]) }
    }
    val refSheetCount = remember(poolWithoutSelf, refSheetIds) {
        if (refSheetIds.isEmpty()) 0 else poolWithoutSelf.count { it.id in refSheetIds }
    }

    val candidates = remember(poolWithoutSelf, pickerFilter, names, tax, tags, folders, quickScope, quickCtx, dayById) {
        val base = pickerFilter.apply(poolWithoutSelf, names, tax, tagBook = tags, gapScope = pickerFilter.gapKind(folders))
        if (!quickScope.active) base
        else base.filter { a -> quickCtx.matches(a, quickScope, dayById[a.id]) }
    }

    val gridState = drag.gridState
    var initialLocated by remember { mutableStateOf(false) }
    LaunchedEffect(candidates, pickerFilter, quickScope) {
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
    val canNext = pickedArts.isNotEmpty()

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .pointerInput(Unit) { detectTapGestures {} }
            .imePadding(),
    ) {
        // 顶栏：关闭 + 标题 + 全选 + 下一步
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
                if (sourceArts.size > 1) "批量关联 · 源 ${sourceArts.size} 件" else "选择关联目标",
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
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        if (allCandidatesPicked) "取消全选" else "全选",
                        style = T.micro,
                        color = if (allCandidatesPicked) Accent else OnMid,
                    )
                }
                Spacer(Modifier.width(6.dp))
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (canNext) Accent else CHigh)
                    .clickable(enabled = canNext) { showRelationStep = true }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(
                    if (canNext) "下一步 (${pickedArts.size})" else "下一步",
                    style = T.label,
                    color = if (canNext) OnAccent else Muted,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // 紧凑搜索框
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(CardBg)
                .border(1.dp, Outline, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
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
                    modifier = Modifier
                        .clickable { pickerFilter = pickerFilter.copy(query = "") }
                        .padding(horizontal = 4.dp),
                )
            }
        }

        // 统一单行下拉筛选栏（沿用新版关系网 RoleSelector 规范，去掉横滑胶囊堆叠）
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoleSelector(
                title = kindTab.label,
                modifier = Modifier.weight(1f),
                active = kindTab != KindFilter.All,
                description = "类型筛选，${kindTab.label}",
            ) {
                KindFilter.entries.map { kf ->
                    RoleOption(kf.label, selected = kindTab == kf) {
                        pickerFilter = pickerFilter.copy(kind = kf)
                    }
                }
            }
            val hasAnyQuickOption = sameRoleCount > 0 || sameArtistCount > 0 ||
                sameDayCount > 0 || within3DaysCount > 0 || refSheetCount > 0 || quickScope.active
            if (hasAnyQuickOption) {
                GraphDivider()
                val quickTitle = quickScope.selectorTitle()
                val quickDesc = if (!quickScope.active) "快捷范围"
                else "快捷范围，${quickScope.activeLabels.joinToString("、")}"
                RoleSelector(
                    title = quickTitle,
                    modifier = Modifier.weight(1f),
                    active = quickScope.active,
                    description = quickDesc,
                ) {
                    buildList {
                        if (sameRoleCount > 0 || quickScope.sameRoleOnly) {
                            add(RoleOption("同角色", selected = quickScope.sameRoleOnly, detail = "$sameRoleCount") {
                                quickScope = quickScope.copy(sameRoleOnly = !quickScope.sameRoleOnly)
                            })
                        }
                        if (sameArtistCount > 0 || quickScope.sameArtistOnly) {
                            add(RoleOption("同画师", selected = quickScope.sameArtistOnly, detail = "$sameArtistCount") {
                                quickScope = quickScope.copy(sameArtistOnly = !quickScope.sameArtistOnly)
                            })
                        }
                        if (sameDayCount > 0 || quickScope.dateScope == LinkDateScope.SameDay) {
                            add(RoleOption("同日", selected = quickScope.dateScope == LinkDateScope.SameDay, detail = "$sameDayCount") {
                                quickScope = quickScope.copy(
                                    dateScope = if (quickScope.dateScope == LinkDateScope.SameDay) LinkDateScope.None
                                    else LinkDateScope.SameDay,
                                )
                            })
                        }
                        if (within3DaysCount > 0 || quickScope.dateScope == LinkDateScope.Within3Days) {
                            add(RoleOption("前后3天", selected = quickScope.dateScope == LinkDateScope.Within3Days, detail = "$within3DaysCount") {
                                quickScope = quickScope.copy(
                                    dateScope = if (quickScope.dateScope == LinkDateScope.Within3Days) LinkDateScope.None
                                    else LinkDateScope.Within3Days,
                                )
                            })
                        }
                        if (refSheetCount > 0 || quickScope.refOnly) {
                            add(RoleOption("设定图", selected = quickScope.refOnly, detail = "$refSheetCount") {
                                quickScope = quickScope.copy(refOnly = !quickScope.refOnly)
                            })
                        }
                        if (quickScope.active) {
                            add(RoleOption("清空快捷范围") {
                                quickScope = LinkQuickScope()
                            })
                        }
                    }
                }
            }
            GraphDivider()
            RelationAction(
                text = if (extraFilterCount > 0) "筛选 · $extraFilterCount" else "筛选",
                modifier = Modifier.weight(1f),
                tint = if (extraFilterCount > 0) Accent else OnMid,
            ) { showFilterSheet = true }
        }

        HairLine(color = OutlineSoft)

        // 全屏 3 列候选网格
        if (candidates.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                EmptyState(
                    title = "没有匹配的条目",
                    sub = if (quickScope.active) "当前已启用「${quickScope.activeLabels.joinToString(" / ")}」，试试放宽快捷范围或换个关键词"
                    else "试试换个关键词或切换「全部 / 稿件 / 非稿件」",
                    action = if (quickScope.active) "清空快捷范围" else null,
                    onAction = if (quickScope.active) { { quickScope = LinkQuickScope() } } else null,
                )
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
                        val already = a.id in existingLinkedIds
                        val isSameRole = quickCtx.isSameRole(a)
                        val isSameArtist = quickCtx.isSameArtist(a)
                        val pv = a.primary
                        val badge = when {
                            a.kind == ArtKind.NonArt -> folders.byId(a.folderId)?.name ?: "非稿件"
                            !quickScope.sameRoleOnly && isSameRole -> "同角色"
                            !quickScope.sameArtistOnly && isSameArtist -> "同画师"
                            else -> null
                        }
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
                                        color = if (badge == "同角色" || badge == "同画师") Amber else Paper,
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

        // 底部已选队列 + 下一步按钮（方便单手大拇指直接点进标签设置）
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
                    Text("已选 ${pickedArts.size} 件", style = T.label, color = Paper, fontWeight = FontWeight.Medium)
                    Text("下一步设关系标签", style = T.micro, color = Muted, maxLines = 1)
                }
                Spacer(Modifier.width(10.dp))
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
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Accent)
                        .clickable { showRelationStep = true }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    Text("设标签 ›", style = T.label, color = OnAccent, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showRelationStep && pickedArts.isNotEmpty()) {
        val (initLeft, initRight) = remember(sourceArts, pickedArts, folders) {
            inferCreateInitialLabels(sourceArts, pickedArts, folders)
        }
        LinkRelationDialog(
            sourceArts = sourceArts,
            targetArts = pickedArts,
            lib = lib,
            allArts = allArts,
            folders = folders,
            initialLeftLabel = initLeft,
            initialRightLabel = initRight,
            title = "设置双向关联标签",
            confirmText = "建立关联",
            dismissText = "返回选图",
            onDismiss = { showRelationStep = false },
            onConfirm = { leftLabelForSources, rightLabelForTargets ->
                showRelationStep = false
                onConfirm(
                    pickedArts.map { it.id },
                    rightLabelForTargets,
                    leftLabelForSources,
                )
            },
        )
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
 * 查看当前条目的全部双向关联条目，支持按类型与关系标签筛选、3 列网格浏览、长按或点角标修改成对标签、点 × 双向解除。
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
    val index = rememberArtworkIndex(allArts)
    val allById = index.byId
    var editingLabelTarget by remember(anchorArt.id) { mutableStateOf<ResolvedLink?>(null) }
    var pendingUnlink by remember(anchorArt.id) { mutableStateOf<ResolvedLink?>(null) }

    val outgoing = remember(anchorArt, allById) {
        anchorArt.links.mapNotNull { l ->
            allById[l.targetId]?.let { ResolvedLink(it, l.label, outgoing = true) }
        }
    }
    val backlinks = index.backlinks[anchorArt.id].orEmpty()
    val mergedLinks = remember(outgoing, backlinks, folders) {
        mergeResolvedLinks(outgoing, backlinks, folders)
    }

    var kindTab by remember(anchorArt.id) { mutableStateOf(KindFilter.All) }
    var sortMode by remember(anchorArt.id) { mutableIntStateOf(0) }
    var selectedLabel by remember(anchorArt.id) { mutableStateOf<String?>(null) }

    val kindFiltered = remember(mergedLinks, kindTab) {
        when (kindTab) {
            KindFilter.All -> mergedLinks
            KindFilter.Artwork -> mergedLinks.filter { it.art.kind == ArtKind.Artwork }
            KindFilter.Showcase -> mergedLinks.filter { it.art.kind == ArtKind.Artwork || it.art.starred }
            KindFilter.NonArt -> mergedLinks.filter { it.art.kind == ArtKind.NonArt }
        }
    }
    val labelCounts = remember(kindFiltered) {
        kindFiltered.groupingBy { it.label.ifBlank { "普通关联" } }.eachCount()
            .entries.sortedByDescending { it.value }
            .map { it.key to it.value }
    }
    val shown = remember(kindFiltered, selectedLabel, sortMode, names) {
        val base = selectedLabel?.let { lbl ->
            kindFiltered.filter { it.label.ifBlank { "普通关联" } == lbl }
        } ?: kindFiltered
        when (sortMode) {
            1 -> base.sortedBy { Dates.sortKey(it.art.receivedAt) }
            2 -> base.sortedWith(
                compareBy<ResolvedLink> { names.artistsText(it.art).ifBlank { "\uFFFF" } }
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
                    "$kindTag · 共 ${mergedLinks.size} 条关联 · 稿件 $artworkCount",
                    style = T.micro,
                    color = Muted,
                )
            }
        }

        // 统一单行三栏下拉控制条（收拢原两排胶囊 + 关系标签横滑）
        val sortLabel = when (sortMode) {
            1 -> "最早"
            2 -> "画师"
            else -> "最新"
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoleSelector(
                title = kindTab.label,
                modifier = Modifier.weight(1f),
                active = kindTab != KindFilter.All,
                description = "类型筛选，${kindTab.label}",
            ) {
                KindFilter.entries.map { kf ->
                    RoleOption(kf.label, selected = kindTab == kf) {
                        kindTab = kf
                        selectedLabel = null
                    }
                }
            }
            if (labelCounts.isNotEmpty()) {
                GraphDivider()
                RoleSelector(
                    title = selectedLabel ?: "全部关系",
                    modifier = Modifier.weight(1f),
                    active = selectedLabel != null,
                    description = "关系筛选，${selectedLabel ?: "全部关系"}",
                ) {
                    listOf(RoleOption("全部关系", selected = selectedLabel == null) { selectedLabel = null }) +
                        labelCounts.map { (lbl, cnt) ->
                            RoleOption(lbl, selected = selectedLabel == lbl, detail = "$cnt") {
                                selectedLabel = if (selectedLabel == lbl) null else lbl
                            }
                        }
                }
            }
            GraphDivider()
            RoleSelector(
                title = "排序·$sortLabel",
                modifier = Modifier.weight(1f),
                active = sortMode != 0,
                description = "排序方式，$sortLabel",
            ) {
                listOf(0 to "最新", 1 to "最早", 2 to "画师").map { (mode, lbl) ->
                    RoleOption(lbl, selected = sortMode == mode) { sortMode = mode }
                }
            }
        }
        HairLine(color = OutlineSoft)

        if (shown.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                EmptyState(
                    title = "暂无关联条目",
                    sub = "点右上角「＋关联」把草稿、设定图、制品、捏人或表格连起来",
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
        val (initLeft, initRight) = remember(anchorArt, link, folders) {
            resolveEditInitialLabels(anchorArt, link, folders)
        }
        LinkRelationDialog(
            sourceArts = listOf(anchorArt),
            targetArts = listOf(link.art),
            lib = lib,
            allArts = allArts,
            folders = folders,
            initialLeftLabel = initLeft,
            initialRightLabel = initRight,
            title = "修改关联标签",
            confirmText = "保存",
            onDismiss = { editingLabelTarget = null },
            onConfirm = { leftLabelForAnchor, rightLabelForOther ->
                editingLabelTarget = null
                onEditLink(anchorArt.id, link.art.id, rightLabelForOther, false, leftLabelForAnchor)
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

/** 取消关联二次确认弹窗（详情页与关联视图共用，双向一并解除） */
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
        title = { Text("解除双向关联？", style = T.titleSm, color = Paper) },
        text = {
            val fromName = fromArt.title.ifBlank { "未命名" }
            val toName = toArt.title.ifBlank { "未命名" }
            val msg = if (label.isNotBlank()) {
                "确定解除「$fromName」与「$toName」（$label）之间的双向关联吗？此操作可从操作历史撤销。"
            } else {
                "确定解除「$fromName」与「$toName」之间的双向关联吗？此操作可从操作历史撤销。"
            }
            Text(
                msg,
                style = T.bodySm,
                color = OnMid,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("解除关联", style = T.body, color = Warn)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("保留", style = T.body, color = Muted)
            }
        },
    )
}

/**
 * 并排双缩略图 + 实时角标预览 + 成对关系预设弹窗（新建关联 / 批量关联第二步 / 修改已有标签 三处共用）。
 *
 * 所见即所得：
 * - 左卡片是 [sourceArts]（本稿 / 已选源），其角标与下方输入框为 [leftLabel]（即对方页面看左图显示的角标）；
 * - 右卡片是 [targetArts]（关联目标），其角标与下方输入框为 [rightLabel]（即左图页面看右图显示的角标）；
 * - 点成对预设胶囊一键同时填好两边；再点一次非对称预设或中间「⇄ 互换」一键对调左右身份。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinkRelationDialog(
    sourceArts: List<Art>,
    targetArts: List<Art>,
    lib: Library,
    allArts: List<Art>,
    folders: FolderBook? = null,
    initialLeftLabel: String = "",
    initialRightLabel: String = "",
    title: String = "设置双向关联标签",
    confirmText: String = "建立关联",
    dismissText: String = "取消",
    onDismiss: () -> Unit,
    onConfirm: (leftLabelForSources: String, rightLabelForTargets: String) -> Unit,
) {
    if (sourceArts.isEmpty() || targetArts.isEmpty()) return
    val ctx = LocalContext.current
    val firstLeft = sourceArts.first()
    val firstRight = targetArts.first()

    val leftKind = remember(sourceArts) {
        if (sourceArts.all { it.kind == ArtKind.NonArt }) ArtKind.NonArt else ArtKind.Artwork
    }
    val rightKind = remember(targetArts) {
        if (targetArts.all { it.kind == ArtKind.NonArt }) ArtKind.NonArt else ArtKind.Artwork
    }

    var leftLabel by remember(firstLeft.id, firstRight.id, initialLeftLabel) {
        mutableStateOf(initialLeftLabel)
    }
    var rightLabel by remember(firstLeft.id, firstRight.id, initialRightLabel) {
        mutableStateOf(initialRightLabel)
    }
    var presetMenuOpen by remember { mutableStateOf(false) }

    val pairPresets = remember(leftKind, rightKind) { linkPairPresets(leftKind, rightKind) }
    val topSingleWords = remember(leftKind, rightKind, allArts) {
        val builtins = singleSideLinkLabels(targetKind = leftKind, viewerKind = rightKind)
        builtins + customLinkLabelPool(allArts, builtins.toSet())
    }
    val bottomSingleWords = remember(leftKind, rightKind, allArts) {
        val builtins = singleSideLinkLabels(targetKind = rightKind, viewerKind = leftKind)
        builtins + customLinkLabelPool(allArts, builtins.toSet())
    }

    val leftTitle = if (sourceArts.size == 1) firstLeft.title.ifBlank { "未命名" } else "当前已选 ${sourceArts.size} 件"
    val rightTitle = if (targetArts.size == 1) firstRight.title.ifBlank { "未命名" } else "所选目标 ${targetArts.size} 件"
    val leftKindText = if (sourceArts.size == 1 && firstLeft.kind == ArtKind.NonArt) {
        folders?.byId(firstLeft.folderId)?.name ?: "非稿件"
    } else if (leftKind == ArtKind.NonArt) "非稿件" else "稿件"
    val rightKindText = if (targetArts.size == 1 && firstRight.kind == ArtKind.NonArt) {
        folders?.byId(firstRight.folderId)?.name ?: "非稿件"
    } else if (rightKind == ArtKind.NonArt) "非稿件" else "稿件"

    val lTrim = leftLabel.trim()
    val rTrim = rightLabel.trim()
    val matchedPresetLabel = remember(lTrim, rTrim, pairPresets) {
        when {
            lTrim.isEmpty() && rTrim.isEmpty() -> "无标签（双向普通关联）"
            else -> pairPresets.firstOrNull { p ->
                (lTrim == p.leftLabel && rTrim == p.rightLabel) ||
                    (!p.isSymmetric && lTrim == p.rightLabel && rTrim == p.leftLabel)
            }?.let { p ->
                if (!p.isSymmetric && lTrim == p.rightLabel && rTrim == p.leftLabel) {
                    "${p.rightLabel} ⇄ ${p.leftLabel}"
                } else p.chipText
            } ?: "自定义"
        }
    }

    val summaryText = when {
        lTrim.isEmpty() && rTrim.isEmpty() -> "双向普通关联 · 不挂文字角标，可互相跳转"
        lTrim == rTrim -> "双向对等关联 · 双方角标均显示「$rTrim」"
        else -> "上挂「${lTrim.ifEmpty { "无" }}」 · 下挂「${rTrim.ifEmpty { "无" }}」"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text(title, style = T.titleSm, color = Paper) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 上下行关联卡片：窄屏下标题与输入框均保持宽敞不截断
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Ink)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(16.dp)),
                ) {
                    LinkSideRowCard(
                        art = firstLeft,
                        count = sourceArts.size,
                        titleText = leftTitle,
                        subText = leftKindText,
                        inputValue = leftLabel,
                        placeholder = "身份标签（可空）",
                        wordOptions = topSingleWords,
                        lib = lib,
                        ctx = ctx,
                        onLabelChange = { leftLabel = it.take(16) },
                    )

                    // 中间连接栏：一句话关系预览 + 一键上下互换
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(CHigh.copy(alpha = 0.55f))
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            summaryText,
                            style = T.micro,
                            color = Accent,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "⇅ 互换",
                            style = T.micro,
                            color = OnMid,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(CardBg)
                                .border(0.8.dp, Outline, RoundedCornerShape(8.dp))
                                .clickable {
                                    val tmp = leftLabel
                                    leftLabel = rightLabel
                                    rightLabel = tmp
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }

                    LinkSideRowCard(
                        art = firstRight,
                        count = targetArts.size,
                        titleText = rightTitle,
                        subText = rightKindText,
                        inputValue = rightLabel,
                        placeholder = "身份标签（可空）",
                        wordOptions = bottomSingleWords,
                        lib = lib,
                        ctx = ctx,
                        onLabelChange = { rightLabel = it.take(16) },
                    )
                }

                // 成对快捷预设：改为清爽单行下拉选择，不再铺满大片胶囊
                Box(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Ink)
                            .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
                            .clickable { presetMenuOpen = true }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("成对预设", style = T.label, color = Paper, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.weight(1f))
                        Text(
                            matchedPresetLabel,
                            style = T.micro,
                            color = if (lTrim.isNotEmpty() || rTrim.isNotEmpty()) Accent else Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text("▾", style = T.micro, color = Muted)
                    }
                    AppDropdownMenu(
                        expanded = presetMenuOpen,
                        onDismissRequest = { presetMenuOpen = false },
                        maxHeight = 320.dp,
                    ) {
                        AppDropdownMenuItem(
                            text = {
                                Text(
                                    "无标签（双向普通关联）",
                                    style = T.bodySm,
                                    color = if (lTrim.isEmpty() && rTrim.isEmpty()) Accent else Paper,
                                    fontWeight = if (lTrim.isEmpty() && rTrim.isEmpty()) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            onClick = {
                                leftLabel = ""
                                rightLabel = ""
                                presetMenuOpen = false
                            },
                        )
                        HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), color = OutlineSoft)
                        pairPresets.forEach { preset ->
                            val exact = lTrim == preset.leftLabel && rTrim == preset.rightLabel
                            val flipped = !preset.isSymmetric && lTrim == preset.rightLabel && rTrim == preset.leftLabel
                            val sel = exact || flipped
                            AppDropdownMenuItem(
                                text = {
                                    Text(
                                        preset.chipText,
                                        style = T.bodySm,
                                        color = if (sel) Accent else Paper,
                                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                },
                                onClick = {
                                    leftLabel = preset.leftLabel
                                    rightLabel = preset.rightLabel
                                    presetMenuOpen = false
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(leftLabel.trim(), rightLabel.trim()) },
            ) {
                Text(confirmText, style = T.body, color = Accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(dismissText, style = T.body, color = Muted)
            }
        },
    )
}

@Composable
private fun LinkSideRowCard(
    art: Art,
    count: Int,
    titleText: String,
    subText: String,
    inputValue: String,
    placeholder: String,
    wordOptions: List<String>,
    lib: Library,
    ctx: android.content.Context,
    onLabelChange: (String) -> Unit,
) {
    val badgeLabel = inputValue.trim()
    var wordMenuOpen by remember { mutableStateOf(false) }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(width = 48.dp, height = 60.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(CHigh)
                .border(0.8.dp, Outline, RoundedCornerShape(9.dp)),
        ) {
            art.primary?.let { pv ->
                AsyncImage(
                    model = ImageRequest.Builder(ctx).data(lib.thumb(pv)).size(220).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (badgeLabel.isNotEmpty()) {
                Text(
                    badgeLabel,
                    style = T.micro,
                    color = Accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(3.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (ThemeState.palette.isDark) Ink60 else CardBg.copy(alpha = 0.94f))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
            if (count > 1) {
                Text(
                    "${count}件",
                    style = T.micro,
                    color = Paper,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Ink60)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    titleText,
                    style = T.label,
                    color = Paper,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    subText,
                    style = T.micro,
                    color = Muted,
                    maxLines = 1,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(CardBg)
                        .border(1.dp, if (badgeLabel.isNotEmpty()) AccentC2 else Outline, RoundedCornerShape(9.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (inputValue.isEmpty()) {
                        Text(placeholder, style = T.micro, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    BasicTextField(
                        value = inputValue,
                        onValueChange = onLabelChange,
                        singleLine = true,
                        textStyle = T.bodySm.copy(color = Paper, fontWeight = FontWeight.Medium),
                        cursorBrush = SolidColor(Accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (wordOptions.isNotEmpty()) {
                    Box {
                        Text(
                            "选词 ▾",
                            style = T.micro,
                            color = OnMid,
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(CardBg)
                                .border(1.dp, Outline, RoundedCornerShape(9.dp))
                                .clickable { wordMenuOpen = true }
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                        )
                        AppDropdownMenu(
                            expanded = wordMenuOpen,
                            onDismissRequest = { wordMenuOpen = false },
                            maxHeight = 280.dp,
                        ) {
                            if (badgeLabel.isNotEmpty()) {
                                AppDropdownMenuItem(
                                    text = { Text("清空标签", style = T.bodySm, color = Muted) },
                                    onClick = {
                                        onLabelChange("")
                                        wordMenuOpen = false
                                    },
                                )
                                HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), color = OutlineSoft)
                            }
                            wordOptions.forEach { tag ->
                                val sel = badgeLabel == tag
                                AppDropdownMenuItem(
                                    text = {
                                        Text(
                                            tag,
                                            style = T.bodySm,
                                            color = if (sel) Accent else Paper,
                                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                        )
                                    },
                                    onClick = {
                                        onLabelChange(tag)
                                        wordMenuOpen = false
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
