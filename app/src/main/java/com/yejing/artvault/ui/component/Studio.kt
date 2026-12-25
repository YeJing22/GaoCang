package com.yejing.artvault.ui.component

import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.*
import kotlin.math.roundToInt

/** Cut corners and open strokes echo the edges of a mounted print. */
internal enum class Mark(val path: String) {
    Library("M3 6 V19 Q3 21 5 21 H18 M6 3 H19 Q21 3 21 5 V16 Q21 18 19 18 H8 Q6 18 6 16 Z M6 14 L11 9 L16 14 L18 12 L21 15 M16 7 H16.5"),
    Archive("M3 6 V20 H9 V4 H5 Q3 4 3 6 M12 5 V20 M16 5 L19 4 L22 19 L18 20 Z M5.5 8 H6.5"),
    Review("M3 20 H21 M5 16 V10 M12 16 V4 M19 16 V8"),
    Studio("M4 7 H12 M16 7 H20 M4 17 H8 M12 17 H20 M12 4 V10 M8 14 V20"),
    Search("M17.5 10.5 A7 7 0 1 1 3.5 10.5 A7 7 0 1 1 17.5 10.5 M16 16 L21 21"),
    Filter("M3 5 H21 M6 12 H18 M9 19 H15"),
    Add("M12 4 V20 M4 12 H20"),
    More("M4 12 H4.5 M11.75 12 H12.25 M19.5 12 H20"),
    Stacked("M7 3 H21 V17 H7 Z M3 7 V21 H17"),
    Scan("M3 8 V4 H8 M16 4 H21 V8 M3 16 V20 H8 M16 20 H21 V16 M2 12 H22"),
    Poster("M4 3 H20 V21 H4 Z M4 14 L10 9 L15 14 L18 11 L20 13 M8 17 H14"),
    Pin("M6 4 H18 V21 L12 17 L6 21 Z"),
    Arrow("M20 12 H4 M11 5 L4 12 L11 19"),
    Cross("M6 6 L18 18 M6 18 L18 6"),
    Check("M4 12 L10 18 L20 6"),
    Grid2("M4 4 H10 V20 H4 Z M14 4 H20 V20 H14 Z"),
    Grid3("M3 4 H7 V20 H3 Z M10 4 H14 V20 H10 Z M17 4 H21 V20 H17 Z"),
    Sort("M3 6 H14 M3 12 H11 M3 18 H8 M18 4 V20 M14 16 L18 20 L22 16"),
    LocateGraph("M9 3 H3 V9 M15 3 H21 V9 M3 15 V21 H9 M15 21 H21 V15 M9 12 H15 M12 9 V15"),
    Omit("M21 12 A9 9 0 1 1 3 12 A9 9 0 1 1 21 12 M8 12 H16"),
    Network("M5 12 L12 5 L20 15 L11 20 Z M5 12 L20 15 M12 5 L11 20"),
}

@Composable
internal fun Glyph(mark: Mark, tint: Color = Paper, side: Dp = 21.dp, modifier: Modifier = Modifier) {
    val path = remember(mark) { PathParser().parsePathString(mark.path).toPath() }
    Canvas(modifier.size(side)) {
        val factor = size.minDimension / 24f
        withTransform({ scale(factor, factor, Offset.Zero) }) {
            drawPath(
                path,
                tint,
                style = Stroke(
                    if (mark == Mark.More) 3f else 1.7f,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
    }
}

@Composable
internal fun Tool(mark: Mark, label: String, tint: Color = Paper, modifier: Modifier = Modifier, click: () -> Unit) {
    Box(
        modifier
            .size(44.dp)
            .clip(RoundedCornerShape(8.dp))
            .semantics { contentDescription = label }
            .clickable(role = Role.Button, onClick = click),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(mark, tint)
    }
}

@Composable
internal fun StudioChoice(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val bg by rememberAppColorAsState(if (!active) CardBg else if (danger) WarnC else AccentC, 130)
    val fg by rememberAppColorAsState(if (!active) OnMid else if (danger) Warn else Accent, 130)
    Box(
        modifier
            .heightIn(min = 38.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .semantics { selected = active }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = T.label,
            color = fg,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            modifier = Modifier.widthIn(max = 288.dp).horizontalScroll(rememberScrollState()),
        )
    }
}

@Composable
internal fun PageHeading(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .heightIn(min = 54.dp)
            .padding(start = if (onBack == null) 16.dp else 4.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) Tool(Mark.Arrow, "返回", click = onBack)
        Text(title, style = T.title, color = Paper, modifier = Modifier.weight(1f))
        actions()
    }
}

/**
 * 简洁短细线分页条，附带未激活页的筛选小圆点提示。
 */
@Composable
internal fun EditionTabs(
    labels: List<String>,
    active: Int,
    modifier: Modifier = Modifier,
    marked: List<Boolean> = emptyList(),
    compact: Boolean = false,
    onClick: (Int) -> Unit,
) {
    if (labels.isEmpty()) return
    val cursor by rememberAppFloatAsState(active.coerceIn(labels.indices).toFloat(), tween(210, easing = Motion.decelerate))
    val tint = Paper
    val spot = Accent
    val unitHeight = if (compact) 42.dp else 48.dp
    Box(modifier.fillMaxWidth()) {
        if (!compact) HairLine(Modifier.align(Alignment.BottomCenter), color = OutlineSoft)
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            labels.forEachIndexed { index, label ->
                val chosen = active == index
                val ink by rememberAppColorAsState(if (chosen) Paper else Muted, 155)
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = unitHeight)
                        .selectable(chosen, role = Role.Tab) { onClick(index) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            label,
                            color = ink,
                            style = T.body.copy(
                                fontSize = if (compact) 15.sp else 16.sp,
                                fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                        )
                        if (marked.getOrNull(index) == true) {
                            Box(
                                Modifier
                                    .padding(start = 4.dp)
                                    .size(5.dp)
                                    .background(spot, CircleShape)
                                    .semantics { contentDescription = "有筛选条件" },
                            )
                        }
                    }
                }
            }
        }
        if (active in labels.indices) Canvas(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp)) {
            val width = size.width / labels.size
            val centre = (cursor + .5f) * width
            val extent = minOf(width * .28f, (if (compact) 14.dp else 18.dp).toPx())
            val y = size.height - 2.dp.toPx()
            drawLine(
                tint,
                Offset(centre - extent, y),
                Offset(centre + extent, y),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

/** Used for mutually exclusive modes; the whole track has a single selection surface. */
@Composable
internal fun ChoiceTrack(
    labels: List<String>,
    index: Int,
    modifier: Modifier = Modifier,
    height: Dp = 42.dp,
    marked: List<Boolean> = emptyList(),
    selectedColor: Color = Accent,
    trackColor: Color = CardBg,
    onSelect: (Int) -> Unit,
) {
    if (labels.isEmpty()) return
    val cursor by rememberAppFloatAsState(index.coerceIn(labels.indices).toFloat(), tween(185, easing = Motion.decelerate))
    val rim = RoundedCornerShape(11.dp)
    val shape = RoundedCornerShape(8.dp)
    val face = if (ThemeState.palette.isDark) CHigh else Color.White
    BoxWithConstraints(modifier.heightIn(min = height).clip(rim).background(trackColor).padding(3.dp)) {
        val tab = maxWidth / labels.size
        val density = LocalDensity.current
        if (index in labels.indices) Box(Modifier.matchParentSize()) {
            Box(
                Modifier
                    .offset { IntOffset((cursor * with(density) { tab.toPx() }).roundToInt(), 0) }
                    .width(tab)
                    .fillMaxHeight()
                    .shadow(1.5.dp, shape)
                    .background(face, shape),
            )
        }
        val labelStyle = if (labels.size >= 5 && tab < 70.dp) T.micro else T.label
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            labels.forEachIndexed { i, label ->
                val chosen = index == i
                val fg by rememberAppColorAsState(if (chosen) selectedColor else OnMid, 135)
                Row(
                    Modifier
                        .weight(1f)
                        .heightIn(min = height - 6.dp)
                        .clip(shape)
                        .selectable(chosen, role = Role.RadioButton) { onSelect(i) }
                        .padding(horizontal = 2.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        label,
                        style = labelStyle,
                        fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        color = fg,
                    )
                    if (marked.getOrNull(i) == true) {
                        Box(Modifier.padding(start = 3.dp).size(4.dp).background(Accent, CircleShape))
                    }
                }
            }
        }
    }
}

@Composable
internal fun MatchControls(
    choices: List<String>,
    current: Int,
    excluding: Boolean,
    setOperator: (Int) -> Unit,
    toggleExclusion: () -> Unit,
) {
    val negative by rememberAppColorAsState(if (excluding) Warn else OnMid, 145)
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        ChoiceTrack(
            choices,
            current,
            Modifier.weight(1f),
            selectedColor = if (excluding) OnMid else Accent,
            onSelect = setOperator,
        )
        Row(
            Modifier
                .heightIn(min = 42.dp)
                .clip(shape)
                .background(if (excluding) WarnC else Color.Transparent)
                .border(1.dp, if (excluding) Warn.copy(alpha = .36f) else Outline, shape)
                .toggleable(excluding, role = Role.Switch) { toggleExclusion() }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Glyph(Mark.Omit, negative, 16.dp)
            Text("排除", style = T.label, color = negative, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** A cut leading corner and a punched dot distinguish tags from commands and pages. */
private val labelShape = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): androidx.compose.ui.graphics.Outline {
        val r = minOf(with(density) { 7.dp.toPx() }, size.height / 3, size.width / 4)
        val width = size.width
        val height = size.height
        val path = Path().apply {
            moveTo(r * 1.45f, 0f)
            lineTo(width - r, 0f)
            quadraticTo(width, 0f, width, r)
            lineTo(width, height - r)
            quadraticTo(width, height, width - r, height)
            lineTo(r * 1.45f, height)
            lineTo(0f, height * .64f)
            lineTo(0f, height * .36f)
            close()
        }
        return androidx.compose.ui.graphics.Outline.Generic(path)
    }
}

@Composable
internal fun TagLabel(
    name: String,
    selected: Boolean = false,
    excluded: Boolean = false,
    count: Int? = null,
    onClick: () -> Unit,
) {
    val color by rememberAppColorAsState(
        when {
            excluded -> Warn
            selected -> OnAccent
            else -> Paper
        },
        135,
    )
    val bg by rememberAppColorAsState(
        when {
            excluded -> WarnC
            selected -> Accent
            else -> CardBg
        },
        135,
    )
    Row(
        Modifier
            .widthIn(max = 288.dp)
            .heightIn(min = 37.dp)
            .clip(labelShape)
            .background(bg)
            .semantics { this.selected = selected || excluded; if (excluded) stateDescription = "已排除" }
            .clickable(role = Role.Checkbox, onClick = onClick)
            .padding(start = 6.dp, end = 9.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(13.dp), contentAlignment = Alignment.Center) {
            when {
                excluded -> Glyph(Mark.Omit, color, 13.dp)
                selected -> Glyph(Mark.Check, color, 13.dp)
                else -> Box(Modifier.size(5.dp).background(Accent.copy(alpha = .56f), CircleShape))
            }
        }
        Text(name, style = T.bodySm, color = color, modifier = Modifier.weight(1f, fill = false))
        if (count != null) Text(count.toString(), style = T.micro, color = color.copy(alpha = .78f))
    }
}
