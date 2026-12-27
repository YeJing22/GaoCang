package com.yejing.artvault

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.drop
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.ExportChoiceDialog
import com.yejing.artvault.ui.component.RoundIconButton
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class BgMode { Checker, Black, White }

internal fun bgName(b: BgMode) = when (b) {
    BgMode.Checker -> "棋盘"
    BgMode.Black -> "黑底"
    BgMode.White -> "白底"
}

@Composable
internal fun CheckerBoard(cell: Dp = 12.dp) {
    val p = ThemeState.palette
    val c1 = p.checkerA
    val c2 = p.checkerB
    Canvas(Modifier.fillMaxSize()) {
        // 先铺满整块底色，再只画奇数格，且格长取整像素：
        // 避免浮点边长抗锯齿在浅色棋盘格之间透出底下黑色背景（全屏大图 #040406），形成细灰网格线。
        drawRect(c2)
        val s = kotlin.math.round(cell.toPx()).coerceAtLeast(1f)
        val cols = (size.width / s).toInt() + 1
        val rows = (size.height / s).toInt() + 1
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                if ((r + c) % 2 == 0) {
                    drawRect(c1, Offset(c * s, r * s), Size(s, s))
                }
            }
        }
    }
}

/**
 * 详情页：一条可纵向滚动的长页（大图 → 版本条 → 详细信息 / 版本管理）。
 *
 * 手势分工：
 * - **上下滑 = 切换上/下一张稿**（外层 `VerticalPager`；页内表单滚到底/顶时自动拦掉惯性余量，停稳后再推拉才切页）；
 * - 横滑仅在图片区切换版本。进入管理用版本条按钮，返回逐层退出。
 * - **单击图片 = 进看图浮层**（浮层内支持双指缩放与平移）。
 */
/** 底部操作条实际占的高度：46dp 按钮 + 10dp 上间距 + 12dp 下间距。
 *  它是浮层（不占布局），所以滚动内容的末尾必须自己留出这么多，否则最后一行会被压住。 */
internal val DetailBottomBarH = 68.dp

/** 内容末尾真正的呼吸空间：扣掉被操作条占住的那 68dp 之后，还剩这么多空白。 */
internal val DetailContentBottomGap = 48.dp

@Composable
internal fun DetailScreen(
    arts: List<Art>,
    lib: Library,
    tax: Taxonomy,
    /** id → 名字的解析器：画师 / 标签的显示名从这里来 */
    names: VaultNames,
    root: File?,
    /** 导出要用归档名（`folder_id` → 目录名），所以这一层也得传下来 */
    folders: FolderBook,
    /** 顶栏那颗只读胶囊要显示「筛选: 3 项」——告诉用户现在看的是筛过的结果，不是全库 */
    filter: Filter = Filter(),
    /**
     * 二级页（画师 / 角色 / 归档）用一句话说清「这串图是什么范围」。
     * 它们筛的维度（画师、单角色）在 [Filter] 里没有对应字段，硬套只会显示成「筛选: 1 项」。
     */
    rangeLabel: String? = null,
    startIndex: Int,
    onAddVersion: (String) -> Unit,
    onEdit: (Art) -> Unit,
    /** 删除：走 Root 的 deleteTargets → 二次确认 → 进回收站，不在这里直接删 */
    onDelete: (Art) -> Unit,
    /** 内嵌的版本管理写完盘后要让外层重载 */
    onChanged: () -> Unit,
    /**
     * 滑到其他稿件时把当前 id 报上去。
     *
     * 必须由上层记住：去版本管理 / 编辑信息时本页会**整个离开组合**（Root 的 when 只渲染一个分支），
     * `rememberPagerState` 随之丢失，回来时按 `startIndex` 重建 —— 不报上去就会跳回「当初打开的那张」。
     */
    onPageChanged: (String) -> Unit,
    onClose: () -> Unit,
    /** 全库稿件（反查制品列表与解析制品原稿用） */
    allArts: List<Art> = arts,
    onOpenArt: (String) -> Unit = {},
    onAddDerived: (String) -> Unit = {},
    onUnlink: (String) -> Unit = {},
    onPickSource: (String) -> Unit = {},
    onOpenLinksView: (String) -> Unit = {},
    onRemoveLink: (String, String) -> Unit = { _, _ -> },
    onEditLinkLabel: (String, String, String, Boolean, String?) -> Unit = { _, _, _, _, _ -> },
    onOpenRole: (String) -> Unit = {},
    onOpenArtist: (String) -> Unit = {},
    onFilterTag: (String) -> Unit = {},
    onFilterWorld: (String) -> Unit = {},
    /** 跨覆盖层跳转返回时恢复各稿件的滚动位置（按 art.id 记，由 Root 持有） */
    session: DetailSession,
    onMoveVersionsToArt: ((String, List<String>) -> Unit)? = null,
    queueGaps: Set<Gap> = emptySet(),
    onFillGap: (Art, Gap) -> Unit = { _, _ -> },
) {
    // 待整理列表会在保存后缩短。新顺序只从 Root 已解析的稿件 ID 初始化，
    // 不把上一份列表的页码（尤其是第 0 页）当成一次用户翻页。
    val queueOrder = if (queueGaps.isEmpty()) null else remember(arts) { arts.map { it.id } }
    val pager = androidx.compose.runtime.key(queueOrder) {
        rememberPagerState(initialPage = startIndex.coerceIn(0, (arts.size - 1).coerceAtLeast(0))) { arts.size }
    }
    if (queueOrder != null) {
        val reportPage by rememberUpdatedState(onPageChanged)
        val active = LocalPageActive.current
        LaunchedEffect(pager, active) {
            if (active) snapshotFlow { pager.settledPage }.drop(1).collect { page ->
                queueOrder.getOrNull(page)?.let(reportPage)
            }
        }
    } else {
        LaunchedEffect(pager.currentPage) {
            arts.getOrNull(pager.currentPage)?.let { onPageChanged(it.id) }
        }
    }

    // 列表重排后，把 pager 挪到这张稿的新位置。
    //
    // `rememberPagerState` 的 initialPage 只在**首次组合**生效：arts 因为「改收稿时间」或
    // 「改排序」而整体重排之后，currentPage 仍是旧索引，而旧索引在新列表里指的是另一张稿。
    // 表现：把 10 号的稿改成 8 号，详情页跳到了「原来那个位置的下一个」（正好是相邻的 10 号）。
    //
    // startIndex 由 Root 用 `indexOfFirst { it.id == detailId }` 算出，按 id 走，重排后一定正确；
    // 用户正常滑动时 onPageChanged 会回写 detailId → startIndex 变成新索引、与 currentPage 相等，
    // 所以这里不会跟手指抢位置。
    // 用 scrollToPage（瞬时）而不是 animateScrollToPage：修正位置不该让画面滑一下。
    LaunchedEffect(pager, startIndex) {
        if (startIndex in 0 until arts.size && startIndex != pager.currentPage) {
            pager.scrollToPage(startIndex)
        }
    }

    // 兜底复位守卫：防止嵌套滚动或状态重组打断吸附动画后，VerticalPager 停留在半页偏移位置
    LaunchedEffect(pager, pager.isScrollInProgress) {
        if (!pager.isScrollInProgress && kotlin.math.abs(pager.currentPageOffsetFraction) > 0.001f) {
            pager.animateScrollToPage(pager.currentPage)
        }
    }

    // 看图浮层：存「哪张稿 + 哪个版本」，关掉时置空
    var viewer by remember { mutableStateOf<ExportRequest?>(null) }
    fun closeViewer() {
        viewer?.let { session.versions[it.artId] = it.versionId }
        viewer = null
    }
    // 底衬：棋盘 / 黑 / 白。跨稿件保留一份，切来切去不用每次重选
    var bg by remember { mutableStateOf(BgMode.Checker) }
    val viewing = viewer
    // 任务卡 D §2.3：DetailScreen 自己的 scope，供浮层导出用；不动 ArtPage 里已有的那个
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var exportTick by remember { mutableIntStateOf(0) }
    // 整槽导出前的确认（从 ArtPage 上移：按钮已经不在每页里了）
    var askExport by remember { mutableStateOf<ExportOptions?>(null) }
    // 待改版名补完后队列会原地换稿。版本模式和指令不能随相同下标落到下一件上。
    val versionOwner = arts.getOrNull(pager.currentPage)?.id
    var versionMode by remember(versionOwner) { mutableStateOf(false) }
    var versionSelecting by remember(versionOwner) { mutableStateOf(false) }
    var versionSelCount by remember(versionOwner) { mutableIntStateOf(0) }
    var versionAllSelected by remember(versionOwner) { mutableStateOf(false) }
    // 版本模式下底部操作条发给当前页 VersionEditor 的指令；处理完由对方清掉
    var versionCmd by remember(versionOwner) { mutableStateOf<VersionCmd?>(null) }
    var starring by remember { mutableStateOf(false) }
    var referencing by remember { mutableStateOf(false) }

    fun changeVersionMode(enabled: Boolean) {
        versionMode = enabled
        versionSelecting = false
        versionSelCount = 0
        versionAllSelected = false
        versionCmd = null
    }

    fun fillGap(art: Art, gap: Gap) {
        if (gap == Gap.NoVerLabel) changeVersionMode(true) else onFillGap(art, gap)
    }

    // 返回键逐级回退：看图浮层 → 版本多选 → 版本模式 → 关闭详情页；仅在栈顶激活态时挂载
    if (LocalPageActive.current) {
        BackHandler {
            android.util.Log.d("GaoCangBack", "detail viewing=${viewing != null} ver=$versionMode sel=$versionSelecting")
            when {
                viewing != null -> closeViewer()
                versionSelecting -> versionSelecting = false
                versionMode -> changeVersionMode(false)
                else -> onClose()
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
        val index = rememberArtworkIndex(allArts)
        val allById = index.byId
        val roleCounts = index.roleCounts
        // 成熟竖屏翻页经验值：16% 屏高（约 130dp）即可触发切页，一次最多翻 1 张，避免默认半屏（50%）过难触发
        val pagerFling = PagerDefaults.flingBehavior(
            state = pager,
            pagerSnapDistance = PagerSnapDistance.atMost(1),
            snapPositionalThreshold = 0.16f,
            snapAnimationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
        )
        VerticalPager(
            state = pager,
            flingBehavior = pagerFling,
            // 浮层或版本多选打开时不许翻页，避免误切换底下稿件
            userScrollEnabled = viewing == null && !versionMode && !versionSelecting,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val curArt = arts[page]
            val outgoingLinks = remember(allById, curArt) {
                curArt.links.mapNotNull { l ->
                    allById[l.targetId]?.let { ResolvedLink(it, l.label, outgoing = true) }
                }
            }
            val backlinks = index.backlinks[curArt.id].orEmpty()
            ArtPage(
                art = curArt,
                lib = lib,
                tax = tax,
                names = names,
                root = root,
                folders = folders,
                onEdit = onEdit,
                onAddVersion = onAddVersion,
                onDelete = onDelete,
                onChanged = onChanged,
                bg = bg,
                onBgChange = { bg = it },
                onOpenViewer = { vi -> viewer = curArt.requestAt(vi) },
                onVersionChanged = { vi -> curArt.versions.getOrNull(vi)?.let { session.versions[curArt.id] = it.id } },
                // 全屏结束时同步最后查看的版本。不会在全屏切换中反复加载底下的详情页。
                initialVersionId = remember(curArt.id, viewing?.artId == curArt.id) {
                    session.versions[curArt.id]
                },
                exportTick = exportTick,
                versionMode = versionMode,
                onToggleVersionMode = { changeVersionMode(!versionMode) },
                versionSelecting = versionSelecting && page == pager.currentPage,
                onExitVersionSelecting = {
                    if (page == pager.currentPage) {
                        versionSelecting = false
                        versionSelCount = 0
                        versionAllSelected = false
                    }
                },
                onVersionSelectionChanged = { cnt, allSel ->
                    if (page == pager.currentPage) {
                        versionSelCount = cnt
                        versionAllSelected = allSel
                    }
                },
                versionCmd = versionCmd,
                onVersionCmdHandled = { versionCmd = null },
                outgoingLinks = outgoingLinks,
                backlinks = backlinks,
                allArts = allArts,
                onOpenArt = onOpenArt,
                onAddDerived = onAddDerived,
                onUnlink = onUnlink,
                onPickSource = onPickSource,
                onOpenLinksView = onOpenLinksView,
                onRemoveLink = onRemoveLink,
                onEditLinkLabel = onEditLinkLabel,
                onOpenRole = onOpenRole,
                onOpenArtist = onOpenArtist,
                onFilterTag = onFilterTag,
                onFilterWorld = onFilterWorld,
                roleCounts = roleCounts,
                savedScroll = session.scrolls[curArt.id] ?: 0,
                onSaveScroll = { session.scrolls[curArt.id] = it },
                onMoveVersionsToArt = onMoveVersionsToArt,
            )
        }

        // 顶栏磨砂浮层：图片延伸到状态栏下面，靠一层渐变保证图标始终看得清
        Box(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xCC060608), Color(0x73060608), Color.Transparent)
                    )
                )
        )
        // 顶栏压在深色渐变遮罩上，文字/图标恒定浅色，避免浅色主题下变暗看不清
        val barInk = Color(0xFFEEF0F6)
        val barInk70 = Color(0xB3EEF0F6)
        val barVeil = Color(0x4D090B10)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 12.dp, end = 16.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(
                icon = GI.Back,
                onClick = onClose,
                background = barVeil,
                tint = barInk,
                size = 36.dp,
                iconSize = 18.dp,
            )
            // 紧凑双行抬头（无胶囊壳，占剩余弹性宽度），避免长来处名挤压右侧三颗 36dp 圆形功能钮。
            val headerLabel = rangeLabel ?: if (filter.isEmpty) filter.kind.label else "筛选 ${filter.condCount} 项"
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    headerLabel,
                    style = T.bodySm.copy(fontWeight = FontWeight.Medium, lineHeight = 16.sp),
                    color = barInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${pager.currentPage + 1} / ${arts.size}",
                    style = T.micro.copy(fontFeatureSettings = "tnum", lineHeight = 13.sp),
                    color = barInk70,
                    maxLines = 1,
                )
            }
            val cur = arts.getOrNull(pager.currentPage)
            var optimisticRef by remember(cur?.id, cur?.reference) { mutableStateOf(cur?.reference == true) }
            val refTint by rememberAppColorAsState(if (optimisticRef) Mint else barInk, 160)
            val refBg by rememberAppColorAsState(if (optimisticRef) Mint.copy(alpha = 0.22f) else barVeil, 160)
            RoundIconButton(
                icon = GI.Bookmark,
                onClick = {
                    if (referencing) return@RoundIconButton
                    val a = arts.getOrNull(pager.currentPage) ?: return@RoundIconButton
                    val r = root
                    if (r == null) {
                        toast(ctx, "演示库不能标记参考")
                    } else {
                        val nextRef = !optimisticRef
                        optimisticRef = nextRef
                        referencing = true
                        scope.launch {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                                val ok = try {
                                    withContext(Dispatchers.IO) {
                                        runCatching {
                                            ArtworkCommands.setReference(r, a.id, nextRef)
                                        }.getOrDefault(false)
                                    }
                                } finally {
                                    withContext(Dispatchers.Main.immediate) { referencing = false }
                                }
                                withContext(Dispatchers.Main.immediate) {
                                    if (ok) {
                                        toast(ctx, if (nextRef) "已加入常用参考" else "已移出常用参考")
                                        onChanged()
                                    } else {
                                        optimisticRef = !nextRef
                                        toast(ctx, "写入失败")
                                    }
                                }
                            }
                        }
                    }
                },
                background = refBg,
                tint = refTint,
                size = 36.dp,
                iconSize = 16.dp,
                filled = optimisticRef,
            )
            Spacer(Modifier.width(8.dp))
            var optimisticStar by remember(cur?.id, cur?.starred) { mutableStateOf(cur?.starred == true) }
            val starTint by rememberAppColorAsState(if (optimisticStar) Amber else barInk, 160)
            val starBg by rememberAppColorAsState(if (optimisticStar) Amber.copy(alpha = 0.22f) else barVeil, 160)
            RoundIconButton(
                icon = GI.Star,
                onClick = {
                    if (starring) return@RoundIconButton
                    val a = arts.getOrNull(pager.currentPage) ?: return@RoundIconButton
                    val r = root
                    if (r == null) {
                        toast(ctx, "演示库不能星标")
                    } else {
                        val nextStar = !optimisticStar
                        optimisticStar = nextStar
                        starring = true
                        scope.launch {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                                val ok = try {
                                    withContext(Dispatchers.IO) {
                                        runCatching {
                                            ArtworkCommands.setStarred(r, a.id, nextStar)
                                        }.getOrDefault(false)
                                    }
                                } finally {
                                    withContext(Dispatchers.Main.immediate) { starring = false }
                                }
                                withContext(Dispatchers.Main.immediate) {
                                    if (ok) onChanged() else {
                                        optimisticStar = !nextStar
                                        toast(ctx, "写入失败")
                                    }
                                }
                            }
                        }
                    }
                },
                background = starBg,
                tint = starTint,
                size = 36.dp,
                iconSize = 17.dp,
                filled = optimisticStar,
            )
            Spacer(Modifier.width(8.dp))
            RoundIconButton(
                icon = GI.Fullscreen,
                onClick = {
                    val a = arts.getOrNull(pager.currentPage)
                    if (a != null) {
                        viewer = session.current(a)
                    }
                },
                background = barVeil,
                tint = barInk,
                size = 36.dp,
                iconSize = 17.dp,
            )
        }

        if (viewing != null) {
            val art = arts.firstOrNull { it.id == viewing.artId }
            if (art == null) {
                LaunchedEffect(viewing) { viewer = null }
            } else {
                ImageViewer(
                    art = art,
                    lib = lib,
                    startVersionId = viewing.versionId,
                    bg = bg,
                    onClose = ::closeViewer,
                    onVersionChanged = { id ->
                        if (viewer?.artId == art.id) viewer = ExportRequest(art.id, id)
                    },
                    onExportVersion = { id ->
                        val version = art.versions.singleOrNull { it.id.isNotBlank() && it.id == id }
                        if (root == null) {
                            toast(ctx, "演示库不能导出")
                        } else if (version == null) {
                            toast(ctx, "无法确认当前版本，请重新打开稿件")
                        } else {
                            askExport = ExportOptions("导出「${version.label.ifBlank { "当前版" }}」",
                                listOf(art), folders, selectedIds = listOf(version.id))
                        }
                    },
                )
            }
        }
        // 底部常驻操作条（2026-11-21）
        //
        // 这几个按钮原先在 InfoTab 末尾 = 整页最底部，看图为主的页面要滚到底才看得见，
        // 而「编辑 / 导出 / 删除」是详情页唯一的出口。改成浮在底部常驻。
        // 卡 13 起变四等分：多一颗「版本管理」开关，前三颗在版本模式下改指「当前版本」。
        //
        // 用浮层而不是占布局的底栏：详情页的骨架就是「图铺满」，图区高度不能因为按钮变小。
        // 底衬是 Ink 渐变 —— 压在浅色作品图上也能读；滚动内容底部多留的空间见 DetailArtPage。
        // 全屏看图时整条隐藏：那时用户在看图，不该有按钮。
        if (viewing == null) {
            val detailNavBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val detailBottomGap = when {
                detailNavBottom >= 32.dp -> 4.dp
                detailNavBottom > 0.dp -> 6.dp
                else -> 12.dp
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.32f to Ink.copy(alpha = 0.90f),
                            1f to Ink,
                        )
                    )
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = detailBottomGap),
            ) {
                val cur = arts.getOrNull(pager.currentPage)
                val multiVer = (cur?.versions?.size ?: 0) > 1
                Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    when {
                        // 1. 平时浏览态：清爽三键（只管整件稿子）
                        !versionMode -> {
                            val gaps = cur?.pendingGaps(queueGaps, cur.kind).orEmpty()
                            var chooseGap by remember(cur?.id) { mutableStateOf(false) }
                            if (chooseGap && cur != null) {
                                GapActions(gaps, { chooseGap = false }, { chooseGap = false; onEdit(cur) }) {
                                    chooseGap = false
                                    fillGap(cur, it)
                                }
                            }
                            DetailBarBtn(
                                text = when (gaps.size) {
                                    0 -> "编辑信息"
                                    1 -> gaps.first().label.removePrefix("待")
                                    else -> "补资料 · ${gaps.size}"
                                },
                                enabled = cur != null,
                                primary = true,
                                modifier = Modifier.weight(1.25f),
                            ) {
                                if (cur != null) when (gaps.size) {
                                    0 -> onEdit(cur)
                                    1 -> fillGap(cur, gaps.first())
                                    else -> chooseGap = true
                                }
                            }
                            DetailBarBtn(
                                text = "导出",
                                enabled = cur != null,
                                modifier = Modifier.weight(1f),
                            ) {
                                cur?.let { a ->
                                    val id = session.versions[a.id] ?: a.primary?.id
                                    if (id == null) toast(ctx, "没有可导出的版本")
                                    else askExport = ExportOptions("导出稿件 · 共 ${a.versions.size} 版",
                                        listOf(a), folders, currentId = id)
                                }
                            }
                            val target = cur
                            val detailSense = rememberSenseTrigger(
                                if (root != null && target != null) {
                                    SenseTarget.DetailArt(target.id, target.title.ifBlank { "未命名" })
                                } else null,
                            )
                            var more by remember { mutableStateOf(false) }
                            Box(Modifier.weight(1f)) {
                                DetailBarBtn(text = "更多", enabled = target != null, modifier = Modifier.fillMaxWidth()) { more = true }
                                AppDropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                                    if (root != null && target != null) {
                                        AppDropdownMenuItem(
                                            leadingIcon = {
                                                Box(
                                                    Modifier
                                                        .size(7.dp)
                                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                                        .background(if (detailSense.armed) Mint else Accent),
                                                )
                                            },
                                            text = {
                                                Text(
                                                    when {
                                                        detailSense.busy -> "屏幕取字（开启中…）"
                                                        detailSense.armed -> "等待取字（点击取消）"
                                                        else -> "屏幕取字（记此稿）"
                                                    },
                                                    style = T.bodySm,
                                                    color = if (detailSense.armed) Accent else Paper,
                                                    fontWeight = if (detailSense.armed) androidx.compose.ui.text.font.FontWeight.Medium else androidx.compose.ui.text.font.FontWeight.Normal,
                                                )
                                            },
                                            enabled = !detailSense.busy,
                                            onClick = { more = false; detailSense.trigger() },
                                        )
                                    }
                                    AppDropdownMenuItem(
                                        text = { Text("追加版本", style = T.bodySm, color = Paper) },
                                        onClick = { more = false; target?.let { onAddVersion(it.id) } },
                                    )
                                    AppDropdownMenuItem(
                                        text = { Text("整件移入回收站", style = T.bodySm, color = Warn) },
                                        onClick = { more = false; target?.let(onDelete) },
                                    )
                                }
                            }
                        }

                        // 2. 版本模式 · 多选态：批量拆出 / 导出 / 删除同排合一
                        versionSelecting -> {
                            val canSplitOrDel = cur != null && versionSelCount > 0 && !versionAllSelected
                            val canExport = cur != null && versionSelCount > 0
                            val cntSuffix = if (versionSelCount > 0) " $versionSelCount" else ""
                            DetailBarBtn(
                                text = "取消",
                                enabled = true,
                                modifier = Modifier.weight(0.9f),
                            ) { versionSelecting = false }
                            DetailBarBtn(
                                text = "拆出$cntSuffix",
                                enabled = canSplitOrDel,
                                primary = true,
                                modifier = Modifier.weight(1.1f),
                            ) { cur?.let { versionCmd = VersionCmd(it.id, VersionCmdKind.Split) } }
                            DetailBarBtn(
                                text = "导出$cntSuffix",
                                enabled = canExport,
                                modifier = Modifier.weight(1f),
                            ) { cur?.let { versionCmd = VersionCmd(it.id, VersionCmdKind.Export) } }
                            DetailBarBtn(
                                text = "删除$cntSuffix",
                                enabled = canSplitOrDel,
                                danger = true,
                                modifier = Modifier.weight(1f),
                            ) { cur?.let { versionCmd = VersionCmd(it.id, VersionCmdKind.Delete) } }
                        }

                        // 3. 版本模式 · 单条态：＋加版本（主色） + 多选 + 单版导出 + 单版删除
                        else -> {
                            DetailBarBtn(
                                text = "＋ 加版本",
                                enabled = cur != null,
                                primary = true,
                                modifier = Modifier.weight(1.18f),
                            ) { cur?.let { onAddVersion(it.id) } }
                            DetailBarBtn(
                                text = "多选",
                                enabled = cur != null && multiVer,
                                modifier = Modifier.weight(0.88f),
                            ) { versionSelecting = true }
                            DetailBarBtn(
                                text = "导出此版",
                                enabled = cur != null,
                                modifier = Modifier.weight(1f),
                            ) { cur?.let { versionCmd = VersionCmd(it.id, VersionCmdKind.Export) } }
                            DetailBarBtn(
                                text = "删除此版",
                                enabled = cur != null && multiVer,
                                danger = true,
                                modifier = Modifier.weight(1f),
                            ) { cur?.let { versionCmd = VersionCmd(it.id, VersionCmdKind.Delete) } }
                        }
                    }
                }
            }
        }

    }

    askExport?.let { options ->
        ExportChoiceDialog(options, onCancel = { askExport = null }) { plan ->
            askExport = null
            scope.launch {
                val result = plan.execute(ctx, root, lib, tax, folders, allArts)
                toast(ctx, result.message(plan.destination))
                if (plan.destination == ExportDestination.Archive) exportTick++
            }
        }
    }
}

@Composable
private fun DetailBarBtn(
    text: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val bg = when {
        !enabled -> CHigh.copy(alpha = 0.55f)
        primary -> Accent
        danger -> WarnC
        else -> CHigh
    }
    val borderCol = when {
        !enabled -> OutlineSoft
        primary -> null
        danger -> Warn.copy(alpha = 0.35f)
        else -> Outline
    }
    val txtCol = when {
        !enabled -> Muted.copy(alpha = 0.5f)
        primary -> OnAccent
        danger -> Warn
        else -> Paper
    }
    Box(
        modifier
            .height(46.dp)
            .then(if (enabled) Modifier.pressBounce(interaction, pressedScale = 0.93f) else Modifier)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .then(if (borderCol != null) Modifier.border(1.dp, borderCol, RoundedCornerShape(14.dp)) else Modifier)
            .then(
                if (enabled) Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick)
                else Modifier
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = T.bodySm,
            color = txtCol,
            fontWeight = if (primary && enabled) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
