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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image as SkiaImage
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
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
    val presetList = remember(state.filterPresets, state.dataRevision) { state.filterPresets.all }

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
    var showToolbox by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    val brandIconBmp = remember {
        runCatching {
            DesktopVaultState::class.java.getResourceAsStream("/gaocang.png")?.use { stream ->
                SkiaImage.makeFromEncoded(stream.readBytes()).toComposeImageBitmap()
            }
        }.getOrNull()
    }

    // ── 64dp 折叠图标轨模式 ──
    if (state.sidebarCollapsed) {
        Column(
            modifier = modifier
                .fillMaxHeight()
                .glassSurface(level = 1, shape = RoundedCornerShape(20.dp), elevation = 10.dp)
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 展开侧边栏按钮与展开态顶部收起按钮保持同一 Y 轴位置
            DIconButton(
                icon = DI.SidebarCollapse,
                bg = AccentC,
                tint = Accent,
                size = 34.dp,
                iconSize = 15.dp,
                onClick = { state.toggleSidebarCollapsed() },
            )
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (brandIconBmp != null) Color.Transparent else Accent)
                    .clickable { state.toggleSidebarCollapsed() },
                contentAlignment = Alignment.Center,
            ) {
                if (brandIconBmp != null) {
                    Image(brandIconBmp, "稿仓", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                } else {
                    Text("稿", color = OnAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
            DIconButton(
                icon = DI.Command,
                bg = CHigh,
                size = 36.dp,
                iconSize = 16.dp,
                tint = OnMid,
                onClick = { state.showCommandPalette = true },
            )
            Box(Modifier.width(28.dp).height(1.dp).background(GlassLine))

            listOf(DesktopNav.Gallery, DesktopNav.ToClean, DesktopNav.Starred, DesktopNav.OrderMatcher).forEach { navItem ->
                val sel = state.nav == navItem
                DIconButton(
                    icon = navItem.icon,
                    bg = if (sel) AccentC else Color.Transparent,
                    tint = if (sel) Accent else OnMid,
                    size = 38.dp,
                    iconSize = 17.dp,
                    filled = sel,
                    onClick = { state.nav = navItem },
                )
            }

            Spacer(Modifier.weight(1f))
            Box(Modifier.width(28.dp).height(1.dp).background(GlassLine))

            DIconButton(
                icon = DI.Toolbox,
                bg = if (showToolbox) AccentC else Color.Transparent,
                tint = if (showToolbox) Accent else OnMid,
                size = 38.dp,
                iconSize = 17.dp,
                onClick = { showToolbox = !showToolbox; showSettings = false },
            )
            DIconButton(
                icon = DI.Settings,
                bg = if (showSettings) AccentC else Color.Transparent,
                tint = if (showSettings) Accent else OnMid,
                size = 38.dp,
                iconSize = 17.dp,
                onClick = { showSettings = !showSettings; showToolbox = false },
            )
        }
        if (showToolbox) {
            SidebarToolboxDialog(state) { showToolbox = false }
        }
        if (showSettings) {
            SidebarSettingsDialog(state) { showSettings = false }
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .glassSurface(level = 1, shape = RoundedCornerShape(20.dp), elevation = 10.dp)
            .padding(horizontal = 10.dp, vertical = 12.dp),
    ) {
        // ── 顶部：液态玻璃库切换卡 + ⌘K + 折叠图标轨按钮 ──
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            var vaultMenu by remember { mutableStateOf(false) }
            Box(Modifier.weight(1f)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassSurface(level = 2, shape = RoundedCornerShape(12.dp), elevation = 4.dp)
                        .clickable { vaultMenu = true }
                        .padding(horizontal = 9.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (brandIconBmp != null) Color.Transparent else Accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (brandIconBmp != null) {
                            Image(brandIconBmp, "稿仓", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        } else {
                            Text("稿", color = OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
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
                            text = "$totalCount 件 · ${state.syncNotice ?: "已同步"}",
                            color = if (state.syncNotice != null) Mint else Muted,
                            fontSize = 10.sp,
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
                size = 32.dp,
                iconSize = 14.5.dp,
                tint = OnMid,
                onClick = { state.showCommandPalette = true },
            )
            DIconButton(
                icon = DI.SidebarCollapse,
                size = 28.dp,
                iconSize = 14.dp,
                tint = Muted,
                onClick = { state.toggleSidebarCollapsed() },
            )
        }

        Spacer(Modifier.height(10.dp))

        // ── Eagle / Allusion 风格可折叠资源树 ──
        val sidebarListState = rememberLazyListState()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = sidebarListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(end = 10.dp, bottom = 12.dp),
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
            item(key = "nav_order_matcher") {
                val unpricedCount = remember(state.arts) { state.arts.count { it.counted && it.priceTotal == null } }
                NavRow(
                    DesktopNav.OrderMatcher,
                    state.nav == DesktopNav.OrderMatcher,
                    badge = if (unpricedCount > 0) "待记$unpricedCount" else null,
                    badgeColor = Accent,
                ) {
                    state.nav = DesktopNav.OrderMatcher
                }
            }

            // 1.5 随库同步的筛选预设
            item(key = "hdr_presets") {
                val collapsed = "sec:presets" in state.collapsedSidebarKeys
                TreeSectionHeader(
                    title = "筛选预设",
                    collapsed = collapsed,
                    onToggle = { state.toggleSidebarSection("sec:presets") },
                    onAdd = {
                        if (state.filter.isEmpty) {
                            state.showToast("请先设置筛选条件再保存预设")
                        } else {
                            val suggested = com.yejing.artvault.FilterPresets.autoName(
                                state.filter, state.tax, state.tags, state.folders,
                            )
                            prompt = SidebarPrompt.TextInput("保存当前筛选为预设", "输入预设名称", suggested) { name ->
                                state.saveFilterPreset(name, state.filter)
                            }
                        }
                    },
                )
            }
            if ("sec:presets" !in state.collapsedSidebarKeys) {
                if (presetList.isEmpty()) {
                    item(key = "presets_empty") {
                        Text(
                            "暂无预设，可在筛选栏保存",
                            color = Muted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(start = 18.dp, top = 2.dp, bottom = 4.dp),
                        )
                    }
                } else {
                    items(presetList, key = { "preset_${it.name}" }) { preset ->
                        var menu by remember { mutableStateOf(false) }
                        val ruleCnt = preset.filter.activeRuleGroups.sumOf { it.rules.size }
                        Box {
                            TreeLeafRow(
                                label = preset.name,
                                count = ruleCnt,
                                selected = false,
                                indent = 8.dp,
                                state = state,
                                leading = { DIcon(DI.Filter, if (ruleCnt > 0) Accent else Muted, size = 13.dp) },
                                onClick = { _, _ -> state.applyFilterPreset(preset) },
                                onRightClick = { menu = true },
                                onMiddleClick = { state.applyFilterPreset(preset, openInNewTab = true) },
                            )
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.background(CardBg)) {
                                DropdownMenuItem(
                                    text = { Text("在新标签页打开", color = Accent, fontSize = 12.sp) },
                                    onClick = {
                                        menu = false
                                        state.applyFilterPreset(preset, openInNewTab = true)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("重命名预设…", color = Paper, fontSize = 12.sp) },
                                    onClick = {
                                        menu = false
                                        prompt = SidebarPrompt.TextInput("重命名筛选预设", "新名称", preset.name) { next ->
                                            state.renameFilterPreset(preset.name, next)
                                        }
                                    },
                                )
                                if (!state.filter.isEmpty) {
                                    DropdownMenuItem(
                                        text = { Text("用当前筛选覆盖更新", color = Accent, fontSize = 12.sp) },
                                        onClick = {
                                            menu = false
                                            state.saveFilterPreset(preset.name, state.filter)
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("删除预设", color = Warn, fontSize = 12.sp) },
                                    onClick = {
                                        menu = false
                                        state.deleteFilterPreset(preset.name)
                                    },
                                )
                            }
                        }
                    }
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
                            dropTarget = SidebarDropTarget.ArchiveFolder(fld.id, fld.name),
                            state = state,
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
                            onMiddleClick = {
                                state.focusGalleryWithFilter(openInNewTab = true) {
                                    Filter(folderId = fld.id, kind = KindFilter.Artwork, sort = it.sort)
                                }
                            },
                        )
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.background(CardBg)) {
                            DropdownMenuItem(
                                text = { Text("在新标签页打开", color = Accent, fontSize = 12.sp) },
                                onClick = {
                                    menu = false
                                    state.focusGalleryWithFilter(openInNewTab = true) {
                                        Filter(folderId = fld.id, kind = KindFilter.Artwork, sort = it.sort)
                                    }
                                },
                            )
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
                        dropTarget = SidebarDropTarget.ArchiveFolder(null, "未分类"),
                        state = state,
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
                                dropTarget = SidebarDropTarget.NonArtFolder(fld.id, fld.name),
                                state = state,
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
                        val wDrop = remember(w.id, w.name) { SidebarDropTarget.World(w.id, w.name) }
                        val dropHovered = state.hoveredDropTarget == wDrop
                        var menu by remember { mutableStateOf(false) }
                        DisposableEffect(wDrop) {
                            onDispose { state.sidebarDropBounds.remove(wDrop) }
                        }
                        Box {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onGloballyPositioned { coords ->
                                        state.sidebarDropBounds[wDrop] = Rect(coords.positionInWindow(), coords.size.toSize())
                                    }
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (dropHovered) AccentC2 else if (selected) AccentC else Color.Transparent)
                                    .then(if (dropHovered) Modifier.border(1.5.dp, Accent, RoundedCornerShape(7.dp)) else Modifier)
                                    .onPointerEvent(PointerEventType.Press) { ev ->
                                        when (ev.button) {
                                            PointerButton.Secondary -> menu = true
                                            PointerButton.Tertiary -> state.focusGalleryWithFilter(openInNewTab = true) {
                                                Filter(worldId = w.id, sort = it.sort)
                                            }
                                            else -> Unit
                                        }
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
                                        text = { Text("适用角色范围…", color = Paper, fontSize = 12.sp) },
                                        onClick = {
                                            menu = false
                                            state.scopingTagGroupId = grpEntity.id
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
                                            state.requestConfirm(
                                                title = "删除标签分组「${grpEntity.name}」",
                                                message = "将解散该分组，组内标签会保留并移至「未分组」，不会删除任何标签或稿件引用。可按 Ctrl+Z 撤销。",
                                                confirmLabel = "确认删除",
                                                danger = true,
                                            ) {
                                                state.runEntityAction("删除标签分组") { state.tags.deleteGroup(grpEntity.id) }
                                            }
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
                                    dropTarget = SidebarDropTarget.TagNode(t.name),
                                    state = state,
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
                                    onMiddleClick = {
                                        state.focusGalleryWithFilter(openInNewTab = true) {
                                            Filter(tags = setOf(t.name), sort = it.sort)
                                        }
                                    },
                                )
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.background(CardBg)) {
                                    DropdownMenuItem(
                                        text = { Text("在新标签页打开", color = Accent, fontSize = 12.sp) },
                                        onClick = {
                                            menu = false
                                            state.focusGalleryWithFilter(openInNewTab = true) {
                                                Filter(tags = setOf(t.name), sort = it.sort)
                                            }
                                        },
                                    )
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

            }
            DVerticalScrollbar(
                state = sidebarListState,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            )
        }

        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(GlassLine))
        Spacer(Modifier.height(6.dp))

        // ── 底部固定区：工具箱弹层 + 设置弹层（收纳全部低频工具与开关） ──
        if (showToolbox) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .glassSurface(level = 2, shape = RoundedCornerShape(14.dp), elevation = 12.dp)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val tools = listOf(
                    Triple(DesktopNav.Artists, "画师名录", "${state.artists.all.size}"),
                    Triple(DesktopNav.RoleGraph, "关系图谱", null),
                    Triple(DesktopNav.Stats, "账本统计", null),
                    Triple(DesktopNav.Similar, "相似查重", null),
                    Triple(DesktopNav.Doctor, "一致性体检", null),
                    Triple(DesktopNav.Quarantine, "隔离区", if (state.quarantineCount > 0) "${state.quarantineCount}" else null),
                    Triple(DesktopNav.Trash, "回收站", if (state.trashCount > 0) "${state.trashCount}" else null),
                    Triple(DesktopNav.History, "操作历史", null),
                )
                tools.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        pair.forEach { (navItem, label, badge) ->
                            val sel = state.nav == navItem
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (sel) AccentC else Color.Transparent)
                                    .clickable {
                                        state.nav = navItem
                                        showToolbox = false
                                    }
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                DIcon(navItem.icon, if (sel) Accent else OnMid, size = 14.dp, filled = sel)
                                Text(label, color = if (sel) Accent else Paper, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (!badge.isNullOrBlank()) {
                                    Text(badge, color = if (navItem == DesktopNav.Trash || navItem == DesktopNav.Quarantine) Warn else Muted, fontSize = 10.sp)
                                }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        if (showSettings) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .glassSurface(level = 2, shape = RoundedCornerShape(14.dp), elevation = 12.dp)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassSegmented(
                    labels = listOf("日间玻璃", "夜间玻璃"),
                    selectedIndex = if (state.isDarkTheme) 1 else 0,
                    onSelect = { state.updateDarkTheme(it == 1) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("强调色", color = Muted, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        DesktopAccent.entries.forEach { acc ->
                            val active = state.accentChoice == acc
                            val swatch = if (state.isDarkTheme) acc.dark else acc.light
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(swatch)
                                    .border(if (active) 2.dp else 0.dp, if (active) Paper else Color.Transparent, CircleShape)
                                    .clickable { state.selectAccent(acc) },
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("界面缩放", color = Muted, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(1.0f to "100%", 1.15f to "115%", 1.3f to "130%", 1.45f to "145%").forEach { (sc, lbl) ->
                            val on = kotlin.math.abs(state.uiScale - sc) < 0.03f
                            Text(
                                lbl,
                                color = if (on) Accent else OnMid,
                                fontSize = 10.5.sp,
                                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (on) AccentC else CHigh)
                                    .clickable { state.updateUiScale(sc) }
                                    .padding(horizontal = 5.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { state.toggleHidePrices() }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("隐藏全部金额 (¥****)", color = Paper, fontSize = 11.5.sp, modifier = Modifier.weight(1f))
                    Text(if (state.hidePrices) "已开启" else "关闭", color = if (state.hidePrices) Amber else Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { state.updateAutoFoldRoleTagGroups(!state.autoFoldRoleTagGroups) }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("选标自动折叠非当前角色分组", color = Paper, fontSize = 11.5.sp, modifier = Modifier.weight(1f))
                    Text(
                        if (state.autoFoldRoleTagGroups) "开启" else "关闭",
                        color = if (state.autoFoldRoleTagGroups) Accent else Muted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { state.toggleAutoPlayGif() }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("自动播放 GIF 动图", color = Paper, fontSize = 11.5.sp, modifier = Modifier.weight(1f))
                    Text(if (state.autoPlayGif) "开启" else "静态", color = if (state.autoPlayGif) Accent else Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(Mint))
                    Spacer(Modifier.width(6.dp))
                    Text(state.syncNotice ?: "Syncthing 监听中", color = Muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    DIconButton(DI.Refresh, size = 24.dp, iconSize = 13.dp, onClick = { state.refreshExternalSync() })
                }
            }
        }

        val inToolPage = state.nav in setOf(
            DesktopNav.Artists, DesktopNav.RoleGraph, DesktopNav.Stats,
            DesktopNav.Similar, DesktopNav.Doctor, DesktopNav.Quarantine, DesktopNav.Trash, DesktopNav.History,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(if (showToolbox || inToolPage) AccentC else Color.Transparent)
                .clickable { showToolbox = !showToolbox; showSettings = false }
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DIcon(DI.Toolbox, if (showToolbox || inToolPage) Accent else OnMid, size = 15.dp)
            Spacer(Modifier.width(8.dp))
            Text("工具箱", color = if (showToolbox || inToolPage) Accent else Paper, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(if (showToolbox) "▾" else "▴", color = Muted, fontSize = 11.sp)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(if (showSettings) AccentC else Color.Transparent)
                .clickable { showSettings = !showSettings; showToolbox = false }
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DIcon(DI.Settings, if (showSettings) Accent else OnMid, size = 15.dp)
            Spacer(Modifier.width(8.dp))
            Text("设置", color = if (showSettings) Accent else Paper, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(
                if (state.hidePrices) "隐私已开" else "${if (state.isDarkTheme) "夜间" else "日间"} · ${state.accentChoice.label.take(2)}",
                color = if (state.hidePrices) Amber else Muted,
                fontSize = 10.5.sp,
            )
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
                        .glassModalSurface(shape = RoundedCornerShape(16.dp))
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
                        .glassModalSurface(shape = RoundedCornerShape(16.dp))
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
                        .glassModalSurface(shape = RoundedCornerShape(16.dp))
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
                        .glassModalSurface(shape = RoundedCornerShape(16.dp))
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
            dropTarget = SidebarDropTarget.RoleNode(role.id, role.name),
            state = state,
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
    dropTarget: SidebarDropTarget? = null,
    state: DesktopVaultState? = null,
    leading: (@Composable () -> Unit)? = null,
    onClick: (ctrl: Boolean, alt: Boolean) -> Unit,
    onRightClick: (() -> Unit)? = null,
    onMiddleClick: (() -> Unit)? = null,
) {
    if (dropTarget != null && state != null) {
        DisposableEffect(dropTarget) {
            onDispose { state.sidebarDropBounds.remove(dropTarget) }
        }
    }
    val dropHovered = dropTarget != null && state?.hoveredDropTarget == dropTarget
    val bg = when {
        dropHovered -> AccentC2
        excluded -> WarnC
        selected -> AccentC
        else -> Color.Transparent
    }
    val fg = when {
        dropHovered -> Accent
        excluded -> Warn
        selected -> Accent
        mutedLabel -> OnMid
        else -> Paper
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (dropTarget != null && state != null) {
                    Modifier.onGloballyPositioned { coords ->
                        state.sidebarDropBounds[dropTarget] = Rect(coords.positionInWindow(), coords.size.toSize())
                    }
                } else Modifier
            )
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .then(if (dropHovered) Modifier.border(1.5.dp, Accent, RoundedCornerShape(7.dp)) else Modifier)
            .onPointerEvent(PointerEventType.Press) { ev ->
                when (ev.button) {
                    PointerButton.Secondary -> onRightClick?.invoke()
                    PointerButton.Tertiary -> onMiddleClick?.invoke()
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

@Composable
private fun SidebarToolboxDialog(state: DesktopVaultState, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(340.dp)
                .glassModalSurface(shape = RoundedCornerShape(18.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("工具箱", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            val tools = listOf(
                DesktopNav.Artists, DesktopNav.RoleGraph, DesktopNav.Stats,
                DesktopNav.Similar, DesktopNav.Doctor, DesktopNav.Quarantine, DesktopNav.Trash, DesktopNav.History,
            )
            tools.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pair.forEach { item ->
                        val sel = state.nav == item
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) AccentC else CHigh)
                                .clickable { state.nav = item; onDismiss() }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DIcon(item.icon, if (sel) Accent else OnMid, size = 15.dp, filled = sel)
                            Text(item.label, color = if (sel) Accent else Paper, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SidebarSettingsDialog(state: DesktopVaultState, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(320.dp)
                .glassModalSurface(shape = RoundedCornerShape(18.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("外观与偏好设置", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            GlassSegmented(
                labels = listOf("日间玻璃", "夜间玻璃"),
                selectedIndex = if (state.isDarkTheme) 1 else 0,
                onSelect = { state.updateDarkTheme(it == 1) },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("强调色", color = OnMid, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DesktopAccent.entries.forEach { acc ->
                        val active = state.accentChoice == acc
                        val swatch = if (state.isDarkTheme) acc.dark else acc.light
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(swatch)
                                .border(if (active) 2.dp else 0.dp, if (active) Paper else Color.Transparent, CircleShape)
                                .clickable { state.selectAccent(acc) },
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("界面缩放", color = OnMid, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(1.0f to "100%", 1.15f to "115%", 1.3f to "130%", 1.45f to "145%").forEach { (sc, lbl) ->
                        DChip(lbl, selected = kotlin.math.abs(state.uiScale - sc) < 0.03f) { state.updateUiScale(sc) }
                    }
                }
            }
            DChip(if (state.hidePrices) "✓ 已隐藏全部金额 (¥****)" else "隐藏全部金额 (晒库防窥)", selected = state.hidePrices, modifier = Modifier.fillMaxWidth()) {
                state.toggleHidePrices()
            }
            DChip(if (state.autoPlayGif) "✓ 自动播放 GIF 动图" else "静态显示 GIF 首帧", selected = state.autoPlayGif, modifier = Modifier.fillMaxWidth()) {
                state.toggleAutoPlayGif()
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                DButton("完成", primary = true, onClick = onDismiss)
            }
        }
    }
}
