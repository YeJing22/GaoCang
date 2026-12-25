package com.yejing.artvault.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.yejing.artvault.ArtKind
import com.yejing.artvault.GalleryScope
import com.yejing.artvault.counted
import com.yejing.artvault.ArtistEntity
import com.yejing.artvault.ArtistLink
import com.yejing.artvault.Filter
import com.yejing.artvault.KindFilter
import com.yejing.artvault.TagEntity
import com.yejing.artvault.TagGroup
import com.yejing.artvault.artistStats
import com.yejing.artvault.countedOnly
import com.yejing.artvault.groupByInitialJvm
import com.yejing.artvault.shareFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// ── 世界观与角色管理工作台 ──────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopWorldsRolesView(state: DesktopVaultState) {
    var activeWorldId by remember { mutableStateOf<String?>("__ALL__") }
    var newWorldName by remember { mutableStateOf("") }
    var newRoleName by remember { mutableStateOf("") }
    var renamingWorldId by remember { mutableStateOf<String?>(null) }
    val rolesToWorks = remember(state.arts) {
        state.arts.flatMap { art -> art.roleIds.distinct().map { it to art } }.groupBy({ it.first }, { it.second })
    }
    val petIds = remember(state.tax.roles) { state.tax.roles.filter { it.pet }.mapTo(HashSet()) { it.id } }

    val roles = remember(state.tax.roles, activeWorldId, state.dataRevision) {
        when (activeWorldId) {
            "__ALL__" -> state.tax.roles
            null -> state.tax.rolesOf(null)
            else -> state.tax.rolesOf(activeWorldId)
        }
    }

    Column(Modifier.fillMaxSize().background(Ink).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("世界观与角色", color = Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("附属称呼：", color = Muted, fontSize = 12.sp)
            var petLabelEdit by remember(state.prefs.petLabel) { mutableStateOf(state.prefs.petLabel) }
            DTextField(
                value = petLabelEdit,
                onValueChange = { petLabelEdit = it },
                placeholder = "附属",
                modifier = Modifier.width(86.dp),
                onCommit = { state.prefs.petLabel = petLabelEdit },
            )
        }
        Spacer(Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DChip("全部 (${state.tax.roles.size})", activeWorldId == "__ALL__") { activeWorldId = "__ALL__" }
                DChip("未归入 (${state.tax.rolesOf(null).size})", activeWorldId == null) { activeWorldId = null }
                state.tax.worlds.forEach { w ->
                    DChip("${w.name} (${state.tax.rolesOf(w.id).size})", activeWorldId == w.id) { activeWorldId = w.id }
                }
            }
            DTextField(newWorldName, { newWorldName = it }, "新世界观名", modifier = Modifier.width(150.dp), onCommit = {
                val n = newWorldName.trim()
                if (n.isNotEmpty()) {
                    state.runEntityAction("新建世界观「$n」") { state.tax.addWorld(n) }
                    newWorldName = ""
                }
            })
            DButton("+ 世界观", primary = true, onClick = {
                val n = newWorldName.trim()
                if (n.isNotEmpty()) {
                    state.runEntityAction("新建世界观「$n」") { state.tax.addWorld(n) }
                    newWorldName = ""
                }
            })
        }

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DTextField(newRoleName, { newRoleName = it }, "在当前世界观下新建角色…", modifier = Modifier.width(220.dp), onCommit = {
                val n = newRoleName.trim()
                if (n.isNotEmpty()) {
                    val targetWorld = if (activeWorldId == "__ALL__") null else activeWorldId
                    state.runEntityAction("新建角色「$n」") { state.tax.addRole(n, targetWorld) }
                    newRoleName = ""
                }
            })
            DButton("+ 添加角色", primary = true, onClick = {
                val n = newRoleName.trim()
                if (n.isNotEmpty()) {
                    val targetWorld = if (activeWorldId == "__ALL__") null else activeWorldId
                    state.runEntityAction("新建角色「$n」") { state.tax.addRole(n, targetWorld) }
                    newRoleName = ""
                }
            })
            if (activeWorldId != null && activeWorldId != "__ALL__") {
                val wId = activeWorldId!!
                DButton("重命名当前世界观", icon = DI.Edit, onClick = { renamingWorldId = wId })
                DButton("删除当前世界观", danger = true, onClick = {
                    state.deleteWorld(wId)
                    activeWorldId = "__ALL__"
                })
            }
        }

        Spacer(Modifier.height(14.dp))

        if (roles.isEmpty()) {
            DEmptyState("暂无角色", "在上方输入角色名即可新建，点击角色卡片可管理头像裁剪、参考图与服设")
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 270.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(roles, key = { it.id }) { role ->
                    val roleArts = rolesToWorks[role.id].orEmpty()
                    val counted = roleArts.filter { it.counted }
                    val spend = counted.takeIf { !role.pet && it.any { art -> art.priceTotal != null } }
                        ?.sumOf { it.shareFor(role.id, petIds) }
                    val avatarFile = state.tax.avatarFile(role)
                    val avatarBmp = rememberThumbBitmap(avatarFile)

                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(CardBg)
                            .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
                            .clickable { state.activeRoleDetailId = role.id }
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(CircleShape)
                                    .background(CHigh)
                                    .border(1.dp, Outline, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (avatarBmp != null) {
                                    Image(avatarBmp, role.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                } else {
                                    Text(role.name.take(1), color = Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(role.name, color = Paper, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (role.pet) {
                                        Text(state.prefs.petLabel, color = Amber, fontSize = 10.5.sp)
                                    }
                                }
                                Text(
                                    buildList {
                                        add(state.tax.worldName(role.worldId) ?: "未归入")
                                        add("${counted.size} 件稿件")
                                        if (roleArts.size > counted.size) add("副库 ${roleArts.size - counted.size} 件")
                                        if (!state.hidePrices && spend != null) add("分摊 ¥$spend")
                                    }.joinToString(" · "),
                                    color = Muted,
                                    fontSize = 11.5.sp,
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DChip("查看作品", false) {
                                state.openNewGalleryTab(initialFilter = Filter(roleIds = setOf(role.id)), initialScope = GalleryScope.All)
                            }
                            DChip("角色档案", false) {
                                state.activeRoleDetailId = role.id
                            }
                            Spacer(Modifier.weight(1f))
                            DIconButton(DI.Trash, tint = Warn, size = 26.dp, iconSize = 14.dp, onClick = {
                                state.deleteRole(role.id)
                            })
                        }
                    }
                }
            }
        }
    }

    renamingWorldId?.let { wid ->
        val w = state.tax.worlds.firstOrNull { it.id == wid }
        if (w != null) {
            SimpleTextDialog(
                title = "重命名世界观",
                initial = w.name,
                onDismiss = { renamingWorldId = null },
                onConfirm = { next ->
                    state.runEntityAction("重命名世界观") { state.tax.renameWorld(wid, next) }
                    renamingWorldId = null
                },
            )
        } else {
            renamingWorldId = null
        }
    }
}

// ── 角色档案弹窗（对齐 App 端：头像缩放裁剪 + 设定图/服设衣柜 + 世界观与改名） ──

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopRoleDetailDialog(
    state: DesktopVaultState,
    roleId: String,
    onDismiss: () -> Unit,
) {
    val role = state.tax.roles.firstOrNull { it.id == roleId } ?: run {
        onDismiss()
        return
    }
    var nameStr by remember(role.id, role.name) { mutableStateOf(role.name) }
    var avatarSrcFile by remember { mutableStateOf<File?>(null) }
    var cropZoom by remember { mutableFloatStateOf(1f) }
    var cropX by remember { mutableFloatStateOf(0f) }
    var cropY by remember { mutableFloatStateOf(0f) }

    val avatarFile = remember(role.id, role.avatar, state.dataRevision) { state.tax.avatarFile(role) }
    val avatarBmp = rememberThumbBitmap(avatarFile)

    val outfitSheets = remember(state.arts, roleId) {
        state.arts.filter { roleId in it.roleIds && it.isReference(state.references.keys) }
            .sortedWith(compareByDescending<com.yejing.artvault.Art> { it.reference }
                .thenByDescending { state.references[it.id]?.totalCount ?: 0 }
                .thenByDescending { it.receivedAt.orEmpty() })
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(660.dp)
                .glassModalSurface(shape = RoundedCornerShape(18.dp))
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("角色档案 · ${role.name}", color = Paper, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                DButton("查看全部作品", primary = true, onClick = {
                    state.openNewGalleryTab(initialFilter = Filter(roleIds = setOf(role.id)), initialScope = GalleryScope.All)
                    onDismiss()
                })
                Spacer(Modifier.width(8.dp))
                DIconButton(DI.Close, onClick = onDismiss)
            }

            Spacer(Modifier.height(12.dp))

            Column(
                modifier = Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 头像与基础属性
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(CHigh)
                            .border(1.5.dp, Accent, CircleShape)
                            .clickable {
                                val picked = DesktopOsActions.pickImageFiles("选择「${role.name}」的头像图片", multi = false).firstOrNull()
                                if (picked != null) {
                                    avatarSrcFile = picked
                                    cropZoom = 1f; cropX = 0f; cropY = 0f
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (avatarBmp != null) {
                            Image(avatarBmp, role.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Text(role.name.take(1), color = Accent, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            DTextField(
                                value = nameStr,
                                onValueChange = { nameStr = it },
                                placeholder = "角色名称",
                                modifier = Modifier.weight(1f),
                                onCommit = {
                                    val n = nameStr.trim()
                                    if (n.isNotEmpty() && n != role.name) {
                                        state.runEntityAction("重命名角色") { state.tax.renameRole(role.id, n) }
                                    }
                                },
                            )
                            DChip(if (role.pet) "✓ ${state.prefs.petLabel}（不参与分摊）" else "设为${state.prefs.petLabel}", role.pet) {
                                state.runEntityAction("切换附属标记") { state.tax.setPet(role.id, !role.pet) }
                            }
                            DButton("换头像", onClick = {
                                val picked = DesktopOsActions.pickImageFiles("选择头像图片", multi = false).firstOrNull()
                                if (picked != null) {
                                    avatarSrcFile = picked
                                    cropZoom = 1f; cropX = 0f; cropY = 0f
                                }
                            })
                            if (role.avatar != null) {
                                DButton("移除头像", onClick = {
                                    state.runEntityAction("移除角色头像") { state.tax.clearAvatar(role.id) }
                                    DesktopImages.clearMemoryCache()
                                })
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("所属世界观：", color = Muted, fontSize = 11.5.sp)
                            DChip("未归入", role.worldId == null) {
                                state.runEntityAction("修改角色世界观") { state.tax.moveRole(role.id, null) }
                            }
                            state.tax.worlds.forEach { w ->
                                DChip(w.name, role.worldId == w.id) {
                                    state.runEntityAction("修改角色世界观") { state.tax.moveRole(role.id, w.id) }
                                }
                            }
                        }
                    }
                }

                // 交互式头像缩放/偏移裁剪条
                avatarSrcFile?.let { srcF ->
                    val srcBmp = rememberThumbBitmap(srcF)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(CHigh)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("调整新头像裁剪范围（${srcF.name}）", color = Paper, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (srcBmp != null) {
                                Box(Modifier.size(64.dp).clip(CircleShape).background(Ink)) {
                                    Image(srcBmp, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("缩放 ${"%.1f".format(cropZoom)}x", color = Muted, fontSize = 11.sp, modifier = Modifier.width(64.dp))
                                    Slider(cropZoom, { cropZoom = it }, valueRange = 1f..3.5f, colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent), modifier = Modifier.height(22.dp))
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("水平偏移", color = Muted, fontSize = 11.sp, modifier = Modifier.width(64.dp))
                                    Slider(cropX, { cropX = it }, valueRange = -1f..1f, colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent), modifier = Modifier.height(22.dp))
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("垂直偏移", color = Muted, fontSize = 11.sp, modifier = Modifier.width(64.dp))
                                    Slider(cropY, { cropY = it }, valueRange = -1f..1f, colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent), modifier = Modifier.height(22.dp))
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                DButton("保存头像", primary = true, onClick = {
                                    val x = cropX
                                    val y = cropY
                                    val zoom = cropZoom
                                    state.runEntityAction("更换角色头像", onSuccess = {
                                        DesktopImages.clearMemoryCache()
                                        avatarSrcFile = null
                                        state.showToast("已保存头像")
                                    }) {
                                        val bytes = withContext(Dispatchers.IO) {
                                            DesktopImages.encodeAvatarWebp(srcF, x, y, zoom)
                                        }
                                        checkNotNull(bytes) { "未能生成头像，请检查源图片" }
                                        state.tax.replaceAvatar(role.id, bytes)
                                    }
                                })
                                DButton("取消", onClick = { avatarSrcFile = null })
                            }
                        }
                    }
                }

                // 角色衣柜：设定图 / 服设母图展柜
                DSectionLabel("参考与设定 (${outfitSheets.size})")
                if (outfitSheets.isEmpty()) {
                    Text("含这位角色的作品，标成常用参考或被关联为「设定图」「公式立绘」「服设」后会出现在这里。", color = Muted, fontSize = 11.5.sp)
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(outfitSheets, key = { it.id }) { sheet ->
                            val stat = state.references[sheet.id]
                            val badge = listOfNotNull(
                                "常用".takeIf { sheet.reference },
                                stat?.let { if (it.artCount > 0) "${it.artCount} 稿" else "${it.totalCount} 联" },
                            ).joinToString(" · ")
                            val pv = sheet.primary
                            val tf = pv?.let { state.lib?.thumb(it)?.takeIf { f -> f.isFile } ?: state.lib?.blob(it) }
                            val tbmp = rememberThumbBitmap(tf)
                            Column(
                                modifier = Modifier
                                    .width(128.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CHigh)
                                    .clickable {
                                        state.openLightbox(sheet.id, order = outfitSheets)
                                        onDismiss()
                                    }
                                    .padding(6.dp),
                            ) {
                                Box(Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(6.dp)).background(Ink)) {
                                    if (tbmp != null) {
                                        Image(tbmp, sheet.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(sheet.title.ifBlank { "未命名服设" }, color = Paper, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(badge, color = if (sheet.reference) Mint else Muted, fontSize = 10.sp, modifier = Modifier.weight(1f))
                                    Text(
                                        "📌贴图",
                                        color = Accent,
                                        fontSize = 10.sp,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable { state.pinArtWindow(sheet.id, sheet.versionPosition(null)) }
                                            .padding(horizontal = 3.dp, vertical = 1.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── 画师名录（支持搜索、改名、合并、主页链接、跳画布筛选） ─────────────────

@Composable
fun DesktopArtistsView(state: DesktopVaultState) {
    var query by remember { mutableStateOf("") }
    var newName by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<ArtistEntity?>(null) }
    var merging by remember { mutableStateOf<ArtistEntity?>(null) }

    var ordinaryOnly by remember { mutableStateOf(false) }
    val sideCounts = remember(state.arts) {
        state.arts.asSequence().filterNot { it.counted }.flatMap { it.allArtistIds }.groupingBy { it }.eachCount()
    }
    val stats = remember(state.arts, state.artists.all, state.dataRevision, ordinaryOnly, state.hidePrices) {
        val byId = artistStats(state.arts.countedOnly(), state.artists).associateBy { it.id }
        state.artists.all.map { e ->
            val st = byId[e.id]
            val count = (st?.count ?: 0) + if (ordinaryOnly) 0 else sideCounts[e.id] ?: 0
            Triple(e, count, st?.takeIf { it.pricedCount > 0 }?.spend)
        }.sortedWith(compareByDescending<Triple<ArtistEntity, Int, Long?>> { it.second }
            .thenByDescending { if (state.hidePrices) null else it.third }.thenBy { it.first.name })
    }
    val filtered = remember(stats, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) stats else stats.filter { (e, _, _) ->
            e.name.lowercase().contains(q) || e.aliases.any { it.lowercase().contains(q) }
        }
    }

    Column(Modifier.fillMaxSize().background(Ink).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("画师名录 (${state.artists.all.size})", color = Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(12.dp))
            DTextField(query, { query = it }, "搜索画师名或历史别名…", modifier = Modifier.width(240.dp))
            Spacer(Modifier.weight(1f))
            DTextField(newName, { newName = it }, "新画师名", modifier = Modifier.width(160.dp), onCommit = {
                val n = newName.trim()
                if (n.isNotEmpty()) {
                    state.runEntityAction("新建画师「$n」") { state.artists.ensure(n) }
                    newName = ""
                }
            })
            DButton("+ 新建画师", primary = true, onClick = {
                val n = newName.trim()
                if (n.isNotEmpty()) {
                    state.runEntityAction("新建画师「$n」") { state.artists.ensure(n) }
                    newName = ""
                }
            })
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DChip("全部作品", !ordinaryOnly) { ordinaryOnly = false }
            DChip("不含副库", ordinaryOnly) { ordinaryOnly = true }
            Text("仅普通稿件计入支出", color = Muted, fontSize = 11.5.sp)
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filtered, key = { it.first.id }) { (artist, count, spend) ->
                var homeEdit by remember(artist.id, artist.homepage) { mutableStateOf(artist.homepage.orEmpty()) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CardBg)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.width(210.dp)) {
                        Text(artist.name, color = Paper, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        val aliasStr = if (artist.aliases.isNotEmpty()) " · 曾用名：${artist.aliases.joinToString("/")}" else ""
                        val subCount = sideCounts[artist.id] ?: 0
                        Text(buildString {
                            append("$count 件")
                            if (!ordinaryOnly && subCount > 0) append("（含副库 $subCount）")
                            if (!state.hidePrices && spend != null) append(" · ¥$spend")
                            append(aliasStr)
                        }, color = Muted, fontSize = 11.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    DTextField(
                        value = homeEdit,
                        onValueChange = { homeEdit = it },
                        placeholder = "主页链接（米画师 / 微博 / Pixiv，失焦自动存）",
                        modifier = Modifier.weight(1f),
                        onCommit = {
                            val norm = ArtistLink.normalize(homeEdit)
                            if (norm != artist.homepage) {
                                state.runEntityAction("更新画师主页") { state.artists.setHomepage(artist.id, norm) }
                            }
                        },
                    )
                    if (!artist.homepage.isNullOrBlank()) {
                        DButton(ArtistLink.label(artist.homepage!!) + " ↗", onClick = {
                            DesktopOsActions.openUrlInBrowser(artist.homepage!!)
                        })
                    }
                    DChip("看作品", false) {
                        state.openNewGalleryTab(
                            initialFilter = Filter(artistId = artist.id).chooseKind(if (ordinaryOnly) KindFilter.Artwork else null),
                            initialScope = GalleryScope.All,
                        )
                    }
                    DChip(if (artist.aliases.isEmpty()) "名称/别名" else "别名 (${artist.aliases.size})", false) { renaming = artist }
                    if (state.artists.all.size > 1) {
                        DChip("合并", false) { merging = artist }
                    }
                    DIconButton(DI.Trash, tint = Warn, onClick = { state.deleteArtist(artist.id) })
                }
            }
        }
    }

    renaming?.let { a ->
        DesktopArtistNamesDialog(
            entity = a,
            onDismiss = { renaming = null },
            onSave = { newPrimary, newAliases ->
                state.runEntityAction("更新画师名称与别名", onSuccess = { renaming = null }) {
                    val problem = state.artists.updateNames(a.id, newPrimary, newAliases)
                    check(problem == null) { problem.orEmpty() }
                }
            },
        )
    }

    merging?.let { a ->
        var q by remember { mutableStateOf("") }
        val targets = remember(state.artists.all, q) {
            state.artists.all.filter { it.id != a.id && (q.isBlank() || it.name.contains(q.trim(), ignoreCase = true)) }
        }
        Dialog(onDismissRequest = { merging = null }) {
            Column(
                modifier = Modifier
                    .width(400.dp)
                    .glassModalSurface(shape = RoundedCornerShape(16.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("将画师「${a.name}」合并到…", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("名下所有稿件将自动改挂到目标画师，原名字保留为别名", color = Muted, fontSize = 11.5.sp)
                DTextField(q, { q = it }, "搜索目标画师…")
                LazyColumn(Modifier.height(240.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(targets, key = { it.id }) { t ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(CHigh)
                                .clickable {
                                    state.mergeArtist(a.id, t.id)
                                    merging = null
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Text(t.name, color = Paper, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Text("合并到此", color = Accent, fontSize = 11.5.sp)
                        }
                    }
                }
                DButton("取消", modifier = Modifier.align(Alignment.End), onClick = { merging = null })
            }
        }
    }
}

// ── 标签与分组管理页（完整对齐 App：自定义分组、分组折叠、成员批量勾选、改名、合并） ──

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopTagsView(state: DesktopVaultState) {
    var newTag by remember { mutableStateOf("") }
    var newGroup by remember { mutableStateOf("") }
    var collapsedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var managingGroup by remember { mutableStateOf<TagGroup?>(null) }
    var renamingGroup by remember { mutableStateOf<TagGroup?>(null) }
    var renamingTag by remember { mutableStateOf<TagEntity?>(null) }

    val counts = remember(state.arts) {
        state.arts.flatMap { it.tagIds }.groupingBy { it }.eachCount()
    }
    val sections = remember(state.tags.all, state.tags.groups, counts, state.dataRevision) {
        if (state.tags.groups.isNotEmpty()) {
            val byGid = state.tags.all.groupBy { it.groupId }
            buildList<Triple<String, TagGroup?, List<TagEntity>>> {
                state.tags.groups.forEach { g ->
                    add(Triple("grp:${g.id}", g, byGid[g.id].orEmpty().sortedByDescending { counts[it.id] ?: 0 }))
                }
                val ungrouped = byGid[null].orEmpty().sortedByDescending { counts[it.id] ?: 0 }
                if (ungrouped.isNotEmpty()) add(Triple("grp:__ungrouped__", null, ungrouped))
            }
        } else {
            groupByInitialJvm(state.tags.all) { it.name }.map { (ltr, list) ->
                Triple("ltr:$ltr", TagGroup("__ltr__", ltr), list)
            }
        }
    }

    val allSecKeys = remember(sections) { sections.map { it.first } }
    val allCollapsed = allSecKeys.size > 1 && allSecKeys.all { it in collapsedKeys }

    Column(Modifier.fillMaxSize().background(Ink).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("标签与分组管理 (${state.tags.all.size})", color = Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (allSecKeys.size > 1) {
                DChip(if (allCollapsed) "全部展开" else "全部折叠", false) {
                    collapsedKeys = if (allCollapsed) emptySet() else allSecKeys.toSet()
                }
            }
            Spacer(Modifier.weight(1f))
            DTextField(newGroup, { newGroup = it }, "新分组名", modifier = Modifier.width(140.dp))
            DButton("+ 新建分组", onClick = {
                val g = newGroup.trim()
                if (g.isNotEmpty()) {
                    state.runEntityAction("新建标签分组「$g」") { state.tags.addGroup(g) }
                    newGroup = ""
                }
            })
            DTextField(newTag, { newTag = it }, "新标签名", modifier = Modifier.width(150.dp))
            DButton("+ 新建标签", primary = true, onClick = {
                val n = newTag.trim()
                if (n.isNotEmpty()) {
                    state.runEntityAction("新建标签「$n」") { state.tags.ensure(n) }
                    newTag = ""
                }
            })
        }

        Spacer(Modifier.height(14.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(sections, key = { it.first }) { (key, grp, list) ->
                val isRealGroup = grp != null && grp.id != "__ltr__"
                val title = grp?.name ?: "未分组"
                val collapsed = key in collapsedKeys
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardBg)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    collapsedKeys = if (collapsed) collapsedKeys - key else collapsedKeys + key
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(if (collapsed) "▸" else "▾", color = Muted, fontSize = 12.sp)
                            Spacer(Modifier.width(6.dp))
                            Text(title, color = if (grp == null) Muted else Accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(6.dp))
                            Text("${list.size} 个", color = Muted, fontSize = 11.5.sp)
                            if (isRealGroup && grp.roleIds.isNotEmpty()) {
                                val rNames = grp.roleIds.mapNotNull { state.tax.roleName(it) }
                                val scopeTxt = rNames.joinToString("·").ifBlank { "${grp.roleIds.size}个角色" }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "仅对角色生效：$scopeTxt",
                                    color = Accent,
                                    fontSize = 11.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(AccentC)
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                        if (isRealGroup) {
                            val gIdx = state.tags.groups.indexOfFirst { it.id == grp.id }
                            if (gIdx > 0) {
                                DChip("↑", false) {
                                    val ids = state.tags.groups.map { it.id }.toMutableList().apply { add(gIdx - 1, removeAt(gIdx)) }
                                    state.runEntityAction("调整分组顺序") { state.tags.reorderGroups(ids) }
                                }
                            }
                            if (gIdx in 0 until state.tags.groups.lastIndex) {
                                DChip("↓", false) {
                                    val ids = state.tags.groups.map { it.id }.toMutableList().apply { add(gIdx + 1, removeAt(gIdx)) }
                                    state.runEntityAction("调整分组顺序") { state.tags.reorderGroups(ids) }
                                }
                            }
                            DChip(if (grp.roleIds.isEmpty()) "适用角色:全局" else "适用角色:${grp.roleIds.size}人", grp.roleIds.isNotEmpty()) {
                                state.scopingTagGroupId = grp.id
                            }
                            DChip("管理组内标签", false) { managingGroup = grp }
                            DChip("改名", false) { renamingGroup = grp }
                            DIconButton(DI.Trash, tint = Warn, size = 24.dp, iconSize = 13.dp, onClick = {
                                state.runEntityAction("删除标签分组") { state.tags.deleteGroup(grp.id) }
                            })
                        }
                    }

                    if (!collapsed) {
                        Spacer(Modifier.height(8.dp))
                        if (list.isEmpty()) {
                            Text("组内暂无标签，点击右上角「管理组内标签」批量勾入", color = Muted, fontSize = 11.5.sp)
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                list.forEach { t ->
                                    val c = counts[t.id] ?: 0
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(CHigh)
                                            .border(1.dp, OutlineSoft, RoundedCornerShape(8.dp))
                                            .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Text(
                                            "#${t.name}",
                                            color = Paper,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.clickable {
                                                state.openNewGalleryTab(initialFilter = Filter(tags = setOf(t.name)))
                                            },
                                        )
                                        Text("$c", color = Muted, fontSize = 10.5.sp)
                                        DIconButton(DI.Edit, tint = Muted, size = 18.dp, iconSize = 11.dp, onClick = { renamingTag = t })
                                        DIconButton(DI.Close, tint = Warn, size = 18.dp, iconSize = 10.dp, onClick = { state.deleteTag(t.id) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    managingGroup?.let { grp ->
        var pickedIds by remember(grp.id) {
            mutableStateOf(state.tags.all.filter { it.groupId == grp.id }.mapTo(HashSet()) { it.id })
        }
        var q by remember { mutableStateOf("") }
        val allTags = remember(state.tags.all, q) {
            state.tags.all.filter { q.isBlank() || it.name.contains(q.trim(), ignoreCase = true) }
        }
        Dialog(onDismissRequest = { managingGroup = null }) {
            Column(
                modifier = Modifier
                    .width(520.dp)
                    .glassModalSurface(shape = RoundedCornerShape(16.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("管理「${grp.name}」组内标签（已选 ${pickedIds.size}）", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                DTextField(q, { q = it }, "搜索标签…")
                FlowRow(
                    modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    allTags.forEach { t ->
                        val on = t.id in pickedIds
                        val otherGroup = t.groupId?.takeIf { it != grp.id }?.let { state.tags.groupById(it)?.name }
                        val label = if (otherGroup != null) "${t.name} ($otherGroup)" else t.name
                        DChip(label, selected = on) {
                            pickedIds = if (on) (pickedIds - t.id).toHashSet() else (pickedIds + t.id).toHashSet()
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    DButton("取消", onClick = { managingGroup = null })
                    Spacer(Modifier.width(8.dp))
                    DButton("保存分组", primary = true, onClick = {
                        state.runEntityAction("更新「${grp.name}」成员", onSuccess = { managingGroup = null }) {
                            state.tags.setGroupMembers(grp.id, pickedIds)
                        }
                    })
                }
            }
        }
    }

    renamingGroup?.let { grp ->
        SimpleTextDialog(
            title = "重命名标签分组",
            initial = grp.name,
            onDismiss = { renamingGroup = null },
            onConfirm = { next ->
                state.runEntityAction("重命名标签分组") { state.tags.renameGroup(grp.id, next) }
                renamingGroup = null
            },
        )
    }

    renamingTag?.let { t ->
        SimpleTextDialog(
            title = "重命名标签",
            initial = t.name,
            onDismiss = { renamingTag = null },
            onConfirm = { next ->
                state.runEntityAction("重命名标签", onSuccess = { renamingTag = null }) {
                    state.tags.rename(t.id, next)
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopFoldersView(state: DesktopVaultState) {
    val tab = state.activeTab
    val sub = tab.subLibraryFolders
    val book = state.folders
    val entries = if (sub) book.nonArtFolders else book.artworkFolders
    val kind = if (sub) ArtKind.NonArt else ArtKind.Artwork
    var query by remember(sub) { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var renamingId by remember { mutableStateOf<String?>(null) }
    val contents = remember(state.arts, kind) {
        state.arts.filter { it.kind == kind }
            .sortedByDescending { com.yejing.artvault.Dates.sortKey(it.receivedAt) }
            .groupBy { it.folderId }
    }
    fun move(index: Int, delta: Int) {
        val ids = entries.map { it.id }.toMutableList().apply { add(index + delta, removeAt(index)) }
        state.runEntityAction("调整文件夹顺序") {
            if (sub) book.reorderNonArt(ids) else book.reorder(ids)
        }
    }
    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    LaunchedEffect(sub, query) { grid.scrollToItem(0) }
    Column(Modifier.fillMaxSize().background(Ink).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("文件夹", color = Paper, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp, end = 8.dp))
            GlassSegmented(listOf("稿库  ${book.artworkFolders.size}", "副库  ${book.nonArtFolders.size}"),
                if (sub) 1 else 0, { tab.subLibraryFolders = it == 1 }, Modifier.width(212.dp))
            DTextField(query, { query = it }, "搜索文件夹", modifier = Modifier.width(196.dp))
            DButton("新建文件夹", { creating = true }, primary = true, icon = DI.Plus)
        }
        val filtered = entries.filter { it.name.contains(query.trim(), ignoreCase = true) }
        val showUnsorted = "未分类".contains(query.trim())
        if (filtered.isEmpty() && !showUnsorted) {
            DEmptyState("没有匹配的文件夹")
        } else Box(Modifier.fillMaxWidth().weight(1f)) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(246.dp), state = grid,
                modifier = Modifier.fillMaxSize().padding(end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(bottom = 20.dp),
            ) {
                items(filtered, key = { it.id }) { folder ->
                    val index = entries.indexOf(folder)
                    FolderTile(state, folder.name, contents[folder.id].orEmpty(), folder.isBuiltinNonArt,
                        onOpen = { state.focusFolder(folder.id, sub, newTab = true) }) {
                        if (query.isBlank()) {
                            if (index > 0) DChip("↑") { move(index, -1) }
                            if (index < entries.lastIndex) DChip("↓") { move(index, 1) }
                        }
                        if (folder.canModify) {
                            DChip("改名") { renamingId = folder.id }
                            DIconButton(DI.Trash, tint = Warn, size = 26.dp, iconSize = 14.dp, onClick = { state.deleteFolder(folder.id) })
                        }
                    }
                }
                if (showUnsorted) item(key = "unfiled") {
                    FolderTile(state, "未分类", contents[null].orEmpty(), false,
                        onOpen = { state.focusFolder(com.yejing.artvault.UNSORTED_FOLDER, sub, newTab = true) }) { }
                }
            }
            DVerticalScrollbar(grid, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
    if (creating) {
        SimpleTextDialog(if (sub) "新建副库文件夹" else "新建稿库文件夹", "", { creating = false }) { name ->
            state.runEntityAction("新建文件夹「$name」", onSuccess = { creating = false; query = "" }) {
                if (sub) book.ensureNonArt(name) else book.ensure(name)
            }
        }
    }
    renamingId?.let { fid ->
        book.byId(fid)?.let { folder ->
            SimpleTextDialog("重命名文件夹", folder.name, { renamingId = null }) { next ->
                state.runEntityAction("重命名文件夹", onSuccess = { renamingId = null }) { book.rename(fid, next) }
            }
        }
    }
}

@Composable
private fun FolderTile(
    state: DesktopVaultState,
    name: String,
    works: List<com.yejing.artvault.Art>,
    builtIn: Boolean,
    onOpen: () -> Unit,
    actions: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(CardBg)
        .border(1.dp, OutlineSoft, RoundedCornerShape(13.dp)).clickable(onClick = onOpen).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().height(122.dp).clip(RoundedCornerShape(9.dp)).background(CHigh),
            horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
            if (works.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                DIcon(DI.Folder, Muted, size = 32.dp)
            }
            works.take(3).forEach { work ->
                val bitmap = rememberThumbBitmap(work.primary?.let { state.lib?.thumb(it) })
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    if (bitmap != null) Image(bitmap, work.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else DIcon(DI.Grid, Muted, size = 18.dp)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(name, color = Paper, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (builtIn) Text("内置", color = Muted, fontSize = 11.sp)
            DIcon(DI.ChevronRight, Muted, size = 14.dp)
        }
        Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${works.size} 件", color = OnMid, fontSize = 12.sp, modifier = Modifier.weight(1f))
            actions()
        }
    }
}

@Composable
private fun SimpleTextDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var txt by remember(initial) { mutableStateOf(initial) }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(360.dp)
                .glassModalSurface(shape = RoundedCornerShape(16.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, color = Paper, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            DTextField(txt, { txt = it }, "请输入名称", onCommit = {
                val v = txt.trim()
                if (v.isNotEmpty()) onConfirm(v)
            })
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                DButton("取消", onClick = onDismiss)
                Spacer(Modifier.width(8.dp))
                DButton("保存", primary = true, enabled = txt.isNotBlank(), onClick = {
                    val v = txt.trim()
                    if (v.isNotEmpty()) onConfirm(v)
                })
            }
        }
    }
}

/**
 * 桌面端画师主名与别名可视化管理弹窗（与手机端口径 100% 一致）：
 * - 直接改主名（可选是否将原主名保留为别名，修正错别字不留垃圾别名）
 * - 主动新增别名、每个别名一键「设为主名」或「×」删除
 */
@Composable
private fun DesktopArtistNamesDialog(
    entity: com.yejing.artvault.ArtistEntity,
    onDismiss: () -> Unit,
    onSave: (primaryName: String, aliases: List<String>) -> Unit,
) {
    var primary by remember(entity.id) { mutableStateOf(entity.name) }
    var aliases by remember(entity.id) { mutableStateOf(entity.aliases) }
    var keepOldAsAlias by remember(entity.id) { mutableStateOf(true) }
    var newAlias by remember(entity.id) { mutableStateOf("") }

    fun addAliasNow() {
        val clean = newAlias.trim()
        if (clean.isEmpty()) return
        if (clean != primary.trim() && aliases.none { it == clean }) {
            aliases = aliases + clean
        }
        newAlias = ""
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(440.dp)
                .glassModalSurface(shape = RoundedCornerShape(16.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("画师名称与别名", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.Bold)

            Text("主名", color = Muted, fontSize = 11.5.sp)
            DTextField(primary, { primary = it }, "输入画师主名")

            val primaryTrim = primary.trim()
            if (primaryTrim.isNotEmpty() && primaryTrim != entity.name && entity.name !in aliases) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(CHigh)
                        .clickable { keepOldAsAlias = !keepOldAsAlias }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "将原主名「${entity.name}」保留为别名",
                        color = OnMid,
                        fontSize = 11.5.sp,
                        modifier = Modifier.weight(1f),
                    )
                    DChip(if (keepOldAsAlias) "保留" else "不保留", selected = keepOldAsAlias) {
                        keepOldAsAlias = !keepOldAsAlias
                    }
                }
            }

            Text("别名 (${aliases.size})", color = Muted, fontSize = 11.5.sp)
            if (aliases.isEmpty()) {
                Text("暂无别名，可在下方直接添加该画师在其他平台的马甲或旧名", color = Muted, fontSize = 11.5.sp)
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    aliases.forEach { alias ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(CHigh)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(alias, color = Paper, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            DChip("设为主名", false) {
                                val oldPri = primary.trim()
                                primary = alias
                                aliases = (aliases.filterNot { it == alias } + listOfNotNull(oldPri.takeIf { it.isNotEmpty() && it != alias })).distinct()
                            }
                            DChip("×", false, excluded = true) {
                                aliases = aliases.filterNot { it == alias }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DTextField(
                    value = newAlias,
                    onValueChange = { newAlias = it },
                    placeholder = "添加新别名（回车或点添加）…",
                    modifier = Modifier.weight(1f),
                    onCommit = { addAliasNow() },
                )
                DButton("添加", enabled = newAlias.isNotBlank(), onClick = { addAliasNow() })
            }

            Spacer(Modifier.height(2.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                DButton("取消", onClick = onDismiss)
                Spacer(Modifier.width(8.dp))
                DButton("保存", primary = true, enabled = primary.isNotBlank(), onClick = {
                    val p = primary.trim()
                    val pending = newAlias.trim()
                    val combined = buildList {
                        addAll(aliases)
                        if (pending.isNotEmpty()) add(pending)
                        if (keepOldAsAlias && p != entity.name) add(entity.name)
                    }.map { it.trim() }.filter { it.isNotEmpty() && it != p }.distinct()
                    onSave(p, combined)
                })
            }
        }
    }
}
