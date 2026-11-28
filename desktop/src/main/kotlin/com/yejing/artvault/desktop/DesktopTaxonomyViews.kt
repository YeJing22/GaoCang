package com.yejing.artvault.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.ArtistLink
import com.yejing.artvault.DEFAULT_ROLE_RELATION_LABELS
import com.yejing.artvault.Filter
import com.yejing.artvault.artistStats
import com.yejing.artvault.computeCoAppearCounts
import com.yejing.artvault.countedOnly
import com.yejing.artvault.pairKey
import com.yejing.artvault.shareFor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

// ── 世界观与角色管理 ──────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopWorldsRolesView(state: DesktopVaultState) {
    var activeWorldId by remember { mutableStateOf<String?>("__ALL__") }
    var newWorldName by remember { mutableStateOf("") }
    var newRoleName by remember { mutableStateOf("") }
    val counted = remember(state.arts) { state.arts.countedOnly() }
    val petIds = remember(state.tax.roles) { state.tax.roles.filter { it.pet }.mapTo(HashSet()) { it.id } }

    val roles = remember(state.tax.roles, activeWorldId, state.dataRevision) {
        when (activeWorldId) {
            "__ALL__" -> state.tax.roles
            null -> state.tax.rolesOf(null)
            else -> state.tax.rolesOf(activeWorldId)
        }
    }

    Column(Modifier.fillMaxSize().background(Ink).padding(18.dp)) {
        Text("世界观与角色", color = Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))

        // 世界观栏 + 新建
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
            DTextField(newWorldName, { newWorldName = it }, "新世界观名", modifier = Modifier.width(150.dp))
            DButton("+ 世界观", primary = true, onClick = {
                val n = newWorldName.trim()
                if (n.isNotEmpty()) {
                    state.runEntityAction("新建世界观「$n」") { state.tax.addWorld(n) }
                    newWorldName = ""
                }
            })
        }

        // 当前世界观操作 + 新建角色
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DTextField(newRoleName, { newRoleName = it }, "在当前世界观下新建角色…", modifier = Modifier.width(220.dp))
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
                DButton("删除当前世界观", danger = true, onClick = {
                    state.deleteWorld(wId)
                    activeWorldId = "__ALL__"
                })
            }
            Spacer(Modifier.weight(1f))
            DButton("查看角色关系图", icon = DI.Graph, onClick = { state.nav = DesktopNav.RoleGraph })
        }

        Spacer(Modifier.height(14.dp))

        if (roles.isEmpty()) {
            DEmptyState("暂无角色", "在上方输入角色名即可新建，支持设置圆形头像与附属角色分摊排除")
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 260.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(roles, key = { it.id }) { role ->
                    val roleArts = counted.filter { role.id in it.roleIds }
                    val spend = roleArts.sumOf { it.shareFor(role.id, petIds) }
                    val avatarFile = state.tax.avatarFile(role)
                    val avatarBmp = rememberThumbBitmap(avatarFile)

                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(CardBg)
                            .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(CHigh)
                                    .border(1.dp, Outline, CircleShape)
                                    .clickable {
                                        val picked = DesktopOsActions.pickImageFiles("选择「${role.name}」的头像图片", multi = false).firstOrNull()
                                        val dst = state.tax.avatarTarget(role.id)
                                        if (picked != null && dst != null) {
                                            if (DesktopImages.writeAvatarWebp(picked, dst)) {
                                                state.runEntityAction("更换角色头像") {
                                                    state.tax.setAvatar(role.id, "avatars/${role.id}.webp")
                                                }
                                                DesktopImages.clearMemoryCache()
                                                state.showToast("已更新「${role.name}」头像")
                                            }
                                        }
                                    },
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
                                    "${state.tax.worldName(role.worldId) ?: "未归入"} · ${roleArts.size} 件 · 分摊 ¥$spend",
                                    color = Muted,
                                    fontSize = 11.5.sp,
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DChip("查看稿件", false) {
                                state.filter = Filter(roleIds = setOf(role.id))
                                state.nav = DesktopNav.Gallery
                            }
                            DChip(if (role.pet) "取消${state.prefs.petLabel}" else "设为${state.prefs.petLabel}", role.pet) {
                                state.runEntityAction("切换附属角色标记") { state.tax.setPet(role.id, !role.pet) }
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
}

// ── 角色关系图谱（可缩放/拖拽节点的大屏画布） ─────────────────────────

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopRoleGraphView(state: DesktopVaultState) {
    val roles = state.tax.roles
    val relations = state.tax.relations
    val coCounts = remember(state.arts) { computeCoAppearCounts(state.arts) }

    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var selectedRoleId by remember { mutableStateOf<String?>(null) }

    val nodePos = remember(roles.map { it.id }) {
        mutableStateMapOf<String, Offset>().apply {
            val n = roles.size.coerceAtLeast(1)
            val radius = (180f + n * 10f).coerceAtMost(380f)
            roles.forEachIndexed { i, r ->
                val angle = (2.0 * PI * i / n) - PI / 2.0
                put(r.id, Offset((cos(angle) * radius).toFloat(), (sin(angle) * radius).toFloat()))
            }
        }
    }

    var fromId by remember { mutableStateOf(roles.firstOrNull()?.id.orEmpty()) }
    var toId by remember { mutableStateOf(roles.getOrNull(1)?.id.orEmpty()) }
    var relLabel by remember { mutableStateOf("CP") }
    var relDirected by remember { mutableStateOf(false) }

    Row(Modifier.fillMaxSize().background(Ink)) {
        // 左侧画布
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .clipToBounds()
                .onPointerEvent(PointerEventType.Scroll) { ev ->
                    val dy = ev.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                    if (dy != 0f) scale = (scale * 1.12f.pow(-dy)).coerceIn(0.4f, 3f)
                }
                .pointerInput(roles.size) {
                    var draggingId: String? = null
                    detectDragGestures(
                        onDragStart = { start ->
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val worldPt = (start - center - pan) / scale
                            draggingId = nodePos.entries.firstOrNull { (_, p) ->
                                hypot((p.x - worldPt.x).toDouble(), (p.y - worldPt.y).toDouble()) <= 34.0
                            }?.key
                            if (draggingId != null) selectedRoleId = draggingId
                        },
                        onDragEnd = { draggingId = null },
                        onDragCancel = { draggingId = null },
                        onDrag = { change, drag ->
                            change.consume()
                            val id = draggingId
                            if (id != null) {
                                val cur = nodePos[id] ?: Offset.Zero
                                nodePos[id] = cur + (drag / scale)
                            } else {
                                pan += drag
                            }
                        },
                    )
                },
        ) {
            val edgeColor = Outline
            val accentColor = Accent
            val nodeFill = CardBg
            val nodeHighlight = AccentC

            Canvas(Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                fun toScreen(p: Offset) = center + pan + p * scale

                // 先画显式关系边
                relations.forEach { rel ->
                    val p1 = nodePos[rel.fromId]?.let(::toScreen) ?: return@forEach
                    val p2 = nodePos[rel.toId]?.let(::toScreen) ?: return@forEach
                    val active = selectedRoleId == null || selectedRoleId == rel.fromId || selectedRoleId == rel.toId
                    val col = if (active) accentColor else edgeColor.copy(alpha = 0.4f)
                    val effect = if (rel.lineStyle == "dashed") PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) else null
                    drawLine(col, p1, p2, strokeWidth = (if (active) 2.2f else 1.2f) * scale, pathEffect = effect)
                }

                // 再画节点圆环
                roles.forEach { r ->
                    val sp = nodePos[r.id]?.let(::toScreen) ?: return@forEach
                    val isSel = r.id == selectedRoleId
                    drawCircle(if (isSel) nodeHighlight else nodeFill, radius = 26f * scale, center = sp)
                    drawCircle(
                        color = if (isSel) accentColor else edgeColor,
                        radius = 26f * scale,
                        center = sp,
                        style = Stroke(width = (if (isSel) 2.5f else 1.5f) * scale),
                    )
                }
            }

            // 顶部提示与复位
            Row(
                modifier = Modifier.align(Alignment.TopStart).padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("角色关系图谱（滚轮缩放 · 拖拽画布或节点）", color = OnMid, fontSize = 12.5.sp)
                DButton("复位视图", onClick = { scale = 1f; pan = Offset.Zero })
            }

            // 底部选中角色浮签
            selectedRoleId?.let { rid ->
                val role = roles.firstOrNull { it.id == rid }
                if (role != null) {
                    val rels = state.tax.relationsOf(rid)
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(14.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CardBg)
                            .border(1.dp, Outline, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(role.name, color = Paper, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("${rels.size} 条关系", color = Muted, fontSize = 12.sp)
                        DChip("看该角色稿件", true) {
                            state.filter = Filter(roleIds = setOf(rid))
                            state.nav = DesktopNav.Gallery
                        }
                    }
                }
            }
        }

        // 右侧关系列表与新建面板
        Column(
            modifier = Modifier
                .width(300.dp)
                .fillMaxSize()
                .background(CardBg)
                .border(1.dp, OutlineSoft)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("关系边管理 (${relations.size})", color = Paper, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (roles.size >= 2) {
                DSectionLabel("新建关系")
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DTextField(relLabel, { relLabel = it }, "关系名", modifier = Modifier.weight(1f))
                    DChip(if (relDirected) "有向→" else "无向↔", relDirected) { relDirected = !relDirected }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DEFAULT_ROLE_RELATION_LABELS.take(4).forEach { lbl ->
                        DChip(lbl, relLabel == lbl) { relLabel = lbl }
                    }
                }
                Text("角色 A：${state.tax.roleName(fromId) ?: "未选"}", color = OnMid, fontSize = 11.5.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    roles.take(5).forEach { r -> DChip(r.name, fromId == r.id) { fromId = r.id } }
                }
                Text("角色 B：${state.tax.roleName(toId) ?: "未选"}", color = OnMid, fontSize = 11.5.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    roles.take(5).forEach { r -> DChip(r.name, toId == r.id) { toId = r.id } }
                }
                DButton("+ 添加关系", primary = true, modifier = Modifier.fillMaxWidth(), onClick = {
                    if (fromId.isNotBlank() && toId.isNotBlank() && fromId != toId && relLabel.isNotBlank()) {
                        state.runEntityAction("添加角色关系") {
                            state.tax.addRelation(fromId, toId, relLabel, directed = relDirected)
                        }
                    }
                })
            }

            DSectionLabel("已有关系")
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(relations, key = { it.id }) { rel ->
                    val a = state.tax.roleName(rel.fromId) ?: "?"
                    val b = state.tax.roleName(rel.toId) ?: "?"
                    val co = coCounts[pairKey(rel.fromId, rel.toId)] ?: 0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(CHigh)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("$a ${if (rel.directed) "→" else "↔"} $b", color = Paper, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Text("${rel.label} · 同框 $co 件", color = Muted, fontSize = 11.sp)
                        }
                        DIconButton(DI.Trash, tint = Warn, size = 24.dp, iconSize = 13.dp, onClick = {
                            state.runEntityAction("删除角色关系") { state.tax.deleteRelation(rel.id) }
                        })
                    }
                }
            }
        }
    }
}

// ── 画师档案 ──────────────────────────────────────────────────────────

@Composable
fun DesktopArtistsView(state: DesktopVaultState) {
    var query by remember { mutableStateOf("") }
    var newName by remember { mutableStateOf("") }
    val stats = remember(state.arts, state.artists.all, state.dataRevision) {
        val byId = artistStats(state.arts.countedOnly(), state.artists).associateBy { it.id }
        state.artists.all.map { e ->
            val st = byId[e.id]
            Triple(e, st?.count ?: 0, st?.spend ?: 0L)
        }.sortedWith(compareByDescending<Triple<com.yejing.artvault.ArtistEntity, Int, Long>> { it.second }.thenByDescending { it.third })
    }
    val filtered = remember(stats, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) stats else stats.filter { (e, _, _) ->
            e.name.lowercase().contains(q) || e.aliases.any { it.lowercase().contains(q) }
        }
    }

    Column(Modifier.fillMaxSize().background(Ink).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("画师档案 (${state.artists.all.size})", color = Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(12.dp))
            DTextField(query, { query = it }, "搜索画师名或别名…", modifier = Modifier.width(240.dp))
            Spacer(Modifier.weight(1f))
            DTextField(newName, { newName = it }, "新画师名", modifier = Modifier.width(160.dp))
            DButton("+ 新建画师", primary = true, onClick = {
                val n = newName.trim()
                if (n.isNotEmpty()) {
                    state.runEntityAction("新建画师「$n」") { state.artists.ensure(n) }
                    newName = ""
                }
            })
        }
        Spacer(Modifier.height(12.dp))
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.width(200.dp)) {
                        Text(artist.name, color = Paper, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        val aliasStr = if (artist.aliases.isNotEmpty()) "别名：${artist.aliases.joinToString(" / ")}" else ""
                        Text("$count 件 · ¥$spend $aliasStr".trim(), color = Muted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DTextField(homeEdit, { homeEdit = it }, "主页链接（米画师 / 微博 / Pixiv…）", modifier = Modifier.weight(1f))
                    DButton("存主页", onClick = {
                        val norm = ArtistLink.normalize(homeEdit)
                        state.runEntityAction("更新画师主页") { state.artists.setHomepage(artist.id, norm) }
                        state.showToast(if (norm != null) "已保存主页链接" else "已清空主页链接")
                    })
                    if (!artist.homepage.isNullOrBlank()) {
                        DButton(ArtistLink.label(artist.homepage!!) + " ↗", onClick = {
                            DesktopOsActions.openUrlInBrowser(artist.homepage!!)
                        })
                    }
                    DChip("看作品", false) {
                        state.filter = Filter(query = artist.name)
                        state.nav = DesktopNav.Gallery
                    }
                    DIconButton(DI.Trash, tint = Warn, onClick = { state.deleteArtist(artist.id) })
                }
            }
        }
    }
}

// ── 标签管理与归档文件夹管理 ──────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopTagsView(state: DesktopVaultState) {
    var newTag by remember { mutableStateOf("") }
    val counts = remember(state.arts) {
        state.arts.flatMap { it.tagIds }.groupingBy { it }.eachCount()
    }
    Column(Modifier.fillMaxSize().background(Ink).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("标签管理 (${state.tags.all.size})", color = Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            DTextField(newTag, { newTag = it }, "新标签名", modifier = Modifier.width(180.dp))
            DButton("+ 新建标签", primary = true, onClick = {
                val n = newTag.trim()
                if (n.isNotEmpty()) {
                    state.runEntityAction("新建标签「$n」") { state.tags.ensure(n) }
                    newTag = ""
                }
            })
        }
        Spacer(Modifier.height(14.dp))
        FlowRow(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.tags.all.sortedByDescending { counts[it.id] ?: 0 }.forEach { t ->
                val c = counts[t.id] ?: 0
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(CardBg)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
                        .clickable {
                            state.filter = Filter(tags = setOf(t.name))
                            state.nav = DesktopNav.Gallery
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("#${t.name}", color = Paper, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    Text("$c", color = Muted, fontSize = 11.sp)
                    DIconButton(DI.Close, tint = Warn, size = 18.dp, iconSize = 10.dp, onClick = {
                        state.deleteTag(t.id)
                    })
                }
            }
        }
    }
}

@Composable
fun DesktopFoldersView(state: DesktopVaultState) {
    var newFolder by remember { mutableStateOf("") }
    var newNonArt by remember { mutableStateOf("") }
    val counts = remember(state.arts) {
        state.arts.mapNotNull { it.folderId }.groupingBy { it }.eachCount()
    }

    Column(Modifier.fillMaxSize().background(Ink).padding(18.dp).verticalScroll(rememberScrollState())) {
        Text("归档文件夹与非稿件分类", color = Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(14.dp))

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("普通稿件归档 (${state.folders.artworkFolders.size})", color = OnMid, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            DTextField(newFolder, { newFolder = it }, "新归档文件夹名", modifier = Modifier.width(180.dp))
            DButton("+ 新建", primary = true, onClick = {
                val n = newFolder.trim()
                if (n.isNotEmpty()) {
                    state.runEntityAction("新建归档「$n」") { state.folders.ensure(n) }
                    newFolder = ""
                }
            })
        }
        Spacer(Modifier.height(8.dp))
        state.folders.artworkFolders.forEach { f ->
            FolderRow(f.name, counts[f.id] ?: 0, canDelete = f.canModify, onOpen = {
                state.filter = Filter(folderId = f.id)
                state.nav = DesktopNav.Gallery
            }, onDelete = { state.deleteFolder(f.id) })
        }

        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("非稿件二级分类 (${state.folders.nonArtFolders.size})", color = OnMid, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            DTextField(newNonArt, { newNonArt = it }, "新非稿件分类名", modifier = Modifier.width(180.dp))
            DButton("+ 新建", onClick = {
                val n = newNonArt.trim()
                if (n.isNotEmpty()) {
                    state.runEntityAction("新建非稿件分类「$n」") { state.folders.ensureNonArt(n) }
                    newNonArt = ""
                }
            })
        }
        Spacer(Modifier.height(8.dp))
        state.folders.nonArtFolders.forEach { f ->
            FolderRow(f.name, counts[f.id] ?: 0, canDelete = f.canModify, onOpen = {
                state.filter = Filter(folderId = f.id, kind = com.yejing.artvault.KindFilter.NonArt)
                state.nav = DesktopNav.Gallery
            }, onDelete = { state.deleteFolder(f.id) })
        }
    }
}

@Composable
private fun FolderRow(name: String, count: Int, canDelete: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DIcon(DI.Folder, Accent, size = 16.dp)
        Spacer(Modifier.width(10.dp))
        Text(name, color = Paper, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Text("$count 件", color = Muted, fontSize = 12.sp)
        if (canDelete) {
            Spacer(Modifier.width(8.dp))
            DIconButton(DI.Trash, tint = Warn, size = 26.dp, iconSize = 14.dp, onClick = onDelete)
        }
    }
}
