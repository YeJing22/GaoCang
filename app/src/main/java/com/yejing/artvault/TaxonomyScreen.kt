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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.yejing.artvault.browse.FolderCoverCard
import com.yejing.artvault.ui.component.ChipPill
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
    tagListState: LazyListState = rememberLazyListState(),
    visionTick: Int = 0,
    onOpenVisionTag: (String) -> Unit = {},
    onOpenVisionIndex: () -> Unit = {},
    onVisionChanged: () -> Unit = {},
    onBack: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    BackHandler { onBack() }

    var addWorld by remember { mutableStateOf(false) }
    var orderingWorlds by remember { mutableStateOf(false) }
    var addFolder by remember { mutableStateOf(false) }
    var addNonArtFolder by remember { mutableStateOf(false) }
    var orderingFolders by remember { mutableStateOf(false) }
    var orderingNonArtFolders by remember { mutableStateOf(false) }
    var visionQuery by remember { mutableStateOf("") }
    var visionShowHidden by remember { mutableStateOf(false) }
    var editingVisionAlias by remember { mutableStateOf<VisionTagger.AggregatedTag?>(null) }
    var appendingVisionTag by remember { mutableStateOf<VisionTagger.AggregatedTag?>(null) }
    var appendVisionBusy by remember { mutableStateOf<Busy?>(null) }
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

    // 文件夹分组：普通稿件文件夹在上，非稿件二级分类（制品 / 捏人 / 表格 / 自定义）在下
    val userFolders = remember(folders.all) { folders.artworkFolders }
    val nonArtFolders = remember(folders.all) { folders.nonArtFolders }

    // 「未分类」（folder_id 为空）的稿件：导出时会落到「未分类」目录，这里必须能看见、能点进去筛，
    // 否则这批稿在任何文件夹展柜里都不出现。放在 LazyColumn 外面算——LazyListScope 里不能调 remember。
    val unsorted = remember(arts) {
        arts.filter { it.folderId == null }.sortedByDescending { Dates.sortKey(it.receivedAt) }
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val counted = remember(arts) { arts.countedOnly() }

    // 画师：件数与花费。没填画师的稿件不进统计（那批在「待整理」里算缺口）
    val artistWorks = remember(counted) {
        val n = HashMap<String, Int>()
        val sum = HashMap<String, Long>()
        counted.forEach { a ->
            a.allArtistIds.forEach { id ->
                n[id] = (n[id] ?: 0) + 1
                a.artistShareFor(id)?.let { sum[id] = (sum[id] ?: 0L) + it }
            }
        }
        n to sum
    }
    // 标签：被多少件稿用过。与主库默认筛选（kind = Artwork）同一把尺子
    val tagWorks = remember(counted) {
        val m = HashMap<String, Int>()
        counted.forEach { a -> a.tagIds.forEach { m[it] = (m[it] ?: 0) + 1 } }
        m
    }

    val hasVisionTags = remember(root, visionTick) { VisionTagger.hasSyncData(root) }
    val sections = listOf("世界观·角色", "画师", "标签", "文件夹")
    val pager = rememberPagerState(initialPage = if (resumeTagPage) 2 else 0) { sections.size }
    val tab = pager.currentPage
    var showRecognized by remember(root, hasVisionTags) { mutableStateOf(false) }
    val visionList = rememberLazyListState()
    val lists = listOf(rememberLazyListState(), rememberLazyListState(), tagListState, rememberLazyListState())
    val needVision = showRecognized && (tab == 2 || pager.targetPage == 2 || pager.isScrollInProgress)
    val visionTags = remember(root, arts, tags, visionTick, visionShowHidden, needVision) {
        if (!needVision) emptyList()
        else VisionTagger.aggregateTags(ctx, root, arts, tags, showHidden = visionShowHidden)
    }
    val visionHiddenCount = remember(root, visionTick, needVision) {
        if (!needVision) 0
        else VisionTagger.hiddenCount(ctx, root)
    }
    val filteredVisionTags = remember(visionTags, visionQuery) {
        val q = visionQuery.trim().lowercase()
        if (q.isEmpty()) visionTags
        else visionTags.filter { item ->
            item.display.lowercase().contains(q) ||
                item.raw.lowercase().contains(q) ||
                item.raw.replace('_', ' ').lowercase().contains(q) ||
                item.customAlias.lowercase().contains(q) ||
                item.builtinZh.lowercase().contains(q)
        }
    }
    // 避免切到「分类」Tab 首帧在主线程同步跑数百项 ICU Collator 造成转场掉帧
    val needEntityData = tab in 1..2 || pager.isScrollInProgress
    val artistRows = remember(needEntityData, artists.all, artistWorks) {
        if (!needEntityData) emptyList()
        else artists.all.sortedByDescending { artistWorks.first[it.id] ?: 0 }
    }
    val artistGroups = remember(needEntityData, artists.all) {
        if (!needEntityData) emptyList() else groupByInitial(artists.all) { it.name }
    }
    val maxArtistWorks = remember(needEntityData, artistWorks) {
        if (!needEntityData) 0 else artistWorks.first.values.maxOrNull() ?: 0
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

    // 每个角色名下的稿件数（世界观卡片上「N 件」用它，只算普通稿）
    val roleCount = remember(counted) {
        val cnt = HashMap<String, Int>()
        counted.forEach { a -> a.roleIds.forEach { cnt[it] = (cnt[it] ?: 0) + 1 } }
        cnt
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
                        3 -> { { addFolder = true } }
                        else -> null
                    }
                    val onSort: (() -> Unit)? = when {
                        tab == 0 && tax.worlds.size > 1 -> { { orderingWorlds = true } }
                        tab == 3 && userFolders.size > 1 -> { { orderingFolders = true } }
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
            val recognized = page == 2 && showRecognized
            val pageListState = if (recognized) visionList else lists[page]
            Column(Modifier.fillMaxSize()) {
                if (page == 2 && hasVisionTags) {
                    AppSpringSegmentBar(
                        labels = listOf("我的标签", "识别标签"),
                        selectedIndex = if (recognized) 1 else 0,
                        onSelect = { showRecognized = it == 1 },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                androidx.compose.runtime.key(recognized) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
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
                            val roles = tax.rolesOf(w.id)
                            val works = remember(counted, w.id) { counted.count { it.worldId == w.id } }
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
                        val orphans = tax.rolesOf(null)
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
                        if (page == 2 && (recognized || allTagSectionKeys.size > 1 || tags.writable)) item(key = "tag_tools") {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Space.xs),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val count = if (recognized) filteredVisionTags.size else tagRows.size
                                Text("$count 个标签", Modifier.weight(1f), style = T.label, color = Muted)
                                if (recognized) {
                                    Text(
                                        "视觉索引 ›",
                                        style = T.micro,
                                        color = Accent,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(CHigh)
                                            .clickable(onClick = onOpenVisionIndex)
                                            .padding(horizontal = 9.dp, vertical = 5.dp),
                                    )
                                } else {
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
                                                .clickable { addingTagGroup = true },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            GIcon(GI.Plus, Accent, size = 14.dp, strokeWidth = 2.1f)
                                        }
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
                                        works = artistWorks.first[e.id] ?: 0,
                                        spend = artistWorks.second[e.id],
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
                        } else if (!recognized) {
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
                        } else {
                            // ── 识别打标：外置 AI 语义标签聚合管理 ──
                            item(key = "vision_tag_bar") {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .height(36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(CardBg)
                                            .border(0.8.dp, Outline, RoundedCornerShape(10.dp))
                                            .padding(horizontal = 10.dp),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        if (visionQuery.isEmpty()) {
                                            Text("筛选中文或英文标签…", style = T.micro, color = Muted, maxLines = 1)
                                        }
                                        BasicTextField(
                                            value = visionQuery,
                                            onValueChange = { visionQuery = it },
                                            singleLine = true,
                                            textStyle = T.bodySm.copy(color = Paper),
                                            cursorBrush = SolidColor(Accent),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                    ChipPill(
                                        if (visionHiddenCount > 0) "已屏蔽 ($visionHiddenCount)" else "已屏蔽",
                                        selected = visionShowHidden,
                                    ) {
                                        visionShowHidden = !visionShowHidden
                                    }
                                }
                            }

                            if (filteredVisionTags.isEmpty()) {
                                item(key = "vision_tag_empty") {
                                    EmptyHint(
                                        when {
                                            visionShowHidden -> "还没有屏蔽任何识别标签。"
                                            visionQuery.isNotBlank() -> "没有匹配「$visionQuery」的识别标签。"
                                            else -> "还没有识别打标数据。\n可在电脑端运行 WD14 同步，或点右上角「视觉索引」配置外置模型扫描。"
                                        },
                                    )
                                }
                            } else {
                                items(filteredVisionTags, key = { "vtag_${it.raw}" }) { item ->
                                    VisionTagRow(
                                        item = item,
                                        onOpen = { onOpenVisionTag(item.raw) },
                                        onEditAlias = { editingVisionAlias = item },
                                        onAppendTags = { appendingVisionTag = item },
                                        onToggleHide = {
                                            VisionTagger.setHidden(ctx, root, item.raw, !item.hidden)
                                            onVisionChanged()
                                            toast(
                                                ctx,
                                                if (item.hidden) "已恢复显示「${item.display}」" else "已屏蔽「${item.display}」",
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // ── 文件夹：复用副库 2 列封面墙 ──
                    else -> {
                        if (userFolders.isEmpty() && nonArtFolders.isEmpty() && unsorted.isEmpty()) {
                            item {
                                EmptyHint("还没有文件夹。\n点右上角 ＋ 建一个（比如「原创」「同人」），导相册时按它建目录。")
                            }
                        } else {
                            item(key = "folder_export_hint") {
                                Text(
                                    "导出相册时按归档文件夹建一级目录；未归档稿件落入「未分类」",
                                    style = T.micro,
                                    color = Muted,
                                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 2.dp),
                                )
                            }
                        }
                        val userFolderItems = buildList<Triple<String?, String, Boolean>> {
                            userFolders.forEach { add(Triple(it.id, it.name, false)) }
                            if (unsorted.isNotEmpty()) add(Triple(null, "未分类", true))
                        }
                        val userFolderRows = userFolderItems.chunked(2)
                        items(userFolderRows.size, key = { idx -> "uf_row_${userFolderRows[idx].first().first ?: "unsorted"}" }) { rowIdx ->
                            val pair = userFolderRows[rowIdx]
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                pair.forEach { (fid, fname, isMuted) ->
                                    val works = remember(arts, fid, unsorted) {
                                        if (fid == null) unsorted
                                        else arts.filter { it.folderId == fid }
                                            .sortedByDescending { Dates.sortKey(it.receivedAt) }
                                    }
                                    FolderCoverCard(
                                        name = fname,
                                        count = works.size,
                                        thumb = works.firstOrNull()?.primary,
                                        lib = lib,
                                        muted = isMuted,
                                        onClick = { onOpenFolder(FolderTarget(fid)) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                        item(key = "folder_nonart_hdr") {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp, bottom = 2.dp, start = 4.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("副库分类（导出二级文件夹）", style = T.micro, color = Muted)
                                Spacer(Modifier.width(Space.s))
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(1.dp)
                                        .background(OutlineSoft),
                                )
                                if (nonArtFolders.size > 1 && folders.writable) {
                                    Spacer(Modifier.width(Space.s))
                                    Text(
                                        "排序",
                                        style = T.micro,
                                        color = OnMid,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(CardBg)
                                            .border(0.8.dp, Outline, RoundedCornerShape(50))
                                            .clickable { orderingNonArtFolders = true }
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                    )
                                }
                                Spacer(Modifier.width(Space.xs))
                                Text(
                                    "＋自定义分类",
                                    style = T.micro,
                                    color = Accent,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(AccentC)
                                        .clickable { addNonArtFolder = true }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                        val nonArtRows = nonArtFolders.chunked(2)
                        items(nonArtRows.size, key = { idx -> "naf_row_${nonArtRows[idx].first().id}" }) { rowIdx ->
                            val pair = nonArtRows[rowIdx]
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                pair.forEach { f ->
                                    val works = remember(arts, f.id) {
                                        arts.filter { it.folderId == f.id }
                                            .sortedByDescending { Dates.sortKey(it.receivedAt) }
                                    }
                                    FolderCoverCard(
                                        name = f.name,
                                        count = works.size,
                                        thumb = works.firstOrNull()?.primary,
                                        lib = lib,
                                        onClick = { onOpenFolder(FolderTarget(f.id)) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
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
                page == 2 && !recognized -> {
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
                recognized && filteredVisionTags.isNotEmpty() -> {
                    ListScrollBar(
                        state = pageListState,
                        unit = "个",
                        fixedThumb = true,
                        bubbleText = { idx ->
                            // 前 2 项为顶栏胶囊行和筛选框行，偏移 2 对应到具体识别标签
                            val item = filteredVisionTags.getOrNull((idx - 2).coerceAtLeast(0))
                            if (item != null) "${item.display} · ${item.arts.size} 件" else ""
                        },
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(top = 4.dp, bottom = 104.dp + navBottom),
                    )
                }
                page == 3 -> {
                    ListScrollBar(
                        state = pageListState,
                        unit = "个",
                        fixedThumb = true,
                        bubbleText = { idx ->
                            folders.all.getOrNull((idx - 1).coerceAtLeast(0))?.name ?: "文件夹"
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
        val targets = remember(artistRows, artistWorks, a.id) {
            artistRows
                .filter { it.id != a.id }
                .map { EntityMergeChoice(it.id, it.name, "${artistWorks.first[it.id] ?: 0} 件", artistWorks.first[it.id] ?: 0) }
        }
        EntityMergeDialog(
            kindLabel = "画师",
            intoName = a.name,
            works = artistWorks.first[a.id] ?: 0,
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
        val works = artistWorks.first[a.id] ?: 0
        EntityDeleteDialog(
            title = "删除画师「${a.name}」？",
            detail = "$works 件稿的画师会变成未填",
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
                            toast(ctx, if (n > 0) "已删除，$n 件稿的画师已变成未填" else "已删除")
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
                if (nm.isNotBlank()) {
                    // 撞名会被拒：两个标签合成一个身份是有损操作，不能靠改名顺手完成
                    if (tags.rename(t.id, nm)) onChanged() else toast(ctx, "改名失败：这个标签已经存在")
                }
                renamingTag = null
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

    editingVisionAlias?.let { vt ->
        VisionTagAliasDialog(
            rawTag = vt.raw,
            currentAlias = vt.customAlias,
            builtinZh = vt.builtinZh,
            onDismiss = { editingVisionAlias = null },
            onSave = { alias ->
                VisionTagger.setAlias(ctx, root, vt.raw, alias)
                editingVisionAlias = null
                onVisionChanged()
                toast(ctx, "已更新显示名")
            },
        )
    }

    appendingVisionTag?.let { vt ->
        val r = root
        if (r != null) {
            VisionTagAppendDialog(
                defaultTag = vt.display,
                targetCount = vt.arts.size,
                onDismiss = { appendingVisionTag = null },
                onConfirm = { tagNames ->
                    appendingVisionTag = null
                    val total = vt.arts.size
                    scope.launch {
                        appendVisionBusy = Busy("正在追加标签", 0, total)
                        val n = try {
                            VisionTagger.appendFormalTags(r, vt.arts, tagNames, artists, tags, tax) { done, t ->
                                val step = if (t <= 30) 1 else 5
                                if (done % step == 0 || done == t) {
                                    scope.launch { appendVisionBusy = Busy("正在追加标签", done, t) }
                                }
                            }
                        } finally {
                            appendVisionBusy = null
                        }
                        onChanged()
                        val joined = tagNames.joinToString(" ") { "#$it" }
                        toast(ctx, "已为 $n 件稿件追加 $joined（可撤销）")
                    }
                },
            )
        } else {
            LaunchedEffect(vt) {
                appendingVisionTag = null
                toast(ctx, "演示库不能写入正式标签")
            }
        }
    }

    BusyOverlay(state = appendVisionBusy)

    if (addingTagGroup) {
        TextPromptDialog(
            title = "新建标签分组",
            hint = "如 风格 / 构图 / 用途",
            initial = "",
            onDismiss = { addingTagGroup = false },
            onConfirm = { nm ->
                addingTagGroup = false
                if (nm.isBlank()) return@TextPromptDialog
                val g = tags.addGroup(nm)
                if (g != null) {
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
                renamingTagGroup = null
                if (nm.isBlank() || nm.trim() == g.name) return@TextPromptDialog
                if (tags.renameGroup(g.id, nm)) {
                    onChanged()
                } else {
                    toast(ctx, "改名失败：这个分组名已经存在")
                }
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
                managingTagGroup = null
                if (tags.setGroupMembers(g.id, pickedIds)) {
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
                scopingTagGroup = null
                if (tags.setGroupRoles(g.id, roleIds)) {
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
                        movingTag = null
                        if (tags.setTagGroup(t.id, null)) onChanged()
                    }
                    tags.groups.forEach { g ->
                        GroupPickRow(g.name, selected = t.groupId == g.id) {
                            movingTag = null
                            if (tags.setTagGroup(t.id, g.id)) onChanged()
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
            tags.groups.map { g ->
                val cnt = tags.all.count { it.groupId == g.id }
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
                orderingTagGroups = false
                tags.reorderGroups(ordered)
                onChanged()
            },
        )
    }

    AppModalSheetHost(
        visible = orderingWorlds,
        onDismiss = { orderingWorlds = false },
    ) {
        val items = remember(tax.worlds, tax.roles, counted) {
            tax.worlds.map { w ->
                val rc = tax.rolesOf(w.id).size
                val wc = counted.count { it.worldId == w.id }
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
                orderingWorlds = false
                tax.reorderWorlds(ordered)
                onChanged()
            },
        )
    }

    AppModalSheetHost(
        visible = orderingFolders,
        onDismiss = { orderingFolders = false },
    ) {
        val items = remember(userFolders, arts) {
            userFolders.map { f ->
                val wc = arts.count { it.folderId == f.id }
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
                orderingFolders = false
                folders.reorder(ordered)
                onChanged()
            },
        )
    }

    AppModalSheetHost(
        visible = orderingNonArtFolders,
        onDismiss = { orderingNonArtFolders = false },
    ) {
        val items = remember(nonArtFolders, arts) {
            nonArtFolders.map { f ->
                val wc = arts.count { it.folderId == f.id }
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
                orderingNonArtFolders = false
                folders.reorderNonArt(ordered)
                onChanged()
            },
        )
    }

    if (addWorld) {
        TextPromptDialog(
            title = "新建世界观",
            hint = "奇幻世界 / 星海纪元 / 现代都市…",
            onDismiss = { addWorld = false },
            onConfirm = { name ->
                tax.addWorld(name)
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
                addFolder = false
                if (folders.ensure(name) == null) toast(ctx, "新建失败，检查库目录是否可写")
                onChanged()
            },
        )
    }

    if (addNonArtFolder) {
        TextPromptDialog(
            title = "新建非稿件分类",
            hint = "例如：周边 / 表情包 / 参考图（导出时按此建文件夹）",
            onDismiss = { addNonArtFolder = false },
            onConfirm = { name ->
                addNonArtFolder = false
                if (folders.ensureNonArt(name) == null) toast(ctx, "新建失败，检查库目录是否可写或名称重复")
                onChanged()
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


/**
 * 世界观卡：外框和展柜一致（标题居中 + 数量），但里面装的是**角色头像**——
 * 「这个世界观下有哪些角色」只有这里能一眼看全，换成稿件缩略图就把这个能力弄丢了。
 * 头像 4 个一排，全部列出（不截断）；点卡片回稿库筛该世界观，点头像进角色页。
 */
/**
 * 世界观大卡（R5，方案 B）：卡头是世界观本身，卡内是这个世界观下的角色。
 *
 * 两个入口各管一件事：
 * - 点卡头那一行 → 世界观页（改名 / 删世界 / 调角色顺序 / 移动角色 / 看该世界全部稿件）
 * - 点头像 → 角色页（这个角色的全部稿件）
 *
 * 为什么是「卡」而不是「细线分隔的连续网格」：世界观是这张卡的主体，
 * 视线先落到「这是哪个世界」，再往下扫角色。细线那版里世界观只剩一行字，压不住。
 */
/**
 * 画师行：圆形首字 + 名字（有别名时跟一行）+ 件数与花费。
 *
 * 不在这里放「打开主页」按钮——点整行进画师页，主页链接在那一页。
 * 行内再塞一个外链按钮，既难点又容易误触（它是往浏览器跳的动作）。
 */
@Composable
private fun ArtistRow(
    name: String,
    aliases: List<String>,
    works: Int,
    spend: Long?,
    writable: Boolean,
    canMerge: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onMerge: () -> Unit,
    onDelete: () -> Unit,
    /** 全表最大件数：调用方算一次传进来，别在每一行里对全表求 max */
    maxWorks: Int,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardBg)
            .border(1.dp, RimBrush, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(AccentC),
            contentAlignment = Alignment.Center,
        ) {
            Text(name.take(1), style = T.label, color = Accent)
        }
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f)) {
            Text(
                name,
                style = T.body,
                color = Paper,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (aliases.isNotEmpty()) {
                Text(
                    aliases.joinToString(" / "),
                    style = T.micro,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (maxWorks > 0) {
                // 花费占比细条：只在没有别名时出现，别名那一行信息更重
                Spacer(Modifier.height(5.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.5.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(CHigh),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth((works.toFloat() / maxWorks).coerceIn(0f, 1f))
                            .height(1.5.dp)
                            .background(Accent.copy(alpha = 0.7f)),
                    )
                }
            }
        }
        val hidePrices = LocalHidePrices.current
        Column(horizontalAlignment = Alignment.End) {
            Text("$works 件", style = T.micro, color = OnMid)
            Text(
                if (spend != null) (if (hidePrices) "¥****" else "¥$spend") else "价格未填",
                style = T.micro,
                color = if (spend != null) Accent else Muted,
            )
        }
        if (writable) {
            Spacer(Modifier.width(Space.xxs))
            RowMoreMenu(
                canMerge = canMerge,
                onRename = onRename,
                onMerge = onMerge,
                onDelete = onDelete,
            )
        } else {
            Text("›", style = T.label, color = Muted, modifier = Modifier.padding(start = 6.dp, end = 6.dp))
        }
    }
}

/**
 * 标签行：#名字 + 用过多少件 + 「⋯」（重命名 / 合并进… / 删除）。
 */
@Composable
private fun TagRow(
    name: String,
    works: Int,
    writable: Boolean,
    canMerge: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onMoveGroup: (() -> Unit)? = null,
    onMerge: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardBg)
            .border(1.dp, RimBrush, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "#$name",
            style = T.body,
            color = Paper,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text("$works 件", style = T.micro, color = Muted)
        if (writable) {
            Spacer(Modifier.width(Space.xs))
            RowMoreMenu(
                canMerge = canMerge,
                onRename = onRename,
                onMoveGroup = onMoveGroup,
                onMerge = onMerge,
                onDelete = onDelete,
            )
        }
    }
}

@Composable
private fun TagGroupMembersDialog(
    group: TagGroup,
    tags: TagBook,
    tagWorks: Map<String, Int>,
    onDismiss: () -> Unit,
    onConfirm: (Set<String>) -> Unit,
) {
    var picked by remember(group.id) {
        mutableStateOf(tags.all.filter { it.groupId == group.id }.mapTo(HashSet()) { it.id }.toSet())
    }
    var query by remember(group.id) { mutableStateOf("") }
    val groupNameById = remember(tags.groups) { tags.groups.associate { it.id to it.name } }
    // 排序固定：原组内 → 未分组 → 其他分组，勾选过程中列表不跳动
    val allSorted = remember(tags.all, group.id) {
        val collator = java.text.Collator.getInstance(java.util.Locale.CHINA)
        tags.all.sortedWith { a, b ->
            val ra = when (a.groupId) {
                group.id -> 0
                null -> 1
                else -> 2
            }
            val rb = when (b.groupId) {
                group.id -> 0
                null -> 1
                else -> 2
            }
            if (ra != rb) ra - rb else collator.compare(a.name, b.name)
        }
    }
    val q = query.trim()
    val filtered = remember(allSorted, q) {
        if (q.isEmpty()) allSorted
        else allSorted.filter { t ->
            t.name.contains(q, ignoreCase = true) || t.aliases.any { it.contains(q, ignoreCase = true) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("管理分组「${group.name}」", style = T.titleSm, color = Paper) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CHigh)
                        .border(1.dp, Outline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                "搜索标签（共 ${allSorted.size} 个）",
                                style = T.bodySm,
                                color = Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        androidx.compose.foundation.text.BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = T.bodySm.copy(color = Paper),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(Accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (query.isNotEmpty()) {
                        Spacer(Modifier.width(Space.xs))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { query = "" }
                                .padding(4.dp),
                        ) {
                            GIcon(GI.Close, Muted, size = 14.dp, strokeWidth = 2f)
                        }
                    }
                }
                Spacer(Modifier.height(Space.xs))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "已选 ${picked.size} 个",
                        style = T.micro,
                        color = Accent,
                        modifier = Modifier.weight(1f),
                    )
                    if (picked.isNotEmpty()) {
                        Text(
                            "清空",
                            style = T.micro,
                            color = Muted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { picked = emptySet() }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Spacer(Modifier.height(Space.s))
                if (allSorted.isEmpty()) {
                    Text("库里还没有标签", style = T.micro, color = Muted)
                } else if (filtered.isEmpty()) {
                    Text("没有匹配的标签", style = T.micro, color = Muted)
                } else {
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        items(filtered, key = { it.id }) { t ->
                            val on = t.id in picked
                            val otherGroup = if (t.groupId != null && t.groupId != group.id) {
                                groupNameById[t.groupId]
                            } else null
                            val works = tagWorks[t.id] ?: 0
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (on) AccentC else CHigh)
                                    .clickable {
                                        picked = if (on) picked - t.id else picked + t.id
                                    }
                                    .padding(horizontal = 13.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "#${t.name}",
                                        style = T.bodySm,
                                        color = if (on) Accent else Paper,
                                        fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (otherGroup != null) {
                                        Text(
                                            "当前：$otherGroup",
                                            style = T.micro,
                                            color = Muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (works > 0) {
                                    Spacer(Modifier.width(Space.s))
                                    Text(
                                        "$works 件",
                                        style = T.micro,
                                        color = if (on) Accent else Muted,
                                    )
                                }
                                if (on) {
                                    Spacer(Modifier.width(Space.xs))
                                    GIcon(GI.Check, Accent, size = 14.dp, strokeWidth = 2f)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(picked) }) {
                Text("确定", style = T.body, color = Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = T.body, color = Muted)
            }
        },
    )
}

@Composable
private fun RowMoreMenu(
    canMerge: Boolean,
    onRename: () -> Unit,
    onMoveGroup: (() -> Unit)? = null,
    onMerge: () -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable { open = true },
            contentAlignment = Alignment.Center,
        ) {
            GIcon(GI.More, Muted, size = 16.dp)
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = CHigh,
        ) {
            DropdownMenuItem(
                text = { Text("重命名", style = T.bodySm, color = Paper) },
                onClick = {
                    open = false
                    onRename()
                },
            )
            if (onMoveGroup != null) {
                DropdownMenuItem(
                    text = { Text("移至分组", style = T.bodySm, color = Paper) },
                    onClick = {
                        open = false
                        onMoveGroup()
                    },
                )
            }
            DropdownMenuItem(
                text = {
                    Text(
                        "合并其他",
                        style = T.bodySm,
                        color = if (canMerge) Paper else Muted,
                    )
                },
                enabled = canMerge,
                onClick = {
                    open = false
                    onMerge()
                },
            )
            DropdownMenuItem(
                text = { Text("删除", style = T.bodySm, color = Warn) },
                onClick = {
                    open = false
                    onDelete()
                },
            )
        }
    }
}

@Composable
private fun WorldCard(
    title: String,
    sub: String,
    roles: List<Role>,
    tax: Taxonomy,
    roleWorks: (Role) -> Int,
    /** 角色 id → 占位缩略图（没有头像时用） */
    roleThumb: Map<String, File>,
    onOpenRole: (String) -> Unit,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardBg)
            .border(1.dp, RimBrush, RoundedCornerShape(18.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        // 卡头整行 44dp 可点：比一个小箭头好点，也明确「这里进的是世界观」
        Row(
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(10.dp))
                // 渐到 Transparent 而不是 CardBg：用 CardBg 中段会出现一条色阶
                .background(Brush.horizontalGradient(listOf(CHigh, Color.Transparent)))
                .clickable(onClick = onClick)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(16.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(Accent),
            )
            Spacer(Modifier.width(Space.s))
            Text(
                title,
                style = T.titleSm,
                color = Paper,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(sub, style = T.micro, color = Muted, maxLines = 1)
            Spacer(Modifier.width(4.dp))
            Text("›", style = T.label, color = Muted)
        }

        Spacer(Modifier.height(12.dp))

        if (roles.isEmpty()) {
            Text(
                "还没有角色",
                style = T.micro,
                color = Muted,
                modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                textAlign = TextAlign.Center,
            )
        } else {
            // 3 列、全展开不封顶：世界观就那么几个，封顶反而会在卡里留空洞
            val rows = roles.chunked(3)
            rows.forEachIndexed { idx, row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { r ->
                        val av = tax.portrait(r)
                        RoleCell(
                            role = r,
                            avatar = av,
                            avatarStamp = av?.lastModified() ?: 0L,
                            thumb = roleThumb[r.id],
                            works = roleWorks(r),
                            onClick = { onOpenRole(r.id) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
                if (idx < rows.lastIndex) {
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

/** 卡内的一个角色格：纯方形头像 + 外置名字与件数 */
@Composable
private fun RoleCell(
    role: Role,
    avatar: File?,
    /** 用于打破 File.equals 只比路径的限制，保证同路径覆盖头像后触发重组 */
    @Suppress("UNUSED_PARAMETER") avatarStamp: Long,
    /** 没有头像时的占位：这个角色最近一件稿件的缩略图 */
    thumb: File?,
    works: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                // 底色从 AccentC 换成 CHigh：琥珀只留给「选中 / 价格 / 主操作」，
                // 满屏占位块用琥珀会让整页看起来都在「亮着」
                .background(CHigh),
            contentAlignment = Alignment.Center,
        ) {
            val src = avatar ?: thumb
            if (src != null) {
                AsyncImage(
                    model = rememberFileImageModel(src),
                    contentDescription = role.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(role.name.take(1), style = T.title, color = Muted)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            role.name,
            style = T.label,
            color = Paper,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        Text(
            "$works 件",
            style = T.num,
            color = Muted,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

/**
 * 文件夹行卡（方案 B）：左 56dp 方形封面（最近一张稿件，空态显示图标）+ 中标题/系统角标/件数 + 右箭头。
 */
@Composable
private fun CollectionCard(
    title: String,
    sub: String,
    thumb: Ver?,
    lib: Library,
    badge: String? = null,
    muted: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardBg)
            .border(1.dp, RimBrush, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(CHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (thumb == null) {
                GIcon(GI.Image, Muted, size = 20.dp, strokeWidth = 1.6f)
            } else {
                AsyncImage(
                    model = lib.thumb(thumb),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = T.body,
                    color = if (muted) OnMid else Paper,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (badge != null) {
                    Spacer(Modifier.width(Space.xs))
                    Text(
                        badge,
                        style = T.micro,
                        color = Muted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CHigh)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(sub, style = T.num, color = Muted, maxLines = 1)
        }
        Spacer(Modifier.width(Space.xs))
        Text("›", style = T.label, color = Muted, modifier = Modifier.padding(horizontal = 4.dp))
    }
}


/** 世界观二级页的目标；worldId = null 表示「未归入世界观」这个虚拟分组 */
data class WorldTarget(val worldId: String?)

/** 归档文件夹二级页的目标；folderId = null 表示「未分类」 */
data class FolderTarget(val folderId: String?)

@Composable
fun TextPromptDialog(
    title: String,
    hint: String,
    initial: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var v by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text(title, style = T.titleSm, color = Paper) },
        text = {
            BasicTextField(
                value = v,
                onValueChange = { v = it },
                singleLine = true,
                textStyle = T.body.copy(color = Paper),
                cursorBrush = SolidColor(Accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CardBg)
                    .border(1.dp, Outline, RoundedCornerShape(12.dp))
                    .padding(horizontal = 13.dp, vertical = 12.dp),
                decorationBox = { inner ->
                    Box {
                        if (v.isBlank()) {
                            Text(hint, style = T.body, color = Muted)
                        }
                        inner()
                    }
                },
            )
        },
        confirmButton = {
            TextButton(onClick = {
                if (v.isNotBlank()) {
                    onConfirm(v.trim())
                    onDismiss()
                }
            }) { Text("确定", style = T.label, color = Accent, fontWeight = FontWeight.Medium) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", style = T.label, color = Muted) }
        },
    )
}
