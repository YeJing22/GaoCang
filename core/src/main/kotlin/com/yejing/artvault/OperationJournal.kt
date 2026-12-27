package com.yejing.artvault

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asContextElement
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
    var onDone: ((File, OpRecord) -> Unit)? = null

    private val mutex = Mutex()

    // 仅当前命令及其结构化子协程参与录制。线程切换由 asContextElement 传递，
    // 详情页另外发起的星标、参考和后台维护不会混入本次撤销。
    private class Recording(val root: File, val record: OpRecord) {
        val steps = mutableListOf<Pair<File, FileChange>>()
        val changes = linkedMapOf<String, FileChange>()
        val reload = linkedMapOf<Any, () -> Unit>()
        var failed = false
        var rollbackOnly = false
    }
    private val recording = ThreadLocal<Recording?>()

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

    /** 同一命令中调用更小的命令时沿用外层日志，不再申请互斥锁。 */
    suspend fun <T> run(root: File, kind: String, label: String, block: suspend () -> T): T {
        recording.get()?.let {
            check(it.root.absoluteFile == root.absoluteFile) { "操作期间稿库已切换" }
            return block()
        }
        return withContext(kotlinx.coroutines.NonCancellable) {
            mutex.withLock {
                val op = withContext(Dispatchers.IO) {
                    checkReady(root)
                    val id = newId()
                    check(!recordFile(root, id).exists()) { "操作编号重复，请重试" }
                    Recording(root, OpRecord(id, kind, label, nextTime(root), true, emptyList()))
                }
                writingRoot = root.absoluteFile
                try {
                    val result = withContext(recording.asContextElement(op) + artworkChecks(root)) { block() }
                    withContext(Dispatchers.IO) {
                        synchronized(ArtworkCommands.mutationLock) {
                            check(!op.failed) { "未能保存恢复记录，本次修改已停止" }
                            if (op.rollbackOnly || (result is Boolean && !result)) rollbackSteps(op)
                            else commitJournal(op)
                        }
                    }
                    result
                } catch (failure: Throwable) {
                    withContext(Dispatchers.IO) {
                        synchronized(ArtworkCommands.mutationLock) {
                            runCatching { rollbackSteps(op) }.onFailure {
                                blockedRoots.add(root.absolutePath)
                                failure.addSuppressed(it)
                            }
                        }
                    }
                    if (isBlocked(root)) VaultLog.e("GaoCangRecovery", "操作回滚未完成", failure)
                    else VaultLog.failure("操作事务回滚", failure)
                    throw failure
                } finally {
                    writingRoot = null
                }
            }
        }
    }

    /** 命令可以返回具体失败原因，同时要求撤销本次创建的实体。零引用删除仍是合法成功。 */
    internal fun requestRollback() {
        checkNotNull(recording.get()).rollbackOnly = true
    }

    internal fun isRecording() = recording.get() != null

    /** 成功发布过内存快照的实体仓库，在磁盘回滚之后各刷新一次。 */
    internal fun onRollback(owner: Any, reload: () -> Unit) {
        val op = recording.get() ?: return
        synchronized(op) { op.reload[owner] = reload }
    }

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

    /**
     * 每个步骤先写独立保护记录，再替换业务文件。批量赋值只写入新增步骤，
     * 同一文件多次变化保留中间态以便崩溃回滚，最终历史只留首尾。
     */
    internal fun guardedWrite(file: File, after: String?, action: () -> Boolean): Boolean {
        val op = recording.get() ?: return action()
        val root = op.root
        val path = runCatching { file.relativeTo(root).invariantSeparatorsPath }.getOrNull()
        if (path == null || !path.startsWith("meta/") || "/.trash/" in path) return action()
        return synchronized(ArtworkCommands.mutationLock) {
            if (op.failed || isBlocked(root)) return@synchronized false
            val target = JournalTransaction.file(root, path)
            val before = JournalTransaction.read(target)
            val previous = op.changes[path]
            if (previous != null && previous.after != before) {
                op.failed = true
                return@synchronized false
            }
            if (before == after) return@synchronized true
            val change = FileChange(path, before, after)
            val index = op.steps.size
            val wal = stepFile(root, op.record.id, index)
            val text = encode(op.record.copy(changes = listOf(change), done = false))
                .put("step", index).toString()
            if (!runCatching { !wal.exists() && writeRawAtomic(wal, text, durable = true) && wal.readText() == text }.getOrDefault(false)) {
                op.failed = true
                return@synchronized false
            }
            op.steps += wal to change
            val applied = runCatching {
                JournalTransaction.read(target) == before && action() && JournalTransaction.read(target) == after
            }.getOrDefault(false)
            if (!applied) {
                // 某一项失败但原文完整时，可由批量赋值保留其他成功项。
                if (runCatching { JournalTransaction.read(target) == before && wal.delete() }.getOrDefault(false)) op.steps.removeAt(index)
                else op.failed = true
                return@synchronized false
            }
            op.changes[path] = if (previous == null) change else previous.copy(after = after)
            true
        }
    }

    private fun stepFile(root: File, id: String, index: Int) = File(journalDir(root), "$id.$index.json")

    private fun rollbackSteps(op: Recording) {
        while (op.steps.isNotEmpty()) {
            val (wal, change) = op.steps.last()
            JournalTransaction.rollback(op.root, listOf(change))
            check(wal.delete()) { "未能移除已回滚的记录" }
            op.steps.removeAt(op.steps.lastIndex)
        }
        op.reload.values.forEach { reload -> reload() }
        op.reload.clear()
    }

    private fun commitJournal(op: Recording) {
        val real = op.changes.values.filterNot { it.before == it.after }
        checkOperationConflicts(op.root, real)
        check(real.all { JournalTransaction.read(JournalTransaction.file(op.root, it.path)) == it.after }) {
            "保存期间资料已变化，请核对同步状态"
        }
        val saved = op.record.copy(changes = real)
        if (real.isNotEmpty()) save(op.root, saved)
        // undo 写入后即已提交。剩余分段由恢复入口识别为已提交，不再回滚。
        for ((f, _) in op.steps.asReversed()) {
            if (!f.delete()) {
                VaultLog.w("GaoCangIO", "将在下次启动时清理已完成的保护记录")
                break
            }
        }
        if (real.isNotEmpty()) finish(op.root, saved, initial = true)
    }

    /** 跨文件写入先保存计划，最后成功替换 undo 文件才算整次提交。 */
    internal suspend fun merge(
        root: File,
        label: String,
        onProgress: (Int, Int) -> Unit,
        plan: () -> List<FileChange>,
    ): OpRecord = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO + artworkChecks(root)) {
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

    /** 救援只读本机、已完整发布的历史。不能把进行中的分段当成一份已提交的记录。 */
    internal fun rescueHistory(root: File): List<OpRecord> {
        val local = journalRootResolver(root)
        if (java.nio.file.Files.notExists(local.toPath())) return emptyList()
        local.safeDirectory()
        val dir = undoDir(root)
        if (java.nio.file.Files.notExists(dir.toPath())) return emptyList()
        dir.safeDirectory()
        return records(root, strict = true)
    }

    private fun records(root: File, strict: Boolean): List<OpRecord> {
        val dir = undoDir(root)
        val files = if (strict) dir.jsonRecords(optional = true) else
            dir.listFiles { f -> f.isFile && f.extension == "json" }.orEmpty().toList()
        return files.mapNotNull { file ->
            val result = runCatching {
                val text = if (strict) file.readBytes().strictText() else file.readText()
                parse(text).also { check(it.id == file.nameWithoutExtension) }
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
    ): OpRecord? = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO + artworkChecks(root)) {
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
                    VaultLog.failure(if (redo) "重做" else "撤销", it)
                    onBlocked(it.message ?: "无法核验历史，已停止操作")
                    null
                }
            }
        }
    }

    private fun transact(
        root: File, record: OpRecord, initial: Boolean, progress: (Int, Int) -> Unit,
    ) {
        checkOperationConflicts(root, record.changes)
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
            checkOperationConflicts(root, tx)
            save(root, record)
        } catch (failure: Throwable) {
            try {
                JournalTransaction.rollback(root, tx)
                check(journal.delete())
            } catch (rollback: Throwable) {
                blockedRoots.add(root.absolutePath)
                failure.addSuppressed(rollback)
                throw VaultFailure(VaultProblem.RECOVERY, "未完成恢复，已保留保护记录。请重新打开稿库核验", failure)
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
            runCatching { onDone?.invoke(root, record) }
        }
    }

    private val blockedRoots = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun isBlocked(root: File): Boolean = root.absolutePath in blockedRoots
    private val blockedTraces = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun blockedTrace(root: File): String? = blockedTraces[root.absolutePath]

    // mutex 保证同一时刻至多一个本机操作正在录制或回放。它产生的日志无需等下次启动，
    // 其他未核验的日志则须拦下直写入口（例如独立星标、补系统分类）。
    @Volatile private var writingRoot: File? = null

    internal fun isWriting(root: File) = writingRoot == root.absoluteFile

    /** 单件救援与合并、回放共用互斥锁。完整备份在调用前已保存并回读，日志落盘后才允许写入。 */
    internal suspend fun installRescue(root: File, write: RescueWrite,
        recheck: () -> Set<String> = { emptySet() }, verify: () -> Unit = {}) =
        withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
            mutex.withLock {
                synchronized(ArtworkCommands.mutationLock) {
                    checkReady(root)
                    check(syncConflicts(root).isEmpty()) { "请先核对同步冲突" }
                    write.validate(root)
                    val local = journalRootResolver(root)
                    if (java.nio.file.Files.notExists(local.toPath())) local.mkdirs()
                    local.safeDirectory().createChildDirectory("journal")
                    val opId = "rescue-${newId()}"
                    val known = recheck()
                    if (!write.rollback) preserveRescueBlobs(root, opId, write, known)
                    val wal = journalFile(root, opId)
                    val text = write.marker(opId)
                    check(!wal.exists() && writeRawAtomic(wal, text, durable = true) && wal.readText() == text) {
                        "无法保存救援保护记录，未修改稿件"
                    }
                    try {
                        applyPrepared(root) { ArtworkCommands.commit(root, write) }
                        verify()
                        check(wal.readText() == text && verifyRescueMarker(root, wal, text) == write.guard.id)
                        check(rescueTarget(root, write.guard.id).readRescueBytes().contentEquals(write.after))
                    } catch (e: Throwable) {
                        try {
                            val actual = rescueTarget(root, write.guard.id).readRescueBytes()
                            if (!actual.contentEquals(write.before)) {
                                check(actual.contentEquals(write.after)) { "其他设备已更新稿件" }
                                applyPrepared(root) { ArtworkCommands.commit(root, write.reverse()) }
                            }
                            check(rescueTarget(root, write.guard.id).readRescueBytes().contentEquals(write.before))
                            check(wal.readText() == text && wal.delete())
                        } catch (rollback: Throwable) {
                            blockedRoots.add(root.absolutePath)
                            e.addSuppressed(rollback)
                            throw VaultFailure(VaultProblem.RECOVERY, "无法确认恢复结果，已保留备份和保护记录", e)
                        }
                        throw e
                    }
                    VaultChanges.afterRescue(root, write.guard.id)
                    if (!runCatching { wal.readText() == text && wal.delete() }.getOrDefault(false)) {
                        blockedRoots.add(root.absolutePath)
                        throw VaultFailure(VaultProblem.RECOVERY, "文件已替换，保护记录仍需核验，请重新打开稿库")
                    }
                }
            }
        }

    /** 完整计划已经落盘。仅在执行这些步骤期间允许提交本次日志保护的稿件。 */
    internal fun applyPrepared(root: File, block: () -> Unit) = synchronized(ArtworkCommands.mutationLock) {
        check(!isBlocked(root) && writingRoot == null) { "已有操作尚未完成" }
        writingRoot = root.absoluteFile
        try {
            block()
        } finally {
            writingRoot = null
        }
    }

    internal fun writable(root: File): Boolean {
        val owner = recording.get()?.root
        if (owner != null && owner.absoluteFile != root.absoluteFile) return false
        return if (writingRoot == root.absoluteFile) !isBlocked(root) else !recoveryPending(root)
    }

    internal fun recoveryPending(root: File): Boolean = isBlocked(root) || runCatching {
        journalDir(root).jsonRecords(optional = true).isNotEmpty()
    }.getOrDefault(true)

    private fun checkReady(root: File) {
        if (recoveryPending(root)) throw VaultFailure(VaultProblem.RECOVERY, "有未完成的写入，请重新打开稿库核验")
    }

    /** 兼容旧日志。若已写入对应完成状态，说明只差清理日志，不能再回滚一次。 */
    suspend fun recover(root: File): Int = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
        mutex.withLock {
            synchronized(ArtworkCommands.mutationLock) {
                var restored = 0
                runCatching {
                    val pendingFiles = journalDir(root).jsonRecords(optional = true)
                    for (marker in pendingFiles.filter(::isRescueMarker)) {
                        val original = marker.readBytes()
                        val id = verifyRescueMarker(root, marker, original.strictText())
                        check(!java.nio.file.Files.isSymbolicLink(marker.toPath()) &&
                            original.contentEquals(marker.readBytes()) && marker.delete()) { "未能移除已核验的救援记录" }
                        VaultChanges.afterRescue(root, id)
                        restored++
                    }
                    val files = pendingFiles.filterNot(::isRescueMarker)
                    val steps = files.filter { '.' in it.nameWithoutExtension }.groupBy { it.name.substringBefore('.') }
                    for ((id, parts) in steps) {
                        id.checkedId()
                        val records = parts.map { f ->
                            val raw = f.readText()
                            val index = JSONObject(raw).getInt("step")
                            val rec = parse(raw)
                            check(f == stepFile(root, id, index) && rec.id == id && rec.changes.size == 1 && !rec.done)
                            index to rec
                        }.sortedBy { it.first }
                        val first = records.first().second
                        val savedFile = recordFile(root, id)
                        val saved = if (java.nio.file.Files.notExists(savedFile.toPath())) null else parse(savedFile.readText())
                        if (saved != null) check(saved.id == id && saved.at == first.at && saved.kind == first.kind && saved.done)
                        records.forEachIndexed { i, (index, rec) ->
                            check(index == i && rec.at == first.at && rec.kind == first.kind && rec.label == first.label)
                        }
                        for ((index, rec) in records.asReversed()) {
                            if (saved == null) JournalTransaction.rollback(root, rec.changes)
                            check(stepFile(root, id, index).delete()) { "未能移除已处理的保护记录" }
                        }
                        if (saved == null) restored++
                    }
                    for (f in files.filterNot { '.' in it.nameWithoutExtension }) {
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
                    blockedTraces.remove(root.absolutePath)
                    trim(root)
                }.onFailure {
                    blockedRoots.add(root.absolutePath)
                    val failure = it
                    runCatching { blockedTraces[root.absolutePath] = failure.diagnosticTrace() }
                    VaultLog.e("GaoCangRecovery", "上次写入尚未恢复，已保留现场", it)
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
        val file = recordFile(root, rec.id)
        val text = encode(rec).toString()
        check(writeRawAtomic(file, text, durable = true)) {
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

}
