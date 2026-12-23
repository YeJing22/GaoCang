package com.yejing.artvault.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.yejing.artvault.*
import com.yejing.artvault.ui.component.Label

@Composable
internal fun WorldField(tax: Taxonomy, value: String?, change: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Label("世界观")
    ArtistField(if (value == "") "清空世界观" else tax.worlds.find { it.id == value }?.name.orEmpty(), "不修改") { open = true }
    if (open) AlertDialog(
        onDismissRequest = { open = false }, containerColor = CardBg,
        title = { Text("选择世界观", color = Paper) },
        text = {
            LazyColumn(Modifier.selectableGroup()) {
                item { OptionRow("不修改", value == null) { change(null); open = false } }
                item { OptionRow("清空世界观", value == "") { change(""); open = false } }
                items(tax.worlds, key = { it.id }) { world ->
                    OptionRow(world.name, value == world.id) { change(world.id); open = false }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("取消", color = Muted) } },
    )
}

@Composable
internal fun ModeSelector(mode: FieldMode, choose: (FieldMode) -> Unit) {
    val modes = listOf(FieldMode.Skip, FieldMode.Add, FieldMode.Remove, FieldMode.Replace, FieldMode.Clear)
    AppSpringSegmentBar(listOf("不改", "追加", "移除", "覆盖", "清空"), modes.indexOf(mode),
        onSelect = { choose(modes[it]) }, height = 46.dp)
}

// 浏览候选、取消最后一个勾选均不构成清空。只有明确选择“清空”才能删除全部角色或标签。
internal fun effectiveSelectionMode(mode: FieldMode, picked: Collection<String>): FieldMode =
    if (picked.isEmpty() && mode != FieldMode.Clear) FieldMode.Skip else mode

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun InlineRoleEditor(
    tax: Taxonomy, worldId: String?, onWorld: (String?) -> Unit,
    mode: FieldMode, picked: Set<String>, targetRoleIds: Set<String>,
    onMode: (FieldMode) -> Unit, onPick: (Set<String>) -> Unit,
) {
    val allowed = if (mode == FieldMode.Remove) targetRoleIds else null
    var query by rememberSaveable(mode) { mutableStateOf("") }
    var showPets by rememberSaveable(mode) { mutableStateOf(false) }
    val choosing = mode != FieldMode.Skip && mode != FieldMode.Clear
    val groups = remember(tax.roles, tax.worlds, allowed, query, choosing) {
        if (choosing) roleGroups(tax.roles, tax.worlds, allowed, query) else emptyMap()
    }
    val worlds = remember(tax.worlds) { tax.worlds.map { it.id to it.name } + (null to "未归入世界观") }
    val mainGroups = remember(groups, worlds) {
        worlds.mapNotNull { (id, name) ->
            groups[id]?.filterNot { it.pet }?.takeIf { it.isNotEmpty() }?.let { name to it }
        }
    }
    val pets = remember(groups) { groups.values.flatten().filter { it.pet } }
    val chosen = remember(picked, mode) {
        if (mode == FieldMode.Remove) Filter(excludedRoleIds = picked) else Filter(roleIds = picked)
    }
    val listState = rememberLazyListState()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val scope = rememberCoroutineScope()
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        state = listState,
        contentPadding = PaddingValues(bottom = 20.dp),
    ) {
        item(key = "world-selector") {
            WorldField(tax, worldId, onWorld)
            Spacer(Modifier.height(12.dp))
        }
        stickyHeader(key = "role-mode") {
            Column(Modifier.fillMaxWidth().background(Ink).padding(vertical = 6.dp)) {
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (choosing) "角色 · 已选 ${picked.size} 位" else "角色",
                        style = T.label,
                        color = Muted,
                        modifier = Modifier.weight(1f),
                    )
                    if (choosing && picked.isNotEmpty()) {
                        Text(
                            "清空已选",
                            style = T.label,
                            color = Accent,
                            modifier = Modifier.clickable { onPick(emptySet()) }.padding(vertical = 4.dp),
                        )
                    }
                }
                ModeSelector(mode) { next ->
                    focus.clearFocus()
                    if (next != mode) {
                        onMode(next)
                        scope.launch { listState.scrollToItem(0) }
                    }
                }
            }
        }
        if (!choosing) {
            item {
                if (mode == FieldMode.Clear) Text("将清空所选稿件的全部角色", color = Warn, style = T.bodySm)
                else Text("保留原有角色", color = Muted, style = T.bodySm)
            }
            return@LazyColumn
        }
        item(key = "role-search") {
            Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (mode == FieldMode.Replace) Text(
                    if (picked.isEmpty()) "选中后将替换原有角色，未选择时不修改" else "将用已选角色替换原有角色",
                    color = Warn, style = T.bodySm)
                Field(query, { query = it }, "搜索角色或世界观")
                if (mainGroups.isEmpty() && pets.isEmpty()) Text(
                    if (allowed?.isEmpty() == true) "所选稿件没有可移除的角色" else "没有匹配的角色",
                    color = Muted, style = T.bodySm)
            }
        }
        mainGroups.forEach { (name, members) ->
            item(key = "world:$name") {
                GroupHint(name)
                PortraitGrid(members, tax, chosen) { role ->
                    onPick(if (role.id in picked) picked - role.id else picked + role.id)
                }
            }
        }
        if (pets.isNotEmpty()) {
            item(key = "pets-toggle") {
                val selectedPets = pets.count { it.id in picked }
                val expanded = showPets || query.isNotBlank()
                Text(
                    buildString {
                        append(if (expanded) "附属角色" else "展开附属角色")
                        if (selectedPets > 0) append(" · 已选 $selectedPets")
                    },
                    color = Accent,
                    style = T.bodySm,
                    modifier = Modifier.fillMaxWidth().clickable { showPets = !showPets }.padding(vertical = 14.dp),
                )
            }
            if (showPets || query.isNotBlank()) {
                item(key = "pets-grid") {
                    PortraitGrid(pets, tax, chosen) { role ->
                        onPick(if (role.id in picked) picked - role.id else picked + role.id)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ArchiveList(
    arts: List<Art>, folders: FolderBook, artwork: Boolean, value: String?, change: (String?) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val counts = remember(arts, artwork) { arts.filter { (it.kind == ArtKind.Artwork) == artwork }.groupingBy { it.folderId }.eachCount() }
    val choices = if (artwork) folders.artworkFolders else folders.nonArtFolders
    val listState = rememberLazyListState()
    LaunchedEffect(query) { listState.scrollToItem(0) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Label(if (artwork) "归档文件夹 · 决定导出目录" else "非稿件分类")
        Field(query, { query = it }, "搜索文件夹")
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f).selectableGroup(), state = listState) {
            item { OptionRow("不修改", value == null) { change(null) } }
            if (artwork) item { OptionRow("未分类", value == "", "${counts[null] ?: 0} 件") { change("") } }
            items(choices.filter { it.name.contains(query.trim(), true) }, key = { it.id }) { folder ->
                OptionRow(folder.name, folder.id == value, "${counts[folder.id] ?: 0} 件") { change(folder.id) }
            }
        }
        if (artwork && folders.writable) NewArchiveAction(folders) { query = ""; change(it) }
        LaunchedEffect(value) {
            if (!value.isNullOrBlank()) {
                val index = choices.filter { it.name.contains(query.trim(), true) }.indexOfFirst { it.id == value }
                val row = index + if (artwork) 2 else 1
                if (index >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == row }) listState.scrollToItem(row)
            }
        }
    }
}

@Composable
internal fun PlatformField(arts: List<Art>, value: String, change: (String) -> Unit) {
    val platforms = remember(arts) {
        arts.map { it.platform.trim() }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
    }
    var open by remember { mutableStateOf(false) }
    Label("平台")
    ArtistField(value, "不修改") { open = true }
    if (open) {
        var input by remember { mutableStateOf(value) }
        AlertDialog(onDismissRequest = { open = false }, containerColor = CardBg,
            title = { Text("选择平台", color = Paper) },
            text = {
                Column {
                    Field(input, { input = it }, "输入新平台，或从下方选择")
                    LazyColumn(Modifier.weight(1f, fill = false).selectableGroup()) {
                        item { OptionRow("不修改", input.isBlank()) { change(""); open = false } }
                        items(platforms, key = { it.key }) { entry ->
                            OptionRow(entry.key, entry.key == input) { change(entry.key); open = false }
                        }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("取消", color = Muted) } },
            confirmButton = { TextButton(onClick = { change(input.trim()); open = false }) { Text("确定", color = Accent) } },
        )
    }
}
