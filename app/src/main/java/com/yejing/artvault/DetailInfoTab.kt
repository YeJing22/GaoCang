package com.yejing.artvault

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.HairLine
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun InfoTab(
    art: Art,
    tax: Taxonomy,
    names: VaultNames,
    lib: Library,
    folders: FolderBook,
    root: File?,
    verId: String,
    refreshTick: Int,
    sourceArt: Art? = null,
    derived: List<Art> = emptyList(),
    outgoingLinks: List<ResolvedLink> = emptyList(),
    backlinks: List<ResolvedLink> = emptyList(),
    allArts: List<Art> = emptyList(),
    onOpenArt: (String) -> Unit = {},
    onAddDerived: (String) -> Unit = {},
    onUnlink: (String) -> Unit = {},
    onPickSource: (String) -> Unit = {},
    onOpenLinksView: (String) -> Unit = {},
    onRemoveLink: (String, String) -> Unit = { _, _ -> },
    onEditLinkLabel: (String, String, String, Boolean, String?) -> Unit = { _, _, _, _, _ -> },
    onOpenRole: (String) -> Unit = {},
    onOpenArtist: (String) -> Unit = {},
    onFilterTag: (String) -> Unit = {},
    onFilterWorld: (String) -> Unit = {},
    roleCounts: Map<String, Int> = emptyMap(),
) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val exportedFile by produceState<File?>(null, root, art.id, verId, refreshTick) {
        value = withContext(Dispatchers.IO) {
            root?.let { Mirror.exportedFile(it, art.id, verId) }
        }
    }
    val p = art.priceTotal
    // 0 元是有效价格（无偿稿），只有 null 才算「没填」
    val hasPrice = art.kind == ArtKind.Artwork && p != null
    var showMeta by remember(art.id) { mutableStateOf(false) }
    var demoLinkTip by remember(art.id) { mutableStateOf(false) }
    var editingLink by remember(art.id) { mutableStateOf<ResolvedLink?>(null) }
    var pendingUnlink by remember(art.id) { mutableStateOf<ResolvedLink?>(null) }
    val isArtwork = art.kind == ArtKind.Artwork
    val artistName = names.artist(art.artistId)
    val artistHome = names.artistHome(art.artistId)
    val world = art.worldId?.let { tax.worldName(it) }
    val roleItems = remember(art.roleIds, tax.roles) {
        art.roleIds.mapNotNull { id -> tax.roles.firstOrNull { it.id == id } }
    }
    val tagNames = names.tagsOf(art.tagIds)
    val folderName = folders.byId(art.folderId)?.name ?: if (isArtwork) "未分类" else "非稿件"

    Column(Modifier.padding(horizontal = 20.dp)) {
        // 标签放哪，按**真实字宽**决定（2026-11-21 用户要求）：
        // 少的时候和标题同一行（省一行高度），放不下才让标题独占一行、标签往下换行。
        // 不能按"标签个数"拍脑袋 —— 「#资深训练家服」这种长标签两个就顶满了。
        val titleText = art.title.ifBlank { "未命名" }
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val density = androidx.compose.ui.platform.LocalDensity.current
        val availW = with(density) {
            // 页面左右各 20dp，卡片里再各 16dp
            (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp - 40.dp - 32.dp).toPx()
        }
        val tagsInline = if (tagNames.isEmpty()) {
            true
        } else {
            val titleW = measurer.measure(AnnotatedString(titleText), style = T.title, maxLines = 1).size.width
            val chipsW = tagNames.sumOf { n ->
                measurer.measure(AnnotatedString("#$n"), style = T.label, maxLines = 1).size.width
            } + with(density) {
                // 每个 chip 左右各 10dp 内边距 + chip 之间 6dp
                (tagNames.size * 20 + (tagNames.size - 1) * 6).dp.toPx()
            }
            titleW + with(density) { Space.m.toPx() } + chipsW <= availW
        }

        if (tagsInline) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    titleText,
                    style = T.title,
                    color = Paper,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (tagNames.isNotEmpty()) {
                    Spacer(Modifier.width(Space.m))
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        tagNames.forEach { name ->
                            MetaChip("#$name", color = Mint, bg = MintC, onClick = { onFilterTag(name) })
                        }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    titleText,
                    style = T.title,
                    color = Paper,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Space.s))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    verticalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    tagNames.forEach { name ->
                        MetaChip("#$name", color = Mint, bg = MintC, onClick = { onFilterTag(name) })
                    }
                }
            }
        }

        Spacer(Modifier.height(Space.l))
        // 藏品票据卡（R6 卡 2）：票头 / 名片 / 双栏 / 铭牌。替代原来的六格。
        // 空值边界：价格 null →「未填」（0 是有效价格，显示 ¥0）；画师解析不出 →「档案缺失」，
        // 没填 →「未填」（两件事）；没主页不渲染「主页↗」；roles 空 →「未填」；dateGuessed 保留「推断」。
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(CardBg),
        ) {
            // 票头：渐变只铺在这一块
            // 浅色主题下 AccentC.copy(0.5f) 贴在浅卡片上几乎看不出，改由 AccentC2 起头过渡到 AccentC 再渐隐
            val headerBrush = if (ThemeState.palette.isDark) {
                Brush.horizontalGradient(listOf(AccentC.copy(alpha = 0.5f), Color.Transparent))
            } else {
                Brush.horizontalGradient(
                    listOf(
                        AccentC2.copy(alpha = 0.58f),
                        AccentC.copy(alpha = 0.32f),
                        Color.Transparent,
                    )
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(headerBrush)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                    // 一件稿的差分版本共用这笔实付金额。
                        if (isArtwork) "约稿总价" else "非稿件",
                        style = T.micro,
                        color = Muted,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(Space.xs))
                    val hidePrices = LocalHidePrices.current
                    Text(
                        when (art.kind) {
                            ArtKind.NonArt -> folderName
                            ArtKind.Artwork -> when {
                                p == null -> "未填"
                                hidePrices -> "¥****"
                                p == 0L -> "无偿"
                                else -> "¥$p"
                            }
                        },
                        style = T.title,
                        color = if (hasPrice || !isArtwork) Accent else Muted,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(Space.s))
                Column(horizontalAlignment = Alignment.End) {
                    val showKindChip = !isArtwork
                    if (showKindChip || (isArtwork && art.platform.isNotBlank()) || (art.dateGuessed && art.receivedAt != null)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                            if (showKindChip) {
                                MetaChip(
                                    folderName,
                                    color = Accent,
                                    bg = AccentC,
                                )
                            }
                            if (isArtwork && art.platform.isNotBlank()) MetaChip(art.platform, color = OnMid)
                            if (art.dateGuessed && art.receivedAt != null) MetaChip("推断", color = Amber, bg = AmberC)
                        }
                        Spacer(Modifier.height(Space.xs))
                    }
                    Text(
                        Dates.display(art.receivedAt),
                        style = T.micro,
                        color = if (art.receivedAt == null) Muted else OnMid,
                        maxLines = 1,
                    )
                }
            }
            // 登场角色行（方案 2）：单人横向名片行 + 右侧件数提示；多人横向圆头像胶囊
            HairLine(color = OutlineSoft)
            when (roleItems.size) {
                0 -> Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(
                        "登场角色",
                        style = T.micro,
                        color = Muted,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(Space.xs))
                    Text("未填", style = T.bodySm, color = Muted)
                }

                1 -> {
                    val r = roleItems[0]
                    val avatar = tax.portrait(r)
                    val cnt = roleCounts[r.id]
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpenRole(r.id) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(CHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (avatar != null) {
                                AsyncImage(
                                    model = rememberFileImageModel(avatar),
                                    contentDescription = r.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Text(r.name.take(1), style = T.bodySm, color = Accent)
                            }
                        }
                        Spacer(Modifier.width(Space.m))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "登场角色",
                                style = T.micro,
                                color = Muted,
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                r.name,
                                style = T.body,
                                color = Paper,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(Space.s))
                        Text(
                            if (cnt != null) "$cnt 件 ›" else "›",
                            style = T.label,
                            color = Muted,
                            maxLines = 1,
                        )
                    }
                }

                else -> Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(
                        "登场角色",
                        style = T.micro,
                        color = Muted,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .nestedScroll(
                                remember {
                                    object : NestedScrollConnection {
                                        override fun onPostScroll(
                                            consumed: Offset,
                                            available: Offset,
                                            source: NestedScrollSource,
                                        ): Offset =
                                            if (available.x != 0f) Offset(available.x, 0f) else Offset.Zero
                                    }
                                },
                            )
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        roleItems.forEach { r ->
                            val avatar = tax.portrait(r)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(CHigh)
                                    .clickable { onOpenRole(r.id) }
                                    .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(CardBg),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (avatar != null) {
                                        AsyncImage(
                                            model = rememberFileImageModel(avatar),
                                            contentDescription = r.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Text(r.name.take(1), style = T.micro, color = Accent)
                                    }
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    r.name,
                                    style = T.label,
                                    color = Paper,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            // 创作者：单画师与合作多画师均采用通栏排版；世界观下沉到底部铭牌，避免 2 列与下方 3 列竖线错位
            val allArtists = art.allArtistIds
            val artistId = allArtists.firstOrNull()
            val hasArtistInfo = art.selfMade || allArtists.isNotEmpty()
            val artistOk = !art.selfMade && artistId != null && artistName.isNotBlank() && artistName != VaultNames.MISSING
            val artistLabel = when {
                art.selfMade -> "自制"
                artistName.isBlank() -> "未填"
                else -> artistName
            }
            val worldId = art.worldId
            val worldClickable = worldId != null && world != null
            val hidePricesHere = LocalHidePrices.current
            if ((isArtwork || hasArtistInfo) && !art.selfMade && allArtists.size >= 2) {
                HairLine(color = OutlineSoft)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "合作画师 · ${allArtists.size} 人",
                        style = T.micro,
                        color = Muted,
                        maxLines = 1,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        allArtists.forEach { aid ->
                            val nm = names.artist(aid)
                            val ok = nm.isNotBlank() && nm != VaultNames.MISSING
                            val home = names.artistHome(aid)
                            val share = if (isArtwork) art.artistShareFor(aid) else null
                            val shareTxt = if (share != null) {
                                formatDisplayMoney(share, hidePricesHere, zeroLabel = "¥0", nullLabel = "")
                            } else ""
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CHigh)
                                    .then(if (ok) Modifier.clickable { onOpenArtist(aid) } else Modifier)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    nm.ifBlank { VaultNames.MISSING },
                                    style = T.bodySm,
                                    color = if (ok) Paper else Muted,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                )
                                if (shareTxt.isNotEmpty()) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        shareTxt,
                                        style = T.num,
                                        color = Accent,
                                        maxLines = 1,
                                    )
                                }
                                if (home != null) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "主页↗",
                                        style = T.micro,
                                        color = OnMid,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(CardBg)
                                            .clickable {
                                                if (root == null) {
                                                    demoLinkTip = true
                                                } else if (!ArtistLink.open(ctx, home)) {
                                                    toast(ctx, "打不开这个链接，检查一下地址")
                                                }
                                            }
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                } else if (ok) {
                                    Text(" ›", style = T.bodySm, color = Muted)
                                }
                            }
                        }
                    }
                }
            } else if (isArtwork || hasArtistInfo) {
                HairLine(color = OutlineSoft)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .then(
                            if (artistOk) Modifier.clickable { onOpenArtist(artistId) }
                            else Modifier,
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "创作者",
                            style = T.micro,
                            color = Muted,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(Space.xs))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                artistLabel,
                                style = T.bodySm,
                                color = if (artistName.isBlank() && !art.selfMade) Muted else Paper,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (artistOk) {
                                Text(" ›", style = T.bodySm, color = Muted)
                            }
                        }
                    }
                    if (artistHome != null && !art.selfMade) {
                        Spacer(Modifier.width(Space.s))
                        Text(
                            "主页 ↗",
                            style = T.micro,
                            color = OnMid,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(CHigh)
                                .clickable {
                                    if (root == null) {
                                        demoLinkTip = true
                                    } else if (!ArtistLink.open(ctx, artistHome)) {
                                        toast(ctx, "打不开这个链接，检查一下地址")
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
            val activeVer = remember(art.versions, verId) {
                art.versions.firstOrNull { it.id == verId } ?: art.primary
            }
            val activeFileSize by produceState("", activeVer?.blob, activeVer?.ext) {
                value = withContext(Dispatchers.IO) {
                    val n = activeVer?.let { lib.blob(it)?.length() } ?: 0L
                    formatFileSize(n)
                }
            }
            if (activeVer != null) {
                HairLine(color = OutlineSoft)
                // 文件规格三栏参数带：居中短竖线分隔，比贯通格线更轻盈
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(start = 16.dp, end = 10.dp),
                    ) {
                        Text("文件大小", style = T.micro, color = Muted, maxLines = 1)
                        Spacer(Modifier.height(Space.xs))
                        Text(
                            activeFileSize.ifBlank { "—" },
                            style = T.bodySm,
                            color = if (activeFileSize.isBlank()) Muted else Paper,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(Modifier.width(1.dp).height(24.dp).background(OutlineSoft))
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp),
                    ) {
                        Text("图片尺寸", style = T.micro, color = Muted, maxLines = 1)
                        Spacer(Modifier.height(Space.xs))
                        Text(
                            if (activeVer.w > 0 && activeVer.h > 0) "${activeVer.w}×${activeVer.h}" else "—",
                            style = T.bodySm,
                            color = if (activeVer.w > 0 && activeVer.h > 0) Paper else Muted,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(Modifier.width(1.dp).height(24.dp).background(OutlineSoft))
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(start = 12.dp, end = 16.dp),
                    ) {
                        Text("文件格式", style = T.micro, color = Muted, maxLines = 1)
                        Spacer(Modifier.height(Space.xs))
                        val extText = activeVer.ext.uppercase().takeIf { it.isNotBlank() }
                        if (extText != null) {
                            Text(
                                extText,
                                style = T.micro,
                                color = Paper,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(CHigh)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        } else {
                            Text("—", style = T.bodySm, color = Muted, maxLines = 1)
                        }
                    }
                }
            }
            HairLine(color = OutlineSoft)
            // 铭牌：左侧文件夹，右侧短竖线隔开世界观（靠右对齐、可点筛选），已导出版本提供「在相册中打开」，最右箭头展开 ULID。
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { showMeta = !showMeta }
                    // 上下 14dp：这行是票据卡的收尾，贴着下一个区块太紧会显得"没写完"（2026-11-21）
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (world != null) {
                    DynamicSplitMetadataRow(
                        modifier = Modifier.weight(1f),
                        minGap = 8.dp,
                        leftBias = 0.65f,
                        left = {
                            Text(
                                "文件夹：$folderName",
                                style = T.micro,
                                color = Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        divider = {
                            Box(
                                Modifier
                                    .width(1.dp)
                                    .height(12.dp)
                                    .background(OutlineSoft),
                            )
                        },
                        right = {
                            Text(
                                "世界观：$world",
                                style = T.micro,
                                color = if (worldClickable) OnMid else Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.End,
                                modifier = if (worldClickable) {
                                    Modifier.clickable { onFilterWorld(worldId) }
                                } else {
                                    Modifier
                                },
                            )
                        },
                    )
                } else {
                    Text(
                        "文件夹：$folderName",
                        style = T.micro,
                        color = Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                val targetFile = exportedFile
                if (targetFile != null) {
                    Spacer(Modifier.width(Space.s))
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CardBg)
                            .border(0.8.dp, Outline, RoundedCornerShape(50))
                            .clickable {
                                scope.launch {
                                    val uri = withContext(Dispatchers.IO) { GalleryOpen.uriOf(ctx, targetFile) }
                                    when {
                                        uri == null -> toast(ctx, "系统图库还没索引到这个文件，稍后再试")
                                        !GalleryOpen.open(ctx, uri) -> toast(ctx, "没有能打开图片的应用")
                                    }
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text("在相册中打开", style = T.micro, color = OnMid, maxLines = 1)
                        GIcon(GI.External, OnMid, size = 13.dp, strokeWidth = 1.7f)
                    }
                    Spacer(Modifier.width(Space.xs))
                } else {
                    Spacer(Modifier.width(Space.s))
                }
                GIcon(
                    GI.ChevronDown,
                    Muted,
                    size = 14.dp,
                    strokeWidth = 1.8f,
                    modifier = Modifier.rotate(if (showMeta) 180f else 0f),
                )
            }
            if (showMeta) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            clip.setText(AnnotatedString(art.id))
                            toast(ctx, "完整 ULID 已复制")
                        }
                        .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "ULID: ${art.id}",
                        style = T.num,
                        color = Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(Space.s))
                    Text(
                        "复制",
                        style = T.micro,
                        color = OnMid,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CHigh)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }

        // 备注：填了就要看得见，**不截行**（编辑页能写 500 字，这里就得能全显示）。
        // 只有「一键复制」那颗按钮可点 —— 整块可点会和"想滚动页面"抢手势，
        // 而且随手一滑就复制成功，反而莫名其妙（2026-11-21 用户要求）。
        if (art.note.isNotBlank()) {
            Spacer(Modifier.height(Space.l))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CardBg)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("备注", style = T.micro, color = Muted)
                    Spacer(Modifier.weight(1f))
                    Text(
                        "一键复制",
                        style = T.micro,
                        color = OnMid,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CHigh)
                            .border(1.dp, Outline, RoundedCornerShape(50))
                            .clickable {
                                clip.setText(AnnotatedString(art.note))
                                toast(ctx, "备注已复制")
                            }
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Spacer(Modifier.height(Space.s))
                Text(
                    art.note,
                    style = T.bodySm,
                    color = OnMid,
                )
            }
        }

        // ── 关联条目卡片（按对方条目合并去重，消除「出链 / 反向链接」双重展示冗余） ──
        val mergedLinks = remember(outgoingLinks, backlinks, folders) {
            mergeResolvedLinks(outgoingLinks, backlinks, folders)
        }
        val totalLinks = mergedLinks.size
        Spacer(Modifier.height(Space.l))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(CardBg)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (totalLinks == 0) "关联条目" else "关联条目 · $totalLinks",
                    style = T.micro,
                    color = Muted,
                    modifier = Modifier.weight(1f),
                )
                if (totalLinks > 0) {
                    Text(
                        "查看全部 ›",
                        style = T.micro,
                        color = OnMid,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CHigh)
                            .border(0.8.dp, Outline, RoundedCornerShape(50))
                            .clickable { onOpenLinksView(art.id) }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    "＋关联",
                    style = T.micro,
                    color = Accent,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AccentC)
                        .border(1.dp, AccentC2, RoundedCornerShape(50))
                        .clickable { onPickSource(art.id) }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            if (totalLinks == 0) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "可关联设定图、公式立绘、制品、捏人、表格或任意条目",
                    style = T.micro,
                    color = Muted,
                )
            } else {
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    items(mergedLinks, key = { it.art.id }) { link ->
                        val d = link.art
                        val pv = d.primary
                        Box(
                            Modifier
                                .size(width = 72.dp, height = 88.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CHigh)
                                .border(0.8.dp, Outline, RoundedCornerShape(10.dp))
                                .combinedClickable(
                                    onClick = { onOpenArt(d.id) },
                                    onLongClick = if (root != null) ({ editingLink = link }) else null,
                                ),
                        ) {
                            if (pv != null) {
                                AsyncImage(
                                    model = lib.thumb(pv),
                                    contentDescription = d.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            val lblText = link.label.ifBlank { if (root != null) "设标签" else "" }
                            if (lblText.isNotBlank()) {
                                Text(
                                    lblText,
                                    style = T.micro,
                                    color = if (link.outgoing) Accent else Mint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(4.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (ThemeState.palette.isDark) Ink60 else CardBg.copy(alpha = 0.92f))
                                        .then(
                                            if (root != null) Modifier.clickable { editingLink = link }
                                            else Modifier
                                        )
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                            if (root != null) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(3.dp)
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(Ink60)
                                        .clickable { pendingUnlink = link },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    GIcon(GI.Close, Paper, size = 10.dp, strokeWidth = 2.2f)
                                }
                            }
                        }
                    }
                }
            }
        }

    }

    editingLink?.let { link ->
        val (initLeft, initRight) = remember(art, link, folders) {
            resolveEditInitialLabels(art, link, folders)
        }
        LinkRelationDialog(
            sourceArts = listOf(art),
            targetArts = listOf(link.art),
            lib = lib,
            allArts = allArts,
            folders = folders,
            initialLeftLabel = initLeft,
            initialRightLabel = initRight,
            title = "修改关联标签",
            confirmText = "保存",
            onDismiss = { editingLink = null },
            onConfirm = { leftLabelForSelf, rightLabelForOther ->
                editingLink = null
                onEditLinkLabel(art.id, link.art.id, rightLabelForOther, false, leftLabelForSelf)
            },
        )
    }

    pendingUnlink?.let { link ->
        ConfirmUnlinkDialog(
            fromArt = art,
            toArt = link.art,
            label = link.label,
            onDismiss = { pendingUnlink = null },
            onConfirm = {
                pendingUnlink = null
                onRemoveLink(art.id, link.art.id)
            },
        )
    }

    if (demoLinkTip) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { demoLinkTip = false },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("演示功能说明", style = T.titleSm, color = Paper) },
            text = {
                Text(
                    "此为演示功能，在真实图库中可以填入画师主页并按下此按钮直接跳转",
                    style = T.bodySm,
                    color = OnMid,
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { demoLinkTip = false }) {
                    Text("知道了", style = T.body, color = Accent)
                }
            },
        )
    }
}

/**
 * 底部信息面板，可收起。
 * - 收起：把手 + 标题 + 一行摘要（日期 · 价格 · 版本数），屏幕几乎全留给图。
 * - 展开：表单字段 + 标签 + 版本条 + 操作。
 * 手势：在面板上向上拖 = 展开，向下拖 = 收起；点把手 / 标题 / 箭头也能切。
 * 面板本身刻意不做 scrollable，避免和 VerticalPager（切换下一张）抢手势。
 */
@Composable
private fun MetaChip(
    text: String,
    color: Color,
    bg: Color = CHigh,
    onClick: (() -> Unit)? = null,
) {
    Text(
        text,
        style = T.label,
        color = color,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .then(
                if (onClick != null) Modifier.border(1.dp, Outline, RoundedCornerShape(8.dp)).clickable(onClick = onClick)
                else Modifier
            )
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

/**
 * 方案 A：动态借位两栏宽度分配。
 * - 两边自然宽度之和 ≤ budget：各拿自然宽度 + 平分余量（实测仍按 minWidth = 0 紧贴内容），互不截断；
 * - 仅一侧较短（≤ 其倾向配额）：短侧完整展示，剩余空间全部借给长侧；
 * - 两侧都超配额：按 [leftBias]（默认 65% / 35%）切分，确保双方都有保底宽度。
 */
internal fun computeDynamicSplitWidths(
    budget: Int,
    leftNatural: Int,
    rightNatural: Int,
    leftBias: Float = 0.65f,
): Pair<Int, Int> {
    if (budget <= 0) return 0 to 0
    val ln = leftNatural.coerceAtLeast(0)
    val rn = rightNatural.coerceAtLeast(0)
    if (ln + rn <= budget) {
        val spare = budget - ln - rn
        val leftMax = ln + spare / 2
        return leftMax to (budget - leftMax)
    }
    val preferredLeft = (budget * leftBias).toInt().coerceIn(0, budget)
    val preferredRight = budget - preferredLeft
    return when {
        rn <= preferredRight -> (budget - rn) to rn
        ln <= preferredLeft -> ln to (budget - ln)
        else -> preferredLeft to preferredRight
    }
}

/** 根据实测宽高计算竖线与右侧文字的 X 坐标：右侧贴边对齐，竖线自动居中在两段文字的空隙正中。 */
internal fun computeDynamicSplitPlacement(
    totalWidth: Int,
    leftWidth: Int,
    dividerWidth: Int,
    rightWidth: Int,
): Pair<Int, Int> {
    val rightX = (totalWidth - rightWidth).coerceAtLeast(0)
    val gapSpan = rightX - leftWidth
    val dividerX = if (gapSpan >= dividerWidth) {
        leftWidth + (gapSpan - dividerWidth) / 2
    } else {
        leftWidth.coerceIn(0, (totalWidth - dividerWidth).coerceAtLeast(0))
    }
    return dividerX to rightX
}

/**
 * 详情票据卡底部的「左侧文件夹 · 动态居中竖线 · 右侧世界观」单行布局。
 * 替代固定 50/50 权重，短世界观会把空位完整借给长文件夹，仅在双侧均超长时按 [leftBias] 保底分配。
 */
@Composable
private fun DynamicSplitMetadataRow(
    left: @Composable () -> Unit,
    divider: @Composable () -> Unit,
    right: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    minGap: Dp = 8.dp,
    leftBias: Float = 0.65f,
) {
    Layout(
        modifier = modifier,
        content = {
            left()
            divider()
            right()
        },
    ) { measurables, constraints ->
        require(measurables.size == 3)
        val leftM = measurables[0]
        val divM = measurables[1]
        val rightM = measurables[2]

        val minGapPx = minGap.roundToPx()
        val divP = divM.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val leftNatural = leftM.maxIntrinsicWidth(constraints.maxHeight).coerceAtLeast(0)
        val rightNatural = rightM.maxIntrinsicWidth(constraints.maxHeight).coerceAtLeast(0)

        val totalW = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            leftNatural + rightNatural + divP.width + minGapPx * 2
        }
        val contentBudget = (totalW - divP.width - minGapPx * 2).coerceAtLeast(0)
        val (leftMaxW, rightMaxW) = computeDynamicSplitWidths(
            budget = contentBudget,
            leftNatural = leftNatural,
            rightNatural = rightNatural,
            leftBias = leftBias,
        )

        val leftP = leftM.measure(
            Constraints(minWidth = 0, maxWidth = leftMaxW, minHeight = 0, maxHeight = constraints.maxHeight),
        )
        val rightP = rightM.measure(
            Constraints(minWidth = 0, maxWidth = rightMaxW, minHeight = 0, maxHeight = constraints.maxHeight),
        )
        val height = maxOf(leftP.height, divP.height, rightP.height)
            .coerceIn(constraints.minHeight, constraints.maxHeight)

        val (dividerX, rightX) = computeDynamicSplitPlacement(
            totalWidth = totalW,
            leftWidth = leftP.width,
            dividerWidth = divP.width,
            rightWidth = rightP.width,
        )

        layout(totalW, height) {
            leftP.placeRelative(0, (height - leftP.height) / 2)
            divP.placeRelative(dividerX, (height - divP.height) / 2)
            rightP.placeRelative(rightX, (height - rightP.height) / 2)
        }
    }
}
