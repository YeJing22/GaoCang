package com.yejing.artvault

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.ExifInterface
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 手机端「临时导出（置顶发图）」：
 *
 * 与 [Mirror] 归档同步严格隔离：
 * 1. 只写系统公共目录 `Pictures/稿仓临时/`，绝不写 `<库>/相册/`、绝不碰 `meta/mirror.json`，
 *    因此不会被 Syncthing 同步到电脑，也不会触发相册对账报「多余文件」。
 * 2. 新建 MediaStore 条目并把 `DATE_ADDED`、`DATE_MODIFIED`、`DATE_TAKEN`（含 JPG 内嵌 EXIF 拍摄时间）
 *    全部刷为当前时刻，确保在微信、QQ、小红书、米画师等所有选图器里稳排最前。
 * 3. 清理只删除本机登记且仍属于本应用的 MediaStore 副本，不进系统「最近删除」。
 */
object TempExport {
    const val DIR_NAME = "稿仓临时"
    private val REL_PATH = "${Environment.DIRECTORY_PICTURES}/$DIR_NAME"

    data class Stats(
        val records: Map<Long, String> = emptyMap(),
        val totalBytes: Long = 0L,
    ) { val count get() = records.size }

    data class Result(
        val written: Int = 0,
        val failed: Int = 0,
        val error: String? = null,
    )

    fun formatBytes(bytes: Long): String = when {
        bytes <= 0L -> "0 B"
        bytes < 1024L * 1024L -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }

    private val collection get() = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private fun ledger(ctx: Context) = ctx.getSharedPreferences("temp_export_rows", Context.MODE_PRIVATE)
    private const val scope = "relative_path = ? AND owner_package_name = ? AND is_pending = 0"
    private fun args(ctx: Context) = arrayOf("$REL_PATH/", ctx.packageName)

    internal fun eligible(path: String?, owner: String?, app: String, expected: String?, token: String): Boolean =
        path == "Pictures/$DIR_NAME/" && owner == app && expected == token

    // 只登记实际发布后的名称与创建代次。系统重建媒体库、用户移动或改名后，宁可保留。
    private fun owned(ctx: Context, id: Long? = null, registered: Map<String, *>? = null, visit: (Long, String, Long) -> Unit) {
        val columns = arrayOf("_id", "generation_added", "_display_name", "_size", "relative_path", "owner_package_name")
        val uri = if (id == null) collection else ContentUris.withAppendedId(collection, id)
        ctx.contentResolver.query(uri, columns, scope, args(ctx), null)?.use { rows ->
            while (rows.moveToNext()) {
                if (rows.isNull(1) || rows.isNull(2)) continue
                val rowId = rows.getLong(0)
                val token = "${rows.getLong(1)}:${rows.getString(2)}"
                val expected = if (registered == null) token else registered[rowId.toString()] as? String
                if (eligible(rows.getString(4), rows.getString(5), ctx.packageName, expected, token)) {
                    visit(rowId, token, rows.getLong(3))
                }
            }
        }
    }

    suspend fun stats(ctx: Context): Stats = withContext(Dispatchers.IO) {
        val registered = ledger(ctx).all
        val matches = mutableMapOf<Long, String>()
        var bytes = 0L
        runCatching {
            owned(ctx, registered = registered) { id, token, size ->
                matches[id] = token
                bytes += size.coerceAtLeast(0L)
            }
        }
        Stats(matches, bytes)
    }

    suspend fun clearConfirmed(ctx: Context, confirmed: Stats): Int = withContext(Dispatchers.IO) {
        val prefs = ledger(ctx)
        val current = stats(ctx).records
        val editor = prefs.edit()
        var deleted = 0
        for ((id, token) in confirmed.records) {
            if (current[id] != token) continue
            val removed = runCatching {
                ctx.contentResolver.delete(ContentUris.withAppendedId(collection, id),
                    "$scope AND generation_added = ? AND _display_name = ?",
                    args(ctx) + arrayOf(token.substringBefore(':'), token.substringAfter(':')))
            }.getOrDefault(0)
            if (removed == 1) {
                editor.remove(id.toString())
                deleted++
            }
        }
        editor.apply()
        deleted
    }

    /** 调用方已在 IO 线程按稿件和版本 ID 核对目标。 */
    internal fun exportTargets(
        ctx: Context,
        lib: Library,
        targets: List<Pair<Art, Ver>>,
        tax: Taxonomy,
        onProgress: ((done: Int, total: Int) -> Unit)?,
    ): Result {
        if (targets.isEmpty()) return Result()
        val nonPetRoles = tax.roles.filter { !it.pet }.associate { it.id to it.name }
        val stamp = SimpleDateFormat("MMdd_HHmmss", Locale.US).format(Date())
        val exifFmt = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)

        data class Prepared(
            val src: File,
            val fileName: String,
            val ext: String,
            val mime: String,
        )

        val usedNames = HashSet<String>()
        val prepared = ArrayList<Prepared>(targets.size)
        for ((art, ver) in targets) {
            val src = lib.blob(ver)
            if (src == null) return Result(error = "原图缺失或尚未同步，本次未导出")
            val roleStr = art.roleIds.mapNotNull { nonPetRoles[it] }.joinToString("+")
            val titleStr = art.title.ifBlank { "稿件" }
            val verStr = if (art.versions.size > 1) ver.label.ifBlank { "" } else ""
            val rawBase = listOf(roleStr, titleStr, verStr)
                .map { sanitize(it) }
                .filter { it.isNotBlank() }
                .joinToString("_")
                .ifBlank { "稿件" }
                .take(72)
            val ext = ver.ext.ifBlank { src.extension }.lowercase(Locale.US).ifBlank { "png" }
            var name = "${rawBase}_$stamp.$ext"
            var seq = 1
            while (!usedNames.add(name)) {
                seq++
                name = "${rawBase}_${stamp}_$seq.$ext"
            }
            prepared += Prepared(
                src = src,
                fileName = name,
                ext = ext,
                mime = mimeOfExt(ext),
            )
        }

        var failed = targets.size - prepared.size
        if (prepared.isEmpty()) return Result(written = 0, failed = failed)

        val resolver = ctx.contentResolver
        val baseNowMs = System.currentTimeMillis()
        var written = 0
        var doneCount = 0
        val total = prepared.size

        // 逆序插入 MediaStore：让列表第 1 张（如主图或首件勾选稿件）最后插入，
        // 拿到最新时间戳与最大的 MediaStore _ID，在倒序选图器中排在 #1、#2、#3 顺位一致。
        for (idx in prepared.lastIndex downTo 0) {
            val item = prepared[idx]
            val itemNowMs = baseNowMs - idx * 1000L
            val itemNowSec = itemNowMs / 1000L
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, item.fileName)
                put(MediaStore.Images.Media.MIME_TYPE, item.mime)
                put(MediaStore.Images.Media.RELATIVE_PATH, REL_PATH)
                put(MediaStore.Images.Media.DATE_TAKEN, itemNowMs)
                put(MediaStore.Images.Media.DATE_MODIFIED, itemNowSec)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = runCatching {
                resolver.insert(collection, values)
            }.getOrNull()

            if (uri == null) {
                failed++
            } else {
                val ok = try {
                    resolver.openOutputStream(uri)?.use { out ->
                        item.src.inputStream().use { ins -> ins.copyTo(out, 64 * 1024) }
                    } ?: throw IllegalStateException("无法打开输出流")

                    // 关键防护：Android 11+ 在 IS_PENDING 置 0 时会自动扫描文件内嵌 EXIF，
                    // 若 JPG 原图带几年前的 DateTimeOriginal，MediaProvider 会用老 EXIF 覆盖 DATE_TAKEN 导致选图器继续沉底。
                    // 这里只原地刷新副本的 EXIF 时间标签，不重编码像素，保持 100% 无损原画质。
                    if (item.ext == "jpg" || item.ext == "jpeg") {
                        runCatching {
                            resolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                                val nowExif = exifFmt.format(Date(itemNowMs))
                                val exif = ExifInterface(pfd.fileDescriptor)
                                exif.setAttribute(ExifInterface.TAG_DATETIME, nowExif)
                                exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, nowExif)
                                exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, nowExif)
                                exif.saveAttributes()
                            }
                        }
                    }

                    val publish = ContentValues().apply {
                        put(MediaStore.Images.Media.IS_PENDING, 0)
                        put(MediaStore.Images.Media.DATE_TAKEN, itemNowMs)
                        put(MediaStore.Images.Media.DATE_MODIFIED, itemNowSec)
                    }
                    check(resolver.update(uri, publish, null, null) == 1)
                    runCatching {
                        owned(ctx, ContentUris.parseId(uri)) { id, token, _ ->
                            ledger(ctx).edit().putString(id.toString(), token).apply()
                        }
                    }
                    true
                } catch (_: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    false
                }
                if (ok) written++ else failed++
            }
            doneCount++
            onProgress?.invoke(doneCount, total)
        }

        return Result(written = written, failed = failed)
    }

    private fun mimeOfExt(ext: String): String = when (ext.lowercase(Locale.US)) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "heic", "heif" -> "image/heic"
        "avif" -> "image/avif"
        else -> "image/png"
    }

    private fun sanitize(s: String): String =
        s.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('.')
}

@Composable
internal fun TempClearDialog(confirmed: TempExport.Stats, dismiss: () -> Unit, clear: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("清空临时导出副本？") },
        text = { Text("将永久删除本机登记的 ${confirmed.count} 张副本，共 ${TempExport.formatBytes(confirmed.totalBytes)}。不进最近删除。旧版未登记的文件会保留。") },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
        confirmButton = { TextButton(onClick = { dismiss(); clear() }) { Text("永久删除", color = Warn) } },
    )
}
