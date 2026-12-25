package com.yejing.artvault.browse

import androidx.compose.foundation.horizontalScroll
import com.yejing.artvault.ui.component.*
import com.yejing.artvault.SettingRow
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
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
import com.yejing.artvault.AppModalSheetHost
import com.yejing.artvault.AppSpringSegmentBar
import com.yejing.artvault.Art
import com.yejing.artvault.ArtKind
import com.yejing.artvault.gapKind
import com.yejing.artvault.forGapPreset
import com.yejing.artvault.organizableGaps
import com.yejing.artvault.counted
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

/** 包含跨库文件夹时同步切换类型。参考、全部和手选的展厅继续与目录取交集。 */
internal fun folderScopeChange(kind: KindFilter, followShowcase: Boolean, nonArt: Boolean): KindFilter? = when {
    nonArt && (kind == KindFilter.Artwork || (kind == KindFilter.Showcase && followShowcase)) -> KindFilter.NonArt
    !nonArt && kind == KindFilter.NonArt -> KindFilter.Artwork
    else -> null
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
 * 全屏四页筛选共用草稿和底部件数。
 * - 基础：预设、类型、星标开关、待整理、归档弹窗、画师弹窗、价格、日期、关键词
 * - 角色：世界观下拉、包含/排除模式、同框/任一、全宽白底分组卡片（内嵌互斥徽标、零跳动）
 * - 标签：包含/排除模式、宣纸底分组眉题 + 纯白圆角卡片标签列表（支持整组含/排、零跳动）
 * - 高级：内嵌规则总览，单条编辑完成后才写入草稿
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
    defaultKind: KindFilter? = null,
    referenceIds: Set<String>? = null,
    hideKind: Boolean = false,
    matchResults: ((Filter) -> List<Art>)? = null,
    transientScope: Boolean = false,
    initialPage: Int = 0,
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
    var repairing by remember { mutableStateOf<String?>(null) }
    var presetMenuTarget by remember { mutableStateOf<FilterPreset?>(null) }
    var renamingPreset by remember { mutableStateOf<FilterPreset?>(null) }
    var renamePresetInput by remember { mutableStateOf("") }
    var editorGeneration by remember { mutableIntStateOf(0) }
    var matchAllTags by remember { mutableStateOf(init.matchAllTags) }
    var ruleGroups by remember { mutableStateOf(init.activeRuleGroups) }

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
    var excludePets by remember { mutableStateOf(init.excludePets) }
    var requireAnyPet by remember { mutableStateOf(init.requireAnyPet) }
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
    var kind by remember {
        mutableStateOf(lockedKind ?: if (init.hasExplicitKind || defaultKind == null) init.kind else defaultKind)
    }
    var kindTouched by remember { mutableStateOf(init.hasExplicitKind) }

    val effectiveKind = lockedKind ?: kind
    val kindScoped = remember(arts, effectiveKind, referenceIds, kindTouched) {
        if (referenceIds != null && !kindTouched) arts.filter { it.reference || it.id in referenceIds }
        else when (effectiveKind) {
            KindFilter.Artwork -> arts.filter { it.kind == ArtKind.Artwork }
            KindFilter.NonArt -> arts.filter { it.kind == ArtKind.NonArt }
            KindFilter.All -> arts
            KindFilter.Showcase -> arts.filter { KindFilter.Showcase.accepts(it) }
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

    val gapScope = Filter(kind = effectiveKind, folderId = if (lockFolder) init.folderId else folderId).gapKind(folders)
    val availableGaps = remember(gapScope) { gapScope.organizableGaps() }

    fun draft(): Filter {
        val keepScope = defaultKind != null && lockedKind == null && !kindTouched && effectiveKind == defaultKind
        return Filter(
            worldId = worldId,
            artistId = artistId,
            folderId = if (lockFolder) init.folderId else folderId,
            excludedFolderIds = if (lockFolder) emptySet() else excludedFolderIds,
            roleIds = roleIds,
            excludedRoleIds = excludedRoleIds,
            roleMode = roleMode,
            excludePets = excludePets,
            requireAnyPet = requireAnyPet,
            matchAllTags = matchAllTags,
            tags = selTags,
            excludedTags = excludedTags,
            gaps = gaps.intersect(availableGaps),
            query = query.trim(),
            priceMin = priceMin.trim().toLongOrNull(),
            priceMax = priceMax.trim().toLongOrNull(),
            dateFrom = dateFrom.trim().ifBlank { null },
            dateTo = dateTo.trim().ifBlank { null },
            starredOnly = starredOnly,
            kind = if (keepScope) KindFilter.Artwork else effectiveKind,
            explicitKind = !keepScope && defaultKind != null && lockedKind == null,
            ruleGroups = ruleGroups,
            sort = init.sort,
        )
    }

    // 重置与补全旧组合沿用同样的入口限制。这里仅更新界面，不写回原组合。
    fun loadDraft(next: Filter, repairName: String? = null, resetKind: Boolean = false) {
        repairing = repairName
        kindTouched = !resetKind && lockedKind == null && next.hasExplicitKind
        kind = lockedKind ?: if (kindTouched) next.kind else defaultKind ?: next.kind
        worldId = next.worldId
        artistId = next.artistId
        folderId = if (lockFolder) init.folderId else next.folderId
        excludedFolderIds = if (lockFolder) emptySet() else next.excludedFolderIds
        roleIds = next.roleIds
        excludedRoleIds = next.excludedRoleIds
        roleMode = next.roleMode
        excludePets = next.excludePets
        requireAnyPet = next.requireAnyPet
        selTags = next.tags
        excludedTags = next.excludedTags
        matchAllTags = next.matchAllTags
        gaps = next.gaps
        query = next.query
        priceMin = next.priceMin?.toString().orEmpty()
        priceMax = next.priceMax?.toString().orEmpty()
        dateFrom = next.dateFrom.orEmpty()
        dateTo = next.dateTo.orEmpty()
        starredOnly = next.starredOnly
        roleIncludeMode = true
        folderIncludeMode = true
        tagIncludeMode = true
        ruleGroups = next.activeRuleGroups
        editorGeneration++
    }

    val currentDraft = draft()
    val presetDraft = currentDraft.forGapPreset(gapScope)
    val incomplete = remember(ruleGroups, tax.roles, tags.all, tags.groups) {
        ruleGroups.hasIncompleteRule(tax, tags)
    }
    val basicWarning = when {
        priceMin.isNotBlank() && priceMin.toLongOrNull() == null ||
            priceMax.isNotBlank() && priceMax.toLongOrNull() == null -> "金额超出可查范围"
        (currentDraft.priceMin ?: 0) > (currentDraft.priceMax ?: Long.MAX_VALUE) -> "最低价不能高于最高价"
        dateFrom.isNotBlank() && dateTo.isNotBlank() && dateFrom > dateTo -> "起始日期不能晚于结束日期"
        else -> null
    }
    val warning = basicWarning ?: if (incomplete) "请先补全「高级」页的条件" else null
    val canSave = !transientScope && warning == null && !currentDraft.isEmpty
    fun resultsFor(filter: Filter) = matchResults?.invoke(filter)
        ?: filter.apply(arts, names, tax, tagBook = tags, gapScope = filter.gapKind(folders))
    fun countFor(filter: Filter) = resultsFor(filter).size
    val count = remember(matchResults, arts, names, tax, tags, currentDraft, incomplete, gapScope) {
        if (incomplete) null else countFor(currentDraft)
    }

    val tabs = listOf("条件", "角色", "标签", "高级")
    val pager = rememberPagerState(initialPage = initialPage.coerceIn(tabs.indices)) { tabs.size }
    val modified = listOf(
        (lockedKind == null && !hideKind && (if (defaultKind != null) kindTouched else effectiveKind != init.kind)) ||
            starredOnly ||
            currentDraft.gaps.isNotEmpty() ||
            (!lockFolder && (folderId != null || excludedFolderIds.isNotEmpty())) ||
            artistId != null ||
            priceMin.isNotBlank() ||
            priceMax.isNotBlank() ||
            dateFrom.isNotBlank() ||
            dateTo.isNotBlank() ||
            query.isNotBlank(),
        (worldId != null || roleIds.isNotEmpty() || excludedRoleIds.isNotEmpty() || excludePets || requireAnyPet),
        selTags.isNotEmpty() || excludedTags.isNotEmpty(),
        ruleGroups.any { it.rules.isNotEmpty() },
    )

    BackHandler { onDismiss() }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().imePadding()) {
            PageHeading("筛选", onDismiss) {
                Text("常用组合", style = T.bodySm, color = OnMid,
                    modifier = Modifier.clickable { showPresetsDialog = true }.padding(10.dp))
                if (canSave) {
                    StudioChoice("保存", false) {
                        presetName = repairing ?: FilterPresets.autoName(presetDraft, tax, tags, folders)
                        showSaveDialog = true
                    }
                }
            }
            if (transientScope) {
                Text("仅本次范围内生效，退出该范围后可存为组合", style = T.label, color = Muted,
                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 4.dp))
            }
            EditionTabs(tabs, pager.targetPage, marked = modified) { index ->
                focus.clearFocus()
                scope.launch { pager.animateScrollToPage(index) }
            }
            HorizontalPager(
                state = pager,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) { page ->
                when (page) {
                    0 -> BasicFilterPage(
                        showKind = lockedKind == null && !hideKind,
                        kind = kind,
                        referenceScope = referenceIds != null,
                        followReference = referenceIds != null && !kindTouched,
                        onKind = { next ->
                            kind = next ?: defaultKind ?: KindFilter.Artwork
                            kindTouched = next != null
                        },
                        starredOnly = starredOnly,
                        onToggleStarred = { starredOnly = !starredOnly },
                        gaps = currentDraft.gaps,
                        gapScope = gapScope,
                        onOpenGaps = { showGapPicker = true },
                        lockFolder = lockFolder,
                        lockedFolderName = folders.byId(init.folderId ?: "")?.name ?: "未分类",
                        folderSummary = buildFolderSummary(folderId, excludedFolderIds, folders),
                        folderActive = folderId != null || excludedFolderIds.isNotEmpty(),
                        folderExcludedOnly = folderId == null && excludedFolderIds.isNotEmpty(),
                        onOpenFolders = { showFolderPicker = true },
                        showArtist = artists != null,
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

                    1 -> {
                        RoleFilterPage(
                            tax = tax,
                            worldId = worldId,
                            onWorld = { worldId = it },
                            includeMode = roleIncludeMode,
                            onIncludeMode = {
                                focus.clearFocus()
                                roleIncludeMode = it
                            },
                            roleIds = roleIds,
                            excludedRoleIds = excludedRoleIds,
                            roleMode = roleMode,
                            onRoleMode = { roleMode = it },
                            hasPets = tax.roles.any { it.pet },
                            excludePets = excludePets,
                            requireAnyPet = requireAnyPet,
                            onRequireAnyPet = {
                                requireAnyPet = !requireAnyPet
                                if (requireAnyPet) excludePets = false
                            },
                            onWithoutPets = {
                                excludePets = !excludePets
                                if (excludePets) {
                                    requireAnyPet = false
                                    roleIds = roleIds.filterNotTo(linkedSetOf()) { id ->
                                        tax.roles.any { it.id == id && it.pet }
                                    }
                                }
                            },
                            onToggleRole = { rid ->
                                if (roleIncludeMode && tax.roles.any { it.id == rid && it.pet }) excludePets = false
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
                        tagBook = tags,
                        matchAllTags = matchAllTags,
                        onAll = { matchAllTags = it },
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

                    else -> androidx.compose.runtime.key(editorGeneration) {
                        AdvancedFilterScreen(
                            groups = ruleGroups, tax = tax, tags = tags, tagPool = tags0,
                            artists = artists, artistPool = artistPool0,
                            resultCount = count.takeIf { warning == null },
                            countFor = { groups -> if (basicWarning == null) countFor(currentDraft.copy(ruleGroups = groups)) else null },
                            onChange = { ruleGroups = it },
                        )
                    }
                }
            }

            HairLine(color = OutlineSoft)
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 9.dp)) {
                if (warning != null) Text(warning, color = Warn, style = T.label, modifier = Modifier.padding(bottom = 6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    StudioChoice("重置", false) { loadDraft(Filter(kind = lockedKind ?: defaultKind ?: KindFilter.Artwork), resetKind = true) }
                    PrimaryButton(if (count == null) "待补全" else "查看 $count 件", onClick = { onApply(draft()) },
                        modifier = Modifier.weight(1f), enabled = warning == null)
                }
            }
        }
    }

    // ── 归档文件夹弹窗（包含单选 Radio / 排除多选 Checkbox） ──
    if (showFolderPicker && !lockFolder) {
        FolderFilterDialog(
            arts = kindScoped,
            source = arts,
            kind = effectiveKind,
            followShowcase = !kindTouched && effectiveKind == KindFilter.Showcase,
            folders = folders,
            folderId = folderId,
            excludedFolderIds = excludedFolderIds,
            includeMode = folderIncludeMode,
            onIncludeMode = { folderIncludeMode = it },
            onToggleFolder = { fid ->
                val (inc, exc) = toggleFolderIncludeExclude(fid, folderIncludeMode, folderId, excludedFolderIds)
                if (inc != null && inc != folderId) {
                    val next = folders.byId(inc)?.let { folderScopeChange(effectiveKind, !kindTouched, it.isNonArt) }
                    if (next != null) {
                        kind = next
                        kindTouched = true
                    }
                }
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
        // 与查看按钮共用查询，只拿掉缺口本身，保留目录、角色、批次、色卡与其它条件。
        val base = currentDraft.copy(gaps = emptySet())
        val candidates = remember(matchResults, base, gapScope, arts, names, tax, tags) { resultsFor(base) }
        GapPicker(
            arts = candidates,
            active = currentDraft.gaps,
            scope = gapScope,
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
            title = { Text("常用组合", style = T.titleSm, color = Paper) },
            text = {
                if (presets.isEmpty()) {
                    Text("选好筛选条件后，点右上角「保存」即可添加常用组合。", style = T.bodySm, color = Muted)
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(presets, key = { it.name }) { p ->
                            val repair = remember(p, tax.roles, tags.all, tags.groups) {
                                p.filter.ruleGroups.hasIncompleteRule(tax, tags)
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        showPresetsDialog = false
                                        val clean = FilterPresets.sanitize(p.filter, tax, tags, folders, artists)
                                        if (repair) {
                                            // 直接套用清理后的组可能把「插图且低价」放宽为所有低价稿。
                                            loadDraft(clean.copy(ruleGroups = p.filter.activeRuleGroups), p.name)
                                            focus.clearFocus()
                                            scope.launch { pager.scrollToPage(3) }
                                        } else if (clean.condCount == 0) {
                                            toast(ctx, "「${p.name}」的条件已经全部失效")
                                        } else {
                                            onApply(clean.copy(sort = init.sort))
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.name, style = T.bodySm, color = Paper)
                                    if (repair) Text("补全高级条件", style = T.label, color = Warn)
                                }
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

    // ── 画师选择页（直接复用全屏画师选择器，保持上下滑入退场动效） ──
    if (artists != null) {
        val currentArtistName = when (artistId) {
            null, SELF_MADE_ARTIST -> ""
            else -> artists.byId(artistId!!)?.name.orEmpty()
        }
        ArtistPickerDialog(
            pool = artistPool0,
            artists = artists,
            current = currentArtistName,
            clearLabel = "不限",
            allowCustom = false,
            onDismiss = { showArtistPicker = false },
            onPick = { pickedName ->
                showArtistPicker = false
                artistId = if (pickedName.isBlank()) null else artists.byName(pickedName)?.id
            },
            onSelfMade = {
                showArtistPicker = false
                artistId = SELF_MADE_ARTIST
            },
            visible = showArtistPicker,
        )
    }

    AppModalSheetHost(visible = showSaveDialog, onDismiss = { showSaveDialog = false }) {
        val finalName = presetName.trim().ifBlank { FilterPresets.autoName(presetDraft, tax, tags, folders) }
        val existed = presets.any { it.name == finalName }
        RuleSheet(
            title = "保存为常用组合",
            close = { showSaveDialog = false },
            footer = {
                PrimaryButton(
                    text = if (existed) "更新同名组合" else "保存",
                    modifier = Modifier.padding(bottom = 12.dp),
                    enabled = canSave,
                    onClick = {
                        if (presetBook.upsert(finalName, presetDraft)) {
                            presets.clear()
                            presets.addAll(presetBook.all)
                            FilterPresets.save(prefs, presets)
                            toast(ctx, if (existed) "已更新「$finalName」" else "已保存「$finalName」")
                            repairing = null
                            showSaveDialog = false
                        } else {
                            toast(ctx, "保存失败，检查库目录是否可写")
                        }
                    },
                )
            },
        ) {
            Field(presetName, { presetName = it }, "组合名称")
            if (existed) Text("将替换「$finalName」中的筛选条件", color = OnMid, style = T.bodySm,
                modifier = Modifier.padding(top = 8.dp))
        }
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
        val canOverwrite = canSave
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
                                    if (presetBook.upsert(target.name, presetDraft)) {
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
    val incLabel = folderId?.let { if (it == UNSORTED_FOLDER) "未分类" else folders.byId(it)?.name ?: "已删文件夹" }
    val excLabel = if (excludedFolderIds.isEmpty()) null else "排除 ${excludedFolderIds.size} 项"
    return listOfNotNull(incLabel, excLabel).joinToString(" · ")
}

@Composable
private fun BasicFilterPage(
    showKind: Boolean,
    kind: KindFilter,
    referenceScope: Boolean,
    followReference: Boolean,
    onKind: (KindFilter?) -> Unit,
    starredOnly: Boolean,
    onToggleStarred: () -> Unit,
    gaps: Set<com.yejing.artvault.Gap>,
    gapScope: ArtKind,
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
    val gapSummary = remember(gaps, gapScope) {
        when {
            gaps.isEmpty() -> ""
            gaps == gapScope.organizableGaps() -> "全部缺口（${gaps.size} 项）"
            gaps.size <= 2 -> gaps.joinToString(" / ") { it.label }
            else -> "已选 ${gaps.size} 项缺口"
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        if (showKind) {
            val options = buildList<KindFilter?> {
                if (referenceScope) add(null)
                addAll(listOf(KindFilter.Showcase, KindFilter.Artwork, KindFilter.NonArt, KindFilter.All))
            }
            ChoiceTrack(options.map { it?.label ?: "参考" }, options.indexOf(if (followReference) null else kind), Modifier.fillMaxWidth()) {
                onKind(options[it])
            }
            Spacer(Modifier.height(10.dp))
        }
        Field(query, onQuery, "标题、备注、角色或平台")
        Spacer(Modifier.height(6.dp))
        if (showArtist) {
            SelectRow("画师", artistDisplay, "不限", artistDisplay.isNotBlank(), onClick = onOpenArtist)
            HairLine(color = OutlineSoft)
        }
        if (lockFolder) {
            SettingRow("当前文件夹", value = lockedFolderName, horizontalPadding = 0.dp)
        } else {
            SelectRow("文件夹", folderSummary, "不限", folderActive, folderExcludedOnly, onOpenFolders)
        }
        HairLine(color = OutlineSoft)
        Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable(onClick = onToggleStarred),
            verticalAlignment = Alignment.CenterVertically) {
            Text("只看星标", style = T.bodySm, color = Paper, modifier = Modifier.weight(1f))
            com.yejing.artvault.CompactSwitch(starredOnly)
        }
        HairLine(color = OutlineSoft)
        Row(Modifier.fillMaxWidth().heightIn(min = 45.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("收稿日期", style = T.bodySm, color = Paper, modifier = Modifier.weight(1f))
            if (dateFrom.isNotEmpty() || dateTo.isNotEmpty())
                Text("清除日期", color = Accent, style = T.label,
                    modifier = Modifier.clickable(onClick = onClearDates).padding(vertical = 10.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RangeDateSlot("从哪天", dateFrom, Modifier.weight(1f), onPickDateFrom, onClearDateFrom)
            RangeDateSlot("到哪天", dateTo, Modifier.weight(1f), onPickDateTo, onClearDateTo)
        }
        if (gapScope == ArtKind.Artwork || priceMin.isNotBlank() || priceMax.isNotBlank()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 45.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("价格（元）", style = T.bodySm, color = Paper, modifier = Modifier.weight(1f))
                if (priceMin.isNotBlank() || priceMax.isNotBlank()) Text("清除价格", color = Accent, style = T.label,
                    modifier = Modifier.clickable(onClick = onClearPrice).padding(vertical = 10.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("最低，含 0", priceMin, onPriceMin)
                NumField("最高", priceMax, onPriceMax)
            }
            Spacer(Modifier.height(15.dp))
        } else Spacer(Modifier.height(12.dp))
        HairLine(color = OutlineSoft)
        SelectRow("待整理", gapSummary, "选择缺失字段", gaps.isNotEmpty(), onClick = onOpenGaps)
        HairLine(color = OutlineSoft)
        Spacer(Modifier.height(26.dp))
    }
}

@Composable
private fun FolderFilterDialog(
    arts: List<Art>,
    source: List<Art>,
    kind: KindFilter,
    followShowcase: Boolean,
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
    val extraCounts = remember(source) { source.filterNot { it.counted }.groupingBy { it.folderId }.eachCount() }
    val mainCounts = remember(source) { source.filter { it.counted }.groupingBy { it.folderId }.eachCount() }
    val groups = remember(folders.all, kind) {
        val main = "稿件文件夹" to folders.artworkFolders
        val extras = "副库文件夹" to folders.nonArtFolders
        if (kind == KindFilter.NonArt) listOf(extras, main) else listOf(main, extras)
    }
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val filtered = remember(groups, q) {
        groups.mapNotNull { (name, entries) ->
            val rows = entries.filter { it.name.contains(q, ignoreCase = true) }
            if (rows.isEmpty()) null else name to rows
        }
    }
    val showUnsorted = "未分类".contains(q)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("文件夹", style = T.titleSm, color = Paper) },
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
                if (folders.all.size >= 10) {
                    Field(query, { query = it }, "搜索文件夹")
                }
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    if (includeMode && q.isEmpty()) {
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
                    if (filtered.isEmpty() && !showUnsorted) {
                        item { Text("没有匹配的文件夹", style = T.bodySm, color = Muted, modifier = Modifier.padding(vertical = 12.dp)) }
                    }
                    fun row(fid: String, name: String, count: Int) {
                        item(key = "folder:$fid") {
                            val isInc = folderId == fid
                            val isExc = fid in excludedFolderIds
                            FolderOptionRow(
                                title = name,
                                countText = "$count 件",
                                radio = includeMode,
                                active = if (includeMode) isInc else isExc,
                                danger = !includeMode,
                                oppositeBadge = when {
                                    includeMode && isExc -> "已排除"
                                    !includeMode && isInc -> "已包含"
                                    else -> null
                                },
                                oppositeDanger = includeMode,
                                onClick = { onToggleFolder(fid) },
                            )
                            HorizontalDivider(color = OutlineSoft)
                        }
                    }
                    if (showUnsorted) row(UNSORTED_FOLDER, "未分类", folderCounts[null] ?: 0)
                    for ((title, entries) in filtered) {
                        val extras = entries.first().isNonArt
                        val switchScope = includeMode && folderScopeChange(kind, followShowcase, extras) != null
                        val counts = if (!switchScope) folderCounts else if (extras) extraCounts else mainCounts
                        item(key = "group:$title") {
                            Text(if (switchScope) "$title · 选择后切换范围" else title,
                                style = T.micro, color = Muted, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                        }
                        entries.forEach { row(it.id, it.name, counts[it.id] ?: 0) }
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
    onRoleMode: (RoleMode) -> Unit,
    hasPets: Boolean,
    excludePets: Boolean,
    requireAnyPet: Boolean,
    onRequireAnyPet: () -> Unit,
    onWithoutPets: () -> Unit,
    onToggleRole: (String) -> Unit,
    onClearCurrentMode: () -> Unit,
) {
    var worldDialogOpen by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var showPets by rememberSaveable { mutableStateOf(false) }
    val roles = remember(tax.roles, tax.worlds, query) {
        // A work can feature guests from any world. The work's own world is an independent filter.
        roleGroups(tax.roles, tax.worlds, null, query)
    }
    val chosen = Filter(roleIds = roleIds, excludedRoleIds = excludedRoleIds)
    val pets = roles.values.flatten().filter { it.pet }
    val grouped = (tax.worlds.map { it.id to it.name } + (null to "未归入世界观"))
        .mapNotNull { (id, label) ->
            roles[id]?.filterNot { it.pet }?.takeIf { it.isNotEmpty() }?.let { label to it }
        }
    Column(Modifier.fillMaxSize().padding(horizontal = 15.dp)) {
        SelectRow("作品世界观", tax.worldName(worldId).orEmpty(), "不限",
            highlighted = worldId != null, onClick = { worldDialogOpen = true })
        MatchModeRow(roleMode, !includeMode) { next ->
            onIncludeMode(next != null)
            if (next != null) onRoleMode(next)
        }
        Spacer(Modifier.height(9.dp))
        Field(query, { query = it }, "搜索角色或世界观")
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (hasPets) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onRequireAnyPet)
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterCheckBox(checked = requireAnyPet, danger = false)
                    Text(
                        "包含任意附属",
                        color = if (requireAnyPet) Accent else OnMid,
                        style = T.label,
                        fontWeight = if (requireAnyPet) FontWeight.Medium else FontWeight.Normal,
                    )
                }
                Row(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onWithoutPets)
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterCheckBox(checked = excludePets, danger = true)
                    Text(
                        "不含附属",
                        color = if (excludePets) Warn else OnMid,
                        style = T.label,
                        fontWeight = if (excludePets) FontWeight.Medium else FontWeight.Normal,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if ((if (includeMode) roleIds else excludedRoleIds).isNotEmpty()) {
                Text(if (includeMode) "清除包含" else "清除排除", color = Accent, style = T.label,
                    modifier = Modifier.clickable(onClick = onClearCurrentMode).padding(vertical = 8.dp))
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 14.dp)) {
            if (roles.isEmpty()) item { Text("没有匹配的角色", style = T.bodySm, color = Muted) }
            grouped.forEach { (label, members) ->
                item {
                    GroupHint(label)
                    PortraitGrid(members, tax, chosen) { role -> onToggleRole(role.id) }
                }
            }
            if (pets.isNotEmpty()) {
                item {
                    val selectedPets = pets.count { it.id in roleIds || it.id in excludedRoleIds }
                    Text(buildString {
                        append(if (showPets || query.isNotBlank()) "附属角色" else "展开附属角色")
                        if (selectedPets > 0) append(" · 已选 $selectedPets")
                    }, color = Accent, style = T.bodySm,
                        modifier = Modifier.fillMaxWidth().clickable { showPets = !showPets }.padding(vertical = 14.dp))
                }
                if (showPets || query.isNotBlank()) item {
                    PortraitGrid(pets, tax, chosen) { role -> onToggleRole(role.id) }
                }
            }
        }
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TagFilterPage(
    tagBook: TagBook,
    matchAllTags: Boolean,
    onAll: (Boolean) -> Unit,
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

    val matches = remember(q, tagBook.all) {
        tagBook.all.filter { it.name.contains(q, true) || it.aliases.any { alias -> alias.contains(q, true) } }
            .mapTo(hashSetOf()) { it.name }
    }
    val filteredFlat = remember(tags0, matches, q) {
        if (q.isEmpty()) tags0 else tags0.filter { it.first in matches }
    }
    val filteredGroups = remember(groupedTags0, matches, q) {
        groupedTags0?.mapNotNull { (id, name, list) ->
            val visible = if (q.isEmpty() || name.contains(q, true)) list else list.filter { it.first in matches }
            if (visible.isEmpty()) null else Triple(id, name, visible)
        }
    }

    if (tags0.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.TopStart) {
            Text("当前范围内暂无可用标签。", style = T.bodySm, color = Muted)
        }
        return
    }

    val sections = filteredGroups ?: listOf(Triple("", "", filteredFlat)).filter { it.third.isNotEmpty() }
    var showCounts by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(q) { listState.scrollToItem(0) }
    Column(Modifier.fillMaxSize().padding(horizontal = 15.dp)) {
        Spacer(Modifier.height(12.dp))
        MatchControls(listOf("任一  OR", "全含  AND"), if (matchAllTags) 1 else 0, !includeMode,
            setOperator = { op -> onIncludeMode(true); onAll(op == 1) },
            toggleExclusion = { onIncludeMode(!includeMode) })
        Spacer(Modifier.height(10.dp))
        Field(query, { query = it }, "搜索标签、别名或分组")
        Row(Modifier.fillMaxWidth().heightIn(min = 42.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (showCounts) "隐藏件数" else "显示件数", style = T.label, color = OnMid,
                modifier = Modifier.clickable { showCounts = !showCounts }.padding(vertical = 9.dp))
            Spacer(Modifier.weight(1f))
            if (allGroupKeys.isNotEmpty() && q.isEmpty()) {
                Text(if (allTagsCollapsed) "全部展开" else "全部折叠", style = T.label, color = OnMid,
                    modifier = Modifier.clickable { onToggleAllCollapse(allGroupKeys, allTagsCollapsed) }.padding(8.dp))
            }
            if (hasCurPicked) Text(if (includeMode) "清除包含" else "清除排除", style = T.label, color = Accent,
                modifier = Modifier.clickable(onClick = onClearCurrentMode).padding(8.dp))
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState,
            contentPadding = PaddingValues(bottom = 16.dp)) {
            if (sections.isEmpty()) item { Text("没有匹配的标签", color = Muted, style = T.bodySm) }
            sections.forEach { (id, name, entries) ->
                val wholeGroup = groupedTags0?.firstOrNull { it.first == id }?.third?.map { it.first }.orEmpty()
                val folded = id in collapsedTagGroups && q.isEmpty()
                if (name.isNotBlank()) {
                    item(key = "heading:$id") {
                        HairLine(color = OutlineSoft)
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .combinedClickable(onClick = { if (q.isEmpty()) onToggleCollapseGroup(id) },
                                onLongClick = { onOpenGroupAction(name, wholeGroup) }),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (q.isEmpty()) GIcon(if (folded) GI.ChevronRight else GI.ChevronDown, Muted, size = 15.dp)
                            Text(name, color = Paper, style = T.bodySm, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f).padding(horizontal = 6.dp))
                            if (folded && wholeGroup.any { it in selTags || it in excludedTags }) {
                                Text("已选", style = T.label, color = Accent)
                            }
                            Tool(Mark.More, name + "整组操作") { onOpenGroupAction(name, wholeGroup) }
                        }
                    }
                }
                if (!folded) item(key = "labels:$id") {
                    FlowRow(Modifier.fillMaxWidth().padding(bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        entries.forEach { (label, count) ->
                            TagLabel(label, selected = label in selTags, excluded = label in excludedTags,
                                count = count.takeIf { showCounts }) { onToggleTag(label) }
                        }
                    }
                }
            }
        }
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
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = T.bodySm, color = Paper, fontWeight = FontWeight.Medium)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Text(value.ifBlank { placeholder }, style = T.bodySm,
                color = when { dangerHighlight -> Warn; highlighted -> Accent; else -> Muted },
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp))
        }
        GIcon(GI.ChevronRight, Muted, size = 16.dp)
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

@Composable
private fun GroupHint(text: String) {
    androidx.compose.material3.Text(text, style = T.micro, color = Muted, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
}
