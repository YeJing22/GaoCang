package com.yejing.artvault

import org.json.JSONArray
import java.time.Instant
import java.io.File

data class ScannedImageFile(
    val file: File,
    /** 相对于所选源目录的第一级子目录名；直接位于源目录下的散图为 null */
    val firstSubdir: String?,
)

data class FolderScanSummary(
    val images: List<ScannedImageFile>,
    val totalImageBytes: Long,
    val subDirNames: Set<String>,
    val nonImageCount: Int,
    /** 按出现次数降序排列的扩展名统计（如 `[("psd", 3), ("zip", 2)]`） */
    val nonImageExtCounts: List<Pair<String, Int>>,
) {
    fun extSummary(maxTypes: Int = 4): String {
        if (nonImageExtCounts.isEmpty()) return ""
        val head = nonImageExtCounts.take(maxTypes).joinToString("、") { (ext, n) ->
            val label = if (ext == "无后缀") ext else ".$ext"
            "$label ×$n"
        }
        return if (nonImageExtCounts.size > maxTypes) "$head 等" else head
    }
}

data class FolderImportOptions(
    val includeSubdirs: Boolean = true,
    val mapSubfolderToArchive: Boolean = true,
    val useFileNameAsTitle: Boolean = false,
    val fallbackFolderId: String? = null,
    val worldId: String? = null,
    val artist: String = "",
    val selfMade: Boolean = false,
    val tags: List<String> = emptyList(),
)

data class FolderBatchResult(
    val done: Int,
    val skipped: Int,
    val failed: Int,
    val firstError: String? = null,
    val cancelled: Boolean = false,
    val createdIds: List<String> = emptyList(),
)

private val BASE_SCAN_IMAGE_EXTS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif")
private val IGNORED_SCAN_NOISE_FILES = setOf("thumbs.db", "desktop.ini")
private val DEFAULT_VAULT_INTERNAL_DIRS = listOf("blobs", "thumbs", "meta", "相册")

fun isSilentSystemNoiseFile(name: String): Boolean {
    if (name.startsWith(".")) return true
    return name.lowercase() in IGNORED_SCAN_NOISE_FILES
}

/**
 * 校验源目录是否误选了当前库根目录或其自身的内部/镜像目录，返回非空字符串表示拦截原因。
 */
fun checkForbiddenScanSource(
    srcDir: File,
    vaultRoot: File?,
    internalDirs: List<String> = DEFAULT_VAULT_INTERNAL_DIRS,
): String? {
    if (vaultRoot == null) return null
    val srcCanon = runCatching { srcDir.canonicalFile }.getOrElse { srcDir.absoluteFile }
    val rootCanon = runCatching { vaultRoot.canonicalFile }.getOrElse { vaultRoot.absoluteFile }
    if (srcCanon == rootCanon) {
        return "不能直接选择当前稿仓根目录作为导入源，请选择存放待导入原图的文件夹。"
    }
    for (sub in internalDirs) {
        val blocked = runCatching { File(rootCanon, sub).canonicalFile }.getOrElse { File(rootCanon, sub).absoluteFile }
        val path = srcCanon.path
        val bPath = blocked.path
        if (path.equals(bPath, ignoreCase = true) ||
            path.startsWith(bPath + File.separator, ignoreCase = true)
        ) {
            return "所选目录属于稿仓自身的内部存储或导出「相册」目录，无需重复导入。"
        }
    }
    return null
}

/**
 * 毫秒级只读预扫描：统计图片文件、一级子目录集合与可见非图片文件分布，不解码任何文件内容。
 */
fun preScanLocalFolder(
    srcDir: File,
    vaultRoot: File?,
    includeSubdirs: Boolean,
    supportAvif: Boolean = true,
): FolderScanSummary {
    val rootCanon = vaultRoot?.let { r -> runCatching { r.canonicalFile }.getOrElse { r.absoluteFile } }
    val validExts = if (supportAvif) BASE_SCAN_IMAGE_EXTS + "avif" else BASE_SCAN_IMAGE_EXTS
    val images = ArrayList<ScannedImageFile>()
    var totalBytes = 0L
    val subDirs = LinkedHashSet<String>()
    var nonImgCount = 0
    val extCounts = HashMap<String, Int>()
    val visitedDirs = HashSet<String>()

    fun walk(dir: File, topSubdir: String?, depth: Int) {
        if (depth > 24) return
        val canon = runCatching { dir.canonicalFile }.getOrElse { dir.absoluteFile }
        // 若父级目录包含了当前稿仓根目录，直接整棵子树剪枝跳过，绝不把 blobs 或相册镜像扫进来
        if (rootCanon != null && canon.path.equals(rootCanon.path, ignoreCase = true)) return
        if (!visitedDirs.add(canon.path)) return

        val children = dir.listFiles() ?: return
        children.sortWith(compareBy({ !it.isFile }, { it.name.lowercase() }))
        for (child in children) {
            val name = child.name
            if (child.isDirectory) {
                if (!includeSubdirs || name.startsWith(".")) continue
                val nextTop = topSubdir ?: name
                walk(child, nextTop, depth + 1)
            } else if (child.isFile) {
                if (isSilentSystemNoiseFile(name)) continue
                val len = child.length()
                if (len <= 0L) continue
                val ext = child.extension.lowercase()
                if (ext in validExts) {
                    images += ScannedImageFile(child, topSubdir)
                    totalBytes += len
                    if (topSubdir != null) subDirs += topSubdir
                } else {
                    nonImgCount++
                    val key = ext.ifBlank { "无后缀" }
                    extCounts[key] = (extCounts[key] ?: 0) + 1
                }
            }
        }
    }

    walk(srcDir, topSubdir = null, depth = 0)
    val sortedExts = extCounts.entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .map { it.key to it.value }
    return FolderScanSummary(
        images = images,
        totalImageBytes = totalBytes,
        subDirNames = subDirs,
        nonImageCount = nonImgCount,
        nonImageExtCounts = sortedExts,
    )
}

/**
 * 解析单张扫描图片的入库类型与归档文件夹 ID（严格保护普通稿件与系统非稿件分区不串位）。
 */
fun resolveSubfolderMapping(
    firstSubdir: String?,
    mapSubfolder: Boolean,
    fallbackFolderId: String?,
    folders: FolderBook,
): Pair<ArtKind, String?> {
    if (!mapSubfolder || firstSubdir.isNullOrBlank()) {
        if (fallbackFolderId != null) {
            check(folders.byId(fallbackFolderId)?.isNonArt == false && folders.document?.current() == true) {
                "默认归档已变化，请重新选择"
            }
        }
        return ArtKind.Artwork to fallbackFolderId
    }
    val trimmed = firstSubdir.trim()
    if (trimmed.isEmpty() || trimmed == "未分类") {
        return ArtKind.Artwork to null
    }
    val document = folders.document
    check(document?.current() == true && document.file.canUpdateMetadata()) { "归档记录已变化，请刷新稿库" }
    val existing = folders.byName(trimmed)
    if (existing != null && existing.isNonArt) {
        return ArtKind.NonArt to existing.id
    }
    return ArtKind.Artwork to checkNotNull(folders.ensure(trimmed)) { "无法保存归档「$trimmed」" }
}

/** 两端的文件夹导入共用归档、画师和标签解析。按文件报告失败，不能把建档失败当作没填。 */
class FolderArtworkImporter(
    root: File,
    private val opts: FolderImportOptions,
    private val artists: ArtistBook,
    private val tags: TagBook,
    private val folders: FolderBook,
    private val tax: Taxonomy,
) {
    private val importer = ArtworkImporter(root, tax)
    private val now = Instant.now().toString()

    fun create(item: ScannedImageFile, blob: StoredBlob, receivedAt: String): String {
        val (kind, folderId) = resolveSubfolderMapping(
            item.firstSubdir, opts.includeSubdirs && opts.mapSubfolderToArchive, opts.fallbackFolderId, folders,
        )
        if (opts.worldId != null) {
            check(tax.document?.current() == true && tax.worlds.any { it.id == opts.worldId }) { "世界观已变化，请重新选择" }
        }
        val form = ImportForm(
            worldId = opts.worldId,
            folderId = folderId,
            title = if (opts.useFileNameAsTitle) item.file.nameWithoutExtension.trim() else "",
            artist = if (kind == ArtKind.Artwork) opts.artist else "",
            selfMade = kind == ArtKind.Artwork && opts.selfMade,
            tags = opts.tags,
            receivedAt = receivedAt,
            dateGuessed = true,
            kind = kind,
        )
        val (ids, shares, tagIds) = resolveFormEntities(form, artists, tags)
        return importer.create(newArtJson(
            id = newId(), form = form, artistId = ids.firstOrNull(), tagIds = tagIds,
            now = now, price = null, versions = JSONArray().put(blob.toVersionJson(primary = true)),
            artistIds = ids, artistPrices = shares,
        ))
    }
}
