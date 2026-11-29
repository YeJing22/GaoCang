package com.yejing.artvault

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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yejing.artvault.ui.component.ArtCard
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.EmptyState
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GridScrollBar
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.RoundIconButton
import com.yejing.artvault.ui.component.monthBubbleLabel
import kotlinx.coroutines.launch
import java.io.File

/**
 * 单条「识别打标」聚合行（嵌入分类页 → 画师·标签 → 识别打标）。
 * - 点击整行：打开该 AI 标签命中的稿件网格二级页
 * - 点击右侧「⋯」：编辑中文名/别名、为命中稿件统一追加自定义标签、屏蔽/恢复
 */
@Composable
internal fun VisionTagRow(
    item: VisionTagger.AggregatedTag,
    onOpen: () -> Unit,
    onEditAlias: () -> Unit,
    onAppendTags: () -> Unit,
    onToggleHide: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardBg)
            .border(0.8.dp, OutlineSoft, RoundedCornerShape(14.dp))
            .clickable(onClick = onOpen)
            .padding(start = 14.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                item.display,
                style = T.bodySm,
                color = if (item.hidden) Muted else Paper,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = buildString {
                append(item.raw)
                if (item.customAlias.isNotBlank()) {
                    append(" · 别名：").append(item.customAlias)
                } else if (item.builtinZh.isNotBlank() && item.builtinZh != item.display) {
                    append(" · ").append(item.builtinZh)
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                sub,
                style = T.micro,
                color = Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(Space.s))
        Text(
            "${item.arts.size} 件",
            style = T.num,
            color = Muted,
        )
        Box {
            Text(
                "⋯",
                style = T.titleSm,
                color = Muted,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { menuOpen = true }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                containerColor = CardBg,
            ) {
                DropdownMenuItem(
                    text = { Text("编辑中文名 / 别名", style = T.bodySm, color = Paper) },
                    onClick = {
                        menuOpen = false
                        onEditAlias()
                    },
                )
                DropdownMenuItem(
                    text = { Text("批量追加自定义标签", style = T.bodySm, color = Accent) },
                    onClick = {
                        menuOpen = false
                        onAppendTags()
                    },
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            if (item.hidden) "恢复显示此标签" else "屏蔽此噪声标签",
                            style = T.bodySm,
                            color = if (item.hidden) Mint else Warn,
                        )
                    },
                    onClick = {
                        menuOpen = false
                        onToggleHide()
                    },
                )
            }
        }
    }
}

/** 编辑 AI 标签自定义中文名 / 别名弹窗 */
@Composable
internal fun VisionTagAliasDialog(
    rawTag: String,
    currentAlias: String,
    builtinZh: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var input by remember(rawTag, currentAlias) { mutableStateOf(currentAlias) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("编辑中文名 / 别名", style = T.titleSm, color = Paper) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("英文原标签：$rawTag", style = T.micro, color = OnMid)
                if (builtinZh.isNotBlank()) {
                    Text("内置译名：$builtinZh", style = T.micro, color = Muted)
                }
                Text(
                    "首个词会作为列表主显示名，可用空格填写多个中文别名供搜索命中；留空将恢复默认显示。",
                    style = T.micro,
                    color = Muted,
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CHigh)
                        .border(1.dp, Outline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                ) {
                    if (input.isBlank()) {
                        Text("例：表情差分 表情表", style = T.bodySm, color = Muted)
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it.take(60) },
                        singleLine = true,
                        textStyle = T.bodySm.copy(color = Paper),
                        cursorBrush = SolidColor(Accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(input) }) {
                Text("保存", style = T.body, color = Accent, fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = T.body, color = Muted)
            }
        },
    )
}

/** 为当前命中的稿件批量追加自定义正式标签弹窗 */
@Composable
internal fun VisionTagAppendDialog(
    defaultTag: String,
    targetCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    var input by remember(defaultTag) { mutableStateOf(defaultTag) }
    val parsed = remember(input) {
        input.split(Regex("""[\s,，、]+"""))
            .map { it.trim().removePrefix("#").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("批量追加自定义标签", style = T.titleSm, color = Paper) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "将为当前命中的 $targetCount 件稿件（已排除移出的误判稿件）统一追加正式标签，空格可分隔多个；操作记入「操作历史」可随时撤销。",
                    style = T.micro,
                    color = Muted,
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CHigh)
                        .border(1.dp, Outline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                ) {
                    if (input.isBlank()) {
                        Text("输入正式标签名（空格可输多个）", style = T.bodySm, color = Muted)
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it.take(80) },
                        singleLine = true,
                        textStyle = T.bodySm.copy(color = Paper),
                        cursorBrush = SolidColor(Accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            val valid = parsed.isNotEmpty()
            TextButton(enabled = valid, onClick = { onConfirm(parsed) }) {
                Text("确认追加", style = T.body, color = if (valid) Accent else Muted, fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = T.body, color = Muted)
            }
        },
    )
}

/**
 * 单个 AI 语义标签的稿件网格二级页：
 * - 展示该 AI 标签命中的所有稿件，点击进详情页
 * - 顶部提供「移出误判」模式（开启后点击卡片右上角 × 即可把误判稿件从该 AI 标签移出）
 * - 支持改中文名、对当前有效命中稿件统一追加自定义正式标签、屏蔽/恢复
 */
@Composable
fun VisionTagDetailScreen(
    rawTag: String,
    root: File?,
    arts: List<Art>,
    lib: Library,
    tax: Taxonomy,
    artists: ArtistBook,
    tags: TagBook,
    onOpenArt: (String) -> Unit,
    onChanged: () -> Unit,
    onVisionChanged: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var localTick by remember { mutableIntStateOf(0) }
    var pruning by remember { mutableStateOf(false) }
    var editingAlias by remember { mutableStateOf(false) }
    var appendingTags by remember { mutableStateOf(false) }
    var appendBusy by remember { mutableStateOf<Busy?>(null) }

    val allItems = remember(root, arts, tags, localTick) {
        VisionTagger.aggregateTags(ctx, root, arts, tags, showHidden = false) +
            VisionTagger.aggregateTags(ctx, root, arts, tags, showHidden = true)
    }
    val item = remember(allItems, rawTag) {
        allItems.firstOrNull { it.raw == rawTag }
    }
    val hitArts = remember(root, arts, rawTag, localTick) {
        VisionTagger.artsForTag(ctx, root, arts, rawTag)
    }
    val display = item?.display ?: VisionTagger.displayTag(rawTag)
    val isHidden = item?.hidden ?: false

    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(GI.Back, onClick = onClose, background = Color.Transparent)
            Spacer(Modifier.width(Space.xxs))
            Column(Modifier.weight(1f)) {
                Text(
                    display,
                    style = T.titleSm,
                    color = Paper,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "$rawTag · ${hitArts.size} 件" + if (isHidden) " · 已屏蔽" else "",
                    style = T.micro,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(Space.s))
            if (hitArts.isNotEmpty()) {
                ChipPill(if (pruning) "完成" else "移出误判", selected = pruning) {
                    pruning = !pruning
                }
            }
        }

        // 顶部快捷管理条
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChipPill("改中文名") { editingAlias = true }
            if (root != null && hitArts.isNotEmpty()) {
                ChipPill("追加自定义标签") { appendingTags = true }
            }
            ChipPill(if (isHidden) "恢复显示" else "屏蔽标签", selected = isHidden) {
                VisionTagger.setHidden(ctx, root, rawTag, !isHidden)
                localTick++
                onVisionChanged()
                toast(ctx, if (isHidden) "已恢复显示「$display」" else "已屏蔽「$display」")
            }
        }
        HairLine(color = OutlineSoft)

        if (hitArts.isEmpty()) {
            EmptyState(
                title = "暂无命中稿件",
                sub = "该 AI 标签下的稿件已全部移出或删除",
                action = null,
                onAction = {},
            )
        } else {
            val gridState = rememberLazyGridState()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp + navBottom),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(hitArts, key = { it.id }) { a ->
                        Box {
                            ArtCard(
                                art = a,
                                lib = lib,
                                onClick = {
                                    if (pruning) {
                                        VisionTagger.removeTagFromArt(ctx, root, a, rawTag)
                                        localTick++
                                        onVisionChanged()
                                        toast(ctx, "已从「$display」移出")
                                    } else {
                                        onOpenArt(a.id)
                                    }
                                },
                                onLongClick = null,
                            )
                            if (pruning) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Warn)
                                        .clickable {
                                            VisionTagger.removeTagFromArt(ctx, root, a, rawTag)
                                            localTick++
                                            onVisionChanged()
                                            toast(ctx, "已从「$display」移出")
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("×", style = T.label, color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
                GridScrollBar(
                    state = gridState,
                    bubbleText = { idx -> monthBubbleLabel(hitArts, idx) },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(top = 8.dp, bottom = 16.dp + navBottom),
                )
            }
        }
    }

    if (editingAlias) {
        VisionTagAliasDialog(
            rawTag = rawTag,
            currentAlias = item?.customAlias.orEmpty(),
            builtinZh = item?.builtinZh.orEmpty(),
            onDismiss = { editingAlias = false },
            onSave = { alias ->
                VisionTagger.setAlias(ctx, root, rawTag, alias)
                editingAlias = false
                localTick++
                onVisionChanged()
                toast(ctx, "已更新显示名")
            },
        )
    }

    if (appendingTags && root != null && hitArts.isNotEmpty()) {
        VisionTagAppendDialog(
            defaultTag = display,
            targetCount = hitArts.size,
            onDismiss = { appendingTags = false },
            onConfirm = { tagNames ->
                appendingTags = false
                val total = hitArts.size
                scope.launch {
                    appendBusy = Busy("正在追加标签", 0, total)
                    val n = try {
                        VisionTagger.appendFormalTags(root, hitArts, tagNames, artists, tags, tax) { done, t ->
                            val step = if (t <= 30) 1 else 5
                            if (done % step == 0 || done == t) {
                                scope.launch { appendBusy = Busy("正在追加标签", done, t) }
                            }
                        }
                    } finally {
                        appendBusy = null
                    }
                    localTick++
                    onChanged()
                    val joined = tagNames.joinToString(" ") { "#$it" }
                    toast(ctx, "已为 $n 件稿件追加 $joined（可撤销）")
                }
            },
        )
    }

    BusyOverlay(state = appendBusy)
    }
}
