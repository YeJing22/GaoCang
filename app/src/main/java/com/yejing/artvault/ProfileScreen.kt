package com.yejing.artvault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.RoundIconButton
import com.yejing.artvault.ui.component.SectionLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 我的：库位置、授权、网格密度、关于。原来挤在标题栏右上角的东西都搬到这里。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(
    root: File?,
    demo: Boolean,
    hasPerm: Boolean,
    count: Int,
    onPickRoot: () -> Unit,
    onGrant: () -> Unit,
    mirrorBusy: Boolean = false,
    mirrorCount: Int = 0,
    mirrorDone: Int = 0,
    mirrorTotal: Int = 0,
    onSyncMirror: () -> Unit = {},
    mirrorPolicies: Map<String, MirrorFolderPolicy> = emptyMap(),
    mirrorAutoCleanExtra: Boolean = false,
    onMirrorAutoCleanExtra: (Boolean) -> Unit = {},
    onOpenMirrorRules: () -> Unit = {},
    onOpenMirrorPreview: () -> Unit = {},
    onRefreshMirrorCount: () -> Unit = {},
    nameFields: List<String> = Mirror.DEFAULT_FIELDS.map { it.name },
    onNameFields: (List<String>) -> Unit = {},
    /** 回收站里的整槽数与被删的单个版本数（R6 起分开显示，比一个总数更有信息量） */
    trashSlots: Int = 0,
    trashVersions: Int = 0,
    onOpenTrash: () -> Unit = {},
    onOpenQuarantine: () -> Unit = {},
    quarantineTick: Int = 0,
    onOpenHistory: () -> Unit = {},
    onOpenDoctor: () -> Unit = {},
    onOpenSimilar: () -> Unit = {},
    onOpenVisionIndex: () -> Unit = {},
    onOpenFolderScan: (() -> Unit)? = null,
    lib: Library? = null,
    arts: List<Art> = emptyList(),
    tax: Taxonomy? = null,
    artists: ArtistBook? = null,
    tags: TagBook? = null,
    folders: FolderBook? = null,
    names: VaultNames? = null,
    petLabel: String = "附属",
    onPetLabel: (String) -> Unit = {},
    autoFoldRoleTagGroups: Boolean = true,
    onAutoFoldRoleTagGroups: (Boolean) -> Unit = {},
    onTagsChanged: () -> Unit = {},
    themePreset: ThemePreset = ThemePreset.WarmPaper,
    onThemePreset: (ThemePreset) -> Unit = {},
    autoPlayGif: Boolean = true,
    onAutoPlayGif: (Boolean) -> Unit = {},
    hidePrices: Boolean = false,
    onHidePrices: (Boolean) -> Unit = {},
    expandVersions: Boolean = false,
    onExpandVersions: (Boolean) -> Unit = {},
    showCardTitle: Boolean = true,
    showFilmstrip: Boolean = true,
    onOpenCardDisplay: () -> Unit = {},
    onOpenStats: () -> Unit = {},
    onOpenGaps: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var showNameFields by remember { mutableStateOf(false) }
    var showPurge by remember { mutableStateOf(false) }
    var showPurgeDelete by remember { mutableStateOf(false) }
    var showPetLabel by remember { mutableStateOf(false) }
    var editingScopeGroup by remember { mutableStateOf<TagGroup?>(null) }
    var scopeRefreshTick by remember { mutableIntStateOf(0) }
    var senseDebugDump by remember { mutableStateOf(Prefs(ctx).senseDebugDump) }
    var showPrivacy by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }
    var subPage by remember { mutableStateOf<ProfileSub?>(null) }
    var crashText by remember { mutableStateOf<String?>(null) }
    var crashTick by remember { mutableIntStateOf(0) }
    val hasCrash = remember(crashTick) { CrashLog.read(ctx) != null }
    var exportingCsv by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var verifyReport by remember { mutableStateOf<Mirror.VerifyReport?>(null) }
    var purgeTick by remember { mutableIntStateOf(0) }
    val versionName = remember(ctx) {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "—"
    }

    // 无障碍服务开没开。只能在系统设置里改，本页一直活着 —— 不主动刷新就还是旧状态
    var senseTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_RESUME) senseTick++
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val senseOn = remember(senseTick) { ScreenSenseService.isEnabled(ctx) }

    // 库体积：只算 blobs（原图），thumbs 是可重建的缓存，算进去会让人误以为库很大。
    // 两千张图要 walk 一次，所以放 IO 线程；这个页面每次切进来重新组合，数字自然是新的。
    val libSize by produceState(0L, root) {
        value = withContext(Dispatchers.IO) {
            val dir = root?.let { File(it, "blobs") }
            dir?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
        }
    }
    // 还能撤几步。读的是 undo/ 目录里已完成的记录，很轻（几条 JSON）
    val undoSteps by produceState(0, root) {
        value = withContext(Dispatchers.IO) {
            root?.let { r -> OperationJournal.history(r).count { it.done } } ?: 0
        }
    }

    fun sizeText(n: Long): String = formatFileSize(n).ifBlank { "—" }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 10.dp, bottom = 12.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Text("我的", style = T.display, color = Paper)
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 3.dp)) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (demo) Accent else Mint),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "${if (demo) "演示数据" else "本地库"} · $count 件 · ${sizeText(libSize)}",
                        style = T.micro,
                        color = Muted,
                    )
                }
            }
        }
        HairLine(color = OutlineSoft)

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 118.dp + navBottom)
        ) {
            Spacer(Modifier.height(14.dp))

            // ── 账本与待整理快捷入口（从底栏与首屏移至此处的显眼位置）──
            val totalSpend = remember(arts) { arts.countedOnly().sumOf { it.priceTotal ?: 0L } }
            val gapTotal = remember(arts) { arts.countedOnly().gapCount() }
            SubGroupCard {
                SettingRow(
                    "账本与回顾",
                    sub = if (hidePrices) "金额已隐藏 · 共 $count 件稿件" else "累计约稿 ¥$totalSpend · 共 $count 件",
                    trailing = { ValuePill("查看 ›") },
                    onClick = onOpenStats,
                )
                HairLine(color = OutlineSoft)
                SettingRow(
                    "待整理稿件",
                    sub = if (gapTotal > 0) "画师 / 角色 / 标签 / 价格等待补齐" else "所有稿件均已整理完整",
                    trailing = { ValuePill(if (gapTotal > 0) "$gapTotal 件 ›" else "已完成") },
                    onClick = onOpenGaps,
                )
            }

            Spacer(Modifier.height(12.dp))

            // ── 库状态（Bento 主卡）──
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CardBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (demo) Accent else Mint)
                    )
                    Spacer(Modifier.width(Space.s))
                    Text(
                        if (demo) "演示数据" else "本地库",
                        style = T.body,
                        color = if (demo) Accent else Mint,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.weight(1f))
                    Text("$count 件 · ${sizeText(libSize)}", style = T.num, color = Muted)
                }
                Spacer(Modifier.height(10.dp))
                // 路径常常比屏幕宽（/storage/emulated/0/<dir>/ArtVault），两行省略会看不全，
                // 而且这行字是「我到底在改哪个库」的唯一凭据 —— 给它一块底、允许横向拖。
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(AppShapes.extraSmall)
                        .background(Ink)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        root?.absolutePath ?: "还没有选择库目录",
                        style = T.num,
                        color = OnMid,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.s),
                    verticalArrangement = Arrangement.spacedBy(Space.s),
                ) {
                    ChipPill("更换库目录", onClick = onPickRoot)
                    if (onOpenFolderScan != null && root != null && !demo) {
                        ChipPill("从本地文件夹批量入库", onClick = onOpenFolderScan)
                    }
                    if (!hasPerm) ChipPill("去授权", selected = true, onClick = onGrant)
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "小贴士：可定期备份库内 meta/ 目录（仅几 MB），换机或误删时能保住全部账单、角色与标签。",
                    style = T.micro,
                    color = Muted,
                )
            }

            // ── 库统计 Bento 卡（4×2 网格，稿件/版本口径严格不含非稿件，若有非稿件单独注明）──
            val artVersionTotal = remember(arts) { arts.filter { it.counted }.sumOf { it.versions.size } }
            val nonArtCount = remember(arts) { arts.count { !it.counted } }
            val nonArtVerTotal = remember(arts) { arts.filter { !it.counted }.sumOf { it.versions.size } }
            val worldCount = tax?.worlds?.size ?: 0
            val roleCount = tax?.roles?.size ?: 0
            val artistCount = artists?.all?.size ?: 0
            val tagCount = tags?.all?.size ?: 0
            val folderCount = folders?.all?.size ?: 0
            val trashTotal = trashSlots + trashVersions
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CardBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth()) {
                    ProfileStatCell("$count", "稿件", Modifier.weight(1f))
                    ProfileStatCell("$artVersionTotal", "稿件版本", Modifier.weight(1f))
                    ProfileStatCell("$worldCount", "世界观", Modifier.weight(1f))
                    ProfileStatCell("$roleCount", "角色", Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth()) {
                    ProfileStatCell("$artistCount", "画师", Modifier.weight(1f))
                    ProfileStatCell("$tagCount", "标签", Modifier.weight(1f))
                    ProfileStatCell("$folderCount", "文件夹", Modifier.weight(1f))
                    ProfileStatCell("$trashTotal", "回收站", Modifier.weight(1f))
                }
                if (nonArtCount > 0) {
                    HairLine(color = OutlineSoft)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("非稿件（制品 / 制图等）", style = T.micro, color = Muted, modifier = Modifier.weight(1f))
                        Text("$nonArtCount 件 · $nonArtVerTotal 版", style = T.num, color = OnMid)
                    }
                }
            }

            SectionLabel("显示偏好")
            SubGroupCard {
                SettingRow(
                    "主题配色",
                    trailing = { ValuePill("${themePreset.label} ›") },
                    onClick = { subPage = ProfileSub.Theme },
                )
                HairLine(color = OutlineSoft)
                val displaySummary = buildList {
                    if (!showCardTitle) add("隐藏标题")
                    if (hidePrices) add("隐藏金额")
                    if (!showFilmstrip) add("关胶片条")
                    if (expandVersions) add("摊开版本")
                }.joinToString(" · ").ifEmpty { "默认" }
                SettingRow(
                    "卡片与列表显示",
                    sub = "标题 / 金额 / 胶片条 / 摊开版本",
                    trailing = { ValuePill("$displaySummary ›") },
                    onClick = onOpenCardDisplay,
                )
                HairLine(color = OutlineSoft)
                SettingRow(
                    "详情页自动播放 GIF",
                    trailing = { CompactSwitch(checked = autoPlayGif) },
                    onClick = { onAutoPlayGif(!autoPlayGif) },
                )
            }

            SectionLabel("录入与分类")
            SubGroupCard {
                SettingRow(
                    "屏幕取字",
                    sub = "无障碍服务 · 手动点悬浮球读一次",
                    trailing = { ValuePill(if (senseOn) "已开启 ›" else "未开启 ›") },
                    onClick = { subPage = ProfileSub.ScreenSense },
                )
                HairLine(color = OutlineSoft)
                SettingRow(
                    "附属角色标签",
                    sub = "附属角色在角色页显示的自定义文字",
                    trailing = { ValuePill("$petLabel ›") },
                    onClick = { showPetLabel = true },
                )
                HairLine(color = OutlineSoft)
                SettingRow(
                    "标签分组与选标联动",
                    sub = "选标时按角色分组折叠",
                    trailing = {
                        ValuePill(if (autoFoldRoleTagGroups) "联动折叠 ›" else "全部展开 ›")
                    },
                    onClick = { subPage = ProfileSub.TagGapRules },
                )
            }

            SectionLabel("相册同步")
            SubGroupCard {
                SettingRow(
                    "相册与导出",
                    sub = "按文件夹分目录摊开，一个版本一张",
                    trailing = {
                        ValuePill(
                            when {
                                mirrorBusy && mirrorTotal > 0 -> "$mirrorDone / $mirrorTotal ›"
                                mirrorBusy -> "同步中… ›"
                                mirrorCount > 0 -> "$mirrorCount 个文件 ›"
                                else -> "未同步 ›"
                            }
                        )
                    },
                    onClick = { subPage = ProfileSub.AlbumExport },
                )
            }

            SectionLabel("历史与恢复")
            SubGroupCard {
                SettingRow(
                    "操作历史",
                    sub = "编辑与合并 · 本机最近 ${OperationJournal.KEEP} 步",
                    trailing = { ValuePill(if (undoSteps > 0) "可撤 $undoSteps 步 ›" else "暂无 ›") },
                    enabled = root != null,
                    onClick = if (root != null) onOpenHistory else null,
                )
                HairLine(color = OutlineSoft)
                SettingRow(
                    "回收站",
                    sub = "主动删除的稿件和版本",
                    trailing = {
                        ValuePill(
                            when {
                                trashSlots == 0 && trashVersions == 0 -> "空 ›"
                                trashVersions == 0 -> "$trashSlots 槽 ›"
                                trashSlots == 0 -> "$trashVersions 个版本 ›"
                                else -> "$trashSlots 槽 · $trashVersions 版 ›"
                            }
                        )
                    },
                    enabled = root != null,
                    onClick = if (root != null) onOpenTrash else null,
                )
            }

            SectionLabel("索引与维护")
            SubGroupCard {
                SettingRow(
                    "视觉识别与索引",
                    sub = "色卡找图与离线 OCR 图上文字识别",
                    trailing = { ValuePill("管理 ›") },
                    enabled = lib != null && arts.isNotEmpty(),
                    onClick = if (lib != null && arts.isNotEmpty()) onOpenVisionIndex else null,
                )
                HairLine(color = OutlineSoft)
                SettingRow(
                    "相似 / 重复图检测",
                    sub = "纯本地感知哈希，揪出转发压缩或微裁导致的疑似重图",
                    trailing = { ValuePill("扫描 ›") },
                    enabled = lib != null && arts.size >= 2,
                    onClick = if (lib != null && arts.size >= 2) onOpenSimilar else null,
                )
                HairLine(color = OutlineSoft)
                SettingRow(
                    "维护与清理",
                    sub = "一致性体检、无效图片清理与崩溃日志",
                    trailing = { ValuePill(if (hasCrash) "有崩溃日志 ›" else "工具 ›", warn = hasCrash) },
                    onClick = { subPage = ProfileSub.Maintenance },
                )
            }

            SectionLabel("关于")
            SubGroupCard {
                SettingRow(
                    "关于稿仓",
                    sub = "版本信息、开源协议与隐私说明",
                    trailing = { ValuePill("v$versionName ›") },
                    onClick = { subPage = ProfileSub.About },
                )
            }
        }
    }

    // ── 可复用二级页面层：说明性文字全部收敛进对应二级页，保持「我的」主页干净清爽 ──
    AppSlidePageHost(activeKey = subPage?.name, modifier = Modifier.fillMaxSize()) { subKey ->
    when (runCatching { ProfileSub.valueOf(subKey) }.getOrNull()) {
        ProfileSub.Theme -> ProfileSubPage(
            title = "主题配色",
            subtitle = "2 套浅色 + 2 套深色，切换后立即生效",
            onBack = { subPage = null },
        ) {
            val presets = ThemePreset.entries
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                presets.chunked(2).forEach { pair ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        pair.forEach { preset ->
                            val active = preset == themePreset
                            val p = preset.palette
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(CardBg)
                                    .border(
                                        width = if (active) 1.5.dp else 1.dp,
                                        color = if (active) Accent else OutlineSoft,
                                        shape = RoundedCornerShape(16.dp),
                                    )
                                    .clickable { onThemePreset(preset) }
                                    .padding(10.dp),
                            ) {
                                // 迷你界面色块预览
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(78.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(p.ink)
                                        .border(1.dp, p.outline, RoundedCornerShape(10.dp))
                                        .padding(10.dp),
                                ) {
                                    Column {
                                        Box(
                                            Modifier
                                                .fillMaxWidth(0.56f)
                                                .height(8.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(p.paper),
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Box(
                                            Modifier
                                                .fillMaxWidth(0.80f)
                                                .height(6.dp)
                                                .clip(RoundedCornerShape(3.dp))
                                                .background(p.muted),
                                        )
                                    }
                                    Row(
                                        Modifier.align(Alignment.BottomStart),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Box(Modifier.size(14.dp).clip(CircleShape).background(p.accent))
                                        Box(Modifier.size(14.dp).clip(CircleShape).background(p.amber))
                                        Box(Modifier.size(14.dp).clip(CircleShape).background(p.mint))
                                    }
                                    Box(
                                        Modifier
                                            .align(Alignment.BottomEnd)
                                            .width(42.dp)
                                            .height(24.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(p.cardBg)
                                            .border(1.dp, p.outline, RoundedCornerShape(6.dp)),
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        preset.label,
                                        style = T.body,
                                        color = Paper,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(Modifier.weight(1f))
                                    if (active) {
                                        Text(
                                            "当前",
                                            style = T.micro,
                                            color = Accent,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(AccentC)
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(preset.sub, style = T.micro, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("切换时整页配色平滑过渡，不闪白。", style = T.micro, color = Muted, modifier = Modifier.padding(horizontal = 2.dp))

            SectionLabel("预览 · 当前：${themePreset.label}")
            val sampleArt = remember(arts) { arts.firstOrNull { it.primary != null } }
            val sampleThumb = remember(sampleArt, lib) { sampleArt?.primary?.let { lib?.thumb(it) } }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CardBg)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                    .padding(14.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .width(64.dp)
                            .height(84.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CHigh)
                            .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (sampleThumb != null) {
                            AsyncImage(
                                model = sampleThumb,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text("稿", style = T.titleSm, color = Muted)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            sampleArt?.title?.ifBlank { "示例稿件" } ?: "示例稿件",
                            style = T.body,
                            color = Paper,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            ProfileMiniBadge("#插图", Accent, AccentC)
                            ProfileMiniBadge("稿件", Mint, MintC)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val pVal = sampleArt?.priceTotal
                            Text(
                                when {
                                    hidePrices -> "¥****"
                                    pVal != null -> "¥$pVal"
                                    else -> "¥2,880"
                                },
                                style = T.titleSm,
                                color = Accent,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.weight(1f))
                            ProfileMiniBadge("配色预览", OnMid, CHigh)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                HairLine(color = OutlineSoft)
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ProfileMiniBadge("主按钮", OnAccent, Accent)
                    ProfileMiniBadge("次要", Accent, AccentC)
                    ProfileMiniBadge("常规", OnMid, CHigh)
                    ProfileMiniBadge("删除", Warn, WarnC)
                    ProfileMiniBadge("¥ 价格", Accent, AccentC)
                    ProfileMiniBadge("推断", Mint, MintC)
                }
            }
        }

        ProfileSub.ScreenSense -> {
            var shizukuTick by remember { mutableIntStateOf(0) }
            var shizukuBusy by remember { mutableStateOf(false) }
            var shizukuAuto by remember { mutableStateOf(Prefs(ctx).shizukuAutoSense) }
            DisposableEffect(Unit) {
                val permListener = rikka.shizuku.Shizuku.OnRequestPermissionResultListener { reqCode, _ ->
                    if (reqCode == ShizukuSense.REQ_CODE) shizukuTick++
                }
                val binderListener = rikka.shizuku.Shizuku.OnBinderReceivedListener { shizukuTick++ }
                val deadListener = rikka.shizuku.Shizuku.OnBinderDeadListener { shizukuTick++ }
                runCatching {
                    rikka.shizuku.Shizuku.addRequestPermissionResultListener(permListener)
                    rikka.shizuku.Shizuku.addBinderReceivedListenerSticky(binderListener)
                    rikka.shizuku.Shizuku.addBinderDeadListener(deadListener)
                }
                onDispose {
                    runCatching {
                        rikka.shizuku.Shizuku.removeRequestPermissionResultListener(permListener)
                        rikka.shizuku.Shizuku.removeBinderReceivedListener(binderListener)
                        rikka.shizuku.Shizuku.removeBinderDeadListener(deadListener)
                    }
                }
            }
            val shizukuStatus = remember(shizukuTick, senseTick) { ShizukuSense.status() }

            ProfileSubPage(
                title = "屏幕取字",
                subtitle = "无障碍服务 · 手动点一次读一次",
                onBack = { subPage = null },
            ) {
                // 状态主卡
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(CardBg)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (senseOn) Mint else Muted),
                        )
                        Spacer(Modifier.width(Space.s))
                        Text(
                            if (senseOn) "无障碍服务已开启" else "无障碍服务未开启",
                            style = T.body,
                            color = Paper,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.weight(1f))
                        ProfileMiniBadge(
                            text = if (senseOn) "已开启" else "未开启",
                            fg = if (senseOn) Mint else Muted,
                            bg = if (senseOn) MintC else CHigh,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "通过无障碍服务自动填入稿件信息：仅在你手动点击悬浮球时读取一次当前屏幕文本，不会监听输入或联网。",
                        style = T.bodySm,
                        color = OnMid,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "目前仅适配米画师「我的稿件 → 点进某张稿件 → 更多」弹出的详细信息；长按悬浮球可暂时收起。",
                        style = T.micro,
                        color = Muted,
                    )
                }

                Spacer(Modifier.height(10.dp))
                // Shizuku 一键拉起 / 自动保活卡
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(CardBg)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Shizuku 免手动保活", style = T.body, color = Paper, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        when (shizukuStatus) {
                            ShizukuSense.Status.Ready -> ProfileMiniBadge("已授权", Mint, MintC)
                            ShizukuSense.Status.NeedPermission -> ProfileMiniBadge("待授权", Amber, AmberC)
                            ShizukuSense.Status.Unavailable -> ProfileMiniBadge("未运行", Muted, CHigh)
                        }
                    }
                    Text(
                        "部分系统在关闭 App 后会自动关掉无障碍。授权 Shizuku 后，可一键开启/关闭无障碍，并在每次打开稿仓时自动恢复悬浮球，无需再反复去系统设置里找。",
                        style = T.micro,
                        color = Muted,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        when (shizukuStatus) {
                            ShizukuSense.Status.Unavailable -> {
                                ChipPill("重新检测 Shizuku") {
                                    shizukuTick++
                                    if (ShizukuSense.status() == ShizukuSense.Status.Unavailable) {
                                        toast(ctx, "未检测到 Shizuku 服务，请先在 Shizuku App 中启动服务")
                                    }
                                }
                            }
                            ShizukuSense.Status.NeedPermission -> {
                                ChipPill("申请 Shizuku 授权", selected = true) {
                                    ShizukuSense.requestPermission()
                                }
                            }
                            ShizukuSense.Status.Ready -> {
                                if (!senseOn) {
                                    ChipPill(if (shizukuBusy) "开启中…" else "用 Shizuku 一键开启", selected = true) {
                                        if (shizukuBusy) return@ChipPill
                                        shizukuBusy = true
                                        scope.launch {
                                            val ok = ShizukuSense.enableScreenSense(ctx)
                                            if (ok) {
                                                shizukuAuto = true
                                                Prefs(ctx).shizukuAutoSense = true
                                                kotlinx.coroutines.delay(250)
                                                senseTick++
                                                toast(ctx, "已通过 Shizuku 开启屏幕取字")
                                            } else {
                                                toast(ctx, "Shizuku 开启失败，请检查 Shizuku 服务状态")
                                            }
                                            shizukuBusy = false
                                        }
                                    }
                                } else {
                                    ChipPill(if (shizukuBusy) "关闭中…" else "用 Shizuku 一键关闭") {
                                        if (shizukuBusy) return@ChipPill
                                        shizukuBusy = true
                                        scope.launch {
                                            val ok = ShizukuSense.disableScreenSense(ctx)
                                            if (ok) {
                                                kotlinx.coroutines.delay(250)
                                                senseTick++
                                                toast(ctx, "已关闭屏幕取字")
                                            } else {
                                                toast(ctx, "关闭失败")
                                            }
                                            shizukuBusy = false
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (shizukuStatus == ShizukuSense.Status.Ready) {
                        HairLine(color = OutlineSoft)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    val next = !shizukuAuto
                                    shizukuAuto = next
                                    Prefs(ctx).shizukuAutoSense = next
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("启动稿仓时自动拉起屏幕取字", style = T.bodySm, color = Paper)
                                Text("检测到无障碍被系统关闭时自动恢复", style = T.micro, color = Muted)
                            }
                            Spacer(Modifier.width(Space.s))
                            CompactSwitch(checked = shizukuAuto)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                // 悬浮球说明卡
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(CardBg)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Accent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("取", color = OnAccent, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("悬浮球", style = T.body, color = Paper, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(2.dp))
                            Text("点一下读屏 · 长按收起 · 可拖动 · 详情页里球上变「记」", style = T.micro, color = Muted)
                        }
                        if (senseOn) {
                            ChipPill("重新显示", selected = true) {
                                ScreenSenseService.requestShowBall(ctx)
                                toast(ctx, "已重新显示悬浮球")
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ProfileMiniBadge("✓ 读到了", Mint, MintC)
                        ProfileMiniBadge("? 没认出", OnMid, CHigh)
                        ProfileMiniBadge("✕ 读不到界面", Warn, WarnC)
                        ProfileMiniBadge("0 空界面", OnMid, CHigh)
                    }
                }

                if (!senseOn && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    Spacer(Modifier.height(10.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(AmberC)
                            .border(1.dp, Amber.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "Android 13+ 手动开启提示：若系统无障碍开关置灰并提示「受限设置」，可直接使用上方 Shizuku 一键开启，或进入应用信息页点右上角 ⋮ 选择「允许受限设置」后再手动开启。",
                            style = T.micro,
                            color = Paper,
                        )
                        ChipPill("前往应用信息", selected = true) {
                            runCatching {
                                ctx.startActivity(
                                    android.content.Intent(
                                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        android.net.Uri.fromParts("package", ctx.packageName, null),
                                    ),
                                )
                            }.onFailure {
                                toast(ctx, "无法打开应用信息页，请在系统设置→应用管理中手动打开")
                            }
                        }
                    }
                }

                SectionLabel("调试与设置")
                SubGroupCard {
                    SettingRow(
                        "保存未识别调试快照 (.debug)",
                        sub = "仅排查识别规则时开启，只留最近 5 份",
                        trailing = { CompactSwitch(checked = senseDebugDump) },
                        onClick = {
                            val next = !senseDebugDump
                            senseDebugDump = next
                            Prefs(ctx).senseDebugDump = next
                        },
                    )
                    HairLine(color = OutlineSoft)
                    SettingRow(
                        "无障碍设置",
                        sub = if (senseOn) "已开启 · 可随时关闭" else "前往系统无障碍中开启「稿仓屏幕取字」",
                        trailing = { ValuePill(if (senseOn) "前往 ›" else "去开启 ›") },
                        onClick = { ScreenSenseService.openSettings(ctx) },
                    )
                }
            }
        }

        ProfileSub.TagGapRules -> ProfileSubPage(
            title = "标签分组与选标联动",
            subtitle = "配置分组适用角色与选标签时的自动折叠行为",
            onBack = { subPage = null },
        ) {
            val groupList = remember(tags?.groups, scopeRefreshTick) { tags?.groups.orEmpty() }

            SectionLabel("角色专属分组联动模式")
            SubGroupCard {
                SettingRow(
                    "联动折叠（推荐）",
                    sub = "在编辑、建档与批量赋值选标签时，自动折叠非当前出场角色的专属标签分组（仍可手动点开）。",
                    trailing = {
                        if (autoFoldRoleTagGroups) ValuePill("当前使用")
                    },
                    onClick = { onAutoFoldRoleTagGroups(true) },
                )
                HairLine(color = OutlineSoft)
                SettingRow(
                    "始终同权展开",
                    sub = "选标签与筛选面板始终展开全部标签分组，不按出场角色自动折叠。",
                    trailing = {
                        if (!autoFoldRoleTagGroups) ValuePill("当前使用")
                    },
                    onClick = { onAutoFoldRoleTagGroups(false) },
                )
            }

            Spacer(Modifier.height(14.dp))
            SectionLabel("标签分组适用角色范围")
            if (groupList.isEmpty()) {
                SubGroupCard {
                    SettingRow(
                        "还没有创建标签分组",
                        sub = "可在「分类 → 标签」中新建分组，再为角色专属标签设置适用角色；复杂组合查漏请使用筛选面板的「高级条件」与同步预设。",
                    )
                }
            } else {
                SubGroupCard {
                    groupList.forEachIndexed { idx, g ->
                        if (idx > 0) HairLine(color = OutlineSoft)
                        val scopeLabel = if (g.roleIds.isEmpty()) {
                            "全局通用 ›"
                        } else {
                            val rNames = tax?.let { tx -> g.roleIds.mapNotNull { tx.roleName(it) } }.orEmpty()
                            val joined = rNames.joinToString("·").ifBlank { "${g.roleIds.size}个角色" }
                            "仅:$joined ›"
                        }
                        SettingRow(
                            title = g.name,
                            trailing = { ValuePill(scopeLabel) },
                            onClick = if (tags?.writable == true && tax != null) {
                                { editingScopeGroup = g }
                            } else null,
                        )
                    }
                }
            }
        }
        ProfileSub.AlbumExport -> {
            var diskTick by remember { mutableIntStateOf(0) }
            var confirmCleanExtra by remember { mutableStateOf<List<String>?>(null) }
            var cleaningExtra by remember { mutableStateOf(false) }
            var confirmTemp by remember { mutableStateOf<TempExport.Stats?>(null) }
            var clearingTemp by remember { mutableStateOf(false) }
            val tempStats by produceState(TempExport.Stats(), diskTick) {
                value = TempExport.stats(ctx)
            }

            // 每次进入「相册与导出」自动轻量对账：剔除已被手动删除的文件记录，确保进度与统计真实反映磁盘现状
            androidx.compose.runtime.LaunchedEffect(root, diskTick) {
                if (root != null) {
                    val dropped = withContext(Dispatchers.IO) { Mirror.reconcileManifest(root) }
                    if (dropped > 0) onRefreshMirrorCount()
                }
            }

            val plannedTotal = remember(arts, mirrorPolicies) {
                arts.sumOf { a ->
                    when (Mirror.effectivePolicy(Mirror.folderKeyOf(a), a.kind == ArtKind.NonArt, mirrorPolicies)) {
                        MirrorFolderPolicy.ALL_VERSIONS -> a.versions.size
                        MirrorFolderPolicy.PRIMARY_ONLY -> if (a.primary != null) 1 else 0
                        MirrorFolderPolicy.EXCLUDE -> 0
                    }
                }
            }
            val exportedByKind by produceState(0 to 0, root, arts, mirrorCount, mirrorBusy, diskTick) {
                value = if (root == null) 0 to 0 else withContext(Dispatchers.IO) {
                    Mirror.exportedCountsByKind(root, arts)
                }
            }
            val artExported = exportedByKind.first
            val nonArtExported = exportedByKind.second
            val totalExported = artExported + nonArtExported
            val unexported = (plannedTotal - totalExported).coerceAtLeast(0)
            val progressFrac = if (plannedTotal > 0) (totalExported.toFloat() / plannedTotal).coerceIn(0f, 1f) else 0f
            val folderBreakdown by produceState(emptyList<Pair<String, Int>>(), root, mirrorCount, mirrorBusy, diskTick) {
                value = if (root == null) emptyList() else withContext(Dispatchers.IO) { Mirror.folderCounts(root) }
            }
            val activeFields = remember(nameFields) { Mirror.fieldsOf(nameFields) }
            val previewName = remember(activeFields) {
                activeFields.joinToString("_") { it.sample }.let { if (it.isBlank()) "（空）" else "$it.png" }
            }
            val ruleSummary = remember(folders?.all, mirrorPolicies) {
                val fBook = folders
                if (fBook == null) "管理规则"
                else {
                    val keys = fBook.artworkFolders.map { it.id to false } +
                        (Mirror.KEY_UNSORTED_ART to false) +
                        fBook.nonArtFolders.map { it.id to true }
                    var allN = 0
                    var priN = 0
                    var excN = 0
                    keys.forEach { (k, nonArt) ->
                        when (Mirror.effectivePolicy(k, nonArt, mirrorPolicies)) {
                            MirrorFolderPolicy.ALL_VERSIONS -> allN++
                            MirrorFolderPolicy.PRIMARY_ONLY -> priN++
                            MirrorFolderPolicy.EXCLUDE -> excN++
                        }
                    }
                    buildList {
                        if (allN > 0) add("全版 $allN")
                        if (priN > 0) add("仅主图 $priN")
                        if (excN > 0) add("不导 $excN")
                    }.joinToString(" · ").ifEmpty { "默认" }
                }
            }

            ProfileSubPage(
                title = "相册与导出",
                subtitle = "按文件夹三态管理导出范围，先预览变更再同步",
                onBack = { subPage = null },
            ) {
                // 同步概览卡
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(CardBg)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("同步到相册", style = T.body, color = Paper, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        if (root != null) {
                            Text(
                                "刷新磁盘状态",
                                style = T.micro,
                                color = Accent,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(AccentC)
                                    .clickable {
                                        scope.launch {
                                            val dropped = withContext(Dispatchers.IO) { Mirror.reconcileManifest(root) }
                                            diskTick++
                                            onRefreshMirrorCount()
                                            toast(
                                                ctx,
                                                if (dropped > 0) "已同步磁盘状态，剔除 $dropped 条已手动删除记录"
                                                else "磁盘状态已是最新",
                                            )
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("计划内已导出 / 计划总数", style = T.micro, color = Muted)
                        Spacer(Modifier.weight(1f))
                        Text("$totalExported / $plannedTotal", style = T.num, color = Paper)
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(CHigh),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(progressFrac)
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(Mint),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProfileMetricCell("已导稿件", "$artExported", Mint, Modifier.weight(1f))
                        ProfileMetricCell("待补导", "$unexported", if (unexported > 0) Amber else Paper, Modifier.weight(1f))
                        ProfileMetricCell("已导非稿件", "$nonArtExported", OnMid, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(12.dp))
                    val btnLabel = when {
                        mirrorBusy && mirrorTotal > 0 -> "正在同步 ($mirrorDone / $mirrorTotal)…"
                        mirrorBusy -> "正在准备同步…"
                        else -> "预览变更并同步到相册"
                    }
                    com.yejing.artvault.ui.component.PrimaryButton(
                        text = btnLabel,
                        loading = mirrorBusy,
                        enabled = !mirrorBusy && root != null,
                        onClick = onOpenMirrorPreview,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "先进入全屏变更预览确认新增、覆盖与清理清单，再开始写入；原图与缩略图不动，只写「相册/」目录。",
                        style = T.micro,
                        color = Muted,
                    )
                }

                SectionLabel("导出策略与清理")
                SubGroupCard {
                    SettingRow(
                        "导出范围与文件夹规则",
                        sub = "按文件夹独立设置「全部版本 / 仅主图 / 不导出」",
                        trailing = { ValuePill("$ruleSummary ›") },
                        enabled = folders != null,
                        onClick = if (folders != null) onOpenMirrorRules else null,
                    )
                    HairLine(color = OutlineSoft)
                    SettingRow(
                        "同步时自动清理多余文件",
                        sub = "删除「相册/」下不在本次计划内的文件（直接释放空间，不进系统最近删除）",
                        trailing = { CompactSwitch(checked = mirrorAutoCleanExtra) },
                        onClick = { onMirrorAutoCleanExtra(!mirrorAutoCleanExtra) },
                    )
                    HairLine(color = OutlineSoft)
                    SettingRow(
                        "清空临时导出副本",
                        sub = "只清理本机登记在「Pictures/${TempExport.DIR_NAME}」下的置顶发图副本（物理直删，不进最近删除）",
                        trailing = {
                            ValuePill(
                                when {
                                    clearingTemp -> "清理中…"
                                    tempStats.count > 0 -> "${tempStats.count} 张 · ${TempExport.formatBytes(tempStats.totalBytes)}"
                                    else -> "暂无副本"
                                }
                            )
                        },
                        enabled = !clearingTemp && tempStats.count > 0,
                        onClick = if (!clearingTemp && tempStats.count > 0) ({ confirmTemp = tempStats }) else null,
                    )
                }
                confirmTemp?.let { confirmed ->
                    TempClearDialog(confirmed, dismiss = { confirmTemp = null }) {
                        clearingTemp = true
                        scope.launch {
                            try {
                                val removed = TempExport.clearConfirmed(ctx, confirmed)
                                toast(ctx, "已清理 $removed 张，保留 ${confirmed.count - removed} 张")
                            } finally {
                                clearingTemp = false
                                diskTick++
                            }
                        }
                    }
                }

                SectionLabel("镜像清单 · meta/mirror.json")
                SubGroupCard {
                    ProfileKvRow("记录条数", "$mirrorCount 条（artId:verId → 相对路径）")
                    HairLine(color = OutlineSoft)
                    ProfileKvRow("相册根目录", "相册/")
                    HairLine(color = OutlineSoft)
                    ProfileKvRow("覆盖文件夹", "${folderBreakdown.size} 个")
                }
                if (folderBreakdown.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(CardBg)
                            .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        folderBreakdown.forEach { (dirName, cnt) ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(dirName, style = T.bodySm, color = Paper, modifier = Modifier.weight(1f))
                                Text("$cnt 个文件", style = T.num, color = OnMid)
                            }
                        }
                    }
                }

                SectionLabel("文件名字段 · 至少留 1 个")
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(CardBg)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        activeFields.forEach { f ->
                            ChipPill(f.label, selected = true, onClick = { showNameFields = true })
                        }
                        ChipPill("调整字段 / 顺序", onClick = { showNameFields = true })
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("预览", style = T.micro, color = Muted)
                    Spacer(Modifier.height(4.dp))
                    Text(previewName, style = T.num, color = Paper)
                    Spacer(Modifier.height(6.dp))
                    Text("可自定义字段与顺序；改完要重新同步一次。", style = T.micro, color = Muted)
                }

                SectionLabel("核对与导出")
                SubGroupCard {
                    if (root != null && lib != null && tax != null && folders != null) {
                        val vr = verifyReport
                        SettingRow(
                            "校验相册",
                            sub = "按内容哈希核对已导出文件并扫描多余旧文件，只读不改动",
                            trailing = {
                                ValuePill(
                                    text = when {
                                        verifying -> "校验中…"
                                        vr != null && vr.clean -> "全部一致 (${vr.ok}) ›"
                                        vr != null -> "异常 ${vr.mismatch.size + vr.missing.size + vr.extra.size} 处 ›"
                                        else -> "开始校验 ›"
                                    },
                                    warn = vr != null && !vr.clean,
                                )
                            },
                            enabled = !verifying && !mirrorBusy,
                            onClick = if (!verifying && !mirrorBusy) {
                                {
                                    verifying = true
                                    scope.launch {
                                        val r = withContext(Dispatchers.IO) {
                                            val freshArts = lib.load()
                                            val freshTax = Taxonomy(File(root, "meta/taxonomy.json")).load()
                                            val freshFolders = FolderBook.load(root)
                                            Mirror.verify(
                                                root = root,
                                                lib = lib,
                                                arts = freshArts,
                                                tax = freshTax,
                                                folders = freshFolders,
                                                fields = Mirror.fieldsOf(nameFields),
                                                policies = mirrorPolicies,
                                            )
                                        }
                                        verifying = false
                                        verifyReport = r
                                        diskTick++
                                        onRefreshMirrorCount()
                                        toast(
                                            ctx,
                                            if (r.clean) "校验通过：${r.ok} 个文件全部一致"
                                            else "一致 ${r.ok} · 不一致 ${r.mismatch.size} · 缺失 ${r.missing.size} · 多余 ${r.extra.size}",
                                        )
                                    }
                                }
                            } else null,
                        )
                        HairLine(color = OutlineSoft)
                    }
                    SettingRow(
                        "导出账单 CSV",
                        sub = "到库根目录 · UTF-8 BOM，Excel 可直接打开",
                        trailing = { ValuePill(if (exportingCsv) "导出中…" else "导出 ›") },
                        enabled = root != null && tax != null && folders != null && names != null && !exportingCsv,
                        onClick = if (root != null && tax != null && folders != null && names != null && !exportingCsv) {
                            {
                                exportingCsv = true
                                scope.launch {
                                    val res = runCatching {
                                        withContext(Dispatchers.IO) {
                                            CsvExport.exportLedger(root, arts, tax, names, folders)
                                        }
                                    }
                                    exportingCsv = false
                                    res.onSuccess { f -> toast(ctx, "已导出：${f.name}") }
                                        .onFailure { e -> toast(ctx, "导出失败：${e.message ?: "未知错误"}") }
                                }
                            }
                        } else null,
                    )
                }

                // 详细校验报告卡（点击「校验相册」后原地展开完整明细）
                verifyReport?.let { vr ->
                    SectionLabel("相册校验报告 · 共核对 ${vr.total} 个文件")
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(CardBg)
                            .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (vr.clean) "全部一致" else "发现 ${vr.mismatch.size + vr.missing.size + vr.extra.size} 处差异",
                                style = T.body,
                                color = if (vr.clean) Mint else Paper,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.weight(1f))
                            ProfileMiniBadge(
                                text = if (vr.clean) "通过" else "需关注",
                                fg = if (vr.clean) Mint else Warn,
                                bg = if (vr.clean) MintC else WarnC,
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ProfileMiniBadge("一致 ${vr.ok}", Mint, MintC)
                            if (vr.mismatch.isNotEmpty()) ProfileMiniBadge("内容不一致 ${vr.mismatch.size}", Warn, WarnC)
                            if (vr.missing.isNotEmpty()) ProfileMiniBadge("缺失 ${vr.missing.size}", Amber, AmberC)
                            if (vr.extra.isNotEmpty()) ProfileMiniBadge("多余文件 ${vr.extra.size}", OnMid, CHigh)
                            if (vr.unchecked > 0) ProfileMiniBadge("仅比大小 ${vr.unchecked}", OnMid, CHigh)
                        }
                        if (vr.clean) {
                            Text(
                                "所有计划导出的文件均存在且 SHA-256 哈希与库内原图完全一致，相册目录内无多余残留文件。",
                                style = T.micro,
                                color = Muted,
                            )
                        } else {
                            if (vr.mismatch.isNotEmpty()) {
                                VerifyIssueListBlock("内容不一致（长度或哈希不符）", vr.mismatch, Warn)
                            }
                            if (vr.missing.isNotEmpty()) {
                                VerifyIssueListBlock("缺失文件（尚未导出或已被外部删除）", vr.missing, Amber)
                            }
                            if (vr.extra.isNotEmpty()) {
                                VerifyIssueListBlock("相册多余文件（不在当前导出计划内）", vr.extra, OnMid)
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ChipPill("复制完整报告") {
                                clip.setText(androidx.compose.ui.text.AnnotatedString(vr.text()))
                                toast(ctx, "已复制相册校验报告")
                            }
                            if (!vr.clean && !mirrorBusy && root != null && (vr.mismatch.isNotEmpty() || vr.missing.isNotEmpty())) {
                                ChipPill("预览并同步修复", selected = true, onClick = onOpenMirrorPreview)
                            }
                            if (vr.extra.isNotEmpty() && !mirrorBusy && root != null) {
                                ChipPill("清理这 ${vr.extra.size} 个多余文件") {
                                    confirmCleanExtra = vr.extra
                                }
                            }
                        }
                    }
                }

                confirmCleanExtra?.let { extraPaths ->
                    AlertDialog(
                        onDismissRequest = { if (!cleaningExtra) confirmCleanExtra = null },
                        containerColor = CardBg,
                        shape = RoundedCornerShape(24.dp),
                        title = { Text("清理 ${extraPaths.size} 个多余文件？", style = T.titleSm, color = Paper) },
                        text = {
                            Text(
                                "会直接删除「相册/」内不在当前导出计划里的 ${extraPaths.size} 个文件（彻底删除释放空间，不进入系统「最近删除」，绝不动库内原图 blobs/）。",
                                style = T.bodySm,
                                color = OnMid,
                            )
                        },
                        confirmButton = {
                            TextButton(
                                enabled = !cleaningExtra,
                                onClick = {
                                    val r = root ?: return@TextButton
                                    cleaningExtra = true
                                    scope.launch {
                                        val n = Mirror.deleteExtraFiles(ctx, r, extraPaths)
                                        cleaningExtra = false
                                        confirmCleanExtra = null
                                        verifyReport = verifyReport?.copy(extra = emptyList())
                                        diskTick++
                                        onRefreshMirrorCount()
                                        toast(ctx, "已清理 $n 个多余文件")
                                    }
                                },
                            ) {
                                Text(if (cleaningExtra) "清理中…" else "彻底清理", style = T.label, color = Warn, fontWeight = FontWeight.SemiBold)
                            }
                        },
                        dismissButton = {
                            TextButton(enabled = !cleaningExtra, onClick = { confirmCleanExtra = null }) {
                                Text("取消", style = T.label, color = Muted)
                            }
                        },
                    )
                }
                Spacer(Modifier.height(Space.m))
                Text(
                    "「同步到相册」会把库内所有图片写到「相册/<文件夹>/」，图按收稿日期设时间；未分文件夹的会进「未分类」。" +
                        "blobs / thumbs 已用 .nomedia 藏起来，不会混进图库。",
                    style = T.micro,
                    color = Muted,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }

        ProfileSub.Maintenance -> {
            val purgeReport by produceState<PurgeReport?>(null, root, lib, demo, purgeTick, quarantineTick) {
                value = if (root != null && lib != null && !demo) {
                    withContext(Dispatchers.IO) { runCatching { Purge.scan(root, lib) }.getOrNull() }
                } else null
            }
            val refBlobCount = purgeReport?.referencedCount
                ?: remember(arts) { arts.flatMap { it.versions }.map { it.blob }.toSet().size }
            val orphanCount = purgeReport?.orphanTotalCount ?: 0
            val orphanBytes = (purgeReport?.orphanBytes ?: 0L) + (purgeReport?.orphanThumbBytes ?: 0L)
            val isolatedCount = purgeReport?.isolatedBlobs?.size ?: 0
            val isolatedBytes = (purgeReport?.isolatedBytes ?: 0L) + (purgeReport?.isolatedThumbBytes ?: 0L)

            ProfileSubPage(
                title = "空间与维护",
                subtitle = "",
                onBack = { subPage = null },
            ) {
                if (root != null && lib != null && !demo) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(CardBg)
                            .border(1.dp, OutlineSoft, RoundedCornerShape(16.dp))
                            .padding(vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                                Text("有效原图", style = T.micro, color = Muted, maxLines = 1)
                                Spacer(Modifier.height(4.dp))
                                Text("$refBlobCount 张", style = T.bodySm, color = Paper, fontWeight = FontWeight.Medium)
                            }
                            Box(Modifier.width(1.dp).height(24.dp).background(OutlineSoft))
                            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                Text("残留文件", style = T.micro, color = Muted, maxLines = 1)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    if (purgeReport == null) "…" else if (orphanCount > 0) sizeText(orphanBytes) else "无",
                                    style = T.bodySm,
                                    color = if (orphanCount > 0) Amber else Paper,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            Box(Modifier.width(1.dp).height(24.dp).background(OutlineSoft))
                            Column(Modifier.weight(1f).padding(start = 10.dp, end = 16.dp)) {
                                Text("隔离区", style = T.micro, color = Muted, maxLines = 1)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    if (purgeReport == null) "…" else if (isolatedCount > 0) sizeText(isolatedBytes) else "空",
                                    style = T.bodySm,
                                    color = if (isolatedCount > 0) Warn else Paper,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                        if (orphanCount > 0 || isolatedCount > 0) {
                            HairLine(color = OutlineSoft)
                            FlowRow(
                                Modifier.padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (orphanCount > 0) {
                                    ChipPill("隔离残留 ($orphanCount)", selected = true) { showPurge = true }
                                }
                                if (isolatedCount > 0) {
                                    ChipPill("查看隔离区 ($isolatedCount)") { onOpenQuarantine() }
                                    ChipPill("清空隔离区") { showPurgeDelete = true }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                SubGroupCard {
                    SettingRow(
                        "一致性检查",
                        trailing = { ValuePill("体检 ›") },
                        enabled = root != null,
                        onClick = if (root != null) onOpenDoctor else null,
                    )
                    HairLine(color = OutlineSoft)
                    SettingRow(
                        "隔离区",
                        trailing = {
                            ValuePill(
                                if (isolatedCount > 0) "$isolatedCount 张 ›" else "查看 ›",
                                warn = isolatedCount > 0,
                            )
                        },
                        enabled = root != null && lib != null && !demo,
                        onClick = if (root != null && lib != null && !demo) onOpenQuarantine else null,
                    )
                    HairLine(color = OutlineSoft)
                    SettingRow(
                        "崩溃日志",
                        trailing = { ValuePill(if (hasCrash) "查看 ›" else "无记录", warn = hasCrash) },
                        enabled = hasCrash,
                        onClick = if (hasCrash) {
                            { crashText = CrashLog.read(ctx) }
                        } else null,
                    )
                }
            }
        }

        ProfileSub.About -> ProfileSubPage(
            title = "关于稿仓",
            subtitle = "版本信息、开源协议与隐私说明",
            onBack = { subPage = null },
        ) {
            SubGroupCard {
                SettingRow("应用", value = "稿仓 v$versionName")
                HairLine(color = OutlineSoft)
                SettingRow("开源协议", value = "MIT License")
                HairLine(color = OutlineSoft)
                SettingRow(
                    "开源仓库",
                    trailing = { ValuePill("复制地址 ›") },
                    sub = "https://github.com/YeJing22/GaoCang",
                    onClick = {
                        clip.setText(androidx.compose.ui.text.AnnotatedString("https://github.com/YeJing22/GaoCang"))
                        toast(ctx, "已复制仓库地址")
                    },
                )
                HairLine(color = OutlineSoft)
                SettingRow(
                    "隐私与权限说明",
                    trailing = { ValuePill("查看 ›") },
                    sub = "纯本地离线，无联网权限；数据保存在用户自选目录",
                    onClick = { showPrivacy = true },
                )
                HairLine(color = OutlineSoft)
                SettingRow(
                    "第三方开源许可",
                    trailing = { ValuePill("查看 ›") },
                    sub = "Coil / ML Kit / Image Cropper / Reorderable / Drag Select",
                    onClick = { showLicenses = true },
                )
            }
            Spacer(Modifier.height(Space.m))
            Text(
                "本软件完全免费，并已在GitHub开源，如果你通过付费渠道取得，说明你被骗了，请立刻退款并联系开发者@Yejing5801进行举报。",
                style = T.micro,
                color = Muted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        null -> Unit
    }
    }
    }

    if (showPetLabel) {
        var input by remember(petLabel) { mutableStateOf(petLabel) }
        AlertDialog(
            onDismissRequest = { showPetLabel = false },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("附属角色标签文字", style = T.titleSm, color = Paper) },
            text = {
                Column {
                    Text(
                        "在角色页用于标识「不计入多人稿件的价格人均分摊」的角色（例如：宠物、坐骑、宝可梦）。留空将恢复默认「附属」。",
                        style = T.micro,
                        color = Muted,
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(CHigh)
                            .border(1.dp, Outline, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                    ) {
                        if (input.isBlank()) {
                            Text("附属", style = T.bodySm, color = Muted)
                        }
                        androidx.compose.foundation.text.BasicTextField(
                            value = input,
                            onValueChange = { input = it.take(12) },
                            singleLine = true,
                            textStyle = T.bodySm.copy(color = Paper),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(Accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showPetLabel = false
                    onPetLabel(input.trim().ifBlank { "附属" })
                }) {
                    Text("确定", style = T.body, color = Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPetLabel = false }) {
                    Text("取消", style = T.body, color = Muted)
                }
            },
        )
    }

    editingScopeGroup?.let { grp ->
        if (tags != null && tax != null) {
            TagGroupRoleScopeDialog(
                group = grp,
                tax = tax,
                onDismiss = { editingScopeGroup = null },
                onConfirm = { roleIds ->
                    editingScopeGroup = null
                    if (tags.setGroupRoles(grp.id, roleIds)) {
                        scopeRefreshTick++
                        onTagsChanged()
                        toast(
                            ctx,
                            if (roleIds.isEmpty()) "「${grp.name}」已设为全局通用"
                            else "「${grp.name}」已设为仅对 ${roleIds.size} 位角色生效",
                        )
                    } else {
                        toast(ctx, "保存失败，检查库目录是否可写")
                    }
                },
            )
        }
    }

    crashText?.let { log ->
        AlertDialog(
            onDismissRequest = { crashText = null },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("最近一次崩溃日志", style = T.titleSm, color = Paper) },
            text = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Ink)
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp),
                ) {
                    Text(log, style = T.micro, color = OnMid)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clip.setText(androidx.compose.ui.text.AnnotatedString(log))
                    toast(ctx, "崩溃日志已复制")
                }) {
                    Text("复制", style = T.body, color = Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    CrashLog.clear(ctx)
                    crashText = null
                    crashTick++
                    toast(ctx, "已清空崩溃日志")
                }) {
                    Text("清空", style = T.body, color = Warn)
                }
            },
        )
    }

    if (showPrivacy) {
        AlertDialog(
            onDismissRequest = { showPrivacy = false },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("隐私与权限说明", style = T.titleSm, color = Paper) },
            text = {
                Text(
                    "1. 零联网：本应用未申请 INTERNET 权限，不会上传任何图片、账目或使用记录。\n\n" +
                        "2. 所有文件访问权限（MANAGE_EXTERNAL_STORAGE）：仅用于读写你指定的本地稿仓目录（meta/、blobs/、thumbs/）以及导出相册镜像，方便跨设备使用 Syncthing 等工具同步。\n\n" +
                        "3. 无障碍服务（可选）：仅在你手动点击「取」悬浮球时读取一次当前屏幕文本以辅助填入约稿信息，不监听键盘输入、不后台采集。",
                    style = T.bodySm,
                    color = OnMid,
                )
            },
            confirmButton = {
                TextButton(onClick = { showPrivacy = false }) {
                    Text("知道了", style = T.body, color = Accent)
                }
            },
        )
    }

    if (showLicenses) {
        AlertDialog(
            onDismissRequest = { showLicenses = false },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("第三方开源许可", style = T.titleSm, color = Paper) },
            text = {
                Text(
                    "本应用基于 MIT 协议开源，使用以下开源组件：\n\n" +
                        "• Jetpack Compose & AndroidX（Apache-2.0）\n" +
                        "• Coil（Apache-2.0）\n" +
                        "• Android-Image-Cropper（Apache-2.0）\n" +
                        "• Reorderable（Apache-2.0）\n" +
                        "• Drag-Select-Compose（MIT，Copyright (c) 2023 Jordon de Hoog）\n" +
                        "• ML Kit Text Recognition（Apache-2.0）",
                    style = T.bodySm,
                    color = OnMid,
                )
            },
            confirmButton = {
                TextButton(onClick = { showLicenses = false }) {
                    Text("关闭", style = T.body, color = Accent)
                }
            },
        )
    }

    if (showNameFields) {
        NameFieldsDialog(
            selected = nameFields,
            onChange = { next ->
                // 至少留一个：全关掉文件名就只剩扩展名了
                if (next.isNotEmpty()) onNameFields(next)
            },
            onDismiss = { showNameFields = false },
        )
    }

    if (showPurge && root != null && lib != null) {
        PurgeIsolateDialog(root = root, lib = lib, onDismiss = { showPurge = false; purgeTick++ })
    }

    if (showPurgeDelete && root != null && lib != null) {
        PurgeDeleteDialog(root = root, lib = lib, onDismiss = { showPurgeDelete = false; purgeTick++ })
    }
}

/** 文件名包含哪些字段及顺序：支持勾选开关、上下调序与实时预览 */
@Composable
private fun NameFieldsDialog(
    selected: List<String>,
    onChange: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val active = Mirror.fieldsOf(selected)
    val activeNames = active.map { it.name }
    val inactive = Mirror.DEFAULT_FIELDS.filter { it !in active }
    val preview = active.joinToString("_") { it.sample }
        .let { if (it.isBlank()) "（空）" else "$it.png" }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("文件名字段与顺序", style = T.titleSm, color = Paper) },
        text = {
            Column {
                Text(
                    "点击字段控制是否包含，点右侧 ↑ ↓ 调整先后顺序；归档分类作为文件夹名，不在文件名里。附属角色不计入「角色」字段。",
                    style = T.micro,
                    color = Muted,
                )
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    active.forEachIndexed { idx, f ->
                        val canRemove = active.size > 1
                        val canUp = idx > 0
                        val canDown = idx < active.lastIndex
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(AccentC)
                                .border(1.dp, AccentC2, RoundedCornerShape(12.dp))
                                .clickable(enabled = canRemove) {
                                    onChange(activeNames.filterNot { it == f.name })
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Accent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("${idx + 1}", style = T.micro, color = OnAccent, fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.width(Space.s))
                            Text(
                                f.label,
                                style = T.bodySm,
                                color = Accent,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(Modifier.width(Space.xs))
                            Text(
                                f.sample,
                                style = T.micro,
                                color = Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (canUp) CardBg else Color.Transparent)
                                    .clickable(enabled = canUp) {
                                        onChange(activeNames.moved(idx, idx - 1))
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("↑", style = T.label, color = if (canUp) Paper else Muted.copy(alpha = 0.35f))
                            }
                            Spacer(Modifier.width(4.dp))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (canDown) CardBg else Color.Transparent)
                                    .clickable(enabled = canDown) {
                                        onChange(activeNames.moved(idx, idx + 1))
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("↓", style = T.label, color = if (canDown) Paper else Muted.copy(alpha = 0.35f))
                            }
                        }
                    }
                    inactive.forEach { f ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(CHigh)
                                .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
                                .clickable { onChange(activeNames + f.name) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(CardBg),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("+", style = T.micro, color = Muted)
                            }
                            Spacer(Modifier.width(Space.s))
                            Text(f.label, style = T.bodySm, color = Muted)
                            Spacer(Modifier.width(Space.xs))
                            Text(
                                f.sample,
                                style = T.micro,
                                color = Muted.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(Space.m))
                Text("预览", style = T.micro, color = Muted)
                Spacer(Modifier.height(5.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(CHigh)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(preview, style = T.bodySm, color = Paper)
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "至少要保留一个字段；改动后重新同步，旧文件会被自动清理。",
                    style = T.micro,
                    color = Muted,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("好", style = T.body, color = Accent)
            }
        },
    )
}

/** 设置行右侧的值胶囊：`可撤 5 步 ›`。带底色，和裸文字比更像「可以点进去的东西」 */
@Composable
private fun ValuePill(text: String, warn: Boolean = false) {
    Text(
        text,
        style = T.micro,
        color = if (warn) Warn else OnMid,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (warn) WarnC else CHigh)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** 设置行：左标题右内容，[onClick] 为空时不可点 */
@Composable
internal fun SettingRow(
    title: String,
    value: String? = null,
    sub: String? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val base = Modifier.fillMaxWidth()
    val rowMod = if (onClick != null) base.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick) else base
    Row(
        rowMod.padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = T.body, color = if (enabled) Paper else Muted)
            if (sub != null) {
                Spacer(Modifier.height(2.dp))
                Text(sub, style = T.micro, color = Muted)
            }
        }
        if (value != null) {
            Spacer(Modifier.width(10.dp))
            Text(value, style = T.label, color = if (enabled) OnMid else Muted, maxLines = 1)
        }
        if (trailing != null) {
            Spacer(Modifier.width(Space.s))
            trailing()
        }
    }
}

private enum class ProfileSub { Theme, ScreenSense, TagGapRules, AlbumExport, Maintenance, About }

/**
 * 「我的」可复用二级设置页外壳：
 * - 独立接管返回键，盖住底层并拦截触摸事件防止穿透到底部导航；
 * - 顶部显示清晰标题与一句简述，内容区滚动展示详细说明与功能项，支持底部固定主操作栏。
 */
@Composable
private fun ProfileSubPage(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    BackHandler { onBack() }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIconButton(GI.Back, onClick = onBack, background = Color.Transparent)
                Spacer(Modifier.width(Space.xxs))
                Column(Modifier.weight(1f)) {
                    Text(title, style = T.titleSm, color = Paper)
                    if (subtitle.isNotBlank()) {
                        Text(subtitle, style = T.micro, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            HairLine(color = OutlineSoft)
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 14.dp, bottom = (if (bottomBar != null) 144.dp else 118.dp) + navBottom),
            ) {
                content()
            }
        }
        if (bottomBar != null) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Ink.copy(alpha = 0.94f))
                    .padding(horizontal = 16.dp)
                    .padding(top = 10.dp, bottom = 20.dp + navBottom),
            ) {
                bottomBar()
            }
        }
    }
}

@Composable
private fun ProfileStatCell(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = T.titleSm, color = Paper, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(label, style = T.micro, color = Muted)
    }
}

@Composable
private fun ProfileMiniBadge(text: String, fg: Color, bg: Color) {
    Text(
        text = text,
        style = T.micro,
        color = fg,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun ProfileMetricCell(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(CHigh)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(value, style = T.titleSm, color = valueColor, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(label, style = T.micro, color = Muted)
    }
}

@Composable
private fun ProfileKvRow(key: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(key, style = T.bodySm, color = Muted)
        Spacer(Modifier.weight(1f))
        Text(value, style = T.num, color = Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun VerifyIssueListBlock(title: String, paths: List<String>, titleColor: Color) {
    val limit = 25
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CHigh)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("$title (${paths.size})", style = T.label, color = titleColor, fontWeight = FontWeight.SemiBold)
        paths.take(limit).forEach { rel ->
            Text(
                "· $rel",
                style = T.micro,
                color = OnMid,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (paths.size > limit) {
            Text(
                "… 其余 ${paths.size - limit} 条，点「复制完整报告」查看全部",
                style = T.micro,
                color = Muted,
            )
        }
    }
}

@Composable
internal fun CompactSwitch(checked: Boolean) {
    val trackColor = if (checked) Accent else CHigh
    val thumbColor = if (checked) OnAccent else Muted
    Box(
        Modifier
            .width(40.dp)
            .height(22.dp)
            .clip(CircleShape)
            .background(trackColor)
            .border(1.dp, if (checked) Accent else Outline, CircleShape)
            .padding(2.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(thumbColor),
        )
    }
}

@Composable
private fun SubGroupCard(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        content()
    }
}
