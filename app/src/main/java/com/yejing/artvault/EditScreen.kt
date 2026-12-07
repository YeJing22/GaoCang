package com.yejing.artvault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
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

/** 修改一个已有槽的元数据。图片本身不动。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditScreen(
    art: Art,
    lib: Library,
    root: File,
    tax: Taxonomy,
    /** 只为取「已有的画师 / 标签」做候选，不会被这里改写 */
    arts: List<Art>,
    /** 保存时把表单里的画师 / 标签名换成 id（没有就建实体） */
    artists: ArtistBook,
    tags: TagBook,
    folders: FolderBook,
    /** id → 名字的解析器：回填表单初值用 */
    names: VaultNames,
    prefs: Prefs,
    /**
     * 屏幕取字的结果（「套用到已有稿件」这条路）。非空时**只覆盖识别到的字段**，
     * 世界观 / 归档 / 角色 / 标签 / 备注保持稿件原值 —— 那些东西截图里没有，
     * 用空值覆盖等于把用户之前分好的类擦掉。
     *
     * 注意它会让表单一进来就是"有未保存改动"（脏值对比的基线仍是稿件原值），
     * 这是对的：用户必须点保存或放弃。
     */
    draft: SenseDraft? = null,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onLinksChanged: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val formScroll = rememberScrollState()

    val isArtwork = art.kind == ArtKind.Artwork
    val userFolders = remember(folders.all) { folders.artworkFolders }
    val nonArtFolders = remember(folders.all) {
        folders.nonArtFolders.ifEmpty {
            folders.ensureSystem()
            folders.nonArtFolders
        }
    }

    var worldId by remember(art.id) { mutableStateOf(art.worldId) }
    var folderId by remember(art.id) { mutableStateOf(art.folderId) }
    var roleIds by remember(art.id) { mutableStateOf(art.roleIds) }
    var title by remember(art.id) { mutableStateOf(draft?.title ?: art.title) }
    var note by remember(art.id) { mutableStateOf(art.note) }
    // 非普通稿吃取字 draft 时屏蔽画师 / 平台 / 价格，避免隐藏控件的值被悄悄写盘
    val initArtists = remember(art.id) { names.artistNamesOf(art.allArtistIds) }
    val initShareMap = remember(art.id) {
        art.allArtistIds.mapNotNull { id ->
            val n = names.artistName(id)
            val p = art.artistPrices[id]
            if (n != null && p != null) n to p else null
        }.toMap()
    }
    var artistList by remember(art.id) {
        mutableStateOf(
            if (isArtwork && !draft?.artist.isNullOrBlank()) listOf(draft!!.artist!!.trim())
            else initArtists
        )
    }
    var shareTexts by remember(art.id) {
        mutableStateOf(initShareMap.mapValues { it.value.toString() })
    }
    // 自己画的：与「没填画师」分开存（见 Art.selfMade）。识别到画师就一定不是自制
    var selfMade by remember(art.id) {
        mutableStateOf(if (isArtwork && draft?.artist != null) false else art.selfMade)
    }
    var showArtistPicker by remember(art.id) { mutableStateOf(false) }
    var showLinkPicker by remember(art.id) { mutableStateOf(false) }
    var platform by remember(art.id) {
        mutableStateOf((if (isArtwork) draft?.platform else null) ?: art.platform)
    }
    var price by remember(art.id) {
        mutableStateOf(
            (if (isArtwork) draft?.price?.toString() else null) ?: (art.priceTotal?.toString() ?: "")
        )
    }
    // 初值只算一次：快照和 state 必须用同一个字符串，否则 receivedAt 为空时
    // 两次 Dates.now() 差一秒，一进页面就被判成"已改动"
    val date0 = remember(art.id) { art.receivedAt ?: Dates.now() }
    var date by remember(art.id) { mutableStateOf(draft?.receivedAt ?: date0) }
    var showDatePicker by remember(art.id) { mutableStateOf(false) }
    /** 用户有没有手动改过日期。没改过就继承原来的「推断」标记 */
    var dateTouched by remember(art.id) { mutableStateOf(draft?.receivedAt != null) }
    // 叫 tagStr 不叫 tags：tags 已经是 TagBook 参数名，遮住它会把 ensure 传成字符串
    var tagStr by remember(art.id) { mutableStateOf(names.tagsOf(art.tagIds).joinToString(" ")) }
    var showTagPicker by remember(art.id) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    /** 类型转换弹窗：稿件 ↔ 非稿件 */
    var askConvertKind by remember(art.id) { mutableStateOf(false) }

    // ── 未保存改动 ────────────────────────────────────────────────────
    // 逐字段对比，不用"改过就置 dirty"的标记：那样改回原样也算脏，
    // 用户点返回时会被拦下来问一句，反而莫名其妙。
    val curShareMap = if (!selfMade && artistList.size >= 2) {
        artistList.mapNotNull { n -> shareTexts[n]?.trim()?.toLongOrNull()?.let { n to it } }.toMap()
    } else emptyMap()

    val snap0 = remember(art.id) {
        EditSnap(
            worldId = art.worldId,
            folderId = art.folderId,
            roleIds = art.roleIds,
            title = art.title,
            note = art.note,
            artists = initArtists,
            artistPrices = initShareMap,
            selfMade = art.selfMade,
            platform = art.platform,
            price = art.priceTotal?.toString() ?: "",
            date = date0,
            tagStr = names.tagsOf(art.tagIds).joinToString(" "),
        )
    }
    // 「就是这个」只清推断标记、值一个字没改 —— 字段对比看不出"动过"，
    // 所以把它单独并进来。否则点完直接返回会静默丢掉这次确认（用户以为已经确认过了）。
    val dirty = !busy && (EditSnap(
        worldId = worldId,
        folderId = folderId,
        roleIds = roleIds,
        title = title,
        note = note,
        artists = if (selfMade) emptyList() else artistList,
        artistPrices = curShareMap,
        selfMade = selfMade,
        platform = platform,
        price = price,
        date = date,
        tagStr = tagStr,
    ) != snap0 || (dateTouched && art.dateGuessed))
    var askDiscard by remember(art.id) { mutableStateOf(false) }

    // 有改动才接管返回键。**必须放进 if 重新注册**（AGENTS 铁律）：
    // BackHandler 内部的 DisposableEffect key 不含 enabled，常驻注册 + 改 enabled 的写法
    // 会让回调永远停在首次组合时的位置。
    if (busy) {
        BackHandler { }
    } else if (dirty) {
        BackHandler { askDiscard = true }
    }

    if (askDiscard) {
        DiscardEditsDialog(
            onCancel = { askDiscard = false },
            onDiscard = {
                askDiscard = false
                onBack()
            },
        )
    }

    val roles = tax.rolesOf(worldId)
    val v = art.primary
    val artistPool0 = remember(arts, artists) { artistPool(arts, artists) }
    val tagPool0 = remember(arts, tags) { tagPool(arts, tags) }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().imePadding()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIconButton(
                    GI.Close,
                    onClick = { if (!busy) { if (dirty) askDiscard = true else onBack() } },
                    background = Color.Transparent,
                )
                Spacer(Modifier.width(Space.xxs))
                Column(Modifier.weight(1f)) {
                    Text("编辑", style = T.titleSm, color = Paper)
                    Text("只改信息，图片不动", style = T.micro, color = Muted)
                }
            }

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(formScroll)
                    .padding(horizontal = 20.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Box(
                        Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CHigh)
                            .border(0.8.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(12.dp)),
                    ) {
                        AsyncImage(
                            model = if (v != null) lib.thumb(v) else null,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Spacer(Modifier.width(Space.m))
                    Text(
                        v?.let { "${it.label.ifBlank { "主图" }} · ${it.w}×${it.h}" } ?: "",
                        style = T.label,
                        color = Muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (tax.worlds.isEmpty()) {
                    Spacer(Modifier.height(Space.l))
                    Text(
                        "还没有世界观和角色，可以先保存，也能现在去建。",
                        style = T.label,
                        color = Amber,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(AmberC)
                            .padding(13.dp),
                    )
                } else {
                    Label("世界观")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        tax.worlds.forEach { w ->
                            ChipPill(w.name, selected = worldId == w.id) {
                                // 换世界观不清角色：角色可以跨世界观
                                worldId = if (worldId == w.id) null else w.id
                            }
                        }
                    }
                }

                // 角色：稿件与非稿件均可独立编辑
                if (tax.roles.isNotEmpty()) {
                    Label("角色（可多选，可跨世界观）")
                    tax.worlds.forEach { w ->
                        val rs = tax.rolesOf(w.id)
                        if (rs.isNotEmpty()) {
                            GroupHint(w.name)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                rs.forEach { r ->
                                    ChipPill(r.name, selected = r.id in roleIds) {
                                        roleIds = if (r.id in roleIds) roleIds - r.id else roleIds + r.id
                                    }
                                }
                            }
                        }
                    }
                    val loose = tax.roles.filter { it.worldId == null }
                    if (loose.isNotEmpty()) {
                        GroupHint("未归入世界观")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            loose.forEach { r ->
                                ChipPill(r.name, selected = r.id in roleIds) {
                                    roleIds = if (r.id in roleIds) roleIds - r.id else roleIds + r.id
                                }
                            }
                        }
                    }
                }

                if (isArtwork) {
                    // 归档分类：导出时按它建一级文件夹，排除非稿件分类
                    Label("文件夹")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        ChipPill("未分类", selected = folderId == null) { folderId = null }
                        userFolders.forEach { f ->
                            ChipPill(f.name, selected = folderId == f.id) {
                                folderId = if (folderId == f.id) null else f.id
                            }
                        }
                    }
                    if (userFolders.isEmpty()) {
                        Spacer(Modifier.height(5.dp))
                        Text(
                            "还没有归档分类：在「分类 → 文件夹」里新建",
                            style = T.micro,
                            color = Muted,
                        )
                    }
                } else {
                    // 非稿件二级分类：制品 / 捏人 / 表格 / 自定义
                    Label("二级分类（导出文件夹）")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        nonArtFolders.forEach { f ->
                            ChipPill(f.name, selected = folderId == f.id) {
                                folderId = f.id
                            }
                        }
                    }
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
                        Label(if (isArtwork) "价格 ¥" else "类型")
                        if (isArtwork) {
                            Field(price, { price = it.filter(Char::isDigit) }, "选填", KeyboardType.Number)
                        } else {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CardBg)
                                    .padding(horizontal = 13.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Text(folders.byId(folderId)?.name ?: "非稿件", style = T.bodySm, color = Muted, maxLines = 1)
                            }
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Label("收稿时间")
                        DateField(date) { showDatePicker = true }
                        if (!dateTouched && art.dateGuessed) {
                            Spacer(Modifier.height(5.dp))
                            // 猜对了也要能确认：以前只有"改一下日期"才算确认，
                            // 于是推断正确的稿永远挂在「待矫时」里（2026-11-22 用户报的）。
                            GuessDateHint("推断值") { dateTouched = true }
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
                            val filled = artistList.mapNotNull { n -> next[n]?.toLongOrNull() }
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

                Label("标签")
                TagField(tagList(tagStr), "选填（点击选择或新建）") { showTagPicker = true }

                Label("备注")
                Field(
                    note,
                    { note = it },
                    "记点什么，关键词搜得到（最多 500 字）",
                    multiline = true,
                    maxLength = 500,
                )

                Spacer(Modifier.height(Space.l))
                val backCount = remember(arts, art.id) {
                    arts.count { other -> other.links.any { it.targetId == art.id } }
                }
                val linkSummary = when {
                    art.links.isEmpty() && backCount == 0 -> "顺手关联设定图、公式立绘或制品（不丢当前编辑）"
                    else -> "已关联 ${art.links.size + backCount} 条，点击继续关联"
                }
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
                        Text(linkSummary, style = T.micro, color = Muted)
                    }
                    Text("＋关联 ›", style = T.label, color = Accent)
                }

                Spacer(Modifier.height(Space.m))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardBg)
                        .border(1.dp, Outline, RoundedCornerShape(12.dp))
                        .clickable(enabled = !busy) { askConvertKind = true }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(if (isArtwork) "转为非稿件" else "转为普通稿件", style = T.bodySm, color = OnMid)
                        Text(
                            if (isArtwork) "移入制品 / 捏人 / 表格等二级分类，不计入花费与统计，可撤销"
                            else "移回稿库并参与统计与默认搜索，可撤销",
                            style = T.micro,
                            color = Muted,
                        )
                    }
                    Text("›", style = T.titleSm, color = Muted)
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

            Box(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Ink.copy(alpha = 0.95f), Ink))
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                PrimaryButton(
                    text = "保存修改",
                    loading = busy,
                    onClick = {
                        busy = true
                        err = null
                        val form = ImportForm(
                            worldId = worldId,
                            folderId = folderId,
                            roleIds = roleIds,
                            title = title,
                            artist = if (isArtwork && !selfMade) artistList.firstOrNull().orEmpty() else "",
                            artists = if (isArtwork && !selfMade) artistList else emptyList(),
                            artistPrices = if (isArtwork && !selfMade) curShareMap else emptyMap(),
                            selfMade = if (isArtwork) selfMade else false,
                            platform = if (isArtwork) platform else "",
                            note = note,
                            priceTotal = if (isArtwork) price.trim().toLongOrNull() else null,
                            receivedAt = date.trim().ifBlank { Dates.now() },
                            dateGuessed = if (dateTouched) false else art.dateGuessed,
                            tags = tagList(tagStr).distinct(),
                            kind = art.kind,
                        )
                        scope.launch {
                            // 画师/标签名在 updateArtwork 里 ensure 成 id。
                            // 在这里改画师 = 「这一稿换成另一个人」，真改名去画师页
                            //（只改实体，旧名进别名）——两种意图从此分开了。
                            val ok = withContext(Dispatchers.IO) {
                                // 进操作历史：以前改单条撤不回来，只有批量赋值才记。
                                // 命令层不用动 —— writeJsonAtomic 的录制已经挂在 journal 上了。
                                runCatching {
                                    OperationJournal.run(
                                        root,
                                        "edit",
                                        "编辑：${form.title.ifBlank { art.title.ifBlank { "未命名" } }}",
                                    ) {
                                        updateArtwork(root, art.id, form, artists, tags, tax)
                                    }
                                }.getOrElse { false }
                            }
                            busy = false
                            if (ok) onSaved() else err = "写入失败，检查库目录是否可写"
                        }
                    },
                )
            }
        }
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
        TagPickerDialog(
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

    if (askConvertKind) {
        var pickedTarget by remember(nonArtFolders) {
            mutableStateOf(
                folders.defaultNonArtFolder(SYS_NON_ART_DERIVED)?.id ?: nonArtFolders.firstOrNull()?.id
            )
        }
        AlertDialog(
            onDismissRequest = { askConvertKind = false },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text(if (isArtwork) "转为非稿件？" else "转为普通稿件？", style = T.titleSm, color = Paper) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (isArtwork) {
                        Text(
                            buildString {
                                append("选择要归入的非稿件二级分类，保留世界观、角色、标签、备注、时间与关联；不再计入花费统计。")
                                art.priceTotal?.let { p -> append("\n\n该稿原记有 ¥$p，转换后价格将清空（可在操作历史中撤销恢复）。") }
                            },
                            style = T.bodySm,
                            color = OnMid,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            nonArtFolders.forEach { f ->
                                ChipPill(f.name, selected = pickedTarget == f.id) { pickedTarget = f.id }
                            }
                        }
                    } else {
                        Text(
                            "会移出非稿件分类（归入普通稿件的「未分类」），保留世界观、角色、标签、备注、时间与关联。",
                            style = T.bodySm,
                            color = OnMid,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        askConvertKind = false
                        busy = true
                        err = null
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching {
                                    if (isArtwork) {
                                        val fid = pickedTarget ?: return@runCatching false
                                        val fname = folders.byId(fid)?.name ?: "非稿件"
                                        OperationJournal.run(
                                            root,
                                            "convert",
                                            "转为非稿件（$fname）：${art.title.ifBlank { "未命名" }}",
                                        ) {
                                            ArtworkCommands.convertToNonArt(root, art.id, fid, tax)
                                        }
                                    } else {
                                        OperationJournal.run(
                                            root,
                                            "convert",
                                            "转为普通稿件：${art.title.ifBlank { "未命名" }}",
                                        ) {
                                            ArtworkCommands.convertToArtwork(root, art.id, null, tax)
                                        }
                                    }
                                }.getOrElse { false }
                            }
                            busy = false
                            if (ok) {
                                toast(ctx, if (isArtwork) "已转为非稿件" else "已转为普通稿件")
                                onSaved()
                            } else {
                                err = "转换失败，请检查库目录是否可写"
                            }
                        }
                    },
                ) { Text(if (isArtwork) "确认转换" else "转为稿件", style = T.body, color = Accent) }
            },
            dismissButton = {
                TextButton(onClick = { askConvertKind = false }) {
                    Text("取消", style = T.body, color = Muted)
                }
            },
        )
    }

    AppSlidePageHost(
        activeKey = if (showLinkPicker) "editLinkPicker" else null,
        modifier = Modifier.fillMaxSize(),
    ) {
        ArtLinkPicker(
            sourceArts = listOf(art.copy(roleIds = roleIds)),
            allArts = arts,
            lib = lib,
            tax = tax,
            names = names,
            tags = tags,
            folders = folders,
            prefs = prefs,
            onClose = { showLinkPicker = false },
            onConfirm = { links, reverse, revLbl ->
                showLinkPicker = false
                scope.launch {
                    withContext(kotlinx.coroutines.NonCancellable) {
                        val done = withContext(Dispatchers.IO) {
                            runCatching {
                                val opTitle = when {
                                    revLbl != null -> "双向关联 ${links.size} 项"
                                    reverse -> "反向关联 ${links.size} 项"
                                    else -> "添加 ${links.size} 条关联"
                                }
                                OperationJournal.run(root, "link", opTitle) {
                                    if (revLbl != null) {
                                        var okCount = 0
                                        val fwdLinks = links.map { l ->
                                            ArtLink(l.targetId, if (reverse) revLbl else l.label)
                                        }
                                        if (ArtworkCommands.addLinks(root, art.id, fwdLinks, tax)) okCount++
                                        links.forEach { l ->
                                            val backLbl = if (reverse) l.label else revLbl
                                            if (ArtworkCommands.addLinks(root, l.targetId, listOf(ArtLink(art.id, backLbl)), tax)) {
                                                okCount++
                                            }
                                        }
                                        okCount
                                    } else if (reverse) {
                                        var okCount = 0
                                        links.forEach { l ->
                                            if (ArtworkCommands.addLinks(root, l.targetId, listOf(ArtLink(art.id, l.label)), tax)) {
                                                okCount++
                                            }
                                        }
                                        okCount
                                    } else {
                                        ArtworkCommands.batchAddLinks(root, listOf(art.id), links, tax)
                                    }
                                }
                            }.getOrDefault(0)
                        }
                        withContext(Dispatchers.Main.immediate) {
                            if (done > 0) {
                                toast(
                                    ctx,
                                    when {
                                        revLbl != null -> "已双向关联 ${links.size} 项"
                                        reverse -> "已反向关联 $done 项到本稿"
                                        else -> "已关联 ${links.size} 项"
                                    },
                                )
                                onLinksChanged()
                            } else {
                                toast(ctx, "关联失败")
                            }
                        }
                    }
                }
            },
        )
        if (showLinkPicker) {
            BackHandler { showLinkPicker = false }
        }
    }
}

/** 表单快照：只放会写进 JSON 的字段，用来判断"有没有改过"。 */
private data class EditSnap(
    val worldId: String?,
    val folderId: String?,
    val roleIds: List<String>,
    val title: String,
    val note: String,
    val artists: List<String>,
    val artistPrices: Map<String, Long>,
    val selfMade: Boolean,
    val platform: String,
    val price: String,
    val date: String,
    val tagStr: String,
)

/** 有未保存改动时的退出确认。样式与删除确认同一套。 */
@Composable
private fun DiscardEditsDialog(onCancel: () -> Unit, onDiscard: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("放弃这次修改？", style = T.titleSm, color = Paper) },
        text = {
            Text(
                "这一页的改动还没保存，退出后会丢失。",
                style = T.bodySm,
                color = OnMid,
            )
        },
        confirmButton = {
            TextButton(onClick = onDiscard) {
                Text("放弃", style = T.body, color = Warn)
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("继续编辑", style = T.body, color = Muted)
            }
        },
    )
}
