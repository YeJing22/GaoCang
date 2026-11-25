package com.yejing.artvault

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 一个版本：带背景 / 透明底 / 线稿 …… */
data class Ver(
    /** 版本自己的身份。blob 只是内容指纹（同一张图可能出现两次），不能拿来当身份；
     * 撤销、拆版本、导入去重（C/D 阶段）都要认这个 id */
    val id: String,
    val blob: String,
    val label: String,
    val ext: String,
    val w: Int,
    val h: Int,
    val hasAlpha: Boolean,
    val isPrimary: Boolean,
)

/**
 * 稿件类型：
 * - [Artwork] 普通稿件（JSON 不写 `kind` 键，解析缺省即普通稿）
 * - [NonArt] 非稿件（JSON 写 `"non_art"`；兼容历史 `"derived"` / `"fill"`），
 *   二级分类（制品 / 捏人 / 表格 / 自定义）通过 `folder_id` 存放在 `meta/folders.json`。
 */
enum class ArtKind(val wire: String?) {
    Artwork(null),
    NonArt("non_art"),
}

/**
 * 一条单边出链：当前条目主动关联到 [targetId]，可附带关系标签 [label]。
 * 反向链接在内存按需倒排，避免双边写盘引发 Syncthing 冲突。
 */
data class ArtLink(
    val targetId: String,
    val label: String = "",
)

/**
 * 按两端类型返回预置默认关系标签：
 * - 稿件 ↔ 稿件：仅内置「设定图」「公式立绘」
 * - 稿件 ↔ 非稿件：内置「制品」「表格」「捏人」
 * - 非稿件 ↔ 非稿件：不内置任何默认字段
 */
fun defaultLinkLabels(fromKind: ArtKind, toKind: ArtKind): List<String> = when {
    fromKind == ArtKind.Artwork && toKind == ArtKind.Artwork -> listOf("设定图", "公式立绘")
    fromKind == ArtKind.NonArt && toKind == ArtKind.NonArt -> emptyList()
    else -> listOf("制品", "表格", "捏人")
}

/** 一个槽位 */
data class Art(
    val id: String,
    val title: String,
    /** 自由备注（v2-B：搜索需要它） */
    val note: String = "",
    val receivedAt: String?,
    /** 日期是从图片文件时间推断出来的，不是人工确认过的 */
    val dateGuessed: Boolean = false,
    /** 星标（收藏）。JSON 里没有这个键 = false */
    val starred: Boolean = false,
    val updatedAt: String? = null,
    val priceTotal: Long?,
    val platform: String,
    /** 画师实体 id；null = 没填。**只认 id，名字看 [ArtistBook]** */
    val artistId: String? = null,
    /**
     * 自己画的（没有画师）。与「没填」是两件事：
     * - `artistId = null, selfMade = false` → 没填
     * - `artistId = null, selfMade = true`  → 自制
     * 不建一个叫「自制」的画师实体，否则它会混进画师页、花费榜、占比条。
     */
    val selfMade: Boolean = false,
    /** 世界观（设定归属，单值） */
    val worldId: String? = null,
    /** 归档文件夹 id（导出用，**与世界观解耦**，人工指定） */
    val folderId: String? = null,
    val roleIds: List<String> = emptyList(),
    /** 标签实体 id 列表。**只认 id，名字看 [TagBook]** */
    val tagIds: List<String> = emptyList(),
    val versions: List<Ver>,
    val kind: ArtKind = ArtKind.Artwork,
    /** 单边出链列表（双向多对多关联，兼容历史 `source_art_id`） */
    val links: List<ArtLink> = emptyList(),
    /** 盘上 `kind` 键的原文。parseArt 已把未知值折成 Artwork，Doctor 靠它发现拼错 */
    val rawKind: String? = null,
) {
    val primary: Ver? get() = versions.firstOrNull { it.isPrimary } ?: versions.firstOrNull()
}

/**
 * 从一条稿件 JSON 解析出 [Art]。
 * 抽成顶层函数是为了让回收站能复用——那里的文件已经不在 `meta/artworks/` 里，
 * 但也得按同一套规则解析，否则回收站和库里对「什么算合法稿件」的判断会漂。
 */
/**
 * 读一个**可能为 null 的字符串**。
 *
 * 坑：Android 的 org.json 里 `optString("k")` 遇到 JSON `null` 返回的是**字符串 "null"**，
 * 不是 ""。直接用 `optString(...).takeIf { it.isNotBlank() }` 会把「没填画师」读成
 * `artistId = "null"` —— 一个指向不存在实体的假引用：详情页显示「档案缺失」，
 * 统计里多出一个假的画师行，而人眼根本看不出问题出在哪。所有可空字符串都必须走这里。
 */
internal fun JSONObject.strOrNull(key: String): String? =
    if (isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }

internal fun parseArt(text: String): Art? {
    val o = JSONObject(text)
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
        // 兼容历史单边键 source_art_id：读时并入 links，不丢旧关联
        val legacySrc = o.strOrNull("source_art_id")
        if (legacySrc != null && seen.add(legacySrc)) {
            add(ArtLink(legacySrc, "制品"))
        }
    }
    return Art(
        id = o.optString("id"),
        title = o.strOrNull("title").orEmpty(),
        note = o.strOrNull("note").orEmpty(),
        receivedAt = o.strOrNull("received_at"),
        // PC 端写 received_inferred、App 写 received_at_guessed，两个都认
        dateGuessed = o.optBoolean("received_at_guessed") || o.optBoolean("received_inferred"),
        starred = o.optBoolean("starred"),
        updatedAt = o.strOrNull("updated_at"),
        priceTotal = if (o.isNull("price_total")) null else o.optLong("price_total"),
        platform = o.optString("platform"),
        artistId = o.strOrNull("artist_id"),
        selfMade = o.optBoolean("self_made"),
        // 旧 schema 的 world_ids 是数组——不是兼容层，只是防止 Syncthing 把老文件
        // 复活回来时把 App 带崩：读成单值，最多退化成「未归类」
        worldId = o.strOrNull("world_id")
            ?: o.optJSONArray("world_ids")?.optString(0)?.takeIf { it.isNotBlank() },
        folderId = o.strOrNull("folder_id"),
        roleIds = o.strList("character_ids"),
        tagIds = o.strList("tag_ids"),
        versions = vs,
        // 未知字符串一律当普通稿，不能静默变成「不统计」的隐形数据，由 Doctor 报
        kind = when (rawKind) {
            "non_art", "derived", "fill" -> ArtKind.NonArt
            else -> ArtKind.Artwork
        },
        links = parsedLinks,
        rawKind = rawKind,
    )
}

class Library(
    val artworksDir: File,
    val thumbsDir: File,
    val blobsDir: File?,
    val demo: Boolean,
) {
    /**
     * 读全部稿件：分片并行解析（上限 4），结果与串行一致。
     *
     * 只在「冷启动」和「外部改动（Syncthing 拉回一批）」时走这条路；
     * 自己写盘的刷新走 [loadPatched]，只重读变动的那几条。
     * 试过按 (mtime, size) 逐文件校验——在 Android 上 stat 和读文件一样贵，
     * 1782 个文件光 stat 就要 500ms，比并行全解析还慢。
     */
    suspend fun load(): List<Art> = coroutineScope {
        val files = artworksDir.listFiles { f -> f.isFile && f.extension == "json" } ?: emptyArray()
        if (files.isEmpty()) return@coroutineScope emptyList()
        val parts = minOf(4, maxOf(2, Runtime.getRuntime().availableProcessors()))
        files.toList().chunked((files.size + parts - 1) / parts)
            .map { chunk ->
                async(Dispatchers.Default) {
                    chunk.mapNotNull { f ->
                        runCatching {
                            val parsed = parseArt(f.readText())
                            if (parsed == null) {
                                android.util.Log.e("GaoCangIO", "parseArt returned null (empty versions?): ${f.name}")
                            }
                            parsed
                        }.onFailure { err ->
                            android.util.Log.e("GaoCangIO", "parseArt failed: ${f.name}", err)
                        }.getOrNull()
                    }
                }
            }
            .awaitAll()
            .flatten()
            .sortedWith(compareByDescending<Art> { it.receivedAt ?: "" })
    }

    fun thumb(v: Ver): File = File(thumbsDir, "${v.blob}.w640.webp")

    /** 原图；演示模式没有原图，回落到缩略图 */
    fun blob(v: Ver): File? =
        blobsDir?.let { File(File(it, v.blob.take(2)), "${v.blob}.${v.ext}") }?.takeIf { it.isFile }

    fun image(v: Ver): File = blob(v) ?: thumb(v)
}

/**
 * 设备本地单文件稿件快照缓存（存 `ctx.cacheDir`，不碰 `meta/`）。
 *
 * Android 外置存储 FUSE 层逐个打开 2000 个小 JSON 文件需要 ~700-800ms；
 * 将解析好的列表合并写入内部闪存单文件后，冷启动只需校验 `artworksDir.lastModified()` + 文件数
 * （2 次系统调用 <2ms），命中即可在 ~50ms 内读完全库。
 * Syncthing 与 App 本身均采用 `.tmp` + `rename` 原子写，任何增删改都会推进目录 `mtime`，
 * 一旦目录 `mtime` 或文件数变化立即自动失效并回退全量读取。
 */
internal object LibraryCache {
    private const val FILE_NAME = "vault_art_cache_v2.json"

    fun dirStamp(artworksDir: File): Pair<Long, Int> {
        val mtime = artworksDir.lastModified()
        val count = artworksDir.list { _, name -> name.endsWith(".json") }?.size ?: 0
        return mtime to count
    }

    fun tryLoad(ctx: Context, root: File, artworksDir: File): List<Art>? {
        val cache = File(ctx.cacheDir, FILE_NAME)
        if (!cache.isFile) return null
        val (dirMtime, fileCount) = dirStamp(artworksDir)
        return runCatching {
            val o = JSONObject(cache.readText())
            if (o.optString("root") != root.absolutePath) return null
            if (o.optLong("dir_mtime", -1L) != dirMtime) return null
            if (o.optInt("count", -1) != fileCount) return null
            val arr = o.optJSONArray("arts") ?: return null
            val out = ArrayList<Art>(arr.length())
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                parseArt(item.toString())?.let { out += it }
            }
            out
        }.getOrNull()
    }

    fun save(ctx: Context, root: File, artworksDir: File, arts: List<Art>) {
        runCatching {
            val (dirMtime, fileCount) = dirStamp(artworksDir)
            val arr = JSONArray()
            arts.forEach { a -> arr.put(artToCacheJson(a)) }
            val o = JSONObject()
                .put("root", root.absolutePath)
                .put("dir_mtime", dirMtime)
                .put("count", fileCount)
                .put("arts", arr)
            val dst = File(ctx.cacheDir, FILE_NAME)
            val tmp = File(ctx.cacheDir, "$FILE_NAME.tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(dst)) {
                tmp.copyTo(dst, overwrite = true)
                tmp.delete()
            }
        }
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
            .put("updated_at", a.updatedAt ?: JSONObject.NULL)
            .put("price_total", a.priceTotal ?: JSONObject.NULL)
            .put("platform", a.platform)
            .put("artist_id", a.artistId ?: JSONObject.NULL)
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

/**
 * 演示数据：首次启动把 assets/demo 解到 cache，之后当普通库目录读。
 * **目录结构与真库完全一致**（meta/artworks + meta/artists + meta/taxonomy.json + meta/tags.json + thumbs），
 * 只是在 load() 时按只读打开——这样演示态和真库走同一套代码，不会长出第二种行为。
 * 标记带版本号：assets 布局变了就自动重解一次。
 */
object Demo {
    private const val MARK = ".ok.v4"

    fun ensure(ctx: Context): File {
        val dir = File(ctx.cacheDir, "demo")
        val mark = File(dir, MARK)
        if (mark.exists()) return dir

        dir.deleteRecursively()
        copyAssetTree(ctx, "demo", dir)
        mark.createNewFile()
        return dir
    }

    private fun copyAssetTree(ctx: Context, src: String, dst: File) {
        val children = ctx.assets.list(src).orEmpty()
        if (children.isEmpty()) {
            // 空目录（如 meta/artists）在打包时会被 aapt 丢掉，list 对它也返回空——
            // 这时按文件打开会抛异常，两种情况都当「空目录」跳过
            runCatching {
                dst.parentFile?.mkdirs()
                ctx.assets.open(src).use { i ->
                    dst.outputStream().use { o -> i.copyTo(o, 64 * 1024) }
                }
            }
        } else {
            dst.mkdirs()
            children.forEach { copyAssetTree(ctx, "$src/$it", File(dst, it)) }
        }
    }
}
