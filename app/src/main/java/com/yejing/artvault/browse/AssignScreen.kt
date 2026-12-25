package com.yejing.artvault.browse

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yejing.artvault.Accent
import com.yejing.artvault.Art
import com.yejing.artvault.ArtKind
import com.yejing.artvault.ArtistBook
import com.yejing.artvault.ArtistField
import com.yejing.artvault.AssignPatch
import com.yejing.artvault.CardBg
import com.yejing.artvault.DateField
import com.yejing.artvault.Field
import com.yejing.artvault.FieldMode
import com.yejing.artvault.FolderBook
import com.yejing.artvault.Ink
import com.yejing.artvault.Muted
import com.yejing.artvault.OptionRow
import com.yejing.artvault.OnMid
import com.yejing.artvault.Paper
import com.yejing.artvault.SYS_NON_ART_DERIVED
import com.yejing.artvault.Space
import com.yejing.artvault.T
import com.yejing.artvault.TagBook
import com.yejing.artvault.TagPicker
import com.yejing.artvault.Taxonomy
import com.yejing.artvault.artistPool
import com.yejing.artvault.tagPool
import com.yejing.artvault.toast
import com.yejing.artvault.ui.component.DateTimeDialog
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.Label
import com.yejing.artvault.ui.component.PrimaryButton
import com.yejing.artvault.ui.component.RoundIconButton
import com.yejing.artvault.ui.component.SlidingTabs

/**
 * 批量赋值。只有动过的字段才会出现在 [AssignPatch] 里，
 * 没动的保持原值 —— 多选时各稿的差异字段不会被顺手清空。
 *
 * 2026-11-19 从底部弹层改成整页二级界面：弹层是「占满屏幕的内容 + 顶部一根拖拽条」，
 * 内容一长那根条就跟着一起被推着走；而且整块面板都是下拉手势区，滑到一半想停手很容易误关。
 * 现在跟「编辑」页同一套外壳（左上角关闭、底部主按钮），要退出只有两条路：点 X 或按返回键。
 */
@Composable
fun AssignScreen(
    retryNotice: String? = null,
    arts: List<Art>,
    targets: List<Art>,
    tax: Taxonomy,
    artists: ArtistBook,
    tags: TagBook,
    folders: FolderBook,
    onApply: (AssignPatch) -> Unit,
    onBack: () -> Unit,
) {
    var worldId by remember { mutableStateOf<String?>(null) }
    /** null = 不改；"" = 清成未分类 */
    var folderPatch by remember { mutableStateOf<String?>(null) }
    var roleMode by remember { mutableStateOf(FieldMode.Skip) }
    // 追加、移除和覆盖各记一份草稿，切换模式不会把待追加的角色误当成移除目标。
    val roleDrafts = remember { androidx.compose.runtime.mutableStateMapOf<FieldMode, Set<String>>() }
    val roleIds = roleDrafts[roleMode].orEmpty()
    var tagMode by remember { mutableStateOf(FieldMode.Skip) }
    val tagDrafts = remember { androidx.compose.runtime.mutableStateMapOf<FieldMode, List<String>>() }
    val chosenTags = tagDrafts[tagMode].orEmpty()
    var artistList by remember { mutableStateOf<List<String>>(emptyList()) }
    /** 勾了「自制」：artist_id 置空 + self_made=true，两者必须成对写（见 AssignPatch.selfMade） */
    var selfMade by remember { mutableStateOf(false) }
    var showArtistPicker by remember { mutableStateOf(false) }
    var platform by remember { mutableStateOf("") }
    var date by remember { mutableStateOf("") }
    var showDatePicker by remember { mutableStateOf(false) }
    var price by remember { mutableStateOf("") }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val autoFoldRoleGroups = remember(ctx) { com.yejing.artvault.Prefs(ctx).autoFoldRoleTagGroups }

    val pool = remember(arts, tags) { tagPool(arts, tags) }
    val targetTagPool = remember(targets, tags) {
        val counts = LinkedHashMap<String, Int>()
        targets.forEach { a ->
            a.tagIds.distinct().forEach { tid ->
                tags.byId(tid)?.name?.let { name -> counts[name] = (counts[name] ?: 0) + 1 }
            }
        }
        counts.entries.map { it.key to it.value }
    }
    val artistPool0 = remember(arts, artists) { artistPool(arts, artists) }
    val targetRoleIds = remember(targets) { targets.flatMapTo(linkedSetOf()) { it.roleIds } }


    // 非稿件拥有独立的世界观、角色、可选画师与时间；平台与价格仅对普通稿件生效
    val allArtwork = targets.all { it.kind == ArtKind.Artwork }
    val allNonArt = targets.isNotEmpty() && targets.all { it.kind == ArtKind.NonArt }
    val groups = listOf("世界观与角色", "标签", "归档", "收稿资料")
    val pager = rememberPagerState { groups.size }

    fun patch() = AssignPatch(
        worldId = worldId,
        folderId = folderPatch,
        roleMode = effectiveSelectionMode(roleMode, roleIds),
        roleIds = roleIds.toList(),
        tagMode = effectiveSelectionMode(tagMode, chosenTags),
        tags = chosenTags,
        artist = if (selfMade) "" else null,
        artists = when {
            selfMade -> emptyList()
            artistList.isNotEmpty() -> artistList
            else -> null
        },
        // 「自制」= 明确写 true；选了具体画师 = 明确写 false（清掉可能残留的 self_made）；
        // 两者都没动 = null（不改这个键）
        selfMade = when {
            selfMade -> true
            artistList.isNotEmpty() -> false
            else -> null
        },
        platform = platform.trim().ifBlank { null },
        receivedAt = date.trim().ifBlank { null },
        priceTotal = price.trim().toLongOrNull(),
    )

    val draft = patch()
    val modified = listOf(
        worldId != null || draft.hasRoleChange, draft.hasTagChange, folderPatch != null,
        draft.artists != null || draft.platform != null || draft.priceTotal != null || draft.receivedAt != null,
    )
    val preview = remember(draft, targets, artists, tags) { draft.preview(targets, artists, tags) }
    var confirm by remember(draft) { mutableStateOf(false) }

    // 自己注册一份返回键：本页是从**多选态**打开的，而 BrowseScreen 的
    // `BackHandler(enabled = selecting)` 注册得比 Root 那个晚、会先吃到返回键，
    // 表现为「按一次只退了多选，页面还在」。页面自己注册的节点更晚进入组合，
    // 才能压过它（同 Busy.kt 记的那条坑；WorldScreen / ArtistScreen 也都是这么写的）。
    // Root 的 when 里仍保留 assignTargets 分支，兜住「屏还没加载好」的那一瞬间。
    BackHandler { onBack() }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().imePadding()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIconButton(GI.Close, onClick = onBack, background = Color.Transparent)
                Spacer(Modifier.width(Space.xxs))
                Column(Modifier.weight(1f)) {
                    Text("批量编辑", style = T.titleSm, color = Paper)
                    Text("已选 ${targets.size} 件 · 没填的项目不动", style = T.micro, color = Muted)
                }
            }

            retryNotice?.let {
                Text(it, Modifier.padding(horizontal = 20.dp), style = T.micro, color = com.yejing.artvault.Warn)
            }
            SlidingTabs(groups, pager, modified)
            HorizontalPager(
                state = pager,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) { page ->
                if (page == 0) {
                    InlineRoleEditor(
                        tax = tax, worldId = worldId, onWorld = { worldId = it },
                        mode = roleMode, picked = roleIds, targetRoleIds = targetRoleIds,
                        onMode = { next ->
                            if (next == FieldMode.Skip) roleDrafts.clear()
                            roleMode = next
                        },
                        onPick = { roleDrafts[roleMode] = it },
                    )
                } else if (page == 1) {
                    TagEditorViewport {
                        Label("标签")
                        ModeSelector(tagMode) { next ->
                            if (next == FieldMode.Skip) tagDrafts.clear()
                            tagMode = next
                        }
                        Spacer(Modifier.height(10.dp))
                        when {
                            tagMode == FieldMode.Skip -> Text("保留原有标签", style = T.bodySm, color = Muted)
                            tagMode == FieldMode.Clear -> Text("将清空所选稿件的全部标签", style = T.bodySm, color = com.yejing.artvault.Warn)
                            tagMode == FieldMode.Remove && targetTagPool.isEmpty() ->
                                Text("所选稿件没有可移除的标签", style = T.bodySm, color = Muted)
                            else -> androidx.compose.runtime.key(tagMode) {
                                val removing = tagMode == FieldMode.Remove
                                if (tagMode == FieldMode.Replace) {
                                    Text("选中标签后将替换原有标签", style = T.bodySm, color = com.yejing.artvault.Warn)
                                    Spacer(Modifier.height(6.dp))
                                }
                                val activeRoles = when (draft.roleMode) {
                                    FieldMode.Replace -> roleIds
                                    FieldMode.Clear -> emptySet()
                                    FieldMode.Add -> targetRoleIds + roleIds
                                    FieldMode.Remove -> targetRoleIds - roleIds
                                    FieldMode.Skip -> targetRoleIds
                                }
                                TagPicker(
                                    pool = if (removing) targetTagPool else pool,
                                    tags = tags, current = chosenTags, embedded = true,
                                    onlyFromPool = removing, allowCreate = !removing,
                                    tax = tax, activeRoleIds = activeRoles,
                                    autoFoldIrrelevantRoles = !removing && autoFoldRoleGroups,
                                    onDismiss = {}, onConfirm = { tagDrafts[tagMode] = it },
                                )
                            }
                        }
                    }
                } else if (page == 2 && (allArtwork || allNonArt)) {
                    ArchiveList(arts, folders, allArtwork, folderPatch) { folderPatch = it }
                } else {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                        when (page) {
                            2 -> Text("稿件与非稿件使用不同的归档目录，请分开选择。", Modifier.padding(top = 24.dp), color = Muted)
                            3 -> {
                                Label(if (artistList.size > 1) "画师（合作 ${artistList.size} 人）" else "画师")
                                ArtistField(if (selfMade) "自制" else artistList.joinToString(" / "), "不修改") { showArtistPicker = true }
                                if (allArtwork) {
                                    PlatformField(arts, platform) { platform = it }
                                } else if (!allNonArt) {
                                    Text("平台与价格仅对稿件生效，画师与时间对全部所选项生效。", Modifier.padding(top = 8.dp), style = T.micro, color = Muted)
                                }
                                Label("收稿时间")
                                if (date.isBlank()) ArtistField("", "不修改") { showDatePicker = true }
                                else {
                                    DateField(date) { showDatePicker = true }
                                    TextButton(onClick = { date = "" }) { Text("不修改时间", color = Muted) }
                                }
                                if (allArtwork) {
                                    Label("价格（元）")
                                    Field(price, { price = it.filter(Char::isDigit) }, "不修改", KeyboardType.Number)
                                    Text("输入的价格将分别应用到每一件稿件。", Modifier.padding(top = 6.dp), style = T.micro, color = Muted)
                                }
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Ink.copy(alpha = 0.95f), Ink))
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                Column {
                    if (!draft.isEmpty) Text(preview.summary, style = T.micro, color = Muted)
                    PrimaryButton(
                        text = when {
                            draft.isEmpty -> "选一项要改的内容"
                            preview.changes == 0 -> "没有变化"
                            retryNotice != null -> "核对并重试 ${targets.size} 件"
                            else -> "应用到 ${targets.size} 件"
                        },
                        enabled = !draft.isEmpty && preview.changes > 0,
                        onClick = { if (preview.overwrites.isEmpty() && retryNotice == null) onApply(draft) else confirm = true },
                    )
                }
            }
        }
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        containerColor = CardBg,
        title = { Text(if (retryNotice != null) "确认重试剩余稿件" else "确认覆盖已有资料", color = Paper) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(preview.summary, color = Muted)
                if (retryNotice != null) {
                    Text("已重新读取资料，以下为本次重试范围", color = Muted)
                    targets.forEach { art ->
                        Text(art.title.ifBlank { art.id } + if (art in preview.overwrites) " · 覆盖或移除" else "", color = Paper)
                    }
                } else preview.overwrites.forEach { Text(it.title.ifBlank { it.id }, color = Paper) }
            }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("返回检查", color = Muted) } },
        confirmButton = { TextButton(onClick = { confirm = false; onApply(draft) }) { Text("确认应用", color = com.yejing.artvault.Warn) } },
    )

    com.yejing.artvault.MultiArtistPickerDialog(
        pool = artistPool0,
        artists = artists,
        current = if (selfMade) emptyList() else artistList,
        clearLabel = "不改",
        onDismiss = { showArtistPicker = false },
        onConfirm = { picked ->
            artistList = picked
            selfMade = false
            showArtistPicker = false
        },
        onSelfMade = {
            artistList = emptyList()
            selfMade = true
            showArtistPicker = false
        },
        visible = showArtistPicker,
    )


    if (showDatePicker) {
        DateTimeDialog(
            initial = date.takeIf { it.isNotBlank() } ?: com.yejing.artvault.Dates.now(),
            onDismiss = { showDatePicker = false },
            onConfirm = {
                date = it
                showDatePicker = false
            },
        )
    }

}

@Composable
internal fun ConvertSelectionSheet(
    request: com.yejing.artvault.ConvertRequest?,
    folders: FolderBook,
    onDismiss: () -> Unit,
    onConvertToNonArt: (List<Art>, String) -> Unit,
    onConvertToArtwork: (List<Art>, String?) -> Unit,
) {
    com.yejing.artvault.AppModalSheetHost(target = request, onDismiss = onDismiss) { req ->
        if (!req.toArtwork) {
            val nonArtFolders = folders.nonArtFolders
            var pickedTarget by remember(req, nonArtFolders) {
                mutableStateOf(
                    folders.defaultNonArtFolder(SYS_NON_ART_DERIVED)?.id ?: nonArtFolders.firstOrNull()?.id
                )
            }
            val pricedCount = remember(req.targets) { req.targets.count { it.priceTotal != null } }
            RuleSheet(
                title = "批量转为非稿件（${req.targets.size} 件）",
                close = onDismiss,
                footer = {
                    PrimaryButton(
                        text = "确认转为非稿件",
                        enabled = pickedTarget != null,
                        modifier = Modifier.padding(bottom = 12.dp),
                        onClick = {
                            val fid = pickedTarget ?: return@PrimaryButton
                            onConvertToNonArt(req.targets, fid)
                        },
                    )
                },
            ) {
                Column(
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        buildString {
                            append("选择要归入的副库分类，保留世界观、角色、画师、标签、备注、时间与关联；不再计入花费统计。")
                            if (pricedCount > 0) {
                                append("\n\n其中 $pricedCount 件原记有价格，转换后价格将清空（可在操作历史中一键撤销）。")
                            }
                        },
                        style = T.bodySm,
                        color = OnMid,
                    )
                    Spacer(Modifier.height(2.dp))
                    nonArtFolders.forEach { f ->
                        OptionRow(f.name, f.id == pickedTarget) { pickedTarget = f.id }
                    }
                }
            }
        } else {
            val artFolders = folders.artworkFolders
            var pickedTarget by remember(req, artFolders) { mutableStateOf<String?>(null) }
            RuleSheet(
                title = "批量转为稿件（${req.targets.size} 件）",
                close = onDismiss,
                footer = {
                    PrimaryButton(
                        text = "确认转为稿件",
                        modifier = Modifier.padding(bottom = 12.dp),
                        onClick = { onConvertToArtwork(req.targets, pickedTarget) },
                    )
                },
            ) {
                Column(
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "移出副库并归入所选稿件文件夹，保留世界观、角色、画师、标签、备注、时间与关联（可在操作历史中一键撤销）。",
                        style = T.bodySm,
                        color = OnMid,
                    )
                    Spacer(Modifier.height(2.dp))
                    OptionRow("未分类", pickedTarget == null) { pickedTarget = null }
                    artFolders.forEach { f ->
                        OptionRow(f.name, f.id == pickedTarget) { pickedTarget = f.id }
                    }
                }
            }
        }
    }
}

// 键盘或横屏压缩可用空间时允许整块上滑，避免搜索结果被操作栏挤到零高度。
@Composable
private fun TagEditorViewport(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        val viewport = maxHeight.coerceAtLeast(390.dp)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).height(viewport)) {
            content()
        }
    }
}
