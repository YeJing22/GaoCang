package com.yejing.artvault

import android.content.Context
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class ExportDestination(val label: String) { Temporary("临时导出"), Archive("归档导出") }

internal data class ExportResult(
    val written: Int = 0, val skipped: Int = 0, val failed: Int = 0, val error: String? = null,
) {
    fun message(destination: ExportDestination): String {
        if (error != null && written + skipped == 0) return error
        val counts = "写入 $written · 跳过 $skipped · 失败 $failed"
        return "${destination.label} · $counts" + (error?.let { " · $it" } ?: "")
    }
}

internal fun readSavedArt(root: File, id: String): Art? = runCatching {
    parseArt(File(root, "meta/artworks/$id.json").readText())?.takeIf { it.id == id }
}.getOrNull()

// 点击导出时固定用户看到的范围。写入前只按稳定 ID 从磁盘重新取对象。
internal data class ExportSelection(val snapshot: Art, val ids: List<String>, val whole: Boolean = false) {
    fun resolve(fresh: Art?): List<Ver>? {
        if (fresh == null || fresh.id != snapshot.id || ids.isEmpty() || ids.any { it.isBlank() }) return null
        val wanted = ids.toSet()
        if (wanted.size != ids.size) return null
        val actual = fresh.versions.associateBy { it.id }
        if (actual.size != fresh.versions.size || (whole && actual.keys != wanted)) return null
        val original = snapshot.versions.associateBy { it.id }
        return ids.map { id ->
            val v = actual[id] ?: return null
            if (original[id]?.blob != v.blob) return null
            v
        }
    }
}

internal data class ExportPlan(val destination: ExportDestination, val selections: List<ExportSelection>) {
    val count get() = selections.sumOf { it.ids.size }

    suspend fun execute(
        ctx: Context, root: File?, lib: Library, tax: Taxonomy, folders: FolderBook, allArts: List<Art>,
        progress: ((Int, Int) -> Unit)? = null,
    ): ExportResult = withContext(Dispatchers.IO) {
        if (root == null) return@withContext ExportResult(error = "演示库不能导出")
        try {
            val targets = ArrayList<Pair<Art, Ver>>()
            val fresh = LinkedHashMap<String, Art>()
            val latestFolders = if (destination == ExportDestination.Archive) FolderBook.load(root, readOnly = true) else folders
            for (item in selections) {
                val art = readSavedArt(root, item.snapshot.id)
                val versions = item.resolve(art)
                if (art == null || versions == null || art.id in fresh) {
                    return@withContext ExportResult(error = "稿件或版本已变动，本次未导出，请刷新后重新选择")
                }
                if (destination == ExportDestination.Archive &&
                    Mirror.folderDirNameOf(art, latestFolders) != Mirror.folderDirNameOf(item.snapshot, folders)) {
                    return@withContext ExportResult(error = "归档目录已变动，请重新确认导出位置")
                }
                fresh[art.id] = art
                versions.forEach { targets += art to it }
            }
            if (targets.isEmpty()) return@withContext ExportResult(error = "没有可导出的版本")
            when (destination) {
                ExportDestination.Temporary -> {
                    val r = TempExport.exportTargets(ctx, lib, targets, tax, progress)
                    ExportResult(r.written, failed = r.failed, error = r.error)
                }
                ExportDestination.Archive -> {
                    // 一次生成所有文件名，保持同名编号、版本后缀及制品原稿关联。
                    val keys = targets.mapTo(hashSetOf()) { (art, ver) -> "${art.id}:${ver.id}" }
                    val r = Mirror.export(ctx, root, lib, fresh.values.toList(), tax, latestFolders,
                        fields = Mirror.fieldsOf(Prefs(ctx).mirrorNameFields), requiredKeys = keys,
                        allArts = allArts.map { fresh[it.id] ?: it }, onProgress = progress)
                    ExportResult(r.written, r.skipped, r.failed, r.error)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ExportResult(error = "导出失败 · ${e.message ?: "请检查目录权限"}")
        }
    }
}

internal class ExportOptions(
    val title: String,
    private val arts: List<Art>,
    private val folders: FolderBook,
    private val selectedIds: List<String>? = null,
    private val currentId: String? = null,
) {
    init { require(arts.size == 1 || (selectedIds == null && currentId == null)) }

    val archive = ExportPlan(ExportDestination.Archive, arts.map { a ->
        ExportSelection(a, selectedIds ?: a.versions.map { it.id }, whole = selectedIds == null)
    })
    val temporary = if (selectedIds != null) archive.copy(destination = ExportDestination.Temporary)
        else ExportPlan(ExportDestination.Temporary, arts.map { a ->
            ExportSelection(a, listOf(currentId ?: a.primary?.id.orEmpty()))
        })
    val allowAll = selectedIds == null && archive.count > temporary.count
    val primaryLabel = when {
        selectedIds != null -> "选中 ${selectedIds.size} 版"
        currentId != null -> {
            val name = arts.single().versions.find { it.id == currentId }?.label.orEmpty().ifBlank { "当前版" }
            "$name · 1 张"
        }
        else -> "每件主图 · ${temporary.count} 张"
    }
    val archiveLabel = if (selectedIds != null) "选中 ${archive.count} 版" else "整件共 ${archive.count} 版"
    val archivePath = arts.map { Mirror.folderDirNameOf(it, folders) }.distinct().let { dirs ->
        if (dirs.size == 1) "库内相册/${dirs.single()}" else "库内相册 · ${dirs.size} 个归档目录"
    }

    fun temporary(all: Boolean) = if (all && allowAll) archive.copy(destination = ExportDestination.Temporary) else temporary
}
