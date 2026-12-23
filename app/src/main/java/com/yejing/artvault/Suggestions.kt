package com.yejing.artvault

import android.icu.text.AlphabeticIndex
import android.icu.util.ULocale
import android.view.ViewGroup
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.MatchControls
import com.yejing.artvault.ui.component.RoundIconButton
import com.yejing.artvault.ui.component.TagLabel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

/* ────────────────────────────────────────────────────────────────
 * 表单里的「已有值」候选。
 *
 * 目的只有一个：**别让同一个画师 / 同一个标签被写成两种字**。
 * 手打「忍 」和「忍」、手打「半身」和「半身像」都会让统计和筛选裂成两半，
 * 而这类错数据事后极难发现，所以一律优先引导从已存在的值里挑。
 * ──────────────────────────────────────────────────────────────── */

// tagList / toggleTag 已迁入 :core/Library.kt 共享

/** 角色分组的小标题（世界观名）：比 Label 轻，不抢视觉 */
@Composable
internal fun GroupHint(text: String) {
    Spacer(Modifier.height(7.dp))
    Text(text, style = T.micro, color = Muted, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(5.dp))
}

private val alphaIndex by lazy {
    runCatching {
        AlphabeticIndex<Unit>(ULocale.SIMPLIFIED_CHINESE).buildImmutableIndex()
    }.getOrNull()
}

private val pinyinAnchors = listOf(
    '阿' to "A", '八' to "B", '擦' to "C", '搭' to "D", '蛾' to "E",
    '发' to "F", '噶' to "G", '哈' to "H", '击' to "J", '喀' to "K",
    '垃' to "L", '妈' to "M", '拿' to "N", '哦' to "O", '啪' to "P",
    '期' to "Q", '然' to "R", '撒' to "S", '塌' to "T", '挖' to "W",
    '昔' to "X", '压' to "Y", '匝' to "Z",
)

private fun pinyinInitialFallback(ch: Char): String {
    if (ch.code !in 0x4E00..0x9FFF) return "#"
    val collator = Collator.getInstance(Locale.CHINA)
    val s = ch.toString()
    if (collator.compare(s, "阿") < 0) return "#"
    for (i in pinyinAnchors.indices.reversed()) {
        if (collator.compare(s, pinyinAnchors[i].first.toString()) >= 0) {
            return pinyinAnchors[i].second
        }
    }
    return "#"
}

/** 取名称的首字母分组键：英文 A–Z、中文按拼音首字母 A–Z，其余归 `#` */
internal fun initialLetterOf(name: String): String {
    val t = name.trim()
    if (t.isEmpty()) return "#"
    val c = t[0]
    if (c in 'a'..'z' || c in 'A'..'Z') return c.uppercaseChar().toString()
    val label = runCatching {
        alphaIndex?.let { idx -> idx.getBucket(idx.getBucketIndex(t))?.label }
    }.getOrNull()
    if (label != null && label.length == 1 && label[0] in 'A'..'Z') return label
    return pinyinInitialFallback(c)
}

/** 按首字母（A–Z 在前，`#` 在末）分组，组内按中英文拼音 / 字母升序排列 */
internal fun <T> groupByInitial(items: List<T>, nameOf: (T) -> String): List<Pair<String, List<T>>> {
    if (items.isEmpty()) return emptyList()
    val collator = Collator.getInstance(Locale.CHINA)
    val sorted = items.sortedWith { a, b -> collator.compare(nameOf(a), nameOf(b)) }
    val buckets = linkedMapOf<String, MutableList<T>>()
    for (item in sorted) {
        val key = initialLetterOf(nameOf(item))
        buckets.getOrPut(key) { ArrayList() }.add(item)
    }
    return buckets.entries
        .sortedWith(compareBy<Map.Entry<String, MutableList<T>>> { it.key == "#" }.thenBy { it.key })
        .map { it.key to it.value }
}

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
 * 全屏自底向上滑入/下滑退场宿主（全程在 [FixedMotionScale] 下驱动）：
 * - 退场时先等待两帧，让下层列表完成筛选与回顶重绘后再下滑揭示，杜绝旧画面闪现；
 * - 未挂载时不组合内容，零常驻开销。
 */
@Composable
internal fun FullScreenSlideDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    var mounted by remember { mutableStateOf(visible) }
    val anim = remember { Animatable(0f) }

    if (visible && !mounted) mounted = true

    LaunchedEffect(visible) {
        if (visible) {
            mounted = true
            withContext(FixedMotionScale) {
                anim.animateTo(1f, tween(240, easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)))
            }
        } else if (mounted) {
            withFrameNanos {}
            withFrameNanos {}
            withContext(FixedMotionScale) {
                anim.animateTo(0f, tween(190, easing = FastOutSlowInEasing))
            }
            mounted = false
        }
    }

    if (!mounted) return

    val p = anim.value
    val isDark = ThemeState.palette.isDark
    Dialog(
        onDismissRequest = { if (visible) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                w.setDimAmount(0f)
                w.setBackgroundDrawableResource(android.R.color.transparent)
                w.setWindowAnimations(0)
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                WindowCompat.setDecorFitsSystemWindows(w, false)
                val ctrl = WindowCompat.getInsetsController(w, view)
                ctrl.isAppearanceLightStatusBars = !isDark
                ctrl.isAppearanceLightNavigationBars = !isDark
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = (0.28f * p).coerceIn(0f, 0.28f))),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = (1f - p) * size.height
                    }
                    .background(Ink)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                content()
            }
        }
    }
}

@Composable
internal fun FullScreenSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CardBg)
            .border(1.dp, Outline, RoundedCornerShape(12.dp))
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GIcon(GI.Search, Muted, size = 16.dp, strokeWidth = 1.8f)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(
                    placeholder,
                    style = T.body,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = T.body.copy(color = Paper),
                cursorBrush = SolidColor(Accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Spacer(Modifier.width(Space.xs))
            Box(
                Modifier
                    .clip(CircleShape)
                    .clickable { onQueryChange("") }
                    .padding(5.dp),
            ) {
                GIcon(GI.Close, Muted, size = 14.dp, strokeWidth = 2f)
            }
        }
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

/**
 * 标签分组的「适用角色范围」设置弹窗：可设为「全局通用」或「仅对指定角色出场的稿件生效」。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagGroupRoleScopeDialog(
    group: TagGroup,
    tax: Taxonomy,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    var globalMode by remember(group.id, group.roleIds) { mutableStateOf(group.roleIds.isEmpty()) }
    var pickedRoleIds by remember(group.id, group.roleIds) {
        mutableStateOf(group.roleIds.filter { rid -> tax.roles.any { it.id == rid } }.toSet())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("分组适用范围 · ${group.name}", style = T.titleSm, color = Paper) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "选择「仅对指定角色生效」后，此分组的「待补标」最少标签数规则只对有对应角色出场的稿件生效；未包含这些角色的稿件不要求打此分组标签。",
                    style = T.micro,
                    color = Muted,
                )
                AppSpringSegmentBar(
                    labels = listOf("全局通用", "指定角色"),
                    selectedIndex = if (globalMode) 0 else 1,
                    onSelect = { globalMode = it == 0 },
                    height = 38.dp,
                )
                if (!globalMode) {
                    if (tax.roles.isEmpty()) {
                        Text("库里还没有创建角色，请先在「分类 → 世界观·角色」里新建。", style = T.micro, color = Amber)
                    } else {
                        val groups = buildList {
                            tax.worlds.forEach { w ->
                                val rs = tax.rolesOf(w.id)
                                if (rs.isNotEmpty()) add(w.name to rs)
                            }
                            val loose = tax.roles.filter { it.worldId == null }
                            if (loose.isNotEmpty()) add("未归入世界观" to loose)
                        }
                        groups.forEach { (gTitle, rs) ->
                            GroupHint(gTitle)
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Ink),
                            ) {
                                rs.forEachIndexed { idx, r ->
                                    if (idx > 0) HairLine(Modifier.padding(horizontal = 12.dp), color = OutlineSoft)
                                    val on = r.id in pickedRoleIds
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 44.dp)
                                            .clickable {
                                                pickedRoleIds = if (on) pickedRoleIds - r.id else pickedRoleIds + r.id
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RelationAvatar(tax, r, Modifier.size(26.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            r.name,
                                            style = T.bodySm,
                                            color = if (on) Accent else Paper,
                                            fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (on) GIcon(GI.Check, Accent, size = 16.dp, strokeWidth = 2f)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = globalMode || pickedRoleIds.isNotEmpty(),
                onClick = {
                    val ordered = if (globalMode) emptyList() else tax.roles.map { it.id }.filter { it in pickedRoleIds }
                    onConfirm(ordered)
                },
            ) {
                Text(
                    "保存",
                    style = T.body,
                    color = if (globalMode || pickedRoleIds.isNotEmpty()) Accent else Muted,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = T.body, color = Muted)
            }
        },
    )
}

/** 标签字段：点开二级弹窗，搜索框同时就是新建框（多选） */
@Composable
internal fun TagField(
    selected: List<String>,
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
            if (selected.isEmpty()) placeholder else selected.joinToString(" · "),
            style = T.bodySm,
            color = if (selected.isEmpty()) Muted else Paper,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected.isNotEmpty()) {
            Spacer(Modifier.width(Space.xs))
            Text("${selected.size}", style = T.num, color = Accent)
        }
        Spacer(Modifier.width(Space.xxs))
        GIcon(GI.ChevronRight, Muted, size = 15.dp, strokeWidth = 1.8f)
    }
}

private data class TagDialogSection(
    val key: String,
    val label: String,
    val roleScopeHint: String? = null,
    val muted: Boolean,
    val items: List<Triple<String, Int, List<String>>>,
)

internal data class TagFilterSelection(
    val included: Set<String> = emptySet(),
    val excluded: Set<String> = emptySet(),
    val matchAll: Boolean = false,
) {
    val active: Boolean get() = included.isNotEmpty() || excluded.isNotEmpty()
    val count: Int get() = included.size + excluded.size

    fun matches(artTags: List<String>): Boolean {
        if (included.isNotEmpty()) {
            val ok = if (matchAll) included.all { it in artTags } else included.any { it in artTags }
            if (!ok) return false
        }
        if (excluded.isNotEmpty() && excluded.any { it in artTags }) return false
        return true
    }

    fun summary(): String {
        val parts = ArrayList<String>(2)
        if (included.isNotEmpty()) {
            val sep = if (matchAll) " 且 " else " / "
            val head = included.take(2).joinToString(sep) { "#$it" }
            parts += if (included.size > 2) "$head +${included.size - 2}" else head
        }
        if (excluded.isNotEmpty()) {
            val first = excluded.first()
            parts += if (excluded.size == 1) "排除 #$first" else "排除 ${excluded.size} 个"
        }
        return parts.joinToString(" · ")
    }
}

/**
 * 全屏标签筛选页（复用筛选页「标签」Tab 交互：任一 OR / 全含 AND / 排除 + 分组折叠 + 实时命中件数）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagFilterDialog(
    pool: List<Pair<String, Int>>,
    tags: TagBook,
    current: TagFilterSelection,
    title: String,
    visible: Boolean,
    onDismiss: () -> Unit,
    onApply: (TagFilterSelection) -> Unit,
    previewMatchCount: ((TagFilterSelection) -> Int)? = null,
    tax: Taxonomy? = null,
    activeRoleIds: Set<String> = emptySet(),
    autoFoldIrrelevantRoles: Boolean = true,
) {
    FullScreenSlideDialog(visible = visible, onDismiss = onDismiss) {
        var included by remember(current) { mutableStateOf(current.included) }
        var excluded by remember(current) { mutableStateOf(current.excluded) }
        var matchAll by remember(current) { mutableStateOf(current.matchAll) }
        var includeMode by remember(current) {
            mutableStateOf(!(current.included.isEmpty() && current.excluded.isNotEmpty()))
        }
        var query by remember { mutableStateOf("") }
        var showCounts by rememberSaveable { mutableStateOf(true) }
        val listState = rememberLazyListState()

        val draft = TagFilterSelection(included = included, excluded = excluded, matchAll = matchAll)
        val previewCount = remember(draft, previewMatchCount) { previewMatchCount?.invoke(draft) }

        val allSorted = remember(pool, tags.all, included, excluded) {
            val counts = pool.toMap()
            val aliasesByName = tags.all.associate { it.name to it.aliases }
            val names = linkedSetOf<String>()
            pool.forEach { names.add(it.first) }
            included.forEach { names.add(it) }
            excluded.forEach { names.add(it) }
            val collator = Collator.getInstance(Locale.CHINA)
            names.map { name -> Triple(name, counts[name] ?: 0, aliasesByName[name].orEmpty()) }
                .sortedWith { a, b -> collator.compare(a.first, b.first) }
        }

        val gidByName = remember(tags.all) { tags.all.associate { it.name to it.groupId } }
        fun isIrrelevantGroup(g: TagGroup): Boolean =
            g.roleIds.isNotEmpty() && activeRoleIds.none { it in g.roleIds }

        val baseSections = remember(allSorted, tags.groups, tags.all, activeRoleIds, autoFoldIrrelevantRoles) {
            val byGroup = LinkedHashMap<String, MutableList<Triple<String, Int, List<String>>>>()
            tags.groups.forEach { g -> byGroup[g.id] = ArrayList() }
            val ungrouped = ArrayList<Triple<String, Int, List<String>>>()
            allSorted.forEach { item ->
                val gid = gidByName[item.first]
                val bucket = if (gid != null) byGroup[gid] else null
                if (bucket != null) bucket.add(item) else ungrouped.add(item)
            }
            val curRoleGroups = ArrayList<TagDialogSection>()
            val generalGroups = ArrayList<TagDialogSection>()
            val irrelevantGroups = ArrayList<TagDialogSection>()
            tags.groups.forEach { g ->
                val items = byGroup[g.id].orEmpty()
                if (items.isNotEmpty()) {
                    val scopeHint = if (g.roleIds.isNotEmpty()) {
                        val rNames = tax?.let { tx -> g.roleIds.mapNotNull { tx.roleName(it) } }.orEmpty()
                        if (rNames.isNotEmpty()) rNames.joinToString("·") else "指定角色"
                    } else null
                    val isCurRole = g.roleIds.isNotEmpty() && activeRoleIds.any { it in g.roleIds }
                    val irr = isIrrelevantGroup(g)
                    val sec = TagDialogSection(
                        key = "grp:${g.id}",
                        label = g.name,
                        roleScopeHint = scopeHint,
                        muted = irr && autoFoldIrrelevantRoles,
                        items = items,
                    )
                    when {
                        isCurRole -> curRoleGroups += sec
                        irr && autoFoldIrrelevantRoles -> irrelevantGroups += sec
                        else -> generalGroups += sec
                    }
                }
            }
            val hasRealGroups = curRoleGroups.isNotEmpty() || generalGroups.isNotEmpty() || irrelevantGroups.isNotEmpty()
            buildList {
                addAll(curRoleGroups)
                addAll(generalGroups)
                if (ungrouped.isNotEmpty()) {
                    add(
                        TagDialogSection(
                            key = "grp:__ungrouped__",
                            label = if (hasRealGroups) "未分组" else "",
                            muted = false,
                            items = ungrouped,
                        ),
                    )
                }
                addAll(irrelevantGroups)
            }
        }

        var collapsedKeys by remember(autoFoldIrrelevantRoles, activeRoleIds, tags.groups) {
            mutableStateOf(
                baseSections.filter { it.muted }.mapTo(HashSet()) { it.key }.toSet(),
            )
        }

        val q = query.trim()
        val visibleSections = remember(baseSections, q) {
            if (q.isEmpty()) baseSections
            else baseSections.mapNotNull { sec ->
                val groupMatched = sec.label.isNotBlank() && sec.label.contains(q, ignoreCase = true)
                val list = if (groupMatched) sec.items else sec.items.filter { (name, _, aliases) ->
                    name.contains(q, ignoreCase = true) || aliases.any { it.contains(q, ignoreCase = true) }
                }
                if (list.isEmpty()) null else sec.copy(items = list)
            }
        }

        val collapsibleKeys = remember(baseSections) {
            baseSections.filter { it.label.isNotBlank() }.map { it.key }.toSet()
        }
        val allCollapsed = collapsibleKeys.isNotEmpty() && collapsibleKeys.all { it in collapsedKeys }
        val hasCurPicked = if (includeMode) included.isNotEmpty() else excluded.isNotEmpty()

        LaunchedEffect(q) { listState.scrollToItem(0) }

        fun toggleTag(name: String) {
            if (includeMode) {
                if (name in included) {
                    included = included - name
                } else {
                    included = included + name
                    excluded = excluded - name
                }
            } else {
                if (name in excluded) {
                    excluded = excluded - name
                } else {
                    excluded = excluded + name
                    included = included - name
                }
            }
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
                Text(
                    title,
                    style = T.titleSm,
                    color = Paper,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (draft.active) {
                    TextButton(onClick = {
                        included = emptySet()
                        excluded = emptySet()
                        matchAll = false
                        includeMode = true
                    }) {
                        Text("重置", style = T.label, color = Muted)
                    }
                }
                TextButton(onClick = { onApply(draft) }) {
                    val actionLabel = when {
                        previewCount != null -> "查看 $previewCount 件"
                        draft.active -> "应用 (${draft.count})"
                        else -> "确定"
                    }
                    Text(actionLabel, style = T.label, color = Accent, fontWeight = FontWeight.SemiBold)
                }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 15.dp),
            ) {
                Spacer(Modifier.height(6.dp))
                MatchControls(
                    choices = listOf("任一  OR", "全含  AND"),
                    current = if (matchAll) 1 else 0,
                    excluding = !includeMode,
                    setOperator = { op ->
                        includeMode = true
                        matchAll = (op == 1)
                    },
                    toggleExclusion = { includeMode = !includeMode },
                )
                Spacer(Modifier.height(10.dp))
                FullScreenSearchBar(query, { query = it }, "搜索标签、别名或分组")

                Row(
                    Modifier.fillMaxWidth().heightIn(min = 42.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (showCounts) "隐藏件数" else "显示件数",
                        style = T.label,
                        color = OnMid,
                        modifier = Modifier.clickable { showCounts = !showCounts }.padding(vertical = 9.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    if (collapsibleKeys.isNotEmpty() && q.isEmpty()) {
                        Text(
                            if (allCollapsed) "全部展开" else "全部折叠",
                            style = T.label,
                            color = OnMid,
                            modifier = Modifier
                                .clickable {
                                    collapsedKeys = if (allCollapsed) emptySet() else collapsibleKeys
                                }
                                .padding(8.dp),
                        )
                    }
                    if (hasCurPicked) {
                        Text(
                            if (includeMode) "清除包含" else "清除排除",
                            style = T.label,
                            color = if (includeMode) Accent else Warn,
                            modifier = Modifier
                                .clickable {
                                    if (includeMode) included = emptySet() else excluded = emptySet()
                                }
                                .padding(8.dp),
                        )
                    }
                }

                if (draft.active) {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        included.forEach { name ->
                            Text(
                                "#$name  ×",
                                style = T.bodySm,
                                color = Accent,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(AccentC)
                                    .border(1.dp, AccentC2, RoundedCornerShape(10.dp))
                                    .clickable { included = included - name }
                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                            )
                        }
                        excluded.forEach { name ->
                            Text(
                                "排除 #$name  ×",
                                style = T.bodySm,
                                color = Warn,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(WarnC)
                                    .border(1.dp, Warn.copy(alpha = 0.36f), RoundedCornerShape(10.dp))
                                    .clickable { excluded = excluded - name }
                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                if (allSorted.isEmpty()) {
                    Text(
                        "当前范围内暂无可用标签",
                        style = T.bodySm,
                        color = Muted,
                        modifier = Modifier.padding(vertical = 20.dp),
                    )
                } else {
                    LazyColumn(
                        Modifier.fillMaxWidth().weight(1f),
                        state = listState,
                        contentPadding = PaddingValues(bottom = 20.dp),
                    ) {
                        if (visibleSections.isEmpty()) {
                            item(key = "empty_match") {
                                Text("没有匹配的标签", color = Muted, style = T.bodySm, modifier = Modifier.padding(vertical = 12.dp))
                            }
                        }
                        visibleSections.forEach { sec ->
                            val folded = sec.key in collapsedKeys && q.isEmpty()
                            val hasSelected = sec.items.any { it.first in included || it.first in excluded }
                            if (sec.label.isNotBlank()) {
                                item(key = "heading:${sec.key}") {
                                    HairLine(color = OutlineSoft)
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clickable(enabled = q.isEmpty()) {
                                                collapsedKeys = if (folded) collapsedKeys - sec.key else collapsedKeys + sec.key
                                            },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (q.isEmpty()) {
                                            GIcon(
                                                if (folded) GI.ChevronRight else GI.ChevronDown,
                                                Muted,
                                                size = 15.dp,
                                            )
                                        }
                                        Text(
                                            sec.label,
                                            color = if (sec.muted) Muted else Paper,
                                            style = T.bodySm,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 6.dp),
                                        )
                                        sec.roleScopeHint?.let { hint ->
                                            Text(
                                                hint,
                                                style = T.micro,
                                                color = Muted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                        } ?: Spacer(Modifier.weight(1f))
                                        if (folded && hasSelected) {
                                            Text("已选", style = T.label, color = Accent)
                                        }
                                    }
                                }
                            }
                            if (!folded) {
                                item(key = "labels:${sec.key}") {
                                    FlowRow(
                                        Modifier.fillMaxWidth().padding(bottom = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        sec.items.forEach { (name, count, _) ->
                                            TagLabel(
                                                name = name,
                                                selected = name in included,
                                                excluded = name in excluded,
                                                count = count.takeIf { showCounts && count > 0 },
                                            ) { toggleTag(name) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 标签选择器（全屏 / 内嵌通用，复用筛选页的分组折叠 + 全宽 TagLabel 布局）：
 * - 独立打开时走全屏滑入页面，彻底避免窄弹窗挤压胶囊宽度；
 * - 顶部：搜索框（匹配标签名、别名与分组名，支持一键新建）+ 显示件数 / 全部折叠。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagPicker(
    pool: List<Pair<String, Int>>,
    tags: TagBook,
    current: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
    title: String = "标签",
    onlyFromPool: Boolean = false,
    allowCreate: Boolean = true,
    tax: Taxonomy? = null,
    activeRoleIds: Set<String> = emptySet(),
    autoFoldIrrelevantRoles: Boolean = false,
    embedded: Boolean = false,
    showFrequent: Boolean = false,
    visible: Boolean = true,
) {
    TagPickerFrame(embedded, visible, onDismiss) {
        var draft by remember(current) { mutableStateOf(current.distinct()) }
        val picked = if (embedded) current else draft
        // 高级筛选的长名单通过「仅看已选」核对，避免固定的已选区挤掉整个候选列表。
        val reviewable = !allowCreate && !embedded
        var onlyPicked by remember { mutableStateOf(false) }
        fun updatePicked(next: List<String>) {
            if (next.isEmpty()) onlyPicked = false
            if (embedded) onConfirm(next) else draft = next
        }
        var query by remember { mutableStateOf("") }
        var showCounts by rememberSaveable { mutableStateOf(false) }
        val listState = rememberLazyListState()
        val focusManager = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current

        val allSorted = remember(pool, tags.all, picked, onlyFromPool) {
            val counts = pool.toMap()
            val aliasesByName = tags.all.associate { it.name to it.aliases }
            val names = linkedSetOf<String>()
            if (!onlyFromPool) {
                tags.all.forEach { names.add(it.name) }
            }
            pool.forEach { names.add(it.first) }
            picked.forEach { names.add(it) }
            val collator = Collator.getInstance(Locale.CHINA)
            names.map { name -> Triple(name, counts[name] ?: 0, aliasesByName[name].orEmpty()) }
                .sortedWith { a, b -> collator.compare(a.first, b.first) }
        }

        val groupById = remember(tags.groups) { tags.groups.associateBy { it.id } }
        val gidByName = remember(tags.all) { tags.all.associate { it.name to it.groupId } }

        fun isIrrelevantGroup(g: TagGroup): Boolean =
            g.roleIds.isNotEmpty() && activeRoleIds.none { it in g.roleIds }

        val baseSections = remember(allSorted, tags.groups, tags.all, activeRoleIds, autoFoldIrrelevantRoles, showFrequent) {
            val byGroup = LinkedHashMap<String, MutableList<Triple<String, Int, List<String>>>>()
            tags.groups.forEach { g -> byGroup[g.id] = ArrayList() }
            val ungrouped = ArrayList<Triple<String, Int, List<String>>>()
            allSorted.forEach { item ->
                val gid = gidByName[item.first]
                val bucket = if (gid != null) byGroup[gid] else null
                if (bucket != null) bucket.add(item) else ungrouped.add(item)
            }

            val favItems = if (!showFrequent) emptyList() else allSorted
                .filter { item ->
                    val g = gidByName[item.first]?.let { groupById[it] }
                    g == null || !isIrrelevantGroup(g)
                }
                .sortedWith(compareByDescending<Triple<String, Int, List<String>>> { it.second }.thenBy { it.first })
                .take(20)

            val curRoleGroups = ArrayList<TagDialogSection>()
            val generalGroups = ArrayList<TagDialogSection>()
            val irrelevantGroups = ArrayList<TagDialogSection>()
            tags.groups.forEach { g ->
                val items = byGroup[g.id].orEmpty()
                if (items.isNotEmpty()) {
                    val scopeHint = if (g.roleIds.isNotEmpty()) {
                        val rNames = tax?.let { tx -> g.roleIds.mapNotNull { tx.roleName(it) } }.orEmpty()
                        if (rNames.isNotEmpty()) rNames.joinToString("·") else "指定角色"
                    } else null
                    val isCurRole = g.roleIds.isNotEmpty() && activeRoleIds.any { it in g.roleIds }
                    val irr = isIrrelevantGroup(g)
                    val sec = TagDialogSection(
                        key = "grp:${g.id}",
                        label = g.name,
                        roleScopeHint = scopeHint,
                        muted = irr && autoFoldIrrelevantRoles,
                        items = items,
                    )
                    when {
                        isCurRole -> curRoleGroups += sec
                        irr && autoFoldIrrelevantRoles -> irrelevantGroups += sec
                        else -> generalGroups += sec
                    }
                }
            }

            val hasRealGroups = curRoleGroups.isNotEmpty() || generalGroups.isNotEmpty() || irrelevantGroups.isNotEmpty()
            buildList {
                if (showFrequent && favItems.isNotEmpty()) {
                    add(TagDialogSection("__fav__", "常用", roleScopeHint = "高频 ${favItems.size}", muted = false, items = favItems))
                }
                addAll(curRoleGroups)
                addAll(generalGroups)
                if (ungrouped.isNotEmpty()) {
                    add(
                        TagDialogSection(
                            key = "grp:__ungrouped__",
                            label = if (hasRealGroups || (showFrequent && favItems.isNotEmpty())) "未分组" else "",
                            muted = false,
                            items = ungrouped,
                        ),
                    )
                }
                addAll(irrelevantGroups)
            }
        }

        var collapsedKeys by remember(autoFoldIrrelevantRoles, activeRoleIds, tags.groups) {
            mutableStateOf(
                baseSections.filter { it.muted }.mapTo(HashSet()) { it.key }.toSet(),
            )
        }

        val q = query.trim()
        val pickedSet = remember(picked) { picked.toSet() }
        val sections = remember(onlyPicked, pickedSet, allSorted, baseSections) {
            if (onlyPicked) listOf(TagDialogSection("__picked__", "", muted = false, items = allSorted.filter { it.first in pickedSet }))
            else baseSections
        }
        val visibleSections = remember(sections, q) {
            if (q.isEmpty()) sections
            else sections.mapNotNull { sec ->
                if (sec.key == "__fav__") return@mapNotNull null
                val groupMatched = sec.label.isNotBlank() && sec.label.contains(q, ignoreCase = true)
                val list = if (groupMatched) sec.items else sec.items.filter { (name, _, aliases) ->
                    name.contains(q, ignoreCase = true) || aliases.any { it.contains(q, ignoreCase = true) }
                }
                if (list.isEmpty()) null else sec.copy(items = list)
            }
        }

        val collapsibleKeys = remember(baseSections) {
            baseSections.filter { it.label.isNotBlank() }.map { it.key }.toSet()
        }
        val allCollapsed = collapsibleKeys.isNotEmpty() && collapsibleKeys.all { it in collapsedKeys }

        val hasExactInPool = remember(allSorted, q) {
            q.isNotEmpty() && allSorted.any { it.first.equals(q, ignoreCase = true) }
        }
        LaunchedEffect(q, onlyPicked) { listState.scrollToItem(0) }

        fun handleTagClick(name: String) {
            updatePicked(if (name in pickedSet) picked - name else picked + name)
            if (q.isNotEmpty()) {
                query = ""
                focusManager.clearFocus()
                keyboard?.hide()
            }
        }

        if (!embedded) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIconButton(GI.Back, onClick = onDismiss, background = Color.Transparent)
                Spacer(Modifier.width(Space.xs))
                Text(
                    title,
                    style = T.titleSm,
                    color = Paper,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (picked.isNotEmpty()) {
                    TextButton(onClick = { updatePicked(emptyList()) }) {
                        Text("清空", style = T.label, color = Muted)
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
        }

        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = if (embedded) 0.dp else 15.dp),
        ) {
            if (!embedded) Spacer(Modifier.height(4.dp))
            FullScreenSearchBar(query, { query = it }, if (onlyPicked) "搜索已选标签" else "搜索标签、别名或分组")

            Row(
                Modifier.fillMaxWidth().heightIn(min = 42.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (showCounts) "隐藏件数" else "显示件数",
                    style = T.label,
                    color = OnMid,
                    modifier = Modifier.clickable { showCounts = !showCounts }.padding(vertical = 9.dp),
                )
                Spacer(Modifier.weight(1f))
                if (reviewable && picked.isNotEmpty()) {
                    Text(
                        if (onlyPicked) "查看全部" else "仅看已选",
                        style = T.label, color = if (onlyPicked) Accent else OnMid,
                        modifier = Modifier.clickable { onlyPicked = !onlyPicked }.padding(8.dp),
                    )
                }
                if (!onlyPicked && collapsibleKeys.isNotEmpty() && q.isEmpty()) {
                    Text(
                        if (allCollapsed) "全部展开" else "全部折叠",
                        style = T.label,
                        color = OnMid,
                        modifier = Modifier
                            .clickable {
                                collapsedKeys = if (allCollapsed) emptySet() else collapsibleKeys
                            }
                            .padding(8.dp),
                    )
                }
            }

            if (picked.isNotEmpty() && !reviewable) {
                FlowRow(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    picked.forEach { name ->
                        Text(
                            "#$name  ×",
                            style = T.bodySm,
                            color = Accent,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(AccentC)
                                .border(1.dp, AccentC2, RoundedCornerShape(10.dp))
                                .clickable { updatePicked(picked - name) }
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            if (allowCreate && q.isNotEmpty() && !hasExactInPool) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentC)
                        .clickable {
                            if (q !in pickedSet) updatePicked(picked + q)
                            query = ""
                            focusManager.clearFocus()
                            keyboard?.hide()
                        }
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GIcon(GI.Plus, Accent, size = 15.dp, strokeWidth = 2f)
                    Spacer(Modifier.width(Space.s))
                    Text(
                        "添加新标签「$q」",
                        style = T.body,
                        color = Accent,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            if (allSorted.isEmpty()) {
                Text(
                    if (allowCreate) "库里还没有标签，在上面输入即可新建" else "暂无可选标签",
                    style = T.bodySm,
                    color = Muted,
                    modifier = Modifier.padding(vertical = 20.dp),
                )
            } else {
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f),
                    state = listState,
                    contentPadding = PaddingValues(bottom = 20.dp),
                ) {
                    if (visibleSections.isEmpty()) {
                        item(key = "empty_match") {
                            Text("没有匹配的标签", color = Muted, style = T.bodySm, modifier = Modifier.padding(vertical = 12.dp))
                        }
                    }
                    visibleSections.forEach { sec ->
                        val folded = sec.key in collapsedKeys && q.isEmpty()
                        val selCount = sec.items.count { it.first in pickedSet }
                        if (sec.label.isNotBlank()) {
                            item(key = "heading:${sec.key}") {
                                HairLine(color = OutlineSoft)
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clickable(enabled = q.isEmpty()) {
                                            collapsedKeys = if (folded) collapsedKeys - sec.key else collapsedKeys + sec.key
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (q.isEmpty()) {
                                        GIcon(
                                            if (folded) GI.ChevronRight else GI.ChevronDown,
                                            Muted,
                                            size = 15.dp,
                                        )
                                    }
                                    Text(
                                        sec.label,
                                        color = if (sec.muted) Muted else Paper,
                                        style = T.bodySm,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 6.dp),
                                    )
                                    sec.roleScopeHint?.let { hint ->
                                        Text(
                                            hint,
                                            style = T.micro,
                                            color = Muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                    } ?: Spacer(Modifier.weight(1f))
                                    if (folded && selCount > 0) {
                                        Text("已选 $selCount", style = T.label, color = Accent)
                                    }
                                }
                            }
                        }
                        if (!folded) {
                            item(key = "labels:${sec.key}") {
                                FlowRow(
                                    Modifier.fillMaxWidth().padding(bottom = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    sec.items.forEach { (name, count, _) ->
                                        TagLabel(
                                            name = name,
                                            selected = name in pickedSet,
                                            count = count.takeIf { showCounts && count > 0 },
                                        ) { handleTagClick(name) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TagPickerFrame(
    embedded: Boolean,
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    if (embedded) {
        if (visible) Column(Modifier.fillMaxSize(), content = content)
        return
    }
    FullScreenSlideDialog(visible = visible, onDismiss = onDismiss) {
        Column(Modifier.fillMaxSize(), content = content)
    }
}
