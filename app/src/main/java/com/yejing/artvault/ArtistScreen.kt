package com.yejing.artvault

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.dragselectcompose.core.gridDragSelect
import com.dragselectcompose.core.rememberDragSelectState
import com.yejing.artvault.browse.SelectionActions
import com.yejing.artvault.ui.component.ArtCard
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.GridScrollBar
import com.yejing.artvault.ui.component.monthBubbleLabel
import com.yejing.artvault.ui.component.EmptyState
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.RoundIconButton

/**
 * 单个画师的作品页（画师反查）。
 *
 * 从「统计 → 画师」点进来，只回答一个问题：**这个画师画过哪些稿**。
 * v2-B 实体化之后这一页变简单了：稿件上只有 `artist_id`，本页按 id 过滤；
 * 名字、主页都从实体来，**改名只改实体**（旧名自动进别名），一件稿都不用重写。
 */
@Composable
internal fun ArtistScreen(
    artistId: String,
    root: File?,
    folders: FolderBook,
    arts: List<Art>,
    lib: Library,
    tax: Taxonomy,
    columns: Int,
    artists: ArtistBook,
    names: VaultNames,
    /**
     * 正在看哪一件（null = 只看网格）。**按 id 记**、状态放 Root：
     * 点「编辑 / 管理版本」时本页会整个离开组合，本地 remember 会被丢掉。
     */
    openId: String?,
    onOpenId: (String?) -> Unit,
    onClose: () -> Unit,
    onChanged: () -> Unit,
    onAddVersion: (String) -> Unit,
    onEdit: (Art) -> Unit,
    restoreIds: Set<String>? = null,
    onRestored: () -> Unit = {},
    onAssign: (List<Art>) -> Unit = {},
    onMerge: (List<Art>) -> Unit = {},
    onDelete: (List<Art>) -> Unit,
    onExport: (List<Art>) -> Unit = {},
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
    gridSession: GridSession,
    onMoveVersionsToArt: ((String, List<String>) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val entity = artists.byId(artistId)

    val allMine = remember(arts, artistId) {
        arts.filter { artistId in it.allArtistIds }
            .sortedByDescending { Dates.sortKey(it.receivedAt) }
    }
    val artworkMine = remember(allMine) { allMine.filter { it.counted } }
    val nonArtCount = allMine.size - artworkMine.size
    var excludeSubLib by gridSession.excludeSubLibrary
    val mine = if (excludeSubLib) artworkMine else allMine
    val artistCounts = remember(arts) {
        val m = HashMap<String, Int>()
        arts.forEach { a -> a.allArtistIds.forEach { m[it] = (m[it] ?: 0) + 1 } }
        m
    }
    val mergeTargets = remember(artists.all, artistCounts, artistId) {
        artists.all
            .filter { it.id != artistId }
            .sortedByDescending { artistCounts[it.id] ?: 0 }
            .map { EntityMergeChoice(it.id, it.name, "${artistCounts[it.id] ?: 0} 件", artistCounts[it.id] ?: 0) }
    }
    // 0 也算「记了价格」（免费稿），只排除 null；花费仅统计普通稿件
    val priced = remember(mine, artistId) { mine.filter { it.counted }.mapNotNull { it.artistShareFor(artistId) } }
    val latest = remember(mine) {
        mine.filter { Dates.parse(it.receivedAt) != null }
            .maxByOrNull { Dates.sortKey(it.receivedAt) }?.receivedAt
    }

    var editing by remember(artistId) { mutableStateOf(false) }
    var renaming by remember(artistId) { mutableStateOf(false) }
    var menuOpen by remember(artistId) { mutableStateOf(false) }
    var merging by remember(artistId) { mutableStateOf(false) }
    var confirmDelete by remember(artistId) { mutableStateOf(false) }
    var demoLinkTip by remember(artistId) { mutableStateOf(false) }

    val drag = rememberDragSelectState<Art>(compareSelector = { it.id })
    val gridState = drag.gridState
    val selection = drag.selected
    val selecting = drag.inSelectionMode
    LaunchedEffect(mine) { drag.reconcile(mine) }
    LaunchedEffect(restoreIds) {
        val ids = restoreIds ?: return@LaunchedEffect
        val remaining = mine.filter { it.id in ids }
        if (remaining.isEmpty()) drag.disableSelectionMode() else drag.updateSelected(remaining)
        onRestored()
    }

    BackHandler(enabled = selecting) { drag.disableSelectionMode() }
    BackHandler(enabled = !selecting) {
        android.util.Log.d("GaoCangBack", "artistList")
        onClose()
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val pageTransitioning = LocalPageTransitioning.current
    var gridReady by remember(artistId) { mutableStateOf(!pageTransitioning) }
    LaunchedEffect(artistId, pageTransitioning) {
        if (!pageTransitioning) gridReady = true
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selecting) {
                RoundIconButton(GI.Close, onClick = { drag.disableSelectionMode() }, background = Color.Transparent)
                Spacer(Modifier.width(Space.s))
                Text("已选 ${selection.size} 件", style = T.titleSm, color = Paper, maxLines = 1)
                Spacer(Modifier.weight(1f))
                ChipPill("全选", onClick = { drag.updateSelected(mine) })
            } else {
                RoundIconButton(GI.Back, onClick = onClose, background = Color.Transparent)
                Spacer(Modifier.width(Space.xs))
                Text("画师", style = T.label, color = Muted)
                Spacer(Modifier.weight(1f))
                if (entity != null && artists.writable) {
                    Box {
                        RoundIconButton(
                            GI.More,
                            onClick = { menuOpen = true },
                            background = Color.Transparent,
                        )
                        AppDropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                        ) {
                            AppDropdownMenuItem(
                                text = { Text("名称与别名", style = T.bodySm, color = Paper) },
                                onClick = {
                                    menuOpen = false
                                    renaming = true
                                },
                            )
                            AppDropdownMenuItem(
                                text = {
                                    Text(
                                        "合并其他",
                                        style = T.bodySm,
                                        color = if (mergeTargets.isNotEmpty()) Paper else Muted,
                                    )
                                },
                                enabled = mergeTargets.isNotEmpty(),
                                onClick = {
                                    menuOpen = false
                                    merging = true
                                },
                            )
                            AppDropdownMenuItem(
                                text = { Text("删除", style = T.bodySm, color = Warn) },
                                onClick = {
                                    menuOpen = false
                                    confirmDelete = true
                                },
                            )
                        }
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 6.dp)) {
            Text(
                // 实体没了（被删 / 数据坏了）也照常显示这页：作品还在，别让人进不来
                entity?.name ?: VaultNames.MISSING,
                style = T.display,
                color = if (entity == null) Warn else Paper,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Space.s))
            val hidePrices = LocalHidePrices.current
            Text(
                buildList {
                    val countStr = buildString {
                        append("${mine.size} 件")
                        if (!excludeSubLib && nonArtCount > 0) append("（含 $nonArtCount 件副库）")
                    }
                    add(countStr)
                    if (priced.isNotEmpty()) add("合计 ${if (hidePrices) "¥****" else "¥${priced.sum()}"}")
                    latest?.let { add("最近 ${Dates.datePart(it)}") }
                }.joinToString("  ·  "),
                style = T.label,
                color = Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val link = entity?.homepage
                if (link == null) {
                    LinkPill("添加主页链接", GI.Plus, accent = true) { editing = true }
                } else {
                    val hostLabel = ArtistLink.label(link)
                    val btnLabel = if (hostLabel == "主页") "主页" else "${hostLabel}主页"
                    LinkPill(btnLabel, GI.External) {
                        if (root == null) {
                            demoLinkTip = true
                        } else if (!ArtistLink.open(ctx, link)) {
                            toast(ctx, "打不开这个链接，检查一下地址")
                        }
                    }
                    LinkPill("改", null) { editing = true }
                }
                if (entity != null && artists.writable) {
                    val aliasBtn = if (entity.aliases.isEmpty()) "别名" else "别名 (${entity.aliases.size})"
                    LinkPill(aliasBtn, null) { renaming = true }
                }
            }
            if (entity != null && entity.aliases.isNotEmpty()) {
                Spacer(Modifier.height(Space.s))
                Text(
                    "也叫：" + entity.aliases.joinToString(" / "),
                    style = T.micro,
                    color = Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (artists.writable) {
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { renaming = true }
                            .padding(vertical = 2.dp)
                    } else Modifier,
                )
            }
            if (allMine.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .toggleable(value = excludeSubLib, enabled = !selecting, role = SemanticRole.Checkbox) { next ->
                            excludeSubLib = next
                        }
                        .padding(end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(16.dp)
                            .border(1.dp, if (excludeSubLib) Accent else Outline, RoundedCornerShape(5.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (excludeSubLib) GIcon(GI.Check, Accent, size = 14.dp)
                    }
                    Spacer(Modifier.width(7.dp))
                    Text(
                        if (nonArtCount > 0) "不含副库（$nonArtCount）" else "不含副库",
                        color = if (excludeSubLib) Accent else OnMid,
                        style = T.bodySm,
                    )
                }
            }
        }

        if (mine.isEmpty()) {
            Column(Modifier.fillMaxWidth().weight(1f)) {
                EmptyState(
                    title = if (excludeSubLib && nonArtCount > 0) "该画师暂无普通稿件" else "还没有这个画师的作品",
                    sub = if (excludeSubLib && nonArtCount > 0) {
                        "副库中还有 $nonArtCount 件该画师的作品"
                    } else {
                        "在作品的「画师」字段里填上 ${entity?.name ?: "这个名字"}，就会出现在这里"
                    },
                    action = if (excludeSubLib && nonArtCount > 0) "显示含副库作品" else null,
                    onAction = if (excludeSubLib && nonArtCount > 0) ({ excludeSubLib = false }) else null,
                )
            }
        } else if (!gridReady) {
            Spacer(Modifier.fillMaxWidth().weight(1f))
        } else {
            val backlinkCounts by produceState<Map<String, Int>>(emptyMap(), arts) {
                value = withContext(Dispatchers.Default) {
                    val m = HashMap<String, Int>()
                    arts.forEach { src -> src.links.forEach { l -> m[l.targetId] = (m[l.targetId] ?: 0) + 1 } }
                    m
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = gridState,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 18.dp,
                        bottom = (if (selecting) 118.dp else 24.dp) + navBottom,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(Space.s),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .gridDragSelect(items = mine, state = drag),
                ) {
                    itemsIndexed(mine, key = { _, a -> a.id }) { _, art ->
                        ArtCard(
                            art = art,
                            lib = lib,
                            selecting = selecting,
                            selected = drag.isSelected(art),
                            backlinkCount = backlinkCounts[art.id] ?: 0,
                            onLongClick = null,
                            onClick = {
                                if (selecting) {
                                    if (drag.isSelected(art)) drag.removeSelected(art)
                                    else drag.addSelected(art)
                                } else {
                                    gridSession.open(mine, art.id, gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
                                    onOpenId(art.id)
                                }
                            },
                        )
                    }
                }
                GridScrollBar(
                    state = gridState,
                    bubbleText = { monthBubbleLabel(mine, it) },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(bottom = (if (selecting) 96.dp else 8.dp) + navBottom),
                )
            }
        }
    }

    if (selecting) {
        val openPoster = LocalOpenPoster.current
        SelectionActions(
            targets = selection,
            onAssign = { onAssign(selection) },
            onMerge = { onMerge(selection) },
            onDelete = { onDelete(selection) },
            onExport = { onExport(selection) },
            onPoster = openPoster?.let { cb -> { cb(selection, Filter()) } },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    val detailItems = gridSession.detailItems(mine, openId, gridState) { onOpenId(null) }
    val artistDetailSnap = if (openId != null && detailItems.any { it.id == openId }) openId else null
    AppSlidePageHost(
        target = artistDetailSnap,
        keyOf = { "artistDetail" },
        modifier = Modifier.fillMaxSize(),
    ) { snapArtId ->
        val did = openId ?: snapArtId
        val openIdx = detailItems.indexOfFirst { it.id == did }
        if (openIdx >= 0 && detailItems.isNotEmpty()) {
            DetailScreen(
                arts = detailItems,
                lib = lib,
                tax = tax,
                names = names,
                root = root,
                folders = folders,
                rangeLabel = "画师: ${entity?.name ?: "未知"}",
                startIndex = openIdx.coerceIn(0, detailItems.lastIndex),
                onAddVersion = onAddVersion,
                onEdit = onEdit,
                onDelete = { a -> onDelete(listOf(a)) },
                onChanged = onChanged,
                onPageChanged = { if (openId != null) onOpenId(it) },
                onClose = { onOpenId(null) },
                allArts = arts,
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
                session = gridSession.detail,
                onMoveVersionsToArt = onMoveVersionsToArt,
            )
        } else if (openId != null) {
            androidx.compose.runtime.LaunchedEffect(openId) { onOpenId(null) }
        }
    }
    }

    if (demoLinkTip) {
        AlertDialog(
            onDismissRequest = { demoLinkTip = false },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("演示功能说明", style = T.titleSm, color = Paper) },
            text = {
                Text(
                    "此为演示功能，在真实图库中可以填入画师主页并按下此按钮直接跳转",
                    style = T.bodySm,
                    color = OnMid,
                )
            },
            confirmButton = {
                TextButton(onClick = { demoLinkTip = false }) {
                    Text("知道了", style = T.body, color = Accent)
                }
            },
        )
    }

    if (editing) {
        LinkDialog(
            initial = entity?.homepage.orEmpty(),
            onDismiss = { editing = false },
            onSave = { url ->
                editing = false
                when {
                    !artists.writable -> toast(ctx, "演示库不能改")
                    !artists.setHomepage(artistId, url) -> toast(ctx, "写入失败，检查库目录是否可写")
                    else -> onChanged()
                }
            },
        )
    }

    if (renaming && entity != null) {
        ArtistNamesDialog(
            entity = entity,
            onDismiss = { renaming = false },
            onSave = { newPrimary, newAliases ->
                val err = artists.updateNames(artistId, newPrimary, newAliases)
                if (err == null) {
                    renaming = false
                    toast(ctx, "已更新画师名称与别名")
                    onChanged()
                } else {
                    toast(ctx, err)
                }
            },
        )
    }

    if (merging && entity != null) {
        EntityMergeDialog(
            kindLabel = "画师",
            intoName = entity.name,
            works = allMine.size,
            targets = mergeTargets,
            onDismiss = { merging = false },
            onConfirm = { from ->
                merging = false
                val r = root
                if (r == null) {
                    toast(ctx, "演示库不能改")
                    return@EntityMergeDialog
                }
                scope.launch {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                        try {
                            val n = OperationJournal.run(r, "entity", "合并画师") {
                                EntityCommands.mergeArtist(r, artists, from.id, entity.id)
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

    if (confirmDelete && entity != null) {
        EntityDeleteDialog(
            title = "删除画师「${entity.name}」？",
            detail = EntityCommands.artistDeletionSummary(allMine, entity.id, LocalHidePrices.current),
            onDismiss = { confirmDelete = false },
            onConfirm = {
                confirmDelete = false
                val r = root
                if (r == null) {
                    toast(ctx, "演示库不能改")
                    return@EntityDeleteDialog
                }
                scope.launch {
                    try {
                        val n = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                            OperationJournal.run(r, "entity", "删除画师「${entity.name}」") {
                                EntityCommands.deleteArtist(r, artists, entity.id, allMine)
                            }
                        }
                        if (artists.byId(entity.id) != null) {
                            toast(ctx, "删除失败，检查库目录是否可写")
                            return@launch
                        }
                        toast(ctx, if (n > 0) "已删除，已从 $n 件作品中移除该画师" else "已删除")
                        onChanged()
                        onClose()
                    } catch (t: Throwable) {
                        toast(ctx, "删除失败：${t.message ?: t.javaClass.simpleName}")
                    }
                }
            },
        )
    }
}

internal data class EntityMergeChoice(
    val id: String,
    val name: String,
    val sub: String,
    /** 件数的数值：流向条要着色 / 排版，不能只靠 [sub] 的字符串 */
    val count: Int,
)

@Composable
internal fun EntityMergeDialog(
    kindLabel: String,
    /** 当前这一个：合并后保留的主身份。列表里选的是「并进来的」那一个 */
    intoName: String,
    /** 当前这一个的件数 */
    works: Int,
    targets: List<EntityMergeChoice>,
    onDismiss: () -> Unit,
    onConfirm: (EntityMergeChoice) -> Unit,
) {
    var selectedId by remember(targets) { mutableStateOf(targets.firstOrNull()?.id) }
    val selected = targets.firstOrNull { it.id == selectedId }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                "将哪个${kindLabel}合并到「$intoName」",
                style = T.titleSm,
                color = Paper,
            )
        },
        text = {
            Column {
                if (targets.isEmpty()) {
                    Text("没有其他可合并的目标", style = T.bodySm, color = Muted)
                } else {
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        items(targets, key = { it.id }) { t ->
                            val on = t.id == selectedId
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (on) AccentC else CHigh)
                                    .clickable { selectedId = t.id }
                                    .padding(horizontal = 13.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    t.name,
                                    style = T.bodySm,
                                    color = if (on) Accent else Paper,
                                    fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(Space.s))
                                Text(
                                    t.sub,
                                    style = T.micro,
                                    color = if (on) Accent else Muted,
                                )
                                if (on) {
                                    Spacer(Modifier.width(Space.xs))
                                    GIcon(GI.Check, Accent, size = 14.dp, strokeWidth = 2f)
                                }
                            }
                        }
                    }
                    if (selected != null) {
                        Spacer(Modifier.height(Space.m))
                        // 流向条：给人看方向；下面那条琥珀提示说清后果，两条都要
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(CardBg)
                                .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp))
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("原身份（将移除）", style = T.micro, color = Muted, maxLines = 1)
                                Text(
                                    "${selected.name} · ${selected.count} 件",
                                    style = T.bodySm,
                                    color = Warn,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(Space.s))
                            Text("→", style = T.bodySm, color = Muted)
                            Spacer(Modifier.width(Space.s))
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                Text("目标主身份（保留）", style = T.micro, color = Muted, maxLines = 1)
                                Text(
                                    "$intoName · $works 件",
                                    style = T.bodySm,
                                    color = Mint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(Space.s))
                        Text(
                            "会把 ${selected.count} 件稿的『$kindLabel』改成 $intoName，「${selected.name}」实体删除",
                            style = T.label,
                            color = Amber,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(AmberC)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (selected != null) onConfirm(selected) },
                enabled = selected != null,
            ) {
                Text(
                    "合并",
                    style = T.label,
                    color = if (selected != null) Accent else Muted,
                    fontWeight = FontWeight.Medium,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = T.label, color = Muted)
            }
        },
    )
}

@Composable
internal fun EntityDeleteDialog(
    title: String,
    detail: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text(title, style = T.titleSm, color = Paper) },
        text = { Text(detail, style = T.bodySm, color = Muted) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("删除", style = T.label, color = Warn, fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = T.label, color = Muted)
            }
        },
    )
}

@Composable
private fun LinkPill(text: String, icon: GI?, accent: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (accent) AccentC else CardBg)
            .border(1.dp, if (accent) AccentC2 else Outline, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) {
            GIcon(icon, if (accent) Accent else OnMid, size = 13.dp, strokeWidth = 1.8f)
        }
        Text(
            text,
            style = T.label,
            color = if (accent) Accent else OnMid,
            fontWeight = FontWeight.Medium,
        )
    }
}

/**
 * 主页链接输入。
 * 直接粘「分享自米画师 …… https://…」这种整段也能存——[ArtistLink.normalize] 会把链接挑出来。
 */
@Composable
private fun LinkDialog(initial: String, onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    var v by remember(initial) { mutableStateOf(initial) }
    val url = remember(v) { ArtistLink.normalize(v) }
    val bad = v.isNotBlank() && url == null

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                if (initial.isBlank()) "添加主页链接" else "修改主页链接",
                style = T.titleSm,
                color = Paper,
            )
        },
        text = {
            Column {
                BasicTextField(
                    value = v,
                    onValueChange = { v = it },
                    singleLine = true,
                    textStyle = T.bodySm.copy(color = Paper),
                    cursorBrush = SolidColor(Accent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardBg)
                        .border(1.dp, Outline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 13.dp, vertical = 12.dp),
                    decorationBox = { inner ->
                        Box {
                            if (v.isBlank()) Text("粘贴画师主页链接", style = T.bodySm, color = Muted)
                            inner()
                        }
                    },
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    when {
                        v.isBlank() -> "米画师的地址形如 www.mihuashi.com/profiles/257345\n要数字 ID 那种，换显示名也不会失效"
                        bad -> "这看起来不是链接"
                        else -> "${ArtistLink.label(url!!)} · 点开用浏览器打开"
                    },
                    style = T.micro,
                    color = if (bad) Warn else Muted,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(url) },
                enabled = v.isBlank() || url != null,
            ) {
                Text(
                    "保存",
                    style = T.label,
                    color = if (v.isBlank() || url != null) Accent else Muted,
                    fontWeight = FontWeight.Medium,
                )
            }
        },
        dismissButton = {
            Row {
                if (initial.isNotBlank()) {
                    TextButton(onClick = { onSave(null) }) {
                        Text("移除", style = T.label, color = Warn)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("取消", style = T.label, color = Muted)
                }
            }
        },
    )
}

/**
 * 画师主名与别名管理弹窗：
 * - 直接编辑主名（修改主名时可自由选择是否把原主名保留进别名，方便修正错别字）；
 * - 列表内每个别名可一键「设为主名」（原主名自动退入别名）或一键删除；
 * - 支持随时主动添加新别名（多平台马甲 / 旧名）。
 */
@Composable
internal fun ArtistNamesDialog(
    entity: ArtistEntity,
    onDismiss: () -> Unit,
    onSave: (primaryName: String, aliases: List<String>) -> Unit,
) {
    var primary by remember(entity.id) { mutableStateOf(entity.name) }
    var aliases by remember(entity.id) { mutableStateOf(entity.aliases) }
    var keepOldAsAlias by remember(entity.id) { mutableStateOf(true) }
    var newAlias by remember(entity.id) { mutableStateOf("") }

    fun addAliasNow() {
        val clean = newAlias.trim()
        if (clean.isEmpty()) return
        if (clean != primary.trim() && aliases.none { it == clean }) {
            aliases = aliases + clean
        }
        newAlias = ""
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("画师名称与别名", style = T.titleSm, color = Paper) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("主名", style = T.micro, color = Muted)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CHigh)
                        .border(1.dp, Outline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    if (primary.isEmpty()) {
                        Text("输入画师主名", style = T.bodySm, color = Muted)
                    }
                    BasicTextField(
                        value = primary,
                        onValueChange = { primary = it },
                        singleLine = true,
                        textStyle = T.bodySm.copy(color = Paper, fontWeight = FontWeight.Medium),
                        cursorBrush = SolidColor(Accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                val primaryTrim = primary.trim()
                if (primaryTrim.isNotEmpty() && primaryTrim != entity.name && entity.name !in aliases) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(CHigh)
                            .clickable { keepOldAsAlias = !keepOldAsAlias }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "将原主名「${entity.name}」保留为别名",
                            style = T.micro,
                            color = OnMid,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        CompactSwitch(checked = keepOldAsAlias)
                    }
                }

                Text("别名 (${aliases.size})", style = T.micro, color = Muted)
                if (aliases.isEmpty()) {
                    Text(
                        "暂无别名，可在下方直接添加该画师在其他平台的马甲或旧名",
                        style = T.micro,
                        color = Muted,
                    )
                } else {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 176.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        aliases.forEach { alias ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CHigh)
                                    .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    alias,
                                    style = T.bodySm,
                                    color = Paper,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "设为主名",
                                    style = T.micro,
                                    color = Accent,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(AccentC)
                                        .clickable {
                                            val oldPri = primary.trim()
                                            primary = alias
                                            aliases = (aliases.filterNot { it == alias } + listOfNotNull(oldPri.takeIf { it.isNotEmpty() && it != alias })).distinct()
                                        }
                                        .padding(horizontal = 7.dp, vertical = 4.dp),
                                )
                                Text(
                                    "×",
                                    style = T.label,
                                    color = Warn,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(WarnC)
                                        .clickable { aliases = aliases.filterNot { it == alias } }
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CHigh)
                            .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                    ) {
                        if (newAlias.isEmpty()) {
                            Text("添加新别名…", style = T.bodySm, color = Muted)
                        }
                        BasicTextField(
                            value = newAlias,
                            onValueChange = { newAlias = it },
                            singleLine = true,
                            textStyle = T.bodySm.copy(color = Paper),
                            cursorBrush = SolidColor(Accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { addAliasNow() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Text(
                        "添加",
                        style = T.label,
                        color = if (newAlias.isNotBlank()) Accent else Muted,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (newAlias.isNotBlank()) AccentC else CHigh)
                            .clickable(enabled = newAlias.isNotBlank()) { addAliasNow() }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = primary.isNotBlank(),
                onClick = {
                    val p = primary.trim()
                    val pending = newAlias.trim()
                    val combined = buildList {
                        addAll(aliases)
                        if (pending.isNotEmpty()) add(pending)
                        if (keepOldAsAlias && p != entity.name) add(entity.name)
                    }.map { it.trim() }.filter { it.isNotEmpty() && it != p }.distinct()
                    onSave(p, combined)
                },
            ) {
                Text(
                    "保存",
                    style = T.label,
                    color = if (primary.isNotBlank()) Accent else Muted,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = T.label, color = Muted)
            }
        },
    )
}
