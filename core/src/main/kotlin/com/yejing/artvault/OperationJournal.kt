package com.yejing.artvault

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 本机五步操作历史。手机端合并、撤销和重做在第一处变更前保存完整计划。
 * 普通内容修改由原子写入点收集变更。主动删件、删版本只走回收站。
 * .artvault 保持本机独立，不能作为跨设备恢复依据。
 */
data class FileChange(
    /** 相对库根的路径，如 `meta/artworks/xxx.json` */
    val path: String,
    /** null = 这个文件在执行前不存在（新建） */
    val before: String?,
    /** null = 本次操作后该文件不存在，例如并入主槽的来源。 */
    val after: String?,
)

data class OpRecord(
    val id: String,
    val kind: String,
    /** 人话，直接显示在历史列表里：「批量赋值 20 件」 */
    val label: String,
    val at: Long,
    /** false = 已撤销（可重做） */
    val done: Boolean,
    val changes: List<FileChange>,
)

object OperationJournal {

    /** 保留多少步。一次批量操作算一步，5 步足够覆盖「刚手滑」的窗口 */
    const val KEEP = 5

    /** 一次操作真实落盘完成时的观察者（IO 线程触发，无实际变更不触发） */
    @Volatile
    var onDone: ((OpRecord) -> Unit)? = null

    private val mutex = Mutex()

    /** 正在录制的变更（串行由 [mutex] 保证，单个变量够用） */
    @Volatile
    private var recording: MutableList<FileChange>? = null
    @Volatile
    private var recordingRoot: File? = null
    @Volatile
    private var opId: String? = null
    @Volatile
    private var opKind: String = ""
    @Volatile
    private var opLabel: String = ""
    @Volatile
    private var opAt: Long = 0

    /**
     * 本机日志目录解析器：默认落在 `<vaultRoot>/.artvault`（Android 保持兼容），
     * 桌面端可指向本机数据目录，避免未配 `.stignore` 时与手机端互相覆盖操作日志。
     */
    @Volatile
    var journalRootResolver: (File) -> File = { File(it, ".artvault") }

    private fun journalDir(root: File) = File(journalRootResolver(root), "journal")
    private fun undoDir(root: File) = File(journalRootResolver(root), "undo")
    private fun journalFile(root: File, id: String) = File(journalDir(root), "$id.json")
    private fun recordFile(root: File, id: String) = File(undoDir(root), "$id.json")

    /**
     * 执行一次可撤销操作。**所有会改库的 UI 动作都应该走这里。**
     *
     * [block] 里正常调用 `ArtworkCommands` / 实体仓库即可——写盘会被 [record] 自动捕获。
     * 抛异常时用已记录的 before 回滚，然后把异常抛给调用方去提示用户。
     */
    suspend fun <T> run(root: File, kind: String, label: String, block: suspend () -> T): T =
        withContext(kotlinx.coroutines.NonCancellable) {
            mutex.withLock {
                val id = newId()
                val at = withContext(Dispatchers.IO) {
                    checkReady(root)
                    check(!recordFile(root, id).exists()) { "操作编号重复，请重试" }
                    nextTime(root)
                }
                val changes = mutableListOf<FileChange>()
                recording = changes
                recordingRoot = root
                opId = id
                opKind = kind
                opLabel = label
                opAt = at
                try {
                    val result = block()
                    stopRecording()
                    withContext(Dispatchers.IO) { commitJournal(root, id, kind, label, changes) }
                    result
                } catch (t: Throwable) {
                    stopRecording()
                    withContext(Dispatchers.IO) {
                        // 回滚用内存里的快照（比读 journal 更准：journal 可能少最后一条）
                        synchronized(ArtworkCommands.mutationLock) {
                            runCatching {
                                JournalTransaction.rollback(root, changes)
                                journalFile(root, id).delete()
                            }.onFailure { blockedRoots.add(root.absolutePath) }
                        }
                    }
                    throw t
                }
            }
        }

    /** 有没有正在录制的操作——writeJsonAtomic 用它决定要不要多读一次旧内容 */
    internal fun isRecording(): Boolean = recording != null

    /**
     * 从剩余未撤销的操作历史里，找出最近一次操作过的稿件 id（按时间倒序）。
     * 用于撤销后把「上次整理」回退到上一次操作过的稿件。
     */
    fun lastTouchedArtId(root: File, validIds: Set<String>): String? {
        for (rec in history(root)) {
            if (!rec.done) continue
            val order = if (rec.kind == "merge") rec.changes else rec.changes.asReversed()
            for (c in order) {
                if (c.path.startsWith("meta/artworks/") && c.path.endsWith(".json")) {
                    val id = c.path.removePrefix("meta/artworks/").removeSuffix(".json")
                    if ('/' !in id && id in validIds) return id
                }
            }
        }
        return null
    }

    private fun stopRecording() {
        recording = null
        recordingRoot = null
        opId = null
    }

    /**
     * 记录一次文件改动（由 `writeJsonAtomic` 和删除路径调用）。
     *
     * 同一个文件在一次操作里被改多次时合并成一条：保留**最初 before、最后 after**，
     * 否则撤销会变成"退回到中间某个状态"。
     */
    @Synchronized
    internal fun record(abs: File, before: String?, after: String?) {
        val list = recording ?: return
        val root = recordingRoot ?: return
        val rel = runCatching { abs.relativeTo(root).invariantSeparatorsPath }.getOrNull() ?: return
        if (!rel.startsWith("meta/") || rel.contains("/.trash/")) return
        val i = list.indexOfFirst { it.path == rel }
        if (i >= 0) {
            list[i] = list[i].copy(after = after)
        } else {
            list += FileChange(rel, before, after)
        }
        // 立刻落盘：崩在下一个文件之前，恢复时也能把这条撤掉
        flush(root)
    }

    private fun flush(root: File) {
        val id = opId ?: return
        val list = recording ?: return
        val body = JSONObject()
            .put("version", 1)
            .put("id", id)
            .put("kind", opKind)
            .put("label", opLabel)
            .put("at", opAt)
            .put("done", false)
            .put("changes", changesToJson(list))
        writeRaw(journalFile(root, id), body.toString())
    }

    private suspend fun commitJournal(
        root: File,
        id: String,
        kind: String,
        label: String,
        changes: List<FileChange>,
    ) = withContext(Dispatchers.IO) {
        val real = changes.filterNot { it.before == it.after }
        if (real.isEmpty()) {
            journalFile(root, id).delete()
            return@withContext
        }
        val record = OpRecord(id, kind, label, opAt, true, real)
        save(root, record)
        finish(root, record, initial = true)
    }

    /** 跨文件写入先保存计划，最后成功替换 undo 文件才算整次提交。 */
    internal suspend fun merge(
        root: File,
        label: String,
        onProgress: (Int, Int) -> Unit,
        plan: () -> List<FileChange>,
    ): OpRecord = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
        mutex.withLock {
            synchronized(ArtworkCommands.mutationLock) {
                checkReady(root)
                val at = nextTime(root, strict = true)
                val changes = plan()
                check(changes.size >= 2 && changes.map { it.path }.distinct().size == changes.size)
                val rec = OpRecord(newId(), "merge", label, at, true, changes)
                check(!recordFile(root, rec.id).exists()) { "操作编号重复，请重试" }
                transact(root, rec, initial = true, onProgress)
                rec
            }
        }
    }

    /** 完成记录按逻辑顺序排列。重做总是最后撤销的那一步，不能越过前置操作。 */
    fun history(root: File): List<OpRecord> = records(root, strict = false)

    private fun records(root: File, strict: Boolean): List<OpRecord> {
        val dir = undoDir(root)
        val files = if (strict) dir.jsonRecords(optional = true) else
            dir.listFiles { f -> f.isFile && f.extension == "json" }.orEmpty().toList()
        return files.mapNotNull { file ->
            val result = runCatching {
                parse(file.readText()).also { check(it.id == file.nameWithoutExtension) }
            }
            if (strict) result.getOrThrow() else result.getOrNull()
        }.sortedWith(compareByDescending<OpRecord> { it.at }.thenByDescending { it.id })
    }

    private fun nextTime(root: File, strict: Boolean = false): Long =
        maxOf(System.currentTimeMillis(), (records(root, strict).firstOrNull()?.at ?: 0) + 1)

    /** 永久删除后无法再完整回放的步骤。只处理确实涉及该槽或该版本的记录。 */
    internal fun affectedByPurge(root: File, entries: List<TrashEntry>): Set<String> {
        val slots = entries.filterIsInstance<TrashEntry.Slot>().map { it.t.id }
            .filter { java.nio.file.Files.notExists(artworkFile(root, it).toPath()) }.toSet()
        val versions = entries.filterIsInstance<TrashEntry.Version>().map { it.v.artId to it.v.ver.id }.toSet()
        if (slots.isEmpty() && versions.isEmpty()) return emptySet()
        return records(root, strict = true).filter { rec ->
            rec.changes.any change@{ c ->
                if (!c.path.startsWith("meta/artworks/")) return@change false
                val id = File(c.path).nameWithoutExtension
                if (id in slots) return@change true
                if (versions.isEmpty() && rec.kind != "merge") return@change false
                listOfNotNull(c.before, c.after).any snapshot@{ raw ->
                    val art = parseArt(raw) ?: return@snapshot false
                    art.versions.any { (id to it.id) in versions } ||
                        (rec.kind == "merge" && art.links.any { it.targetId in slots })
                }
            }
        }.mapTo(linkedSetOf()) { it.id }
    }

    internal fun invalidate(root: File, ids: Set<String>): Boolean =
        ids.all { recordFile(root, it.checkedId()).delete() }

    private fun trim(root: File) {
        val all = history(root)
        val latest = all.firstOrNull { it.done }
        val branch = all.filter { it.done || latest == null || it.at > latest.at }
        val keep = branch.take(KEEP).mapTo(hashSetOf()) { it.id }
        for (r in all) {
            if (r.id !in keep && !recordFile(root, r.id).delete()) {
                VaultLog.w("GaoCangIO", "历史清理未完成，稍后重试")
            }
        }
    }

    fun redoTarget(history: List<OpRecord>): OpRecord? {
        val last = history.firstOrNull { it.done }
        return history.lastOrNull { !it.done && (last == null || it.at > last.at) }
    }

    fun canUndo(r: OpRecord, history: List<OpRecord>): Boolean =
        r.done && history.firstOrNull { it.done }?.id == r.id

    fun canRedo(r: OpRecord, history: List<OpRecord>): Boolean =
        !r.done && redoTarget(history)?.id == r.id

    suspend fun undoLatest(root: File, onBlocked: (String) -> Unit = {}): OpRecord? =
        replay(root, false, null, onBlocked)

    suspend fun redoLatest(root: File, onBlocked: (String) -> Unit = {}): OpRecord? =
        replay(root, true, null, onBlocked)

    /** 撤销条携带操作 ID，校验和回放在同一把锁里。 */
    suspend fun undoIfLatest(root: File, id: String, onBlocked: (String) -> Unit = {}): OpRecord? =
        replay(root, false, id, onBlocked)

    private suspend fun replay(
        root: File, redo: Boolean, expectedId: String?, onBlocked: (String) -> Unit,
    ): OpRecord? = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
        mutex.withLock {
            synchronized(ArtworkCommands.mutationLock) {
                runCatching {
                    checkReady(root)
                    val all = records(root, strict = true)
                    val target = (if (redo) redoTarget(all) else all.firstOrNull { it.done })
                        ?: return@runCatching null
                    if (expectedId != null && target.id != expectedId) return@runCatching null
                    transact(root, target.copy(done = redo), initial = false) { _, _ -> }
                    target
                }.getOrElse {
                    onBlocked(it.message ?: "无法核验历史，已停止操作")
                    null
                }
            }
        }
    }

    private fun transact(
        root: File, record: OpRecord, initial: Boolean, progress: (Int, Int) -> Unit,
    ) {
        val tx = JournalTransaction.prepare(root, record, initial)
        val journal = journalFile(root, record.id)
        // 这里的 changes 依实际执行方向存储。撤销过程被中断时，应回到撤销开始之前。
        val wal = encode(record.copy(changes = tx)).put("transaction", true).put("initial", initial)
        val text = wal.toString()
        check(writeRawAtomic(journal, text, durable = true) && journal.readText() == text) {
            "无法保存操作前的保护记录，未更改稿件"
        }
        try {
            JournalTransaction.apply(root, tx, record.kind == "merge", progress)
            save(root, record)
        } catch (failure: Throwable) {
            try {
                JournalTransaction.rollback(root, tx)
                check(journal.delete())
            } catch (rollback: Throwable) {
                blockedRoots.add(root.absolutePath)
                failure.addSuppressed(rollback)
                throw IllegalStateException("未完成恢复，已保留保护记录。请重新打开稿库核验", failure)
            }
            throw failure
        }
        finish(root, record, initial)
    }

    private fun finish(root: File, record: OpRecord, initial: Boolean) {
        // 到这里提交已生效。清理失败不能反过来回滚成功的写入。
        val f = journalFile(root, record.id)
        if (f.exists() && !f.delete()) VaultLog.w("GaoCangIO", "将在下次启动时清理已提交的操作")
        if (initial) {
            runCatching { trim(root) }.onFailure { VaultLog.w("GaoCangIO", "历史清理未完成") }
            runCatching { onDone?.invoke(record) }
        }
    }

    private val blockedRoots = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun isBlocked(root: File): Boolean = root.absolutePath in blockedRoots

    internal fun recoveryPending(root: File): Boolean = isBlocked(root) || runCatching {
        journalDir(root).jsonRecords(optional = true).isNotEmpty()
    }.getOrDefault(true)

    private fun checkReady(root: File) {
        check(!recoveryPending(root)) { "有未完成的写入，请重新打开稿库核验" }
    }

    /** 兼容旧日志。若已写入对应完成状态，说明只差清理日志，不能再回滚一次。 */
    suspend fun recover(root: File): Int = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
        mutex.withLock {
            synchronized(ArtworkCommands.mutationLock) {
                var restored = 0
                runCatching {
                    for (f in journalDir(root).jsonRecords(optional = true)) {
                        val raw = f.readText()
                        val pending = parse(raw)
                        check(f.nameWithoutExtension == pending.id)
                        val target = recordFile(root, pending.id)
                        val saved = if (java.nio.file.Files.notExists(target.toPath())) null else parse(target.readText())
                        val v2 = JSONObject(raw).optBoolean("transaction")
                        val committed = saved != null && saved.id == pending.id && saved.at == pending.at &&
                            saved.kind == pending.kind && (!v2 || saved.done == pending.done)
                        if (!committed) {
                            check(saved == null || (v2 && saved.id == pending.id && saved.at == pending.at))
                            JournalTransaction.rollback(root, pending.changes)
                            restored++
                        }
                        check(f.delete()) { "无法移除已处理的保护记录" }
                    }
                    blockedRoots.remove(root.absolutePath)
                    trim(root)
                }.onFailure {
                    blockedRoots.add(root.absolutePath)
                    VaultLog.e("GaoCangIO", "上次写入尚未恢复，已保留现场", it)
                }
                restored
            }
        }
    }

    private fun encode(rec: OpRecord): JSONObject = JSONObject()
        .put("version", 1)
        .put("id", rec.id)
        .put("kind", rec.kind)
        .put("label", rec.label)
        .put("at", rec.at)
        .put("done", rec.done)
        .put("changes", changesToJson(rec.changes))

    private fun save(root: File, rec: OpRecord) {
        check(writeRawAtomic(recordFile(root, rec.id), encode(rec).toString(), durable = rec.kind == "merge")) {
            "无法保存操作历史"
        }
    }

    private fun changesToJson(list: List<FileChange>): JSONArray = JSONArray().also { arr ->
        list.forEach { c ->
            arr.put(
                JSONObject()
                    .put("path", c.path)
                    .put("before", c.before ?: JSONObject.NULL)
                    .put("after", c.after ?: JSONObject.NULL)
            )
        }
    }

    private fun parse(text: String): OpRecord {
        val o = JSONObject(text)
        val arr = o.getJSONArray("changes")
        fun original(c: JSONObject, key: String): String? {
            require(c.has(key))
            if (c.isNull(key)) return null
            require(c.get(key) is String)
            return c.getString(key) // 原文的首尾空白也是回滚的一部分
        }
        val changes = (0 until arr.length()).map { i ->
            val c = arr.getJSONObject(i)
            FileChange(checkNotNull(c.strOrNull("path")), original(c, "before"), original(c, "after"))
        }
        check(changes.isNotEmpty() && changes.map { it.path }.distinct().size == changes.size)
        return OpRecord(
            id = checkNotNull(o.strOrNull("id")).checkedId(),
            kind = o.getString("kind"),
            label = o.getString("label"),
            at = o.getLong("at"),
            done = o.getBoolean("done"),
            changes = changes,
        )
    }

    private fun writeRaw(f: File, text: String): Boolean = writeRawAtomic(f, text)
}
