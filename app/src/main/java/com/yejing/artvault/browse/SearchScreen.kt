package com.yejing.artvault.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yejing.artvault.Art
import com.yejing.artvault.CHigh
import com.yejing.artvault.CardBg
import com.yejing.artvault.Ink
import com.yejing.artvault.Library
import com.yejing.artvault.Muted
import com.yejing.artvault.OnMid
import com.yejing.artvault.Outline
import com.yejing.artvault.OutlineSoft
import com.yejing.artvault.Paper
import com.yejing.artvault.Space
import com.yejing.artvault.T
import com.yejing.artvault.VisionColor
import com.yejing.artvault.Warn
import com.yejing.artvault.Accent
import com.yejing.artvault.AccentC
import com.yejing.artvault.ui.component.ArtCard
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.EmptyState

/**
 * 全屏搜索态（R3c2）。
 *
 * 为什么独立成一页，而不是在筛选面板里放个输入框：
 * 点搜索框时人是**想打字**的——键盘要立刻出来、光标要已经在闪。
 * 而筛选面板是个「勾条件」的地方，从它那儿进搜索，等于每次都先看一堆和自己无关的选项。
 *
 * 只负责关键词；价格、日期、世界观这些仍然在筛选面板里（[onOpenFilter] 进）。
 * 这样这一页就能做到「点开即输入」。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    query: String,
    onQuery: (String) -> Unit,
    results: List<Art>,
    lib: Library,
    columns: Int = 3,
    scopeLabel: String? = null,
    onClearScope: (() -> Unit)? = null,
    onOpen: (Int) -> Unit,
    onOpenFilter: () -> Unit,
    onClose: () -> Unit,
    onApply: () -> Unit,
    hasFilters: Boolean,
    history: List<String> = emptyList(),
    onSubmitQuery: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    selectedColorId: String? = null,
    onSelectColor: (String?) -> Unit = {},
    colorIndexing: Boolean = false,
    ocrIndexedCount: Int = 0,
    tagIndexedCount: Int = 0,
    onOpenVisionIndex: () -> Unit = {},
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val gridState = rememberLazyGridState()
    val activeSwatch = remember(selectedColorId) { VisionColor.swatchById(selectedColorId) }
    val hasCondition = hasFilters || query.isNotBlank() || activeSwatch != null

    LaunchedEffect(query, selectedColorId, hasFilters, columns, scopeLabel) {
        gridState.scrollToItem(0)
    }

    // 进来就聚焦：键盘弹起 + 光标闪烁。这一下决定了它「像不像搜索」。
    LaunchedEffect(Unit) {
        if (selectedColorId == null) {
            focus.requestFocus()
            keyboard?.show()
        }
    }

    Column(Modifier.fillMaxSize().background(Ink).imePadding()) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val fieldModifier = Modifier
                .weight(1f)
                .height(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(CardBg)
                .border(1.dp, Outline, RoundedCornerShape(12.dp))
            Row(
                fieldModifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text("搜 标题 / 画师 / 角色 / 图上文字 / 画面内容", style = T.bodySm, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQuery,
                        singleLine = true,
                        textStyle = T.bodySm.copy(color = Paper),
                        cursorBrush = SolidColor(Accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            if (query.isNotBlank()) onSubmitQuery(query)
                            keyboard?.hide()
                        }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
                if (query.isNotEmpty()) {
                    Spacer(Modifier.width(Space.xs))
                    Text(
                        "×",
                        style = T.titleSm,
                        color = Muted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { onQuery("") }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Spacer(Modifier.width(Space.s))
            Text(
                "筛选",
                style = T.label,
                color = Muted,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onOpenFilter)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
            Spacer(Modifier.width(Space.xxs))
            Text(
                "取消",
                style = T.label,
                color = Paper,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onClose)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }

        // ── 色卡找图条 ──
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("色卡", style = T.micro, color = Muted)
            VisionColor.PRESET_SWATCHES.forEach { sw ->
                val selected = sw.id == selectedColorId
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) AccentC else CardBg)
                        .border(
                            if (selected) 1.2.dp else 0.8.dp,
                            if (selected) Accent else OutlineSoft,
                            RoundedCornerShape(50),
                        )
                        .clickable {
                            keyboard?.hide()
                            onSelectColor(if (selected) null else sw.id)
                        }
                        .padding(start = 5.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(Color(sw.rgb))
                            .border(0.6.dp, Outline, CircleShape),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        sw.label,
                        style = T.micro,
                        color = if (selected) Accent else OnMid,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val scopePrefix = scopeLabel?.let { "$it · " } ?: "全库 · "
            Text(
                when {
                    colorIndexing -> "正在建立色卡索引…"
                    !hasCondition -> "${scopePrefix}输入关键词或点选色卡开始搜索"
                    results.isEmpty() -> "${scopePrefix}没有匹配的稿件"
                    activeSwatch != null -> "${scopePrefix}按「${activeSwatch.label}」匹配 ${results.size} 件"
                    else -> "${scopePrefix}${results.size} 件符合条件"
                },
                style = T.micro,
                color = if (hasCondition && results.isEmpty() && !colorIndexing) Warn else Muted,
                modifier = Modifier.weight(1f),
            )
            Text(
                when {
                    ocrIndexedCount > 0 && tagIndexedCount > 0 ->
                        "视觉索引（字$ocrIndexedCount·标$tagIndexedCount）›"
                    ocrIndexedCount > 0 -> "视觉索引（字$ocrIndexedCount）›"
                    tagIndexedCount > 0 -> "视觉索引（标$tagIndexedCount）›"
                    else -> "视觉索引 ›"
                },
                style = T.micro,
                color = Accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(CHigh)
                    .clickable {
                        keyboard?.hide()
                        onOpenVisionIndex()
                    }
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            )
        }

        if (!colorIndexing) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(Space.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChipPill("应用到稿库 · ${results.size} 件", selected = true) {
                    if (query.isNotBlank()) onSubmitQuery(query)
                    onApply()
                }
                if (scopeLabel != null && onClearScope != null) {
                    ChipPill("搜全库", onClick = onClearScope)
                }
                if (activeSwatch != null) {
                    ChipPill("退出相似度", onClick = { onSelectColor(null) })
                }
            }
        }
        if (!hasCondition && history.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("最近搜索", style = T.micro, color = Muted)
                    Spacer(Modifier.weight(1f))
                    Text(
                        "清空",
                        style = T.micro,
                        color = Muted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onClearHistory)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                Spacer(Modifier.height(Space.xs))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    history.forEach { h ->
                        ChipPill(h) {
                            onQuery(h)
                            onSubmitQuery(h)
                        }
                    }
                }
            }
        }

        if (results.isEmpty()) {
            EmptyState(
                title = when {
                    colorIndexing -> "正在提取色卡…"
                    !hasCondition -> "搜点什么"
                    else -> "没找到"
                },
                sub = when {
                    colorIndexing -> "首次使用色卡找图会自动为缩略图建立本地颜色索引，只需几秒"
                    !hasCondition -> "支持标题、画师、角色、标签与图上文字（OCR），也可点上方色卡按颜色找图"
                    else -> "换个词或色卡试试，或者去筛选里放宽条件"
                },
                action = null,
                onAction = {},
            )
        } else {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(columns.coerceIn(2, 4)),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(results, key = { it.id }) { a ->
                    ArtCard(
                        art = a,
                        lib = lib,
                        onClick = {
                            if (query.isNotBlank()) onSubmitQuery(query)
                            onOpen(results.indexOfFirst { it.id == a.id })
                        },
                        onLongClick = null,
                    )
                }
            }
        }
    }
}
