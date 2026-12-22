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

/** 回收站永久删除并释放无引用原图的结果 */
data class TrashPurgeResult(
    val removedRecords: Int,
    val freedBlobs: Int,
    val freedBytes: Long,
    val keptSharedBlobs: Int,
)

/** 即将永久删除的回收站条目的空间预估与共用原图来源 */
data class TrashReclaimPreview(
    val freedBlobs: Int,
    val freedBytes: Long,
    /** 仍被在库稿件共用的原图：(artId, artTitle) 去重列表 */
    val sharedLiveArts: List<Pair<String, String>>,
)

/**
 * 回收站：`meta/artworks/.trash/`（整槽）+ `.trash/versions/`（槽里被删的单个版本）
 *
 * 收录两类东西：
 * - **删除**：整槽 JSON 移进来；删单个版本时把那一条版本对象存进 `versions/`
 * - **合并**：被并掉的槽也进这里（带 `deleted_via:"merge"` 标记）
 *
 * 日常删除/合并永远不动 `blobs/`；仅当用户在回收站内显式执行「彻底删除 / 清空」时，
 * 才会在全库（所有在库稿件 + 剩余回收站条目）引用核验通过后，自动释放 0 引用的原图与缩略图。
 */
class Trash(private val root: File) {

    private val trashDir: File get() = File(root, "meta/artworks/.trash")
    private val versionsDir: File get() = File(trashDir, "versions")
    private val liveDir: File get() = File(root, "meta/artworks")

    fun list(): List<TrashEntry> {
        ArtworkCommands.recoverVersionTrash(root)
        val slots = (trashDir.listFiles { f -> f.isFile && f.extension == "json" } ?: emptyArray())
            .map { f ->
                val art = runCatching { parseArt(f.readText()) }.getOrNull()
                // 合并来源的条目要带标记：回收站把「删除」和「合并」混在一起还不说话的话，
                // 用户会以为一次删除产生了多件垃圾
                val raw = runCatching { JSONObject(f.readText()) }.getOrNull()
                val viaMerge = raw?.optString("deleted_via") == "merge"
                val mergedInto = raw?.strOrNull("merged_into")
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
                )
            }
            .map { TrashEntry.Slot(it) }

        val versions = (versionsDir.listFiles { f -> f.isFile && f.extension == "json" } ?: emptyArray())
            .mapNotNull { f ->
                runCatching {
                    val o = JSONObject(f.readText())
                    if (o.optString("type") != "version") return@runCatching null
                    val v = o.optJSONObject("version") ?: return@runCatching null
                    val artId = o.optString("art_id").takeIf { it.isNotBlank() } ?: return@runCatching null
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
                        )
                    )
                }.getOrNull()
            }

        return (slots + versions).sortedByDescending { it.deletedAt }
    }

    fun count(): Int = list().size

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

    /**
     * 恢复整槽：把 JSON 搬回 `meta/artworks/<id>.json`。
     * 如果那个 id 已经在库里（删了之后又从别处同步回来），不覆盖，返回 false 让界面说话。
     */
    fun restore(t: TrashedArt): Boolean {
        val target = File(liveDir, "${t.id}.json")
        if (target.exists()) return false
        // 恢复不进操作历史：它和删除是一对，都归回收站管（想反悔就再删一次）
        // 读原文清掉合并/删除标记再走 commit（bumpRev = false，不把恢复算成编辑）
        return runCatching {
            val o = JSONObject(t.file.readText())
            o.remove("deleted_via")
            o.remove("merged_into")
            o.remove("deleted_at")
            if (!ArtworkCommands.commit(root, t.id, o, bumpRev = false)) return@runCatching false
            t.file.delete()
            true
        }.getOrDefault(false)
    }

    /**
     * 恢复单个版本：塞回所属槽的版本数组末尾。
     * 槽里已经有同 id 的版本（比如恢复过一次）就不再加，直接把这条记录清掉——内容已经在了。
     */
    fun restore(v: TrashedVersion): Boolean {
        val f = File(liveDir, "${v.artId}.json")
        if (!f.isFile) return false
        return runCatching {
            val o = JSONObject(f.readText())
            val vs = o.optJSONArray("versions") ?: JSONArray()
            val id = v.ver.id
            val already = id.isNotBlank() &&
                (0 until vs.length()).any { vs.optJSONObject(it)?.optString("id") == id }
            if (already) {
                v.file.delete()
                return@runCatching true
            }
            vs.put(v.versionJson)
            o.put("versions", vs)
            // 走统一写盘点：归一（主图/版本 id）与 rev 都由它负责
            if (!ArtworkCommands.commit(root, v.artId, o)) return@runCatching false
            v.file.delete()
            true
        }.getOrDefault(false)
    }

    /** 彻底删除：只删这条 JSON，图片文件不动；同步将原槽位/版本线索写入隔离区账本 */
    fun purge(e: TrashEntry, reason: String = "回收站永久删除"): Boolean {
        val hints = extractHints(e, reason)
        val deleted = runCatching { e.file.delete() }.getOrDefault(false)
        if (deleted && hints.isNotEmpty()) {
            Purge.recordHints(root, hints)
        }
        return deleted
    }

    fun purgeAll(): Int {
        val entries = list()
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
    fun reclaimPreview(targets: List<TrashEntry>, lib: Library): TrashReclaimPreview {
        if (targets.isEmpty()) return TrashReclaimPreview(0, 0L, emptyList())
        val targetFiles = targets.mapTo(HashSet()) { it.file.absolutePath }
        val candidates = collectCandidateBlobs(targets)
        if (candidates.isEmpty()) return TrashReclaimPreview(0, 0L, emptyList())

        val liveRefs = scanLiveBlobRefs() ?: return TrashReclaimPreview(0, 0L, emptyList())
        val otherTrashShas = scanRemainingTrashShas(excludePaths = targetFiles)

        var freedBlobs = 0
        var freedBytes = 0L
        val sharedMap = LinkedHashMap<String, String>()
        candidates.forEach { (sha, exts) ->
            val liveOwners = liveRefs[sha]
            if (!liveOwners.isNullOrEmpty()) {
                liveOwners.forEach { (aid, title) -> sharedMap.putIfAbsent(aid, title) }
            } else if (sha !in otherTrashShas) {
                val files = findBlobAndThumbFiles(lib, sha, exts)
                if (files.isNotEmpty()) {
                    freedBlobs++
                    freedBytes += files.sumOf { it.length() }
                }
            }
        }
        return TrashReclaimPreview(
            freedBlobs = freedBlobs,
            freedBytes = freedBytes,
            sharedLiveArts = sharedMap.entries.map { it.key to it.value },
        )
    }

    /** 永久删除单条回收站记录，并在全库引用核验无误后自动释放 0 引用的原图与缩略图。 */
    fun purgeAndReclaim(e: TrashEntry, lib: Library): TrashPurgeResult {
        val candidates = collectCandidateBlobs(listOf(e))
        val deleted = runCatching { e.file.delete() }.getOrDefault(false)
        if (!deleted) return TrashPurgeResult(0, 0, 0L, 0)
        return reclaimUnreferenced(candidates, lib, removedRecords = 1)
    }

    /** 清空全部回收站记录，并在全库引用核验无误后自动释放 0 引用的原图与缩略图。 */
    fun purgeAllAndReclaim(lib: Library): TrashPurgeResult {
        val entries = list()
        if (entries.isEmpty()) return TrashPurgeResult(0, 0, 0L, 0)
        val deletedEntries = ArrayList<TrashEntry>(entries.size)
        entries.forEach { e ->
            if (runCatching { e.file.delete() }.getOrDefault(false)) {
                deletedEntries += e
            }
        }
        if (deletedEntries.isEmpty()) return TrashPurgeResult(0, 0, 0L, 0)
        val candidates = collectCandidateBlobs(deletedEntries)
        return reclaimUnreferenced(candidates, lib, removedRecords = deletedEntries.size)
    }

    private fun collectCandidateBlobs(entries: List<TrashEntry>): Map<String, Set<String>> {
        val out = LinkedHashMap<String, MutableSet<String>>()
        entries.forEach { e ->
            when (e) {
                is TrashEntry.Slot -> e.t.art?.versions?.forEach { v ->
                    if (v.blob.isNotBlank()) {
                        out.getOrPut(v.blob) { LinkedHashSet() }.add(v.ext)
                    }
                }
                is TrashEntry.Version -> {
                    val v = e.v.ver
                    if (v.blob.isNotBlank()) {
                        out.getOrPut(v.blob) { LinkedHashSet() }.add(v.ext)
                    }
                }
            }
        }
        return out
    }

    /**
     * 扫描全部在库稿件的 blob 引用。
     * 安全底线：若有任何一份在库 JSON 读取/解析失败，返回 null，调用方必须放弃删除 blob，宁可多留也绝不误删。
     */
    private fun scanLiveBlobRefs(): Map<String, List<Pair<String, String>>>? {
        val files = liveDir.listFiles { f -> f.isFile && f.extension == "json" } ?: return emptyMap()
        val map = HashMap<String, MutableList<Pair<String, String>>>()
        for (f in files) {
            val art = runCatching { parseArt(f.readText()) }.getOrNull() ?: return null
            val title = art.title.ifBlank { "未命名" }
            art.versions.forEach { v ->
                if (v.blob.isNotBlank()) {
                    map.getOrPut(v.blob) { ArrayList() }.add(art.id to title)
                }
            }
        }
        return map
    }

    private fun scanRemainingTrashShas(excludePaths: Set<String> = emptySet()): Set<String> {
        val shas = HashSet<String>()
        list().forEach { e ->
            if (e.file.absolutePath in excludePaths) return@forEach
            when (e) {
                is TrashEntry.Slot -> e.t.art?.versions?.forEach { if (it.blob.isNotBlank()) shas += it.blob }
                is TrashEntry.Version -> if (e.v.ver.blob.isNotBlank()) shas += e.v.ver.blob
            }
        }
        return shas
    }

    private fun findBlobAndThumbFiles(lib: Library, sha: String, exts: Set<String>): List<File> {
        val out = ArrayList<File>()
        val sub = File(lib.blobsDir, sha.take(2))
        if (sub.isDirectory) {
            val matched = sub.listFiles { f -> f.isFile && f.nameWithoutExtension == sha }
            if (!matched.isNullOrEmpty()) {
                out.addAll(matched)
            } else {
                exts.forEach { ext ->
                    if (ext.isNotBlank()) {
                        val f = File(sub, "$sha.$ext")
                        if (f.isFile) out += f
                    }
                }
            }
        }
        val thumb = File(lib.thumbsDir, "$sha.w640.webp")
        if (thumb.isFile) out += thumb
        return out
    }

    private fun reclaimUnreferenced(
        candidates: Map<String, Set<String>>,
        lib: Library,
        removedRecords: Int,
    ): TrashPurgeResult {
        if (candidates.isEmpty()) return TrashPurgeResult(removedRecords, 0, 0L, 0)
        val liveRefs = scanLiveBlobRefs() ?: return TrashPurgeResult(removedRecords, 0, 0L, candidates.size)
        val trashRefs = scanRemainingTrashShas()
        var freedBlobs = 0
        var freedBytes = 0L
        var keptShared = 0
        candidates.forEach { (sha, exts) ->
            if (sha in liveRefs || sha in trashRefs) {
                keptShared++
            } else {
                val files = findBlobAndThumbFiles(lib, sha, exts)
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
