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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.bottomBarClearance
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.RoundIconButton
import com.yejing.artvault.ui.component.SectionLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal fun profileSizeText(n: Long): String = formatFileSize(n).ifBlank { "—" }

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
    onBackups: () -> Unit = {},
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
    var showPrivacy by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }
    var subPage by remember { mutableStateOf<ProfileSub?>(null) }
    var crashText by remember { mutableStateOf<String?>(null) }
    var diagnostics by remember { mutableStateOf<List<String>?>(null) }
    val diagnosticLog = VaultLog.delegate as? DiagnosticLog
    val health = LocalVaultHealth.current
    var crashTick by remember { mutableIntStateOf(0) }
    val hasCrash = remember(crashTick) { CrashLog.read(ctx) != null }
    val albumSession = remember(root) { AlbumSession() }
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
                        "${if (demo) "演示数据" else "本地库"} · $count 件 · ${profileSizeText(libSize)}",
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
                // 先扣除底栏点击区，自动滚到焦点时也不会把设置行停在悬浮按钮下面。
                .padding(bottom = bottomBarClearance(navBottom) + navBottom)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 40.dp)
        ) {
            Spacer(Modifier.height(14.dp))

            val gapTotal = remember(arts) { arts.countedOnly().gapCount() }
            SubGroupCard {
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
                    Text("$count 件 · ${profileSizeText(libSize)}", style = T.num, color = Muted)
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
                    "定期备份 meta/ 目录即可保留全部账单、角色与标签。",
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
                SubGroupDivider()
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
                SubGroupDivider()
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
                SubGroupDivider()
                SettingRow(
                    "附属角色标签",
                    sub = "附属角色在角色页显示的自定义文字",
                    trailing = { ValuePill("$petLabel ›") },
                    onClick = { showPetLabel = true },
                )
                SubGroupDivider()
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
                SubGroupDivider()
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
                if (root != null && !demo) {
                    SettingRow(
                        "稿库体检",
                        sub = health.status,
                        trailing = { ValuePill("检查 ›", warn = health.notice != null) },
                        onClick = onOpenDoctor,
                    )
                    SubGroupDivider()
                }
                SettingRow(
                    "视觉识别与索引",
                    sub = "色卡找图与离线 OCR 图上文字识别",
                    trailing = { ValuePill("管理 ›") },
                    enabled = lib != null && arts.isNotEmpty(),
                    onClick = if (lib != null && arts.isNotEmpty()) onOpenVisionIndex else null,
                )
                SubGroupDivider()
                SettingRow(
                    "相似 / 重复图检测",
                    sub = "纯本地感知哈希，揪出转发压缩或微裁导致的疑似重图",
                    trailing = { ValuePill("扫描 ›") },
                    enabled = lib != null && arts.size >= 2,
                    onClick = if (lib != null && arts.size >= 2) onOpenSimilar else null,
                )
                SubGroupDivider()
                SettingRow(
                    "维护与清理",
                    sub = "元数据备份、图片清理、诊断与崩溃日志",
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
        ProfileSub.Theme -> ThemeSettingsPage(
            lib = lib,
            arts = arts,
            themePreset = themePreset,
            onThemePreset = onThemePreset,
            hidePrices = hidePrices,
            back = { subPage = null },
        )
        ProfileSub.ScreenSense -> ScreenSenseSettingsPage(
            scope = scope,
            senseTick = senseTick,
            senseOn = senseOn,
            onSenseChanged = { senseTick++ },
            back = { subPage = null },
        )
        ProfileSub.TagGapRules -> TagGapRulesSettingsPage(
            tax = tax,
            tags = tags,
            autoFoldRoleTagGroups = autoFoldRoleTagGroups,
            onAutoFoldRoleTagGroups = onAutoFoldRoleTagGroups,
            scopeRefreshTick = scopeRefreshTick,
            editScope = { editingScopeGroup = it },
            back = { subPage = null },
        )
        ProfileSub.AlbumExport -> AlbumExportSettingsPage(
            root = root,
            mirrorBusy = mirrorBusy,
            mirrorCount = mirrorCount,
            mirrorDone = mirrorDone,
            mirrorTotal = mirrorTotal,
            mirrorPolicies = mirrorPolicies,
            mirrorAutoCleanExtra = mirrorAutoCleanExtra,
            onMirrorAutoCleanExtra = onMirrorAutoCleanExtra,
            onOpenMirrorRules = onOpenMirrorRules,
            onOpenMirrorPreview = onOpenMirrorPreview,
            onRefreshMirrorCount = onRefreshMirrorCount,
            nameFields = nameFields,
            lib = lib,
            arts = arts,
            tax = tax,
            folders = folders,
            names = names,
            scope = scope,
            session = albumSession,
            editNames = { showNameFields = true },
            back = { subPage = null },
        )
        ProfileSub.Maintenance -> MaintenanceSettingsPage(
            root = root,
            demo = demo,
            onOpenQuarantine = onOpenQuarantine,
            quarantineTick = quarantineTick,
            onOpenDoctor = onOpenDoctor,
            onBackups = onBackups,
            lib = lib,
            arts = arts,
            hasCrash = hasCrash,
            purgeTick = purgeTick,
            showIsolation = { showPurge = true },
            emptyIsolation = { showPurgeDelete = true },
            viewDiagnostics = {
                scope.launch {
                    runCatching { checkNotNull(diagnosticLog).read() }
                        .onSuccess { if (subPage == ProfileSub.Maintenance) diagnostics = it }
                        .onFailure { toast(ctx, "无法读取诊断日志") }
                }
            },
            viewCrash = { crashText = CrashLog.read(ctx) },
            back = { subPage = null },
        )
        ProfileSub.About -> AboutSettingsPage(
            versionName = versionName,
            openPrivacy = { showPrivacy = true },
            openLicenses = { showLicenses = true },
            back = { subPage = null },
        )
        null -> Unit
    }
    }
    }

    TextPromptDialog(
        visible = showPetLabel,
        title = "附属角色标签文字",
        hint = "附属",
        initial = petLabel,
        allowBlank = true,
        maxLength = 12,
        supportingText = "用于标识不计入多人稿件人均分摊的角色（如宠物、坐骑、宝可梦）；留空恢复默认「附属」。",
        onDismiss = { showPetLabel = false },
        onConfirm = { input ->
            showPetLabel = false
            onPetLabel(input.ifBlank { "附属" })
        },
    )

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

    (diagnostics ?: crashText?.let { listOf(it) })?.let { entries ->
        val isCrash = diagnostics == null
        val name = if (isCrash) "崩溃日志" else "诊断日志"
        fun closeLog() {
            diagnostics = null
            crashText = null
        }
        fun copyLog(text: String) {
            clip.setText(androidx.compose.ui.text.AnnotatedString(text))
            toast(ctx, "${name}已复制")
        }
        AlertDialog(
            onDismissRequest = { closeLog() },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text(if (isCrash) "最近一次崩溃日志" else "诊断日志 · ${entries.size} 条", style = T.titleSm, color = Paper) },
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
                    Text(
                        if (entries.isEmpty()) "暂时没有错误记录。遇到问题后可在这里查看和复制日志。"
                        else entries.joinToString("\n\n────────\n\n"),
                        style = T.micro, color = OnMid,
                    )
                }
            },
            confirmButton = {
                if (entries.isEmpty()) {
                    TextButton(onClick = { closeLog() }) { Text("关闭", color = Accent) }
                } else {
                    if (entries.size > 1) {
                        TextButton(onClick = { copyLog(entries.joinToString("\n\n")) }) {
                            Text("复制全部", color = Accent)
                        }
                    }
                    TextButton(onClick = { copyLog(entries.first()) }) {
                        Text(if (isCrash) "复制" else "复制最新", color = Accent)
                    }
                }
            },
            dismissButton = {
                if (entries.isNotEmpty()) TextButton(onClick = {
                    scope.launch {
                        val cleared = if (isCrash) CrashLog.clear(ctx) else diagnosticLog?.clear() == true
                        if (!cleared) {
                            toast(ctx, "未能清空$name")
                            return@launch
                        }
                        if (isCrash) crashTick++
                        closeLog()
                        toast(ctx, "已清空$name")
                    }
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
                        "3. 无障碍服务（可选）：仅在你手动点击「取」悬浮球时读取一次当前屏幕文本以辅助填入约稿信息，不监听键盘输入、不后台采集。\n\n" +
                        "4. 本地诊断：遇到错误时记录时间、版本、机型、操作、异常类型、代码位置和相关记录编号。可在「维护与清理」查看、复制或清空，不会自动发送。\n\n" +
                        "5. 体检中的异常文件：打开文件夹时会复制文件名，并向文件管理器提供目录位置。主动分享时，仅将所选文件的只读副本交给你选择的应用。副本可能含个人信息，请核对接收方。\n\n" +
                        "6. 元数据备份：自动备份默认开启，可在「维护与清理」关闭。自动及恢复保护备份存于应用私有目录，手动备份写入稿库的「稿仓备份」目录。备份包含私人资料，不含原图。",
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
internal fun ValuePill(text: String, warn: Boolean = false) {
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

/** 设置行：左标题右内容，[onClick] 为空时不可点；按压波纹铺满外卡边缘，不留内缩白边 */
@Composable
internal fun SettingRow(
    title: String,
    value: String? = null,
    sub: String? = null,
    enabled: Boolean = true,
    horizontalPadding: androidx.compose.ui.unit.Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val base = Modifier.fillMaxWidth()
    val rowMod = if (onClick != null) base.clickable(onClick = onClick) else base
    Row(
        rowMod.padding(horizontal = horizontalPadding, vertical = 14.dp),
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
internal fun ProfileSubPage(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    if (LocalPageActive.current) BackHandler { onBack() }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        Column(Modifier.weight(1f)) {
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
                        Text(subtitle, style = T.micro, color = Muted)
                    }
                }
            }
            HairLine(color = OutlineSoft)
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 14.dp, bottom = if (bottomBar != null) 12.dp else 118.dp + navBottom),
            ) {
                content()
            }
        }
        if (bottomBar != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(Ink)
                    .padding(horizontal = 16.dp)
                    .padding(top = 10.dp, bottom = 20.dp + navBottom),
            ) {
                bottomBar()
            }
        }
    }
}

@Composable
internal fun ProfileStatCell(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = T.titleSm, color = Paper, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(label, style = T.micro, color = Muted)
    }
}

@Composable
internal fun ProfileMiniBadge(text: String, fg: Color, bg: Color) {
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
internal fun ProfileMetricCell(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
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
internal fun ProfileKvRow(key: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(key, style = T.bodySm, color = Muted)
        Spacer(Modifier.weight(1f))
        Text(value, style = T.num, color = Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun VerifyIssueListBlock(title: String, paths: List<String>, titleColor: Color) {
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
        if (paths.size > limit) AlbumPathsButton(title, paths)
        paths.take(limit).forEach { rel ->
            Text("· $rel", style = T.micro, color = OnMid)
        }
    }
}

@Composable
internal fun CompactSwitch(checked: Boolean) {
    val progress by rememberAppFloatAsState(if (checked) 1f else 0f, MotionSpring)
    val trackColor by rememberAppColorAsState(if (checked) Accent else CHigh, 160)
    val borderColor by rememberAppColorAsState(if (checked) Accent else Outline, 160)
    val thumbColor by rememberAppColorAsState(if (checked) OnAccent else Muted, 160)
    val density = LocalDensity.current
    val travelPx = with(density) { 18.dp.toPx() }
    Box(
        Modifier
            .width(40.dp)
            .height(22.dp)
            .clip(CircleShape)
            .background(trackColor)
            .border(1.dp, borderColor, CircleShape)
            .padding(2.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset { IntOffset((travelPx * progress.coerceIn(0f, 1f)).roundToInt(), 0) }
                .size(16.dp)
                .clip(CircleShape)
                .background(thumbColor),
        )
    }
}

@Composable
internal fun SubGroupDivider() {
    HairLine(Modifier.padding(horizontal = 16.dp), color = OutlineSoft)
}

@Composable
internal fun SubGroupCard(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(18.dp)),
    ) {
        content()
    }
}
