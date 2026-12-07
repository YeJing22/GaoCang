package com.yejing.artvault

import android.icu.text.AlphabeticIndex
import android.icu.util.ULocale
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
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
        GIcon(GI.ChevronDown, Muted, size = 14.dp, strokeWidth = 1.8f)
    }
}

/**
 * 画师二级选择弹窗：**一个框干两件事**。
 * - 搜到的：按字母 / 拼音升序排列，顶部搜索过滤（同时匹配别名），点一下直接填入；
 * - 搜不到的：搜索框下方会出现「使用新画师「xxx」」，点它就是新建，
 *   保存稿件时由 `ArtistBook.ensure()` 建档（内联创建，不用先去分类页）。
 *
 * 以前这里还有「选择已有 / 自己填新的」两个页签，同一个框要切两次才能用，2026-11-22 删掉。
 */
@OptIn(ExperimentalFoundationApi::class)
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
) {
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

    // 只有一个输入框：搜到了就点那一行，没搜到就点「使用新画师「xxx」」——新建和搜索是同一个动作。
    // 以前还有个「自己填新的」模式页签，同一个框要切两次才能用，纯属多余（2026-11-22 删）。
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

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text("画师", style = T.titleSm, color = Paper)
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                // 顶部搜索框
                Row(
                        Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CHigh)
                            .border(1.dp, Outline, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(
                                    "搜索已有画师（共 ${allSorted.size} 位）",
                                    style = T.bodySm,
                                    color = Muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = T.bodySm.copy(color = Paper),
                                cursorBrush = SolidColor(Accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (query.isNotEmpty()) {
                            Spacer(Modifier.width(Space.xs))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { query = "" }
                                    .padding(4.dp),
                            ) {
                                GIcon(GI.Close, Muted, size = 14.dp, strokeWidth = 2f)
                            }
                        }
                    }

                    Spacer(Modifier.height(Space.s))

                    if (q.isNotEmpty() && !hasExactInPool) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(AccentC)
                                .clickable { onPick(q) }
                                .padding(horizontal = 13.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            GIcon(GI.Plus, Accent, size = 14.dp, strokeWidth = 2f)
                            Spacer(Modifier.width(Space.xs))
                            Text(
                                "使用新画师「$q」",
                                style = T.bodySm,
                                color = Accent,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(Space.xs))
                    }

                    if (allSorted.isEmpty()) {
                        Text("库里还没有画师，在上面输入就是新建", style = T.micro, color = Muted)
                    } else if (filtered.isEmpty()) {
                        Text("没有匹配的已有画师，直接点上面那一行就是新建", style = T.micro, color = Muted)
                    } else {
                        LazyColumn(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp),
                            verticalArrangement = Arrangement.spacedBy(Space.xs),
                        ) {
                            grouped.forEach { (letter, group) ->
                                stickyHeader(key = "hdr_$letter") {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .background(CardBg)
                                            .padding(top = 4.dp, bottom = 2.dp, start = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            letter,
                                            style = T.micro,
                                            color = Accent,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Spacer(Modifier.width(Space.xs))
                                        Text(
                                            "${group.size}",
                                            style = T.num,
                                            color = Muted,
                                        )
                                    }
                                }
                                items(group, key = { it.first }) { (name, count, _) ->
                                    val on = name == current.trim()
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (on) AccentC else CHigh)
                                            .clickable { onPick(name) }
                                            .padding(horizontal = 13.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            name,
                                            style = T.bodySm,
                                            color = if (on) Accent else Paper,
                                            fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (count > 0) {
                                            Spacer(Modifier.width(Space.s))
                                            Text(
                                                "$count 件",
                                                style = T.micro,
                                                color = if (on) Accent else Muted,
                                            )
                                        }
                                        if (on) {
                                            Spacer(Modifier.width(Space.xs))
                                            GIcon(GI.Check, Accent, size = 14.dp, strokeWidth = 2f)
                                        }
                                    }
                                }
                            }
                        }
                    }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = T.label, color = Muted)
            }
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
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
        },
    )
}

/**
 * 多画师选择弹窗（支持单人或多人合作，保留选中先后顺序，首项为主画师）。
 * 搜索框同时承担新建框：搜不到的名字直接点「添加新画师「xxx」」加入已选。
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun MultiArtistPickerDialog(
    pool: List<Pair<String, Int>>,
    artists: ArtistBook,
    current: List<String>,
    clearLabel: String = "清空",
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
    onSelfMade: (() -> Unit)? = null,
) {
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

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("画师（可多选合作）", style = T.titleSm, color = Paper, modifier = Modifier.weight(1f))
                if (picked.isNotEmpty()) {
                    Text(
                        clearLabel,
                        style = T.micro,
                        color = Muted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { picked = emptyList() }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CHigh)
                        .border(1.dp, Outline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                "搜索或输入新画师（共 ${allSorted.size} 位）",
                                style = T.bodySm,
                                color = Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = T.bodySm.copy(color = Paper),
                            cursorBrush = SolidColor(Accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (query.isNotEmpty()) {
                        Spacer(Modifier.width(Space.xs))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { query = "" }
                                .padding(4.dp),
                        ) {
                            GIcon(GI.Close, Muted, size = 14.dp, strokeWidth = 2f)
                        }
                    }
                }

                if (picked.isNotEmpty()) {
                    Spacer(Modifier.height(Space.xs))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        picked.forEachIndexed { idx, name ->
                            ChipPill(
                                text = if (picked.size > 1) "${idx + 1}. $name ×" else "$name ×",
                                selected = true,
                            ) {
                                picked = picked - name
                            }
                        }
                    }
                }

                Spacer(Modifier.height(Space.s))

                if (q.isNotEmpty() && !hasExactInPool) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(AccentC)
                            .clickable {
                                if (q !in pickedSet) picked = picked + q
                                query = ""
                            }
                            .padding(horizontal = 13.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GIcon(GI.Plus, Accent, size = 14.dp, strokeWidth = 2f)
                        Spacer(Modifier.width(Space.xs))
                        Text(
                            "添加新画师「$q」",
                            style = T.bodySm,
                            color = Accent,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(Space.xs))
                }

                if (allSorted.isEmpty()) {
                    Text("库里还没有画师，在上面输入就是新建", style = T.micro, color = Muted)
                } else if (filtered.isEmpty()) {
                    Text("没有匹配的已有画师，直接点上面那一行加入", style = T.micro, color = Muted)
                } else {
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 250.dp),
                        verticalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        grouped.forEach { (letter, group) ->
                            stickyHeader(key = "ma_hdr_$letter") {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .background(CardBg)
                                        .padding(top = 4.dp, bottom = 2.dp, start = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(letter, style = T.micro, color = Accent, fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.width(Space.xs))
                                    Text("${group.size}", style = T.num, color = Muted)
                                }
                            }
                            items(group, key = { it.first }) { (name, count, _) ->
                                val on = name in pickedSet
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (on) AccentC else CHigh)
                                        .clickable {
                                            picked = if (on) picked - name else picked + name
                                            if (!on && q.isNotEmpty()) query = ""
                                        }
                                        .padding(horizontal = 13.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        name,
                                        style = T.bodySm,
                                        color = if (on) Accent else Paper,
                                        fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (count > 0) {
                                        Spacer(Modifier.width(Space.s))
                                        Text("$count 件", style = T.micro, color = if (on) Accent else Muted)
                                    }
                                    if (on) {
                                        Spacer(Modifier.width(Space.xs))
                                        GIcon(GI.Check, Accent, size = 14.dp, strokeWidth = 2f)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(picked) }) {
                Text(
                    if (picked.isEmpty()) "确定" else "确定 (${picked.size})",
                    style = T.label,
                    color = Accent,
                    fontWeight = FontWeight.Medium,
                )
            }
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onSelfMade != null) {
                    TextButton(onClick = onSelfMade) {
                        Text("自制", style = T.label, color = Accent)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("取消", style = T.label, color = Muted)
                }
            }
        },
    )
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipPill("全局通用", selected = globalMode) {
                        globalMode = true
                    }
                    ChipPill("仅对指定角色生效", selected = !globalMode) {
                        globalMode = false
                    }
                }
                if (!globalMode) {
                    if (tax.roles.isEmpty()) {
                        Text("库里还没有创建角色，请先在「分类 → 世界观·角色」里新建。", style = T.micro, color = Amber)
                    } else {
                        tax.worlds.forEach { w ->
                            val rs = tax.rolesOf(w.id)
                            if (rs.isNotEmpty()) {
                                GroupHint(w.name)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    verticalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    rs.forEach { r ->
                                        val on = r.id in pickedRoleIds
                                        ChipPill(r.name, selected = on) {
                                            pickedRoleIds = if (on) pickedRoleIds - r.id else pickedRoleIds + r.id
                                        }
                                    }
                                }
                            }
                        }
                        val loose = tax.roles.filter { it.worldId == null }
                        if (loose.isNotEmpty()) {
                            GroupHint("未归入世界观")
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                loose.forEach { r ->
                                    val on = r.id in pickedRoleIds
                                    ChipPill(r.name, selected = on) {
                                        pickedRoleIds = if (on) pickedRoleIds - r.id else pickedRoleIds + r.id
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
        GIcon(GI.ChevronDown, Muted, size = 14.dp, strokeWidth = 1.8f)
    }
}

private data class TagDialogSection(
    val key: String,
    val label: String,
    val roleScopeHint: String? = null,
    val muted: Boolean,
    val items: List<Triple<String, Int, List<String>>>,
)

/**
 * 标签二级选择弹窗（双栏目录 + 多列胶囊流）：
 * - 顶部：搜索框（支持别名匹配、搜不到一键新建）+ 已选标签紧凑横滑条；
 * - 左栏（96dp）：默认落「★ 常用」（Top 20 且自动排除非当前出场角色专属标签），
 *   紧跟「👤 当前角色」（若当前稿件有出场角色专属分组）、各真实分组（无关角色分组沉底灰显）、底部「全部」；
 * - 右栏：多列 FlowRow 胶囊流，窄屏下长分组名与长标签名一律自动换行、不用省略号截断；
 * - 搜索选中后自动清空搜索词并收起输入法（不重新聚焦弹键盘）。
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun TagPickerDialog(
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
) {
    var picked by remember(current) { mutableStateOf(current.distinct()) }
    var query by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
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

    val railSections = remember(allSorted, tags.groups, tags.all, activeRoleIds, autoFoldIrrelevantRoles) {
        val byGroup = LinkedHashMap<String, MutableList<Triple<String, Int, List<String>>>>()
        tags.groups.forEach { g -> byGroup[g.id] = ArrayList() }
        val ungrouped = ArrayList<Triple<String, Int, List<String>>>()
        allSorted.forEach { item ->
            val gid = gidByName[item.first]
            val bucket = if (gid != null) byGroup[gid] else null
            if (bucket != null) bucket.add(item) else ungrouped.add(item)
        }

        // ★ 常用：按全库使用频次取前 20，默认过滤掉「属于非当前出场角色专属分组」的标签（不足 20 也不补无关角色标）
        val favItems = allSorted
            .filter { item ->
                val g = gidByName[item.first]?.let { groupById[it] }
                g == null || !isIrrelevantGroup(g)
            }
            .sortedWith(compareByDescending<Triple<String, Int, List<String>>> { it.second }.thenBy { it.first })
            .take(20)

        // 👤 当前角色：汇总当前出场角色命中的专属分组标签
        val curRoleGroups = if (activeRoleIds.isNotEmpty()) {
            tags.groups.filter { g -> g.roleIds.isNotEmpty() && activeRoleIds.any { it in g.roleIds } }
        } else emptyList()
        val curRoleItems = curRoleGroups.flatMap { byGroup[it.id].orEmpty() }.distinctBy { it.first }

        val relevantGroups = ArrayList<TagDialogSection>()
        val irrelevantGroups = ArrayList<TagDialogSection>()
        tags.groups.forEach { g ->
            val items = byGroup[g.id].orEmpty()
            if (items.isNotEmpty()) {
                val scopeHint = if (g.roleIds.isNotEmpty()) {
                    val rNames = tax?.let { tx -> g.roleIds.mapNotNull { tx.roleName(it) } }.orEmpty()
                    if (rNames.isNotEmpty()) rNames.joinToString("·") else "指定角色"
                } else null
                val irr = isIrrelevantGroup(g)
                val sec = TagDialogSection(
                    key = "grp:${g.id}",
                    label = g.name,
                    roleScopeHint = scopeHint,
                    muted = irr && autoFoldIrrelevantRoles,
                    items = items,
                )
                if (irr && autoFoldIrrelevantRoles) irrelevantGroups += sec else relevantGroups += sec
            }
        }

        buildList {
            add(TagDialogSection("__fav__", "★ 常用", roleScopeHint = "高频 Top ${favItems.size}", muted = false, items = favItems))
            if (curRoleItems.isNotEmpty()) {
                add(TagDialogSection("__cur_role__", "👤 当前角色", roleScopeHint = "当前出场专属", muted = false, items = curRoleItems))
            }
            addAll(relevantGroups)
            if (ungrouped.isNotEmpty()) {
                add(TagDialogSection("grp:__ungrouped__", "未分组", muted = false, items = ungrouped))
            }
            addAll(irrelevantGroups)
            add(TagDialogSection("__all__", "全部", roleScopeHint = "共 ${allSorted.size} 个", muted = false, items = allSorted))
        }
    }

    var activeSectionKey by remember { mutableStateOf("__fav__") }
    val currentSection = railSections.firstOrNull { it.key == activeSectionKey } ?: railSections.first()

    val q = query.trim()
    val filtered = remember(allSorted, q) {
        if (q.isEmpty()) emptyList()
        else allSorted.filter { (name, _, aliases) ->
            name.contains(q, ignoreCase = true) ||
                aliases.any { it.contains(q, ignoreCase = true) }
        }
    }
    val hasExactInPool = remember(allSorted, q) {
        q.isNotEmpty() && allSorted.any { it.first.equals(q, ignoreCase = true) }
    }
    val pickedSet = remember(picked) { picked.toSet() }

    fun toggleAndClearSearchIfNeeded(name: String, fromSearch: Boolean) {
        picked = if (name in pickedSet) picked - name else picked + name
        if (fromSearch) {
            query = ""
            focusManager.clearFocus()
            keyboard?.hide()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 520.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(CardBg)
                .border(1.dp, OutlineSoft, RoundedCornerShape(24.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // ── 顶栏 ──
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = T.titleSm, color = Paper, modifier = Modifier.weight(1f))
                if (picked.isNotEmpty()) {
                    Text(
                        "清空",
                        style = T.micro,
                        color = Muted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { picked = emptyList() }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text("取消", style = T.label, color = Muted)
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

            // ── 搜索框 ──
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(CHigh)
                    .border(1.dp, Outline, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            "搜索标签或别名（共 ${allSorted.size} 个）",
                            style = T.bodySm,
                            color = Muted,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = T.bodySm.copy(color = Paper),
                        cursorBrush = SolidColor(Accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                    )
                }
                if (query.isNotEmpty()) {
                    Spacer(Modifier.width(Space.xs))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { query = "" }
                            .padding(4.dp),
                    ) {
                        GIcon(GI.Close, Muted, size = 14.dp, strokeWidth = 2f)
                    }
                }
            }

            // ── 顶部紧凑已选胶囊横滑条 ──
            if (picked.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("已选 ${picked.size}：", style = T.micro, color = Muted)
                    picked.forEach { name ->
                        Text(
                            "#$name ×",
                            style = T.micro,
                            color = Accent,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(AccentC)
                                .border(1.dp, AccentC2, RoundedCornerShape(50))
                                .clickable { picked = picked - name }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            // ── 搜不到时一键新建 ──
            if (allowCreate && q.isNotEmpty() && !hasExactInPool) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentC)
                        .clickable {
                            if (q !in pickedSet) picked = picked + q
                            query = ""
                            focusManager.clearFocus()
                            keyboard?.hide()
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GIcon(GI.Plus, Accent, size = 14.dp, strokeWidth = 2f)
                    Spacer(Modifier.width(Space.xs))
                    Text(
                        "添加新标签「$q」",
                        style = T.bodySm,
                        color = Accent,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            // ── 主内容区：搜索时全宽胶囊流；常态下左栏目录(96dp) + 右栏胶囊流 ──
            if (allSorted.isEmpty()) {
                Text(
                    if (allowCreate) "库里还没有标签，在上面输入即可新建" else "没有可选标签",
                    style = T.micro,
                    color = Muted,
                    modifier = Modifier.padding(vertical = 20.dp),
                )
            } else if (q.isNotEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 340.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (filtered.isEmpty()) {
                        Text("没有匹配的已有标签", style = T.micro, color = Muted)
                    } else {
                        Text("匹配 ${filtered.size} 个标签（点选后自动清空搜索）", style = T.micro, color = Muted)
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            filtered.forEach { (name, count, _) ->
                                val on = name in pickedSet
                                WrappingTagChip(
                                    name = name,
                                    count = count,
                                    selected = on,
                                    onClick = { toggleAndClearSearchIfNeeded(name, fromSearch = true) },
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp)),
                ) {
                    // 左栏：96dp 分组目录，分组名自动换行不截断
                    Column(
                        Modifier
                            .width(96.dp)
                            .fillMaxHeight()
                            .background(CHigh)
                            .verticalScroll(rememberScrollState())
                            .padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        railSections.forEach { sec ->
                            val isActive = sec.key == currentSection.key
                            val selCount = remember(sec.items, pickedSet) {
                                sec.items.count { it.first in pickedSet }
                            }
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isActive) CardBg else Color.Transparent)
                                    .then(
                                        if (isActive) Modifier.border(1.dp, AccentC2, RoundedCornerShape(10.dp))
                                        else Modifier
                                    )
                                    .clickable { activeSectionKey = sec.key }
                                    .padding(horizontal = 7.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = sec.label,
                                    style = T.micro,
                                    color = when {
                                        isActive -> Accent
                                        sec.muted -> Muted.copy(alpha = 0.65f)
                                        else -> Paper
                                    },
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                )
                                if (selCount > 0) {
                                    Text(
                                        text = "已选 $selCount",
                                        style = T.micro,
                                        color = Accent,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(AccentC)
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                    )
                                }
                            }
                        }
                    }

                    // 竖分隔线
                    Box(Modifier.width(1.dp).fillMaxHeight().background(OutlineSoft))

                    // 右栏：当前分组胶囊流（自动换行，绝不省略号截断）
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "${currentSection.label}（${currentSection.items.size}）",
                                style = T.label,
                                color = Paper,
                                fontWeight = FontWeight.SemiBold,
                            )
                            currentSection.roleScopeHint?.let { hint ->
                                Text(hint, style = T.micro, color = Muted)
                            }
                        }
                        if (currentSection.items.isEmpty()) {
                            Text("该分组下暂无标签", style = T.micro, color = Muted)
                        } else {
                            FlowRow(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                currentSection.items.forEach { (name, count, _) ->
                                    val on = name in pickedSet
                                    WrappingTagChip(
                                        name = name,
                                        count = count,
                                        selected = on,
                                        onClick = { toggleAndClearSearchIfNeeded(name, fromSearch = false) },
                                    )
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
private fun WrappingTagChip(
    name: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val label = buildString {
        if (selected) append("✓ ")
        append('#')
        append(name)
        if (count > 0) append(" ($count)")
    }
    Text(
        text = label,
        style = T.micro,
        color = if (selected) Accent else Paper,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) AccentC else CHigh)
            .border(1.dp, if (selected) AccentC2 else OutlineSoft, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
    )
}
