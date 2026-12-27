package com.yejing.artvault

import org.json.JSONObject
import java.io.File
import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

interface VaultLogger {
    /** 只传固定操作名和可选的记录文件名，不传用户输入、目录或操作历史标题。 */
    fun failure(operation: String, error: Throwable, record: String?) {}
    fun d(tag: String, msg: String) {}
    fun w(tag: String, msg: String) {}
    fun e(tag: String, msg: String, err: Throwable? = null) {
        System.err.println("[$tag] $msg")
        err?.printStackTrace(System.err)
    }
}

object VaultLog {
    @Volatile
    var delegate: VaultLogger = object : VaultLogger {}

    fun d(tag: String, msg: String) = delegate.d(tag, msg)
    fun w(tag: String, msg: String) = delegate.w(tag, msg)
    fun e(tag: String, msg: String, err: Throwable? = null) = delegate.e(tag, msg, err)

    fun failure(operation: String, error: Throwable, record: String? = null) {
        if (error is java.util.concurrent.CancellationException) return
        // 诊断失败不能改变原操作的返回值、回滚或抛出的异常。
        runCatching { delegate.failure(operation, error, record) }
    }
}

/**
 * 跨平台（Linux/Android + Windows NTFS）安全原子替换。
 *
 * 铁律：**任何失败分支绝不先删原文件 [dst]**。
 * Windows 上 `File.renameTo(dst)` 在 `dst` 已存在时必返 `false`；
 * 这里走 NIO `Files.move(..., REPLACE_EXISTING, ATOMIC_MOVE)`（底层调用 `MoveFileExW` / `rename`），
 * 不支持原子移动的卷回退 `REPLACE_EXISTING`，并对 Windows 下 Syncthing/Defender 瞬时读锁做最多 3 次短退避重试。
 */
fun replaceFileAtomic(tmp: File, dst: File): Boolean {
    dst.parentFile?.mkdirs()
    val srcPath = tmp.toPath()
    val dstPath = dst.toPath()
    var lastErr: Throwable? = null
    for (attempt in 0 until 4) {
        try {
            try {
                Files.move(
                    srcPath,
                    dstPath,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(srcPath, dstPath, StandardCopyOption.REPLACE_EXISTING)
            }
            return true
        } catch (e: AccessDeniedException) {
            lastErr = e
            if (attempt < 3) {
                try {
                    Thread.sleep(20L * (attempt + 1))
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        } catch (t: Throwable) {
            lastErr = t
            break
        }
    }
    VaultLog.e("GaoCangIO", "replaceFileAtomic failed: ${dst.absolutePath}", lastErr)
    runCatching { tmp.delete() }
    return false
}

/**
 * 安全移动文件（用于移入回收站或隔离区）：优先原子移动，跨挂载点时回退「先复制校验大小一致、再删源」。
 */
fun moveFileSafe(src: File, dst: File): Boolean {
    if (!src.isFile) return false
    val srcLen = src.length()
    dst.parentFile?.mkdirs()
    val moved = runCatching {
        try {
            Files.move(
                src.toPath(),
                dst.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        true
    }.getOrDefault(false)
    if (moved) return true

    return runCatching {
        src.copyTo(dst, overwrite = true)
        if (dst.isFile && dst.length() == srcLen) {
            src.delete()
        } else {
            dst.delete()
            false
        }
    }.getOrDefault(false)
}

/** 事务保护记录和涉及的稿件在替换文件前强制刷出内容。其他缓存仍用原有轻量写法。 */
private fun writeTemporary(tmp: File, text: String, durable: Boolean) {
    if (!durable) return tmp.writeText(text, Charsets.UTF_8)
    tmp.outputStream().use { out ->
        out.write(text.toByteArray(Charsets.UTF_8))
        out.fd.sync()
    }
}

/**
 * 先写 .tmp 再原子替换，避免 Syncthing 读到半截 JSON。
 * 失败时绝不先删原文件；提交前由 [OperationJournal] 保存保护记录。
 */
fun writeJsonAtomic(f: File, o: JSONObject, durable: Boolean = false): Boolean {
    val parent = f.parentFile ?: return false
    parent.mkdirs()
    val text = o.toString(2)
    return OperationJournal.guardedWrite(f, text) { writeRawAtomic(f, text, durable) }
}

/** 在替换前核对来源。expected 为 null 代表新建，已有的文件绝不被新建覆盖。 */
internal fun writeJsonChecked(f: File, o: JSONObject, expected: String?, durable: Boolean = false): Boolean =
    synchronized(ArtworkCommands.mutationLock) {
        val text = o.toString(2)
        fun matches() = runCatching {
            !Files.isSymbolicLink(f.toPath()) && if (expected == null) Files.notExists(f.toPath())
            else f.isFile && f.readText() == expected
        }.getOrDefault(false)
        if (!matches()) return@synchronized false
        if (text == expected) return@synchronized true
        OperationJournal.guardedWrite(f, text) {
            val parent = f.parentFile ?: return@guardedWrite false
            val tmp = File(parent, "${f.name}.${System.nanoTime()}.tmp")
            runCatching {
                parent.mkdirs()
                writeTemporary(tmp, text, durable)
                if (!matches()) false else replaceFileAtomic(tmp, f)
            }.onFailure {
                VaultLog.e("GaoCangIO", "无法写入 ${f.name}", it)
            }.getOrDefault(false).also { if (!it) runCatching { tmp.delete() } }
        }
    }

/** 头像等二进制文件也必须完整写入临时文件后才替换。 */
fun writeBinaryAtomic(file: File, write: (java.io.OutputStream) -> Boolean): Boolean {
    val parent = file.parentFile ?: return false
    val tmp = File(parent, "${file.name}.${System.nanoTime()}.tmp")
    return try {
        parent.mkdirs()
        val ok = tmp.outputStream().use { out -> write(out) }
        ok && tmp.length() != 0L && replaceFileAtomic(tmp, file)
    } catch (e: Exception) {
        VaultLog.e("GaoCangIO", "无法更新 ${file.name}", e)
        false
    } finally {
        runCatching { tmp.delete() }
    }
}

/**
 * 原子写纯文本（供撤销日志快照与缓存写入使用，不触发 OperationJournal 递归录制）。
 */
fun writeRawAtomic(f: File, text: String, durable: Boolean = false): Boolean {
    val parent = f.parentFile ?: return false
    parent.mkdirs()
    val tmp = File(parent, "${f.name}.${System.nanoTime()}.tmp")
    return runCatching {
        writeTemporary(tmp, text, durable)
        replaceFileAtomic(tmp, f)
    }.onFailure {
        VaultLog.failure("写入临时文件", it, f.name)
        runCatching { tmp.delete() }
    }.getOrDefault(false)
}

/**
 * 统一按十进制 SI（1 KB = 1000 B、1 MB = 1,000,000 B、1 GB = 1,000,000,000 B）格式化文件体积。
 */
fun formatFileSize(bytes: Long): String = when {
    bytes <= 0L -> ""
    bytes >= 1_000_000_000L -> String.format(Locale.US, "%.2f GB", bytes / 1_000_000_000.0)
    bytes >= 1_000_000L -> String.format(Locale.US, "%.2f MB", bytes / 1_000_000.0)
    bytes >= 1_000L -> String.format(Locale.US, "%.0f KB", bytes / 1_000.0)
    else -> "$bytes B"
}

fun extOfMimeOrName(mime: String, name: String): String {
    val byMime = when (mime.lowercase()) {
        "image/png" -> "png"
        "image/jpeg" -> "jpg"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/bmp" -> "bmp"
        "image/heic", "image/heif" -> "heic"
        "image/avif" -> "avif"
        else -> null
    }
    if (byMime != null) return byMime
    return when (val n = name.substringAfterLast('.', "").lowercase()) {
        "png", "jpg", "webp", "gif", "bmp", "heic", "avif" -> n
        "jpeg" -> "jpg"
        "heif" -> "heic"
        else -> "png"
    }
}

/**
 * 冷启动清理异常中断遗留的导入临时残片（`blobs/.staging/` 下的 `.part` 文件），仅删除修改时间超过 [maxAgeMs] 的旧文件。
 */
fun cleanStaleStagingParts(
    root: File,
    maxAgeMs: Long = 3_600_000L,
    nowMs: Long = System.currentTimeMillis(),
): Int {
    val staging = File(File(root, "blobs"), ".staging")
    if (!staging.isDirectory) return 0
    var removed = 0
    staging.listFiles()?.forEach { f ->
        if (f.isFile && f.name.endsWith(".part") && nowMs - f.lastModified() >= maxAgeMs) {
            if (runCatching { f.delete() }.getOrDefault(false)) removed++
        }
    }
    return removed
}
