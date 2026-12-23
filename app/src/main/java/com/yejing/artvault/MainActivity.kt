package com.yejing.artvault

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import coil.compose.LocalImageLoader
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.yejing.artvault.browse.AssignScreen
import com.yejing.artvault.browse.BrowseScreen
import com.yejing.artvault.browse.SearchScreen
import com.yejing.artvault.browse.SubLibView
import com.yejing.artvault.browse.SubLibraryScreen
import com.yejing.artvault.browse.FilterSheet
import com.yejing.artvault.browse.hasIncompleteRule
import com.yejing.artvault.browse.MergeSheet
import com.yejing.artvault.ui.component.DeleteConfirmCard
import com.yejing.artvault.ui.component.ExportChoiceCard
import com.yejing.artvault.ui.component.ExportConfirmCard
import com.yejing.artvault.ui.component.MirrorCancelCard
import com.yejing.artvault.ui.component.GaoBottomBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

val LocalAutoPlayGif = androidx.compose.runtime.compositionLocalOf { true }
val LocalHidePrices = androidx.compose.runtime.compositionLocalOf { false }
val LocalShowCardTitle = androidx.compose.runtime.compositionLocalOf { true }
val LocalShowFilmstrip = androidx.compose.runtime.compositionLocalOf { true }
val LocalExpandVersions = androidx.compose.runtime.compositionLocalOf<((Art) -> Unit)?> { null }
val LocalOpenPoster = androidx.compose.runtime.compositionLocalOf<((List<Art>, Filter) -> Unit)?> { null }
internal val LocalConvertSelection = androidx.compose.runtime.compositionLocalOf<((List<Art>) -> Unit)?> { null }

private data class UndoState(val opId: String, val label: String)

private data class FolderSnap(val folderId: String?, val openArtId: String?, val grid: GridSession)

/** 全屏二级/三级页不可变快照路由：携带层级深度 [rank]，保证任意跨级进出都是严丝合缝的双向推拉，且页内翻页不改变路由 key */
private sealed interface OverlaySnap {
    val routeKey: String
    val rank: Int
    data class LinkPicker(val srcIds: List<String>) : OverlaySnap {
        override val routeKey = "linkPicker"
        override val rank = 170
    }
    data class Version(val artId: String) : OverlaySnap {
        override val routeKey = "version:$artId"
        override val rank = 160
    }
    data object History : OverlaySnap {
        override val routeKey = "history"
        override val rank = 150
    }
    data object Trash : OverlaySnap {
        override val routeKey = "trash"
        override val rank = 140
    }
    data object Quarantine : OverlaySnap {
        override val routeKey = "quarantine"
        override val rank = 20
    }
    data class Assign(val targets: List<Art>) : OverlaySnap {
        override val routeKey = "assign"
        override val rank = 130
    }
    data class Edit(val artId: String) : OverlaySnap {
        override val routeKey = "edit:$artId"
        override val rank = 120
    }
    data class Capture(val items: List<MediaItem>, val isNewDerived: Boolean, val sourceId: String?) : OverlaySnap {
        override val routeKey = "capture"
        override val rank = 110
    }
    data object Media : OverlaySnap {
        override val routeKey = "media"
        override val rank = 100
    }
    data class LinksTop(val artId: String) : OverlaySnap {
        override val routeKey = "linksTop:$artId"
        override val rank = 90
    }
    data class Linked(val artId: String, val session: DetailSession) : OverlaySnap {
        override val routeKey = "linked:$artId"
        override val rank = 80
    }
    data class Links(val artId: String) : OverlaySnap {
        override val routeKey = "links:$artId"
        override val rank = 70
    }
    data class RoleGraph(val focusRoleId: String?, val initWorldId: String?) : OverlaySnap {
        override val routeKey = "roleGraph:${focusRoleId.orEmpty()}|${initWorldId.orEmpty()}"
        override val rank = 60
    }
    data class Role(val roleId: String, val openArtId: String?, val page: RolePageState) : OverlaySnap {
        override val routeKey = "role:$roleId"
        override val rank = 50
    }
    data class World(val worldId: String?) : OverlaySnap {
        override val routeKey = "world:${worldId ?: "UNASSIGNED"}"
        override val rank = 40
    }
    data class Artist(val artistId: String, val openArtId: String?, val grid: GridSession) : OverlaySnap {
        override val routeKey = "artist:$artistId"
        override val rank = 30
    }
    /** 注意：routeKey 固定为 "detail"，绝不含 detailId —— 页内左右滑切上下张由 HorizontalPager 处理，不触发外层整屏转场 */
    data class Detail(val activeArtId: String) : OverlaySnap {
        override val routeKey = "detail"
        override val rank = 20
    }
    data object Search : OverlaySnap {
        override val routeKey = "search"
        override val rank = 10
    }
    data object Similar : OverlaySnap {
        override val routeKey = "similar"
        override val rank = 10
    }
    data object VisionIndex : OverlaySnap {
        override val routeKey = "visionIndex"
        override val rank = 25
    }
    data class VisionTag(val rawTag: String) : OverlaySnap {
        override val routeKey = "visionTag:$rawTag"
        override val rank = 15
    }
    data object CardDisplay : OverlaySnap {
        override val routeKey = "cardDisplay"
        override val rank = 35
    }
    data object Doctor : OverlaySnap {
        override val routeKey = "doctor"
        override val rank = 35
    }
    data object MirrorPreview : OverlaySnap {
        override val routeKey = "mirrorPreview"
        override val rank = 35
    }
    data object MirrorRules : OverlaySnap {
        override val routeKey = "mirrorRules"
        override val rank = 40
    }
    data object Poster : OverlaySnap {
        override val routeKey = "poster"
        override val rank = 135
    }
    data object Stats : OverlaySnap {
        override val routeKey = "stats"
        override val rank = 35
    }
}

/** 打开媒体选择器的意图：合为单一状态，避免新旧状态漏复位 */
private sealed interface MediaMode {
    data object NewArtwork : MediaMode
    data class AddVersion(val artId: String) : MediaMode
    data class NewDerived(val sourceId: String) : MediaMode
}

/** 通用「点一张稿」选择态（屏幕取字套用 / 制品关联原稿 / 选库内已有稿转为制品 / 拆出版本合并至其他稿件） */
private data class PickArt(
    val mode: Mode,
    val artId: String = "",
    val verIds: List<String> = emptyList(),
) {
    enum class Mode { Apply, Link, AdoptDerived, MoveVersions, Append }
}

/**
 * 撤销条存活时间。**这个数字只有一份**：既决定 `LaunchedEffect` 什么时候清掉撤销条，
 * 也决定底部那条进度线走多久。以前 4000 是写在 delay 里的裸数字，加进度线时若再写一个 4000，
 * 两边早晚会漂（改了一个忘了另一个 = 线走完了条还在，或反过来）。
 */
private const val UndoWindowMs = 4000L

data class Screen(
    val arts: List<Art>,
    val lib: Library,
    val demo: Boolean,
    val hasPerm: Boolean,
    val root: File?,
    val tax: Taxonomy,
    /** 画师实体仓库（含主页链接） */
    val artists: ArtistBook,
    /** 标签实体仓库 */
    val tags: TagBook,
    /** 归档分类仓库（导出目录用，和世界观无关） */
    val folders: FolderBook,
    val recoveryBlocked: Boolean = false,
)

private fun hasAllFiles(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true

private suspend fun load(ctx: Context, prefs: Prefs, useCache: Boolean = true): Screen {
    val perm = hasAllFiles()

    val saved = prefs.vaultPath?.let { File(it) }?.takeIf { perm && VaultLocator.isVault(it) }
    val root = saved ?: (if (perm) VaultLocator.autoFind() else null)

    // **有库就是真库——哪怕是空的。** 以前用 arts.isNotEmpty() 判，空库会回落演示数据：
    // 路径错了 / 库坏了 / 只是真的还没建档，三种情况全被「演示库」盖住，还出现
    // 「演示数据 + 真实 root」的混合态（演示模式里 root 必须是 null，见下面）。
    if (root != null) {
        // 先把上次没走完的操作回滚掉，再读库——否则会把「合并到一半」的状态读进内存
        val recovered = OperationJournal.recover(root)
        val blocked = OperationJournal.isBlocked(root)
        if (!blocked) runCatching { cleanStaleStagingParts(root) }
        val artworksDir = File(root, "meta/artworks")
        val lib = Library(artworksDir, File(root, "thumbs"), File(root, "blobs"), demo = false)
        if (blocked) {
            return Screen(
                emptyList(), lib, demo = false, hasPerm = perm, root = null, tax = Taxonomy(null),
                artists = ArtistBook.load(null), tags = TagBook.load(null), folders = FolderBook.load(null),
                recoveryBlocked = true,
            )
        }
        val cached = if (useCache && recovered == 0) LibraryCache.tryLoad(ctx, root, artworksDir) else null
        val arts = if (cached != null) {
            android.util.Log.d("GaoCangPerf", "cache hit arts=${cached.size}")
            cached
        } else {
            lib.load().also { LibraryCache.save(ctx, root, artworksDir, it) }
        }
        prefs.vaultPath = root.absolutePath
        val tax = Taxonomy(File(root, "meta/taxonomy.json")).load()
        return Screen(
            arts, lib, demo = false, hasPerm = perm, root = root, tax = tax,
            artists = ArtistBook.load(root),
            tags = TagBook.load(root),
            folders = FolderBook.load(root).also { runCatching { it.ensureSystem() } },
        )
    }

    // 没有可用库 → 演示库。root 强制 null：演示态里出现真实路径，后面的写操作就会悄悄落进真库。
    // 目录结构与真库完全一致（meta/ + thumbs/），只是按只读打开——演示态和真库走同一套代码
    val d = Demo.ensure(ctx)
    val lib = Library(File(d, "meta/artworks"), File(d, "thumbs"), null, demo = true)
    return Screen(
        lib.load(), lib, demo = true, hasPerm = perm, root = null,
        tax = Taxonomy(File(d, "meta/taxonomy.json")).load(),
        artists = ArtistBook.load(d, readOnly = true),
        tags = TagBook.load(d, readOnly = true),
        folders = FolderBook.load(d, readOnly = true),
    )
}

/**
 * 只刷新登记过的那几条稿，其余原样复用。
 *
 * 实体文件（taxonomy / artists / tags / folders）很小，顺手全量重读 —— 批量赋值会内联新建
 * 画师和标签，删实体也会改 taxonomy，与其逐个判断不如整份读一遍（几毫秒）。
 */
private fun loadPatched(ctx: Context, prev: Screen, dirty: Set<String>): Screen {
    val root = prev.root ?: return prev
    val dir = File(root, "meta/artworks")
    val changed = ArrayList<Art>(dirty.size)
    dirty.forEach { id ->
        val f = File(dir, "$id.json")
        // 文件还在 → 替换；不在了（删除 / 合并掉）→ 下面 filterNot 会把它摘掉
        if (f.isFile) runCatching { parseArt(f.readText()) }.getOrNull()?.let { changed += it }
    }
    val arts = (prev.arts.filterNot { it.id in dirty } + changed)
        .sortedWith(compareByDescending { it.receivedAt ?: "" })
    LibraryCache.save(ctx, root, dir, arts)
    return prev.copy(
        arts = arts,
        tax = Taxonomy(File(root, "meta/taxonomy.json")).load(),
        artists = ArtistBook.load(root),
        tags = TagBook.load(root),
        folders = FolderBook.load(root).also { runCatching { it.ensureSystem() } },
    )
}

private fun openAllFilesSettings(ctx: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    runCatching {
        ctx.startActivity(
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${ctx.packageName}"),
            )
        )
    }.onFailure {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(applicationContext)
        ThemeState.apply(Prefs(applicationContext).themePreset)
        // 全面屏：内容画到状态栏 / 导航栏下面，底栏自己消化 inset
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            // 随浅色/深色主题同步切换状态栏与导航栏图标明暗，避免浅色背景下状态栏白字看不清
            val isDark = ThemeState.palette.isDark
            LaunchedEffect(isDark) {
                val style = if (isDark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                    )
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            // 全Compose 树共用一个注册了 GifDecoder 的 loader：网格仍吃缩略图（静态首帧），
            // 只有详情页取原图时才会走动图解码 —— 别把网格也切到原图，1813 件同时解动图会卡死。
            // Coil 2.x 没有 setSingletonImageLoaderFactory（那是 3.x 的 API），用 CompositionLocal 最省事。
            val loader = remember { appImageLoader(applicationContext) }
            val appPrefs = remember { Prefs(applicationContext) }
            var autoPlayGif by remember { mutableStateOf(appPrefs.autoPlayGif) }
            var hidePrices by remember { mutableStateOf(appPrefs.hidePrices) }
            var expandVersions by remember { mutableStateOf(appPrefs.expandVersions) }
            var showCardTitle by remember { mutableStateOf(appPrefs.showCardTitle) }
            var showFilmstrip by remember { mutableStateOf(appPrefs.showFilmstrip) }
            CompositionLocalProvider(
                LocalImageLoader provides loader,
                LocalAutoPlayGif provides autoPlayGif,
                LocalHidePrices provides hidePrices,
                LocalShowCardTitle provides showCardTitle,
                LocalShowFilmstrip provides showFilmstrip,
            ) {
                GaoCangTheme {
                    Root(
                        autoPlayGif = autoPlayGif,
                        onAutoPlayGif = {
                            autoPlayGif = it
                            appPrefs.autoPlayGif = it
                        },
                        hidePrices = hidePrices,
                        onHidePrices = {
                            hidePrices = it
                            appPrefs.hidePrices = it
                        },
                        expandVersions = expandVersions,
                        onExpandVersions = {
                            expandVersions = it
                            appPrefs.expandVersions = it
                        },
                        showCardTitle = showCardTitle,
                        onShowCardTitle = {
                            showCardTitle = it
                            appPrefs.showCardTitle = it
                        },
                        showFilmstrip = showFilmstrip,
                        onShowFilmstrip = {
                            showFilmstrip = it
                            appPrefs.showFilmstrip = it
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun Root(
    autoPlayGif: Boolean = true,
    onAutoPlayGif: (Boolean) -> Unit = {},
    hidePrices: Boolean = false,
    onHidePrices: (Boolean) -> Unit = {},
    expandVersions: Boolean = false,
    onExpandVersions: (Boolean) -> Unit = {},
    showCardTitle: Boolean = true,
    onShowCardTitle: (Boolean) -> Unit = {},
    showFilmstrip: Boolean = true,
    onShowFilmstrip: (Boolean) -> Unit = {},
) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var autoFoldRoleTagGroups by remember { mutableStateOf(prefs.autoFoldRoleTagGroups) }
    val scope = rememberCoroutineScope()

    var screen by remember { mutableStateOf<Screen?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    /** 从「分类 → 标签」点标签跳去稿库看稿后，再切回分类 tab 时恢复到标签子页与原滚动位置 */
    var resumeTagPage by remember { mutableStateOf(false) }
    val taxonomyTagListState = androidx.compose.foundation.lazy.rememberLazyListState()
    /** 当前打开的角色独立页；非空时盖住底栏与角色库 */
    var roleViewId by remember { mutableStateOf<String?>(null) }
    /**
     * 世界观二级页（角色库 → 点世界观卡）。
     * 和 [roleViewId] 是上下层关系：世界观页点角色进角色页，返回先回世界观页。
     * worldId 为 null = 「未归入世界观」这个虚拟分组。
     */
    var worldView by remember { mutableStateOf<WorldTarget?>(null) }
    /** 归档文件夹二级页；folderId = null 表示「未分类」 */
    var folderView by remember { mutableStateOf<FolderTarget?>(null) }
    /** 文件夹页里正在看哪一件（按 id，理由同 [roleOpenId]） */
    var folderOpenId by remember { mutableStateOf<String?>(null) }
    /**
     * 文件夹二级页自己的筛选/排序。**和稿库的 [filter] 分开存**——
     * 否则在文件夹里筛完再回稿库，稿库的列表也被悄悄改了。
     */
    var folderFilter by remember { mutableStateOf<Filter?>(null) }
    /** 当前打开的画师页（统计 → 画师反查）；画师只是个字符串，直接存名字 */
    var artistView by remember { mutableStateOf<String?>(null) }
    /**
     * 角色页 / 画师页里正在看哪一件（按稿件 id）。
     * 放在 Root 而不是各自页面里：点「编辑 / 管理版本」时 Root 会换成另一个分支，
     * 那两个页面整个离开组合，本地 remember（含标签筛选）被丢掉，返回时会从详情页掉回网格。
     */
    var roleOpenId by remember { mutableStateOf<String?>(null) }
    var artistOpenId by remember { mutableStateOf<String?>(null) }
    /** 详情页各稿件的滚动进度（按 art.id 记）：跳去角色/画师/编辑页再返回时恢复 */
    val libraryKey = screen?.root
    val detailSession = remember(libraryKey) { DetailSession() }
    val detailScrolls = detailSession.scrolls
    var showDirPicker by remember { mutableStateOf(false) }
    var detailId by remember { mutableStateOf<String?>(null) }
    /** 主界面/二级页点击卡片胶片条原地展开的多版本浮层目标稿件 id */
    var expandedVersionsArtId by remember { mutableStateOf<String?>(null) }
    /** 详情页点「关联制品 / 衍生自」打开的关联详情：压在各二级页与主详情之上，按返回先回到原稿详情 */
    var linkedArtId by remember { mutableStateOf<String?>(null) }
    var showMedia by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<List<MediaItem>?>(null) }
    var mediaDraftPicked by remember { mutableStateOf<List<String>>(emptyList()) }
    /** 屏幕取字识别完，等用户选「新建一稿 / 套用到已有」的那一份 */
    var senseAsk by remember { mutableStateOf<SenseDraft?>(null) }
    /**
     * 「套用到已有稿件」的取字结果：在 EditScreen 打开期间保持非空，关闭编辑页时清掉。
     */
    var senseApply by remember { mutableStateOf<SenseDraft?>(null) }
    /** 「新建一稿」的取字结果：选图/建档期间保持非空，保存或取消退出时立即清空 */
    var senseCaptureDraft by remember { mutableStateOf<SenseDraft?>(null) }
    /** 加版本遇到重复图时的冲突确认状态（targetArtId, items, hits） */
    var addVersionDup by remember { mutableStateOf<Triple<String, List<MediaItem>, List<DupHit>>?>(null) }
    /** 快速关联选择器：非空时为待添加出链的源条目 id 列表 */
    var linkPickerSources by remember { mutableStateOf<List<String>?>(null) }
    /** 多选态恰好选中 2 件稿件点「关联」弹出的快速互链弹窗 */
    var linkTwoTargets by remember { mutableStateOf<Pair<Art, Art>?>(null) }
    /** 正式「关联视图」二级页：非空时为中心锚点条目 id */
    var linksViewArtId by remember { mutableStateOf<String?>(null) }
    /** 当从已打开的关联详情（linkedArtId）里点「查看全部」时，将关联视图置顶于 linkedArtId 之上 */
    var linksViewOnTop by remember { mutableStateOf(false) }
    /** 正式「角色关系网」二级页：非空时为 (focusRoleId, initialWorldId) */
    var roleGraphTarget by remember { mutableStateOf<Pair<String?, String?>?>(null) }
    /** 通用「点一张稿」模式（取字套用 / 移入版本） */
    var pickArt by remember { mutableStateOf<PickArt?>(null) }
    /** 点「＋制品」后的两选一弹窗（非空 = 原稿 id） */
    var addDerivedAsk by remember { mutableStateOf<String?>(null) }
    /** 选库内已有稿转为制品的确认弹窗（pickedArtId to sourceArtId） */
    var adoptConfirm by remember { mutableStateOf<Pair<String, String>?>(null) }
    /** 媒体选择器的目的（建普通稿 / 加版本 / 建制品）；null = 选择器未激活 */
    var mediaMode by remember { mutableStateOf<MediaMode?>(null) }
    var filter by remember(libraryKey) { mutableStateOf(Filter()) }
    var appliedColor by remember(libraryKey) { mutableStateOf<String?>(null) }
    var receipt by remember(libraryKey) { mutableStateOf<ImportReceipt?>(null) }
    val recentBatch = remember(receipt) { receipt?.result?.createdIds.orEmpty().toSet() }
    var showReceipt by remember(receipt) { mutableStateOf(false) }
    var batchOnly by remember(libraryKey) { mutableStateOf(false) }
    var completedBatch by remember(libraryKey) { mutableStateOf<Set<String>?>(null) }
    var convertTargets by remember(libraryKey) { mutableStateOf<List<Art>?>(null) }
    var showFilter by remember { mutableStateOf(false) }
    var filterInitialPage by remember { mutableIntStateOf(0) }
    var editId by remember { mutableStateOf<String?>(null) }
    /** 多选模式（由稿库页自己维护选择集，这里只负责藏底栏和 FAB）*/
    var selecting by remember { mutableStateOf(false) }
    var assignTargets by remember(libraryKey) { mutableStateOf<List<Art>?>(null) }
    var batchSource by remember(libraryKey) { mutableStateOf(BatchSource.Library) }
    var restoreIds by remember(libraryKey) { mutableStateOf<Set<String>?>(null) }
    val rolePage = remember(libraryKey, roleViewId) { RolePageState() }
    val artistGrid = remember(libraryKey, artistView) { GridSession() }
    val folderGrid = remember(libraryKey, folderView) { GridSession() }
    val linkedSession = remember(libraryKey, linkedArtId) { DetailSession() }
    var retryNotice by remember(libraryKey) { mutableStateOf<String?>(null) }
    var batchAttempt by remember(libraryKey) { mutableIntStateOf(0) }
    // 顺序加载器跨库常驻，交接时再核对 root。
    var batchRefresh by remember { mutableStateOf<BatchRefresh?>(null) }
    var reviewedBatch by remember { mutableStateOf<BatchRefresh?>(null) }
    var batchAnchor by remember(libraryKey) { mutableStateOf<String?>(null) }
    fun beginAssign(source: BatchSource, targets: List<Art>) {
        batchSource = source
        restoreIds = null
        retryNotice = null
        batchAttempt = 0
        assignTargets = targets
    }
    fun leaveAssign() {
        if (batchSource != BatchSource.Library) {
            restoreIds = assignTargets?.mapTo(mutableSetOf()) { it.id }
        }
        assignTargets = null
    }
    fun restoreFor(source: BatchSource) = restoreIds?.takeIf { source == batchSource }
    var initialGap by remember(libraryKey) { mutableStateOf<Pair<String, Gap>?>(null) }
    var mergeTargets by remember { mutableStateOf<List<Art>?>(null) }
    /** 待确认删除的稿件：删除不可撤（只进 .trash），所以一定要走这一步确认 */
    var deleteTargets by remember { mutableStateOf<List<Art>?>(null) }
    /** 多选导出（稿库及所有二级页共用）：弹出双模式导出选择面板 */
    var exportTargets by remember { mutableStateOf<List<Art>?>(null) }
    /** 版本管理页对应的稿件 id；非空即打开该页 */
    var versionOf by remember { mutableStateOf<String?>(null) }
    var searchOpen by remember(libraryKey) { mutableStateOf(false) }
    var draft by remember(libraryKey) { mutableStateOf(QueryDraft(Filter(), null)) }
    fun applySearch() {
        batchOnly = draft.batchOnly
        filter = draft.filter
        appliedColor = draft.colorId
        searchOpen = false
    }
    var visionTick by remember { mutableIntStateOf(0) }
    var colorIndexing by remember { mutableStateOf(false) }
    var showVisionIndex by remember { mutableStateOf(false) }
    var visionTagView by remember { mutableStateOf<String?>(null) }
    fun closeSearch() {
        searchOpen = false
    }
    /** 回收站（「我的」里进）；非空即打开该页 */
    var showTrash by remember { mutableStateOf(false) }
    /** 隔离区（「我的 → 维护与清理」里进） */
    var showQuarantine by remember { mutableStateOf(false) }
    /** 操作历史（撤销 / 重做）；和回收站同形态 */
    var showHistory by remember { mutableStateOf(false) }
    var showStats by remember { mutableStateOf(false) }
    var galleryScope by remember { mutableStateOf(GalleryScope.Artworks) }
    var subLibView by remember { mutableStateOf<SubLibView>(SubLibView.Overview) }
    var subLibSort by remember { mutableStateOf(Sort()) }
    var customDetailList by remember { mutableStateOf<List<String>?>(null) }
    var customDetailLabel by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(detailId) {
        if (detailId == null) {
            customDetailList = null
            customDetailLabel = null
        }
    }
    /** 一致性检查弹窗（「我的 → 数据」里进） */
    var showDoctor by remember { mutableStateOf(false) }
    /** 相似 / 重复图检测二级页 */
    var showSimilar by remember { mutableStateOf(false) }
    /** 卡片与列表显示独立二级页 */
    var showCardDisplay by remember { mutableStateOf(false) }
    /** 相册导出：文件夹三态规则页 & 同步前变更预览页 */
    var showMirrorRules by remember { mutableStateOf(false) }
    var showMirrorPreview by remember { mutableStateOf(false) }
    var mirrorPolicies by remember { mutableStateOf(prefs.mirrorFolderPolicies) }
    var mirrorAutoCleanExtra by remember { mutableStateOf(prefs.mirrorAutoCleanExtra) }
    /** 展示海报配置与预览二级页（非空时打开，Pair = 目标稿件列表 + 推导头图用的 Filter） */
    var posterTarget by remember { mutableStateOf<Pair<List<Art>, Filter>?>(null) }
    /** 底栏中央快捷双动作弹出菜单（新稿入库 / 生成当前海报） */
    var centerMenuOpen by remember { mutableStateOf(false) }
    var similarThreshold by remember { mutableIntStateOf(12) }
    val similarViewState = remember { SimilarViewState() }
    var trashSlots by remember { mutableIntStateOf(0) }
    var trashVersions by remember { mutableIntStateOf(0) }
    var columns by remember { mutableIntStateOf(prefs.gridColumns) }
    var tick by remember { mutableIntStateOf(0) }
    var mirrorBusy by remember { mutableStateOf(false) }
    /** 全量同步前的确认 */
    var mirrorConfirm by remember { mutableStateOf(false) }
    var mirrorIncludeNonArt by remember { mutableStateOf(false) }
    /** 取消后已经写出去的文件：非空即询问「保留 / 删除」 */
    var mirrorOrphans by remember { mutableStateOf<List<String>?>(null) }
    // 取消标志用 AtomicBoolean：它在 IO 线程被循环读取，Compose 的 state 跨线程读不安全
    val mirrorStop = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    var showFolderScan by remember { mutableStateOf(false) }
    var folderScanBusy by remember { mutableStateOf(false) }
    val folderScanStop = remember { java.util.concurrent.atomic.AtomicBoolean(false) }

    DisposableEffect(mirrorBusy || folderScanBusy) {
        val win = (ctx as? android.app.Activity)?.window
        if (mirrorBusy || folderScanBusy) {
            win?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            win?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    /**
     * 批量写入的进行中状态。放 Root 而不是放到各个 sheet 里：
     * sheet 一关就离开组合，进度会跟着丢，而写入还在继续。
     */
    var busy by remember { mutableStateOf<Busy?>(null) }
    var undoBar by remember { mutableStateOf<UndoState?>(null) }
    var mirrorCount by remember { mutableIntStateOf(0) }
    /** 镜像进度：2230 个版本要复制几分钟，得让用户看到在动 */
    var mirrorDone by remember { mutableIntStateOf(0) }
    var mirrorTotal by remember { mutableIntStateOf(0) }
    var nameFields by remember { mutableStateOf(prefs.mirrorNameFields) }
    var lastCleanedId by remember { mutableStateOf(prefs.lastCleanedId) }
    var lastStarredId by remember { mutableStateOf(prefs.lastStarredId) }
    var pendingUndoSync by remember { mutableStateOf(false) }
    var petLabel by remember { mutableStateOf(prefs.petLabel) }
    var seenOnboarding by remember { mutableStateOf(prefs.seenPicker) }

    fun runExportBatch(plan: ExportPlan, s: Screen) {
        val root = s.root ?: return
        scope.launch {
            if (busy != null) return@launch
            val title = plan.destination.label
            busy = Busy(title, 0, plan.count)
            try {
                val result = kotlinx.coroutines.coroutineScope {
                    val progressScope = this
                    plan.execute(ctx, root, s.lib, s.tax, s.folders, s.arts) { done, total ->
                        if (done % 5 == 0 || done == total) progressScope.launch { busy = Busy(title, done, total) }
                    }
                }
                if (plan.destination == ExportDestination.Archive) {
                    mirrorCount = withContext(Dispatchers.IO) { Mirror.lastCount(root) }
                }
                toast(ctx, result.message(plan.destination))
            } finally {
                busy = null
            }
        }
    }

    fun exportBatch(list: List<Art>, s: Screen) {
        if (s.root == null) {
            toast(ctx, "演示库不能导出")
            return
        }
        if (list.isEmpty()) return
        exportTargets = list
    }

    LaunchedEffect(screen?.root) {
        val r = screen?.root
        mirrorCount = if (r == null) 0 else withContext(Dispatchers.IO) { Mirror.lastCount(r) }
        // 补 .nomedia 并把已经混进图库的 blobs/thumbs 索引清掉（用户实际踩过）
        if (r != null) withContext(Dispatchers.IO) { runCatching { Gallery.tidy(ctx, r) } }
    }

    LaunchedEffect(screen?.root, tick) {
        val r = screen?.root
        // 旧合并来源不算主动删除，和回收站的可见列表共用口径。
        val (slots, versions) = if (r == null) 0 to 0 else withContext(Dispatchers.IO) {
            Trash(r).deletedCounts()
        }
        trashSlots = slots
        trashVersions = versions
    }

    var lastVaultStamp by remember { mutableStateOf<Pair<Long, Int>?>(null) }

    // 顺序消费 tick：绝不在一次重载中途取消并丢弃已 drain 的 VaultChanges（以前 LaunchedEffect(tick)
    // 连点设主图/删版本时会取消前一次 loadPatched，下一次 drain 为空又撞上 FUSE 1秒粒度缓存，导致退回主界面仍显示旧版本数）。
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { tick }.collect {
            val t0 = System.currentTimeMillis()
            val pendingBatch = batchRefresh
            val dirty = VaultChanges.drain()
            val refreshIds = pendingBatch?.takeIf { it.root == screen?.root }?.targets?.map { it.id }.orEmpty()
            // 只改了星标的那批：写盘了、要重读，但**不算「上次修改」**（2026-11-24 用户要求）
            val starOnly = VaultChanges.drainStarOnly()
            val prev = screen
            val loaded = if (dirty.isNotEmpty() && prev?.root != null && !OperationJournal.isBlocked(prev.root)) {
                withContext(Dispatchers.IO) { loadPatched(ctx, prev, dirty + refreshIds) }
            } else {
                // 仅冷启动（prev == null）允许命中 LibraryCache；显式重载一律直读磁盘，避免 FUSE 1 秒 mtime 粒度返回旧缓存
                withContext(Dispatchers.IO) { load(ctx, prefs, useCache = prev == null) }
            }
            screen = loaded
            if (pendingBatch != null && batchRefresh === pendingBatch) {
                reviewedBatch = pendingBatch
                batchRefresh = null
            }
            loaded.root?.let { r ->
                lastVaultStamp = withContext(Dispatchers.IO) {
                    LibraryCache.dirStamp(File(r, "meta/artworks"))
                }
            }
            val validIds = loaded.arts.mapTo(HashSet()) { it.id }
            if (pendingUndoSync) {
                pendingUndoSync = false
                val prevId = loaded.root?.let { r ->
                    withContext(Dispatchers.IO) { OperationJournal.lastTouchedArtId(r, validIds) }
                } ?: loaded.arts
                    .filter { it.counted && !it.updatedAt.isNullOrBlank() }
                    .maxByOrNull { Dates.sortKey(it.updatedAt) }
                    ?.id
                lastCleanedId = prevId
                prefs.lastCleanedId = prevId
            } else if (dirty.isNotEmpty()) {
                // 「上次修改」复用操作历史的最近改动语义：优先取撤销日志最新触碰的稿件，否则取本批 dirty 中最新修改的一件
                val editedId = loaded.root?.let { r ->
                    withContext(Dispatchers.IO) { OperationJournal.lastTouchedArtId(r, validIds) }
                } ?: loaded.arts
                    .filter { it.id in dirty && it.id !in starOnly }
                    .maxByOrNull { Dates.sortKey(it.updatedAt) }
                    ?.id
                if (editedId != null) {
                    lastCleanedId = editedId
                    prefs.lastCleanedId = editedId
                }
                // 「最近星标」：检测本批 dirty 中新设为星标的稿件
                if (prev != null) {
                    val prevStarred = prev.arts.associate { it.id to it.starred }
                    val newlyStarred = loaded.arts
                        .filter { it.id in dirty && it.starred && prevStarred[it.id] != true }
                        .maxByOrNull { Dates.sortKey(it.updatedAt) }
                    if (newlyStarred != null) {
                        lastStarredId = newlyStarred.id
                        prefs.lastStarredId = newlyStarred.id
                    }
                }
            }
            if (lastCleanedId == null || loaded.arts.none { it.id == lastCleanedId }) {
                val fallback = loaded.root?.let { r ->
                    withContext(Dispatchers.IO) { OperationJournal.lastTouchedArtId(r, validIds) }
                } ?: loaded.arts
                    .filter { it.counted && !it.updatedAt.isNullOrBlank() }
                    .maxByOrNull { Dates.sortKey(it.updatedAt) }
                    ?.id
                lastCleanedId = fallback
                if (fallback != null) prefs.lastCleanedId = fallback
            }
            if (lastStarredId == null || loaded.arts.none { it.id == lastStarredId && it.starred }) {
                val fallbackStar = loaded.arts
                    .filter { it.starred }
                    .maxByOrNull { Dates.sortKey(it.updatedAt ?: it.receivedAt) }
                    ?.id
                lastStarredId = fallbackStar
                if (fallbackStar != null) prefs.lastStarredId = fallbackStar
            }
            android.util.Log.d(
                "GaoCangPerf",
                "reload ${System.currentTimeMillis() - t0}ms arts=${screen?.arts?.size} dirty=${dirty.size}",
            )
        }
    }

    if (screen?.recoveryBlocked == true) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("上次操作尚未恢复") },
            text = { Text("检测到无法核验的写入记录，已保留现场并暂停打开稿库。请确认文件可读，或在同步结束后重试。") },
            confirmButton = { TextButton(onClick = { tick++ }) { Text("重试恢复") } },
            dismissButton = { TextButton(onClick = { (ctx as? android.app.Activity)?.finish() }) { Text("关闭") } },
        )
        return
    }

    // 从系统授权页或后台返回时按需刷新：
    // 以前无条件 tick++，导致冷启动紧接一次双倍重读、每次亮屏/切回也全库扫 2000 文件；
    // 现在先用 2 次系统调用 (<2ms) 检查目录 mtime + 文件数，仅当外部真的改动或权限变化时才触发重读。
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> {
                    SenseHandoff.appVisible = true
                    val cur = screen
                    if (cur != null) {
                        scope.launch {
                            val needReload = withContext(Dispatchers.IO) {
                                if (cur.hasPerm != hasAllFiles()) return@withContext true
                                val r = cur.root ?: return@withContext false
                                val stamp = LibraryCache.dirStamp(File(r, "meta/artworks"))
                                stamp != lastVaultStamp
                            }
                            if (needReload) tick++
                        }
                    }
                }
                Lifecycle.Event.ON_PAUSE -> SenseHandoff.appVisible = false
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(obs)
        SenseHandoff.appVisible = true
        onDispose {
            owner.lifecycle.removeObserver(obs)
            SenseHandoff.appVisible = false
        }
    }

    // Shizuku 自动保活屏幕取字：打开稿仓且收到 Shizuku Binder 时，若无障碍被系统清理则自动重新拉起
    DisposableEffect(Unit) {
        val tryRevive = {
            if (prefs.shizukuAutoSense && !ScreenSenseService.isEnabled(ctx) && ShizukuSense.status() == ShizukuSense.Status.Ready) {
                scope.launch {
                    ShizukuSense.enableScreenSense(ctx)
                }
            }
        }
        val binderListener = rikka.shizuku.Shizuku.OnBinderReceivedListener { tryRevive() }
        runCatching { rikka.shizuku.Shizuku.addBinderReceivedListenerSticky(binderListener) }
        tryRevive()
        onDispose {
            runCatching { rikka.shizuku.Shizuku.removeBinderReceivedListener(binderListener) }
        }
    }

    // 详情页开着哪张稿：在稿仓里点悬浮球 = 记住这一张（先指目标，再去米画师取）
    // 打开编辑页时清空 uiArtId，避免抓完回编辑页时悬浮球错回「记」
    LaunchedEffect(editId, linkedArtId, roleOpenId, artistOpenId, folderOpenId, detailId) {
        SenseHandoff.uiArtId = if (editId != null) null
        else (linkedArtId ?: roleOpenId ?: artistOpenId ?: folderOpenId ?: detailId)
    }

    // 操作完成后 4 秒底部撤销条：统一挂在 OperationJournal.onDone，不漏调用点，无实际变更不触发
    DisposableEffect(Unit) {
        OperationJournal.onDone = { rec ->
            Handler(Looper.getMainLooper()).post {
                if (screen?.root != null && screen?.demo == false) {
                    undoBar = UndoState(rec.id, rec.label)
                }
            }
        }
        onDispose { OperationJournal.onDone = null }
    }

    LaunchedEffect(undoBar?.opId) {
        if (undoBar != null) {
            delay(UndoWindowMs)
            undoBar = null
        }
    }

    val s0 = screen
    // 读侧 join：稿件上只有 id，展示名字（画师/标签）都要从这里过
    val names = remember(s0) { s0?.let { VaultNames(it.artists, it.tags) } }
    val applied = QueryDraft(filter, appliedColor, batchOnly)
    val source = remember(s0?.arts, recentBatch, batchOnly) {
        applied.scope(s0?.arts.orEmpty(), recentBatch)
    }
    val searchSource = remember(s0?.arts, recentBatch, draft.batchOnly) {
        draft.scope(s0?.arts.orEmpty(), recentBatch)
    }
    LaunchedEffect(reviewedBatch) {
        val result = reviewedBatch ?: return@LaunchedEffect
        reviewedBatch = null
        busy = null
        if (s0?.root != result.root || assignTargets == null) return@LaunchedEffect
        val review = result.review(s0.arts)
        if (batchSource == BatchSource.Library) {
            completedBatch = result.successes
            if (filter.gaps.isNotEmpty()) {
                batchAnchor = review.remaining.firstOrNull()?.id ?: result.targets.firstOrNull()?.id
            }
        }
        val summary = result.entityFailure?.let { "$it，未修改稿件" } ?: "已处理 ${result.successes.size} 件"
        if (review.remaining.isEmpty()) {
            assignTargets = emptyList()
            leaveAssign()
            toast(ctx, if (review.missing == 0) summary else "$summary · ${review.summary}")
        } else {
            if (review.kindChanged) batchAttempt++
            assignTargets = review.remaining
            retryNotice = "$summary · ${review.summary}"
        }
    }
    LaunchedEffect(editId, versionOf) {
        if (editId == null && versionOf == null) initialGap = null
    }
    val referenceStats = remember(s0?.arts) { referenceLinkStats(s0?.arts.orEmpty()) }
    val scopedSource = remember(source, s0?.arts, galleryScope, filter.kind) {
        if (s0 == null) emptyList()
        else if (filter.kind != KindFilter.Artwork || galleryScope == GalleryScope.Artworks) source
        else source.filterByGalleryScope(galleryScope, s0.arts)
    }
    val gapSource = remember(s0, scopedSource, applied, galleryScope, visionTick) {
        if (s0 == null || names == null) emptyList()
        else {
            val baseFilter = if (filter.kind == KindFilter.Artwork && galleryScope != GalleryScope.Artworks) {
                filter.copy(kind = KindFilter.All, gaps = emptySet())
            } else {
                filter.copy(gaps = emptySet())
            }
            applied.copy(filter = baseFilter).results(ctx, s0, names, scopedSource)
        }
    }
    val shown = remember(gapSource, filter.gaps) {
        if (filter.gaps.isEmpty()) gapSource else gapSource.filter { a -> filter.gaps.any(a::matchesGap) }
    }
    var searchAnchor by remember(libraryKey) { mutableStateOf<String?>(null) }
    val gapQueue = remember(libraryKey, applied, batchOnly, if (batchOnly) recentBatch else null) {
        if (filter.gaps.isEmpty()) null else GapQueue(shown)
    }
    val queueIds = remember(gapQueue, shown) {
        if (gapQueue == null) emptySet() else shown.mapTo(linkedSetOf()) { it.id }
    }
    val beforeRefresh = detailId
    val visibleDetailId = if (gapQueue == null) beforeRefresh else gapQueue.detailAfter(beforeRefresh, queueIds)
    LaunchedEffect(gapQueue, shown, reviewedBatch, batchAnchor) {
        // 等待核对结果给出失败项或本次操作的锚点，再消耗原顺序。
        if (reviewedBatch != null) return@LaunchedEffect
        val anchor = batchAnchor
        batchAnchor = null
        val queue = gapQueue ?: return@LaunchedEffect
        val current = beforeRefresh ?: anchor
        val inQueue = current != null && queue.contains(current)
        val next = queue.refresh(current, queueIds)
        if (inQueue && beforeRefresh == detailId) {
            if (beforeRefresh != null && current != next) {
                detailId = next
            }
            if (anchor != null || current != next) searchAnchor = next
        }
    }
    val resultSession = remember(libraryKey, detailId != null, customDetailList) {
        if (detailId == null) null else ResultSession(customDetailList ?: shown.map { it.id }, detailId)
    }
    val detailResults = if (gapQueue != null && detailId != null && customDetailList == null) shown else remember(resultSession, s0?.arts) {
        resultSession?.resolve(s0?.arts.orEmpty()).orEmpty()
    }
    val presets = remember(s0, showFilter) {
        if (s0 == null || showFilter) emptyList() else
            FilterPresetBook.load(s0.root, legacyPresets = FilterPresets.load(prefs), readOnly = true).all.mapNotNull {
                // 需补全的高级组合仍保留在筛选页「常用组合」，不在搜索快捷入口静默放宽条件。
                if (it.filter.ruleGroups.hasIncompleteRule(s0.tax, s0.tags)) null
                else it.copy(filter = FilterPresets.sanitize(it.filter, s0.tax, s0.tags, s0.folders, s0.artists))
            }.filterNot { it.filter.isEmpty }
    }

    // 任何覆盖层打开时都由这里接管返回键。
    // 注意：不能加 `detailId == null` 条件——从详情页点「＋版本」进媒体选择器时 detailId 非空，
    // 而 DetailScreen 已被 showMedia 分支遮蔽、它自己的 BackHandler 已注销，
    // 一旦这里也不接管，就没有任何东西处理返回键 → 系统直接把 Activity 结束掉。
    // 自带遮罩的浮层（bottom sheet / dialog）：它们把底边整片盖住就够了。
    // 以前底栏跟着一起收起 → 页面高度变化 → 网格重排，观感上是「底栏先闪没了，面板才出来」，
    // 比实际耗时更显慢（用户 2026-11-18 观察到的正是这个）。整页覆盖层才收底栏。
    fun floatingOverlayOpen() = s0 != null &&
        (showFilter || convertTargets != null || mergeTargets != null || deleteTargets != null || exportTargets != null)

    fun fullOverlayOpen() = s0 != null &&
        (editId != null || assignTargets != null || picked != null || showMedia || showDirPicker || showFolderScan ||
            searchOpen || showVisionIndex || visionTagView != null || versionOf != null || linkedArtId != null || roleViewId != null || worldView != null ||
            folderView != null || artistView != null || showTrash || showQuarantine || showHistory || showStats || showDoctor || showMirrorRules || showMirrorPreview || showCardDisplay || posterTarget != null ||
            linkPickerSources != null || linksViewArtId != null || roleGraphTarget != null)

    val overlayOpen = floatingOverlayOpen() || fullOverlayOpen()

    // 选稿模式也算一层覆盖：以前它不在这个判断里，在稿库主界面按返回会直接把 App 退掉
    // （用户 2026-11-22 报的「选已有稿转制品时按返回退出应用」）。
    BackHandler(enabled = overlayOpen || tab != 0 || pickArt != null) {
        when {
            posterTarget != null -> posterTarget = null
            showMirrorRules -> showMirrorRules = false
            showMirrorPreview -> showMirrorPreview = false
            showDoctor -> showDoctor = false
            showCardDisplay -> showCardDisplay = false
            showStats -> showStats = false
            showVisionIndex -> showVisionIndex = false
            visionTagView != null -> visionTagView = null
            searchOpen -> closeSearch()
            versionOf != null -> {
                android.util.Log.d("GaoCangBack", "main versionOf")
                versionOf = null
            }
            showTrash -> showTrash = false
            showQuarantine -> showQuarantine = false
            showHistory -> showHistory = false
            deleteTargets != null -> deleteTargets = null
            exportTargets != null -> exportTargets = null
            showFilter -> showFilter = false
            // 批量赋值已经是整页二级界面（2026-11-19），返回键要留在这一页，不能落到 else -> tab = 0
            assignTargets != null -> leaveAssign()
            editId != null -> editId = null
            // 建档页退回媒体选择器，保留已选意图与已选图片
            picked != null -> {
                mediaDraftPicked = picked.orEmpty().map { it.uri.toString() }
                picked = null
                showMedia = true
            }
            showMedia -> {
                showMedia = false
                mediaMode = null
                mediaDraftPicked = emptyList()
            }
            showDirPicker -> showDirPicker = false
            showFolderScan -> showFolderScan = false
            linkedArtId != null -> {
                val prev = linkedArtId
                linkedArtId = null
                if (prev != null && prev != detailId && prev != roleOpenId && prev != artistOpenId && prev != folderOpenId) {
                    detailScrolls.remove(prev)
                }
            }
            // 这几个二级页内部还会再开一层「详情」。返回键在两层都注册了 BackHandler，
            // 谁先响应取决于注册顺序；所以这里必须做成「有详情先关详情」——
            // 否则一旦这一层抢先，就会一次把详情和整页一起关掉，观感上是「返回键多按了一次」。
            roleViewId != null -> {
                android.util.Log.d("GaoCangBack", "main role openId=${roleOpenId}")
                if (roleOpenId != null) roleOpenId = null else roleViewId = null
            }
            worldView != null -> worldView = null
            folderView != null -> {
                android.util.Log.d("GaoCangBack", "main folder openId=${folderOpenId}")
                if (folderOpenId != null) folderOpenId = null else folderView = null
            }
            artistView != null -> {
                android.util.Log.d("GaoCangBack", "main artist openId=${artistOpenId}")
                if (artistOpenId != null) artistOpenId = null else artistView = null
            }
            // 选稿模式：先退出选稿，别把整个 App 退掉（这和「取消」按钮是同一件事）。
            // 限定 tab == 0：选稿是在稿库里点的，人在别的 tab 时返回应该先回稿库，而不是悄悄取消选稿。
            pickArt != null && tab == 0 -> {
                val p = pickArt
                pickArt = null
                if (p?.mode == PickArt.Mode.Apply) senseApply = null
            }
            else -> tab = 0
        }
    }

    val portraits = rememberPortraits(if (s0?.demo == true) null else s0?.root, s0?.tax)
    CompositionLocalProvider(
        LocalPortraits provides portraits,
        LocalConvertSelection provides if (s0?.folders?.nonArtFolders.isNullOrEmpty()) null else {
            { selected: List<Art> -> convertTargets = selected.filter { it.kind == ArtKind.Artwork } }
        },
        LocalExpandVersions provides { a -> expandedVersionsArtId = a.id },
        LocalOpenPoster provides { list, f -> if (list.isNotEmpty()) posterTarget = list to f },
    ) {
    Box(Modifier.fillMaxSize().background(Ink)) {
        val s = screen
        val sel = picked
        val di = if (visibleDetailId == null || s == null) -1 else detailResults.indexOfFirst { it.id == visibleDetailId }
        // 制品默认不在 shown 里：库里确实有这条稿就用单条列表打开（关联查看），只有真被删了才清空 detailId
        val soloArt = if (visibleDetailId != null && di < 0 && s != null) {
            s.arts.firstOrNull { it.id == visibleDetailId }
        } else null
        val detailOpen = di >= 0 || soloArt != null
        LaunchedEffect(detailOpen, visibleDetailId) {
            if (!detailOpen && visibleDetailId != null && detailId == visibleDetailId) detailId = null
        }

        fun enterPickMode(mode: PickArt) {
            // 关闭所有二级覆盖层（含独立叠加层 FolderScreen），露出稿库与顶部横幅
            linkedArtId = null
            detailId = null
            folderView = null
            folderOpenId = null
            roleViewId = null
            roleOpenId = null
            artistView = null
            artistOpenId = null
            worldView = null
            searchOpen = false
            mediaMode = null
            picked = null
            showMedia = false
            tab = 0
            pickArt = mode
        }

        fun enterPickSource(artId: String) = enterPickMode(PickArt(PickArt.Mode.Link, artId))
        fun enterAdoptDerived(sourceId: String) = enterPickMode(PickArt(PickArt.Mode.AdoptDerived, sourceId))
        fun enterMoveVersions(srcArtId: String, verIds: List<String>) =
            enterPickMode(PickArt(PickArt.Mode.MoveVersions, srcArtId, verIds))

        // 关系单独写入 taxonomy，不需要每保存一句就重扫整库稿件。
        fun updateRoleRelations(next: Taxonomy) {
            val current = screen ?: return
            if (current.root != null && current.root == next.rootOf()) {
                screen = current.copy(tax = next)
            }
        }

        fun openRoleFromDetail(roleId: String) {
            linkedArtId = null
            roleOpenId = null
            roleViewId = roleId
        }

        fun openArtistFromDetail(artistId: String) {
            // linkedArtId / roleViewId / worldView 在 when 里排在 artistView 之前，不清空会遮住画师页
            linkedArtId = null
            roleViewId = null
            roleOpenId = null
            worldView = null
            artistOpenId = null
            artistView = artistId
        }

        fun clearScrollIfClosed(id: String?) {
            if (id != null && id != linkedArtId && id != detailId && id != roleOpenId && id != artistOpenId && id != folderOpenId) {
                detailScrolls.remove(id)
            }
        }

        fun openArtFromDetail(artId: String) {
            // 如果点的正是底下正开着的原稿，直接关掉关联层回到原稿，不重复叠一层
            val underId = when {
                roleViewId != null -> roleOpenId
                artistView != null -> artistOpenId
                detailOpen -> detailId
                folderView != null -> folderOpenId
                else -> null
            }
            if (linkedArtId != null && artId == underId) {
                val prev = linkedArtId
                linkedArtId = null
                clearScrollIfClosed(prev)
            } else {
                linkedArtId = artId
            }
        }

        fun filterFromDetail(nextFilter: Filter) {
            linkedArtId = null
            detailId = null
            folderView = null
            folderOpenId = null
            folderFilter = null
            roleViewId = null
            roleOpenId = null
            artistView = null
            artistOpenId = null
            worldView = null
            searchOpen = false
            showFilter = false
            tab = 0
            appliedColor = null
            batchOnly = false
            filter = nextFilter
        }

        /** 退出选稿模式。取字那条路还要把识别结果一起丢掉，否则下次「＋」建档会带上它 */
        fun cancelPick() {
            val p = pickArt ?: return
            pickArt = null
            if (p.mode == PickArt.Mode.Apply) senseApply = null
        }

        fun handlePickArt(pickedId: String, sc: Screen) {
            val p = pickArt ?: return
            when (p.mode) {
                PickArt.Mode.Append -> {
                    pickArt = null
                    searchOpen = false
                    mediaMode = MediaMode.AddVersion(pickedId)
                    showMedia = true
                }
                PickArt.Mode.Apply -> {
                    pickArt = null
                    searchOpen = false
                    editId = pickedId
                }
                PickArt.Mode.Link -> {
                    if (pickedId == p.artId) {
                        toast(ctx, "不能关联自己")
                        return
                    }
                    val srcArt = sc.arts.firstOrNull { it.id == p.artId } ?: return
                    val dstArt = sc.arts.firstOrNull { it.id == pickedId } ?: return
                    pickArt = null
                    searchOpen = false
                    linkTwoTargets = srcArt to dstArt
                }
                PickArt.Mode.AdoptDerived -> {
                    if (pickedId == p.artId) {
                        toast(ctx, "不能选自己")
                        return
                    }
                    val target = sc.arts.firstOrNull { it.id == pickedId } ?: return
                    if (target.kind != ArtKind.Artwork) {
                        toast(ctx, "它已经是非稿件了")
                        return
                    }
                    adoptConfirm = pickedId to p.artId
                }
                PickArt.Mode.MoveVersions -> {
                    if (pickedId == p.artId) {
                        toast(ctx, "不能合并到当前同一件稿件")
                        return
                    }
                    val r = sc.root
                    if (r == null) {
                        toast(ctx, "演示库不能改")
                        return
                    }
                    val dstTitle = sc.arts.firstOrNull { it.id == pickedId }?.title?.ifBlank { "未命名" } ?: "未命名"
                    val srcId = p.artId
                    val verIds = p.verIds
                    scope.launch {
                        val moved = withContext(Dispatchers.IO) {
                            runCatching {
                                OperationJournal.run(r, "art", "将 ${verIds.size} 个版本并入「$dstTitle」") {
                                    ArtworkCommands.moveVersionsToArt(r, srcId, pickedId, verIds, sc.tax)
                                }
                            }.getOrElse { 0 }
                        }
                        if (moved > 0) {
                            pickArt = null
                            searchOpen = false
                            toast(ctx, "已将 $moved 个版本并入「$dstTitle」")
                            tick++
                        } else {
                            toast(ctx, "合并失败，检查源稿是否仍存在")
                        }
                    }
                }
            }
        }

        fun updateLinkLabel(
            origFromId: String,
            origToId: String,
            newLabel: String,
            swapDirection: Boolean,
            reverseLabel: String?,
            sc: Screen,
        ) {
            val r = sc.root
            if (r == null) {
                toast(ctx, "演示库不能改")
                return
            }
            scope.launch {
                val finalFrom = if (swapDirection) origToId else origFromId
                val finalTo = if (swapDirection) origFromId else origToId
                val finalRev = reverseLabel.orEmpty()
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        OperationJournal.run(r, "link", "修改双向关联标签") {
                            ArtworkCommands.linkBidirectional(
                                root = r,
                                srcIds = listOf(finalFrom),
                                dstIds = listOf(finalTo),
                                labelForDst = newLabel,
                                labelForSrc = finalRev,
                                tax = sc.tax,
                            ) > 0
                        }
                    }.getOrElse { false }
                }
                if (ok) {
                    toast(ctx, "已更新双向关联标签")
                    tick++
                } else {
                    toast(ctx, "修改失败")
                }
            }
        }

        fun removeSingleLink(artId: String, targetId: String, sc: Screen) {
            val r = sc.root
            if (r == null) {
                toast(ctx, "演示库不能改")
                return
            }
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        OperationJournal.run(r, "link", "解除双向关联") {
                            ArtworkCommands.unlinkBidirectional(r, artId, targetId, sc.tax)
                        }
                    }.getOrElse { false }
                }
                if (ok) {
                    toast(ctx, "已解除关联")
                    tick++
                } else {
                    toast(ctx, "解除失败")
                }
            }
        }

        fun unlinkArt(artId: String, sc: Screen) {
            val r = sc.root
            if (r == null) {
                toast(ctx, "演示库不能改")
                return
            }
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        OperationJournal.run(r, "unlink", "清空关联") {
                            ArtworkCommands.clearAllLinksBidirectional(r, artId, sc.tax)
                        }
                    }.getOrElse { false }
                }
                if (ok) {
                    toast(ctx, "已解除关联")
                    tick++
                } else {
                    toast(ctx, "解除失败")
                }
            }
        }

        // 屏幕取字：无障碍服务识别成功后把 App 拉到前台，结果放在 SenseHandoff。
        //
        // 两条路：
        // 1. **先指过目标**（在详情页点过球）→ 直接进那张稿的「编辑信息」，预填识别结果。
        //    这是主路径：图多半早就导入过了，不用再选一次。
        // 2. 没指过目标 → 弹框问「新建一稿 / 套用到已有」（忘了先点「取」时的兜底）。
        val senseDraft = SenseHandoff.draft
        val senseSeq = SenseHandoff.draftSeq
        LaunchedEffect(senseDraft, senseSeq) {
            if (senseDraft != null) {
                // 收到即消费，避免未录入退出后旧 draft 滞留导致下次同内容取字不触发重组
                SenseHandoff.draft = null
                val target = SenseHandoff.takeTarget()
                if (target != null) {
                    senseAsk = null
                    senseCaptureDraft = null
                    senseApply = senseDraft
                    tab = 0
                    editId = target
                } else {
                    senseAsk = senseDraft
                }
            }
        }

        // 「点一张稿」横幅（取字套用 / 关联原稿 / 转为制品共用）。
        // 文案在这里算，画由 BrowseScreen 负责 —— 以前是 `align(TopCenter)` 的浮层，
        // 和「稿库」大标题叠在一起；现在排在标题下方、随内容下移。
        val curPick = pickArt
        LaunchedEffect(curPick, senseApply) {
            if (curPick?.mode == PickArt.Mode.Apply && senseApply == null) {
                pickArt = null
                senseApply = null
            }
        }
        val pickHint = if (curPick != null && !detailOpen && !selecting && !showMedia && picked == null && editId == null) {
            when (curPick.mode) {
                PickArt.Mode.Append -> "选择要追加版本的稿件"
                PickArt.Mode.Apply -> if (senseApply != null) "点击想要录入的稿件" else null
                PickArt.Mode.Link -> "点一张稿作为它的原稿"
                PickArt.Mode.AdoptDerived -> {
                    val srcTitle = s?.arts?.firstOrNull { it.id == curPick.artId }?.title?.ifBlank { "未命名" } ?: "原稿"
                    "点一张已有稿件，转为「$srcTitle」的制品"
                }
                PickArt.Mode.MoveVersions ->
                    "点一张目标稿件，将 ${curPick.verIds.size} 个版本并入其中"
            }
        } else null

        val folderCover = remember { CoverProgressState() }
        val fullCover = remember { CoverProgressState() }

        fun requestFolderScan(sc: Screen) {
            when {
                !sc.hasPerm -> {
                    toast(ctx, "请先授予所有文件访问权限")
                    openAllFilesSettings(ctx)
                }
                sc.demo || sc.root == null -> {
                    toast(ctx, "请先选择或新建一个本地稿仓目录")
                    showDirPicker = true
                }
                !folderScanBusy -> {
                    showMedia = false
                    mediaMode = null
                    showFolderScan = true
                }
            }
        }

        if (s == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center).size(28.dp),
                color = Accent,
            )
        } else {
            ThemeAnimator()
            // 底栏仅在稿库自身进入多选态（切换成动作条）时收起；
            // 打开任何二级全屏页时底栏与主界面一起做轻微左移视差并留在底层，由上层二级页自然滑入遮盖、滑出显露
            val barsVisible = !selecting

            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val shift = maxOf(folderCover.value, fullCover.value)
                        if (shift > 0.001f) {
                            translationX = -size.width * 0.18f * shift
                        }
                    },
            ) {
                AppMainTabHost(
                    selectedTab = tab,
                    modifier = Modifier.fillMaxSize(),
                    homeContent = {
                        BrowseScreen(
                            arts = source,
                            gapSource = gapSource,
                            finishedQueue = gapQueue?.hadMatches == true && shown.isEmpty(),
                            searchAnchor = searchAnchor,
                            onAnchored = { searchAnchor = null },
                            presets = presets,
                            colorId = appliedColor,
                            onClearColor = { appliedColor = null },
                            hasBatch = recentBatch.isNotEmpty(),
                            onReceipt = { showReceipt = true },
                            batchOnly = batchOnly,
                            onBatch = {
                                batchOnly = !batchOnly
                                filter = Filter(sort = filter.sort, kind = if (batchOnly) KindFilter.All else KindFilter.Artwork)
                                appliedColor = null
                            },
                            onClearAll = {
                                appliedColor = null
                                batchOnly = false
                                filter = Filter(sort = filter.sort)
                            },
                            completedBatch = completedBatch,
                            onBatchConsumed = { completedBatch = null },
                            shown = shown,
                            lib = s.lib,
                            tax = s.tax,
                            tags = s.tags,
                            allCount = s.arts.size,
                            demo = s.demo,
                            hasPerm = s.hasPerm,
                            filter = filter,
                            columns = columns,
                            onColumns = {
                                columns = it
                                prefs.gridColumns = it
                            },
                            onFilter = { filter = it },
                            onOpenFilter = { showFilter = true },
                            onOpenSearch = { draft = applied; searchOpen = true },
                            onGrant = { openAllFilesSettings(ctx) },
                            onPickRoot = { showDirPicker = true },
                            onOpen = {
                                val id = shown[it].id
                                if (pickArt != null) handlePickArt(id, s) else {
                                    customDetailList = null
                                    customDetailLabel = null
                                    detailId = id
                                }
                            },
                            onAssign = { beginAssign(BatchSource.Library, it) },
                            onMerge = { mergeTargets = it },
                            onDelete = { deleteTargets = it },
                            onBatchLink = { list -> if (list.size == 2) linkTwoTargets = list[0] to list[1] },
                            onExport = { exportBatch(it, s) },
                            onSelectingChange = { selecting = it },
                            pickHint = pickHint,
                            onCancelPick = { cancelPick() },
                            lastCleanedId = lastCleanedId,
                            lastStarredId = lastStarredId,
                            isActiveTab = tab == 0,
                            onOpenFolderScan = { requestFolderScan(s) },
                            onExpandVersions = { a -> expandedVersionsArtId = a.id },
                            onOpenVersion = { artId, verId ->
                                if (pickArt != null) {
                                    handlePickArt(artId, s)
                                } else {
                                    customDetailList = null
                                    customDetailLabel = null
                                    detailSession.versions[artId] = verId
                                    detailId = artId
                                }
                            },
                            expandVersions = expandVersions,
                            galleryScope = galleryScope,
                            onGalleryScope = { nextScope ->
                                galleryScope = nextScope
                                if (filter.gaps.isNotEmpty()) {
                                    filter = filter.copy(gaps = emptySet())
                                }
                            },
                            referenceLinkStats = referenceStats,
                        )
                    },
                    otherTabContent = { page ->
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(Ink)
                                .pointerInput(Unit) { detectTapGestures {} },
                        ) {
                            when (page) {
                                1 -> SubLibraryScreen(
                                    arts = s.arts,
                                    folders = s.folders,
                                    lib = s.lib,
                                    columns = columns,
                                    onColumns = {
                                        columns = it
                                        prefs.gridColumns = it
                                    },
                                    demo = s.demo,
                                    view = subLibView,
                                    onView = { subLibView = it },
                                    sort = subLibSort,
                                    onSort = { subLibSort = it },
                                    onOpenSearch = { fid ->
                                        draft = QueryDraft(
                                            filter = Filter(
                                                kind = KindFilter.NonArt,
                                                folderId = fid,
                                                sort = subLibSort,
                                            ),
                                            colorId = null,
                                            batchOnly = false,
                                        )
                                        searchOpen = true
                                    },
                                    onOpenFilter = { fid ->
                                        filter = Filter(
                                            kind = KindFilter.NonArt,
                                            folderId = fid,
                                            sort = subLibSort,
                                        )
                                        showFilter = true
                                    },
                                    onOpen = { list, idx, label ->
                                        val target = list.getOrNull(idx) ?: return@SubLibraryScreen
                                        customDetailList = list.map { it.id }
                                        customDetailLabel = label
                                        detailId = target.id
                                    },
                                    onOpenVersion = { list, artId, verId, label ->
                                        customDetailList = list.map { it.id }
                                        customDetailLabel = label
                                        detailSession.versions[artId] = verId
                                        detailId = artId
                                    },
                                    onExpandVersions = { a -> expandedVersionsArtId = a.id },
                                    expandVersions = expandVersions,
                                    onAssign = { beginAssign(BatchSource.Library, it) },
                                    onMerge = { mergeTargets = it },
                                    onDelete = { deleteTargets = it },
                                    onExport = { exportBatch(it, s) },
                                    onBatchLink = { list -> if (list.size == 2) linkTwoTargets = list[0] to list[1] },
                                    onSelectingChange = { selecting = it },
                                    isActiveTab = tab == 1,
                                    onBack = { tab = 0 },
                                )

                                2 -> TaxonomyScreen(
                                    tax = s.tax,
                                    folders = s.folders,
                                    arts = s.arts,
                                    lib = s.lib,
                                    root = s.root,
                                    onChanged = { tick++ },
                                    onBack = { tab = 0 },
                                    onOpenRole = {
                                        roleOpenId = null
                                        roleViewId = it
                                    },
                                    onOpenWorld = { worldView = it },
                                    onOpenFolder = { f ->
                                        folderOpenId = null
                                        val isSys = f.folderId != null && s.folders.byId(f.folderId)?.system != null
                                        folderFilter = Filter(
                                            folderId = f.folderId ?: UNSORTED_FOLDER,
                                            kind = if (isSys) KindFilter.All else KindFilter.Artwork,
                                        )
                                        folderView = f
                                    },
                                    onOpenArtist = { id ->
                                        artistOpenId = null
                                        artistView = id
                                    },
                                    onFilterTag = { tag ->
                                        resumeTagPage = true
                                        filterFromDetail(Filter(tags = setOf(tag), sort = filter.sort))
                                    },
                                    artists = s.artists,
                                    tags = s.tags,
                                    resumeTagPage = resumeTagPage,
                                    onConsumeResumeTag = { resumeTagPage = false },
                                    tagListState = taxonomyTagListState,
                                    visionTick = visionTick,
                                    onOpenVisionTag = { raw -> visionTagView = raw },
                                    onOpenVisionIndex = { showVisionIndex = true },
                                    onVisionChanged = { visionTick++ },
                                )

                                else -> ProfileScreen(
                                    root = s.root,
                                    demo = s.demo,
                                    hasPerm = s.hasPerm,
                                    count = s.arts.countedOnly().size,
                                    onPickRoot = { showDirPicker = true },
                                    onGrant = { openAllFilesSettings(ctx) },
                                    mirrorBusy = mirrorBusy,
                                    mirrorCount = mirrorCount,
                                    mirrorDone = mirrorDone,
                                    mirrorTotal = mirrorTotal,
                                    nameFields = nameFields,
                                    onNameFields = {
                                        nameFields = it
                                        prefs.mirrorNameFields = it
                                    },
                                    trashSlots = trashSlots,
                                    trashVersions = trashVersions,
                                    onOpenTrash = { showTrash = true },
                                    onOpenQuarantine = { showQuarantine = true },
                                    quarantineTick = tick,
                                    onOpenHistory = { showHistory = true },
                                    onOpenDoctor = { showDoctor = true },
                                    onOpenSimilar = { showSimilar = true },
                                    onOpenVisionIndex = { showVisionIndex = true },
                                    onOpenFolderScan = { requestFolderScan(s) },
                                    lib = s.lib,
                                    arts = s.arts,
                                    tax = s.tax,
                                    artists = s.artists,
                                    tags = s.tags,
                                    folders = s.folders,
                                    names = names,
                                    petLabel = petLabel,
                                    onPetLabel = {
                                        petLabel = it
                                        prefs.petLabel = it
                                    },
                                    autoFoldRoleTagGroups = autoFoldRoleTagGroups,
                                    onAutoFoldRoleTagGroups = {
                                        autoFoldRoleTagGroups = it
                                        prefs.autoFoldRoleTagGroups = it
                                    },
                                    onTagsChanged = { tick++ },
                                    themePreset = ThemeState.preset,
                                    onThemePreset = {
                                        ThemeState.select(it)
                                        prefs.themePreset = it.id
                                    },
                                    autoPlayGif = autoPlayGif,
                                    onAutoPlayGif = onAutoPlayGif,
                                    hidePrices = hidePrices,
                                    onHidePrices = onHidePrices,
                                    expandVersions = expandVersions,
                                    onExpandVersions = onExpandVersions,
                                    showCardTitle = showCardTitle,
                                    showFilmstrip = showFilmstrip,
                                    onOpenCardDisplay = { showCardDisplay = true },
                                    onOpenStats = { showStats = true },
                                    onOpenGaps = {
                                        galleryScope = GalleryScope.Artworks
                                        batchOnly = false
                                        appliedColor = null
                                        filter = Filter(gaps = Gap.entries.toSet(), sort = filter.sort)
                                        tab = 0
                                    },
                                    onSyncMirror = {
                                        if (s.root != null && !mirrorBusy) {
                                            showMirrorPreview = true
                                        }
                                    },
                                    mirrorPolicies = mirrorPolicies,
                                    mirrorAutoCleanExtra = mirrorAutoCleanExtra,
                                    onMirrorAutoCleanExtra = {
                                        mirrorAutoCleanExtra = it
                                        prefs.mirrorAutoCleanExtra = it
                                    },
                                    onOpenMirrorRules = { showMirrorRules = true },
                                    onOpenMirrorPreview = {
                                        if (s.root != null && !mirrorBusy) showMirrorPreview = true
                                    },
                                    onRefreshMirrorCount = {
                                        val r = s.root
                                        if (r != null) {
                                            scope.launch {
                                                mirrorCount = withContext(Dispatchers.IO) { Mirror.lastCount(r) }
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    },
                )

                com.yejing.artvault.ui.component.CenterActionMenuOverlay(
                    visible = barsVisible && centerMenuOpen,
                    posterCount = shown.size,
                    onPoster = {
                        centerMenuOpen = false
                        if (shown.isNotEmpty()) posterTarget = shown to filter
                    },
                    onDismiss = { centerMenuOpen = false },
                    onNewArtwork = {
                        centerMenuOpen = false
                        if (s.demo) {
                            showDirPicker = true
                        } else {
                            mediaMode = MediaMode.NewArtwork
                            showMedia = true
                        }
                    },
                    onAppend = {
                        centerMenuOpen = false
                        if (s.demo) showDirPicker = true else enterPickMode(PickArt(PickArt.Mode.Append))
                    },
                    onScan = {
                        centerMenuOpen = false
                        if (s.demo) showDirPicker = true else requestFolderScan(s)
                    },
                )

                if (barsVisible) {
                    GaoBottomBar(
                        selected = tab,
                        onSelect = {
                            centerMenuOpen = false
                            tab = it
                        },
                        menuOpen = centerMenuOpen,
                        galleryScope = galleryScope,
                        onCapture = { centerMenuOpen = !centerMenuOpen },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }

        // 覆盖层的「垫子」：Compose 里 background 不拦截指针事件，覆盖层的空白处会一路
        // 穿透到底下的 tab 页（真踩过：回收站空态能点到「我的」里的「同步到相册」）。
        // 垫在覆盖层下面、tab 页上面：覆盖层自己的可点元素在更上层不受影响。
        if (overlayOpen || detailOpen) {
            Box(
                Modifier
                    .matchParentSize()
                    .pointerInput(Unit) { detectTapGestures { } }
            )
        }

        // 文件夹二级页放在「垫子之上、覆盖层之下」：上层再叠编辑/赋值/选关联时同步做 -22% 左移视差
        val folderSnap = if (folderView != null && s != null) {
            FolderSnap(folderView!!.folderId, folderOpenId, folderGrid)
        } else null
        AppSlidePageHost(
            target = folderSnap,
            keyOf = { "folder:${it.folderId ?: UNSORTED_FOLDER}" },
            coverState = folderCover,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val c = fullCover.value
                    if (c > 0.001f) {
                        translationX = -size.width * 0.22f * c
                    }
                },
        ) { fSnap ->
            if (s == null) return@AppSlidePageHost
            val fid = fSnap.folderId
            val lockedFolder = fid ?: UNSORTED_FOLDER
            val lockedKind = if (fid != null && s.folders.byId(fid)?.system != null) KindFilter.All else null
            FolderScreen(
            folderId = fid,
            root = s.root,
            folders = s.folders,
            arts = s.arts,
            lib = s.lib,
            tax = s.tax,
            names = names!!,
            columns = columns,
            filter = folderFilter ?: Filter(folderId = lockedFolder, kind = lockedKind ?: KindFilter.Artwork),
            onFilter = { folderFilter = it.copy(folderId = lockedFolder, kind = lockedKind ?: it.kind) },
            onOpenFilter = { showFilter = true },
            openId = fSnap.openArtId,
            onOpenId = {
                val prev = folderOpenId
                folderOpenId = it
                if (it == null) clearScrollIfClosed(prev)
            },
            onClose = {
                val prev = folderOpenId
                folderOpenId = null
                folderView = null
                folderFilter = null
                clearScrollIfClosed(prev)
            },
            onChanged = { tick++ },
            restoreIds = restoreFor(BatchSource.Folder),
            onRestored = { restoreIds = null },
            onAssign = { beginAssign(BatchSource.Folder, it) },
            onMerge = { mergeTargets = it },
            onDelete = { deleteTargets = it },
            onExport = { exportBatch(it, s) },
            onAddVersion = { id ->
                mediaMode = MediaMode.AddVersion(id)
                showMedia = true
            },
            onManageVersions = { id -> versionOf = id },
            onEdit = { a -> editId = a.id },
            onOpenArt = ::openArtFromDetail,
            onAddDerived = { id -> addDerivedAsk = id },
            onUnlink = { id -> unlinkArt(id, s) },
            onPickSource = { id -> linkPickerSources = listOf(id) },
            onOpenLinksView = { id ->
                linksViewArtId = id
                linksViewOnTop = true
            },
            onRemoveLink = { artId, targetId -> removeSingleLink(artId, targetId, s) },
            onEditLinkLabel = { origFrom, origTo, lbl, swap, rev -> updateLinkLabel(origFrom, origTo, lbl, swap, rev, s) },
            onOpenRole = ::openRoleFromDetail,
            onOpenArtist = ::openArtistFromDetail,
            onFilterTag = { tag -> filterFromDetail(Filter(tags = setOf(tag), sort = filter.sort)) },
            onFilterWorld = { wid -> filterFromDetail(Filter(worldId = wid, sort = filter.sort)) },
            gridSession = fSnap.grid,
            onMoveVersionsToArt = ::enterMoveVersions,
            )
        }

        fun fullScreenSnap(): OverlaySnap? = if (s == null) null else when {
            linkPickerSources != null -> OverlaySnap.LinkPicker(linkPickerSources!!)
            versionOf != null -> OverlaySnap.Version(versionOf!!)
            showHistory && s.root != null -> OverlaySnap.History
            showTrash && s.root != null -> OverlaySnap.Trash
            posterTarget != null -> OverlaySnap.Poster
            assignTargets != null -> OverlaySnap.Assign(assignTargets!!)
            editId != null && s.root != null -> OverlaySnap.Edit(editId!!)
            sel != null -> OverlaySnap.Capture(
                items = sel,
                isNewDerived = mediaMode is MediaMode.NewDerived,
                sourceId = (mediaMode as? MediaMode.NewDerived)?.sourceId,
            )
            showMedia -> OverlaySnap.Media
            linksViewOnTop && linksViewArtId != null -> OverlaySnap.LinksTop(linksViewArtId!!)
            linkedArtId != null -> OverlaySnap.Linked(linkedArtId!!, linkedSession)
            linksViewArtId != null -> OverlaySnap.Links(linksViewArtId!!)
            roleGraphTarget != null -> OverlaySnap.RoleGraph(roleGraphTarget!!.first, roleGraphTarget!!.second)
            roleViewId != null -> OverlaySnap.Role(roleViewId!!, roleOpenId, rolePage)
            worldView != null -> OverlaySnap.World(worldView!!.worldId)
            artistView != null -> OverlaySnap.Artist(artistView!!, artistOpenId, artistGrid)
            detailOpen && visibleDetailId != null -> OverlaySnap.Detail(visibleDetailId)
            showVisionIndex -> OverlaySnap.VisionIndex
            visionTagView != null -> OverlaySnap.VisionTag(visionTagView!!)
            searchOpen -> OverlaySnap.Search
            showCardDisplay -> OverlaySnap.CardDisplay
            showStats -> OverlaySnap.Stats
            showMirrorRules -> OverlaySnap.MirrorRules
            showMirrorPreview && s.root != null -> OverlaySnap.MirrorPreview
            showDoctor && s.root != null -> OverlaySnap.Doctor
            showQuarantine && s.root != null -> OverlaySnap.Quarantine
            showSimilar -> OverlaySnap.Similar
            else -> null
        }
        AppSlidePageHost(
            target = fullScreenSnap(),
            keyOf = { it.routeKey },
            rankOf = { it.rank },
            coverState = fullCover,
            modifier = Modifier.fillMaxSize(),
        ) { snap ->
        if (s == null) return@AppSlidePageHost
        when (snap) {
            is OverlaySnap.LinkPicker -> {
                val srcIds = snap.srcIds
                val sources = srcIds.mapNotNull { id -> s.arts.firstOrNull { it.id == id } }
                if (sources.isEmpty()) {
                    LaunchedEffect(srcIds) { linkPickerSources = null }
                } else {
                    ArtLinkPicker(
                        sourceArts = sources,
                        allArts = s.arts,
                        lib = s.lib,
                        tax = s.tax,
                        names = names!!,
                        tags = s.tags,
                        folders = s.folders,
                        prefs = prefs,
                        onClose = { linkPickerSources = null },
                        onConfirm = { targetIds, labelForTargets, labelForSources ->
                            val r = s.root
                            if (r == null) {
                                toast(ctx, "演示库不能改")
                                return@ArtLinkPicker
                            }
                            linkPickerSources = null
                            scope.launch {
                                val done = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val opTitle = if (sources.size > 1) {
                                            "批量双向关联 ${sources.size}×${targetIds.size} 项"
                                        } else {
                                            "双向关联 ${targetIds.size} 项"
                                        }
                                        OperationJournal.run(r, "link", opTitle) {
                                            ArtworkCommands.linkBidirectional(
                                                root = r,
                                                srcIds = srcIds,
                                                dstIds = targetIds,
                                                labelForDst = labelForTargets,
                                                labelForSrc = labelForSources,
                                                tax = s.tax,
                                            )
                                        }
                                    }.getOrDefault(0)
                                }
                                if (done > 0) {
                                    toast(
                                        ctx,
                                        if (sources.size > 1) "已为 ${sources.size} 件双向关联 ${targetIds.size} 项"
                                        else "已双向关联 ${targetIds.size} 项",
                                    )
                                    tick++
                                } else {
                                    toast(ctx, "关联失败")
                                }
                            }
                        },
                    )
                }
            }

            is OverlaySnap.Version -> {
                val vid = snap.artId
                val target = s.arts.firstOrNull { it.id == vid }
                if (target == null) {
                    // 稿件被删/合并掉了：不能在这里直接写 state（组合期间赋值会抖），走副作用
                    LaunchedEffect(versionOf) { versionOf = null }
                } else {
                    VersionScreen(
                        art = target,
                        lib = s.lib,
                        root = s.root,
                        tax = s.tax,
                        folders = s.folders,
                        onClose = { versionOf = null },
                        // 改完立刻重载：详情页还在下面，回来要看得到新名字/新顺序
                        onChanged = { tick++ },
                        onAddVersion = { id ->
                            mediaMode = MediaMode.AddVersion(id)
                            showMedia = true
                        },
                    )
                    // 版本页自己接管返回，必须在 VersionScreen 之后再注册一次（后注册者优先）。
                    //
                    // 原因：归档页（FolderScreen）是独立叠加层，不在 when 里——它被版本页盖住时
                    // 仍然留在组合中，里面详情页的 BackHandler 也还注册着。那个更晚注册、优先级更高，
                    // 于是前两次返回都被它吃掉（先关看不见的详情，再关版本页），要按三次才退干净。
                    // 角色页/画师页在 when 里与版本页互斥，所以没这个毛病。
                    BackHandler {
                        android.util.Log.d("GaoCangBack", "versionScreen")
                        versionOf = null
                    }
                }
            }

            OverlaySnap.History -> if (s.root != null) HistoryScreen(
                root = s.root,
                lib = s.lib,
                names = VaultNames(s.artists, s.tags),
                onOpenArt = { artId ->
                    showHistory = false
                    detailId = artId
                },
                onClose = { showHistory = false },
                onChanged = { tick++ },
                onUndo = {
                    pendingUndoSync = true
                    tick++
                },
            )

            OverlaySnap.Trash -> if (s.root != null) TrashScreen(
                root = s.root,
                lib = s.lib,
                names = VaultNames(s.artists, s.tags),
                onClose = { showTrash = false },
                onChanged = { tick++ },
                onOpenArt = { artId ->
                    showTrash = false
                    detailId = artId
                },
            )

            OverlaySnap.Quarantine -> if (s.root != null) QuarantineScreen(
                root = s.root,
                lib = s.lib,
                tax = s.tax,
                onChanged = { tick++ },
                onOpenArt = { linkedArtId = it },
                onClose = {
                    showQuarantine = false
                    tick++
                },
            )

            is OverlaySnap.Assign -> {
                val tg = snap.targets
                val root = s.root
                androidx.compose.runtime.key(batchAttempt) {
                    AssignScreen(
                        retryNotice = retryNotice,
                        arts = s.arts,
                        targets = tg,
                        tax = s.tax,
                        artists = s.artists,
                        tags = s.tags,
                        folders = s.folders,
                        onApply = { patch ->
                            if (root == null) {
                                toast(ctx, "演示库不能改")
                            } else {
                                // 画师/标签的名字在 applyPatch 里 ensure 成 id（没有就建实体），
                                // 实体化之后不再需要「改名跟档案」那套补偿逻辑
                                scope.launch {
                                    if (busy != null || assignTargets != tg) return@launch
                                    val total = tg.size
                                    var entityFailure: String? = null
                                    val successes = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
                                    busy = Busy("正在赋值", 0, total)
                                    try {
                                        kotlinx.coroutines.coroutineScope {
                                            val progressScope = this
                                            OperationJournal.run(root, "assign", "批量赋值 $total 件") {
                                                ArtworkCommands.assignReviewed(
                                                    root,
                                                    tg.map { it.id },
                                                    patch,
                                                    s.artists,
                                                    s.tags,
                                                    s.tax,
                                                    tg.associate { it.id to it.revision },
                                                    { successes.add(it) },
                                                    onEntityFailure = { entityFailure = it },
                                                ) { done, t ->
                                                    val step = if (t <= 30) 1 else 5
                                                    if (done % step == 0 || done == t) {
                                                        progressScope.launch { busy = Busy("正在赋值", done, t) }
                                                    }
                                                }
                                            }
                                        }
                                    } catch (t: Throwable) {
                                        busy = null
                                        toast(ctx, "赋值失败，已回滚：${t.message ?: "未知原因"}")
                                        tick++
                                        return@launch
                                    }
                                    busy = Busy("正在核对写入结果")
                                    batchRefresh = BatchRefresh(root, tg, successes.toSet(), entityFailure)
                                    tick++
                                }
                            }
                        },
                        onBack = ::leaveAssign,
                    )
                }
            }

            is OverlaySnap.Edit -> if (s.root != null) {
                val eid = snap.artId
                val target = s.arts.firstOrNull { it.id == eid }
                if (target == null) {
                    editId = null
                } else {
                    EditScreen(
                        art = target,
                        lib = s.lib,
                        root = s.root,
                        tax = s.tax,
                        arts = s.arts,
                        artists = s.artists,
                        tags = s.tags,
                        folders = s.folders,
                        names = names!!,
                        prefs = prefs,
                        draft = senseApply,
                        initialGap = initialGap?.takeIf { it.first == eid }?.second,
                        onBack = {
                            editId = null
                            senseApply = null
                        },
                        onSaved = {
                            editId = null
                            senseApply = null
                            tick++
                        },
                        onLinksChanged = { tick++ },
                    )
                    // 编辑页自己接管返回，必须在 EditScreen 之后再注册一次（后注册者优先）。
                    //
                    // 与版本管理页同一个坑：归档页（FolderScreen）是独立叠加层、不在 when 里，
                    // 它被编辑页盖住时仍然留在组合中，里面详情页的 BackHandler 也还注册着。
                    // 那个更晚注册、优先级更高，于是这一次返回被它吃掉——编辑页没关、详情没了，
                    // 看起来就是「返回键失灵，要按两次」。
                    BackHandler {
                        android.util.Log.d("GaoCangBack", "editScreen")
                        editId = null
                    }
                }
            }

            is OverlaySnap.Capture -> {
                val derivedSource = snap.sourceId?.let { srcId ->
                    s.arts.firstOrNull { it.id == srcId }
                }
                val isNewDerived = snap.isNewDerived
                CaptureScreen(
                    items = snap.items,
                    root = if (s.demo) null else s.root,
                    lib = s.lib,
                    tax = s.tax,
                    arts = s.arts,
                    artists = s.artists,
                    tags = s.tags,
                    folders = s.folders,
                    names = names!!,
                    prefs = prefs,
                    draft = senseCaptureDraft,
                    kind = if (isNewDerived) ArtKind.NonArt else ArtKind.Artwork,
                    sourceArt = derivedSource,
                    allowKindSwitch = !isNewDerived,
                    onOpenExistingArt = { artId ->
                        picked = null
                        mediaDraftPicked = emptyList()
                        showMedia = false
                        mediaMode = null
                        senseCaptureDraft = null
                        SenseHandoff.draft = null
                        detailId = artId
                    },
                    onBack = { remaining ->
                        // 退回选图时不置空 mediaMode，保留制品意图与当前已选图片
                        mediaDraftPicked = remaining.map { it.uri.toString() }
                        picked = null
                        showMedia = true
                    },
                    onSaved = {
                        receipt = it.takeIf { r -> r.result.createdIds.isNotEmpty() }
                        batchOnly = false
                        showReceipt = false
                        picked = null
                        mediaDraftPicked = emptyList()
                        showMedia = false
                        mediaMode = null
                        // 用掉了就清掉：否则下次「＋」建档会莫名其妙带上一次的价格/画师
                        senseCaptureDraft = null
                        SenseHandoff.draft = null
                        tick++
                    },
                )
            }

            OverlaySnap.Media -> {
            MediaPickerScreen(
                // 库内自产目录不进选择器：镜像刚写完就是最新的 DATE_ADDED，
                // 不排除会整屏堆在最前面（用户实际踩到）
                excludeDirs = s.root?.let { Mirror.generatedDirs(it) } ?: emptyList(),
                onOpenFolderScan = if (mediaMode == MediaMode.NewArtwork && senseCaptureDraft == null && !s.demo && s.root != null) {
                    { requestFolderScan(s) }
                } else null,
                initialPicked = mediaDraftPicked,
                onClose = {
                    showMedia = false
                    mediaMode = null
                    mediaDraftPicked = emptyList()
                    // 没选图就退出 = 放弃这次识别结果，别留着让下一次建档吃进去
                    senseCaptureDraft = null
                    SenseHandoff.draft = null
                },
                onDone = { list ->
                    val mode = mediaMode
                    if (mode is MediaMode.AddVersion && s.root != null) {
                        val target = mode.artId
                        showMedia = false
                        mediaMode = null
                        scope.launch {
                            val hits = withContext(Dispatchers.IO) {
                                findDuplicateConflicts(ctx, list, s.arts)
                            }
                            if (hits.isNotEmpty()) {
                                addVersionDup = Triple(target, list, hits)
                                return@launch
                            }
                            val r = withContext(Dispatchers.IO) {
                                val known = s.arts.flatMap { a -> a.versions.map { it.blob } }.toSet()
                                appendVersions(ctx, s.root, target, list, known)
                            }
                            toast(
                                ctx,
                                when {
                                    r.done > 0 && r.skipped > 0 -> "已加入 ${r.done} 个版本，${r.skipped} 张已在库"
                                    r.done > 0 -> "已加入 ${r.done} 个版本"
                                    r.skipped > 0 && r.failed == 0 -> "这 ${r.skipped} 张都已经在这个槽里了"
                                    else -> "没加进去：${r.firstError ?: "未知原因"}"
                                }
                            )
                            tick++
                        }
                    } else {
                        picked = list
                        mediaDraftPicked = list.map { it.uri.toString() }
                        showMedia = false
                    }
                },
            )
            // 与编辑页/版本页同一个坑：从归档页的详情点「＋加版本」时，归档页（独立叠加层）
            // 仍在组合中，它里面详情页的 BackHandler 更晚注册，会先被这次返回触发。
            // 在选择器之后接管一次，保证一次返回就回到详情。
            BackHandler {
                android.util.Log.d("GaoCangBack", "mediaPicker")
                showMedia = false
                mediaMode = null
                mediaDraftPicked = emptyList()
                senseCaptureDraft = null
                SenseHandoff.draft = null
            }
            }

            is OverlaySnap.LinksTop -> {
                val anchor = s.arts.firstOrNull { it.id == snap.artId }
                if (anchor == null) {
                    LaunchedEffect(linksViewArtId) {
                        linksViewArtId = null
                        linksViewOnTop = false
                    }
                } else {
                    LinksScreen(
                        anchorArt = anchor,
                        allArts = s.arts,
                        lib = s.lib,
                        tax = s.tax,
                        names = names!!,
                        folders = s.folders,
                        root = s.root,
                        onClose = {
                            linksViewArtId = null
                            linksViewOnTop = false
                        },
                        onOpenArt = { id ->
                            linksViewOnTop = false
                            openArtFromDetail(id)
                        },
                        onAddLinks = { id -> linkPickerSources = listOf(id) },
                        onRemoveOutgoing = { aId, tId -> removeSingleLink(aId, tId, s) },
                        onEditLink = { origFrom, origTo, lbl, swap, rev -> updateLinkLabel(origFrom, origTo, lbl, swap, rev, s) },
                        onExport = { list -> exportBatch(list, s) },
                    )
                }
            }

            is OverlaySnap.Linked -> {
                val target = s.arts.firstOrNull { it.id == snap.artId }
                if (target == null) {
                    LaunchedEffect(linkedArtId) { linkedArtId = null }
                } else {
                    DetailScreen(
                        arts = listOf(target),
                        lib = s.lib,
                        tax = s.tax,
                        names = names!!,
                        root = s.root,
                        folders = s.folders,
                        rangeLabel = "关联查看",
                        startIndex = 0,
                        onAddVersion = { id ->
                            mediaMode = MediaMode.AddVersion(id)
                            showMedia = true
                        },
                        onEdit = { a -> editId = a.id },
                        onDelete = { a -> deleteTargets = listOf(a) },
                        onChanged = { tick++ },
                        onManageVersions = { id -> versionOf = id },
                        onPageChanged = {},
                        onClose = {
                            val prev = linkedArtId
                            linkedArtId = null
                            clearScrollIfClosed(prev)
                        },
                        allArts = s.arts,
                        onOpenArt = ::openArtFromDetail,
                        onAddDerived = { id -> addDerivedAsk = id },
                        onUnlink = { id -> unlinkArt(id, s) },
                        onPickSource = { id -> linkPickerSources = listOf(id) },
                        onOpenLinksView = { id ->
                            linksViewArtId = id
                            linksViewOnTop = true
                        },
                        onRemoveLink = { artId, targetId -> removeSingleLink(artId, targetId, s) },
                        onEditLinkLabel = { origFrom, origTo, lbl, swap, rev -> updateLinkLabel(origFrom, origTo, lbl, swap, rev, s) },
                        onOpenRole = ::openRoleFromDetail,
                        onOpenArtist = ::openArtistFromDetail,
                        onFilterTag = { tag -> filterFromDetail(Filter(tags = setOf(tag), sort = filter.sort)) },
                        onFilterWorld = { wid -> filterFromDetail(Filter(worldId = wid, sort = filter.sort)) },
                        session = snap.session,
            onMoveVersionsToArt = ::enterMoveVersions,
                    )
                }
            }

            is OverlaySnap.Links -> {
                val anchor = s.arts.firstOrNull { it.id == snap.artId }
                if (anchor == null) {
                    LaunchedEffect(linksViewArtId) { linksViewArtId = null }
                } else {
                    LinksScreen(
                        anchorArt = anchor,
                        allArts = s.arts,
                        lib = s.lib,
                        tax = s.tax,
                        names = names!!,
                        folders = s.folders,
                        root = s.root,
                        onClose = {
                            linksViewArtId = null
                            linksViewOnTop = false
                        },
                        onOpenArt = { id ->
                            linksViewOnTop = false
                            openArtFromDetail(id)
                        },
                        onAddLinks = { id -> linkPickerSources = listOf(id) },
                        onRemoveOutgoing = { aId, tId -> removeSingleLink(aId, tId, s) },
                        onEditLink = { origFrom, origTo, lbl, swap, rev -> updateLinkLabel(origFrom, origTo, lbl, swap, rev, s) },
                        onExport = { list -> exportBatch(list, s) },
                    )
                }
            }

            is OverlaySnap.RoleGraph -> {
                val focusRoleId = snap.focusRoleId
                val initWorldId = snap.initWorldId
                RoleGraphScreen(
                    root = s.root,
                    lib = s.lib,
                    tax = s.tax,
                    arts = s.arts,
                    petLabel = petLabel,
                    initialFocusRoleId = focusRoleId,
                    initialWorldId = initWorldId,
                    initialKind = filter.kind,
                    onClose = { roleGraphTarget = null },
                    onRelationsChanged = ::updateRoleRelations,
                    onOpenRole = { rId ->
                        roleGraphTarget = null
                        roleOpenId = null
                        roleViewId = rId
                    },
                    onFilterCoRoles = { rIds, coKind ->
                        roleGraphTarget = null
                        galleryScope = GalleryScope.Artworks
                        filterFromDetail(Filter(roleIds = rIds, roleMode = RoleMode.And, kind = coKind, sort = filter.sort))
                    },
                )
            }

            is OverlaySnap.Role -> RoleScreen(
                roleId = snap.roleId,
                root = s.root,
                folders = s.folders,
                arts = s.arts,
                lib = s.lib,
                tax = s.tax,
                columns = columns,
                names = names!!,
                tagBook = s.tags,
                openId = snap.openArtId,
                onOpenId = {
                    val prev = roleOpenId
                    roleOpenId = it
                    if (it == null) clearScrollIfClosed(prev)
                },
                onClose = {
                    val prev = roleOpenId
                    roleOpenId = null
                    roleViewId = null
                    clearScrollIfClosed(prev)
                },
                onChanged = { tick++ },
                onAddVersion = { id ->
                    mediaMode = MediaMode.AddVersion(id)
                    showMedia = true
                },
                onManageVersions = { id -> versionOf = id },
                onEdit = { a -> editId = a.id },
                restoreIds = restoreFor(BatchSource.Role),
                onRestored = { restoreIds = null },
                pageState = snap.page,
                onAssign = { beginAssign(BatchSource.Role, it) },
                onMerge = { mergeTargets = it },
                onDelete = { list -> deleteTargets = list },
                onExport = { exportBatch(it, s) },
                onOpenArt = ::openArtFromDetail,
                onAddDerived = { id -> addDerivedAsk = id },
                onUnlink = { id -> unlinkArt(id, s) },
                onPickSource = { id -> linkPickerSources = listOf(id) },
                onOpenLinksView = { id ->
                    linksViewArtId = id
                    linksViewOnTop = true
                },
                onRemoveLink = { artId, targetId -> removeSingleLink(artId, targetId, s) },
                onEditLinkLabel = { origFrom, origTo, lbl, swap, rev -> updateLinkLabel(origFrom, origTo, lbl, swap, rev, s) },
                onOpenRole = ::openRoleFromDetail,
                onOpenArtist = ::openArtistFromDetail,
                onFilterTag = { tag -> filterFromDetail(Filter(tags = setOf(tag), sort = filter.sort)) },
                onFilterWorld = { wid -> filterFromDetail(Filter(worldId = wid, sort = filter.sort)) },
                gridSession = snap.page.grid,
            onMoveVersionsToArt = ::enterMoveVersions,
                petLabel = petLabel,
                onOpenRoleGraph = { rId -> roleGraphTarget = rId to null },
                onRelationsChanged = ::updateRoleRelations,
                onFilterCoRoles = { rIds, coKind ->
                    galleryScope = GalleryScope.Artworks
                    filterFromDetail(Filter(roleIds = rIds, roleMode = RoleMode.And, kind = coKind, sort = filter.sort))
                },
            )

            is OverlaySnap.World -> WorldScreen(
                worldId = snap.worldId,
                root = s.root,
                arts = s.arts,
                tax = s.tax,
                onOpenRole = {
                    roleOpenId = null
                    roleViewId = it
                },
                onClose = { worldView = null },
                onChanged = { tick++ },
                onOpenRoleGraph = { roleGraphTarget = null to snap.worldId },
            )

            is OverlaySnap.Artist -> ArtistScreen(
                // artistView 存的是画师实体 id：改名只动实体，这个 id 永远不变
                artistId = snap.artistId,
                root = s.root,
                folders = s.folders,
                arts = s.arts,
                lib = s.lib,
                tax = s.tax,
                columns = columns,
                artists = s.artists,
                names = names!!,
                openId = snap.openArtId,
                onOpenId = {
                    val prev = artistOpenId
                    artistOpenId = it
                    if (it == null) clearScrollIfClosed(prev)
                },
                onClose = {
                    val prev = artistOpenId
                    artistOpenId = null
                    artistView = null
                    clearScrollIfClosed(prev)
                },
                onChanged = { tick++ },
                onAddVersion = { id ->
                    mediaMode = MediaMode.AddVersion(id)
                    showMedia = true
                },
                onManageVersions = { id -> versionOf = id },
                onEdit = { a -> editId = a.id },
                restoreIds = restoreFor(BatchSource.Artist),
                onRestored = { restoreIds = null },
                onAssign = { beginAssign(BatchSource.Artist, it) },
                onMerge = { mergeTargets = it },
                onDelete = { list -> deleteTargets = list },
                onExport = { exportBatch(it, s) },
                onOpenArt = ::openArtFromDetail,
                onAddDerived = { id -> addDerivedAsk = id },
                onUnlink = { id -> unlinkArt(id, s) },
                onPickSource = { id -> linkPickerSources = listOf(id) },
                onOpenLinksView = { id ->
                    linksViewArtId = id
                    linksViewOnTop = true
                },
                onRemoveLink = { artId, targetId -> removeSingleLink(artId, targetId, s) },
                onEditLinkLabel = { origFrom, origTo, lbl, swap, rev -> updateLinkLabel(origFrom, origTo, lbl, swap, rev, s) },
                onOpenRole = ::openRoleFromDetail,
                onOpenArtist = ::openArtistFromDetail,
                onFilterTag = { tag -> filterFromDetail(Filter(tags = setOf(tag), sort = filter.sort)) },
                onFilterWorld = { wid -> filterFromDetail(Filter(worldId = wid, sort = filter.sort)) },
                gridSession = snap.grid,
                onMoveVersionsToArt = ::enterMoveVersions,
            )

            is OverlaySnap.Detail -> {
                val did = visibleDetailId ?: snap.activeArtId
                val dIdx = detailResults.indexOfFirst { it.id == did }
                val dSolo = if (dIdx < 0) s.arts.firstOrNull { it.id == did } else null
                // 退出转场期间 detailId 已置空、resultSession 随之清空，不能让退出帧瞬间回落成「关联查看」：
                // 记住退出前最后一份有效列表与范围标签，退场动画期间保持冻结。
                var frozenArts by remember(snap.routeKey) { mutableStateOf<List<Art>>(emptyList()) }
                var frozenIdx by remember(snap.routeKey) { mutableIntStateOf(0) }
                var frozenLabel by remember(snap.routeKey) { mutableStateOf<String?>(null) }
                val liveLabel = when {
                    dIdx < 0 -> "关联查看"
                    customDetailLabel != null -> customDetailLabel
                    appliedColor != null -> VisionColor.swatchById(appliedColor)?.let { "${it.label} · 相似度" }
                    batchOnly -> "本批入库"
                    filter.gaps.size == 1 -> filter.gaps.first().label
                    galleryScope != GalleryScope.Artworks && filter.isEmpty -> galleryScope.label
                    else -> null
                }
                if (detailId != null && (dIdx >= 0 || dSolo != null)) {
                    frozenArts = if (dIdx >= 0) detailResults else listOf(dSolo!!)
                    frozenIdx = if (dIdx >= 0) dIdx else 0
                    frozenLabel = liveLabel
                }
                val renderArts = if (detailId != null) {
                    if (dIdx >= 0) detailResults else dSolo?.let(::listOf).orEmpty()
                } else {
                    frozenArts.ifEmpty { dSolo?.let(::listOf).orEmpty() }
                }
                val renderIdx = if (detailId != null) (if (dIdx >= 0) dIdx else 0) else frozenIdx.coerceIn(0, (renderArts.size - 1).coerceAtLeast(0))
                val renderLabel = if (detailId != null) liveLabel else frozenLabel
                if (renderArts.isNotEmpty()) {
                DetailScreen(
                arts = renderArts,
                lib = s.lib,
                tax = s.tax,
                names = names!!,
                root = s.root,
                folders = s.folders,
                filter = filter,
                rangeLabel = renderLabel,
                startIndex = renderIdx,
                onAddVersion = { id ->
                    mediaMode = MediaMode.AddVersion(id)
                    showMedia = true
                },
                onEdit = { a -> editId = a.id },
                // 详情页的删除也走同一套：先二次确认，再进 .trash
                onDelete = { a -> deleteTargets = listOf(a) },
                onChanged = { tick++ },
                // 详情页已经改用「页内版本模式」（卡 13），不再走这条独立页入口。
                // 接线保留是为了 `versionOf` 分支还能当回退；等版本模式验过一轮，
                // 本行 + 上面四个 `onManageVersions` 转发 + DetailScreen 的同名参数 + VersionScreen 一起删。
                onManageVersions = { id -> versionOf = id },
                // 翻页要回写到 detailId（仅当详情仍开着时回写，防止滑出期间惯性翻页把已关闭的详情重新拉起来）
                onPageChanged = {
                    if (detailId == did && (gapQueue == null || dIdx < 0 || it in queueIds)) {
                        detailId = it
                    }
                },
                onClose = {
                    val prev = detailId
                    if (prev != null && ((gapQueue != null && gapQueue.contains(prev)) ||
                            (resultSession?.entryId != prev && shown.any { it.id == prev }))) searchAnchor = prev
                    detailId = null
                    clearScrollIfClosed(prev)
                },
                allArts = s.arts,
                onOpenArt = ::openArtFromDetail,
                onAddDerived = { id -> addDerivedAsk = id },
                onUnlink = { id -> unlinkArt(id, s) },
                onPickSource = { id -> linkPickerSources = listOf(id) },
                onOpenLinksView = { id ->
                    linksViewArtId = id
                    linksViewOnTop = true
                },
                onRemoveLink = { artId, targetId -> removeSingleLink(artId, targetId, s) },
                onEditLinkLabel = { origFrom, origTo, lbl, swap, rev -> updateLinkLabel(origFrom, origTo, lbl, swap, rev, s) },
                onOpenRole = ::openRoleFromDetail,
                onOpenArtist = ::openArtistFromDetail,
                onFilterTag = { tag -> filterFromDetail(Filter(tags = setOf(tag), sort = filter.sort)) },
                onFilterWorld = { wid -> filterFromDetail(Filter(worldId = wid, sort = filter.sort)) },
                session = detailSession,
                onMoveVersionsToArt = ::enterMoveVersions,
                queueGaps = if (dIdx >= 0 && !s.demo) filter.gaps else emptySet(),
                onFillGap = { art, gap ->
                    when {
                        gap == Gap.NoRole && s.tax.roles.isEmpty() -> toast(ctx, "请先在分类页创建角色")
                        gap == Gap.NoWorld && s.tax.worlds.isEmpty() -> toast(ctx, "请先在分类页创建世界观")
                        gap == Gap.NoVerLabel -> versionOf = art.id
                        else -> {
                            initialGap = art.id to gap
                            editId = art.id
                        }
                    }
                },
            )
            }
            }

            OverlaySnap.VisionIndex -> VisionIndexScreen(
                root = s.root,
                arts = s.arts,
                lib = s.lib,
                onIndexChanged = { visionTick++ },
                onClose = { showVisionIndex = false },
            )

            is OverlaySnap.VisionTag -> VisionTagDetailScreen(
                rawTag = snap.rawTag,
                root = s.root,
                arts = s.arts,
                lib = s.lib,
                tax = s.tax,
                artists = s.artists,
                tags = s.tags,
                onOpenArt = { id -> detailId = id },
                onChanged = { tick++ },
                onVisionChanged = { visionTick++ },
                onClose = { visionTagView = null },
            )

            // 搜索页放在详情之后：从搜索结果进详情时，详情盖在上面；
            // 点选搜索结果时应用草稿，退出详情后回到同序的稿库。
            OverlaySnap.Search -> {
                var searchHistory by remember { mutableStateOf(prefs.searchHistory) }
                LaunchedEffect(draft.colorId, s.arts) {
                    colorIndexing = draft.colorId != null && VisionColor.indexedCount(ctx, s.arts) < s.arts.size
                    if (colorIndexing) {
                        try {
                            VisionColor.buildIndex(ctx, s.arts, s.lib)
                            visionTick++
                        } finally { colorIndexing = false }
                    }
                }
                val searchResults = remember(s, searchSource, draft, visionTick) {
                    draft.results(ctx, s, names!!, searchSource)
                }
                val ocrCount = remember(s.arts, visionTick) { VisionOcr.indexedCount(ctx, s.arts) }
                SearchScreen(
                    filter = draft.filter,
                    onFilter = { draft = draft.copy(filter = it) },
                    onPage = { page ->
                        filterInitialPage = page
                        showFilter = true
                    },
                    onReset = {
                        draft = QueryDraft(
                            filter = Filter(kind = draft.filter.kind, sort = draft.filter.sort),
                            colorId = null,
                            batchOnly = false,
                        )
                    },
                    tax = s.tax,
                    artists = s.artists,
                    tags = s.tags,
                    folders = s.folders,
                    presets = presets,
                    results = searchResults,
                    lib = s.lib,
                    columns = columns,
                    scopeLabel = if (draft.batchOnly) "本批范围(${searchSource.size}件)" else null,
                    onClearScope = if (draft.batchOnly) ({ draft = draft.copy(batchOnly = false) }) else null,
                    onOpen = { i ->
                        searchResults.getOrNull(i)?.let { a ->
                            if (pickArt != null) handlePickArt(a.id, s) else {
                                applySearch()
                                searchAnchor = a.id
                                detailId = a.id
                            }
                        }
                    },
                    onOpenFilter = {
                        filterInitialPage = 0
                        showFilter = true
                    },
                    onClose = { closeSearch() },
                    onApply = ::applySearch,
                    history = searchHistory,
                    onSubmitQuery = { q -> searchHistory = prefs.addSearchHistory(q) },
                    onClearHistory = {
                        prefs.clearSearchHistory()
                        searchHistory = emptyList()
                    },
                    selectedColorId = draft.colorId,
                    onSelectColor = { draft = draft.copy(colorId = it) },
                    colorIndexing = colorIndexing,
                    ocrIndexedCount = ocrCount,
                    onOpenVisionIndex = { showVisionIndex = true },
                )
                BackHandler { closeSearch() }
            }

            // 相似/重复图二级页放在详情之后：点卡片进详情整理，返回后自动回到本页并实时刷新结果。
            OverlaySnap.Similar -> SimilarScreen(
                arts = s.arts,
                lib = s.lib,
                folders = s.folders,
                threshold = similarThreshold,
                onThreshold = { similarThreshold = it },
                viewState = similarViewState,
                onOpenArt = { artId -> detailId = artId },
                onKeepArt = { keep, others ->
                    val r = s.root
                    if (r == null) {
                        toast(ctx, "演示库不能删除")
                    } else {
                        scope.launch {
                            val res = deleteArts(r, others.map { it.id })
                            tick++
                            toast(
                                ctx,
                                if (res.ok) "已保留「${keep.title.ifBlank { "未命名" }}」，其余 ${res.moved} 件已移入回收站"
                                else "删除失败：${res.error ?: "未知原因"}",
                            )
                        }
                    }
                },
                onMergeGroup = { primary, groupArts ->
                    if (s.root == null) toast(ctx, "演示库不能合并")
                    else mergeTargets = listOf(primary) + groupArts.filterNot { it.id == primary.id }
                },
                onClose = { showSimilar = false },
            )

            OverlaySnap.CardDisplay -> CardDisplayScreen(
                columns = columns,
                onColumns = { columns = it; prefs.gridColumns = it },
                showCardTitle = showCardTitle,
                onShowCardTitle = onShowCardTitle,
                hidePrices = hidePrices,
                onHidePrices = onHidePrices,
                showFilmstrip = showFilmstrip,
                onShowFilmstrip = onShowFilmstrip,
                expandVersions = expandVersions,
                onExpandVersions = onExpandVersions,
                onClose = { showCardDisplay = false },
            )

            OverlaySnap.Stats -> StatsScreen(
                arts = s.arts,
                tax = s.tax,
                lib = s.lib,
                artists = s.artists,
                names = names!!,
                hidePrices = hidePrices,
                onToggleHidePrices = { onHidePrices(!hidePrices) },
                onOpenArtist = {
                    artistOpenId = null
                    artistView = it
                },
                onBack = { showStats = false },
            )

            OverlaySnap.MirrorRules -> MirrorRulesScreen(
                root = s.root,
                arts = s.arts,
                folders = s.folders,
                policies = mirrorPolicies,
                onPoliciesChange = {
                    mirrorPolicies = it
                    prefs.mirrorFolderPolicies = it
                },
                onDiskChanged = {
                    val r = s.root
                    if (r != null) {
                        scope.launch { mirrorCount = withContext(Dispatchers.IO) { Mirror.lastCount(r) } }
                    }
                },
                onClose = { showMirrorRules = false },
            )

            OverlaySnap.MirrorPreview -> if (s.root != null) MirrorPreviewScreen(
                root = s.root,
                lib = s.lib,
                fields = Mirror.fieldsOf(nameFields),
                policies = mirrorPolicies,
                autoCleanExtra = mirrorAutoCleanExtra,
                onAutoCleanExtraChange = {
                    mirrorAutoCleanExtra = it
                    prefs.mirrorAutoCleanExtra = it
                },
                onOpenRules = { showMirrorRules = true },
                onConfirmSync = { cleanExtra, forceOv ->
                    showMirrorPreview = false
                    val r = s.root
                    if (!mirrorBusy) {
                        mirrorStop.set(false)
                        mirrorBusy = true
                        mirrorDone = 0
                        mirrorTotal = 0
                        busy = Busy("正在同步到相册", 0, 0)
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                val freshArts = s.lib.load()
                                val freshTax = Taxonomy(File(r, "meta/taxonomy.json")).load()
                                val freshFolders = FolderBook.load(r)
                                Mirror.syncWithPolicies(
                                    ctx = ctx,
                                    root = r,
                                    lib = s.lib,
                                    arts = freshArts,
                                    tax = freshTax,
                                    folders = freshFolders,
                                    fields = Mirror.fieldsOf(nameFields),
                                    policies = mirrorPolicies,
                                    autoCleanExtra = cleanExtra,
                                    forceOverwriteRels = forceOv,
                                    onProgress = { d, t ->
                                        mirrorDone = d
                                        mirrorTotal = t
                                        scope.launch { busy = Busy("正在同步到相册", d, t) }
                                    },
                                    shouldStop = { mirrorStop.get() },
                                )
                            }
                            mirrorBusy = false
                            busy = null
                            mirrorCount = withContext(Dispatchers.IO) { Mirror.lastCount(r) }
                            when {
                                res.cancelled -> {
                                    if (res.writtenPaths.isEmpty()) toast(ctx, "已取消同步")
                                    else mirrorOrphans = res.writtenPaths
                                }
                                !res.ok -> toast(ctx, "同步失败：${res.error ?: "未知原因"}")
                                else -> toast(
                                    ctx,
                                    "同步完成：新增/覆盖 ${res.written} · 跳过 ${res.skipped}" +
                                        (if (res.removed > 0) " · 清理 ${res.removed}" else "") +
                                        (if (res.failed > 0) " · ${res.failed} 个写入失败" else ""),
                                )
                            }
                        }
                    }
                },
                onClose = { showMirrorPreview = false },
            )

            OverlaySnap.Doctor -> if (s.root != null) DoctorScreen(
                root = s.root,
                arts = s.arts,
                artists = s.artists,
                tags = s.tags,
                folders = s.folders,
                tax = s.tax,
                onClose = { showDoctor = false },
                onChanged = { tick++ },
                onOpenArt = { linkedArtId = it },
            )

            OverlaySnap.Poster -> {
                val pt = posterTarget
                if (pt != null) {
                    PosterScreen(
                        arts = pt.first,
                        lib = s.lib,
                        tax = s.tax,
                        filter = pt.second,
                        onClose = { posterTarget = null },
                    )
                }
            }
        }
        }

        if (s != null) {
            convertTargets?.let { tg ->
                val root = s.root
                com.yejing.artvault.browse.ConvertSelectionDialog(
                    artworkTargets = tg,
                    folders = s.folders,
                    onDismiss = { convertTargets = null },
                    onConvertToNonArt = { targetFolderId ->
                        convertTargets = null
                        if (root == null) {
                            toast(ctx, "演示库不能改")
                        } else {
                            val artIds = tg.filter { it.kind == ArtKind.Artwork }.map { it.id }
                            if (artIds.isNotEmpty()) {
                                val fname = s.folders.byId(targetFolderId)?.name ?: "非稿件"
                                scope.launch {
                                    val total = artIds.size
                                    busy = Busy("正在转换", 0, total)
                                    val n = try {
                                        OperationJournal.run(root, "convert", "批量转为非稿件（$fname）$total 件") {
                                            var okCount = 0
                                            artIds.forEachIndexed { idx, id ->
                                                if (ArtworkCommands.convertToNonArt(root, id, targetFolderId, s.tax)) {
                                                    okCount++
                                                }
                                                val done = idx + 1
                                                val step = if (total <= 30) 1 else 5
                                                if (done % step == 0 || done == total) {
                                                    scope.launch { busy = Busy("正在转换", done, total) }
                                                }
                                            }
                                            okCount
                                        }
                                    } catch (t: Throwable) {
                                        toast(ctx, "转换失败，已回滚：${t.message ?: "未知原因"}")
                                        tick++
                                        return@launch
                                    } finally {
                                        busy = null
                                    }
                                    toast(
                                        ctx,
                                        when {
                                            n == 0 -> "转换失败"
                                            n < total -> "已转 $n 件为非稿件，${total - n} 件失败"
                                            else -> "已将 $n 件转为非稿件（$fname）"
                                        },
                                    )
                                    tick++
                                }
                            }
                        }
                    },
                )
            }
        }

        // 全屏筛选页：可从稿库、搜索页、文件夹二级页打开，独立叠在最上方，垫指针拦截层防穿透
        if (showFilter && s != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Ink)
                    .pointerInput(Unit) { detectTapGestures {} },
            ) {
                val fv = folderView
                val lockedKind = if (fv?.folderId != null && s.folders.byId(fv.folderId)?.system != null) {
                    KindFilter.All
                } else null
                val sheetColor = if (fv != null) null else if (searchOpen) draft.colorId else appliedColor
                val sheetSource = if (fv != null) s.arts else if (searchOpen) searchSource else source
                val sheetBatch = fv == null && (if (searchOpen) draft.batchOnly else batchOnly)
                FilterSheet(
                    arts = sheetSource,
                    countMatches = if (fv != null) null else remember(s, sheetColor, sheetSource, visionTick) {
                        { candidate: Filter -> QueryDraft(candidate, sheetColor).results(ctx, s, names!!, sheetSource).size }
                    },
                    transientScope = sheetColor != null || sheetBatch,
                    tax = s.tax,
                    names = names!!,
                    tags = s.tags,
                    artists = s.artists,
                    folders = s.folders,
                    prefs = prefs,
                    root = s.root,
                    lockFolder = fv != null,
                    lockedKind = lockedKind,
                    hideKind = fv != null,
                    initialPage = filterInitialPage,
                    init = if (fv != null) {
                        val locked = fv.folderId ?: UNSORTED_FOLDER
                        folderFilter ?: Filter(folderId = locked, kind = lockedKind ?: KindFilter.Artwork)
                    } else {
                        if (searchOpen) draft.filter else filter
                    },
                    onApply = { f ->
                        if (fv != null) {
                            val locked = fv.folderId ?: UNSORTED_FOLDER
                            folderFilter = f.copy(folderId = locked, kind = lockedKind ?: f.kind)
                        } else {
                            if (searchOpen) draft = draft.copy(filter = f) else filter = f
                        }
                        showFilter = false
                    },
                    onDismiss = { showFilter = false },
                )
            }
        }

        AppBottomSheetHost(
            target = mergeTargets?.takeIf { s != null },
            onDismiss = { mergeTargets = null },
        ) { tg ->
            if (s == null) return@AppBottomSheetHost
            val root = s.root
            MergeSheet(
                targets = tg,
                lib = s.lib,
                root = root,
                artists = s.artists,
                onConfirm = { preview, choices ->
                    if (mergeTargets == null || busy != null) return@MergeSheet
                    mergeTargets = null
                    if (root == null) {
                        toast(ctx, "演示库不能改")
                    } else {
                        scope.launch {
                            val total = tg.size + preview.externalCount
                            busy = Busy("正在合并", 0, total)
                            val r = try {
                                withContext(Dispatchers.IO) {
                                    mergeArts(root, preview, choices, s.tax) { done, t ->
                                        val step = if (t <= 30) 1 else 5
                                        if (done % step == 0 || done == t) {
                                            scope.launch { busy = Busy("正在合并", done, t) }
                                        }
                                    }
                                }
                            } finally {
                                busy = null
                            }
                            toast(
                                ctx,
                                if (r.ok) "已合并成 ${r.versions} 个版本"
                                else "合并失败：${r.error ?: "未知原因"}"
                            )
                            tick++
                        }
                    }
                },
                onDismiss = { mergeTargets = null },
            )
        }

        AppDialogHost(
            visible = mirrorConfirm && s != null,
            onDismiss = { mirrorConfirm = false },
        ) {
            if (s == null) return@AppDialogHost
            val r = s.root
            val incNonArt = mirrorIncludeNonArt
            val syncCount = s.arts.count {
                when (it.kind) {
                    ArtKind.Artwork -> true
                    ArtKind.NonArt -> incNonArt
                }
            }
            ExportConfirmCard(
                title = "同步 $syncCount 件到相册？",
                detail = "按归档与非稿件二级分类分文件夹、每个版本导一张到「相册」。首次会复制几 GB，手机上要留出空间；过程中可以取消。",
                extra = {
                    Column {
                        MirrorToggleRow("同时导出非稿件（按制品 / 捏人 / 表格等二级分类建文件夹）", incNonArt) {
                            mirrorIncludeNonArt = !mirrorIncludeNonArt
                        }
                    }
                },
                onCancel = { mirrorConfirm = false },
                onConfirm = {
                    mirrorConfirm = false
                    if (r == null) {
                        toast(ctx, "演示库不能同步")
                    } else {
                        mirrorStop.set(false)
                        mirrorBusy = true
                        mirrorDone = 0
                        mirrorTotal = 0
                        busy = Busy("正在同步到相册", 0, 0)
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                // 增量同步相册前强制直读磁盘最新稿件与分类，杜绝内存尚未刷新导致把已删版本/旧主图写回相册
                                val freshArts = s.lib.load()
                                val freshTax = Taxonomy(File(r, "meta/taxonomy.json")).load()
                                val freshFolders = FolderBook.load(r)
                                Mirror.sync(
                                    ctx = ctx,
                                    root = r,
                                    lib = s.lib,
                                    arts = freshArts,
                                    tax = freshTax,
                                    folders = freshFolders,
                                    fields = Mirror.fieldsOf(nameFields),
                                    includeNonArt = incNonArt,
                                    onProgress = { d, t ->
                                        mirrorDone = d
                                        mirrorTotal = t
                                        scope.launch { busy = Busy("正在同步到相册", d, t) }
                                    },
                                    shouldStop = { mirrorStop.get() },
                                )
                            }
                            mirrorBusy = false
                            busy = null
                            mirrorCount = withContext(Dispatchers.IO) { Mirror.lastCount(r) }
                            when {
                                res.cancelled -> {
                                    if (res.writtenPaths.isEmpty()) toast(ctx, "已取消同步")
                                    else mirrorOrphans = res.writtenPaths
                                }
                                !res.ok -> toast(ctx, "同步失败：${res.error ?: "未知原因"}")
                                else -> toast(
                                    ctx,
                                    "已同步 ${res.written} 件 · 跳过 ${res.skipped} · 清理 ${res.removed}" +
                                        if (res.failed > 0) " · ${res.failed} 个写入失败" else "",
                                )
                            }
                        }
                    }
                },
            )
        }

        AppDialogHost(
            target = mirrorOrphans,
            onDismiss = {
                val paths = mirrorOrphans ?: return@AppDialogHost
                mirrorOrphans = null
                toast(ctx, "已保留 ${paths.size} 个文件，下次同步会跳过")
            },
        ) { paths ->
            MirrorCancelCard(
                count = paths.size,
                onKeep = {
                    mirrorOrphans = null
                    toast(ctx, "已保留 ${paths.size} 个文件，下次同步会跳过")
                },
                onDelete = {
                    mirrorOrphans = null
                    val r = screen?.root
                    scope.launch {
                        val n = withContext(Dispatchers.IO) {
                            val ok = paths.count { p -> runCatching { File(p).delete() }.getOrDefault(false) }
                            if (r != null) runCatching { Mirror.forget(r, paths) }
                            ok
                        }
                        mirrorCount = if (r == null) 0 else withContext(Dispatchers.IO) { Mirror.lastCount(r) }
                        toast(ctx, "已删除 $n 个文件")
                    }
                },
            )
        }

        // 屏幕取字：识别完先问一句。很多图早就导入过了，默认走"新建"会让人卡在选图那一步
        // （已在库的图会被判成"跳过"），所以「套用到已有」是并列的一等选项。
        val ask = senseAsk
        if (ask != null) {
            AlertDialog(
                onDismissRequest = {
                    senseAsk = null
                    SenseHandoff.draft = null
                },
                containerColor = CardBg,
                shape = RoundedCornerShape(24.dp),
                title = { Text("识别到米画师稿件信息", style = T.titleSm, color = Paper) },
                text = {
                    Text(
                        buildString {
                            append("标题  ${ask.title ?: "—"}\n")
                            append("画师  ${ask.artist ?: "—"}\n")
                            append("价格  ${ask.price?.let { "¥$it" } ?: "—"}\n")
                            append("时间  ${ask.receivedAt ?: "—"}")
                        },
                        style = T.bodySm,
                        color = Paper70,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            senseAsk = null
                            SenseHandoff.draft = null
                            // 套用模式：把别的覆盖层都关掉，回稿库点一张稿
                            detailId = null
                            folderView = null
                            folderOpenId = null
                            mediaMode = null
                            picked = null
                            showMedia = false
                            tab = 0
                            senseApply = ask
                            pickArt = PickArt(PickArt.Mode.Apply)
                        },
                    ) { Text("套用到已有稿件", style = T.body, color = Accent) }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            senseAsk = null
                            senseCaptureDraft = ask
                            mediaMode = MediaMode.NewArtwork
                            showMedia = true
                        },
                    ) { Text("新建一稿", style = T.body, color = Accent) }
                },
            )
        }

        addVersionDup?.let { (targetId, items, hits) ->
            val sc = s
            val r = sc?.root
            if (sc == null || r == null) {
                addVersionDup = null
            } else {
                DuplicateConflictDialog(
                    hits = hits,
                    lib = sc.lib,
                    folders = sc.folders,
                    onOpenArt = { artId ->
                        addVersionDup = null
                        detailId = artId
                    },
                    onForceImport = {
                        addVersionDup = null
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                appendVersions(ctx, r, targetId, items, emptySet())
                            }
                            toast(ctx, if (res.done > 0) "已强制加入 ${res.done} 个版本" else "没加进去：${res.firstError ?: "未知原因"}")
                            tick++
                        }
                    },
                    onDeleteAndImport = {
                        addVersionDup = null
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                appendVersions(ctx, r, targetId, items, emptySet())
                                    .cleanReplacedVersions(r, hits.flatMap { it.matches }, sc.tax, targetId)
                            }
                            toast(ctx, when {
                                res.done == 0 -> "未加入版本，原稿保留：${res.firstError ?: "未知原因"}"
                                res.retainedDuplicates > 0 -> "加入 ${res.done} 版，保留 ${res.retainedDuplicates} 个未清理的旧版本"
                                else -> "已删重并加入 ${res.done} 个版本"
                            })
                            tick++
                        }
                    },
                    onCancel = { addVersionDup = null },
                )
            }
        }

        if (s != null && s.demo && !seenOnboarding && !showDirPicker) {
            AlertDialog(
                onDismissRequest = {
                    seenOnboarding = true
                    prefs.seenPicker = true
                },
                containerColor = CardBg,
                shape = RoundedCornerShape(24.dp),
                title = { Text("欢迎使用稿仓", style = T.titleSm, color = Paper) },
                text = {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            "• 零联网 & 文件归你所有：本应用无任何联网权限，不上传图片或账目。所有原图与记录均以开放文件格式保存在你自选的本地目录，卸掉 App 文件仍在，天然兼容 Syncthing 同步。",
                            style = T.bodySm,
                            color = OnMid,
                        )
                        Text(
                            "• 权限透明说明：「所有文件访问权限」仅用于读写本地稿仓与导出相册；「无障碍服务（可选）」仅在手动点击悬浮球时读取屏幕文本（Android 13+ 若遇开关置灰，可在系统应用信息右上角 ⋮ 允许受限设置）。",
                            style = T.micro,
                            color = Muted,
                        )
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(AccentC)
                                .border(0.8.dp, AccentC2, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(
                                "本软件完全免费，并已在GitHub开源，如果你通过付费渠道取得，说明你被骗了，请立刻退款并联系开发者@Yejing5801进行举报。",
                                style = T.micro,
                                color = Accent,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        Text(
                            "你可以先逛逛内置演示库，或直接新建 / 选择自己的本地稿仓目录。",
                            style = T.micro,
                            color = Muted,
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        seenOnboarding = true
                        prefs.seenPicker = true
                        if (!s.hasPerm) {
                            toast(ctx, "请先授予所有文件访问权限，返回后再选目录")
                            openAllFilesSettings(ctx)
                        } else {
                            showDirPicker = true
                        }
                    }) {
                        Text("新建或选择稿仓", style = T.body, color = Accent)
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        seenOnboarding = true
                        prefs.seenPicker = true
                    }) {
                        Text("先逛演示库", style = T.body, color = Muted)
                    }
                },
            )
        }

        if (showDirPicker && s != null) {
            val start = s.root?.parentFile ?: Environment.getExternalStorageDirectory()
            DirPickerDialog(
                start = start,
                onDismiss = { showDirPicker = false },
                onPick = { p ->
                    prefs.vaultPath = p.absolutePath
                    showDirPicker = false
                    tick++
                },
            )
        }

        if (showFolderScan && s != null && s.root != null) {
            FolderBatchImportFlow(
                vaultRoot = s.root,
                arts = s.arts,
                tax = s.tax,
                artists = s.artists,
                tags = s.tags,
                folders = s.folders,
                onDismiss = { showFolderScan = false },
                onStartImport = { images, opts ->
                    val r = s.root
                    showFolderScan = false
                    folderScanStop.set(false)
                    folderScanBusy = true
                    busy = Busy("正在扫描入库", 0, images.size)
                    scope.launch {
                        val res = try {
                            runFolderBatchImport(
                                ctx = ctx,
                                root = r,
                                images = images,
                                opts = opts,
                                arts = s.arts,
                                artists = s.artists,
                                tags = s.tags,
                                folders = s.folders,
                                tax = s.tax,
                                shouldStop = { folderScanStop.get() },
                                onProgress = { d, t ->
                                    scope.launch { busy = Busy("正在扫描入库", d, t) }
                                },
                            )
                        } finally {
                            folderScanBusy = false
                            busy = null
                        }
                        val loadedReceipt = withContext(Dispatchers.IO) {
                            ImportReceipt.fromFolderBatch(r, res, s.artists)
                        }
                        receipt = loadedReceipt
                        batchOnly = false
                        showReceipt = false
                        tick++
                        val msg = buildString {
                            if (res.cancelled) append("已中止：")
                            append("入库 ${res.done} 件")
                            if (res.skipped > 0) append(" · 跳过重复 ${res.skipped} 张")
                            if (res.failed > 0) {
                                append(" · 失败 ${res.failed} 张")
                                res.firstError?.let { append("（$it）") }
                            }
                            if (loadedReceipt != null) append("\n可在「整理这批」查看本批")
                        }
                        toast(ctx, msg)
                    }
                },
            )
        }

        linkTwoTargets?.let { (a, b) ->
            val sc = screen
            if (sc == null) {
                linkTwoTargets = null
            } else {
                val existingBInA = a.links.firstOrNull { it.targetId == b.id }?.label
                val existingAInB = b.links.firstOrNull { it.targetId == a.id }?.label
                val (initLeft, initRight) = remember(a, b, sc.folders) {
                    if (existingAInB != null || existingBInA != null) {
                        (existingAInB ?: inferInverseLinkLabel(existingBInA.orEmpty(), a, sc.folders).orEmpty()) to
                            (existingBInA ?: inferInverseLinkLabel(existingAInB.orEmpty(), b, sc.folders).orEmpty())
                    } else {
                        inferCreateInitialLabels(listOf(a), listOf(b), sc.folders)
                    }
                }
                LinkRelationDialog(
                    sourceArts = listOf(a),
                    targetArts = listOf(b),
                    lib = sc.lib,
                    allArts = sc.arts,
                    folders = sc.folders,
                    initialLeftLabel = initLeft,
                    initialRightLabel = initRight,
                    title = "关联这两件条目",
                    confirmText = "建立关联",
                    onDismiss = { linkTwoTargets = null },
                    onConfirm = { leftLabelForA, rightLabelForB ->
                        linkTwoTargets = null
                        val r = sc.root
                        if (r == null) {
                            toast(ctx, "演示库不能改")
                            return@LinkRelationDialog
                        }
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching {
                                    OperationJournal.run(r, "link", "建立双向关联") {
                                        ArtworkCommands.linkBidirectional(
                                            root = r,
                                            srcIds = listOf(a.id),
                                            dstIds = listOf(b.id),
                                            labelForDst = rightLabelForB,
                                            labelForSrc = leftLabelForA,
                                            tax = sc.tax,
                                        ) > 0
                                    }
                                }.getOrElse { false }
                            }
                            if (ok) {
                                toast(ctx, "已建立双向关联")
                                tick++
                            } else {
                                toast(ctx, "关联失败")
                            }
                        }
                    },
                )
            }
        }

        // 「＋制品」两选一：从相册选新图 / 选库内已有稿件转为制品
        addDerivedAsk?.let { srcId ->
            AlertDialog(
                onDismissRequest = { addDerivedAsk = null },
                containerColor = CardBg,
                shape = RoundedCornerShape(24.dp),
                title = { Text("添加制品", style = T.titleSm, color = Paper) },
                text = {
                    Text(
                        "从相册导入新的制品照片，或把库里已有的一张普通稿转为这件原稿的制品。",
                        style = T.bodySm,
                        color = OnMid,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            addDerivedAsk = null
                            mediaMode = MediaMode.NewDerived(srcId)
                            showMedia = true
                        },
                    ) { Text("从相册选新图", style = T.body, color = Accent) }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            addDerivedAsk = null
                            enterAdoptDerived(srcId)
                        },
                    ) { Text("选库内已有稿", style = T.body, color = Accent) }
                },
            )
        }

        // 选库内已有稿转为制品的确认弹窗
        adoptConfirm?.let { (pickedId, srcId) ->
            val sc = screen
            val target = sc?.arts?.firstOrNull { it.id == pickedId }
            val src = sc?.arts?.firstOrNull { it.id == srcId }
            if (sc == null || target == null || src == null) {
                adoptConfirm = null
            } else {
                AlertDialog(
                    onDismissRequest = { adoptConfirm = null },
                    containerColor = CardBg,
                    shape = RoundedCornerShape(24.dp),
                    title = { Text("转为制品？", style = T.titleSm, color = Paper) },
                    text = {
                        Text(
                            buildString {
                                append("将「${target.title.ifBlank { "未命名" }}」转为「${src.title.ifBlank { "未命名" }}」的制品。\n")
                                append("会移入系统归档「制品」，世界观/角色/画师改为继承原稿，不再计入统计。")
                                target.priceTotal?.let { p ->
                                    append("\n\n该稿原记有 ¥$p，转换后价格将清空（可在操作历史中撤销恢复）。")
                                }
                            },
                            style = T.bodySm,
                            color = OnMid,
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                adoptConfirm = null
                                val r = sc.root
                                if (r == null) {
                                    toast(ctx, "演示库不能改")
                                    return@TextButton
                                }
                                val derivedFolderId = sc.folders.defaultNonArtFolder(SYS_NON_ART_DERIVED)?.id
                                    ?: run { sc.folders.ensureSystem(); sc.folders.defaultNonArtFolder(SYS_NON_ART_DERIVED)?.id }
                                if (derivedFolderId == null) {
                                    toast(ctx, "非稿件分类「制品」缺失，请重启一次")
                                    return@TextButton
                                }
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        runCatching {
                                            OperationJournal.run(
                                                r,
                                                "convert",
                                                "转为制品：${target.title.ifBlank { "未命名" }}",
                                            ) {
                                                ArtworkCommands.convertToNonArt(r, pickedId, derivedFolderId, sc.tax) &&
                                                    ArtworkCommands.linkBidirectional(
                                                        root = r,
                                                        srcIds = listOf(srcId),
                                                        dstIds = listOf(pickedId),
                                                        labelForDst = "制品",
                                                        labelForSrc = "原图",
                                                        tax = sc.tax,
                                                    ) > 0
                                            }
                                        }.getOrElse { false }
                                    }
                                    if (ok) {
                                        pickArt = null
                                        searchOpen = false
                                        toast(ctx, "已转为制品")
                                        tick++
                                    } else {
                                        toast(ctx, "转换失败")
                                    }
                                }
                            },
                        ) { Text("转为制品", style = T.body, color = Accent) }
                    },
                    dismissButton = {
                        TextButton(onClick = { adoptConfirm = null }) {
                            Text("取消", style = T.body, color = Muted)
                        }
                    },
                )
            }
        }

        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        // 底栏胶囊实际顶部在 74dp（64 胶囊 + 10 底距），84dp 让撤销倒计时条紧贴底栏上方 10dp 而不浮空过高
        val undoBottom = 84.dp + navBottom
        // 退场动画期间 undoBar 已是 null，直接读它 exit 就是硬切 —— 留住最后一次的值（提到外面才活得够久）
        var undoShown by remember { mutableStateOf<UndoState?>(null) }
        val curUndo = undoBar
        SideEffect { if (curUndo != null) undoShown = curUndo }
        AppFloatVisibility(
            visible = undoBar != null && s?.root != null && !s.demo,
            slideOffsetY = 18.dp,
            startScale = 0.96f,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 16.dp, end = 16.dp, bottom = undoBottom),
        ) {
            val u = undoBar ?: undoShown
            if (u != null) {
                // 倒计时（R6）：4 秒得看得见。条走完 = 来不及了，比凭空消失好理解。
                // key 用 opId：连做两次操作时进度会从头开始，而不是接着上一条走。
                //
                // ⚠ **不能用 Animatable / animateTo**（2026-11-21 真机踩过）：
                // Animatable 挂在 Compose 的动画时钟上，而系统的「动画时长缩放」被设成 0 时
                // （开发者选项关掉动画 / 部分机型的流畅模式），动画会被压成**立即完成** ——
                // 表现就是这条进度线一帧都不存在，只剩底下那条暗槽。真机上就是这么"没有线"的。
                // 换成帧时钟自己算：`withFrameMillis` 只读帧时间，与 durationScale 无关，
                // 而且它本身就是"每帧一次"的节奏，跑满 UndoWindowMs 就退出。
                var left by remember(u.opId) { mutableFloatStateOf(1f) }
                LaunchedEffect(u.opId) {
                    left = 1f
                    var t0 = 0L
                    while (true) {
                        val now = withFrameMillis { it }
                        if (t0 == 0L) t0 = now
                        val p = 1f - (now - t0).toFloat() / UndoWindowMs
                        left = if (p > 0f) p else 0f
                        if (p <= 0f) break
                    }
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CHigh)
                        .border(1.dp, Outline, RoundedCornerShape(12.dp)),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            u.label,
                            style = T.label,
                            color = Paper,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(Space.m))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(AccentC)
                                .clickable {
                                    val r = s?.root ?: return@clickable
                                    val targetId = u.opId
                                    scope.launch {
                                        busy = Busy("正在撤销")
                                        // 校验 + 撤销在同一把锁里（undoIfLatest）：分两步做的话，
                                        // 中间那几毫秒插进别的操作，就会「撤了另一条，用户以为在重做」
                                        var blocked: String? = null
                                        val rec = try {
                                            withContext(Dispatchers.IO) {
                                                OperationJournal.undoIfLatest(r, targetId) { blocked = it }
                                            }
                                        } finally {
                                            busy = null
                                        }
                                        undoBar = null
                                        if (rec == null) {
                                            toast(ctx, blocked ?: "操作已变化，请到操作历史查看")
                                        } else {
                                            toast(ctx, "已撤销：${rec.label}")
                                            pendingUndoSync = true
                                            tick++
                                        }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                "撤销",
                                style = T.label,
                                color = Accent,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    // 进度条读 left.value 的位置在 draw 阶段（drawBehind 的 lambda 里），
                    // 所以每帧只重绘这一条 2dp，不会带着整块 Row 重组。
                    //
                    // 槽 + 实心（2026-11-21 修）：一开始只画了「琥珀→透明」的渐变条，
                    // 用户真机上没看出这是计时器 —— 渐变右端本来就淡，整条又只有 2dp，
                    // 读起来像卡片底边的一道反光，不像『还剩多少时间』。
                    // 现在先铺一条暗槽、再画实心琥珀，长度本身就是读数，不再依赖观感。
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .drawBehind {
                                drawRect(Ink.copy(alpha = 0.45f))
                                val w = size.width * left.coerceIn(0f, 1f)
                                if (w > 0f) drawRect(Accent, size = Size(w, size.height))
                            },
                    )
                }
            }
        }

        // 删除确认框放在最顶层树内 AppDialogHost（独立于全屏 when 之上，背景页面原位不动，进出均有弹簧动效）
        AppDialogHost(
            target = deleteTargets,
            onDismiss = { deleteTargets = null },
        ) { tg ->
            val root = screen?.root
            DeleteConfirmCard(
                count = tg.size,
                versionCount = tg.sumOf { it.versions.size },
                sample = tg.take(2).map { it.title.ifBlank { "未命名" } },
                onCancel = { deleteTargets = null },
                onConfirm = {
                    deleteTargets = null
                    if (root == null) {
                        toast(ctx, "演示库不能改")
                    } else {
                        scope.launch {
                            // 删除不记操作历史：它进回收站，撤销的入口就在「我的 → 回收站」
                            val total = tg.size
                            busy = Busy("正在删除", 0, total)
                            val res = try {
                                deleteArts(root, tg.map { it.id }) { done, t ->
                                    if (done % 10 == 0 || done == t) {
                                        busy = Busy("正在删除", done, t)
                                    }
                                }
                            } finally {
                                busy = null
                            }
                            toast(
                                ctx,
                                if (res.ok) "已删除 ${res.moved} 件（进 .trash，可找回）"
                                else "删除失败：${res.error ?: "未知原因"}",
                            )
                            tick++
                        }
                    }
                },
            )
        }

        AppDialogHost(
            target = exportTargets,
            onDismiss = { exportTargets = null },
        ) { tg ->
            val sc = s
            if (sc != null) {
                val options = remember(tg, sc.folders) { ExportOptions("导出已选 ${tg.size} 件", tg, sc.folders) }
                ExportChoiceCard(options, onCancel = { exportTargets = null }) { plan ->
                    exportTargets = null
                    runExportBatch(plan, sc)
                }
            }
        }

        if (showReceipt) receipt?.let { ImportReceiptDialog(it) { showReceipt = false } }

        val expArt = expandedVersionsArtId?.let { eid -> s?.arts?.firstOrNull { it.id == eid } }
        com.yejing.artvault.ui.component.VersionExpandOverlay(
            art = expArt,
            lib = s?.lib,
            onDismiss = { expandedVersionsArtId = null },
            onOpenVersion = { targetArt, verId ->
                expandedVersionsArtId = null
                if (s != null) {
                    if (pickArt != null) {
                        handlePickArt(targetArt.id, s)
                    } else {
                        detailSession.versions[targetArt.id] = verId
                        detailId = targetArt.id
                    }
                }
            },
            onOpenDetail = { targetArt ->
                expandedVersionsArtId = null
                if (s != null) {
                    if (pickArt != null) {
                        handlePickArt(targetArt.id, s)
                    } else {
                        detailSession.versions.remove(targetArt.id)
                        detailId = targetArt.id
                    }
                }
            },
        )

        // 批量写入的遮罩压在最上层：它出现时下面的网格、动作条、sheet 都不该能被点到
        BusyOverlay(
            busy,
            onCancel = when {
                mirrorBusy -> ({ mirrorStop.set(true) })
                folderScanBusy -> ({ folderScanStop.set(true) })
                else -> null
            },
        )
    }
    }

}

@Composable
private fun MirrorToggleRow(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (checked) AccentC else CHigh)
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = T.micro,
            color = if (checked) Accent else OnMid,
            modifier = Modifier.weight(1f),
        )
        Text(
            if (checked) "已勾选" else "不导",
            style = T.micro,
            color = if (checked) Accent else Muted,
            fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal,
        )
    }
}
