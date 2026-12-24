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
import androidx.compose.ui.window.Dialog
import com.yejing.artvault.ArtKind
import com.yejing.artvault.ArtistEntity
import com.yejing.artvault.ArtistLink
import com.yejing.artvault.DEFAULT_ROLE_RELATION_LABELS
import com.yejing.artvault.Filter
import com.yejing.artvault.KindFilter
import com.yejing.artvault.TagEntity
import com.yejing.artvault.TagGroup
import com.yejing.artvault.artistStats
import com.yejing.artvault.computeCoAppearCounts
import com.yejing.artvault.countedOnly
import com.yejing.artvault.groupByInitialJvm
import com.yejing.artvault.pairKey
import com.yejing.artvault.shareFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

// ── 世界观与角色管理工作台 ──────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopWorldsRolesView(state: DesktopVaultState) {
    var activeWorldId by remember { mutableStateOf<String?>("__ALL__") }
    var newWorldName by remember { mutableStateOf("") }
    var newRoleName by remember { mutableStateOf("") }
    var renamingWorldId by remember { mutableStateOf<String?>(null) }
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
            DButton("查看角色关系图谱", icon = DI.Graph, onClick = { state.nav = DesktopNav.RoleGraph })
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
            DEmptyState("暂无角色", "在上方输入角色名即可新建，点击角色卡片可管理头像裁剪、设定图/服设衣柜与角色关系")
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 270.dp),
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
                                    "${state.tax.worldName(role.worldId) ?: "未归入"} · ${roleArts.size} 件 · 分摊 ¥$spend",
                                    color = Muted,
                                    fontSize = 11.5.sp,
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DChip("查看稿件", false) {
                                state.openNewGalleryTab(initialFilter = Filter(roleIds = setOf(role.id)))
                            }
                            DChip("档案/服设", false) {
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

// ── 角色档案弹窗（对齐 App 端：头像缩放裁剪 + 设定图/服设衣柜 + 角色关系 + 世界观与改名） ──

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

    // 自动聚合并排序该角色的设定图 / 公式立绘（角色衣柜，与 App RoleScreen 口径一致）
    val outfitSheets = remember(state.arts, roleId) {
        val refLabels = setOf("设定图", "公式立绘")
        val artCounts = HashMap<String, Int>()
        val totalCounts = HashMap<String, Int>()
        state.arts.forEach { src ->
            src.links.forEach { l ->
                if (l.label in refLabels) {
                    totalCounts[l.targetId] = (totalCounts[l.targetId] ?: 0) + 1
                    if (src.kind == ArtKind.Artwork) {
                        artCounts[l.targetId] = (artCounts[l.targetId] ?: 0) + 1
                    }
                }
            }
        }
        state.arts.filter { a -> roleId in a.roleIds && (totalCounts[a.id] ?: 0) > 0 }
            .sortedByDescending { totalCounts[it.id] ?: 0 }
            .map { sheet -> Triple(sheet, artCounts[sheet.id] ?: 0, totalCounts[sheet.id] ?: 0) }
    }

    val rels = remember(state.tax.relations, roleId, state.dataRevision) { state.tax.relationsOf(roleId) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(660.dp)
                .glassModalSurface(shape = RoundedCornerShape(18.dp))
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("角色档案 · ${role.name}", color = Paper, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                DButton("在画布查看全部稿件", primary = true, onClick = {
                    state.openNewGalleryTab(initialFilter = Filter(roleIds = setOf(role.id)))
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
                DSectionLabel("设定图 / 服设衣柜 (${outfitSheets.size})")
                if (outfitSheets.isEmpty()) {
                    Text("将普通稿件关联到某张设定图（标签填「设定图」或「公式立绘」）后，会自动汇总在此作为服设衣柜。", color = Muted, fontSize = 11.5.sp)
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(outfitSheets, key = { it.first.id }) { (sheet, artCnt, totalCnt) ->
                            val pv = sheet.primary
                            val tf = pv?.let { state.lib?.thumb(it)?.takeIf { f -> f.isFile } ?: state.lib?.blob(it) }
                            val tbmp = rememberThumbBitmap(tf)
                            Column(
                                modifier = Modifier
                                    .width(128.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CHigh)
                                    .clickable {
                                        state.nav = DesktopNav.Gallery
                                        if (state.isMultiSelectLocked) {
                                            state.toggleSelectSingle(sheet.id)
                                        } else {
                                            state.focusArtIfUnlocked(sheet.id)
                                        }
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
                                    Text("关联 $artCnt 稿", color = Muted, fontSize = 10.sp, modifier = Modifier.weight(1f))
                                    Text(
                                        "📌贴图",
                                        color = Accent,
                                        fontSize = 10.sp,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable { state.pinArtWindow(sheet.id, 0) }
                                            .padding(horizontal = 3.dp, vertical = 1.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // 角色关系
                DSectionLabel("角色关系 (${rels.size})")
                if (rels.isEmpty()) {
                    Text("暂无角色关系，可前往「角色关系图谱」可视化连线。", color = Muted, fontSize = 11.5.sp)
                } else {
                    rels.forEach { rel ->
                        val otherId = if (rel.fromId == role.id) rel.toId else rel.fromId
                        val otherName = state.tax.roleName(otherId) ?: "未知"
                        val desc = if (!rel.directed) {
                            "与「$otherName」互为 ${rel.label}"
                        } else if (rel.fromId == role.id) {
                            "是「$otherName」的 ${rel.label}"
                        } else {
                            "「$otherName」是其 ${rel.label}"
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(CHigh)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(desc, color = Paper, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            DChip("切换角色", false) { state.activeRoleDetailId = otherId }
                            Spacer(Modifier.width(6.dp))
                            DIconButton(DI.Trash, tint = Warn, size = 22.dp, iconSize = 12.dp, onClick = {
                                state.runEntityAction("删除角色关系") { state.tax.deleteRelation(rel.id) }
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

                relations.forEach { rel ->
                    val p1 = nodePos[rel.fromId]?.let(::toScreen) ?: return@forEach
                    val p2 = nodePos[rel.toId]?.let(::toScreen) ?: return@forEach
                    val active = selectedRoleId == null || selectedRoleId == rel.fromId || selectedRoleId == rel.toId
                    val col = if (active) accentColor else edgeColor.copy(alpha = 0.4f)
                    val effect = if (rel.lineStyle == "dashed") PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) else null
                    drawLine(col, p1, p2, strokeWidth = (if (active) 2.2f else 1.2f) * scale, pathEffect = effect)
                }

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

            Row(
                modifier = Modifier.align(Alignment.TopStart).padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("角色关系图谱（滚轮缩放 · 拖拽画布或节点）", color = OnMid, fontSize = 12.5.sp)
                DButton("复位视图", onClick = { scale = 1f; pan = Offset.Zero })
            }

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
                        DChip("角色档案", false) { state.activeRoleDetailId = rid }
                        DChip("看该角色稿件", true) {
                            state.filter = Filter(roleIds = setOf(rid))
                            state.nav = DesktopNav.Gallery
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .width(310.dp)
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
                    DChip(if (relDirected) "主从有向" else "互为无向", relDirected) { relDirected = !relDirected }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DEFAULT_ROLE_RELATION_LABELS.take(4).forEach { lbl ->
                        DChip(lbl, relLabel == lbl) { relLabel = lbl }
                    }
                }
                Text("角色 A：${state.tax.roleName(fromId) ?: "未选"}", color = OnMid, fontSize = 11.5.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    items(roles, key = { "fa_${it.id}" }) { r -> DChip(r.name, fromId == r.id) { fromId = r.id } }
                }
                Text("角色 B：${state.tax.roleName(toId) ?: "未选"}", color = OnMid, fontSize = 11.5.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    items(roles, key = { "tb_${it.id}" }) { r -> DChip(r.name, toId == r.id) { toId = r.id } }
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
                    val title = if (rel.directed) "$a 是 $b 的 ${rel.label}" else "$a 与 $b 互为 ${rel.label}"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(CHigh)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(title, color = Paper, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Text("同框 $co 件", color = Muted, fontSize = 11.sp)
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

// ── 画师名录（支持搜索、改名、合并、主页链接、跳画布筛选） ─────────────────

@Composable
fun DesktopArtistsView(state: DesktopVaultState) {
    var query by remember { mutableStateOf("") }
    var newName by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<ArtistEntity?>(null) }
    var merging by remember { mutableStateOf<ArtistEntity?>(null) }

    val stats = remember(state.arts, state.artists.all, state.dataRevision) {
        val byId = artistStats(state.arts.countedOnly(), state.artists).associateBy { it.id }
        state.artists.all.map { e ->
            val st = byId[e.id]
            Triple(e, st?.count ?: 0, st?.spend ?: 0L)
        }.sortedWith(compareByDescending<Triple<ArtistEntity, Int, Long>> { it.second }.thenByDescending { it.third })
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
                        Text("$count 件 · ${if (state.hidePrices) "¥****" else "¥$spend"}$aliasStr", color = Muted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                        state.openNewGalleryTab(initialFilter = Filter(artistId = artist.id))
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
                            if (isRealGroup && grp != null && grp.roleIds.isNotEmpty()) {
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
                        if (isRealGroup && grp != null) {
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

@Composable
fun DesktopFoldersView(state: DesktopVaultState) {
    var newFolder by remember { mutableStateOf("") }
    var newNonArt by remember { mutableStateOf("") }
    var renamingId by remember { mutableStateOf<String?>(null) }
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
        val artList = state.folders.artworkFolders
        artList.forEachIndexed { idx, f ->
            FolderRow(
                name = f.name,
                count = counts[f.id] ?: 0,
                canModify = f.canModify,
                canUp = idx > 0,
                canDown = idx < artList.lastIndex,
                onOpen = {
                    state.openNewGalleryTab(initialFilter = Filter(folderId = f.id))
                },
                onRename = { renamingId = f.id },
                onUp = {
                    val ids = artList.map { it.id }.toMutableList().apply { add(idx - 1, removeAt(idx)) }
                    state.runEntityAction("调整归档顺序") { state.folders.reorder(ids) }
                },
                onDown = {
                    val ids = artList.map { it.id }.toMutableList().apply { add(idx + 1, removeAt(idx)) }
                    state.runEntityAction("调整归档顺序") { state.folders.reorder(ids) }
                },
                onDelete = { state.deleteFolder(f.id) },
            )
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
        val nonArtList = state.folders.nonArtFolders
        nonArtList.forEachIndexed { idx, f ->
            FolderRow(
                name = f.name + if (f.isBuiltinNonArt) "（内置）" else "",
                count = counts[f.id] ?: 0,
                canModify = f.canModify,
                canUp = idx > 0,
                canDown = idx < nonArtList.lastIndex,
                onOpen = {
                    state.openNewGalleryTab(initialFilter = Filter(folderId = f.id, kind = KindFilter.NonArt))
                },
                onRename = { renamingId = f.id },
                onUp = {
                    val ids = nonArtList.map { it.id }.toMutableList().apply { add(idx - 1, removeAt(idx)) }
                    state.runEntityAction("调整分类顺序") { state.folders.reorderNonArt(ids) }
                },
                onDown = {
                    val ids = nonArtList.map { it.id }.toMutableList().apply { add(idx + 1, removeAt(idx)) }
                    state.runEntityAction("调整分类顺序") { state.folders.reorderNonArt(ids) }
                },
                onDelete = { state.deleteFolder(f.id) },
            )
        }
    }

    renamingId?.let { fid ->
        val fld = state.folders.byId(fid)
        if (fld != null) {
            SimpleTextDialog(
                title = "重命名分类",
                initial = fld.name,
                onDismiss = { renamingId = null },
                onConfirm = { next ->
                    state.runEntityAction("重命名分类") { state.folders.rename(fid, next) }
                    renamingId = null
                },
            )
        } else {
            renamingId = null
        }
    }
}

@Composable
private fun FolderRow(
    name: String,
    count: Int,
    canModify: Boolean,
    canUp: Boolean,
    canDown: Boolean,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        DIcon(DI.Folder, Accent, size = 16.dp)
        Spacer(Modifier.width(4.dp))
        Text(name, color = Paper, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Text("$count 件", color = Muted, fontSize = 12.sp)
        if (canUp) DChip("↑", false, onClick = onUp)
        if (canDown) DChip("↓", false, onClick = onDown)
        if (canModify) {
            DChip("改名", false, onClick = onRename)
            DIconButton(DI.Trash, tint = Warn, size = 26.dp, iconSize = 14.dp, onClick = onDelete)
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
