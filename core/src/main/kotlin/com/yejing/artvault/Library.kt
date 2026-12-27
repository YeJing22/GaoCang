package com.yejing.artvault

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

/** 一个版本：带背景 / 透明底 / 线稿 …… */
data class Ver(
    val id: String,
    val blob: String,
    val label: String,
    val ext: String,
    val w: Int,
    val h: Int,
    val hasAlpha: Boolean,
    val isPrimary: Boolean,
)

enum class ArtKind(val wire: String?) {
    Artwork(null),
    NonArt("non_art"),
}

data class ArtLink(
    val targetId: String,
    val label: String = "",
)

/** 成对双向关联预设：[leftLabel] 是左图身份（写在右图指向左图的 link 上），[rightLabel] 是右图身份（写在左图指向右图的 link 上） */
data class LinkPairPreset(
    val leftLabel: String,
    val rightLabel: String,
    val chipText: String = if (leftLabel == rightLabel) leftLabel else "$leftLabel ⇄ $rightLabel",
) {
    val isSymmetric: Boolean get() = leftLabel == rightLabel
}

fun linkPairPresets(leftKind: ArtKind, rightKind: ArtKind): List<LinkPairPreset> = when {
    leftKind == ArtKind.Artwork && rightKind == ArtKind.Artwork -> listOf(
        LinkPairPreset("正稿", "草稿"),
        LinkPairPreset("正稿", "设定图"),
        LinkPairPreset("正稿", "公式立绘"),
        LinkPairPreset("立绘", "服设"),
        LinkPairPreset("正稿", "赠图"),
        LinkPairPreset("原图", "色稿"),
        LinkPairPreset("对图", "对图"),
        LinkPairPreset("同批次", "同批次"),
    )
    leftKind == ArtKind.Artwork && rightKind == ArtKind.NonArt -> listOf(
        LinkPairPreset("原图", "制品"),
        LinkPairPreset("正稿", "设定图"),
        LinkPairPreset("原图", "二创"),
        LinkPairPreset("原图", "表格"),
        LinkPairPreset("原图", "捏人"),
        LinkPairPreset("同批次", "同批次"),
    )
    leftKind == ArtKind.NonArt && rightKind == ArtKind.Artwork ->
        linkPairPresets(ArtKind.Artwork, ArtKind.NonArt).map { p ->
            LinkPairPreset(p.rightLabel, p.leftLabel)
        }
    else -> listOf(
        LinkPairPreset("原设", "二创"),
        LinkPairPreset("对图", "对图"),
        LinkPairPreset("同批次", "同批次"),
    )
}

fun singleSideLinkLabels(targetKind: ArtKind, viewerKind: ArtKind): List<String> = when {
    viewerKind == ArtKind.Artwork && targetKind == ArtKind.Artwork ->
        listOf("正稿", "草稿", "设定图", "公式立绘", "立绘", "服设", "赠图", "原图", "色稿", "对图", "同批次")
    targetKind == ArtKind.NonArt ->
        listOf("制品", "设定图", "二创", "表格", "捏人", "同批次")
    else ->
        listOf("原图", "正稿", "立绘", "原设", "二创", "同批次")
}

fun defaultLinkLabels(fromKind: ArtKind, toKind: ArtKind): List<String> = when {
    fromKind == ArtKind.Artwork && toKind == ArtKind.Artwork -> listOf("设定图", "公式立绘")
    fromKind == ArtKind.NonArt && toKind == ArtKind.NonArt -> emptyList()
    else -> listOf("制品", "表格", "捏人")
}

private val SYMMETRIC_LINK_LABELS = setOf("对图", "同批次", "同画师", "同系列", "拆分", "差分")

/**
 * 已知 [otherArt] 单向指向当前条目且标当前条目为 [otherToSelfLabel]（即「当前条目 是 对方 的 [otherToSelfLabel]」），
 * 反推「对方 是 当前条目 的什么身份」。无法唯一确定时返回 `null`（如对方标我为「正稿」，对方可能是草稿/设定图/赠图）。
 */
fun inferInverseLinkLabel(
    otherToSelfLabel: String,
    otherArt: Art? = null,
    folders: FolderBook? = null,
): String? {
    val lbl = otherToSelfLabel.trim()
    if (lbl.isEmpty()) return ""
    if (lbl in SYMMETRIC_LINK_LABELS) return lbl
    return when (lbl) {
        "草稿", "线稿", "设定图", "公式立绘", "赠图", "服设" -> "正稿"
        "制品", "表格", "捏人", "二创", "色稿" -> "原图"
        "原图", "原稿" -> {
            if (otherArt?.rawKind == "derived") "制品"
            else {
                val fld = otherArt?.folderId?.let { folders?.byId(it) }
                when {
                    fld == null -> null
                    fld.system == SYS_NON_ART_DERIVED || fld.name == "制品" -> "制品"
                    fld.system == SYS_NON_ART_SHEET || fld.name == "表格" -> "表格"
                    fld.system == SYS_NON_ART_PICREW || fld.name == "捏人" -> "捏人"
                    else -> null
                }
            }
        }
        else -> null
    }
}

/** 未补齐双向前的旧单向反链角标展示文案：能唯一反推则展示反推词，未知词带 `← ` 前缀明确方向。 */
fun formatBacklinkDisplayLabel(
    otherToSelfLabel: String,
    otherArt: Art? = null,
    folders: FolderBook? = null,
): String {
    val inferred = inferInverseLinkLabel(otherToSelfLabel, otherArt, folders)
    if (inferred != null) return inferred
    val raw = otherToSelfLabel.trim()
    return if (raw.isEmpty()) "" else "← $raw"
}

/** 一个槽位 */
data class Art(
    val id: String,
    val title: String,
    val note: String = "",
    val receivedAt: String?,
    val dateGuessed: Boolean = false,
    val starred: Boolean = false,
    /** 常用参考标记（跨来源、独立于星标与作品关联） */
    val reference: Boolean = false,
    val updatedAt: String? = null,
    val priceTotal: Long?,
    val platform: String,
    val artistId: String? = null,
    /** 全部参与画师（单画师时可为空并回退 [artistId]，多画师合作稿存有序列表且首项同步写入 [artistId]） */
    val artistIds: List<String> = emptyList(),
    /** 合作稿各画师分摊金额（key = 画师实体 id，value = 整数元；0 元有效） */
    val artistPrices: Map<String, Long> = emptyMap(),
    val selfMade: Boolean = false,
    val worldId: String? = null,
    val folderId: String? = null,
    val roleIds: List<String> = emptyList(),
    val tagIds: List<String> = emptyList(),
    val versions: List<Ver>,
    val kind: ArtKind = ArtKind.Artwork,
    val links: List<ArtLink> = emptyList(),
    val rawKind: String? = null,
    val revision: Long = 1,
) {
    val primary: Ver? get() = versions.firstOrNull { it.isPrimary } ?: versions.firstOrNull()
    val allArtistIds: List<String>
        get() = if (artistIds.isNotEmpty()) artistIds else listOfNotNull(artistId)
}

/**
 * 计算某位画师在本件稿件中的花费份额（整数元；0 元有效，未记价返回 null）。
 * 若为合作稿且填写了自定义 [Art.artistPrices]，优先取该画师的明确分账；
 * 若部分画师已填明确分账，其余未单填画师平摊剩余金额；全未单填则按合作人数整数均摊（余数归首名）。
 */
fun Art.artistShareFor(targetId: String): Long? {
    val ids = allArtistIds
    if (targetId !in ids) return null
    artistPrices[targetId]?.let { return it }
    val total = priceTotal ?: return null
    if (ids.size <= 1) return total
    val explicitIds = ids.filter { artistPrices.containsKey(it) }
    if (explicitIds.isNotEmpty()) {
        val explicitSum = explicitIds.sumOf { artistPrices.getValue(it) }
        val remTotal = (total - explicitSum).coerceAtLeast(0L)
        val unallocated = ids.filterNot { artistPrices.containsKey(it) }
        if (unallocated.isEmpty()) return 0L
        val per = remTotal / unallocated.size
        return if (targetId == unallocated.first()) remTotal - per * (unallocated.size - 1) else per
    }
    val per = total / ids.size
    return if (targetId == ids.first()) total - per * (ids.size - 1) else per
}

/** 将整数元总价均摊给有序 id 列表（余数顺次 +1 给前几项，总和精确等于 [total]） */
fun splitMoneyEvenly(total: Long, ids: List<String>): Map<String, Long> {
    val uniq = ids.distinct()
    if (uniq.isEmpty()) return emptyMap()
    val safeTotal = total.coerceAtLeast(0L)
    val base = safeTotal / uniq.size
    val rem = (safeTotal % uniq.size).toInt()
    return LinkedHashMap<String, Long>(uniq.size).also { out ->
        uniq.forEachIndexed { idx, k -> out[k] = if (idx < rem) base + 1L else base }
    }
}

/** 人均分摊计算：附属角色/宠物不计入分母，全为宠物时回退到全部角色避免除零，余数归第一位 */
fun Art.shareFor(roleId: String, petIds: Set<String>): Long {
    val price = priceTotal ?: return 0
    if (roleId !in roleIds) return 0
    val participants = roleIds.filter { it !in petIds }.ifEmpty { roleIds }
    if (participants.isEmpty() || roleId !in participants) return 0
    val per = price / participants.size
    return if (roleId == participants.first()) price - per * (participants.size - 1) else per
}

/** 计算一对角色在库里的同框稿件数（不含顺序，A+B == B+A） */
fun computeCoAppearCounts(arts: List<Art>): Map<Pair<String, String>, Int> {
    val counts = HashMap<Pair<String, String>, Int>()
    arts.forEach { a ->
        val rs = a.roleIds.distinct()
        if (rs.size < 2) return@forEach
        for (i in 0 until rs.size) {
            for (j in i + 1 until rs.size) {
                val k = if (rs[i] < rs[j]) rs[i] to rs[j] else rs[j] to rs[i]
                counts[k] = (counts[k] ?: 0) + 1
            }
        }
    }
    return counts
}

fun pairKey(a: String, b: String): Pair<String, String> = if (a < b) a to b else b to a

/** 标签串 ⇄ 列表。全项目统一解析口径 */
fun tagList(s: String): List<String> =
    s.split(',', '，', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }

/** 点候选标签：已有就删掉，没有就追加，结果仍写回空格分隔的字符串 */
fun toggleTag(s: String, tag: String): String {
    val cur = tagList(s)
    return (if (tag in cur) cur - tag else cur + tag).joinToString(" ")
}

/**
 * 读一个可能为 null 的字符串。
 * Android 的 org.json 里 `optString("k")` 遇到 JSON `null` 返回的是字符串 `"null"`，
 * 所有可空字符串都必须走这里。
 */
fun JSONObject.strOrNull(key: String): String? =
    if (isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }

fun parseArt(text: String): Art? = parseArt(JSONObject(text))

internal fun parseArt(o: JSONObject): Art? {
    val arr = o.optJSONArray("versions") ?: return null
    val vs = (0 until arr.length()).mapNotNull { i ->
        val v = arr.optJSONObject(i) ?: return@mapNotNull null
        Ver(
            id = v.strOrNull("id").orEmpty(),
            blob = v.strOrNull("blob").orEmpty(),
            label = v.strOrNull("label").orEmpty(),
            ext = v.strOrNull("ext").orEmpty(),
            w = v.optInt("w"),
            h = v.optInt("h"),
            hasAlpha = v.optBoolean("has_alpha"),
            isPrimary = v.optBoolean("is_primary"),
        )
    }.filter { it.blob.isNotBlank() }
    if (vs.isEmpty()) return null
    val rawKind = o.strOrNull("kind")
    val parsedLinks = buildList {
        val seen = HashSet<String>()
        val lArr = o.optJSONArray("links")
        if (lArr != null) {
            for (i in 0 until lArr.length()) {
                val lo = lArr.optJSONObject(i) ?: continue
                val tid = lo.strOrNull("target_id") ?: continue
                if (seen.add(tid)) add(ArtLink(tid, lo.strOrNull("label").orEmpty()))
            }
        }
        val legacySrc = o.strOrNull("source_art_id")
        if (legacySrc != null && seen.add(legacySrc)) {
            add(ArtLink(legacySrc, "原图"))
        }
    }
    val selfMade = o.optBoolean("self_made")
    val singleArtist = if (selfMade) null else o.strOrNull("artist_id")
    val rawArtistIds = if (selfMade || (o.has("artist_id") && o.isNull("artist_id"))) {
        emptyList()
    } else {
        o.strList("artist_ids").distinct()
    }
    val parsedArtistIds = when {
        rawArtistIds.isNotEmpty() -> if (singleArtist != null && singleArtist !in rawArtistIds) {
            listOf(singleArtist) + rawArtistIds
        } else {
            rawArtistIds
        }
        singleArtist != null -> listOf(singleArtist)
        else -> emptyList()
    }
    val parsedArtistPrices = LinkedHashMap<String, Long>()
    if (parsedArtistIds.size >= 2) {
        val po = o.optJSONObject("artist_prices")
        if (po != null) {
            parsedArtistIds.forEach { aid ->
                if (!po.isNull(aid) && po.has(aid)) {
                    val v = po.optLong(aid, -1L)
                    if (v >= 0L) parsedArtistPrices[aid] = v
                }
            }
        }
    }
    return Art(
        id = o.optString("id"),
        title = o.strOrNull("title").orEmpty(),
        note = o.strOrNull("note").orEmpty(),
        receivedAt = o.strOrNull("received_at"),
        dateGuessed = o.optBoolean("received_at_guessed") || o.optBoolean("received_inferred"),
        starred = o.optBoolean("starred"),
        reference = o.optBoolean("reference"),
        updatedAt = o.strOrNull("updated_at"),
        priceTotal = if (o.isNull("price_total")) null else o.optLong("price_total"),
        platform = o.optString("platform"),
        artistId = parsedArtistIds.firstOrNull(),
        artistIds = parsedArtistIds,
        artistPrices = parsedArtistPrices,
        selfMade = selfMade,
        worldId = o.strOrNull("world_id")
            ?: o.optJSONArray("world_ids")?.optString(0)?.takeIf { it.isNotBlank() },
        folderId = o.strOrNull("folder_id"),
        roleIds = o.strList("character_ids"),
        tagIds = o.strList("tag_ids"),
        versions = vs,
        kind = when (rawKind) {
            "non_art", "derived", "fill" -> ArtKind.NonArt
            else -> ArtKind.Artwork
        },
        links = parsedLinks,
        rawKind = rawKind,
        revision = o.optLong("rev", 1L),
    )
}

class Library(
    val artworksDir: File,
    val thumbsDir: File,
    val blobsDir: File?,
    val demo: Boolean,
) {
    suspend fun load(): List<Art> = loadWithVerifiedRows(emptyMap())

    internal suspend fun loadWithVerifiedRows(
        verified: Map<String, Art>, onPartial: ((String) -> Unit)? = null,
    ): List<Art> = coroutineScope {
        val files = artworksDir.listFiles { f -> f.extension == "json" && f.nameWithoutExtension.validRecordId }
            ?: return@coroutineScope emptyList()
        if (files.isEmpty()) return@coroutineScope emptyList()
        val parts = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        files.toList().chunked((files.size + parts - 1) / parts)
            .map { chunk ->
                async(Dispatchers.IO) {
                    chunk.mapNotNull { file -> verified[file.nameWithoutExtension] ?: readLibraryRow(file, onPartial) }
                }
            }
            .awaitAll().flatten().sortedByDescending { Dates.sortKey(it.receivedAt) }
    }

    /** 本机写入只重读脏条目。同步新增的 ID 也要读入，无法读取的记录不当作已删除。 */
    fun loadChanges(previous: List<Art>, dirty: Set<String>, onPartial: ((String) -> Unit)? = null): List<Art> {
        val names = artworksDir.list() ?: return previous
        val before = previous.associateBy { it.id }
        return names.asSequence().filter { it.endsWith(".json") }
            .map { it.removeSuffix(".json") }.filter { it.validRecordId }
            .mapNotNull { id ->
                val known = before[id]
                if (known != null && id !in dirty) known
                else readLibraryRow(File(artworksDir, "$id.json"), onPartial) ?: known
            }.sortedByDescending { Dates.sortKey(it.receivedAt) }.toList()
    }

    fun thumb(v: Ver): File = File(thumbsDir, "${v.blob}.w640.webp")

    fun blob(v: Ver): File? =
        blobsDir?.let { File(File(it, v.blob.take(2)), "${v.blob}.${v.ext}") }?.takeIf { it.isFile }

    fun image(v: Ver): File = blob(v) ?: thumb(v)
}

/** 扫描文件属性，不重读原图或稿件内容。原子替换也会改变文件标识。 */
private fun fileMarks(dir: File, optional: Boolean = false): Map<String, String> {
    if (optional && Files.notExists(dir.toPath())) return emptyMap()
    val files = checkNotNull(dir.listFiles { f -> f.extension == "json" }) { "目录读取失败" }
    return files.associate { f ->
        val a = Files.readAttributes(f.toPath(), BasicFileAttributes::class.java, java.nio.file.LinkOption.NOFOLLOW_LINKS)
        check(a.isRegularFile)
        f.nameWithoutExtension to "${a.size()}|${a.lastModifiedTime()}|${a.fileKey()}"
    }
}

data class VaultStamp(
    val artworks: Map<String, String>,
    val tables: Map<String, String>,
    val artists: Map<String, String>,
)

data class EntityStamp(val tables: Map<String, String>, val artists: Map<String, String>) {
    fun withArtworks(marks: Map<String, String>?) = marks?.let { VaultStamp(it, tables, artists) }
}

fun entityStamp(root: File): EntityStamp? = runCatching {
    EntityStamp(fileMarks(File(root, "meta")), fileMarks(File(root, "meta/artists"), optional = true))
}.getOrNull()

fun vaultStamp(root: File): VaultStamp? = runCatching {
    entityStamp(root)?.withArtworks(fileMarks(ArtworkCommands.dir(root)))
}.getOrNull()

/** v6 快照保留每份稿件的文件属性。只复用当前仍能核对的行，不能把过期行用作读取失败的兜底。 */
object LibraryCache {
    private const val FILE_NAME = "vault_art_cache_v6.json"
    private fun forVault(cacheDir: File, root: File) =
        File(cacheDir, "vault_art_cache_v6_${root.absolutePath.toByteArray().recordDigest()}.json")

    data class Loaded(val arts: List<Art>, val marks: Map<String, String>?, val reused: Int,
        val partial: Set<String> = emptySet())
    private data class Snapshot(val arts: List<Art>, val marks: Map<String, String>)

    /** 仅供用户主动查找旧记录。缓存缺少未知键，不能作为正常读库、清理或合并的依据。 */
    internal fun rescueRow(cacheDir: File, root: File, id: String, legacy: Boolean): Pair<Long, String>? {
        cacheDir.safeDirectory()
        val file = if (legacy) File(cacheDir, FILE_NAME) else forVault(cacheDir, root)
        if (Files.notExists(file.toPath())) return null
        check(Files.isRegularFile(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
        val json = JSONObject(file.readBytes().strictText())
        if (json.strOrNull("root") != root.absolutePath) return null
        val rows = json.getJSONArray("arts")
        var result: String? = null
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            if (row.strOrNull("id") != id) continue
            check(result == null && row.strOrNull("file_mark") != null)
            row.remove("file_mark")
            result = row.toString()
        }
        return result?.let { file.lastModified() to it }
    }

    fun tryLoad(cacheDir: File, root: File, artworksDir: File): List<Art>? = runCatching {
        val saved = read(cacheDir, root) ?: return null
        saved.arts.takeIf { saved.marks == fileMarks(artworksDir) }
    }.getOrNull()

    private fun read(cacheDir: File, root: File): Snapshot? {
        val cache = forVault(cacheDir, root).takeIf { it.isFile } ?: File(cacheDir, FILE_NAME)
        if (!cache.isFile) return null
        return runCatching {
            val o = JSONObject(cache.readBytes().strictText())
            if (o.strOrNull("root") != root.absolutePath) return null
            val arr = o.getJSONArray("arts")
            val marks = HashMap<String, String>(arr.length())
            val arts = List(arr.length()) { i ->
                val row = arr.getJSONObject(i)
                val id = row.getString("id")
                check(id.validRecordId && marks.put(id, row.getString("file_mark")) == null)
                val art = checkNotNull(parseArt(row))
                check(art.id == id && art.versions.size == row.getJSONArray("versions").length())
                art
            }
            Snapshot(arts, marks)
        }.getOrNull()
    }

    /** 冷启动先解析本机快照，最后才取正式目录的文件属性。完全命中时没有外部 JSON 读写需要复扫。 */
    suspend fun open(cacheDir: File, root: File, lib: Library, useCache: Boolean): Loaded {
        val saved = if (useCache) read(cacheDir, root) else null
        val marks = runCatching { fileMarks(lib.artworksDir) }.getOrNull()
        if (saved != null && saved.marks == marks) return Loaded(saved.arts, marks, saved.arts.size)
        return refresh(cacheDir, root, lib, marks, saved)
    }

    suspend fun load(cacheDir: File, root: File, lib: Library, useCache: Boolean, stamp: VaultStamp?): List<Art> {
        val saved = if (useCache && stamp != null) read(cacheDir, root) else null
        return refresh(cacheDir, root, lib, stamp?.artworks, saved).arts
    }

    private suspend fun refresh(
        cacheDir: File, root: File, lib: Library, marks: Map<String, String>?, saved: Snapshot?,
    ): Loaded {
        if (marks == null) return Loaded(lib.load(), null, 0)
        val reused = saved?.arts?.filter { saved.marks[it.id] == marks[it.id] }?.associateBy { it.id }.orEmpty()
        val partial = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val arts = if (saved?.marks == marks) saved.arts else lib.loadWithVerifiedRows(reused) { partial.add(it) }
        // 读取正式记录期间可能遇到同步。变化时舍弃这次结果和属性，不能发布混合快照。
        if (!runCatching { marks == fileMarks(lib.artworksDir) }.getOrDefault(false)) {
            return Loaded(lib.load(), null, 0)
        }
        // 容错浏览可能跳过坏版本。不要用这种残缺的新行覆盖仍可用于救援的旧缓存。
        if (saved?.marks != marks && partial.isEmpty()) publish(cacheDir, root, arts, marks)
        return Loaded(arts, marks, reused.size, partial)
    }

    /** 供未持有加载前目录快照的调用方使用。不能把旧列表与新目录戳拼成有效缓存。 */
    fun save(cacheDir: File, root: File, artworksDir: File, arts: List<Art>) {
        runCatching {
            val marks = fileMarks(artworksDir)
            if (marks.size != arts.size || arts.any { !it.id.validRecordId ||
                    checkedArt(File(artworksDir, "${it.id}.json").readBytes().strictText(), it.id) != it }) return
            if (fileMarks(artworksDir) == marks) publish(cacheDir, root, arts, marks)
        }
    }

    private fun publish(cacheDir: File, root: File, arts: List<Art>, marks: Map<String, String>) {
        if (arts.size != marks.size || arts.mapTo(hashSetOf()) { it.id } != marks.keys) return
        runCatching {
            val rows = JSONArray()
            for (art in arts) rows.put(artToCacheJson(art).put("file_mark", marks.getValue(art.id)))
            val snapshot = JSONObject().put("root", root.absolutePath).put("arts", rows)
            writeRawAtomic(forVault(cacheDir, root), snapshot.toString())
        }.onFailure { VaultLog.w("GaoCangCache", "已跳过不可用的缓存") }
    }

    private fun artToCacheJson(a: Art): JSONObject {
        val vs = JSONArray()
        a.versions.forEach { v ->
            vs.put(
                JSONObject()
                    .put("id", v.id)
                    .put("blob", v.blob)
                    .put("label", v.label)
                    .put("ext", v.ext)
                    .put("w", v.w)
                    .put("h", v.h)
                    .put("has_alpha", v.hasAlpha)
                    .put("is_primary", v.isPrimary)
            )
        }
        return JSONObject()
            .put("id", a.id)
            .put("title", a.title)
            .put("note", a.note)
            .put("received_at", a.receivedAt ?: JSONObject.NULL)
            .put("received_at_guessed", a.dateGuessed)
            .put("starred", a.starred)
            .apply { if (a.reference) put("reference", true) }
            .put("updated_at", a.updatedAt ?: JSONObject.NULL)
            .put("rev", a.revision)
            .put("price_total", a.priceTotal ?: JSONObject.NULL)
            .put("platform", a.platform)
            .put("artist_id", a.allArtistIds.firstOrNull() ?: JSONObject.NULL)
            .apply {
                if (a.allArtistIds.size >= 2) {
                    put("artist_ids", JSONArray().also { arr -> a.allArtistIds.forEach { arr.put(it) } })
                    if (a.artistPrices.isNotEmpty()) {
                        put("artist_prices", JSONObject().also { po ->
                            a.artistPrices.forEach { (k, v) -> po.put(k, v) }
                        })
                    }
                }
            }
            .put("self_made", a.selfMade)
            .put("world_id", a.worldId ?: JSONObject.NULL)
            .put("folder_id", a.folderId ?: JSONObject.NULL)
            .put("character_ids", JSONArray().also { r -> a.roleIds.forEach { r.put(it) } })
            .put("tag_ids", JSONArray().also { t -> a.tagIds.forEach { t.put(it) } })
            .put("versions", vs)
            .apply {
                if (a.rawKind != null) put("kind", a.rawKind)
                if (a.links.isNotEmpty()) {
                    put("links", JSONArray().also { arr ->
                        a.links.forEach { l ->
                            arr.put(JSONObject().put("target_id", l.targetId).apply {
                                if (l.label.isNotBlank()) put("label", l.label)
                            })
                        }
                    })
                }
            }
    }
}
