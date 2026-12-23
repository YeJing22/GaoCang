package com.yejing.artvault

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yejing.artvault.ui.component.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem

/** 选择、换版与拖拽都先留在局部草稿，关闭整页不会把修改带回海报。 */
@Composable
internal fun PosterSelection(
    visible: Boolean,
    current: List<PosterPick>,
    groupByMonth: Boolean,
    lib: Library,
    original: List<PosterPick>,
    anchorId: String?,
    highlightId: String? = null,
    pageIds: Set<String> = emptySet(),
    close: () -> Unit,
    apply: (List<PosterPick>, Boolean) -> Unit,
) {
    FullScreenSlideDialog(visible, close) {
        val scope = rememberCoroutineScope()
        var monthly by remember { mutableStateOf(groupByMonth) }
        var draft by remember { mutableStateOf(current.byPosterMonth(groupByMonth)) }
        var onlyPage by remember { mutableStateOf(false) }
        val focusId = highlightId ?: anchorId
        val first = remember { draft.indexOfFirst { it.id == focusId }.coerceAtLeast(0) }
        val listState = rememberLazyListState(first)
        var flashId by remember(highlightId) { mutableStateOf(highlightId) }
        LaunchedEffect(highlightId) {
            if (highlightId != null) {
                delay(1800)
                flashId = null
            }
        }
        var versionTarget by remember { mutableStateOf<PosterPick?>(null) }
        val canFilterPage = pageIds.isNotEmpty() && pageIds.size < draft.size
        val displayed = remember(draft, onlyPage, pageIds) {
            if (onlyPage && canFilterPage) draft.filter { it.id in pageIds } else draft
        }
        val pickedCount = remember(draft) { draft.count { it.included } }
        val order = remember(draft) { draft.map { it.id } }
        val byId = remember(draft) { draft.associateBy { it.id } }
        val drag = rememberListReorderState(listState, order) { next ->
            if (onlyPage) return@rememberListReorderState
            val reordered = next.map { byId.getValue(it) }
            if (!monthly || reordered.indices.all { draft[it].month == reordered[it].month }) draft = reordered
        }
        fun update(next: PosterPick) {
            draft = draft.map { if (it.id == next.id) next else it }
        }
        Column(Modifier.fillMaxSize()) {
            PageHeading("选图与排序", close) {
                TextButton(onClick = { draft = original.byPosterMonth(monthly); onlyPage = false; listState.requestScrollToItem(0) }) {
                    Text("恢复初始", color = OnMid, style = T.bodySm)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        onlyPage -> "本页 ${displayed.size} 件"
                        monthly -> "长按手柄在月内排序"
                        else -> "长按手柄拖动排序"
                    },
                    color = OnMid, style = T.bodySm, modifier = Modifier.weight(1f),
                )
                if (canFilterPage) {
                    TextButton(onClick = { onlyPage = !onlyPage; listState.requestScrollToItem(0) }) {
                        Text(if (onlyPage) "查看全部" else "仅看本页", style = T.bodySm, color = Accent)
                    }
                }
                TextButton(onClick = {
                    if (onlyPage) {
                        val allVisiblePicked = displayed.all { it.included }
                        draft = draft.map { if (it.id in pageIds) it.copy(included = !allVisiblePicked) else it }
                    } else {
                        draft = draft.map { it.copy(included = pickedCount != draft.size) }
                    }
                }) {
                    val allPicked = if (onlyPage) displayed.all { it.included } else pickedCount == draft.size
                    Text(if (allPicked) "全不选" else "全选", style = T.bodySm, color = Accent)
                }
            }
            if (groupByMonth || monthly) {
                Row(Modifier.fillMaxWidth().clickable {
                    monthly = !monthly
                    draft = draft.byPosterMonth(monthly)
                    listState.requestScrollToItem(0)
                }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("按月分隔", style = T.bodySm, color = Paper, modifier = Modifier.weight(1f))
                    CompactSwitch(monthly)
                }
            }
            HairLine(color = OutlineSoft)
            LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                itemsIndexed(displayed, key = { _, entry -> entry.id }) { _, entry ->
                    ReorderableItem(drag, key = entry.id, enabled = !onlyPage) { dragging ->
                        val art = entry.art
                        val version = entry.version
                        val title = art.title.ifBlank { Dates.datePart(art.receivedAt) }
                        val multiple = art.versions.size > 1
                        val fullIndex = remember(draft, entry.id) { draft.indexOfFirst { it.id == entry.id } }
                        val rowBg by animateColorAsState(
                            targetValue = when {
                                dragging -> CardBg
                                flashId == entry.id -> Accent.copy(alpha = 0.16f)
                                else -> Ink
                            },
                            animationSpec = tween(320),
                            label = "posterRowBg",
                        )
                        Column(Modifier.fillMaxWidth().background(rowBg)) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 84.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (!onlyPage) {
                                    Box(Modifier.width(34.dp).height(66.dp).semantics { contentDescription = "拖动$title" }
                                        .longPressDraggableHandle(), contentAlignment = Alignment.Center) {
                                        Glyph(Mark.Sort, Muted, 18.dp)
                                    }
                                } else {
                                    Spacer(Modifier.width(6.dp))
                                }
                                Row(Modifier.weight(1f).clickable {
                                    if (multiple) versionTarget = entry else update(entry.copy(included = !entry.included))
                                }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    PosterThumb(version, lib, Modifier.size(54.dp, 66.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(title, style = T.bodySm, color = if (entry.included) Paper else Muted,
                                            fontWeight = FontWeight.Medium)
                                        if (art.title.isNotBlank()) Text(Dates.datePart(art.receivedAt), style = T.label, color = OnMid)
                                        if (multiple) {
                                            val label = version?.label?.takeIf { it.isNotBlank() }
                                                ?: if (version?.isPrimary == true) "主图" else "版本 ${art.versions.indexOf(version) + 1}"
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text("换版 · $label", style = T.label, color = Accent, modifier = Modifier.weight(1f, false))
                                                GIcon(GI.ChevronRight, Accent, size = 14.dp)
                                            }
                                        }
                                    }
                                }
                                val isFirst = fullIndex <= 0 || monthly && draft[fullIndex - 1].month != entry.month
                                TextButton(
                                    onClick = {
                                        draft = draft.pinPosterPick(entry.id, monthly)
                                        if (!onlyPage) scope.launch { listState.scrollToItem(draft.indexOfFirst { it.id == entry.id }) }
                                    },
                                    enabled = entry.included && !isFirst,
                                    contentPadding = PaddingValues(horizontal = 4.dp),
                                    modifier = Modifier.widthIn(min = 48.dp),
                                ) { Text(if (monthly) "月首" else "置顶", style = T.label, color = if (entry.included && !isFirst) Accent else Muted) }
                                Checkbox(
                                    checked = entry.included, onCheckedChange = { update(entry.copy(included = it)) },
                                    colors = CheckboxDefaults.colors(checkedColor = Accent, uncheckedColor = Muted, checkmarkColor = OnAccent),
                                    modifier = Modifier.semantics { contentDescription = "收录$title" },
                                )
                            }
                            HairLine(color = OutlineSoft)
                        }
                    }
                }
            }
            PrimaryButton("完成 · 收录 $pickedCount 件", { apply(draft, monthly) },
                Modifier.padding(horizontal = 16.dp, vertical = 10.dp), enabled = pickedCount != 0)
        }
        val entry = versionTarget
        // 在滑出动画结束前保留版本列表，避免底层选图页闪现。
        var retiring by remember { mutableStateOf<PosterPick?>(null) }
        fun dismissVersion() { retiring = versionTarget; versionTarget = null }
        FullScreenSlideDialog(entry != null, ::dismissVersion) {
            val editing = entry ?: retiring ?: return@FullScreenSlideDialog
            Column(Modifier.fillMaxSize()) {
                PageHeading("本次海报用图", ::dismissVersion)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2), modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(editing.art.versions, key = { it.id }) { version ->
                        val chosen = version.id == editing.version?.id
                        Column(Modifier.clickable {
                            update(editing.copy(version = version, included = true))
                            dismissVersion()
                        }) {
                            PosterThumb(version, lib, Modifier.fillMaxWidth().aspectRatio(.78f)
                                .then(if (chosen) Modifier.border(2.dp, Accent, RoundedCornerShape(8.dp)) else Modifier))
                            Row(Modifier.fillMaxWidth().padding(top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (chosen) Glyph(Mark.Check, Accent, 17.dp)
                                Text(version.label.ifBlank { "版本 ${editing.art.versions.indexOf(version) + 1}" },
                                    style = T.bodySm, color = if (chosen) Accent else Paper, modifier = Modifier.weight(1f))
                                if (version.isPrimary) Text("主图", color = OnMid, style = T.label)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PosterThumb(version: Ver?, lib: Library, modifier: Modifier) {
    val file = remember(lib, version) {
        version?.let { lib.thumb(it).takeIf { thumb -> thumb.isFile } ?: lib.blob(it) }
    }
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(CHigh), contentAlignment = Alignment.Center) {
        if (file == null) Text("暂无图片", style = T.label, color = OnMid)
        else AsyncImage(model = rememberFileImageModel(file), contentDescription = null, contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize())
    }
}
