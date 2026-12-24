package com.yejing.artvault

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yejing.artvault.browse.RuleSheet
import com.yejing.artvault.ui.component.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 每一页的预览、导出和序号都来自同一个计划。预览翻页不会清除已保存批次。 */
@Composable
internal fun PosterScreen(
    request: PosterRequest,
    lib: Library,
    tax: Taxonomy,
    names: VaultNames,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = remember(ctx) { Prefs(ctx) }
    val scope = rememberCoroutineScope()
    val original = remember(request) { posterPicks(request.arts) }
    var picks by remember(original) { mutableStateOf(original) }
    var options by remember(request) { mutableStateOf(prefs.loadPosterOptions()) }
    var settings by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    var anchorId by remember { mutableStateOf<String?>(null) }
    var inspectedId by remember { mutableStateOf<String?>(null) }
    var listHighlightId by remember { mutableStateOf<String?>(null) }
    var undoRemove by remember { mutableStateOf<Triple<String, String, List<PosterPick>>?>(null) }
    var progress by remember { mutableStateOf<String?>(null) }
    val exporting = progress != null
    val selected = remember(picks, options.groupByMonth) { picks.filter { it.included }.byPosterMonth(options.groupByMonth) }
    val manualOrder = remember(picks, options.groupByMonth, original) {
        picks.manuallyOrdered(original, options.groupByMonth)
    }
    val defaults = rememberPosterHeader(request, selected, tax, options)
    val header = defaults.copy(bigTime = (options.time ?: defaults.bigTime).trim(), title = (options.title ?: defaults.title).trim())
    val colors = resolvePosterColors(options.theme, ThemeState.palette)
    LaunchedEffect(undoRemove) {
        if (undoRemove != null) {
            delay(4500)
            undoRemove = null
        }
    }

    fun configure(next: PosterOptions) {
        options = next
        prefs.savePosterOptions(next)
    }
    if (LocalPageActive.current) BackHandler { if (!exporting) onClose() }

    val layout = remember(selected, options, header, colors, lib, names, manualOrder) { mutableStateOf<PosterPlan?>(null) }
    var planError by remember(layout) { mutableStateOf<String?>(null) }
    LaunchedEffect(layout) {
        delay(75)
        try {
            layout.value = preparePoster(selected, lib, names, options, colors, header, manualOrder)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            planError = e.message ?: "无法排版，请调整设置"
        }
    }
    val plan = layout.value
    val pageCount = plan?.pages?.size ?: 0
    val pageIndex = remember(plan, anchorId) {
        val anchor = anchorId
        if (anchor == null || plan == null) 0
        else plan.pages.indexOfFirst { page -> page.cells.any { plan.sources[it.index].id == anchor } }.coerceAtLeast(0)
    }
    val batch = posterBatch(pageIndex, pageCount)
    val saved = remember(plan) { mutableStateMapOf<Int, Uri>() }
    val savedUris = batch.mapNotNull { saved[it] }
    val complete = batch.count() != 0 && savedUris.size == batch.count()
    val cache = remember(plan) { PosterPreviewCache() }
    DisposableEffect(cache) { onDispose { cache.evictAll() } }
    var preview by remember(plan, pageIndex) { mutableStateOf(cache.get(pageIndex)) }
    var previewError by remember(plan, pageIndex) { mutableStateOf<String?>(null) }
    var exportError by remember(plan, batch.first) { mutableStateOf<String?>(null) }
    LaunchedEffect(plan, pageIndex) {
        if (plan == null || preview != null) return@LaunchedEffect
        try {
            val rendered = withContext(Dispatchers.Default) { renderPosterPage(plan, pageIndex, preview = true) }
            cache.put(pageIndex, rendered)
            preview = rendered
        } catch (e: CancellationException) {
            throw e
        } catch (_: OutOfMemoryError) {
            cache.evictAll()
            previewError = "预览内存不足，请调整列数或减少选图"
        } catch (e: Exception) {
            previewError = "这一页暂时无法预览，请检查入选图片"
        }
    }

    fun export() {
        if (plan == null || progress != null || batch.isEmpty()) return
        val pages = if (complete) batch.toList() else batch.filter { it !in saved }
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS", Locale.ROOT))
        // 重新生成时不混用上次的分享地址；失败重试只补上本次尚未保存的页。
        if (complete) batch.forEach { saved.remove(it) }
        exportError = null
        progress = "正在生成"
        scope.launch {
            var fallback = 0
            var done = 0
            try {
                for (index in pages) {
                    ensureActive()
                    progress = "正在保存 ${index - batch.first + 1} / ${batch.count()}"
                    val result = savePosterPage(ctx, plan, index, stamp)
                    saved[index] = result.first
                    fallback += result.second
                    done++
                }
                val notice = if (fallback != 0) " · $fallback 件使用缩略图" else ""
                toast(ctx, "已保存 $done 张到相册 Pictures/GaoCang$notice")
            } catch (e: CancellationException) {
                throw e
            } catch (_: OutOfMemoryError) {
                cache.evictAll()
                exportError = "已保存 $done 张，内存不足，请在设置中降低导出宽度"
            } catch (e: Exception) {
                VaultLog.e("GaoCangPoster", "export failed", e)
                val reason = (e as? MissingPosterImage)?.message ?: "保存失败，请检查相册权限和可用空间"
                exportError = "本批已保存 ${batch.count { it in saved }}/${batch.count()} 张，$reason"
            } finally {
                progress = null
            }
        }
    }

    val currentPage = plan?.pages?.getOrNull(pageIndex)
    val currentPageIds = remember(plan, pageIndex) {
        val p = plan ?: return@remember emptySet<String>()
        val page = p.pages.getOrNull(pageIndex) ?: return@remember emptySet<String>()
        page.cells.mapTo(hashSetOf()) { p.sources[it.index].id }
    }
    val selectedCellIndex = remember(plan, inspectedId) {
        val id = inspectedId ?: return@remember null
        plan?.sources?.indexOfFirst { it.id == id }?.takeIf { it >= 0 }
    }
    fun commitPicks(next: List<PosterPick>, preferredAnchor: String? = null) {
        val kept = next.filter { it.included }.mapTo(hashSetOf()) { it.id }
        anchorId = when {
            preferredAnchor != null && preferredAnchor in kept -> preferredAnchor
            plan != null && pageIndex != 0 -> {
                val start = plan.pages[pageIndex].start
                plan.sources.asSequence().drop(start).firstOrNull { it.id in kept }?.id
                    ?: plan.sources.lastOrNull { it.id in kept }?.id
            }
            else -> null
        }
        picks = next
    }
    val missing = preview?.missing.orEmpty()
    val notice = exportError ?: if (missing.isNotEmpty()) "第 ${missing.first()} 件图片不可用，请换版或移出海报" else null
    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            PageHeading("海报", { if (!exporting) onClose() }) {
                TextButton(enabled = !exporting, onClick = { listHighlightId = null; selecting = true }) {
                    Text(if ((plan?.batchCount ?: 0) > 1) "选图 · ${selected.size} 件" else "选图与排序",
                        style = T.bodySm, color = OnMid)
                    GIcon(GI.ChevronRight, OnMid, size = 15.dp)
                }
                TextButton(enabled = !exporting, onClick = { settings = true }) {
                    Text("设置", style = T.bodySm, color = Accent)
                }
            }
            if (plan != null) {
                PosterPager(plan, pageIndex, saved.keys) { index ->
                    if (!exporting) anchorId = plan.sources[plan.pages[index].start].id
                }
            }
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(12.dp)).background(CHigh),
                contentAlignment = Alignment.Center,
            ) {
                val image = preview?.bitmap
                val failure = planError ?: previewError
                when {
                    image != null -> PosterPreview(
                        bitmap = image,
                        page = pageIndex,
                        pageLayout = currentPage,
                        selectedCellIndex = selectedCellIndex,
                        onTapCell = if (exporting || plan == null) null else { cell ->
                            plan.sources.getOrNull(cell.index)?.id?.let { inspectedId = it }
                        },
                    )
                    failure != null -> Text(failure, style = T.body, color = OnMid, modifier = Modifier.padding(18.dp))
                    else -> CircularProgressIndicator(Modifier.size(26.dp), color = Accent, strokeWidth = 2.dp)
                }
                val undo = undoRemove
                if (undo != null) {
                    Row(
                        Modifier.align(Alignment.BottomCenter).padding(horizontal = 14.dp, vertical = 12.dp)
                            .clip(RoundedCornerShape(99.dp)).background(CardBg)
                            .border(1.dp, OutlineSoft, RoundedCornerShape(99.dp))
                            .padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            "已移出「${undo.second}」",
                            style = T.bodySm,
                            color = Paper,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        TextButton(onClick = {
                            undoRemove = null
                            commitPicks(undo.third, preferredAnchor = undo.first)
                        }) {
                            Text("撤销", style = T.bodySm, color = Accent, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            if (notice != null) {
                Text(notice, style = T.bodySm, color = Warn, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            }
            Column(Modifier.fillMaxWidth().background(CardBg).padding(horizontal = 12.dp, vertical = 8.dp)) {
                PosterStyleBar(options, !exporting, ::configure)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val saveTitle = when {
                        complete -> "已保存 · 再次生成"
                        savedUris.isNotEmpty() -> "继续保存余下 ${batch.count() - savedUris.size} 张"
                        (plan?.batchCount ?: 0) > 1 -> "保存本批 ${batch.count()} 张"
                        pageCount > 1 -> "保存全部 $pageCount 张"
                        else -> "保存到相册"
                    }
                    PrimaryButton(
                        progress ?: saveTitle, ::export, modifier = Modifier.weight(1f),
                        enabled = !exporting && preview != null && missing.isEmpty(),
                    )
                    if (complete) TextButton(onClick = { sharePosters(ctx, savedUris) }, enabled = !exporting) {
                        Text("分享", color = Accent, style = T.body)
                    }
                }
            }
        }
        if (exporting) {
            BackHandler { }
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures {} })
        }
    }

    var retiringTileId by remember { mutableStateOf<String?>(null) }
    fun closeTileSheet() { retiringTileId = inspectedId; inspectedId = null }
    AppModalSheetHost(visible = inspectedId != null, onDismiss = ::closeTileSheet) {
        val targetId = inspectedId ?: retiringTileId
        val targetIndex = targetId?.let { id -> selected.indexOfFirst { it.id == id } } ?: -1
        val targetPick = targetIndex.takeIf { it >= 0 }?.let { selected[it] }
            ?: targetId?.let { id -> picks.firstOrNull { it.id == id } }
        if (targetPick != null) {
            val isFirst = targetIndex <= 0 ||
                (options.groupByMonth && selected[targetIndex - 1].month != targetPick.month)
            PosterTileSheet(
                pick = targetPick,
                sequenceNumber = (targetIndex + 1).coerceAtLeast(1),
                totalCount = selected.size,
                groupByMonth = options.groupByMonth,
                canRemove = selected.size > 1,
                canPin = targetIndex >= 0 && !isFirst,
                lib = lib,
                names = names,
                close = ::closeTileSheet,
                onRemove = {
                    val title = targetPick.art.title.ifBlank { Dates.datePart(targetPick.art.receivedAt) }
                    undoRemove = Triple(targetPick.id, title, picks)
                    closeTileSheet()
                    commitPicks(picks.map { if (it.id == targetPick.id) it.copy(included = false) else it })
                },
                onPin = {
                    undoRemove = null
                    closeTileSheet()
                    commitPicks(picks.pinPosterPick(targetPick.id, options.groupByMonth), preferredAnchor = targetPick.id)
                },
                onLocate = {
                    closeTileSheet()
                    anchorId = targetPick.id
                    listHighlightId = targetPick.id
                    selecting = true
                },
                onSelectVersion = { ver ->
                    undoRemove = null
                    commitPicks(
                        picks.map { if (it.id == targetPick.id) it.copy(version = ver, included = true) else it },
                        preferredAnchor = targetPick.id,
                    )
                },
            )
        }
    }

    AppModalSheetHost(visible = settings, onDismiss = { settings = false }) {
        PosterSettings(request, selected, tax, options, prefs.petLabel, close = { settings = false }) {
            configure(it)
            settings = false
        }
    }
    PosterSelection(
        visible = selecting,
        current = picks,
        groupByMonth = options.groupByMonth,
        lib = lib,
        original = original,
        anchorId = anchorId,
        highlightId = listHighlightId,
        pageIds = currentPageIds,
        close = { selecting = false; listHighlightId = null },
    ) { next, monthly ->
        undoRemove = null
        commitPicks(next)
        if (monthly != options.groupByMonth) configure(options.copy(groupByMonth = monthly))
        selecting = false
        listHighlightId = null
    }
}

@Composable
private fun SheetDragHandleScope.PosterTileSheet(
    pick: PosterPick,
    sequenceNumber: Int,
    totalCount: Int,
    groupByMonth: Boolean,
    canRemove: Boolean,
    canPin: Boolean,
    lib: Library,
    names: VaultNames,
    close: () -> Unit,
    onRemove: () -> Unit,
    onPin: () -> Unit,
    onLocate: () -> Unit,
    onSelectVersion: (Ver) -> Unit,
) {
    val art = pick.art
    val version = pick.version
    val title = art.title.ifBlank { Dates.datePart(art.receivedAt) }
    val artists = remember(art, names) {
        art.allArtistIds.mapNotNull(names::artistName).filter { it.isNotBlank() }.joinToString("、")
    }
    val meta = buildList {
        Dates.datePart(art.receivedAt).takeIf { it.isNotBlank() }?.let(::add)
        if (version != null && version.w > 0 && version.h > 0) add("${version.w}×${version.h}")
        if (artists.isNotBlank()) add(artists)
    }.joinToString(" · ")

    RuleSheet(
        title = "第 $sequenceNumber / $totalCount 件",
        close = close,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PosterThumb(version, lib, Modifier.size(60.dp, 72.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = T.body, fontWeight = FontWeight.SemiBold, color = Paper, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (meta.isNotBlank()) {
                    Text(meta, style = T.label, color = OnMid, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TileSheetAction(
                label = "移出海报",
                tint = if (canRemove) Warn else Muted,
                bg = if (canRemove) Warn.copy(alpha = 0.11f) else CHigh,
                enabled = canRemove,
                modifier = Modifier.weight(1f),
                onClick = onRemove,
            )
            TileSheetAction(
                label = if (groupByMonth) "移到月首" else "置顶首位",
                tint = if (canPin) Paper else Muted,
                bg = CHigh,
                enabled = canPin,
                modifier = Modifier.weight(1f),
                onClick = onPin,
            )
            TileSheetAction(
                label = "列表中定位",
                tint = Accent,
                bg = Accent.copy(alpha = 0.10f),
                enabled = true,
                modifier = Modifier.weight(1f),
                onClick = onLocate,
            )
        }
        if (art.versions.size > 1) {
            HairLine(color = OutlineSoft)
            Text(
                "本次海报用图",
                style = T.bodySm,
                fontWeight = FontWeight.Medium,
                color = OnMid,
                modifier = Modifier.padding(top = 12.dp, bottom = 10.dp),
            )
            LazyRow(
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(art.versions, key = { it.id }) { ver ->
                    val chosen = ver.id == version?.id
                    val verLabel = ver.label.ifBlank {
                        if (ver.isPrimary) "主图" else "版本 ${art.versions.indexOf(ver) + 1}"
                    }
                    Column(
                        Modifier.width(86.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectVersion(ver) },
                    ) {
                        PosterThumb(
                            ver, lib,
                            Modifier.fillMaxWidth().aspectRatio(0.82f)
                                .then(if (chosen) Modifier.border(2.dp, Accent, RoundedCornerShape(8.dp)) else Modifier),
                        )
                        Row(
                            Modifier.fillMaxWidth().padding(top = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (chosen) Glyph(Mark.Check, Accent, 13.dp)
                            Text(
                                verLabel,
                                style = T.label,
                                color = if (chosen) Accent else Paper,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TileSheetAction(
    label: String,
    tint: androidx.compose.ui.graphics.Color,
    bg: androidx.compose.ui.graphics.Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier.clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 11.dp, horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = T.bodySm, fontWeight = FontWeight.Medium, color = tint, maxLines = 1)
    }
}

@Composable
private fun PosterStyleBar(options: PosterOptions, enabled: Boolean, change: (PosterOptions) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val small = maxWidth.value / LocalDensity.current.fontScale < 310f
        val style = if (!small) options.style.label else when (options.style) {
            PosterStyle.Editorial -> "杂志"
            else -> options.style.label
        }
        val theme = if (!small) options.theme.label else when (options.theme) {
            PosterTheme.FollowApp -> "当前"
            PosterTheme.WarmPaper -> "暖砂"
            PosterTheme.PureWhite -> "纯白"
            PosterTheme.DarkGallery -> "黑金"
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RoleSelector(style, Modifier.weight(1f), active = true, enabled = enabled, description = "海报风格，${options.style.label}") {
                PosterStyle.entries.map { option ->
                    RoleOption(option.label, option == options.style) { change(options.copy(style = option)) }
                }
            }
            GraphDivider()
            RoleSelector("${options.columns} 列", Modifier.weight(.75f), enabled = enabled, description = "海报列数") {
                (2..4).map { n -> RoleOption("$n 列", n == options.columns) { change(options.copy(columns = n)) } }
            }
            GraphDivider()
            RoleSelector(theme, Modifier.weight(1f), enabled = enabled, description = "底色，${options.theme.label}") {
                PosterTheme.entries.map { option ->
                    RoleOption(option.label, option == options.theme) { change(options.copy(theme = option)) }
                }
            }
        }
    }
}

@Composable
private fun PosterPager(plan: PosterPlan, index: Int, saved: Set<Int>, select: (Int) -> Unit) {
    val pages = plan.pages
    val batch = posterBatch(index, pages.size)
    val number = index / POSTER_MAX_PAGES
    val page = pages[index]
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        val compact = maxWidth.value / LocalDensity.current.fontScale < 305f || plan.batchCount >= 10
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (plan.batchCount > 1) {
                val label = if (compact) "${number + 1}/${plan.batchCount} 批" else "第 ${number + 1}/${plan.batchCount} 批"
                RoleSelector(label, Modifier.weight(1f), width = 244.dp, description = "选择海报批次") {
                    (0 until plan.batchCount).map { n ->
                        val range = posterBatch(n * POSTER_MAX_PAGES, pages.size)
                        val status = if (range.all { it in saved }) "已保存" else "${pages[range.first].start + 1}–${pages[range.last].end} 件"
                        RoleOption("第 ${n + 1} 批", n == number, detail = status) { select(range.first) }
                    }
                }
            } else {
                Text("共 ${plan.sources.size} 件", style = T.bodySm, color = OnMid, modifier = Modifier.weight(1f))
            }
            if (pages.size > 1) {
                PageArrow(true, index > 0) { select(index - 1) }
                val position = if (compact) "${index - batch.first + 1}/${batch.count()} 页" else "${index - batch.first + 1} / ${batch.count()} 页"
                RoleSelector(position, Modifier.widthIn(max = 102.dp),
                    description = "切换批内页面") {
                    batch.map { i ->
                        RoleOption("第 ${i - batch.first + 1} 页", i == index, detail = "${pages[i].cells.size} 件") { select(i) }
                    }
                }
                PageArrow(false, index < pages.lastIndex) { select(index + 1) }
            }
            if (pages.size == 1 || !compact) {
                Text(if (pages.size == 1) "${plan.options.width} px" else "${page.cells.size} 件",
                    style = T.label, color = OnMid, modifier = Modifier.padding(vertical = 5.dp))
            }
        }
    }
}

@Composable
private fun PageArrow(previous: Boolean, enabled: Boolean, click: () -> Unit) {
    val title = if (previous) "上一张海报" else "下一张海报"
    TextButton(
        onClick = click, enabled = enabled, contentPadding = PaddingValues(0.dp),
        modifier = Modifier.size(44.dp).semantics { contentDescription = title },
    ) {
        GIcon(GI.ChevronRight, if (enabled) Paper else Outline, Modifier.rotate(if (previous) 180f else 0f), size = 18.dp)
    }
}

private class MissingPosterImage(number: Int) : Exception("第 $number 件图片不可用，请换版或移出海报")

/** 一次只持有一张导出大图。未能解码的槽必须显式处理，不能保存一张缺稿的海报。 */
internal suspend fun savePosterPage(ctx: Context, plan: PosterPlan, index: Int, stamp: String): Pair<Uri, Int> =
    withContext(Dispatchers.Default) {
        val rendered = renderPosterPage(plan, index, preview = false)
        try {
            if (rendered.missing.isNotEmpty()) {
                throw MissingPosterImage(rendered.missing.first())
            }
            val suffix = if (plan.pages.size == 1) "" else "_p%03d".format(Locale.ROOT, index + 1)
            val uri = savePosterToGallery(ctx, rendered.bitmap, stamp, suffix)
            uri to rendered.fallbackCount
        } finally {
            rendered.bitmap.recycle()
        }
    }

private fun sharePosters(ctx: Context, savedUris: List<Uri>) {
    val send = if (savedUris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, savedUris.first())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(savedUris))
    }
    send.type = "image/jpeg"
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { ctx.startActivity(Intent.createChooser(send, "分享海报")) }
        .onFailure { toast(ctx, "无法打开系统分享") }
}
