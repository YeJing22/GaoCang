package com.yejing.artvault.browse

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.yejing.artvault.SheetDragHandleScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yejing.artvault.Space
import com.yejing.artvault.Accent
import com.yejing.artvault.AccentC
import com.yejing.artvault.AccentC2
import com.yejing.artvault.Art
import com.yejing.artvault.ArtKind
import com.yejing.artvault.ArtistBook
import com.yejing.artvault.ArtistField
import com.yejing.artvault.ArtistPickerDialog
import com.yejing.artvault.CardBg
import com.yejing.artvault.KindFilter
import com.yejing.artvault.Muted
import com.yejing.artvault.Outline
import com.yejing.artvault.Filter
import com.yejing.artvault.FilterPreset
import com.yejing.artvault.FilterPresetBook
import com.yejing.artvault.FilterPresets
import com.yejing.artvault.FilterRuleEngine
import com.yejing.artvault.SELF_MADE_ARTIST
import com.yejing.artvault.artistPool
import com.yejing.artvault.load
import com.yejing.artvault.save
import java.io.File
import com.yejing.artvault.Mint
import com.yejing.artvault.MintC
import com.yejing.artvault.Paper
import com.yejing.artvault.Paper70
import com.yejing.artvault.Prefs
import com.yejing.artvault.Amber
import com.yejing.artvault.RoleMode
import com.yejing.artvault.Scrim
import com.yejing.artvault.Sort
import com.yejing.artvault.SortKey
import com.yejing.artvault.TagBook
import com.yejing.artvault.FolderBook
import com.yejing.artvault.UNSORTED_FOLDER
import com.yejing.artvault.VaultNames
import com.yejing.artvault.T
import com.yejing.artvault.Taxonomy
import com.yejing.artvault.Warn
import com.yejing.artvault.WarnC
import com.yejing.artvault.tagPool
import com.yejing.artvault.toast
import com.yejing.artvault.ui.component.DateTimeDialog
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.PrimaryButton
import com.yejing.artvault.ui.component.SectionLabel
import com.yejing.artvault.ui.component.SheetGrip

/**
 * 筛选面板改成底部抽屉：改条件时背景仍能看见网格，
 * 底部按钮实时显示「查看 N 件」，不用来回跳页。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun SheetDragHandleScope.FilterSheet(
    arts: List<Art>,
    tax: Taxonomy,
    names: VaultNames,
    tags: TagBook,
    folders: FolderBook,
    prefs: Prefs,
    init: Filter,
    root: File? = null,
    artists: ArtistBook? = null,
    /**
     * 归档条件锁死（文件夹二级页进来的）：那页的所有稿件本来就属于同一个文件夹，
     * 再让人改归档就自相矛盾了——改了也筛不出别的东西。
     */
    lockFolder: Boolean = false,
    /** 系统归档页打开时锁定 kind（不能被「重置」清回 Artwork） */
    lockedKind: KindFilter? = null,
    /**
     * 归档页里连「类型」这一组都不显示。
     *
     * 归档本身已经决定了住客：制品/制图只住在系统归档里，普通归档里切到「制品」必然 0 件。
     * 留着这组只会让人以为筛选坏了。
     */
    hideKind: Boolean = false,
    onApply: (Filter) -> Unit,
    onDismiss: () -> Unit,
) {
    // 性能探针：从进组合到首帧的耗时（量「点开筛选为什么停一下」）
    val perfT0 = remember { System.currentTimeMillis() }
    LaunchedEffect(Unit) {
        android.util.Log.d(
            "GaoCangPerf",
            "filterSheet open ${System.currentTimeMillis() - perfT0}ms arts=${arts.size}",
        )
    }

    val ctx = LocalContext.current
    val presetBook = remember(root) {
        FilterPresetBook.load(root, legacyPresets = FilterPresets.load(prefs), readOnly = root == null)
    }
    val presets = remember(presetBook) { presetBook.all.toMutableStateList() }
    var showSaveDialog by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    var presetMenuTarget by remember { mutableStateOf<FilterPreset?>(null) }
    var renamingPreset by remember { mutableStateOf<FilterPreset?>(null) }
    var renamePresetInput by remember { mutableStateOf("") }
    var ruleGroups by remember { mutableStateOf(init.ruleGroups) }
    var showAdvancedBuilder by remember { mutableStateOf(false) }

    var worldId by remember { mutableStateOf(init.worldId) }
    var artistId by remember { mutableStateOf(init.artistId) }
    var showArtistPicker by remember { mutableStateOf(false) }
    var folderId by remember { mutableStateOf(init.folderId) }
    var excludedFolderIds by remember { mutableStateOf(init.excludedFolderIds) }
    var roleIds by remember { mutableStateOf(init.roleIds) }
    var excludedRoleIds by remember { mutableStateOf(init.excludedRoleIds) }
    var roleMode by remember { mutableStateOf(init.roleMode) }
    // 叫 selTags：tags 是 TagBook 参数名，别遮住它
    var selTags by remember { mutableStateOf(init.tags) }
    var excludedTags by remember { mutableStateOf(init.excludedTags) }
    var collapsedTagGroups by remember { mutableStateOf<Set<String>>(emptySet()) }
    var groupActionTarget by remember { mutableStateOf<Pair<String, List<String>>?>(null) }
    var query by remember { mutableStateOf(init.query) }
    var gaps by remember { mutableStateOf(init.gaps) }
    var priceMin by remember { mutableStateOf(init.priceMin?.toString() ?: "") }
    var priceMax by remember { mutableStateOf(init.priceMax?.toString() ?: "") }
    var dateFrom by remember { mutableStateOf(init.dateFrom ?: "") }
    var dateTo by remember { mutableStateOf(init.dateTo ?: "") }
    /** 0 = 未打开，1 = 选起始日期，2 = 选截止日期 */
    var pickingRangeDate by remember { mutableStateOf(0) }
    var starredOnly by remember { mutableStateOf(init.starredOnly) }
    var kind by remember { mutableStateOf(lockedKind ?: init.kind) }
    var sort by remember { mutableStateOf(init.sort) }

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
    val roleList = remember(worldId, tax) {
        if (worldId == null) tax.roles else tax.rolesOf(worldId)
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
        sort = sort,
    )

    val scopeTotal = kindScoped.size

    val count = remember(worldId, artistId, folderId, excludedFolderIds, roleIds, excludedRoleIds, roleMode, selTags, excludedTags, gaps, query, priceMin, priceMax, dateFrom, dateTo, starredOnly, effectiveKind, ruleGroups) {
        val t = System.nanoTime()
        val n = draft().apply(arts, names, tax, tagBook = tags).size
        android.util.Log.d(
            "GaoCangPerf",
            "filterSheet count=$n ${(System.nanoTime() - t) / 1_000_000.0}ms q='${query.trim()}'",
        )
        n
    }

    Column(Modifier.fillMaxHeight(0.88f)) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(handleModifier)
                .padding(start = 20.dp, end = 20.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
                Column(Modifier.weight(1f)) {
                    Text("筛选", style = T.title, color = Paper)
                    Spacer(Modifier.height(3.dp))
                    Text("$count / $scopeTotal 件符合条件", style = T.label, color = Muted)
                }
                val canSavePreset = draft().condCount > 0
                Text(
                    "存为预设",
                    style = T.label,
                    color = if (canSavePreset) Paper70 else Muted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(CardBg)
                        .border(1.dp, Outline, RoundedCornerShape(50))
                        .clickable(enabled = canSavePreset) {
                            presetName = FilterPresets.autoName(draft(), tax, tags, folders)
                            showSaveDialog = true
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
                Spacer(Modifier.width(8.dp))
                // 重置是"清空全部条件并回主页面"，不是面板内的一个开关：
                // 所以给它主色胶囊（和「完成/应用」同一档次），点完直接 onApply 空条件。
                // 用 init.sort 保留排序 —— 排序是浏览习惯，不该被"重置筛选"顺手抹掉。
                Text(
                    "重置",
                    style = T.label,
                    fontWeight = FontWeight.Medium,
                    color = Accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AccentC)
                        .border(1.dp, AccentC2, RoundedCornerShape(50))
                        .clickable { onApply(Filter(kind = lockedKind ?: KindFilter.Artwork, sort = init.sort)) }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }

            if (presets.isNotEmpty()) {
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    presets.forEach { p ->
                        ChipPill(
                            text = p.name,
                            selected = false,
                            outlined = true,
                            onLongClick = { presetMenuTarget = p },
                        ) {
                            val clean = FilterPresets.sanitize(p.filter, tax, tags, folders, artists)
                            if (clean.condCount == 0) {
                                toast(ctx, "「${p.name}」的条件已经全部失效")
                            } else {
                                onApply(clean.copy(sort = init.sort))
                            }
                        }
                    }
                }
            }

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
            ) {
                if (lockedKind == null && !hideKind) {
                    SectionLabel("类型")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        KindFilter.entries.forEach { k ->
                            ChipPill(k.label, selected = kind == k, outlined = true) { kind = k }
                        }
                    }
                }

                SectionLabel("文件夹")
                if (lockFolder) {
                    // 归档是这一页的前提条件，不给改；说清楚为什么不给改
                    Text(
                        "已锁定为「${folders.byId(init.folderId ?: "" )?.name ?: "未分类"}」——这是你从文件夹里进来的",
                        style = T.micro,
                        color = Muted,
                    )
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        ChipPill(
                            "全部",
                            selected = folderId == null && excludedFolderIds.isEmpty(),
                            outlined = true,
                        ) {
                            folderId = null
                            excludedFolderIds = emptySet()
                        }
                        val folderChoices = listOf(UNSORTED_FOLDER to "未分类") +
                            folders.all.filter { it.system == null }.map { it.id to it.name }
                        folderChoices.forEach { (fid, fname) ->
                            val isInc = folderId == fid
                            val isExc = fid in excludedFolderIds
                            ChipPill(
                                text = if (isExc) "−$fname" else fname,
                                selected = isInc,
                                excluded = isExc,
                                outlined = true,
                            ) {
                                when {
                                    isInc -> {
                                        folderId = null
                                        excludedFolderIds = excludedFolderIds + fid
                                    }
                                    isExc -> {
                                        excludedFolderIds = excludedFolderIds - fid
                                    }
                                    else -> {
                                        folderId = fid
                                        excludedFolderIds = excludedFolderIds - fid
                                    }
                                }
                            }
                        }
                    }
                }

                SectionLabel("待整理")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    com.yejing.artvault.Gap.entries.forEach { g ->
                        ChipPill(g.label, selected = g in gaps, outlined = true) {
                            gaps = if (g in gaps) gaps - g else gaps + g
                        }
                    }
                }

                SectionLabel("星标")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    ChipPill("只看星标", selected = starredOnly, outlined = true) { starredOnly = !starredOnly }
                }

                SectionLabel("关键词")
                Row(Modifier.fillMaxWidth()) {
                    NumField("标题 / 画师 / 标签 / 角色 / 平台 / 备注", query) { query = it }
                }

                if (lockedKind == null) {
                    SectionLabel("世界观")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        ChipPill("全部", selected = worldId == null, outlined = true) {
                            worldId = null
                            roleIds = emptySet()
                            excludedRoleIds = emptySet()
                        }
                        tax.worlds.forEach { w ->
                            ChipPill(w.name, selected = worldId == w.id, outlined = true) {
                                worldId = if (worldId == w.id) null else w.id
                                roleIds = emptySet()
                                excludedRoleIds = emptySet()
                            }
                        }
                    }
                }

                if (lockedKind == null && roleList.isNotEmpty()) {
                    SectionLabel("角色", trailing = {
                        // 单选也有意义（"出现过他就算"），所以不限制 >= 2
                        if (roleIds.isNotEmpty()) {
                            val modeColor = when (roleMode) {
                                RoleMode.And -> Mint
                                RoleMode.Or -> Accent
                            }
                            val modeBg = when (roleMode) {
                                RoleMode.And -> MintC
                                RoleMode.Or -> AccentC
                            }
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(modeBg)
                                    .border(1.dp, modeColor.copy(alpha = 0.45f), RoundedCornerShape(50))
                                    .clickable { roleMode = roleMode.next() }
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    roleMode.short,
                                    style = T.micro,
                                    fontWeight = FontWeight.SemiBold,
                                    color = modeColor,
                                )
                                Text("·", style = T.micro, color = modeColor.copy(alpha = 0.55f))
                                Text(roleMode.hint, style = T.micro, color = Paper70)
                                Text("⇄", style = T.micro, color = modeColor)
                            }
                        }
                    })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        roleList.forEach { r ->
                            val isInc = r.id in roleIds
                            val isExc = r.id in excludedRoleIds
                            ChipPill(
                                text = if (isExc) "−${r.name}" else r.name,
                                selected = isInc,
                                excluded = isExc,
                                outlined = true,
                            ) {
                                when {
                                    isInc -> {
                                        roleIds = roleIds - r.id
                                        excludedRoleIds = excludedRoleIds + r.id
                                    }
                                    isExc -> {
                                        excludedRoleIds = excludedRoleIds - r.id
                                    }
                                    else -> {
                                        roleIds = roleIds + r.id
                                    }
                                }
                            }
                        }
                    }
                }

                if (artists != null && effectiveKind != KindFilter.NonArt) {
                    SectionLabel("画师", trailing = {
                        if (artistId != null) {
                            Text(
                                "清除",
                                style = T.micro,
                                color = Accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { artistId = null }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    })
                    val artistDisplay = when (artistId) {
                        null -> ""
                        SELF_MADE_ARTIST -> "自制"
                        else -> artists.byId(artistId!!)?.name ?: names.artist(artistId)
                    }
                    ArtistField(
                        value = artistDisplay,
                        placeholder = "不限（点此选择画师或自制）",
                        onClick = { showArtistPicker = true },
                    )
                }

                if (tags0.isNotEmpty()) {
                    val allGroupKeys = remember(groupedTags0) { groupedTags0?.map { it.first }?.toSet().orEmpty() }
                    val allTagsCollapsed = allGroupKeys.isNotEmpty() && allGroupKeys.all { it in collapsedTagGroups }
                    SectionLabel("标签", trailing = {
                        if (allGroupKeys.isNotEmpty()) {
                            Text(
                                if (allTagsCollapsed) "全展" else "全折",
                                style = T.micro,
                                color = Accent,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(AccentC)
                                    .clickable {
                                        collapsedTagGroups = if (allTagsCollapsed) emptySet() else allGroupKeys
                                    }
                                    .padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                    })
                    @Composable
                    fun TagChipFlow(list: List<Pair<String, Int>>) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            list.forEach { (t, n) ->
                                val isInc = t in selTags
                                val isExc = t in excludedTags
                                val label = when {
                                    isExc && n > 1 -> "−$t $n"
                                    isExc -> "−$t"
                                    n > 1 -> "$t $n"
                                    else -> t
                                }
                                ChipPill(
                                    text = label,
                                    selected = isInc,
                                    excluded = isExc,
                                    outlined = true,
                                ) {
                                    when {
                                        isInc -> {
                                            selTags = selTags - t
                                            excludedTags = excludedTags + t
                                        }
                                        isExc -> {
                                            excludedTags = excludedTags - t
                                        }
                                        else -> {
                                            selTags = selTags + t
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (groupedTags0 == null) {
                        TagChipFlow(tags0)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            groupedTags0.forEach { (gid, gname, list) ->
                                val collapsed = gid in collapsedTagGroups
                                val tagNames = list.map { it.first }
                                val incCount = tagNames.count { it in selTags }
                                val excCount = tagNames.count { it in excludedTags }
                                Column {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .combinedClickable(
                                                onClick = {
                                                    collapsedTagGroups = if (collapsed) {
                                                        collapsedTagGroups - gid
                                                    } else {
                                                        collapsedTagGroups + gid
                                                    }
                                                },
                                                onLongClick = {
                                                    groupActionTarget = gname to tagNames
                                                },
                                            )
                                            .padding(horizontal = 4.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            if (collapsed) "▸" else "▾",
                                            style = T.micro,
                                            color = Muted,
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            gname,
                                            style = T.label,
                                            color = Paper70,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text("${list.size}", style = T.num, color = Muted)
                                        if (incCount > 0) {
                                            Spacer(Modifier.width(6.dp))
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
                                            Spacer(Modifier.width(6.dp))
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
                                    if (!collapsed) {
                                        Spacer(Modifier.height(4.dp))
                                        TagChipFlow(list)
                                    }
                                }
                            }
                        }
                    }
                }

                SectionLabel("价格区间")
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    NumField("最低 ¥", priceMin) { priceMin = it.filter(Char::isDigit) }
                    NumField("最高 ¥", priceMax) { priceMax = it.filter(Char::isDigit) }
                }

                SectionLabel("收稿日期")
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    RangeDateSlot(
                        placeholder = "起始日期",
                        value = dateFrom,
                        modifier = Modifier.weight(1f),
                        onClick = { pickingRangeDate = 1 },
                        onClear = { dateFrom = "" },
                    )
                    RangeDateSlot(
                        placeholder = "截止日期",
                        value = dateTo,
                        modifier = Modifier.weight(1f),
                        onClick = { pickingRangeDate = 2 },
                        onClear = { dateTo = "" },
                    )
                }

                SectionLabel(
                    "高级条件",
                    trailing = {
                        if (ruleGroups.any { it.rules.isNotEmpty() }) {
                            Text(
                                "清除",
                                style = T.micro,
                                color = Warn,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { ruleGroups = emptyList() }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    },
                )
                val activeRuleGroups = ruleGroups.filter { it.rules.isNotEmpty() }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (activeRuleGroups.isNotEmpty()) AccentC else CardBg)
                        .border(1.dp, if (activeRuleGroups.isNotEmpty()) AccentC2 else Outline, RoundedCornerShape(12.dp))
                        .clickable { showAdvancedBuilder = true }
                        .padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (activeRuleGroups.isEmpty()) "＋ 添加高级条件（标签计数 / 正则 / 有效角色数 / 价格）"
                            else "已设 ${activeRuleGroups.sumOf { it.rules.size }} 条高级条件（点此编辑）",
                            style = T.bodySm,
                            color = if (activeRuleGroups.isEmpty()) Muted else Accent,
                            fontWeight = if (activeRuleGroups.isEmpty()) FontWeight.Normal else FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Text("›", style = T.titleSm, color = if (activeRuleGroups.isEmpty()) Muted else Accent)
                    }
                    if (activeRuleGroups.isNotEmpty()) {
                        activeRuleGroups.forEachIndexed { idx, g ->
                            val prefix = when {
                                g.exclude -> "但排除："
                                activeRuleGroups.size > 1 -> "组${idx + 1}："
                                else -> ""
                            }
                            Text(
                                prefix + FilterRuleEngine.summarizeGroup(g, tax, tags),
                                style = T.micro,
                                color = if (g.exclude) Warn else Paper70,
                            )
                        }
                    }
                }

                SectionLabel("排序")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    SortKey.entries.forEach { k ->
                        val active = sort.key == k
                        ChipPill(if (active) sort.label else k.label, selected = active, outlined = true) {
                            // 点同一个字段 = 翻转方向，点别的字段 = 换字段（默认降序）
                            sort = if (active) sort.flip() else Sort(k)
                        }
                    }
                }
                Spacer(Modifier.height(Space.xxl))
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .background(CardBg)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                PrimaryButton("查看 $count 件", onClick = { onApply(draft()) }, enabled = true)
            }
        }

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
                        "随库同步存于 meta/filter_presets.json；点胶囊直接生效，长按可重命名、覆盖更新或删除",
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
        val canOverwrite = draft().condCount > 0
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

    if (showAdvancedBuilder) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showAdvancedBuilder = false },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            AdvancedFilterScreen(
                arts = arts,
                baseFilter = draft(),
                tax = tax,
                names = names,
                tags = tags,
                onApply = { nextGroups ->
                    ruleGroups = nextGroups
                    showAdvancedBuilder = false
                },
                onClose = { showAdvancedBuilder = false },
            )
        }
    }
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
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) AccentC else CardBg)
            .border(1.dp, if (active) AccentC2 else Outline, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(start = 13.dp, end = if (active) 8.dp else 13.dp, top = 10.dp, bottom = 10.dp),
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
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CardBg)
            .border(1.dp, Outline, RoundedCornerShape(12.dp))
            .padding(horizontal = 13.dp),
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
