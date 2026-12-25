package com.yejing.artvault

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role as SemanticRole
import coil.compose.AsyncImage
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import com.yejing.artvault.browse.PortraitGrid
import com.yejing.artvault.ui.component.Label
import com.yejing.artvault.ui.component.PageHeading
import com.yejing.artvault.ui.component.PrimaryButton
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun OptionRow(title: String, selected: Boolean, detail: String = "", choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(if (selected) AccentC else CardBg)
        .selectable(selected, role = SemanticRole.RadioButton, onClick = choose)
        .heightIn(min = 48.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = Muted))
        Text(title, Modifier.weight(1f).padding(horizontal = 10.dp), style = T.body, color = if (selected) Accent else Paper)
        if (detail.isNotEmpty()) Text(detail, color = Muted, style = T.micro)
    }
    HorizontalDivider(color = OutlineSoft)
}

internal fun roleGroups(
    roles: List<Role>, worlds: List<World>, allowed: Set<String>?, query: String,
): Map<String?, List<Role>> {
    val names = worlds.associate { it.id to it.name }
    val q = query.trim()
    return roles.filter { role ->
        val world = names[role.worldId] ?: "未归入世界观"
        (allowed == null || role.id in allowed) && (role.name.contains(q, true) || world.contains(q, true))
    }.groupBy { it.worldId?.takeIf(names::containsKey) }
}

@Composable
internal fun RoleChoice(tax: Taxonomy, role: Role, checked: Boolean, toggle: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().background(if (checked) AccentC else CardBg)
        .toggleable(checked, role = SemanticRole.Checkbox, onValueChange = toggle).heightIn(min = 52.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Checkbox(checked, onCheckedChange = null,
            colors = CheckboxDefaults.colors(checkedColor = Accent, uncheckedColor = Muted, checkmarkColor = OnAccent))
        val avatar = tax.portrait(role)
        Box(Modifier.size(32.dp).clip(CircleShape).background(CHigh), contentAlignment = Alignment.Center) {
            if (avatar == null) Text(role.name.take(1), color = Muted, style = T.label)
            else AsyncImage(rememberFileImageModel(avatar), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Text(role.name, color = Paper, style = T.body)
    }
}

/**
 * 全屏自底向上滑入的角色选择器（统一复用 4 列头像网格 [PortraitGrid]）：
 * - 主角色按世界观分区平铺，附属角色默认折叠（已有选中附属或搜索时自动展开）；
 * - 供编辑页、收图页与高级筛选规则编辑器共同复用。
 */
@Composable
internal fun RolePickerDialog(
    visible: Boolean,
    tax: Taxonomy,
    initial: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
    title: String = "选择角色",
    excludeTone: Boolean = false,
    allowEmpty: Boolean = true,
) {
    FullScreenSlideDialog(visible = visible, onDismiss = onDismiss) {
        var picked by remember(initial) {
            mutableStateOf(initial.filter { tax.roleName(it) != null }.distinct())
        }
        var query by remember { mutableStateOf("") }
        var onlyPicked by remember { mutableStateOf(false) }
        var showPets by remember(initial) {
            mutableStateOf(initial.any { id -> tax.roles.any { it.id == id && it.pet } })
        }
        val state = rememberLazyListState()
        val visibleIds = if (onlyPicked) picked.toSet() else null
        val grouped = remember(tax.roles, tax.worlds, visibleIds, query) {
            roleGroups(tax.roles, tax.worlds, visibleIds, query)
        }
        val worlds = remember(tax.worlds) { tax.worlds.map { it.id to it.name } + (null to "未归入世界观") }
        val mainGroups = remember(grouped, worlds) {
            worlds.mapNotNull { (id, label) ->
                grouped[id]?.filterNot { it.pet }?.takeIf { it.isNotEmpty() }?.let { label to it }
            }
        }
        val pets = remember(grouped) { grouped.values.flatten().filter { it.pet } }
        val chosen = remember(picked, excludeTone) {
            if (excludeTone) Filter(excludedRoleIds = picked.toSet()) else Filter(roleIds = picked.toSet())
        }
        LaunchedEffect(query, onlyPicked) { state.scrollToItem(0) }

        fun toggleRole(id: String) {
            picked = if (id in picked) picked - id else picked + id
            if (picked.isEmpty()) onlyPicked = false
        }

        Column(Modifier.fillMaxSize()) {
            PageHeading(title, onDismiss) {
                if (picked.isNotEmpty()) {
                    TextButton(onClick = { onlyPicked = !onlyPicked }) {
                        Text(if (onlyPicked) "查看全部" else "仅看已选", style = T.bodySm, color = if (onlyPicked) Accent else OnMid)
                    }
                    TextButton(onClick = { picked = emptyList(); onlyPicked = false }) {
                        Text("清空", style = T.bodySm, color = OnMid)
                    }
                }
            }
            FullScreenSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = if (onlyPicked) "搜索已选角色" else "搜索角色或世界观",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f).padding(horizontal = 15.dp),
                state = state,
                contentPadding = PaddingValues(bottom = 14.dp),
            ) {
                if (mainGroups.isEmpty() && pets.isEmpty()) {
                    item(key = "empty") {
                        GroupHint(if (tax.roles.isEmpty()) "库里还没有角色" else "没有匹配的角色")
                    }
                }
                mainGroups.forEach { (label, members) ->
                    item(key = "world:$label") {
                        GroupHint(label)
                        PortraitGrid(members, tax, chosen) { role -> toggleRole(role.id) }
                    }
                }
                if (pets.isNotEmpty()) {
                    item(key = "pets-toggle") {
                        val selectedPets = pets.count { it.id in picked }
                        val expanded = showPets || query.isNotBlank() || onlyPicked
                        Text(
                            buildString {
                                append(if (expanded) "附属角色" else "展开附属角色")
                                if (selectedPets > 0) append(" · 已选 $selectedPets")
                            },
                            color = Accent,
                            style = T.bodySm,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showPets = !showPets }
                                .padding(vertical = 14.dp),
                        )
                    }
                    if (showPets || query.isNotBlank() || onlyPicked) {
                        item(key = "pets-grid") {
                            PortraitGrid(pets, tax, chosen) { role -> toggleRole(role.id) }
                        }
                    }
                }
            }
            PrimaryButton(
                text = if (picked.isEmpty()) "确定" else "确定（${picked.size} 位）",
                onClick = { onConfirm(picked) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                enabled = allowEmpty || picked.isNotEmpty(),
            )
        }
    }
}

@Composable
internal fun FormRolesAndTags(
    tax: Taxonomy, picked: List<String>, onRoles: (List<String>) -> Unit,
    selectedTags: List<String>, initialGap: Gap? = null, onTags: () -> Unit,
) {
    var open by remember { mutableStateOf(initialGap == Gap.NoRole) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (tax.roles.isNotEmpty()) Column(Modifier.weight(1f)) {
            Label("角色")
            TagField(picked.mapNotNull(tax::roleName), "选择角色") { open = true }
        }
        Column(Modifier.weight(1f)) {
            Label("标签")
            TagField(selectedTags, "选择或新建", onTags)
        }
    }
    RolePickerDialog(
        visible = open,
        tax = tax,
        initial = picked,
        onDismiss = { open = false },
        onConfirm = {
            onRoles(it)
            open = false
        },
        allowEmpty = true,
    )
}

@Composable
private fun ChoiceField(
    title: String, options: List<Pair<String, String>>, value: String?, empty: String?,
    create: FolderBook? = null, initiallyOpen: Boolean = false, change: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(initiallyOpen) }
    ArtistField(options.find { it.first == value }?.second.orEmpty(), empty ?: "请选择") { open = true }
    if (!open) return
    var query by remember { mutableStateOf("") }
    fun choose(id: String?) {
        change(id)
        open = false
    }
    AlertDialog(
        onDismissRequest = { open = false }, containerColor = CardBg,
        title = { Text(title, color = Paper) },
        text = {
            Column {
                if (options.size > 10) Field(query, { query = it }, "搜索名称")
                val filtered = options.filter { it.second.contains(query.trim(), true) }
                if (filtered.isEmpty() && query.isNotBlank()) GroupHint("没有匹配项")
                LazyColumn(Modifier.weight(1f, fill = false).selectableGroup()) {
                    if (empty != null && query.isBlank()) item { OptionRow(empty, value == null) { choose(null) } }
                    items(filtered, key = { it.first }) { (id, name) ->
                        OptionRow(name, value == id) { choose(id) }
                    }
                }
            }
        },
        dismissButton = { if (create?.writable == true) NewArchiveAction(create) { choose(it) } },
        confirmButton = { TextButton(onClick = { open = false }) { Text("取消", color = Muted) } },
    )
}

@Composable
internal fun ArchiveField(folders: FolderBook, value: String?, initiallyOpen: Boolean = false, change: (String?) -> Unit) {
    ChoiceField("归档文件夹 · 决定导出目录", folders.artworkFolders.map { it.id to it.name }, value, "未分类", folders, initiallyOpen, change)
}

@Composable
internal fun FormWorld(tax: Taxonomy, value: String?, initiallyOpen: Boolean = false, change: (String?) -> Unit) {
    ChoiceField("选择世界观", tax.worlds.map { it.id to it.name }, value, "未选择", initiallyOpen = initiallyOpen, change = change)
}

@Composable
internal fun NonArtCategory(options: List<FolderEntity>, value: String?, initiallyOpen: Boolean = false, change: (String?) -> Unit) {
    ChoiceField("副库文件夹", options.map { it.id to it.name }, value, null, initiallyOpen = initiallyOpen, change = change)
}

@Composable
internal fun FormClassification(
    tax: Taxonomy, worldId: String?, onWorld: (String?) -> Unit,
    folders: FolderBook, folderId: String?, onFolder: (String?) -> Unit,
    isArtwork: Boolean, initialGap: Gap? = null,
) {
    HorizontalDivider(Modifier.padding(top = Space.l), color = OutlineSoft)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (tax.worlds.isNotEmpty()) Column(Modifier.weight(1f)) {
            Label("世界观")
            FormWorld(tax, worldId, initialGap == Gap.NoWorld, onWorld)
        }
        if (isArtwork) Column(Modifier.weight(1f)) {
            Label("归档文件夹")
            ArchiveField(folders, folderId, initialGap == Gap.NoFolder, onFolder)
        }
    }
}

@Composable
internal fun NewArchiveAction(folders: FolderBook, change: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    androidx.compose.material3.TextButton(enabled = !saving, onClick = { adding = true }) {
        androidx.compose.material3.Text(if (saving) "创建中…" else "＋ 新建归档文件夹", color = Accent)
    }
    TextPromptDialog(
        visible = adding,
        title = "新建归档文件夹", hint = "导出目录名称", onDismiss = { adding = false },
        onConfirm = { name ->
            adding = false
            if (folders.byName(name)?.isNonArt == true) {
                toast(ctx, "这个名称已用于非稿件分类")
            } else {
                saving = true
                scope.launch {
                    val id = withContext(Dispatchers.IO) { folders.ensure(name) }
                    saving = false
                    if (id == null) toast(ctx, "新建失败，请检查目录权限") else change(id)
                }
            }
        },
    )
}

@Composable
internal fun GapActions(gaps: List<Gap>, dismiss: () -> Unit, edit: () -> Unit, choose: (Gap) -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss, containerColor = CardBg,
        title = { Text("这件还需要补", color = Paper, style = T.titleSm) },
        text = {
            LazyColumn {
                items(gaps) { gap ->
                    TextButton(onClick = { choose(gap) }, modifier = Modifier.fillMaxWidth()) {
                        Text(gap.label.removePrefix("待"), color = Accent)
                    }
                    HorizontalDivider(color = OutlineSoft)
                }
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消", color = Muted) } },
        confirmButton = { TextButton(onClick = edit) { Text("完整编辑", color = Paper) } },
    )
}
