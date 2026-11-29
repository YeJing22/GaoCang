package com.yejing.artvault.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.exif.ExifSubIFDDirectory
import com.yejing.artvault.Art
import com.yejing.artvault.ArtKind
import com.yejing.artvault.ArtLink
import com.yejing.artvault.ArtistBook
import com.yejing.artvault.ArtworkCommands
import com.yejing.artvault.AssignPatch
import com.yejing.artvault.Dates
import com.yejing.artvault.DeleteResult
import com.yejing.artvault.EntityCommands
import com.yejing.artvault.Filter
import com.yejing.artvault.FolderBatchResult
import com.yejing.artvault.FolderBook
import com.yejing.artvault.FolderImportOptions
import com.yejing.artvault.FolderScanSummary
import com.yejing.artvault.Gap
import com.yejing.artvault.ImportForm
import com.yejing.artvault.ImportResult
import com.yejing.artvault.KindFilter
import com.yejing.artvault.Library
import com.yejing.artvault.LibraryCache
import com.yejing.artvault.MergeResult
import com.yejing.artvault.OpRecord
import com.yejing.artvault.OperationJournal
import com.yejing.artvault.StoredBlob
import com.yejing.artvault.TagBook
import com.yejing.artvault.Taxonomy
import com.yejing.artvault.Trash
import com.yejing.artvault.VaultChanges
import com.yejing.artvault.VaultLocator
import com.yejing.artvault.VaultNames
import com.yejing.artvault.VerEdit
import com.yejing.artvault.cleanStaleStagingParts
import com.yejing.artvault.commitStoredAppendedVersions
import com.yejing.artvault.commitStoredAsSeparateArts
import com.yejing.artvault.commitStoredAsSingleArtVersions
import com.yejing.artvault.parseArt
import com.yejing.artvault.resolveSubfolderMapping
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
    Gallery("全部稿件", DI.Grid),
    ToClean("待整理", DI.Layers),
    Starred("星标收藏", DI.Star),
    Artists("画师名录", DI.Person),
    Tags("标签与分组", DI.Tag),
    Worlds("世界观与角色", DI.Person),
    Folders("归档目录管理", DI.Folder),
    RoleGraph("角色关系图谱", DI.Graph),
    Stats("账本统计", DI.Stats),
    Similar("相似图查重", DI.Similar),
    Doctor("一致性体检", DI.Doctor),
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
    ;

    companion object {
        fun fromId(id: String?): DesktopGridViewMode =
            entries.firstOrNull { it.id == id } ?: Crop
    }
}

enum class DesktopImportMode(val label: String) {
    Separate("各自建为独立稿件"),
    MultiVersion("合为同一件的多版本"),
    AppendToSelected("追加为当前稿件的新版本"),
}

class DesktopVaultState(
    val prefs: DesktopPrefs,
    private val scope: CoroutineScope,
) {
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
    var names by mutableStateOf(VaultNames(artists, tags))
        private set

    var nav by mutableStateOf(DesktopNav.Gallery)
    var filter by mutableStateOf(Filter())
    var gridColumns by mutableIntStateOf(prefs.gridColumns)
    var gridViewMode by mutableStateOf(DesktopGridViewMode.fromId(prefs.gridViewMode))
    var inspectorOpen by mutableStateOf(prefs.inspectorOpen)
    var sidebarWidthDp by mutableFloatStateOf(prefs.sidebarWidth.toFloat())
    var inspectorWidthDp by mutableFloatStateOf(prefs.inspectorWidth.toFloat())
    var autoPlayGif by mutableStateOf(prefs.autoPlayGif)
    var collapsedSidebarKeys by mutableStateOf(prefs.collapsedSidebarKeys)

    /** 顶栏「多选模式」开关（开启后单击卡片即切换加减选中，方便数位板/纯鼠标连续点选） */
    var multiSelectMode by mutableStateOf(false)
    var selectedIds by mutableStateOf<Set<String>>(emptySet())
    var anchorId by mutableStateOf<String?>(null)
    var lightboxArtId by mutableStateOf<String?>(null)
    var lightboxVersionIdx by mutableIntStateOf(0)

    var pendingImportFiles by mutableStateOf<List<File>?>(null)
    var pendingScanFolder by mutableStateOf<File?>(null)
    var showVersionManagerFor by mutableStateOf<String?>(null)
    var showMergeDialog by mutableStateOf(false)
    var showLinkDialogFor by mutableStateOf<List<String>?>(null)
    var showDeleteConfirmFor by mutableStateOf<List<String>?>(null)
    var activeRoleDetailId by mutableStateOf<String?>(null)
    var showCommandPalette by mutableStateOf(false)

    var busyText by mutableStateOf<String?>(null)
    var toastText by mutableStateOf<String?>(null)
    var syncNotice by mutableStateOf<String?>(null)
    var lastAutoSaveAt by mutableLongStateOf(0L)
    var trashCount by mutableIntStateOf(0)
    var undoHistory by mutableStateOf<List<OpRecord>>(emptyList())
    var dataRevision by mutableIntStateOf(0)

    val focusedArt: Art?
        get() {
            val id = selectedIds.lastOrNull() ?: return null
            return arts.firstOrNull { it.id == id }
        }

    val filteredArts: List<Art>
        get() {
            val effective = when (nav) {
                DesktopNav.Starred -> filter.copy(starredOnly = true)
                DesktopNav.ToClean -> if (filter.gaps.isEmpty()) {
                    filter.copy(gaps = Gap.entries.toSet(), kind = KindFilter.Artwork)
                } else filter.copy(kind = KindFilter.Artwork)
                else -> filter
            }
            return effective.apply(arts, names, tax)
        }

    init {
        DesktopThemeState.preset = DesktopThemePreset.fromId(prefs.themePreset)
        OperationJournal.journalRootResolver = { vaultRoot -> DesktopPaths.journalDirFor(vaultRoot) }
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

    fun updateGridColumns(cols: Int) {
        val c = cols.coerceIn(2, 10)
        gridColumns = c
        prefs.gridColumns = c
    }

    fun updateGridViewMode(mode: DesktopGridViewMode) {
        gridViewMode = mode
        prefs.gridViewMode = mode.id
    }

    fun toggleInspector() {
        inspectorOpen = !inspectorOpen
        prefs.inspectorOpen = inspectorOpen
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

    fun toggleSidebarSection(key: String) {
        val next = if (key in collapsedSidebarKeys) collapsedSidebarKeys - key else collapsedSidebarKeys + key
        collapsedSidebarKeys = next
        prefs.collapsedSidebarKeys = next
    }

    fun selectTheme(preset: DesktopThemePreset) {
        DesktopThemeState.preset = preset
        prefs.themePreset = preset.id
    }

    /** 在左侧资源树点击分类节点时，自动切回中央画布原地展示筛选结果 */
    fun focusGalleryWithFilter(transform: (Filter) -> Filter) {
        if (!nav.isGridWorkspace) {
            nav = DesktopNav.Gallery
        }
        filter = transform(filter)
    }

    fun openVault(dir: File) {
        if (!VaultLocator.isVault(dir)) {
            showToast("所选目录不是有效的稿仓（缺少 meta/artworks）")
            return
        }
        prefs.vaultPath = dir.absolutePath
        root = dir
        selectedIds = emptySet()
        anchorId = null
        lightboxArtId = null
        activeRoleDetailId = null
        DesktopImages.clearMemoryCache()
        scope.launch {
            busyText = "正在打开稿仓…"
            loadFullFromDisk(dir, useCache = true)
            busyText = null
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

    private suspend fun loadFullFromDisk(dir: File, useCache: Boolean) = withContext(Dispatchers.IO) {
        OperationJournal.recover(dir)
        cleanStaleStagingParts(dir)
        val artworksDir = File(dir, "meta/artworks")
        val thumbsDir = File(dir, "thumbs")
        val blobsDir = File(dir, "blobs")
        val newLib = Library(artworksDir, thumbsDir, blobsDir, demo = false)
        val newTax = Taxonomy(File(dir, "meta/taxonomy.json")).load()
        val newArtists = ArtistBook.load(dir)
        val newTags = TagBook.load(dir)
        val newFolders = FolderBook.load(dir).also { it.ensureSystem() }
        val cacheDir = DesktopPaths.cacheDirFor(dir)
        val loadedArts = if (useCache) {
            LibraryCache.tryLoad(cacheDir, dir, artworksDir)
                ?: newLib.load().also { LibraryCache.save(cacheDir, dir, artworksDir, it) }
        } else {
            newLib.load().also { LibraryCache.save(cacheDir, dir, artworksDir, it) }
        }
        val (sCount, vCount) = Trash(dir).fastCounts()
        val hist = OperationJournal.history(dir)

        withContext(Dispatchers.Main) {
            lib = newLib
            tax = newTax
            artists = newArtists
            tags = newTags
            folders = newFolders
            names = VaultNames(newArtists, newTags)
            arts = loadedArts
            trashCount = sCount + vCount
            undoHistory = hist
            dataRevision++
        }
    }

    fun refreshExternalSync() {
        val dir = root ?: return
        scope.launch {
            loadFullFromDisk(dir, useCache = false)
            syncNotice = "检测到外部同步，已自动刷新"
            delay(2600)
            syncNotice = null
        }
    }

    fun reloadAfterLocalWrite(reloadEntities: Boolean = false) {
        val dir = root ?: return
        VaultWatcher.markLocalWrite()
        scope.launch {
            val changedIds = VaultChanges.drain()
            val starOnly = VaultChanges.drainStarOnly()
            withContext(Dispatchers.IO) {
                val artworksDir = File(dir, "meta/artworks")
                val cacheDir = DesktopPaths.cacheDirFor(dir)
                val nextArts = if (changedIds.isEmpty()) {
                    lib?.load() ?: emptyList()
                } else {
                    val map = arts.associateBy { it.id }.toMutableMap()
                    changedIds.forEach { id ->
                        val f = File(artworksDir, "$id.json")
                        if (f.isFile) {
                            runCatching { parseArt(f.readText(Charsets.UTF_8)) }.getOrNull()
                                ?.let { map[id] = it }
                        } else {
                            map.remove(id)
                        }
                    }
                    map.values.sortedByDescending { Dates.sortKey(it.receivedAt) }
                }
                LibraryCache.save(cacheDir, dir, artworksDir, nextArts)
                val newTax = if (reloadEntities) Taxonomy(File(dir, "meta/taxonomy.json")).load() else tax
                val newArtists = if (reloadEntities) ArtistBook.load(dir) else artists
                val newTags = if (reloadEntities) TagBook.load(dir) else tags
                val newFolders = if (reloadEntities) FolderBook.load(dir) else folders
                val (sCount, vCount) = Trash(dir).fastCounts()
                val hist = OperationJournal.history(dir)

                val editedId = changedIds.firstOrNull { it !in starOnly }
                if (editedId != null && nextArts.any { it.id == editedId }) {
                    prefs.lastCleanedId = editedId
                }
                withContext(Dispatchers.Main) {
                    if (reloadEntities) {
                        tax = newTax
                        artists = newArtists
                        tags = newTags
                        folders = newFolders
                    }
                    names = VaultNames(newArtists, newTags)
                    arts = nextArts
                    val liveSet = nextArts.mapTo(HashSet()) { it.id }
                    selectedIds = selectedIds.filterTo(LinkedHashSet()) { it in liveSet }
                    if (lightboxArtId != null && lightboxArtId !in liveSet) lightboxArtId = null
                    trashCount = sCount + vCount
                    undoHistory = hist
                    dataRevision++
                }
            }
        }
    }

    // ── 桌面级多选逻辑（单击、多选模式、悬停勾选、拉框框选、Ctrl/Shift、键盘方向键） ──

    fun clickArt(artId: String, ctrl: Boolean, shift: Boolean, visibleList: List<Art>) {
        when {
            shift && anchorId != null -> {
                val i1 = visibleList.indexOfFirst { it.id == anchorId }
                val i2 = visibleList.indexOfFirst { it.id == artId }
                if (i1 >= 0 && i2 >= 0) {
                    val range = visibleList.subList(minOf(i1, i2), maxOf(i1, i2) + 1).map { it.id }
                    selectedIds = if (ctrl || multiSelectMode) {
                        (selectedIds + range).toCollection(LinkedHashSet())
                    } else {
                        range.toCollection(LinkedHashSet())
                    }
                } else {
                    selectedIds = linkedSetOf(artId)
                    anchorId = artId
                }
            }
            ctrl || multiSelectMode -> {
                toggleSelectSingle(artId)
            }
            else -> {
                selectedIds = linkedSetOf(artId)
                anchorId = artId
            }
        }
    }

    /** 卡片左上角悬停勾选框点击：不清空已有选中，直接累加或剔除 */
    fun toggleSelectSingle(artId: String) {
        val next = LinkedHashSet(selectedIds)
        if (!next.remove(artId)) {
            next.add(artId)
        }
        selectedIds = next
        anchorId = artId
    }

    /** 橡皮筋拉框框选实时更新 */
    fun applyMarqueeSelection(baseSelection: Set<String>, hitIds: Collection<String>, additive: Boolean) {
        val next = LinkedHashSet<String>()
        if (additive) next.addAll(baseSelection)
        next.addAll(hitIds)
        selectedIds = next
        if (hitIds.isNotEmpty()) anchorId = hitIds.last()
    }

    /** 键盘方向键在网格中游走或配合 Shift 连选 */
    fun moveGridSelectionByKey(step: Int, extendSelection: Boolean) {
        val list = filteredArts
        if (list.isEmpty()) return
        val curId = selectedIds.lastOrNull()
        val curIdx = if (curId != null) list.indexOfFirst { it.id == curId } else -1
        val nextIdx = if (curIdx < 0) 0 else (curIdx + step).coerceIn(0, list.lastIndex)
        val targetId = list[nextIdx].id
        if (extendSelection && anchorId != null) {
            val aIdx = list.indexOfFirst { it.id == anchorId }.takeIf { it >= 0 } ?: nextIdx
            val range = list.subList(minOf(aIdx, nextIdx), maxOf(aIdx, nextIdx) + 1).mapTo(LinkedHashSet()) { it.id }
            selectedIds = range
        } else {
            selectedIds = linkedSetOf(targetId)
            anchorId = targetId
        }
    }

    fun selectAllVisible() {
        val all = filteredArts.mapTo(LinkedHashSet()) { it.id }
        selectedIds = all
        if (anchorId == null && all.isNotEmpty()) anchorId = all.first()
    }

    fun clearSelection() {
        selectedIds = emptySet()
        anchorId = null
        multiSelectMode = false
    }

    fun openLightbox(artId: String, versionIdx: Int = 0) {
        lightboxArtId = artId
        lightboxVersionIdx = versionIdx
        if (artId !in selectedIds) {
            selectedIds = linkedSetOf(artId)
            anchorId = artId
        }
    }

    fun navigateLightbox(delta: Int) {
        val list = filteredArts
        val cur = lightboxArtId ?: return
        val idx = list.indexOfFirst { it.id == cur }
        if (idx < 0) return
        val next = (idx + delta).coerceIn(0, list.lastIndex)
        if (next != idx) {
            val target = list[next]
            lightboxArtId = target.id
            lightboxVersionIdx = target.versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0)
            selectedIds = linkedSetOf(target.id)
            anchorId = target.id
        }
    }

    // ── 写入命令（全部走 :core 唯一写入口） ──

    fun toggleStar(art: Art) {
        val dir = root ?: return
        scope.launch {
            VaultWatcher.markLocalWrite()
            val next = !art.starred
            if (ArtworkCommands.setStarred(dir, art.id, next)) {
                if (next) prefs.lastStarredId = art.id
                reloadAfterLocalWrite()
            }
        }
    }

    /** 单选检查器即时自动保存（轻量更新，不弹底部大 Toast 打扰视线，支持 Ctrl+Z 撤销） */
    fun editArtAutoSave(artId: String, form: ImportForm, label: String = "修改稿件属性") {
        val dir = root ?: return
        scope.launch {
            VaultWatcher.markLocalWrite()
            val ok = OperationJournal.run(dir, "art", label) {
                ArtworkCommands.edit(dir, artId, form, artists, tags, tax)
            }
            if (ok) {
                lastAutoSaveAt = System.currentTimeMillis()
                reloadAfterLocalWrite(reloadEntities = true)
            } else {
                showToast("自动保存失败，请检查文件权限")
            }
        }
    }

    fun editArt(artId: String, form: ImportForm, label: String = "编辑稿件") {
        val dir = root ?: return
        scope.launch {
            VaultWatcher.markLocalWrite()
            val ok = OperationJournal.run(dir, "art", label) {
                ArtworkCommands.edit(dir, artId, form, artists, tags, tax)
            }
            if (ok) {
                lastAutoSaveAt = System.currentTimeMillis()
                reloadAfterLocalWrite(reloadEntities = true)
                showToast("已保存")
            } else {
                showToast("保存失败，请检查文件权限")
            }
        }
    }

    fun applyBatchAssign(ids: List<String>, patch: AssignPatch) {
        val dir = root ?: return
        if (ids.isEmpty() || patch.isEmpty) return
        scope.launch {
            busyText = "正在批量更新 ${ids.size} 件…"
            VaultWatcher.markLocalWrite()
            val count = OperationJournal.run(dir, "batch", "批量修改 ${ids.size} 件") {
                ArtworkCommands.assign(dir, ids, patch, artists, tags, tax)
            }
            busyText = null
            reloadAfterLocalWrite(reloadEntities = true)
            showToast("已更新 $count 件条目")
        }
    }

    fun batchConvertToNonArt(ids: List<String>, nonArtFolderId: String) {
        val dir = root ?: return
        if (ids.isEmpty() || nonArtFolderId.isBlank()) return
        scope.launch {
            busyText = "正在批量转换 ${ids.size} 件为非稿件…"
            VaultWatcher.markLocalWrite()
            val done = OperationJournal.run(dir, "kind", "批量转为非稿件 (${ids.size} 件)") {
                var n = 0
                ids.forEach { id ->
                    if (ArtworkCommands.convertToNonArt(dir, id, nonArtFolderId, tax)) n++
                }
                n
            }
            busyText = null
            reloadAfterLocalWrite()
            showToast("已将 $done 件转为非稿件")
        }
    }

    fun mergeSelectedArts(ids: List<String>, primaryId: String) {
        val dir = root ?: return
        scope.launch {
            busyText = "正在合并 ${ids.size} 件…"
            VaultWatcher.markLocalWrite()
            val res: MergeResult = ArtworkCommands.merge(dir, ids, primaryId, tax)
            busyText = null
            if (res.ok) {
                selectedIds = linkedSetOf(primaryId)
                anchorId = primaryId
                reloadAfterLocalWrite()
                showToast("已合并为 ${res.versions} 个版本（原槽已进回收站）")
            } else {
                showToast(res.error ?: "合并失败")
            }
        }
    }

    fun deleteArtSlots(ids: List<String>) {
        val dir = root ?: return
        if (ids.isEmpty()) return
        scope.launch {
            busyText = "正在移入回收站…"
            VaultWatcher.markLocalWrite()
            // 严守 AGENTS.md：删除类动作不进 OperationJournal，由回收站负责可逆性
            val res: DeleteResult = ArtworkCommands.delete(dir, ids)
            busyText = null
            reloadAfterLocalWrite()
            showToast(if (res.ok) "已将 ${res.moved} 件移入回收站" else (res.error ?: "部分删除失败"))
        }
    }

    fun saveVersions(artId: String, edits: List<VerEdit>, primaryIndex: Int, hasDeletion: Boolean) {
        val dir = root ?: return
        scope.launch {
            VaultWatcher.markLocalWrite()
            val ok = if (hasDeletion) {
                ArtworkCommands.setVersions(dir, artId, edits, primaryIndex, tax)
            } else {
                OperationJournal.run(dir, "ver", "调整版本") {
                    ArtworkCommands.setVersions(dir, artId, edits, primaryIndex, tax)
                }
            }
            reloadAfterLocalWrite()
            showToast(if (ok) "版本已更新" else "版本更新失败")
        }
    }

    fun splitVersionsOut(artId: String, verIds: List<String>) {
        val dir = root ?: return
        scope.launch {
            VaultWatcher.markLocalWrite()
            val newId = OperationJournal.run(dir, "ver", "拆分版本") {
                ArtworkCommands.splitVersions(dir, artId, verIds, tax)
            }
            reloadAfterLocalWrite()
            showToast(if (newId != null) "已拆出为新稿件" else "拆分失败（不能全选所有版本）")
        }
    }

    fun addLinksToArts(srcIds: List<String>, additions: List<ArtLink>, reverse: Boolean = false, reverseLabel: String? = null) {
        val dir = root ?: return
        scope.launch {
            VaultWatcher.markLocalWrite()
            val n = OperationJournal.run(dir, "link", "添加关联") {
                val c = ArtworkCommands.batchAddLinks(dir, srcIds, additions, tax)
                if (reverse && !reverseLabel.isNullOrBlank()) {
                    additions.forEach { link ->
                        val revLinks = srcIds.filter { it != link.targetId }.map { ArtLink(it, reverseLabel) }
                        if (revLinks.isNotEmpty()) ArtworkCommands.addLinks(dir, link.targetId, revLinks, tax)
                    }
                }
                c
            }
            reloadAfterLocalWrite()
            showToast("已建立关联 ($n 件)")
        }
    }

    fun removeLinkFromArt(artId: String, targetId: String) {
        val dir = root ?: return
        scope.launch {
            VaultWatcher.markLocalWrite()
            val ok = OperationJournal.run(dir, "link", "解除关联") {
                ArtworkCommands.removeLink(dir, artId, targetId, tax)
            }
            reloadAfterLocalWrite()
            if (ok) showToast("已解除关联")
        }
    }

    fun convertKind(art: Art, toNonArt: Boolean, folderId: String?) {
        val dir = root ?: return
        scope.launch {
            VaultWatcher.markLocalWrite()
            val ok = OperationJournal.run(dir, "kind", if (toNonArt) "转为非稿件" else "转为普通稿件") {
                if (toNonArt) {
                    val targetFolder = folderId ?: folders.defaultNonArtFolder()?.id ?: return@run false
                    ArtworkCommands.convertToNonArt(dir, art.id, targetFolder, tax)
                } else {
                    ArtworkCommands.convertToArtwork(dir, art.id, folderId, tax)
                }
            }
            reloadAfterLocalWrite()
            if (ok) showToast("已切换类型")
        }
    }

    fun undoLatest() {
        val dir = root ?: return
        scope.launch {
            VaultWatcher.markLocalWrite()
            val rec = OperationJournal.undoLatest(dir)
            if (rec != null) {
                reloadAfterLocalWrite(reloadEntities = true)
                showToast("已撤销：${rec.label}")
            } else {
                showToast("没有可撤销的操作")
            }
        }
    }

    fun redoLatest() {
        val dir = root ?: return
        scope.launch {
            VaultWatcher.markLocalWrite()
            val rec = OperationJournal.redoLatest(dir)
            if (rec != null) {
                reloadAfterLocalWrite(reloadEntities = true)
                showToast("已重做：${rec.label}")
            } else {
                showToast("没有可重做的操作")
            }
        }
    }

    fun importLocalFiles(
        files: List<File>,
        mode: DesktopImportMode,
        form: ImportForm,
        appendTargetId: String?,
        onDone: (ImportResult) -> Unit,
    ) {
        val dir = root ?: return
        if (files.isEmpty()) return
        scope.launch {
            busyText = "正在入库 ${files.size} 张图片…"
            VaultWatcher.markLocalWrite()
            val knownBlobs = arts.flatMapTo(HashSet()) { a -> a.versions.map { it.blob } }
            val result = withContext(Dispatchers.IO) {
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
                when (mode) {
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
            }
            busyText = null
            reloadAfterLocalWrite(reloadEntities = true)
            if (result.createdIds.isNotEmpty()) {
                selectedIds = result.createdIds.toCollection(LinkedHashSet())
                anchorId = result.createdIds.first()
            }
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
        scope.launch {
            VaultWatcher.markLocalWrite()
            val knownBlobs = arts.flatMapTo(HashSet()) { a -> a.versions.map { it.blob } }
            val result = withContext(Dispatchers.IO) {
                val seenShas = HashSet<String>(knownBlobs.size + summary.images.size)
                seenShas.addAll(knownBlobs)
                var doneCount = 0
                var skippedCount = 0
                var failedCount = 0
                var firstErr: String? = null
                val total = summary.images.size

                summary.images.forEachIndexed { idx, scanned ->
                    withContext(Dispatchers.Main) {
                        busyText = "正在批量扫描入库 (${idx + 1} / $total)：${scanned.file.name}"
                    }
                    runCatching {
                        val blob = DesktopImages.storeLocalFileToVault(dir, scanned.file)
                        if (!seenShas.add(blob.sha)) {
                            skippedCount++
                        } else {
                            val (kind, mappedFolderId) = resolveSubfolderMapping(
                                firstSubdir = scanned.firstSubdir,
                                mapSubfolder = opts.mapSubfolderToArchive,
                                fallbackFolderId = opts.fallbackFolderId,
                                folders = folders,
                            )
                            val inferredDate = inferDesktopFileReceivedAt(scanned.file)
                            val isArt = kind == ArtKind.Artwork
                            val form = ImportForm(
                                worldId = opts.worldId,
                                folderId = mappedFolderId,
                                roleIds = emptyList(),
                                title = if (opts.useFileNameAsTitle) scanned.file.nameWithoutExtension.trim() else "",
                                artist = if (isArt && !opts.selfMade) opts.artist.trim() else "",
                                selfMade = isArt && opts.selfMade,
                                platform = "",
                                note = "",
                                priceTotal = null,
                                receivedAt = inferredDate,
                                dateGuessed = true,
                                tags = opts.tags,
                                kind = kind,
                            )
                            val r = commitStoredAsSeparateArts(
                                root = dir,
                                stored = listOf(blob),
                                form = form,
                                artists = artists,
                                tags = tags,
                                knownBlobs = emptySet(),
                                tax = tax,
                            )
                            if (r.done > 0) doneCount += r.done
                            else {
                                failedCount++
                                if (firstErr == null) firstErr = r.firstError
                            }
                        }
                    }.onFailure { e ->
                        failedCount++
                        if (firstErr == null) firstErr = e.message ?: "读取失败"
                    }
                }
                FolderBatchResult(
                    done = doneCount,
                    skipped = skippedCount,
                    failed = failedCount,
                    firstError = firstErr,
                )
            }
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

    fun runEntityAction(label: String, block: suspend (File) -> Unit) {
        val dir = root ?: return
        scope.launch {
            busyText = label
            VaultWatcher.markLocalWrite()
            OperationJournal.run(dir, "entity", label) { block(dir) }
            busyText = null
            reloadAfterLocalWrite(reloadEntities = true)
        }
    }

    fun deleteWorld(id: String) = runEntityAction("删除世界观") { EntityCommands.deleteWorld(it, tax, id) }
    fun deleteRole(id: String) = runEntityAction("删除角色") { EntityCommands.deleteRole(it, tax, id) }
    fun deleteArtist(id: String) = runEntityAction("删除画师") { EntityCommands.deleteArtist(it, artists, id) }
    fun mergeArtist(fromId: String, toId: String) = runEntityAction("合并画师") { EntityCommands.mergeArtist(it, artists, fromId, toId) }
    fun deleteTag(id: String) = runEntityAction("删除标签") { EntityCommands.deleteTag(it, tags, id) }
    fun mergeTag(fromId: String, toId: String) = runEntityAction("合并标签") { EntityCommands.mergeTag(it, tags, fromId, toId) }
    fun deleteFolder(id: String) = runEntityAction("删除归档") { EntityCommands.deleteFolder(it, folders, id) }
}
