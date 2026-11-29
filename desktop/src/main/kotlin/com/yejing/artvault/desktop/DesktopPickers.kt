package com.yejing.artvault.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.yejing.artvault.ArtistBook
import com.yejing.artvault.Dates
import com.yejing.artvault.Filter
import com.yejing.artvault.KindFilter
import com.yejing.artvault.TagBook
import com.yejing.artvault.buildMonthCalendarCells
import com.yejing.artvault.groupByInitialJvm
import java.text.Collator
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.util.Locale

private val WEEK_HEADERS = listOf("日", "一", "二", "三", "四", "五", "六")

// ── 1. 统一单屏日历 + 时间选择器（与 Android DateTimeDialog 同构） ─────────────

@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
fun DesktopDateTimeDialog(
    initial: String?,
    title: String = "选择收稿日期与时间",
    dateOnly: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val nowDt = remember { LocalDateTime.now() }
    val parsedDt = remember(initial) { Dates.parse(initial) }
    val initHadTime = remember(initial) { !dateOnly && Dates.hasTime(initial) }

    var pickedDate by remember(initial) {
        mutableStateOf(parsedDt?.toLocalDate() ?: nowDt.toLocalDate())
    }
    var viewMonth by remember(initial) {
        mutableStateOf(YearMonth.from(pickedDate))
    }
    var showYearGrid by remember { mutableStateOf(false) }

    var includeTime by remember(initial, dateOnly) {
        mutableStateOf(!dateOnly && (initHadTime || initial.isNullOrBlank()))
    }
    var hour by remember(initial) { mutableIntStateOf(if (initHadTime && parsedDt != null) parsedDt.hour else nowDt.hour) }
    var minute by remember(initial) { mutableIntStateOf(if (initHadTime && parsedDt != null) parsedDt.minute else nowDt.minute) }
    var second by remember(initial) { mutableIntStateOf(if (initHadTime && parsedDt != null) parsedDt.second else 0) }

    val cells = remember(viewMonth) { buildMonthCalendarCells(viewMonth) }
    val today = remember { LocalDate.now() }

    // 年份从左到右严格递增排列（与 App 端对齐）
    val years = remember(today.year) {
        ((today.year - 15)..(today.year + 2)).toList()
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(386.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(CardBg)
                .border(1.dp, Outline, RoundedCornerShape(16.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Paper, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                DChip("今天", false) {
                    val now = LocalDateTime.now()
                    pickedDate = now.toLocalDate()
                    viewMonth = YearMonth.from(pickedDate)
                    if (!dateOnly && includeTime) {
                        hour = now.hour; minute = now.minute; second = now.second
                    }
                }
                Spacer(Modifier.width(6.dp))
                DIconButton(DI.Close, onClick = onDismiss)
            }

            // 月份导航条 + 年月快选开关
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DIconButton(DI.Back, size = 28.dp, iconSize = 14.dp, onClick = {
                    viewMonth = viewMonth.minusMonths(1)
                })
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showYearGrid = !showYearGrid }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${viewMonth.year} 年 ${viewMonth.monthValue} 月",
                        color = Paper,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (showYearGrid) "▴" else "▾", color = Accent, fontSize = 12.sp)
                }
                DIconButton(DI.Forward, size = 28.dp, iconSize = 14.dp, onClick = {
                    viewMonth = viewMonth.plusMonths(1)
                })
            }

            if (showYearGrid) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CHigh)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("选择年份（左→右递增）", color = Muted, fontSize = 11.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        years.forEach { y ->
                            DChip("$y", selected = viewMonth.year == y) {
                                viewMonth = YearMonth.of(y, viewMonth.monthValue)
                            }
                        }
                    }
                    Text("选择月份", color = Muted, fontSize = 11.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        (1..12).forEach { m ->
                            DChip("${m}月", selected = viewMonth.monthValue == m) {
                                viewMonth = YearMonth.of(viewMonth.year, m)
                                showYearGrid = false
                            }
                        }
                    }
                }
            } else {
                // 7 等分星期头 + 6×7 月历网格
                Row(Modifier.fillMaxWidth()) {
                    WEEK_HEADERS.forEach { w ->
                        Text(
                            w,
                            color = Muted,
                            fontSize = 11.5.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f).padding(vertical = 2.dp),
                        )
                    }
                }
                for (rowIdx in 0 until 6) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (colIdx in 0 until 7) {
                            val cell = cells[rowIdx * 7 + colIdx]
                            val isSelected = cell.date == pickedDate
                            val isToday = cell.date == today
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) Accent else Color.Transparent)
                                    .then(
                                        if (!isSelected && isToday) Modifier.border(1.dp, Accent, CircleShape)
                                        else Modifier
                                    )
                                    .clickable {
                                        pickedDate = cell.date
                                        if (!cell.inCurrentMonth) viewMonth = YearMonth.from(cell.date)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = cell.date.dayOfMonth.toString(),
                                    color = when {
                                        isSelected -> OnAccent
                                        cell.inCurrentMonth -> Paper
                                        else -> Muted.copy(alpha = 0.45f)
                                    },
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
            }

            if (!dateOnly) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(OutlineSoft))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DChip(if (includeTime) "✓ 含具体时刻" else "仅记日期", selected = includeTime) {
                        includeTime = !includeTime
                    }
                    if (includeTime) {
                        Spacer(Modifier.weight(1f))
                        TimeWheelStepper("时", hour, 0..23) { hour = it }
                        Text(":", color = Paper, fontWeight = FontWeight.Bold)
                        TimeWheelStepper("分", minute, 0..59) { minute = it }
                        Text(":", color = Paper, fontWeight = FontWeight.Bold)
                        TimeWheelStepper("秒", second, 0..59) { second = it }
                    }
                }
            }

            val preview = buildString {
                append(pickedDate.toString())
                if (!dateOnly && includeTime) {
                    append(" %02d:%02d:%02d".format(hour, minute, second))
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(preview, color = Accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                DButton("取消", onClick = onDismiss)
                Spacer(Modifier.width(8.dp))
                DButton("确定", primary = true, onClick = { onConfirm(preview) })
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TimeWheelStepper(
    unitLabel: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
) {
    val span = range.last - range.first + 1
    fun wrap(v: Int): Int = range.first + ((v - range.first) % span + span) % span

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(CHigh)
            .border(1.dp, OutlineSoft, RoundedCornerShape(8.dp))
            .onPointerEvent(PointerEventType.Scroll) { ev ->
                val dy = ev.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                if (dy > 0f) onChange(wrap(value + 1))
                else if (dy < 0f) onChange(wrap(value - 1))
            }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            "-",
            color = Muted,
            fontSize = 12.sp,
            modifier = Modifier.clickable { onChange(wrap(value - 1)) }.padding(horizontal = 3.dp),
        )
        Text(
            "%02d".format(value),
            color = Paper,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "+",
            color = Muted,
            fontSize = 12.sp,
            modifier = Modifier.clickable { onChange(wrap(value + 1)) }.padding(horizontal = 3.dp),
        )
        Text(unitLabel, color = Muted, fontSize = 10.sp)
    }
}

// ── 2. 分组折叠标签选择弹窗（对齐 App TagPickerDialog） ────────────────────

private data class DTagSection(
    val key: String,
    val label: String,
    val muted: Boolean,
    val items: List<Triple<String, Int, List<String>>>,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DesktopTagPickerDialog(
    pool: List<Pair<String, Int>>,
    tags: TagBook,
    current: List<String>,
    title: String = "选择标签",
    onlyFromPool: Boolean = false,
    allowCreate: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    var picked by remember(current) { mutableStateOf(current.distinct()) }
    var collapsedGroups by remember { mutableStateOf<Set<String>>(emptySet()) }
    var query by remember { mutableStateOf("") }
    val focusReq = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { focusReq.requestFocus() }
    }

    val allSorted = remember(pool, tags.all, picked, onlyFromPool) {
        val counts = pool.toMap()
        val aliasesByName = tags.all.associate { it.name to it.aliases }
        val names = linkedSetOf<String>()
        if (!onlyFromPool) tags.all.forEach { names.add(it.name) }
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

    val grouped = remember(filtered, tags.groups, tags.all) {
        if (tags.groups.isEmpty()) {
            groupByInitialJvm(filtered) { it.first }.map { (ltr, items) ->
                DTagSection("ltr:$ltr", ltr, muted = false, items = items)
            }
        } else {
            val gidByName = tags.all.associate { it.name to it.groupId }
            val byGroup = LinkedHashMap<String, MutableList<Triple<String, Int, List<String>>>>()
            tags.groups.forEach { g -> byGroup[g.id] = ArrayList() }
            val ungrouped = ArrayList<Triple<String, Int, List<String>>>()
            filtered.forEach { item ->
                val gid = gidByName[item.first]
                val bucket = if (gid != null) byGroup[gid] else null
                if (bucket != null) bucket.add(item) else ungrouped.add(item)
            }
            buildList {
                tags.groups.forEach { g ->
                    val items = byGroup[g.id].orEmpty()
                    if (items.isNotEmpty()) add(DTagSection("grp:${g.id}", g.name, muted = false, items = items))
                }
                if (ungrouped.isNotEmpty()) add(DTagSection("grp:__ungrouped__", "未分组", muted = true, items = ungrouped))
            }
        }
    }

    val hasExact = remember(allSorted, q) { q.isNotEmpty() && allSorted.any { it.first.equals(q, ignoreCase = true) } }
    val allCollapsed = q.isEmpty() && grouped.size > 1 && grouped.all { it.key in collapsedGroups }
    val pickedSet = remember(picked) { picked.toSet() }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(CardBg)
                .border(1.dp, Outline, RoundedCornerShape(16.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Paper, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (q.isEmpty() && grouped.size > 1) {
                    DChip(if (allCollapsed) "全部展开" else "全部折叠", false) {
                        collapsedGroups = if (allCollapsed) emptySet() else grouped.mapTo(HashSet()) { it.key }
                    }
                    Spacer(Modifier.width(6.dp))
                }
                DIconButton(DI.Close, onClick = onDismiss)
            }

            DTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = if (allowCreate) "搜索已有标签（含别名）或输入新标签回车添加…" else "搜索要移除的标签…",
                modifier = Modifier.fillMaxWidth().focusRequester(focusReq),
                onCommit = {
                    if (allowCreate && q.isNotEmpty()) {
                        val exact = allSorted.firstOrNull { it.first.equals(q, ignoreCase = true) }?.first ?: q
                        if (exact !in pickedSet) picked = picked + exact
                        query = ""
                    }
                },
            )

            if (picked.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("已选 ${picked.size} 个", color = Accent, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text(
                        "清空已选",
                        color = Muted,
                        fontSize = 11.5.sp,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { picked = emptyList() }.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }

            if (allowCreate && q.isNotEmpty() && !hasExact) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(AccentC)
                        .clickable {
                            picked = picked + q
                            query = ""
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DIcon(DI.Plus, Accent, size = 14.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("添加新标签「$q」", color = Accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 340.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                grouped.forEach { sec ->
                    val collapsed = q.isEmpty() && sec.key in collapsedGroups
                    val selInSec = sec.items.count { it.first in pickedSet }
                    stickyHeader(key = "dt_hdr_${sec.key}") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(CardBg)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(enabled = q.isEmpty()) {
                                    collapsedGroups = if (sec.key in collapsedGroups) collapsedGroups - sec.key else collapsedGroups + sec.key
                                }
                                .padding(vertical = 5.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (q.isEmpty()) {
                                Text(if (collapsed) "▸" else "▾", color = Muted, fontSize = 11.sp)
                                Spacer(Modifier.width(5.dp))
                            }
                            Text(
                                sec.label,
                                color = if (sec.muted) Muted else Accent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("${sec.items.size}", color = Muted, fontSize = 11.sp)
                            Spacer(Modifier.weight(1f))
                            if (selInSec > 0) {
                                Text(
                                    "已选 $selInSec",
                                    color = Accent,
                                    fontSize = 10.5.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(AccentC)
                                        .padding(horizontal = 7.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                    if (!collapsed) {
                        items(sec.items, key = { it.first }) { (name, cnt, _) ->
                            val on = name in pickedSet
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (on) AccentC else CHigh)
                                    .clickable {
                                        picked = if (on) picked - name else picked + name
                                        if (!on && q.isNotEmpty()) query = ""
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "#$name",
                                    color = if (on) Accent else Paper,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f),
                                )
                                if (cnt > 0) {
                                    Text("$cnt 件", color = if (on) Accent else Muted, fontSize = 11.sp)
                                }
                                if (on) {
                                    Spacer(Modifier.width(6.dp))
                                    DIcon(DI.Check, Accent, size = 13.dp)
                                }
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                DButton("取消", onClick = onDismiss)
                Spacer(Modifier.width(8.dp))
                DButton(
                    text = if (picked.isEmpty()) "确定" else "确定 (${picked.size})",
                    primary = true,
                    onClick = { onConfirm(picked) },
                )
            }
        }
    }
}

// ── 3. 首字母分组画师选择弹窗 ───────────────────────────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DesktopArtistPickerDialog(
    pool: List<Pair<String, Int>>,
    artists: ArtistBook,
    current: String,
    selfMade: Boolean,
    clearLabel: String = "未填画师",
    onDismiss: () -> Unit,
    onSelectArtist: (String) -> Unit,
    onSelectSelfMade: () -> Unit,
    onClear: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val focusReq = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { focusReq.requestFocus() }
    }

    val allSorted = remember(pool, artists.all) {
        val counts = pool.toMap()
        val names = linkedSetOf<String>()
        artists.all.forEach { names.add(it.name) }
        pool.forEach { names.add(it.first) }
        val aliases = artists.all.associate { it.name to it.aliases }
        names.map { n -> Triple(n, counts[n] ?: 0, aliases[n].orEmpty()) }
    }
    val q = query.trim()
    val filtered = remember(allSorted, q) {
        if (q.isEmpty()) allSorted
        else allSorted.filter { (name, _, al) ->
            name.contains(q, ignoreCase = true) || al.any { it.contains(q, ignoreCase = true) }
        }
    }
    val grouped = remember(filtered) { groupByInitialJvm(filtered) { it.first } }
    val hasExact = remember(allSorted, q) { q.isNotEmpty() && allSorted.any { it.first.equals(q, ignoreCase = true) } }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(430.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(CardBg)
                .border(1.dp, Outline, RoundedCornerShape(16.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("选择或新建画师", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                DChip("自制", selected = selfMade) { onSelectSelfMade() }
                Spacer(Modifier.width(6.dp))
                DChip(clearLabel, selected = !selfMade && current.isBlank()) { onClear() }
                Spacer(Modifier.width(6.dp))
                DIconButton(DI.Close, onClick = onDismiss)
            }

            DTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索画师名（含别名）或输入新画师名回车…",
                modifier = Modifier.fillMaxWidth().focusRequester(focusReq),
                onCommit = {
                    if (q.isNotEmpty()) {
                        val target = allSorted.firstOrNull { it.first.equals(q, ignoreCase = true) }?.first ?: q
                        onSelectArtist(target)
                    }
                },
            )

            if (q.isNotEmpty() && !hasExact) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(AccentC)
                        .clickable { onSelectArtist(q) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DIcon(DI.Plus, Accent, size = 14.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("新建并选用画师「$q」", color = Accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                grouped.forEach { (letter, list) ->
                    stickyHeader(key = "da_hdr_$letter") {
                        Row(
                            modifier = Modifier.fillMaxWidth().background(CardBg).padding(vertical = 3.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(letter, color = Accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(6.dp))
                            Text("${list.size}", color = Muted, fontSize = 10.5.sp)
                        }
                    }
                    items(list, key = { it.first }) { (name, cnt, aliases) ->
                        val on = !selfMade && current == name
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (on) AccentC else CHigh)
                                .clickable { onSelectArtist(name) }
                                .padding(horizontal = 12.dp, vertical = 7.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(name, color = if (on) Accent else Paper, fontSize = 12.5.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                                if (aliases.isNotEmpty()) {
                                    Text("别名：${aliases.joinToString(" / ")}", color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (cnt > 0) Text("$cnt 件", color = Muted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

// ── 4. Ctrl+K 快速跳转命令面板 ──────────────────────────────────────────

private data class PaletteAction(
    val category: String,
    val title: String,
    val subtitle: String = "",
    val run: () -> Unit,
)

@Composable
fun DesktopCommandPaletteDialog(
    state: DesktopVaultState,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val focusReq = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { focusReq.requestFocus() }
    }

    val allActions = remember(state.tax, state.artists.all, state.tags.all, state.folders.all) {
        buildList {
            DesktopNav.entries.forEach { n ->
                add(PaletteAction("导航视图", n.label, "切换工作台视图") { state.nav = n })
            }
            state.folders.artworkFolders.forEach { f ->
                add(PaletteAction("归档文件夹", f.name, "筛选该归档下普通稿件") {
                    state.focusGalleryWithFilter { Filter(folderId = f.id, kind = KindFilter.Artwork) }
                })
            }
            state.folders.nonArtFolders.forEach { f ->
                add(PaletteAction("非稿件分类", f.name, "筛选该非稿件二级分类") {
                    state.focusGalleryWithFilter { Filter(folderId = f.id, kind = KindFilter.NonArt) }
                })
            }
            state.tax.worlds.forEach { w ->
                add(PaletteAction("世界观", w.name, "筛选该世界观") {
                    state.focusGalleryWithFilter { Filter(worldId = w.id) }
                })
            }
            state.tax.roles.forEach { r ->
                val wName = state.tax.worldName(r.worldId) ?: "未归入"
                add(PaletteAction("角色", r.name, "$wName · 查看稿件") {
                    state.focusGalleryWithFilter { Filter(roleIds = setOf(r.id)) }
                })
                add(PaletteAction("角色档案", "${r.name}（设定与服设）", "打开角色档案弹窗") {
                    state.activeRoleDetailId = r.id
                })
            }
            state.artists.all.forEach { a ->
                add(PaletteAction("画师", a.name, a.aliases.joinToString("/")) {
                    state.focusGalleryWithFilter { Filter(query = a.name) }
                })
            }
            state.tags.all.forEach { t ->
                add(PaletteAction("标签", "#${t.name}", "按标签筛选") {
                    state.focusGalleryWithFilter { Filter(tags = setOf(t.name)) }
                })
            }
        }
    }

    val q = query.trim().lowercase()
    val hits = remember(allActions, q) {
        if (q.isEmpty()) allActions.take(24)
        else allActions.filter {
            it.title.lowercase().contains(q) || it.subtitle.lowercase().contains(q) || it.category.lowercase().contains(q)
        }.take(30)
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(500.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(CardBg)
                .border(1.dp, Outline, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = "快速跳转角色 / 世界观 / 画师 / 标签 / 文件夹 / 工具 (Enter 直达)…",
                modifier = Modifier.fillMaxWidth().focusRequester(focusReq),
                onCommit = {
                    hits.firstOrNull()?.let {
                        it.run()
                        onDismiss()
                    }
                },
            )

            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(hits) { act ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(CHigh)
                            .clickable {
                                act.run()
                                onDismiss()
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            act.category,
                            color = Accent,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(AccentC)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        Text(act.title, color = Paper, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        if (act.subtitle.isNotBlank()) {
                            Text(act.subtitle, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
