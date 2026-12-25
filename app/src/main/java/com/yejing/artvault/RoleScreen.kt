package com.yejing.artvault

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.dragselectcompose.core.gridDragSelect
import com.dragselectcompose.core.rememberDragSelectState
import com.yejing.artvault.browse.SelectionActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.yejing.artvault.ui.component.ArtCard
import com.yejing.artvault.ui.component.AvatarCropScreen
import com.yejing.artvault.ui.component.GridScrollBar
import com.yejing.artvault.ui.component.monthBubbleLabel
import com.yejing.artvault.ui.component.AvatarSinglePicker
import com.yejing.artvault.ui.component.EmptyState
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.RoundIconButton

private sealed interface RoleInnerSnap {
    val key: String
    val rank: Int
    data class Detail(val activeArtId: String) : RoleInnerSnap {
        override val key = "roleDetail"
        override val rank = 10
    }
    data object PortraitStudio : RoleInnerSnap {
        override val key = "rolePortraitStudio"
        override val rank = 15
    }
    data object AvatarPick : RoleInnerSnap {
        override val key = "roleAvatarPick"
        override val rank = 20
    }
    data class AvatarCrop(val uri: android.net.Uri) : RoleInnerSnap {
        override val key = "roleAvatarCrop"
        override val rank = 30
    }
}

// Root 按库和角色持有。临时进入多选或打开批量编辑不改变用户的折叠偏好。
internal class RolePageState {
    val grid = GridSession()
    val tagFilter = mutableStateOf(TagFilterSelection())
    val showExtra = mutableStateOf(false)
    val extrasCollapsed = mutableStateOf(false)
}

/**
 * 单个角色的独立页面。
 *
 * 角色库只负责「按世界观浏览角色」，所有管理动作（改名、换头像、删除）
 * 以及这个角色的稿件浏览都在这里，不再从角色库弹轻量对话框。
 */
@Composable
internal fun RoleScreen(
    roleId: String,
    root: File?,
    folders: FolderBook,
    arts: List<Art>,
    lib: Library,
    tax: Taxonomy,
    columns: Int,
    /** id → 名字的解析器：本页要显示稿件上的标签名 */
    names: VaultNames,
    tagBook: TagBook,
    /**
     * 正在看哪一件（null = 只看网格）。
     * **按 id 记、不按下标**，而且状态放在 Root：点「编辑 / 管理版本」时 Root 换分支，
     * 本页整个离开组合，本地 remember（包括标签筛选）会被丢掉——用下标会指到别的稿。
     */
    openId: String?,
    onOpenId: (String?) -> Unit,
    onClose: () -> Unit,
    onChanged: () -> Unit,
    onAddVersion: (String) -> Unit,
    onEdit: (Art) -> Unit,
    restoreIds: Set<String>? = null,
    onRestored: () -> Unit = {},
    pageState: RolePageState,
    onAssign: (List<Art>) -> Unit,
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
    petLabel: String = "附属",
    onMoveVersionsToArt: ((String, List<String>) -> Unit)? = null,
    onOpenRoleGraph: (String) -> Unit = {},
    onRelationsChanged: (Taxonomy) -> Unit,
    onFilterCoRoles: (Set<String>, KindFilter) -> Unit = { _, _ -> },
) {
    var deleting by remember(roleId) { mutableStateOf(false) }
    val role = tax.roles.firstOrNull { it.id == roleId }
    if (role == null) {
        // 角色被删掉/合并后不能留在一个空页面；但正在执行本页删除事务期间不要提前卸载，
        // 否则会取消 rememberCoroutineScope 导致 OperationJournal 回滚、重启后角色「复活」。
        if (!deleting) LaunchedEffect(roleId) { onClose() }
        return
    }

    var tagFilter by pageState.tagFilter
    var tagPickerOpen by remember(roleId) { mutableStateOf(false) }
    var outfitsDialogOpen by remember(roleId) { mutableStateOf(false) }
    var menuOpen by remember(roleId) { mutableStateOf(false) }
    var renaming by remember(roleId) { mutableStateOf(false) }
    var confirmDelete by remember(roleId) { mutableStateOf(false) }
    var moving by remember(roleId) { mutableStateOf(false) }
    var portraitStudioOpen by remember(roleId) { mutableStateOf(false) }
    var cropAsCandidate by remember(roleId) { mutableStateOf(false) }
    var picking by remember(roleId) { mutableStateOf(false) }
    var cropUri by remember(roleId) { mutableStateOf<android.net.Uri?>(null) }
    val portraits = LocalPortraits.current
    var pairRequest by remember(roleId) { mutableStateOf<RoleOverlay.Pair?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val drag = rememberDragSelectState<Art>(compareSelector = { it.id })
    val gridState = drag.gridState
    val selection = drag.selected
    val selecting = drag.inSelectionMode

    var showExtra by pageState.showExtra
    /** 折叠关系栏，增大下方稿件网格的可滑动区域 */
    var extrasCollapsed by pageState.extrasCollapsed
    fun hasRole(a: Art): Boolean = roleId in a.roleIds
    val counted = remember(arts, roleId) { arts.filter { hasRole(it) && it.counted } }
    val extra = remember(arts, roleId) { arts.filter { hasRole(it) && !it.counted } }
    val petIds = remember(tax.roles) { tax.roles.filter { it.pet }.mapTo(HashSet()) { it.id } }
    val spend = remember(counted, roleId, petIds) {
        if (roleId in petIds || counted.none { it.priceTotal != null }) null
        else counted.sumOf { it.shareFor(roleId, petIds) }
    }
    // **合并后必须重排**：直接 `counted + extra` 会把二次创作全堆在列表末尾，
    // 稿件一多新卡片就落在屏幕外，点完开关看起来就是"没反应"（2026-11-22 用户报的）。
    val roleArts = remember(counted, extra, showExtra) {
        (if (showExtra) counted + extra else counted)
            .sortedByDescending { it.receivedAt.orEmpty() }
    }
    // 换角色 / 切换筛选项时回顶并退出多选
    LaunchedEffect(roleId) { drag.disableSelectionMode() }
    LaunchedEffect(showExtra, tagFilter) {
        drag.disableSelectionMode()
        gridState.scrollToItem(0)
    }
    val roleTagCounts = remember(roleArts, names) {
        roleArts.flatMap { names.tagsOf(it.tagIds) }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key to it.value }
    }
    val tags = remember(roleTagCounts) { roleTagCounts.map { it.first } }
    val shown = remember(roleArts, tagFilter, names) {
        if (!tagFilter.active) roleArts else roleArts.filter { tagFilter.matches(names.tagsOf(it.tagIds)) }
    }
    LaunchedEffect(shown) { drag.reconcile(shown) }
    LaunchedEffect(restoreIds) {
        val ids = restoreIds ?: return@LaunchedEffect
        val remaining = shown.filter { it.id in ids }
        if (remaining.isEmpty()) drag.disableSelectionMode() else drag.updateSelected(remaining)
        onRestored()
    }

    val canChangeAvatar = tax.rootOf() != null
    val exclude = remember(tax) {
        tax.rootOf()?.let { Mirror.generatedDirs(it) } ?: emptyList()
    }

    BackHandler(enabled = selecting) { drag.disableSelectionMode() }
    BackHandler(enabled = !selecting) {
        android.util.Log.d("GaoCangBack", "roleList")
        onClose()
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val canMove = role.worldId != null || tax.worlds.any { it.id != role.worldId }
    // ── 角色参考与设定：收进右上角菜单弹窗查看，不再占用主界面首屏 ──
    val outfitSheets = remember(arts, roleId) {
        val linkStats = referenceLinkStats(arts)
        arts.filter { a -> roleId in a.roleIds && (a.reference || a.id in linkStats) }
            .sortedWith(
                compareByDescending<Art> { it.reference }
                    .thenByDescending { linkStats[it.id]?.totalCount ?: 0 }
                    .thenByDescending { it.receivedAt.orEmpty() }
            )
            .map { sheet ->
                val st = linkStats[sheet.id]
                Triple(sheet, st?.artCount ?: 0, st?.totalCount ?: 0)
            }
    }
    val hasCollapsibleExtras = tax.roles.size >= 2
    val pageTransitioning = LocalPageTransitioning.current
    var gridReady by remember(roleId) { mutableStateOf(!pageTransitioning) }
    LaunchedEffect(roleId, pageTransitioning) {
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
                RelationAction("全选", tint = Accent) { drag.updateSelected(shown) }
            } else {
                RoundIconButton(GI.Back, onClick = onClose, background = Color.Transparent)
                Spacer(Modifier.width(Space.xs))
                Text("角色", style = T.label, color = Muted)
                Spacer(Modifier.weight(1f))
                Box {
                    RoundIconButton(
                        GI.More,
                        onClick = { menuOpen = true },
                        background = Color.Transparent,
                    )
                    RoleMenu(
                        onDismiss = { menuOpen = false },
                        options = if (menuOpen) buildList {
                            if (outfitSheets.isNotEmpty()) {
                                add(RoleOption("参考与设定", detail = "${outfitSheets.size} 张") { outfitsDialogOpen = true })
                            }
                            add(RoleOption("重命名") { renaming = true })
                            add(RoleOption("头像轮换", enabled = portraits != null) { portraitStudioOpen = true })
                            add(RoleOption("更换原头像", enabled = canChangeAvatar) {
                                cropAsCandidate = false
                                picking = true
                            })
                            add(RoleOption("移动到世界观", enabled = canMove) { moving = true })
                            add(RoleOption("附属（不计分摊）", selected = role.pet) {
                                if (!tax.setPet(role.id, !role.pet)) toast(ctx, "保存失败，检查库目录是否可写")
                                onChanged()
                            })
                            add(RoleOption("删除角色", destructive = true) { confirmDelete = true })
                        } else emptyList(),
                        expanded = menuOpen,
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(AccentC)
                    .clickable(enabled = !selecting && (portraits != null || canChangeAvatar)) {
                        if (portraits != null) {
                            portraitStudioOpen = true
                        } else {
                            cropAsCandidate = false
                            picking = true
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                val avatar = tax.portrait(role)
                if (avatar != null) {
                    AsyncImage(
                        model = rememberFileImageModel(avatar),
                        contentDescription = role.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(role.name.take(1), style = T.title, color = Accent)
                }
            }
            Spacer(Modifier.width(Space.m))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        role.name,
                        style = T.title,
                        color = Paper,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (role.pet) {
                        Spacer(Modifier.width(Space.xs))
                        Text(
                            petLabel,
                            style = T.micro,
                            color = Accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(AccentC)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                // 这里显示的是人均分摊值（口径见文件末尾 shareFor，宝可梦不计入分母）。
                // 注意：没挂角色的稿不摊给任何人，所以全库角色合计之和 ≠ 账本总支出。
                val hidePrices = LocalHidePrices.current
                Text(
                    listOfNotNull(
                        tax.worldName(role.worldId) ?: "未归入世界观",
                        "${roleArts.size} 件" + if (showExtra && extra.isNotEmpty()) "（含 ${extra.size} 件非稿件）" else "",
                        if (!hidePrices && spend != null) "合计 ¥$spend" else null,
                    ).joinToString("  ·  "),
                    style = T.label,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!selecting && hasCollapsibleExtras) {
                Spacer(Modifier.width(Space.xs))
                RelationAction(if (extrasCollapsed) "展开 ▾" else "收起 ▴") { extrasCollapsed = !extrasCollapsed }
            }
        }

        // 同一对象只占一个入口；方向始终以本页角色为起点，想法正文留在详情。
        val groupedRelations = remember(tax.relations, tax.roles, roleId) {
            tax.relationsOf(roleId).connections().mapNotNull { connection ->
                val other = tax.roles.firstOrNull { it.id == connection.otherId(roleId) } ?: return@mapNotNull null
                other to connection
            }
        }
        AnimatedVisibility(visible = !selecting && !extrasCollapsed && hasCollapsibleExtras) {
            Column(Modifier.fillMaxWidth()) {
                if (tax.roles.size >= 2) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val single = groupedRelations.singleOrNull()
                        when {
                            single != null -> {
                                val (other, link) = single
                                Row(
                                    Modifier.weight(1f).heightIn(min = 46.dp).clip(RoundedCornerShape(10.dp))
                                        .clickable { pairRequest = RoleOverlay.Pair(roleId, other.id) },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RelationAvatar(tax, other, Modifier.size(26.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(link.summary(role, other, compact = true), color = OnMid, style = T.bodySm,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                    GIcon(GI.ChevronRight, Muted, size = 15.dp)
                                }
                            }
                            groupedRelations.isNotEmpty() -> {
                                var peersOpen by remember(roleId) { mutableStateOf(false) }
                                Box(Modifier.weight(1f)) {
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(10.dp))
                                            .clickable { peersOpen = true },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
                                            groupedRelations.take(3).forEach { (other, _) ->
                                                RelationAvatar(tax, other, Modifier.size(27.dp).border(1.5.dp, Ink, CircleShape))
                                            }
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Text("${groupedRelations.size} 位关联", style = T.bodySm, color = OnMid,
                                            modifier = Modifier.weight(1f, fill = false))
                                        GIcon(GI.ChevronDown, OnMid, size = 16.dp)
                                    }
                                    RoleMenu(
                                        onDismiss = { peersOpen = false },
                                        options = if (peersOpen) groupedRelations.map { (other, link) ->
                                            RoleOption(link.summary(role, other, compact = true)) {
                                                pairRequest = RoleOverlay.Pair(roleId, other.id)
                                            }
                                        } else emptyList(),
                                        width = 254.dp,
                                        expanded = peersOpen,
                                    )
                                }
                            }
                            else -> Text("暂无关系", color = Muted, style = T.bodySm, modifier = Modifier.weight(1f))
                        }
                        RelationAction("关系网", tint = Accent) { onOpenRoleGraph(roleId) }
                        if (root != null) {
                            GraphDivider()
                            RoundIconButton(
                                GI.Plus, onClick = { pairRequest = RoleOverlay.Pair(roleId) },
                                tint = Accent, size = 46.dp, background = Color.Transparent,
                                modifier = Modifier.semantics { contentDescription = "添加关系" },
                            )
                        }
                    }
                }
            }
        }

        if (tags.isNotEmpty() || extra.isNotEmpty() || tagFilter.active) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (tags.isNotEmpty() || tagFilter.active) {
                    val active = tagFilter.active
                    val activeColor = if (tagFilter.included.isEmpty() && tagFilter.excluded.isNotEmpty()) Warn else Accent
                    Row(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !selecting) { tagPickerOpen = true }
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (active) {
                            Text(
                                tagFilter.summary(),
                                color = activeColor,
                                style = T.bodySm,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                "${shown.size}",
                                color = activeColor.copy(alpha = 0.78f),
                                style = T.micro,
                            )
                            Spacer(Modifier.width(4.dp))
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .clickable(enabled = !selecting) { tagFilter = TagFilterSelection() }
                                    .padding(4.dp),
                            ) {
                                GIcon(GI.Close, activeColor, size = 14.dp, strokeWidth = 2f)
                            }
                        } else {
                            Text(
                                "全部标签",
                                color = OnMid,
                                style = T.bodySm,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "${roleArts.size}",
                                color = Muted,
                                style = T.micro,
                            )
                        }
                        Spacer(Modifier.width(3.dp))
                        GIcon(
                            GI.ChevronRight,
                            if (active) activeColor.copy(alpha = 0.72f) else Muted,
                            size = 15.dp,
                        )
                    }
                    if (extra.isNotEmpty()) GraphDivider()
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (extra.isNotEmpty()) {
                    Row(
                        Modifier
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .toggleable(value = showExtra, enabled = !selecting, role = SemanticRole.Checkbox) { include ->
                                showExtra = include
                                toast(ctx, if (include) "含非稿件，共 ${counted.size + extra.size} 件"
                                    else "只看普通稿，共 ${counted.size} 件")
                            }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(16.dp).border(1.dp, if (showExtra) Accent else Outline, RoundedCornerShape(5.dp)),
                            contentAlignment = Alignment.Center) {
                            if (showExtra) GIcon(GI.Check, Accent, size = 14.dp)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("含非稿件 ${extra.size}", color = if (showExtra) Accent else OnMid, style = T.bodySm)
                    }
                }
            }
        } else Spacer(Modifier.height(10.dp))

        if (shown.isEmpty()) {
            EmptyState(
                title = if (roleArts.isEmpty()) "还没有这个角色的稿件" else "没有符合标签条件的稿件",
                sub = if (roleArts.isEmpty()) "在稿件的「角色」字段里选上 ${role.name}，就会出现在这里"
                else "调整包含 / 排除条件，或查看全部",
                action = if (!tagFilter.active) null else "清除筛选",
                onAction = { tagFilter = TagFilterSelection() },
            )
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
                        top = 4.dp,
                        bottom = (if (selecting) 118.dp else 24.dp) + navBottom,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(Space.s),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .gridDragSelect(items = shown, state = drag),
                ) {
                    itemsIndexed(shown, key = { _, a -> a.id }) { _, art ->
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
                                    gridSession.open(shown, art.id, gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
                                    onOpenId(art.id)
                                }
                            },
                        )
                    }
                }
                GridScrollBar(
                    state = gridState,
                    bubbleText = { monthBubbleLabel(shown, it) },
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
            onPoster = openPoster?.let { cb -> { cb(selection, Filter(roleIds = setOf(role.id))) } },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    val detailItems = gridSession.detailItems(shown, openId, gridState) { onOpenId(null) }
    val roleInnerSnap: RoleInnerSnap? = when {
        cropUri != null && (if (cropAsCandidate) portraits != null else canChangeAvatar) -> RoleInnerSnap.AvatarCrop(cropUri!!)
        picking -> RoleInnerSnap.AvatarPick
        portraitStudioOpen && portraits != null -> RoleInnerSnap.PortraitStudio
        openId != null && detailItems.any { it.id == openId } -> RoleInnerSnap.Detail(openId)
        else -> null
    }
    AppSlidePageHost(
        target = roleInnerSnap,
        keyOf = { it.key },
        rankOf = { it.rank },
        modifier = Modifier.fillMaxSize(),
    ) { inner ->
        when (inner) {
            is RoleInnerSnap.AvatarCrop -> {
                AvatarCropScreen(
                    uri = inner.uri,
                    onCancel = { cropUri = null },
                    save = { bytes ->
                        if (cropAsCandidate && portraits != null) {
                            val candidate = portraits.candidate(role.id)
                            val written = withContext(Dispatchers.IO) {
                                writeBinaryAtomic(candidate) { it.write(bytes); true }
                            }
                            val saved = written && portraits.edit(role.id) { it.add(candidate.name) }
                            if (written && !saved) withContext(Dispatchers.IO) { candidate.delete() }
                            saved
                        } else {
                            tax.replaceAvatar(role.id, bytes)
                        }
                    },
                    onSaved = {
                        if (!cropAsCandidate) onChanged()
                        cropUri = null
                    },
                )
                if (LocalPageActive.current) {
                    BackHandler { cropUri = null }
                }
            }
            RoleInnerSnap.AvatarPick -> {
                AvatarSinglePicker(
                    excludeDirs = exclude,
                    onCancel = { picking = false },
                    onPick = { uri ->
                        picking = false
                        cropUri = uri
                    },
                )
                if (LocalPageActive.current) {
                    BackHandler { picking = false }
                }
            }
            RoleInnerSnap.PortraitStudio -> {
                PortraitStudio(
                    tax = tax,
                    role = role,
                    arts = arts,
                    lib = lib,
                    onAlbum = { asCandidate ->
                        cropAsCandidate = asCandidate
                        picking = true
                    },
                    onCrop = { uri ->
                        cropAsCandidate = true
                        cropUri = uri
                    },
                    close = { portraitStudioOpen = false },
                )
            }
            is RoleInnerSnap.Detail -> {
                val did = openId ?: inner.activeArtId
                val openIdx = detailItems.indexOfFirst { it.id == did }
                if (openIdx >= 0 && detailItems.isNotEmpty()) {
                    DetailScreen(
                        arts = detailItems,
                        lib = lib,
                        tax = tax,
                        names = names,
                        root = root,
                        folders = folders,
                        rangeLabel = "角色: ${role.name}",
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
                    LaunchedEffect(openId) { onOpenId(null) }
                }
            }
        }
    }
    }

    TagFilterDialog(
        pool = roleTagCounts,
        tags = tagBook,
        current = tagFilter,
        title = "${role.name} · 标签筛选",
        visible = tagPickerOpen,
        onDismiss = { tagPickerOpen = false },
        onApply = { next ->
            tagFilter = next
            tagPickerOpen = false
        },
        previewMatchCount = { candidate ->
            if (!candidate.active) roleArts.size
            else roleArts.count { candidate.matches(names.tagsOf(it.tagIds)) }
        },
        tax = tax,
        activeRoleIds = setOf(roleId),
        autoFoldIrrelevantRoles = true,
    )

    if (outfitsDialogOpen) {
        Dialog(
            onDismissRequest = { outfitsDialogOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(
                Modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 460.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(CardBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(24.dp))
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "参考与设定 · ${outfitSheets.size}",
                        style = T.titleSm,
                        color = Paper,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { outfitsDialogOpen = false }) {
                        Text("关闭", style = T.label, color = Muted)
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                ) {
                    items(outfitSheets.size, key = { "sheet_dlg_${outfitSheets[it].first.id}" }) { idx ->
                        val (sheet, artCnt, totalCnt) = outfitSheets[idx]
                        val pv = sheet.primary
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.78f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Ink)
                                .border(0.8.dp, Outline, RoundedCornerShape(10.dp))
                                .clickable {
                                    outfitsDialogOpen = false
                                    if (totalCnt > 0) onOpenLinksView(sheet.id) else onOpenArt(sheet.id)
                                },
                        ) {
                            if (pv != null) {
                                AsyncImage(
                                    model = lib.thumb(pv),
                                    contentDescription = sheet.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            val badgeText = when {
                                sheet.reference && artCnt > 0 -> "参考·${artCnt}稿"
                                sheet.reference && totalCnt > 0 -> "参考·${totalCnt}联"
                                sheet.reference -> "参考"
                                artCnt > 0 -> "${artCnt} 稿"
                                else -> "${totalCnt} 联"
                            }
                            Text(
                                badgeText,
                                style = T.micro,
                                color = if (sheet.reference) Mint else Accent,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(4.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (ThemeState.palette.isDark) Ink60 else CardBg.copy(alpha = 0.92f))
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (moving) {
        AlertDialog(
            onDismissRequest = { moving = false },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("移动「${role.name}」到", style = T.titleSm, color = Paper) },
            text = {
                Column(
                    Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Space.s),
                ) {
                    tax.worlds.forEach { w ->
                        MoveTargetRow(
                            label = w.name,
                            selected = role.worldId == w.id,
                            onClick = {
                                if (role.worldId != w.id) {
                                    if (!tax.moveRole(role.id, w.id)) toast(ctx, "未能移动，请刷新后重试")
                                    onChanged()
                                }
                                moving = false
                            },
                        )
                    }
                    MoveTargetRow(
                        label = "未归入世界观",
                        selected = role.worldId == null,
                        onClick = {
                            if (role.worldId != null) {
                                if (!tax.moveRole(role.id, null)) toast(ctx, "未能移动，请刷新后重试")
                                onChanged()
                            }
                            moving = false
                        },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { moving = false }) {
                    Text("取消", style = T.label, color = Muted)
                }
            },
        )
    }

    val coKind = if (showExtra) KindFilter.All else KindFilter.Artwork
    val otherId = pairRequest?.right
    val coCount = remember(arts, roleId, otherId, coKind) {
        if (otherId == null) 0 else arts.count { coKind.accepts(it) && roleId in it.roleIds && otherId in it.roleIds }
    }
    RoleRelationPanel(
        request = pairRequest,
        tax = tax,
        canEdit = root != null,
        backLabel = "返回",
        coCount = { _, _ -> coCount },
        onRequest = { pairRequest = it },
        onSaved = onRelationsChanged,
        onOpenRole = { if (it != roleId) onOpenRole(it) },
        onOpenCoArts = { a, b -> onFilterCoRoles(setOf(a.id, b.id), coKind) },
    )

    TextPromptDialog(
        visible = renaming,
        title = "重命名角色",
        hint = "角色名",
        initial = role.name,
        onDismiss = { renaming = false },
        onConfirm = { name ->
            if (name.isNotBlank()) {
                if (!tax.renameRole(role.id, name)) {
                    toast(ctx, "未能改名，请刷新后重试")
                    return@TextPromptDialog
                }
                onChanged()
            }
            renaming = false
        },
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("删除角色「${role.name}」？", style = T.titleSm, color = Paper) },
            text = {
                Text(
                    "角色会从所有稿件上移除，头像文件一并删除；稿件本身不会被删。",
                    style = T.bodySm,
                    color = Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    deleting = true
                    val r = root
                    scope.launch {
                        // 实体 + 稿件引用一次做完：NonCancellable 保护，防止页面重组/返回打断事务触发回滚
                        val n = try {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                                if (r != null) {
                                    OperationJournal.run(r, "entity", "删除角色「${role.name}」") {
                                        EntityCommands.deleteRole(r, tax, role.id)
                                    }
                                } else {
                                    tax.deleteRoleEntity(role.id)
                                    0
                                }
                            }
                        } catch (t: Throwable) {
                            deleting = false
                            toast(ctx, "删除失败：${t.message ?: t.javaClass.simpleName}")
                            return@launch
                        }
                        if (tax.roles.any { it.id == role.id }) {
                            deleting = false
                            toast(ctx, "删除失败，检查库目录是否可写")
                            return@launch
                        }
                        toast(ctx, if (n > 0) "已删除，$n 件稿件上的角色已移除" else "已删除")
                        onChanged()
                        onClose()
                    }
                }) { Text("删除", style = T.label, color = Warn) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("取消", style = T.label, color = Muted)
                }
            },
        )
    }
}

@Composable
private fun MoveTargetRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) AccentC else CardBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = T.body,
            color = if (selected) Accent else Paper,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            GIcon(GI.Check, Accent, size = 16.dp, strokeWidth = 2f)
        }
    }
}

/** 圆角操作胶囊（角色页、世界观页共用） */
@Composable
internal fun ActionPill(
    text: String,
    icon: GI,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(CardBg)
            .border(1.dp, Outline, RoundedCornerShape(50))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        GIcon(icon, if (enabled) tint else Muted, size = 14.dp, strokeWidth = 1.7f)
        Text(
            text,
            style = T.label,
            color = if (enabled) OnMid else Muted,
            fontWeight = FontWeight.Medium,
        )
    }
}

// Art.shareFor 已迁入 :core/Library.kt 共享
