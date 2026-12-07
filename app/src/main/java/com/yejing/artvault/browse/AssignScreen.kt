package com.yejing.artvault.browse

import com.yejing.artvault.CardBg
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yejing.artvault.Accent
import com.yejing.artvault.Art
import com.yejing.artvault.ArtKind
import com.yejing.artvault.AssignPatch
import com.yejing.artvault.ArtistBook
import com.yejing.artvault.ArtistField
import com.yejing.artvault.ArtistPickerDialog
import com.yejing.artvault.DateField
import com.yejing.artvault.Muted
import com.yejing.artvault.OnMid
import com.yejing.artvault.Outline
import com.yejing.artvault.Field
import com.yejing.artvault.FieldMode
import com.yejing.artvault.FolderBook
import com.yejing.artvault.Ink
import com.yejing.artvault.Paper
import com.yejing.artvault.SYS_NON_ART_DERIVED
import com.yejing.artvault.Space
import com.yejing.artvault.T
import com.yejing.artvault.TagBook
import com.yejing.artvault.TagField
import com.yejing.artvault.TagPickerDialog
import com.yejing.artvault.Taxonomy
import com.yejing.artvault.artistPool
import com.yejing.artvault.tagPool
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.DateTimeDialog
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.Label
import com.yejing.artvault.ui.component.PrimaryButton
import com.yejing.artvault.ui.component.RoundIconButton
import com.yejing.artvault.ui.component.SectionLabel

/**
 * 批量赋值。只有动过的字段才会出现在 [AssignPatch] 里，
 * 没动的保持原值 —— 多选时各稿的差异字段不会被顺手清空。
 *
 * 2026-11-19 从底部弹层改成整页二级界面：弹层是「占满屏幕的内容 + 顶部一根拖拽条」，
 * 内容一长那根条就跟着一起被推着走；而且整块面板都是下拉手势区，滑到一半想停手很容易误关。
 * 现在跟「编辑」页同一套外壳（左上角关闭、底部主按钮），要退出只有两条路：点 X 或按返回键。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssignScreen(
    arts: List<Art>,
    targets: List<Art>,
    tax: Taxonomy,
    artists: ArtistBook,
    tags: TagBook,
    folders: FolderBook,
    onApply: (AssignPatch) -> Unit,
    onConvertToNonArt: (folderId: String) -> Unit = {},
    onBack: () -> Unit,
) {
    var worldId by remember { mutableStateOf<String?>(null) }
    /** null = 不改；"" = 清成未分类 */
    var folderPatch by remember { mutableStateOf<String?>(null) }
    var roleMode by remember { mutableStateOf(FieldMode.Skip) }
    var roleIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var tagMode by remember { mutableStateOf(FieldMode.Skip) }
    var chosenTags by remember { mutableStateOf<List<String>>(emptyList()) }
    var showTagPicker by remember { mutableStateOf(false) }
    var artistList by remember { mutableStateOf<List<String>>(emptyList()) }
    /** 勾了「自制」：artist_id 置空 + self_made=true，两者必须成对写（见 AssignPatch.selfMade） */
    var selfMade by remember { mutableStateOf(false) }
    var showArtistPicker by remember { mutableStateOf(false) }
    var platform by remember { mutableStateOf("") }
    var date by remember { mutableStateOf("") }
    var showDatePicker by remember { mutableStateOf(false) }
    var price by remember { mutableStateOf("") }
    var askConvertNonArt by remember { mutableStateOf(false) }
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
    val roles = remember(worldId, roleMode, tax, targetRoleIds) {
        when {
            roleMode == FieldMode.Remove -> tax.roles.filter { it.id in targetRoleIds }
            worldId.isNullOrEmpty() -> tax.roles
            else -> tax.rolesOf(worldId)
        }
    }

    // 非稿件现在拥有独立的世界观与角色；画师 / 自制 / 平台 / 价格只对普通稿件生效
    val allArtwork = targets.all { it.kind == ArtKind.Artwork }
    val allNonArt = targets.isNotEmpty() && targets.all { it.kind == ArtKind.NonArt }
    val artworkTargets = remember(targets) { targets.filter { it.kind == ArtKind.Artwork } }
    val nonArtFolders = remember(folders.all) { folders.nonArtFolders }
    val canWorldRole = true

    fun patch() = AssignPatch(
        worldId = worldId,
        folderId = folderPatch,
        roleMode = roleMode,
        roleIds = roleIds.toList(),
        tagMode = tagMode,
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

    // 自己注册一份返回键：本页是从**多选态**打开的，而 BrowseScreen 的
    // `BackHandler(enabled = selecting)` 注册得比 Root 那个晚、会先吃到返回键，
    // 表现为「按一次只退了多选，页面还在」。页面自己注册的节点更晚进入组合，
    // 才能压过它（同 Busy.kt 记的那条坑；WorldScreen / ArtistScreen 也都是这么写的）。
    // Root 的 when 里仍保留 assignTargets 分支，兜住「屏还没加载好」的那一瞬间。
    BackHandler { onBack() }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize()) {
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
                    Text("批量赋值", style = T.titleSm, color = Paper)
                    Text("已选 ${targets.size} 件 · 没填的项目不动", style = T.micro, color = Muted)
                }
            }

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
            ) {
                if (!allArtwork) {
                    Text(
                        if (allNonArt) "选中的全部是非稿件：可改世界观、角色、标签、非稿件分类与时间。"
                        else "选中的里面包含非稿件：不记画师、平台与价格，这里可改世界观、角色、标签与时间。",
                        style = T.micro,
                        color = Muted,
                    )
                    Spacer(Modifier.height(Space.m))
                }

                if (canWorldRole) {
                    SectionLabel("世界观")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        ChipPill("不改", selected = worldId == null) { worldId = null }
                        ChipPill("清空", selected = worldId == "") {
                            worldId = if (worldId == "") null else ""
                        }
                        tax.worlds.forEach { w ->
                            ChipPill(w.name, selected = worldId == w.id) {
                                worldId = if (worldId == w.id) null else w.id
                            }
                        }
                    }

                    SectionLabel("角色")
                    ModeRow(roleMode) { next ->
                        roleMode = next
                        when (next) {
                            FieldMode.Skip, FieldMode.Clear -> roleIds = emptySet()
                            FieldMode.Remove -> roleIds = roleIds.intersect(targetRoleIds)
                            else -> Unit
                        }
                    }
                    if (roleMode == FieldMode.Clear) {
                        Spacer(Modifier.height(Space.xs))
                        Text("将清空所选条目的全部角色", style = T.micro, color = Muted)
                    } else if (roleMode != FieldMode.Skip) {
                        Spacer(Modifier.height(Space.s))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            roles.forEach { r ->
                                ChipPill(r.name, selected = r.id in roleIds) {
                                    roleIds = if (r.id in roleIds) roleIds - r.id else roleIds + r.id
                                }
                            }
                        }
                        if (roles.isEmpty()) {
                            Spacer(Modifier.height(Space.xs))
                            Text(
                                if (roleMode == FieldMode.Remove) "所选条目还没有可移除的角色" else "这个世界观下还没有角色",
                                style = T.micro,
                                color = Muted,
                            )
                        }
                    }
                }

                SectionLabel("标签")
                ModeRow(tagMode) { next ->
                    tagMode = next
                    when (next) {
                        FieldMode.Skip, FieldMode.Clear -> chosenTags = emptyList()
                        FieldMode.Remove -> {
                            val validNames = targetTagPool.mapTo(HashSet()) { it.first }
                            chosenTags = chosenTags.filter { it in validNames }
                        }
                        else -> Unit
                    }
                }
                if (tagMode == FieldMode.Clear) {
                    Spacer(Modifier.height(Space.xs))
                    Text("将清空所选条目的全部标签", style = T.micro, color = Muted)
                } else if (tagMode == FieldMode.Remove && targetTagPool.isEmpty()) {
                    Spacer(Modifier.height(Space.xs))
                    Text("所选条目还没有可移除的标签", style = T.micro, color = Muted)
                } else if (tagMode != FieldMode.Skip) {
                    Spacer(Modifier.height(Space.s))
                    TagField(
                        selected = chosenTags,
                        placeholder = if (tagMode == FieldMode.Remove) "点击选择要移除的标签" else "点击选择已有标签或新建",
                    ) { showTagPicker = true }
                }

                if (allArtwork) {
                    SectionLabel("文件夹")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        ChipPill("不改", selected = folderPatch == null) { folderPatch = null }
                        ChipPill("未分类", selected = folderPatch == "") { folderPatch = "" }
                        folders.all.filter { it.system == null }.forEach { f ->
                            ChipPill(f.name, selected = folderPatch == f.id) {
                                folderPatch = if (folderPatch == f.id) null else f.id
                            }
                        }
                    }
                } else if (allNonArt && nonArtFolders.isNotEmpty()) {
                    SectionLabel("非稿件分类")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        ChipPill("不改", selected = folderPatch == null) { folderPatch = null }
                        nonArtFolders.forEach { f ->
                            ChipPill(f.name, selected = folderPatch == f.id) {
                                folderPatch = if (folderPatch == f.id) null else f.id
                            }
                        }
                    }
                }

                SectionLabel("其它")
                if (allArtwork) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            Label(if (artistList.size >= 2 && !selfMade) "画师（合作 ${artistList.size} 人）" else "画师")
                            val artistSummary = when {
                                selfMade -> "自制"
                                artistList.isEmpty() -> ""
                                else -> artistList.joinToString(" / ")
                            }
                            ArtistField(artistSummary, "不改") { showArtistPicker = true }
                        }
                        Column(Modifier.weight(1f)) {
                            Label("平台")
                            Field(platform, { platform = it }, "不改")
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Label("收稿时间")
                        if (date.isBlank()) {
                            // 批量赋值里「不改」是常态，所以留一个空态入口：
                            // 点开选了时间才会写，否则这些稿子的时间不动
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(com.yejing.artvault.CardBg)
                                    .border(1.dp, com.yejing.artvault.Outline, RoundedCornerShape(12.dp))
                                    .clickable { showDatePicker = true }
                                    .padding(horizontal = 13.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Text("不改", style = com.yejing.artvault.T.bodySm, color = Muted, maxLines = 1)
                            }
                        } else {
                            DateField(date) { showDatePicker = true }
                        }
                    }
                    if (allArtwork) {
                        Column(Modifier.weight(1f)) {
                            Label("价格 ¥")
                            Field(price, { price = it.filter(Char::isDigit) }, "不改", KeyboardType.Number)
                        }
                    }
                }

                if (artworkTargets.isNotEmpty() && nonArtFolders.isNotEmpty()) {
                    SectionLabel("类型转换")
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(CardBg)
                            .border(1.dp, Outline, RoundedCornerShape(12.dp))
                            .clickable { askConvertNonArt = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (allArtwork) "批量转为非稿件" else "将其中 ${artworkTargets.size} 件普通稿转为非稿件",
                            style = T.bodySm,
                            color = OnMid,
                            modifier = Modifier.weight(1f),
                        )
                        Text("›", style = T.titleSm, color = Muted)
                    }
                }

                Spacer(Modifier.height(Space.xxl))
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
                PrimaryButton(
                    text = when {
                        draft.isEmpty -> "选一项要改的内容"
                        else -> "应用到 ${targets.size} 件"
                    },
                    enabled = !draft.isEmpty,
                    onClick = { onApply(draft) },
                )
            }
        }
    }

    if (showArtistPicker) {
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
        )
    }

    if (showTagPicker) {
        val isRemoveTag = tagMode == FieldMode.Remove
        val effRoleIds = when (roleMode) {
            FieldMode.Replace -> roleIds
            FieldMode.Clear -> emptySet()
            FieldMode.Add -> targetRoleIds + roleIds
            FieldMode.Remove -> targetRoleIds - roleIds
            FieldMode.Skip -> targetRoleIds
        }
        TagPickerDialog(
            pool = if (isRemoveTag) targetTagPool else pool,
            tags = tags,
            current = chosenTags,
            title = if (isRemoveTag) "选择要移除的标签" else "标签",
            onlyFromPool = isRemoveTag,
            allowCreate = !isRemoveTag,
            tax = tax,
            activeRoleIds = effRoleIds,
            autoFoldIrrelevantRoles = !isRemoveTag && autoFoldRoleGroups,
            onDismiss = { showTagPicker = false },
            onConfirm = {
                chosenTags = it
                showTagPicker = false
            },
        )
    }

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

    if (askConvertNonArt && artworkTargets.isNotEmpty() && nonArtFolders.isNotEmpty()) {
        var pickedTarget by remember(nonArtFolders) {
            mutableStateOf(
                folders.defaultNonArtFolder(SYS_NON_ART_DERIVED)?.id ?: nonArtFolders.firstOrNull()?.id
            )
        }
        val pricedCount = remember(artworkTargets) { artworkTargets.count { it.priceTotal != null } }
        AlertDialog(
            onDismissRequest = { askConvertNonArt = false },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("批量转为非稿件（${artworkTargets.size} 件）？", style = T.titleSm, color = Paper) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        buildString {
                            append("选择要归入的非稿件二级分类，保留世界观、角色、标签、备注、时间与关联；不再计入花费统计。")
                            if (pricedCount > 0) {
                                append("\n\n其中 $pricedCount 件原记有价格，转换后价格将清空（可在操作历史中一键撤销）。")
                            }
                        },
                        style = T.bodySm,
                        color = OnMid,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        nonArtFolders.forEach { f ->
                            ChipPill(f.name, selected = pickedTarget == f.id) { pickedTarget = f.id }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = pickedTarget != null,
                    onClick = {
                        val fid = pickedTarget ?: return@TextButton
                        askConvertNonArt = false
                        onConvertToNonArt(fid)
                    },
                ) { Text("确认转换", style = T.body, color = Accent) }
            },
            dismissButton = {
                TextButton(onClick = { askConvertNonArt = false }) {
                    Text("取消", style = T.body, color = Muted)
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModeRow(mode: FieldMode, onChange: (FieldMode) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        ChipPill("不改", selected = mode == FieldMode.Skip) { onChange(FieldMode.Skip) }
        ChipPill("追加", selected = mode == FieldMode.Add) { onChange(FieldMode.Add) }
        ChipPill("移除", selected = mode == FieldMode.Remove) { onChange(FieldMode.Remove) }
        ChipPill("覆盖", selected = mode == FieldMode.Replace) { onChange(FieldMode.Replace) }
        ChipPill("清空", selected = mode == FieldMode.Clear) { onChange(FieldMode.Clear) }
    }
}
