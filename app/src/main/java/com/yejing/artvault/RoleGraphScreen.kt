package com.yejing.artvault

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Shader
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yejing.artvault.ui.component.ArtCard
import com.yejing.artvault.ui.component.EmptyState
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.RoundIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

// computeCoAppearCounts 与 pairKey 已迁入 :core/Library.kt 共享

private val WORLD_RING_COLORS = listOf(
    Color(0xFFD98B3A),
    Color(0xFF4BA39B),
    Color(0xFF8C7AE6),
    Color(0xFFE06C75),
    Color(0xFF5C9CE6),
    Color(0xFFC49A6C),
)

/** 从头像或缩略图文件快速解码并裁成圆形小图，供关系网 Canvas 节点直接绘制 */
private fun decodeCircleAvatar(file: File, sizePx: Int = 144): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    val bw = bounds.outWidth
    val bh = bounds.outHeight
    if (bw <= 0 || bh <= 0) return@runCatching null
    var sample = 1
    while (min(bw, bh) / (sample * 2) >= sizePx) sample *= 2
    val src = BitmapFactory.decodeFile(
        file.absolutePath,
        BitmapFactory.Options().apply { inSampleSize = sample },
    ) ?: return@runCatching null
    val side = min(src.width, src.height)
    val x0 = (src.width - side) / 2
    val y0 = (src.height - side) / 2
    val cropped = Bitmap.createBitmap(src, x0, y0, side, side)
    if (cropped !== src) src.recycle()
    val scaled = if (side != sizePx) Bitmap.createScaledBitmap(cropped, sizePx, sizePx, true) else cropped
    if (scaled !== cropped) cropped.recycle()
    val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
    val r = sizePx / 2f
    canvas.drawCircle(r, r, r, paint)
    scaled.recycle()
    out.asImageBitmap()
}.getOrNull()

/** 图谱和列表均按角色对展示，详情才展开各条称谓和想法。 */
@Composable
fun RoleGraphScreen(
    root: File?,
    lib: Library,
    tax: Taxonomy,
    arts: List<Art>,
    petLabel: String = "附属",
    initialFocusRoleId: String? = null,
    initialWorldId: String? = null,
    initialKind: KindFilter = KindFilter.Artwork,
    onClose: () -> Unit,
    onRelationsChanged: (Taxonomy) -> Unit,
    onOpenRole: (String) -> Unit,
    onFilterCoRoles: (Set<String>, KindFilter) -> Unit,
) {
    BackHandler { onClose() }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val portraits = LocalPortraits.current

    var viewMode by remember { mutableIntStateOf(0) } // 0 = 图谱，1 = 列表
    // 默认排除附属角色；附属角色拥有自己独立的关系网（从附属角色页进入时自动切入附属关系网）
    var petOnly by remember(initialFocusRoleId) {
        mutableStateOf(initialFocusRoleId?.let { id -> tax.roles.firstOrNull { it.id == id }?.pet } ?: false)
    }
    var worldFilter by remember(initialWorldId) { mutableStateOf(initialWorldId) }
    var labelFilter by remember { mutableStateOf<RelationFacet?>(null) }
    var showInferred by remember { mutableStateOf(false) }
    /** 同框统计与跳转口径：默认与当前图库范围一致（仅稿件 / 全库），保证图谱上的数字与点进后的结果数严格一致 */
    var coKind by remember(initialKind) {
        mutableStateOf(if (initialKind == KindFilter.All) KindFilter.All else KindFilter.Artwork)
    }
    /** 聚焦某位角色的一度关系网（支持随时切换聚焦对象，不只限于入口角色） */
    var focusRoleId by remember(initialFocusRoleId) { mutableStateOf(initialFocusRoleId) }
    val focusRoleName = remember(focusRoleId, tax.roles) {
        focusRoleId?.let { tax.roleName(it) }
    }
    var selectedRoleId by remember(initialFocusRoleId) { mutableStateOf(initialFocusRoleId) }
    // 单层互斥弹层：查看关系 / 新增关系 / 编辑关系 / 原地同框预览，同一时间最多只开一个
    var layer by remember { mutableStateOf<RoleOverlay?>(null) }
    var previewFullArt by remember { mutableStateOf<Art?>(null) }

    val scopedArts = remember(arts, coKind) { arts.filter { coKind.accepts(it) } }
    val coCounts = remember(scopedArts) { computeCoAppearCounts(scopedArts) }
    val worldColorMap = remember(tax.worlds) {
        tax.worlds.mapIndexed { idx, w -> w.id to WORLD_RING_COLORS[idx % WORLD_RING_COLORS.size] }.toMap()
    }
    val hasPetRoles = remember(tax.roles) { tax.roles.any { it.pet } }

    val roleById = remember(tax.roles) { tax.roles.associateBy { it.id } }
    val worldRoleIds = remember(tax.roles, worldFilter) {
        (if (worldFilter == null) tax.roles else tax.roles.filter { it.worldId == worldFilter })
            .mapTo(HashSet()) { it.id }
    }
    /**
     * 网络分流口径：
     * - 主角色网（petOnly = false）：只含「主角色 ↔ 主角色」的边（不含附属角色）
     * - 附属角色网（petOnly = true）：含所有「涉及附属角色」的边（附属↔主角色、附属↔附属），
     *   既支持主角色与附属角色互连，又保持两张关系网干净分开。
     */
    fun edgeMatchesNet(aId: String, bId: String): Boolean {
        val ra = roleById[aId] ?: return false
        val rb = roleById[bId] ?: return false
        val involvesPet = ra.pet || rb.pet
        return if (petOnly) involvesPet else !involvesPet
    }

    val scopedRoles = remember(tax.roles, petOnly, worldFilter) {
        tax.roles.filter { r -> (petOnly || !r.pet) && (worldFilter == null || r.worldId == worldFilter) }
    }

    val scopedRelations = remember(tax.relations, roleById, worldRoleIds, petOnly, focusRoleId) {
        val fid = focusRoleId
        tax.relations.filter { rel ->
            rel.fromId in worldRoleIds && rel.toId in worldRoleIds && edgeMatchesNet(rel.fromId, rel.toId) &&
                (fid == null || rel.fromId == fid || rel.toId == fid)
        }
    }
    val allLabels = remember(scopedRelations) { scopedRelations.relationFilters() }
    val effectiveFilter = labelFilter?.takeIf { selected -> allLabels.any { it.first == selected } }
    LaunchedEffect(allLabels) {
        // 删掉最后一条或归入另一类后，不能把用户留在一个已消失的筛选项里。
        if (effectiveFilter == null) labelFilter = null
    }
    val formalEdges = remember(scopedRelations, effectiveFilter) {
        scopedRelations.connections(effectiveFilter)
    }
    val existingPairs = remember(tax.relations) {
        tax.relations.mapTo(HashSet()) { pairKey(it.fromId, it.toId) }
    }
    val inferredPairs = remember(coCounts, roleById, worldRoleIds, petOnly, existingPairs, showInferred, focusRoleId) {
        val fid = focusRoleId
        if (!showInferred) emptyList()
        else coCounts.entries
            .filter { (k, cnt) ->
                cnt >= 2 && k.first in worldRoleIds && k.second in worldRoleIds &&
                    edgeMatchesNet(k.first, k.second) && k !in existingPairs &&
                    (fid == null || k.first == fid || k.second == fid)
            }
            .sortedByDescending { it.value }
            .take(30)
            .map { Triple(it.key.first, it.key.second, it.value) }
    }
    // 图谱节点：只显示「至少存在一条关系（或同框推断边）」的角色，避免海量孤立节点挤爆画布
    val connectedRoleIds = remember(formalEdges, inferredPairs) {
        buildSet<String> {
            formalEdges.forEach { add(it.fromId); add(it.toId) }
            inferredPairs.forEach { add(it.first); add(it.second) }
        }
    }
    val graphRoles = remember(tax.roles, connectedRoleIds) {
        tax.roles.filter { it.id in connectedRoleIds }
    }

    // 角色头像优先走头像轮换器（PortraitWheel），无头像时兜底最近一张有图的稿件缩略图
    val portraitFiles = graphRoles.associate { r ->
        r.id to (portraits?.source(r.id) ?: tax.avatarFile(r))
    }
    val fallbackThumbByRole = remember(arts, graphRoles, portraitFiles, lib) {
        val need = graphRoles.filter { portraitFiles[it.id] == null }.mapTo(HashSet()) { it.id }
        val out = HashMap<String, File>()
        if (need.isNotEmpty()) {
            for (a in arts.sortedByDescending { Dates.sortKey(it.receivedAt) }) {
                if (need.isEmpty()) break
                val pv = a.primary ?: continue
                val tf = lib.thumb(pv)
                if (!tf.isFile) continue
                a.roleIds.forEach { rid -> if (need.remove(rid)) out[rid] = tf }
            }
        }
        out
    }

    // 异步解码并缓存图谱节点的圆形头像 ImageBitmap（随头像路径/修改时间自动更新）
    val avatarBitmaps = remember { mutableStateMapOf<String, ImageBitmap>() }
    val avatarKeys = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(graphRoles, portraitFiles, fallbackThumbByRole) {
        val toLoad = graphRoles.mapNotNull { r ->
            val f = portraitFiles[r.id] ?: fallbackThumbByRole[r.id] ?: return@mapNotNull null
            val sig = "${f.absolutePath}:${f.lastModified()}"
            if (avatarKeys[r.id] == sig && r.id in avatarBitmaps) null else Triple(r.id, f, sig)
        }
        if (toLoad.isEmpty()) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            toLoad.mapNotNull { (id, f, sig) ->
                decodeCircleAvatar(f)?.let { Triple(id, it, sig) }
            }
        }
        loaded.forEach { (id, bmp, sig) ->
            avatarBitmaps[id] = bmp
            avatarKeys[id] = sig
        }
    }

    val viewport = remember { RoleGraphViewport() }
    LaunchedEffect(connectedRoleIds) {
        if (selectedRoleId !in connectedRoleIds) selectedRoleId = null
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        val canAdd = root != null && scopedRoles.size >= 2 && (!petOnly || scopedRoles.any { it.pet })
        GraphTitle(
            petLabel = petLabel, petOnly = petOnly, hasPets = hasPetRoles, focusName = focusRoleName,
            roles = graphRoles.size, pairs = formalEdges.size, viewMode = viewMode, onClose = onClose,
            onScope = { pets ->
                if (petOnly != pets) {
                    petOnly = pets
                    focusRoleId = null
                    selectedRoleId = null
                    labelFilter = null
                }
            },
            onClearFocus = { focusRoleId = null },
            onMode = { viewMode = it },
            onAdd = if (canAdd) ({
                layer = RoleOverlay.Pair(selectedRoleId?.takeIf { it in connectedRoleIds } ?: focusRoleId)
            }) else null,
        )
        GraphFilters(
            worlds = tax.worlds, worldId = worldFilter, facets = allLabels, filter = effectiveFilter,
            clues = showInferred, kind = coKind,
            onWorld = { id ->
                worldFilter = id
                if (id != null && roleById[focusRoleId]?.worldId != id) focusRoleId = null
            },
            onFilter = { labelFilter = it }, onClues = { showInferred = it }, onKind = { coKind = it },
        )

        if (scopedRoles.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                EmptyState(
                    title = if (petOnly) "还没有${petLabel}角色" else "还没有角色",
                    sub = "先在「分类 → 世界观·角色」中创建角色",
                )
            }
        } else if (viewMode == 0 && graphRoles.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                EmptyState(
                    title = "图谱里还没有已关联的角色",
                    sub = "点右上角「＋」添加关系，或在「同框设置」中开启线索",
                )
            }
        } else if (viewMode == 0) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                RoleGraphCanvas(
                    viewport = viewport, roles = graphRoles, connections = formalEdges, clues = inferredPairs,
                    focusId = focusRoleId, selectedId = selectedRoleId,
                    avatars = avatarBitmaps, worldColors = if (worldFilter == null) worldColorMap else emptyMap(),
                    bottomInset = navBottom,
                    onSelect = { selectedRoleId = it },
                    onInspect = { connection ->
                        val first = selectedRoleId?.takeIf { it == connection.fromId || it == connection.toId }
                            ?: connection.fromId
                        layer = RoleOverlay.Pair(first, connection.otherId(first), connection.primary.category)
                    },
                    onClue = { a, b ->
                        previewFullArt = null
                        layer = RoleOverlay.CoArts(roleById.getValue(a), roleById.getValue(b))
                    },
                )

                // 选中节点时的底部详情浮卡
                val selRole = selectedRoleId?.let { id -> graphRoles.firstOrNull { it.id == id } }
                if (selRole != null) {
                    val myGroupedPeers = remember(formalEdges, selRole.id, roleById) {
                        formalEdges.mapNotNull { connection ->
                            if (selRole.id != connection.fromId && selRole.id != connection.toId) return@mapNotNull null
                            roleById[connection.otherId(selRole.id)]?.let { it to connection }
                        }
                    }
                    val myInferred = remember(inferredPairs, selRole.id, roleById) {
                        inferredPairs.mapNotNull { (a, b, count) ->
                            val peer = when (selRole.id) {
                                a -> b
                                b -> a
                                else -> return@mapNotNull null
                            }
                            roleById[peer]?.let { it to count }
                        }
                    }
                    GraphSelection(
                        Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 10.dp + navBottom),
                        tax, selRole, myGroupedPeers, myInferred, coCounts, focusRoleId == selRole.id, root != null,
                        onOpenRole = { onOpenRole(selRole.id) },
                        onFocus = { focusRoleId = if (focusRoleId == selRole.id) null else selRole.id },
                        onClose = { selectedRoleId = null },
                        onLayer = { previewFullArt = null; layer = it },
                    )
                }
            }
        } else {
            // ── 列表视图 ──
            if (formalEdges.isEmpty() && inferredPairs.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    EmptyState(
                        title = "还没有角色关系",
                        sub = "点右上角「＋」添加关系，或在「同框设置」中开启线索",
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 10.dp,
                        bottom = 24.dp + navBottom,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (formalEdges.isNotEmpty()) {
                        item(key = "formal_hdr") {
                            Text(
                                "已确认关系 · ${formalEdges.size}",
                                style = T.micro,
                                color = Muted,
                                modifier = Modifier.padding(bottom = 2.dp, start = 4.dp),
                            )
                        }
                    }
                    items(formalEdges, key = { "pair_${it.key.first}_${it.key.second}" }) { connection ->
                        val a = roleById[connection.fromId] ?: return@items
                        val b = roleById[connection.toId] ?: return@items
                        ConnectionRow(
                            tax, a, b, connection, coCounts[connection.key] ?: 0,
                            onInspect = { layer = RoleOverlay.Pair(a.id, b.id, connection.primary.category) },
                            onCoArts = { previewFullArt = null; layer = RoleOverlay.CoArts(a, b) },
                        )
                    }
                    if (inferredPairs.isNotEmpty()) {
                        item(key = "inf_hdr") {
                            Text(
                                "同框线索（未建关系 · ≥ 2 张，不自动转正）",
                                style = T.micro,
                                color = Mint,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp, start = 4.dp),
                            )
                        }
                        items(inferredPairs, key = { "inf_${it.first}_${it.second}" }) { (a, b, cnt) ->
                            val rA = tax.roles.firstOrNull { it.id == a } ?: return@items
                            val rB = tax.roles.firstOrNull { it.id == b } ?: return@items
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 60.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(CardBg)
                                    .border(0.8.dp, Mint.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "${rA.name}  &  ${rB.name}",
                                    style = T.bodySm,
                                    color = Paper,
                                    modifier = Modifier.weight(1f),
                                )
                                RelationAction("同框 $cnt", tint = Mint) {
                                    previewFullArt = null
                                    layer = RoleOverlay.CoArts(rA, rB)
                                }
                                if (root != null) RelationAction("建关系", tint = Accent) {
                                    layer = RoleOverlay.Pair(a, b)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    RoleRelationPanel(
        request = layer as? RoleOverlay.Pair,
        tax = tax,
        canEdit = root != null,
        backLabel = "关系网",
        pool = scopedRoles,
        petOnly = petOnly,
        coCount = { a, b -> coCounts[pairKey(a, b)] ?: 0 },
        onRequest = { layer = it },
        onSaved = onRelationsChanged,
        onOpenRole = onOpenRole,
        onOpenCoArts = { a, b -> previewFullArt = null; layer = RoleOverlay.CoArts(a, b) },
    )

    when (val active = layer) {
        is RoleOverlay.CoArts -> {
            val rA = active.a
            val rB = active.b
            BackHandler {
                if (previewFullArt != null) previewFullArt = null else layer = null
            }
            val pairArts = remember(scopedArts, rA.id, rB.id) {
                scopedArts
                    .filter { rA.id in it.roleIds && rB.id in it.roleIds }
                    .sortedByDescending { Dates.sortKey(it.receivedAt) }
            }
            val hasFormal = pairKey(rA.id, rB.id) in existingPairs
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Ink)
                    .pointerInput(Unit) { detectTapGestures {} },
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RoundIconButton(GI.Back, onClick = { layer = null }, background = Color.Transparent)
                        Spacer(Modifier.width(Space.xs))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${rA.name} × ${rB.name}",
                                style = T.titleSm,
                                color = Paper,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${if (coKind == KindFilter.All) "全库" else "稿件"}同框 · ${pairArts.size} 件",
                                style = T.micro,
                                color = Muted,
                            )
                        }
                        if (!hasFormal && root != null) {
                            RelationAction("建关系", tint = Mint) {
                                previewFullArt = null
                                layer = RoleOverlay.Pair(rA.id, rB.id)
                            }
                        }
                        RelationAction("去图库 ›", tint = Accent) {
                            previewFullArt = null
                            layer = null
                            onFilterCoRoles(setOf(rA.id, rB.id), coKind)
                        }
                    }
                    HairLine(color = OutlineSoft)
                    if (pairArts.isEmpty()) {
                        Box(Modifier.fillMaxWidth().weight(1f)) {
                            EmptyState(title = "当前范围暂无同框作品", sub = "可切换「范围：全库」查看")
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            contentPadding = PaddingValues(
                                start = 12.dp,
                                end = 12.dp,
                                top = 10.dp,
                                bottom = 24.dp + navBottom,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            gridItems(pairArts, key = { it.id }) { art ->
                                ArtCard(
                                    art = art,
                                    lib = lib,
                                    onClick = { previewFullArt = art },
                                )
                            }
                        }
                    }
                }

                previewFullArt?.let { art ->
                    val ver = art.primary
                    val imgFile = remember(ver?.blob, ver?.ext) { ver?.let { lib.image(it) } }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.92f))
                            .clickable { previewFullArt = null },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (imgFile != null) {
                            AsyncImage(
                                model = imgFile,
                                contentDescription = art.title,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(vertical = 64.dp, horizontal = 8.dp),
                            )
                        }
                        Row(
                            Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RoundIconButton(
                                GI.Back,
                                onClick = { previewFullArt = null },
                                tint = Color.White,
                                background = Color.White.copy(alpha = 0.14f),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    art.title.ifBlank { "未命名" },
                                    style = T.bodySm,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val dt = Dates.display(art.receivedAt)
                                if (dt.isNotBlank()) {
                                    Text(dt, style = T.micro, color = Color.White.copy(alpha = 0.7f))
                                }
                            }
                        }
                    }
                }
            }
        }

        is RoleOverlay.Pair, null -> Unit
    }
}
