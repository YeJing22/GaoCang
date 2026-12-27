package com.yejing.artvault

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant

/** 回收站里的一条：可能解析得出 [Art]，也可能是个坏文件（那时只有文件名可用） */
data class TrashedArt(
    /** 恢复时要用的文件名主干：能解析就用 JSON 里的 id，否则退回文件名 */
    val id: String,
    val art: Art?,
    val file: File,
    /** 删除时间（文件 mtime），展示成「3 天前」 */
    val deletedAt: Long,
    /** true = 这条不是用户删的，是合并时被并掉的槽：内容已经全在合并目标里 */
    val viaMerge: Boolean = false,
    /** 合并目标的稿件 id（仅 viaMerge 时有） */
    val mergedInto: String? = null,
    /** 合并目标的标题（列表时顺手解析；目标已不在库里则为 null） */
    val mergedIntoTitle: String? = null,
    internal val snapshot: String? = null,
)

/** 回收站里的一个被删版本：从某个槽的版本数组里摘掉的那一条 */
data class TrashedVersion(
    val artId: String,
    /** 删除那一刻槽的标题（快照，槽可能后来改了名甚至被删） */
    val artTitle: String,
    val ver: Ver,
    /** 原始版本对象原样保存，恢复时直接塞回版本数组 */
    val versionJson: JSONObject,
    val file: File,
    val deletedAt: Long,
    /** 所属槽现在还在不在库里（不在就恢复不了） */
    val artExists: Boolean,
    /** 所属槽现在的标题（列表时顺手解析） */
    val artTitleNow: String?,
    internal val snapshot: String? = null,
)

/** 回收站条目：整槽的、或槽里单个版本的 */
sealed interface TrashEntry {
    val file: File
    val deletedAt: Long

    data class Slot(val t: TrashedArt) : TrashEntry {
        override val file: File get() = t.file
        override val deletedAt: Long get() = t.deletedAt
    }

    data class Version(val v: TrashedVersion) : TrashEntry {
        override val file: File get() = v.file
        override val deletedAt: Long get() = v.deletedAt
    }
}

@ConsistentCopyVisibility
data class RestorePlan internal constructor(
    val entry: TrashedArt,
    val missing: List<String>,
    internal val cleaned: String,
)

enum class RestoreResult(val message: String) {
    Restored("已恢复"),
    Retained("已恢复，回收记录未能移除，请重新核对"),
    Changed("记录已变化或无法核验，请刷新后重试"),
}

/** 回收站永久删除并释放无引用原图的结果 */
data class TrashPurgeResult(
    val removedRecords: Int,
    val freedBlobs: Int,
    val freedBytes: Long,
    val keptSharedBlobs: Int,
    val incomplete: Boolean = false,
)

/** 即将永久删除的回收站条目的空间预估与共用原图来源 */
data class TrashReclaimPreview(
    val freedBlobs: Int,
    val freedBytes: Long,
    /** 仍被在库稿件共用的原图：(artId, artTitle) 去重列表 */
    val sharedLiveArts: List<Pair<String, String>>,
    val incomplete: Boolean = false,
    internal val affectedIds: Set<String> = emptySet(),
    internal val reclaimable: Set<String> = emptySet(),
) {
    val affectedSteps get() = affectedIds.size
}

/**
 * 回收站：`meta/artworks/.trash/`（整槽）+ `.trash/versions/`（槽里被删的单个版本）
 *
 * 收录两类东西：
 * - **删除**：整槽 JSON 移进来；删单个版本时把那一条版本对象存进 `versions/`
 * - 旧版及桌面端合并来源，手机端单独访问，永远不参与普通清空。
 *
 * 日常删除/合并永远不动 `blobs/`；仅当用户在回收站内显式执行「彻底删除 / 清空」时，
 * 才会在全库（所有在库稿件 + 剩余回收站条目）引用核验通过后，自动释放 0 引用的原图与缩略图。
 */
class Trash(private val root: File) {

    private val trashDir: File get() = File(root, "meta/artworks/.trash")
    private val versionsDir: File get() = File(trashDir, "versions")
    private val liveDir: File get() = File(root, "meta/artworks")

    /** 完整读取供桌面兼容。手机回收站用 [deleted]，历史页用 [mergeSources]。 */
    fun list(): List<TrashEntry> {
        ArtworkCommands.recoverVersionTrash(root)
        val slots = (trashDir.listFiles { f -> f.isFile && f.extension == "json" && !f.isSyncConflict } ?: emptyArray())
            .map { f ->
                val text = runCatching { f.readText() }.getOrNull()
                val art = text?.let { runCatching { parseArt(it) }.getOrNull() }
                val raw = text?.let { runCatching { JSONObject(it) }.getOrNull() }
                val mergedInto = raw?.strOrNull("merged_into")
                val viaMerge = raw?.strOrNull("deleted_via") == "merge" || mergedInto != null
                val mergedIntoTitle = mergedInto?.let { id ->
                    runCatching {
                        val o = JSONObject(File(liveDir, "$id.json").readText())
                        o.strOrNull("title") ?: "未命名"
                    }.getOrNull()
                }
                TrashedArt(
                    id = art?.id?.takeIf { it.isNotBlank() } ?: f.nameWithoutExtension,
                    art = art,
                    file = f,
                    deletedAt = f.lastModified(),
                    viaMerge = viaMerge,
                    mergedInto = mergedInto,
                    mergedIntoTitle = mergedIntoTitle,
                    snapshot = text,
                )
            }
            .map { TrashEntry.Slot(it) }

        val versions = (versionsDir.listFiles { f -> f.isFile && f.extension == "json" && !f.isSyncConflict } ?: emptyArray())
            .mapNotNull { f ->
                runCatching {
                    val text = f.readText()
                    val o = JSONObject(text)
                    if (o.optString("type") != "version") return@runCatching null
                    val v = o.optJSONObject("version") ?: return@runCatching null
                    val artId = o.strOrNull("art_id") ?: return@runCatching null
                    val artFile = File(liveDir, "$artId.json")
                    val artExists = artFile.isFile
                    val artTitleNow = if (artExists) {
                        runCatching {
                            JSONObject(artFile.readText()).strOrNull("title") ?: "未命名"
                        }.getOrNull()
                    } else null
                    TrashEntry.Version(
                        TrashedVersion(
                            artId = artId,
                            artTitle = o.strOrNull("art_title") ?: "未命名",
                            ver = Ver(
                                id = v.optString("id"),
                                blob = v.optString("blob"),
                                label = v.optString("label"),
                                ext = v.optString("ext"),
                                w = v.optInt("w"),
                                h = v.optInt("h"),
                                hasAlpha = v.optBoolean("has_alpha"),
                                isPrimary = v.optBoolean("is_primary"),
                            ),
                            versionJson = v,
                            file = f,
                            deletedAt = f.lastModified(),
                            artExists = artExists,
                            artTitleNow = artTitleNow,
                            snapshot = text,
                        )
                    )
                }.getOrNull()
            }

        return (slots + versions).sortedByDescending { it.deletedAt }
    }

    fun deleted(): List<TrashEntry> = list().filterNot { it is TrashEntry.Slot && it.t.viaMerge }

    fun mergeSources(): List<TrashEntry.Slot> = list().filterIsInstance<TrashEntry.Slot>().filter { it.t.viaMerge }

    fun count(): Int = list().size

    fun deletedCounts(): Pair<Int, Int> {
        val entries = deleted()
        val slots = entries.count { it is TrashEntry.Slot }
        return slots to (entries.size - slots)
    }

    private fun unchanged(e: TrashEntry): Boolean = runCatching {
        val dir = if (e is TrashEntry.Version) versionsDir else trashDir
        if (!e.file.isFile || e.file.isSyncConflict || java.nio.file.Files.isSymbolicLink(e.file.toPath()) || e.file.canonicalFile.parentFile != dir.canonicalFile ||
            e.file.extension != "json" || e.file.lastModified() != e.deletedAt) return false
        val snapshot = when (e) {
            is TrashEntry.Slot -> e.t.snapshot
            is TrashEntry.Version -> e.v.snapshot
        }
        snapshot != null && e.file.readText() == snapshot
    }.getOrDefault(false)

    /**
     * 轻量计数：只数 `.trash/` 与 `.trash/versions/` 下的 `.json` 文件名，不读盘解析内容。
     * 用于首页/「我的」角标，避免每次 `tick` 把回收站所有 JSON 全部反序列化一遍。
     */
    fun fastCounts(): Pair<Int, Int> {
        ArtworkCommands.recoverVersionTrash(root)
        val slots = trashDir.list { _, name -> name.endsWith(".json") }?.size ?: 0
        val vers = versionsDir.list { _, name -> name.endsWith(".json") }?.size ?: 0
        return slots to vers
    }

    /** 仅在用户明确核对缺失项后，才可从恢复的副本中移除失效引用。 */
    fun previewRestore(t: TrashedArt): RestorePlan {
        check(!OperationJournal.recoveryPending(root) && unchanged(TrashEntry.Slot(t)) &&
            checkedArt(checkNotNull(t.snapshot), t.id) == t.art) { "记录已变化，请刷新后核对" }
        check(t.id == t.file.nameWithoutExtension.substringBefore('.') &&
            java.nio.file.Files.notExists(artworkFile(root, t.id).toPath())) { "原稿件 ID 已被占用或与文件名不符" }
        val copy = JSONObject(checkNotNull(t.snapshot))
        val missing = ReferenceSources(root).clean(copy)
        copy.remove("deleted_via")
        copy.remove("merged_into")
        copy.remove("deleted_at")
        return RestorePlan(t, missing, copy.toString())
    }

    fun restore(t: TrashedArt): Boolean = runCatching {
        val plan = previewRestore(t)
        plan.missing.isEmpty() && restore(plan) == RestoreResult.Restored
    }.getOrDefault(false)

    fun restore(plan: RestorePlan): RestoreResult = synchronized(ArtworkCommands.mutationLock) {
        val t = plan.entry
        runCatching {
            check(previewRestore(t) == plan)
            check(ArtworkCommands.commit(root, t.id, JSONObject(plan.cleaned), bumpRev = false, createOnly = true))
            if (unchanged(TrashEntry.Slot(t)) && t.file.delete()) RestoreResult.Restored else RestoreResult.Retained
        }.getOrDefault(RestoreResult.Changed)
    }

    fun restore(v: TrashedVersion): Boolean = restoreVersion(v) == RestoreResult.Restored

    fun restoreVersion(v: TrashedVersion): RestoreResult = synchronized(ArtworkCommands.mutationLock) {
        val entry = TrashEntry.Version(v)
        runCatching {
            check(!OperationJournal.recoveryPending(root) && eligible(entry))
            val raw = artworkFile(root, v.artId).readText()
            val art = checkedArt(raw, v.artId)
            val existing = art.versions.firstOrNull { v.ver.id.isNotBlank() && it.id == v.ver.id }
            if (existing == null) {
                val o = JSONObject(raw)
                val version = JSONObject(checkNotNull(v.snapshot)).getJSONObject("version")
                o.getJSONArray("versions").put(version)
                check(ArtworkCommands.commit(root, v.artId, o, origText = raw))
            } else {
                check(existing.blob == v.ver.blob && existing.ext == v.ver.ext)
            }
            if (unchanged(entry) && v.file.delete()) RestoreResult.Restored else RestoreResult.Retained
        }.getOrDefault(RestoreResult.Changed)
    }

    /** 彻底删除：只删这条 JSON，图片文件不动；同步将原槽位/版本线索写入隔离区账本 */
    fun purge(e: TrashEntry, reason: String = "回收站永久删除"): Boolean = synchronized(ArtworkCommands.mutationLock) {
        if (OperationJournal.recoveryPending(root) || !eligible(e)) return false
        val hints = extractHints(e, reason)
        val deleted = runCatching { e.file.delete() }.getOrDefault(false)
        if (deleted && hints.isNotEmpty()) {
            Purge.recordHints(root, hints)
        }
        return deleted
    }

    fun purgeAll(): Int = synchronized(ArtworkCommands.mutationLock) {
        if (OperationJournal.recoveryPending(root)) return 0
        val entries = deleted().filter(::eligible)
        val allHints = ArrayList<QuarantineHint>()
        var count = 0
        entries.forEach { e ->
            val hints = extractHints(e, "清空回收站")
            if (runCatching { e.file.delete() }.getOrDefault(false)) {
                count++
                allHints += hints
            }
        }
        if (allHints.isNotEmpty()) {
            Purge.recordHints(root, allHints)
        }
        return count
    }

    /** 预估永久删除指定回收站条目后可释放的空间，以及仍共用同一原图的在库稿件列表（供确认弹窗展示超链接）。 */
    fun reclaimPreview(targets: List<TrashEntry>, lib: Library): TrashReclaimPreview = synchronized(ArtworkCommands.mutationLock) {
        val unknown = TrashReclaimPreview(0, 0L, emptyList(), incomplete = true)
        if (OperationJournal.recoveryPending(root) || targets.any { !eligible(it) }) return unknown
        val affected = runCatching { OperationJournal.affectedByPurge(root, targets) }.getOrNull() ?: return unknown
        if (targets.isEmpty()) return TrashReclaimPreview(0, 0L, emptyList())
        val targetFiles = targets.mapTo(HashSet()) { it.file.absolutePath }
        val candidates = collectCandidateBlobs(targets)
        if (candidates.isEmpty()) return TrashReclaimPreview(0, 0L, emptyList())

        val liveRefs = scanLiveBlobRefs() ?: return unknown.copy(affectedIds = affected)
        val otherTrashShas = scanRemainingTrashShas(targetFiles) ?: return unknown.copy(affectedIds = affected)

        var freedBlobs = 0
        var freedBytes = 0L
        val sharedMap = LinkedHashMap<String, String>()
        val allowed = hashSetOf<String>()
        candidates.forEach { sha ->
            val liveOwners = liveRefs[sha]
            if (!liveOwners.isNullOrEmpty()) {
                liveOwners.forEach { (aid, title) -> sharedMap.putIfAbsent(aid, title) }
            } else if (sha !in otherTrashShas) {
                val files = findBlobAndThumbFiles(lib, sha)
                if (files.isNotEmpty()) {
                    allowed += sha
                    freedBlobs++
                    freedBytes += files.sumOf { it.length() }
                }
            }
        }
        return TrashReclaimPreview(
            freedBlobs = freedBlobs,
            freedBytes = freedBytes,
            sharedLiveArts = sharedMap.entries.map { it.key to it.value },
            affectedIds = affected,
            reclaimable = allowed,
        )
    }

    private fun eligible(entry: TrashEntry): Boolean = unchanged(entry) && runCatching {
        when (entry) {
            is TrashEntry.Slot -> !entry.t.viaMerge && entry.t.art != null &&
                checkedArt(checkNotNull(entry.t.snapshot)) == entry.t.art
            is TrashEntry.Version -> entry.v.ver.blob.checkedId().isNotBlank()
        }
    }.getOrDefault(false)

    fun purgeAndReclaim(e: TrashEntry, lib: Library, preview: TrashReclaimPreview? = null): TrashPurgeResult =
        purgeConfirmed(listOf(e), lib, preview)

    fun purgeAllAndReclaim(lib: Library): TrashPurgeResult = purgeConfirmed(deleted(), lib)

    /** 严格使用确认时的条目集合。新增记录、旧合并快照和未核验的原图不在授权范围内。 */
    fun purgeConfirmed(
        entries: List<TrashEntry>,
        lib: Library,
        preview: TrashReclaimPreview? = null,
    ): TrashPurgeResult = synchronized(ArtworkCommands.mutationLock) {
        val stopped = TrashPurgeResult(0, 0, 0L, 0, incomplete = true)
        if (OperationJournal.recoveryPending(root) || entries.any { !eligible(it) }) return stopped
        val affected = runCatching { OperationJournal.affectedByPurge(root, entries) }.getOrNull() ?: return stopped
        if (preview != null && preview.affectedIds != affected) return stopped
        val removed = entries.filter { unchanged(it) && it.file.delete() }
        if (removed.isEmpty()) return stopped
        val candidates = collectCandidateBlobs(removed)
        val kept = TrashPurgeResult(removed.size, 0, 0L, candidates.size, incomplete = true)
        val invalidated = runCatching {
            val ids = if (removed.size == entries.size) affected else OperationJournal.affectedByPurge(root, removed)
            OperationJournal.invalidate(root, ids)
        }.getOrDefault(false)
        if (!invalidated || preview?.incomplete == true) return kept
        val allowed = if (preview == null) candidates else candidates.intersect(preview.reclaimable)
        val result = reclaimUnreferenced(allowed, lib, removedRecords = removed.size)
        result.copy(keptSharedBlobs = result.keptSharedBlobs + candidates.size - allowed.size)
    }

    private fun collectCandidateBlobs(entries: List<TrashEntry>): Set<String> = buildSet {
        entries.forEach { entry ->
            when (entry) {
                is TrashEntry.Slot -> entry.t.art?.versions?.forEach { add(it.blob) }
                is TrashEntry.Version -> add(entry.v.ver.blob)
            }
        }
    }

    /**
     * 扫描全部在库稿件的 blob 引用。
     * 安全底线：若有任何一份在库 JSON 读取/解析失败，返回 null，调用方必须放弃删除 blob，宁可多留也绝不误删。
     */
    private fun scanLiveBlobRefs(): Map<String, List<Pair<String, String>>>? = runCatching {
        val refs = hashMapOf<String, MutableList<Pair<String, String>>>()
        for (f in liveDir.jsonRecords()) {
            val art = checkedArt(f.readBytes().strictText(), f.nameWithoutExtension)
            for (v in art.versions) refs.getOrPut(v.blob) { arrayListOf() }.add(art.id to art.title.ifBlank { "未命名" })
        }
        refs
    }.getOrNull()

    private fun scanRemainingTrashShas(excludePaths: Set<String> = emptySet()): Set<String>? = runCatching {
        val result = hashSetOf<String>()
        result += rescueProtectedBlobs(root)
        visitTrashRecords(root, excludePaths,
            slot = { art -> art.versions.forEach { result.add(it.blob) } },
            version = { _, sha -> result.add(sha) },
        )
        result
    }.getOrNull()

    private fun findBlobAndThumbFiles(lib: Library, sha: String): List<File> {
        if (lib.blobsDir?.canonicalFile != File(root, "blobs").canonicalFile ||
            lib.thumbsDir.canonicalFile != File(root, "thumbs").canonicalFile) return emptyList()
        val out = ArrayList<File>()
        val sub = File(lib.blobsDir, sha.take(2))
        if (sub.isDirectory && sub.canonicalFile.parentFile == lib.blobsDir.canonicalFile) {
            val matched = sub.listFiles { f -> f.isFile && f.nameWithoutExtension == sha }
            if (matched != null) out.addAll(matched)
        }
        val thumb = File(lib.thumbsDir, "$sha.w640.webp")
        if (thumb.isFile) out += thumb
        return out
    }

    private fun reclaimUnreferenced(
        candidates: Set<String>,
        lib: Library,
        removedRecords: Int,
    ): TrashPurgeResult {
        if (candidates.isEmpty()) return TrashPurgeResult(removedRecords, 0, 0L, 0)
        val kept = TrashPurgeResult(removedRecords, 0, 0L, candidates.size, incomplete = true)
        val liveRefs = scanLiveBlobRefs() ?: return kept
        val trashRefs = scanRemainingTrashShas() ?: return kept
        var freedBlobs = 0
        var freedBytes = 0L
        var keptShared = 0
        candidates.forEach { sha ->
            if (sha in liveRefs || sha in trashRefs) {
                keptShared++
            } else {
                val files = findBlobAndThumbFiles(lib, sha)
                var anyDeleted = false
                files.forEach { f ->
                    val len = f.length()
                    if (runCatching { f.delete() }.getOrDefault(false)) {
                        freedBytes += len
                        anyDeleted = true
                    }
                }
                if (anyDeleted) freedBlobs++
            }
        }
        return TrashPurgeResult(removedRecords, freedBlobs, freedBytes, keptShared)
    }

    private fun extractHints(e: TrashEntry, reason: String): List<QuarantineHint> = when (e) {
        is TrashEntry.Slot -> {
            val art = e.t.art ?: return emptyList()
            val title = art.title.ifBlank { null }
            val why = if (e.t.viaMerge) "合并后原槽位清理" else reason
            art.versions.mapNotNull { v ->
                if (v.blob.isBlank()) null
                else QuarantineHint(
                    sha = v.blob,
                    reason = why,
                    artId = art.id,
                    artTitle = title,
                    versionLabel = v.label.ifBlank { null },
                    w = v.w,
                    h = v.h,
                    hasAlpha = v.hasAlpha,
                )
            }
        }
        is TrashEntry.Version -> {
            val v = e.v.ver
            if (v.blob.isBlank()) emptyList()
            else listOf(
                QuarantineHint(
                    sha = v.blob,
                    reason = "$reason（单版本）",
                    artId = e.v.artId,
                    artTitle = e.v.artTitle.takeIf { it.isNotBlank() && it != "未命名" },
                    versionLabel = v.label.ifBlank { null },
                    w = v.w,
                    h = v.h,
                    hasAlpha = v.hasAlpha,
                ),
            )
        }
    }
}
