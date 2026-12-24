package com.yejing.artvault

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.RoundIconButton
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale

/** 画师字段：点开二级弹窗，搜索框同时就是新建框 */
@Composable
internal fun ArtistField(
    value: String,
    placeholder: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CardBg)
            .border(1.dp, Outline, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            value.ifBlank { placeholder },
            style = T.bodySm,
            color = if (value.isBlank()) Muted else Paper,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(Space.xxs))
        GIcon(GI.ChevronRight, Muted, size = 15.dp, strokeWidth = 1.8f)
    }
}

/**
 * 画师选择全屏页：**一个框干两件事**。
 * - 搜到的：按字母 / 拼音升序排列，顶部搜索过滤（同时匹配别名），点一下直接填入；
 * - 搜不到的：搜索框下方会出现「使用新画师「xxx」」，点它就是新建，
 *   保存稿件时由 `ArtistBook.ensure()` 建档（内联创建，不用先去分类页）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtistIndexedList(
    grouped: List<Pair<String, List<Triple<String, Int, List<String>>>>>,
    keyPrefix: String,
    isSelected: (String) -> Boolean,
    showIndexRail: Boolean,
    modifier: Modifier = Modifier,
    onPick: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val letters = remember(grouped) { grouped.map { it.first } }
    val letterToIndex = remember(grouped) {
        var idx = 0
        buildMap {
            grouped.forEach { (letter, group) ->
                put(letter, idx)
                idx += 1 + group.size
            }
        }
    }
    val latestLetterToIndex = rememberUpdatedState(letterToIndex)
    var activeLetter by remember { mutableStateOf<String?>(null) }
    var railHeightPx by remember { mutableIntStateOf(0) }
    val railVisible = showIndexRail && letters.size >= 4

    Box(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) {
                grouped.forEach { (letter, group) ->
                    stickyHeader(key = "${keyPrefix}_hdr_$letter") {
                        Column(Modifier.fillMaxWidth().background(Ink)) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .background(CHigh.copy(alpha = 0.52f))
                                    .padding(horizontal = 16.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    letter,
                                    style = T.label,
                                    color = Accent,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.width(Space.xs))
                                Text(
                                    "${group.size}",
                                    style = T.micro,
                                    color = Muted,
                                )
                            }
                            HairLine(color = OutlineSoft)
                        }
                    }
                    items(group, key = { "${keyPrefix}_${it.first}" }) { (name, count, _) ->
                        val on = isSelected(name)
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 54.dp)
                                    .background(if (on) AccentC else Color.Transparent)
                                    .clickable { onPick(name) }
                                    .padding(
                                        start = 16.dp,
                                        end = if (railVisible) 14.dp else 16.dp,
                                        top = 13.dp,
                                        bottom = 13.dp,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    name,
                                    style = T.body,
                                    color = if (on) Accent else Paper,
                                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (count > 0) {
                                    Spacer(Modifier.width(Space.m))
                                    Text(
                                        "$count 件",
                                        style = T.label,
                                        color = if (on) Accent else Muted,
                                    )
                                }
                                if (on) {
                                    Spacer(Modifier.width(Space.s))
                                    GIcon(GI.Check, Accent, size = 16.dp, strokeWidth = 2.1f)
                                }
                            }
                            HairLine(Modifier.padding(start = 16.dp, end = if (railVisible) 10.dp else 16.dp), color = OutlineSoft)
                        }
                    }
                }
            }

            if (railVisible) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .padding(start = 2.dp, end = 6.dp, top = 8.dp, bottom = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val maxNaturalHeight = (letters.size * 22).dp
                    Column(
                        Modifier
                            .width(26.dp)
                            .heightIn(max = maxNaturalHeight)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(13.dp))
                            .background(CardBg.copy(alpha = 0.92f))
                            .border(0.7.dp, OutlineSoft, RoundedCornerShape(13.dp))
                            .padding(vertical = 8.dp)
                            .onSizeChanged { railHeightPx = it.height }
                            .pointerInput(letters) {
                                fun jumpAt(y: Float) {
                                    val h = railHeightPx
                                    if (h <= 0 || letters.isEmpty()) return
                                    val i = ((y / h) * letters.size).toInt().coerceIn(0, letters.lastIndex)
                                    val letter = letters[i]
                                    if (activeLetter != letter) {
                                        activeLetter = letter
                                        val targetIdx = latestLetterToIndex.value[letter] ?: return
                                        scope.launch { listState.scrollToItem(targetIdx) }
                                    }
                                }
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    jumpAt(down.position.y)
                                    try {
                                        while (true) {
                                            val ev = awaitPointerEvent()
                                            val change = ev.changes.firstOrNull() ?: break
                                            if (!change.pressed) break
                                            change.consume()
                                            jumpAt(change.position.y)
                                        }
                                    } finally {
                                        activeLetter = null
                                    }
                                }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        letters.forEach { letter ->
                            val active = activeLetter == letter
                            Box(
                                Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(if (active) Accent else Color.Transparent),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = letter,
                                        fontSize = 11.sp,
                                        lineHeight = 11.sp,
                                        color = if (active) OnAccent else OnMid,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val bubble = activeLetter
        if (bubble != null) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 44.dp)
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Accent),
                contentAlignment = Alignment.Center,
            ) {
                Text(bubble, style = T.title, color = OnAccent, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun ArtistPickerDialog(
    pool: List<Pair<String, Int>>,
    artists: ArtistBook,
    current: String,
    clearLabel: String = "清空",
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
    /** 选「自制」（自己画的，没有画师）。不传就不显示这一项 */
    onSelfMade: (() -> Unit)? = null,
    visible: Boolean = true,
    allowCustom: Boolean = true,
) {
    FullScreenSlideDialog(visible = visible, onDismiss = onDismiss) {
        val allSorted = remember(pool, artists.all) {
            val counts = pool.toMap()
            val aliasesByName = artists.all.associate { it.name to it.aliases }
            val names = linkedSetOf<String>()
            artists.all.forEach { names.add(it.name) }
            pool.forEach { names.add(it.first) }
            val collator = Collator.getInstance(Locale.CHINA)
            names.map { name -> Triple(name, counts[name] ?: 0, aliasesByName[name].orEmpty()) }
                .sortedWith { a, b -> collator.compare(a.first, b.first) }
        }

        var query by remember { mutableStateOf("") }
        val q = query.trim()
        val filtered = remember(allSorted, q) {
            if (q.isEmpty()) {
                allSorted
            } else {
                allSorted.filter { (name, _, aliases) ->
                    name.contains(q, ignoreCase = true) ||
                        aliases.any { it.contains(q, ignoreCase = true) }
                }
            }
        }
        val grouped = remember(filtered) { groupByInitial(filtered) { it.first } }
        val hasExactInPool = remember(allSorted, q) {
            q.isNotEmpty() && allSorted.any { it.first.equals(q, ignoreCase = true) }
        }

        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIconButton(GI.Back, onClick = onDismiss, background = Color.Transparent)
                Spacer(Modifier.width(Space.xs))
                Text("画师", style = T.titleSm, color = Paper, modifier = Modifier.weight(1f))
                if (onSelfMade != null) {
                    TextButton(onClick = onSelfMade) {
                        Text("自制", style = T.label, color = Accent)
                    }
                }
                if (current.isNotBlank()) {
                    TextButton(onClick = { onPick("") }) {
                        Text(clearLabel, style = T.label, color = Muted)
                    }
                }
            }

            FullScreenSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = "搜索已有画师（共 ${allSorted.size} 位）",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )

            if (allowCustom && q.isNotEmpty() && !hasExactInPool) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentC)
                        .clickable { onPick(q) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GIcon(GI.Plus, Accent, size = 15.dp, strokeWidth = 2f)
                    Spacer(Modifier.width(Space.s))
                    Text(
                        "使用新画师「$q」",
                        style = T.body,
                        color = Accent,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            if (allSorted.isEmpty()) {
                Text(
                    if (allowCustom) "库里还没有画师，在上面输入就是新建" else "库里还没有画师",
                    style = T.bodySm,
                    color = Muted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                )
            } else if (filtered.isEmpty()) {
                Text(
                    if (allowCustom) "没有匹配的已有画师，直接点上面那一行就是新建" else "没有匹配的画师",
                    style = T.bodySm,
                    color = Muted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                )
            } else {
                ArtistIndexedList(
                    grouped = grouped,
                    keyPrefix = "sa",
                    isSelected = { it == current.trim() },
                    showIndexRail = q.isEmpty(),
                    modifier = Modifier.weight(1f),
                    onPick = onPick,
                )
            }
        }
    }
}

/**
 * 多画师选择页（全屏自底向上滑入，支持单人或多人合作，保留选中先后顺序，首项为主画师）。
 * 搜索框同时承担新建框：搜不到的名字直接点「添加新画师「xxx」」加入已选。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MultiArtistPickerDialog(
    pool: List<Pair<String, Int>>,
    artists: ArtistBook,
    current: List<String>,
    clearLabel: String = "清空",
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
    onSelfMade: (() -> Unit)? = null,
    visible: Boolean = true,
) {
    FullScreenSlideDialog(visible = visible, onDismiss = onDismiss) {
        var picked by remember(current) { mutableStateOf(current.map { it.trim() }.filter { it.isNotEmpty() }.distinct()) }
        var query by remember { mutableStateOf("") }

        val allSorted = remember(pool, artists.all, picked) {
            val counts = pool.toMap()
            val aliasesByName = artists.all.associate { it.name to it.aliases }
            val names = linkedSetOf<String>()
            artists.all.forEach { names.add(it.name) }
            pool.forEach { names.add(it.first) }
            picked.forEach { names.add(it) }
            val collator = Collator.getInstance(Locale.CHINA)
            names.map { name -> Triple(name, counts[name] ?: 0, aliasesByName[name].orEmpty()) }
                .sortedWith { a, b -> collator.compare(a.first, b.first) }
        }

        val q = query.trim()
        val filtered = remember(allSorted, q) {
            if (q.isEmpty()) allSorted
            else allSorted.filter { (name, _, aliases) ->
                name.contains(q, ignoreCase = true) || aliases.any { it.contains(q, ignoreCase = true) }
            }
        }
        val grouped = remember(filtered) { groupByInitial(filtered) { it.first } }
        val hasExactInPool = remember(allSorted, q) {
            q.isNotEmpty() && allSorted.any { it.first.equals(q, ignoreCase = true) }
        }
        val pickedSet = remember(picked) { picked.toSet() }

        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIconButton(GI.Back, onClick = onDismiss, background = Color.Transparent)
                Spacer(Modifier.width(Space.xs))
                Text("画师", style = T.titleSm, color = Paper, modifier = Modifier.weight(1f))
                if (onSelfMade != null) {
                    TextButton(onClick = onSelfMade) {
                        Text("自制", style = T.label, color = Accent)
                    }
                }
                if (picked.isNotEmpty()) {
                    TextButton(onClick = { picked = emptyList() }) {
                        Text(clearLabel, style = T.label, color = Muted)
                    }
                }
                TextButton(onClick = { onConfirm(picked) }) {
                    Text(
                        if (picked.isEmpty()) "确定" else "确定 (${picked.size})",
                        style = T.label,
                        color = Accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            FullScreenSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = "搜索或输入新画师（共 ${allSorted.size} 位）",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )

            if (picked.isNotEmpty()) {
                FlowRow(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    picked.forEachIndexed { idx, name ->
                        Text(
                            if (picked.size > 1) "${idx + 1}. $name  ×" else "$name  ×",
                            style = T.bodySm,
                            color = Accent,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(AccentC)
                                .border(1.dp, AccentC2, RoundedCornerShape(10.dp))
                                .clickable { picked = picked - name }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            if (q.isNotEmpty() && !hasExactInPool) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentC)
                        .clickable {
                            if (q !in pickedSet) picked = picked + q
                            query = ""
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GIcon(GI.Plus, Accent, size = 15.dp, strokeWidth = 2f)
                    Spacer(Modifier.width(Space.s))
                    Text(
                        "添加新画师「$q」",
                        style = T.body,
                        color = Accent,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            if (allSorted.isEmpty()) {
                Text(
                    "库里还没有画师，在上面输入就是新建",
                    style = T.bodySm,
                    color = Muted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                )
            } else if (filtered.isEmpty()) {
                Text(
                    "没有匹配的已有画师，直接点上面那一行加入",
                    style = T.bodySm,
                    color = Muted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                )
            } else {
                ArtistIndexedList(
                    grouped = grouped,
                    keyPrefix = "ma",
                    isSelected = { it in pickedSet },
                    showIndexRail = q.isEmpty(),
                    modifier = Modifier.weight(1f),
                    onPick = { name ->
                        val on = name in pickedSet
                        picked = if (on) picked - name else picked + name
                        if (!on && q.isNotEmpty()) query = ""
                    },
                )
            }
        }
    }
}

/**
 * 合作稿（≥2 位画师）的各自金额分摊输入卡：
 * 支持自行填写每位画师的整数元份额（0 有效），支持「按总价均摊」与「合计同步到总价」。
 */
@Composable
internal fun ArtistSharesCard(
    artists: List<String>,
    shareTexts: Map<String, String>,
    totalPriceText: String,
    onShareChange: (artistName: String, rawDigits: String) -> Unit,
    onSplitEvenly: () -> Unit,
    onSyncTotalFromSum: (Long) -> Unit,
) {
    if (artists.size < 2) return
    val totalVal = totalPriceText.trim().toLongOrNull()
    val parsedShares = artists.mapNotNull { n -> shareTexts[n]?.trim()?.toLongOrNull()?.let { n to it } }.toMap()
    val explicitSum = parsedShares.values.sum()
    val unallocated = artists.filterNot { parsedShares.containsKey(it) }
    val remPerArtist = if (totalVal != null && unallocated.isNotEmpty()) {
        val rem = (totalVal - explicitSum).coerceAtLeast(0L)
        val per = rem / unallocated.size
        unallocated.mapIndexed { i, n -> n to (if (i == 0) rem - per * (unallocated.size - 1) else per) }.toMap()
    } else emptyMap()

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "合作画师各自金额（元）",
                style = T.micro,
                color = Muted,
                modifier = Modifier.weight(1f),
            )
            if (totalVal != null) {
                Text(
                    "按总价均摊",
                    style = T.micro,
                    color = Accent,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AccentC)
                        .clickable(onClick = onSplitEvenly)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        artists.forEachIndexed { idx, name ->
            val txt = shareTexts[name].orEmpty()
            val hint = remPerArtist[name]?.let { "自动 ¥$it" } ?: "选填"
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${idx + 1}. $name",
                    style = T.bodySm,
                    color = Paper,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(Space.s))
                Row(
                    Modifier
                        .width(112.dp)
                        .height(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CHigh)
                        .border(1.dp, Outline, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("¥", style = T.micro, color = Muted)
                    Spacer(Modifier.width(4.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (txt.isEmpty()) {
                            Text(hint, style = T.micro, color = Muted, maxLines = 1)
                        }
                        BasicTextField(
                            value = txt,
                            onValueChange = { onShareChange(name, it.filter(Char::isDigit).take(8)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = T.bodySm.copy(color = Paper),
                            cursorBrush = SolidColor(Accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
        if (parsedShares.size == artists.size && totalVal != explicitSum) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(AmberC)
                    .clickable { onSyncTotalFromSum(explicitSum) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (totalVal == null) "分账合计 ¥$explicitSum · 点此填入总价"
                    else "分账合计 ¥$explicitSum（总价 ¥$totalVal）· 点此同步总价",
                    style = T.micro,
                    color = Amber,
                )
            }
        }
    }
}
