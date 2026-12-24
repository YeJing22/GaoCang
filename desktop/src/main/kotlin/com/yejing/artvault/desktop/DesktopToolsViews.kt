package com.yejing.artvault.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.yejing.artvault.Art
import com.yejing.artvault.CsvExport
import com.yejing.artvault.Dates
import com.yejing.artvault.HealthReport
import com.yejing.artvault.OperationJournal
import com.yejing.artvault.Purge
import com.yejing.artvault.PurgeReport
import com.yejing.artvault.QuarantineItem
import com.yejing.artvault.SimilarCore
import com.yejing.artvault.Trash
import com.yejing.artvault.TrashEntry
import com.yejing.artvault.ReviewBook
import com.yejing.artvault.ReviewIndex
import com.yejing.artvault.ReviewSort
import com.yejing.artvault.ranked
import com.yejing.artvault.countedOnly
import com.yejing.artvault.fixVersionDimensionsCore
import com.yejing.artvault.formatFileSize
import com.yejing.artvault.inspectVaultCore
import com.yejing.artvault.applyReferenceRepair
import com.yejing.artvault.ArtistBook
import com.yejing.artvault.FolderBook
import com.yejing.artvault.Taxonomy
import com.yejing.artvault.TagBook
import com.yejing.artvault.RestoreResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// ── 回顾统计 ──────────────────────────────────────────────────────────

@Composable
fun DesktopStatsView(state: DesktopVaultState) {
    val counted = remember(state.arts) { state.arts.countedOnly() }
    val nonArtCount = state.arts.size - counted.size
    val priced = remember(counted) { counted.mapNotNull { it.priceTotal } }
    val hide = state.hidePrices
    val book = remember(counted, state.tax, state.artists) { ReviewBook(counted, state.tax, state.artists) }
    val avgPrice = if (priced.isEmpty()) null else priced.sum() / priced.size
    val monthly = remember(counted) { ReviewIndex(counted).recentMonths(12) }
    val values = remember(monthly, hide) {
        monthly.map { if (hide) it.slice.count.toLong().takeIf { n -> n != 0L } else it.slice.spend }
    }
    val topArtists = remember(book, hide) { book.painters.ranked("", ReviewSort.Count, hide).take(12) }
    val roleSpends = remember(book, hide) { book.roles.ranked("", ReviewSort.Spend, hide).take(12) }
    fun price(amount: Long?) = if (hide) "¥****" else amount?.let { "¥$it" } ?: "未记价"
    val statsScroll = rememberScrollState()
    Box(Modifier.fillMaxSize().background(Ink)) {
    Column(Modifier.fillMaxSize().padding(start = 20.dp, top = 20.dp, bottom = 20.dp, end = 24.dp).verticalScroll(statsScroll)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("回顾与分摊统计", color = Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            DButton(
                text = if (hide) "金额已隐藏" else "隐藏金额",
                icon = if (hide) DI.EyeOff else DI.Eye,
                onClick = { state.toggleHidePrices() },
            )
            DButton("导出账单 CSV", icon = DI.External, primary = true, onClick = {
                val root = state.root ?: return@DButton
                runCatching { CsvExport.exportLedger(root, state.arts, state.tax, state.names, state.folders) }
                    .onSuccess { out ->
                        state.showToast("已导出账单 ${out.name}")
                        DesktopOsActions.revealInExplorer(out)
                    }
                    .onFailure { state.showToast(it.message ?: "账单导出失败") }
            })
        }
        Spacer(Modifier.height(14.dp))

        // KPI 卡片行
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            KpiCard("累计支出", price(book.total.spend), "已记价 ${priced.size}/${counted.size} 件", Accent, Modifier.weight(1f))
            KpiCard("件均花费", price(avgPrice), "含 0 元免费稿", Amber, Modifier.weight(1f))
            KpiCard("普通稿件", "${counted.size}", "非稿件 $nonArtCount 件", Mint, Modifier.weight(1f))
            KpiCard("画师 / 角色", "${state.artists.all.size} / ${state.tax.roles.size}", "标签 ${state.tags.all.size} 个", Paper, Modifier.weight(1f))
        }

        Spacer(Modifier.height(18.dp))

        // 近 12 月柱状图
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(CardBg)
                .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
                .padding(16.dp),
        ) {
            Text(if (hide) "近 12 个月收稿件数" else "近 12 个月约稿支出趋势", color = Paper, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            val maxVal = values.filterNotNull().maxOrNull()?.coerceAtLeast(1L) ?: 1L
            Row(
                modifier = Modifier.fillMaxWidth().height(150.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                if (monthly.isEmpty()) Text("暂无带收稿日期的稿件", color = Muted, fontSize = 12.sp)
                monthly.forEachIndexed { i, row ->
                    val amount = values[i]
                    val ratio = ((amount ?: 0L).toFloat() / maxVal).coerceIn(0.03f, 1f)
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        if (amount != null) {
                            Text(if (hide) "$amount 件" else "¥$amount", color = Muted, fontSize = 9.5.sp, maxLines = 1)
                        }
                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.62f)
                                .fillMaxHeight(ratio * 0.78f)
                                .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                                .background(if (amount != null) Accent else CHigh),
                        )
                        Spacer(Modifier.height(5.dp))
                        Text(row.period.stamp.orEmpty().takeLast(5), color = OnMid, fontSize = 10.sp)
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // 画师榜 + 角色分摊榜并排
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(CardBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("画师约稿排行 (Top 12)", color = Paper, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                val maxA = topArtists.maxOfOrNull { it.spend ?: 0L }?.coerceAtLeast(1L) ?: 1L
                val maxACnt = topArtists.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
                topArtists.forEachIndexed { idx, st ->
                    RankBarRow(
                        label = if (hide) st.name else "${st.name} (${st.count}件)",
                        valueText = if (hide) "${st.count} 件" else price(st.spend),
                        fraction = if (hide) st.count.toFloat() / maxACnt.toFloat() else (st.spend ?: 0L).toFloat() / maxA,
                        color = ChartColors[idx % ChartColors.size],
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(CardBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(if (hide) "主角色收稿件数" else "主角色分摊排行", color = Paper, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                if (book.unassigned.count != 0) {
                    Text("未归入主角色 · ${book.unassigned.count} 件" + if (hide) "" else " · ${price(book.unassigned.spend)}",
                        color = OnMid, fontSize = 12.sp)
                }
                val maxR = roleSpends.maxOfOrNull { it.spend ?: 0L }?.coerceAtLeast(1L) ?: 1L
                val maxRCnt = roleSpends.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
                roleSpends.forEachIndexed { idx, row ->
                    RankBarRow(
                        label = if (hide) row.name else "${row.name} (${row.count} 件)",
                        valueText = if (hide) "${row.count} 件" else price(row.spend),
                        fraction = if (hide) row.count.toFloat() / maxRCnt else (row.spend ?: 0L).toFloat() / maxR,
                        color = ChartColors[(idx + 1) % ChartColors.size],
                    )
                }
            }
        }
    }
    DVerticalScrollbar(statsScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 4.dp, top = 8.dp, bottom = 8.dp))
    }
}

@Composable
private fun KpiCard(title: String, value: String, sub: String, tint: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
            .padding(14.dp),
    ) {
        Text(title, color = Muted, fontSize = 11.5.sp)
        Spacer(Modifier.height(4.dp))
        Text(value, color = tint, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(sub, color = OnMid, fontSize = 11.sp)
    }
}

@Composable
private fun RankBarRow(label: String, valueText: String, fraction: Float, color: androidx.compose.ui.graphics.Color) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, color = Paper, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(valueText, color = OnMid, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(CHigh)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).fillMaxHeight().background(color))
        }
    }
}

// ── 128-bit 相似图 / 重复图查重 ───────────────────────────────────────

@Composable
fun DesktopSimilarView(state: DesktopVaultState) {
    val root = state.root ?: return
    val lib = state.lib ?: return
    val cacheDir = remember(root) { DesktopPaths.cacheDirFor(root) }
    val hashCacheFile = remember(cacheDir) { File(cacheDir, "dhash_cache_v2.json") }
    val ignoredFile = remember(cacheDir) { File(cacheDir, "similar_ignored_v1.json") }

    var threshold by remember { mutableIntStateOf(12) }
    var scanning by remember { mutableStateOf(false) }
    var progressDone by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf<List<SimilarCore.Entry>?>(null) }
    var ignored by remember { mutableStateOf(SimilarCore.loadIgnored(ignoredFile)) }
    val scope = rememberCoroutineScope()

    fun runScan(clearFirst: Boolean = false) {
        scope.launch {
            scanning = true
            if (clearFirst) hashCacheFile.delete()
            val cache = withContext(Dispatchers.IO) { SimilarCore.loadCache(hashCacheFile) }
            val arts = state.arts
            progressTotal = arts.size
            progressDone = 0
            val out = ArrayList<SimilarCore.Entry>(arts.size)
            var dirty = false
            withContext(Dispatchers.IO) {
                arts.forEachIndexed { i, art ->
                    val v = art.primary
                    if (v != null && v.blob.isNotBlank()) {
                        val dh = cache[v.blob] ?: run {
                            val f = lib.thumb(v).takeIf { it.isFile } ?: lib.blob(v)
                            f?.let(DesktopImages::computeDualHash)?.also {
                                cache[v.blob] = it
                                dirty = true
                            }
                        }
                        if (dh != null) {
                            val aspect = if (v.w > 0 && v.h > 0) v.w.toFloat() / v.h.toFloat() else 0f
                            out += SimilarCore.Entry(art, dh, aspect)
                        }
                    }
                    if (i % 16 == 0 || i == arts.lastIndex) {
                        progressDone = i + 1
                    }
                }
                if (dirty) SimilarCore.saveCache(hashCacheFile, cache)
            }
            entries = out
            scanning = false
        }
    }

    LaunchedEffect(root) {
        if (entries == null && !scanning) runScan()
    }

    var grouped by remember(root, entries, threshold, state.arts) { mutableStateOf<List<SimilarCore.SimilarGroup>?>(null) }
    LaunchedEffect(root, entries, threshold, state.arts) {
        val current = entries ?: return@LaunchedEffect
        val live = state.arts.associateBy { it.id }
        val filtered = current.mapNotNull { entry ->
            val art = live[entry.art.id] ?: return@mapNotNull null
            if (entry.art.primary?.blob == art.primary?.blob) entry.copy(art = art) else null
        }
        grouped = SimilarCore.groupInBackground(filtered, threshold)
    }
    val groups = remember(grouped, ignored) { grouped.orEmpty().asSequence().filterNot { it.key in ignored }.take(80).toList() }

    Column(Modifier.fillMaxSize().background(Ink).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("相似图 / 重复图查重 (128-bit 双向 dHash)", color = Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("宽松度 ≤ $threshold", color = OnMid, fontSize = 12.sp)
            Slider(
                value = threshold.toFloat(),
                onValueChange = { threshold = it.roundToInt() },
                valueRange = 4f..22f,
                colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                modifier = Modifier.width(130.dp),
            )
            if (ignored.isNotEmpty()) {
                DButton("恢复忽略 (${ignored.size})", onClick = {
                    ignoredFile.delete()
                    ignored = emptySet()
                })
            }
            DButton("重新全量扫描", primary = true, enabled = !scanning, onClick = { runScan(clearFirst = true) })
        }

        if (scanning) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { if (progressTotal > 0) progressDone.toFloat() / progressTotal else 0f },
                color = Accent,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("正在计算感知指纹：$progressDone / $progressTotal", color = Muted, fontSize = 12.sp)
        }

        Spacer(Modifier.height(12.dp))
        if (!scanning && grouped == null) {
            Text("正在比较图片…", color = Muted)
        } else if (!scanning && groups.isEmpty()) {
            DEmptyState("未发现相似或重复稿件", "可适当调大上方「宽松度」滑杆，或检查是否全部已忽略")
        } else {
            val simListState = rememberLazyListState()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = simListState,
                    modifier = Modifier.fillMaxSize().padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                items(groups, key = { it.key }) { g ->
                    var pickId by remember(g.key) { mutableStateOf(g.arts.first().id) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(CardBg)
                            .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("相似度 ${g.similarityPct}% · ${g.arts.size} 件", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.weight(1f))
                            DButton("忽略此组", onClick = {
                                val next = ignored + g.key
                                SimilarCore.saveIgnored(ignoredFile, next)
                                ignored = next
                            })
                            DButton("合并为多版本", icon = DI.Merge, onClick = {
                                state.requestMerge(g.arts.map { it.id }, pickId)
                            })
                            DButton("仅保留选中份（其余进回收站）", danger = true, onClick = {
                                val others = g.arts.map { it.id }.filterNot { it == pickId }
                                state.deleteArtSlots(others)
                            })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            g.arts.forEach { a ->
                                val isPick = a.id == pickId
                                val v = a.primary
                                val thumb = v?.let { lib.thumb(it).takeIf { f -> f.isFile } ?: lib.blob(it) }
                                val bmp = rememberThumbBitmap(thumb)
                                val sz = v?.let { lib.blob(it)?.length() }?.let(::formatFileSize).orEmpty()
                                Column(
                                    modifier = Modifier
                                        .width(180.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isPick) AccentC else CHigh)
                                        .border(if (isPick) 2.dp else 1.dp, if (isPick) Accent else OutlineSoft, RoundedCornerShape(10.dp))
                                        .clickable { pickId = a.id }
                                        .padding(8.dp),
                                ) {
                                    Box(Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(6.dp)).background(CardBg)) {
                                        if (bmp != null) Image(bmp, a.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(a.title.ifBlank { "未命名" }, color = Paper, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${v?.w ?: 0}×${v?.h ?: 0} $sz", color = Muted, fontSize = 10.5.sp)
                                    Text("${a.versions.size}版 · ${Dates.datePart(a.receivedAt)}", color = Muted, fontSize = 10.5.sp)
                                }
                            }
                        }
                    }
                }
            }
                DVerticalScrollbar(simListState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

// ── 一致性体检与孤儿原图两步清理 ──────────────────────────────────────

private data class DesktopCheckItemSpec(
    val title: String,
    val sub: String,
    val isError: Boolean,
    val kinds: Set<String>,
)

private val DESKTOP_CHECK_ITEMS = listOf(
    DesktopCheckItemSpec("同步与文件完整性", "冲突副本、异常记录与未恢复的写入", true, setOf("同步冲突", "资料未能核验")),
    DesktopCheckItemSpec(
        title = "主图与版本 id",
        sub = "每槽恰一主图 · 版本 id 唯一",
        isError = true,
        kinds = setOf("没有主图", "多个主图", "版本缺少 id", "版本 id 重复"),
    ),
    DesktopCheckItemSpec(
        title = "引用可解析",
        sub = "画师 / 世界观 / 角色 / 标签 / 归档",
        isError = true,
        kinds = setOf(
            "画师引用悬空", "世界观引用悬空", "角色引用悬空",
            "标签引用悬空", "归档引用悬空", "标签分组角色引用悬空",
            "关联引用悬空", "关联目标在回收站",
        ),
    ),
    DesktopCheckItemSpec(
        title = "名字不撞",
        sub = "画师与标签的别名互不重复",
        isError = false,
        kinds = setOf("画师名字重复", "标签名字重复"),
    ),
    DesktopCheckItemSpec(
        title = "原图与缩略图在位",
        sub = "blobs/ 与 thumbs/ 都在",
        isError = true,
        kinds = setOf("版本缺少 blob", "原图缺失", "缩略图缺失"),
    ),
    DesktopCheckItemSpec(
        title = "尺寸 · 价格 · 日期",
        sub = "宽高与原图一致 · 价格非负 · 日期可解析",
        isError = false,
        kinds = setOf("版本尺寸不符", "价格为负", "非稿件带价格", "日期解析失败"),
    ),
    DesktopCheckItemSpec(
        title = "类型 · 归档 · 关系",
        sub = "一槽一文件 · 角色关系与双向关联完整",
        isError = false,
        kinds = setOf(
            "稿件文件数与解析数不一致", "文件名与 id 不一致",
            "未知 kind", "系统归档标记未知", "归档与类型不符", "角色关系悬空",
            "单向关联待补齐",
        ),
    ),
)

private val DESKTOP_ERROR_KINDS: Set<String> =
    DESKTOP_CHECK_ITEMS.filter { it.isError }.flatMapTo(HashSet()) { it.kinds }

@Composable
private fun DesktopDoctorPill(text: String, fg: androidx.compose.ui.graphics.Color, bg: androidx.compose.ui.graphics.Color) {
    Text(
        text = text,
        color = fg,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
fun DesktopDoctorView(state: DesktopVaultState) {
    val root = state.root ?: return
    val lib = state.lib ?: return
    var report by remember { mutableStateOf<HealthReport?>(null) }
    var purgeReport by remember { mutableStateOf<PurgeReport?>(null) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun runCheck() {
        scope.launch {
            busy = true
            progress = "正在扫描全库元数据与原图头尺寸…"
            report = withContext(Dispatchers.IO) {
                inspectVaultCore(
                    root, lib.load(), ArtistBook.load(root), TagBook.load(root), FolderBook.load(root),
                    Taxonomy(File(root, "meta/taxonomy.json")).load(), readBlobSize = DesktopImages::readBlobSize,
                    onProgress = { d, t -> progress = "正在核对原图尺寸 $d / $t" },
                )
            }
            purgeReport = Purge.scan(root, lib)
            busy = false
            progress = ""
        }
    }

    LaunchedEffect(root) { runCheck() }

    val docScroll = rememberScrollState()
    Box(Modifier.fillMaxSize().background(Ink)) {
    Column(Modifier.fillMaxSize().padding(start = 18.dp, top = 18.dp, bottom = 18.dp, end = 24.dp).verticalScroll(docScroll)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("库一致性体检与无效图片清理", color = Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("扫主图 / 版本 id / 引用 / 原图与缩略图", color = Muted, fontSize = 11.5.sp)
            }
            report?.let { r ->
                DButton("复制体检报告", onClick = {
                    DesktopOsActions.copyTextToClipboard(r.text())
                    state.showToast("已复制体检报告")
                })
            }
            DButton("重新体检", primary = true, enabled = !busy, onClick = { runCheck() })
        }

        if (busy) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(color = Accent, modifier = Modifier.fillMaxWidth())
            Text(progress, color = Muted, fontSize = 12.sp)
        }

        Spacer(Modifier.height(14.dp))

        // 体检结果总览 + 6 项结构化检查清单
        report?.let { r ->
            val grouped = remember(r) { r.issues.groupBy { it.kind } }
            val checkResults = remember(r) {
                DESKTOP_CHECK_ITEMS.map { spec ->
                    spec to r.issues.count { it.kind in spec.kinds }
                }
            }
            val passedCount = remember(checkResults) { checkResults.count { it.second == 0 } }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CardBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = if (r.ok) "全部通过" else "${r.issues.size} 个问题 · ${grouped.size} 类",
                                color = if (r.ok) Mint else Paper,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            DesktopDoctorPill(
                                text = if (r.ok) "健康" else "需处理",
                                fg = if (r.ok) Mint else Warn,
                                bg = if (r.ok) MintC else WarnC,
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "${r.artCount} 件稿件 · ${r.blobCount} 个 blob · 检查项 ${DESKTOP_CHECK_ITEMS.size} 项（$passedCount 通过）",
                            color = Muted,
                            fontSize = 11.5.sp,
                        )
                    }
                    if (r.safeToRepair && r.hasOneWayLinks) {
                        DButton("一键补齐双向关联", onClick = {
                            scope.launch {
                                VaultWatcher.markLocalWrite()
                                runCatching {
                                    OperationJournal.run(root, "link", "体检补齐双向关联") {
                                        com.yejing.artvault.repairOneWayLinks(root, state.arts, state.folders, state.tax)
                                    }
                                }.onSuccess { state.showToast("已补齐 $it 件条目的双向关联") }
                                    .onFailure { state.showToast(it.message ?: "未能补齐关联") }
                                state.reloadAfterLocalWrite()
                                runCheck()
                            }
                        })
                    }
                    if (r.safeToRepair && r.hasDimMismatch) {
                        DButton("一键校正版本尺寸", onClick = {
                            scope.launch {
                                VaultWatcher.markLocalWrite()
                                val n = fixVersionDimensionsCore(root, state.arts, DesktopImages::readBlobSize)
                                state.reloadAfterLocalWrite()
                                state.showToast("已校正 $n 件尺寸记录")
                                runCheck()
                            }
                        })
                    }
                    r.repairPlan?.let { approved ->
                        DButton("核对悬空引用", danger = true, enabled = !busy, onClick = {
                            state.requestConfirm(
                                "核对 ${approved.count} 项引用清理",
                                "将移除以下失效引用，保留稿件和图片。\n\n${approved.summary}",
                                confirmLabel = "确认清理", danger = true,
                            ) {
                                scope.launch {
                                    VaultWatcher.markLocalWrite()
                                    runCatching { applyReferenceRepair(root, approved) }
                                        .onSuccess { state.showToast("已清理 $it 项") }
                                        .onFailure { state.showToast(it.message ?: "请重新体检") }
                                    state.reloadAfterLocalWrite(reloadEntities = true)
                                    runCheck()
                                }
                            }
                        })
                    }
                }

                // 检查清单（桌面端双列网格）
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    checkResults.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { (spec, cnt) ->
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(CHigh)
                                        .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(spec.title, color = Paper, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                        Spacer(Modifier.height(2.dp))
                                        Text(spec.sub, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    when {
                                        cnt == 0 -> DesktopDoctorPill("通过", Mint, MintC)
                                        spec.isError -> DesktopDoctorPill("$cnt 处", Warn, WarnC)
                                        else -> DesktopDoctorPill("$cnt 处", Amber, AmberC)
                                    }
                                }
                            }
                        }
                    }
                }

                // 问题明细分组卡
                if (!r.ok) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        grouped.forEach { (kind, list) ->
                            val isErr = kind in DESKTOP_ERROR_KINDS
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CHigh)
                                    .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("$kind · ${list.size}", color = Paper, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    DesktopDoctorPill(
                                        text = "${list.size} 处",
                                        fg = if (isErr) Warn else Amber,
                                        bg = if (isErr) WarnC else AmberC,
                                    )
                                }
                                list.take(20).forEach { item ->
                                    val aid = item.artId
                                    if (aid != null) {
                                        Text(
                                            text = "· ${item.detail}",
                                            color = Accent,
                                            fontSize = 11.5.sp,
                                            textDecoration = TextDecoration.Underline,
                                            modifier = Modifier
                                                .pointerHoverIcon(PointerIcon.Hand)
                                                .clickable { state.openArtLightboxById(aid) },
                                        )
                                    } else {
                                        Text("· ${item.detail}", color = OnMid, fontSize = 11.5.sp)
                                    }
                                }
                                if (list.size > 20) {
                                    Text("… 其余 ${list.size - 20} 条，可点右上角「复制体检报告」查看", color = Muted, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // 无效图片两步隔离清理
        purgeReport?.let { pr ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CardBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("无效图片两步安全清理", color = Paper, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "已受保护引用：${pr.referencedCount} 个 blob（含回收站）；未被引用的图片 ${pr.orphanBlobs.size} 个 (${formatFileSize(pr.orphanBytes).ifBlank { "0 B" }})、缩略图 ${pr.orphanThumbs.size} 个；隔离区待处理 ${pr.isolatedBlobs.size} 张原图（共 ${pr.isolatedTotalCount} 个文件，${formatFileSize(pr.isolatedBytes + pr.isolatedThumbBytes).ifBlank { "0 B" }}）",
                    color = OnMid,
                    fontSize = 12.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DButton("第一步：移入隔离区 (.trash)", enabled = pr.orphanTotalCount > 0 && !busy, onClick = {
                        scope.launch {
                            busy = true
                            val res = Purge.isolate(root, pr)
                            state.refreshQuarantineCount()
                            state.showToast("已隔离 ${res.succeeded} 个未被引用的文件")
                            runCheck()
                        }
                    })
                    DButton(
                        text = "管理隔离区 (${pr.isolatedBlobs.size})",
                        primary = pr.isolatedBlobs.isNotEmpty(),
                        enabled = !busy,
                        onClick = { state.nav = DesktopNav.Quarantine },
                    )
                    DButton("第二步：彻底清空隔离区", danger = true, enabled = pr.isolatedTotalCount > 0 && !busy, onClick = {
                        state.requestConfirm(
                            title = "彻底清空隔离区？",
                            message = "将永久删除隔离区中的 ${pr.isolatedBlobs.size} 张原图与对应缩略图（共 ${formatFileSize(pr.isolatedBytes + pr.isolatedThumbBytes).ifBlank { "0 B" }}），此操作不可撤销。",
                            confirmLabel = "确认彻底清空",
                            danger = true,
                        ) {
                            scope.launch {
                                busy = true
                                val res = Purge.emptyTrash(root, pr)
                                state.refreshQuarantineCount()
                                state.showToast("已彻底清理 ${res.succeeded} 个隔离文件")
                                runCheck()
                            }
                        }
                    })
                }
            }
        }
    }
    DVerticalScrollbar(docScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 4.dp, top = 8.dp, bottom = 8.dp))
    }
}

// ── 隔离区（预览 / 溯源 / 搬回 / 单条删除） ──────────────────────────

@Composable
fun DesktopQuarantineView(state: DesktopVaultState) {
    val root = state.root ?: return
    val lib = state.lib ?: return
    val scope = rememberCoroutineScope()
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    var items by remember(root) { mutableStateOf<List<QuarantineItem>>(emptyList()) }
    var loading by remember(root) { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var restoreTarget by remember { mutableStateOf<QuarantineItem?>(null) }
    var previewTarget by remember { mutableStateOf<QuarantineItem?>(null) }

    fun reloadList() {
        scope.launch {
            loading = true
            items = Purge.listQuarantine(root)
            state.refreshQuarantineCount()
            loading = false
        }
    }

    LaunchedEffect(root, state.dataRevision) { reloadList() }

    val totalBytes = remember(items) { items.sumOf { it.bytes } }

    Column(Modifier.fillMaxSize().background(Ink).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    "隔离区 (${items.size})" + if (totalBytes > 0L) " · ${formatFileSize(totalBytes)}" else "",
                    color = Paper,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "存放已隔离的未引用原图（blobs/.trash/），支持预览、溯源搬回稿库或永久删除",
                    color = Muted,
                    fontSize = 12.sp,
                )
            }
            DButton("打开文件夹", icon = DI.FolderOpen, onClick = {
                val dir = File(root, "blobs/.trash").apply { mkdirs() }
                DesktopOsActions.revealInExplorer(dir)
            })
            DButton("刷新", icon = DI.Refresh, enabled = !busy && !loading, onClick = { reloadList() })
            DButton("彻底清空", danger = true, enabled = items.isNotEmpty() && !busy, onClick = {
                state.requestConfirm(
                    title = "彻底清空隔离区？",
                    message = "将永久删除隔离区中的 ${items.size} 张原图（${formatFileSize(totalBytes).ifBlank { "0 B" }}）及对应缩略图，此操作不可撤销。",
                    confirmLabel = "确认彻底清空",
                    danger = true,
                ) {
                    scope.launch {
                        busy = true
                        val pr = Purge.scan(root, lib)
                        val res = Purge.emptyTrash(root, pr)
                        busy = false
                        reloadList()
                        state.showToast("已彻底清理 ${res.succeeded} 个隔离文件")
                    }
                }
            })
        }

        if (loading || busy) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(color = Accent, modifier = Modifier.fillMaxWidth())
        }

        Spacer(Modifier.height(12.dp))

        if (!loading && items.isEmpty()) {
            DEmptyState("隔离区是空的")
        } else {
            val listState = rememberLazyListState()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(items, key = { it.blobFile.absolutePath }) { item ->
                        DesktopQuarantineRowCard(
                            item = item,
                            fmt = fmt,
                            busy = busy,
                            onPreview = { previewTarget = item },
                            onOpenOriginArt = { aid -> state.openArtLightboxById(aid) },
                            onRestore = { restoreTarget = item },
                            onDelete = {
                                state.requestConfirm(
                                    title = "彻底删除这张隔离图片？",
                                    message = "将永久删除 ${item.blobFile.name}（${formatFileSize(item.bytes).ifBlank { "0 B" }}）及对应缩略图，此操作不可撤销。",
                                    confirmLabel = "确认删除",
                                    danger = true,
                                ) {
                                    scope.launch {
                                        busy = true
                                        val ok = Purge.deleteItem(root, item)
                                        busy = false
                                        reloadList()
                                        state.showToast(if (ok) "已彻底删除该隔离图片" else "删除失败")
                                    }
                                }
                            },
                        )
                    }
                }
                DVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }

    restoreTarget?.let { target ->
        DesktopQuarantineRestoreDialog(
            item = target,
            busy = busy,
            onOpenOriginArt = { aid ->
                restoreTarget = null
                state.openArtLightboxById(aid)
            },
            onDismiss = { if (!busy) restoreTarget = null },
            onRestoreOriginal = {
                scope.launch {
                    busy = true
                    VaultWatcher.markLocalWrite()
                    val ok = Purge.restoreToOriginalArt(root, target, state.tax)
                    busy = false
                    restoreTarget = null
                    state.reloadAfterLocalWrite()
                    reloadList()
                    state.showToast(if (ok) "已装回原槽位（作为新版本）" else "装回失败（原槽位可能已不存在）")
                }
            },
            onRestoreNewArt = {
                scope.launch {
                    busy = true
                    VaultWatcher.markLocalWrite()
                    val newId = Purge.restoreAsNewArt(root, target, state.tax)
                    busy = false
                    restoreTarget = null
                    state.reloadAfterLocalWrite()
                    reloadList()
                    state.showToast(if (newId != null) "已作为独立新稿件搬回稿库" else "搬回失败")
                }
            },
        )
    }

    previewTarget?.let { target ->
        DesktopQuarantinePreviewDialog(
            item = target,
            onDismiss = { previewTarget = null },
        )
    }
}

@Composable
private fun DesktopQuarantineRowCard(
    item: QuarantineItem,
    fmt: SimpleDateFormat,
    busy: Boolean,
    onPreview: () -> Unit,
    onOpenOriginArt: (String) -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
) {
    val thumbSrc = item.thumbFile ?: item.blobFile
    var bmp by remember(thumbSrc.absolutePath) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(thumbSrc.absolutePath) {
        bmp = DesktopImages.loadThumb(thumbSrc)
    }
    val hint = item.hint
    val liveTitle = item.originalArtTitleNow
    val originArtId = hint?.artId?.takeIf { it.isNotBlank() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(8.dp))
                .border(1.dp, OutlineSoft, RoundedCornerShape(8.dp))
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(onClick = onPreview),
            contentAlignment = Alignment.Center,
        ) {
            CheckerBoard(Modifier.fillMaxSize(), tileDp = 6.dp)
            bmp?.let {
                Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                when {
                    liveTitle != null && originArtId != null -> {
                        Text("原槽位：", color = OnMid, fontSize = 13.sp)
                        Text(
                            text = liveTitle.ifBlank { "未命名" },
                            color = Accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            textDecoration = TextDecoration.Underline,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable { onOpenOriginArt(originArtId) },
                        )
                        if (!hint.versionLabel.isNullOrBlank()) {
                            Text("· ${hint.versionLabel}", color = Muted, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    !hint?.artTitle.isNullOrBlank() -> {
                        Text(
                            "原槽位（已不在库）：${hint.artTitle}" +
                                if (!hint.versionLabel.isNullOrBlank()) " · ${hint.versionLabel}" else "",
                            color = Paper,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    else -> {
                        Text(
                            "原槽位未知 · ${item.sha.take(12)}",
                            color = Paper,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
            val metaLine = buildList {
                add(hint?.reason ?: "未被引用的图片")
                add(formatFileSize(item.bytes).ifBlank { "0 B" })
                add(item.ext.uppercase())
                if (hint != null && hint.w > 0 && hint.h > 0) add("${hint.w}×${hint.h}")
                add(fmt.format(Date(item.modifiedAt)))
            }.joinToString(" · ")
            Text(metaLine, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        DButton("搬回稿库", primary = true, enabled = !busy, onClick = onRestore)
        DButton("彻底删除", danger = true, enabled = !busy, onClick = onDelete)
    }
}

@Composable
private fun DesktopQuarantineRestoreDialog(
    item: QuarantineItem,
    busy: Boolean,
    onOpenOriginArt: (String) -> Unit,
    onDismiss: () -> Unit,
    onRestoreOriginal: () -> Unit,
    onRestoreNewArt: () -> Unit,
) {
    val hint = item.hint
    val liveTitle = item.originalArtTitleNow
    val originArtId = hint?.artId?.takeIf { it.isNotBlank() }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(420.dp)
                .glassModalSurface(shape = RoundedCornerShape(16.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("选择搬回方式", color = Paper, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)

            if (liveTitle != null && originArtId != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("原槽位仍在稿库中：", color = OnMid, fontSize = 12.5.sp)
                    Text(
                        text = liveTitle.ifBlank { "未命名" },
                        color = Accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { onOpenOriginArt(originArtId) },
                    )
                }
            } else {
                Text(
                    "原槽位已不在稿库中（或无历史记录），可将这张图片另建为独立新稿件。",
                    color = OnMid,
                    fontSize = 12.5.sp,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (liveTitle != null && originArtId != null) {
                    DButton(
                        text = "装回原槽位（作为新版本）",
                        primary = true,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onRestoreOriginal,
                    )
                }
                DButton(
                    text = "另建为独立新稿件",
                    primary = liveTitle == null || originArtId == null,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onRestoreNewArt,
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                DButton("取消", enabled = !busy, onClick = onDismiss)
            }
        }
    }
}

@Composable
private fun DesktopQuarantinePreviewDialog(
    item: QuarantineItem,
    onDismiss: () -> Unit,
) {
    var media by remember(item.blobFile.absolutePath) { mutableStateOf<LoadedMedia?>(null) }
    LaunchedEffect(item.blobFile.absolutePath) {
        media = DesktopImages.loadFull(item.blobFile)
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(680.dp)
                .glassModalSurface(shape = RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.hint?.artTitle?.ifBlank { null } ?: item.blobFile.name,
                    color = Paper,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                DIconButton(DI.Close, onClick = onDismiss)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(440.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                CheckerBoard(Modifier.fillMaxSize(), tileDp = 10.dp)
                when (val m = media) {
                    is LoadedMedia.Static -> Image(m.bitmap, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    is LoadedMedia.Animated -> m.frames.firstOrNull()?.let {
                        Image(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    }
                    null -> Text("正在加载原图…", color = Muted, fontSize = 12.sp)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${item.blobFile.name} · ${formatFileSize(item.bytes).ifBlank { "0 B" }}",
                    color = Muted,
                    fontSize = 11.5.sp,
                    modifier = Modifier.weight(1f),
                )
                DButton("在资源管理器中定位", icon = DI.FolderOpen, onClick = {
                    DesktopOsActions.revealInExplorer(item.blobFile)
                })
            }
        }
    }
}

// ── 回收站与操作历史 ──────────────────────────────────────────────────

@Composable
fun DesktopTrashView(state: DesktopVaultState) {
    val root = state.root ?: return
    val trash = remember(root) { Trash(root) }
    val scope = rememberCoroutineScope()
    var legacy by remember(root) { mutableStateOf(false) }
    var entries by remember(root) { mutableStateOf<List<TrashEntry>>(emptyList()) }
    LaunchedEffect(root, state.dataRevision, legacy) {
        entries = withContext(Dispatchers.IO) { if (legacy) trash.mergeSources() else trash.deleted() }
    }
    fun restore(action: () -> RestoreResult) {
        scope.launch {
            VaultWatcher.markLocalWrite()
            val result = withContext(Dispatchers.IO) { action() }
            state.showToast(result.message)
            state.reloadAfterLocalWrite()
        }
    }
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    Column(Modifier.fillMaxSize().background(Ink).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((if (legacy) "旧版合并来源" else "回收站") + " (${entries.size})", color = Paper, fontSize = 18.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            DButton(if (legacy) "查看主动删除" else "查看旧版合并来源", onClick = { legacy = !legacy })
        }
        Text(if (legacy) "恢复来源会新增一个独立槽，合并目标中的版本保持不变。" else "仅显示主动删除的稿件和版本。",
            color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))

        if (entries.isEmpty()) {
            DEmptyState(if (legacy) "没有旧版合并来源" else "回收站是空的")
        } else {
            val trashListState = rememberLazyListState()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = trashListState,
                    modifier = Modifier.fillMaxSize().padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                items(entries, key = { it.file.absolutePath }) { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(CardBg)
                            .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            when (entry) {
                                is TrashEntry.Slot -> {
                                    val t = entry.t
                                    Text(
                                        "[整槽] ${t.art?.title?.ifBlank { "未命名" } ?: t.id}" +
                                            if (t.viaMerge) "（合并自 ${t.mergedIntoTitle ?: "目标槽"}）" else "",
                                        color = Paper,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                                is TrashEntry.Version -> {
                                    val v = entry.v
                                    Text(
                                        "[单版本] ${v.artTitleNow ?: v.artTitle} · ${v.ver.label.ifBlank { "未命名版本" }}",
                                        color = Paper,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                            Text("删除时间：${fmt.format(Date(entry.deletedAt))}", color = Muted, fontSize = 11.sp)
                        }
                        DButton("恢复", primary = true, onClick = {
                            when (entry) {
                                is TrashEntry.Version -> restore { trash.restoreVersion(entry.v) }
                                is TrashEntry.Slot -> scope.launch {
                                    runCatching { withContext(Dispatchers.IO) { trash.previewRestore(entry.t) } }
                                        .onSuccess { plan ->
                                            if (plan.missing.isEmpty() && !entry.t.viaMerge) restore { trash.restore(plan) }
                                            else state.requestConfirm("核对恢复内容", buildString {
                                                if (entry.t.viaMerge) append("将创建独立稿件，合并目标中的版本保持不变。")
                                                if (plan.missing.isNotEmpty()) append("将移除失效引用 ${plan.missing.joinToString("、")}。")
                                            }, confirmLabel = "继续恢复") { restore { trash.restore(plan) } }
                                        }.onFailure { state.showToast(it.message ?: "记录无法核验") }
                                }
                            }
                        })
                        if (!legacy && (entry !is TrashEntry.Slot || !entry.t.viaMerge)) {
                            DButton("彻底删除", danger = true, onClick = {
                                state.requestConfirm("彻底删除这条回收记录？", "删除后不能从回收站恢复。原图仍由空间清理单独核验。",
                                    confirmLabel = "彻底删除", danger = true) {
                                    scope.launch {
                                        val ok = withContext(Dispatchers.IO) { trash.purge(entry) }
                                        if (!ok) state.showToast("记录已变化，请重新核对")
                                        state.reloadAfterLocalWrite()
                                    }
                                }
                            })
                        }
                    }
                }
            }
                DVerticalScrollbar(trashListState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

@Composable
fun DesktopHistoryView(state: DesktopVaultState) {
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }
    Column(Modifier.fillMaxSize().background(Ink).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("本机操作历史（最近 ${OperationJournal.KEEP} 步）", color = Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("日志独立保存在本机数据目录，不污染 Syncthing 同步目录；删除操作请前往回收站恢复", color = Muted, fontSize = 12.sp)
            }
            DButton("撤销 (Ctrl+Z)", icon = DI.Undo, onClick = { state.undoLatest() })
            DButton("重做 (Ctrl+Y)", icon = DI.Redo, onClick = { state.redoLatest() })
        }
        Spacer(Modifier.height(12.dp))
        if (state.undoHistory.isEmpty()) {
            DEmptyState("暂无可撤销的操作记录")
        } else {
            val histListState = rememberLazyListState()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = histListState,
                    modifier = Modifier.fillMaxSize().padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                items(state.undoHistory, key = { it.id }) { rec ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(CardBg)
                            .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                rec.label,
                                color = if (rec.done) Paper else Muted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                "${fmt.format(Date(rec.at))} · 影响 ${rec.changes.size} 个文件 · ${if (rec.done) "已生效" else "已撤销"}",
                                color = Muted,
                                fontSize = 11.5.sp,
                            )
                        }
                    }
                }
            }
                DVerticalScrollbar(histListState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}
