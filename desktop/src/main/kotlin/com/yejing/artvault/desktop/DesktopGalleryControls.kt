package com.yejing.artvault.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.*

@Composable
internal fun GalleryScopeLine(state: DesktopVaultState, count: Int) {
    val tab = state.activeTab
    val f = state.filter
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(10.dp))
            .background(Ink.copy(alpha = 0.96f)).horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(15.dp),
    ) {
        for (scope in GalleryScope.entries) {
            val on = if (!f.hasExplicitKind) scope == tab.scope else when (f.kind) {
                KindFilter.All -> scope == GalleryScope.All
                KindFilter.Showcase -> scope == GalleryScope.Showcase
                KindFilter.NonArt -> scope == GalleryScope.SubLibrary
                KindFilter.Artwork -> false
            }
            Column(Modifier.clip(RoundedCornerShape(6.dp)).clickable { state.switchScope(scope) }
                .padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(scope.label, color = if (on) Accent else OnMid, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 13.sp, modifier = Modifier.padding(vertical = 5.dp))
                Box(Modifier.width(22.dp).height(2.dp).background(if (on) Accent else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(1.dp)))
            }
        }
        val label = when {
            f.hasExplicitKind -> "类型限定 · ${f.kind.label}"
            tab.scope == GalleryScope.Reference -> "常用参考与关联设定"
            tab.scope == GalleryScope.Showcase -> "稿件与星标副库"
            else -> ""
        }
        Text(listOfNotNull(label.takeIf { it.isNotEmpty() }, "$count 件").joinToString("  ·  "), color = Muted, fontSize = 11.5.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalleryCriteria(state: DesktopVaultState) {
    val f = state.filter
    val scope = if (state.nav == DesktopNav.Starred) GalleryScope.All else state.activeTab.scope
    var artistOpen by remember { mutableStateOf(false) }
    var folderText by remember { mutableStateOf("") }
    var exclude by remember { mutableStateOf(false) }
    val folders = state.folders
    if (artistOpen) {
        DesktopArtistPickerDialog(
            pool = remember(state.arts, state.artists) { artistPool(state.arts, state.artists) },
            artists = state.artists, current = state.artists.byId(f.artistId)?.name.orEmpty(),
            selfMade = f.artistId == SELF_MADE_ARTIST, clearLabel = "不限", allowCreate = false,
            onDismiss = { artistOpen = false },
            onSelectArtist = { name ->
                state.artists.byName(name)?.let { state.filter = f.copy(artistId = it.id) }
                artistOpen = false
            },
            onSelectSelfMade = { state.filter = f.copy(artistId = SELF_MADE_ARTIST); artistOpen = false },
            onClear = { state.filter = f.copy(artistId = null); artistOpen = false },
        )
    }
    val artist = when (f.artistId) {
        null -> "画师"
        SELF_MADE_ARTIST -> "自制"
        else -> state.artists.byId(f.artistId)?.name ?: "画师档案缺失"
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("收稿资料", color = Muted, fontSize = 11.5.sp, modifier = Modifier.width(64.dp).padding(top = 5.dp))
        DChip("$artist  ›", f.artistId != null) { artistOpen = true }
        if (state.nav != DesktopNav.Starred) DChip("只看星标", f.starredOnly) { state.filter = f.copy(starredOnly = !f.starredOnly) }
        DChip("含任意附属", f.requireAnyPet) { state.filter = f.copy(requireAnyPet = !f.requireAnyPet, excludePets = false) }
        DChip("不含附属", f.excludePets) { state.filter = f.copy(excludePets = !f.excludePets, requireAnyPet = false) }
        DChip(if (f.matchAllTags) "标签全含" else "标签任一", f.matchAllTags) {
            state.filter = f.copy(matchAllTags = !f.matchAllTags)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("文件夹", color = Muted, fontSize = 11.5.sp, modifier = Modifier.width(64.dp))
        DChip("包含", !exclude) { exclude = false }
        DChip("排除", excluded = exclude) { exclude = true }
        if (folders.all.size > 10) DTextField(folderText, { folderText = it }, "搜索文件夹", Modifier.weight(1f), minHeight = 28.dp)
        if (f.folderId != null || f.excludedFolderIds.isNotEmpty()) {
            DChip("清空目录", false) { state.filter = f.copy(folderId = null, excludedFolderIds = emptySet()) }
        }
    }
    @Composable
    fun folder(id: String, name: String, sub: Boolean) {
        val inc = f.folderId == id
        val exc = id in f.excludedFolderIds
        DChip(if (exc) "不含 $name" else name, inc, excluded = exc) {
            val next = if (!exclude && inc) f.copy(folderId = null) else f.folderChoice(id, sub, scope, exclude)
            state.filter = if (state.nav == DesktopNav.ToClean)
                next.copy(gaps = next.gaps.intersect(next.gapKind(folders, scope.defaultKindFilter).organizableGaps()))
            else next
        }
    }
    val q = folderText.trim()
    val subFirst = (if (f.hasExplicitKind) f.kind else scope.defaultKindFilter) == KindFilter.NonArt
    val sets = listOf(false to folders.artworkFolders, true to folders.nonArtFolders)
    for ((sub, entries) in if (subFirst) sets.reversed() else sets) {
        val choices = entries.filter { it.name.contains(q, ignoreCase = true) }
        val unfiled = sub == subFirst && "未分类".contains(q)
        if (choices.isNotEmpty() || unfiled) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (sub) "副库" else "稿件", color = Muted, fontSize = 11.5.sp, modifier = Modifier.width(64.dp).padding(top = 5.dp))
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (unfiled) folder(UNSORTED_FOLDER, "未分类", sub)
                choices.forEach { folder(it.id, it.name, sub) }
            }
        }
    }
}

@Composable
internal fun ConvertToArtworkDialog(state: DesktopVaultState, selected: List<Art>, close: () -> Unit) {
    val folders = state.folders.artworkFolders
    var target by remember { mutableStateOf<String?>(null) }
    androidx.compose.ui.window.Dialog(onDismissRequest = close) {
        Column(Modifier.width(440.dp).glassModalSurface(shape = RoundedCornerShape(16.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("转回普通稿件 · ${selected.size} 件", color = Paper, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text("保留画师、标签与关联，价格留空。选择归档文件夹后可整批撤销。", color = OnMid, fontSize = 12.sp)
            Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                DChip("未分类", target == null) { target = null }
                folders.forEach { f -> DChip(f.name, target == f.id) { target = f.id } }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                DButton("取消", onClick = close)
                Spacer(Modifier.width(8.dp))
                DButton("确认转回", primary = true, enabled = target == null || folders.any { it.id == target }, onClick = {
                    state.batchConvertToArtwork(selected, folders.find { it.id == target })
                    close()
                })
            }
        }
    }
}
