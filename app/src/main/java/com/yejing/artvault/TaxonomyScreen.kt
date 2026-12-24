package com.yejing.artvault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yejing.artvault.browse.FolderCoverCard
import com.yejing.artvault.ui.component.ChoiceTrack
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.ListScrollBar
import com.yejing.artvault.ui.component.RoundIconButton
import kotlinx.coroutines.launch
import java.io.File

/**
 * 分类页按世界观与角色、画师、标签、归档文件夹横向分页。识别结果在标签页内独立展示。
 *
 * ## 世界观·角色
 *
 * 一个世界一张大卡（[WorldCard]）：卡头是这个世界观本身，卡内是它下面的角色格。
 * 两个入口各管一件事——**点卡头进世界观页**（改名 / 删世界 / 调角色顺序 / 看该世界全部稿件），
 * **点头像进角色页**。角色格全展开不封顶：世界观就那么几个，折叠反而会在卡里留空洞。
 *
 * 「未归入世界观」也是一张卡，排最后、标题降一档色——它是真实状态，不是错误。
 *
 * ## 归档
 *
 * 导出相册时按它建一级目录。它和世界观解耦：世界观是设定归属，归档是「导到哪个文件夹」。
 * 「未分类」（folderId 为空）永远排最后，否则那批稿在任何展柜里都不出现。
 *
 * ## 这里不再有「角色」段
 *
 * 独立的角色段（含长按多选、拖动排序、批量移动、批量删除）在 R5 撤掉了：
 * 排序改到世界观页的「排序」弹窗（空间大、不必和点击抢手势），
 * 单角色的改名 / 换头像 / 移动到 / 删除本来就在角色页。
 * 代价是「批量移动 / 批量删除角色」没有了——覆盖表里按「删除」记。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TaxonomyScreen(
    tax: Taxonomy,
    folders: FolderBook,
    arts: List<Art>,
    lib: Library,
    root: File?,
    onChanged: () -> Unit,
    onOpenRole: (String) -> Unit,
    /** 点世界观卡 → 进这个世界观的二级页（角色格 + 管理动作都在那里） */
    onOpenWorld: (WorldTarget) -> Unit,
    /** 点文件夹卡 → 进这个归档文件夹的二级页（稿件网格 + 改名/删除） */
    onOpenFolder: (FolderTarget) -> Unit,
    /** 点画师行 → 画师页（他的稿件网格 + 主页链接） */
    onOpenArtist: (String) -> Unit,
    /** 点标签行 → 回稿库筛选该标签 */
    onFilterTag: (String) -> Unit = {},
    artists: ArtistBook,
    tags: TagBook,
    /** 从标签页跳去稿库看稿再回到分类 tab 时，保持停留在标签子页与原滚动位置 */
    resumeTagPage: Boolean = false,
    onConsumeResumeTag: () -> Unit = {},
    /** 从「主界面 → 副库」快捷直达「分类 → 文件夹 → 副库」 */
    openSubLibFolders: Boolean = false,
    onConsumeOpenSubLibFolders: () -> Unit = {},
    tagListState: LazyListState = rememberLazyListState(),
    onBack: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    if (LocalPageActive.current) BackHandler { onBack() }

    var addWorld by remember { mutableStateOf(false) }
    var orderingWorlds by remember { mutableStateOf(false) }
    var addFolder by remember { mutableStateOf(false) }
    var addNonArtFolder by remember { mutableStateOf(false) }
    var orderingFolders by remember { mutableStateOf(false) }
    var orderingNonArtFolders by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (resumeTagPage) {
            onConsumeResumeTag()
        } else {
            tagListState.scrollToItem(0)
        }
    }
    /** 正在改名的画师（null = 没有弹窗） */
    var renamingArtist by remember { mutableStateOf<ArtistEntity?>(null) }
    /** 正在合并的画师（null = 没有弹窗） */
    var mergingArtist by remember { mutableStateOf<ArtistEntity?>(null) }
    /** 正在删除的画师（null = 没有弹窗） */
    var deletingArtist by remember { mutableStateOf<ArtistEntity?>(null) }
    /** 正在改名的标签（null = 没有弹窗） */
    var renamingTag by remember { mutableStateOf<TagEntity?>(null) }
    /** 正在合并的标签（null = 没有弹窗） */
    var mergingTag by remember { mutableStateOf<TagEntity?>(null) }
    /** 正在删除的标签（null = 没有弹窗） */
    var deletingTag by remember { mutableStateOf<TagEntity?>(null) }
    /** 正在移动分组的标签 */
    var movingTag by remember { mutableStateOf<TagEntity?>(null) }
    /** 标签分组管理弹窗状态 */
    var addingTagGroup by remember { mutableStateOf(false) }
    var renamingTagGroup by remember { mutableStateOf<TagGroup?>(null) }
    var deletingTagGroup by remember { mutableStateOf<TagGroup?>(null) }
    var managingTagGroup by remember { mutableStateOf<TagGroup?>(null) }
    var scopingTagGroup by remember { mutableStateOf<TagGroup?>(null) }
    var orderingTagGroups by remember { mutableStateOf(false) }
    /** 标签分组折叠键集合（用 List 走 rememberSaveable，跳去稿库筛标签再回来也保留折叠态） */
    var collapsedTagGroups by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val collapsedTagGroupSet = remember(collapsedTagGroups) { collapsedTagGroups.toSet() }
    fun toggleTagGroupCollapse(key: String) {
        collapsedTagGroups = if (key in collapsedTagGroupSet) {
            collapsedTagGroups - key
        } else {
            collapsedTagGroups + key
        }
    }
    /*
     * 这里原来有一整套「角色多选 + 长按拖动排序」：selection / orderIds / reorderState /
     * exitWithSave / exitWithoutSave / 多选动作条（移动到 · 删除）。
     *
     * R5 把独立的「角色」段并进了世界观卡片，这套东西一并撤掉了：
     * - 角色格只有 78dp 宽，长按拖要和「点进角色页」抢手势，多选又要靠第二段长按起拖，两套叠在一起很难用；
     * - 排序改成世界观页里的「排序」弹窗（RoleOrderSheet），空间大、误触少；
     * - 单个角色的改名 / 换头像 / 移动到 / 删除，角色页本来就有。
     * 覆盖表里记为「删除：角色的批量移动与批量删除」。
     */

    // 文件夹分组：顶部两段切换「稿库 | 副库」，各自独立维护「未分类」
    var folderSegment by rememberSaveable { mutableIntStateOf(0) }
    val userFolders = remember(folders.all) { folders.artworkFolders }
    val nonArtFolders = remember(folders.all) { folders.nonArtFolders }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val index = rememberArtworkIndex(arts)
    val summary = index.taxonomy
    val byWorld = remember(tax.roles) { tax.roles.groupBy { it.worldId } }
    val artistCounts = summary.artistCounts
    val tagWorks = summary.tags
    val roleCount = index.roleCounts

    val sections = listOf("世界观·角色", "画师", "标签", "文件夹")
    val initialSection = when {
        openSubLibFolders -> 3
        resumeTagPage -> 2
        else -> 0
    }
    val pager = rememberPagerState(initialPage = initialSection) { sections.size }
    LaunchedEffect(openSubLibFolders) {
        if (openSubLibFolders) {
            folderSegment = 1
            if (pager.currentPage != 3) pager.scrollToPage(3)
            onConsumeOpenSubLibFolders()
        }
    }
    val tab = pager.currentPage
    val lists = listOf(rememberLazyListState(), rememberLazyListState(), tagListState, rememberLazyListState())
    // 避免切到「分类」Tab 首帧在主线程同步跑数百项 ICU Collator 造成转场掉帧
    val needEntityData = tab in 1..2 || pager.isScrollInProgress
    val artistRows = remember(needEntityData, artists.all, artistCounts) {
        if (!needEntityData) emptyList()
        else artists.all.sortedByDescending { artistCounts[it.id] ?: 0 }
    }
    val artistGroups = remember(needEntityData, artists.all) {
        if (!needEntityData) emptyList() else groupByInitial(artists.all) { it.name }
    }
    val maxArtistWorks = remember(needEntityData, artistCounts) {
        if (!needEntityData) 0 else artistCounts.values.maxOrNull() ?: 0
    }
    val tagRows = remember(needEntityData, tags.all, tagWorks) {
        if (!needEntityData) emptyList()
        else tags.all.sortedByDescending { tagWorks[it.id] ?: 0 }
    }
    val tagGroups = remember(needEntityData, tags.all) {
        if (!needEntityData) emptyList() else groupByInitial(tags.all) { it.name }
    }
    val customTagSections = remember(needEntityData, tags.all, tags.groups, tagWorks) {
        if (!needEntityData || tags.groups.isEmpty()) {
            null
        } else {
            val byGid = tags.all.groupBy { it.groupId }
            val sections = ArrayList<Pair<TagGroup?, List<TagEntity>>>(tags.groups.size + 1)
            tags.groups.forEach { g ->
                val list = byGid[g.id].orEmpty().sortedByDescending { tagWorks[it.id] ?: 0 }
                sections.add(g to list)
            }
            val ungrouped = byGid[null].orEmpty().sortedByDescending { tagWorks[it.id] ?: 0 }
            if (ungrouped.isNotEmpty()) sections.add(null to ungrouped)
            sections
        }
    }

    // 角色格的占位图（V2）：放进 IO 协程异步解析，避免切到「分类」tab 时主线程同步 stat() 造成停顿
    val roleThumb by androidx.compose.runtime.produceState<Map<String, File>>(emptyMap(), arts, lib, tax.roles) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val need = tax.roles.mapTo(HashSet()) { it.id }
            val m = HashMap<String, File>()
            for (a in arts.sortedByDescending { Dates.sortKey(it.receivedAt) }) {
                if (need.isEmpty()) break
                val v = a.primary ?: continue
                val f = lib.thumb(v)
                if (!f.isFile) continue
                for (id in a.roleIds) if (need.remove(id)) m[id] = f
            }
            m
        }
    }

    // 头部高度曾经要「锁」一次，因为多选态会换成一条更矮的 SelectionBar，进出时下面整块会跳。
    // 多选态撤掉后就不需要了：这里只剩一种头部，直接按内容量。

    Column(Modifier.fillMaxSize().background(Ink)) {
        run {
            Column(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(Modifier.weight(1f)) {
                        // 底栏叫「分类」了（R2），页面标题要跟着改，否则一进去像换了个板块
                        Text("分类", style = T.display, color = Paper)
                        Spacer(Modifier.height(Space.xs))
                        Text(
                            "${tax.worlds.size} 个世界观 · ${tax.roles.size} 个角色 · ${folders.all.size} 个文件夹",
                            style = T.label,
                            color = Muted,
                        )
                    }
                    // 画师和标签不在这里新建——它们是在稿件表单里"输入即建"的实体，
                    // 单独给一个"新建画师"入口会造出一堆没有任何作品的空画师。
                    val onPlus: (() -> Unit)? = when (tab) {
                        0 -> { { addWorld = true } }
                        3 -> if (folderSegment == 0) ({ addFolder = true }) else ({ addNonArtFolder = true })
                        else -> null
                    }
                    val onSort: (() -> Unit)? = when {
                        tab == 0 && tax.worlds.size > 1 -> { { orderingWorlds = true } }
                        tab == 3 && folderSegment == 0 && userFolders.size > 1 -> { { orderingFolders = true } }
                        tab == 3 && folderSegment == 1 && nonArtFolders.size > 1 -> { { orderingNonArtFolders = true } }
                        else -> null
                    }
                    if (onSort != null) {
                        RoundIconButton(
                            icon = GI.Sort,
                            onClick = onSort,
                            tint = OnMid,
                            background = CardBg,
                        )
                        Spacer(Modifier.width(Space.s))
                    }
                    if (onPlus != null) {
                        RoundIconButton(
                            icon = GI.Plus,
                            onClick = onPlus,
                            modifier = Modifier.semantics { contentDescription = if (tab == 0) "新建世界观" else if (folderSegment == 0) "新建稿库文件夹" else "新建副库分类" },
                            tint = Accent,
                            background = AccentC,
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    val compact = maxWidth < 300.dp * LocalDensity.current.fontScale
                    AppSpringSegmentBar(
                        labels = if (compact) listOf("世界·角色", "画师", "标签", "文件夹") else sections,
                        selectedIndex = pager.targetPage,
                        onSelect = { index -> scope.launch { pager.animateScrollToPage(index) } },
                        height = 42.dp,
                    )
                }
                Spacer(Modifier.height(Space.s))
            }
        }

        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalAlignment = Alignment.Top,
        ) { page ->
            val pageListState = lists[page]
            Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = pageListState,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 4.dp,
                    bottom = 118.dp + navBottom,
                ),
                verticalArrangement = Arrangement.spacedBy(Space.m),
                modifier = Modifier.fillMaxSize(),
            ) {
                when (page) {
                    // ── 世界观·角色：一个世界一张大卡（R5） ────────────────
                    0 -> {
                        if (tax.worlds.isEmpty()) {
                            item {
                                EmptyHint("还没有世界观。\n点右上角 ＋ 建一个（比如「奇幻世界」「星海纪元」），再往里加角色。")
                            }
                        }
                        items(tax.worlds, key = { it.id }) { w ->
                            val roles = byWorld[w.id].orEmpty()
                            val works = summary.worlds[w.id] ?: 0
                            WorldCard(
                                title = w.name,
                                sub = "${roles.size} 个角色 · $works 件",
                                roles = roles,
                                tax = tax,
                                roleWorks = { r -> roleCount[r.id] ?: 0 },
                                roleThumb = roleThumb,
                                onOpenRole = onOpenRole,
                                onClick = { onOpenWorld(WorldTarget(w.id)) },
                            )
                        }

                        // 没归入任何世界观的角色也要有地方看得见，否则「世界观」这一段就漏人
                        val orphans = byWorld[null].orEmpty()
                        if (orphans.isNotEmpty()) {
                            item {
                                WorldCard(
                                    title = "未归入世界观",
                                    sub = "${orphans.size} 个角色",
                                    roles = orphans,
                                    tax = tax,
                                    roleWorks = { r -> roleCount[r.id] ?: 0 },
                                    roleThumb = roleThumb,
                                    onOpenRole = onOpenRole,
                                    onClick = { onOpenWorld(WorldTarget(null)) },
                                )
                            }
                        }
                    }

                    // ── 画师 / 标签：同一段里两个子段 ──────────────────────
                    1, 2 -> {
                        val allTagSectionKeys = if (customTagSections != null) {
                            customTagSections.map { (grp, _) -> grp?.let { "grp:${it.id}" } ?: "grp:__ungrouped__" }
                        } else {
                            tagGroups.map { (letter, _) -> "ltr:$letter" }
                        }
                        val allTagSectionsCollapsed =
                            allTagSectionKeys.size > 1 && allTagSectionKeys.all { it in collapsedTagGroupSet }
                        if (page == 2 && (allTagSectionKeys.size > 1 || tags.writable)) item(key = "tag_tools") {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Space.xs),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("${tagRows.size} 个标签", Modifier.weight(1f), style = T.label, color = Muted)
                                if (allTagSectionKeys.size > 1) {
                                    Text(
                                        if (allTagSectionsCollapsed) "全展" else "全折",
                                        style = T.micro,
                                        color = OnMid,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(CardBg)
                                            .border(0.8.dp, Outline, RoundedCornerShape(50))
                                            .clickable {
                                                collapsedTagGroups = if (allTagSectionsCollapsed) {
                                                    collapsedTagGroups.filterNot { it in allTagSectionKeys }
                                                } else {
                                                    (collapsedTagGroups + allTagSectionKeys).distinct()
                                                }
                                            }
                                            .padding(horizontal = 9.dp, vertical = 5.dp),
                                    )
                                }
                                if (tags.writable) {
                                    if (tags.groups.size > 1) {
                                        Box(
                                            Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(CardBg)
                                                .border(0.8.dp, Outline, CircleShape)
                                                .semantics { contentDescription = "调整标签分组顺序" }
                                                .clickable { orderingTagGroups = true },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            GIcon(GI.Sort, OnMid, size = 14.dp)
                                        }
                                    }
                                    Box(
                                        Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(AccentC)
                                            .semantics { contentDescription = "新建标签分组" }
                                            .clickable { addingTagGroup = true },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        GIcon(GI.Plus, Accent, size = 14.dp, strokeWidth = 2.1f)
                                    }
                                }
                            }
                        }

                        if (page == 1) {
                            if (artistGroups.isEmpty()) {
                                item {
                                    EmptyHint("还没有画师。\n在稿件的「画师」里输入名字就会自动建档，不用先来这里建。")
                                }
                            }
                            artistGroups.forEach { (letter, group) ->
                                stickyHeader(key = "artist_hdr_$letter") {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .background(Ink)
                                            .padding(vertical = 4.dp, horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            letter,
                                            style = T.label,
                                            color = Accent,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Spacer(Modifier.width(Space.xs))
                                        Text(
                                            "${group.size}",
                                            style = T.num,
                                            color = Muted,
                                        )
                                    }
                                }
                                items(group, key = { it.id }) { e ->
                                    ArtistRow(
                                        name = e.name,
                                        aliases = e.aliases,
                                        works = artistCounts[e.id] ?: 0,
                                        spend = summary.artistSpending[e.id],
                                        writable = artists.writable,
                                        canMerge = artistRows.size > 1,
                                        onClick = { onOpenArtist(e.id) },
                                        onRename = { renamingArtist = e },
                                        onMerge = { mergingArtist = e },
                                        onDelete = { deletingArtist = e },
                                        maxWorks = maxArtistWorks,
                                    )
                                }
                            }
                        } else {
                            if (tagGroups.isEmpty() && tags.groups.isEmpty()) {
                                item {
                                    EmptyHint("还没有标签。\n标签在稿件的「标签」里输入就建好了。")
                                }
                            }
                            if (customTagSections != null) {
                                customTagSections.forEach { (grp, group) ->
                                    val hdrKey = grp?.let { "tag_grp_${it.id}" } ?: "tag_grp_ungrouped"
                                    val collapseKey = grp?.let { "grp:${it.id}" } ?: "grp:__ungrouped__"
                                    val collapsed = collapseKey in collapsedTagGroupSet
                                    stickyHeader(key = hdrKey) {
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .background(Ink)
                                                .padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Row(
                                                Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable { toggleTagGroupCollapse(collapseKey) }
                                                    .padding(vertical = 4.dp, horizontal = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    if (collapsed) "▸" else "▾",
                                                    style = T.micro,
                                                    color = Muted,
                                                )
                                                Spacer(Modifier.width(5.dp))
                                                Text(
                                                    grp?.name ?: "未分组",
                                                    style = T.label,
                                                    color = if (grp != null) Accent else Muted,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Spacer(Modifier.width(Space.xs))
                                                Text(
                                                    "${group.size}",
                                                    style = T.num,
                                                    color = Muted,
                                                )
                                                if (grp != null && grp.roleIds.isNotEmpty()) {
                                                    val rNames = grp.roleIds.mapNotNull { tax.roleName(it) }
                                                    val scopeText = rNames.joinToString("·").ifBlank { "${grp.roleIds.size}个角色" }
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        "仅:$scopeText",
                                                        style = T.micro,
                                                        color = Muted,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier
                                                            .weight(1f, fill = false)
                                                            .clip(RoundedCornerShape(50))
                                                            .background(CardBg)
                                                            .padding(horizontal = 7.dp, vertical = 1.dp),
                                                    )
                                                }
                                            }
                                            if (grp != null && tags.writable) {
                                                var gMenu by remember(grp.id) { mutableStateOf(false) }
                                                Box {
                                                    Box(
                                                        Modifier
                                                            .size(28.dp)
                                                            .clip(CircleShape)
                                                            .clickable { gMenu = true },
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        GIcon(GI.More, Muted, size = 15.dp)
                                                    }
                                                    DropdownMenu(
                                                        expanded = gMenu,
                                                        onDismissRequest = { gMenu = false },
                                                        containerColor = CHigh,
                                                    ) {
                                                        DropdownMenuItem(
                                                            text = { Text("管理组内标签", style = T.bodySm, color = Accent) },
                                                            onClick = {
                                                                gMenu = false
                                                                managingTagGroup = grp
                                                            },
                                                        )
                                                        DropdownMenuItem(
                                                            text = { Text("适用角色范围", style = T.bodySm, color = Paper) },
                                                            onClick = {
                                                                gMenu = false
                                                                scopingTagGroup = grp
                                                            },
                                                        )
                                                        DropdownMenuItem(
                                                            text = { Text("重命名分组", style = T.bodySm, color = Paper) },
                                                            onClick = {
                                                                gMenu = false
                                                                renamingTagGroup = grp
                                                            },
                                                        )
                                                        DropdownMenuItem(
                                                            text = { Text("删除分组", style = T.bodySm, color = Warn) },
                                                            onClick = {
                                                                gMenu = false
                                                                deletingTagGroup = grp
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (!collapsed) {
                                        if (group.isEmpty() && grp != null) {
                                            item(key = "tag_grp_empty_${grp.id}") {
                                                Text(
                                                    "暂无标签，点此批量添加标签",
                                                    style = T.micro,
                                                    color = Accent,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .clickable(enabled = tags.writable) { managingTagGroup = grp }
                                                        .padding(horizontal = 6.dp, vertical = 6.dp),
                                                )
                                            }
                                        }
                                        items(group, key = { it.id }) { e ->
                                            TagRow(
                                                name = e.name,
                                                works = tagWorks[e.id] ?: 0,
                                                writable = tags.writable,
                                                canMerge = tagRows.size > 1,
                                                onClick = { onFilterTag(e.name) },
                                                onRename = { renamingTag = e },
                                                onMoveGroup = if (tags.groups.isNotEmpty()) ({ movingTag = e }) else null,
                                                onMerge = { mergingTag = e },
                                                onDelete = { deletingTag = e },
                                            )
                                        }
                                    }
                                }
                            } else {
                                tagGroups.forEach { (letter, group) ->
                                    val collapseKey = "ltr:$letter"
                                    val collapsed = collapseKey in collapsedTagGroupSet
                                    stickyHeader(key = "tag_hdr_$letter") {
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .background(Ink)
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { toggleTagGroupCollapse(collapseKey) }
                                                .padding(vertical = 5.dp, horizontal = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                if (collapsed) "▸" else "▾",
                                                style = T.micro,
                                                color = Muted,
                                            )
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                letter,
                                                style = T.label,
                                                color = Accent,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Spacer(Modifier.width(Space.xs))
                                            Text(
                                                "${group.size}",
                                                style = T.num,
                                                color = Muted,
                                            )
                                        }
                                    }
                                    if (!collapsed) {
                                        items(group, key = { it.id }) { e ->
                                            TagRow(
                                                name = e.name,
                                                works = tagWorks[e.id] ?: 0,
                                                writable = tags.writable,
                                                canMerge = tagRows.size > 1,
                                                onClick = { onFilterTag(e.name) },
                                                onRename = { renamingTag = e },
                                                onMoveGroup = null,
                                                onMerge = { mergingTag = e },
                                                onDelete = { deletingTag = e },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // ── 文件夹：顶部「稿库 | 副库」两段切换，2 列封面墙，共用右上角 ＋ 与排序 ──
                    else -> {
                        item(key = "folder_segment_switch") {
                            ChoiceTrack(
                                labels = listOf("稿库", "副库"),
                                index = folderSegment,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                                height = 40.dp,
                            ) { folderSegment = it }
                        }
                        if (folderSegment == 0) {
                            val userFolderItems = buildList<Triple<String?, String, Boolean>> {
                                userFolders.forEach { add(Triple(it.id, it.name, false)) }
                                if (summary.folder(null, nonArt = false).count > 0) add(Triple(null, "未分类", true))
                            }
                            if (userFolderItems.isEmpty()) {
                                item(key = "uf_empty") {
                                    EmptyHint("还没有稿库文件夹。\n点右上角 ＋ 建一个（比如「原创」「同人」）。")
                                }
                            } else {
                                val userFolderRows = userFolderItems.chunked(2)
                                items(userFolderRows.size, key = { idx -> "uf_row_${userFolderRows[idx].first().first ?: "unsorted"}" }) { rowIdx ->
                                    val pair = userFolderRows[rowIdx]
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        pair.forEach { (fid, fname, isMuted) ->
                                            val works = summary.folder(fid, nonArt = false)
                                            FolderCoverCard(
                                                name = fname,
                                                count = works.count,
                                                thumb = works.cover,
                                                lib = lib,
                                                muted = isMuted,
                                                onClick = { onOpenFolder(FolderTarget(fid, nonArt = false)) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        } else {
                            val nonArtItems = buildList<Triple<String?, String, Boolean>> {
                                nonArtFolders.forEach { add(Triple(it.id, it.name, false)) }
                                if (summary.folder(null, nonArt = true).count > 0) add(Triple(null, "未分类", true))
                            }
                            if (nonArtItems.isEmpty()) {
                                item(key = "naf_empty") {
                                    EmptyHint("还没有副库分类。\n点右上角 ＋ 新建一个分类。")
                                }
                            } else {
                                val nonArtRows = nonArtItems.chunked(2)
                                items(nonArtRows.size, key = { idx -> "naf_row_${nonArtRows[idx].first().first ?: "unsorted"}" }) { rowIdx ->
                                    val pair = nonArtRows[rowIdx]
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        pair.forEach { (fid, fname, isMuted) ->
                                            val works = summary.folder(fid, nonArt = true)
                                            FolderCoverCard(
                                                name = fname,
                                                count = works.count,
                                                thumb = works.cover,
                                                lib = lib,
                                                muted = isMuted,
                                                onClick = { onOpenFolder(FolderTarget(fid, nonArt = true)) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            when {
                page == 0 && (tax.worlds.isNotEmpty() || tax.roles.isNotEmpty()) -> {
                    ListScrollBar(
                        state = pageListState,
                        unit = "组",
                        fixedThumb = true,
                        bubbleText = { idx -> tax.worlds.getOrNull(idx)?.name ?: "未分世界观" },
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(top = 4.dp, bottom = 104.dp + navBottom),
                    )
                }
                page == 1 && artists.all.isNotEmpty() -> {
                    ListScrollBar(
                        state = pageListState,
                        unit = "位",
                        fixedThumb = true,
                        bubbleText = { idx ->
                            if (idx <= 1) "画师" else ""
                        },
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(top = 4.dp, bottom = 104.dp + navBottom),
                    )
                }
                page == 2 -> {
                    ListScrollBar(
                        state = pageListState,
                        unit = "项",
                        fixedThumb = true,
                        bubbleText = { idx ->
                            if (idx <= 1) "标签" else ""
                        },
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(top = 4.dp, bottom = 104.dp + navBottom),
                    )
                }
                page == 3 -> {
                    val activeList = if (folderSegment == 0) userFolders else nonArtFolders
                    ListScrollBar(
                        state = pageListState,
                        unit = "个",
                        fixedThumb = true,
                        bubbleText = { idx ->
                            activeList.getOrNull(((idx - 1) * 2).coerceAtLeast(0))?.name ?: "文件夹"
                        },
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(top = 4.dp, bottom = 104.dp + navBottom),
                    )
                }
            }
            }
        }
    }


    renamingArtist?.let { a ->
        ArtistNamesDialog(
            entity = a,
            onDismiss = { renamingArtist = null },
            onSave = { newPrimary, newAliases ->
                val err = artists.updateNames(a.id, newPrimary, newAliases)
                if (err == null) {
                    renamingArtist = null
                    toast(ctx, "已更新画师名称与别名")
                    onChanged()
                } else {
                    toast(ctx, err)
                }
            },
        )
    }

    mergingArtist?.let { a ->
        val targets = remember(artistRows, artistCounts, a.id) {
            artistRows
                .filter { it.id != a.id }
                .map { EntityMergeChoice(it.id, it.name, "${artistCounts[it.id] ?: 0} 件", artistCounts[it.id] ?: 0) }
        }
        EntityMergeDialog(
            kindLabel = "画师",
            intoName = a.name,
            works = artistCounts[a.id] ?: 0,
            targets = targets,
            onDismiss = { mergingArtist = null },
            onConfirm = { from ->
                mergingArtist = null
                val r = root
                if (r == null) {
                    toast(ctx, "演示库不能改")
                    return@EntityMergeDialog
                }
                scope.launch {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                        try {
                            val n = OperationJournal.run(r, "entity", "合并画师") {
                                EntityCommands.mergeArtist(r, artists, from.id, a.id)
                            }
                            toast(ctx, "已把「${from.name}」合并进来（$n 件）")
                            onChanged()
                        } catch (t: Throwable) {
                            toast(ctx, "合并失败：${t.message ?: t.javaClass.simpleName}")
                        }
                    }
                }
            },
        )
    }

    deletingArtist?.let { a ->
        val works = artistCounts[a.id] ?: 0
        EntityDeleteDialog(
            title = "删除画师「${a.name}」？",
            detail = "将从 $works 件稿件中移除该画师，保留其他合作画师",
            onDismiss = { deletingArtist = null },
            onConfirm = {
                deletingArtist = null
                val r = root
                if (r == null) {
                    toast(ctx, "演示库不能改")
                    return@EntityDeleteDialog
                }
                scope.launch {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                        try {
                            val n = OperationJournal.run(r, "entity", "删除画师「${a.name}」") {
                                EntityCommands.deleteArtist(r, artists, a.id)
                            }
                            if (artists.byId(a.id) != null) {
                                toast(ctx, "删除失败，检查库目录是否可写")
                                return@withContext
                            }
                            toast(ctx, if (n > 0) "已从 $n 件稿件中移除该画师" else "已删除")
                            onChanged()
                        } catch (t: Throwable) {
                            toast(ctx, "删除失败：${t.message ?: t.javaClass.simpleName}")
                        }
                    }
                }
            },
        )
    }

    renamingTag?.let { t ->
        TextPromptDialog(
            title = "重命名标签",
            hint = "标签名（不带 #）",
            initial = t.name,
            onDismiss = { renamingTag = null },
            onConfirm = { nm ->
                if (nm == t.name || tags.rename(t.id, nm)) {
                    renamingTag = null
                    if (nm != t.name) onChanged()
                } else toast(ctx, "改名未保存，请检查名称或同步状态")
            },
        )
    }

    mergingTag?.let { t ->
        val targets = remember(tagRows, tagWorks, t.id) {
            tagRows
                .filter { it.id != t.id }
                .map { EntityMergeChoice(it.id, "#${it.name}", "${tagWorks[it.id] ?: 0} 件", tagWorks[it.id] ?: 0) }
        }
        EntityMergeDialog(
            kindLabel = "标签",
            intoName = t.name,
            works = tagWorks[t.id] ?: 0,
            targets = targets,
            onDismiss = { mergingTag = null },
            onConfirm = { from ->
                mergingTag = null
                val r = root
                if (r == null) {
                    toast(ctx, "演示库不能改")
                    return@EntityMergeDialog
                }
                scope.launch {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                        try {
                            val n = OperationJournal.run(r, "entity", "合并标签") {
                                EntityCommands.mergeTag(r, tags, from.id, t.id)
                            }
                            toast(ctx, "已把「${from.name}」合并进来（$n 件）")
                            onChanged()
                        } catch (err: Throwable) {
                            toast(ctx, "合并失败：${err.message ?: err.javaClass.simpleName}")
                        }
                    }
                }
            },
        )
    }

    deletingTag?.let { t ->
        val works = tagWorks[t.id] ?: 0
        EntityDeleteDialog(
            title = "删除标签「#${t.name}」？",
            detail = "$works 件稿的标签「#${t.name}」会被移除（没有其他标签的会变成未填）",
            onDismiss = { deletingTag = null },
            onConfirm = {
                deletingTag = null
                val r = root
                if (r == null) {
                    toast(ctx, "演示库不能改")
                    return@EntityDeleteDialog
                }
                scope.launch {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                        try {
                            val n = OperationJournal.run(r, "entity", "删除标签「${t.name}」") {
                                EntityCommands.deleteTag(r, tags, t.id)
                            }
                            if (tags.byId(t.id) != null) {
                                toast(ctx, "删除失败，检查库目录是否可写")
                                return@withContext
                            }
                            toast(ctx, if (n > 0) "已删除，$n 件稿的标签已移除" else "已删除")
                            onChanged()
                        } catch (err: Throwable) {
                            toast(ctx, "删除失败：${err.message ?: err.javaClass.simpleName}")
                        }
                    }
                }
            },
        )
    }

    if (addingTagGroup) {
        TextPromptDialog(
            title = "新建标签分组",
            hint = "如 风格 / 构图 / 用途",
            initial = "",
            onDismiss = { addingTagGroup = false },
            onConfirm = { nm ->
                val g = tags.addGroup(nm)
                if (g != null) {
                    addingTagGroup = false
                    toast(ctx, "已创建分组「${g.name}」")
                    onChanged()
                } else {
                    toast(ctx, "创建失败：分组名已存在或目录不可写")
                }
            },
        )
    }

    renamingTagGroup?.let { g ->
        TextPromptDialog(
            title = "重命名分组",
            hint = "分组名",
            initial = g.name,
            onDismiss = { renamingTagGroup = null },
            onConfirm = { nm ->
                if (nm == g.name || tags.renameGroup(g.id, nm)) {
                    renamingTagGroup = null
                    if (nm != g.name) onChanged()
                } else toast(ctx, "改名未保存，请检查名称或同步状态")
            },
        )
    }

    deletingTagGroup?.let { g ->
        val cnt = tags.all.count { it.groupId == g.id }
        EntityDeleteDialog(
            title = "删除分组「${g.name}」？",
            detail = if (cnt > 0) "组内 $cnt 个标签会回到「未分组」，不会删除标签本身" else "分组将被删除",
            onDismiss = { deletingTagGroup = null },
            onConfirm = {
                deletingTagGroup = null
                if (tags.deleteGroup(g.id)) {
                    toast(ctx, "已删除分组「${g.name}」")
                    onChanged()
                } else {
                    toast(ctx, "删除失败，检查库目录是否可写")
                }
            },
        )
    }

    managingTagGroup?.let { g ->
        TagGroupMembersDialog(
            group = g,
            tags = tags,
            tagWorks = tagWorks,
            onDismiss = { managingTagGroup = null },
            onConfirm = { pickedIds ->
                if (tags.setGroupMembers(g.id, pickedIds)) {
                    managingTagGroup = null
                    toast(ctx, "已更新「${g.name}」（${pickedIds.size} 个标签）")
                    onChanged()
                } else {
                    toast(ctx, "保存失败，检查库目录是否可写")
                }
            },
        )
    }

    scopingTagGroup?.let { g ->
        TagGroupRoleScopeDialog(
            group = g,
            tax = tax,
            onDismiss = { scopingTagGroup = null },
            onConfirm = { roleIds ->
                if (tags.setGroupRoles(g.id, roleIds)) {
                    scopingTagGroup = null
                    toast(
                        ctx,
                        if (roleIds.isEmpty()) "「${g.name}」已设为全局通用"
                        else "「${g.name}」已设为仅对 ${roleIds.size} 位角色生效",
                    )
                    onChanged()
                } else {
                    toast(ctx, "保存失败，检查库目录是否可写")
                }
            },
        )
    }

    movingTag?.let { t ->
        AlertDialog(
            onDismissRequest = { movingTag = null },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("移动「#${t.name}」到分组", style = T.titleSm, color = Paper) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    @Composable
                    fun GroupPickRow(label: String, selected: Boolean, onPick: () -> Unit) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) AccentC else CHigh)
                                .border(1.dp, if (selected) AccentC2 else Outline, RoundedCornerShape(12.dp))
                                .clickable(onClick = onPick)
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                label,
                                style = T.bodySm,
                                color = if (selected) Accent else Paper,
                                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) GIcon(GI.Check, Accent, size = 14.dp, strokeWidth = 2f)
                        }
                    }
                    GroupPickRow("未分组", selected = t.groupId == null) {
                        if (tags.setTagGroup(t.id, null)) {
                            movingTag = null
                            onChanged()
                        } else toast(ctx, "移动未保存，请刷新后重试")
                    }
                    tags.groups.forEach { g ->
                        GroupPickRow(g.name, selected = t.groupId == g.id) {
                            if (tags.setTagGroup(t.id, g.id)) {
                                movingTag = null
                                onChanged()
                            } else toast(ctx, "移动未保存，请刷新后重试")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { movingTag = null }) {
                    Text("取消", style = T.body, color = Muted)
                }
            },
        )
    }

    AppModalSheetHost(
        visible = orderingTagGroups,
        onDismiss = { orderingTagGroups = false },
    ) {
        val items = remember(tags.groups, tags.all) {
            val groupCounts = tags.all.groupingBy { it.groupId }.eachCount()
            tags.groups.map { g ->
                val cnt = groupCounts[g.id] ?: 0
                OrderSheetItem(g.id, g.name, "$cnt 个标签")
            }
        }
        EntityOrderSheet(
            title = "排序 · 标签分组",
            subtitle = "按住任意一行拖动。这个顺序会影响分类、筛选与标签选择器里的分组先后。",
            items = items,
            showAvatar = false,
            onDismiss = { orderingTagGroups = false },
            onSave = { ordered ->
                if (tags.reorderGroups(ordered)) {
                    orderingTagGroups = false
                    onChanged()
                } else toast(ctx, "顺序未保存，请刷新后重试")
            },
        )
    }

    AppModalSheetHost(
        visible = orderingWorlds,
        onDismiss = { orderingWorlds = false },
    ) {
        val items = remember(tax.worlds, byWorld, summary) {
            tax.worlds.map { w ->
                val rc = byWorld[w.id].orEmpty().size
                val wc = summary.worlds[w.id] ?: 0
                OrderSheetItem(w.id, w.name, "$rc 个角色 · $wc 件")
            }
        }
        EntityOrderSheet(
            title = "排序 · 世界观",
            subtitle = "按住任意一行拖动。这个顺序会影响分类页与筛选里的世界观先后。",
            items = items,
            showAvatar = false,
            onDismiss = { orderingWorlds = false },
            onSave = { ordered ->
                if (tax.reorderWorlds(ordered)) {
                    orderingWorlds = false
                    onChanged()
                } else toast(ctx, "顺序未保存，请刷新后重试")
            },
        )
    }

    AppModalSheetHost(
        visible = orderingFolders,
        onDismiss = { orderingFolders = false },
    ) {
        val items = remember(userFolders, summary) {
            userFolders.map { f ->
                val wc = summary.folder(f.id, nonArt = false).count
                OrderSheetItem(f.id, f.name, "$wc 件稿件")
            }
        }
        EntityOrderSheet(
            title = "排序 · 文件夹",
            subtitle = "按住任意一行拖动。这个顺序会影响分类页与筛选里的文件夹先后。",
            items = items,
            showAvatar = false,
            onDismiss = { orderingFolders = false },
            onSave = { ordered ->
                if (folders.reorder(ordered)) {
                    orderingFolders = false
                    onChanged()
                } else toast(ctx, "顺序未保存，请刷新后重试")
            },
        )
    }

    AppModalSheetHost(
        visible = orderingNonArtFolders,
        onDismiss = { orderingNonArtFolders = false },
    ) {
        val items = remember(nonArtFolders, summary) {
            nonArtFolders.map { f ->
                val wc = summary.folder(f.id, nonArt = true).count
                OrderSheetItem(f.id, f.name, "$wc 件")
            }
        }
        EntityOrderSheet(
            title = "排序 · 非稿件分类",
            subtitle = "长按拖动调整顺序",
            items = items,
            showAvatar = false,
            onDismiss = { orderingNonArtFolders = false },
            onSave = { ordered ->
                if (folders.reorderNonArt(ordered)) {
                    orderingNonArtFolders = false
                    onChanged()
                } else toast(ctx, "顺序未保存，请刷新后重试")
            },
        )
    }

    if (addWorld) {
        TextPromptDialog(
            title = "新建世界观",
            hint = "奇幻世界 / 星海纪元 / 现代都市…",
            onDismiss = { addWorld = false },
            onConfirm = { name ->
                if (runCatching { tax.addWorld(name) }.isFailure) {
                    toast(ctx, "世界观未保存，请先刷新稿库并核对分类")
                    return@TextPromptDialog
                }
                addWorld = false
                onChanged()
            },
        )
    }

    if (addFolder) {
        TextPromptDialog(
            title = "新建文件夹",
            hint = "分类名（就是导出时的文件夹名）",
            onDismiss = { addFolder = false },
            onConfirm = { name ->
                if (folders.ensure(name) != null) {
                    addFolder = false
                    onChanged()
                } else toast(ctx, "新建失败，请检查名称或同步状态")
            },
        )
    }

    if (addNonArtFolder) {
        TextPromptDialog(
            title = "新建非稿件分类",
            hint = "例如：周边 / 表情包 / 参考图（导出时按此建文件夹）",
            onDismiss = { addNonArtFolder = false },
            onConfirm = { name ->
                if (folders.ensureNonArt(name) != null) {
                    addNonArtFolder = false
                    onChanged()
                } else toast(ctx, "新建失败，请检查名称或同步状态")
            },
        )
    }


}

@Composable
private fun EmptyHint(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 26.dp)) {
        Text(text, style = T.body, color = Muted, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

/** 世界观二级页的目标；worldId = null 表示「未归入世界观」这个虚拟分组 */
data class WorldTarget(val worldId: String?)

/** 归档文件夹二级页的目标；folderId = null 表示「未分类」，nonArt 区分稿库/副库未分类 */
data class FolderTarget(val folderId: String?, val nonArt: Boolean = false)
