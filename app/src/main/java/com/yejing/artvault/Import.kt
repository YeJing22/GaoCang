package com.yejing.artvault

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import org.json.JSONArray
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.roundToInt

private fun extOf(mime: String, name: String): String = extOfMimeOrName(mime, name)

private data class DecodedThumb(
    val bitmap: Bitmap,
    /** 原图真实像素尺寸（EXIF 方向校正后、降采样前） */
    val origW: Int,
    val origH: Int,
)

private fun decodeBounded(cr: ContentResolver, item: MediaItem): DecodedThumb? = runCatching {
    val src = ImageDecoder.createSource(cr, item.uri)
    var origW = 0
    var origH = 0
    val bmp = ImageDecoder.decodeBitmap(src) { dec, info, _ ->
        origW = info.size.width
        origH = info.size.height
        val m = max(origW, origH)
        if (m > 1400) dec.setTargetSampleSize(((m + 1399) / 1400))
        dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        dec.isMutableRequired = false
    }
    DecodedThumb(
        bitmap = bmp,
        origW = if (origW > 0) origW else bmp.width,
        origH = if (origH > 0) origH else bmp.height,
    )
}.getOrNull()

/** 采样检查是否真有透明像素（很多 PNG 带 alpha 通道但全不透明） */
internal fun reallyHasAlpha(bmp: Bitmap): Boolean {
    if (!bmp.hasAlpha()) return false
    val stepX = max(1, bmp.width / 24)
    val stepY = max(1, bmp.height / 24)
    var y = 0
    while (y < bmp.height) {
        var x = 0
        while (x < bmp.width) {
            if ((bmp.getPixel(x, y) ushr 24) < 250) return true
            x += stepX
        }
        y += stepY
    }
    return false
}

internal fun writeThumb(bmp: Bitmap, dst: File) {
    val m = max(bmp.width, bmp.height)
    val scale = if (m > 640) 640f / m else 1f
    val w = (bmp.width * scale).roundToInt().coerceAtLeast(1)
    val h = (bmp.height * scale).roundToInt().coerceAtLeast(1)
    val out = if (scale < 1f) Bitmap.createScaledBitmap(bmp, w, h, true) else bmp
    try {
        check(writeBinaryAtomic(dst) { out.compress(Bitmap.CompressFormat.WEBP_LOSSY, 82, it) }) { "缩略图保存失败" }
    } finally {
        if (out !== bmp) out.recycle()
    }
}

private typealias Stored = StoredBlob

/**
 * 把选中项写进 blobs/ 和 thumbs/，返回可写进 JSON 的版本字段。
 * 内容相同的图不会重复占空间。
 */
private fun storeOne(cr: ContentResolver, root: File, item: MediaItem): Stored {
    val ext = extOf(item.mime, item.name)
    if (ext == "avif" && android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) {
        error("Android 11 暂不支持解码 AVIF 图片")
    }
    // 只读一遍原图，临时文件清理和内容寻址与桌面端共用。
    val input = checkNotNull(cr.openInputStream(item.uri)) { "读不到文件流" }
    val (sha, _) = storeStreamToBlob(root, ext, input)

    val decoded = decodeBounded(cr, item)
    val bmp = decoded?.bitmap
    val w = decoded?.origW?.takeIf { it > 0 } ?: item.w
    val h = decoded?.origH?.takeIf { it > 0 } ?: item.h
    val alpha = bmp?.let { reallyHasAlpha(it) } ?: (ext == "png")
    if (bmp != null) {
        val thumbFile = File(File(root, "thumbs"), "$sha.w640.webp")
        if (!thumbFile.isFile) writeThumb(bmp, thumbFile)
        bmp.recycle()
    }
    return Stored(sha, ext, w, h, alpha, item.name)
}

private inline fun storeMedia(
    ctx: Context,
    root: File,
    items: List<MediaItem>,
    submit: (List<StoredBlob>, Int, String?) -> ImportResult,
): ImportResult {
    val stored = ArrayList<StoredBlob>(items.size)
    var failed = 0
    var firstErr: String? = null
    items.forEach { item ->
        runCatching { stored += storeOne(ctx.contentResolver, root, item) }.onFailure {
            failed++
            if (firstErr == null) firstErr = it.message ?: it::class.simpleName
        }
    }
    return submit(stored, failed, firstErr)
}

/** 多张图建为同一件，按选图顺序排列版本，整件只记一次价。 */
suspend fun importVersions(
    ctx: Context,
    root: File,
    items: List<MediaItem>,
    form: ImportForm,
    artists: ArtistBook,
    tags: TagBook,
    /** 全库所有 version.blob 的集合（由 arts 算出，不是 blobs/ 目录） */
    knownBlobs: Set<String>,
    tax: Taxonomy? = null,
): ImportResult {
    return storeMedia(ctx, root, items) { stored, failed, error ->
        commitStoredAsSingleArtVersions(root, stored, form, artists, tags, knownBlobs, tax, failed, error)
    }
}

/** 跳过重复图或写入失败后，成功项依然要对应原表单，供回写关联和核对金额。 */
internal data class PerWorkImport(
    val result: ImportResult,
    val createdByIndex: Map<Int, String>,
    val entered: Long?,
)

internal suspend fun importPerWorkForms(
    ctx: Context,
    root: File,
    entries: List<Pair<List<MediaItem>, ImportForm>>,
    artists: ArtistBook,
    tags: TagBook,
    knownBlobs: Set<String>,
    tax: Taxonomy? = null,
): PerWorkImport {
    val cr = ctx.contentResolver
    return commitPerWorkForms(root, entries, artists, tags, knownBlobs, tax) { item ->
        storeOne(cr, root, item)
    }
}

/** 每件绑定自己的表单和版本，去重仅影响入库的图片，不改动任何一件的金额。 */
internal fun <T> commitPerWorkForms(
    root: File,
    entries: List<Pair<List<T>, ImportForm>>,
    artists: ArtistBook,
    tags: TagBook,
    knownBlobs: Set<String>,
    tax: Taxonomy? = null,
    store: (T) -> StoredBlob,
): PerWorkImport {
    File(root, "meta/artworks").mkdirs()
    val seen = hashSetOf<String>()
    var failed = 0
    var skipped = 0
    var firstErr: String? = null
    val importer = ArtworkImporter(root, tax)
    val created = linkedMapOf<Int, String>()
    var totalVersions = 0
    val now = Dates.now()

    for ((index, entry) in entries.withIndex()) {
        val (items, form) = entry
        val stored = mutableListOf<StoredBlob>()
        for (item in items) {
            runCatching { store(item) }
                .onSuccess { blob ->
                    if (blob.sha !in knownBlobs && seen.add(blob.sha)) {
                        stored += blob
                    } else {
                        skipped++
                    }
                }
                .onFailure {
                    failed++
                    if (firstErr == null) firstErr = it.message ?: it::class.simpleName
                }
        }
        if (stored.isEmpty()) continue

        runCatching {
            val (artistIds, shares, tagIds) = resolveFormEntities(form, artists, tags)
            val versions = JSONArray()
            stored.forEachIndexed { idx, blob ->
                val label = if (stored.size > 1) versionLabelForName(blob.srcName) else null
                versions.put(blob.toVersionJson(primary = idx == 0, label = label))
            }
            val id = newId()
            val row = newArtJson(
                id = id,
                form = form,
                artistId = artistIds.firstOrNull(),
                tagIds = tagIds,
                now = now,
                price = form.priceTotal,
                versions = versions,
                artistIds = artistIds,
                artistPrices = shares,
            )
            created[index] = importer.create(row)
            totalVersions += stored.size
        }.onFailure {
            failed++
            if (firstErr == null) firstErr = it.message ?: "写入失败"
        }
    }

    val result = ImportResult(
        done = created.size,
        failed = failed,
        firstError = firstErr,
        skipped = skipped,
        versions = if (totalVersions > created.size) totalVersions else 0,
        createdIds = created.values.toList(),
    )
    val prices = created.keys.mapNotNull { index ->
        entries[index].second.takeIf { it.kind == ArtKind.Artwork }?.priceTotal
    }
    return PerWorkImport(result, created, prices.takeIf { it.isNotEmpty() }?.sum())
}

/**
 * 给已有槽追加版本（带背景 + 透明底放同一个槽）。
 * 只改 versions / updated_at / rev，其它字段原样保留，不改写不认识的键。
 */
suspend fun appendVersions(
    ctx: Context,
    root: File,
    artId: String,
    items: List<MediaItem>,
    /** 全库 version.blob 集合，含本槽自己的版本。 */
    knownBlobs: Set<String>,
): ImportResult {
    if (ArtworkCommands.read(root, artId) == null) return ImportResult(0, items.size, "找不到这一个槽的记录")
    return storeMedia(ctx, root, items) { stored, failed, error ->
        commitStoredAppendedVersions(root, artId, stored, knownBlobs, failed, error, labelFromFile = false)
    }
}

/** 取一批图里最早的保存日期，用来预填收稿日期 */
fun guessDate(items: List<MediaItem>): String? {
    val d = items.firstOrNull()?.dateMs?.takeIf { it > 0 } ?: return null
    return runCatching {
        Instant.ofEpochMilli(d).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    }.getOrNull()
}

/** 一张待导入图片命中了库内的一条或多条既有记录 */
data class DupHit(
    val item: MediaItem,
    val sha: String,
    val matches: List<DupMatch>,
)

/**
 * 导入前按内容 SHA-256 预检是否已在库内（只读流算摘要，不写 blobs/）。
 * 命中时返回每张重复图出现在哪个槽位的哪个版本，供界面展示与用户决策。
 */
fun findDuplicateConflicts(
    ctx: Context,
    items: List<MediaItem>,
    arts: List<Art>,
): List<DupHit> {
    if (items.isEmpty() || arts.isEmpty()) return emptyList()
    val byBlob = HashMap<String, MutableList<DupMatch>>(arts.size)
    arts.forEach { art ->
        art.versions.forEachIndexed { idx, ver ->
            if (ver.blob.isNotBlank()) {
                byBlob.getOrPut(ver.blob) { ArrayList(2) }.add(DupMatch(art, ver, idx))
            }
        }
    }
    if (byBlob.isEmpty()) return emptyList()

    val cr = ctx.contentResolver
    val hits = ArrayList<DupHit>()
    val buf = ByteArray(64 * 1024)
    items.forEach { item ->
        val sha = runCatching {
            val md = MessageDigest.getInstance("SHA-256")
            cr.openInputStream(item.uri)?.use { ins ->
                while (true) {
                    val n = ins.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            } ?: return@runCatching null
            md.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull() ?: return@forEach
        val matches = byBlob[sha]
        if (!matches.isNullOrEmpty()) {
            hits += DupHit(item = item, sha = sha, matches = matches)
        }
    }
    return hits
}

/** 先确认新稿或本次追加的版本确实可读。未提交、冲突或清理失败的旧版本都保留并报告。 */
internal suspend fun ImportResult.cleanReplacedVersions(
    root: File,
    matches: List<DupMatch>,
    tax: Taxonomy?,
    appendTarget: String? = null,
): ImportResult {
    if (matches.isEmpty() || done == 0) return this
    val replacements = if (appendTarget == null) {
        createdIds.flatMap { readSavedArt(root, it)?.versions.orEmpty() }
    } else {
        readSavedArt(root, appendTarget)?.versions.orEmpty().filter { it.id in appendedVersionIds }
    }
    val confirmed = replacements.filter { v ->
        File(root, "blobs/${v.blob.take(2)}/${v.blob}.${v.ext}").isFile
    }.mapTo(hashSetOf()) { it.blob }
    var retained = 0
    for ((id, group) in matches.groupBy { it.art.id }) {
        if (id == appendTarget || id in createdIds) continue
        val before = group.first().art
        val candidates = group.distinctBy { it.verIndex }
        val indices = candidates.filter { it.ver.blob in confirmed && before.versions.getOrNull(it.verIndex) == it.ver }
            .mapTo(hashSetOf()) { it.verIndex }
        val kept = before.versions.filterIndexed { index, _ -> index !in indices }
        val ok = if (indices.isEmpty() || readSavedArt(root, id) != before) false
        else if (kept.isEmpty()) ArtworkCommands.delete(root, listOf(id)).ok
        else {
            val edits = kept.map { v -> VerEdit(v.blob, v.label, v.id, v.id) }
            ArtworkCommands.setVersions(root, id, edits, kept.indexOfFirst { it.isPrimary }.coerceAtLeast(0),
                tax, before, allowDelete = true)
        }
        retained += candidates.size - if (ok) indices.size else 0
    }
    return copy(retainedDuplicates = retained)
}
