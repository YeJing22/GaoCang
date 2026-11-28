package com.yejing.artvault

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.time.Instant

data class ImportForm(
    val worldId: String? = null,
    val folderId: String? = null,
    val roleIds: List<String> = emptyList(),
    val title: String = "",
    val artist: String = "",
    val selfMade: Boolean = false,
    val platform: String = "",
    val note: String = "",
    val priceTotal: Long? = null,
    val receivedAt: String = Dates.now(),
    val dateGuessed: Boolean = false,
    val tags: List<String> = emptyList(),
    val kind: ArtKind = ArtKind.Artwork,
    val links: List<ArtLink> = emptyList(),
)

data class ImportResult(
    val done: Int,
    val failed: Int,
    val firstError: String? = null,
    val skipped: Int = 0,
    val versions: Int = 0,
    val createdIds: List<String> = emptyList(),
)

/** 一张图落盘后的结果，建新槽和往老槽加版本共用 */
data class StoredBlob(
    val sha: String,
    val ext: String,
    val w: Int,
    val h: Int,
    val alpha: Boolean,
    val srcName: String,
) {
    fun toVersionJson(primary: Boolean, label: String? = null): JSONObject = JSONObject()
        .put("id", newId())
        .put("blob", sha)
        .put("label", label ?: if (alpha) "透明底" else "带背景")
        .put("ext", ext)
        .put("w", w)
        .put("h", h)
        .put("has_alpha", alpha)
        .put("is_primary", primary)
        .put("src_name", srcName)
}

/** 导入判重命中记录：某件既有稿件的某个版本已包含同一张图 */
data class DupMatch(
    val art: Art,
    val ver: Ver,
    val verIndex: Int,
)

/** 版本名：文件名含中文才用（`带背景.png` → `带背景`），否则交给默认的「透明底 / 带背景」 */
fun versionLabelForName(srcName: String): String? {
    val base = srcName.substringBeforeLast('.', srcName).trim()
    if (base.isEmpty() || base.length > 24) return null
    return base.takeIf { Regex("[\\u3400-\\u4dbf\\u4e00-\\u9fff]").containsMatchIn(it) }
}

/**
 * 稿件 JSON 的公共骨架（唯一一份）。Android 与 Desktop 所有导入入口均由此构建，
 * 保证 schema 2 字段完全一致。
 */
fun newArtJson(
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

/** 流式计算 SHA-256 并落盘到 `blobs/<sha2>/<sha>.<ext>`，返回 (sha, blobFile) */
fun storeStreamToBlob(root: File, ext: String, stream: InputStream): Pair<String, File> {
    val md = MessageDigest.getInstance("SHA-256")
    val staging = File(File(root, "blobs"), ".staging").apply { mkdirs() }
    val tmp = File(staging, "in.${System.nanoTime()}.part")
    runCatching {
        stream.use { ins ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var r = ins.read(buf)
                while (r >= 0) {
                    md.update(buf, 0, r)
                    out.write(buf, 0, r)
                    r = ins.read(buf)
                }
            }
        }
    }.getOrElse {
        tmp.delete()
        throw it
    }

    val sha = md.digest().joinToString("") { "%02x".format(it) }
    val blobFile = File(File(File(root, "blobs"), sha.take(2)), "$sha.$ext")
    if (blobFile.isFile) {
        tmp.delete()
    } else {
        blobFile.parentFile?.mkdirs()
        if (!replaceFileAtomic(tmp, blobFile)) {
            tmp.delete()
            error("写不进 blobs/")
        }
    }
    return sha to blobFile
}

fun sha256OfStream(stream: InputStream): String {
    val md = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(64 * 1024)
    stream.use { ins ->
        while (true) {
            val n = ins.read(buf)
            if (n <= 0) break
            md.update(buf, 0, n)
        }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
}

/** 将已落盘的 [stored] 逐张建槽（自动按实际去重后件数均摊总价，余数归首张） */
fun commitStoredAsSeparateArts(
    root: File,
    stored: List<StoredBlob>,
    form: ImportForm,
    artists: ArtistBook,
    tags: TagBook,
    knownBlobs: Set<String>,
    tax: Taxonomy? = null,
    initialFailed: Int = 0,
    initialError: String? = null,
): ImportResult {
    if (stored.isEmpty()) return ImportResult(0, initialFailed, initialError)
    File(root, "meta/artworks").mkdirs()
    val now = Instant.now().toString()
    val artistId = form.artist.trim().takeIf { it.isNotEmpty() }?.let { artists.ensure(it) }
    val tagIds = form.tags.map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { tags.ensure(it) }

    val uniq = ArrayList<StoredBlob>(stored.size)
    val seen = HashSet<String>()
    var skipped = 0
    stored.forEach { s ->
        if (s.sha in knownBlobs || !seen.add(s.sha)) skipped++ else uniq += s
    }
    if (uniq.isEmpty()) return ImportResult(0, initialFailed, initialError, skipped)

    val m = uniq.size
    val total = form.priceTotal
    val per = if (total != null) total / m else null
    var done = 0
    var failed = initialFailed
    var firstErr = initialError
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
                versions = JSONArray().put(s.toVersionJson(primary = true)),
            )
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

/** 将已落盘的 [stored] 建成同一槽的多版本（价格不摊，整笔记这一件） */
fun commitStoredAsSingleArtVersions(
    root: File,
    stored: List<StoredBlob>,
    form: ImportForm,
    artists: ArtistBook,
    tags: TagBook,
    knownBlobs: Set<String>,
    tax: Taxonomy? = null,
    initialFailed: Int = 0,
    initialError: String? = null,
): ImportResult {
    if (stored.isEmpty()) return ImportResult(0, initialFailed, initialError)
    File(root, "meta/artworks").mkdirs()
    val now = Instant.now().toString()
    val artistId = form.artist.trim().takeIf { it.isNotEmpty() }?.let { artists.ensure(it) }
    val tagIds = form.tags.map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { tags.ensure(it) }

    val uniq = ArrayList<StoredBlob>(stored.size)
    val seen = HashSet<String>()
    var skipped = 0
    stored.forEach { s ->
        if (s.sha in knownBlobs || !seen.add(s.sha)) skipped++ else uniq += s
    }
    if (uniq.isEmpty()) return ImportResult(0, initialFailed, initialError, skipped)

    val id = newId()
    val versions = JSONArray()
    uniq.forEachIndexed { i, s ->
        versions.put(s.toVersionJson(primary = i == 0, label = versionLabelForName(s.srcName)))
    }
    val fail = runCatching {
        val o = newArtJson(
            id = id,
            form = form,
            artistId = artistId,
            tagIds = tagIds,
            now = now,
            price = form.priceTotal,
            versions = versions,
        )
        if (!ArtworkCommands.commit(root, id, o, tax, bumpRev = false)) error("写盘失败")
    }.exceptionOrNull()
    if (fail != null) return ImportResult(0, initialFailed, "写入失败：${fail.message}", skipped)
    return ImportResult(1, initialFailed, initialError, skipped, versions = uniq.size, createdIds = listOf(id))
}

/** 将已落盘的 [stored] 追加为既有槽 [artId] 的新版本 */
fun commitStoredAppendedVersions(
    root: File,
    artId: String,
    stored: List<StoredBlob>,
    knownBlobs: Set<String>,
    initialFailed: Int = 0,
    initialError: String? = null,
): ImportResult {
    val f = File(File(root, "meta/artworks"), "$artId.json")
    if (!f.isFile) return ImportResult(0, stored.size + initialFailed, "找不到这一个槽的记录")
    val now = Instant.now().toString()
    val added = ArrayList<JSONObject>()
    val seen = HashSet<String>()
    var done = 0
    var skipped = 0
    stored.forEach { s ->
        if (s.sha in knownBlobs || !seen.add(s.sha)) {
            skipped++
        } else {
            added += s.toVersionJson(primary = false, label = versionLabelForName(s.srcName))
            done++
        }
    }
    if (added.isEmpty()) return ImportResult(0, initialFailed, initialError, skipped)

    runCatching {
        val o = JSONObject(f.readText(Charsets.UTF_8))
        val vs = o.optJSONArray("versions") ?: JSONArray()
        if ((0 until vs.length()).none { vs.optJSONObject(it)?.optBoolean("is_primary") == true }) {
            added.firstOrNull()?.put("is_primary", true)
        }
        added.forEach { vs.put(it) }
        o.put("versions", vs)
        o.put("updated_at", now)
        o.put("rev", o.optInt("rev", 1) + 1)
        if (!ArtworkCommands.commit(root, artId, o, tax = null, bumpRev = false)) error("写盘失败")
    }.onFailure {
        return ImportResult(0, stored.size + initialFailed, "写入失败：${it.message}", skipped)
    }
    return ImportResult(done, initialFailed, initialError, skipped)
}

suspend fun updateArtwork(
    root: File,
    artId: String,
    form: ImportForm,
    artists: ArtistBook,
    tags: TagBook,
    tax: Taxonomy? = null,
): Boolean = ArtworkCommands.edit(root, artId, form, artists, tags, tax)
