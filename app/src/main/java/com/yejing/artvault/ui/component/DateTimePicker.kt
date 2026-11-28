package com.yejing.artvault.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yejing.artvault.Accent
import com.yejing.artvault.AccentC
import com.yejing.artvault.AccentC2
import com.yejing.artvault.CHigh
import com.yejing.artvault.CardBg
import com.yejing.artvault.Dates
import com.yejing.artvault.Ink
import com.yejing.artvault.Muted
import com.yejing.artvault.OnAccent
import com.yejing.artvault.OnMid
import com.yejing.artvault.Outline
import com.yejing.artvault.OutlineSoft
import com.yejing.artvault.Paper
import com.yejing.artvault.Space
import com.yejing.artvault.T
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

internal data class CalendarDayCell(
    val date: LocalDate,
    val inCurrentMonth: Boolean,
)

/**
 * 构建固定 6 行 × 7 列（共 42 格，周日起始）的月历网格数据。
 * 固定 6 行可保证切换不同月份时弹窗高度恒定不跳动，首尾邻月日期可直接点选切月。
 */
internal fun buildCalendarCells(month: YearMonth): List<CalendarDayCell> {
    val firstOfMonth = month.atDay(1)
    // DayOfWeek: MONDAY=1 .. SUNDAY=7 -> 周日列索引为 0
    val leading = firstOfMonth.dayOfWeek.value % 7
    val start = firstOfMonth.minusDays(leading.toLong())
    return List(42) { idx ->
        val d = start.plusDays(idx.toLong())
        CalendarDayCell(date = d, inCurrentMonth = YearMonth.from(d) == month)
    }
}

private val WEEKDAYS = listOf("日", "一", "二", "三", "四", "五", "六")
private val WHEEL_ITEM_H = 34.dp
private const val MIN_YEAR = 2005
private const val MAX_YEAR_OFFSET = 2

/**
 * 收稿时间一屏综合选择器：
 * - 上半区：自绘 7 等分月历（窄屏绝不挤压任何一列，点顶栏年月可秒切任意历史年份与月份，支持左右划动切月）；
 * - 下半区：「记录时刻」开关（关闭即存 `yyyy-MM-dd` 只记日期；开启即展示紧凑双列惯性滚轮，点数字或切「手输」可直接敲键盘两位数时分）。
 */
@Composable
fun DateTimeDialog(
    initial: String?,
    onDismiss: () -> Unit,
    title: String = "收稿时间",
    /** 仅选日期模式（如筛选面板起止日期区间）：隐藏底部时刻开关与滚轮，固定返回 `yyyy-MM-dd` */
    dateOnly: Boolean = false,
    onConfirm: (String) -> Unit,
) {
    val parsed = remember(initial) { Dates.parse(initial) }
    val today = remember { LocalDate.now() }
    val nowTime = remember { LocalTime.now() }

    var pickedDate by remember(initial) { mutableStateOf(parsed?.toLocalDate() ?: today) }
    var viewMonth by remember(initial) { mutableStateOf(YearMonth.from(parsed?.toLocalDate() ?: today)) }
    var pickingYearMonth by remember { mutableStateOf(false) }

    val initHasTime = remember(initial, dateOnly) {
        !dateOnly && (initial.isNullOrBlank() || Dates.hasTime(initial))
    }
    var includeTime by remember(initial, dateOnly) { mutableStateOf(initHasTime) }
    var manualTimeInput by remember { mutableStateOf(false) }

    var hour by remember(initial) {
        mutableIntStateOf(if (initHasTime) (parsed?.hour ?: nowTime.hour) else nowTime.hour)
    }
    var minute by remember(initial) {
        mutableIntStateOf(if (initHasTime) (parsed?.minute ?: nowTime.minute) else nowTime.minute)
    }
    // 保留已有秒数，避免同一天多张稿因编辑时间丢失秒级先后顺序
    val seconds = remember(initial) {
        val t = initial?.trim().orEmpty()
        if (t.length >= 19) t.substring(17, 19).toIntOrNull()?.coerceIn(0, 59) ?: 0 else 0
    }

    val cfg = LocalConfiguration.current
    val isLandscape = cfg.screenWidthDp > cfg.screenHeightDp

    fun confirmSelection() {
        if (!dateOnly && includeTime) {
            onConfirm(Dates.of(pickedDate, hour.coerceIn(0, 23), minute.coerceIn(0, 59), seconds))
        } else {
            onConfirm(pickedDate.toString())
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isLandscape) 16.dp else 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (isLandscape) {
                Row(
                    Modifier
                        .widthIn(max = 620.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(CardBg)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(24.dp))
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column(Modifier.weight(1.15f)) {
                        CalendarSection(
                            pickedDate = pickedDate,
                            today = today,
                            viewMonth = viewMonth,
                            pickingYearMonth = pickingYearMonth,
                            onToggleYearMonth = { pickingYearMonth = !pickingYearMonth },
                            onChangeMonth = { viewMonth = it },
                            onPickDate = { d ->
                                pickedDate = d
                                viewMonth = YearMonth.from(d)
                            },
                            onPickYearMonth = { ym ->
                                viewMonth = ym
                                val clampedDay = minOf(pickedDate.dayOfMonth, ym.lengthOfMonth())
                                pickedDate = ym.atDay(clampedDay)
                                pickingYearMonth = false
                            },
                        )
                    }
                    Column(Modifier.weight(0.95f)) {
                        HeaderPreviewLine(title, pickedDate, !dateOnly && includeTime, hour, minute, dateOnly)
                        if (!dateOnly) {
                            Spacer(Modifier.height(10.dp))
                            TimeSection(
                                includeTime = includeTime,
                                manualInput = manualTimeInput,
                                hour = hour,
                                minute = minute,
                                onToggleInclude = {
                                    includeTime = !includeTime
                                    if (!includeTime) manualTimeInput = false
                                },
                                onToggleManual = { manualTimeInput = !manualTimeInput },
                                onTimeChange = { h, m ->
                                    hour = h
                                    minute = m
                                },
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        ActionFooter(onDismiss = onDismiss, onConfirm = ::confirmSelection)
                    }
                }
            } else {
                Column(
                    Modifier
                        .widthIn(max = 384.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(CardBg)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(24.dp))
                        .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 8.dp),
                ) {
                    HeaderPreviewLine(title, pickedDate, !dateOnly && includeTime, hour, minute, dateOnly)
                    Spacer(Modifier.height(10.dp))

                    CalendarSection(
                        pickedDate = pickedDate,
                        today = today,
                        viewMonth = viewMonth,
                        pickingYearMonth = pickingYearMonth,
                        onToggleYearMonth = { pickingYearMonth = !pickingYearMonth },
                        onChangeMonth = { viewMonth = it },
                        onPickDate = { d ->
                            pickedDate = d
                            viewMonth = YearMonth.from(d)
                        },
                        onPickYearMonth = { ym ->
                            viewMonth = ym
                            val clampedDay = minOf(pickedDate.dayOfMonth, ym.lengthOfMonth())
                            pickedDate = ym.atDay(clampedDay)
                            pickingYearMonth = false
                        },
                    )

                    if (!dateOnly) {
                        Spacer(Modifier.height(10.dp))
                        HairLine(color = OutlineSoft)
                        Spacer(Modifier.height(10.dp))

                        TimeSection(
                            includeTime = includeTime,
                            manualInput = manualTimeInput,
                            hour = hour,
                            minute = minute,
                            onToggleInclude = {
                                includeTime = !includeTime
                                if (!includeTime) manualTimeInput = false
                            },
                            onToggleManual = { manualTimeInput = !manualTimeInput },
                            onTimeChange = { h, m ->
                                hour = h
                                minute = m
                            },
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    ActionFooter(onDismiss = onDismiss, onConfirm = ::confirmSelection)
                }
            }
        }
    }
}

@Composable
private fun HeaderPreviewLine(
    title: String,
    pickedDate: LocalDate,
    includeTime: Boolean,
    hour: Int,
    minute: Int,
    dateOnly: Boolean,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = T.titleSm, color = Paper)
        Spacer(Modifier.weight(1f))
        val preview = when {
            dateOnly -> pickedDate.toString()
            includeTime -> "%s %02d:%02d".format(pickedDate.toString(), hour, minute)
            else -> "${pickedDate}（仅日期）"
        }
        Text(preview, style = T.num, color = Accent, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ActionFooter(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.End,
    ) {
        TextButton(onClick = onDismiss) {
            Text("取消", style = T.body, color = Muted)
        }
        Spacer(Modifier.width(Space.xs))
        TextButton(onClick = onConfirm) {
            Text("确定", style = T.body, color = Accent, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun CalendarSection(
    pickedDate: LocalDate,
    today: LocalDate,
    viewMonth: YearMonth,
    pickingYearMonth: Boolean,
    onToggleYearMonth: () -> Unit,
    onChangeMonth: (YearMonth) -> Unit,
    onPickDate: (LocalDate) -> Unit,
    onPickYearMonth: (YearMonth) -> Unit,
) {
    val density = LocalDensity.current
    val swipeThresholdPx = remember(density) { with(density) { 42.dp.toPx() } }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(if (pickingYearMonth) AccentC else CHigh)
                .border(1.dp, if (pickingYearMonth) AccentC2 else OutlineSoft, RoundedCornerShape(10.dp))
                .clickable(onClick = onToggleYearMonth)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                "${viewMonth.year} 年 ${viewMonth.monthValue} 月",
                style = T.bodySm,
                color = if (pickingYearMonth) Accent else Paper,
                fontWeight = FontWeight.Medium,
            )
            GIcon(
                GI.ChevronDown,
                if (pickingYearMonth) Accent else Muted,
                size = 13.dp,
                modifier = Modifier.graphicsLayer { rotationZ = if (pickingYearMonth) 180f else 0f },
            )
        }

        Spacer(Modifier.weight(1f))

        if (!pickingYearMonth) {
            if (pickedDate != today || viewMonth != YearMonth.from(today)) {
                Text(
                    "今天",
                    style = T.micro,
                    color = Accent,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AccentC)
                        .clickable { onPickDate(today) }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            MonthStepButton("‹") { onChangeMonth(viewMonth.minusMonths(1)) }
            Spacer(Modifier.width(4.dp))
            MonthStepButton("›") { onChangeMonth(viewMonth.plusMonths(1)) }
        }
    }

    Spacer(Modifier.height(8.dp))

    // 星期表头（22dp）+ 6 行日期格（6 * 36dp = 216dp）= 238dp 固定高度，切年月速选时不跳动
    if (pickingYearMonth) {
        YearMonthQuickPicker(
            current = viewMonth,
            maxYear = today.year + MAX_YEAR_OFFSET,
            onPick = onPickYearMonth,
        )
    } else {
        val cells = remember(viewMonth) { buildCalendarCells(viewMonth) }
        var dragSum by remember { mutableFloatStateOf(0f) }

        Column(
            Modifier
                .fillMaxWidth()
                .pointerInput(viewMonth) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragSum = 0f },
                        onDragEnd = {
                            if (dragSum > swipeThresholdPx) {
                                onChangeMonth(viewMonth.minusMonths(1))
                            } else if (dragSum < -swipeThresholdPx) {
                                onChangeMonth(viewMonth.plusMonths(1))
                            }
                            dragSum = 0f
                        },
                        onDragCancel = { dragSum = 0f },
                    ) { _, dragAmount ->
                        dragSum += dragAmount
                    }
                },
        ) {
            Row(Modifier.fillMaxWidth().height(22.dp), verticalAlignment = Alignment.CenterVertically) {
                WEEKDAYS.forEach { w ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(w, style = T.micro, color = Muted, maxLines = 1, softWrap = false)
                    }
                }
            }
            cells.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
                    week.forEach { cell ->
                        val isSelected = cell.date == pickedDate
                        val isToday = cell.date == today
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable { onPickDate(cell.date) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) Accent else CardBg)
                                    .then(
                                        if (isToday && !isSelected) Modifier.border(1.dp, Accent, CircleShape)
                                        else Modifier
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    cell.date.dayOfMonth.toString(),
                                    style = T.numLg,
                                    fontWeight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Normal,
                                    color = when {
                                        isSelected -> OnAccent
                                        !cell.inCurrentMonth -> Muted.copy(alpha = 0.38f)
                                        isToday -> Accent
                                        else -> Paper
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthStepButton(symbol: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(CHigh)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, style = T.titleSm, color = OnMid)
    }
}

@Composable
private fun YearMonthQuickPicker(
    current: YearMonth,
    maxYear: Int,
    onPick: (YearMonth) -> Unit,
) {
    val startYear = minOf(MIN_YEAR, current.year)
    // 从左到右按年份递增排列，初始定位到当前选中年份附近
    val years = remember(startYear, maxYear) { (startYear..maxYear).toList() }
    var selYear by remember(current) { mutableIntStateOf(current.year) }
    val initIdx = remember(years, current.year) {
        (years.indexOf(current.year) - 2).coerceAtLeast(0)
    }
    val yearListState = rememberLazyListState(initialFirstVisibleItemIndex = initIdx)

    LaunchedEffect(selYear) {
        val idx = years.indexOf(selYear)
        if (idx >= 0) {
            val visible = yearListState.layoutInfo.visibleItemsInfo
            val inView = visible.any { it.index == idx }
            if (!inView) {
                yearListState.animateScrollToItem((idx - 2).coerceAtLeast(0))
            }
        }
    }

    Column(Modifier.fillMaxWidth().height(238.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MonthStepButton("‹") { selYear = (selYear - 1).coerceAtLeast(startYear) }
            Text(
                "$selYear 年",
                style = T.body,
                color = Paper,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            MonthStepButton("›") { selYear = (selYear + 1).coerceAtMost(maxYear) }
        }

        Spacer(Modifier.height(8.dp))

        LazyRow(
            state = yearListState,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(years, key = { it }) { y ->
                val active = y == selYear
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (active) Accent else CHigh)
                        .clickable { selYear = y }
                        .padding(horizontal = 11.dp, vertical = 5.dp),
                ) {
                    Text(
                        "$y",
                        style = T.num,
                        color = if (active) OnAccent else OnMid,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Column(
            Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            (1..12).chunked(4).forEach { rowMonths ->
                Row(
                    Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    rowMonths.forEach { m ->
                        val isCur = selYear == current.year && m == current.monthValue
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isCur) Accent else CHigh)
                                .border(1.dp, if (isCur) Accent else OutlineSoft, RoundedCornerShape(10.dp))
                                .clickable { onPick(YearMonth.of(selYear, m)) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "${m}月",
                                style = T.bodySm,
                                color = if (isCur) OnAccent else Paper,
                                fontWeight = if (isCur) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeSection(
    includeTime: Boolean,
    manualInput: Boolean,
    hour: Int,
    minute: Int,
    onToggleInclude: () -> Unit,
    onToggleManual: () -> Unit,
    onTimeChange: (Int, Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onToggleInclude)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(18.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (includeTime) Accent else CHigh)
                        .border(1.dp, if (includeTime) Accent else Outline, RoundedCornerShape(5.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (includeTime) {
                        GIcon(GI.Check, OnAccent, size = 12.dp, strokeWidth = 2.5f)
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    if (includeTime) "记录具体时刻" else "只记日期（不含时分）",
                    style = T.bodySm,
                    color = if (includeTime) Paper else Muted,
                    fontWeight = if (includeTime) FontWeight.Medium else FontWeight.Normal,
                )
            }

            if (includeTime) {
                Text(
                    if (manualInput) "切换滚轮" else "键盘手输",
                    style = T.micro,
                    color = Accent,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AccentC)
                        .border(1.dp, AccentC2, RoundedCornerShape(50))
                        .clickable(onClick = onToggleManual)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            } else {
                Text(
                    "＋添加时刻",
                    style = T.micro,
                    color = Accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(CHigh)
                        .clickable(onClick = onToggleInclude)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        if (includeTime) {
            Spacer(Modifier.height(8.dp))
            if (manualInput) {
                NumericTimeInputBar(
                    hour = hour,
                    minute = minute,
                    onTimeChange = onTimeChange,
                )
            } else {
                WheelTimePickerBar(
                    hour = hour,
                    minute = minute,
                    onTimeChange = onTimeChange,
                    onTapCenterToType = onToggleManual,
                )
            }
        }
    }
}

@Composable
private fun WheelTimePickerBar(
    hour: Int,
    minute: Int,
    onTimeChange: (Int, Int) -> Unit,
    onTapCenterToType: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(WHEEL_ITEM_H * 3)
            .clip(RoundedCornerShape(14.dp))
            .background(Ink)
            .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        // 中心选中高亮槽条
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .height(WHEEL_ITEM_H)
                .clip(RoundedCornerShape(9.dp))
                .background(AccentC)
                .border(1.dp, AccentC2, RoundedCornerShape(9.dp)),
        )

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SnapWheelColumn(
                count = 24,
                selected = hour,
                suffix = "时",
                modifier = Modifier.weight(1f),
                onSelected = { h -> if (h != hour) onTimeChange(h, minute) },
                onTapSelected = onTapCenterToType,
            )
            Text(
                ":",
                style = T.titleSm,
                color = Accent,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            SnapWheelColumn(
                count = 60,
                selected = minute,
                suffix = "分",
                modifier = Modifier.weight(1f),
                onSelected = { m -> if (m != minute) onTimeChange(hour, m) },
                onTapSelected = onTapCenterToType,
            )
        }
    }
}

@Composable
private fun SnapWheelColumn(
    count: Int,
    selected: Int,
    suffix: String,
    modifier: Modifier = Modifier,
    onSelected: (Int) -> Unit,
    onTapSelected: () -> Unit,
) {
    val density = LocalDensity.current
    val itemHPx = remember(density) { with(density) { WHEEL_ITEM_H.roundToPx() }.coerceAtLeast(1) }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selected.coerceIn(0, count - 1))
    val fling = rememberSnapFlingBehavior(lazyListState = state)
    val scope = rememberCoroutineScope()

    val centeredIndex by remember(state, itemHPx, count) {
        derivedStateOf {
            (state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > itemHPx / 2) 1 else 0)
                .coerceIn(0, count - 1)
        }
    }

    LaunchedEffect(centeredIndex) {
        onSelected(centeredIndex)
    }

    LaunchedEffect(selected) {
        if (!state.isScrollInProgress && centeredIndex != selected) {
            state.scrollToItem(selected.coerceIn(0, count - 1))
        }
    }

    LazyColumn(
        state = state,
        flingBehavior = fling,
        contentPadding = PaddingValues(vertical = WHEEL_ITEM_H),
        modifier = modifier.height(WHEEL_ITEM_H * 3),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(count) { idx ->
            val isCenter = idx == centeredIndex
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(WHEEL_ITEM_H)
                    .clickable {
                        if (isCenter) {
                            onTapSelected()
                        } else {
                            scope.launch { state.animateScrollToItem(idx) }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "%02d %s".format(idx, suffix),
                    style = if (isCenter) T.numLg else T.num,
                    fontWeight = if (isCenter) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isCenter) Accent else Muted,
                    modifier = Modifier.alpha(if (isCenter) 1f else 0.58f),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun NumericTimeInputBar(
    hour: Int,
    minute: Int,
    onTimeChange: (Int, Int) -> Unit,
) {
    val hourFocus = remember { FocusRequester() }
    val minFocus = remember { FocusRequester() }

    var hField by remember {
        val init = "%02d".format(hour)
        mutableStateOf(TextFieldValue(init, selection = TextRange(0, init.length)))
    }
    var mField by remember {
        val init = "%02d".format(minute)
        mutableStateOf(TextFieldValue(init, selection = TextRange(0, init.length)))
    }

    LaunchedEffect(Unit) {
        runCatching { hourFocus.requestFocus() }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Ink)
            .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp))
            .padding(vertical = 12.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            TimeDigitBox(
                value = hField,
                label = "时 (00–23)",
                focusRequester = hourFocus,
                onValueChange = { next ->
                    val digits = next.text.filter(Char::isDigit).take(2)
                    val num = digits.toIntOrNull()
                    if (digits.isEmpty()) {
                        hField = next.copy(text = "")
                        onTimeChange(0, minute)
                    } else if (num != null && num in 0..23) {
                        hField = TextFieldValue(digits, TextRange(digits.length))
                        onTimeChange(num, minute)
                        if (digits.length == 2 || num >= 3) {
                            mField = mField.copy(selection = TextRange(0, mField.text.length))
                            runCatching { minFocus.requestFocus() }
                        }
                    }
                },
            )
            Text(
                ":",
                style = T.title,
                color = Accent,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
            TimeDigitBox(
                value = mField,
                label = "分 (00–59)",
                focusRequester = minFocus,
                onValueChange = { next ->
                    val digits = next.text.filter(Char::isDigit).take(2)
                    val num = digits.toIntOrNull()
                    if (digits.isEmpty()) {
                        mField = next.copy(text = "")
                        onTimeChange(hour, 0)
                    } else if (num != null && num in 0..59) {
                        mField = TextFieldValue(digits, TextRange(digits.length))
                        onTimeChange(hour, num)
                    }
                },
            )
        }
    }
}

@Composable
private fun TimeDigitBox(
    value: TextFieldValue,
    label: String,
    focusRequester: FocusRequester,
    onValueChange: (TextFieldValue) -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .width(76.dp)
                .height(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CardBg)
                .border(1.dp, AccentC2, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                textStyle = T.titleSm.copy(
                    color = Paper,
                    textAlign = TextAlign.Center,
                    fontFeatureSettings = "tnum",
                ),
                cursorBrush = SolidColor(Accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = T.micro, color = Muted)
    }
}
