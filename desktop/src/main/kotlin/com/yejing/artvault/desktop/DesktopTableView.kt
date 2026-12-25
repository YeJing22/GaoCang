package com.yejing.artvault.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.Art
import com.yejing.artvault.ArtKind
import com.yejing.artvault.Dates
import com.yejing.artvault.ImportForm
import com.yejing.artvault.Sort
import com.yejing.artvault.SortDir
import com.yejing.artvault.SortKey
import com.yejing.artvault.artistPool
import com.yejing.artvault.formatDisplayMoney
import com.yejing.artvault.tagPool
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot

/**
 * Notion / Excel 风格高密度电子表格视图（Table View）：
 * - 一屏浏览 20+ 条约稿台账（勾选、缩略图、标题、画师、价格、平台、收稿日期、世界观、归档、角色、标签）；
 * - 键盘流式录账：在「标题 / 价格 / 平台」单元格按 `Enter` 或 `↓` 自动保存并跳到下一行同列，`↑` 跳上一行，`Tab` / `Shift+Tab` 同行跨列跳转；
 * - 点击「画师」「日期」「标签」直接唤起选择器；支持从行缩略图拖拽到左侧资源树归类。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopTableView(
    state: DesktopVaultState,
    visibleArts: List<Art>,
    bottomPad: Dp,
) {
    val listState = state.activeTab.scroll().table
    val scope = rememberCoroutineScope()
    val focusMap = remember { HashMap<String, FocusRequester>() }

    var editingArtistArt by remember { mutableStateOf<Art?>(null) }
    var editingDateArt by remember { mutableStateOf<Art?>(null) }
    var editingTagsArt by remember { mutableStateOf<Art?>(null) }

    val artistPoolList = remember(state.arts, state.artists.all) { artistPool(state.arts, state.artists) }
    val tagPoolList = remember(state.arts, state.tags.all) { tagPool(state.arts, state.tags) }

    fun focusCell(rowIdx: Int, colIdx: Int) {
        if (rowIdx !in visibleArts.indices) return
        val target = visibleArts[rowIdx]
        val targetCol = if (target.kind != ArtKind.Artwork) 0 else if (colIdx == 1 && state.hidePrices) 2 else colIdx.coerceIn(0, 2)
        scope.launch {
            val firstVis = listState.firstVisibleItemIndex
            val visCount = listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
            if (rowIdx < firstVis || rowIdx >= firstVis + visCount - 1) {
                listState.scrollToItem((rowIdx - 2).coerceAtLeast(0))
                delay(24)
            }
            runCatching { focusMap["${target.id}:$targetCol"]?.requestFocus() }
        }
    }

    fun saveSingleField(
        art: Art,
        newTitle: String = art.title,
        newPrice: Long? = art.priceTotal,
        newPlatform: String = art.platform,
        newArtists: List<String> = state.names.artistNamesOf(art.allArtistIds),
        newSelfMade: Boolean = art.selfMade,
        newReceivedAt: String = art.receivedAt.orEmpty(),
        newDateGuessed: Boolean = art.dateGuessed,
        newWorldId: String? = art.worldId,
        newFolderId: String? = art.folderId,
        newTags: List<String> = state.names.tagsOf(art.tagIds),
        label: String = "表格修改",
    ) {
        val keptShares = if (!newSelfMade && newArtists.size >= 2 && newPrice == art.priceTotal) {
            art.allArtistIds.mapNotNull { id ->
                val n = state.names.artistName(id)
                val p = art.artistPrices[id]
                if (n != null && p != null && n in newArtists) n to p else null
            }.toMap()
        } else emptyMap()
        val form = ImportForm(
            worldId = newWorldId,
            folderId = newFolderId,
            roleIds = art.roleIds,
            title = newTitle,
            artist = if (newSelfMade) "" else newArtists.firstOrNull().orEmpty(),
            artists = if (newSelfMade) emptyList() else newArtists,
            artistPrices = keptShares,
            selfMade = newSelfMade,
            platform = newPlatform,
            note = art.note,
            priceTotal = if (art.kind == ArtKind.Artwork) newPrice else null,
            receivedAt = newReceivedAt,
            dateGuessed = newDateGuessed,
            tags = newTags,
            kind = art.kind,
            links = art.links,
        )
        state.editArtAutoSave(art, form, label)
    }

    DesktopTableViewport(state.activeTab.scroll().tableHorizontal) {
        // ── 冻结表头行（支持点击列头排序） ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                .background(CardBg)
                .border(1.dp, OutlineSoft, RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val allSelected = visibleArts.isNotEmpty() && visibleArts.all { it.id in state.selectedIds }
            DCheckCircle(
                checked = allSelected,
                onClick = { if (allSelected) state.requestExitMultiSelect() else state.selectAllVisible() },
                size = 18.dp,
            )
            Spacer(Modifier.width(8.dp))
            HeaderCell("预览", width = 44.dp)
            HeaderCell("标题 (Enter↓)", weight = 1.45f)
            HeaderCell("画师", weight = 1.0f)
            SortableHeaderCell("价格 ¥", SortKey.Price, state, width = 88.dp)
            HeaderCell("平台", width = 86.dp)
            SortableHeaderCell("收稿日期", SortKey.Received, state, width = 114.dp)
            HeaderCell("世界观", width = 94.dp)
            HeaderCell("归档", width = 94.dp)
            HeaderCell("角色 / 标签", weight = 1.35f)
        }

        // ── 虚拟化数据行 ──
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(end = 10.dp, bottom = bottomPad),
            ) {
            itemsIndexed(visibleArts, key = { _, a -> "tbl_${a.id}" }) { rowIdx, art ->
                val selected = art.id in state.selectedIds
                val isArtwork = art.kind == ArtKind.Artwork
                val primary = art.primary
                val thumbFile = remember(primary?.blob, state.lib) {
                    primary?.let { v -> state.lib?.thumb(v)?.takeIf { it.isFile } ?: state.lib?.blob(v) }
                }
                val bmp = rememberThumbBitmap(thumbFile)
                var rowOriginInWindow by remember { mutableStateOf(Offset.Zero) }

                val artistTxt = when {
                    art.selfMade -> "自制"
                    art.allArtistIds.isNotEmpty() -> state.names.artistsText(art)
                    else -> ""
                }
                val worldTxt = state.tax.worldName(art.worldId) ?: "未分"
                val folderTxt = state.folders.byId(art.folderId)?.name ?: if (isArtwork) "未分类" else "非稿件"
                val roleNames = remember(art.roleIds, state.tax.roles) {
                    art.roleIds.mapNotNull { state.tax.roleName(it) }
                }
                val tagNames = remember(art.tagIds, state.tags.all) { state.names.tagsOf(art.tagIds) }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { rowOriginInWindow = it.positionInWindow() }
                        .background(
                            when {
                                selected -> AccentC.compositeOver(CardBg)
                                rowIdx % 2 == 1 -> CardBg.copy(alpha = 0.55f)
                                else -> CardBg
                            }
                        )
                        .border(0.5.dp, if (selected) Accent.copy(alpha = 0.6f) else OutlineSoft)
                        .onPointerEvent(PointerEventType.Press) { ev ->
                            if (ev.button == PointerButton.Primary && ev.changes.none { it.isConsumed }) {
                                state.clickArt(art.id, ev.keyboardModifiers.isCtrlPressed, ev.keyboardModifiers.isShiftPressed, visibleArts)
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DCheckCircle(
                        checked = selected,
                        onClick = { state.toggleSelectSingle(art.id) },
                        size = 18.dp,
                    )
                    Spacer(Modifier.width(8.dp))

                    // 缩略图（双击开大图灯箱，左键拖拽可跨栏拖进左侧文件夹/角色/标签）
                    var lastClickMs by remember { mutableStateOf(0L) }
                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .padding(end = 6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(CHigh)
                                .border(0.8.dp, OutlineSoft, RoundedCornerShape(6.dp))
                                .pointerInput(art.id) {
                                    awaitEachGesture {
                                        val down = awaitPointerEvent(PointerEventPass.Initial)
                                        if (!down.buttons.isPrimaryPressed || down.keyboardModifiers.isAltPressed) return@awaitEachGesture
                                        val start = down.changes.firstOrNull()?.position ?: return@awaitEachGesture
                                        var dragging = false
                                        while (true) {
                                            val ev = awaitPointerEvent(PointerEventPass.Main)
                                            val ch = ev.changes.firstOrNull() ?: break
                                            if (!ch.pressed) {
                                                if (dragging) {
                                                    ch.consume()
                                                    state.finishInternalCardDrag()
                                                } else {
                                                    val now = System.currentTimeMillis()
                                                    if (now - lastClickMs in 1..340) {
                                                        lastClickMs = 0L
                                                        val pIdx = art.versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0)
                                                        state.openLightbox(art.id, pIdx)
                                                    } else {
                                                        lastClickMs = now
                                                    }
                                                }
                                                break
                                            }
                                            if (!dragging && hypot((ch.position.x - start.x).toDouble(), (ch.position.y - start.y).toDouble()) > 6.0) {
                                                dragging = true
                                                state.draggingArtIds = if (art.id in state.selectedIds) state.selectedIds else linkedSetOf(art.id)
                                            }
                                            if (dragging) {
                                                ch.consume()
                                                state.dragCursorInWindow = rowOriginInWindow + Offset(36f, 18f) + (ch.position - start)
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (primary?.hasAlpha == true) CheckerBoard(Modifier.fillMaxSize(), tileDp = 6.dp)
                            if (bmp != null) {
                                Image(bmp, art.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                        }
                    }

                    // 列 0：标题内联编辑
                    TableEditableCell(
                        cellKey = "${art.id}:0",
                        focusMap = focusMap,
                        initialValue = art.title,
                        placeholder = "未命名",
                        modifier = Modifier.weight(1.45f).padding(end = 6.dp),
                        onCommit = { next ->
                            if (next.trim() != art.title.trim()) {
                                saveSingleField(art, newTitle = next.trim(), label = "修改标题")
                            }
                        },
                        onMoveRow = { d -> focusCell(rowIdx + d, 0) },
                        onMoveCol = { d ->
                            val nextCol = if (isArtwork) 0 + d else -1
                            if (nextCol in 0..2) focusCell(rowIdx, nextCol)
                            else if (d > 0) focusCell(rowIdx + 1, 0)
                            else focusCell(rowIdx - 1, 0)
                        },
                    )

                    // 画师（点击弹窗选择）
                    Box(
                        modifier = Modifier
                            .weight(1.0f)
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { editingArtistArt = art }
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = artistTxt.ifBlank { "点选画师…" },
                            color = if (artistTxt.isBlank()) Muted else Paper,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // 列 1：价格 ¥ 内联编辑（0 是合法免费稿；隐藏金额时不挂载价格编辑框）
                    if (isArtwork && !state.hidePrices) {
                        val origPriceStr = art.priceTotal?.toString().orEmpty()
                        TableEditableCell(
                            cellKey = "${art.id}:1",
                            focusMap = focusMap,
                            initialValue = origPriceStr,
                            unfocusedDisplay = if (art.priceTotal != null) formatDisplayMoney(art.priceTotal, state.hidePrices) else null,
                            placeholder = "未记价",
                            digitsOnly = true,
                            textColor = if (art.priceTotal == 0L && !state.hidePrices) Mint else Amber,
                            modifier = Modifier.width(88.dp).padding(end = 6.dp),
                            onCommit = { next ->
                                if (next.trim() != origPriceStr) {
                                    saveSingleField(
                                        art,
                                        newPrice = next.trim().takeIf { it.isNotEmpty() }?.toLongOrNull(),
                                        label = "修改价格",
                                    )
                                }
                            },
                            onMoveRow = { d -> focusCell(rowIdx + d, 1) },
                            onMoveCol = { d ->
                                val nc = 1 + d
                                if (nc in 0..2) focusCell(rowIdx, nc)
                                else if (d > 0) focusCell(rowIdx + 1, 0)
                                else focusCell(rowIdx - 1, 2)
                            },
                        )
                    } else {
                        Box(Modifier.width(88.dp).padding(horizontal = 6.dp)) {
                            Text(if (isArtwork) formatDisplayMoney(art.priceTotal, true) else "副库", color = if (isArtwork) Muted else Mint, fontSize = 11.sp)
                        }
                    }

                    // 列 2：平台内联编辑
                    if (isArtwork) {
                        TableEditableCell(
                            cellKey = "${art.id}:2",
                            focusMap = focusMap,
                            initialValue = art.platform,
                            placeholder = "平台…",
                            modifier = Modifier.width(86.dp).padding(end = 6.dp),
                            onCommit = { next ->
                                if (next.trim() != art.platform.trim()) {
                                    saveSingleField(art, newPlatform = next.trim(), label = "修改平台")
                                }
                            },
                            onMoveRow = { d -> focusCell(rowIdx + d, 2) },
                            onMoveCol = { d ->
                                val nc = if (d < 0 && state.hidePrices) 0 else 2 + d
                                if (nc in 0..2) focusCell(rowIdx, nc)
                                else if (d > 0) focusCell(rowIdx + 1, 0)
                                else focusCell(rowIdx - 1, 1)
                            },
                        )
                    } else {
                        Spacer(Modifier.width(86.dp))
                    }

                    // 收稿日期（点击弹统一日历选择器）
                    Row(
                        modifier = Modifier
                            .width(114.dp)
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { editingDateArt = art }
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = Dates.datePart(art.receivedAt),
                            color = if (art.dateGuessed) Amber else OnMid,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                        )
                        if (art.dateGuessed) {
                            Text("推", color = Amber, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // 世界观快选下拉
                    var worldMenu by remember { mutableStateOf(false) }
                    Box(Modifier.width(94.dp).padding(end = 6.dp)) {
                        Text(
                            text = worldTxt,
                            color = if (art.worldId == null) Muted else OnMid,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { worldMenu = true }
                                .padding(horizontal = 6.dp, vertical = 5.dp),
                        )
                        DropdownMenu(expanded = worldMenu, onDismissRequest = { worldMenu = false }, modifier = Modifier.background(CardBg)) {
                            DropdownMenuItem(
                                text = { Text("未归入世界观", color = Muted, fontSize = 12.sp) },
                                onClick = {
                                    worldMenu = false
                                    saveSingleField(art, newWorldId = null, label = "清空世界观")
                                },
                            )
                            state.tax.worlds.forEach { w ->
                                DropdownMenuItem(
                                    text = { Text(w.name, color = if (art.worldId == w.id) Accent else Paper, fontSize = 12.sp) },
                                    onClick = {
                                        worldMenu = false
                                        saveSingleField(art, newWorldId = w.id, label = "修改世界观")
                                    },
                                )
                            }
                        }
                    }

                    // 归档快选下拉
                    var folderMenu by remember { mutableStateOf(false) }
                    val availFolders = if (isArtwork) state.folders.artworkFolders else state.folders.nonArtFolders
                    Box(Modifier.width(94.dp).padding(end = 6.dp)) {
                        Text(
                            text = folderTxt,
                            color = if (art.folderId == null) Muted else OnMid,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { folderMenu = true }
                                .padding(horizontal = 6.dp, vertical = 5.dp),
                        )
                        DropdownMenu(expanded = folderMenu, onDismissRequest = { folderMenu = false }, modifier = Modifier.background(CardBg)) {
                            if (isArtwork) {
                                DropdownMenuItem(
                                    text = { Text("未分类", color = Muted, fontSize = 12.sp) },
                                    onClick = {
                                        folderMenu = false
                                        saveSingleField(art, newFolderId = null, label = "设为未分类")
                                    },
                                )
                            }
                            availFolders.forEach { f ->
                                DropdownMenuItem(
                                    text = { Text(f.name, color = if (art.folderId == f.id) Accent else Paper, fontSize = 12.sp) },
                                    onClick = {
                                        folderMenu = false
                                        saveSingleField(art, newFolderId = f.id, label = "修改归档")
                                    },
                                )
                            }
                        }
                    }

                    // 角色 + 标签摘要（点击弹分组选签器）
                    val summary = remember(roleNames, tagNames) {
                        buildList {
                            roleNames.forEach { add("@$it") }
                            tagNames.forEach { add("#$it") }
                        }.joinToString(" ")
                    }
                    Row(
                        modifier = Modifier
                            .weight(1.35f)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { editingTagsArt = art }
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = summary.ifBlank { "+ 标签" },
                            color = if (summary.isBlank()) Muted else Accent,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            }
            DVerticalScrollbar(
                state = listState,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp, bottom = bottomPad),
            )
        }
    }

    editingArtistArt?.let { targetArt ->
        val curArtists = state.names.artistNamesOf(targetArt.allArtistIds)
        DesktopMultiArtistPickerDialog(
            pool = artistPoolList,
            artists = state.artists,
            current = if (targetArt.selfMade) emptyList() else curArtists,
            selfMade = targetArt.selfMade,
            onDismiss = { editingArtistArt = null },
            onConfirm = { picked ->
                editingArtistArt = null
                saveSingleField(targetArt, newArtists = picked, newSelfMade = false, label = "修改画师")
            },
            onSelectSelfMade = {
                editingArtistArt = null
                saveSingleField(targetArt, newArtists = emptyList(), newSelfMade = true, label = "设为自制")
            },
        )
    }

    editingDateArt?.let { targetArt ->
        DesktopDateTimeDialog(
            initial = targetArt.receivedAt,
            onDismiss = { editingDateArt = null },
            onConfirm = { picked ->
                editingDateArt = null
                saveSingleField(targetArt, newReceivedAt = picked, newDateGuessed = false, label = "修改收稿时间")
            },
        )
    }

    editingTagsArt?.let { targetArt ->
        val curTags = state.names.tagsOf(targetArt.tagIds)
        DesktopTagPickerDialog(
            pool = tagPoolList,
            tags = state.tags,
            current = curTags,
            tax = state.tax,
            activeRoleIds = targetArt.roleIds.toSet(),
            autoFoldIrrelevantRoles = state.autoFoldRoleTagGroups,
            onDismiss = { editingTagsArt = null },
            onConfirm = { picked ->
                editingTagsArt = null
                if (picked != curTags) {
                    saveSingleField(targetArt, newTags = picked, label = "修改标签")
                }
            },
        )
    }
}

@Composable
private fun RowScope.HeaderCell(text: String, width: Dp? = null, weight: Float? = null) {
    val mod = when {
        width != null -> Modifier.width(width)
        weight != null -> Modifier.weight(weight)
        else -> Modifier
    }
    Text(
        text = text,
        color = Muted,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = mod.padding(horizontal = 6.dp),
    )
}

@Composable
private fun RowScope.SortableHeaderCell(
    text: String,
    key: SortKey,
    state: DesktopVaultState,
    width: Dp? = null,
    weight: Float? = null,
) {
    val active = state.filter.sort.key == key
    val arrow = if (!active) "" else if (state.filter.sort.dir == SortDir.Desc) " ↓" else " ↑"
    val mod = when {
        width != null -> Modifier.width(width)
        weight != null -> Modifier.weight(weight)
        else -> Modifier
    }
    Text(
        text = text + arrow,
        color = if (active) Accent else Muted,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = mod
            .clip(RoundedCornerShape(5.dp))
            .clickable {
                state.filter = state.filter.withSort(
                    if (active) state.filter.sort.flip() else Sort(key, SortDir.Desc)
                )
            }
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

// 表头与数据行共享横向滚动，检查器打开后仍可操作右侧列。
@Composable
private fun DesktopTableViewport(
    horizontal: androidx.compose.foundation.ScrollState,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tableWidth = maxOf(maxWidth, 990.dp)
        Box(Modifier.fillMaxSize().padding(bottom = if (maxWidth < tableWidth) 12.dp else 0.dp).horizontalScroll(horizontal)) {
            Column(Modifier.width(tableWidth).fillMaxHeight().padding(horizontal = 12.dp, vertical = 4.dp), content = content)
        }
        HorizontalScrollbar(rememberScrollbarAdapter(horizontal), Modifier.align(Alignment.BottomCenter).fillMaxWidth())
    }
}

@Composable
private fun TableEditableCell(
    cellKey: String,
    focusMap: MutableMap<String, FocusRequester>,
    initialValue: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    unfocusedDisplay: String? = null,
    digitsOnly: Boolean = false,
    textColor: Color = Paper,
    onCommit: (String) -> Unit,
    onMoveRow: (Int) -> Unit,
    onMoveCol: (Int) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val requester = remember(cellKey) { FocusRequester() }
    var draft by remember(cellKey, initialValue) { mutableStateOf(initialValue) }
    var focused by remember { mutableStateOf(false) }

    val latestDraft by rememberUpdatedState(draft)
    val latestCommit by rememberUpdatedState(onCommit)

    DisposableEffect(cellKey) {
        focusMap[cellKey] = requester
        onDispose {
            focusMap.remove(cellKey, requester)
            if (focused) {
                DesktopTextFocusTracker.activeCount = (DesktopTextFocusTracker.activeCount - 1).coerceAtLeast(0)
                latestCommit(latestDraft)
            }
        }
    }

    Box(
        modifier = modifier
            .height(28.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (focused) Ink else Color.Transparent)
            .border(1.dp, if (focused) Accent else Color.Transparent, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (!focused && unfocusedDisplay != null) {
            Text(
                text = unfocusedDisplay,
                color = textColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clickable { requester.requestFocus() },
            )
        } else if (draft.isEmpty()) {
            Text(placeholder, color = Muted.copy(alpha = 0.7f), fontSize = 11.5.sp, maxLines = 1)
        }
        BasicTextField(
            value = if (!focused && unfocusedDisplay != null) "" else draft,
            onValueChange = { v ->
                val next = if (digitsOnly) v.filter(Char::isDigit) else v
                if (!digitsOnly || next.isBlank() || next.toLongOrNull() != null) draft = next
            },
            singleLine = true,
            textStyle = TextStyle(color = if (focused) Paper else textColor, fontSize = 12.sp),
            cursorBrush = SolidColor(Accent),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(requester)
                .onFocusChanged { st ->
                    if (st.isFocused != focused) {
                        focused = st.isFocused
                        if (st.isFocused) {
                            DesktopTextFocusTracker.activeCount++
                        } else {
                            DesktopTextFocusTracker.activeCount = (DesktopTextFocusTracker.activeCount - 1).coerceAtLeast(0)
                            onCommit(draft)
                        }
                    }
                }
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.Enter, Key.NumPadEnter, Key.DirectionDown -> {
                            focusManager.clearFocus()
                            onMoveRow(1)
                            true
                        }
                        Key.DirectionUp -> {
                            focusManager.clearFocus()
                            onMoveRow(-1)
                            true
                        }
                        Key.Tab -> {
                            focusManager.clearFocus()
                            onMoveCol(if (ev.isShiftPressed) -1 else 1)
                            true
                        }
                        Key.Escape -> {
                            draft = initialValue
                            focusManager.clearFocus()
                            true
                        }
                        else -> false
                    }
                },
        )
    }
}
