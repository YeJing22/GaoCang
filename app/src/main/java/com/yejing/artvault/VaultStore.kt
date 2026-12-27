package com.yejing.artvault

import android.content.Context
import android.os.Environment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File

data class Screen(
    val arts: List<Art>,
    val lib: Library,
    val demo: Boolean,
    val hasPerm: Boolean,
    val root: File?,
    val tax: Taxonomy,
    val artists: ArtistBook,
    val tags: TagBook,
    val folders: FolderBook,
    val recoveryBlocked: Boolean = false,
    val partial: Set<String> = emptySet(),
    /** 仅供应急备份。恢复失败时普通入口的 root 必须保持为空。 */
    val blockedRoot: File? = null,
    val stamp: VaultStamp? = null,
    val names: VaultNames = VaultNames(artists, tags),
) {
    internal val index = ArtworkIndex(arts)
    init { names.bind(arts, tax) }
}

/** 仅随稿件列表重建。反链保留来源 ID、原标签和原顺序，供详情与关联页共用。 */
internal class ArtworkIndex(val arts: List<Art>) {
    val byId = arts.associateBy { it.id }
    val references = referenceLinkStats(arts)
    val backlinks: Map<String, List<ResolvedLink>>
    val roleCounts: Map<String, Int>
    val taxonomy by lazy { TaxonomySummary(arts) }
    val review by lazy { ReviewIndex(arts) }

    init {
        val incoming = hashMapOf<String, MutableList<ResolvedLink>>()
        val counts = hashMapOf<String, Int>()
        for (art in arts) {
            if (art.counted) for (id in art.roleIds) counts[id] = (counts[id] ?: 0) + 1
            for (link in art.links) {
                incoming.getOrPut(link.targetId) { arrayListOf() }.add(ResolvedLink(art, link.label, outgoing = false))
            }
        }
        backlinks = incoming
        roleCounts = counts
    }
}

internal val LocalArtworkIndex = compositionLocalOf<ArtworkIndex?> { null }

@Composable
internal fun rememberArtworkIndex(arts: List<Art>): ArtworkIndex {
    val shared = LocalArtworkIndex.current
    return if (shared?.arts === arts) shared else remember(arts) { ArtworkIndex(arts) }
}

internal data class VaultRefresh(val screen: Screen, val changes: VaultDelta)

/** 只在没有已选目录时自动发现。暂时未挂载的指定库不能被另一个同名目录取代。 */
internal fun selectedVault(
    requested: String?,
    granted: Boolean,
    discover: () -> File? = { VaultLocator.autoFind() },
): File? = when {
    !granted -> null
    requested.isNullOrBlank() -> discover()
    else -> File(requested).takeIf(VaultLocator::isVault)
}

internal class VaultStore(private val ctx: Context, private val prefs: Prefs) {
    // Activity 创建时就开始读库。首轮 tick 接管同一个任务，交接后不再持有初始快照。
    private var initial: Deferred<VaultRefresh?>? = null

    fun start(scope: CoroutineScope) {
        initial = scope.async(Dispatchers.IO) { read(null, null) }
    }

    fun needsRefresh(current: Screen): Boolean {
        if (current.hasPerm != Environment.isExternalStorageManager()) return true
        val root = current.root ?: return current.demo &&
            selectedVault(prefs.vaultPath, current.hasPerm) != null
        if (prefs.vaultPath != root.absolutePath) return true
        val latest = vaultStamp(root) ?: return true
        return latest != current.stamp
    }

    /** 由 Root 的单一消费者按序调用。读取前捕获目标库，切库后不发布过期结果。 */
    suspend fun refresh(previous: Screen?, batch: BatchRefresh?): VaultRefresh? {
        val first = initial
        initial = null
        if (first != null) {
            val result = first.await()
            if (previous == null && batch == null && result != null &&
                result.screen.hasPerm == Environment.isExternalStorageManager() &&
                (result.screen.root == null || result.screen.root.absolutePath == prefs.vaultPath)) return result
        }
        return read(previous, batch)
    }

    private suspend fun read(previous: Screen?, batch: BatchRefresh?): VaultRefresh? = withContext(Dispatchers.IO) {
        val requested = prefs.vaultPath
        val perm = Environment.isExternalStorageManager()
        val root = selectedVault(requested, perm)
        val changes = VaultChanges.take(root)
        val result = when {
            root == null -> demo(perm)
            previous?.root == root && !changes.fullReload && changes.ids.isNotEmpty() && !OperationJournal.isBlocked(root) -> {
                val additional = batch?.takeIf { it.root == root }?.targets?.map { it.id }.orEmpty()
                patch(root, previous, changes.ids + additional)
            }
            else -> open(root, useCache = previous == null && changes.ids.isEmpty())
        }
        if (prefs.vaultPath != requested || Environment.isExternalStorageManager() != perm) return@withContext null
        if (result.root != null) prefs.vaultPath = result.root.absolutePath
        VaultRefresh(result, changes)
    }

    private suspend fun open(root: File, useCache: Boolean): Screen {
        val started = SystemClock.elapsedRealtime()
        val recovered = OperationJournal.recover(root)
        val lib = Library(ArtworkCommands.dir(root), File(root, "thumbs"), File(root, "blobs"), false)
        if (OperationJournal.isBlocked(root)) {
            return Screen(emptyList(), lib, false, true, null, Taxonomy(null),
                ArtistBook.load(null), TagBook.load(null), FolderBook.load(null), recoveryBlocked = true, blockedRoot = root)
        }
        runCatching { cleanStaleStagingParts(root) }
        val folders = FolderBook.load(root).also { runCatching { it.ensureSystem() } }
        val ready = SystemClock.elapsedRealtime()
        return coroutineScope {
            // 保持恢复与系统分类检查在前。稿件和实体从独立的目录读取，不再互相等待。
            val pending = async(Dispatchers.IO) {
                val result = LibraryCache.open(ctx.cacheDir, root, lib, useCache && recovered == 0)
                android.util.Log.d("GaoCangPerf", "artworks ms=${SystemClock.elapsedRealtime() - ready} reused=${result.reused}/${result.arts.size}")
                result
            }
            val metadata = entityStamp(root)
            val tax = Taxonomy(File(root, "meta/taxonomy.json")).load()
            val artists = ArtistBook.load(root)
            val tags = TagBook.load(root)
            val books = SystemClock.elapsedRealtime()
            val loaded = pending.await()
            val dataReady = SystemClock.elapsedRealtime()
            val screen = Screen(loaded.arts, lib, false, true, root, tax, artists, tags, folders,
                stamp = metadata?.withArtworks(loaded.marks), partial = loaded.partial)
            val indexed = SystemClock.elapsedRealtime()
            android.util.Log.d("GaoCangPerf", "open ready=${ready - started} books=${books - ready} index=${indexed - dataReady} total=${indexed - started}")
            screen
        }
    }

    private fun patch(root: File, prev: Screen, dirty: Set<String>): Screen {
        val stamp = vaultStamp(root)
        val old = prev.stamp
        val changed = dirty.toMutableSet()
        stamp?.artworks?.forEach { (id, mark) -> if (old?.artworks?.get(id) != mark) changed += id }
        val partial = (prev.partial - changed).toMutableSet()
        val arts = prev.lib.loadChanges(prev.arts, changed) { partial.add(it) }
        val sameArtists = stamp != null && stamp.artists == old?.artists
        val sameTables = stamp != null && stamp.tables == old?.tables
        val artists = if (sameArtists) prev.artists else ArtistBook.load(root)
        val tags = if (sameTables) prev.tags else TagBook.load(root)
        return prev.copy(
            arts = arts, stamp = stamp, partial = partial,
            tax = if (sameTables) prev.tax else Taxonomy(File(root, "meta/taxonomy.json")).load(),
            artists = artists, tags = tags,
            folders = if (sameTables) prev.folders else FolderBook.load(root),
            names = if (sameArtists && sameTables) prev.names else VaultNames(artists, tags),
        )
    }

    private suspend fun demo(perm: Boolean): Screen {
        val d = Demo.ensure(ctx)
        val lib = Library(File(d, "meta/artworks"), File(d, "thumbs"), null, demo = true)
        return Screen(lib.load(), lib, true, perm, null, Taxonomy(File(d, "meta/taxonomy.json")).load(),
            ArtistBook.load(d, readOnly = true), TagBook.load(d, readOnly = true), FolderBook.load(d, readOnly = true))
    }
}
