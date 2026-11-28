package com.yejing.artvault.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yejing.artvault.Art
import com.yejing.artvault.ArtKind
import com.yejing.artvault.ArtLink
import com.yejing.artvault.ArtistBook
import com.yejing.artvault.ArtworkCommands
import com.yejing.artvault.AssignPatch
import com.yejing.artvault.DeleteResult
import com.yejing.artvault.EntityCommands
import com.yejing.artvault.Filter
import com.yejing.artvault.FolderBook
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
import com.yejing.artvault.commitStoredAppendedVersions
import com.yejing.artvault.commitStoredAsSeparateArts
import com.yejing.artvault.commitStoredAsSingleArtVersions
import com.yejing.artvault.parseArt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class DesktopNav(val label: String, val icon: DI) {
    Gallery("全部稿件", DI.Grid),
    ToClean("待整理", DI.Layers),
    Starred("星标收藏", DI.Star),
    Worlds("世界观与角色", DI.Person),
    RoleGraph("角色关系图", DI.Graph),
    Artists("画师档案", DI.Tag),
    Tags("标签管理", DI.Tag),
    Folders("归档文件夹", DI.Folder),
    Stats("账本统计", DI.Stats),
    Similar("相似图查重", DI.Similar),
    Doctor("一致性体检", DI.Doctor),
    Trash("回收站", DI.Trash),
    History("操作历史", DI.History),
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
    var inspectorOpen by mutableStateOf(prefs.inspectorOpen)

    var selectedIds by mutableStateOf<Set<String>>(emptySet())
    var anchorId by mutableStateOf<String?>(null)
    var lightboxArtId by mutableStateOf<String?>(null)
    var lightboxVersionIdx by mutableIntStateOf(0)

    var pendingImportFiles by mutableStateOf<List<File>?>(null)
    var showVersionManagerFor by mutableStateOf<String?>(null)
    var showMergeDialog by mutableStateOf(false)
    var showLinkDialogFor by mutableStateOf<List<String>?>(null)
    var showDeleteConfirmFor by mutableStateOf<List<String>?>(null)

    var busyText by mutableStateOf<String?>(null)
    var toastText by mutableStateOf<String?>(null)
    var syncNotice by mutableStateOf<String?>(null)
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
                    filter.copy(gaps = com.yejing.artvault.Gap.entries.toSet(), kind = KindFilter.Artwork)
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
        val c = cols.coerceIn(3, 8)
        gridColumns = c
        prefs.gridColumns = c
    }

    fun toggleInspector() {
        inspectorOpen = !inspectorOpen
        prefs.inspectorOpen = inspectorOpen
    }

    fun selectTheme(preset: DesktopThemePreset) {
        DesktopThemeState.preset = preset
        prefs.themePreset = preset.id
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
                    map.values.sortedWith(compareByDescending { it.receivedAt ?: "" })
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

    // ── 选择逻辑（支持单击、Ctrl 多选、Shift 连选、全选） ──

    fun clickArt(artId: String, ctrl: Boolean, shift: Boolean, visibleList: List<Art>) {
        when {
            shift && anchorId != null -> {
                val i1 = visibleList.indexOfFirst { it.id == anchorId }
                val i2 = visibleList.indexOfFirst { it.id == artId }
                if (i1 >= 0 && i2 >= 0) {
                    val range = visibleList.subList(minOf(i1, i2), maxOf(i1, i2) + 1).map { it.id }
                    selectedIds = if (ctrl) selectedIds + range else range.toCollection(LinkedHashSet())
                } else {
                    selectedIds = setOf(artId)
                    anchorId = artId
                }
            }
            ctrl -> {
                selectedIds = if (artId in selectedIds) selectedIds - artId else selectedIds + artId
                anchorId = artId
            }
            else -> {
                selectedIds = setOf(artId)
                anchorId = artId
            }
        }
    }

    fun selectAllVisible() {
        selectedIds = filteredArts.mapTo(LinkedHashSet()) { it.id }
    }

    fun clearSelection() {
        selectedIds = emptySet()
        anchorId = null
    }

    fun openLightbox(artId: String, versionIdx: Int = 0) {
        lightboxArtId = artId
        lightboxVersionIdx = versionIdx
        selectedIds = setOf(artId)
        anchorId = artId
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
            selectedIds = setOf(target.id)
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

    fun editArt(artId: String, form: ImportForm, label: String = "编辑稿件") {
        val dir = root ?: return
        scope.launch {
            VaultWatcher.markLocalWrite()
            val ok = OperationJournal.run(dir, "art", label) {
                ArtworkCommands.edit(dir, artId, form, artists, tags, tax)
            }
            if (ok) {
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
            val count = OperationJournal.run(dir, "batch", "批量赋值 ${ids.size} 件") {
                ArtworkCommands.assign(dir, ids, patch, artists, tags, tax)
            }
            busyText = null
            reloadAfterLocalWrite(reloadEntities = true)
            showToast("已更新 $count 件稿件")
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
                selectedIds = setOf(primaryId)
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
                // 含删版本时不进操作历史（与回收站不冲突）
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

    fun addLinksToArts(srcIds: List<String>, additions: List<ArtLink>) {
        val dir = root ?: return
        scope.launch {
            VaultWatcher.markLocalWrite()
            val n = OperationJournal.run(dir, "link", "添加关联") {
                ArtworkCommands.batchAddLinks(dir, srcIds, additions, tax)
            }
            reloadAfterLocalWrite()
            showToast("已关联 $n 件")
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
                selectedIds = result.createdIds.toSet()
                anchorId = result.createdIds.first()
            }
            onDone(result)
        }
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
