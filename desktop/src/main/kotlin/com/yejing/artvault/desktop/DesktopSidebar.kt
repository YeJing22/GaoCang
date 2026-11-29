package com.yejing.artvault.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.yejing.artvault.Filter
import com.yejing.artvault.KindFilter
import com.yejing.artvault.Role
import com.yejing.artvault.TagEntity
import com.yejing.artvault.UNSORTED_FOLDER
import com.yejing.artvault.counted
import com.yejing.artvault.gapCount
import com.yejing.artvault.groupByInitialJvm
import java.io.File

private sealed interface SidebarPrompt {
    data class TextInput(
        val title: String,
        val placeholder: String,
        val initial: String = "",
        val onConfirm: (String) -> Unit,
    ) : SidebarPrompt

    data class MoveRoleWorld(val role: Role) : SidebarPrompt
    data class MoveTagGroup(val tag: TagEntity) : SidebarPrompt
    data class MergeTagInto(val tag: TagEntity) : SidebarPrompt
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopSidebar(
    state: DesktopVaultState,
    modifier: Modifier = Modifier,
) {
    val totalCount = remember(state.arts) { state.arts.count { it.counted } }
    val cleanCount = remember(state.arts) { state.arts.gapCount() }
    val starCount = remember(state.arts) { state.arts.count { it.starred } }

    val folderCounts = remember(state.arts) {
        val map = HashMap<String, Int>()
        var unsorted = 0
        state.arts.forEach { a ->
            if (a.folderId == null) {
                if (a.counted) unsorted++
            } else {
                map[a.folderId!!] = (map[a.folderId!!] ?: 0) + 1
            }
        }
        map to unsorted
    }
    val worldCounts = remember(state.arts) {
        state.arts.filter { it.counted && it.worldId != null }.groupingBy { it.worldId!! }.eachCount()
    }
    val roleCounts = remember(state.arts) {
        val m = HashMap<String, Int>()
        state.arts.filter { it.counted }.forEach { a -> a.roleIds.forEach { m[it] = (m[it] ?: 0) + 1 } }
        m
    }
    val tagCounts = remember(state.arts) {
        val m = HashMap<String, Int>()
        state.arts.forEach { a -> a.tagIds.forEach { m[it] = (m[it] ?: 0) + 1 } }
        m
    }

    val tagSections = remember(state.tags.all, state.tags.groups, tagCounts) {
        if (state.tags.groups.isNotEmpty()) {
            val byGid = state.tags.all.groupBy { it.groupId }
            buildList {
                state.tags.groups.forEach { g ->
                    add(Triple("tgrp:${g.id}", g.name, byGid[g.id].orEmpty().sortedByDescending { tagCounts[it.id] ?: 0 }))
                }
                val ungrouped = byGid[null].orEmpty().sortedByDescending { tagCounts[it.id] ?: 0 }
                if (ungrouped.isNotEmpty()) {
                    add(Triple("tgrp:__ungrouped__", "未分组", ungrouped))
                }
            }
        } else {
            groupByInitialJvm(state.tags.all) { it.name }.map { (ltr, list) ->
                Triple("tltr:$ltr", ltr, list)
            }
        }
    }

    var prompt by remember { mutableStateOf<SidebarPrompt?>(null) }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(CardBg)
            .padding(horizontal = 10.dp, vertical = 12.dp),
    ) {
        // ── 顶部：库切换器 + Ctrl+K 快速跳转按钮 ──
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            var vaultMenu by remember { mutableStateOf(false) }
            Box(Modifier.weight(1f)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CHigh)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
                        .clickable { vaultMenu = true }
                        .padding(horizontal = 9.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(Accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("稿", color = OnAccent, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = state.root?.name ?: "稿仓",
                            color = Paper,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = state.root?.absolutePath.orEmpty(),
                            color = Muted,
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                DropdownMenu(
                    expanded = vaultMenu,
                    onDismissRequest = { vaultMenu = false },
                    modifier = Modifier.background(CardBg),
                ) {
                    DropdownMenuItem(
                        text = { Text("切换 / 打开其他稿仓…", color = Paper, fontSize = 12.5.sp) },
                        onClick = {
                            vaultMenu = false
                            DesktopOsActions.pickDirectory("选择稿仓根目录", state.root)?.let(state::openVault)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("新建空白稿仓…", color = Paper, fontSize = 12.5.sp) },
                        onClick = {
                            vaultMenu = false
                            DesktopOsActions.pickDirectory("选择空目录初始化新稿仓", state.root)?.let(state::createAndOpenVault)
                        },
                    )
                    state.root?.let { r ->
                        DropdownMenuItem(
                            text = { Text("在资源管理器中打开库目录", color = Paper, fontSize = 12.5.sp) },
                            onClick = {
                                vaultMenu = false
                                DesktopOsActions.openWithSystemDefault(r)
                            },
                        )
                    }
                    val recents = state.prefs.recentVaults.filterNot { it == state.root?.absolutePath }
                    recents.take(4).forEach { path ->
                        val f = File(path)
                        DropdownMenuItem(
                            text = { Text("最近：${f.name}", color = OnMid, fontSize = 12.sp) },
                            onClick = {
                                vaultMenu = false
                                state.openVault(f)
                            },
                        )
                    }
                }
            }

            DIconButton(
                icon = DI.Command,
                bg = CHigh,
                size = 34.dp,
                iconSize = 15.dp,
                tint = OnMid,
                onClick = { state.showCommandPalette = true },
            )
        }

        Spacer(Modifier.height(10.dp))

        // ── Eagle / Allusion 风格可折叠资源树 ──
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // 1. 顶层快捷视图
            item(key = "nav_gallery") {
                val isUnfilteredAll = state.nav == DesktopNav.Gallery &&
                    state.filter.worldId == null &&
                    state.filter.folderId == null &&
                    state.filter.roleIds.isEmpty() &&
                    state.filter.tags.isEmpty() &&
                    state.filter.kind == KindFilter.Artwork
                NavRow(DesktopNav.Gallery, isUnfilteredAll, badge = totalCount.toString()) {
                    state.nav = DesktopNav.Gallery
                    state.filter = Filter(query = state.filter.query, sort = state.filter.sort)
                }
            }
            item(key = "nav_clean") {
                NavRow(
                    DesktopNav.ToClean,
                    state.nav == DesktopNav.ToClean,
                    badge = if (cleanCount > 0) cleanCount.toString() else null,
                    badgeColor = Amber,
                ) {
                    state.nav = DesktopNav.ToClean
                }
            }
            item(key = "nav_star") {
                NavRow(
                    DesktopNav.Starred,
                    state.nav == DesktopNav.Starred,
                    badge = if (starCount > 0) starCount.toString() else null,
                ) {
                    state.nav = DesktopNav.Starred
                }
            }

            // 2. 归档文件夹树
            item(key = "hdr_folders") {
                val collapsed = "sec:folders" in state.collapsedSidebarKeys
                TreeSectionHeader(
                    title = "归档文件夹",
                    collapsed = collapsed,
                    onToggle = { state.toggleSidebarSection("sec:folders") },
                    onAdd = {
                        prompt = SidebarPrompt.TextInput("新建归档文件夹", "输入归档文件夹名称") { name ->
                            state.runEntityAction("新建归档「$name」") { state.folders.ensure(name) }
                        }
                    },
                    onManage = { state.nav = DesktopNav.Folders },
                )
            }
            if ("sec:folders" !in state.collapsedSidebarKeys) {
                items(state.folders.artworkFolders, key = { "fld_${it.id}" }) { fld ->
                    val selected = state.nav.isGridWorkspace && state.filter.folderId == fld.id
                    val excluded = fld.id in state.filter.excludedFolderIds
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        TreeLeafRow(
                            label = fld.name,
                            count = folderCounts.first[fld.id] ?: 0,
                            selected = selected,
                            excluded = excluded,
                            indent = 8.dp,
                            leading = { DIcon(DI.Folder, if (selected) Accent else Muted, size = 13.5.dp) },
                            onClick = { _, alt ->
                                state.focusGalleryWithFilter { cur ->
                                    if (alt) {
                                        val nextEx = if (fld.id in cur.excludedFolderIds) cur.excludedFolderIds - fld.id else cur.excludedFolderIds + fld.id
                                        cur.copy(folderId = if (cur.folderId == fld.id) null else cur.folderId, excludedFolderIds = nextEx)
                                    } else {
                                        cur.copy(
                                            folderId = if (cur.folderId == fld.id) null else fld.id,
                                            excludedFolderIds = cur.excludedFolderIds - fld.id,
                                            kind = KindFilter.Artwork,
                                        )
                                    }
                                }
                            },
                            onRightClick = { menu = true },
                        )
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.background(CardBg)) {
                            DropdownMenuItem(
                                text = { Text("重命名归档…", color = Paper, fontSize = 12.sp) },
                                onClick = {
                                    menu = false
                                    prompt = SidebarPrompt.TextInput("重命名归档文件夹", "新名称", fld.name) { next ->
                                        state.runEntityAction("重命名归档") { state.folders.rename(fld.id, next) }
                                    }
                                },
                            )
                            val artList = state.folders.artworkFolders
                            val idx = artList.indexOfFirst { it.id == fld.id }
                            if (idx > 0) {
                                DropdownMenuItem(
                                    text = { Text("上移", color = Paper, fontSize = 12.sp) },
                                    onClick = {
                                        menu = false
                                        val ids = artList.map { it.id }.toMutableList().apply { add(idx - 1, removeAt(idx)) }
                                        state.runEntityAction("调整归档顺序") { state.folders.reorder(ids) }
                                    },
                                )
                            }
                            if (idx in 0 until artList.lastIndex) {
                                DropdownMenuItem(
                                    text = { Text("下移", color = Paper, fontSize = 12.sp) },
                                    onClick = {
                                        menu = false
                                        val ids = artList.map { it.id }.toMutableList().apply { add(idx + 1, removeAt(idx)) }
                                        state.runEntityAction("调整归档顺序") { state.folders.reorder(ids) }
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("删除归档", color = Warn, fontSize = 12.sp) },
                                onClick = {
                                    menu = false
                                    state.deleteFolder(fld.id)
                                },
                            )
                        }
                    }
                }
                item(key = "fld_unsorted") {
                    val selected = state.nav.isGridWorkspace && state.filter.folderId == UNSORTED_FOLDER
                    val excluded = UNSORTED_FOLDER in state.filter.excludedFolderIds
                    TreeLeafRow(
                        label = "未分类",
                        count = folderCounts.second,
                        selected = selected,
                        excluded = excluded,
                        indent = 8.dp,
                        mutedLabel = true,
                        leading = { DIcon(DI.Folder, Muted, size = 13.5.dp) },
                        onClick = { _, alt ->
                            state.focusGalleryWithFilter { cur ->
                                if (alt) {
                                    val nextEx = if (UNSORTED_FOLDER in cur.excludedFolderIds) cur.excludedFolderIds - UNSORTED_FOLDER else cur.excludedFolderIds + UNSORTED_FOLDER
                                    cur.copy(folderId = if (cur.folderId == UNSORTED_FOLDER) null else cur.folderId, excludedFolderIds = nextEx)
                                } else {
                                    cur.copy(
                                        folderId = if (cur.folderId == UNSORTED_FOLDER) null else UNSORTED_FOLDER,
                                        excludedFolderIds = cur.excludedFolderIds - UNSORTED_FOLDER,
                                        kind = KindFilter.Artwork,
                                    )
                                }
                            }
                        },
                    )
                }
                item(key = "fld_nonart_hdr") {
                    val subCol = "sec:nonart" in state.collapsedSidebarKeys
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { state.toggleSidebarSection("sec:nonart") }
                            .padding(start = 8.dp, end = 6.dp, top = 4.dp, bottom = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(if (subCol) "▸" else "▾", color = Muted, fontSize = 10.sp)
                        Spacer(Modifier.width(4.dp))
                        Text("非稿件分类", color = Muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                        Text(
                            "+",
                            color = Muted,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable {
                                    prompt = SidebarPrompt.TextInput("新建非稿件二级分类", "输入分类名称") { name ->
                                        state.runEntityAction("新建非稿件分类「$name」") { state.folders.ensureNonArt(name) }
                                    }
                                }
                                .padding(horizontal = 4.dp),
                        )
                    }
                }
                if ("sec:nonart" !in state.collapsedSidebarKeys) {
                    items(state.folders.nonArtFolders, key = { "nafld_${it.id}" }) { fld ->
                        val selected = state.nav.isGridWorkspace && state.filter.folderId == fld.id && state.filter.kind == KindFilter.NonArt
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            TreeLeafRow(
                                label = fld.name,
                                count = folderCounts.first[fld.id] ?: 0,
                                selected = selected,
                                indent = 18.dp,
                                onClick = { _, _ ->
                                    state.focusGalleryWithFilter { cur ->
                                        if (cur.folderId == fld.id && cur.kind == KindFilter.NonArt) {
                                            cur.copy(folderId = null, kind = KindFilter.Artwork)
                                        } else {
                                            cur.copy(folderId = fld.id, kind = KindFilter.NonArt)
                                        }
                                    }
                                },
                                onRightClick = if (fld.canModify) ({ menu = true }) else null,
                            )
                            if (fld.canModify) {
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.background(CardBg)) {
                                    DropdownMenuItem(
                                        text = { Text("重命名分类…", color = Paper, fontSize = 12.sp) },
                                        onClick = {
                                            menu = false
                                            prompt = SidebarPrompt.TextInput("重命名非稿件分类", "新名称", fld.name) { next ->
                                                state.runEntityAction("重命名分类") { state.folders.rename(fld.id, next) }
                                            }
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("删除分类", color = Warn, fontSize = 12.sp) },
                                        onClick = {
                                            menu = false
                                            state.deleteFolder(fld.id)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. 世界观 ▸ 角色树
            item(key = "hdr_worlds") {
                val collapsed = "sec:worlds" in state.collapsedSidebarKeys
                TreeSectionHeader(
                    title = "世界观与角色",
                    collapsed = collapsed,
                    onToggle = { state.toggleSidebarSection("sec:worlds") },
                    onAdd = {
                        prompt = SidebarPrompt.TextInput("新建世界观", "输入世界观名称") { name ->
                            state.runEntityAction("新建世界观「$name」") { state.tax.addWorld(name) }
                        }
                    },
                    onManage = { state.nav = DesktopNav.Worlds },
                )
            }
            if ("sec:worlds" !in state.collapsedSidebarKeys) {
                state.tax.worlds.forEach { w ->
                    val wKey = "w_col:${w.id}"
                    val wCollapsed = wKey in state.collapsedSidebarKeys
                    val roles = state.tax.rolesOf(w.id)
                    item(key = "world_${w.id}") {
                        val selected = state.nav.isGridWorkspace && state.filter.worldId == w.id && state.filter.roleIds.isEmpty()
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (selected) AccentC else Color.Transparent)
                                    .onPointerEvent(PointerEventType.Press) { ev ->
                                        if (ev.button == PointerButton.Secondary) menu = true
                                    }
                                    .clickable {
                                        state.focusGalleryWithFilter { cur ->
                                            cur.copy(worldId = if (cur.worldId == w.id && cur.roleIds.isEmpty()) null else w.id, roleIds = emptySet())
                                        }
                                    }
                                    .padding(start = 6.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (wCollapsed) "▸" else "▾",
                                    color = Muted,
                                    fontSize = 11.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .clickable { state.toggleSidebarSection(wKey) }
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                )
                                Text(
                                    w.name,
                                    color = if (selected) Accent else Paper,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "${worldCounts[w.id] ?: 0}",
                                    color = if (selected) Accent else Muted,
                                    fontSize = 10.5.sp,
                                )
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.background(CardBg)) {
                                DropdownMenuItem(
                                    text = { Text("+ 在此世界观新建角色…", color = Accent, fontSize = 12.sp) },
                                    onClick = {
                                        menu = false
                                        prompt = SidebarPrompt.TextInput("在「${w.name}」新建角色", "输入角色名称") { rName ->
                                            state.runEntityAction("新建角色「$rName」") { state.tax.addRole(rName, w.id) }
                                        }
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("重命名世界观…", color = Paper, fontSize = 12.sp) },
                                    onClick = {
                                        menu = false
                                        prompt = SidebarPrompt.TextInput("重命名世界观", "新名称", w.name) { next ->
                                            state.runEntityAction("重命名世界观") { state.tax.renameWorld(w.id, next) }
                                        }
                                    },
                                )
                                val wIdx = state.tax.worlds.indexOfFirst { it.id == w.id }
                                if (wIdx > 0) {
                                    DropdownMenuItem(
                                        text = { Text("上移", color = Paper, fontSize = 12.sp) },
                                        onClick = {
                                            menu = false
                                            val ids = state.tax.worlds.map { it.id }.toMutableList().apply { add(wIdx - 1, removeAt(wIdx)) }
                                            state.runEntityAction("调整世界观顺序") { state.tax.reorderWorlds(ids) }
                                        },
                                    )
                                }
                                if (wIdx in 0 until state.tax.worlds.lastIndex) {
                                    DropdownMenuItem(
                                        text = { Text("下移", color = Paper, fontSize = 12.sp) },
                                        onClick = {
                                            menu = false
                                            val ids = state.tax.worlds.map { it.id }.toMutableList().apply { add(wIdx + 1, removeAt(wIdx)) }
                                            state.runEntityAction("调整世界观顺序") { state.tax.reorderWorlds(ids) }
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("删除世界观", color = Warn, fontSize = 12.sp) },
                                    onClick = {
                                        menu = false
                                        state.deleteWorld(w.id)
                                    },
                                )
                            }
                        }
                    }
                    if (!wCollapsed) {
                        items(roles, key = { "role_${it.id}" }) { role ->
                            SidebarRoleRow(
                                role = role,
                                count = roleCounts[role.id] ?: 0,
                                siblings = roles,
                                state = state,
                                onPrompt = { prompt = it },
                            )
                        }
                    }
                }
                val orphanRoles = state.tax.rolesOf(null)
                if (orphanRoles.isNotEmpty()) {
                    val oKey = "w_col:__orphan__"
                    val oCollapsed = oKey in state.collapsedSidebarKeys
                    item(key = "world_orphan_hdr") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { state.toggleSidebarSection(oKey) }
                                .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(if (oCollapsed) "▸" else "▾", color = Muted, fontSize = 10.sp)
                            Spacer(Modifier.width(4.dp))
                            Text("未归入世界观", color = Muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Text("${orphanRoles.size}", color = Muted, fontSize = 10.5.sp)
                        }
                    }
                    if (!oCollapsed) {
                        items(orphanRoles, key = { "role_${it.id}" }) { role ->
                            SidebarRoleRow(
                                role = role,
                                count = roleCounts[role.id] ?: 0,
                                siblings = orphanRoles,
                                state = state,
                                onPrompt = { prompt = it },
                            )
                        }
                    }
                }
            }

            // 4. 标签分组树（支持分组折叠）
            item(key = "hdr_tags") {
                val collapsed = "sec:tags" in state.collapsedSidebarKeys
                TreeSectionHeader(
                    title = "标签 (${state.tags.all.size})",
                    collapsed = collapsed,
                    onToggle = { state.toggleSidebarSection("sec:tags") },
                    onAdd = {
                        prompt = SidebarPrompt.TextInput("新建标签分组", "输入分组名称") { gName ->
                            state.runEntityAction("新建标签分组「$gName」") { state.tags.addGroup(gName) }
                        }
                    },
                    onManage = { state.nav = DesktopNav.Tags },
                )
            }
            if ("sec:tags" !in state.collapsedSidebarKeys) {
                tagSections.forEach { (secKey, secTitle, list) ->
                    val gCollapsed = secKey in state.collapsedSidebarKeys
                    val grpEntity = if (secKey.startsWith("tgrp:") && secKey != "tgrp:__ungrouped__") {
                        state.tags.groupById(secKey.removePrefix("tgrp:"))
                    } else null
                    item(key = "tagsec_$secKey") {
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .onPointerEvent(PointerEventType.Press) { ev ->
                                        if (ev.button == PointerButton.Secondary && grpEntity != null) menu = true
                                    }
                                    .clickable { state.toggleSidebarSection(secKey) }
                                    .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(if (gCollapsed) "▸" else "▾", color = Muted, fontSize = 10.sp)
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    secTitle,
                                    color = if (secKey == "tgrp:__ungrouped__") Muted else Accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text("${list.size}", color = Muted, fontSize = 10.sp)
                            }
                            if (grpEntity != null) {
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.background(CardBg)) {
                                    DropdownMenuItem(
                                        text = { Text("重命名分组…", color = Paper, fontSize = 12.sp) },
                                        onClick = {
                                            menu = false
                                            prompt = SidebarPrompt.TextInput("重命名标签分组", "新分组名", grpEntity.name) { next ->
                                                state.runEntityAction("重命名标签分组") { state.tags.renameGroup(grpEntity.id, next) }
                                            }
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("在标签页管理成员…", color = Accent, fontSize = 12.sp) },
                                        onClick = {
                                            menu = false
                                            state.nav = DesktopNav.Tags
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("删除分组（不删标签）", color = Warn, fontSize = 12.sp) },
                                        onClick = {
                                            menu = false
                                            state.runEntityAction("删除标签分组") { state.tags.deleteGroup(grpEntity.id) }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (!gCollapsed) {
                        items(list, key = { "tag_${it.id}" }) { t ->
                            val selected = state.nav.isGridWorkspace && t.name in state.filter.tags
                            val excluded = t.name in state.filter.excludedTags
                            var menu by remember { mutableStateOf(false) }
                            Box {
                                TreeLeafRow(
                                    label = "#${t.name}",
                                    count = tagCounts[t.id] ?: 0,
                                    selected = selected,
                                    excluded = excluded,
                                    indent = 18.dp,
                                    onClick = { ctrl, alt ->
                                        state.focusGalleryWithFilter { cur ->
                                            when {
                                                alt -> {
                                                    val nextEx = if (t.name in cur.excludedTags) cur.excludedTags - t.name else cur.excludedTags + t.name
                                                    cur.copy(tags = cur.tags - t.name, excludedTags = nextEx)
                                                }
                                                ctrl -> {
                                                    val nextInc = if (t.name in cur.tags) cur.tags - t.name else cur.tags + t.name
                                                    cur.copy(tags = nextInc, excludedTags = cur.excludedTags - t.name)
                                                }
                                                else -> {
                                                    val onlyThis = cur.tags.size == 1 && t.name in cur.tags
                                                    cur.copy(tags = if (onlyThis) emptySet() else setOf(t.name), excludedTags = cur.excludedTags - t.name)
                                                }
                                            }
                                        }
                                    },
                                    onRightClick = { menu = true },
                                )
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.background(CardBg)) {
                                    DropdownMenuItem(
                                        text = { Text("重命名标签…", color = Paper, fontSize = 12.sp) },
                                        onClick = {
                                            menu = false
                                            prompt = SidebarPrompt.TextInput("重命名标签", "新标签名", t.name) { next ->
                                                state.runEntityAction("重命名标签") { state.tags.rename(t.id, next) }
                                            }
                                        },
                                    )
                                    if (state.tags.groups.isNotEmpty()) {
                                        DropdownMenuItem(
                                            text = { Text("移动到分组…", color = Paper, fontSize = 12.sp) },
                                            onClick = {
                                                menu = false
                                                prompt = SidebarPrompt.MoveTagGroup(t)
                                            },
                                        )
                                    }
                                    if (state.tags.all.size > 1) {
                                        DropdownMenuItem(
                                            text = { Text("合并到其他标签…", color = Paper, fontSize = 12.sp) },
                                            onClick = {
                                                menu = false
                                                prompt = SidebarPrompt.MergeTagInto(t)
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("删除标签", color = Warn, fontSize = 12.sp) },
                                        onClick = {
                                            menu = false
                                            state.deleteTag(t.id)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 5. 工作台与维护工具
            item(key = "hdr_tools") {
                val collapsed = "sec:tools" in state.collapsedSidebarKeys
                TreeSectionHeader(
                    title = "名录、统计与维护",
                    collapsed = collapsed,
                    onToggle = { state.toggleSidebarSection("sec:tools") },
                )
            }
            if ("sec:tools" !in state.collapsedSidebarKeys) {
                item(key = "nav_artists") {
                    NavRow(DesktopNav.Artists, state.nav == DesktopNav.Artists, badge = state.artists.all.size.toString()) {
                        state.nav = DesktopNav.Artists
                    }
                }
                item(key = "nav_graph") {
                    NavRow(DesktopNav.RoleGraph, state.nav == DesktopNav.RoleGraph) {
                        state.nav = DesktopNav.RoleGraph
                    }
                }
                item(key = "nav_stats") {
                    NavRow(DesktopNav.Stats, state.nav == DesktopNav.Stats) {
                        state.nav = DesktopNav.Stats
                    }
                }
                item(key = "nav_similar") {
                    NavRow(DesktopNav.Similar, state.nav == DesktopNav.Similar) {
                        state.nav = DesktopNav.Similar
                    }
                }
                item(key = "nav_doctor") {
                    NavRow(DesktopNav.Doctor, state.nav == DesktopNav.Doctor) {
                        state.nav = DesktopNav.Doctor
                    }
                }
                item(key = "nav_trash") {
                    NavRow(
                        DesktopNav.Trash,
                        state.nav == DesktopNav.Trash,
                        badge = if (state.trashCount > 0) state.trashCount.toString() else null,
                        badgeColor = Warn,
                    ) {
                        state.nav = DesktopNav.Trash
                    }
                }
                item(key = "nav_history") {
                    NavRow(DesktopNav.History, state.nav == DesktopNav.History) {
                        state.nav = DesktopNav.History
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(OutlineSoft))
        Spacer(Modifier.height(8.dp))

        // ── 底部：同步状态 + GIF 开关 + 4 套主题快切 ──
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(Mint))
            Spacer(Modifier.width(6.dp))
            Text(
                text = state.syncNotice ?: "同步监听中",
                color = if (state.syncNotice != null) Mint else Muted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (state.autoPlayGif) "GIF动" else "GIF静",
                color = if (state.autoPlayGif) Accent else Muted,
                fontSize = 10.5.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(CHigh)
                    .clickable { state.toggleAutoPlayGif() }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            Spacer(Modifier.width(4.dp))
            DIconButton(
                icon = DI.Refresh,
                size = 24.dp,
                iconSize = 13.dp,
                onClick = { state.refreshExternalSync() },
            )
        }

        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(DesktopThemeState.preset.label, color = Muted, fontSize = 10.5.sp, modifier = Modifier.weight(1f), maxLines = 1)
            DesktopThemePreset.entries.forEach { preset ->
                val active = DesktopThemeState.preset == preset
                Box(
                    modifier = Modifier
                        .size(19.dp)
                        .clip(CircleShape)
                        .background(preset.palette.ink)
                        .border(
                            width = if (active) 2.dp else 1.dp,
                            color = if (active) preset.palette.accent else Outline,
                            shape = CircleShape,
                        )
                        .clickable { state.selectTheme(preset) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(7.5.dp).clip(CircleShape).background(preset.palette.accent))
                }
            }
        }
    }

    // 侧边栏原地管理小弹窗
    when (val p = prompt) {
        is SidebarPrompt.TextInput -> {
            var txt by remember(p) { mutableStateOf(p.initial) }
            Dialog(onDismissRequest = { prompt = null }) {
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CardBg)
                        .border(1.dp, Outline, RoundedCornerShape(14.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(p.title, color = Paper, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    DTextField(txt, { txt = it }, p.placeholder, onCommit = {
                        val v = txt.trim()
                        if (v.isNotEmpty()) {
                            p.onConfirm(v)
                            prompt = null
                        }
                    })
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        DButton("取消", onClick = { prompt = null })
                        Spacer(Modifier.width(8.dp))
                        DButton("确定", primary = true, enabled = txt.isNotBlank(), onClick = {
                            val v = txt.trim()
                            if (v.isNotEmpty()) {
                                p.onConfirm(v)
                                prompt = null
                            }
                        })
                    }
                }
            }
        }
        is SidebarPrompt.MoveRoleWorld -> {
            Dialog(onDismissRequest = { prompt = null }) {
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CardBg)
                        .border(1.dp, Outline, RoundedCornerShape(14.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("将「${p.role.name}」移到世界观", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    DChip("未归入世界观", selected = p.role.worldId == null, modifier = Modifier.fillMaxWidth()) {
                        state.runEntityAction("移动角色世界观") { state.tax.moveRole(p.role.id, null) }
                        prompt = null
                    }
                    state.tax.worlds.forEach { w ->
                        DChip(w.name, selected = p.role.worldId == w.id, modifier = Modifier.fillMaxWidth()) {
                            state.runEntityAction("移动角色世界观") { state.tax.moveRole(p.role.id, w.id) }
                            prompt = null
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    DButton("取消", modifier = Modifier.align(Alignment.End), onClick = { prompt = null })
                }
            }
        }
        is SidebarPrompt.MoveTagGroup -> {
            Dialog(onDismissRequest = { prompt = null }) {
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CardBg)
                        .border(1.dp, Outline, RoundedCornerShape(14.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("将标签「#${p.tag.name}」移入分组", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    DChip("未分组", selected = p.tag.groupId == null, modifier = Modifier.fillMaxWidth()) {
                        state.runEntityAction("移动标签分组") { state.tags.setTagGroup(p.tag.id, null) }
                        prompt = null
                    }
                    state.tags.groups.forEach { g ->
                        DChip(g.name, selected = p.tag.groupId == g.id, modifier = Modifier.fillMaxWidth()) {
                            state.runEntityAction("移动标签分组") { state.tags.setTagGroup(p.tag.id, g.id) }
                            prompt = null
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    DButton("取消", modifier = Modifier.align(Alignment.End), onClick = { prompt = null })
                }
            }
        }
        is SidebarPrompt.MergeTagInto -> {
            var q by remember { mutableStateOf("") }
            val others = remember(state.tags.all, q) {
                state.tags.all.filter { it.id != p.tag.id && (q.isBlank() || it.name.contains(q.trim(), ignoreCase = true)) }
            }
            Dialog(onDismissRequest = { prompt = null }) {
                Column(
                    modifier = Modifier
                        .width(380.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CardBg)
                        .border(1.dp, Outline, RoundedCornerShape(14.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("将「#${p.tag.name}」合并到目标标签", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("所有引用该标签的稿件将自动改挂到目标标签", color = Muted, fontSize = 11.5.sp)
                    DTextField(q, { q = it }, "搜索目标标签…")
                    LazyColumn(Modifier.height(220.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(others, key = { it.id }) { target ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CHigh)
                                    .clickable {
                                        state.mergeTag(p.tag.id, target.id)
                                        prompt = null
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("#${target.name}", color = Paper, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                                Text("合并到此", color = Accent, fontSize = 11.sp)
                            }
                        }
                    }
                    DButton("取消", modifier = Modifier.align(Alignment.End), onClick = { prompt = null })
                }
            }
        }
        null -> Unit
    }
}

@Composable
private fun SidebarRoleRow(
    role: Role,
    count: Int,
    siblings: List<Role>,
    state: DesktopVaultState,
    onPrompt: (SidebarPrompt) -> Unit,
) {
    val selected = state.nav.isGridWorkspace && role.id in state.filter.roleIds
    val excluded = role.id in state.filter.excludedRoleIds
    val avatarFile = remember(role.id, role.avatar, state.dataRevision) { state.tax.avatarFile(role) }
    val avatarBmp = rememberThumbBitmap(avatarFile)
    var menu by remember { mutableStateOf(false) }

    Box {
        TreeLeafRow(
            label = if (role.pet) "${role.name} · ${state.prefs.petLabel}" else role.name,
            count = count,
            selected = selected,
            excluded = excluded,
            indent = 18.dp,
            leading = {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(CHigh)
                        .border(0.8.dp, if (selected) Accent else OutlineSoft, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (avatarBmp != null) {
                        Image(avatarBmp, role.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else {
                        Text(role.name.take(1), color = Accent, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            },
            onClick = { ctrl, alt ->
                state.focusGalleryWithFilter { cur ->
                    when {
                        alt -> {
                            val nextEx = if (role.id in cur.excludedRoleIds) cur.excludedRoleIds - role.id else cur.excludedRoleIds + role.id
                            cur.copy(roleIds = cur.roleIds - role.id, excludedRoleIds = nextEx)
                        }
                        ctrl -> {
                            val nextInc = if (role.id in cur.roleIds) cur.roleIds - role.id else cur.roleIds + role.id
                            cur.copy(roleIds = nextInc, excludedRoleIds = cur.excludedRoleIds - role.id)
                        }
                        else -> {
                            val onlyThis = cur.roleIds.size == 1 && role.id in cur.roleIds
                            cur.copy(roleIds = if (onlyThis) emptySet() else setOf(role.id), excludedRoleIds = cur.excludedRoleIds - role.id)
                        }
                    }
                }
            },
            onRightClick = { menu = true },
        )

        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.background(CardBg)) {
            DropdownMenuItem(
                text = { Text("角色档案（头像 / 服设 / 关系）…", color = Accent, fontSize = 12.sp) },
                onClick = {
                    menu = false
                    state.activeRoleDetailId = role.id
                },
            )
            DropdownMenuItem(
                text = { Text("重命名角色…", color = Paper, fontSize = 12.sp) },
                onClick = {
                    menu = false
                    onPrompt(
                        SidebarPrompt.TextInput("重命名角色", "新角色名", role.name) { next ->
                            state.runEntityAction("重命名角色") { state.tax.renameRole(role.id, next) }
                        }
                    )
                },
            )
            DropdownMenuItem(
                text = { Text("移动到其他世界观…", color = Paper, fontSize = 12.sp) },
                onClick = {
                    menu = false
                    onPrompt(SidebarPrompt.MoveRoleWorld(role))
                },
            )
            DropdownMenuItem(
                text = { Text(if (role.pet) "取消${state.prefs.petLabel}标记" else "设为${state.prefs.petLabel}", color = Paper, fontSize = 12.sp) },
                onClick = {
                    menu = false
                    state.runEntityAction("切换附属标记") { state.tax.setPet(role.id, !role.pet) }
                },
            )
            val idx = siblings.indexOfFirst { it.id == role.id }
            if (idx > 0) {
                DropdownMenuItem(
                    text = { Text("上移", color = Paper, fontSize = 12.sp) },
                    onClick = {
                        menu = false
                        val ids = siblings.map { it.id }.toMutableList().apply { add(idx - 1, removeAt(idx)) }
                        state.runEntityAction("调整角色顺序") { state.tax.reorderRolesWithin(role.worldId, ids) }
                    },
                )
            }
            if (idx in 0 until siblings.lastIndex) {
                DropdownMenuItem(
                    text = { Text("下移", color = Paper, fontSize = 12.sp) },
                    onClick = {
                        menu = false
                        val ids = siblings.map { it.id }.toMutableList().apply { add(idx + 1, removeAt(idx)) }
                        state.runEntityAction("调整角色顺序") { state.tax.reorderRolesWithin(role.worldId, ids) }
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("删除角色", color = Warn, fontSize = 12.sp) },
                onClick = {
                    menu = false
                    state.deleteRole(role.id)
                },
            )
        }
    }
}

@Composable
private fun TreeSectionHeader(
    title: String,
    collapsed: Boolean,
    onToggle: () -> Unit,
    onAdd: (() -> Unit)? = null,
    onManage: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 2.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (collapsed) "▸" else "▾", color = Muted, fontSize = 10.5.sp)
        Spacer(Modifier.width(5.dp))
        Text(
            text = title,
            color = Muted,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        if (onManage != null) {
            Text(
                "管理",
                color = Muted,
                fontSize = 10.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(onClick = onManage)
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        if (onAdd != null) {
            Spacer(Modifier.width(2.dp))
            Text(
                "＋",
                color = Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(onClick = onAdd)
                    .padding(horizontal = 4.dp),
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TreeLeafRow(
    label: String,
    count: Int,
    selected: Boolean,
    excluded: Boolean = false,
    indent: Dp = 8.dp,
    mutedLabel: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    onClick: (ctrl: Boolean, alt: Boolean) -> Unit,
    onRightClick: (() -> Unit)? = null,
) {
    val bg = when {
        excluded -> WarnC
        selected -> AccentC
        else -> Color.Transparent
    }
    val fg = when {
        excluded -> Warn
        selected -> Accent
        mutedLabel -> OnMid
        else -> Paper
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .onPointerEvent(PointerEventType.Press) { ev ->
                when (ev.button) {
                    PointerButton.Secondary -> onRightClick?.invoke()
                    PointerButton.Primary -> {
                        onClick(ev.keyboardModifiers.isCtrlPressed, ev.keyboardModifiers.isAltPressed)
                    }
                    else -> Unit
                }
            }
            .padding(start = indent, end = 8.dp, top = 4.5.dp, bottom = 4.5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text = if (excluded) "不含 $label" else label,
            color = fg,
            fontSize = 12.sp,
            fontWeight = if (selected || excluded) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (count > 0) {
            Text(
                text = count.toString(),
                color = if (selected) Accent else Muted,
                fontSize = 10.5.sp,
            )
        }
    }
}

@Composable
private fun NavRow(
    item: DesktopNav,
    selected: Boolean,
    badge: String? = null,
    badgeColor: Color = Muted,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) AccentC else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DIcon(item.icon, tint = if (selected) Accent else OnMid, size = 14.5.dp, filled = selected)
        Spacer(Modifier.width(8.dp))
        Text(
            text = item.label,
            color = if (selected) Accent else Paper,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!badge.isNullOrBlank()) {
            Text(
                text = badge,
                color = if (selected) Accent else badgeColor,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
