package com.yejing.artvault

import com.yejing.artvault.ui.component.scrollHint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GuessDateHint
import com.yejing.artvault.ui.component.DateTimeDialog
import com.yejing.artvault.ui.component.Label
import com.yejing.artvault.ui.component.PrimaryButton
import com.yejing.artvault.ui.component.RoundIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

@Composable
internal fun CaptureScreen(
    items: List<MediaItem>,
    root: File?,
    lib: Library,
    tax: Taxonomy,
    /** 只为取「已有的画师 / 标签」做候选，不会被这里改写 */
    arts: List<Art>,
    /** 保存时把表单里的画师 / 标签名换成 id（没有就建实体） */
    artists: ArtistBook,
    tags: TagBook,
    folders: FolderBook,
    names: VaultNames,
    prefs: Prefs,
    /**
     * 屏幕取字的结果（来自无障碍服务）。非空时预填标题 / 画师 / 价格 / 日期 / 平台。
     *
     * **只预填，不自动保存**：截图里认错一位金额比手动输入更糟。
     * 认得准不准由用户在表单里核对，落库仍然只走 [importMedia] 这一条路。
     */
    draft: SenseDraft? = null,
    kind: ArtKind = ArtKind.Artwork,
    sourceArt: Art? = null,
    allowKindSwitch: Boolean = true,
    onOpenExistingArt: (artId: String) -> Unit = {},
    onBack: () -> Unit,
    onSaved: (ImportReceipt) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val formScroll = rememberScrollState()

    var curKind by remember(kind) { mutableStateOf(kind) }
    val isArtwork = curKind == ArtKind.Artwork

    val nonArtFolders = remember(folders.all) {
        folders.nonArtFolders.ifEmpty {
            folders.ensureSystem()
            folders.nonArtFolders
        }
    }

    var worldId by remember {
        mutableStateOf(
            sourceArt?.worldId ?: if (tax.worlds.size == 1) tax.worlds.first().id else null
        )
    }
    /** 普通稿归档文件夹，与世界观无关 */
    var folderId by remember { mutableStateOf<String?>(null) }
    /** 非稿件二级分类（制品 / 捏人 / 表格 / 自定义），默认落在「制品」 */
    var nonArtFolderId by remember(nonArtFolders) {
        mutableStateOf(
            folders.defaultNonArtFolder(SYS_NON_ART_DERIVED)?.id ?: nonArtFolders.firstOrNull()?.id
        )
    }
    var roleIds by remember { mutableStateOf(sourceArt?.roleIds ?: emptyList()) }
    var title by remember { mutableStateOf(draft?.title.orEmpty()) }
    // 制品只取 draft 的标题与时间，忽略画师 / 价格 / 平台
    var artistList by remember {
        mutableStateOf(
            if (kind == ArtKind.Artwork && !draft?.artist.isNullOrBlank()) listOf(draft!!.artist!!.trim())
            else emptyList()
        )
    }
    var shareTexts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var selfMade by remember { mutableStateOf(false) }
    var showArtistPicker by remember { mutableStateOf(false) }
    var showLinkPicker by remember { mutableStateOf(false) }
    // Triple(targetId, labelForTarget, labelForSelf)
    var pendingLinks by remember { mutableStateOf<List<Triple<String, String, String>>>(emptyList()) }
    var platform by remember { mutableStateOf(if (kind == ArtKind.Artwork) draft?.platform.orEmpty() else "") }
    var price by remember { mutableStateOf(if (kind == ArtKind.Artwork) (draft?.price?.toString() ?: "") else "") }
    val guessedDate = remember(items) { guessDate(items) }
    // 截图里的「上传时间」是平台记下的真实收稿时间，不是按文件时间猜的 ——
    // 所以它算「已确认」（dateGuessed = false），下面 dateTouched 的初值也跟着改
    var date by remember { mutableStateOf(draft?.receivedAt ?: guessedDate ?: Dates.now()) }
    /** 用户有没有手动改过时间。没改过且来自文件时间，才是「推断」 */
    var dateTouched by remember { mutableStateOf(draft?.receivedAt != null) }
    var showDatePicker by remember { mutableStateOf(false) }
    // 叫 tagStr 不叫 tags：tags 已经是 TagBook 参数名，遮住它会把 ensure 传成字符串
    var tagStr by remember { mutableStateOf("") }
    var showTagPicker by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }

    val n = items.size
    var ordered by remember(items) { mutableStateOf(items) }
    var previewItem by remember(items) { mutableStateOf<MediaItem?>(null) }
    var oneSlotChoice by remember(items) { mutableStateOf<Boolean?>(if (n == 1) false else null) }
    val priceVal = price.trim().toLongOrNull()
    val artistPool0 = remember(arts, artists) { artistPool(arts, artists) }
    val tagPool0 = remember(arts, tags) { tagPool(arts, tags) }
    var dupConflicts by remember { mutableStateOf<Triple<ImportForm, Boolean, List<DupHit>>?>(null) }

    val hideReceiptPrices = LocalHidePrices.current
    fun runImport(form: ImportForm, oneSlot: Boolean, ignoreKnown: Boolean, deleteHits: List<DupHit>? = null) {
        val r0 = root ?: return
        busy = true
        err = null
        scope.launch {
            val receipt = withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                val known = if (ignoreKnown) emptySet()
                else arts.flatMap { a -> a.versions.map { it.blob } }.toSet()
                val res = if (oneSlot) importVersions(ctx, r0, ordered, form, artists, tags, known, tax)
                else importMedia(ctx, r0, ordered, form, artists, tags, known, tax)
                if (res.createdIds.isNotEmpty() && (sourceArt != null || pendingLinks.isNotEmpty())) {
                    val chosenFolder = if (curKind == ArtKind.Artwork) folderId else nonArtFolderId
                    val selfRoleLabel = if (curKind == ArtKind.NonArt) {
                        folders.byId(chosenFolder)?.name?.takeIf { it.isNotBlank() } ?: "制品"
                    } else ""
                    runCatching {
                        OperationJournal.run(r0, "link", "建档双向关联") {
                            var okCount = 0
                            if (sourceArt != null) {
                                if (ArtworkCommands.addLinks(
                                        r0,
                                        sourceArt.id,
                                        res.createdIds.map { ArtLink(it, selfRoleLabel) },
                                        tax,
                                    )
                                ) okCount++
                            }
                            pendingLinks.forEach { (targetId, _, labelForSelf) ->
                                if (ArtworkCommands.addLinks(
                                        r0,
                                        targetId,
                                        res.createdIds.map { ArtLink(it, labelForSelf) },
                                        tax,
                                    )
                                ) okCount++
                            }
                            okCount > 0
                        }
                    }
                }
                val checked = res.cleanReplacedVersions(r0, deleteHits.orEmpty().flatMap { it.matches }, tax)
                ImportReceipt.load(r0, checked, form.priceTotal, artists)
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

    /**
     * 保存。两种形态只差一个参数：
     * - [oneSlot] = false：一张一录，每张各建一件，总价按张均摊（老行为）
     * - [oneSlot] = true ：全部建成**同一件**的多个版本，价格整笔记一件
     *
     * 抽成一个函数而不是两个按钮各写一遍：两条路的表单快照、判重口径、错误文案
     * 必须完全一样，抄第二份迟早漂。
     */
    fun save(oneSlot: Boolean) {
        if (root == null) return
        val chosenFolder = if (isArtwork) folderId else nonArtFolderId
        busy = true
        err = null
        val curShareMap = if (isArtwork && !selfMade && artistList.size >= 2) {
            artistList.mapNotNull { nm -> shareTexts[nm]?.trim()?.toLongOrNull()?.let { nm to it } }.toMap()
        } else emptyMap()
        val form = ImportForm(
            worldId = worldId,
            folderId = chosenFolder,
            roleIds = roleIds,
            title = title,
            artist = if (isArtwork && !selfMade) artistList.firstOrNull().orEmpty() else "",
            artists = if (isArtwork && !selfMade) artistList else emptyList(),
            artistPrices = curShareMap,
            selfMade = if (isArtwork) selfMade else false,
            platform = if (isArtwork) platform else "",
            note = note,
            // 非稿件绝不写 price_total（保持 null，0 是有效价格）
            priceTotal = if (isArtwork) priceVal else null,
            receivedAt = date.trim().ifBlank { Dates.now() },
            dateGuessed = !dateTouched,
            tags = tagList(tagStr).distinct(),
            kind = curKind,
            links = buildList {
                sourceArt?.let { src ->
                    add(ArtLink(src.id, if (src.kind == ArtKind.Artwork) "原图" else ""))
                }
                pendingLinks.forEach { (tid, lblForTarget, _) ->
                    add(ArtLink(tid, lblForTarget))
                }
            }.associateBy { it.targetId }.values.toList(),
        )
        scope.launch {
            val hits = withContext(Dispatchers.IO) {
                findDuplicateConflicts(ctx, ordered, arts)
            }
            if (hits.isNotEmpty()) {
                busy = false
                dupConflicts = Triple(form, oneSlot, hits)
            } else {
                runImport(form, oneSlot, ignoreKnown = false)
            }
        }
    }

    if (busy) {
        androidx.activity.compose.BackHandler { }
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().imePadding()) {
            // ── 顶栏 ──
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIconButton(GI.Close, onClick = { if (!busy) onBack() }, background = Color.Transparent)
                Spacer(Modifier.width(Space.xxs))
                Column(Modifier.weight(1f)) {
                    Text("建档 · $n 张", style = T.titleSm, color = Paper)
                    Text("这些信息会套用到每张", style = T.micro, color = Muted)
                }
            }

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(formScroll)
                    .padding(horizontal = 20.dp),
            ) {
                val thumbnails = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyRow(
                    state = thumbnails,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.padding(top = 4.dp, bottom = 5.dp).scrollHint(thumbnails).padding(bottom = 4.dp),
                ) {
                    items(ordered, key = { it.uri.toString() }) { m ->
                        AsyncImage(
                            model = ImageRequest.Builder(ctx).data(m.uri).size(220).build(),
                            contentDescription = "预览或调整顺序",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(62.dp)
                                .clickable(enabled = !busy) { previewItem = m }
                                .clip(RoundedCornerShape(12.dp))
                                .background(CHigh),
                        )
                    }
                }
                if (n > 1) {
                    AppSpringSegmentBar(
                        listOf("独立建 $n 件", "1 件 · $n 版"),
                        when (oneSlotChoice) { false -> 0; true -> 1; null -> -1 },
                        onSelect = { if (!busy) oneSlotChoice = it == 1 }, height = 46.dp,
                    )
                    Text(when (oneSlotChoice) {
                        true -> "首张成功入库的图片为主图 · 点缩略图调整顺序"
                        false -> "每图一件，去重后均摊 · 点缩略图调整顺序"
                        null -> "先选建档方式，下面的资料会应用到本批图片"
                    }, style = T.micro, color = Muted)
                }

                if (draft != null) {
                    Spacer(Modifier.height(Space.s))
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
                    AppSpringSegmentBar(listOf("稿件", "非稿件"), if (isArtwork) 0 else 1,
                        onSelect = { curKind = if (it == 0) ArtKind.Artwork else ArtKind.NonArt })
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
                Field(title, { title = it }, "留空则显示为「未命名」")

                if (isArtwork) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            Label(if (artistList.size >= 2 && !selfMade) "画师（合作 ${artistList.size} 人）" else "画师")
                            val artistSummary = when {
                                selfMade -> "自制"
                                artistList.isEmpty() -> ""
                                else -> artistList.joinToString(" / ")
                            }
                            ArtistField(artistSummary, "选填（可多选合作）") { showArtistPicker = true }
                        }
                        Column(Modifier.weight(1f)) {
                            Label("平台")
                            Field(platform, { platform = it }, "米画师 / 微博…")
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Label(if (isArtwork) (if (n > 1) "本批总价 ¥" else "价格 ¥") else "非稿件分类")
                        if (isArtwork) {
                            Field(price, { price = it.filter(Char::isDigit) }, "选填", KeyboardType.Number)
                        } else {
                            NonArtCategory(nonArtFolders, nonArtFolderId) { nonArtFolderId = it }
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Label("收稿时间")
                        DateField(date) { showDatePicker = true }
                        if (guessedDate != null && !dateTouched) {
                            Spacer(Modifier.height(5.dp))
                            GuessDateHint("来自文件时间") { dateTouched = true }
                        }
                    }
                }
                if (isArtwork && !selfMade && artistList.size >= 2) {
                    ArtistSharesCard(
                        artists = artistList,
                        shareTexts = shareTexts,
                        totalPriceText = price,
                        onShareChange = { name, digits ->
                            val next = if (digits.isEmpty()) shareTexts - name else shareTexts + (name to digits)
                            shareTexts = next
                            val filled = artistList.mapNotNull { nm -> next[nm]?.toLongOrNull() }
                            if (filled.size == artistList.size && price.isBlank()) {
                                price = filled.sum().toString()
                            }
                        },
                        onSplitEvenly = {
                            val t = price.trim().toLongOrNull() ?: return@ArtistSharesCard
                            shareTexts = splitMoneyEvenly(t, artistList).mapValues { it.value.toString() }
                        },
                        onSyncTotalFromSum = { sum -> price = sum.toString() },
                    )
                }
                if (isArtwork && n > 1 && priceVal != null) {
                    Text(
                        importPriceHint(priceVal, n, oneSlotChoice) +
                            if (!selfMade && artistList.size > 1) " · 合作分账以入库明细为准" else "",
                        style = T.micro,
                        color = Mint,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }

                FormClassification(
                    tax, worldId, { worldId = it },
                    folders, folderId, { folderId = it }, isArtwork,
                )
                FormRolesAndTags(tax, roleIds, { roleIds = it }, tagList(tagStr)) { showTagPicker = true }

                Label("备注")
                Field(
                    note,
                    { note = it },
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
                            if (pendingLinks.isEmpty()) "顺手关联设定图、公式立绘或制品（保存时自动写入）"
                            else "已待关联 ${pendingLinks.size} 项，点击继续添加",
                            style = T.micro,
                            color = if (pendingLinks.isEmpty()) Muted else Accent,
                        )
                    }
                    if (pendingLinks.isNotEmpty()) {
                        Text(
                            "清空",
                            style = T.micro,
                            color = Muted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(CHigh)
                                .clickable { pendingLinks = emptyList() }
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

            // ── 底部主按钮 ──
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Ink.copy(alpha = 0.95f), Ink))
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                if (root == null) {
                    Text(
                        "当前是演示库，不能写入。先在「我的」里选一个库目录。",
                        style = T.label,
                        color = Warn,
                    )
                } else {
                    PrimaryButton(
                        text = when (oneSlotChoice) {
                            null -> "请先在顶部选择建档方式"
                            true -> "建成 1 件 · $n 版"
                            false -> "建档 $n 件"
                        },
                        enabled = !busy && oneSlotChoice != null,
                        loading = busy,
                        onClick = { oneSlotChoice?.let { save(it) } },
                    )
                }
            }
        }
    }

    previewItem?.let { item ->
        val position = ordered.indexOf(item)
        fun move(to: Int) {
            ordered = ordered.toMutableList().apply { removeAt(position); add(to, item) }
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { previewItem = null },
            containerColor = CardBg,
            title = { Text("第 ${position + 1} / $n 张", color = Paper) },
            text = {
                Column {
                    AsyncImage(model = item.uri, contentDescription = "图片预览", contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().height(220.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (position > 0) {
                            ChipPill("置顶") { move(0) }
                            ChipPill("前移") { move(position - 1) }
                        }
                        if (position in 0 until n - 1) ChipPill("后移") { move(position + 1) }
                    }
                }
            },
            confirmButton = { ChipPill("完成", selected = true) { previewItem = null } },
        )
    }

    if (showArtistPicker) {
        MultiArtistPickerDialog(
            pool = artistPool0,
            artists = artists,
            current = if (selfMade) emptyList() else artistList,
            onDismiss = { showArtistPicker = false },
            onConfirm = { picked ->
                artistList = picked
                shareTexts = shareTexts.filterKeys { it in picked }
                selfMade = false
                showArtistPicker = false
            },
            onSelfMade = {
                artistList = emptyList()
                shareTexts = emptyMap()
                selfMade = true
                showArtistPicker = false
            },
        )
    }

    if (showTagPicker) {
        TagPicker(
            pool = tagPool0,
            tags = tags,
            current = tagList(tagStr),
            tax = tax,
            activeRoleIds = roleIds.toSet(),
            autoFoldIrrelevantRoles = prefs.autoFoldRoleTagGroups,
            onDismiss = { showTagPicker = false },
            onConfirm = {
                tagStr = it.joinToString(" ")
                showTagPicker = false
            },
        )
    }

    if (showDatePicker) {
        DateTimeDialog(
            initial = date,
            onDismiss = { showDatePicker = false },
            onConfirm = {
                date = it
                dateTouched = true
                showDatePicker = false
            },
        )
    }

    dupConflicts?.let { (form, oneSlot, hits) ->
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
                runImport(form, oneSlot, ignoreKnown = true)
            },
            onDeleteAndImport = {
                dupConflicts = null
                runImport(form, oneSlot, ignoreKnown = true, deleteHits = hits)
            },
            onCancel = { dupConflicts = null },
        )
    }

    AppSlidePageHost(
        activeKey = if (showLinkPicker) "captureLinkPicker" else null,
        modifier = Modifier.fillMaxSize(),
    ) {
        val draftArt = Art(
            id = "__capture_draft__",
            title = title.ifBlank { "新建条目" },
            kind = curKind,
            roleIds = roleIds,
            receivedAt = date.trim().ifBlank { Dates.now() },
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
                pendingLinks.forEach { t -> merged[t.first] = t }
                targetIds.forEach { tid ->
                    merged[tid] = Triple(tid, labelForTargets, labelForSources)
                }
                pendingLinks = merged.values.toList()
            },
        )
        if (showLinkPicker) {
            androidx.activity.compose.BackHandler { showLinkPicker = false }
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

/**
 * 表单输入框。整个 App 的表单都用这一个，避免样式漂移。
 *
 * [multiline] 打开后变多行，高度在 3–6 行之间：内容少时不会占一大块，超过 6 行由
 * `BasicTextField` 的 `maxLines` 在框内滚动（跟随光标）。给备注用。
 * 两个都不能省：写死 `height(44.dp)` 多行框根本不会长；只给 `heightIn(min)` 又会一直长到
 * 和内容一样高、永远产生不了内部滚动。
 *
 * [maxLength] 是**输入时**拦截：满了就不再接受新字符，但**不截断已有的值** ——
 * 截断会在用户不知情的情况下改掉他写的东西（尤其是旧数据带进来的长文本）。
 * 粘贴整段超长时值原样不动 + toast 说明原因：以前是静默丢弃，用户以为粘贴坏了。
 *
 * [modifier] 放最后，因为已有调用点用**位置参数**传 `KeyboardType`
 * （`Field(price, {...}, "选填", KeyboardType.Number)`），插在中间会让那些调用错位。
 */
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
    // 输入法会连续发 onValueChange：超限提示要节流，否则一次长粘贴能刷出好几条 toast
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
                // 快满了才变主色，平时别拿它抢注意力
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
