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
    /** 合作画师名字列表（有序，首项为主画师）；为空时回退读取单值 [artist] */
    val artists: List<String> = emptyList(),
    /** 合作画师各自金额（key = 画师名字 trim，value = 整数元；0 元有效） */
    val artistPrices: Map<String, Long> = emptyMap(),
    val selfMade: Boolean = false,
    val platform: String = "",
    val note: String = "",
    val priceTotal: Long? = null,
    val receivedAt: String = Dates.now(),
    val dateGuessed: Boolean = false,
    val tags: List<String> = emptyList(),
    val kind: ArtKind = ArtKind.Artwork,
    val links: List<ArtLink> = emptyList(),
) {
    val effectiveArtistNames: List<String>
        get() = (if (artists.isNotEmpty()) artists else listOf(artist))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
}

/** 将表单里的画师名列表与分账映射统一解析为实体 id 列表与 id->金额映射（非稿件支持可选画师但不记分账） */
fun resolveFormArtists(form: ImportForm, book: ArtistBook): Pair<List<String>, Map<String, Long>> {
    if (form.selfMade) return emptyList<String>() to emptyMap()
    val isArtwork = form.kind == ArtKind.Artwork
    val ids = ArrayList<String>()
    val pricesById = LinkedHashMap<String, Long>()
    val cleanMap = if (isArtwork) form.artistPrices.entries.associate { it.key.trim() to it.value } else emptyMap()
    for (rawName in form.effectiveArtistNames) {
        val id = checkNotNull(book.ensure(rawName)) { "无法保存画师「$rawName」" }
        if (id !in ids) ids += id
        if (isArtwork) {
            val p = cleanMap[rawName] ?: book.byId(id)?.name?.let { cleanMap[it] }
            if (p != null && p >= 0L) pricesById[id] = p
        }
    }
    return ids to (if (isArtwork && ids.size >= 2) pricesById else emptyMap())
}

/** 一次导入复用冲突文件名单。ID 撞上已存在的记录时重新分配，不覆盖原稿。 */
class ArtworkImporter(private val root: File, private val tax: Taxonomy?) {
    private val checks = ArtworkChecks(root)

    fun create(row: JSONObject): String = checks.run {
        var id = checkNotNull(row.strOrNull("id")).checkedId()
        repeat(5) {
            if (id.lowercase() !in checks.conflicted && java.nio.file.Files.notExists(artworkFile(root, id).toPath())) {
                check(ArtworkCommands.commit(root, id, row, tax, bumpRev = false, createOnly = true)) { "稿件未能写入，请检查目录和同步状态" }
                return@run id
            }
            id = newId()
            row.put("id", id)
        }
        error("无法分配新的稿件 ID")
    }
}

data class FormEntities(val artistIds: List<String>, val prices: Map<String, Long>, val tagIds: List<String>)

/** 需要的实体必须全部保存。输入名为空才表示用户没有填写。 */
fun resolveFormEntities(form: ImportForm, artists: ArtistBook, tags: TagBook): FormEntities {
    val (ids, prices) = resolveFormArtists(form, artists)
    val tagIds = form.tags.map(String::trim).filter(String::isNotEmpty).distinct().map { name ->
        checkNotNull(tags.ensure(name)) { "无法保存标签「$name」" }
    }
    return FormEntities(ids, prices, tagIds.distinct())
}

/** 统一写入稿件 JSON 的画师字段（单画师只写 `artist_id`，合作稿同步写 `artist_ids` 与可选 `artist_prices`） */
fun putArtistsToJson(o: JSONObject, artistIds: List<String>, artistPrices: Map<String, Long> = emptyMap()) {
    val cleanIds = artistIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    if (cleanIds.isEmpty()) {
        o.put("artist_id", JSONObject.NULL)
        o.remove("artist_ids")
        o.remove("artist_prices")
        return
    }
    o.put("artist_id", cleanIds.first())
    if (cleanIds.size == 1) {
        o.remove("artist_ids")
        o.remove("artist_prices")
    } else {
        o.put("artist_ids", JSONArray().also { arr -> cleanIds.forEach { arr.put(it) } })
        val validPrices = cleanIds.mapNotNull { id -> artistPrices[id]?.takeIf { it >= 0L }?.let { id to it } }
        if (validPrices.isEmpty()) {
            o.remove("artist_prices")
        } else {
            o.put("artist_prices", JSONObject().also { po -> validPrices.forEach { (k, v) -> po.put(k, v) } })
        }
    }
}

data class ImportResult(
    val done: Int,
    val failed: Int,
    val firstError: String? = null,
    val skipped: Int = 0,
    val versions: Int = 0,
    val createdIds: List<String> = emptyList(),
    val appendedVersionIds: Set<String> = emptySet(),
    val retainedDuplicates: Int = 0,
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
    artistIds: List<String> = listOfNotNull(artistId),
    artistPrices: Map<String, Long> = emptyMap(),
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
    if (!form.selfMade) {
        putArtistsToJson(this, artistIds, if (isArtwork) artistPrices else emptyMap())
    } else {
        putArtistsToJson(this, emptyList())
    }
    if (form.selfMade) put("self_made", true) else remove("self_made")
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
    val (artistIds, rawArtistPrices, tagIds) = runCatching { resolveFormEntities(form, artists, tags) }
        .onFailure { VaultLog.failure("导入 · 保存画师和标签", it) }
        .getOrElse { return ImportResult(0, initialFailed + stored.size, it.message ?: "实体保存失败") }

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
    val importer = ArtworkImporter(root, tax)

    uniq.forEachIndexed { idx, s ->
        val price = when {
            total == null -> null
            per == null -> total
            idx == 0 -> total - per * (m - 1)
            else -> per
        }
        val itemArtistPrices = if (m <= 1 || rawArtistPrices.isEmpty()) {
            rawArtistPrices
        } else {
            rawArtistPrices.mapValues { (_, v) ->
                val p = v / m
                if (idx == 0) v - p * (m - 1) else p
            }
        }
        runCatching {
            val id = newId()
            val o = newArtJson(
                id = id,
                form = form,
                artistId = artistIds.firstOrNull(),
                tagIds = tagIds,
                now = now,
                price = price,
                versions = JSONArray().put(s.toVersionJson(primary = true)),
                artistIds = artistIds,
                artistPrices = itemArtistPrices,
            )
            createdIds += importer.create(o)
            done++
        }.onFailure {
            VaultLog.failure("批量导入 · 写入稿件", it)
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
    val (artistIds, artistPrices, tagIds) = runCatching { resolveFormEntities(form, artists, tags) }
        .onFailure { VaultLog.failure("导入 · 保存画师和标签", it) }
        .getOrElse { return ImportResult(0, initialFailed + stored.size, it.message ?: "实体保存失败") }

    val uniq = ArrayList<StoredBlob>(stored.size)
    val seen = HashSet<String>()
    var skipped = 0
    stored.forEach { s ->
        if (s.sha in knownBlobs || !seen.add(s.sha)) skipped++ else uniq += s
    }
    if (uniq.isEmpty()) return ImportResult(0, initialFailed, initialError, skipped)

    val versions = JSONArray()
    uniq.forEachIndexed { i, s ->
        versions.put(s.toVersionJson(primary = i == 0, label = versionLabelForName(s.srcName)))
    }
    val id = runCatching {
        val o = newArtJson(
            id = newId(),
            form = form,
            artistId = artistIds.firstOrNull(),
            tagIds = tagIds,
            now = now,
            price = form.priceTotal,
            versions = versions,
            artistIds = artistIds,
            artistPrices = artistPrices,
        )
        ArtworkImporter(root, tax).create(o)
    }.getOrElse {
        VaultLog.failure("导入多版本稿件", it)
        return ImportResult(0, initialFailed + uniq.size, "写入失败：${it.message}", skipped)
    }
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
    labelFromFile: Boolean = true,
): ImportResult {
    val f = runCatching { artworkFile(root, artId) }.getOrNull()
    if (f == null || !f.isFile) return ImportResult(0, stored.size + initialFailed, "找不到这一个槽的记录")
    val added = ArrayList<JSONObject>()
    val seen = HashSet<String>()
    var done = 0
    var skipped = 0
    stored.forEach { s ->
        if (s.sha in knownBlobs || !seen.add(s.sha)) {
            skipped++
        } else {
            added += s.toVersionJson(primary = false, label = if (labelFromFile) versionLabelForName(s.srcName) else null)
            done++
        }
    }
    if (added.isEmpty()) return ImportResult(0, initialFailed, initialError, skipped)

    runCatching {
        val raw = f.readText(Charsets.UTF_8)
        val o = JSONObject(raw)
        val vs = o.getJSONArray("versions")
        val activeBlobs = checkedArt(raw, artId).versions.mapTo(hashSetOf()) { it.blob }
        check(added.none { it.getString("blob") in activeBlobs }) { "已有相同版本，请刷新后重试" }
        if ((0 until vs.length()).none { vs.optJSONObject(it)?.optBoolean("is_primary") == true }) {
            added.firstOrNull()?.put("is_primary", true)
        }
        added.forEach { vs.put(it) }
        o.put("versions", vs)
        if (!ArtworkCommands.commit(root, artId, o, origText = raw)) error("写盘失败")
    }.onFailure {
        VaultLog.failure("追加版本", it, f.name)
        return ImportResult(0, done + initialFailed, "写入失败：${it.message}", skipped)
    }
    return ImportResult(done, initialFailed, initialError, skipped,
        appendedVersionIds = added.mapTo(hashSetOf()) { it.getString("id") })
}

suspend fun updateArtwork(
    root: File,
    artId: String,
    form: ImportForm,
    artists: ArtistBook,
    tags: TagBook,
    tax: Taxonomy? = null,
    expected: Art? = null,
): Boolean = ArtworkCommands.edit(root, artId, form, artists, tags, tax, expected)

suspend fun updateArtworkOutcome(
    root: File,
    artId: String,
    form: ImportForm,
    artists: ArtistBook,
    tags: TagBook,
    tax: Taxonomy? = null,
    expected: Art? = null,
): ArtworkCommands.EditOutcome = ArtworkCommands.editWithOutcome(root, artId, form, artists, tags, tax, expected)
