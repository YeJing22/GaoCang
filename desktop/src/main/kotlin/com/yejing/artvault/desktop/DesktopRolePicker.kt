package com.yejing.artvault.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.Role
import com.yejing.artvault.Taxonomy

internal data class RoleSelection(
    val included: Set<String>,
    val excluded: Set<String> = emptySet(),
) {
    fun toggle(id: String, exclude: Boolean): RoleSelection {
        fun Set<String>.flip() = if (id in this) this - id else this + id
        return if (exclude) RoleSelection(included - id, excluded.flip()) else RoleSelection(included.flip(), excluded - id)
    }
}

@Composable
internal fun RolePortrait(tax: Taxonomy, role: Role, size: Dp = 44.dp) {
    val avatar = rememberThumbBitmap(tax.avatarFile(role))
    Box(Modifier.size(size).clip(CircleShape).background(AccentC), contentAlignment = Alignment.Center) {
        if (avatar != null) Image(avatar, role.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(role.name.take(1), color = Accent, fontSize = (size.value * 0.4f).sp, fontWeight = FontWeight.Bold)
    }
}

/** 所有入口共用同一个按世界观分组的角色列表。点选只改草稿，确认时一次提交。 */
@Composable
internal fun DesktopWorldRolePicker(
    tax: Taxonomy,
    activeWorldId: String?,
    selectedRoleIds: Set<String>,
    excludedRoleIds: Set<String> = emptySet(),
    allowedRoleIds: Set<String>? = null,
    contextKey: Any? = null,
    allowExclusion: Boolean = false,
    onConfirm: (RoleSelection) -> Unit,
) {
    var open by remember(contextKey) { mutableStateOf(false) }
    val selection = RoleSelection(selectedRoleIds, excludedRoleIds)
    val chosen = remember(selection, tax.roles) {
        val index = tax.roles.associateBy { it.id }
        (selectedRoleIds + excludedRoleIds).mapNotNull(index::get)
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(CHigh)
            .border(1.dp, OutlineSoft, RoundedCornerShape(9.dp)).clickable { open = true }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (chosen.isEmpty()) DIcon(DI.Person, Muted, size = 16.dp)
        else Row(horizontalArrangement = Arrangement.spacedBy((-5).dp)) {
            chosen.take(3).forEach { RolePortrait(tax, it, 24.dp) }
        }
        val label = chosen.joinToString("、") { if (it.id in excludedRoleIds) "不含 ${it.name}" else it.name }
        Text(label.ifEmpty { if (allowExclusion) "选择要包含或排除的角色" else "选择角色" }, color = if (chosen.isEmpty()) Muted else Paper,
            fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (chosen.size > 1) Text("${chosen.size} 位", color = Accent, fontSize = 11.5.sp)
        DIcon(DI.ChevronRight, Muted, size = 14.dp)
    }
    if (!open) return
    DModalCard("选择角色", "按世界观分组，可跨组选择", { open = false }, widthDp = 690) {
        var draft by remember(selection) { mutableStateOf(selection) }
        var search by remember { mutableStateOf("") }
        var exclude by remember { mutableStateOf(false) }
        var onlyPicked by remember { mutableStateOf(false) }
        val worldMap = remember(tax.worlds) { tax.worlds.associate { it.id to it.name } }
        val matched = remember(tax.roles, worldMap, allowedRoleIds, activeWorldId, search, onlyPicked, if (onlyPicked) draft else null) {
            val q = search.trim()
            val groups = tax.roles.filter { role ->
                (allowedRoleIds == null || role.id in allowedRoleIds) &&
                    (!onlyPicked || role.id in draft.included || role.id in draft.excluded) &&
                    (role.name.contains(q, true) || (worldMap[role.worldId] ?: "未归入世界观").contains(q, true))
            }.groupBy { it.worldId?.takeIf(worldMap::containsKey) }
            (worldMap.keys.toList() + listOf(null)).sortedByDescending { it != null && it == activeWorldId }.mapNotNull { id ->
                groups[id]?.let { id to it }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DTextField(search, { search = it }, "搜索角色或世界观", modifier = Modifier.weight(1f))
            if (allowExclusion) GlassSegmented(listOf("包含", "排除"), if (exclude) 1 else 0, { exclude = it == 1 }, Modifier.width(134.dp))
            DChip("仅看已选", onlyPicked) { onlyPicked = !onlyPicked }
        }
        val unknown = remember(draft, tax.roles) {
            (draft.included + draft.excluded) - tax.roles.mapTo(hashSetOf()) { it.id }
        }
        if (unknown.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("有 ${unknown.size} 位角色已失效", color = Warn, fontSize = 12.sp, modifier = Modifier.weight(1f))
                DChip("移除失效角色", excluded = true) {
                    draft = RoleSelection(draft.included - unknown, draft.excluded - unknown)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        val grid = rememberLazyGridState()
        LaunchedEffect(search, onlyPicked) { grid.scrollToItem(0) }
        Box(Modifier.fillMaxWidth().heightIn(max = 396.dp).weight(1f, fill = false)) {
            if (matched.isEmpty()) DEmptyState(if (onlyPicked) "没有符合条件的已选角色" else "没有符合条件的角色")
            else LazyVerticalGrid(
                columns = GridCells.Adaptive(84.dp), state = grid,
                modifier = Modifier.fillMaxWidth().padding(end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for ((worldId, roles) in matched) {
                    item(key = "section:$worldId", span = { GridItemSpan(maxLineSpan) }) {
                        Text((worldMap[worldId] ?: "未归入世界观") + "  ·  ${roles.size}",
                            fontSize = 12.sp, color = if (worldId != null && worldId == activeWorldId) Accent else Muted,
                            modifier = Modifier.padding(vertical = 6.dp))
                    }
                    items(roles, key = { "role:${it.id}" }) { role ->
                        val selected = role.id in draft.included
                        val rejected = role.id in draft.excluded
                        val tint = when { rejected -> Warn; selected -> Accent; else -> OnMid }
                        Column(
                            Modifier.clip(RoundedCornerShape(10.dp))
                                .background(when { rejected -> WarnC; selected -> AccentC; else -> CHigh })
                                .clickable { draft = draft.toggle(role.id, exclude) }.padding(horizontal = 4.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box {
                                RolePortrait(tax, role)
                                if (selected || rejected) DIcon(if (rejected) DI.Close else DI.Check, tint,
                                    modifier = Modifier.align(Alignment.BottomEnd).clip(CircleShape).background(CardBg).padding(2.dp), size = 14.dp)
                            }
                            Text(role.name, color = tint, maxLines = 1, fontSize = 12.sp, overflow = TextOverflow.Ellipsis)
                            Text(if (role.pet) "附属" else "", color = Muted, fontSize = 10.sp, maxLines = 1)
                        }
                    }
                }
            }
            Box(Modifier.matchParentSize()) { DVerticalScrollbar(grid, Modifier.align(Alignment.CenterEnd).fillMaxHeight()) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("已选 ${draft.included.size}" + if (allowExclusion) " · 排除 ${draft.excluded.size}" else "",
                color = OnMid, fontSize = 12.sp, modifier = Modifier.weight(1f))
            DChip("清空") { draft = RoleSelection(emptySet()) }
            DButton("取消", { open = false })
            DButton("确定", { open = false; if (draft != selection) onConfirm(draft) }, primary = true)
        }
    }
}
