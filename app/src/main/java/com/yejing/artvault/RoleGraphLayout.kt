package com.yejing.artvault

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** 只约束浮卡中每条记录的最低高度。文字换行时由内容撑高，不按行数乘这个值。 */
internal object RoleCardRows {
    const val minDp = 48
    const val defaultDp = 58
    const val maxDp = 64
    const val headerDp = 64
    const val visibleRows = 3

    // 原有本机偏好记录的是相对 48 dp 的增量。保留旧值兼容旧偏好文件。
    fun fromOffset(offset: Int): Int = minDp + offset.coerceIn(0, maxDp - minDp)
    fun toOffset(height: Int): Int = height.coerceIn(minDp, maxDp) - minDp
}

internal data class GraphFrame(val nodes: Map<String, Offset>, val scale: Float, val pan: Offset)

/** 只按拓扑重新排布。改称谓、改备注、补写另一人的想法都不会弹回初始位置。 */
internal data class RoleGraphLayout(
    val ids: List<String>,
    val links: Set<Pair<String, String>>,
    val focus: String?,
    val bounds: IntSize,
    val density: Float,
    val nameSizes: Map<String, IntSize> = emptyMap(),
) {
    private fun components(): List<RoleGraphLayout> {
        if (focus != null) return listOf(this)
        val neighbors = ids.associateWith { mutableListOf<String>() }
        links.forEach { (a, b) ->
            neighbors.getValue(a).add(b)
            neighbors.getValue(b).add(a)
        }
        val unseen = ids.toMutableSet()
        return buildList {
            for (start in ids) {
                if (!unseen.remove(start)) continue
                val members = linkedSetOf(start)
                val queue = ArrayDeque(listOf(start))
                while (queue.isNotEmpty()) {
                    neighbors.getValue(queue.removeFirst()).forEach { id ->
                        if (unseen.remove(id)) {
                            members.add(id)
                            queue.addLast(id)
                        }
                    }
                }
                add(copy(ids = members.toList(), links = links.filterTo(mutableSetOf()) { it.first in members }))
            }
        }
    }

    /** 先分开互不连通的组，再按头像、姓名实际占用的高度排布，避免所有小组挤在同一个圆周上。 */
    fun frame(): GraphFrame {
        if (ids.isEmpty()) return GraphFrame(emptyMap(), 1f, Offset.Zero)
        val groups = components().map { it.positions() }
        val dp = density
        // 按最多三条记录和行高滑杆预留空间，拖动时头像不跟着重排。
        val cardHeight = 20f + RoleCardRows.headerDp +
            RoleCardRows.maxDp * min(RoleCardRows.visibleRows, links.size)
        val inset = if (focus == null) 0f else min((cardHeight + 49f) * dp, bounds.height * 0.54f)
        val available = bounds.height - inset - 20f * dp
        fun name(id: String) = nameSizes[id] ?: IntSize(0, (19f * dp).roundToInt())
        fun radius(scale: Float) = 30f * dp * scale.coerceAtLeast(0.75f)
        fun height(group: Map<String, Offset>, scale: Float): Float =
            group.maxOf { (id, p) -> p.y * scale + name(id).height } -
                group.values.minOf { it.y } * scale + 2 * radius(scale) + 5f * dp
        fun gap(scale: Float) = 22f * scale * dp
        fun fits(scale: Float) = groups.fold(0f) { total, g -> total + height(g, scale) } +
            (groups.size - 1) * gap(scale) <= available
        var zoom = 1f
        if (!fits(zoom)) {
            var low = 0.5f
            var high = 1f
            repeat(9) {
                val mid = (low + high) / 2
                if (fits(mid)) low = mid else high = mid
            }
            zoom = low
        }
        val nodes = mutableMapOf<String, Offset>()
        var y = 0f
        groups.forEach { g ->
            val minX = g.values.minOf { it.x }
            val maxX = g.values.maxOf { it.x }
            val midX = (maxX + minX) / 2
            val margin = max(radius(zoom), g.keys.maxOf { name(it).width } / 2f) + 9f * dp
            val factor = ((bounds.width - 2 * margin) / (maxX - minX).coerceAtLeast(1f)).coerceIn(0f, zoom)
            val startY = y + radius(zoom) - g.values.minOf { it.y } * zoom
            for ((id, point) in g) {
                nodes[id] = Offset((point.x - midX) * factor, startY + point.y * zoom)
            }
            y += height(g, zoom) + gap(zoom)
        }
        val center = (y - gap(zoom)) / 2
        val positions = nodes.mapValues { (_, point) -> (point - Offset(0f, center)) / zoom }
        return GraphFrame(positions, zoom, Offset(0f, -inset / 2f))
    }

    fun positions(): Map<String, Offset> {
        if (ids.size == 2) {
            val first = focus ?: ids[0]
            return mapOf(first to Offset(-92f * density, 0f), ids.first { it != first } to Offset(92f * density, 0f))
        }
        val degree = links.flatMap { listOf(it.first, it.second) }.groupingBy { it }.eachCount()
        val hub = focus ?: ids.maxByOrNull { degree[it] ?: 0 }?.takeIf {
            ids.size >= 4 && degree.getValue(it) >= (ids.size - 1) * 0.75f
        }
        if (ids.size == 3 && hub == null && links.size == 2) {
            val joint = degree.entries.single { it.value == 2 }.key
            val ends = ids.filter { it != joint }
            return mapOf(joint to Offset(0f, 48f * density),
                ends.first() to Offset(-105f, -48f) * density, ends.last() to Offset(105f, -48f) * density)
        }
        val around = ids.filter { it != hub }
        val radius = if (hub == null) (ids.size * 34f).coerceIn(135f, 320f)
            else (around.size * 21f).coerceIn(138f, 320f)
        val pos = around.mapIndexed { index, id ->
            val angle = 2 * PI * index / around.size - PI / 2
            id to Offset(radius * cos(angle).toFloat(), radius * sin(angle).toFloat())
        }.toMap().toMutableMap()
        if (hub != null) {
            pos[hub] = Offset.Zero
        } else {
            // 在 dp 空间内计算斥力和引力，同一对角色只参加一次。
            repeat(44) {
                val disp = ids.associateWith { Offset.Zero }.toMutableMap()
                for (i in ids.indices) for (j in i + 1 until ids.size) {
                    val u = ids[i]
                    val v = ids[j]
                    val delta = pos.getValue(u) - pos.getValue(v)
                    val dist = max(18f, delta.getDistance())
                    val force = delta * (42000f / (dist * dist * dist))
                    disp[u] = disp.getValue(u) + force
                    disp[v] = disp.getValue(v) - force
                }
                links.forEach { (a, b) ->
                    val delta = pos.getValue(a) - pos.getValue(b)
                    val dist = max(1f, delta.getDistance())
                    val force = delta * ((dist - 155f) * 0.055f / dist)
                    disp[a] = disp.getValue(a) - force
                    disp[b] = disp.getValue(b) + force
                }
                ids.forEach { id ->
                    val p = pos.getValue(id)
                    val delta = disp.getValue(id) - p * 0.012f
                    pos[id] = p + delta * (26f / max(26f, delta.getDistance()))
                }
            }
        }
        return pos.mapValues { it.value * density }
    }
}

internal class RoleGraphViewport {
    val nodes = mutableStateMapOf<String, Offset>()
    var scale by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
    private var layout: RoleGraphLayout? = null
    private var motion: Job? = null

    suspend fun arrange(target: RoleGraphLayout) {
        if (target == layout || target.bounds == IntSize.Zero || target.ids.isEmpty()) return
        val (end, zoom, translation) = withContext(Dispatchers.Default) { target.frame() }
        val previous = layout
        val initial = nodes.toMap()
        layout = target
        nodes.keys.retainAll(end.keys)
        if (previous != null && initial.keys.any { it in end }) {
            val oldPan = pan
            val oldScale = scale
            motion = currentCoroutineContext().job
            try {
                withContext(FixedMotionScale) {
                    animate(0f, 1f, animationSpec = tween(275, easing = FastOutSlowInEasing)) { progress, _ ->
                        end.forEach { (id, point) -> nodes[id] = lerp(initial[id] ?: point, point, progress) }
                        scale = oldScale + (zoom - oldScale) * progress
                        pan = lerp(oldPan, translation, progress)
                    }
                }
            } finally {
                motion = null
            }
        }
        nodes.putAll(end)
        scale = zoom
        pan = translation
    }

    fun interruptMotion() {
        motion?.cancel()
    }

    fun transform(anchor: Offset, translation: Offset, factor: Float) {
        val newScale = (scale * factor).coerceIn(0.45f, 2.5f)
        pan = anchor + (pan - anchor) * (newScale / scale) + translation
        scale = newScale
    }
}

/** 绘制与命中测试共用同一条线段，端点避开头像和头像下方的姓名。 */
internal data class GraphSegment(val start: Offset, val end: Offset) {
    val middle get() = (start + end) * 0.5f

    /** 标签和热区用相同的测量结果。短线容纳不下标签时，保留连线和箭头。 */
    fun badge(text: IntSize, directed: Boolean, dp: Float): Rect? {
        val delta = end - start
        val length = delta.getDistance()
        if (length <= 0f) return null
        val unit = delta / length
        val halfW = text.width / 2f + 6f * dp
        val halfH = text.height / 2f + 2f * dp
        val span = min(halfW / abs(unit.x).coerceAtLeast(0.01f), halfH / abs(unit.y).coerceAtLeast(0.01f))
        if (length < 2 * span + (if (directed) 18f * dp else 0f)) return null
        val mid = middle - if (directed) unit * (4f * dp) else Offset.Zero
        return Rect(mid.x - halfW, mid.y - halfH, mid.x + halfW, mid.y + halfH)
    }

    fun distance(p: Offset): Float {
        val delta = end - start
        val offset = p - start
        val t = ((offset.x * delta.x + offset.y * delta.y) / delta.getDistanceSquared().coerceAtLeast(1f))
            .coerceIn(0f, 1f)
        return (offset - delta * t).getDistance()
    }
}

internal fun graphSegment(a: Offset, b: Offset, radius: Float, nameA: IntSize, nameB: IntSize, gap: Float): GraphSegment? {
    val distance = (b - a).getDistance()
    if (distance <= 2f * radius) return null
    val direction = (b - a) / distance
    fun inset(unit: Offset, name: IntSize): Float {
        if (unit.y <= 0f) return radius + gap
        val untilSide = (name.width / 2f + gap) / abs(unit.x).coerceAtLeast(0.001f)
        val untilBottom = (radius + name.height + 2f * gap) / unit.y
        return max(radius + gap, min(untilSide, untilBottom))
    }
    val start = inset(direction, nameA)
    val end = inset(-direction, nameB)
    if (distance <= start + end + gap) return null
    return GraphSegment(a + direction * start, b - direction * end)
}
