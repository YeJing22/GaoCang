package com.yejing.artvault.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import com.yejing.artvault.Art
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 大屏专业审稿台组件群：
 * 1. `DesktopDualCompareOverlay`：双图并排审稿视图（左立绘/设定图 vs 右新约稿，支持独立或同步缩放平移、随时换图）；
 * 2. `DesktopPinnedArtWindow`：PureRef 风格置顶悬浮贴图参考小窗（Always-on-Top，方便在 PS/CSP/聊天窗口旁对照设定细节）。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopDualCompareOverlay(state: DesktopVaultState) {
    val pair = state.dualComparePair ?: return
    val leftArt = state.arts.firstOrNull { it.id == pair.first } ?: return
    val rightArt = state.arts.firstOrNull { it.id == pair.second } ?: leftArt

    var syncViewport by remember { mutableStateOf(false) }
    var showChecker by remember { mutableStateOf(false) }
    var pickingSide by remember { mutableStateOf<Int?>(null) } // 0=left, 1=right

    var leftScale by remember(pair.first) { mutableFloatStateOf(1f) }
    var leftOffset by remember(pair.first) { mutableStateOf(Offset.Zero) }
    var rightScale by remember(pair.second) { mutableFloatStateOf(1f) }
    var rightOffset by remember(pair.second) { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xF20B0D12))
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        Column(Modifier.fillMaxSize()) {
            // 顶部控制栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .background(Color(0xDD11151E))
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DIcon(DI.Columns, Accent, size = 17.dp)
                Text("双图并排对照审稿台", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("滚轮缩放 · 左键拖拽平移 · 双击放大", color = Color(0xFF9BA3B5), fontSize = 11.5.sp)
                Spacer(Modifier.weight(1f))
                DChip(if (syncViewport) "🔗 同步缩放平移" else "独立缩放平移", selected = syncViewport) {
                    syncViewport = !syncViewport
                    if (syncViewport) {
                        rightScale = leftScale
                        rightOffset = leftOffset
                    }
                }
                DChip("棋盘格", selected = showChecker) { showChecker = !showChecker }
                DChip("互换左右", selected = false) {
                    state.dualComparePair = pair.second to pair.first
                }
                DChip("全部复位 100%", selected = false) {
                    leftScale = 1f; leftOffset = Offset.Zero
                    rightScale = 1f; rightOffset = Offset.Zero
                }
                DButton("退出对照 (Esc)", onClick = { state.dualComparePair = null })
            }

            // 左右双画布
            Row(Modifier.weight(1f).fillMaxWidth()) {
                DualCanvasSlot(
                    sideLabel = "左图参考",
                    art = leftArt,
                    state = state,
                    scale = leftScale,
                    offset = leftOffset,
                    showChecker = showChecker,
                    onTransform = { ns, no ->
                        leftScale = ns; leftOffset = no
                        if (syncViewport) { rightScale = ns; rightOffset = no }
                    },
                    onPickOther = { pickingSide = 0 },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                Box(Modifier.width(2.dp).fillMaxHeight().background(Outline))
                DualCanvasSlot(
                    sideLabel = "右图审稿",
                    art = rightArt,
                    state = state,
                    scale = rightScale,
                    offset = rightOffset,
                    showChecker = showChecker,
                    onTransform = { ns, no ->
                        rightScale = ns; rightOffset = no
                        if (syncViewport) { leftScale = ns; leftOffset = no }
                    },
                    onPickOther = { pickingSide = 1 },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }
    }

    pickingSide?.let { side ->
        var q by remember { mutableStateOf("") }
        val candidates = remember(state.arts, q) {
            val kw = q.trim().lowercase()
            state.arts.filter { a -> kw.isEmpty() || state.names.searchText(a, state.tax).contains(kw) }.take(120)
        }
        Dialog(onDismissRequest = { pickingSide = null }) {
            Column(
                modifier = Modifier
                    .width(640.dp)
                    .glassModalSurface(shape = RoundedCornerShape(16.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(if (side == 0) "选择左侧参考图（如角色设定图 / 立绘）" else "选择右侧对照图", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                DTextField(q, { q = it }, "搜索标题 / 角色 / 画师 / 标签…")
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier.fillMaxWidth().height(340.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    items(candidates, key = { it.id }) { a ->
                        val tf = a.primary?.let { state.lib?.thumb(it)?.takeIf { f -> f.isFile } ?: state.lib?.blob(it) }
                        val bmp = rememberThumbBitmap(tf)
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(CHigh)
                                .clickable {
                                    state.dualComparePair = if (side == 0) a.id to pair.second else pair.first to a.id
                                    pickingSide = null
                                }
                                .padding(6.dp),
                        ) {
                            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(Ink)) {
                                if (bmp != null) Image(bmp, a.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(a.title.ifBlank { "未命名" }, color = Paper, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                DButton("取消", modifier = Modifier.align(Alignment.End), onClick = { pickingSide = null })
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DualCanvasSlot(
    sideLabel: String,
    art: Art,
    state: DesktopVaultState,
    scale: Float,
    offset: Offset,
    showChecker: Boolean,
    onTransform: (Float, Offset) -> Unit,
    onPickOther: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var verIdx by remember(art.id) {
        mutableIntStateOf(art.versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0))
    }
    val ver = art.versions.getOrNull(verIdx.coerceIn(0, (art.versions.size - 1).coerceAtLeast(0)))
    val file = remember(ver?.blob, ver?.ext, state.lib) { ver?.let { state.lib?.image(it) } }
    val bmp = rememberFullBitmap(file, autoPlay = state.autoPlayGif)
    var viewport by remember { mutableStateOf(IntSize.Zero) }

    fun clamp(raw: Offset, s: Float): Offset {
        if (s <= 1.001f || viewport.width == 0 || viewport.height == 0) return Offset.Zero
        val mx = viewport.width * (s - 1f) / 2f + 60f
        val my = viewport.height * (s - 1f) / 2f + 60f
        return Offset(raw.x.coerceIn(-mx, mx), raw.y.coerceIn(-my, my))
    }

    val latestScale by rememberUpdatedState(scale)
    val latestOffset by rememberUpdatedState(offset)
    val latestOnTransform by rememberUpdatedState(onTransform)

    Column(modifier) {
        // 子栏顶条
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF151A24))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(sideLabel, color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(
                art.title.ifBlank { "未命名" },
                color = Color.White,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text("${(scale * 100).toInt()}%", color = Color(0xFF9BA3B5), fontSize = 11.sp)
            DChip("换一张…", false, onClick = onPickOther)
            DChip("📌 置顶", false) { state.pinArtWindow(art.id, verIdx) }
        }

        // 画布
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .onSizeChanged { viewport = it }
                .onPointerEvent(PointerEventType.Scroll) { ev ->
                    val dy = ev.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                    if (dy != 0f) {
                        val pos = ev.changes.first().position
                        val center = Offset(viewport.width / 2f, viewport.height / 2f)
                        val c = pos - center
                        val ns = (scale * 1.18f.pow(-dy)).coerceIn(1f, 12f)
                        val k = ns / scale
                        val no = if (ns <= 1.001f) Offset.Zero else clamp(c - (c - offset) * k, ns)
                        onTransform(ns, no)
                    }
                }
                .pointerInput(art.id) {
                    detectDragGestures { ch, drag ->
                        val s = latestScale
                        if (s > 1.001f) {
                            ch.consume()
                            latestOnTransform(s, clamp(latestOffset + drag, s))
                        }
                    }
                }
                .pointerInput(art.id) {
                    detectTapGestures(onDoubleTap = {
                        if (latestScale > 1.05f) latestOnTransform(1f, Offset.Zero) else latestOnTransform(2.4f, Offset.Zero)
                    })
                },
            contentAlignment = Alignment.Center,
        ) {
            if (showChecker || ver?.hasAlpha == true) CheckerBoard(Modifier.fillMaxSize(), tileDp = 12.dp)
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = art.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        },
                )
            }
        }

        // 版本切换底条
        if (art.versions.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF151A24))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                art.versions.forEachIndexed { i, v ->
                    DChip(v.label.ifBlank { "版本${i + 1}" }, selected = i == verIdx) { verIdx = i }
                }
            }
        }
    }
}

/**
 * PureRef 风格独立置顶悬浮参考贴图小窗（Always-on-Top）：
 * 约稿沟通或自己在 PS / CSP 画画时，可将角色服设图固定在屏幕一角随时缩放查看细节。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopPinnedArtWindow(
    state: DesktopVaultState,
    item: PinnedArtWindowItem,
    onClose: () -> Unit,
) {
    val art = state.arts.firstOrNull { it.id == item.artId }
    if (art == null || art.versions.isEmpty()) {
        onClose()
        return
    }
    var verIdx by remember(item.key) { mutableIntStateOf(item.versionIdx.coerceIn(0, art.versions.lastIndex)) }
    val ver = art.versions[verIdx.coerceIn(0, art.versions.lastIndex)]
    val file = remember(ver.blob, ver.ext, state.lib) { state.lib?.image(ver) }
    val bmp = rememberFullBitmap(file, autoPlay = state.autoPlayGif)

    val winState = rememberWindowState(size = DpSize(380.dp, 460.dp))
    var alwaysOnTop by remember { mutableStateOf(true) }
    var showChecker by remember { mutableStateOf(ver.hasAlpha) }
    var contentAlpha by remember { mutableFloatStateOf(1f) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }

    Window(
        onCloseRequest = onClose,
        state = winState,
        alwaysOnTop = alwaysOnTop,
        title = "📌 贴图参考 · ${art.title.ifBlank { "未命名" }}",
    ) {
        GaoCangDesktopTheme {
            Column(Modifier.fillMaxSize().background(Color(0xFF0E1118)).alpha(contentAlpha)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF171C28))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    DChip(if (alwaysOnTop) "📌 置顶中" else "未置顶", selected = alwaysOnTop) { alwaysOnTop = !alwaysOnTop }
                    DChip("棋盘格", selected = showChecker) { showChecker = !showChecker }
                    DChip(
                        text = "不透明 ${(contentAlpha * 100).roundToInt()}%",
                        selected = contentAlpha < 0.99f,
                    ) {
                        contentAlpha = when {
                            contentAlpha > 0.9f -> 0.8f
                            contentAlpha > 0.7f -> 0.6f
                            else -> 1f
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    DChip("100%", false) { scale = 1f; offset = Offset.Zero }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                        .onSizeChanged { viewport = it }
                        .onPointerEvent(PointerEventType.Scroll) { ev ->
                            val dy = ev.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                            if (dy != 0f) {
                                val pos = ev.changes.first().position
                                val center = Offset(viewport.width / 2f, viewport.height / 2f)
                                val c = pos - center
                                val ns = (scale * 1.18f.pow(-dy)).coerceIn(0.5f, 12f)
                                val k = ns / scale
                                offset = if (ns <= 1.001f) Offset.Zero else c - (c - offset) * k
                                scale = ns
                            }
                        }
                        .pointerInput(Unit) {
                            detectDragGestures { ch, drag ->
                                ch.consume()
                                offset += drag
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(onDoubleTap = {
                                if (scale > 1.05f) { scale = 1f; offset = Offset.Zero } else scale = 2.4f
                            })
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (showChecker) CheckerBoard(Modifier.fillMaxSize(), tileDp = 10.dp)
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = art.title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offset.x
                                    translationY = offset.y
                                },
                        )
                    }
                }

                if (art.versions.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF171C28))
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        art.versions.forEachIndexed { idx, v ->
                            DChip(v.label.ifBlank { "版${idx + 1}" }, selected = idx == verIdx) { verIdx = idx }
                        }
                    }
                }
            }
        }
    }
}
