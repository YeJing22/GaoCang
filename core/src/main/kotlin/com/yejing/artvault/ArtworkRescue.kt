package com.yejing.artvault

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

enum class RescueSource(val label: String) {
    WRAPPED("文件内的完整记录"), BACKUP("元数据备份"), HISTORY("操作历史"),
    TRASH("回收站快照"), CACHE("本机缓存"),
}

/** 原文只在内存中核对，不进入 toString、日志或反馈。来源用稳定标识绑定，不能按标题匹配。 */
class RescueCandidate internal constructor(
    val source: RescueSource,
    val label: String,
    val at: Long?,
    val art: Art,
    internal val origin: String,
    internal val raw: String,
)

class RescueSearch internal constructor(
    val candidates: List<RescueCandidate>,
    val notices: List<String>,
)

class RescuePreview internal constructor(
    internal val rootPath: String,
    internal val issue: HealthIssue,
    val candidate: RescueCandidate,
    val restored: Art,
    val notices: List<String>,
    internal val replacement: String,
)

private val shaFormat = Regex("[0-9a-f]{64}")

/** 保留编码错误的原始字节。只有能无损解码的来源才可作为恢复候选。 */
internal fun ByteArray.strictText(): String =
    Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(this)).toString().removePrefix("\uFEFF")

private fun String.singleJsonValue(): Any {
    check('\u0000' !in this)
    val parser = JSONTokener(this)
    val value = parser.nextValue()
    check(parser.nextClean() == '\u0000')
    return checkNotNull(value)
}

internal fun rescueTarget(root: File, id: String): File {
    val meta = File(root.safeDirectory(), "meta").safeDirectory()
    val dir = File(meta, "artworks").safeDirectory()
    val file = File(dir, "${id.checkedId()}.json")
    checkVault(Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.canonicalFile.parentFile == dir.canonicalFile, VaultProblem.STALE_RESCUE) {
        "原文件已移动或无法访问，请重新体检"
    }
    return file
}

internal fun File.readRescueBytes(): ByteArray {
    checkVault(Files.isRegularFile(toPath(), NOFOLLOW_LINKS) && length() <= 16_777_216L, VaultProblem.RESCUE) {
        "文件无法读取或过大，请先备份并在电脑上核对"
    }
    return Files.newInputStream(toPath(), NOFOLLOW_LINKS).use { it.readBytes() }
}

/** 不允许越过已更新的文件、完整稿件或另一个身份明确的稿件。 */
internal fun requireBrokenRecord(bytes: ByteArray, id: String) {
    val text = runCatching { bytes.strictText() }.getOrNull()
    // 宽松内容只能用于拒绝覆盖。绝不把替换了坏字节的文本当作恢复来源。
    val probe = text ?: bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
    val other = runCatching {
        val value = JSONTokener(probe).nextValue()
        when (value) {
            is JSONObject -> value.strOrNull("id")
            is String -> JSONObject(value).strOrNull("id")
            else -> null
        }
    }.getOrNull()
    checkVault(other == null || other == id, VaultProblem.ART_ID) { "文件中的编号属于另一件稿件，不能直接替换。请先备份并核对来源。" }
    checkVault(runCatching { checkedArt(probe, id) }.isFailure, VaultProblem.STALE_RESCUE) {
        if (text == null) "文件有编码异常但仍可读出稿件，请先备份并核对，不能直接覆盖" else "当前记录已可读取，请重新体检"
    }
}

/** 完整性校验只读数据，不借用会清理悬空引用的恢复流程。 */
internal fun checkDependencies(root: File, art: Art, verifyingWrite: Boolean = false) {
    if (!verifyingWrite) checkVault(!OperationJournal.recoveryPending(root), VaultProblem.RECOVERY) { "请先恢复未完成的写入" }
    checkVault(syncConflicts(root).isEmpty(), VaultProblem.CONFLICT) { "存在同步冲突，核对完成前不能恢复" }
    File(root, "meta").safeDirectory()
    for (name in listOf("tags.json", "taxonomy.json", "folders.json")) {
        checkVault(MetaDocument.open(File(root, "meta/$name")).valid, VaultProblem.METADATA) { "$name 无法核验，请先处理异常资料" }
    }
    if (art.allArtistIds.isNotEmpty()) {
        val dir = File(root, "meta/artists").safeDirectory()
        for (artistId in art.allArtistIds) {
            checkVault(MetaDocument.open(File(dir, "${artistId.checkedId()}.json")).valid, VaultProblem.METADATA) { "画师资料无法核验" }
        }
    }
    checkEntityReferences(root, listOf(art))
    for (link in art.links) {
        checkVault(link.targetId != art.id, VaultProblem.LINKS) { "存在指向自己的关联，请核对备份" }
        try {
            val target = rescueTarget(root, link.targetId)
            checkedArt(target.readRescueBytes().strictText(), link.targetId)
        } catch (e: Exception) {
            throw VaultFailure(VaultProblem.LINKS, "关联目标缺失或无法读取，请先核对关联稿件。", e)
        }
    }
    val blobs = File(root, "blobs").safeDirectory()
    for (version in art.versions.distinctBy { it.blob to it.ext }) {
        checkVault(shaFormat.matches(version.blob) && version.ext.validRecordId, VaultProblem.VERSION) { "原图标识或格式无效" }
        val dir = File(blobs, version.blob.take(2))
        val file = File(dir, "${version.blob}.${version.ext}")
        checkVault(Files.isDirectory(dir.toPath(), NOFOLLOW_LINKS) && Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) &&
            sha256OfStream(Files.newInputStream(file.toPath(), NOFOLLOW_LINKS)) == version.blob, VaultProblem.ORIGINAL) {
            "原图缺失或内容不符，请先核对原图备份。"
        }
    }
}

/** 一次仅恢复用户刚体检过的一份异常稿件。所有正常稿件和外部关联都只读。 */
class ArtworkRescue(private val backups: VaultBackups, private val cacheDir: File) {
    private val root get() = backups.root

    private fun original(issue: HealthIssue): Pair<String, ByteArray> {
        val name = checkNotNull(issue.artworkFileName)
        val expected = checkNotNull(issue.failedRecord)
        check(issue.kind == "资料未能核验" && name.endsWith(".json"))
        val id = name.removeSuffix(".json").checkedId()
        val bytes = rescueTarget(root, id).readRescueBytes()
        checkVault(bytes.size.toLong() == expected.size && bytes.recordDigest() == expected.digest, VaultProblem.STALE_RESCUE) {
            "体检后文件已变化，请重新体检"
        }
        requireBrokenRecord(bytes, id)
        return id to bytes
    }

    suspend fun find(issue: HealthIssue): RescueSearch = withContext(Dispatchers.IO) { findNow(issue) }

    private fun findNow(issue: HealthIssue): RescueSearch {
        val (id, bytes) = original(issue)
        val found = arrayListOf<RescueCandidate>()
        val seen = hashSetOf<String>()
        val notices = linkedSetOf<String>()
        val path = "meta/artworks/$id.json"
        fun collect(source: RescueSource, label: String, at: Long?, origin: String, raw: String?) {
            if (raw == null || !seen.add(raw.toByteArray().recordDigest())) return
            val art = runCatching {
                check(raw.singleJsonValue() is JSONObject)
                checkedArt(raw, id)
            }.getOrNull() ?: return
            found += RescueCandidate(source, label, at, art, origin, raw)
        }
        fun tryRead(message: String, block: () -> Unit) {
            try { block() } catch (e: Exception) {
                if (e is CancellationException) throw e
                notices.add(message)
            }
        }
        val wrapped = runCatching { bytes.strictText().singleJsonValue() as? String }.getOrNull()
        collect(RescueSource.WRAPPED, "从文件内解出", null, "wrapped", wrapped)
        val catalog = backups.catalog(includeManual = true)
        if (catalog.unreadable > 0) notices.add("有备份无法核验或来自其他稿库，已跳过")
        for (copy in catalog.copies) {
            tryRead("有备份中的稿件未通过校验，已跳过") {
                collect(RescueSource.BACKUP, copy.kind.label, copy.at, copy.file.name, backups.artwork(copy, id)?.strictText())
            }
        }
        tryRead("本机历史未能完整读取") {
            for (op in OperationJournal.rescueHistory(root)) {
                for (change in op.changes.filter { it.path == path }) {
                    collect(RescueSource.HISTORY, "操作后", op.at, "${op.id}-after", change.after)
                    collect(RescueSource.HISTORY, "操作前", op.at, "${op.id}-before", change.before)
                }
            }
        }
        tryRead("部分回收记录无法读取") {
            val trash = File(ArtworkCommands.dir(root), ".trash")
            if (!Files.notExists(trash.toPath())) {
                for (file in trash.safeDirectory().jsonRecords(ignoreConflicts = true)) {
                    if (file.name.substringBefore('.') != id) continue
                    tryRead("部分回收记录无法读取") {
                        val text = file.readRescueBytes().strictText()
                        val label = if (JSONObject(text).strOrNull("merged_into") != null) "旧合并来源" else "整件快照"
                        collect(RescueSource.TRASH, label, file.lastModified(), file.name, text)
                    }
                }
            }
        }
        for (legacy in listOf(false, true)) tryRead("部分缓存不可用") {
            LibraryCache.rescueRow(cacheDir, root, id, legacy)?.let { (at, raw) ->
                collect(RescueSource.CACHE, "仅缓存字段", at, if (legacy) "legacy" else "cache", raw)
            }
        }
        tryRead("部分历史缓存无法核验") {
            backups.retainedRecords(id) { source, file, raw ->
                collect(source, "上次救援时留存", file.lastModified(), file.name, raw)
            }
        }
        if (OperationJournal.recoveryPending(root)) notices.add("仍有未完成的写入，当前只允许查看")
        if (syncConflicts(root).isNotEmpty()) notices.add("存在同步冲突，当前只允许查看")
        return RescueSearch(found, notices.toList())
    }

    private fun checkSource(issue: HealthIssue, choice: RescueCandidate): RescueSearch {
        val search = findNow(issue)
        checkVault(search.candidates.any { it.source == choice.source && it.origin == choice.origin && it.raw == choice.raw },
            VaultProblem.STALE_RESCUE) {
            "候选记录已变化，请重新查找"
        }
        return search
    }

    suspend fun preview(issue: HealthIssue, candidate: RescueCandidate): RescuePreview = withContext(Dispatchers.IO) {
        val search = checkSource(issue, candidate)
        val obj = JSONObject(candidate.raw)
        val notices = mutableListOf<String>()
        if (candidate.source == RescueSource.TRASH) {
            listOf("deleted_via", "merged_into", "deleted_at").forEach { obj.remove(it) }
            notices.add("仅取回收记录中的稿件内容，保留回收站原件。")
        } else {
            checkVault(obj.isNull("deleted_via") && obj.isNull("merged_into"), VaultProblem.RESCUE) { "记录仍有删除或合并标记，请另选来源" }
        }
        if (candidate.source == RescueSource.CACHE) {
            notices.add("缓存可能缺少扩展字段和后续修改，不等同于完整备份。")
        }
        val id = candidate.art.id
        val before = checkedArt(obj.toString(), id)
        val damaged = original(issue).second
        val readable = runCatching { JSONObject(damaged.strictText()) }.getOrNull()
        if (readable != null) {
            val fields = linkedMapOf(
                "title" to "标题", "note" to "备注", "price_total" to "金额", "received_at" to "日期",
                "versions" to "版本", "tag_ids" to "标签", "artist_id" to "画师", "artist_ids" to "画师",
                "artist_prices" to "分账", "world_id" to "世界观", "character_ids" to "角色",
                "folder_id" to "归档", "links" to "关联", "source_art_id" to "关联",
            )
            val changed = readable.keys().asSequence().filter { key ->
                key !in listOf("id", "rev", "updated_at") && (!obj.has(key) || readable.opt(key)?.toString() != obj.opt(key)?.toString())
            }.map { fields[it] ?: "其他字段" }.distinct().toList()
            if (changed.isNotEmpty()) notices.add("原件中可读的${changed.joinToString("、")}与此来源不同。恢复会替换整份记录，请确认这些变化。")
        }
        if (search.candidates.any { it.art.revision > before.revision }) {
            notices.add("另有修订号更高的记录，请先对比近期修改。")
        }
        val different = search.candidates.flatMap { it.art.versions }.map { it.blob }.toSet() -
            before.versions.map { it.blob }.toSet()
        if (different.isNotEmpty()) notices.add("其他来源里另有 ${different.size} 张图未包含在此记录中。请核对版本，恢复不会删除原图。")
        val normalized = normalizedForRescue(obj, before)
        checkDependencies(root, before)
        val rev = Math.addExact(maxOf(normalized.optLong("rev", 1), readable?.optLong("rev", 1) ?: 1L), 1L)
        normalized.put("updated_at", Dates.now()).put("rev", rev)
        val replacement = normalized.toString(2)
        RescuePreview(root.canonicalPath, issue, candidate, checkedArt(replacement, id), notices, replacement)
    }

    suspend fun restore(plan: RescuePreview): VaultBackup = withContext(Dispatchers.IO) {
        checkVault(plan.rootPath == root.canonicalPath, VaultProblem.STALE_RESCUE) { "已切换稿库，请重新体检" }
        checkSource(plan.issue, plan.candidate)
        val after = plan.replacement.toByteArray()
        val guard = RepairGuard(plan.restored.id, checkNotNull(plan.issue.failedRecord).digest, after.recordDigest())
        val backup = backups.protect(guard, rollback = false)
        val bytes = checkNotNull(backups.artwork(backup, guard.id))
        val write = RescueWrite(guard, bytes, after, rollback = false)
        OperationJournal.installRescue(root, write, recheck = {
            check(checkNotNull(backups.artwork(backup, guard.id)).contentEquals(bytes))
            val search = checkSource(plan.issue, plan.candidate)
            backups.retainRecords(guard.id, search.candidates)
            search.candidates.flatMap { it.art.versions }.mapTo(hashSetOf()) { it.blob }
        })
        backup
    }

    suspend fun canUndo(copy: VaultBackup): Boolean = withContext(Dispatchers.IO) {
        val guard = copy.guard ?: return@withContext false
        copy.kind == BackupKind.BEFORE && runCatching {
            rescueTarget(root, guard.id).readRescueBytes().recordDigest() == guard.after
        }.getOrDefault(false)
    }

    /** 用户明确要求撤回时，先另存刚恢复的有效资料，再按原始字节回退。 */
    suspend fun undo(copy: VaultBackup) = withContext(Dispatchers.IO) {
        val initial = checkNotNull(copy.guard)
        checkVault(canUndo(copy), VaultProblem.STALE_RESCUE) { "恢复后稿件已变化，无法安全撤回" }
        val old = checkNotNull(backups.artwork(copy, initial.id))
        requireBrokenRecord(old, initial.id)
        val reverse = RepairGuard(initial.id, initial.after, initial.before)
        val safety = backups.protect(reverse, rollback = true)
        val current = checkNotNull(backups.artwork(safety, initial.id))
        OperationJournal.installRescue(root, RescueWrite(reverse, current, old, rollback = true), recheck = {
            check(checkNotNull(backups.artwork(copy, initial.id)).contentEquals(old))
            check(checkNotNull(backups.artwork(safety, initial.id)).contentEquals(current))
            emptySet()
        })
    }
}

/** 自动轮换和救援使用同一个准入条件，避免不适合恢复的记录挤掉最后一份正常备份。 */
internal fun normalizedForRescue(obj: JSONObject, before: Art): JSONObject {
    checkVault(before.versions.all { it.id.isNotBlank() } && before.versions.map { it.id }.distinct().size == before.versions.size,
        VaultProblem.VERSION) {
        "版本编号缺失或重复，无法确认版本对应关系"
    }
    checkVault(before.versions.count { it.isPrimary } == 1, VaultProblem.VERSION) { "无法确定唯一主图，请另选来源" }
    val price = obj.opt("price_total")
    checkVault(obj.isNull("price_total") || ((price is Int || price is Long) && obj.getLong("price_total") >= 0), VaultProblem.PRICE) {
        "价格格式不正确，请先核对"
    }
    val normalized = JSONObject(obj.toString())
    ArtworkCommands.normalize(normalized)
    // 分账和实体引用不能因归一而消失。排序序号和空画师的兼容补齐可以接受。
    checkVault(checkedArt(normalized.toString(), before.id) == before &&
        listOf("artist_id", "artist_ids", "artist_prices", "tag_ids", "character_ids").all {
            (obj.isNull(it) && normalized.isNull(it)) || obj.opt(it)?.toString() == normalized.opt(it)?.toString()
        }, VaultProblem.RESCUE) { "规范格式会改变这份记录的内容，请核对其他来源" }
    return normalized
}
