package com.yejing.artvault

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yejing.artvault.ui.component.ArtCard
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.EmptyState
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.PrimaryButton
import com.yejing.artvault.ui.component.RoundIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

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

/** 关系网内的单层互斥弹出态：保证任意时刻最多只叠加一层，按一次返回必回主界面，绝不套娃。 */
private sealed interface GraphLayer {
    data class Inspect(val current: Role, val other: Role) : GraphLayer
    data class Add(val fromId: String?, val toId: String?) : GraphLayer
    data class Edit(val relation: RoleRelation) : GraphLayer
    data class CoArts(val a: Role, val b: Role) : GraphLayer
}

/**
 * 角色关系新增 / 编辑弹窗（角色页与角色关系网共用）。
 * 复用项目统一的 [AppSpringSegmentBar] / [ChipPill] / [PrimaryButton] 与卡片间距规范。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoleRelationEditDialog(
    tax: Taxonomy,
    fixedFromId: String? = null,
    initialTargetId: String? = null,
    editing: RoleRelation? = null,
    rolePool: List<Role> = tax.roles,
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onConfirm: (fromId: String, toId: String, label: String, directed: Boolean, note: String, lineStyle: String) -> Unit,
) {
    var fromId by remember(fixedFromId, editing, rolePool) {
        mutableStateOf(editing?.fromId ?: fixedFromId ?: rolePool.firstOrNull()?.id.orEmpty())
    }
    var toId by remember(initialTargetId, editing) {
        mutableStateOf(editing?.toId ?: initialTargetId.orEmpty())
    }
    var label by remember(editing) { mutableStateOf(editing?.label.orEmpty()) }
    var directed by remember(editing) { mutableStateOf(editing?.directed ?: false) }
    /** 有向关系时是否反转方向（B → A），便于在角色 A 页面直接添加双向各自的单向关系 */
    var reversed by remember(editing) { mutableStateOf(false) }
    var lineStyle by remember(editing) { mutableStateOf(editing?.lineStyle ?: "solid") }
    var note by remember(editing) { mutableStateOf(editing?.note.orEmpty()) }
    var roleQuery by remember { mutableStateOf("") }

    val customPool = remember(tax.relations) {
        tax.relations.map { it.label.trim() }
            .filter { it.isNotEmpty() && it !in DEFAULT_ROLE_RELATION_LABELS }
            .distinct()
            .take(8)
    }
    val selectableTargets = remember(rolePool, fromId, roleQuery) {
        val q = roleQuery.trim().lowercase()
        rolePool.filter { r ->
            r.id != fromId && (q.isEmpty() || r.name.lowercase().contains(q))
        }
    }
    val canSave = fromId.isNotBlank() && toId.isNotBlank() && fromId != toId && label.trim().isNotEmpty()
    val lineStyleValues = listOf("solid", "dashed", "double")
    val lineStyleLabels = listOf("实线", "虚线", "双线")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(22.dp),
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (editing != null) "编辑角色关系" else "添加角色关系",
                    style = T.titleSm,
                    color = Paper,
                    modifier = Modifier.weight(1f),
                )
                if (editing != null && onDelete != null) {
                    Text(
                        "删除",
                        style = T.label,
                        color = Warn,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onDelete)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (editing == null && fixedFromId == null) {
                    Text("发起角色", style = T.label, color = OnMid)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(rolePool, key = { "from_${it.id}" }) { r ->
                            ChipPill(r.name, selected = fromId == r.id) {
                                fromId = r.id
                                if (toId == r.id) toId = ""
                            }
                        }
                    }
                }
                if (editing == null) {
                    Text(
                        if (fixedFromId != null) "关联角色" else "对象角色",
                        style = T.label,
                        color = OnMid,
                    )
                    if (rolePool.size > 8) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Ink)
                                .border(0.8.dp, Outline, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (roleQuery.isEmpty()) Text("筛选角色名…", style = T.bodySm, color = Muted)
                            BasicTextField(
                                value = roleQuery,
                                onValueChange = { roleQuery = it },
                                singleLine = true,
                                textStyle = T.bodySm.copy(color = Paper),
                                cursorBrush = SolidColor(Accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(selectableTargets, key = { "to_${it.id}" }) { r ->
                            ChipPill(r.name, selected = toId == r.id) { toId = r.id }
                        }
                    }
                } else {
                    val aName = tax.roleName(if (directed && reversed) editing.toId else editing.fromId) ?: "未知角色"
                    val bName = tax.roleName(if (directed && reversed) editing.fromId else editing.toId) ?: "未知角色"
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(CHigh)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "$aName  ${if (directed) "→" else "↔"}  $bName",
                            style = T.bodySm,
                            color = Paper,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        if (directed) {
                            Text(
                                "互换",
                                style = T.micro,
                                color = Accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(AccentC)
                                    .clickable { reversed = !reversed }
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                Text("关系标签", style = T.label, color = OnMid)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Ink)
                        .border(0.8.dp, Outline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (label.isEmpty()) Text("点下方预设或输入自定义关系", style = T.bodySm, color = Muted)
                    BasicTextField(
                        value = label,
                        onValueChange = { label = it.take(12) },
                        singleLine = true,
                        textStyle = T.bodySm.copy(color = Paper),
                        cursorBrush = SolidColor(Accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    (DEFAULT_ROLE_RELATION_LABELS + customPool).forEach { preset ->
                        ChipPill(
                            text = preset,
                            selected = label.trim() == preset,
                        ) {
                            label = preset
                            if (preset in setOf("师徒", "主仆")) directed = true
                            else if (preset in setOf("CP", "亲友", "搭档", "亲属", "敌对")) directed = false
                        }
                    }
                }

                Text("方向", style = T.label, color = OnMid)
                AppSpringSegmentBar(
                    labels = listOf("双向对称", "单向箭头"),
                    selectedIndex = if (directed) 1 else 0,
                    onSelect = { idx ->
                        directed = idx == 1
                        if (!directed) reversed = false
                    },
                    height = 38.dp,
                )
                if (directed && fromId.isNotBlank() && toId.isNotBlank() && editing == null) {
                    val fName = tax.roleName(if (reversed) toId else fromId) ?: "A"
                    val tName = tax.roleName(if (reversed) fromId else toId) ?: "B"
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(CHigh)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("$fName → $tName", style = T.label, color = Paper, modifier = Modifier.weight(1f))
                        Text(
                            "互换方向",
                            style = T.micro,
                            color = Accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(AccentC)
                                .clickable { reversed = !reversed }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }

                Text("连线样式", style = T.label, color = OnMid)
                AppSpringSegmentBar(
                    labels = lineStyleLabels,
                    selectedIndex = lineStyleValues.indexOf(lineStyle).coerceAtLeast(0),
                    onSelect = { lineStyle = lineStyleValues[it] },
                    height = 38.dp,
                )

                Text("备注（选填）", style = T.label, color = OnMid)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Ink)
                        .border(0.8.dp, Outline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (note.isEmpty()) Text("例如：第三章相识、同宿舍", style = T.bodySm, color = Muted)
                    BasicTextField(
                        value = note,
                        onValueChange = { note = it.take(60) },
                        singleLine = true,
                        textStyle = T.bodySm.copy(color = Paper),
                        cursorBrush = SolidColor(Accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CHigh)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("取消", style = T.label, color = OnMid)
                }
                PrimaryButton(
                    text = "保存",
                    enabled = canSave,
                    onClick = {
                        val actualFrom = if (directed && reversed) toId else fromId
                        val actualTo = if (directed && reversed) fromId else toId
                        onConfirm(actualFrom, actualTo, label.trim(), directed, note.trim(), lineStyle)
                    },
                    modifier = Modifier.weight(1.4f).height(42.dp),
                )
            }
        },
        dismissButton = {},
    )
}

/** 角色页 / 关系网点击某位关联角色后的合并操作框：列出两人间全部关系 + 直达同框稿 / 角色页。 */
@Composable
fun RoleRelationInspectDialog(
    currentRole: Role,
    otherRole: Role,
    relations: List<RoleRelation>,
    coCount: Int,
    tax: Taxonomy,
    canEdit: Boolean,
    onDismiss: () -> Unit,
    onOpenOther: () -> Unit,
    onOpenCoArts: () -> Unit,
    onAddMore: () -> Unit,
    onEdit: (RoleRelation) -> Unit,
    onDelete: (RoleRelation) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(22.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val av = tax.portrait(otherRole)
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(AccentC),
                    contentAlignment = Alignment.Center,
                ) {
                    if (av != null) {
                        AsyncImage(
                            model = av,
                            contentDescription = otherRole.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(otherRole.name.take(1), style = T.bodySm, color = Accent)
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(otherRole.name, style = T.titleSm, color = Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${relations.size} 条关系 · 同框 $coCount 件",
                        style = T.micro,
                        color = Muted,
                    )
                }
                if (canEdit) {
                    Text(
                        "＋补充",
                        style = T.micro,
                        color = Accent,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(AccentC)
                            .clickable(onClick = onAddMore)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                relations.forEach { rel ->
                    val dirDesc = when {
                        !rel.directed -> "${currentRole.name} ↔ ${otherRole.name}"
                        rel.fromId == currentRole.id -> "${currentRole.name} → ${otherRole.name}"
                        else -> "${otherRole.name} → ${currentRole.name}"
                    }
                    val styleBadge = when (rel.lineStyle) {
                        "dashed" -> "虚线"
                        "double" -> "双线"
                        else -> null
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(CHigh)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                rel.label,
                                style = T.label,
                                color = Accent,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(AccentC)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                            if (styleBadge != null) {
                                Spacer(Modifier.width(6.dp))
                                Text(styleBadge, style = T.micro, color = Muted)
                            }
                            Spacer(Modifier.weight(1f))
                            if (canEdit) {
                                Text(
                                    "编辑",
                                    style = T.label,
                                    color = OnMid,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onEdit(rel) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                                Text(
                                    "删除",
                                    style = T.label,
                                    color = Warn,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onDelete(rel) }
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                )
                            }
                        }
                        Text(dirDesc, style = T.micro, color = Muted)
                        if (rel.note.isNotBlank()) {
                            Text(rel.note, style = T.bodySm, color = OnMid)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CHigh)
                        .clickable(onClick = onOpenOther),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("角色页", style = T.label, color = Paper, fontWeight = FontWeight.Medium)
                }
                PrimaryButton(
                    text = if (coCount > 0) "看同框稿 ($coCount)" else "暂无同框稿",
                    enabled = coCount > 0,
                    onClick = onOpenCoArts,
                    modifier = Modifier.weight(1.4f).height(42.dp),
                )
            }
        },
        dismissButton = {},
    )
}

/**
 * 正式全屏「角色关系网」二级页：
 * - 图谱视图：Canvas 交互画布（力导向初排 + 单指拖节点/拖画布 + 双指缩放 + 点击节点高亮一度关系 + 同框权重线宽）
 * - 列表视图：清晰罗列全部正式关系与可选「同框自动发现」虚线推荐（一键转正）
 * - 顶部支持按世界观与关系标签过滤，点击任意关系可一键查看两人同框稿或进入角色页。
 */
@OptIn(ExperimentalLayoutApi::class)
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
    onChanged: () -> Unit,
    onOpenRole: (String) -> Unit,
    onFilterCoRoles: (Set<String>, KindFilter) -> Unit,
) {
    BackHandler { onClose() }
    val ctx = LocalContext.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val density = LocalDensity.current
    val portraits = LocalPortraits.current

    var viewMode by remember { mutableIntStateOf(0) } // 0 = 图谱，1 = 列表
    // 默认排除附属角色；附属角色拥有自己独立的关系网（从附属角色页进入时自动切入附属关系网）
    var petOnly by remember(initialFocusRoleId) {
        mutableStateOf(initialFocusRoleId?.let { id -> tax.roles.firstOrNull { it.id == id }?.pet } ?: false)
    }
    var worldFilter by remember(initialWorldId) { mutableStateOf(initialWorldId) }
    var labelFilter by remember { mutableStateOf<String?>(null) }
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
    var layer by remember { mutableStateOf<GraphLayer?>(null) }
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

    val formalEdges = remember(tax.relations, worldRoleIds, petOnly, labelFilter, focusRoleId) {
        val fid = focusRoleId
        tax.relations.filter { rel ->
            rel.fromId in worldRoleIds && rel.toId in worldRoleIds &&
                edgeMatchesNet(rel.fromId, rel.toId) &&
                (labelFilter == null || rel.label == labelFilter) &&
                (fid == null || rel.fromId == fid || rel.toId == fid)
        }
    }
    val existingPairs = remember(tax.relations) {
        tax.relations.mapTo(HashSet()) { pairKey(it.fromId, it.toId) }
    }
    val inferredPairs = remember(coCounts, worldRoleIds, petOnly, existingPairs, showInferred, focusRoleId) {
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
    val allLabels = remember(tax.relations, worldRoleIds, petOnly) {
        tax.relations
            .filter { it.fromId in worldRoleIds && it.toId in worldRoleIds && edgeMatchesNet(it.fromId, it.toId) }
            .groupingBy { it.label }.eachCount()
            .entries.sortedByDescending { it.value }
            .map { it.key to it.value }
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

    // 节点坐标表（按 density 换算真实 dp，确保高分屏头像之间留足舒适间距）
    val nodePos = remember { mutableStateMapOf<String, Offset>() }
    val dpScale = density.density
    LaunchedEffect(graphRoles, formalEdges, inferredPairs, focusRoleId) {
        val n = graphRoles.size
        if (n == 0) return@LaunchedEffect
        // 聚焦单角色时：把中心角色固定在 (0, 0)，邻居均匀排在 145dp 外圈，视觉最舒展
        val fid = focusRoleId
        if (fid != null && graphRoles.any { it.id == fid }) {
            val others = graphRoles.filter { it.id != fid }
            val ringR = max(145f, others.size * 30f).coerceAtMost(240f) * dpScale
            nodePos[fid] = Offset.Zero
            others.forEachIndexed { idx, r ->
                val angle = (2.0 * PI * idx / max(1, others.size)) - PI / 2.0
                nodePos[r.id] = Offset((ringR * cos(angle)).toFloat(), (ringR * sin(angle)).toFloat())
            }
            return@LaunchedEffect
        }
        val radius = max(135f, n * 34f).coerceAtMost(320f) * dpScale
        graphRoles.forEachIndexed { idx, r ->
            if (r.id !in nodePos) {
                val angle = (2.0 * PI * idx / n) - PI / 2.0
                nodePos[r.id] = Offset((radius * cos(angle)).toFloat(), (radius * sin(angle)).toFloat())
            }
        }
        // 按 dp 缩放的力导向排布（44 轮），保证头像间理想距离 ~155dp
        val ids = graphRoles.map { it.id }
        val pos = ids.associateWith { nodePos[it] ?: Offset.Zero }.toMutableMap()
        val edges = formalEdges.map { it.fromId to it.toId } + inferredPairs.map { it.first to it.second }
        val idealDist = 155f * dpScale
        val repK = 42000f * dpScale * dpScale
        val maxStep = 26f * dpScale
        repeat(44) {
            val disp = ids.associateWith { Offset.Zero }.toMutableMap()
            for (i in ids.indices) {
                for (j in i + 1 until ids.size) {
                    val u = ids[i]
                    val v = ids[j]
                    val d = pos.getValue(u) - pos.getValue(v)
                    val dist = max(18f * dpScale, hypot(d.x, d.y))
                    val rep = repK / (dist * dist)
                    val f = Offset(d.x / dist * rep, d.y / dist * rep)
                    disp[u] = disp.getValue(u) + f
                    disp[v] = disp.getValue(v) - f
                }
            }
            edges.forEach { (u, v) ->
                val pu = pos[u] ?: return@forEach
                val pv = pos[v] ?: return@forEach
                val d = pu - pv
                val dist = max(1f, hypot(d.x, d.y))
                val attr = (dist - idealDist) * 0.055f
                val f = Offset(d.x / dist * attr, d.y / dist * attr)
                disp[u] = disp.getValue(u) - f
                disp[v] = disp.getValue(v) + f
            }
            ids.forEach { id ->
                val p = pos.getValue(id)
                val pull = Offset(-p.x * 0.012f, -p.y * 0.012f)
                val step = disp.getValue(id) + pull
                val mag = hypot(step.x, step.y)
                val clamped = if (mag > maxStep) Offset(step.x / mag * maxStep, step.y / mag * maxStep) else step
                pos[id] = p + clamped
            }
        }
        pos.forEach { (k, v) -> nodePos[k] = v }
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        // 顶栏
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(GI.Back, onClick = onClose, background = Color.Transparent)
            Spacer(Modifier.width(Space.xs))
            Column(Modifier.weight(1f)) {
                Text(if (petOnly) "${petLabel}关系网" else "角色关系网", style = T.titleSm, color = Paper)
                Text(
                    "${graphRoles.size} 位已关联 · ${formalEdges.size} 条关系",
                    style = T.micro,
                    color = Muted,
                )
            }
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(CardBg)
                    .border(0.8.dp, OutlineSoft, RoundedCornerShape(50))
                    .padding(2.dp),
            ) {
                listOf("图谱", "列表").forEachIndexed { idx, txt ->
                    Text(
                        txt,
                        style = T.micro,
                        color = if (viewMode == idx) Accent else Muted,
                        fontWeight = if (viewMode == idx) FontWeight.Medium else FontWeight.Normal,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (viewMode == idx) AccentC else Color.Transparent)
                            .clickable { viewMode = idx }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            if (root != null && tax.roles.size >= 2) {
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AccentC)
                        .border(1.dp, AccentC2, RoundedCornerShape(50))
                        .clickable { layer = GraphLayer.Add(selectedRoleId, null) }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                ) {
                    Text("＋关系", style = T.micro, color = Accent, fontWeight = FontWeight.Medium)
                }
            }
        }

        // 附属角色独立关系网切换 + 聚焦 + 同框线索 + 统计口径 + 世界观筛选条
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (focusRoleId != null && focusRoleName != null) {
                item {
                    ChipPill("只看 $focusRoleName ×", selected = true) {
                        focusRoleId = null
                        nodePos.clear()
                    }
                }
            }
            if (hasPetRoles) {
                item {
                    ChipPill("主角色", selected = !petOnly) {
                        if (petOnly) {
                            petOnly = false
                            focusRoleId = null
                            selectedRoleId = null
                            labelFilter = null
                            nodePos.clear()
                        }
                    }
                }
                item {
                    ChipPill(petLabel, selected = petOnly) {
                        if (!petOnly) {
                            petOnly = true
                            focusRoleId = null
                            selectedRoleId = null
                            labelFilter = null
                            nodePos.clear()
                        }
                    }
                }
            }
            item {
                ChipPill("同框线索", selected = showInferred) { showInferred = !showInferred }
            }
            item {
                ChipPill(
                    text = if (coKind == KindFilter.All) "范围：全库" else "范围：稿件",
                    selected = coKind == KindFilter.All,
                ) {
                    coKind = if (coKind == KindFilter.All) KindFilter.Artwork else KindFilter.All
                }
            }
            item {
                ChipPill("全部世界观", selected = worldFilter == null) { worldFilter = null }
            }
            items(tax.worlds, key = { it.id }) { w ->
                ChipPill(w.name, selected = worldFilter == w.id) {
                    worldFilter = if (worldFilter == w.id) null else w.id
                }
            }
        }

        if (allLabels.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item {
                    ChipPill("全部关系", selected = labelFilter == null) { labelFilter = null }
                }
                items(allLabels, key = { it.first }) { (lbl, cnt) ->
                    ChipPill("$lbl $cnt", selected = labelFilter == lbl) {
                        labelFilter = if (labelFilter == lbl) null else lbl
                    }
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        HairLine(color = OutlineSoft)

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
                    sub = "只显示已建立关系的角色头像；点右上角「＋关系」添加，或打开「同框推断」自动发现",
                )
            }
        } else if (viewMode == 0) {
            // ── 图谱画布视图 ──
            val isDark = ThemeState.palette.isDark
            val paperArgb = Paper.toArgb()
            val mutedArgb = Muted.toArgb()
            val amberArgb = Amber.toArgb()
            val cardArgb = CardBg.toArgb()
            val accentColor = Accent
            val mintColor = Mint
            val outlineColor = Outline
            val nodeRadiusPx = with(density) { 30.dp.toPx() }
            val textPaint = remember(paperArgb) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = paperArgb
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.DEFAULT_BOLD
                }
            }
            val nodeNamePaint = remember {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.DEFAULT_BOLD
                }
            }
            val edgeLabelPaint = remember(amberArgb) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = amberArgb
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.DEFAULT_BOLD
                }
            }
            val mintArgb = Mint.toArgb()
            val clueLabelPaint = remember(mintArgb) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = mintArgb
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.DEFAULT
                }
            }
            val pillPaint = remember(cardArgb) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardArgb }
            }

            Box(Modifier.fillMaxWidth().weight(1f)) {
                Canvas(
                    Modifier
                        .fillMaxSize()
                        .onSizeChanged { canvasSize = it }
                        .pointerInput(graphRoles) {
                            awaitEachGesture {
                                val firstDown = awaitFirstDown(requireUnconsumed = false)
                                val center = Offset(canvasSize.width / 2f, canvasSize.height / 2f)
                                fun screenOf(logical: Offset) = center + pan + logical * scale
                                val hitNode = graphRoles.firstOrNull { r ->
                                    val p = nodePos[r.id] ?: return@firstOrNull false
                                    hypot(
                                        firstDown.position.x - screenOf(p).x,
                                        firstDown.position.y - screenOf(p).y,
                                    ) <= nodeRadiusPx * max(1f, scale) * 1.25f
                                }
                                var draggingNodeId = hitNode?.id
                                var moved = false
                                var seenMulti = false
                                do {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.filter { it.pressed }
                                    if (pressed.size >= 2) {
                                        seenMulti = true
                                        draggingNodeId = null
                                        val z = event.calculateZoom()
                                        val dp = event.calculatePan()
                                        scale = (scale * z).coerceIn(0.45f, 2.5f)
                                        pan += dp
                                        event.changes.forEach { it.consume() }
                                    } else if (pressed.size == 1 && !seenMulti) {
                                        val c = pressed.first()
                                        val delta = c.position - c.previousPosition
                                        if (hypot(delta.x, delta.y) > 2f) moved = true
                                        if (moved) {
                                            if (draggingNodeId != null) {
                                                val cur = nodePos[draggingNodeId] ?: Offset.Zero
                                                nodePos[draggingNodeId] = cur + Offset(delta.x / scale, delta.y / scale)
                                            } else {
                                                pan += delta
                                            }
                                            c.consume()
                                        }
                                    }
                                } while (event.changes.any { it.pressed })

                                if (!moved && !seenMulti) {
                                    selectedRoleId = hitNode?.id
                                }
                            }
                        },
                ) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    fun toScreen(logical: Offset) = center + pan + logical * scale
                    val selId = selectedRoleId
                    val activeNeighbors = if (selId == null) null else buildSet<String> {
                        add(selId)
                        formalEdges.forEach {
                            if (it.fromId == selId) add(it.toId)
                            if (it.toId == selId) add(it.fromId)
                        }
                        inferredPairs.forEach {
                            if (it.first == selId) add(it.second)
                            if (it.second == selId) add(it.first)
                        }
                    }

                    // 1) 同框推断线索（细点虚线 + 选中节点时在中点标明「同框 N」，与手工正式关系视觉区隔）
                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(5f * density.density, 6f * density.density), 0f)
                    inferredPairs.forEach { (u, v, cnt) ->
                        val pu = nodePos[u]?.let(::toScreen) ?: return@forEach
                        val pv = nodePos[v]?.let(::toScreen) ?: return@forEach
                        val focus = selId == null || u == selId || v == selId
                        drawLine(
                            color = mintColor.copy(alpha = if (focus) 0.58f else 0.14f),
                            start = pu,
                            end = pv,
                            strokeWidth = 1.6f * density.density,
                            pathEffect = dashEffect,
                        )
                        if (selId != null && focus) {
                            val mid = Offset((pu.x + pv.x) / 2f, (pu.y + pv.y) / 2f)
                            val clueTxt = "同框 $cnt"
                            clueLabelPaint.textSize = 10f * density.density
                            val tw = clueLabelPaint.measureText(clueTxt)
                            val padX = 6f * density.density
                            val padY = 3.5f * density.density
                            drawContext.canvas.nativeCanvas.drawRoundRect(
                                mid.x - tw / 2f - padX,
                                mid.y - clueLabelPaint.textSize / 2f - padY,
                                mid.x + tw / 2f + padX,
                                mid.y + clueLabelPaint.textSize / 2f + padY,
                                10f,
                                10f,
                                pillPaint,
                            )
                            drawContext.canvas.nativeCanvas.drawText(
                                clueTxt,
                                mid.x,
                                mid.y + clueLabelPaint.textSize * 0.35f,
                                clueLabelPaint,
                            )
                        }
                    }

                    // 2) 正式关系连线（固定统一线宽 + 支持实线 / 虚线 / 双线 + 精准实心三角箭头 + 琥珀色标签胶囊）
                    val edgeGroups = formalEdges.groupBy { pairKey(it.fromId, it.toId) }
                    val edgeDash = PathEffect.dashPathEffect(floatArrayOf(10f * density.density, 7f * density.density), 0f)
                    val baseStrokeW = 2f * density.density
                    val doubleHalfGap = 2.4f * density.density
                    val curNodeRad = nodeRadiusPx * scale.coerceIn(0.75f, 1.35f)
                    edgeGroups.forEach { (pk, group) ->
                        val pMin = nodePos[pk.first]?.let(::toScreen) ?: return@forEach
                        val pMax = nodePos[pk.second]?.let(::toScreen) ?: return@forEach
                        val cdx = pMax.x - pMin.x
                        val cdy = pMax.y - pMin.y
                        val cDist = max(1f, hypot(cdx, cdy))
                        // 统一法向量基准：确保同对的 A→B 和 B→A 总是向相反两侧张开，绝不重叠
                        val normal = Offset(-cdy / cDist, cdx / cDist)

                        group.forEachIndexed { idx, rel ->
                            val pu = nodePos[rel.fromId]?.let(::toScreen) ?: return@forEachIndexed
                            val pv = nodePos[rel.toId]?.let(::toScreen) ?: return@forEachIndexed
                            val focus = selId == null || rel.fromId == selId || rel.toId == selId
                            val lineColor = accentColor.copy(alpha = if (focus) 0.88f else 0.16f)

                            val mid = Offset((pu.x + pv.x) / 2f, (pu.y + pv.y) / 2f)
                            val bend = if (group.size == 1) 0f else {
                                val slot = idx - (group.size - 1) / 2f
                                slot * 62f * density.density
                            }
                            val ctrl = mid + Offset(normal.x * bend, normal.y * bend)

                            // 按样式绘制：实线 / 虚线 / 双线（参考故事织机，取消按同框数动态变粗）
                            when (rel.lineStyle) {
                                "double" -> {
                                    val strokeW = 1.5f * density.density
                                    for (sign in listOf(-1f, 1f)) {
                                        val off = Offset(normal.x * doubleHalfGap * sign, normal.y * doubleHalfGap * sign)
                                        val p2 = Path().apply {
                                            moveTo(pu.x + off.x, pu.y + off.y)
                                            quadraticTo(ctrl.x + off.x, ctrl.y + off.y, pv.x + off.x, pv.y + off.y)
                                        }
                                        drawPath(p2, color = lineColor, style = Stroke(width = strokeW))
                                    }
                                }
                                "dashed" -> {
                                    val path = Path().apply {
                                        moveTo(pu.x, pu.y)
                                        quadraticTo(ctrl.x, ctrl.y, pv.x, pv.y)
                                    }
                                    drawPath(path, color = lineColor, style = Stroke(width = baseStrokeW, pathEffect = edgeDash))
                                }
                                else -> {
                                    val path = Path().apply {
                                        moveTo(pu.x, pu.y)
                                        quadraticTo(ctrl.x, ctrl.y, pv.x, pv.y)
                                    }
                                    drawPath(path, color = lineColor, style = Stroke(width = baseStrokeW))
                                }
                            }

                            // 精准实心三角箭头：沿二次贝塞尔曲线精确贴在目标头像外环边缘，1x 下即清晰可见
                            if (rel.directed) {
                                val segLen = hypot(pv.x - ctrl.x, pv.y - ctrl.y) + hypot(ctrl.x - pu.x, ctrl.y - pu.y)
                                val tTip = (1f - (curNodeRad + 3.5f * density.density) / max(1f, segLen)).coerceIn(0.55f, 0.92f)
                                val u = 1f - tTip
                                val tip = Offset(
                                    u * u * pu.x + 2f * u * tTip * ctrl.x + tTip * tTip * pv.x,
                                    u * u * pu.y + 2f * u * tTip * ctrl.y + tTip * tTip * pv.y,
                                )
                                val tanX = 2f * u * (ctrl.x - pu.x) + 2f * tTip * (pv.x - ctrl.x)
                                val tanY = 2f * u * (ctrl.y - pu.y) + 2f * tTip * (pv.y - ctrl.y)
                                val angle = atan2(tanY.toDouble(), tanX.toDouble())
                                val arrowLen = 11.5f * density.density
                                val arrowHalfW = 5.5f * density.density
                                val backX = tip.x - (arrowLen * cos(angle)).toFloat()
                                val backY = tip.y - (arrowLen * sin(angle)).toFloat()
                                val perpX = (-sin(angle) * arrowHalfW).toFloat()
                                val perpY = (cos(angle) * arrowHalfW).toFloat()
                                val tri = Path().apply {
                                    moveTo(tip.x, tip.y)
                                    lineTo(backX + perpX, backY + perpY)
                                    lineTo(backX - perpX, backY - perpY)
                                    close()
                                }
                                drawPath(tri, color = lineColor)
                            }

                            if (focus) {
                                val labelPos = Offset(
                                    0.25f * pu.x + 0.5f * ctrl.x + 0.25f * pv.x,
                                    0.25f * pu.y + 0.5f * ctrl.y + 0.25f * pv.y,
                                )
                                edgeLabelPaint.textSize = 11f * density.density
                                val tw = edgeLabelPaint.measureText(rel.label)
                                val padX = 7f * density.density
                                val padY = 4f * density.density
                                drawContext.canvas.nativeCanvas.drawRoundRect(
                                    labelPos.x - tw / 2f - padX,
                                    labelPos.y - edgeLabelPaint.textSize / 2f - padY,
                                    labelPos.x + tw / 2f + padX,
                                    labelPos.y + edgeLabelPaint.textSize / 2f + padY,
                                    12f,
                                    12f,
                                    pillPaint,
                                )
                                drawContext.canvas.nativeCanvas.drawText(
                                    rel.label,
                                    labelPos.x,
                                    labelPos.y + edgeLabelPaint.textSize * 0.35f,
                                    edgeLabelPaint,
                                )
                            }
                        }
                    }

                    // 3) 角色节点（圆形头像 + 底部暗色渐变遮罩 + 头像内底部角色名 + 世界观色环）
                    graphRoles.forEach { r ->
                        val p = nodePos[r.id]?.let(::toScreen) ?: return@forEach
                        val focused = activeNeighbors == null || r.id in activeNeighbors
                        val isSel = r.id == selId
                        val ringColor = (r.worldId?.let { worldColorMap[it] } ?: outlineColor)
                            .copy(alpha = if (focused) 1f else 0.22f)
                        val rad = curNodeRad
                        val bmp = avatarBitmaps[r.id]
                        val circlePath = Path().apply {
                            addOval(Rect(p.x - rad, p.y - rad, p.x + rad, p.y + rad))
                        }
                        clipPath(circlePath) {
                            drawCircle(
                                color = (if (isDark) Color(0xFF222228) else Color(0xFFF6F1E9)).copy(alpha = if (focused) 1f else 0.35f),
                                radius = rad,
                                center = p,
                            )
                            if (bmp != null) {
                                val d = (rad * 2f).roundToInt().coerceAtLeast(1)
                                drawImage(
                                    image = bmp,
                                    dstOffset = IntOffset((p.x - rad).roundToInt(), (p.y - rad).roundToInt()),
                                    dstSize = IntSize(d, d),
                                    alpha = if (focused) 1f else 0.28f,
                                )
                            } else {
                                textPaint.alpha = if (focused) 255 else 70
                                textPaint.textSize = 14f * density.density * scale.coerceIn(0.8f, 1.2f)
                                drawContext.canvas.nativeCanvas.drawText(
                                    r.name.take(2),
                                    p.x,
                                    p.y,
                                    textPaint,
                                )
                            }
                            // 头像底部暗色渐变 + 角色名字（放在圆内底部，不与连线/箭头打架）
                            val gradTop = p.y - rad * 0.05f
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color.Black.copy(alpha = if (focused) 0.78f else 0.25f),
                                    ),
                                    startY = gradTop,
                                    endY = p.y + rad,
                                ),
                                topLeft = Offset(p.x - rad, gradTop),
                                size = Size(rad * 2f, rad * 1.05f),
                            )
                            nodeNamePaint.alpha = if (focused) 250 else 80
                            nodeNamePaint.textSize = (9.5f * density.density * scale.coerceIn(0.85f, 1.15f))
                            val shortName = if (r.name.length > 5) r.name.take(4) + "…" else r.name
                            drawContext.canvas.nativeCanvas.drawText(
                                shortName,
                                p.x,
                                p.y + rad * 0.72f,
                                nodeNamePaint,
                            )
                        }
                        drawCircle(
                            color = ringColor,
                            radius = rad,
                            center = p,
                            style = Stroke(width = (if (isSel) 3.5f else 2.2f) * density.density),
                        )
                    }
                }

                // 选中节点时的底部详情浮卡
                val selRole = selectedRoleId?.let { id -> graphRoles.firstOrNull { it.id == id } }
                if (selRole != null) {
                    val myRels = formalEdges.filter { it.fromId == selRole.id || it.toId == selRole.id }
                    val myGroupedPeers = remember(myRels, selRole.id, roleById) {
                        val map = LinkedHashMap<String, MutableList<RoleRelation>>()
                        myRels.forEach { rel ->
                            val otherId = if (rel.fromId == selRole.id) rel.toId else rel.fromId
                            map.getOrPut(otherId) { ArrayList() }.add(rel)
                        }
                        map.entries.mapNotNull { (oid, list) -> roleById[oid]?.let { it to list } }
                    }
                    val myInferred = inferredPairs.filter { it.first == selRole.id || it.second == selRole.id }
                    val isFocused = focusRoleId == selRole.id
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp + navBottom)
                            .clip(RoundedCornerShape(16.dp))
                            .background(CardBg)
                            .border(1.dp, Outline, RoundedCornerShape(16.dp))
                            .padding(14.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val av = tax.portrait(selRole)
                            Box(
                                Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(AccentC),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (av != null) {
                                    AsyncImage(
                                        model = av,
                                        contentDescription = selRole.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Text(selRole.name.take(1), style = T.bodySm, color = Accent)
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(selRole.name, style = T.body, color = Paper, fontWeight = FontWeight.SemiBold)
                                Text(
                                    buildString {
                                        append(tax.worldName(selRole.worldId) ?: "未归入世界观")
                                        append(" · ${myRels.size} 条关系")
                                        if (myInferred.isNotEmpty()) append(" · ${myInferred.size} 条线索")
                                    },
                                    style = T.micro,
                                    color = Muted,
                                )
                            }
                            Text(
                                if (isFocused) "全网" else "聚焦",
                                style = T.micro,
                                color = if (isFocused) Paper else OnMid,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(CHigh)
                                    .border(0.8.dp, Outline, RoundedCornerShape(50))
                                    .clickable {
                                        focusRoleId = if (isFocused) null else selRole.id
                                        nodePos.clear()
                                        pan = Offset.Zero
                                        scale = 1f
                                    }
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "角色页 ›",
                                style = T.micro,
                                color = Accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(AccentC)
                                    .clickable { onOpenRole(selRole.id) }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        if (myGroupedPeers.isNotEmpty() || myInferred.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(myGroupedPeers, key = { "peer_${it.first.id}" }) { (other, rels) ->
                                    val co = coCounts[pairKey(selRole.id, other.id)] ?: 0
                                    val labelSummary = rels.map { it.label }.distinct().joinToString("/")
                                    Row(
                                        Modifier
                                            .heightIn(min = 40.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(CHigh)
                                            .border(0.8.dp, Outline, RoundedCornerShape(12.dp))
                                            .clickable { layer = GraphLayer.Inspect(selRole, other) }
                                            .padding(horizontal = 13.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(labelSummary, style = T.label, color = Accent, fontWeight = FontWeight.SemiBold)
                                        Text(" · ${other.name}", style = T.label, color = Paper)
                                        if (co > 0) Text(" ($co)", style = T.micro, color = Muted)
                                    }
                                }
                                items(myInferred, key = { "inf_${it.first}_${it.second}" }) { (a, b, cnt) ->
                                    val otherId = if (a == selRole.id) b else a
                                    val otherRole = roleById[otherId]
                                    val otherName = otherRole?.name ?: tax.roleName(otherId) ?: "未知"
                                    Row(
                                        Modifier
                                            .heightIn(min = 40.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MintC)
                                            .border(0.8.dp, Mint.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            Modifier
                                                .heightIn(min = 40.dp)
                                                .clickable {
                                                    if (otherRole != null) {
                                                        previewFullArt = null
                                                        layer = GraphLayer.CoArts(selRole, otherRole)
                                                    } else {
                                                        onFilterCoRoles(setOf(selRole.id, otherId), coKind)
                                                    }
                                                }
                                                .padding(start = 13.dp, end = if (root != null) 10.dp else 13.dp, top = 8.dp, bottom = 8.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text("线索 $cnt · $otherName", style = T.label, color = Mint)
                                        }
                                        if (root != null) {
                                            Box(Modifier.width(1.dp).height(18.dp).background(Mint.copy(alpha = 0.3f)))
                                            Box(
                                                Modifier
                                                    .size(width = 40.dp, height = 40.dp)
                                                    .clickable { layer = GraphLayer.Add(selRole.id, otherId) },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text("＋", style = T.bodySm, color = Mint, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // ── 列表视图 ──
            if (formalEdges.isEmpty() && inferredPairs.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    EmptyState(
                        title = "还没有角色关系",
                        sub = "点右上角「＋关系」建立人物关系，或打开「同框推断」发现常一起出镜的角色",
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
                    items(formalEdges, key = { it.id }) { rel ->
                        val rA = tax.roles.firstOrNull { it.id == rel.fromId } ?: return@items
                        val rB = tax.roles.firstOrNull { it.id == rel.toId } ?: return@items
                        val co = coCounts[pairKey(rA.id, rB.id)] ?: 0
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(CardBg)
                                .border(0.8.dp, OutlineSoft, RoundedCornerShape(14.dp))
                                .clickable { layer = GraphLayer.Inspect(rA, rB) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(rA.name, style = T.bodySm, color = Paper, fontWeight = FontWeight.Medium)
                                    Text(
                                        if (rel.directed) "  →  " else "  ↔  ",
                                        style = T.micro,
                                        color = Muted,
                                    )
                                    Text(rB.name, style = T.bodySm, color = Paper, fontWeight = FontWeight.Medium)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        rel.label,
                                        style = T.micro,
                                        color = Accent,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(AccentC)
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                                if (rel.note.isNotBlank()) {
                                    Spacer(Modifier.height(3.dp))
                                    Text(rel.note, style = T.micro, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (co > 0) {
                                Text(
                                    "同框 $co ›",
                                    style = T.micro,
                                    color = OnMid,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(CHigh)
                                        .border(0.8.dp, Outline, RoundedCornerShape(50))
                                        .clickable {
                                            previewFullArt = null
                                            layer = GraphLayer.CoArts(rA, rB)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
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
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(CardBg)
                                    .border(0.8.dp, Mint.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "${rA.name}  &  ${rB.name}",
                                    style = T.bodySm,
                                    color = Paper,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "同框 $cnt ›",
                                    style = T.micro,
                                    color = OnMid,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(CHigh)
                                        .clickable {
                                            previewFullArt = null
                                            layer = GraphLayer.CoArts(rA, rB)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                                if (root != null) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "建关系",
                                        style = T.micro,
                                        color = Mint,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(MintC)
                                            .clickable { layer = GraphLayer.Add(a, b) }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    when (val active = layer) {
        is GraphLayer.Inspect -> {
            val cur = active.current
            val other = active.other
            val pairRels = remember(tax.relations, cur.id, other.id) {
                tax.relationsOf(cur.id).filter { it.fromId == other.id || it.toId == other.id }
            }
            val co = coCounts[pairKey(cur.id, other.id)] ?: 0
            RoleRelationInspectDialog(
                currentRole = cur,
                otherRole = other,
                relations = pairRels,
                coCount = co,
                tax = tax,
                canEdit = root != null,
                onDismiss = { layer = null },
                onOpenOther = {
                    layer = null
                    onOpenRole(other.id)
                },
                onOpenCoArts = {
                    previewFullArt = null
                    layer = GraphLayer.CoArts(cur, other)
                },
                onAddMore = { layer = GraphLayer.Add(cur.id, other.id) },
                onEdit = { rel -> layer = GraphLayer.Edit(rel) },
                onDelete = { rel ->
                    if (tax.deleteRelation(rel.id)) {
                        toast(ctx, "已删除关系")
                        if (pairRels.size <= 1) layer = null
                        onChanged()
                    } else {
                        toast(ctx, "删除失败")
                    }
                },
            )
        }

        is GraphLayer.CoArts -> {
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
                            Text(
                                "＋建关系",
                                style = T.micro,
                                color = Mint,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(MintC)
                                    .clickable {
                                        previewFullArt = null
                                        layer = GraphLayer.Add(rA.id, rB.id)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            "去图库 ›",
                            style = T.micro,
                            color = Accent,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(AccentC)
                                .clickable {
                                    previewFullArt = null
                                    layer = null
                                    onFilterCoRoles(setOf(rA.id, rB.id), coKind)
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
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

        is GraphLayer.Add -> {
            RoleRelationEditDialog(
                tax = tax,
                fixedFromId = active.fromId,
                initialTargetId = active.toId,
                rolePool = scopedRoles,
                onDismiss = { layer = null },
                onConfirm = { fId, tId, lbl, dir, nt, style ->
                    layer = null
                    if (tax.addRelation(fId, tId, lbl, dir, nt, style) != null) {
                        toast(ctx, "已添加关系：$lbl")
                        onChanged()
                    } else {
                        toast(ctx, "添加失败，检查库目录是否可写")
                    }
                },
            )
        }

        is GraphLayer.Edit -> {
            val rel = active.relation
            RoleRelationEditDialog(
                tax = tax,
                editing = rel,
                onDelete = {
                    layer = null
                    if (tax.deleteRelation(rel.id)) {
                        toast(ctx, "已删除关系")
                        onChanged()
                    } else {
                        toast(ctx, "删除失败")
                    }
                },
                onDismiss = { layer = null },
                onConfirm = { fId, tId, lbl, dir, nt, style ->
                    layer = null
                    if (tax.updateRelation(rel.id, lbl, dir, nt, style, fId, tId)) {
                        toast(ctx, "已更新关系")
                        onChanged()
                    } else {
                        toast(ctx, "更新失败")
                    }
                },
            )
        }

        null -> Unit
    }
}
