package com.yejing.artvault

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun RoleGraphCanvas(
    viewport: RoleGraphViewport,
    roles: List<Role>,
    connections: List<RoleConnection>,
    clues: List<Triple<String, String, Int>>,
    focusId: String?,
    selectedId: String?,
    avatars: Map<String, ImageBitmap>,
    worldColors: Map<String, Color>,
    bottomInset: Dp,
    onSelect: (String?) -> Unit,
    onInspect: (RoleConnection) -> Unit,
    onClue: (String, String) -> Unit,
) {
    val density = LocalDensity.current
    val dp = density.density
    val measurer = rememberTextMeasurer()
    val initials = remember(roles, measurer, density) {
        roles.associate { role ->
            val end = if (role.name.isEmpty()) 0 else role.name.offsetByCodePoints(0, 1)
            role.id to measurer.measure(role.name.substring(0, end), style = T.titleSm)
        }
    }
    val names = remember(roles, measurer, density) {
        roles.associate { role ->
            role.id to measurer.measure(
                role.wrappingName, style = T.bodySm.copy(textAlign = TextAlign.Center, lineBreak = LineBreak.Heading),
                constraints = Constraints(maxWidth = (88f * dp).roundToInt()),
            )
        }
    }
    val labels = remember(connections, clues, measurer) {
        (connections.map { it.label } + clues.map { "同框 ${it.third}" }).distinct().associateWith {
            measurer.measure(it, style = T.bodySm)
        }
    }
    val selected = selectedId?.takeIf { it in names }
    val nearby = remember(connections, clues, selected) {
        if (selected == null) null else buildSet<String> {
            add(selected)
            connections.forEach {
                if (selected == it.fromId || selected == it.toId) add(it.otherId(selected))
            }
            clues.forEach { (a, b, _) ->
                if (selected == a) add(b) else if (selected == b) add(a)
            }
        }
    }
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    val layout = remember(roles, connections, clues, focusId, bounds, dp, names) {
        val links = connections.mapTo(mutableSetOf()) { it.key }
        clues.forEach { (a, b, _) -> links.add(pairKey(a, b)) }
        RoleGraphLayout(roles.map { it.id }, links, focusId?.takeIf { it in names }, bounds, dp,
            nameSizes = names.mapValues { it.value.size })
    }
    LaunchedEffect(layout) { viewport.arrange(layout) }
    val center = Offset(bounds.width / 2f, bounds.height / 2f)
    fun radius() = 30f * dp * viewport.scale.coerceIn(0.75f, 1.35f)
    fun position(id: String) = viewport.nodes[id]?.let { center + viewport.pan + it * viewport.scale }
    fun segment(a: String, b: String): GraphSegment? {
        val p = position(a) ?: return null
        val q = position(b) ?: return null
        return graphSegment(p, q, radius(), names.getValue(a).size, names.getValue(b).size, 4f * dp)
    }
    fun active(a: String, b: String) = selected == null || selected == a || selected == b

    val select by rememberUpdatedState(onSelect)
    val inspect by rememberUpdatedState(onInspect)
    val clue by rememberUpdatedState(onClue)
    Canvas(
        Modifier.fillMaxSize().padding(bottom = bottomInset)
            .onSizeChanged { bounds = it }
            .pointerInput(layout, connections, clues, selected, names, labels) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = down.position
                    val hit = roles.asReversed().firstOrNull { role ->
                        val p = position(role.id) ?: return@firstOrNull false
                        val delta = start - p
                        val r = radius()
                        val name = names.getValue(role.id).size
                        delta.getDistance() <= r + 3f * dp ||
                            (abs(delta.x) <= name.width / 2f + 4f * dp && delta.y in r..(r + name.height + 6f * dp))
                    }
                    var moved = false
                    var seenMulti = false
                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size >= 2) {
                            seenMulti = true
                            viewport.interruptMotion()
                            val anchor = event.calculateCentroid(useCurrent = false)
                            if (anchor.isSpecified) {
                                viewport.transform(anchor - center, event.calculatePan(), event.calculateZoom())
                            }
                            event.changes.forEach { it.consume() }
                        } else if (pressed.size == 1 && !seenMulti) {
                            val finger = pressed.first()
                            val delta = finger.position - if (moved) finger.previousPosition else start
                            if (!moved && delta.getDistance() > viewConfiguration.touchSlop) {
                                moved = true
                                viewport.interruptMotion()
                            }
                            if (moved) {
                                if (hit != null) {
                                    val p = viewport.nodes[hit.id]
                                    if (p != null) viewport.nodes[hit.id] = p + delta / viewport.scale
                                } else viewport.pan += delta
                                finger.consume()
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    if (moved || seenMulti) return@awaitEachGesture
                    if (hit != null) {
                        select(hit.id)
                        return@awaitEachGesture
                    }
                    var nearest = 19f * dp
                    var match: RoleConnection? = null
                    var inferred: Pair<String, String>? = null
                    for (link in connections.asReversed()) {
                        if (!active(link.fromId, link.toId)) continue
                        val line = segment(link.fromId, link.toId) ?: continue
                        if (line.badge(labels.getValue(link.label).size, link.directed, dp)?.contains(start) == true) {
                            inspect(link)
                            return@awaitEachGesture
                        }
                        val distance = line.distance(start)
                        if (distance < nearest) {
                            nearest = distance
                            match = link
                        }
                    }
                    for ((a, b, count) in clues) {
                        if (!active(a, b)) continue
                        val line = segment(a, b) ?: continue
                        if (selected != null && line.badge(labels.getValue("同框 $count").size, false, dp)?.contains(start) == true) {
                            clue(a, b)
                            return@awaitEachGesture
                        }
                        val distance = line.distance(start)
                        if (distance < nearest) {
                            nearest = distance
                            inferred = a to b
                        }
                    }
                    when {
                        inferred != null -> clue(inferred.first, inferred.second)
                        match != null -> inspect(match)
                        else -> select(null)
                    }
                }
            },
    ) {
        for ((a, b, count) in clues) {
            val line = segment(a, b) ?: continue
            val focused = active(a, b)
            val label = if (selected != null && focused) labels["同框 $count"] else null
            drawConnection(line, false, "clue", Mint.copy(alpha = if (focused) 0.66f else 0.16f), label)
        }
        // 每对只绘制一次。筛选某个称谓时，线条与方向均来自被筛中的那一条。
        for (link in connections) {
            val line = segment(link.fromId, link.toId) ?: continue
            val focused = active(link.fromId, link.toId)
            drawConnection(
                line, link.directed, link.lineStyle,
                OnMid.copy(alpha = if (focused) 0.76f else 0.17f),
                if (focused) labels[link.label] else null,
            )
        }
        val r = radius()
        for (role in roles) {
            val p = position(role.id) ?: continue
            val focused = nearby == null || role.id in nearby
            val alpha = if (focused) 1f else 0.28f
            val border = if (selected == role.id) Accent else worldColors[role.worldId] ?: Outline
            drawCircle(CardBg, radius = r, center = p)
            val bmp = avatars[role.id]
            if (bmp != null) {
                val diameter = (2f * r).roundToInt().coerceAtLeast(1)
                drawImage(bmp, dstOffset = IntOffset((p.x - r).roundToInt(), (p.y - r).roundToInt()),
                    dstSize = IntSize(diameter, diameter), alpha = alpha)
            } else {
                val initial = initials.getValue(role.id)
                drawText(initial, Paper.copy(alpha = alpha),
                    topLeft = p - Offset(initial.size.width / 2f, initial.size.height / 2f))
            }
            drawCircle(border.copy(alpha = alpha), radius = r, center = p,
                style = Stroke(if (selected == role.id) 3.dp.toPx() else 1.8.dp.toPx()))
            val name = names.getValue(role.id)
            val corner = Offset(p.x - name.size.width / 2f, p.y + r + 4.dp.toPx())
            drawRoundRect(Ink, corner - Offset(2.dp.toPx(), 0f),
                Size(name.size.width + 4.dp.toPx(), name.size.height.toFloat()), CornerRadius(3.dp.toPx()))
            drawText(name, OnMid.copy(alpha = alpha), topLeft = corner)
        }
    }
}

private fun DrawScope.drawConnection(
    line: GraphSegment, directed: Boolean, style: String, tint: Color, label: TextLayoutResult?,
) {
    val delta = line.end - line.start
    val length = delta.getDistance()
    val unit = delta / length
    val normal = Offset(-unit.y, unit.x)
    val width = 1.6.dp.toPx()
    val effect = when (style) {
        "clue" -> PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx()))
        "dashed" -> PathEffect.dashPathEffect(floatArrayOf(9.dp.toPx(), 6.dp.toPx()))
        else -> null
    }
    if (style == "double") {
        val offset = normal * 2.dp.toPx()
        drawLine(tint, line.start + offset, line.end + offset, width, StrokeCap.Round)
        drawLine(tint, line.start - offset, line.end - offset, width, StrokeCap.Round)
    } else {
        drawLine(tint, line.start, line.end, width, StrokeCap.Round, pathEffect = effect)
    }
    if (directed) {
        val tip = line.end
        val back = tip - unit * 8.dp.toPx()
        val offset = normal * 5.dp.toPx()
        drawLine(tint, back + offset, tip, width, StrokeCap.Round)
        drawLine(tint, back - offset, tip, width, StrokeCap.Round)
    }
    if (label == null) return
    val badge = line.badge(label.size, directed, density) ?: return
    drawRoundRect(CardBg, badge.topLeft, badge.size, CornerRadius(6.dp.toPx()))
    drawText(label, if (style == "clue") Mint else Accent,
        topLeft = badge.center - Offset(label.size.width / 2f, label.size.height / 2f))
}

@Composable
internal fun ConnectionRow(
    tax: Taxonomy, a: Role, b: Role, connection: RoleConnection, co: Int,
    onInspect: () -> Unit, onCoArts: () -> Unit,
) {
    val shape = RoundedCornerShape(15.dp)
    Column(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).clip(shape).background(CardBg).border(0.8.dp, OutlineSoft, shape)
            .clickable(onClick = onInspect).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RelationAvatar(tax, a, Modifier.size(38.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(connection.summary(a, b), style = T.body.copy(lineBreak = LineBreak.Heading, lineHeight = 22.sp),
                    textAlign = TextAlign.Center, color = Paper)
            }
            RelationAvatar(tax, b, Modifier.size(38.dp))
        }
        if (co > 0) {
            Spacer(Modifier.height(4.dp))
            RelationAction("看同框稿 $co ›", Modifier.align(Alignment.CenterHorizontally), tint = Accent, onClick = onCoArts)
        }
    }
}
