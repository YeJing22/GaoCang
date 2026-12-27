package com.yejing.artvault

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.attribute.BasicFileAttributes
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

enum class BackupKind(val label: String) {
    AUTO("自动备份"), MANUAL("手动备份"), BEFORE("恢复前备份"), UNDO("撤回前备份"), EXPORT("手动另存");

    val portable get() = this == MANUAL || this == EXPORT
}

/** 恢复前备份中只登记这一次操作要替换的记录和预期结果，绝不整库展开 ZIP。 */
internal data class RepairGuard(val id: String, val before: String, val after: String)

class VaultBackup internal constructor(
    val file: File,
    val kind: BackupKind,
    val at: Long,
    val fileCount: Int,
    val size: Long,
    internal val guard: RepairGuard?,
) {
    val repairedId: String? get() = guard?.id
}

data class BackupList(val copies: List<VaultBackup>, val unreadable: Int)

internal fun ByteArray.recordDigest() = MessageDigest.getInstance("SHA-256").digest(this).toHexString()
private const val MANIFEST = "gaocang-backup.json"
private const val DAY = 86_400_000L
private val safeName = Regex("""gc-(auto|manual|before|undo|export)-[0-9A-HJKMNP-TV-Z]{26}\.zip""")
private val digestFormat = Regex("[a-f0-9]{64}")
private val backupLock = Mutex()

/** 保护边界包括目录本身。禁止跟随重定向的元数据、备份目录和归档成员。 */
internal fun File.safeDirectory(): File = apply {
    check(Files.isDirectory(toPath(), NOFOLLOW_LINKS)) { "目录不存在或无法安全读取" }
}

internal fun File.createChildDirectory(name: String): File {
    safeDirectory()
    val dir = File(this, name)
    if (Files.notExists(dir.toPath(), NOFOLLOW_LINKS)) dir.mkdir()
    return dir.safeDirectory()
}

private fun ZipFile.readMember(entry: ZipEntry): ByteArray {
    // 只把索引和选中的单份记录放进内存，其余文件均逐流处理。
    check(entry.size in 0..16_777_216L) { "单份记录过大，已保留备份，请在电脑上核对" }
    val bytes = ByteArray(entry.size.toInt())
    getInputStream(entry).use { input ->
        java.io.DataInputStream(input).readFully(bytes)
        check(input.read() == -1)
    }
    return bytes
}

private data class BackupIndex(val copy: VaultBackup, val hashes: Map<String, String>)
private data class FileMark(val size: Long, val modified: Long, val key: Any?)

/**
 * 自动和恢复前备份按稿库分开放在本机私有目录；只有用户主动创建的手动备份放在稿库的独立文件夹。
 * 全部备份逐字节保存 meta。不会读取原图，不把缓存、日志或其他备份打包进去。
 */
class VaultBackups(val root: File, private val privateBase: File) {
    private val key = root.absolutePath.toByteArray().recordDigest()
    val manualDirectory get() = File(root, "稿仓备份")

    private fun directory(manual: Boolean, create: Boolean): File? {
        var dir = (if (manual) root else privateBase).safeDirectory()
        val path = if (manual) listOf("稿仓备份") else listOf("vault-backups", key)
        for (part in path) {
            val child = File(dir, part)
            if (!create && Files.notExists(child.toPath(), NOFOLLOW_LINKS)) return null
            dir = if (create) dir.createChildDirectory(part) else child.safeDirectory()
        }
        return dir
    }

    private fun enumerate(): Map<String, FileMark> {
        val meta = File(root.safeDirectory(), "meta").safeDirectory()
        File(meta, "artworks").safeDirectory()
        val files = sortedMapOf<String, FileMark>()
        fun collect(dir: File) {
            for (child in checkNotNull(dir.safeDirectory().listFiles()) { "无法读取元数据目录" }) {
                val attr = Files.readAttributes(child.toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                check(!attr.isSymbolicLink && child.canonicalFile.parentFile == dir.canonicalFile) { "元数据路径异常" }
                if (attr.isDirectory) collect(child) else {
                    check(attr.isRegularFile && '\\' !in child.name) { "元数据目录包含异常文件" }
                    val path = child.relativeTo(root).invariantSeparatorsPath
                    files[path] = FileMark(attr.size(), attr.lastModifiedTime().toMillis(), attr.fileKey())
                }
            }
        }
        collect(meta)
        return files
    }

    private fun index(file: File, zip: ZipFile): BackupIndex {
        val json = JSONObject(zip.readMember(checkNotNull(zip.getEntry(MANIFEST))).strictText())
        check(json.getInt("version") == 1 && json.strOrNull("vault") == key) { "备份不属于当前稿库" }
        // 另存的是原 ZIP 的字节副本。任何外部文件都不能当作可撤回的本机保护记录。
        val kind = if (file.name.startsWith("gc-export-")) BackupKind.EXPORT else BackupKind.valueOf(json.getString("kind"))
        check(file.name.startsWith("gc-${kind.name.lowercase()}-") && safeName.matches(file.name))
        check(file.parentFile == directory(kind.portable, false))
        val members = json.getJSONObject("files")
        check(members.length() + 1 == zip.size())
        val hashes = members.keys().asSequence().associateWith { path ->
            check(path.startsWith("meta/") && '\\' !in path &&
                path.split('/').none { it.isBlank() || it == "." || it == ".." })
            check(zip.getEntry(path)?.isDirectory == false)
            members.getString(path).also { check(digestFormat.matches(it)) }
        }
        val guard = if (kind == BackupKind.BEFORE || kind == BackupKind.UNDO) {
            val id = checkNotNull(json.strOrNull("art_id")).checkedId()
            val before = hashes.getValue("meta/artworks/$id.json")
            val after = json.getString("after")
            check(digestFormat.matches(after) && before != after)
            RepairGuard(id, before, after)
        } else null
        return BackupIndex(VaultBackup(file, kind, json.getLong("created"), hashes.size, file.length(), guard), hashes)
    }

    private inline fun <T> open(copy: VaultBackup, block: (ZipFile, BackupIndex) -> T): T {
        check(copy.file.parentFile == directory(copy.kind.portable, false))
        check(Files.isRegularFile(copy.file.toPath(), NOFOLLOW_LINKS) && copy.size == copy.file.length())
        return ZipFile(copy.file).use { zip ->
            val idx = index(copy.file, zip)
            check(idx.copy.at == copy.at && idx.copy.kind == copy.kind && idx.copy.guard == copy.guard)
            block(zip, idx)
        }
    }

    internal fun catalog(includeManual: Boolean): BackupList {
        val result = mutableListOf<VaultBackup>()
        var bad = 0
        for (manual in if (includeManual) listOf(false, true) else listOf(false)) {
            val dir = try { directory(manual, false) } catch (_: Exception) { bad++; null } ?: continue
            val files = dir.listFiles()
            if (files == null) { bad++; continue }
            for (file in files.filter { safeName.matches(it.name) }) {
                try {
                    check(Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS))
                    result += ZipFile(file).use { index(file, it).copy }
                } catch (_: Exception) { bad++ }
            }
        }
        return BackupList(result.sortedByDescending { it.at }, bad)
    }

    suspend fun list(): BackupList = withContext(Dispatchers.IO) { catalog(true) }

    /** 五步历史会轮换，打开恢复后的稿库也会刷新缓存。先单独保留这两类易失来源。 */
    internal fun retainRecords(id: String, candidates: List<RescueCandidate>) {
        for (row in candidates) {
            if (row.source !in setOf(RescueSource.HISTORY, RescueSource.CACHE)) continue
            check(row.art.id == id)
            val dir = checkNotNull(directory(false, true)).createChildDirectory("records").createChildDirectory(id.checkedId())
            val file = File(dir, "${row.source.name}-${row.raw.toByteArray().recordDigest()}.json")
            if (Files.notExists(file.toPath(), NOFOLLOW_LINKS)) {
                check(writeRawAtomic(file, row.raw, durable = true)) { "无法保留历史来源，已停止恢复" }
            }
            check(file.readRescueBytes().strictText() == row.raw) { "留存的历史来源无法核验" }
        }
    }

    internal fun retainedRecords(id: String, visit: (RescueSource, File, String) -> Unit) {
        val home = directory(false, false) ?: return
        val records = File(home, "records")
        if (Files.notExists(records.toPath(), NOFOLLOW_LINKS)) return
        val dir = File(records.safeDirectory(), id.checkedId())
        if (Files.notExists(dir.toPath(), NOFOLLOW_LINKS)) return
        for (file in dir.safeDirectory().jsonRecords()) {
            val source = RescueSource.valueOf(file.name.substringBefore('-'))
            check(source == RescueSource.HISTORY || source == RescueSource.CACHE)
            val data = file.readRescueBytes()
            check(file.nameWithoutExtension.substringAfter('-') == data.recordDigest())
            visit(source, file, data.strictText())
        }
    }

    internal fun artwork(copy: VaultBackup, id: String): ByteArray? = open(copy) { zip, idx ->
        val path = "meta/artworks/${id.checkedId()}.json"
        val digest = idx.hashes[path] ?: return@open null
        val bytes = zip.readMember(checkNotNull(zip.getEntry(path)))
        check(bytes.recordDigest() == digest) { "备份中的稿件校验失败" }
        bytes
    }

    suspend fun verify(copy: VaultBackup) = withContext(Dispatchers.IO) {
        open(copy) { zip, idx -> verifyContents(zip, idx.hashes) }
    }

    private fun verifyContents(zip: ZipFile, hashes: Map<String, String>) {
        for ((path, hash) in hashes) {
            val entry = checkNotNull(zip.getEntry(path))
            check(sha256OfStream(zip.getInputStream(entry)) == hash) { "备份内容未通过校验" }
        }
    }

    suspend fun manual(): VaultBackup = withContext(Dispatchers.IO) {
        backupLock.withLock { create(BackupKind.MANUAL, System.currentTimeMillis(), null) }
    }

    /** 另存用户选定的旧快照，不读取当前稿件，也不覆盖任何现有备份。 */
    suspend fun export(copy: VaultBackup): VaultBackup = withContext(Dispatchers.IO) {
        require(!copy.kind.portable)
        backupLock.withLock {
            val dir = checkNotNull(directory(true, true))
            val output = File(dir, "gc-export-${newId()}.zip")
            val tmp = File(dir, "${output.name}.tmp")
            check(Files.notExists(output.toPath(), NOFOLLOW_LINKS) && tmp.createNewFile())
            try {
                val expected = open(copy) { _, index -> index.hashes }
                Files.newInputStream(copy.file.toPath(), NOFOLLOW_LINKS).use { input ->
                    FileOutputStream(tmp).use { out ->
                        check(input.copyTo(out) == copy.size)
                        out.fd.sync()
                    }
                }
                ZipFile(tmp).use { zip ->
                    val idx = index(output, zip)
                    check(idx.copy.at == copy.at && idx.hashes == expected)
                    verifyContents(zip, expected)
                }
                currentCoroutineContext().ensureActive()
                check(replaceFileAtomic(tmp, output)) { "无法另存备份，请检查目录权限和空间" }
                VaultBackup(output, BackupKind.EXPORT, copy.at, copy.fileCount, output.length(), null)
            } finally {
                if (tmp.exists()) tmp.delete()
            }
        }
    }

    internal suspend fun protect(guard: RepairGuard, rollback: Boolean): VaultBackup = withContext(Dispatchers.IO) {
        backupLock.withLock {
            create(if (rollback) BackupKind.UNDO else BackupKind.BEFORE, System.currentTimeMillis(), guard)
        }
    }

    /** 只在使用稿库时尝试。没有新内容不重复打包，异常数据不轮换掉正常快照。 */
    suspend fun automatic(now: Long = System.currentTimeMillis()): VaultBackup? = withContext(Dispatchers.IO) {
        backupLock.withLock {
            val auto = catalog(false).copies.filter { it.kind == BackupKind.AUTO }
            val previous = auto.firstOrNull()
            if (previous != null && now - previous.at in 0 until DAY) return@withLock null
            check(!OperationJournal.recoveryPending(root) && syncConflicts(root).isEmpty()) { "资料尚未核验，已暂停自动备份" }
            val marks = enumerate()
            if (marks.isEmpty()) return@withLock null
            if (previous != null && runCatching {
                    open(previous) { zip, idx ->
                        val same = idx.hashes.keys == marks.keys &&
                            idx.hashes.all { (path, sha) -> fileDigest(File(root, path)) == sha }
                        if (same) verifyContents(zip, idx.hashes)
                        same
                    }
                }.getOrDefault(false)) return@withLock null
            val saved = create(BackupKind.AUTO, now, null)
            // 仅轮换自动备份。损坏的旧包也不计入可用份数。
            var kept = 1
            for (old in auto) {
                if (runCatching { open(old) { zip, idx -> verifyContents(zip, idx.hashes) } }.isSuccess) {
                    if (++kept > 7) old.file.delete()
                }
            }
            saved
        }
    }

    private suspend fun create(kind: BackupKind, now: Long, guard: RepairGuard?): VaultBackup {
        val before = enumerate()
        val dir = checkNotNull(directory(kind.portable, true))
        val output = File(dir, "gc-${kind.name.lowercase()}-${newId()}.zip")
        val tmp = File(dir, "${output.name}.tmp")
        val hashes = linkedMapOf<String, String>()
        check(Files.notExists(output.toPath(), NOFOLLOW_LINKS) && tmp.createNewFile())
        try {
            FileOutputStream(tmp).use { stream ->
                ZipOutputStream(stream).use { zip ->
                    for ((path, mark) in before) {
                        currentCoroutineContext().ensureActive()
                        val file = File(root, path)
                        check(Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS))
                        zip.putNextEntry(ZipEntry(path).apply { time = mark.modified })
                        val digest = MessageDigest.getInstance("SHA-256")
                        DigestInputStream(Files.newInputStream(file.toPath(), NOFOLLOW_LINKS), digest).use {
                            check(it.copyTo(zip) == mark.size) { "备份期间文件大小发生变化" }
                        }
                        zip.closeEntry()
                        hashes[path] = digest.digest().toHexString()
                    }
                    if (guard != null) check(hashes["meta/artworks/${guard.id}.json"] == guard.before) { "异常文件已变化，请重新体检" }
                    val manifest = JSONObject().put("version", 1).put("vault", key).put("kind", kind.name)
                        .put("created", now).put("files", JSONObject(hashes))
                    if (guard != null) manifest.put("art_id", guard.id).put("after", guard.after)
                    zip.putNextEntry(ZipEntry(MANIFEST))
                    zip.write(manifest.toString().toByteArray())
                    zip.closeEntry()
                    zip.finish()
                    zip.flush()
                    stream.fd.sync()
                }
            }
            ZipFile(tmp).use { zip ->
                val idx = index(output, zip)
                check(idx.hashes == hashes && idx.copy.guard == guard)
                verifyContents(zip, hashes)
            }
            if (kind == BackupKind.AUTO) {
                for (path in hashes.keys.filter { it.endsWith(".json") }) {
                    val file = File(root, path)
                    val text = file.readBytes().strictText()
                    if (file.parentFile == ArtworkCommands.dir(root)) {
                        normalizedForRescue(JSONObject(text), checkedArt(text, file.nameWithoutExtension))
                    }
                    else if (file.name == "filter_presets.json") check(MetaDocument.open(file).valid)
                    else JSONObject(text)
                }
                visitTrashRecords(root, slot = {}, version = { _, _ -> })
                ReferenceSources(root)
            }
            for ((path, digest) in hashes) {
                currentCoroutineContext().ensureActive()
                val file = File(root, path)
                check(Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && fileDigest(file) == digest) {
                    "备份期间资料已变化，请重试"
                }
            }
            check(before == enumerate() && !OperationJournal.isWriting(root)) { "稿库正在变化，请稍后再试" }
            if (kind != BackupKind.MANUAL) check(!OperationJournal.recoveryPending(root) && syncConflicts(root).isEmpty())
            currentCoroutineContext().ensureActive()
            check(replaceFileAtomic(tmp, output)) { "无法保存备份，请检查剩余空间" }
            return VaultBackup(output, kind, now, hashes.size, output.length(), guard)
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }
}
