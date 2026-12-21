package com.yejing.artvault

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role as SemanticRole
import coil.compose.AsyncImage
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import com.yejing.artvault.ui.component.Label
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
        val avatar = remember(role) { tax.avatarFile(role) }
        Box(Modifier.size(32.dp).clip(CircleShape).background(CHigh), contentAlignment = Alignment.Center) {
            if (avatar == null) Text(role.name.take(1), color = Muted, style = T.label)
            else AsyncImage(rememberFileImageModel(avatar), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Text(role.name, color = Paper, style = T.body)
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
    if (!open) return

    var draft by remember(picked) { mutableStateOf(picked) }
    var query by remember { mutableStateOf("") }
    val groups = remember(tax.roles, tax.worlds, query) { roleGroups(tax.roles, tax.worlds, null, query) }
    val worlds = remember(tax.worlds) { tax.worlds.map { it.id to it.name } + (null to "未归入世界观") }
    AlertDialog(
        onDismissRequest = { open = false }, containerColor = CardBg,
        title = { Text("选择角色 · 已选 ${draft.size}", color = Paper, style = T.titleSm) },
        text = {
            Column {
                Field(query, { query = it }, "搜索角色或世界观")
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    if (groups.isEmpty()) item { GroupHint("没有匹配的角色") }
                    worlds.forEach { (id, name) ->
                        val roles = groups[id] ?: return@forEach
                        item(key = "world:$id") { GroupHint(name) }
                        items(roles, key = { it.id }) { role ->
                            RoleChoice(tax, role, role.id in draft) { checked ->
                                draft = if (checked) draft + role.id else draft - role.id
                            }
                            HorizontalDivider(color = OutlineSoft)
                        }
                    }
                }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { draft = emptyList() }, enabled = draft.isNotEmpty()) { Text("清空", color = Muted) }
                TextButton(onClick = { open = false }) { Text("取消", color = Muted) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onRoles(draft); open = false }) { Text("确定", color = Accent) }
        },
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
internal fun NonArtCategory(options: List<FolderEntity>, value: String?, change: (String?) -> Unit) {
    ChoiceField("非稿件分类", options.map { it.id to it.name }, value, null, change = change)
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
    if (adding) TextPromptDialog(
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
