package com.yejing.artvault

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.time.Instant
import java.time.ZoneId

/**
 * 隔离区单张图片的溯源线索（存于 `blobs/.trash/.ledger.json`，清空隔离区时自动清理）。
 */
data class QuarantineHint(
    val sha: String,
    val reason: String,
    val artId: String? = null,
    val artTitle: String? = null,
    val versionLabel: String? = null,
    val w: Int = 0,
    val h: Int = 0,
    val hasAlpha: Boolean = false,
    val isolatedAt: Long = 0L,
)

/**
 * 隔离区中的一张可预览、可搬回、可单删的图片条目。
 */
data class QuarantineItem(
    val sha: String,
    val ext: String,
    val blobFile: File,
    val thumbFile: File?,
    val bytes: Long,
    val modifiedAt: Long,
    val hint: QuarantineHint?,
    /** 若原槽位仍在库里，给出当前标题（搬回时可弹窗选「挂回原槽位 / 另建新稿」） */
    val originalArtTitleNow: String?,
)

/**
 * 孤儿图片扫描报告。
 * - `orphan*`：`blobs/`、`thumbs/` 里不再被任何在库稿件或回收站条目引用的文件
 * - `isolated*`：已移入 `blobs/.trash/`、`thumbs/.trash/` 的待彻底删除文件
 */
data class PurgeReport(
    val orphanBlobs: List<File>,
    val orphanBytes: Long,
    val orphanThumbs: List<File>,
    val orphanThumbBytes: Long,
    val isolatedBlobs: List<File>,
    val isolatedBytes: Long,
    val isolatedThumbs: List<File>,
    val isolatedThumbBytes: Long,
    val referencedCount: Int,
    val incomplete: Boolean = false,
) {
    val orphanTotalCount: Int get() = orphanBlobs.size + orphanThumbs.size
    val isolatedTotalCount: Int get() = isolatedBlobs.size + isolatedThumbs.size
}

data class PurgeActionResult(
    val succeeded: Int,
    val failed: Int,
)

/**
 * 孤儿图片两步清理 + 隔离区溯源与搬回：
 * 1. [isolate]：仅使用 `Files.move` 原子移入 `blobs/.trash/` 与 `thumbs/.trash/`，并写入/关联溯源账本
 * 2. [listQuarantine] / [restoreAsNewArt] / [restoreToOriginalArt] / [deleteItem]：App 内可视化管理隔离区
 * 3. [emptyTrash]：仅删除两个 `.trash/` 目录下的文件，绝不直接对 `blobs/` 或 `thumbs/` 执行 `delete()`
 */
object Purge {

    private const val TRASH_DIR = ".trash"
    private const val STAGING_DIR = ".staging"
    private const val NOMEDIA = ".nomedia"
    private const val LEDGER_NAME = ".ledger.json"

    private fun ledgerFile(root: File): File = File(root, "blobs/$TRASH_DIR/$LEDGER_NAME")

    /** 读取隔离区溯源账本（按 sha 索引）。文件不存在或损坏时安全返回空表。 */
    internal fun readLedger(root: File): MutableMap<String, QuarantineHint> {
        val out = LinkedHashMap<String, QuarantineHint>()
        val f = ledgerFile(root)
        if (!f.isFile) return out
        val arr = runCatching { JSONObject(f.readText()).optJSONArray("items") }.getOrNull() ?: return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val sha = o.strOrNull("sha") ?: continue
            out[sha] = QuarantineHint(
                sha = sha,
                reason = o.strOrNull("reason") ?: "未被引用的图片",
                artId = o.strOrNull("art_id"),
                artTitle = o.strOrNull("art_title"),
                versionLabel = o.strOrNull("version_label"),
                w = o.optInt("w", 0),
                h = o.optInt("h", 0),
                hasAlpha = o.optBoolean("has_alpha", false),
                isolatedAt = o.optLong("isolated_at", 0L),
            )
        }
        return out
    }

    private fun writeLedger(root: File, map: Map<String, QuarantineHint>) {
        val f = ledgerFile(root)
        if (map.isEmpty()) {
            runCatching { if (f.exists()) f.delete() }
            return
        }
        f.parentFile?.mkdirs()
        val arr = JSONArray()
        map.values.forEach { h ->
            arr.put(
                JSONObject().apply {
                    put("sha", h.sha)
                    put("reason", h.reason)
                    if (!h.artId.isNullOrBlank()) put("art_id", h.artId)
                    if (!h.artTitle.isNullOrBlank()) put("art_title", h.artTitle)
                    if (!h.versionLabel.isNullOrBlank()) put("version_label", h.versionLabel)
                    if (h.w > 0) put("w", h.w)
                    if (h.h > 0) put("h", h.h)
                    if (h.hasAlpha) put("has_alpha", true)
                    if (h.isolatedAt > 0L) put("isolated_at", h.isolatedAt)
                },
            )
        }
        val rootObj = JSONObject().put("version", 1).put("items", arr)
        runCatching { writeJsonAtomic(f, rootObj) }
    }

    /** 记录即将失去引用的图片线索（例如清空回收站 / 永久删除回收站条目时调用）。 */
    fun recordHints(root: File, hints: List<QuarantineHint>) {
        if (hints.isEmpty()) return
        val map = readLedger(root)
        hints.forEach { h ->
            if (h.sha.isNotBlank()) map[h.sha] = h
        }
        writeLedger(root, map)
    }

    /** 列出隔离区中所有原图条目，关联缩略图、溯源线索与原槽位当前存活状态。 */
    suspend fun listQuarantine(root: File): List<QuarantineItem> = withContext(Dispatchers.IO) {
        val blobsTrash = File(root, "blobs/$TRASH_DIR")
        val thumbsTrash = File(root, "thumbs/$TRASH_DIR")
        val liveDir = File(root, "meta/artworks")
        val ledger = readLedger(root)
        val isolated = ArrayList<File>()
        collectFiles(blobsTrash, isolated)

        isolated.map { f ->
            val sha = f.name.substringBeforeLast('.')
            val ext = f.extension.lowercase().ifBlank { "png" }
            val thumb = File(thumbsTrash, "$sha.w640.webp").takeIf { it.isFile }
                ?: File(root, "thumbs/$sha.w640.webp").takeIf { it.isFile }
            val hint = ledger[sha]
            val liveTitle = hint?.artId?.let { aid ->
                val af = File(liveDir, "$aid.json")
                if (af.isFile) {
                    runCatching { JSONObject(af.readText()).strOrNull("title") ?: "未命名" }.getOrNull()
                } else null
            }
            QuarantineItem(
                sha = sha,
                ext = ext,
                blobFile = f,
                thumbFile = thumb,
                bytes = f.length(),
                modifiedAt = hint?.isolatedAt?.takeIf { it > 0L } ?: f.lastModified(),
                hint = hint,
                originalArtTitleNow = liveTitle,
            )
        }.sortedByDescending { it.modifiedAt }
    }

    /** 先核对两对文件。同步留下的空文件也算重名，不能据此丢掉隔离区中的唯一完整副本。 */
    private fun moveBackToStorage(root: File, item: QuarantineItem): Boolean = synchronized(ArtworkCommands.mutationLock) {
        runCatching {
            check(!OperationJournal.recoveryPending(root) && item.sha.validRecordId && item.ext.validRecordId)
            val bucket = item.sha.take(2)
            val blobs = File(root, "blobs").safeDirectory()
            val bin = File(blobs, TRASH_DIR).safeDirectory()
            val source = item.blobFile
            check(source.nameWithoutExtension == item.sha && source.extension.equals(item.ext, ignoreCase = true))
            check(source.canonicalFile.toPath().startsWith(bin.canonicalFile.toPath()))
            val dst = File(blobs.createChildDirectory(bucket), "${item.sha}.${item.ext}")
            val pairs = mutableListOf(source to dst)
            val thumb = File(root, "thumbs/$TRASH_DIR/${item.sha}.w640.webp")
            if (!Files.notExists(thumb.toPath(), NOFOLLOW_LINKS)) {
                val thumbs = File(root, "thumbs").safeDirectory()
                File(thumbs, TRASH_DIR).safeDirectory()
                pairs += thumb to File(thumbs, thumb.name)
            }
            fun identical(from: File, to: File): Boolean {
                if (!Files.isRegularFile(to.toPath(), NOFOLLOW_LINKS) || from.length() != to.length()) return false
                val hash = fileDigest(from)
                return hash == fileDigest(to) && (from != source || hash == item.sha)
            }
            for ((from, to) in pairs) {
                check(Files.isRegularFile(from.toPath(), NOFOLLOW_LINKS))
                check(Files.notExists(to.toPath(), NOFOLLOW_LINKS) || identical(from, to)) { "隔离区与正式文件内容不一致" }
            }
            for ((from, to) in pairs) {
                if (Files.notExists(to.toPath(), NOFOLLOW_LINKS)) Files.move(from.toPath(), to.toPath())
                else check(identical(from, to) && from.delete())
            }
            true
        }.onFailure { VaultLog.failure("核对隔离区文件", it) }.getOrDefault(false)
    }

    /**
     * 搬回稿库（方式 A：另建为新稿件）。
     * 原图与缩略图移回正式目录后，经唯一入口 `ArtworkCommands.commit()` 落盘。
     * 返回新建稿件的 ULID；失败返回 null。
     */
    suspend fun restoreAsNewArt(
        root: File,
        item: QuarantineItem,
        tax: Taxonomy? = null,
    ): String? = withContext(Dispatchers.IO) {
        if (!moveBackToStorage(root, item)) return@withContext null
        val id = newId()
        val now = Instant.now().toString()
        val guessedDate = runCatching {
            Instant.ofEpochMilli(item.modifiedAt).atZone(ZoneId.systemDefault()).toLocalDate().toString()
        }.getOrElse { Dates.now().substring(0, 10) }
        val ver = JSONObject().apply {
            put("id", newId())
            put("blob", item.sha)
            put("label", item.hint?.versionLabel.orEmpty())
            put("ext", item.ext)
            put("w", item.hint?.w ?: 0)
            put("h", item.hint?.h ?: 0)
            put("has_alpha", item.hint?.hasAlpha ?: false)
            put("is_primary", true)
        }
        val o = JSONObject().apply {
            put("id", id)
            put("title", item.hint?.artTitle.orEmpty())
            put("received_at", guessedDate)
            put("received_at_guessed", true)
            put("created_at", now)
            put("updated_at", now)
            put("versions", JSONArray().put(ver))
        }
        if (!ArtworkCommands.commit(root, id, o, tax, bumpRev = false, createOnly = true)) return@withContext null
        val map = readLedger(root)
        if (map.remove(item.sha) != null) writeLedger(root, map)
        pruneEmptySubdirs(File(root, "blobs/$TRASH_DIR"))
        id
    }

    /**
     * 搬回稿库（方式 B：挂回原槽位作为新版本）。
     * 仅当 `item.hint?.artId` 对应的槽位仍在库里时有效；若该槽已包含相同 blob 则直接跳过重复追加。
     */
    suspend fun restoreToOriginalArt(
        root: File,
        item: QuarantineItem,
        tax: Taxonomy? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val artId = item.hint?.artId?.takeIf { it.isNotBlank() } ?: return@withContext false
        val artFile = File(root, "meta/artworks/$artId.json")
        if (!artFile.isFile) return@withContext false
        if (!moveBackToStorage(root, item)) return@withContext false

        val o = runCatching { JSONObject(artFile.readText()) }.getOrNull() ?: return@withContext false
        val vs = o.optJSONArray("versions") ?: JSONArray()
        val alreadyHasBlob = (0 until vs.length()).any { vs.optJSONObject(it)?.optString("blob") == item.sha }
        if (!alreadyHasBlob) {
            val ver = JSONObject().apply {
                put("id", newId())
                put("blob", item.sha)
                put("label", item.hint.versionLabel.orEmpty())
                put("ext", item.ext)
                put("w", item.hint.w)
                put("h", item.hint.h)
                put("has_alpha", item.hint.hasAlpha)
                put("is_primary", false)
            }
            vs.put(ver)
            o.put("versions", vs)
            if (!ArtworkCommands.commit(root, artId, o, tax)) return@withContext false
        }
        val map = readLedger(root)
        if (map.remove(item.sha) != null) writeLedger(root, map)
        pruneEmptySubdirs(File(root, "blobs/$TRASH_DIR"))
        true
    }

    /** 彻底删除隔离区里的单张图片（含对应缩略图与账本线索）。 */
    suspend fun deleteItem(root: File, item: QuarantineItem): Boolean = withContext(Dispatchers.IO) {
        synchronized(ArtworkCommands.mutationLock) {
            val protected = protectedBlobs(root) ?: return@synchronized false
            if (item.sha in protected || item.blobFile.nameWithoutExtension != item.sha) return@synchronized false
            deleteUnreferenced(root, item)
        }
    }

    private fun deleteUnreferenced(root: File, item: QuarantineItem): Boolean {
        val blobsTrash = File(root, "blobs/$TRASH_DIR").canonicalFile
        val thumbsTrash = File(root, "thumbs/$TRASH_DIR").canonicalFile
        val blobCanon = runCatching { item.blobFile.canonicalFile }.getOrNull()
        val insideBlobTrash = blobCanon != null && blobCanon.path.startsWith(blobsTrash.path + File.separator)
        if (!insideBlobTrash) return false
        val ok = !item.blobFile.exists() || item.blobFile.delete()
        val tFile = File(thumbsTrash, "${item.sha}.w640.webp")
        val tCanon = runCatching { tFile.canonicalFile }.getOrNull()
        if (tCanon != null && tCanon.path.startsWith(thumbsTrash.path + File.separator) && tFile.exists()) {
            tFile.delete()
        }
        if (ok) {
            val map = readLedger(root)
            if (map.remove(item.sha) != null) writeLedger(root, map)
            pruneEmptySubdirs(blobsTrash)
            pruneEmptySubdirs(thumbsTrash)
        }
        return ok
    }

    /**
     * 从磁盘重读在库稿件与回收站条目（不信任内存快照），计算孤儿原图/缩略图与隔离区文件。
     *
     * 引用集合必须包含：
     * 1. 严格核验磁盘稿件和每个版本的原图引用
     * 2. 回收站整槽（`TrashEntry.Slot`）的每个版本 `v.blob`
     * 3. 回收站单版本（`TrashEntry.Version`）的 `v.ver.blob`
     * 隔离区文件不参与引用集合。
     */
    suspend fun scan(root: File, lib: Library): PurgeReport = withContext(Dispatchers.IO) {
        val referenced = protectedBlobs(root) ?: return@withContext PurgeReport(
            emptyList(), 0, emptyList(), 0, emptyList(), 0, emptyList(), 0, 0, incomplete = true,
        )

        val orphanBlobs = ArrayList<File>()
        var orphanBytes = 0L
        val blobsDir = File(root, "blobs")
        if (blobsDir.isDirectory) {
            blobsDir.listFiles()?.forEach { child ->
                val name = child.name
                if (name == STAGING_DIR || name == TRASH_DIR || name == NOMEDIA) return@forEach
                if (child.isDirectory) {
                    child.listFiles()?.forEach { f ->
                        if (f.isFile && f.name != NOMEDIA && !f.name.startsWith(".")) {
                            val sha = f.name.substringBeforeLast('.')
                            if (sha !in referenced) {
                                orphanBlobs += f
                                orphanBytes += f.length()
                            }
                        }
                    }
                } else if (child.isFile && !child.name.startsWith(".")) {
                    val sha = child.name.substringBeforeLast('.')
                    if (sha !in referenced) {
                        orphanBlobs += child
                        orphanBytes += child.length()
                    }
                }
            }
        }

        val orphanThumbs = ArrayList<File>()
        var orphanThumbBytes = 0L
        val thumbsDir = File(root, "thumbs")
        if (thumbsDir.isDirectory) {
            thumbsDir.listFiles()?.forEach { f ->
                if (f.isFile && f.name != NOMEDIA && !f.name.startsWith(".")) {
                    val sha = f.name.substringBefore(".w640.")
                    if (sha !in referenced) {
                        orphanThumbs += f
                        orphanThumbBytes += f.length()
                    }
                }
            }
        }

        val isolatedBlobs = ArrayList<File>()
        var isolatedBytes = 0L
        collectFiles(File(blobsDir, TRASH_DIR), isolatedBlobs)
        isolatedBlobs.forEach { isolatedBytes += it.length() }

        val isolatedThumbs = ArrayList<File>()
        var isolatedThumbBytes = 0L
        collectFiles(File(thumbsDir, TRASH_DIR), isolatedThumbs)
        isolatedThumbs.forEach { isolatedThumbBytes += it.length() }

        PurgeReport(
            orphanBlobs = orphanBlobs,
            orphanBytes = orphanBytes,
            orphanThumbs = orphanThumbs,
            orphanThumbBytes = orphanThumbBytes,
            isolatedBlobs = isolatedBlobs,
            isolatedBytes = isolatedBytes,
            isolatedThumbs = isolatedThumbs,
            isolatedThumbBytes = isolatedThumbBytes,
            referencedCount = referenced.size,
        )
    }

    private fun collectFiles(dir: File, out: MutableList<File>) {
        if (!dir.isDirectory) return
        dir.listFiles()?.forEach { f ->
            if (f.isDirectory) collectFiles(f, out)
            else if (f.isFile && !f.name.startsWith(".")) out += f
        }
    }

    /**
     * 将孤儿原图/缩略图原子移动到 `blobs/.trash/<sha前2位>/` 与 `thumbs/.trash/`，并更新溯源账本。
     */
    suspend fun isolate(
        root: File,
        report: PurgeReport,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): PurgeActionResult = withContext(Dispatchers.IO) {
        synchronized(ArtworkCommands.mutationLock) {
            val protected = protectedBlobs(root) ?: return@synchronized PurgeActionResult(0, report.orphanTotalCount)
            if (report.orphanBlobs.any { it.nameWithoutExtension in protected } ||
                report.orphanThumbs.any { it.name.substringBefore(".w640.") in protected }) {
                return@synchronized PurgeActionResult(0, report.orphanTotalCount)
            }
            isolateVerified(root, report, onProgress)
        }
    }

    private fun isolateVerified(root: File, report: PurgeReport, onProgress: (Int, Int) -> Unit): PurgeActionResult {
        val blobsTrash = File(root, "blobs/$TRASH_DIR")
        val thumbsTrash = File(root, "thumbs/$TRASH_DIR")
        val total = report.orphanTotalCount
        val nowMs = System.currentTimeMillis()
        val ledger = readLedger(root)
        var ledgerDirty = false
        var done = 0
        var ok = 0
        var failed = 0

        report.orphanBlobs.forEach { f ->
            val bucket = f.parentFile?.name?.takeIf { it != "blobs" && it.isNotBlank() }
            val dstDir = if (bucket != null) File(blobsTrash, bucket) else blobsTrash
            val dst = File(dstDir, f.name)
            val moved = if (dst.exists()) {
                true
            } else {
                dstDir.mkdirs()
                runCatching {
                    java.nio.file.Files.move(f.toPath(), dst.toPath())
                    true
                }.getOrDefault(false)
            }
            if (moved) {
                ok++
                val sha = f.name.substringBeforeLast('.')
                val existing = ledger[sha]
                ledger[sha] = existing?.copy(isolatedAt = nowMs)
                    ?: QuarantineHint(sha = sha, reason = "未被引用的图片", isolatedAt = nowMs)
                ledgerDirty = true
            } else {
                failed++
            }
            done++
            onProgress(done, total)
        }

        report.orphanThumbs.forEach { f ->
            val dst = File(thumbsTrash, f.name)
            val moved = if (dst.exists()) {
                true
            } else {
                thumbsTrash.mkdirs()
                runCatching {
                    java.nio.file.Files.move(f.toPath(), dst.toPath())
                    true
                }.getOrDefault(false)
            }
            if (moved) ok++ else failed++
            done++
            onProgress(done, total)
        }

        if (ledgerDirty) writeLedger(root, ledger)

        return PurgeActionResult(succeeded = ok, failed = failed)
    }

    /**
     * 彻底删除隔离区里的文件。
     * 红线：只允许删除路径严格位于 `blobs/.trash/` 或 `thumbs/.trash/` 内的文件。
     */
    suspend fun emptyTrash(
        root: File,
        report: PurgeReport,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): PurgeActionResult = withContext(Dispatchers.IO) {
        synchronized(ArtworkCommands.mutationLock) {
            val protected = protectedBlobs(root) ?: return@synchronized PurgeActionResult(0, report.isolatedTotalCount)
            emptyVerified(root, report, protected, onProgress)
        }
    }

    private fun emptyVerified(
        root: File, report: PurgeReport, protected: Set<String>, onProgress: (Int, Int) -> Unit,
    ): PurgeActionResult {
        val blobsTrash = File(root, "blobs/$TRASH_DIR").canonicalFile
        val thumbsTrash = File(root, "thumbs/$TRASH_DIR").canonicalFile
        val targets = report.isolatedBlobs + report.isolatedThumbs
        val total = targets.size
        var done = 0
        var ok = 0
        var failed = 0

        targets.forEach { f ->
            val canonical = runCatching { f.canonicalFile }.getOrNull()
            val insideTrash = canonical != null && (
                canonical.path.startsWith(blobsTrash.path + File.separator) ||
                    canonical.path.startsWith(thumbsTrash.path + File.separator)
                )
            val sha = f.name.substringBefore(".w640.").substringBeforeLast('.')
            val deleted = insideTrash && sha !in protected && (!f.exists() || f.delete())
            if (deleted) ok++ else failed++
            done++
            onProgress(done, total)
        }

        // 清空后同步清理账本中已不存在的隔离文件线索
        val remainingBlobs = ArrayList<File>()
        collectFiles(blobsTrash, remainingBlobs)
        val remainingShas = remainingBlobs.mapTo(HashSet()) { it.name.substringBeforeLast('.') }
        val ledger = readLedger(root)
        val pruned = ledger.filterKeys { it in remainingShas }
        writeLedger(root, pruned)

        pruneEmptySubdirs(blobsTrash)
        pruneEmptySubdirs(thumbsTrash)

        return PurgeActionResult(succeeded = ok, failed = failed)
    }

    /** 清理 `.trash/` 下删空的两级子目录，保留 `.trash/` 自身。 */
    private fun pruneEmptySubdirs(trashRoot: File) {
        if (!trashRoot.isDirectory) return
        trashRoot.listFiles()?.forEach { child ->
            if (child.isDirectory) {
                pruneEmptySubdirs(child)
                if (child.listFiles().isNullOrEmpty()) child.delete()
            }
        }
    }
}
