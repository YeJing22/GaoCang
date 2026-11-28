package com.yejing.artvault

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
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
    dst.parentFile?.mkdirs()
    val tmp = File(dst.parentFile, dst.name + ".tmp")
    FileOutputStream(tmp).use { out.compress(Bitmap.CompressFormat.WEBP_LOSSY, 82, it) }
    if (!tmp.renameTo(dst)) {
        dst.delete()
        tmp.renameTo(dst)
    }
    if (out !== bmp) out.recycle()
}

/** 一张图落盘后的结果，建新槽和往老槽加版本共用 */
private data class Stored(
    val sha: String,
    val ext: String,
    val w: Int,
    val h: Int,
    val alpha: Boolean,
    val srcName: String,
)

/**
 * 把选中项写进 blobs/ 和 thumbs/，返回可写进 JSON 的版本字段。
 * 内容相同的图不会重复占空间。
 */
private fun storeOne(cr: ContentResolver, root: File, item: MediaItem): Stored {
    val ext = extOf(item.mime, item.name)
    if (ext == "avif" && android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) {
        error("Android 11 暂不支持解码 AVIF 图片")
    }
    val md = MessageDigest.getInstance("SHA-256")

    // 流式：边读边算哈希边写临时文件。原来是 readBytes() 整文件进内存，
    // 一张几十 MB 的 PNG 就是一份瞬时堆，批量导入时直接把内存打穿。
    val staging = File(File(root, "blobs"), ".staging").apply { mkdirs() }
    val tmp = File(staging, "in.${System.nanoTime()}.part")
    val ins = cr.openInputStream(item.uri)
    if (ins == null) {
        tmp.delete()
        error("读不到文件流")
    }
    runCatching {
        ins.use { stream ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var r = stream.read(buf)
                while (r >= 0) {
                    md.update(buf, 0, r)
                    out.write(buf, 0, r)
                    r = stream.read(buf)
                }
            }
        }
    }.getOrElse {
        // 读一半断掉也要把 staging 清掉，否则碎片会一直躺在 blobs/.staging/ 里
        tmp.delete()
        throw it
    }

    val sha = md.digest().joinToString("") { "%02x".format(it) }
    val blobFile = File(File(File(root, "blobs"), sha.take(2)), "$sha.$ext")
    if (blobFile.isFile) {
        // 内容已存在（内容寻址天然去重），staging 直接丢
        tmp.delete()
    } else {
        blobFile.parentFile?.mkdirs()
        if (!tmp.renameTo(blobFile)) {
            tmp.delete()
            error("写不进 blobs/")
        }
    }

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

private fun Stored.toJson(primary: Boolean, label: String? = null): JSONObject = JSONObject()
    .put("id", newId())
    .put("blob", sha)
    .put("label", label ?: if (alpha) "透明底" else "带背景")
    .put("ext", ext)
    .put("w", w)
    .put("h", h)
    .put("has_alpha", alpha)
    .put("is_primary", primary)
    .put("src_name", srcName)

// writeJsonAtomic 已迁入 :core/AtomicIo.kt 共享

/**
 * 一张图一个槽，写一个 JSON。
 *
 * 价格分两段算：**先把图全部落盘，再按实际成功的张数均摊**。
 * 原来按原始张数摊，中途失败一张，已入库的合计就不等于输入的总价了——
 * 统计页的「总支出」会悄悄错，而这种错没有任何地方能发现。
 */
suspend fun importMedia(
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
    val cr = ctx.contentResolver
    val artworks = File(root, "meta/artworks")
    artworks.mkdirs()

    val now = Instant.now().toString()
    var failed = 0
    var firstErr: String? = null

    // 表单里的画师 / 标签是名字，先换成 id（没有的当场建实体——
    // 「随手打个新名字」不该要求用户先去别处建档再回来选）
    val artistId = form.artist.trim().takeIf { it.isNotEmpty() }
        ?.let { artists.ensure(it) }
    val tagIds = form.tags.map { it.trim() }.filter { it.isNotEmpty() }
        .mapNotNull { tags.ensure(it) }

    // 第一段：图全部落 blobs/ + thumbs/，失败的先记下
    val stored = ArrayList<Stored>()
    items.forEach { item ->
        runCatching { stored += storeOne(cr, root, item) }
            .onFailure {
                failed++
                if (firstErr == null) firstErr = it.message ?: it::class.simpleName
            }
    }
    if (stored.isEmpty()) return ImportResult(0, failed, firstErr)

    // 判重（保护：任务卡C 2.2 / 2.3 + AGENTS「删除永不动 blob」）：
    // 查「全库有没有 version 引用这个 sha」，**不查 blobs/ 文件是否存在**——
    // 删稿件不删 blob，磁盘上必有孤儿 blob，按文件存在判断会把「删了再导入」误判成重复。
    // seen 防本批内自己重复：两张同内容的图此刻都还不在 knownBlobs 里。
    val uniq = ArrayList<Stored>(stored.size)
    val seen = HashSet<String>()
    var skipped = 0
    stored.forEach { s ->
        if (s.sha in knownBlobs || !seen.add(s.sha)) skipped++ else uniq += s
    }
    if (uniq.isEmpty()) return ImportResult(0, failed, firstErr, skipped)

    // 第二段：按**实际建成的条数** m = uniq.size 均摊（不是 stored.size），余数记在第一张，保证合计 == 输入值。
    // 保护：统计页总支出。跳过的图还按原张数摊，合计会悄悄少一笔且无处报错。
    val m = uniq.size
    val total = form.priceTotal
    val per = if (total != null) total / m else null
    var done = 0
    val createdIds = ArrayList<String>(m)

    uniq.forEachIndexed { idx, s ->
        val price = when {
            total == null -> null
            per == null -> total
            idx == 0 -> total - per * (m - 1)
            else -> per
        }
        runCatching {
            val id = newId()
            val o = newArtJson(
                id = id,
                form = form,
                artistId = artistId,
                tagIds = tagIds,
                now = now,
                price = price,
                versions = JSONArray().put(s.toJson(primary = true)),
            )
            // 唯一写盘点：归一（一主图 / 版本 id / 角色属于世界观）后再落盘
            if (!ArtworkCommands.commit(root, id, o, tax, bumpRev = false)) error("写盘失败")
            createdIds += id
            done++
        }.onFailure {
            failed++
            if (firstErr == null) firstErr = it.message ?: it::class.simpleName
        }
    }
    return ImportResult(done, failed, firstErr, skipped, createdIds = createdIds)
}

/**
 * 多张图建成**同一件**的多个版本（一槽多版本）。
 *
 * 与 [importMedia] 的差别只有两条：
 * - 只写一个 JSON、一次 commit；版本顺序 = 选中顺序，第一张当主图。
 * - **价格不摊**：整笔记在这一件上 —— 这是"同一次约稿的不同形态"（带背景 / 透明底 / 线稿），
 *   不是几张稿。摊了就与「总价按张拆」那条口径冲突。
 *
 * 版本名优先用**原文件名**（去扩展名）：从设计软件 / 米画师导出的图，文件名本来就是
 * 「带背景 / 透明底 / 线稿」，比默认的按 alpha 猜准得多。纯数字/英文文件名不采用，
 * 退回默认（见 [versionLabel]）。
 */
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
    val cr = ctx.contentResolver
    File(root, "meta/artworks").mkdirs()

    val now = Instant.now().toString()
    var failed = 0
    var firstErr: String? = null

    val artistId = form.artist.trim().takeIf { it.isNotEmpty() }?.let { artists.ensure(it) }
    val tagIds = form.tags.map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { tags.ensure(it) }

    val stored = ArrayList<Stored>()
    items.forEach { item ->
        runCatching { stored += storeOne(cr, root, item) }
            .onFailure {
                failed++
                if (firstErr == null) firstErr = it.message ?: it::class.simpleName
            }
    }
    if (stored.isEmpty()) return ImportResult(0, failed, firstErr)

    // 判重口径与 importMedia 一致：查「全库是否有 version 引用这个 sha」，不查 blob 文件
    val uniq = ArrayList<Stored>(stored.size)
    val seen = HashSet<String>()
    var skipped = 0
    stored.forEach { s ->
        if (s.sha in knownBlobs || !seen.add(s.sha)) skipped++ else uniq += s
    }
    if (uniq.isEmpty()) return ImportResult(0, failed, firstErr, skipped)

    val id = newId()
    val versions = JSONArray()
    uniq.forEachIndexed { i, s ->
        versions.put(s.toJson(primary = i == 0, label = versionLabel(s.srcName)))
    }

    val fail = runCatching {
        val o = newArtJson(
            id = id,
            form = form,
            artistId = artistId,
            tagIds = tagIds,
            now = now,
            // 整笔记一件：不做均摊
            price = form.priceTotal,
            versions = versions,
        )
        if (!ArtworkCommands.commit(root, id, o, tax, bumpRev = false)) error("写盘失败")
    }.exceptionOrNull()
    if (fail != null) return ImportResult(0, failed, "写入失败：${fail.message}", skipped)

    return ImportResult(done = 1, failed = failed, firstError = firstErr, skipped = skipped, versions = uniq.size, createdIds = listOf(id))
}

/** 版本名：文件名含中文才用（`带背景.png` → `带背景`），否则交给默认的「透明底 / 带背景」 */
private fun versionLabel(srcName: String): String? {
    val base = srcName.substringBeforeLast('.', srcName).trim()
    if (base.isEmpty() || base.length > 24) return null
    return base.takeIf { Regex("[\\u3400-\\u4dbf\\u4e00-\\u9fff]").containsMatchIn(it) }
}

/**
 * 稿件 JSON 的公共骨架（**唯一一份**）。`importMedia` 与 `importVersions` 都从这里出，
 * 免得以后加字段时改一处漏一处 —— 那正是"写盘契约靠每处都记得"的老毛病。
 */
private fun newArtJson(
    id: String,
    form: ImportForm,
    artistId: String?,
    tagIds: List<String>,
    now: String,
    price: Long?,
    versions: JSONArray,
): JSONObject = JSONObject().apply {
    put("schema", 2)
    put("id", id)
    put("title", form.title.trim())
    put("note", form.note.trim())
    put("world_id", form.worldId ?: JSONObject.NULL)
    put("folder_id", form.folderId ?: JSONObject.NULL)
    put("character_ids", JSONArray().also { a -> form.roleIds.forEach { a.put(it) } })
    put("tag_ids", JSONArray().also { a -> tagIds.forEach { a.put(it) } })
    val isArtwork = form.kind == ArtKind.Artwork
    put("artist_id", if (isArtwork && artistId != null) artistId else JSONObject.NULL)
    if (isArtwork && form.selfMade) put("self_made", true) else remove("self_made")
    put("received_at", form.receivedAt)
    put("received_at_guessed", form.dateGuessed)
    put("price_total", if (isArtwork && price != null) price else JSONObject.NULL)
    put("currency", "CNY")
    put("platform", if (isArtwork) form.platform.trim() else "")
    put("created_at", now)
    put("updated_at", now)
    put("rev", 1)
    // 普通稿不写 kind 键；非稿件写 "non_art"
    if (form.kind != ArtKind.Artwork) put("kind", form.kind.wire)
    if (form.links.isNotEmpty()) {
        put("links", JSONArray().also { arr ->
            val seen = HashSet<String>()
            form.links.forEach { l ->
                val tid = l.targetId.trim()
                if (tid.isNotEmpty() && tid != id && seen.add(tid)) {
                    arr.put(JSONObject().put("target_id", tid).apply {
                        val lbl = l.label.trim()
                        if (lbl.isNotEmpty()) put("label", lbl)
                    })
                }
            }
        })
    }
    put("versions", versions)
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
    /** 全库 version.blob 集合（含本槽自己的）；判重口径同 importMedia */
    knownBlobs: Set<String>,
): ImportResult {
    val cr = ctx.contentResolver
    val f = File(File(root, "meta/artworks"), "$artId.json")
    if (!f.isFile) return ImportResult(0, items.size, "找不到这一个槽的记录")

    var done = 0
    var failed = 0
    var skipped = 0
    var firstErr: String? = null
    val now = Instant.now().toString()

    val added = ArrayList<JSONObject>()
    // 保护：本批内重复（seen）+ 库内已有（knownBlobs，查引用而非 blob 文件）
    val seen = HashSet<String>()
    items.forEach { item ->
        runCatching {
            val s = storeOne(cr, root, item)
            if (s.sha in knownBlobs || !seen.add(s.sha)) {
                skipped++
            } else {
                added += s.toJson(primary = false)
                done++
            }
        }.onFailure {
            failed++
            if (firstErr == null) firstErr = it.message ?: it::class.simpleName
        }
    }
    if (added.isEmpty()) return ImportResult(0, failed, firstErr, skipped)

    runCatching {
        val o = JSONObject(f.readText())
        val vs = o.optJSONArray("versions") ?: JSONArray()
        // 原来没有主图就把第一个设成主图
        if ((0 until vs.length()).none { vs.optJSONObject(it)?.optBoolean("is_primary") == true }) {
            added.firstOrNull()?.put("is_primary", true)
        }
        added.forEach { vs.put(it) }
        o.put("versions", vs)
        o.put("updated_at", now)
        // rev 自己加：commit 走 bumpRev=false，避免同一份文件被 bump 两次
        o.put("rev", o.optInt("rev", 1) + 1)
        if (!ArtworkCommands.commit(root, artId, o, tax = null, bumpRev = false)) error("写盘失败")
    }.onFailure {
        // 带上 skipped：这张提示里「N 张已在库」和「写盘失败」是两件事，别把前者吃掉
        return ImportResult(0, items.size, "写入失败：${it.message}", skipped)
    }

    return ImportResult(done, failed, firstErr, skipped)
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

/**
 * 「删重并入库」前置清理：把冲突的既有重复项移入回收站（绝不删 blob）。
 * - 整槽只剩重复版本 → 整槽移入 `.trash/`；
 * - 槽内还有其它版本 → 仅摘除重复版本移入 `.trash/versions/`。
 */
suspend fun removeDuplicateMatches(
    root: File,
    hits: List<DupHit>,
    tax: Taxonomy? = null,
    /** 加版本场景下不删除目标槽自身 */
    excludeArtId: String? = null,
): Int {
    val dupShasByArt = LinkedHashMap<String, Pair<Art, MutableSet<String>>>()
    hits.forEach { hit ->
        hit.matches.forEach { m ->
            if (m.art.id == excludeArtId) return@forEach
            val pair = dupShasByArt.getOrPut(m.art.id) { m.art to HashSet() }
            pair.second.add(hit.sha)
        }
    }
    if (dupShasByArt.isEmpty()) return 0

    val wholeSlotIds = ArrayList<String>()
    var cleaned = 0
    dupShasByArt.values.forEach { (art, dupShas) ->
        val remaining = art.versions.filterNot { it.blob in dupShas }
        if (remaining.isEmpty()) {
            wholeSlotIds += art.id
        } else {
            val edits = remaining.mapIndexed { idx, v ->
                VerEdit(
                    blob = v.blob,
                    label = v.label,
                    uid = v.id.ifBlank { "${v.blob}_$idx" },
                    id = v.id,
                )
            }
            if (ArtworkCommands.setVersions(root, art.id, edits, 0, tax)) cleaned++
        }
    }
    if (wholeSlotIds.isNotEmpty()) {
        val res = ArtworkCommands.delete(root, wholeSlotIds)
        cleaned += res.moved
    }
    return cleaned
}
