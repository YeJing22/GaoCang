package com.yejing.artvault.browse

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yejing.artvault.Accent
import com.yejing.artvault.AccentC
import com.yejing.artvault.AccentC2
import com.yejing.artvault.AppSpringSegmentBar
import com.yejing.artvault.Art
import com.yejing.artvault.ArtKind
import com.yejing.artvault.ArtistBook
import com.yejing.artvault.ArtistPickerDialog
import com.yejing.artvault.CHigh
import com.yejing.artvault.CardBg
import com.yejing.artvault.Field
import com.yejing.artvault.Filter
import com.yejing.artvault.FilterPreset
import com.yejing.artvault.FilterPresetBook
import com.yejing.artvault.FilterPresets
import com.yejing.artvault.FolderBook
import com.yejing.artvault.Ink
import com.yejing.artvault.KindFilter
import com.yejing.artvault.Mint
import com.yejing.artvault.MintC
import com.yejing.artvault.Muted
import com.yejing.artvault.OnAccent
import com.yejing.artvault.OnMid
import com.yejing.artvault.OptionRow
import com.yejing.artvault.Outline
import com.yejing.artvault.OutlineSoft
import com.yejing.artvault.Paper
import com.yejing.artvault.Paper70
import com.yejing.artvault.Prefs
import com.yejing.artvault.Role
import com.yejing.artvault.RoleMode
import com.yejing.artvault.SELF_MADE_ARTIST
import com.yejing.artvault.Space
import com.yejing.artvault.T
import com.yejing.artvault.TagBook
import com.yejing.artvault.Taxonomy
import com.yejing.artvault.UNSORTED_FOLDER
import com.yejing.artvault.VaultNames
import com.yejing.artvault.Warn
import com.yejing.artvault.WarnC
import com.yejing.artvault.artistPool
import com.yejing.artvault.load
import com.yejing.artvault.roleGroups
import com.yejing.artvault.save
import com.yejing.artvault.tagPool
import com.yejing.artvault.toast
import com.yejing.artvault.ui.component.DateTimeDialog
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.PrimaryButton
import com.yejing.artvault.ui.component.RoundIconButton
import kotlinx.coroutines.launch
import java.io.File

/** 多选维度的包含/排除互斥切换（角色、标签）。 */
internal fun toggleIncludeExclude(
    id: String,
    includeMode: Boolean,
    included: Set<String>,
    excluded: Set<String>,
): Pair<Set<String>, Set<String>> = if (includeMode) {
    if (id in included) (included - id) to excluded
    else (included + id) to (excluded - id)
} else {
    if (id in excluded) included to (excluded - id)
    else (included - id) to (excluded + id)
}

/** 单选包含 + 多选排除维度的互斥切换（归档文件夹）。 */
internal fun toggleFolderIncludeExclude(
    id: String,
    includeMode: Boolean,
    included: String?,
    excluded: Set<String>,
): Pair<String?, Set<String>> = if (includeMode) {
    if (included == id) null to excluded
    else id to (excluded - id)
} else {
    if (id in excluded) included to (excluded - id)
    else (if (included == id) null else included) to (excluded + id)
}

/**
 * 全屏四页筛选界面（顶部采用分类页同款 42dp 撑满宽度的圆角弹性分段控件）：
 * - 基础：预设、类型、星标开关、待整理、归档弹窗、画师弹窗、价格、日期、关键词
 * - 角色：世界观下拉、包含/排除模式、同框/任一、全宽白底分组卡片（内嵌互斥徽标、零跳动）
 * - 标签：包含/排除模式、宣纸底分组眉题 + 纯白圆角卡片标签列表（支持整组含/排、零跳动）
 * - 高级：直接内嵌 [AdvancedFilterScreen]，免跳转次级页
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FilterSheet(
    arts: List<Art>,
    tax: Taxonomy,
    names: VaultNames,
    tags: TagBook,
    folders: FolderBook,
    prefs: Prefs,
    init: Filter,
    root: File? = null,
    artists: ArtistBook? = null,
    lockFolder: Boolean = false,
    lockedKind: KindFilter? = null,
    hideKind: Boolean = false,
    countMatches: ((Filter) -> Int)? = null,
    transientScope: Boolean = false,
    onApply: (Filter) -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    val presetBook = remember(root) {
        FilterPresetBook.load(root, legacyPresets = FilterPresets.load(prefs), readOnly = root == null)
    }
    val presets = remember(presetBook) { presetBook.all.toMutableStateList() }
    var showPresetsDialog by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    var presetMenuTarget by remember { mutableStateOf<FilterPreset?>(null) }
    var renamingPreset by remember { mutableStateOf<FilterPreset?>(null) }
    var renamePresetInput by remember { mutableStateOf("") }
    var ruleGroups by remember { mutableStateOf(init.ruleGroups) }

    var worldId by remember { mutableStateOf(init.worldId) }
    var artistId by remember { mutableStateOf(init.artistId) }
    var showArtistPicker by remember { mutableStateOf(false) }
    var folderId by remember { mutableStateOf(init.folderId) }
    var excludedFolderIds by remember { mutableStateOf(init.excludedFolderIds) }
    var showFolderPicker by remember { mutableStateOf(false) }
    var folderIncludeMode by remember { mutableStateOf(true) }
    var roleIds by remember { mutableStateOf(init.roleIds) }
    var excludedRoleIds by remember { mutableStateOf(init.excludedRoleIds) }
    var roleIncludeMode by remember { mutableStateOf(true) }
    var roleMode by remember { mutableStateOf(init.roleMode) }
    // 叫 selTags：tags 是 TagBook 参数名，别遮住它
    var selTags by remember { mutableStateOf(init.tags) }
    var excludedTags by remember { mutableStateOf(init.excludedTags) }
    var tagIncludeMode by remember { mutableStateOf(true) }
    var collapsedTagGroups by remember { mutableStateOf<Set<String>>(emptySet()) }
    var groupActionTarget by remember { mutableStateOf<Pair<String, List<String>>?>(null) }
    var query by remember { mutableStateOf(init.query) }
    var gaps by remember { mutableStateOf(init.gaps) }
    var showGapPicker by remember { mutableStateOf(false) }
    var priceMin by remember { mutableStateOf(init.priceMin?.toString() ?: "") }
    var priceMax by remember { mutableStateOf(init.priceMax?.toString() ?: "") }
    var dateFrom by remember { mutableStateOf(init.dateFrom ?: "") }
    var dateTo by remember { mutableStateOf(init.dateTo ?: "") }
    /** 0 = 未打开，1 = 选起始日期，2 = 选截止日期 */
    var pickingRangeDate by remember { mutableStateOf(0) }
    var starredOnly by remember { mutableStateOf(init.starredOnly) }
    var kind by remember { mutableStateOf(lockedKind ?: init.kind) }

    val effectiveKind = lockedKind ?: kind
    val kindScoped = remember(arts, effectiveKind) {
        when (effectiveKind) {
            KindFilter.Artwork -> arts.filter { it.kind == ArtKind.Artwork }
            KindFilter.NonArt -> arts.filter { it.kind == ArtKind.NonArt }
            KindFilter.All -> arts
        }
    }
    val tags0 = remember(kindScoped, tags) { tagPool(kindScoped, tags) }
    val groupedTags0 = remember(tags0, tags.groups, tags.all) {
        if (tags.groups.isEmpty()) {
            null
        } else {
            val gidByName = tags.all.associate { it.name to it.groupId }
            val byGroup = LinkedHashMap<String, MutableList<Pair<String, Int>>>()
            tags.groups.forEach { g -> byGroup[g.id] = ArrayList() }
            val ungrouped = ArrayList<Pair<String, Int>>()
            tags0.forEach { pair ->
                val gid = gidByName[pair.first]
                val bucket = if (gid != null) byGroup[gid] else null
                if (bucket != null) bucket.add(pair) else ungrouped.add(pair)
            }
            buildList<Triple<String, String, List<Pair<String, Int>>>> {
                tags.groups.forEach { g ->
                    val items = byGroup[g.id].orEmpty()
                    if (items.isNotEmpty()) add(Triple(g.id, g.name, items))
                }
                if (ungrouped.isNotEmpty()) add(Triple("__ungrouped__", "未分组", ungrouped))
            }
        }
    }
    val artistPool0 = remember(kindScoped, artists) {
        if (artists != null) artistPool(kindScoped, artists) else emptyList()
    }

    fun draft() = Filter(
        worldId = if (lockedKind != null) null else worldId,
        artistId = if (effectiveKind == KindFilter.NonArt) null else artistId,
        folderId = if (lockFolder) init.folderId else folderId,
        excludedFolderIds = if (lockFolder) emptySet() else excludedFolderIds,
        roleIds = if (lockedKind != null) emptySet() else roleIds,
        excludedRoleIds = if (lockedKind != null) emptySet() else excludedRoleIds,
        roleMode = roleMode,
        tags = selTags,
        excludedTags = excludedTags,
        gaps = gaps,
        query = query.trim(),
        priceMin = priceMin.trim().toLongOrNull(),
        priceMax = priceMax.trim().toLongOrNull(),
        dateFrom = dateFrom.trim().ifBlank { null },
        dateTo = dateTo.trim().ifBlank { null },
        starredOnly = starredOnly,
        kind = effectiveKind,
        ruleGroups = ruleGroups,
        sort = init.sort,
    )

    val scopeTotal = kindScoped.size
    val currentDraft = draft()
    val count = remember(
        countMatches, arts, worldId, artistId, folderId, excludedFolderIds,
        roleIds, excludedRoleIds, roleMode, selTags, excludedTags, gaps, query,
        priceMin, priceMax, dateFrom, dateTo, starredOnly, effectiveKind, ruleGroups,
    ) {
        countMatches?.invoke(currentDraft) ?: currentDraft.apply(arts, names, tax, tagBook = tags).size
    }

    val tabs = listOf("基础", "角色", "标签", "高级")
    val pager = rememberPagerState { tabs.size }
    val modified = listOf(
        (lockedKind == null && !hideKind && effectiveKind != KindFilter.Artwork) ||
            starredOnly ||
            gaps.isNotEmpty() ||
            (!lockFolder && (folderId != null || excludedFolderIds.isNotEmpty())) ||
            (effectiveKind != KindFilter.NonArt && artistId != null) ||
            priceMin.isNotBlank() ||
            priceMax.isNotBlank() ||
            dateFrom.isNotBlank() ||
            dateTo.isNotBlank() ||
            query.isNotBlank(),
        lockedKind == null && (worldId != null || roleIds.isNotEmpty() || excludedRoleIds.isNotEmpty()),
        selTags.isNotEmpty() || excludedTags.isNotEmpty(),
        ruleGroups.any { it.rules.isNotEmpty() },
    )

    BackHandler { onDismiss() }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().imePadding()) {
            // ── 顶栏 ──
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIconButton(GI.Close, onClick = onDismiss, background = Color.Transparent)
                Spacer(Modifier.width(Space.xxs))
                Column(Modifier.weight(1f)) {
                    Text("筛选", style = T.titleSm, color = Paper)
                    Text("$count / $scopeTotal 件符合条件", style = T.micro, color = Muted)
                }
                val canSavePreset = currentDraft.condCount > 0 && !transientScope
                Text(
                    "存为预设",
                    style = T.micro,
                    color = if (canSavePreset) Paper70 else Muted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(CardBg)
                        .border(1.dp, Outline, RoundedCornerShape(50))
                        .clickable(enabled = canSavePreset) {
                            presetName = FilterPresets.autoName(currentDraft, tax, tags, folders)
                            showSaveDialog = true
                        }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "重置",
                    style = T.micro,
                    fontWeight = FontWeight.Medium,
                    color = Accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AccentC)
                        .border(1.dp, AccentC2, RoundedCornerShape(50))
                        .clickable {
                            onApply(Filter(kind = lockedKind ?: KindFilter.Artwork, sort = init.sort))
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }

            if (transientScope) {
                Text(
                    "色卡或本批范围仅临时生效，退出该范围后可保存预设",
                    style = T.micro,
                    color = Muted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }

            // ── 分类页同款 42dp 撑满宽度圆角弹性分段控件 ──
            AppSpringSegmentBar(
                labels = tabs,
                selectedIndex = pager.currentPage,
                onSelect = { idx ->
                    focus.clearFocus()
                    scope.launch { pager.animateScrollToPage(idx) }
                },
                dots = modified,
                height = 42.dp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(6.dp))

            HorizontalPager(
                state = pager,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) { page ->
                when (page) {
                    0 -> BasicFilterPage(
                        presetsCount = presets.size,
                        onOpenPresets = { showPresetsDialog = true },
                        showKind = lockedKind == null && !hideKind,
                        kind = kind,
                        onKind = { kind = it },
                        starredOnly = starredOnly,
                        onToggleStarred = { starredOnly = !starredOnly },
                        gaps = gaps,
                        onOpenGaps = { showGapPicker = true },
                        lockFolder = lockFolder,
                        lockedFolderName = folders.byId(init.folderId ?: "")?.name ?: "未分类",
                        folderSummary = buildFolderSummary(folderId, excludedFolderIds, folders),
                        folderActive = folderId != null || excludedFolderIds.isNotEmpty(),
                        folderExcludedOnly = folderId == null && excludedFolderIds.isNotEmpty(),
                        onOpenFolders = { showFolderPicker = true },
                        showArtist = artists != null && effectiveKind != KindFilter.NonArt,
                        artistDisplay = when (artistId) {
                            null -> ""
                            SELF_MADE_ARTIST -> "自制"
                            else -> artists?.byId(artistId!!)?.name ?: names.artist(artistId)
                        },
                        onOpenArtist = { showArtistPicker = true },
                        priceMin = priceMin,
                        priceMax = priceMax,
                        onPriceMin = { priceMin = it.filter(Char::isDigit) },
                        onPriceMax = { priceMax = it.filter(Char::isDigit) },
                        onClearPrice = { priceMin = ""; priceMax = "" },
                        dateFrom = dateFrom,
                        dateTo = dateTo,
                        onPickDateFrom = { pickingRangeDate = 1 },
                        onPickDateTo = { pickingRangeDate = 2 },
                        onClearDateFrom = { dateFrom = "" },
                        onClearDateTo = { dateTo = "" },
                        onClearDates = { dateFrom = ""; dateTo = "" },
                        query = query,
                        onQuery = { query = it },
                    )

                    1 -> if (lockedKind != null) {
                        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.TopStart) {
                            Text("当前系统归档视图不支持按世界观或角色筛选。", style = T.bodySm, color = Muted)
                        }
                    } else {
                        RoleFilterPage(
                            tax = tax,
                            worldId = worldId,
                            onWorld = { next ->
                                worldId = next
                                roleIds = emptySet()
                                excludedRoleIds = emptySet()
                            },
                            includeMode = roleIncludeMode,
                            onIncludeMode = {
                                focus.clearFocus()
                                roleIncludeMode = it
                            },
                            roleIds = roleIds,
                            excludedRoleIds = excludedRoleIds,
                            roleMode = roleMode,
                            onCycleRoleMode = { roleMode = roleMode.next() },
                            onToggleRole = { rid ->
                                val (inc, exc) = toggleIncludeExclude(rid, roleIncludeMode, roleIds, excludedRoleIds)
                                roleIds = inc
                                excludedRoleIds = exc
                            },
                            onClearCurrentMode = {
                                if (roleIncludeMode) roleIds = emptySet() else excludedRoleIds = emptySet()
                            },
                        )
                    }

                    2 -> TagFilterPage(
                        tags0 = tags0,
                        groupedTags0 = groupedTags0,
                        includeMode = tagIncludeMode,
                        onIncludeMode = {
                            focus.clearFocus()
                            tagIncludeMode = it
                        },
                        selTags = selTags,
                        excludedTags = excludedTags,
                        collapsedTagGroups = collapsedTagGroups,
                        onToggleCollapseGroup = { gid ->
                            collapsedTagGroups = if (gid in collapsedTagGroups) collapsedTagGroups - gid else collapsedTagGroups + gid
                        },
                        onToggleAllCollapse = { allKeys, allCollapsed ->
                            collapsedTagGroups = if (allCollapsed) emptySet() else allKeys
                        },
                        onToggleTag = { t ->
                            val (inc, exc) = toggleIncludeExclude(t, tagIncludeMode, selTags, excludedTags)
                            selTags = inc
                            excludedTags = exc
                        },
                        onClearCurrentMode = {
                            if (tagIncludeMode) selTags = emptySet() else excludedTags = emptySet()
                        },
                        onOpenGroupAction = { gname, tagNames -> groupActionTarget = gname to tagNames },
                    )

                    else -> AdvancedFilterScreen(
                        arts = arts,
                        baseFilter = currentDraft,
                        tax = tax,
                        names = names,
                        tags = tags,
                        onApply = { ruleGroups = it },
                        onClose = onDismiss,
                        embedded = true,
                        onGroupsChange = { ruleGroups = it },
                    )
                }
            }

            // ── 底部固定操作栏 ──
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Ink.copy(alpha = 0.96f), Ink)))
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                PrimaryButton("查看 $count 件", onClick = { onApply(draft()) }, enabled = true)
            }
        }
    }

    // ── 归档文件夹弹窗（包含单选 Radio / 排除多选 Checkbox） ──
    if (showFolderPicker && !lockFolder) {
        FolderFilterDialog(
            arts = kindScoped,
            folders = folders,
            folderId = folderId,
            excludedFolderIds = excludedFolderIds,
            includeMode = folderIncludeMode,
            onIncludeMode = { folderIncludeMode = it },
            onToggleFolder = { fid ->
                val (inc, exc) = toggleFolderIncludeExclude(fid, folderIncludeMode, folderId, excludedFolderIds)
                folderId = inc
                excludedFolderIds = exc
            },
            onClearAll = {
                folderId = null
                excludedFolderIds = emptySet()
            },
            onDismiss = { showFolderPicker = false },
        )
    }

    // ── 待整理多选弹窗（复用 GapPicker） ──
    if (showGapPicker) {
        GapPicker(
            arts = kindScoped,
            active = gaps,
            dismiss = { showGapPicker = false },
            apply = { picked ->
                gaps = picked
                showGapPicker = false
            },
        )
    }

    // ── 已存预设弹窗 ──
    if (showPresetsDialog) {
        AlertDialog(
            onDismissRequest = { showPresetsDialog = false },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("已存预设", style = T.titleSm, color = Paper) },
            text = {
                if (presets.isEmpty()) {
                    Text("暂无已存预设。勾选筛选条件后，点右上角「存为预设」即可保存。", style = T.bodySm, color = Muted)
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(presets, key = { it.name }) { p ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        showPresetsDialog = false
                                        val clean = FilterPresets.sanitize(p.filter, tax, tags, folders, artists)
                                        if (clean.condCount == 0) {
                                            toast(ctx, "「${p.name}」的条件已经全部失效")
                                        } else {
                                            onApply(clean.copy(sort = init.sort))
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    p.name,
                                    style = T.bodySm,
                                    color = Paper,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(Space.s))
                                Text(
                                    "管理",
                                    style = T.micro,
                                    color = Accent,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(AccentC)
                                        .clickable {
                                            showPresetsDialog = false
                                            presetMenuTarget = p
                                        }
                                        .padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                            HorizontalDivider(color = OutlineSoft)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPresetsDialog = false }) { Text("关闭", color = Muted) }
            },
        )
    }

    // ── 标签分组整组操作弹窗 ──
    groupActionTarget?.let { (gname, tagNames) ->
        val hasAnyActive = tagNames.any { it in selTags || it in excludedTags }
        AlertDialog(
            onDismissRequest = { groupActionTarget = null },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("分组「$gname」", style = T.titleSm, color = Paper) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("共 ${tagNames.size} 个标签，选择整组操作：", style = T.micro, color = Muted)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(AccentC)
                            .border(1.dp, AccentC2, RoundedCornerShape(12.dp))
                            .clickable {
                                selTags = selTags + tagNames
                                excludedTags = excludedTags - tagNames.toSet()
                                groupActionTarget = null
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Text("包含该组全部标签", style = T.bodySm, color = Accent, fontWeight = FontWeight.Medium)
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(WarnC)
                            .border(1.dp, Warn.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                            .clickable {
                                excludedTags = excludedTags + tagNames
                                selTags = selTags - tagNames.toSet()
                                groupActionTarget = null
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Text("排除该组全部标签", style = T.bodySm, color = Warn, fontWeight = FontWeight.Medium)
                    }
                    if (hasAnyActive) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(CardBg)
                                .border(1.dp, Outline, RoundedCornerShape(12.dp))
                                .clickable {
                                    val set = tagNames.toSet()
                                    selTags = selTags - set
                                    excludedTags = excludedTags - set
                                    groupActionTarget = null
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Text("清除该组筛选", style = T.bodySm, color = Paper70)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { groupActionTarget = null }) {
                    Text("取消", style = T.body, color = Muted)
                }
            },
        )
    }

    // ── 画师弹窗（直接复用单条编辑的 ArtistPickerDialog） ──
    if (showArtistPicker && artists != null) {
        val currentArtistName = when (artistId) {
            null, SELF_MADE_ARTIST -> ""
            else -> artists.byId(artistId!!)?.name.orEmpty()
        }
        ArtistPickerDialog(
            pool = artistPool0,
            artists = artists,
            current = currentArtistName,
            clearLabel = "不限",
            onDismiss = { showArtistPicker = false },
            onPick = { pickedName ->
                showArtistPicker = false
                artistId = if (pickedName.isBlank()) null else artists.byName(pickedName)?.id
            },
            onSelfMade = {
                showArtistPicker = false
                artistId = SELF_MADE_ARTIST
            },
        )
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = CardBg,
            title = { Text("存为筛选预设", style = T.title, color = Paper) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "随库同步存于 meta/filter_presets.json；可在基础页「已存预设」里一键应用或管理",
                        style = T.micro,
                        color = Muted,
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CardBg)
                            .border(1.dp, Outline, RoundedCornerShape(12.dp))
                            .padding(horizontal = 13.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (presetName.isEmpty()) Text("输入预设名称", style = T.bodySm, color = Muted)
                        BasicTextField(
                            value = presetName,
                            onValueChange = { presetName = it },
                            singleLine = true,
                            textStyle = T.bodySm.copy(color = Paper),
                            cursorBrush = SolidColor(Accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val cur = draft()
                    val finalName = presetName.trim().ifBlank {
                        FilterPresets.autoName(cur, tax, tags, folders)
                    }
                    val existed = presets.any { it.name == finalName }
                    val ok = presetBook.upsert(finalName, cur)
                    if (ok) {
                        presets.clear()
                        presets.addAll(presetBook.all)
                        FilterPresets.save(prefs, presets)
                        toast(ctx, if (existed) "已更新预设「$finalName」" else "已保存预设「$finalName」")
                        showSaveDialog = false
                    } else {
                        toast(ctx, "保存失败，检查库目录是否可写")
                    }
                }) { Text("保存", color = Accent) }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("取消", color = Muted) }
            },
        )
    }

    if (pickingRangeDate != 0) {
        val isFrom = pickingRangeDate == 1
        DateTimeDialog(
            initial = if (isFrom) dateFrom.takeIf { it.isNotBlank() } else dateTo.takeIf { it.isNotBlank() },
            title = if (isFrom) "起始日期" else "截止日期",
            dateOnly = true,
            onDismiss = { pickingRangeDate = 0 },
            onConfirm = { picked ->
                if (isFrom) dateFrom = picked else dateTo = picked
                pickingRangeDate = 0
            },
        )
    }

    presetMenuTarget?.let { target ->
        val canOverwrite = draft().condCount > 0 && !transientScope
        AlertDialog(
            onDismissRequest = { presetMenuTarget = null },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("预设「${target.name}」", style = T.titleSm, color = Paper) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(CardBg)
                            .border(1.dp, Outline, RoundedCornerShape(12.dp))
                            .clickable {
                                presetMenuTarget = null
                                renamePresetInput = target.name
                                renamingPreset = target
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Text("重命名", style = T.bodySm, color = Paper)
                    }
                    if (canOverwrite) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(AccentC)
                                .border(1.dp, AccentC2, RoundedCornerShape(12.dp))
                                .clickable {
                                    presetMenuTarget = null
                                    if (presetBook.upsert(target.name, draft())) {
                                        presets.clear()
                                        presets.addAll(presetBook.all)
                                        FilterPresets.save(prefs, presets)
                                        toast(ctx, "已用当前筛选更新「${target.name}」")
                                    } else {
                                        toast(ctx, "更新失败，检查库目录是否可写")
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Text("用当前筛选覆盖更新", style = T.bodySm, color = Accent, fontWeight = FontWeight.Medium)
                        }
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(WarnC)
                            .border(1.dp, Warn.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                            .clickable {
                                presetMenuTarget = null
                                if (presetBook.delete(target.name)) {
                                    presets.clear()
                                    presets.addAll(presetBook.all)
                                    FilterPresets.save(prefs, presets)
                                    toast(ctx, "已删除预设「${target.name}」")
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Text("删除预设", style = T.bodySm, color = Warn, fontWeight = FontWeight.Medium)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { presetMenuTarget = null }) { Text("取消", color = Muted) }
            },
        )
    }

    renamingPreset?.let { target ->
        AlertDialog(
            onDismissRequest = { renamingPreset = null },
            containerColor = CardBg,
            title = { Text("重命名预设", style = T.titleSm, color = Paper) },
            text = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardBg)
                        .border(1.dp, Outline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 13.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (renamePresetInput.isEmpty()) Text("输入新名称", style = T.bodySm, color = Muted)
                    BasicTextField(
                        value = renamePresetInput,
                        onValueChange = { renamePresetInput = it },
                        singleLine = true,
                        textStyle = T.bodySm.copy(color = Paper),
                        cursorBrush = SolidColor(Accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val next = renamePresetInput.trim()
                    if (next.isEmpty()) return@TextButton
                    if (presetBook.rename(target.name, next)) {
                        presets.clear()
                        presets.addAll(presetBook.all)
                        FilterPresets.save(prefs, presets)
                        toast(ctx, "已重命名为「$next」")
                        renamingPreset = null
                    } else {
                        toast(ctx, "改名失败：名称已存在或目录不可写")
                    }
                }) { Text("确定", color = Accent) }
            },
            dismissButton = {
                TextButton(onClick = { renamingPreset = null }) { Text("取消", color = Muted) }
            },
        )
    }
}

private fun buildFolderSummary(
    folderId: String?,
    excludedFolderIds: Set<String>,
    folders: FolderBook,
): String {
    val incLabel = folderId?.let { if (it == UNSORTED_FOLDER) "未分类" else folders.byId(it)?.name ?: "已删归档" }
    val excLabel = if (excludedFolderIds.isEmpty()) null else "排除 ${excludedFolderIds.size} 项"
    return listOfNotNull(incLabel, excLabel).joinToString(" · ")
}

@Composable
private fun BasicFilterPage(
    presetsCount: Int,
    onOpenPresets: () -> Unit,
    showKind: Boolean,
    kind: KindFilter,
    onKind: (KindFilter) -> Unit,
    starredOnly: Boolean,
    onToggleStarred: () -> Unit,
    gaps: Set<com.yejing.artvault.Gap>,
    onOpenGaps: () -> Unit,
    lockFolder: Boolean,
    lockedFolderName: String,
    folderSummary: String,
    folderActive: Boolean,
    folderExcludedOnly: Boolean,
    onOpenFolders: () -> Unit,
    showArtist: Boolean,
    artistDisplay: String,
    onOpenArtist: () -> Unit,
    priceMin: String,
    priceMax: String,
    onPriceMin: (String) -> Unit,
    onPriceMax: (String) -> Unit,
    onClearPrice: () -> Unit,
    dateFrom: String,
    dateTo: String,
    onPickDateFrom: () -> Unit,
    onPickDateTo: () -> Unit,
    onClearDateFrom: () -> Unit,
    onClearDateTo: () -> Unit,
    onClearDates: () -> Unit,
    query: String,
    onQuery: (String) -> Unit,
) {
    val gapSummary = remember(gaps) {
        when {
            gaps.isEmpty() -> ""
            gaps.size == com.yejing.artvault.Gap.entries.size -> "全部缺口（${gaps.size} 项）"
            gaps.size <= 2 -> gaps.joinToString(" / ") { it.label }
            else -> "已选 ${gaps.size} 项缺口"
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // ── 卡片 1：常规筛选与归档 ──
        GroupedCard {
            SelectRow(
                title = "已存预设",
                value = if (presetsCount > 0) "$presetsCount 个预设" else "",
                placeholder = "暂无预设",
                highlighted = false,
                onClick = onOpenPresets,
            )
            HorizontalDivider(color = OutlineSoft)

            if (showKind) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("类型", style = T.bodySm, color = Paper, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    AppSpringSegmentBar(
                        labels = KindFilter.entries.map { it.label },
                        selectedIndex = KindFilter.entries.indexOf(kind),
                        onSelect = { onKind(KindFilter.entries[it]) },
                        height = 34.dp,
                        modifier = Modifier.width(198.dp),
                    )
                }
                HorizontalDivider(color = OutlineSoft)
            }

            // 只看星标（原生感滑动开关）
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleStarred)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "只看星标稿件",
                    style = T.bodySm,
                    color = Paper,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                CompactSwitch(checked = starredOnly)
            }
            HorizontalDivider(color = OutlineSoft)

            SelectRow(
                title = "待整理缺口",
                value = gapSummary,
                placeholder = "不限",
                highlighted = gaps.isNotEmpty(),
                onClick = onOpenGaps,
            )
            HorizontalDivider(color = OutlineSoft)

            if (lockFolder) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("归档文件夹", style = T.bodySm, color = Paper, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text("已锁定：$lockedFolderName", style = T.micro, color = Muted)
                }
            } else {
                SelectRow(
                    title = "归档文件夹",
                    value = folderSummary,
                    placeholder = "不限",
                    highlighted = folderActive,
                    dangerHighlight = folderExcludedOnly,
                    onClick = onOpenFolders,
                )
            }
        }

        // ── 卡片 2：收稿资料（画师、价格、日期、关键词） ──
        Column {
            Text(
                "收稿资料",
                style = T.micro,
                color = Muted,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
            )
            GroupedCard {
                if (showArtist) {
                    SelectRow(
                        title = "画师",
                        value = artistDisplay,
                        placeholder = "不限",
                        highlighted = artistDisplay.isNotEmpty(),
                        onClick = onOpenArtist,
                    )
                    HorizontalDivider(color = OutlineSoft)
                }

                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("价格区间（元）", style = T.bodySm, color = Paper, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        if (priceMin.isNotBlank() || priceMax.isNotBlank()) {
                            Text(
                                "清除",
                                style = T.micro,
                                color = Accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable(onClick = onClearPrice)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        NumField("最低 ¥（含 0）", priceMin, onPriceMin)
                        Text("—", style = T.micro, color = Muted)
                        NumField("最高 ¥", priceMax, onPriceMax)
                    }
                }
                HorizontalDivider(color = OutlineSoft)

                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("收稿日期", style = T.bodySm, color = Paper, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        if (dateFrom.isNotBlank() || dateTo.isNotBlank()) {
                            Text(
                                "清除",
                                style = T.micro,
                                color = Accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable(onClick = onClearDates)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RangeDateSlot("起始日期", dateFrom, Modifier.weight(1f), onPickDateFrom, onClearDateFrom)
                        Text("—", style = T.micro, color = Muted)
                        RangeDateSlot("截止日期", dateTo, Modifier.weight(1f), onPickDateTo, onClearDateTo)
                    }
                }
                HorizontalDivider(color = OutlineSoft)

                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("关键词", style = T.bodySm, color = Paper, fontWeight = FontWeight.Medium)
                    Field(query, onQuery, "标题 / 画师 / 标签 / 角色 / 平台 / 备注")
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun FolderFilterDialog(
    arts: List<Art>,
    folders: FolderBook,
    folderId: String?,
    excludedFolderIds: Set<String>,
    includeMode: Boolean,
    onIncludeMode: (Boolean) -> Unit,
    onToggleFolder: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val folderCounts = remember(arts) { arts.groupingBy { it.folderId }.eachCount() }
    val folderChoices = remember(folders.all) {
        listOf(UNSORTED_FOLDER to "未分类") + folders.all.filter { it.system == null }.map { it.id to it.name }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("归档文件夹", style = T.titleSm, color = Paper) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppSpringSegmentBar(
                    labels = listOf(
                        if (folderId != null) "包含（单选）· 1" else "包含（单选）",
                        if (excludedFolderIds.isNotEmpty()) "排除（多选）· ${excludedFolderIds.size}" else "排除（多选）",
                    ),
                    selectedIndex = if (includeMode) 0 else 1,
                    onSelect = { onIncludeMode(it == 0) },
                    height = 38.dp,
                )
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    if (includeMode) {
                        item(key = "folder-all") {
                            FolderOptionRow(
                                title = "不限文件夹",
                                countText = null,
                                radio = true,
                                active = folderId == null,
                                danger = false,
                                oppositeBadge = null,
                                oppositeDanger = false,
                                onClick = { if (folderId != null) onToggleFolder(folderId) },
                            )
                            HorizontalDivider(color = OutlineSoft)
                        }
                    }
                    items(folderChoices, key = { it.first }) { (fid, fname) ->
                        val c = folderCounts[if (fid == UNSORTED_FOLDER) null else fid] ?: 0
                        val isInc = folderId == fid
                        val isExc = fid in excludedFolderIds
                        FolderOptionRow(
                            title = fname,
                            countText = "$c 件",
                            radio = includeMode,
                            active = if (includeMode) isInc else isExc,
                            danger = !includeMode,
                            oppositeBadge = when {
                                includeMode && isExc -> "已排除"
                                !includeMode && isInc -> "已包含"
                                else -> null
                            },
                            oppositeDanger = includeMode && isExc,
                            onClick = { onToggleFolder(fid) },
                        )
                        HorizontalDivider(color = OutlineSoft)
                    }
                }
            }
        },
        dismissButton = {
            if (folderId != null || excludedFolderIds.isNotEmpty()) {
                TextButton(onClick = onClearAll) { Text("清空", color = Muted) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成", color = Accent, fontWeight = FontWeight.Medium) }
        },
    )
}

@Composable
private fun FolderOptionRow(
    title: String,
    countText: String?,
    radio: Boolean,
    active: Boolean,
    danger: Boolean,
    oppositeBadge: String?,
    oppositeDanger: Boolean,
    onClick: () -> Unit,
) {
    val activeColor = if (danger) Warn else Accent
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (radio) {
            Box(
                Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .border(1.6.dp, if (active) Accent else Muted.copy(alpha = 0.6f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (active) Box(Modifier.size(10.dp).clip(CircleShape).background(Accent))
            }
        } else {
            FilterCheckBox(checked = active, danger = danger)
        }
        Text(
            text = title,
            style = T.bodySm,
            color = if (active) activeColor else Paper,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (oppositeBadge != null) {
            OppositeBadge(oppositeBadge, oppositeDanger)
        }
        if (countText != null) {
            Text(countText, style = T.micro, color = Muted)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RoleFilterPage(
    tax: Taxonomy,
    worldId: String?,
    onWorld: (String?) -> Unit,
    includeMode: Boolean,
    onIncludeMode: (Boolean) -> Unit,
    roleIds: Set<String>,
    excludedRoleIds: Set<String>,
    roleMode: RoleMode,
    onCycleRoleMode: () -> Unit,
    onToggleRole: (String) -> Unit,
    onClearCurrentMode: () -> Unit,
) {
    var worldDialogOpen by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var collapsed by remember { mutableStateOf(emptySet<String?>()) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val baseRoles = remember(worldId, tax.roles) {
        if (worldId == null) tax.roles else tax.rolesOf(worldId)
    }
    val groups = remember(baseRoles, tax.worlds, query) {
        roleGroups(baseRoles, tax.worlds, null, query)
    }
    val worlds = remember(tax.worlds) { tax.worlds.map { it.id to it.name } + (null to "未归入世界观") }
    val hasCurPicked = if (includeMode) roleIds.isNotEmpty() else excludedRoleIds.isNotEmpty()
    val showRoleMode = includeMode && roleIds.isNotEmpty()

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), state = listState) {
        item(key = "world-selector") {
            GroupedCard {
                SelectRow(
                    title = "世界观",
                    value = tax.worlds.firstOrNull { it.id == worldId }?.name.orEmpty(),
                    placeholder = "全部世界观",
                    highlighted = worldId != null,
                    onClick = { worldDialogOpen = true },
                )
            }
            Spacer(Modifier.height(10.dp))
        }
        // 吸顶控制区：高度完全恒定，勾选首项零跳动
        stickyHeader(key = "role-mode") {
            Column(
                Modifier.fillMaxWidth().background(Ink).padding(top = 2.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("角色筛选", style = T.micro, color = Muted, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    val modeColor = if (roleMode == RoleMode.And) Mint else Accent
                    val modeBg = if (roleMode == RoleMode.And) MintC else AccentC
                    Row(
                        Modifier
                            .alpha(if (showRoleMode) 1f else 0f)
                            .clip(RoundedCornerShape(50))
                            .background(modeBg)
                            .border(1.dp, modeColor.copy(alpha = 0.45f), RoundedCornerShape(50))
                            .clickable(enabled = showRoleMode, onClick = onCycleRoleMode)
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(roleMode.short, style = T.micro, fontWeight = FontWeight.SemiBold, color = modeColor)
                        Text("·", style = T.micro, color = modeColor.copy(alpha = 0.55f))
                        Text(roleMode.hint, style = T.micro, color = Paper70)
                        Text("⇄", style = T.micro, color = modeColor)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "清空",
                        style = T.micro,
                        color = Accent,
                        modifier = Modifier
                            .alpha(if (hasCurPicked) 1f else 0f)
                            .clip(RoundedCornerShape(50))
                            .clickable(enabled = hasCurPicked, onClick = onClearCurrentMode)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
                AppSpringSegmentBar(
                    labels = listOf(
                        if (roleIds.isNotEmpty()) "包含 · ${roleIds.size}" else "包含",
                        if (excludedRoleIds.isNotEmpty()) "排除 · ${excludedRoleIds.size}" else "排除",
                    ),
                    selectedIndex = if (includeMode) 0 else 1,
                    onSelect = {
                        val next = it == 0
                        if (next != includeMode) {
                            onIncludeMode(next)
                            scope.launch { listState.scrollToItem(0) }
                        }
                    },
                    height = 38.dp,
                )
                Field(query, { query = it }, "搜索角色或世界观")
            }
        }
        if (groups.isEmpty()) {
            item(key = "role-empty") {
                Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                    Text("没有匹配的角色", style = T.bodySm, color = Muted)
                }
            }
        } else {
            worlds.forEach { (wid, wname) ->
                val roles = groups[wid] ?: return@forEach
                val folded = wid in collapsed && query.isBlank()
                item(key = "world:$wid") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = query.isBlank()) {
                                collapsed = if (folded) collapsed - wid else collapsed + wid
                            }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(if (folded) "▸" else "▾", style = T.micro, color = Muted)
                        Text(wname, style = T.micro, color = OnMid, fontWeight = FontWeight.SemiBold)
                        Text("· ${roles.size}", style = T.micro, color = Muted)
                    }
                }
                if (!folded) {
                    item(key = "world-card:$wid") {
                        GroupedCard {
                            roles.forEachIndexed { idx, role ->
                                val isInc = role.id in roleIds
                                val isExc = role.id in excludedRoleIds
                                FilterRoleRow(
                                    tax = tax,
                                    role = role,
                                    active = if (includeMode) isInc else isExc,
                                    danger = !includeMode,
                                    oppositeBadge = when {
                                        includeMode && isExc -> "已排除"
                                        !includeMode && isInc -> "已包含"
                                        else -> null
                                    },
                                    oppositeDanger = includeMode && isExc,
                                    onClick = { onToggleRole(role.id) },
                                )
                                if (idx < roles.lastIndex) HorizontalDivider(color = OutlineSoft)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }
        }
        item(key = "role-bottom-spacer") { Spacer(Modifier.height(24.dp)) }
    }

    if (worldDialogOpen) {
        AlertDialog(
            onDismissRequest = { worldDialogOpen = false },
            containerColor = CardBg,
            title = { Text("选择世界观", style = T.titleSm, color = Paper) },
            text = {
                LazyColumn(Modifier.selectableGroup().heightIn(max = 360.dp)) {
                    item {
                        OptionRow("全部世界观", worldId == null) {
                            onWorld(null)
                            worldDialogOpen = false
                        }
                    }
                    items(tax.worlds, key = { it.id }) { w ->
                        OptionRow(w.name, worldId == w.id) {
                            onWorld(w.id)
                            worldDialogOpen = false
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { worldDialogOpen = false }) { Text("取消", color = Muted) }
            },
        )
    }
}

/** 全宽纯白角色行：头像 + 名字 + 右侧内嵌「已排除/已包含」徽标，绝不挤掉底色。 */
@Composable
private fun FilterRoleRow(
    tax: Taxonomy,
    role: Role,
    active: Boolean,
    danger: Boolean,
    oppositeBadge: String?,
    oppositeDanger: Boolean,
    onClick: () -> Unit,
) {
    val activeColor = if (danger) Warn else Accent
    val avatar = remember(role.id) { tax.avatarFile(role)?.takeIf { it.isFile } }
    Row(
        Modifier
            .fillMaxWidth()
            .background(CardBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FilterCheckBox(checked = active, danger = danger)
        if (avatar != null) {
            AsyncImage(
                model = avatar,
                contentDescription = role.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(32.dp).clip(CircleShape).background(CHigh),
            )
        } else {
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(AccentC),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    role.name.take(1).ifBlank { "?" },
                    style = T.label,
                    color = Accent,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Text(
            text = role.name,
            style = T.body,
            color = if (active) activeColor else Paper,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (oppositeBadge != null) {
            OppositeBadge(oppositeBadge, oppositeDanger)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TagFilterPage(
    tags0: List<Pair<String, Int>>,
    groupedTags0: List<Triple<String, String, List<Pair<String, Int>>>>?,
    includeMode: Boolean,
    onIncludeMode: (Boolean) -> Unit,
    selTags: Set<String>,
    excludedTags: Set<String>,
    collapsedTagGroups: Set<String>,
    onToggleCollapseGroup: (String) -> Unit,
    onToggleAllCollapse: (Set<String>, Boolean) -> Unit,
    onToggleTag: (String) -> Unit,
    onClearCurrentMode: () -> Unit,
    onOpenGroupAction: (String, List<String>) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val q = query.trim()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val allGroupKeys = remember(groupedTags0) { groupedTags0?.map { it.first }?.toSet().orEmpty() }
    val allTagsCollapsed = allGroupKeys.isNotEmpty() && allGroupKeys.all { it in collapsedTagGroups }
    val hasCurPicked = if (includeMode) selTags.isNotEmpty() else excludedTags.isNotEmpty()

    val filteredFlat = remember(tags0, q) {
        if (q.isEmpty()) tags0 else tags0.filter { it.first.contains(q, ignoreCase = true) }
    }
    val filteredGroups = remember(groupedTags0, q) {
        groupedTags0?.mapNotNull { (gid, gname, list) ->
            val hits = if (q.isEmpty() || gname.contains(q, ignoreCase = true)) list
            else list.filter { it.first.contains(q, ignoreCase = true) }
            if (hits.isEmpty()) null else Triple(gid, gname, hits)
        }
    }

    if (tags0.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.TopStart) {
            Text("当前范围内暂无可用标签。", style = T.bodySm, color = Muted)
        }
        return
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), state = listState) {
        // 吸顶控制区：高度恒定，零跳动
        stickyHeader(key = "tag-mode") {
            Column(
                Modifier.fillMaxWidth().background(Ink).padding(top = 2.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("标签筛选", style = T.micro, color = Muted, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (allGroupKeys.isNotEmpty()) {
                        Text(
                            if (allTagsCollapsed) "全部展开" else "全部折叠",
                            style = T.micro,
                            color = OnMid,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { onToggleAllCollapse(allGroupKeys, allTagsCollapsed) }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        "清空",
                        style = T.micro,
                        color = Accent,
                        modifier = Modifier
                            .alpha(if (hasCurPicked) 1f else 0f)
                            .clip(RoundedCornerShape(50))
                            .clickable(enabled = hasCurPicked, onClick = onClearCurrentMode)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
                AppSpringSegmentBar(
                    labels = listOf(
                        if (selTags.isNotEmpty()) "包含 · ${selTags.size}" else "包含",
                        if (excludedTags.isNotEmpty()) "排除 · ${excludedTags.size}" else "排除",
                    ),
                    selectedIndex = if (includeMode) 0 else 1,
                    onSelect = {
                        val next = it == 0
                        if (next != includeMode) {
                            onIncludeMode(next)
                            scope.launch { listState.scrollToItem(0) }
                        }
                    },
                    height = 38.dp,
                )
                Field(query, { query = it }, "搜索标签或分组")
            }
        }
        if (filteredGroups == null) {
            if (filteredFlat.isEmpty()) {
                item(key = "tag-empty") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                        Text("没有匹配的标签", style = T.bodySm, color = Muted)
                    }
                }
            } else {
                item(key = "tag-flat-card") {
                    GroupedCard {
                        filteredFlat.forEachIndexed { idx, (t, n) ->
                            val isInc = t in selTags
                            val isExc = t in excludedTags
                            FilterTagRow(
                                name = t,
                                count = n,
                                active = if (includeMode) isInc else isExc,
                                danger = !includeMode,
                                oppositeBadge = when {
                                    includeMode && isExc -> "已排除"
                                    !includeMode && isInc -> "已包含"
                                    else -> null
                                },
                                oppositeDanger = includeMode && isExc,
                                onClick = { onToggleTag(t) },
                            )
                            if (idx < filteredFlat.lastIndex) HorizontalDivider(color = OutlineSoft)
                        }
                    }
                }
            }
        } else {
            if (filteredGroups.isEmpty()) {
                item(key = "tag-group-empty") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                        Text("没有匹配的标签", style = T.bodySm, color = Muted)
                    }
                }
            } else {
                filteredGroups.forEach { (gid, gname, list) ->
                    val folded = gid in collapsedTagGroups && q.isEmpty()
                    val allNamesInGroup = groupedTags0?.firstOrNull { it.first == gid }?.third?.map { it.first } ?: list.map { it.first }
                    val incCount = allNamesInGroup.count { it in selTags }
                    val excCount = allNamesInGroup.count { it in excludedTags }
                    // 分组眉题落在宣纸底，与下方纯白卡片形成明确视觉层级
                    item(key = "tag-grp:$gid") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, bottom = 6.dp, start = 4.dp, end = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .combinedClickable(
                                        onClick = { if (q.isEmpty()) onToggleCollapseGroup(gid) },
                                        onLongClick = { onOpenGroupAction(gname, allNamesInGroup) },
                                    )
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(if (folded) "▸" else "▾", style = T.micro, color = Muted)
                                Text(gname, style = T.micro, color = OnMid, fontWeight = FontWeight.SemiBold)
                                Text("${list.size}", style = T.micro, color = Muted)
                                if (incCount > 0) {
                                    Text(
                                        "含 $incCount",
                                        style = T.micro,
                                        color = Accent,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(AccentC)
                                            .padding(horizontal = 6.dp, vertical = 1.dp),
                                    )
                                }
                                if (excCount > 0) {
                                    Text(
                                        "排 $excCount",
                                        style = T.micro,
                                        color = Warn,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(WarnC)
                                            .padding(horizontal = 6.dp, vertical = 1.dp),
                                    )
                                }
                            }
                            Text(
                                "整组 ⋯",
                                style = T.micro,
                                color = Muted,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onOpenGroupAction(gname, allNamesInGroup) }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                    }
                    if (!folded) {
                        item(key = "tag-grp-card:$gid") {
                            GroupedCard {
                                list.forEachIndexed { idx, (t, n) ->
                                    val isInc = t in selTags
                                    val isExc = t in excludedTags
                                    FilterTagRow(
                                        name = t,
                                        count = n,
                                        active = if (includeMode) isInc else isExc,
                                        danger = !includeMode,
                                        oppositeBadge = when {
                                            includeMode && isExc -> "已排除"
                                            !includeMode && isInc -> "已包含"
                                            else -> null
                                        },
                                        oppositeDanger = includeMode && isExc,
                                        onClick = { onToggleTag(t) },
                                    )
                                    if (idx < list.lastIndex) HorizontalDivider(color = OutlineSoft)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                }
            }
        }
        item(key = "tag-bottom-spacer") { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun FilterTagRow(
    name: String,
    count: Int,
    active: Boolean,
    danger: Boolean,
    oppositeBadge: String?,
    oppositeDanger: Boolean,
    onClick: () -> Unit,
) {
    val activeColor = if (danger) Warn else Accent
    Row(
        Modifier
            .fillMaxWidth()
            .background(CardBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FilterCheckBox(checked = active, danger = danger)
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text("#", style = T.bodySm, color = (if (active) activeColor else Paper).copy(alpha = 0.45f))
            Spacer(Modifier.width(2.dp))
            Text(
                text = name,
                style = T.bodySm,
                color = if (active) activeColor else Paper,
                fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (oppositeBadge != null) {
            OppositeBadge(oppositeBadge, oppositeDanger)
        }
        Text("$count", style = T.micro, color = Muted)
    }
}

@Composable
private fun GroupedCard(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(16.dp)),
    ) {
        content()
    }
}

@Composable
private fun SelectRow(
    title: String,
    value: String,
    placeholder: String,
    highlighted: Boolean,
    dangerHighlight: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, style = T.bodySm, color = Paper, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        Text(
            text = value.ifBlank { placeholder },
            style = T.bodySm,
            color = when {
                highlighted && dangerHighlight -> Warn
                highlighted -> Accent
                else -> Muted
            },
            fontWeight = if (highlighted) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text("›", style = T.titleSm, color = Muted.copy(alpha = 0.7f))
    }
}

@Composable
private fun CompactSwitch(checked: Boolean) {
    val thumbOffset by animateDpAsState(if (checked) 18.dp else 0.dp, label = "filterSwitch")
    Box(
        Modifier
            .width(44.dp)
            .height(26.dp)
            .clip(CircleShape)
            .background(if (checked) Accent else Outline)
            .padding(3.dp),
    ) {
        Box(
            Modifier
                .offset(x = thumbOffset)
                .size(20.dp)
                .clip(CircleShape)
                .background(OnAccent),
        )
    }
}

@Composable
private fun FilterCheckBox(checked: Boolean, danger: Boolean) {
    val fill = if (danger) Warn else Accent
    Box(
        Modifier
            .size(18.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(if (checked) fill else Color.Transparent)
            .border(1.6.dp, if (checked) fill else Muted.copy(alpha = 0.6f), RoundedCornerShape(5.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            if (danger) {
                Box(Modifier.width(9.dp).height(2.dp).clip(CircleShape).background(OnAccent))
            } else {
                GIcon(GI.Check, OnAccent, size = 12.dp)
            }
        }
    }
}

@Composable
private fun OppositeBadge(text: String, danger: Boolean) {
    Text(
        text = text,
        style = T.micro,
        color = if (danger) Warn else Accent,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (danger) WarnC else AccentC)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun RangeDateSlot(
    placeholder: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onClear: () -> Unit,
) {
    val active = value.isNotBlank()
    Row(
        modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(if (active) AccentC else Ink)
            .border(1.dp, if (active) AccentC2 else Outline, RoundedCornerShape(11.dp))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = if (active) 6.dp else 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (active) value else placeholder,
            style = if (active) T.numLg else T.bodySm,
            color = if (active) Accent else Muted,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        if (active) {
            Text(
                "×",
                style = T.body,
                color = Accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onClear)
                    .padding(horizontal = 6.dp),
            )
        }
    }
}

@Composable
private fun RowScope.NumField(hint: String, value: String, onChange: (String) -> Unit) {
    Box(
        Modifier
            .weight(1f)
            .height(40.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(Ink)
            .border(1.dp, Outline, RoundedCornerShape(11.dp))
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) Text(hint, style = T.bodySm, color = Muted)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = T.bodySm.copy(color = Paper),
            cursorBrush = SolidColor(Accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
