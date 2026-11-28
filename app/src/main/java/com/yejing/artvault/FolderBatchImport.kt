package com.yejing.artvault

import android.content.Context
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.os.Build
import android.os.Environment
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.Label
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max

internal data class ScannedImageFile(
    val file: File,
    /** 相对于所选源目录的第一级子目录名；直接位于源目录下的散图为 null */
    val firstSubdir: String?,
)

internal data class FolderScanSummary(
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
)

private val BASE_IMAGE_EXTS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif")
private val IGNORED_NOISE_FILES = setOf("thumbs.db", "desktop.ini")
private val EXIF_EXTS = setOf("jpg", "jpeg", "heic", "heif", "webp")

internal fun isSilentSystemNoiseFile(name: String): Boolean {
    if (name.startsWith(".")) return true
    return name.lowercase() in IGNORED_NOISE_FILES
}

/**
 * 校验源目录是否误选了当前库根目录或其自身的内部/镜像目录，返回非空字符串表示拦截原因。
 */
internal fun checkForbiddenScanSource(srcDir: File, vaultRoot: File?): String? {
    if (vaultRoot == null) return null
    val srcCanon = runCatching { srcDir.canonicalFile }.getOrElse { srcDir.absoluteFile }
    val rootCanon = runCatching { vaultRoot.canonicalFile }.getOrElse { vaultRoot.absoluteFile }
    if (srcCanon == rootCanon) {
        return "不能直接选择当前稿仓根目录作为导入源，请选择存放待导入原图的文件夹。"
    }
    val internalDirs = listOf("blobs", "thumbs", "meta", Mirror.DIR)
    for (sub in internalDirs) {
        val blocked = runCatching { File(rootCanon, sub).canonicalFile }.getOrElse { File(rootCanon, sub).absoluteFile }
        val path = srcCanon.path
        val bPath = blocked.path
        if (path == bPath || path.startsWith(bPath + File.separator)) {
            return "所选目录属于稿仓自身的内部存储或导出「相册」目录，无需重复导入。"
        }
    }
    return null
}

/**
 * 毫秒级只读预扫描：统计图片文件、一级子目录集合与可见非图片文件分布，不解码任何文件内容。
 */
internal fun preScanLocalFolder(
    srcDir: File,
    vaultRoot: File?,
    includeSubdirs: Boolean,
    supportAvif: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
): FolderScanSummary {
    val rootCanon = vaultRoot?.let { r -> runCatching { r.canonicalFile }.getOrElse { r.absoluteFile } }
    val validExts = if (supportAvif) BASE_IMAGE_EXTS + "avif" else BASE_IMAGE_EXTS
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
        if (rootCanon != null && canon == rootCanon) return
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
internal fun resolveSubfolderMapping(
    firstSubdir: String?,
    mapSubfolder: Boolean,
    fallbackFolderId: String?,
    folders: FolderBook,
): Pair<ArtKind, String?> {
    if (!mapSubfolder || firstSubdir.isNullOrBlank()) {
        return ArtKind.Artwork to fallbackFolderId
    }
    val trimmed = firstSubdir.trim()
    if (trimmed.isEmpty() || trimmed == "未分类") {
        return ArtKind.Artwork to null
    }
    val existing = folders.byName(trimmed)
    if (existing != null && existing.isNonArt) {
        return ArtKind.NonArt to existing.id
    }
    return ArtKind.Artwork to folders.ensure(trimmed)
}

private fun inferFileReceivedAt(file: File): String {
    val ext = file.extension.lowercase()
    if (ext in EXIF_EXTS) {
        val exifDate = runCatching {
            val exif = ExifInterface(file.absolutePath)
            val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?.takeIf { it.isNotBlank() }
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME)?.takeIf { it.isNotBlank() }
            if (raw != null && raw.length >= 19 && !raw.startsWith("0000")) {
                val candidate = raw.substring(0, 10).replace(':', '-') + raw.substring(10, 19)
                candidate.takeIf { Dates.parse(it) != null }
            } else null
        }.getOrNull()
        if (exifDate != null) return exifDate
    }
    val ms = file.lastModified()
    if (ms > 0L) {
        val d = runCatching {
            Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toString()
        }.getOrNull()
        if (d != null) return d
    }
    return Dates.now().substring(0, 10)
}

private sealed interface FileStoreStep {
    data object Skipped : FileStoreStep
    data class Stored(val blob: StoredBlob) : FileStoreStep
}

private fun storeLocalImageSinglePass(
    root: File,
    file: File,
    knownBlobs: Set<String>,
    seenShas: MutableSet<String>,
): FileStoreStep {
    val ext = extOfMimeOrName("", file.name)
    if (ext == "avif" && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        error("Android 11 暂不支持解码 AVIF 图片")
    }
    val md = MessageDigest.getInstance("SHA-256")
    val staging = File(File(root, "blobs"), ".staging").apply { mkdirs() }
    val tmp = File(staging, "scan.${System.nanoTime()}.part")
    runCatching {
        file.inputStream().use { ins ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                    out.write(buf, 0, n)
                }
            }
        }
    }.getOrElse {
        tmp.delete()
        throw it
    }

    val sha = md.digest().joinToString("") { "%02x".format(it) }
    if (sha in knownBlobs || !seenShas.add(sha)) {
        tmp.delete()
        return FileStoreStep.Skipped
    }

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

    var origW = 0
    var origH = 0
    val bmp = runCatching {
        val src = ImageDecoder.createSource(blobFile)
        ImageDecoder.decodeBitmap(src) { dec, info, _ ->
            origW = info.size.width
            origH = info.size.height
            val m = max(origW, origH)
            if (m > 1400) dec.setTargetSampleSize((m + 1399) / 1400)
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            dec.isMutableRequired = false
        }
    }.getOrNull() ?: error("图片解码失败：${file.name}")

    val w = if (origW > 0) origW else bmp.width
    val h = if (origH > 0) origH else bmp.height
    val alpha = reallyHasAlpha(bmp)
    val thumbFile = File(File(root, "thumbs"), "$sha.w640.webp")
    if (!thumbFile.isFile) writeThumb(bmp, thumbFile)
    bmp.recycle()

    return FileStoreStep.Stored(
        StoredBlob(
            sha = sha,
            ext = ext,
            w = w,
            h = h,
            alpha = alpha,
            srcName = file.name,
        )
    )
}

/**
 * 单趟流式批量扫描入库：SHA-256 去重跳过、生成缩略图并经唯一入口 `ArtworkCommands.commit()` 写盘。
 */
internal suspend fun runFolderBatchImport(
    ctx: Context,
    root: File,
    images: List<ScannedImageFile>,
    opts: FolderImportOptions,
    arts: List<Art>,
    artists: ArtistBook,
    tags: TagBook,
    folders: FolderBook,
    tax: Taxonomy,
    shouldStop: () -> Boolean,
    onProgress: (done: Int, total: Int) -> Unit,
): FolderBatchResult = withContext(Dispatchers.IO) {
    File(root, "meta/artworks").mkdirs()
    folders.ensureSystem()
    val knownBlobs = arts.flatMapTo(HashSet(arts.size * 2)) { a -> a.versions.map { it.blob } }
    val seenShas = HashSet<String>(images.size)

    val artistId = opts.artist.trim().takeIf { it.isNotEmpty() && !opts.selfMade }?.let { artists.ensure(it) }
    val tagIds = opts.tags.map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { tags.ensure(it) }
    val now = Instant.now().toString()

    var done = 0
    var skipped = 0
    var failed = 0
    var firstErr: String? = null
    var cancelled = false
    val total = images.size

    for ((idx, item) in images.withIndex()) {
        if (shouldStop()) {
            cancelled = true
            break
        }
        runCatching {
            when (val step = storeLocalImageSinglePass(root, item.file, knownBlobs, seenShas)) {
                FileStoreStep.Skipped -> skipped++
                is FileStoreStep.Stored -> {
                    val (kind, targetFolderId) = resolveSubfolderMapping(
                        firstSubdir = item.firstSubdir,
                        mapSubfolder = opts.includeSubdirs && opts.mapSubfolderToArchive,
                        fallbackFolderId = opts.fallbackFolderId,
                        folders = folders,
                    )
                    val isArt = kind == ArtKind.Artwork
                    val title = if (opts.useFileNameAsTitle) item.file.nameWithoutExtension.trim() else ""
                    val form = ImportForm(
                        worldId = opts.worldId,
                        folderId = targetFolderId,
                        title = title,
                        artist = if (isArt) opts.artist else "",
                        selfMade = if (isArt) opts.selfMade else false,
                        receivedAt = inferFileReceivedAt(item.file),
                        dateGuessed = true,
                        kind = kind,
                    )
                    val id = newId()
                    val o = newArtJson(
                        id = id,
                        form = form,
                        artistId = if (isArt) artistId else null,
                        tagIds = tagIds,
                        now = now,
                        price = null,
                        versions = org.json.JSONArray().put(step.blob.toVersionJson(primary = true)),
                    )
                    if (!ArtworkCommands.commit(root, id, o, tax, bumpRev = false)) error("写盘失败")
                    done++
                }
            }
        }.onFailure { e ->
            failed++
            if (firstErr == null) firstErr = e.message ?: e::class.simpleName
        }
        val cur = idx + 1
        val step = if (total <= 40) 1 else 5
        if (cur % step == 0 || cur == total) {
            onProgress(cur, total)
        }
    }

    runCatching { Gallery.tidy(ctx, root) }
    FolderBatchResult(
        done = done,
        skipped = skipped,
        failed = failed,
        firstError = firstErr,
        cancelled = cancelled,
    )
}

/**
 * 批量扫描文件夹全流程弹窗组（选源文件夹 -> 预扫描与二级参数设置 -> 非图片文件防呆二次确认）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FolderBatchImportFlow(
    vaultRoot: File,
    arts: List<Art>,
    tax: Taxonomy,
    artists: ArtistBook,
    tags: TagBook,
    folders: FolderBook,
    onDismiss: () -> Unit,
    onStartImport: (List<ScannedImageFile>, FolderImportOptions) -> Unit,
) {
    var pickedDir by remember { mutableStateOf<File?>(null) }
    var blockMsg by remember { mutableStateOf<String?>(null) }

    if (pickedDir == null) {
        SourceFolderPickerDialog(
            start = Environment.getExternalStorageDirectory(),
            vaultRoot = vaultRoot,
            onDismiss = onDismiss,
            onPick = { dir ->
                val forbidden = checkForbiddenScanSource(dir, vaultRoot)
                if (forbidden != null) {
                    blockMsg = forbidden
                } else {
                    pickedDir = dir
                }
            },
        )
    } else {
        FolderScanConfigDialog(
            srcDir = pickedDir!!,
            vaultRoot = vaultRoot,
            arts = arts,
            tax = tax,
            artists = artists,
            tags = tags,
            folders = folders,
            onChangeDir = { pickedDir = null },
            onDismiss = onDismiss,
            onConfirmStart = onStartImport,
        )
    }

    blockMsg?.let { msg ->
        AlertDialog(
            onDismissRequest = { blockMsg = null },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("无法使用该文件夹", style = T.titleSm, color = Paper) },
            text = { Text(msg, style = T.bodySm, color = OnMid) },
            confirmButton = {
                TextButton(onClick = { blockMsg = null }) {
                    Text("重选目录", style = T.body, color = Accent)
                }
            },
        )
    }
}

@Composable
private fun SourceFolderPickerDialog(
    start: File,
    vaultRoot: File,
    onDismiss: () -> Unit,
    onPick: (File) -> Unit,
) {
    var cur by remember { mutableStateOf(start) }
    var dirs by remember { mutableStateOf(emptyList<File>()) }
    val rootCanon = remember(vaultRoot) {
        runCatching { vaultRoot.canonicalFile }.getOrElse { vaultRoot.absoluteFile }
    }

    LaunchedEffect(cur) {
        dirs = withContext(Dispatchers.IO) {
            (cur.listFiles { f -> f.isDirectory && !f.name.startsWith(".") } ?: emptyArray())
                .sortedBy { it.name.lowercase() }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("选择待扫描的图片文件夹", style = T.titleSm, color = Paper) },
        text = {
            Column {
                Text(cur.absolutePath, style = T.micro, color = Muted, maxLines = 3)
                Spacer(Modifier.height(10.dp))
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    val parent = cur.parentFile
                    if (parent != null && cur.absolutePath != Environment.getExternalStorageDirectory().absolutePath) {
                        item {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { cur = parent }
                                    .padding(vertical = 9.dp),
                            ) {
                                Text("↑ 上一级", style = T.bodySm, color = Muted)
                            }
                        }
                    }
                    items(dirs) { d ->
                        val isCurVault = runCatching { d.canonicalFile == rootCanon }.getOrDefault(false)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { cur = d }
                                .padding(vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                d.name,
                                style = T.bodySm,
                                color = if (isCurVault) Muted else Paper,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (isCurVault) {
                                Text(
                                    "当前库",
                                    style = T.micro,
                                    color = Muted,
                                    modifier = Modifier
                                        .background(CHigh, RoundedCornerShape(6.dp))
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                    if (dirs.isEmpty()) {
                        item {
                            Text(
                                "已进入最底层文件夹，可点下方「扫描此文件夹」继续",
                                style = T.micro,
                                color = Muted,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(cur) }) {
                Text("扫描此文件夹", style = T.body, color = Accent, fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = T.body, color = Muted)
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FolderScanConfigDialog(
    srcDir: File,
    vaultRoot: File,
    arts: List<Art>,
    tax: Taxonomy,
    artists: ArtistBook,
    tags: TagBook,
    folders: FolderBook,
    onChangeDir: () -> Unit,
    onDismiss: () -> Unit,
    onConfirmStart: (List<ScannedImageFile>, FolderImportOptions) -> Unit,
) {
    var includeSubdirs by remember { mutableStateOf(true) }
    var mapSubfolders by remember { mutableStateOf(true) }
    var useFileNameAsTitle by remember { mutableStateOf(false) }
    var expandCommon by remember { mutableStateOf(false) }

    var fallbackFolderId by remember { mutableStateOf<String?>(null) }
    var worldId by remember { mutableStateOf<String?>(null) }
    var artist by remember { mutableStateOf("") }
    var selfMade by remember { mutableStateOf(false) }
    var tagStr by remember { mutableStateOf("") }
    var showArtistPicker by remember { mutableStateOf(false) }
    var showTagPicker by remember { mutableStateOf(false) }

    var scanning by remember { mutableStateOf(true) }
    var summary by remember { mutableStateOf<FolderScanSummary?>(null) }
    var showEmptyAlert by remember { mutableStateOf(false) }
    var showNonImgConfirm by remember { mutableStateOf(false) }

    val userFolders = remember(folders.all) { folders.artworkFolders }
    val artistPool0 = remember(arts, artists) { artistPool(arts, artists) }
    val tagPool0 = remember(arts, tags) { tagPool(arts, tags) }

    LaunchedEffect(srcDir, includeSubdirs) {
        scanning = true
        summary = withContext(Dispatchers.IO) {
            preScanLocalFolder(srcDir, vaultRoot, includeSubdirs)
        }
        scanning = false
    }

    fun currentOptions() = FolderImportOptions(
        includeSubdirs = includeSubdirs,
        mapSubfolderToArchive = includeSubdirs && mapSubfolders,
        useFileNameAsTitle = useFileNameAsTitle,
        fallbackFolderId = fallbackFolderId,
        worldId = worldId,
        artist = artist,
        selfMade = selfMade,
        tags = tagList(tagStr).distinct(),
    )

    val sum = summary

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("文件夹扫描设置", style = T.titleSm, color = Paper) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 430.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CHigh)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            srcDir.name.ifBlank { srcDir.absolutePath },
                            style = T.bodySm,
                            color = Paper,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(Space.s))
                        Text(
                            "换目录",
                            style = T.micro,
                            color = Accent,
                            modifier = Modifier.clickable(onClick = onChangeDir),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    if (scanning || sum == null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.width(12.dp).height(12.dp), color = Accent, strokeWidth = 1.8.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("正在扫描目录结构…", style = T.micro, color = Muted)
                        }
                    } else {
                        val sizePart = formatFileSize(sum.totalImageBytes).let { if (it.isNotEmpty()) "（$it）" else "" }
                        val subPart = if (includeSubdirs && sum.subDirNames.isNotEmpty()) " · ${sum.subDirNames.size} 个子目录" else ""
                        Text(
                            "可入库 ${sum.images.size} 张图片$sizePart$subPart",
                            style = T.micro,
                            color = if (sum.images.isEmpty()) Warn else Mint,
                        )
                        if (sum.nonImageCount > 0) {
                            Text(
                                "另检测到 ${sum.nonImageCount} 个非图片文件（${sum.extSummary(3)}）",
                                style = T.micro,
                                color = Amber,
                            )
                        }
                    }
                }

                ScanOptionToggle(
                    title = "包含子文件夹",
                    sub = "递归扫描所选目录下的全部子文件夹图片",
                    checked = includeSubdirs,
                    onToggle = { includeSubdirs = !includeSubdirs },
                )

                if (includeSubdirs && (sum?.subDirNames?.isNotEmpty() == true)) {
                    ScanOptionToggle(
                        title = "按一级子目录自动归入「归档文件夹」",
                        sub = "根目录散图归未分类；同名「制品 / 捏人 / 表格」自动按对应非稿件入库",
                        checked = mapSubfolders,
                        onToggle = { mapSubfolders = !mapSubfolders },
                    )
                }

                ScanOptionToggle(
                    title = "使用原文件名作为初始标题",
                    sub = "关闭时标题留空（显示为「未命名」）",
                    checked = useFileNameAsTitle,
                    onToggle = { useFileNameAsTitle = !useFileNameAsTitle },
                )

                Text(
                    if (expandCommon) "收起统一归属设置 ▴" else "附加统一归属（世界观 / 画师 / 标签）▾",
                    style = T.micro,
                    color = Accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { expandCommon = !expandCommon }
                        .padding(vertical = 4.dp),
                )

                AnimatedVisibility(visible = expandCommon) {
                    Column {
                        if (!includeSubdirs || !mapSubfolders || sum?.subDirNames?.isEmpty() == true) {
                            Label("默认归档文件夹")
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                ChipPill("未分类", selected = fallbackFolderId == null) { fallbackFolderId = null }
                                userFolders.forEach { f ->
                                    ChipPill(f.name, selected = fallbackFolderId == f.id) {
                                        fallbackFolderId = if (fallbackFolderId == f.id) null else f.id
                                    }
                                }
                            }
                        }
                        if (tax.worlds.isNotEmpty()) {
                            Label("统一世界观")
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                tax.worlds.forEach { w ->
                                    ChipPill(w.name, selected = worldId == w.id) {
                                        worldId = if (worldId == w.id) null else w.id
                                    }
                                }
                            }
                        }
                        Label("统一画师")
                        ArtistField(if (selfMade) "自制" else artist, "选填") { showArtistPicker = true }
                        Label("统一标签")
                        TagField(tagList(tagStr), "选填") { showTagPicker = true }
                    }
                }

                Text(
                    "已存在于库内的相同图片会自动按内容哈希跳过；原文件夹中的文件保持不动。",
                    style = T.micro,
                    color = Muted,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !scanning && sum != null,
                onClick = {
                    val cur = sum ?: return@TextButton
                    when {
                        cur.images.isEmpty() -> showEmptyAlert = true
                        cur.nonImageCount > 0 -> showNonImgConfirm = true
                        else -> onConfirmStart(cur.images, currentOptions())
                    }
                },
            ) {
                Text(
                    if (sum != null && sum.images.isNotEmpty()) "开始入库 (${sum.images.size})" else "开始入库",
                    style = T.body,
                    color = if (!scanning && sum != null) Accent else Muted,
                    fontWeight = FontWeight.Medium,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = T.body, color = Muted)
            }
        },
    )

    if (showEmptyAlert && sum != null) {
        AlertDialog(
            onDismissRequest = { showEmptyAlert = false },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("未找到可入库的图片", style = T.titleSm, color = Paper) },
            text = {
                Text(
                    if (sum.nonImageCount > 0) {
                        "在所选范围中未找到支持的图片，但检测到 ${sum.nonImageCount} 个其他文件（${sum.extSummary()}）。\n\n" +
                            "稿仓暂不支持直接读取压缩包或画布工程源文件，请先解压或导出为 PNG / JPG / WebP / GIF 后再扫描。"
                    } else {
                        "该文件夹内没有找到可入库的图片文件。" +
                            if (!includeSubdirs) "若图片存放在子目录中，可开启「包含子文件夹」后再试。" else ""
                    },
                    style = T.bodySm,
                    color = OnMid,
                )
            },
            confirmButton = {
                TextButton(onClick = { showEmptyAlert = false }) {
                    Text("知道了", style = T.body, color = Accent)
                }
            },
        )
    }

    if (showNonImgConfirm && sum != null) {
        AlertDialog(
            onDismissRequest = { showNonImgConfirm = false },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("文件夹内存在非图片文件", style = T.titleSm, color = Paper) },
            text = {
                Text(
                    "共发现 ${sum.images.size} 张可入库图片，同时检测到 ${sum.nonImageCount} 个其他格式文件（${sum.extSummary()}）。\n\n" +
                        "• 本次仅会将 ${sum.images.size} 张图片复制入库，其余 ${sum.nonImageCount} 个非图片文件将自动跳过（若压缩包内含稿件，请先解压后再导入）。\n" +
                        "• 原文件夹内的所有图片与非图片文件均保持原样，不会被移动、修改或删除。",
                    style = T.bodySm,
                    color = OnMid,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showNonImgConfirm = false
                    onConfirmStart(sum.images, currentOptions())
                }) {
                    Text("仅导入 ${sum.images.size} 张图片", style = T.body, color = Accent, fontWeight = FontWeight.Medium)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNonImgConfirm = false }) {
                    Text("取消", style = T.body, color = Muted)
                }
            },
        )
    }

    if (showArtistPicker) {
        ArtistPickerDialog(
            pool = artistPool0,
            artists = artists,
            current = artist,
            onDismiss = { showArtistPicker = false },
            onPick = {
                artist = it
                selfMade = false
                showArtistPicker = false
            },
            onSelfMade = {
                artist = ""
                selfMade = true
                showArtistPicker = false
            },
        )
    }

    if (showTagPicker) {
        TagPickerDialog(
            pool = tagPool0,
            tags = tags,
            current = tagList(tagStr),
            onDismiss = { showTagPicker = false },
            onConfirm = {
                tagStr = it.joinToString(" ")
                showTagPicker = false
            },
        )
    }
}

@Composable
private fun ScanOptionToggle(
    title: String,
    sub: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (checked) AccentC else CHigh)
            .border(1.dp, if (checked) AccentC2 else OutlineSoft, RoundedCornerShape(12.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = T.bodySm,
                color = if (checked) Accent else Paper,
                fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal,
            )
            Text(sub, style = T.micro, color = Muted)
        }
        Spacer(Modifier.width(Space.s))
        Text(
            if (checked) "已开" else "关闭",
            style = T.micro,
            color = if (checked) Accent else Muted,
            fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal,
        )
    }
}
