package com.yejing.artvault

import org.json.JSONObject
import java.io.File
import java.nio.file.Files

/** 同一次操作的写入计划。before 是实际盘上原文，after 在修改第一个文件前已确定。 */
internal object JournalTransaction {
    private const val ART_DIR = "meta/artworks/"

    fun file(root: File, path: String): File {
        require(path.startsWith("meta/") && '\\' !in path &&
            path.split('/').none { it.isEmpty() || it == "." || it == ".." || it == ".trash" }) { "操作记录的路径无效" }
        val f = File(root, path)
        check(f.canonicalFile.toPath().startsWith(root.canonicalFile.toPath()) && !Files.isSymbolicLink(f.toPath())) {
            "操作记录指向了库外文件"
        }
        return f
    }

    private fun avatar(f: File) = f.parentFile?.name == "avatars" && f.extension == "webp"

    internal fun read(f: File): String? = when {
        Files.notExists(f.toPath()) -> null
        avatar(f) -> java.util.Base64.getEncoder().encodeToString(f.readBytes())
        else -> f.readText()
    }

    private fun restore(f: File, data: String): Boolean =
        if (avatar(f)) writeBinaryAtomic(f) { it.write(java.util.Base64.getDecoder().decode(data)); true }
        else writeRawAtomic(f, data, durable = true)

    private fun artId(path: String): String? {
        if (!path.startsWith(ART_DIR) || !path.endsWith(".json")) return null
        return path.removePrefix(ART_DIR).removeSuffix(".json").checkedId()
    }

    // 连续撤销会经过 commit 规范化、刷新修订号。只允许这两项时间戳不同，其他键（含未知键）全部校验。
    private fun sameArtwork(actual: String?, expected: String?): Boolean {
        if (actual == null || expected == null) return actual == expected
        fun content(text: String): String {
            val o = JSONObject(text)
            o.remove("rev")
            o.remove("updated_at")
            ArtworkCommands.normalize(o)
            return o.toString()
        }
        return content(actual) == content(expected)
    }

    fun prepare(root: File, record: OpRecord, initial: Boolean): List<FileChange> {
        val tx = record.changes.map { change ->
            val id = artId(change.path)
            val f = file(root, change.path)
            val actual = read(f)
            val expected = if (record.done) change.before else change.after
            val next = if (record.done) change.after else change.before
            checkVault(actual == expected || (!initial && id != null && sameArtwork(actual, expected)),
                if (record.kind == "merge") VaultProblem.CHANGED else VaultProblem.METADATA) {
                "${f.name} 已有其他改动，为避免覆盖已停止"
            }
            val output = if (id != null && next != null) {
                val o = JSONObject(next)
                check(o.strOrNull("id") == id) { "历史记录 ID 不匹配" }
                ArtworkCommands.normalize(o)
                if (!initial && record.kind == "merge") {
                    val previousRev = actual?.let { JSONObject(it).optInt("rev", 1) } ?: 0
                    o.put("rev", Math.addExact(maxOf(previousRev, o.optInt("rev", 1)), 1))
                    o.put("updated_at", java.time.Instant.now().toString())
                }
                o.toString(2)
            } else next
            FileChange(change.path, actual, output)
        }
        if (record.kind == "merge") {
            check(tx.all { artId(it.path) != null }) { "合并记录包含异常文件" }
            checkMergeDependencies(root, tx)
        }
        return tx.sortedBy { it.after == null } // 所有保留和恢复的文件先写，确认后才移出来源
    }

    fun apply(root: File, tx: List<FileChange>, merge: Boolean, progress: (Int, Int) -> Unit) {
        OperationJournal.applyPrepared(root) {
            tx.forEachIndexed { i, change ->
                val f = file(root, change.path)
                checkVault(read(f) == change.before, if (merge) VaultProblem.CHANGED else VaultProblem.METADATA) { "${f.name} 已变化" }
                val id = artId(change.path)
                val next = change.after
                val ok = when {
                    next == null -> f.delete()
                    id != null -> ArtworkCommands.commit(
                        root, id, JSONObject(next), bumpRev = false, origText = change.before, durable = merge, createOnly = change.before == null,
                    )
                    else -> restore(f, next)
                }
                checkVault(ok && read(f) == next, VaultProblem.WRITE) { "${f.name} 未能完整写入" }
                if (id != null) VaultChanges.mark(root, id)
                progress(i + 1, tx.size)
            }
            checkVault(tx.all { read(file(root, it.path)) == it.after }, if (merge) VaultProblem.CHANGED else VaultProblem.METADATA) {
                "资料在提交前发生变化"
            }
        }
    }

    /** 只回滚确属本次操作的状态。遇到外部修改，保留日志等待处理。重复执行是安全的。 */
    fun rollback(root: File, tx: List<FileChange>) {
        val pending = tx.filter { change ->
            val actual = read(file(root, change.path))
            check(actual == change.before || actual == change.after) { "${change.path} 存在其他改动，已保留恢复记录" }
            actual != change.before
        }
        for (change in pending.sortedBy { it.before == null }) {
            val f = file(root, change.path)
            check(read(f) == change.after) { "还原期间资料发生变化" }
            val ok = change.before?.let { restore(f, it) } ?: f.delete()
            check(ok && read(f) == change.before) { "无法还原 ${f.name}" }
            artId(change.path)?.let { VaultChanges.mark(root, it) }
        }
    }
}
