package com.yejing.artvault

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.RoundIconButton
import kotlin.math.roundToInt

@Composable
internal fun GraphTitle(
    petLabel: String, petOnly: Boolean, hasPets: Boolean, focusName: String?,
    roles: Int, pairs: Int, viewMode: Int, onClose: () -> Unit,
    onScope: (Boolean) -> Unit, onClearFocus: () -> Unit, onMode: (Int) -> Unit, onAdd: (() -> Unit)?,
) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIconButton(GI.Back, onClick = onClose, background = Color.Transparent, size = 46.dp)
        Box(Modifier.weight(1f)) {
            val canOpen = hasPets || focusName != null
            Column(
                Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = canOpen) { open = true }.padding(horizontal = 3.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (petOnly) "${petLabel}关系网" else "角色关系网", style = T.titleSm, color = Paper,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    if (canOpen) GIcon(GI.ChevronDown, OnMid, size = 17.dp)
                }
                Text(
                    if (focusName == null) "$roles 位角色 · $pairs 对关系" else "聚焦 $focusName · $pairs 对关系",
                    style = T.label, color = if (focusName == null) Muted else Accent,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            RoleMenu(
                onDismiss = { open = false },
                options = if (open) buildList {
                    if (focusName != null) add(RoleOption("退出聚焦", onClick = onClearFocus))
                    if (hasPets) {
                        add(RoleOption("主角色关系网", selected = !petOnly) { onScope(false) })
                        add(RoleOption("${petLabel}关系网", selected = petOnly) { onScope(true) })
                    }
                } else emptyList(),
                expanded = open,
            )
        }
        Row(Modifier.selectableGroup()) {
            listOf("图谱", "列表").forEachIndexed { index, title ->
                val active = index == viewMode
                val progress by rememberAppFloatAsState(if (active) 1f else 0f)
                Box(
                    Modifier.width(49.dp).heightIn(min = 46.dp).clip(RoundedCornerShape(8.dp))
                        .selectable(active, role = SemanticRole.Tab) { onMode(index) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(title, style = T.bodySm, color = if (active) Accent else OnMid)
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)
                        .width(18.dp * progress.coerceIn(0f, 1.1f)).height(2.dp).background(Accent))
                }
            }
        }
        if (onAdd != null) {
            GraphDivider()
            RoundIconButton(
                GI.Plus, onClick = onAdd, tint = Accent, background = Color.Transparent, size = 46.dp,
                iconSize = 21.dp, modifier = Modifier.semantics { contentDescription = "添加关系" },
            )
        }
    }
}

@Composable
internal fun GraphDivider() {
    Box(Modifier.width(0.8.dp).height(16.dp).background(Outline))
}

@Composable
internal fun GraphFilters(
    worlds: List<World>, worldId: String?, facets: List<Pair<RelationFacet, Int>>,
    filter: RelationFacet?, clues: Boolean, kind: KindFilter,
    onWorld: (String?) -> Unit, onFilter: (RelationFacet?) -> Unit,
    onClues: (Boolean) -> Unit, onKind: (KindFilter) -> Unit,
) {
    val world = worlds.firstOrNull { it.id == worldId }
    val label = filter?.let { it.label ?: RelationKind.Thought.title } ?: "全部关系"
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoleSelector(world?.name ?: "全部世界观", Modifier.weight(1f), active = world != null,
            enabled = worlds.isNotEmpty(), description = world?.let { "世界观，${it.name}" } ?: "全部世界观") {
            listOf(RoleOption("全部世界观", selected = world == null) { onWorld(null) }) +
                worlds.map { w -> RoleOption(w.name, selected = w.id == worldId) { onWorld(w.id) } }
        }
        GraphDivider()
        RoleSelector(label, Modifier.weight(1f), active = filter != null, enabled = facets.isNotEmpty(),
            description = "关系筛选，$label", width = 222.dp) {
            listOf(RoleOption("全部关系", selected = filter == null) { onFilter(null) }) +
                facets.map { (facet, count) ->
                    RoleOption(facet.label ?: RelationKind.Thought.title, selected = filter == facet,
                        detail = "$count 对") { onFilter(facet) }
                }
        }
        GraphDivider()
        val scope = if (kind == KindFilter.All) "全库" else "稿件"
        RoleSelector(if (clues) "线索 · $scope" else "同框设置", Modifier.weight(1f),
            active = clues || kind == KindFilter.All, description = "同框线索，统计范围 $scope") {
            listOf(
                RoleOption("显示同框线索", selected = clues) { onClues(!clues) },
                RoleOption("仅稿件", selected = kind == KindFilter.Artwork, section = "同框统计范围") { onKind(KindFilter.Artwork) },
                RoleOption("全库", selected = kind == KindFilter.All) { onKind(KindFilter.All) },
            )
        }
    }
    HairLine(color = OutlineSoft)
}

/** 首行直达角色页、切换聚焦，下面按三行预留空间，长列表可纵向滚动。 */
@Composable
internal fun GraphSelection(
    modifier: Modifier,
    tax: Taxonomy,
    role: Role,
    peers: List<Pair<Role, RoleConnection>>,
    clues: List<Pair<Role, Int>>,
    coCounts: Map<Pair<String, String>, Int>,
    focused: Boolean,
    canEdit: Boolean,
    onOpenRole: () -> Unit,
    onFocus: () -> Unit,
    onClose: () -> Unit,
    onLayer: (RoleOverlay) -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val rowHeight = RoleCardRows.defaultDp.dp
    // 每条记录单独取整后再相加，避免三行恰好溢出 1 px，误亮滚动条。
    val listHeight = with(LocalDensity.current) { (rowHeight.roundToPx() * RoleCardRows.visibleRows).toDp() }
    val rowText = T.bodySm.copy(lineBreak = LineBreak.Heading, lineHeight = 20.sp)
    Column(
        modifier.fillMaxWidth().clip(shape).background(CardBg).border(0.8.dp, OutlineSoft, shape)
            .pointerInput(Unit) { detectTapGestures {} }.padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = RoleCardRows.headerDp.dp).clip(RoundedCornerShape(10.dp))
                    .clickable(onClickLabel = "角色页", onClick = onOpenRole),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RelationAvatar(tax, role, Modifier.size(36.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(role.name, style = T.body, color = Paper, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false))
                        GIcon(GI.ChevronRight, Muted, size = 16.dp)
                    }
                    val count = "${peers.size} 对关系" + if (clues.isEmpty()) "" else " · ${clues.size} 条线索"
                    Text(count, style = T.label, color = Muted)
                }
            }
            RelationAction(if (focused) "全网" else "聚焦", tint = Accent, onClick = onFocus)
            GraphDivider()
            RoundIconButton(GI.Close, onClick = onClose, size = 44.dp, background = Color.Transparent,
                modifier = Modifier.semantics { contentDescription = "取消选择" })
        }
        key(role.id) {
            val scroll = rememberLazyListState()
            val thumb = Muted.copy(alpha = 0.6f)
            val divider = OutlineSoft
            val row = Modifier.fillMaxWidth().drawWithContent {
                drawContent()
                drawLine(divider, Offset.Zero, Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
            }
            LazyColumn(
                state = scroll,
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = listHeight).drawWithContent {
                    drawContent()
                    val info = scroll.scrollIndicatorState
                    if (info != null && info.contentSize > info.viewportSize && info.viewportSize > 0) {
                        val fraction = info.scrollOffset.toFloat() / (info.contentSize - info.viewportSize)
                        val height = (size.height * info.viewportSize / info.contentSize).coerceAtLeast(14.dp.toPx())
                        val y = (size.height - height) * fraction.coerceIn(0f, 1f)
                        val x = size.width - 1.dp.toPx()
                        drawLine(thumb, Offset(x, y), Offset(x, y + height), 1.5.dp.toPx())
                    }
                },
            ) {
                items(peers, key = { "peer_${it.first.id}" }) { (other, link) ->
                    Row(
                        row.heightIn(min = rowHeight)
                            .clickable { onLayer(RoleOverlay.Pair(role.id, other.id, link.primary.category)) }
                            .padding(top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 与头部 36dp 头像保持同一条视觉中轴线
                        Box(Modifier.width(36.dp), contentAlignment = Alignment.Center) {
                            RelationAvatar(tax, other, Modifier.size(28.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(link.summary(role, other, compact = true), style = rowText, color = OnMid,
                            modifier = Modifier.weight(1f))
                        val n = coCounts[link.key] ?: 0
                        if (n > 0) Text("同框 $n", style = T.label, color = Muted, modifier = Modifier.padding(start = 8.dp))
                        GIcon(GI.ChevronRight, Muted, size = 16.dp)
                    }
                }
                items(clues, key = { "clue_${it.first.id}" }) { (other, n) ->
                    Row(row.padding(end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).heightIn(min = rowHeight).clickable {
                                onLayer(RoleOverlay.CoArts(role, other))
                            }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.width(36.dp), contentAlignment = Alignment.Center) {
                                RelationAvatar(tax, other, Modifier.size(28.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(other.name, style = rowText, color = OnMid, modifier = Modifier.weight(1f))
                            Text("同框线索 $n", style = T.label, color = Mint, modifier = Modifier.padding(horizontal = 8.dp))
                        }
                        if (canEdit) {
                            GraphDivider()
                            RelationAction("建关系", tint = Accent) { onLayer(RoleOverlay.Pair(role.id, other.id)) }
                        }
                    }
                }
            }
        }
    }
}
