package com.yejing.artvault.desktop

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.exif.ExifSubIFDDirectory
import com.yejing.artvault.Art
import com.yejing.artvault.ArtKind
import com.yejing.artvault.ArtistBook
import com.yejing.artvault.ArtistLink
import com.yejing.artvault.ArtworkCommands
import com.yejing.artvault.AssignPatch
import com.yejing.artvault.browse.preview
import com.yejing.artvault.Dates
import com.yejing.artvault.DeleteResult
import com.yejing.artvault.EntityCommands
import com.yejing.artvault.ExternalOrder
import com.yejing.artvault.OrderMatchCore
import com.yejing.artvault.FieldMode
import com.yejing.artvault.Filter
import com.yejing.artvault.FilterPreset
import com.yejing.artvault.FilterPresetBook
import com.yejing.artvault.FilterPresets
import com.yejing.artvault.FolderBatchResult
import com.yejing.artvault.FolderBook
import com.yejing.artvault.FolderImportOptions
import com.yejing.artvault.FolderScanSummary
import com.yejing.artvault.ImportForm
import com.yejing.artvault.ImportReceipt
import com.yejing.artvault.commitPerWorkForms
import com.yejing.artvault.ImportResult
import com.yejing.artvault.KindFilter
import com.yejing.artvault.GalleryScope
import com.yejing.artvault.referenceLinkStats
import com.yejing.artvault.Library
import com.yejing.artvault.LibraryCache
import com.yejing.artvault.MergePreview
import com.yejing.artvault.MergeChoices
import com.yejing.artvault.mergeArts
import com.yejing.artvault.MergeResult
import com.yejing.artvault.OpRecord
import com.yejing.artvault.OperationJournal
import com.yejing.artvault.StoredBlob
import com.yejing.artvault.TagBook
import com.yejing.artvault.Taxonomy
import com.yejing.artvault.Trash
import com.yejing.artvault.TrashEntry
import com.yejing.artvault.RestoreResult
import com.yejing.artvault.counted
import com.yejing.artvault.formatFileSize
import com.yejing.artvault.gapKind
import com.yejing.artvault.organizableGaps
import com.yejing.artvault.forGapPreset
import com.yejing.artvault.vaultStamp
import com.yejing.artvault.VaultStamp
import com.yejing.artvault.VaultChanges
import com.yejing.artvault.VaultLocator
import com.yejing.artvault.VaultNames
import com.yejing.artvault.VerEdit
import com.yejing.artvault.cleanStaleStagingParts
import com.yejing.artvault.commitStoredAppendedVersions
import com.yejing.artvault.commitStoredAsSeparateArts
import com.yejing.artvault.commitStoredAsSingleArtVersions
import com.yejing.artvault.FolderArtworkImporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone

enum class DesktopNav(val label: String, val icon: DI) {
    Gallery("图库", DI.Grid),
    ToClean("待整理", DI.Layers),
    Starred("星标收藏", DI.Star),
    OrderMatcher("约稿对账配对", DI.Receipt),
    Artists("画师名录", DI.Person),
    Tags("标签与分组", DI.Tag),
    Worlds("世界观与角色", DI.Person),
    Folders("文件夹", DI.Folder),
    Stats("回顾统计", DI.Stats),
    Similar("相似图查重", DI.Similar),
    Doctor("一致性体检", DI.Doctor),
    Quarantine("隔离区", DI.Layers),
    Trash("回收站", DI.Trash),
    History("操作历史", DI.History),
    ;

    val isGridWorkspace: Boolean
        get() = this == Gallery || this == ToClean || this == Starred
}

enum class DesktopGridViewMode(val id: String, val label: String, val icon: DI) {
    Crop("crop", "方格", DI.Grid),
    Fit("fit", "全图", DI.FitBox),
    Masonry("masonry", "瀑布流", DI.Masonry),
    Table("table", "表格", DI.Table),
    ;

    companion object {
        fun fromId(id: String?): DesktopGridViewMode =
            entries.firstOrNull { it.id == id } ?: Crop
    }
}

/** 左侧资源树可接收跨栏拖拽归类的目标节点 */
sealed interface SidebarDropTarget {
    val label: String
    data class ArchiveFolder(val folderId: String?, val name: String) : SidebarDropTarget {
        override val label: String get() = "归入归档「$name」"
    }
    data class NonArtFolder(val folderId: String, val name: String) : SidebarDropTarget {
        override val label: String get() = "移入副库「$name」"
    }
    data class World(val worldId: String, val name: String) : SidebarDropTarget {
        override val label: String get() = "设为世界观「$name」"
    }
    data class RoleNode(val roleId: String, val name: String) : SidebarDropTarget {
        override val label: String get() = "追加角色「$name」"
    }
    data class TagNode(val tagName: String) : SidebarDropTarget {
        override val label: String get() = "打上标签「#$tagName」"
    }
}

/** 置顶悬浮贴图参考小窗条目 */
data class PinnedArtWindowItem(
    val key: String,
    val artId: String,
    val versionId: String,
)

/** 全局统一的液态玻璃二次确认弹窗请求 */
data class DesktopConfirmRequest(
    val title: String,
    val message: String,
    val confirmLabel: String = "确认执行",
    val danger: Boolean = false,
    val countdownSeconds: Int = 0,
    val onConfirm: () -> Unit,
)

enum class DesktopImportMode(val label: String) {
    Separate("各自建为独立稿件"),
    MultiVersion("合为同一件的多版本"),
    AppendToSelected("追加为当前稿件的新版本"),
}

/** 工作台单个标签页：画布页独立保存筛选条件、选中态与精确滚动位置；工具页单例不覆盖画布 */
class DesktopWorkspaceTab(
    val id: String,
    initialNav: DesktopNav = DesktopNav.Gallery,
    initialFilter: Filter = Filter(),
) {
    var nav by mutableStateOf(initialNav)
    var filter by mutableStateOf(initialFilter)
    var multiSelectMode by mutableStateOf(false)
    var selectedIds by mutableStateOf<Set<String>>(emptySet())
    var anchorId by mutableStateOf<String?>(null)
    var showFilterPanel by mutableStateOf(false)
    var focusSearch by mutableStateOf(false)
    var subLibraryFolders by mutableStateOf(false)
    internal val review by lazy { DesktopReviewState() }
    var scope by mutableStateOf(GalleryScope.Showcase)
    private val scrolls = mutableMapOf<Pair<DesktopNav, GalleryScope>, GalleryScroll>()
    internal fun scroll(): GalleryScroll {
        val slot = nav to scope
        return scrolls[slot]?.takeIf { it.filter == filter }
            ?: GalleryScroll(filter).also { scrolls[slot] = it }
    }
}

class DesktopVaultState(
    val prefs: DesktopPrefs,
    private val scope: CoroutineScope,
    private val cacheDirFor: (File) -> File = DesktopPaths::cacheDirFor,
    journalDirFor: (File) -> File = DesktopPaths::journalDirFor,
) {
    companion object {
        const val MAX_WORKSPACE_TABS = 12
    }

    var root by mutableStateOf<File?>(null)
        private set
    var lib by mutableStateOf<Library?>(null)
        private set
    var arts by mutableStateOf<List<Art>>(emptyList())
        private set
    var tax by mutableStateOf(Taxonomy(null))
        private set
    var artists by mutableStateOf(ArtistBook.load(null))
        private set
    var tags by mutableStateOf(TagBook.load(null))
        private set
    var folders by mutableStateOf(FolderBook.load(null))
        private set
    var filterPresets by mutableStateOf(FilterPresetBook.load(null))
        private set
    var names by mutableStateOf(VaultNames(artists, tags))
        private set

    // ── 多标签页工作台状态（按 tab 独立保活筛选、选区与滚动进度） ──
    val tabs = mutableStateListOf(DesktopWorkspaceTab(id = "main", initialNav = DesktopNav.Gallery))
    var activeTabId by mutableStateOf("main")
        private set
    private val tabMru = ArrayList<String>()
    private var nextTabSeq = 1

    val activeTab: DesktopWorkspaceTab
        get() = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()

    private fun lastActiveGridTab(): DesktopWorkspaceTab {
        if (activeTab.nav.isGridWorkspace) return activeTab
        for (i in tabMru.lastIndex downTo 0) {
            val found = tabs.firstOrNull { it.id == tabMru[i] && it.nav.isGridWorkspace }
            if (found != null) return found
        }
        return tabs.firstOrNull { it.nav.isGridWorkspace } ?: tabs.first()
    }

    val galleryScope get() = lastActiveGridTab().scope
    val gapScope get() = lastActiveGridTab().filter.gapKind(folders, galleryScope.defaultKindFilter)

    var nav: DesktopNav
        get() = activeTab.nav
        set(value) {
            if (!value.isGridWorkspace) {
                openToolTab(value)
            } else {
                val target = if (activeTab.nav.isGridWorkspace) activeTab else lastActiveGridTab()
                target.nav = value
                if (target.id != activeTabId) selectTab(target.id)
            }
        }

    var filter: Filter
        get() = activeTab.filter
        set(value) {
            activeTab.filter = value
        }

    var gridColumns by mutableIntStateOf(prefs.gridColumns)
    var gridViewMode by mutableStateOf(DesktopGridViewMode.fromId(prefs.gridViewMode))
    var inspectorOpen by mutableStateOf(prefs.inspectorOpen)
    var sidebarCollapsed by mutableStateOf(prefs.sidebarCollapsed)
    var inspectorTab by mutableIntStateOf(prefs.inspectorTab)
    var uiScale by mutableFloatStateOf(prefs.uiScale)
    var sidebarWidthDp by mutableFloatStateOf(prefs.sidebarWidth.toFloat())
    var inspectorWidthDp by mutableFloatStateOf(prefs.inspectorWidth.toFloat())
    var isDarkTheme by mutableStateOf(prefs.isDarkTheme)
    var accentChoice by mutableStateOf(DesktopAccent.fromId(prefs.accentId))
    var autoPlayGif by mutableStateOf(prefs.autoPlayGif)
    var hidePrices by mutableStateOf(prefs.hidePrices)
    var showFilmstrip by mutableStateOf(prefs.showFilmstrip)
    var expandVersions by mutableStateOf(prefs.expandVersions)
    var autoFoldRoleTagGroups by mutableStateOf(prefs.autoFoldRoleTagGroups)
    /** 原地展开全部版本的目标稿件 id（点击卡片右上角 N版 徽标或右键菜单） */
    var expandedVersionsArtId by mutableStateOf<String?>(null)
    var matchedOrderIds by mutableStateOf(prefs.matchedOrderIds)
    var deferredOrderIds by mutableStateOf(prefs.deferredOrderIds)
    var collapsedSidebarKeys by mutableStateOf(prefs.collapsedSidebarKeys)
    var zoomToastText by mutableStateOf<String?>(null)

    /** 顶栏「多选模式」开关（按标签页独立持有；仅允许通过受保护方法修改，编译期杜绝静默退多选） */
    var multiSelectMode: Boolean
        get() = activeTab.multiSelectMode
        private set(value) {
            activeTab.multiSelectMode = value
        }
    var selectedIds: Set<String>
        get() = activeTab.selectedIds
        private set(value) {
            activeTab.selectedIds = value
        }
    var anchorId: String?
        get() = activeTab.anchorId
        private set(value) {
            activeTab.anchorId = value
        }
    private var viewerId by mutableStateOf<String?>(null)
    private var viewerVersion by mutableStateOf<String?>(null)
    private var viewerOrder by mutableStateOf<List<String>>(emptyList())
    var lightboxArtId: String?
        get() = viewerId
        set(id) {
            viewerId = id
            viewerVersion = null
            if (id == null) viewerOrder = emptyList()
        }
    val lightboxArts by derivedStateOf { viewerOrder.mapNotNull(byId::get) }
    val lightboxArt get() = viewerId?.let(byId::get)
    var lightboxVersionIdx: Int
        get() = lightboxArt?.versionPosition(viewerVersion) ?: 0
        set(value) { viewerVersion = lightboxArt?.versions?.getOrNull(value)?.id }

    /** 大屏审稿台：双图并排对照 (leftArtId to rightArtId) 与置顶悬浮贴图小窗列表 */
    var dualComparePair by mutableStateOf<Pair<String, String>?>(null)
    var initialCompareVersion by mutableStateOf<String?>(null)
        private set
    val pinnedWindows = mutableStateListOf<PinnedArtWindowItem>()

    /** Pixcall 风格跨栏拖拽归档状态 + 显式「拖出原图」手柄按下态 */
    var draggingArtIds by mutableStateOf<Set<String>>(emptySet())
    var dragCursorInWindow by mutableStateOf(Offset.Zero)
    val sidebarDropBounds = mutableStateMapOf<SidebarDropTarget, Rect>()
    var externalDragHandleArmed by mutableStateOf(false)

    var pendingImportFiles by mutableStateOf<List<File>?>(null)
    var pendingImportReceipt by mutableStateOf<ImportReceipt?>(null)
    var pendingScanFolder by mutableStateOf<File?>(null)
    var showVersionManagerFor by mutableStateOf<String?>(null)
    data class MergeRequest(val ids: List<String>, val primary: String)
    var mergeRequest by mutableStateOf<MergeRequest?>(null)
        private set
    val showMergeDialog get() = mergeRequest != null
    fun closeMergeDialog() { mergeRequest = null }
    fun requestMerge(ids: Collection<String>, primary: String? = null) {
        val targets = ids.distinct()
        if (targets.size < 2 || root == null) return
        mergeRequest = MergeRequest(targets, primary?.takeIf { it in targets } ?: targets.first())
    }
    var showLinkDialogFor by mutableStateOf<List<String>?>(null)
    var showLinkPairFor by mutableStateOf<Pair<String, String>?>(null)
    var showDeleteConfirmFor by mutableStateOf<List<String>?>(null)
    var activeRoleDetailId by mutableStateOf<String?>(null)
    var showCommandPalette by mutableStateOf(false)
    var showAdvancedFilterDialog by mutableStateOf(false)
    var repairingPreset by mutableStateOf<FilterPreset?>(null)
        private set

    fun closeAdvancedFilter() {
        showAdvancedFilterDialog = false
        repairingPreset = null
    }
    var scopingTagGroupId by mutableStateOf<String?>(null)
    var pendingConfirm by mutableStateOf<DesktopConfirmRequest?>(null)
    val hasModalOpen get() = pendingImportFiles != null || pendingImportReceipt != null ||
        pendingScanFolder != null || showVersionManagerFor != null || showMergeDialog ||
        showLinkDialogFor != null || showLinkPairFor != null || showDeleteConfirmFor != null ||
        activeRoleDetailId != null || showCommandPalette || showAdvancedFilterDialog ||
        scopingTagGroupId != null || pendingConfirm != null || expandedVersionsArtId != null
    val workspaceReady: Boolean get() = root != null && lib != null && busyText == null && !hasModalOpen &&
        lightboxArtId == null && dualComparePair == null

    var busyText by mutableStateOf<String?>(null)
    var toastText by mutableStateOf<String?>(null)
    var syncNotice by mutableStateOf<String?>(null)
    var lastAutoSaveAt by mutableLongStateOf(0L)
    var trashCount by mutableIntStateOf(0)
    var quarantineCount by mutableIntStateOf(0)
    var undoHistory by mutableStateOf<List<OpRecord>>(emptyList())
    var dataRevision by mutableIntStateOf(0)

    val focusedArt: Art?
        get() {
            val id = selectedIds.lastOrNull() ?: return null
            return byId[id]
        }

    val references by derivedStateOf { referenceLinkStats(arts) }
    val byId by derivedStateOf { arts.associateBy { it.id } }
    val filteredArts by derivedStateOf { queryGallery(filter) }

    fun queryGallery(draft: Filter): List<Art> =
        activeTab.query(arts, names, tax, tags, references.keys, draft, folders)

    fun openGridView(view: DesktopNav) {
        nav = view
        if (view == DesktopNav.Gallery) {
            filter = Filter(sort = filter.sort)
        }
        if (view == DesktopNav.ToClean) {
            filter = filter.copy(gaps = filter.gaps.intersect(gapScope.organizableGaps()))
        }
        if (view.isGridWorkspace && !isMultiSelectLocked && selectedIds.isNotEmpty()) keepVisibleSelection()
    }

    fun switchScope(next: GalleryScope) {
        val tab = lastActiveGridTab()
        if (tab != activeTab) selectTab(tab.id)
        tab.nav = DesktopNav.Gallery
        tab.scope = next
        tab.filter = tab.filter.chooseKind(null).copy(gaps = emptySet())
        if (!isMultiSelectLocked && selectedIds.isNotEmpty()) keepVisibleSelection()
    }

    fun openFolderManager(subLibrary: Boolean) {
        nav = DesktopNav.Folders
        if (nav == DesktopNav.Folders) activeTab.subLibraryFolders = subLibrary
    }

    fun focusFolder(id: String, nonArt: Boolean, exclude: Boolean = false, newTab: Boolean = false) {
        val current = lastActiveGridTab()
        val targetScope = if (nonArt) GalleryScope.SubLibrary else GalleryScope.Showcase
        if (newTab) {
            openNewGalleryTab(initialFilter = Filter(sort = current.filter.sort, folderId = id)
                .chooseKind(if (nonArt) KindFilter.NonArt else KindFilter.Artwork), initialScope = targetScope)
            return
        }
        if (current != activeTab) selectTab(current.id)
        if (exclude) {
            filter = filter.folderChoice(id, nonArt, current.scope, exclude = true)
            return
        }
        val requestedKind = if (nonArt) KindFilter.NonArt else KindFilter.Artwork
        val clear = current.nav == DesktopNav.Gallery && filter.folderId == id && filter.kind == requestedKind
        current.nav = DesktopNav.Gallery
        current.scope = targetScope
        filter = filter.copy(folderId = if (clear) null else id,
            excludedFolderIds = filter.excludedFolderIds - id, gaps = emptySet())
            .chooseKind(if (clear) null else requestedKind)
    }

    private var lastStamp: VaultStamp? = null
    private val refreshLock = Mutex()
    private var vaultGeneration = 0L

    /** 切库与恢复失败时撤下旧库实体，避免旧数据配上新路径。 */
    private fun detachVault() {
        lastStamp = null
        closeMergeDialog()
        resetTabsToMain()
        pendingConfirm = null
        showVersionManagerFor = null
        showLinkDialogFor = null
        showLinkPairFor = null
        showDeleteConfirmFor = null
        scopingTagGroupId = null
        closeAdvancedFilter()
        showCommandPalette = false
        activeRoleDetailId = null
        lightboxArtId = null
        lightboxVersionIdx = 0
        dualComparePair = null
        initialCompareVersion = null
        pinnedWindows.clear()
        expandedVersionsArtId = null
        pendingImportFiles = null
        pendingImportReceipt = null
        pendingScanFolder = null
        draggingArtIds = emptySet()
        syncNotice = null
        root = null
        lib = null
        arts = emptyList()
        tax = Taxonomy(null)
        artists = ArtistBook.load(null)
        tags = TagBook.load(null)
        folders = FolderBook.load(null)
        filterPresets = FilterPresetBook.load(null)
        names = VaultNames(artists, tags)
        undoHistory = emptyList()
        trashCount = 0
        quarantineCount = 0
    }

    // 命令会分阶段使用实体仓库。命令执行中不能把这些依赖切换到另一个目录。
    private var activeWrites by mutableIntStateOf(0)
    val writing get() = activeWrites > 0

    private fun launchWrite(dir: File, block: suspend () -> Unit) {
        val generation = vaultGeneration
        scope.launch {
            if (root != dir || generation != vaultGeneration || lib == null) return@launch
            activeWrites++
            try {
                check(!OperationJournal.isBlocked(dir)) { "尚有未恢复的操作，请重新打开稿库" }
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == vaultGeneration && root == dir) {
                    busyText = null
                    if (OperationJournal.isBlocked(dir)) detachVault() else reloadAfterLocalWrite(reloadEntities = true)
                    showToast(e.message ?: "操作未完成，请核对稿库")
                }
            } finally {
                activeWrites--
            }
        }
    }

    private suspend fun loadCurrent(dir: File, useCache: Boolean) {
        val generation = vaultGeneration
        refreshLock.withLock {
            if (root != dir || generation != vaultGeneration) return@withLock
            try {
                loadFullFromDisk(dir, useCache, generation)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (root == dir && generation == vaultGeneration) {
                    detachVault()
                    showToast(e.message ?: "无法打开稿库")
                }
            } finally {
                if (generation == vaultGeneration && useCache) busyText = null
            }
        }
    }

    init {
        DesktopThemeState.isDark = prefs.isDarkTheme
        DesktopThemeState.accentChoice = DesktopAccent.fromId(prefs.accentId)
        OperationJournal.journalRootResolver = journalDirFor
        val saved = prefs.vaultPath?.let(::File)?.takeIf(VaultLocator::isVault)
        if (saved != null) {
            openVault(saved)
        }
    }

    fun showToast(msg: String) {
        toastText = msg
        scope.launch {
            delay(2800)
            if (toastText == msg) toastText = null
        }
    }

    fun updateGridColumns(cols: Int, showHud: Boolean = false) {
        val c = cols.coerceIn(2, 10)
        if (c == gridColumns && !showHud) return
        gridColumns = c
        prefs.gridColumns = c
        if (showHud) {
            val txt = "网格 · $c 列"
            zoomToastText = txt
            scope.launch {
                delay(1200)
                if (zoomToastText == txt) zoomToastText = null
            }
        }
    }

    fun updateGridViewMode(mode: DesktopGridViewMode) {
        gridViewMode = mode
        prefs.gridViewMode = mode.id
    }

    fun toggleInspector() {
        inspectorOpen = !inspectorOpen
        prefs.inspectorOpen = inspectorOpen
    }

    fun toggleSidebarCollapsed() {
        sidebarCollapsed = !sidebarCollapsed
        prefs.sidebarCollapsed = sidebarCollapsed
    }

    fun updateInspectorTab(tab: Int) {
        val t = tab.coerceIn(0, 2)
        inspectorTab = t
        prefs.inspectorTab = t
    }

    fun updateUiScale(scale: Float) {
        val s = scale.coerceIn(0.9f, 1.5f)
        uiScale = s
        prefs.uiScale = s
    }

    fun updateDarkTheme(dark: Boolean) {
        isDarkTheme = dark
        DesktopThemeState.isDark = dark
        prefs.isDarkTheme = dark
    }

    fun selectAccent(accent: DesktopAccent) {
        accentChoice = accent
        DesktopThemeState.accentChoice = accent
        prefs.accentId = accent.id
    }

    fun updateSidebarWidth(deltaDp: Float, persist: Boolean = false) {
        sidebarWidthDp = (sidebarWidthDp + deltaDp).coerceIn(196f, 360f)
        if (persist) prefs.sidebarWidth = sidebarWidthDp.toInt()
    }

    fun updateInspectorWidth(deltaDp: Float, persist: Boolean = false) {
        // 右侧面板向左拖（delta < 0）表示变宽
        inspectorWidthDp = (inspectorWidthDp - deltaDp).coerceIn(300f, 480f)
        if (persist) prefs.inspectorWidth = inspectorWidthDp.toInt()
    }

    fun toggleAutoPlayGif() {
        autoPlayGif = !autoPlayGif
        prefs.autoPlayGif = autoPlayGif
    }

    fun toggleHidePrices() {
        hidePrices = !hidePrices
        prefs.hidePrices = hidePrices
    }

    fun toggleShowFilmstrip() {
        showFilmstrip = !showFilmstrip
        prefs.showFilmstrip = showFilmstrip
    }

    fun toggleExpandVersions() {
        expandVersions = !expandVersions
        prefs.expandVersions = expandVersions
    }

    fun updateAutoFoldRoleTagGroups(enabled: Boolean) {
        autoFoldRoleTagGroups = enabled
        prefs.autoFoldRoleTagGroups = enabled
    }

    fun saveFilterPreset(name: String, targetFilter: Filter = filter) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val savedGaps = if (nav == DesktopNav.ToClean) targetFilter.gaps.ifEmpty { gapScope.organizableGaps() } else targetFilter.gaps
        val candidate = targetFilter.copy(ruleGroups = targetFilter.activeRuleGroups, gaps = savedGaps)
            .forGapPreset(targetFilter.gapKind(folders, galleryScope.defaultKindFilter))
        if (candidate.isEmpty) return showToast("请先设置筛选条件")
        candidate.rangeProblem()?.let { return showToast(it) }
        candidate.ruleGroups.firstProblem(tax, tags)?.let { return showToast(it) }
        if (FilterPresets.sanitize(candidate, tax, tags, folders, artists) != candidate) {
            return showToast("部分筛选条件已失效，请重新选择后再保存")
        }
        VaultWatcher.markLocalWrite()
        if (!filterPresets.upsert(clean, candidate)) return showToast("未能保存预设，请刷新并核对组合")
        prefs.filterPresets = filterPresets.all
        dataRevision++
        showToast("已保存预设「$clean」")
    }

    fun renameFilterPreset(oldName: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty() || clean == oldName) return
        VaultWatcher.markLocalWrite()
        if (filterPresets.rename(oldName, clean)) {
            prefs.filterPresets = filterPresets.all
            dataRevision++
            showToast("已重命名为「$clean」")
        } else showToast("未能重命名，请检查重名或同步变化")
    }

    fun deleteFilterPreset(name: String) {
        VaultWatcher.markLocalWrite()
        if (filterPresets.delete(name)) {
            prefs.filterPresets = filterPresets.all
            dataRevision++
            showToast("已删除预设「$name」")
        } else showToast("未能删除预设，请刷新稿库")
    }

    val hoveredDropTarget: SidebarDropTarget?
        get() {
            if (draggingArtIds.isEmpty()) return null
            val pt = dragCursorInWindow
            return sidebarDropBounds.entries.firstOrNull { (_, r) -> r.contains(pt) }?.key
        }

    fun requestConfirm(
        title: String,
        message: String,
        confirmLabel: String = "确认",
        danger: Boolean = false,
        countdownSeconds: Int = 0,
        onConfirm: () -> Unit,
    ) {
        pendingConfirm = DesktopConfirmRequest(title, message, confirmLabel, danger, countdownSeconds, onConfirm)
    }

    /** 开启多选保护模式 */
    fun enterMultiSelectMode() {
        multiSelectMode = true
    }

    /** 仅在未进入多选保护锁时切换单选焦点；多选态下严格保持已选列表不变 */
    fun focusArtIfUnlocked(artId: String) {
        if (isMultiSelectLocked) return
        selectedIds = linkedSetOf(artId)
        anchorId = artId
    }

    /** 仅在未进入多选保护锁时选中指定稿件集合；多选态下绝不覆写已选列表 */
    fun selectArtsIfUnlocked(artIds: Collection<String>) {
        if (isMultiSelectLocked || artIds.isEmpty()) return
        val next = artIds.toCollection(LinkedHashSet())
        selectedIds = next
        anchorId = next.firstOrNull()
        if (next.size >= 2) multiSelectMode = true
    }

    /** 只要开启了多选模式或已选中 2 件以上，即自动进入多选强保护锁，绝不因任何误点或框选丢失已选项 */
    val isMultiSelectLocked: Boolean
        get() = multiSelectMode || selectedIds.size > 1

    /** 多选模式强保护：手动点击「退出多选」或触发可能清空多选的操作时，弹出 3 秒倒计时二次确认 */
    fun requestExitMultiSelect() {
        if (selectedIds.isNotEmpty() && isMultiSelectLocked) {
            requestConfirm(
                title = "退出多选模式？",
                message = "当前已选中 ${selectedIds.size} 件条目。\n退出多选模式将清空本次已选列表，请确认无误后再退出。",
                confirmLabel = "确认退出多选",
                danger = true,
                countdownSeconds = 3,
            ) {
                clearSelection(force = true)
            }
        } else {
            clearSelection(force = true)
        }
    }

    fun finishInternalCardDrag() {
        val ids = draggingArtIds.toList()
        val target = hoveredDropTarget
        draggingArtIds = emptySet()
        if (ids.isEmpty() || target == null) return
        val dragged = ids.mapNotNull(byId::get)
        if (dragged.size != ids.size) return showToast("部分条目已变化，请重新选择")
        val folderId = when (target) {
            is SidebarDropTarget.ArchiveFolder -> target.folderId
            is SidebarDropTarget.NonArtFolder -> target.folderId
            else -> null
        }
        val folder = folderId?.let(folders::byId)
        if (folderId != null && (folder == null || folder.isNonArt != (target is SidebarDropTarget.NonArtFolder))) {
            return showToast("目标文件夹已变化，请重新选择")
        }
        val toSub = if (target is SidebarDropTarget.NonArtFolder) dragged.count { it.counted } else 0
        val toMain = if (target is SidebarDropTarget.ArchiveFolder) dragged.count { !it.counted } else 0
        val execute: () -> Unit = {
            when (target) {
                is SidebarDropTarget.ArchiveFolder, is SidebarDropTarget.NonArtFolder ->
                    moveIntoFolder(dragged, folder)
                is SidebarDropTarget.World -> applyBatchAssign(dragged, AssignPatch(worldId = target.worldId))
                is SidebarDropTarget.RoleNode ->
                    applyBatchAssign(dragged, AssignPatch(roleMode = FieldMode.Add, roleIds = listOf(target.roleId)))
                is SidebarDropTarget.TagNode ->
                    applyBatchAssign(dragged, AssignPatch(tagMode = FieldMode.Add, tags = listOf(target.tagName)))
            }
        }
        if (ids.size == 1 && toSub == 0 && toMain == 0) return execute()
        requestConfirm(
            title = "确认跨栏归类（${ids.size} 件）",
            message = buildString {
                append("将 ${ids.size} 件条目${target.label}。")
                if (toSub > 0) append("\n其中 $toSub 件普通稿件将转入副库，清除价格、分账和平台。")
                if (toMain > 0) append("\n其中 $toMain 件副库条目将转为普通稿件，纳入回顾，价格仍未填写。")
                append("\n可按 Ctrl+Z 撤销本次归类。")
            },
            confirmLabel = "确认归类",
            danger = toSub > 0,
            onConfirm = execute,
        )
    }

    private fun moveIntoFolder(targets: List<Art>, folder: com.yejing.artvault.FolderEntity?) {
        val dir = root ?: return
        launchWrite(dir) {
            busyText = "正在归档 ${targets.size} 件…"
            VaultWatcher.markLocalWrite()
            val done = OperationJournal.run(dir, "folder", "归档 ${targets.size} 件") {
                targets.count { ArtworkCommands.moveToFolder(dir, it, folder, tax) }
            }
            busyText = null
            reloadAfterLocalWrite(reloadEntities = true)
            showToast(if (done == targets.size) "已归档 $done 件" else "已归档 $done 件，${targets.size - done} 件未完成，请核对归档和同步变化")
        }
    }

    fun openDualCompare(leftId: String, rightId: String? = null, versionId: String? = null) {
        val left = byId[leftId] ?: return
        val fallbackRight = rightId?.takeIf { it in byId }
            ?: left.links.firstOrNull { it.targetId in byId }?.targetId
            ?: filteredArts.firstOrNull { it.id != leftId }?.id
            ?: leftId
        initialCompareVersion = left.versions.getOrNull(left.versionPosition(versionId))?.id
        dualComparePair = leftId to fallbackRight
    }

    fun pinArtWindow(artId: String, versionIdx: Int = 0) {
        val key = "$artId:$versionIdx:${System.currentTimeMillis()}"
        val art = byId[artId] ?: return
        val version = art.versions.getOrNull(versionIdx) ?: art.primary ?: return
        pinnedWindows.add(PinnedArtWindowItem(key, artId, version.id))
    }

    fun markOrderMatched(orderId: String, matched: Boolean = true) {
        val next = if (matched) matchedOrderIds + orderId else matchedOrderIds - orderId
        matchedOrderIds = next
        prefs.matchedOrderIds = next
        if (matched && orderId in deferredOrderIds) {
            val nextDef = deferredOrderIds - orderId
            deferredOrderIds = nextDef
            prefs.deferredOrderIds = nextDef
        }
    }

    fun markOrdersMatchedBatch(orderIds: Collection<String>, matched: Boolean = true) {
        if (orderIds.isEmpty()) return
        val next = if (matched) matchedOrderIds + orderIds else matchedOrderIds - orderIds.toSet()
        matchedOrderIds = next
        prefs.matchedOrderIds = next
        if (matched && orderIds.any { it in deferredOrderIds }) {
            val nextDef = deferredOrderIds - orderIds.toSet()
            deferredOrderIds = nextDef
            prefs.deferredOrderIds = nextDef
        }
    }

    fun markOrderDeferred(orderId: String, deferred: Boolean = true) {
        val next = if (deferred) deferredOrderIds + orderId else deferredOrderIds - orderId
        deferredOrderIds = next
        prefs.deferredOrderIds = next
        if (deferred && orderId in matchedOrderIds) {
            val nextMatch = matchedOrderIds - orderId
            matchedOrderIds = nextMatch
            prefs.matchedOrderIds = nextMatch
        }
    }

    fun markOrdersDeferredBatch(orderIds: Collection<String>, deferred: Boolean = true) {
        if (orderIds.isEmpty()) return
        val next = if (deferred) deferredOrderIds + orderIds else deferredOrderIds - orderIds.toSet()
        deferredOrderIds = next
        prefs.deferredOrderIds = next
        if (deferred && orderIds.any { it in matchedOrderIds }) {
            val nextMatch = matchedOrderIds - orderIds.toSet()
            matchedOrderIds = nextMatch
            prefs.matchedOrderIds = nextMatch
        }
    }

    /** 将外部订单一键配对写入多张稿件（支持平摊模式 / 赠图模式，单步事务原子写 + 支持 Ctrl+Z 整组撤销） */
    fun pairExternalOrderToArts(
        order: ExternalOrder,
        targetArts: List<Art>,
        splitEvenly: Boolean,
        keepExistingTitle: Boolean = true,
        writeArtistHomepage: Boolean = true,
        onSuccess: () -> Unit = {},
    ) {
        val dir = root ?: return
        if (targetArts.isEmpty()) return
        launchWrite(dir) {
            VaultWatcher.markLocalWrite()
            val prices = OrderMatchCore.computeMultiPairPrices(order.priceTotal, targetArts.size, splitEvenly)
            val modeLabel = if (splitEvenly) "平摊" else "赠图"
            val labelTitle = order.title.ifBlank { order.artistName }.ifBlank { "订单" }
            OperationJournal.run(dir, "art", "多图对账配对($modeLabel·${targetArts.size}件)「$labelTitle」") {
                targetArts.forEachIndexed { idx, art ->
                    val currentTags = names.tagsOf(art.tagIds)
                    val finalTitle = if (keepExistingTitle && art.title.isNotBlank()) art.title else order.title.ifBlank { art.title }
                    val existingArtists = names.artistNamesOf(art.allArtistIds)
                    val ordArtist = order.artistName.trim()
                    val finalArtists = when {
                        ordArtist.isEmpty() -> existingArtists
                        existingArtists.size <= 1 -> listOf(ordArtist)
                        artists.byName(ordArtist)?.id in art.allArtistIds -> existingArtists
                        else -> (listOf(ordArtist) + existingArtists).distinct()
                    }
                    val finalDate = order.date?.takeIf { it.isNotBlank() } ?: art.receivedAt ?: Dates.now()
                    val assignedPrice = prices.getOrNull(idx) ?: art.priceTotal
                    val form = ImportForm(
                        worldId = art.worldId,
                        folderId = art.folderId,
                        roleIds = art.roleIds,
                        title = finalTitle,
                        artist = finalArtists.firstOrNull().orEmpty(),
                        artists = finalArtists,
                        artistPrices = if (assignedPrice == art.priceTotal) {
                            art.allArtistIds.mapNotNull { id ->
                                val n = names.artistName(id); val p = art.artistPrices[id]
                                if (n != null && p != null) n to p else null
                            }.toMap()
                        } else emptyMap(),
                        selfMade = if (finalArtists.isNotEmpty()) false else art.selfMade,
                        platform = order.platform.ifBlank { art.platform.ifBlank { "米画师" } },
                        note = art.note,
                        priceTotal = assignedPrice,
                        receivedAt = finalDate,
                        dateGuessed = false,
                        tags = currentTags,
                        kind = art.kind,
                        links = art.links,
                    )
                    check(ArtworkCommands.edit(dir, art.id, form, artists, tags, tax, expected = art)) {
                        "整单配对已停止，请核对「${art.title}」的最新资料"
                    }
                    if (writeArtistHomepage && !order.artistHomepage.isNullOrBlank() && ordArtist.isNotEmpty()) {
                        val ent = artists.byName(ordArtist)
                        if (ent != null && ent.homepage.isNullOrBlank()) {
                            check(artists.setHomepage(ent.id, ArtistLink.normalize(order.artistHomepage!!))) { "画师主页未能保存" }
                        }
                    }
                }
            }
            if (root != dir) return@launchWrite
            markOrderMatched(order.orderId, true)
            reloadAfterLocalWrite(reloadEntities = true)
            showToast("已完成 $modeLabel 配对，${targetArts.size} 件稿件已入账")
            onSuccess()
        }
    }

    /** 将外部订单一键配对写入目标稿件（原子写 + 支持 Ctrl+Z 撤销，自动补全画师主页链接） */
    fun pairExternalOrderToArt(
        order: ExternalOrder,
        art: Art,
        keepExistingTitle: Boolean = true,
        writeArtistHomepage: Boolean = true,
        onSuccess: () -> Unit = {},
    ) {
        val dir = root ?: return
        launchWrite(dir) {
            VaultWatcher.markLocalWrite()
            val currentTags = names.tagsOf(art.tagIds)
            val finalTitle = if (keepExistingTitle && art.title.isNotBlank()) art.title else order.title.ifBlank { art.title }
            val existingArtists = names.artistNamesOf(art.allArtistIds)
            val ordArtist = order.artistName.trim()
            val finalArtists = when {
                ordArtist.isEmpty() -> existingArtists
                existingArtists.size <= 1 -> listOf(ordArtist)
                artists.byName(ordArtist)?.id in art.allArtistIds -> existingArtists
                else -> (listOf(ordArtist) + existingArtists).distinct()
            }
            val finalDate = order.date?.takeIf { it.isNotBlank() } ?: art.receivedAt ?: Dates.now()
            val finalPrice = order.priceTotal ?: art.priceTotal
            val form = ImportForm(
                worldId = art.worldId,
                folderId = art.folderId,
                roleIds = art.roleIds,
                title = finalTitle,
                artist = finalArtists.firstOrNull().orEmpty(),
                artists = finalArtists,
                artistPrices = if (finalPrice == art.priceTotal) {
                    art.allArtistIds.mapNotNull { id ->
                        val n = names.artistName(id); val p = art.artistPrices[id]
                        if (n != null && p != null) n to p else null
                    }.toMap()
                } else emptyMap(),
                selfMade = if (finalArtists.isNotEmpty()) false else art.selfMade,
                platform = order.platform.ifBlank { art.platform.ifBlank { "米画师" } },
                note = art.note,
                priceTotal = finalPrice,
                receivedAt = finalDate,
                dateGuessed = false,
                tags = currentTags,
                kind = art.kind,
                links = art.links,
            )
            val ok = OperationJournal.run(dir, "art", "订单对账配对「${finalTitle.ifBlank { order.artistName }}」") {
                val edited = ArtworkCommands.edit(dir, art.id, form, artists, tags, tax, expected = art)
                if (edited && writeArtistHomepage && !order.artistHomepage.isNullOrBlank() && ordArtist.isNotEmpty()) {
                    val ent = artists.byName(ordArtist)
                    if (ent != null && ent.homepage.isNullOrBlank()) {
                        check(artists.setHomepage(ent.id, ArtistLink.normalize(order.artistHomepage!!))) { "画师主页未能保存" }
                    }
                }
                edited
            }
            if (ok) {
                markOrderMatched(order.orderId, true)
                reloadAfterLocalWrite(reloadEntities = true)
                showToast("已配对入账：${finalTitle.ifBlank { "未命名" }}")
                onSuccess()
            } else {
                showToast("配对写入失败，请检查文件权限")
            }
        }
    }

    fun toggleSidebarSection(key: String) {
        val next = if (key in collapsedSidebarKeys) collapsedSidebarKeys - key else collapsedSidebarKeys + key
        collapsedSidebarKeys = next
        prefs.collapsedSidebarKeys = next
    }

    fun selectTheme(preset: DesktopThemePreset) {
        updateDarkTheme(preset.isDark)
        selectAccent(preset.accent)
        prefs.themePreset = preset.id
    }

    fun selectTab(tabId: String) {
        if (tabId == activeTabId) return
        if (tabs.none { it.id == tabId }) return
        val prev = activeTabId
        tabMru.remove(prev)
        tabMru.add(prev)
        tabMru.remove(tabId)
        activeTabId = tabId
    }

    fun openToolTab(toolNav: DesktopNav) {
        val existing = tabs.firstOrNull { it.nav == toolNav }
        if (existing != null) {
            selectTab(existing.id)
            return
        }
        if (tabs.size >= MAX_WORKSPACE_TABS) {
            showToast("最多同时打开 $MAX_WORKSPACE_TABS 个工作台标签页，请先关闭不需要的页面")
            return
        }
        val tab = DesktopWorkspaceTab(id = "tab_${nextTabSeq++}", initialNav = toolNav)
        tabs.add(tab)
        selectTab(tab.id)
    }

    fun openNewGalleryTab(
        targetNav: DesktopNav = DesktopNav.Gallery,
        initialFilter: Filter = Filter(sort = lastActiveGridTab().filter.sort),
        initialScope: GalleryScope = GalleryScope.Showcase,
    ) {
        if (tabs.size >= MAX_WORKSPACE_TABS) {
            showToast("最多同时打开 $MAX_WORKSPACE_TABS 个工作台标签页，请先关闭不需要的页面")
            return
        }
        val tab = DesktopWorkspaceTab(
            id = "tab_${nextTabSeq++}",
            initialNav = if (targetNav.isGridWorkspace) targetNav else DesktopNav.Gallery,
            initialFilter = initialFilter,
        ).also { it.scope = initialScope }
        tabs.add(tab)
        selectTab(tab.id)
    }

    fun canCloseTab(tabId: String): Boolean {
        val target = tabs.firstOrNull { it.id == tabId } ?: return false
        if (!target.nav.isGridWorkspace) return true
        return tabs.count { it.nav.isGridWorkspace } > 1
    }

    fun closeTab(tabId: String, force: Boolean = false) {
        if (!canCloseTab(tabId)) return
        val target = tabs.firstOrNull { it.id == tabId } ?: return
        if (!force && (target.multiSelectMode || target.selectedIds.size > 1) && target.selectedIds.isNotEmpty()) {
            requestConfirm(
                title = "关闭包含多选状态的标签页？",
                message = "标签页「${tabTitle(target)}」当前已多选 ${target.selectedIds.size} 件条目。\n关闭该标签页将丢失其已选列表，请确认后再关闭。",
                confirmLabel = "确认关闭",
                danger = true,
                countdownSeconds = 3,
            ) {
                closeTab(tabId, force = true)
            }
            return
        }
        val wasActive = tabId == activeTabId
        tabs.removeAll { it.id == tabId }
        tabMru.remove(tabId)
        if (wasActive && tabs.isNotEmpty()) {
            var nextId: String? = null
            for (i in tabMru.lastIndex downTo 0) {
                val cand = tabMru[i]
                if (tabs.any { it.id == cand }) {
                    nextId = cand
                    break
                }
            }
            val chosen = nextId ?: tabs.firstOrNull { it.nav.isGridWorkspace }?.id ?: tabs.first().id
            tabMru.remove(chosen)
            activeTabId = chosen
        }
    }

    fun cycleTab(step: Int) {
        if (tabs.size <= 1) return
        val curIdx = tabs.indexOfFirst { it.id == activeTabId }.coerceAtLeast(0)
        val nextIdx = (curIdx + step).mod(tabs.size)
        selectTab(tabs[nextIdx].id)
    }

    fun tabTitle(tab: DesktopWorkspaceTab): String {
        if (!tab.nav.isGridWorkspace) return tab.nav.label
        val f = tab.filter
        if (f.isEmpty) return if (tab.nav == DesktopNav.Gallery) tab.scope.label else tab.nav.label
        val base = FilterPresets.autoName(f, tax, tags, folders)
        return if (base.isBlank() || base == "自定义筛选") {
            f.artistId?.let { aid ->
                if (aid == com.yejing.artvault.SELF_MADE_ARTIST) "自制" else artists.byId(aid)?.name
            } ?: tab.nav.label
        } else base
    }

    fun resetTabsToMain() {
        tabs.clear()
        tabMru.clear()
        val main = DesktopWorkspaceTab(id = "main", initialNav = DesktopNav.Gallery)
        tabs.add(main)
        activeTabId = main.id
    }

    /** 在左侧资源树点击分类节点时，切回活跃画布展示筛选结果（或中键/右键新开独立画布标签页） */
    fun focusGalleryWithFilter(
        openInNewTab: Boolean = false,
        transform: (Filter) -> Filter,
    ) {
        if (openInNewTab) {
            val baseSort = lastActiveGridTab().filter.sort
            openNewGalleryTab(DesktopNav.Gallery, transform(Filter(sort = baseSort)))
        } else {
            val target = lastActiveGridTab()
            if (target.id != activeTabId) selectTab(target.id)
            target.filter = transform(target.filter)
        }
    }

    fun applyFilterPreset(preset: FilterPreset, openInNewTab: Boolean = false) {
        val source = preset.filter.copy(ruleGroups = preset.filter.activeRuleGroups)
        source.rangeProblem()?.let { return showToast("「${preset.name}」$it，请修改预设") }
        val clean = FilterPresets.sanitize(source, tax, tags, folders, artists)
        val repair = source.ruleGroups.firstProblem(tax, tags) != null || clean.ruleGroups != source.ruleGroups
        val valid = clean.copy(ruleGroups = source.ruleGroups)
        if (valid.isEmpty) return showToast("「${preset.name}」的条件已经全部失效")
        fun apply() {
            val base = lastActiveGridTab()
            if (openInNewTab) {
                openNewGalleryTab()
                if (base === activeTab || !activeTab.nav.isGridWorkspace) return
            } else nav = DesktopNav.Gallery
            var next = valid.withSort(base.filter.sort)
            if (!next.hasExplicitKind) {
                folders.byId(next.folderId)?.let { folder ->
                    next = next.folderChoice(folder.id, folder.isNonArt, activeTab.scope, exclude = false)
                }
            }
            if (repair) {
                repairingPreset = preset.copy(filter = next)
                showAdvancedFilterDialog = true
            } else filter = next
        }
        if (valid != source) {
            requestConfirm(
                "预设中有失效的条件",
                "「${preset.name}」引用了已删除或改名的资料。忽略失效的普通条件可能扩大结果范围。原预设会保留。",
                confirmLabel = if (repair) "继续核对高级条件" else "仅应用有效条件",
            ) { apply() }
        } else apply()
    }

    fun openVault(dir: File) {
        if (activeWrites > 0) return showToast("正在保存，请完成后再切换稿库")
        if (!VaultLocator.isVault(dir)) {
            showToast("所选目录不是有效的稿仓（缺少 meta/artworks）")
            return
        }
        prefs.vaultPath = dir.absolutePath
        vaultGeneration++
        detachVault()
        root = dir
        DesktopImages.clearMemoryCache()
        busyText = "正在打开稿仓…"
        scope.launch {
            loadCurrent(dir, useCache = true)
        }
    }

    fun createAndOpenVault(dir: File) {
        scope.launch {
            busyText = "正在初始化新稿仓…"
            val ok = withContext(Dispatchers.IO) { VaultLocator.initVault(dir) }
            busyText = null
            if (ok) {
                openVault(dir)
                showToast("已新建稿仓：${dir.name}")
            } else {
                showToast("无法在该目录初始化稿仓，请检查写入权限")
            }
        }
    }

    private suspend fun loadFullFromDisk(dir: File, useCache: Boolean, generation: Long) = withContext(Dispatchers.IO) {
        val recovered = OperationJournal.recover(dir)
        check(!OperationJournal.isBlocked(dir)) { "未完成的操作无法核验，已保留恢复记录并停止写入" }
        cleanStaleStagingParts(dir)
        val artworksDir = File(dir, "meta/artworks")
        val thumbsDir = File(dir, "thumbs")
        val blobsDir = File(dir, "blobs")
        val newLib = Library(artworksDir, thumbsDir, blobsDir, demo = false)
        val newTax = Taxonomy(File(dir, "meta/taxonomy.json")).load()
        val newArtists = ArtistBook.load(dir)
        val newTags = TagBook.load(dir)
        val newFolders = FolderBook.load(dir).also { it.ensureSystem() }
        val newPresets = FilterPresetBook.load(dir, legacyPresets = prefs.filterPresets)
        val cacheDir = cacheDirFor(dir)
        val stamp = vaultStamp(dir)
        val loadedArts = LibraryCache.load(cacheDir, dir, newLib, useCache && recovered == 0, stamp)
        val (sCount, vCount) = Trash(dir).deletedCounts()
        val qCount = countQuarantineFiles(dir)
        val hist = OperationJournal.history(dir)

        withContext(Dispatchers.Main) publish@{
            if (root != dir || generation != vaultGeneration) return@publish
            lastStamp = stamp
            lib = newLib
            tax = newTax
            artists = newArtists
            tags = newTags
            folders = newFolders
            filterPresets = newPresets
            names = VaultNames(newArtists, newTags)
            arts = loadedArts
            if (lightboxArtId != null && lightboxArt == null) lightboxArtId = null
            trashCount = sCount + vCount
            quarantineCount = qCount
            undoHistory = hist
            dataRevision++
        }
    }

    fun refreshExternalSync() {
        val dir = root ?: return
        scope.launch {
            val stamp = withContext(Dispatchers.IO) { vaultStamp(dir) }
            if (stamp != null && stamp == lastStamp) return@launch
            loadCurrent(dir, useCache = false)
            if (root != dir) return@launch
            syncNotice = "检测到外部同步，已自动刷新"
            delay(2600)
            syncNotice = null
        }
    }

    fun reloadAfterLocalWrite(reloadEntities: Boolean = false, afterRefresh: () -> Unit = {}) {
        val dir = root ?: return
        VaultWatcher.markLocalWrite()
        scope.launch {
            val generation = vaultGeneration
            refreshLock.withLock {
                if (root != dir || OperationJournal.isBlocked(dir)) return@withLock
                val (changedIds, starOnly) = VaultChanges.take(dir)
                val before = lastStamp
                val currentLib = lib ?: return@withLock
                val previous = arts
                withContext(Dispatchers.IO) {
                    val stamp = vaultStamp(dir)
                    val dirty = changedIds.toMutableSet()
                    stamp?.artworks?.forEach { (id, mark) ->
                        if (before?.artworks?.get(id) != mark) dirty.add(id)
                    }
                    val nextArts = if (changedIds.isEmpty()) currentLib.load() else currentLib.loadChanges(previous, dirty)
                    val refreshBooks = reloadEntities || stamp == null || stamp.tables != before?.tables || stamp.artists != before.artists
                    val newTax = if (refreshBooks) Taxonomy(File(dir, "meta/taxonomy.json")).load() else tax
                    val newArtists = if (refreshBooks) ArtistBook.load(dir) else artists
                    val newTags = if (refreshBooks) TagBook.load(dir) else tags
                    val newFolders = if (refreshBooks) FolderBook.load(dir) else folders
                    val newPresets = if (refreshBooks) FilterPresetBook.load(dir) else filterPresets
                    val (sCount, vCount) = Trash(dir).deletedCounts()
                    val qCount = countQuarantineFiles(dir)
                    val hist = OperationJournal.history(dir)

                    val editedId = changedIds.firstOrNull { it !in starOnly }
                    if (editedId != null && nextArts.any { it.id == editedId }) {
                        prefs.lastCleanedId = editedId
                    }
                    withContext(Dispatchers.Main) publish@{
                        if (root != dir || generation != vaultGeneration) return@publish
                        if (refreshBooks) {
                            tax = newTax
                            artists = newArtists
                            tags = newTags
                            folders = newFolders
                            filterPresets = newPresets
                        }
                        lastStamp = stamp
                        if (refreshBooks) names = VaultNames(newArtists, newTags)
                        names.bind(nextArts, newTax)
                        arts = nextArts
                        val liveSet = nextArts.mapTo(HashSet()) { it.id }
                        tabs.forEach { t ->
                            t.selectedIds = t.selectedIds.filterTo(LinkedHashSet()) { it in liveSet }
                            if (t.anchorId != null && t.anchorId !in liveSet) t.anchorId = null
                        }
                        if (lightboxArtId != null && lightboxArtId !in liveSet) lightboxArtId = null
                        trashCount = sCount + vCount
                        quarantineCount = qCount
                        undoHistory = hist
                        dataRevision++
                        afterRefresh()
                    }
                }
            }
        }
    }

    fun restoreFromTrash(entry: TrashEntry) {
        val dir = root ?: return
        val trash = Trash(dir)
        fun restore(action: () -> RestoreResult) = launchWrite(dir) {
            busyText = "正在恢复…"
            VaultWatcher.markLocalWrite()
            val result = withContext(Dispatchers.IO) { action() }
            busyText = null
            showToast(result.message)
            reloadAfterLocalWrite()
        }
        when (entry) {
            is TrashEntry.Version -> restore { trash.restoreVersion(entry.v) }
            is TrashEntry.Slot -> launchWrite(dir) {
                val plan = withContext(Dispatchers.IO) { trash.previewRestore(entry.t) }
                if (plan.missing.isEmpty() && !entry.t.viaMerge) restore { trash.restore(plan) }
                else requestConfirm("核对恢复内容", buildString {
                    if (entry.t.viaMerge) append("将创建独立稿件，合并目标中的版本保持不变。")
                    if (plan.missing.isNotEmpty()) append("将移除失效引用 ${plan.missing.joinToString("、")}。")
                }, confirmLabel = "继续恢复") { restore { trash.restore(plan) } }
            }
        }
    }

    fun requestTrashPurge(entries: List<TrashEntry>) {
        val dir = root ?: return
        val library = lib ?: return
        val targets = entries.distinctBy { it.file.absolutePath }
        if (targets.isEmpty() || targets.any { it is TrashEntry.Slot && it.t.viaMerge }) return
        val trash = Trash(dir)
        launchWrite(dir) {
            busyText = "正在核验原图和本机历史…"
            val preview = withContext(Dispatchers.IO) { trash.reclaimPreview(targets, library) }
            busyText = null
            val slots = targets.count { it is TrashEntry.Slot }
            requestConfirm(
                title = "彻底删除 ${targets.size} 条回收记录？",
                message = buildString {
                    append("整件 $slots 项，单独版本 ${targets.size - slots} 项。删除后无法恢复，不含旧版合并来源。")
                    if (targets.size == 1) {
                        val name = when (val entry = targets.single()) {
                            is TrashEntry.Slot -> entry.t.art?.title
                            is TrashEntry.Version -> entry.v.artTitleNow ?: entry.v.artTitle
                        }
                        append("\n作品 · ${name?.ifBlank { null } ?: "未命名"}")
                    }
                    append("\n\n")
                    when {
                        preview.incomplete -> append("无法完整核验引用，将保留全部原图。")
                        preview.freedBlobs > 0 -> append("最多释放 ${preview.freedBlobs} 张无引用原图及缩略图，约 ${formatFileSize(preview.freedBytes)}。")
                        else -> append("本次只删除回收记录，保留原图。")
                    }
                    if (preview.sharedLiveArts.isNotEmpty()) {
                        append("\n仍在共用原图的作品 · ")
                        append(preview.sharedLiveArts.joinToString("、", limit = 8, truncated = "…") { it.second })
                    }
                    if (preview.affectedSteps > 0) append("\n将同时移除依赖这些记录的 ${preview.affectedSteps} 步本机历史。")
                },
                confirmLabel = "彻底删除", danger = true, countdownSeconds = if (targets.size > 1) 3 else 0,
            ) {
                launchWrite(dir) {
                    busyText = "正在重新核对并清理…"
                    VaultWatcher.markLocalWrite()
                    val result = withContext(Dispatchers.IO) { trash.purgeConfirmed(targets, library, preview) }
                    busyText = null
                    reloadAfterLocalWrite()
                    showToast(when {
                        result.removedRecords == 0 -> "记录已变化或无法核验，请刷新后重试"
                        result.incomplete -> "已删除 ${result.removedRecords} 条记录，未核实的原图已保留"
                        else -> "已删除 ${result.removedRecords} / ${targets.size} 条记录，释放 ${formatFileSize(result.freedBytes).ifBlank { "0 B" }}"
                    })
                }
            }
        }
    }

    private fun countQuarantineFiles(dir: File): Int {
        val qDir = File(dir, "blobs/.trash")
        if (!qDir.isDirectory) return 0
        return qDir.walkTopDown().count { it.isFile && !it.name.startsWith(".") }
    }

    fun refreshQuarantineCount() {
        val dir = root ?: return
        scope.launch {
            val qCount = withContext(Dispatchers.IO) { countQuarantineFiles(dir) }
            quarantineCount = qCount
        }
    }

    /** 按稿件 ID 直接打开大图灯箱（用于体检明细、隔离区来源等超链接跳转，关闭灯箱即原路返回） */
    fun openArtLightboxById(artId: String) {
        val target = arts.firstOrNull { it.id == artId }
        if (target == null) {
            showToast("未找到对应稿件（可能已删除或移入回收站）")
            return
        }
        val pIdx = target.versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0)
        openLightbox(target.id, pIdx)
    }

    // ── 桌面级多选逻辑（单击、多选模式、悬停勾选、拉框框选、Ctrl/Shift、键盘方向键） ──

    fun clickArt(artId: String, ctrl: Boolean, shift: Boolean, visibleList: List<Art>) {
        activeTab.scroll().cursor = null
        val locked = isMultiSelectLocked
        when {
            shift && anchorId != null -> {
                val i1 = visibleList.indexOfFirst { it.id == anchorId }
                val i2 = visibleList.indexOfFirst { it.id == artId }
                if (i1 >= 0 && i2 >= 0) {
                    val range = visibleList.subList(minOf(i1, i2), maxOf(i1, i2) + 1).map { it.id }
                    val next = if (ctrl || locked) {
                        (selectedIds + range).toCollection(LinkedHashSet())
                    } else {
                        range.toCollection(LinkedHashSet())
                    }
                    selectedIds = next
                    if (next.size >= 2) multiSelectMode = true
                } else if (locked) {
                    toggleSelectSingle(artId)
                } else {
                    selectedIds = linkedSetOf(artId)
                    anchorId = artId
                }
            }
            ctrl || locked -> {
                toggleSelectSingle(artId)
            }
            else -> {
                val alreadySoleSelected = selectedIds.size == 1 && artId in selectedIds
                if (alreadySoleSelected) {
                    // 再次单击当前已选稿件：自动收起/展开右侧检查器
                    toggleInspector()
                } else {
                    selectedIds = linkedSetOf(artId)
                    anchorId = artId
                    if (!inspectorOpen) toggleInspector()
                }
            }
        }
    }

    /** 卡片左上角悬停勾选框点击：不清空已有选中，直接累加或剔除；达到 2 件自动锁入多选保护态 */
    fun toggleSelectSingle(artId: String) {
        val next = LinkedHashSet(selectedIds)
        if (!next.remove(artId)) {
            next.add(artId)
        }
        selectedIds = next
        anchorId = artId
        if (next.size >= 2) multiSelectMode = true
    }

    /** 橡皮筋拉框框选实时更新：多选保护态下强制累加（绝不清空已有选中），框选 ≥2 件自动锁入多选保护态 */
    fun applyMarqueeSelection(baseSelection: Set<String>, hitIds: Collection<String>, additive: Boolean) {
        val keepBase = additive || isMultiSelectLocked || baseSelection.size > 1
        val next = LinkedHashSet<String>()
        if (keepBase) next.addAll(baseSelection)
        next.addAll(hitIds)
        selectedIds = next
        if (hitIds.isNotEmpty()) anchorId = hitIds.last()
        if (next.size >= 2) multiSelectMode = true
    }

    /** 键盘方向键在网格中游走或配合 Shift 连选（多选保护态下绝不清空已有选中） */
    fun moveGridSelectionByKey(step: Int, extendSelection: Boolean) {
        if (isMultiSelectLocked && !extendSelection) return
        val list = filteredArts
        if (list.isEmpty()) return
        val scroll = activeTab.scroll()
        val curId = scroll.cursor?.takeIf { it in selectedIds } ?: selectedIds.lastOrNull()
        val curIdx = list.indexOfFirst { it.id == curId }
        val nextIdx = if (curIdx < 0) 0 else (curIdx + step).coerceIn(0, list.lastIndex)
        val targetId = list[nextIdx].id
        if (extendSelection) {
            val from = list.indexOfFirst { it.id == anchorId }.takeIf { it >= 0 } ?: nextIdx
            val range = list.subList(minOf(from, nextIdx), maxOf(from, nextIdx) + 1)
            selectedIds = range.mapTo(LinkedHashSet(selectedIds)) { it.id }
            if (anchorId == null) anchorId = targetId
            if (selectedIds.size > 1) multiSelectMode = true
        } else {
            selectedIds = linkedSetOf(targetId)
            anchorId = targetId
        }
        scroll.cursor = targetId
        scroll.reveal = targetId
    }

    fun selectAllVisible() {
        val all = filteredArts.mapTo(LinkedHashSet()) { it.id }
        val next = if (isMultiSelectLocked) (selectedIds + all).toCollection(LinkedHashSet()) else all
        selectedIds = next
        if (anchorId == null && all.isNotEmpty()) anchorId = all.first()
        if (next.size >= 2) multiSelectMode = true
    }

    fun keepVisibleSelection() {
        val visible = filteredArts.mapTo(hashSetOf()) { it.id }
        selectedIds = selectedIds.filterTo(linkedSetOf()) { it in visible }
        if (anchorId !in selectedIds) anchorId = selectedIds.lastOrNull()
    }

    fun clearSelection(force: Boolean = false) {
        if (isMultiSelectLocked && !force) return
        selectedIds = emptySet()
        anchorId = null
        multiSelectMode = false
    }

    fun openLightbox(artId: String, versionIdx: Int = -1, order: List<Art>? = null) {
        val current = byId[artId] ?: return
        val source = order ?: if (nav.isGridWorkspace) filteredArts else listOf(current)
        viewerOrder = if (source.any { it.id == artId }) source.map { it.id } else listOf(artId)
        lightboxArtId = artId
        lightboxVersionIdx = versionIdx
        if (nav.isGridWorkspace && !isMultiSelectLocked && artId !in selectedIds) {
            selectedIds = linkedSetOf(artId)
            anchorId = artId
        }
    }

    fun navigateLightbox(delta: Int) {
        val list = lightboxArts
        val cur = lightboxArtId ?: return
        val idx = list.indexOfFirst { it.id == cur }
        if (idx < 0) return
        val next = (idx + delta).coerceIn(0, list.lastIndex)
        if (next != idx) {
            val target = list[next]
            lightboxArtId = target.id
            lightboxVersionIdx = target.versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0)
            if (nav.isGridWorkspace && !isMultiSelectLocked) {
                selectedIds = linkedSetOf(target.id)
                anchorId = target.id
                activeTab.scroll().reveal = target.id
            }
        }
    }

    // ── 写入命令（全部走 :core 唯一写入口） ──

    /** 星标、常用参考与手机端一样只改标记，不占用五步历史。 */
    fun markSelection(targets: Collection<Art>, reference: Boolean, on: Boolean) {
        val dir = root ?: return
        val ids = targets.map { it.id }.distinct()
        if (ids.isEmpty()) return
        val action = if (reference) (if (on) "设为常用参考" else "取消常用参考")
            else if (on) "设为星标" else "取消星标"
        launchWrite(dir) {
            VaultWatcher.markLocalWrite()
            if (ids.size > 1) busyText = "正在$action…"
            val count = if (reference) ArtworkCommands.setReferenceBatch(dir, ids, on)
                else ArtworkCommands.setStarredBatch(dir, ids, on)
            if (ids.size > 1) busyText = null
            if (!reference && on && count == ids.size) prefs.lastStarredId = ids.last()
            reloadAfterLocalWrite()
            val linked = reference && !on && ids.any { it in references }
            showToast(when {
                count != ids.size -> "$action · 已处理 $count / ${ids.size} 件，请重新核对"
                linked -> "已取消手动标记，仍被关联为设定的作品会保留在参考中"
                else -> "$action · $count 件"
            })
        }
    }

    fun copyOriginals(works: List<Art>, version: com.yejing.artvault.Ver? = null) {
        val library = lib ?: return
        if (works.isEmpty()) return
        scope.launch {
            val count = withContext(Dispatchers.IO) {
                DesktopOsActions.copyArtsToClipboard(works, library, version)
            }
            showToast(when (count) {
                0 -> "未复制，请检查原图是否已同步或剪贴板是否可用"
                works.size -> "已复制 $count 个原图文件"
                else -> "已复制 $count 件，${works.size - count} 件原图缺失或无法读取"
            })
        }
    }

    fun revealOriginal(ver: com.yejing.artvault.Ver?) {
        val file = ver?.let { lib?.blob(it) }
        if (file == null) showToast("原图尚未同步") else DesktopOsActions.revealInExplorer(file)
    }

    fun toggleStar(art: Art) {
        val dir = root ?: return
        launchWrite(dir) {
            VaultWatcher.markLocalWrite()
            val next = !art.starred
            if (ArtworkCommands.setStarred(dir, art.id, next)) {
                if (next) prefs.lastStarredId = art.id
                reloadAfterLocalWrite()
            }
        }
    }

    /** 检查器与表格从用户看到的稿件构造表单。相同 ID 的新内容不能被旧表单覆盖。 */
    fun editArtAutoSave(art: Art, form: ImportForm, label: String = "修改稿件属性") =
        editArt(art, form, label, silent = true)

    fun editArt(art: Art, form: ImportForm, label: String = "编辑稿件", silent: Boolean = false) {
        val dir = root ?: return
        val tab = activeTab
        val query = tab.filter
        val view = tab.nav
        val source = tab.scope
        fun inQueue() = tab === activeTab && nav == view && filter == query && tab.scope == source &&
            (nav == DesktopNav.ToClean || filter.gaps.isNotEmpty()) && !isMultiSelectLocked &&
            selectedIds.singleOrNull() == art.id && gridViewMode != DesktopGridViewMode.Table
        val pending = if (inQueue()) filteredArts.map { it.id } else emptyList()
        launchWrite(dir) {
            VaultWatcher.markLocalWrite()
            val ok = OperationJournal.run(dir, "art", label) {
                ArtworkCommands.edit(dir, art.id, form, artists, tags, tax, expected = art)
            }
            if (ok) {
                lastAutoSaveAt = System.currentTimeMillis()
                reloadAfterLocalWrite(reloadEntities = true) {
                    if (pending.isNotEmpty() && inQueue()) {
                        val remaining = filteredArts.mapTo(linkedSetOf()) { it.id }
                        if (art.id !in remaining) {
                            val next = pending.dropWhile { it != art.id }.firstOrNull { it in remaining }
                                ?: pending.lastOrNull { it in remaining } ?: remaining.firstOrNull()
                            if (next != null) {
                                focusArtIfUnlocked(next)
                                tab.scroll().reveal = next
                            } else {
                                clearSelection()
                                showToast("当前范围已整理完")
                            }
                        }
                    }
                }
                if (!silent) showToast("已保存")
            } else {
                showToast("未能保存，请核对稿件是否已同步更新、画师和标签是否完整，以及目录权限")
                reloadAfterLocalWrite(reloadEntities = true)
            }
        }
    }

    fun applyBatchAssign(targets: List<Art>, patch: AssignPatch, onComplete: () -> Unit = {}) {
        val dir = root ?: return
        if (targets.isEmpty() || patch.isEmpty) return
        val expected = targets.associate { it.id to it.revision }
        val tab = activeTab
        val before = tab.selectedIds
        val preview = patch.preview(targets, artists, tags)
        if (preview.changes == 0) return showToast("所选条目已符合条件")
        launchWrite(dir) {
            busyText = "正在批量更新 ${expected.size} 件…"
            VaultWatcher.markLocalWrite()
            val successes = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            var entityFailure: String? = null
            ArtworkCommands.assignReviewed(
                dir, expected.keys.toList(), patch, artists, tags, tax, expected,
                onSuccess = { successes.add(it) }, onEntityFailure = { entityFailure = it },
            )
            busyText = null
            val failed = expected.keys - successes
            reloadAfterLocalWrite(reloadEntities = true)
            if (failed.isEmpty()) {
                showToast("已更新 ${preview.changes} 件，${preview.unchanged} 件未变，可按 Ctrl+Z 撤销")
                onComplete()
            } else {
                // 仅收窄发起操作时的同一批选区，保留用户后来选择的条目及其他标签页。
                val retry = tab.selectedIds == before && before == expected.keys
                if (retry) {
                    tab.multiSelectMode = before.size > 1 || tab.multiSelectMode
                    tab.selectedIds = failed
                    tab.anchorId = failed.first()
                }
                showToast(entityFailure ?: "${failed.size} 件未写入，" +
                    if (retry) "已保留未完成项，请核对后重试" else "请核对同步变化后重试")
            }
        }
    }

    fun batchConvertToArtwork(targets: List<Art>, folder: com.yejing.artvault.FolderEntity?) {
        val dir = root ?: return
        if (targets.isEmpty() || folder?.isNonArt == true) return
        launchWrite(dir) {
            busyText = "正在转回稿件 ${targets.size} 件…"
            VaultWatcher.markLocalWrite()
            val done = OperationJournal.run(dir, "kind", "转回普通稿件（${targets.size} 件）") {
                targets.count { art -> ArtworkCommands.convertToArtwork(dir, art.id, folder?.id, tax, art, folder) }
            }
            busyText = null
            reloadAfterLocalWrite(reloadEntities = true)
            showToast(if (done == targets.size) "已转回 $done 件稿件" else "已转换 $done 件，${targets.size - done} 件未转换，请重新核对")
        }
    }

    fun batchConvertToNonArt(targets: List<Art>, folder: com.yejing.artvault.FolderEntity) {
        val dir = root ?: return
        if (targets.isEmpty() || !folder.isNonArt) return
        launchWrite(dir) {
            busyText = "正在转入副库 ${targets.size} 件…"
            VaultWatcher.markLocalWrite()
            val done = OperationJournal.run(dir, "kind", "转入副库 (${targets.size} 件)") {
                var n = 0
                for (art in targets) {
                    if (ArtworkCommands.convertToNonArt(dir, art.id, folder.id, tax, art, folder)) n++
                }
                n
            }
            busyText = null
            reloadAfterLocalWrite(reloadEntities = true)
            showToast(if (done == targets.size) "已将 $done 件转入副库"
                else "已转换 $done 件，${targets.size - done} 件未转换，请重新核对资料和归档")
        }
    }

    fun mergeSelectedArts(preview: MergePreview, choices: MergeChoices) {
        val dir = root ?: return
        val ids = preview.arts.map { it.id }
        val primaryId = preview.primaryId
        launchWrite(dir) {
            busyText = "正在合并 ${ids.size} 件…"
            VaultWatcher.markLocalWrite()
            val res: MergeResult = mergeArts(dir, preview, choices, tax)
            if (root != dir) return@launchWrite
            busyText = null
            if (res.ok) {
                if (isMultiSelectLocked) {
                    val next = LinkedHashSet(selectedIds)
                    next.removeAll(ids.toSet())
                    next.add(primaryId)
                    selectedIds = next
                    anchorId = primaryId
                } else {
                    selectedIds = linkedSetOf(primaryId)
                    anchorId = primaryId
                }
                reloadAfterLocalWrite()
                showToast("已合并为 ${res.versions} 个版本，可用 Ctrl+Z 整组撤销")
            } else {
                showToast(res.error ?: "合并失败")
            }
        }
    }

    fun deleteArtSlots(ids: List<String>) {
        val dir = root ?: return
        if (ids.isEmpty()) return
        launchWrite(dir) {
            busyText = "正在移入回收站…"
            VaultWatcher.markLocalWrite()
            // 严守 AGENTS.md：删除类动作不进 OperationJournal，由回收站负责可逆性
            val res: DeleteResult = ArtworkCommands.delete(dir, ids)
            busyText = null
            reloadAfterLocalWrite()
            showToast(if (res.ok) "已将 ${res.moved} 件移入回收站" else (res.error ?: "部分删除失败"))
        }
    }

    fun saveVersions(
        expected: Art, edits: List<VerEdit>, primaryIndex: Int, hasDeletion: Boolean, onSaved: () -> Unit = {},
    ) {
        val dir = root ?: return
        launchWrite(dir) {
            VaultWatcher.markLocalWrite()
            val ok = if (hasDeletion) {
                ArtworkCommands.setVersions(dir, expected.id, edits, primaryIndex, tax, expected, allowDelete = hasDeletion)
            } else {
                OperationJournal.run(dir, "ver", "调整版本") {
                    ArtworkCommands.setVersions(dir, expected.id, edits, primaryIndex, tax, expected, allowDelete = hasDeletion)
                }
            }
            reloadAfterLocalWrite()
            if (ok) onSaved()
            showToast(if (ok) "版本已更新" else "版本已变动或写入失败，已自动刷新，请核对版本与回收站")
        }
    }

    fun splitVersionsOut(artId: String, verIds: List<String>) {
        val dir = root ?: return
        launchWrite(dir) {
            VaultWatcher.markLocalWrite()
            val newId = OperationJournal.run(dir, "ver", "拆分版本") {
                ArtworkCommands.splitVersions(dir, artId, verIds, tax)
            }
            reloadAfterLocalWrite()
            showToast(if (newId != null) "已拆出为新稿件" else "拆分失败（不能全选所有版本）")
        }
    }

    fun moveVersionsToExistingArt(srcArtId: String, dstArtId: String, verIds: List<String>) {
        val dir = root ?: return
        if (verIds.isEmpty() || srcArtId == dstArtId) return
        val dstTitle = arts.firstOrNull { it.id == dstArtId }?.title?.ifBlank { "未命名" } ?: "未命名"
        launchWrite(dir) {
            VaultWatcher.markLocalWrite()
            val moved = OperationJournal.run(dir, "art", "将 ${verIds.size} 个版本并入「$dstTitle」") {
                ArtworkCommands.moveVersionsToArt(dir, srcArtId, dstArtId, verIds, tax)
            }
            reloadAfterLocalWrite()
            showToast(
                if (moved > 0) "已将 $moved 个版本并入「$dstTitle」"
                else "并入失败（源稿至少需保留 1 个版本）"
            )
        }
    }

    fun linkBidirectionalArts(
        srcIds: List<String>,
        dstIds: List<String>,
        labelForDst: String,
        labelForSrc: String,
    ) {
        val dir = root ?: return
        launchWrite(dir) {
            VaultWatcher.markLocalWrite()
            val n = OperationJournal.run(dir, "link", "建立双向关联") {
                ArtworkCommands.linkBidirectional(
                    root = dir,
                    srcIds = srcIds,
                    dstIds = dstIds,
                    labelForDst = labelForDst,
                    labelForSrc = labelForSrc,
                    tax = tax,
                )
            }
            reloadAfterLocalWrite()
            showToast(if (n > 0) "已保存双向关联 ($n 处更新)" else "关联未发生变化")
        }
    }

    fun removeLinkFromArt(artId: String, targetId: String) {
        val dir = root ?: return
        launchWrite(dir) {
            VaultWatcher.markLocalWrite()
            val ok = OperationJournal.run(dir, "link", "解除双向关联") {
                ArtworkCommands.unlinkBidirectional(dir, artId, targetId, tax)
            }
            reloadAfterLocalWrite()
            if (ok) showToast("已解除关联")
        }
    }

    fun convertKind(art: Art, toNonArt: Boolean, folderId: String?) {
        val dir = root ?: return
        val folder = if (toNonArt && folderId == null) folders.defaultNonArtFolder() else folders.byId(folderId)
        if ((toNonArt || folderId != null) && folder == null) return showToast("找不到目标文件夹，请刷新")
        launchWrite(dir) {
            VaultWatcher.markLocalWrite()
            val ok = OperationJournal.run(dir, "kind", if (toNonArt) "转为非稿件" else "转为普通稿件") {
                if (toNonArt) {
                    ArtworkCommands.convertToNonArt(dir, art.id, checkNotNull(folder).id, tax, art, folder)
                } else {
                    ArtworkCommands.convertToArtwork(dir, art.id, folderId, tax, art, folder)
                }
            }
            reloadAfterLocalWrite()
            showToast(if (ok) "已切换类型" else "转换未完成，请核对稿件或归档是否已更新")
        }
    }

    fun undoLatest() {
        val dir = root ?: return
        launchWrite(dir) {
            VaultWatcher.markLocalWrite()
            var blocked: String? = null
            val rec = OperationJournal.undoLatest(dir) { blocked = it }
            if (rec != null) {
                reloadAfterLocalWrite(reloadEntities = true)
                showToast("已撤销：${rec.label}")
            } else {
                if (OperationJournal.isBlocked(dir)) detachVault()
                showToast(blocked ?: "没有可撤销的操作")
            }
        }
    }

    fun redoLatest() {
        val dir = root ?: return
        launchWrite(dir) {
            VaultWatcher.markLocalWrite()
            var blocked: String? = null
            val rec = OperationJournal.redoLatest(dir) { blocked = it }
            if (rec != null) {
                reloadAfterLocalWrite(reloadEntities = true)
                showToast("已重做：${rec.label}")
            } else {
                if (OperationJournal.isBlocked(dir)) detachVault()
                showToast(blocked ?: "没有可重做的操作")
            }
        }
    }

    fun beginImport(input: List<File>) {
        val dir = root ?: return
        if (!workspaceReady || input.isEmpty()) return
        val generation = vaultGeneration
        busyText = "正在检查导入来源…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { DesktopOsActions.resolveImportSources(input, dir) }
            }
            if (root != dir || generation != vaultGeneration) return@launch
            busyText = null
            val source = result.getOrElse { return@launch showToast(it.message ?: "无法读取导入来源") }
            if (!workspaceReady) return@launch
            source.warning?.let(::showToast)
            if (source.folder != null) pendingScanFolder = source.folder
            else if (source.images.isNotEmpty()) pendingImportFiles = source.images
        }
    }

    fun importLocalFiles(
        files: List<File>,
        mode: DesktopImportMode,
        form: ImportForm,
        appendTargetId: String?,
        onDone: (ImportResult) -> Unit,
    ) {
        if (mode == DesktopImportMode.AppendToSelected && appendTargetId !in byId) {
            showToast("未找到原稿件，请刷新后重试")
            return
        }
        runFileImport(files.size, onDone) { dir, knownBlobs ->
            val stored = ArrayList<StoredBlob>(files.size)
            var failed = 0
            var firstErr: String? = null
            files.forEach { f ->
                runCatching { stored += DesktopImages.storeLocalFileToVault(dir, f) }
                    .onFailure {
                        failed++
                        if (firstErr == null) firstErr = it.message ?: it::class.simpleName
                    }
            }
            val result = when (mode) {
                DesktopImportMode.Separate -> commitStoredAsSeparateArts(
                    dir, stored, form, artists, tags, knownBlobs, tax, failed, firstErr
                )
                DesktopImportMode.MultiVersion -> commitStoredAsSingleArtVersions(
                    dir, stored, form, artists, tags, knownBlobs, tax, failed, firstErr
                )
                DesktopImportMode.AppendToSelected -> {
                    val tid = appendTargetId
                    if (tid == null) ImportResult(0, files.size, "未选中目标稿件")
                    else commitStoredAppendedVersions(dir, tid, stored, knownBlobs, failed, firstErr)
                }
            }
            result to form.priceTotal.takeIf { form.kind == ArtKind.Artwork }
        }
    }

    fun importGroupedFiles(
        entries: List<Pair<List<File>, ImportForm>>,
        onDone: (ImportResult) -> Unit,
    ) {
        runFileImport(entries.sumOf { it.first.size }, onDone) { dir, knownBlobs ->
            val saved = commitPerWorkForms(dir, entries, artists, tags, knownBlobs, tax) {
                DesktopImages.storeLocalFileToVault(dir, it)
            }
            saved.result to saved.entered
        }
    }

    private fun runFileImport(
        count: Int,
        onDone: (ImportResult) -> Unit,
        store: (File, Set<String>) -> Pair<ImportResult, Long?>,
    ) {
        val dir = root ?: return
        if (count == 0) return
        val tab = activeTab
        val before = tab.selectedIds
        launchWrite(dir) {
            busyText = "正在入库 ${count} 张图片…"
            VaultWatcher.markLocalWrite()
            val snapshot = arts
            val (result, receipt) = withContext(Dispatchers.IO) {
                val known = snapshot.flatMapTo(HashSet()) { a -> a.versions.map { it.blob } }
                val (result, entered) = store(dir, known)
                result to if (result.createdIds.isEmpty()) null else ImportReceipt.load(dir, result, entered, artists)
            }
            busyText = null
            reloadAfterLocalWrite(reloadEntities = true)
            if (result.createdIds.isNotEmpty() && tab.selectedIds == before && !tab.multiSelectMode && before.size <= 1) {
                tab.selectedIds = result.createdIds.toCollection(LinkedHashSet())
                tab.anchorId = result.createdIds.first()
            }
            pendingImportReceipt = receipt?.takeIf { count > 1 || it.warning || it.lines.any { line -> line.shares.isNotEmpty() } }
            onDone(result)
        }
    }

    /** 文件夹递归批量扫描入库（与 Android FolderBatchImport 口径 100% 对齐） */
    fun importScannedFolderBatch(
        summary: FolderScanSummary,
        opts: FolderImportOptions,
        onDone: (FolderBatchResult) -> Unit,
    ) {
        val dir = root ?: return
        if (summary.images.isEmpty()) return
        launchWrite(dir) {
            VaultWatcher.markLocalWrite()
            val knownBlobs = arts.flatMapTo(HashSet()) { a -> a.versions.map { it.blob } }
            val (result, receipt) = withContext(Dispatchers.IO) {
                val seenShas = HashSet<String>(knownBlobs.size + summary.images.size)
                seenShas.addAll(knownBlobs)
                val created = mutableListOf<String>()
                var skippedCount = 0
                var failedCount = 0
                var firstErr: String? = null
                val total = summary.images.size

                val importer = FolderArtworkImporter(dir, opts, artists, tags, folders, tax)
                summary.images.forEachIndexed { idx, scanned ->
                    withContext(Dispatchers.Main) {
                        busyText = "正在批量扫描入库 (${idx + 1} / $total)：${scanned.file.name}"
                    }
                    runCatching {
                        val blob = DesktopImages.storeLocalFileToVault(dir, scanned.file)
                        if (!seenShas.add(blob.sha)) {
                            skippedCount++
                        } else {
                            created += importer.create(scanned, blob, inferDesktopFileReceivedAt(scanned.file))
                        }
                    }.onFailure { e ->
                        failedCount++
                        if (firstErr == null) firstErr = e.message ?: "读取失败"
                    }
                }
                FolderBatchResult(
                    done = created.size,
                    createdIds = created,
                    skipped = skippedCount,
                    failed = failedCount,
                    firstError = firstErr,
                ).let { it to ImportReceipt.fromFolderBatch(dir, it, artists) }
            }
            pendingImportReceipt = receipt
            busyText = null
            reloadAfterLocalWrite(reloadEntities = true)
            onDone(result)
        }
    }

    private fun inferDesktopFileReceivedAt(file: File): String {
        val ext = file.extension.lowercase()
        if (ext in setOf("jpg", "jpeg", "webp")) {
            val exifStr = runCatching {
                val meta = ImageMetadataReader.readMetadata(file)
                val sub = meta.getFirstDirectoryOfType(ExifSubIFDDirectory::class.java)
                val dt = sub?.getDateOriginal(TimeZone.getDefault())
                dt?.toInstant()?.atZone(ZoneId.systemDefault())?.toLocalDateTime()
                    ?.let { "%04d-%02d-%02d %02d:%02d:%02d".format(it.year, it.monthValue, it.dayOfMonth, it.hour, it.minute, it.second) }
            }.getOrNull()
            if (exifStr != null && Dates.parse(exifStr) != null) return exifStr
        }
        val ms = file.lastModified()
        if (ms > 0L) {
            runCatching {
                Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toString()
            }.getOrNull()?.let { return it }
        }
        return Dates.now().substring(0, 10)
    }

    /** 新建实体可能返回空值，改名和分组可能返回 false，删除则返回受影响的件数（允许为零）。 */
    fun <T> runEntityAction(label: String, onSuccess: () -> Unit = {}, block: suspend (File) -> T) {
        val dir = root ?: return
        launchWrite(dir) {
            busyText = label
            VaultWatcher.markLocalWrite()
            OperationJournal.run(dir, "entity", label) {
                val result = block(dir)
                check(result != null && (result !is Boolean || result)) { "$label 未完成，请刷新后核对名称和同步状态" }
            }
            busyText = null
            reloadAfterLocalWrite(reloadEntities = true)
            onSuccess()
        }
    }

    fun deleteWorld(id: String) {
        val name = tax.worldName(id) ?: "该世界观"
        val refCount = arts.count { it.worldId == id }
        val roleCount = tax.rolesOf(id).size
        requestConfirm(
            title = "删除世界观「$name」",
            message = "将删除世界观「$name」，同时清除 $refCount 件稿件的世界观引用（旗下 $roleCount 个角色将变为未归入世界观，不会删除角色或图片）。可按 Ctrl+Z 撤销。",
            confirmLabel = "确认删除",
            danger = true,
        ) { runEntityAction("删除世界观") { EntityCommands.deleteWorld(it, tax, id) } }
    }

    fun deleteRole(id: String) {
        val name = tax.roleName(id) ?: "该角色"
        val refCount = arts.count { id in it.roleIds }
        requestConfirm(
            title = "删除角色「$name」",
            message = "将删除角色「$name」，并从 $refCount 件稿件与标签分组适用范围中移除该角色引用（稿件图片不会被删除）。可按 Ctrl+Z 撤销。",
            confirmLabel = "确认删除",
            danger = true,
        ) { runEntityAction("删除角色") { EntityCommands.deleteRole(it, tax, id, tags) } }
    }

    fun deleteArtist(id: String) {
        val name = artists.byId(id)?.name ?: "该画师"
        val affected = arts.filter { id in it.allArtistIds }
        requestConfirm(
            title = "删除画师「$name」",
            message = EntityCommands.artistDeletionSummary(affected, id, hidePrices) + "可按 Ctrl+Z 撤销。",
            confirmLabel = "确认删除",
            danger = true,
        ) { runEntityAction("删除画师") { EntityCommands.deleteArtist(it, artists, id, affected) } }
    }

    fun mergeArtist(fromId: String, toId: String) = runEntityAction("合并画师") { EntityCommands.mergeArtist(it, artists, fromId, toId) }

    fun deleteTag(id: String) {
        val name = tags.byId(id)?.name ?: "该标签"
        val refCount = arts.count { id in it.tagIds }
        requestConfirm(
            title = "删除标签「#$name」",
            message = "将删除标签「#$name」，并从 $refCount 件稿件中移除该标签。可按 Ctrl+Z 撤销。",
            confirmLabel = "确认删除",
            danger = true,
        ) { runEntityAction("删除标签") { EntityCommands.deleteTag(it, tags, id) } }
    }

    fun mergeTag(fromId: String, toId: String) = runEntityAction("合并标签") { EntityCommands.mergeTag(it, tags, fromId, toId) }

    fun deleteFolder(id: String) {
        val name = folders.byId(id)?.name ?: "该归档"
        val refCount = arts.count { it.folderId == id }
        requestConfirm(
            title = "删除归档「$name」",
            message = "将删除归档目录「$name」，原本归属此处的 $refCount 件稿件将回落到「未分类」（不会删除任何图片）。可按 Ctrl+Z 撤销。",
            confirmLabel = "确认删除",
            danger = true,
        ) { runEntityAction("删除归档") { EntityCommands.deleteFolder(it, folders, id) } }
    }
}
