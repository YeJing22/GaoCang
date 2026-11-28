package com.yejing.artvault.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.counted
import com.yejing.artvault.gapCount
import java.io.File

@Composable
fun DesktopSidebar(
    state: DesktopVaultState,
    modifier: Modifier = Modifier,
) {
    val totalCount = remember(state.arts) { state.arts.count { it.counted } }
    val cleanCount = remember(state.arts) { state.arts.gapCount() }
    val starCount = remember(state.arts) { state.arts.count { it.starred } }

    Column(
        modifier = modifier
            .width(224.dp)
            .fillMaxHeight()
            .background(CardBg)
            .padding(horizontal = 12.dp, vertical = 14.dp),
    ) {
        // ── 顶部库切换器 ──
        var vaultMenu by remember { mutableStateOf(false) }
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(CHigh)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
                    .clickable { vaultMenu = true }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(Accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("稿", color = OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = state.root?.name ?: "稿仓",
                        color = Paper,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = state.root?.absolutePath.orEmpty(),
                        color = Muted,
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
                if (recents.isNotEmpty()) {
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
        }

        Spacer(Modifier.height(12.dp))

        // ── 导航分组列表 ──
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            NavGroupHeader("稿库")
            NavRow(DesktopNav.Gallery, state.nav == DesktopNav.Gallery, badge = totalCount.toString()) {
                state.nav = DesktopNav.Gallery
            }
            NavRow(
                DesktopNav.ToClean,
                state.nav == DesktopNav.ToClean,
                badge = if (cleanCount > 0) cleanCount.toString() else null,
                badgeColor = Amber,
            ) {
                state.nav = DesktopNav.ToClean
            }
            NavRow(
                DesktopNav.Starred,
                state.nav == DesktopNav.Starred,
                badge = if (starCount > 0) starCount.toString() else null,
            ) {
                state.nav = DesktopNav.Starred
            }

            Spacer(Modifier.height(10.dp))
            NavGroupHeader("分类与关系")
            NavRow(DesktopNav.Worlds, state.nav == DesktopNav.Worlds, badge = state.tax.roles.size.toString()) {
                state.nav = DesktopNav.Worlds
            }
            NavRow(DesktopNav.RoleGraph, state.nav == DesktopNav.RoleGraph) {
                state.nav = DesktopNav.RoleGraph
            }
            NavRow(DesktopNav.Artists, state.nav == DesktopNav.Artists, badge = state.artists.all.size.toString()) {
                state.nav = DesktopNav.Artists
            }
            NavRow(DesktopNav.Tags, state.nav == DesktopNav.Tags, badge = state.tags.all.size.toString()) {
                state.nav = DesktopNav.Tags
            }
            NavRow(DesktopNav.Folders, state.nav == DesktopNav.Folders, badge = state.folders.all.size.toString()) {
                state.nav = DesktopNav.Folders
            }

            Spacer(Modifier.height(10.dp))
            NavGroupHeader("统计与维护")
            NavRow(DesktopNav.Stats, state.nav == DesktopNav.Stats) {
                state.nav = DesktopNav.Stats
            }
            NavRow(DesktopNav.Similar, state.nav == DesktopNav.Similar) {
                state.nav = DesktopNav.Similar
            }
            NavRow(DesktopNav.Doctor, state.nav == DesktopNav.Doctor) {
                state.nav = DesktopNav.Doctor
            }
            NavRow(
                DesktopNav.Trash,
                state.nav == DesktopNav.Trash,
                badge = if (state.trashCount > 0) state.trashCount.toString() else null,
                badgeColor = Warn,
            ) {
                state.nav = DesktopNav.Trash
            }
            NavRow(DesktopNav.History, state.nav == DesktopNav.History) {
                state.nav = DesktopNav.History
            }
        }

        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(OutlineSoft))
        Spacer(Modifier.height(10.dp))

        // ── 底部：Syncthing 监听状态 + 主题快切 ──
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
            DIconButton(
                icon = DI.Refresh,
                size = 24.dp,
                iconSize = 13.dp,
                onClick = { state.refreshExternalSync() },
            )
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("主题", color = Muted, fontSize = 11.sp)
            Spacer(Modifier.weight(1f))
            DesktopThemePreset.entries.forEach { preset ->
                val active = DesktopThemeState.preset == preset
                Box(
                    modifier = Modifier
                        .size(20.dp)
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
                    Box(Modifier.size(8.dp).clip(CircleShape).background(preset.palette.accent))
                }
            }
        }
    }
}

@Composable
private fun NavGroupHeader(text: String) {
    Text(
        text = text,
        color = Muted,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
    )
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
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DIcon(item.icon, tint = if (selected) Accent else OnMid, size = 15.dp, filled = selected)
        Spacer(Modifier.width(9.dp))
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
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
