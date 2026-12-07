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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.yejing.artvault.TagGroup
import com.yejing.artvault.Taxonomy
import com.yejing.artvault.buildMonthCalendarCells
import com.yejing.artvault.groupByInitialJvm
import com.yejing.artvault.matchesGap
import com.yejing.artvault.splitMoneyEvenly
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
                .glassModalSurface(shape = RoundedCornerShape(16.dp))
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
    val roleScopeHint: String? = null,
    val muted: Boolean,
    val items: List<Triple<String, Int, List<String>>>,
)

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun DesktopTagPickerDialog(
    pool: List<Pair<String, Int>>,
    tags: TagBook,
    current: List<String>,
    title: String = "选择标签",
    onlyFromPool: Boolean = false,
    allowCreate: Boolean = true,
    tax: Taxonomy? = null,
    activeRoleIds: Set<String> = emptySet(),
    autoFoldIrrelevantRoles: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    var picked by remember(current) { mutableStateOf(current.distinct()) }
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

        val favItems = allSorted
            .filter { item ->
                val g = gidByName[item.first]?.let { groupById[it] }
                g == null || !isIrrelevantGroup(g)
            }
            .sortedWith(compareByDescending<Triple<String, Int, List<String>>> { it.second }.thenBy { it.first })
            .take(20)

        val curRoleGroups = if (activeRoleIds.isNotEmpty()) {
            tags.groups.filter { g -> g.roleIds.isNotEmpty() && activeRoleIds.any { it in g.roleIds } }
        } else emptyList()
        val curRoleItems = curRoleGroups.flatMap { byGroup[it.id].orEmpty() }.distinctBy { it.first }

        val relevantGroups = ArrayList<DTagSection>()
        val irrelevantGroups = ArrayList<DTagSection>()
        tags.groups.forEach { g ->
            val items = byGroup[g.id].orEmpty()
            if (items.isNotEmpty()) {
                val scopeHint = if (g.roleIds.isNotEmpty()) {
                    val rNames = tax?.let { tx -> g.roleIds.mapNotNull { tx.roleName(it) } }.orEmpty()
                    if (rNames.isNotEmpty()) rNames.joinToString("·") else "${g.roleIds.size}个角色"
                } else null
                val irr = isIrrelevantGroup(g)
                val sec = DTagSection(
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
            add(DTagSection("__fav__", "★ 常用", roleScopeHint = "高频 Top ${favItems.size}", muted = false, items = favItems))
            if (curRoleItems.isNotEmpty()) {
                add(DTagSection("__cur_role__", "👤 当前角色", roleScopeHint = "当前出场专属", muted = false, items = curRoleItems))
            }
            addAll(relevantGroups)
            if (ungrouped.isNotEmpty()) add(DTagSection("grp:__ungrouped__", "未分组", muted = false, items = ungrouped))
            addAll(irrelevantGroups)
            add(DTagSection("__all__", "全部", roleScopeHint = "共 ${allSorted.size} 个", muted = false, items = allSorted))
        }
    }

    var activeSectionKey by remember { mutableStateOf("__fav__") }
    val currentSection = railSections.firstOrNull { it.key == activeSectionKey } ?: railSections.first()

    val q = query.trim()
    val filtered = remember(allSorted, q) {
        if (q.isEmpty()) emptyList()
        else allSorted.filter { (name, _, aliases) ->
            name.contains(q, ignoreCase = true) || aliases.any { it.contains(q, ignoreCase = true) }
        }
    }

    val hasExact = remember(allSorted, q) { q.isNotEmpty() && allSorted.any { it.first.equals(q, ignoreCase = true) } }
    val pickedSet = remember(picked) { picked.toSet() }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(720.dp)
                .glassModalSurface(shape = RoundedCornerShape(18.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Paper, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("回车连选 · 点击胶囊切换", color = Muted, fontSize = 11.sp)
                Spacer(Modifier.width(10.dp))
                DIconButton(DI.Close, onClick = onDismiss)
            }

            DTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = if (allowCreate) "搜索已有标签（含别名）或输入新标签，按 Enter 快速选中并清空继续输入…" else "搜索标签，按 Enter 快速选中…",
                modifier = Modifier.fillMaxWidth().focusRequester(focusReq),
                onCommit = {
                    if (q.isNotEmpty()) {
                        val hit = filtered.firstOrNull()?.first ?: if (allowCreate) q else null
                        if (hit != null && hit !in pickedSet) picked = picked + hit
                        query = ""
                    }
                },
            )

            if (picked.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("已选 (${picked.size})：", color = Muted, fontSize = 11.5.sp)
                    FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        picked.forEach { name ->
                            DChip("#$name ×", selected = true) { picked = picked - name }
                        }
                    }
                    Text(
                        "清空",
                        color = Muted,
                        fontSize = 11.5.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { picked = emptyList() }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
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
                            if (q !in pickedSet) picked = picked + q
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

            if (allSorted.isEmpty()) {
                Text(
                    if (allowCreate) "库里还没有标签，在上方输入即可新建" else "没有可选标签",
                    color = Muted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else if (q.isNotEmpty()) {
                val searchScroll = rememberScrollState()
                Box(Modifier.fillMaxWidth().height(340.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().verticalScroll(searchScroll).padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (filtered.isEmpty()) {
                            Text("没有匹配的已有标签", color = Muted, fontSize = 12.sp)
                        } else {
                            Text("匹配 ${filtered.size} 个标签（点选后自动清空搜索词）", color = Muted, fontSize = 11.sp)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                filtered.forEach { (name, cnt, _) ->
                                    val on = name in pickedSet
                                    DChip(
                                        text = (if (on) "✓ " else "") + "#$name" + if (cnt > 0) " ($cnt)" else "",
                                        selected = on,
                                    ) {
                                        picked = if (on) picked - name else picked + name
                                        query = ""
                                    }
                                }
                            }
                        }
                    }
                    DVerticalScrollbar(searchScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(350.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp)),
                ) {
                    // 左栏：160dp 分组目录
                    val railScroll = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .width(164.dp)
                            .fillMaxHeight()
                            .background(Ink)
                            .verticalScroll(railScroll)
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        railSections.forEach { sec ->
                            val active = sec.key == currentSection.key
                            val selInSec = remember(sec.items, pickedSet) { sec.items.count { it.first in pickedSet } }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (active) CardBg else Color.Transparent)
                                    .then(if (active) Modifier.border(1.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(8.dp)) else Modifier)
                                    .clickable { activeSectionKey = sec.key }
                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = sec.label,
                                    color = when {
                                        active -> Accent
                                        sec.muted -> Muted.copy(alpha = 0.6f)
                                        else -> Paper
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f),
                                )
                                if (selInSec > 0) {
                                    Text(
                                        "$selInSec",
                                        color = Accent,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(AccentC)
                                            .padding(horizontal = 6.dp, vertical = 1.dp),
                                    )
                                }
                            }
                        }
                    }

                    Box(Modifier.width(1.dp).fillMaxHeight().background(OutlineSoft))

                    // 右栏：多列标签胶囊流
                    val paneScroll = rememberScrollState()
                    Box(Modifier.weight(1f).fillMaxHeight().padding(12.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().verticalScroll(paneScroll).padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "${currentSection.label} (${currentSection.items.size})",
                                    color = Paper,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                currentSection.roleScopeHint?.let { hint ->
                                    Text(hint, color = Muted, fontSize = 11.sp)
                                }
                            }
                            if (currentSection.items.isEmpty()) {
                                Text("该分组下暂无标签", color = Muted, fontSize = 12.sp)
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    currentSection.items.forEach { (name, cnt, _) ->
                                        val on = name in pickedSet
                                        DChip(
                                            text = (if (on) "✓ " else "") + "#$name" + if (cnt > 0) " ($cnt)" else "",
                                            selected = on,
                                        ) {
                                            picked = if (on) picked - name else picked + name
                                        }
                                    }
                                }
                            }
                        }
                        DVerticalScrollbar(paneScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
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
                .glassModalSurface(shape = RoundedCornerShape(16.dp))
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
                    state.focusGalleryWithFilter { Filter(artistId = a.id) }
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
                .glassModalSurface(shape = RoundedCornerShape(16.dp))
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

// ── 5. 多画师合作选择器 + 各自金额分摊卡 + 分组适用角色范围 / 待补标规则弹窗 ──

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun DesktopMultiArtistPickerDialog(
    pool: List<Pair<String, Int>>,
    artists: ArtistBook,
    current: List<String>,
    selfMade: Boolean,
    clearLabel: String = "清空",
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
    onSelectSelfMade: () -> Unit,
) {
    var picked by remember(current) { mutableStateOf(current.map { it.trim() }.filter { it.isNotEmpty() }.distinct()) }
    var query by remember { mutableStateOf("") }
    val focusReq = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { focusReq.requestFocus() }
    }

    val allSorted = remember(pool, artists.all, picked) {
        val counts = pool.toMap()
        val names = linkedSetOf<String>()
        artists.all.forEach { names.add(it.name) }
        pool.forEach { names.add(it.first) }
        picked.forEach { names.add(it) }
        val aliases = artists.all.associate { it.name to it.aliases }
        val collator = Collator.getInstance(Locale.CHINA)
        names.map { n -> Triple(n, counts[n] ?: 0, aliases[n].orEmpty()) }
            .sortedWith { a, b -> collator.compare(a.first, b.first) }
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
    val pickedSet = remember(picked) { picked.toSet() }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .glassModalSurface(shape = RoundedCornerShape(16.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("选择画师（可多选合作）", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                DChip("自制", selected = selfMade) { onSelectSelfMade() }
                if (picked.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    DChip(clearLabel, false) { picked = emptyList() }
                }
                Spacer(Modifier.width(6.dp))
                DIconButton(DI.Close, onClick = onDismiss)
            }

            DTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索画师（含别名）或输入新画师名回车添加…",
                modifier = Modifier.fillMaxWidth().focusRequester(focusReq),
                onCommit = {
                    if (q.isNotEmpty()) {
                        val target = allSorted.firstOrNull { it.first.equals(q, ignoreCase = true) }?.first ?: q
                        if (target !in pickedSet) picked = picked + target
                        query = ""
                    }
                },
            )

            if (picked.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    picked.forEachIndexed { idx, nm ->
                        DChip(if (picked.size > 1) "${idx + 1}. $nm ×" else "$nm ×", selected = true) {
                            picked = picked - nm
                        }
                    }
                }
            }

            if (q.isNotEmpty() && !hasExact) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(AccentC)
                        .clickable {
                            if (q !in pickedSet) picked = picked + q
                            query = ""
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DIcon(DI.Plus, Accent, size = 14.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("添加新画师「$q」", color = Accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 310.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                grouped.forEach { (letter, list) ->
                    stickyHeader(key = "dma_hdr_$letter") {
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
                            Column(Modifier.weight(1f)) {
                                Text(name, color = if (on) Accent else Paper, fontSize = 12.5.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                                if (aliases.isNotEmpty()) {
                                    Text("别名：${aliases.joinToString(" / ")}", color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (cnt > 0) Text("$cnt 件", color = if (on) Accent else Muted, fontSize = 11.sp)
                            if (on) {
                                Spacer(Modifier.width(6.dp))
                                DIcon(DI.Check, Accent, size = 13.dp)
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

@Composable
fun DesktopArtistSharesCard(
    artists: List<String>,
    shareTexts: Map<String, String>,
    totalPriceText: String,
    hidePrices: Boolean = false,
    commitOnBlur: Boolean = false,
    onShareChange: (artistName: String, rawDigits: String) -> Unit,
    onShareCommit: () -> Unit = {},
    onSplitEvenly: () -> Unit,
    onSyncTotalFromSum: (Long) -> Unit,
) {
    if (artists.size < 2 || hidePrices) return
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
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(CHigh)
            .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("合作画师各自金额 (元)", color = OnMid, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (totalVal != null) {
                DChip("按总价均摊", false) { onSplitEvenly() }
            }
        }
        artists.forEachIndexed { idx, name ->
            val txt = shareTexts[name].orEmpty()
            val hint = remPerArtist[name]?.let { "自动 ¥$it" } ?: "¥ 份额"
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${idx + 1}. $name",
                    color = Paper,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                DTextField(
                    value = txt,
                    onValueChange = { onShareChange(name, it.filter(Char::isDigit).take(8)) },
                    placeholder = hint,
                    commitOnBlur = commitOnBlur,
                    onCommit = onShareCommit,
                    modifier = Modifier.width(108.dp),
                )
            }
        }
        if (parsedShares.size == artists.size && totalVal != explicitSum) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(Amber.copy(alpha = 0.14f))
                    .clickable { onSyncTotalFromSum(explicitSum) }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (totalVal == null) "分账合计 ¥$explicitSum · 点此填入总价"
                    else "分账合计 ¥$explicitSum（当前总价 ¥$totalVal）· 点此同步总价",
                    color = Amber,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopTagGroupRoleScopeDialog(
    state: DesktopVaultState,
    group: TagGroup,
    onDismiss: () -> Unit,
) {
    var globalMode by remember(group.id, group.roleIds) { mutableStateOf(group.roleIds.isEmpty()) }
    var pickedRoleIds by remember(group.id, group.roleIds) {
        mutableStateOf(group.roleIds.filter { rid -> state.tax.roles.any { it.id == rid } }.toSet())
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(480.dp)
                .glassModalSurface(shape = RoundedCornerShape(16.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("分组适用角色范围 · ${group.name}", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                DIconButton(DI.Close, onClick = onDismiss)
            }
            Text(
                "设为「仅对指定角色生效」后，开启「选标自动折叠非当前角色分组」时，未包含这些角色的稿件在选标签时会自动折叠此分组。",
                color = Muted,
                fontSize = 11.5.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DChip("全局通用（所有稿件）", selected = globalMode) { globalMode = true }
                DChip("仅对指定角色生效", selected = !globalMode) { globalMode = false }
            }
            if (!globalMode) {
                if (state.tax.roles.isEmpty()) {
                    Text("库内暂无角色，请先创建角色。", color = Amber, fontSize = 12.sp)
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        state.tax.worlds.forEach { w ->
                            val rs = state.tax.rolesOf(w.id)
                            if (rs.isNotEmpty()) {
                                Text(w.name, color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    rs.forEach { r ->
                                        val on = r.id in pickedRoleIds
                                        DChip(r.name, selected = on) {
                                            pickedRoleIds = if (on) pickedRoleIds - r.id else pickedRoleIds + r.id
                                        }
                                    }
                                }
                            }
                        }
                        val loose = state.tax.roles.filter { it.worldId == null }
                        if (loose.isNotEmpty()) {
                            Text("未归入世界观", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                loose.forEach { r ->
                                    val on = r.id in pickedRoleIds
                                    DChip(r.name, selected = on) {
                                        pickedRoleIds = if (on) pickedRoleIds - r.id else pickedRoleIds + r.id
                                    }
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
                    text = "保存范围",
                    primary = true,
                    enabled = globalMode || pickedRoleIds.isNotEmpty(),
                    onClick = {
                        val ordered = if (globalMode) emptyList() else state.tax.roles.map { it.id }.filter { it in pickedRoleIds }
                        state.runEntityAction("更新分组「${group.name}」适用角色") {
                            state.tags.setGroupRoles(group.id, ordered)
                        }
                        onDismiss()
                    },
                )
            }
        }
    }
}

private data class WorldRoleSection(
    val key: String,
    val title: String,
    val isCurrentWorld: Boolean,
    val roles: List<com.yejing.artvault.Role>,
)

/**
 * 按世界观分组折叠的角色选择器（支持跨世界观选人）：
 * - 指定 activeWorldId 时：当前世界观置顶并默认展开，含已选/排除角色的跨世界观组同步展开，其余世界观默认折叠（点击标题即可展开）。
 * - 未指定 activeWorldId 时：默认全部展开，可按世界观折叠整理。
 * - 仅 1 个有效分组时直接平铺芯片，不额外占用标题行。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopWorldRolePicker(
    tax: Taxonomy,
    activeWorldId: String?,
    selectedRoleIds: Set<String>,
    excludedRoleIds: Set<String> = emptySet(),
    allowedRoleIds: Set<String>? = null,
    contextKey: Any? = null,
    chipLabel: (com.yejing.artvault.Role, Boolean, Boolean) -> String = { r, _, exc -> if (exc) "不含 ${r.name}" else r.name },
    onToggleRole: (com.yejing.artvault.Role) -> Unit,
) {
    val sections = remember(tax.worlds, tax.roles, activeWorldId, allowedRoleIds) {
        val knownWorldIds = tax.worlds.mapTo(HashSet()) { it.id }
        val built = ArrayList<WorldRoleSection>()
        tax.worlds.forEach { w ->
            val rs = tax.rolesOf(w.id).let { list ->
                if (allowedRoleIds == null) list else list.filter { it.id in allowedRoleIds }
            }
            if (rs.isNotEmpty()) {
                built += WorldRoleSection(
                    key = w.id,
                    title = w.name,
                    isCurrentWorld = activeWorldId != null && w.id == activeWorldId,
                    roles = rs,
                )
            }
        }
        val orphan = tax.roles.filter { r ->
            (r.worldId == null || r.worldId !in knownWorldIds) &&
                (allowedRoleIds == null || r.id in allowedRoleIds)
        }
        if (orphan.isNotEmpty()) {
            built += WorldRoleSection(
                key = "__UNASSIGNED_WORLD__",
                title = "未归入世界观",
                isCurrentWorld = false,
                roles = orphan,
            )
        }
        if (activeWorldId != null) {
            built.sortedByDescending { it.isCurrentWorld }
        } else {
            built
        }
    }

    if (sections.isEmpty()) return

    if (sections.size == 1) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            sections.first().roles.forEach { r ->
                val inc = r.id in selectedRoleIds
                val exc = r.id in excludedRoleIds
                DChip(chipLabel(r, inc, exc), selected = inc, excluded = exc) { onToggleRole(r) }
            }
        }
        return
    }

    var manualOverrides by remember(activeWorldId, contextKey) { mutableStateOf<Map<String, Boolean>>(emptyMap()) }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        sections.forEach { sec ->
            val activeCount = sec.roles.count { it.id in selectedRoleIds || it.id in excludedRoleIds }
            val defaultExpanded = when {
                activeWorldId == null -> true
                sec.isCurrentWorld -> true
                activeCount > 0 -> true
                else -> false
            }
            val expanded = manualOverrides[sec.key] ?: defaultExpanded
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { manualOverrides = manualOverrides + (sec.key to !expanded) }
                    .padding(vertical = 2.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (expanded) "▾" else "▸", color = if (sec.isCurrentWorld) Accent else Muted, fontSize = 10.5.sp)
                Spacer(Modifier.width(4.dp))
                Text(
                    text = sec.title,
                    color = if (sec.isCurrentWorld) Accent else if (activeCount > 0) Paper else OnMid,
                    fontSize = 11.sp,
                    fontWeight = if (sec.isCurrentWorld || activeCount > 0) FontWeight.SemiBold else FontWeight.Medium,
                )
                if (sec.isCurrentWorld) {
                    Spacer(Modifier.width(5.dp))
                    Text("当前", color = Accent.copy(alpha = 0.85f), fontSize = 9.5.sp)
                }
                Spacer(Modifier.width(5.dp))
                Text("${sec.roles.size}", color = Muted, fontSize = 10.5.sp)
                if (activeCount > 0) {
                    Spacer(Modifier.width(6.dp))
                    Text("已选 $activeCount", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (expanded) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(start = 6.dp, bottom = 2.dp),
                ) {
                    sec.roles.forEach { r ->
                        val inc = r.id in selectedRoleIds
                        val exc = r.id in excludedRoleIds
                        DChip(chipLabel(r, inc, exc), selected = inc, excluded = exc) { onToggleRole(r) }
                    }
                }
            }
        }
    }
}
