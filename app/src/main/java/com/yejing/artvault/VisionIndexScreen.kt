package com.yejing.artvault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.RoundIconButton
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 视觉识别与本地索引管理页：
 * 1. 色卡找图索引（纯本地 CIELAB 主色）
 * 2. 离线 OCR 文字识别（ML Kit Chinese Bundled，零联网）
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VisionIndexScreen(
    @Suppress("UNUSED_PARAMETER") root: File?,
    arts: List<Art>,
    lib: Library,
    onIndexChanged: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var refreshTick by remember { mutableIntStateOf(0) }
    val totalCount = arts.size

    var colorRunning by remember { mutableStateOf(false) }
    var colorDone by remember { mutableIntStateOf(0) }
    var colorTotal by remember { mutableIntStateOf(0) }
    val colorStop = remember { AtomicBoolean(false) }

    var ocrRunning by remember { mutableStateOf(false) }
    var ocrDone by remember { mutableIntStateOf(0) }
    var ocrTotal by remember { mutableIntStateOf(0) }
    val ocrStop = remember { AtomicBoolean(false) }

    val colorIndexed = remember(arts, refreshTick) { VisionColor.indexedCount(ctx, arts) }
    val ocrIndexed = remember(arts, refreshTick) { VisionOcr.indexedCount(ctx, arts) }
    val ocrNonEmpty = remember(arts, refreshTick) { VisionOcr.nonEmptyCount(ctx, arts) }

    val anyRunning = colorRunning || ocrRunning

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(GI.Back, onClick = onClose, background = Color.Transparent)
            Spacer(Modifier.width(Space.xxs))
            Column(Modifier.weight(1f)) {
                Text("视觉识别与索引", style = T.titleSm, color = Paper)
                Text(
                    "纯本地离线分析，不修改稿件文件、不联网",
                    style = T.micro,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HairLine(color = OutlineSoft)

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 14.dp, bottom = 36.dp + navBottom),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ── 1. 色卡找图索引 ──
            VisionCard(
                title = "色卡找图索引",
                badge = "$colorIndexed / $totalCount",
                badgeHighlight = colorIndexed >= totalCount && totalCount > 0,
                desc = "基于缩略图提取主色并按 CIELAB 色差匹配，可在搜索页顶部点击色卡直接找图。",
                running = colorRunning,
                done = colorDone,
                total = colorTotal,
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.s),
                    verticalArrangement = Arrangement.spacedBy(Space.s),
                ) {
                    if (colorRunning) {
                        ChipPill("停止", selected = true) { colorStop.set(true) }
                    } else {
                        ChipPill(
                            if (colorIndexed < totalCount) "增量建立" else "检查更新",
                            selected = colorIndexed < totalCount,
                        ) {
                            if (anyRunning) return@ChipPill
                            colorStop.set(false)
                            colorRunning = true
                            colorDone = 0
                            colorTotal = (totalCount - colorIndexed).coerceAtLeast(0)
                            scope.launch {
                                val added = VisionColor.buildIndex(
                                    ctx = ctx,
                                    arts = arts,
                                    lib = lib,
                                    shouldStop = { colorStop.get() },
                                    onProgress = { d, t ->
                                        colorDone = d
                                        colorTotal = t
                                    },
                                )
                                colorRunning = false
                                refreshTick++
                                onIndexChanged()
                                toast(ctx, if (added > 0) "已更新 $added 件色卡索引" else "色卡索引已是最新")
                            }
                        }
                        if (colorIndexed > 0) {
                            ChipPill("清空索引") {
                                if (anyRunning) return@ChipPill
                                VisionColor.clear(ctx)
                                refreshTick++
                                onIndexChanged()
                                toast(ctx, "已清空色卡索引")
                            }
                        }
                    }
                }
            }

            // ── 2. 离线 OCR 文字识别 ──
            VisionCard(
                title = "离线 OCR 文字识别",
                badge = "$ocrIndexed / $totalCount",
                badgeHighlight = ocrIndexed >= totalCount && totalCount > 0,
                desc = "内置离线中英日文字识别（已检出含文字稿件 $ocrNonEmpty 件）。扫描后在搜索框直接输入图上文字、台词、签名或设定表内容即可命中。",
                running = ocrRunning,
                done = ocrDone,
                total = ocrTotal,
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.s),
                    verticalArrangement = Arrangement.spacedBy(Space.s),
                ) {
                    if (ocrRunning) {
                        ChipPill("停止扫描", selected = true) { ocrStop.set(true) }
                    } else {
                        ChipPill(
                            if (ocrIndexed < totalCount) "开始增量扫描" else "检查更新",
                            selected = ocrIndexed < totalCount,
                        ) {
                            if (anyRunning) return@ChipPill
                            ocrStop.set(false)
                            ocrRunning = true
                            ocrDone = 0
                            ocrTotal = (totalCount - ocrIndexed).coerceAtLeast(0)
                            scope.launch {
                                try {
                                    val result = VisionOcr.buildIndex(ctx, arts, lib, shouldStop = { ocrStop.get() }) { d, t ->
                                        ocrDone = d
                                        ocrTotal = t
                                    }
                                    toast(ctx, when {
                                        !result.persisted -> "文字已识别，但索引未能保存，请检查可用空间"
                                        ocrStop.get() -> "已暂停扫描，本次更新 ${result.updated} 件"
                                        result.failed != 0 -> "已更新 ${result.updated} 件，${result.failed} 件可在下次扫描时重试"
                                        result.updated != 0 -> "已更新 ${result.updated} 件文字索引"
                                        else -> "OCR 索引已是最新"
                                    })
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    toast(ctx, "文字识别暂时无法完成，已有结果保留")
                                } finally {
                                    ocrRunning = false
                                    refreshTick++
                                    onIndexChanged()
                                }
                            }
                        }
                        if (ocrIndexed > 0) {
                            ChipPill("清空索引") {
                                if (anyRunning) return@ChipPill
                                if (!VisionOcr.clear(ctx)) {
                                    toast(ctx, "清空失败，已保留索引")
                                    return@ChipPill
                                }
                                refreshTick++
                                onIndexChanged()
                                toast(ctx, "已清空 OCR 索引")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VisionCard(
    title: String,
    badge: String,
    badgeHighlight: Boolean,
    desc: String,
    running: Boolean,
    done: Int,
    total: Int,
    content: @Composable () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = T.body, color = Paper, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(
                badge,
                style = T.num,
                color = if (badgeHighlight) Mint else Muted,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(CHigh)
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(desc, style = T.micro, color = Muted)
        if (running) {
            Spacer(Modifier.height(10.dp))
            if (total > 0) {
                LinearProgressIndicator(
                    progress = { (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)),
                    color = Accent,
                    trackColor = CHigh,
                )
                Spacer(Modifier.height(4.dp))
                Text("处理中 $done / $total …", style = T.micro, color = Accent)
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)),
                    color = Accent,
                    trackColor = CHigh,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
}
