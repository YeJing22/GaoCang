package com.yejing.artvault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.DateTimeDialog
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.GuessDateHint
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.Label
import com.yejing.artvault.ui.component.PrimaryButton
import com.yejing.artvault.ui.component.RoundIconButton
import com.yejing.artvault.ui.component.StudioChoice
import com.yejing.artvault.ui.component.scrollHint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import java.io.File

/** 单件待入库作品的完整独立表单状态（第 2 步逐件填写，所见即所得） */
private data class WorkDraft(
    val kind: ArtKind,
    val worldId: String?,
    val folderId: String?,
    val nonArtFolderId: String?,
    val roleIds: List<String>,
    val title: String,
    val artistList: List<String>,
    val shareTexts: Map<String, String>,
    val selfMade: Boolean,
    val platform: String,
    val price: String,
    val date: String,
    val guessedDate: String?,
    val dateTouched: Boolean,
    val tagStr: String,
    val note: String,
    val pendingLinks: List<Triple<String, String, String>>,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CaptureScreen(
    items: List<MediaItem>,
    root: File?,
    lib: Library,
    tax: Taxonomy,
    arts: List<Art>,
    artists: ArtistBook,
    tags: TagBook,
    folders: FolderBook,
    names: VaultNames,
    prefs: Prefs,
    draft: SenseDraft? = null,
    kind: ArtKind = ArtKind.Artwork,
    sourceArt: Art? = null,
    allowKindSwitch: Boolean = true,
    onOpenExistingArt: (artId: String) -> Unit = {},
    /** 退回媒体选择器时回传当前保留的图片列表（含排序与删减），保证选中态不丢失 */
    onBack: (List<MediaItem>) -> Unit,
    onSaved: (ImportReceipt) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val nonArtFolders = remember(folders.all) {
        folders.nonArtFolders.ifEmpty {
            folders.ensureSystem()
            folders.nonArtFolders
        }
    }

    var ordered by remember(items) { mutableStateOf(items) }
    val n = ordered.size
    // 第 1 步（选图分组）→ 第 2 步（逐件填全量表单）。单张直接跳进第 2 步。
    var step by remember(items) { mutableIntStateOf(if (items.size > 1) 0 else 1) }
    var grouping by remember(items) {
        mutableStateOf(
            if (items.size <= 1) ImportGrouping.separate(items.size.coerceAtLeast(1))
            else ImportGrouping.separate(items.size)
        )
    }
    var previewItem by remember(items) { mutableStateOf<MediaItem?>(null) }

    fun newWorkDraft(groupItems: List<MediaItem>, index: Int): WorkDraft {
        val gDate = guessDate(groupItems)
        val sense = if (index == 0) draft else null
        val senseArtist = sense?.artist?.trim()?.takeIf { it.isNotEmpty() }
        return WorkDraft(
            kind = kind,
            worldId = sourceArt?.worldId ?: if (tax.worlds.size == 1) tax.worlds.first().id else null,
            folderId = null,
            nonArtFolderId = if (sourceArt == null) null
            else folders.defaultNonArtFolder(SYS_NON_ART_DERIVED)?.id ?: nonArtFolders.firstOrNull()?.id,
            roleIds = sourceArt?.roleIds ?: emptyList(),
            title = sense?.title.orEmpty(),
            artistList = if (senseArtist != null) listOf(senseArtist) else emptyList(),
            shareTexts = emptyMap(),
            selfMade = false,
            platform = if (kind == ArtKind.Artwork) sense?.platform.orEmpty() else "",
            price = if (kind == ArtKind.Artwork) (sense?.price?.toString() ?: "") else "",
            date = sense?.receivedAt ?: gDate ?: Dates.now(),
            guessedDate = gDate,
            dateTouched = sense?.receivedAt != null,
            tagStr = "",
            note = "",
            pendingLinks = emptyList(),
        )
    }

    // 按每组首张图 URI 记住各自表单草稿：退回第 1 步调整分组再回来时，已填资料尽量不丢
    var draftsByKey by remember(items) { mutableStateOf<Map<String, WorkDraft>>(emptyMap()) }
    var activeWorkIdx by remember(items) { mutableIntStateOf(0) }

    val safeGrouping = remember(ordered.size, grouping) {
        if (ordered.isEmpty()) null
        else if (grouping.size == ordered.size) grouping
        else ImportGrouping(
            ordered.size,
            grouping.cuts.filter { it in 0 until ordered.size }.toSet() + 0,
        )
    }
    val workGroups = remember(ordered, safeGrouping) {
        if (ordered.isEmpty() || safeGrouping == null) emptyList()
        else safeGrouping.groups(ordered)
    }
    val workKeys = remember(workGroups) {
        workGroups.map { grp -> grp.first().uri.toString() }
    }

    // 同步确保每个分组都有对应的 WorkDraft
    LaunchedEffect(workKeys) {
        if (workGroups.isEmpty()) return@LaunchedEffect
        val next = LinkedHashMap<String, WorkDraft>()
        workGroups.forEachIndexed { idx, grp ->
            val key = grp.first().uri.toString()
            next[key] = draftsByKey[key] ?: newWorkDraft(grp, idx)
        }
        draftsByKey = next
        if (activeWorkIdx >= workGroups.size) activeWorkIdx = (workGroups.size - 1).coerceAtLeast(0)
    }

    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var showArtistPicker by remember { mutableStateOf(false) }
    var showTagPicker by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showLinkPicker by remember { mutableStateOf(false) }

    val artistPool0 = remember(arts, artists) { artistPool(arts, artists) }
    val tagPool0 = remember(arts, tags) { tagPool(arts, tags) }
    var dupConflicts by remember {
        mutableStateOf<Pair<List<Pair<List<MediaItem>, Pair<ImportForm, List<Triple<String, String, String>>>>>, List<DupHit>>?>(null)
    }

    fun removeMedia(item: MediaItem) {
        val pos = ordered.indexOf(item)
        if (pos < 0) return
        val nextList = ordered.toMutableList().apply { removeAt(pos) }
        previewItem = null
        if (nextList.isEmpty()) {
            onBack(emptyList())
            return
        }
        // 更新切分点：移除 pos 后，后续切分点下标前移 1；若移除了某组首张且该组还有剩余图，让剩余首张接替成为组起点
        val oldCuts = safeGrouping?.cuts ?: setOf(0)
        val newCuts = mutableSetOf(0)
        oldCuts.forEach { c ->
            when {
                c < pos -> newCuts += c
                c == pos -> if (pos < nextList.size) newCuts += pos
                else -> newCuts += (c - 1)
            }
        }
        ordered = nextList
        grouping = ImportGrouping(nextList.size, newCuts)
        if (nextList.size == 1) step = 1
    }

    fun moveMedia(from: Int, to: Int) {
        if (from == to || from !in ordered.indices || to !in ordered.indices) return
        ordered = ordered.toMutableList().apply { add(to, removeAt(from)) }
    }

    val hideReceiptPrices = LocalHidePrices.current

    fun runImportAll(
        prepared: List<Pair<List<MediaItem>, Pair<ImportForm, List<Triple<String, String, String>>>>>,
        ignoreKnown: Boolean,
        deleteHits: List<DupHit>? = null,
    ) {
        val r0 = root ?: return
        busy = true
        err = null
        scope.launch {
            val receipt = withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                val known = if (ignoreKnown) emptySet()
                else arts.flatMap { a -> a.versions.map { it.blob } }.toSet()
                val saved = importPerWorkForms(
                    ctx = ctx,
                    root = r0,
                    entries = prepared.map { it.first to it.second.first },
                    artists = artists,
                    tags = tags,
                    knownBlobs = known,
                    tax = tax,
                )
                // 逐件写回双向关联（原稿与手选关联）
                val res = saved.result
                if (saved.createdByIndex.isNotEmpty()) {
                    val hasAnyLink = sourceArt != null || saved.createdByIndex.keys.any { prepared[it].second.second.isNotEmpty() }
                    if (hasAnyLink) {
                        runCatching {
                            OperationJournal.run(r0, "link", "建档双向关联") {
                                var okCount = 0
                                saved.createdByIndex.forEach { (index, createdId) ->
                                    val (form, links) = prepared[index].second
                                    val selfRoleLabel = if (form.kind == ArtKind.NonArt) {
                                        folders.byId(form.folderId)?.name?.takeIf { it.isNotBlank() } ?: "制品"
                                    } else ""
                                    if (sourceArt != null) {
                                        if (ArtworkCommands.addLinks(r0, sourceArt.id, listOf(ArtLink(createdId, selfRoleLabel)), tax)) {
                                            okCount++
                                        }
                                    }
                                    links.forEach { (targetId, _, labelForSelf) ->
                                        if (ArtworkCommands.addLinks(r0, targetId, listOf(ArtLink(createdId, labelForSelf)), tax)) {
                                            okCount++
                                        }
                                    }
                                }
                                okCount > 0
                            }
                        }
                    }
                }
                val checked = res.cleanReplacedVersions(r0, deleteHits.orEmpty().flatMap { it.matches }, tax)
                ImportReceipt.load(r0, checked, saved.entered, artists)
            }
            val r = receipt.result
            busy = false
            if (r.done > 0) {
                val hint = if (receipt.warning || r.failed > 0 || receipt.lines.any { it.shares.isNotEmpty() })
                    "\n在「整理这批」查看入库明细" else ""
                toast(ctx, receipt.summary(hideReceiptPrices) + hint)
                onSaved(receipt)
            } else if (r.skipped > 0 && r.failed == 0) {
                toast(ctx, "这 ${r.skipped} 张都已经在库里了")
            } else {
                err = "没有成功导入：${r.firstError ?: "未知原因"}"
            }
        }
    }

    fun buildImportEntries(): List<Pair<List<MediaItem>, Pair<ImportForm, List<Triple<String, String, String>>>>> {
        return workGroups.mapIndexed { idx, grp ->
            val key = grp.first().uri.toString()
            val d = draftsByKey[key] ?: newWorkDraft(grp, idx)
            val isArt = d.kind == ArtKind.Artwork
            val chosenFolder = if (isArt) d.folderId else d.nonArtFolderId
            val priceVal = d.price.trim().toLongOrNull()
            val curShareMap = if (isArt && !d.selfMade && d.artistList.size >= 2) {
                d.artistList.mapNotNull { nm -> d.shareTexts[nm]?.trim()?.toLongOrNull()?.let { nm to it } }.toMap()
            } else emptyMap()
            val form = ImportForm(
                worldId = d.worldId,
                folderId = chosenFolder,
                roleIds = d.roleIds,
                title = d.title,
                artist = if (!d.selfMade) d.artistList.firstOrNull().orEmpty() else "",
                artists = if (!d.selfMade) d.artistList else emptyList(),
                artistPrices = curShareMap,
                selfMade = d.selfMade,
                platform = if (isArt) d.platform else "",
                note = d.note,
                priceTotal = if (isArt) priceVal else null,
                receivedAt = d.date.trim().ifBlank { Dates.now() },
                dateGuessed = !d.dateTouched,
                tags = tagList(d.tagStr).distinct(),
                kind = d.kind,
                links = buildList {
                    sourceArt?.let { src ->
                        add(ArtLink(src.id, if (src.kind == ArtKind.Artwork) "原图" else ""))
                    }
                    d.pendingLinks.forEach { (tid, lblForTarget, _) ->
                        add(ArtLink(tid, lblForTarget))
                    }
                }.associateBy { it.targetId }.values.toList(),
            )
            grp to (form to d.pendingLinks)
        }
    }

    fun saveAll() {
        if (busy || root == null || workGroups.isEmpty()) return
        val prepared = buildImportEntries()
        busy = true
        err = null
        scope.launch {
            val hits = withContext(Dispatchers.IO) {
                findDuplicateConflicts(ctx, ordered, arts)
            }
            if (hits.isNotEmpty()) {
                busy = false
                dupConflicts = prepared to hits
            } else {
                runImportAll(prepared, ignoreKnown = false)
            }
        }
    }

    BackHandler(enabled = true) {
        if (busy) return@BackHandler
        if (step == 1 && n > 1) {
            step = 0
        } else {
            onBack(ordered)
        }
    }

    if (step == 0 && n > 1 && safeGrouping != null) {
        // ════════════════════════════════════════════════════════════════════
        // 第 1 步：选图分组 + 三条横杠长按拖拽排序
        // ════════════════════════════════════════════════════════════════════
        val suggestion = remember(ordered) {
            suggestGrouping(ordered.map { FrameHint(it.name, it.w, it.h) })
        }
        val listState = rememberLazyListState()
        val uriOrder = remember(ordered) { ordered.map { it.uri.toString() } }
        val reorderState = rememberListReorderState(listState, uriOrder) { nextUris ->
            val byUri = ordered.associateBy { it.uri.toString() }
            val reordered = nextUris.mapNotNull { byUri[it] }
            if (reordered.size == ordered.size) ordered = reordered
        }
        val numbers = remember(safeGrouping) {
            var idx = -1
            List(ordered.size) { pos ->
                if (pos in safeGrouping.cuts) idx++
                idx
            }
        }

        Box(Modifier.fillMaxSize().background(Ink)) {
            Column(Modifier.fillMaxSize()) {
                // 顶栏（去掉冗余静态说明小字，标题一行清爽呈现）
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundIconButton(GI.Back, onClick = { onBack(ordered) }, background = Color.Transparent)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "分组与排序",
                        style = T.titleSm,
                        color = Paper,
                        modifier = Modifier.weight(1f),
                    )
                    if (suggestion != null) {
                        StudioChoice("按文件名试分", safeGrouping == suggestion) { grouping = suggestion }
                    }
                }

                // 快捷分组条：每张一件 / 一件多版 / 自定分组（点了拆分或并入自动高亮自定分组）
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    val isCustom = safeGrouping.works in 2 until n
                    StudioChoice("每张一件", safeGrouping.works == n, Modifier.weight(1f)) {
                        grouping = ImportGrouping.separate(n)
                    }
                    StudioChoice("一件多版", safeGrouping.works == 1, Modifier.weight(1f)) {
                        grouping = ImportGrouping.together(n)
                    }
                    if (n > 2) {
                        StudioChoice("自定分组", isCustom, Modifier.weight(1f)) {
                            if (!isCustom) {
                                grouping = suggestion ?: ImportGrouping.separate(n).toggle(1)
                            }
                        }
                    }
                }

                HairLine(color = OutlineSoft)

                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    itemsIndexed(ordered, key = { _, media -> media.uri.toString() }) { index, media ->
                        ReorderableItem(reorderState, key = media.uri.toString()) { isDragging ->
                            val first = index in safeGrouping.cuts
                            val work = numbers[index]
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (isDragging) Modifier
                                            .shadow(8.dp, RoundedCornerShape(12.dp))
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(CardBg)
                                            .padding(horizontal = 6.dp)
                                        else Modifier
                                    ),
                            ) {
                                if (first && !isDragging) {
                                    val count = safeGrouping.boundaries[work + 1] - index
                                    Row(
                                        Modifier.fillMaxWidth().padding(top = if (index == 0) 2.dp else 10.dp, bottom = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            "第 ${work + 1} 件",
                                            style = T.titleSm,
                                            color = Paper,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text("$count 版", style = T.label, color = Muted)
                                    }
                                }
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(ctx).data(media.uri).size(240).build(),
                                        contentDescription = media.name,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .size(56.dp, 74.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(CardBg)
                                            .border(1.dp, OutlineSoft, RoundedCornerShape(8.dp))
                                            .clickable { previewItem = media },
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            media.name.ifBlank { "图片 ${index + 1}" },
                                            color = Paper,
                                            style = T.bodySm,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            if (first) "主图" else "版本 ${index - safeGrouping.boundaries[work] + 1}",
                                            style = T.micro,
                                            color = if (first) Accent else Muted,
                                        )
                                    }
                                    if (index != 0) {
                                        StudioChoice(if (first) "并入上件" else "从此拆分", false) {
                                            grouping = safeGrouping.toggle(index)
                                        }
                                    }
                                    // 三条横杠拖拽把手（长按拖拽调序）
                                    DragHandleIcon(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .longPressDraggableHandle(),
                                        tint = if (isDragging) Accent else Muted,
                                    )
                                }
                                if (index + 1 in safeGrouping.cuts && !isDragging) {
                                    HairLine(color = OutlineSoft)
                                }
                            }
                        }
                    }
                }

                // 底部下一步按钮
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Ink.copy(alpha = 0.95f), Ink)))
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    PrimaryButton(
                        text = "下一步 · 填写 ${safeGrouping.works} 件资料",
                        onClick = {
                            activeWorkIdx = 0
                            step = 1
                        },
                    )
                }
            }
        }
    } else if (workGroups.isNotEmpty()) {
        // ════════════════════════════════════════════════════════════════════
        // 第 2 步：逐件填写全量表单（每件独立，支持一键「沿用上一件资料」）
        // ════════════════════════════════════════════════════════════════════
        val safeIdx = activeWorkIdx.coerceIn(0, workGroups.lastIndex)
        val curGroup = workGroups[safeIdx]
        val curKey = curGroup.first().uri.toString()
        val cur = draftsByKey[curKey] ?: newWorkDraft(curGroup, safeIdx)
        val isArtwork = cur.kind == ArtKind.Artwork

        data class SenseCaptureUndo(val workKey: String, val previous: WorkDraft, val filled: List<String>)
        var senseUndo by remember(items) { mutableStateOf<SenseCaptureUndo?>(null) }

        val workLabel = if (workGroups.size == 1) {
            cur.title.ifBlank { "收图建档" }
        } else {
            cur.title.ifBlank { "建档第 ${safeIdx + 1} 件" }
        }
        val senseTarget = remember(curKey, workLabel) { SenseTarget.CaptureDraft(curKey, workLabel) }

        LaunchedEffect(step, curKey, workLabel) {
            if (step == 1) {
                SenseHandoff.uiContext = SenseUiContext.Capture(curKey, workLabel)
            }
        }
        androidx.compose.runtime.DisposableEffect(Unit) {
            onDispose {
                if (SenseHandoff.uiContext is SenseUiContext.Capture) {
                    SenseHandoff.uiContext = SenseUiContext.None
                }
                SenseHandoff.clearTarget { it is SenseTarget.CaptureDraft }
            }
        }

        val incomingFill = SenseHandoff.formFillEvent
        LaunchedEffect(incomingFill?.seq, workGroups) {
            val ev = incomingFill ?: return@LaunchedEffect
            val target = ev.target as? SenseTarget.CaptureDraft ?: return@LaunchedEffect
            SenseHandoff.consumeFormFill(ev.seq)
            val targetIdx = workGroups.indexOfFirst { it.first().uri.toString() == target.workKey }
                .takeIf { it >= 0 } ?: safeIdx
            val tGroup = workGroups[targetIdx]
            val tKey = tGroup.first().uri.toString()
            val prev = draftsByKey[tKey] ?: newWorkDraft(tGroup, targetIdx)
            val tIsArtwork = prev.kind == ArtKind.Artwork
            val d = ev.draft
            val filled = d.filledFieldLabels(tIsArtwork)
            if (filled.isEmpty()) {
                toast(ctx, "识别到的内容没有可填入本件的字段")
                return@LaunchedEffect
            }
            senseUndo = SenseCaptureUndo(tKey, prev, filled)
            val senseArtist = d.artist?.trim()?.takeIf { it.isNotEmpty() }
            val merged = prev.copy(
                title = d.title?.takeIf { it.isNotBlank() } ?: prev.title,
                artistList = if (senseArtist != null) listOf(senseArtist) else prev.artistList,
                shareTexts = if (senseArtist != null) emptyMap() else prev.shareTexts,
                selfMade = if (senseArtist != null) false else prev.selfMade,
                platform = if (tIsArtwork) (d.platform?.takeIf { it.isNotBlank() } ?: prev.platform) else prev.platform,
                price = if (tIsArtwork) (d.price?.toString() ?: prev.price) else prev.price,
                date = d.receivedAt?.takeIf { it.isNotBlank() } ?: prev.date,
                dateTouched = if (!d.receivedAt.isNullOrBlank()) true else prev.dateTouched,
            )
            draftsByKey = draftsByKey + (tKey to merged)
            activeWorkIdx = targetIdx
            err = null
        }
        val formScroll = rememberScrollState(0)

        LaunchedEffect(safeIdx) { formScroll.scrollTo(0) }

        fun updateCurrent(transform: (WorkDraft) -> WorkDraft) {
            draftsByKey = draftsByKey + (curKey to transform(cur))
        }

        fun copyCommonFromPrevious() {
            if (safeIdx <= 0) return
            val prevKey = workGroups[safeIdx - 1].first().uri.toString()
            val prev = draftsByKey[prevKey] ?: return
            updateCurrent {
                it.copy(
                    kind = prev.kind,
                    worldId = prev.worldId,
                    folderId = prev.folderId,
                    nonArtFolderId = prev.nonArtFolderId,
                    roleIds = prev.roleIds,
                    artistList = prev.artistList,
                    // 沿用画师名单时，只保留本件已填给相同画师的金额。
                    shareTexts = it.shareTexts.filterKeys { name -> name in prev.artistList },
                    selfMade = prev.selfMade,
                    platform = prev.platform,
                    tagStr = prev.tagStr,
                )
            }
            toast(ctx, "已沿用第 ${safeIdx} 件的画师、角色、标签与分类")
        }

        Box(Modifier.fillMaxSize().background(Ink)) {
            Column(Modifier.fillMaxSize().imePadding()) {
                // ── 顶栏 ──
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundIconButton(
                        if (n > 1) GI.Back else GI.Close,
                        onClick = {
                            if (busy) return@RoundIconButton
                            if (n > 1) step = 0 else onBack(ordered)
                        },
                        background = Color.Transparent,
                    )
                    Spacer(Modifier.width(4.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (workGroups.size == 1) "收图 · ${curGroup.size} 张"
                            else "第 ${safeIdx + 1} / ${workGroups.size} 件 · ${curGroup.size} 版",
                            style = T.titleSm,
                            color = Paper,
                        )
                        Text(
                            if (workGroups.size == 1) "填写完成后保存入库"
                            else "每件资料独立填写，互不覆盖",
                            style = T.micro,
                            color = Muted,
                        )
                    }
                    if (root != null) {
                        SenseFormActionButton(
                            target = senseTarget,
                            compact = safeIdx > 0,
                        )
                    }
                    if (safeIdx > 0) {
                        Spacer(Modifier.width(6.dp))
                        StudioChoice("沿用上件", false) { copyCommonFromPrevious() }
                    }
                }

                senseUndo?.takeIf { it.workKey == curKey }?.let { u ->
                    SenseFillUndoBanner(
                        filledFields = u.filled,
                        onUndo = {
                            draftsByKey = draftsByKey + (u.workKey to u.previous)
                            senseUndo = null
                        },
                        onDismiss = { senseUndo = null },
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }

                // ── 多件切换条：单行翻件 + 下拉直达，避免十余件时出现超长横滑胶囊条 ──
                if (workGroups.size > 1) {
                    val curKey = curGroup.first().uri.toString()
                    val curTitle = draftsByKey[curKey]?.title?.trim().orEmpty()
                    val curLabel = buildString {
                        append("第 ${safeIdx + 1} / ${workGroups.size} 件")
                        if (curTitle.isNotEmpty()) append(" · $curTitle")
                        else if (curGroup.size > 1) append(" · ${curGroup.size} 版")
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .clickable(enabled = safeIdx > 0) { activeWorkIdx = safeIdx - 1 },
                            contentAlignment = Alignment.Center,
                        ) {
                            GIcon(
                                GI.ChevronRight,
                                if (safeIdx > 0) Paper else Muted.copy(alpha = 0.35f),
                                size = 18.dp,
                                modifier = Modifier.graphicsLayer { rotationZ = 180f },
                            )
                        }
                        RoleSelector(
                            title = curLabel,
                            modifier = Modifier.weight(1f),
                            active = true,
                            width = 256.dp,
                        ) {
                            workGroups.mapIndexed { idx, grp ->
                                val k = grp.first().uri.toString()
                                val t = draftsByKey[k]?.title?.trim().orEmpty()
                                val itemLabel = if (t.isNotEmpty()) "第 ${idx + 1} 件 · $t" else "第 ${idx + 1} 件"
                                RoleOption(
                                    title = itemLabel,
                                    selected = idx == safeIdx,
                                    detail = "${grp.size} 张",
                                ) { activeWorkIdx = idx }
                            }
                        }
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .clickable(enabled = safeIdx < workGroups.lastIndex) { activeWorkIdx = safeIdx + 1 },
                            contentAlignment = Alignment.Center,
                        ) {
                            GIcon(
                                GI.ChevronRight,
                                if (safeIdx < workGroups.lastIndex) Paper else Muted.copy(alpha = 0.35f),
                                size = 18.dp,
                            )
                        }
                    }
                }

                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(formScroll)
                        .padding(horizontal = 20.dp),
                ) {
                    // 当前件的图片缩略图条（点击可预览/移出/调序）
                    val thumbnails = rememberLazyListState()
                    LazyRow(
                        state = thumbnails,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.padding(top = 6.dp, bottom = 6.dp).scrollHint(thumbnails),
                    ) {
                        itemsIndexed(curGroup, key = { _, m -> m.uri.toString() }) { idx, m ->
                            Box(
                                Modifier
                                    .size(width = 64.dp, height = 84.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CardBg)
                                    .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
                                    .clickable(enabled = !busy) { previewItem = m },
                            ) {
                                AsyncImage(
                                    model = ImageRequest.Builder(ctx).data(m.uri).size(260).build(),
                                    contentDescription = m.name,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (curGroup.size > 1) {
                                    Text(
                                        if (idx == 0) "主图" else "版${idx + 1}",
                                        style = T.micro,
                                        color = if (idx == 0) OnAccent else Paper,
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .background(
                                                if (idx == 0) Accent else Ink.copy(alpha = 0.88f),
                                                RoundedCornerShape(topEnd = 6.dp),
                                            )
                                            .padding(horizontal = 5.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (draft != null && safeIdx == 0) {
                        Spacer(Modifier.height(Space.xs))
                        Text(
                            buildString {
                                append("已读入 ${draft.hitCount} 项")
                                if (draft.missing.isNotEmpty()) {
                                    append("，没认出：${draft.missing.joinToString("、")}")
                                }
                                append("。核对一下再保存。")
                            },
                            style = T.micro,
                            color = Accent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(AccentC)
                                .padding(horizontal = 13.dp, vertical = 9.dp),
                        )
                    }

                    if (allowKindSwitch) {
                        Label("类型")
                        AppSpringSegmentBar(
                            listOf("稿件", "副库"),
                            if (isArtwork) 0 else 1,
                            onSelect = { selIdx ->
                                updateCurrent { it.copy(kind = if (selIdx == 0) ArtKind.Artwork else ArtKind.NonArt) }
                            },
                        )
                    }

                    if (sourceArt != null) {
                        Spacer(Modifier.height(Space.s))
                        val srcTitle = sourceArt.title.ifBlank { "未命名" }
                        Text(
                            "将自动关联到：$srcTitle",
                            style = T.micro,
                            color = Accent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(AccentC)
                                .padding(horizontal = 13.dp, vertical = 10.dp),
                        )
                    }

                    Label("标题")
                    Field(cur.title, { v -> updateCurrent { it.copy(title = v) } }, "留空则显示为「未命名」")

                    val artistSummary = when {
                        cur.selfMade -> "自制"
                        cur.artistList.isEmpty() -> ""
                        else -> cur.artistList.joinToString(" / ")
                    }
                    if (isArtwork) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column(Modifier.weight(1f)) {
                                Label(if (cur.artistList.size >= 2 && !cur.selfMade) "画师（合作 ${cur.artistList.size} 人）" else "画师")
                                ArtistField(artistSummary, "选填（可多选合作）") { showArtistPicker = true }
                            }
                            Column(Modifier.weight(1f)) {
                                Label("平台")
                                Field(cur.platform, { v -> updateCurrent { it.copy(platform = v) } }, "米画师 / 微博…")
                            }
                        }
                    } else {
                        Label(if (cur.artistList.size >= 2 && !cur.selfMade) "画师（选填 · 合作 ${cur.artistList.size} 人）" else "画师（选填）")
                        ArtistField(artistSummary, "留空则详情页自动隐藏") { showArtistPicker = true }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            Label(if (isArtwork) "价格 ¥" else "副库分类")
                            if (isArtwork) {
                                Field(cur.price, { v -> updateCurrent { it.copy(price = v.filter(Char::isDigit)) } }, "选填", KeyboardType.Number)
                            } else {
                                NonArtCategory(nonArtFolders, cur.nonArtFolderId) { fid ->
                                    updateCurrent { it.copy(nonArtFolderId = fid) }
                                }
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Label("收稿时间")
                            DateField(cur.date) { showDatePicker = true }
                            if (cur.guessedDate != null && !cur.dateTouched) {
                                Spacer(Modifier.height(5.dp))
                                GuessDateHint("来自文件时间") { updateCurrent { it.copy(dateTouched = true) } }
                            }
                        }
                    }

                    if (isArtwork && !cur.selfMade && cur.artistList.size >= 2) {
                        ArtistSharesCard(
                            artists = cur.artistList,
                            shareTexts = cur.shareTexts,
                            totalPriceText = cur.price,
                            onShareChange = { name, digits ->
                                val next = if (digits.isEmpty()) cur.shareTexts - name else cur.shareTexts + (name to digits)
                                val filled = cur.artistList.mapNotNull { nm -> next[nm]?.toLongOrNull() }
                                updateCurrent {
                                    it.copy(
                                        shareTexts = next,
                                        price = if (filled.size == it.artistList.size && it.price.isBlank()) filled.sum().toString() else it.price,
                                    )
                                }
                            },
                            onSplitEvenly = {
                                val t = cur.price.trim().toLongOrNull() ?: return@ArtistSharesCard
                                updateCurrent { it.copy(shareTexts = splitMoneyEvenly(t, it.artistList).mapValues { e -> e.value.toString() }) }
                            },
                            onSyncTotalFromSum = { sum -> updateCurrent { it.copy(price = sum.toString()) } },
                        )
                    }

                    FormClassification(
                        tax,
                        cur.worldId,
                        { wid -> updateCurrent { it.copy(worldId = wid) } },
                        folders,
                        cur.folderId,
                        { fid -> updateCurrent { it.copy(folderId = fid) } },
                        isArtwork,
                    )
                    FormRolesAndTags(
                        tax,
                        cur.roleIds,
                        { rids -> updateCurrent { it.copy(roleIds = rids) } },
                        tagList(cur.tagStr),
                    ) { showTagPicker = true }

                    Label("备注")
                    Field(
                        cur.note,
                        { v -> updateCurrent { it.copy(note = v) } },
                        "记点什么，关键词搜得到（最多 500 字）",
                        multiline = true,
                        maxLength = 500,
                    )

                    Spacer(Modifier.height(Space.l))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(CardBg)
                            .border(1.dp, Outline, RoundedCornerShape(12.dp))
                            .clickable(enabled = !busy) { showLinkPicker = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("关联设定图 / 条目", style = T.bodySm, color = Paper)
                            Text(
                                if (cur.pendingLinks.isEmpty()) "顺手关联设定图、公式立绘或制品（保存时自动写入）"
                                else "已待关联 ${cur.pendingLinks.size} 项，点击继续添加",
                                style = T.micro,
                                color = if (cur.pendingLinks.isEmpty()) Muted else Accent,
                            )
                        }
                        if (cur.pendingLinks.isNotEmpty()) {
                            Text(
                                "清空",
                                style = T.micro,
                                color = Muted,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(CHigh)
                                    .clickable { updateCurrent { it.copy(pendingLinks = emptyList()) } }
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("＋关联 ›", style = T.label, color = Accent)
                    }

                    err?.let {
                        Spacer(Modifier.height(Space.m))
                        Text(
                            it,
                            style = T.label,
                            color = Warn,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(WarnC)
                                .padding(13.dp),
                        )
                    }
                    Spacer(Modifier.height(28.dp))
                }

                // ── 底部动作栏 ──
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Ink.copy(alpha = 0.95f), Ink)))
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    if (root == null) {
                        Text(
                            "当前是演示库，不能写入。先在「我的」里选一个库目录。",
                            style = T.label,
                            color = Warn,
                        )
                    } else if (workGroups.size > 1 && safeIdx < workGroups.lastIndex) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StudioChoice("直接保存全部", false, Modifier.height(48.dp)) { saveAll() }
                            PrimaryButton(
                                text = "下一件（${safeIdx + 2}/${workGroups.size}）",
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                                onClick = { activeWorkIdx = safeIdx + 1 },
                            )
                        }
                    } else {
                        PrimaryButton(
                            text = when {
                                workGroups.size > 1 -> "保存全部 ${workGroups.size} 件（共 $n 张）"
                                !isArtwork -> "存入副库"
                                curGroup.size > 1 -> "保存稿件 · ${curGroup.size} 版"
                                else -> "保存稿件"
                            },
                            enabled = !busy,
                            loading = busy,
                            onClick = { saveAll() },
                        )
                    }
                }
            }

            MultiArtistPickerDialog(
                pool = artistPool0,
                artists = artists,
                current = if (cur.selfMade) emptyList() else cur.artistList,
                onDismiss = { showArtistPicker = false },
                onConfirm = { pickedArtists ->
                    updateCurrent {
                        it.copy(
                            artistList = pickedArtists,
                            shareTexts = it.shareTexts.filterKeys { k -> k in pickedArtists },
                            selfMade = false,
                        )
                    }
                    showArtistPicker = false
                },
                onSelfMade = {
                    updateCurrent { it.copy(artistList = emptyList(), shareTexts = emptyMap(), selfMade = true) }
                    showArtistPicker = false
                },
                visible = showArtistPicker,
            )

            TagPicker(
                pool = tagPool0,
                tags = tags,
                current = tagList(cur.tagStr),
                tax = tax,
                activeRoleIds = cur.roleIds.toSet(),
                autoFoldIrrelevantRoles = prefs.autoFoldRoleTagGroups,
                onDismiss = { showTagPicker = false },
                onConfirm = {
                    updateCurrent { d -> d.copy(tagStr = it.joinToString(" ")) }
                    showTagPicker = false
                },
                visible = showTagPicker,
            )

            if (showDatePicker) {
                DateTimeDialog(
                    initial = cur.date,
                    onDismiss = { showDatePicker = false },
                    onConfirm = {
                        updateCurrent { d -> d.copy(date = it, dateTouched = true) }
                        showDatePicker = false
                    },
                )
            }

            if (showLinkPicker) {
                val draftArtistIds = if (cur.selfMade) emptyList()
                else cur.artistList.mapNotNull { artists.byName(it)?.id }.distinct()
                val draftArt = Art(
                    id = "__capture_draft__",
                    title = cur.title.ifBlank { "新建条目" },
                    kind = cur.kind,
                    roleIds = cur.roleIds,
                    artistId = draftArtistIds.firstOrNull(),
                    artistIds = draftArtistIds,
                    selfMade = cur.selfMade,
                    receivedAt = cur.date.trim().ifBlank { Dates.now() },
                    priceTotal = null,
                    platform = "",
                    versions = emptyList(),
                )
                ArtLinkPicker(
                    sourceArts = listOf(draftArt),
                    allArts = arts,
                    lib = lib,
                    tax = tax,
                    names = names,
                    tags = tags,
                    folders = folders,
                    prefs = prefs,
                    onClose = { showLinkPicker = false },
                    onConfirm = { targetIds, labelForTargets, labelForSources ->
                        showLinkPicker = false
                        val merged = LinkedHashMap<String, Triple<String, String, String>>()
                        cur.pendingLinks.forEach { t -> merged[t.first] = t }
                        targetIds.forEach { tid -> merged[tid] = Triple(tid, labelForTargets, labelForSources) }
                        updateCurrent { d -> d.copy(pendingLinks = merged.values.toList()) }
                    },
                )
                BackHandler { showLinkPicker = false }
            }
        }
    }

    // ── 预览弹窗（两步共用，支持置顶 / 前移 / 后移 / 移出本次选图）──
    previewItem?.let { item ->
        val position = ordered.indexOf(item)
        if (position >= 0) {
            AlertDialog(
                onDismissRequest = { previewItem = null },
                containerColor = CardBg,
                title = {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("第 ${position + 1} / $n 张", color = Paper, modifier = Modifier.weight(1f))
                        Text(
                            "移出",
                            style = T.label,
                            color = Warn,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(WarnC)
                                .clickable { removeMedia(item) }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        AsyncImage(
                            model = item.uri,
                            contentDescription = "图片预览",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Ink),
                        )
                        if (n > 1) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (position > 0) {
                                    ChipPill("置顶") { moveMedia(position, 0) }
                                    ChipPill("前移") { moveMedia(position, position - 1) }
                                }
                                if (position in 0 until n - 1) {
                                    ChipPill("后移") { moveMedia(position, position + 1) }
                                }
                            }
                        }
                    }
                },
                confirmButton = { ChipPill("完成", selected = true) { previewItem = null } },
            )
        }
    }

    dupConflicts?.let { (prepared, hits) ->
        DuplicateConflictDialog(
            hits = hits,
            lib = lib,
            folders = folders,
            onOpenArt = { artId ->
                dupConflicts = null
                onOpenExistingArt(artId)
            },
            onForceImport = {
                dupConflicts = null
                runImportAll(prepared, ignoreKnown = true)
            },
            onDeleteAndImport = {
                dupConflicts = null
                runImportAll(prepared, ignoreKnown = true, deleteHits = hits)
            },
            onCancel = { dupConflicts = null },
        )
    }
}

/** 三条横杠拖拽把手（≡） */
@Composable
private fun DragHandleIcon(modifier: Modifier = Modifier, tint: Color = Muted) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(18.dp)) {
            val sw = 2.dp.toPx()
            val x1 = size.width * 0.16f
            val x2 = size.width * 0.84f
            listOf(0.28f, 0.50f, 0.72f).forEach { f ->
                val y = size.height * f
                drawLine(tint, Offset(x1, y), Offset(x2, y), strokeWidth = sw, cap = StrokeCap.Round)
            }
        }
    }
}

/** 日期字段：点开日历 + 时钟，不做手输 */
@Composable
internal fun DateField(value: String, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CardBg)
            .border(1.dp, Outline, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(Dates.display(value), style = T.bodySm, color = Paper, maxLines = 1)
    }
}

/** 多行输入框的高度区间：最少 3 行（60dp）、最多 6 行（136dp）—— 超过 6 行就在框内滚。 */
private val MultilineMinH = 60.dp
private val MultilineMaxH = 136.dp

@Composable
internal fun Field(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    kb: KeyboardType = KeyboardType.Text,
    multiline: Boolean = false,
    maxLength: Int = Int.MAX_VALUE,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val showCount = multiline && maxLength != Int.MAX_VALUE
    var warnedAt by remember { mutableLongStateOf(0L) }

    Box(
        modifier
            .fillMaxWidth()
            .then(
                if (multiline) Modifier.heightIn(min = MultilineMinH, max = MultilineMaxH)
                else Modifier.heightIn(min = 44.dp)
            )
            .clip(RoundedCornerShape(12.dp))
            .background(CardBg)
            .border(1.dp, Outline, RoundedCornerShape(12.dp))
            .padding(
                start = 13.dp,
                end = 13.dp,
                top = if (multiline) 11.dp else 10.dp,
                bottom = if (multiline) 8.dp else 10.dp,
            ),
        contentAlignment = if (multiline) Alignment.TopStart else Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            Text(hint, style = T.bodySm, color = Muted, maxLines = if (multiline) 2 else 1)
        }
        BasicTextField(
            value = value,
            onValueChange = {
                if (it.length <= maxLength) {
                    onChange(it)
                } else {
                    val now = System.currentTimeMillis()
                    if (now - warnedAt > 1200) {
                        warnedAt = now
                        toast(ctx, "文本过长，粘贴失败（最多 $maxLength 字）")
                    }
                }
            },
            singleLine = !multiline,
            maxLines = if (multiline) 6 else 1,
            textStyle = T.bodySm.copy(color = Paper),
            cursorBrush = SolidColor(Accent),
            keyboardOptions = KeyboardOptions(keyboardType = kb),
            modifier = Modifier
                .fillMaxWidth()
                .then(if (showCount) Modifier.padding(bottom = 12.dp) else Modifier),
        )
        if (showCount) {
            Text(
                "${value.length} / $maxLength",
                style = T.micro,
                color = if (value.length >= maxLength) Accent else Muted,
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

/** 表单里的强调按钮（分类管理等次要动作） */
@Composable
internal fun GhostButton(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = T.label,
        color = Accent,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(AccentC)
            .border(1.dp, AccentC2, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}
