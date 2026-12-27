package com.yejing.artvault

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files

/** 单个归档文件夹（或未分类/非稿件分类）的相册导出三态策略 */
enum class MirrorFolderPolicy(val label: String) {
    ALL_VERSIONS("全部版本"),
    PRIMARY_ONLY("仅主图"),
    EXCLUDE("不导出"),
}

/**
 * 相册镜像：把稿件按归档导出到相册文件夹，让系统图库能当相册翻。
 *
 * 为什么必须复制而不是改名/链接：原图在 blobs/<2位hex>/<sha256> 下，
 * 是内容寻址的，多个槽共享同一份；改它的名字会连带毁掉去重和引用。
 *
 * 时间为的是「在图库里按时间找」：收稿日期只有日期没有时刻，
 * 统一设成当天 12:00，避免时区换算把日期挤到前后一天。
 *
 * **一个版本导出一张**（不是只导主图）：这套导出本来就是为「同一个槽的
 * 带背景 / 透明底 / 线稿在图库里紧挨着对比」而做的。所以同槽各版本的
 * mtime 按版本顺序逐秒递增——图库按时间排序时它们必然相邻且顺序稳定。
 */
object Mirror {

    /** 镜像根目录名，放在库根下，PC 经 Syncthing 也能直接翻 */
    const val DIR = ALBUM_DIR
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private const val MANIFEST = "meta/mirror.json"
    const val KEY_UNSORTED_ART = "__UNSORTED_ART__"
    const val KEY_UNSORTED_NON_ART = "__UNSORTED_NON_ART__"

    fun folderKeyOf(art: Art): String =
        art.folderId?.takeIf { it.isNotBlank() }
            ?: if (art.kind == ArtKind.NonArt) KEY_UNSORTED_NON_ART else KEY_UNSORTED_ART

    fun folderDirNameOf(art: Art, folders: FolderBook): String =
        art.folderId?.let { folders.byId(it)?.name }
            ?: if (art.kind == ArtKind.NonArt) "非稿件" else "未分类"

    fun effectivePolicy(
        folderKey: String,
        isNonArt: Boolean,
        overrides: Map<String, MirrorFolderPolicy>,
    ): MirrorFolderPolicy = overrides[folderKey]
        ?: if (isNonArt) MirrorFolderPolicy.EXCLUDE else MirrorFolderPolicy.ALL_VERSIONS

    /** 按文件夹三态策略（全部版本 / 仅主图 / 不导出）规划导出条目 */
    fun planWithPolicies(
        root: File,
        lib: Library,
        arts: List<Art>,
        tax: Taxonomy,
        folders: FolderBook,
        fields: List<NameField> = DEFAULT_FIELDS,
        policies: Map<String, MirrorFolderPolicy> = emptyMap(),
    ): List<Item> {
        val filtered = ArrayList<Art>(arts.size)
        for (art in arts) {
            val fk = folderKeyOf(art)
            val pol = effectivePolicy(fk, art.kind == ArtKind.NonArt, policies)
            when (pol) {
                MirrorFolderPolicy.EXCLUDE -> continue
                MirrorFolderPolicy.ALL_VERSIONS -> filtered += art
                MirrorFolderPolicy.PRIMARY_ONLY -> {
                    val pri = art.primary ?: continue
                    filtered += art.copy(versions = listOf(pri))
                }
            }
        }
        return plan(root, lib, filtered, tax, folders, fields, allArts = arts)
    }

    data class DryRunFolderSummary(
        val dirName: String,
        val addCount: Int,
        val overwriteCount: Int,
        val skipCount: Int,
        val removeCount: Int,
        val disabledFolder: Boolean = false,
    )

    data class RemovalPlan(
        val manifest: AlbumManifest,
        val files: Map<String, AlbumStamp>,
        val sources: AlbumState,
    ) {
        val size get() = files.size
        fun isEmpty() = files.isEmpty()
    }

    data class DryRunReport(
        val expectedTotal: Int,
        val toAdd: List<String>,
        val toOverwrite: List<String>,
        val skippedCount: Int,
        /** 因关闭文件夹（设为不导出）且开启自动清理而将被移出相册的文件 */
        val toRemoveDisabled: List<String>,
        /** 其他待清理旧文件（改名/删稿/非主图切换/历史残留多余文件） */
        val toRemoveOther: List<String>,
        val folderSummaries: List<DryRunFolderSummary>,
        val deepHashed: Boolean,
        val autoCleanExtra: Boolean,
        val fields: List<NameField>,
        val policies: Map<String, MirrorFolderPolicy>,
        val items: List<Item>,
        val removals: RemovalPlan,
        val overwrites: Map<String, AlbumStamp>,
        val disabled: Set<String>,
    ) {
        val totalRemove: Int get() = toRemoveDisabled.size + toRemoveOther.size
        val hasChanges: Boolean get() = toAdd.isNotEmpty() || toOverwrite.isNotEmpty() || totalRemove > 0
    }

    /**
     * 文件名里可以带哪些字段，用户可同时勾选开关与调整先后顺序。
     */
    enum class NameField(val label: String, val sample: String) {
        DATE("日期", "2026-11-15"),
        ROLE("角色", "角色A"),
        TITLE("标题", "半身"),
        VERSION("版本", "透明底"),
    }

    val DEFAULT_FIELDS: List<NameField> = NameField.values().toList()
    val ALL_FIELDS: Set<NameField> = NameField.values().toSet()

    /**
     * 库内「App 自己产出」的目录：镜像、原图、缩略图。
     * 媒体选择器要把它们排除掉，否则同步完的镜像会整屏堆在最前面
     * （它们刚被扫描，DATE_ADDED 最新）。
     */
    /**
     * 选择器要排除的「库内自产目录」——**只列内部缓存**。
     *
     * 以前这里还列了 `相册`，理由是「刚导出的文件 DATE_ADDED 最新，会在选择器里堆满第一屏」。
     * 但那个名单里 blobs / thumbs 本来就有 `.nomedia`、MediaStore 里根本没有它们的记录，
     * **于是唯一真正被排除掉的就是用户自己导出的镜像** —— 表现为「选择器看不到自己导出的图」。
     * 宁可让它们排在前面，也不能让成品图从此找不回来。
     */
    fun generatedDirs(root: File): List<File> =
        listOf(File(root, "blobs"), File(root, "thumbs"))

    fun fieldsOf(keys: Collection<String>): List<NameField> =
        keys.mapNotNull { k -> runCatching { NameField.valueOf(k) }.getOrNull() }
            .distinct()
            .ifEmpty { DEFAULT_FIELDS }

    /**
     * 一条导出计划 = 一个**版本**。
     * [key] 用 `artId:verId`（manifest 的键），同槽多版本才有各自的记录。
     * [seq] 是版本在槽内的序号，用来给 mtime 加偏移，保证图库里紧挨着。
     */
    data class Item(
        val key: String,
        val src: File,
        val rel: String,
        val date: String?,
        val seq: Int = 0,
        /** 原图内容的 SHA-256。 */
        val sha: String? = null,
    )

    data class VerifyReport(
        val total: Int,
        val ok: Int,
        /** 长度或内容对不上，需要重新导出 */
        val mismatch: List<String>,
        /** 目标文件不在 */
        val missing: List<String>,
        /** 没有 sha 可比（旧库），只比了长度；不算失败，但要报数 */
        val unchecked: Int,
        /** 相册目录里存在、但不在当前导出计划内的多余文件（相对路径） */
        val extra: List<String> = emptyList(),
        val cleanup: RemovalPlan? = null,
    ) {
        val clean: Boolean get() = mismatch.isEmpty() && missing.isEmpty() && extra.isEmpty()

        fun text(): String = buildString {
            appendLine("稿仓相册校验报告")
            appendLine("计划核对：$total 个文件")
            appendLine("一致：$ok · 内容不一致：${mismatch.size} · 缺失：${missing.size} · 相册多余：${extra.size}" +
                if (unchecked > 0) " · 未校验：$unchecked" else "")
            if (mismatch.isNotEmpty()) {
                appendLine()
                appendLine("【内容不一致 (${mismatch.size})】")
                mismatch.forEach { appendLine("· $it") }
            }
            if (missing.isNotEmpty()) {
                appendLine()
                appendLine("【缺失文件 (${missing.size})】")
                missing.forEach { appendLine("· $it") }
            }
            if (extra.isNotEmpty()) {
                appendLine()
                appendLine("【相册多余文件 (${extra.size})】")
                extra.forEach { appendLine("· $it") }
            }
        }.trimEnd()
    }

    data class Result(
        val written: Int = 0,
        val skipped: Int = 0,
        val removed: Int = 0,
        val failed: Int = 0,
        val error: String? = null,
        val cancelled: Boolean = false,
        /** 取消时只允许撤回本次新建且未再次变化的文件。 */
        val newFiles: RemovalPlan? = null,
        /** 写入失败的目标相对路径（`相册/xxx/yyy.png`）。空列表 = 全部成功 */
        val failedPaths: List<String> = emptyList(),
    ) {
        val ok: Boolean get() = error == null
    }

    /** 规划传入的每个版本。原图缺失时仍保留位置，由调用方阻止写入和清理。 */
    fun plan(
        root: File,
        lib: Library,
        arts: List<Art>,
        tax: Taxonomy,
        folders: FolderBook,
        fields: List<NameField> = DEFAULT_FIELDS,
        /** 全库稿件（用于解析制品原稿的角色名；单件导出时 arts 只有一条） */
        allArts: List<Art> = arts,
    ): List<Item> {
        val used = HashSet<String>()
        val owners = AlbumManifest.load(root).entries.entries.groupBy { it.value.lowercase() }
        val byId = allArts.associateBy { it.id }
        val nonPetRoleNames = tax.roles.filter { !it.pet }.associate { it.id to it.name }
        return arts.flatMap { art ->
            // 导出目录用**归档分类**（非稿件则按其二级分类：制品 / 捏人 / 表格 / 自定义），
            // 与世界观解耦。未分归档时按 kind 兜底。
            val world = art.folderId?.let { folders.byId(it)?.name }
                ?: when (art.kind) {
                    ArtKind.NonArt -> "非稿件"
                    ArtKind.Artwork -> "未分类"
                }
            // 附属角色不计入导出文件名中的角色名
            val roles = art.roleIds.mapNotNull { nonPetRoleNames[it] }.joinToString("+")
            // 多版本时**强制**带上版本名：否则同槽几个文件只能靠 (2)(3) 区分，
            // 就等于把「在相册里对比不同版本」这件事毁了。
            val use = if (art.versions.size > 1 && NameField.VERSION !in fields) {
                fields + NameField.VERSION
            } else {
                fields
            }

            art.versions.mapIndexedNotNull { vi, v ->
                // 缺失原图仍占用计划位置，防止全量同步误清理已导出文件。
                val src = lib.blob(v) ?: File(root, "blobs/${v.blob.take(2)}/${v.blob}.${v.ext}")
                val key = "${art.id}:${v.id.ifBlank { vi.toString() }}"

                val parts = use.map { field ->
                    when (field) {
                        // 文件名只要日期：带时分秒既长又难看，时间进的是文件 mtime
                        NameField.DATE -> Dates.datePart(art.receivedAt)
                        NameField.ROLE -> roles.ifBlank { "未归属" }
                        NameField.TITLE -> art.title.ifBlank { "未命名" }
                        NameField.VERSION -> v.label.ifBlank { "版本${vi + 1}" }
                    }
                }.map { sanitize(it) }.filter { it.isNotBlank() }

                val base = (if (parts.isEmpty()) "未命名" else parts.joinToString("_")).take(110)
                val ext = v.ext.ifBlank { src.extension.ifBlank { "png" } }
                var n = 1
                var rel: String
                while (true) {
                    val name = if (n == 1) "$base.$ext" else "$base ($n).$ext"
                    rel = "$DIR/${sanitize(world).ifBlank { "未分类" }}/$name"
                    val path = rel.lowercase()
                    val reserved = owners[path]
                    // 大小写不敏感的存储上沿用原路径，防止随后把刚写出的文件当成旧副本清掉。
                    if (reserved?.singleOrNull()?.key == key) rel = reserved.single().value
                    if (path !in used && (reserved?.singleOrNull()?.key == key ||
                            (reserved == null && !File(root, rel).exists()))) {
                        used += path
                        break
                    }
                    n++
                }
                albumFile(root, rel)
                Item(
                    key = key,
                    src = src,
                    rel = rel,
                    date = art.receivedAt,
                    seq = vi,
                    sha = v.blob.takeIf { it.isNotBlank() },
                )
            }
        }
    }

    /**
     * 放一个条目：复制（目标长度相同就跳过）+ 设 mtime + 记入待扫描。
     *
     * **全量镜像和单导出共用这一个函数**。路径与命名一律由 [plan] 算好，
     * 这里不拼任何字符串 —— 两套算路径是最容易长出"两份副本"的地方。
     *
     * 返回 true 表示真的复制了；false 表示目标已经是最新。
     */
    internal fun place(
        root: File, item: Item, fresh: MutableList<String>?, force: Boolean = false,
        expected: AlbumStamp? = null, requireAbsent: Boolean = false,
    ): Boolean {
        val dst = albumFile(root, item.rel)
        dst.parentFile?.mkdirs()
        fun matches(): Boolean = when {
            requireAbsent -> Files.notExists(dst.toPath())
            expected != null -> dst.isFile && albumStamp(dst) == expected
            else -> true
        }
        check(matches()) { "目标文件已变化，请重新预览" }
        val sha = item.sha?.takeIf { it.length == 64 } ?: fileDigest(item.src)
        val needCopy = force || !dst.isFile || dst.length() != item.src.length() ||
            !fileDigest(dst).equals(sha, ignoreCase = true)
        if (needCopy) {
            val tmp = File.createTempFile(".mirror-", ".tmp", dst.parentFile)
            try {
                item.src.inputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                check(fileDigest(tmp).equals(sha, ignoreCase = true)) { "原图与记录不符" }
                check(matches() && replaceFileAtomic(tmp, dst)) { "写入相册失败" }
                fresh?.add(dst.absolutePath)
            } finally {
                tmp.delete()
            }
        }
        // 时间：有精确时刻就用真实时刻，只有日期就取当天 12:00（躲时区）。
        // 同槽各版本按序号逐秒递增 → 图库按时间排序时它们紧挨着、顺序也固定。
        Dates.epochMillis(item.date)?.let { ms ->
            val target = ms + item.seq * 1000L
            if (needCopy || dst.lastModified() != target) dst.setLastModified(target)
        }
        return needCopy
    }

    /**
     * 单槽 / 单版本导出：和全量镜像**落在同一个「相册」目录、同一套命名**，只是范围更小。
     *
     * - 目标已是最新（内容一致）→ 计入 skipped，不重复产生副本；
     * - 改了内容 → 覆盖原来那份；
     * - 目标被手动删了 → 重新生成；
     * - 改了标题/版本名导致文件名变化 → 把旧文件删掉（确认没有别的条目还指着它）。
     *
     * 不跑全量的清理，也不调 `Gallery.tidy`：那两步是"整库重来"的语义，单导出不该动别人的文件。
     */
    suspend fun export(
        ctx: android.content.Context,
        root: File,
        lib: Library,
        arts: List<Art>,
        tax: Taxonomy,
        folders: FolderBook,
        fields: List<NameField> = DEFAULT_FIELDS,
        requiredKeys: Set<String>,
        /** 全库稿件（用于解析制品原稿的角色名） */
        allArts: List<Art> = arts,
        /** 进度回调（IO 线程）：多选一次导几百个版本时要让用户看到在动 */
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): Result = withContext(writer) {
        val saved = AlbumManifest.load(root)
        val current = albumSources(root)
        val byId = current.arts.associateBy { it.id }
        check(arts.all { it == byId[it.id] } && tax.roles == current.tax.roles && folders.all == current.folders.all) {
            "导出来源已变化，请重新选择"
        }
        val items = plan(root, lib, arts, tax, folders, fields, allArts = allArts)
            .filter { it.key in requiredKeys }
        if (items.mapTo(hashSetOf()) { it.key } != requiredKeys) {
            return@withContext Result(error = "存在无法读取的版本，本次未导出")
        }
        if (items.isEmpty()) return@withContext Result(error = "没有可导出的版本")
        if (items.any { !it.src.isFile }) return@withContext Result(error = "原图缺失或尚未同步，本次未导出")

        val manifest = LinkedHashMap(saved.entries)
        val obsolete = linkedMapOf<String, AlbumStamp>()
        val fresh = ArrayList<String>()
        var written = 0
        var skipped = 0
        var failed = 0
        val failedPaths = ArrayList<String>()

        items.forEachIndexed { idx, it2 ->
            runCatching {
                val existing = albumFile(root, it2.rel).takeIf { it.isFile }?.let(::albumStamp)
                if (place(root, it2, fresh, expected = existing, requireAbsent = existing == null)) written++ else skipped++
                // 改了标题/版本名 → 文件名变了，旧的那份要删掉，否则会一直留着
                val prev = manifest[it2.key]
                if (prev != null && !prev.equals(it2.rel, ignoreCase = true)) {
                    val stillUsed = manifest.any { (k, v) -> k != it2.key && v.equals(prev, ignoreCase = true) }
                    if (!stillUsed) albumFile(root, prev).takeIf { it.isFile }?.let { old ->
                        val state = albumStamp(old)
                        if (state.digest.equals(it2.sha, true)) obsolete[prev] = state
                    }
                }
                manifest[it2.key] = it2.rel
            }.onFailure {
                VaultLog.failure("相册导出", it)
                failed++
                failedPaths += it2.rel
            }
            if (idx % 5 == 0 || idx == items.lastIndex) onProgress?.invoke(idx + 1, items.size)
        }

        notifyGallery(ctx, fresh)
        if (obsolete.isNotEmpty() && failed == 0 && runCatching {
                albumSources(root).state == current.state && items.all { albumFile(root, it.rel).isFile }
            }.getOrDefault(false).not()) {
            return@withContext Result(written, skipped, error = "导出来源已变化，已保留旧文件，请重新核对")
        }
        if (!saved.replace(manifest)) return@withContext Result(written, skipped, failed = failed, error = "相册清单保存失败，请重新核对")
        if (failed == 0 && obsolete.isNotEmpty()) {
            val cleanup = obsolete.filterKeys { it !in manifest.values }
            val removed = removeVerified(root, cleanup)
            notifyGallery(ctx, removed)
            if (removed.size != cleanup.size) return@withContext Result(
                written, skipped, removed.size, error = "已导出，部分旧文件有变化或无法移除，请核对相册",
            )
        }
        Result(written = written, skipped = skipped, failed = failed, failedPaths = failedPaths.toList())
    }

    /**
     * 只读校验相册镜像：按 [plan] 逐个核对目标文件是否存在、长度及内容 sha256 是否一致。
     * 不写任何文件、不动 manifest；取消通过 [shouldStop] 标志位提前返回已核对结果。
     */
    suspend fun verify(
        root: File,
        lib: Library,
        arts: List<Art>,
        tax: Taxonomy,
        folders: FolderBook,
        fields: List<NameField> = DEFAULT_FIELDS,
        policies: Map<String, MirrorFolderPolicy> = emptyMap(),
        shouldStop: () -> Boolean = { false },
    ): VerifyReport = withContext(Dispatchers.IO) {
        val manifest = AlbumManifest.load(root)
        val sources = albumSources(root)
        check(sources.arts.associateBy { it.id } == arts.associateBy { it.id } &&
            tax.roles == sources.tax.roles && folders.all == sources.folders.all) { "核验前来源已变化，请刷新" }
        val items = planWithPolicies(root, lib, arts, tax, folders, fields, policies)
        var ok = 0
        val mismatch = ArrayList<String>()
        val missing = ArrayList<String>()
        var unchecked = 0
        for (item in items) {
            if (shouldStop()) break
            val dst = File(root, item.rel)
            if (!item.src.isFile || !dst.isFile) {
                missing += item.rel
                continue
            }
            if (dst.length() != item.src.length()) {
                mismatch += item.rel
                continue
            }
            val expected = item.sha
            if (expected == null) {
                unchecked++
                continue
            }
            val actual = runCatching { fileDigest(dst) }.getOrNull()
            if (actual != null && actual.equals(expected, ignoreCase = true)) {
                ok++
            } else {
                mismatch += item.rel
            }
        }
        // 扫描「相册/」目录下不在当前计划内的多余文件（忽略 .nomedia）
        val expectedRels = items.mapTo(HashSet()) { it.rel.replace('\\', '/') }
        val extra = ArrayList<String>()
        if (!shouldStop()) extra += albumPaths(root).filter { it !in expectedRels }
        val cleanup = if (shouldStop() || missing.isNotEmpty() || mismatch.isNotEmpty()) null
        else removalPlan(root, manifest, extra, sources.state)
        VerifyReport(
            total = items.size,
            ok = ok,
            mismatch = mismatch,
            missing = missing,
            unchecked = unchecked,
            extra = extra,
            cleanup = cleanup,
        )
    }

    /** 提取相册相对路径下的一级子目录名（如 `相册/设定图册/xxx.png` -> `设定图册`） */
    private fun dirOfRel(rel: String): String {
        val parts = rel.replace('\\', '/').split('/').filter { it.isNotEmpty() }
        return when {
            parts.size >= 3 && parts[0] == DIR -> parts[1]
            parts.size >= 2 -> parts[0]
            else -> "未分类"
        }
    }

    /**
     * 轻量磁盘对账：剔除 `meta/mirror.json` 中磁盘文件已被手动删除的幽灵条目，
     * 让「已导出」数量与详情页「在相册中打开」状态实时与磁盘一致。返回剔除条数。
     */
    fun reconcileManifest(root: File): Int = runCatching {
        val manifest = AlbumManifest.load(root)
        val alive = manifest.entries.filterValues { !Files.notExists(albumFile(root, it).toPath()) }
        if (alive.size != manifest.entries.size && manifest.replace(alive)) manifest.entries.size - alive.size else 0
    }.getOrDefault(0)

    /** 目录名可能因去除非法字符而相同。只认清单里唯一归属该文件夹的文件。 */
    private fun folderRemovalPaths(
        saved: AlbumManifest, arts: List<Art>, folders: FolderBook,
    ): Map<String, List<String>> {
        val byId = arts.associateBy { it.id }
        val paths = mutableMapOf<String, MutableList<String>>()
        for (owners in saved.entries.entries.groupBy { it.value.lowercase() }.values) {
            val (owner, rel) = owners.singleOrNull() ?: continue
            val art = byId[owner.substringBefore(':')] ?: continue
            val dir = sanitize(folderDirNameOf(art, folders)).ifBlank { "未分类" }
            if (rel.startsWith("$DIR/$dir/") && albumFile(saved.root, rel).isFile) {
                paths.getOrPut(folderKeyOf(art)) { mutableListOf() } += rel
            }
        }
        return paths
    }

    fun folderDiskCounts(root: File, arts: List<Art>, folders: FolderBook): Map<String, Int> =
        runCatching {
            folderRemovalPaths(AlbumManifest.load(root), arts, folders).mapValues { it.value.size }
        }.getOrDefault(emptyMap())

    /**
     * 同步前变更预览（Dry-Run）：不写不删任何文件，完整列出本次同步将新增、覆盖、跳过与清理的明细。
     * - [deepHash] 为 false 时按「存在 + 字节长度」快速比对；为 true 时对同长度文件计算 SHA-256 深度复核。
     */
    suspend fun dryRun(
        root: File,
        lib: Library,
        arts: List<Art>? = null,
        tax: Taxonomy? = null,
        folders: FolderBook? = null,
        fields: List<NameField> = DEFAULT_FIELDS,
        policies: Map<String, MirrorFolderPolicy> = emptyMap(),
        autoCleanExtra: Boolean = false,
        deepHash: Boolean = false,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
        shouldStop: () -> Boolean = { false },
    ): DryRunReport = withContext(Dispatchers.IO) {
        val saved = AlbumManifest.load(root)
        val checked = albumSources(root)
        if (arts != null) check(checked.arts.associateBy { it.id } == arts.associateBy { it.id }) { "来源已变化，请重新预览" }
        if (tax != null) check(checked.tax.roles == tax.roles) { "来源已变化，请重新预览" }
        if (folders != null) check(checked.folders.all == folders.all) { "来源已变化，请重新预览" }
        val activeArts = checked.arts
        val activeTax = checked.tax
        val activeFolders = checked.folders
        val items = planWithPolicies(root, lib, activeArts, activeTax, activeFolders, fields, policies)
        check(items.all { it.src.isFile }) { "存在未同步的原图，暂时无法同步相册" }
        check(items.map { it.key }.distinct().size == items.size) { "存在重复版本 ID，请先体检" }
        val toAdd = ArrayList<String>()
        val toOverwrite = ArrayList<String>()
        var skipped = 0

        val addByDir = HashMap<String, Int>()
        val ovByDir = HashMap<String, Int>()
        val skipByDir = HashMap<String, Int>()
        val remByDir = HashMap<String, Int>()

        for ((idx, item) in items.withIndex()) {
            ensureActive()
            if (shouldStop()) break
            val dirName = dirOfRel(item.rel)
            val dst = File(root, item.rel)
            when {
                !dst.isFile -> {
                    toAdd += item.rel
                    addByDir[dirName] = (addByDir[dirName] ?: 0) + 1
                }
                dst.length() != item.src.length() -> {
                    toOverwrite += item.rel
                    ovByDir[dirName] = (ovByDir[dirName] ?: 0) + 1
                }
                deepHash && item.sha != null -> {
                    val actual = runCatching { fileDigest(dst) }.getOrNull()
                    if (actual != null && actual.equals(item.sha, ignoreCase = true)) {
                        skipped++
                        skipByDir[dirName] = (skipByDir[dirName] ?: 0) + 1
                    } else {
                        toOverwrite += item.rel
                        ovByDir[dirName] = (ovByDir[dirName] ?: 0) + 1
                    }
                }
                else -> {
                    skipped++
                    skipByDir[dirName] = (skipByDir[dirName] ?: 0) + 1
                }
            }
            if (deepHash && (idx % 10 == 0 || idx == items.lastIndex)) {
                onProgress?.invoke(idx + 1, items.size)
            }
        }

        // 计算禁用文件夹集合（设为 EXCLUDE 的归档目录名 + 稿件 id 集合）
        val disabledArtIds = HashSet<String>()
        val disabledDirs = HashSet<String>()
        activeArts.forEach { a ->
            val fk = folderKeyOf(a)
            if (effectivePolicy(fk, a.kind == ArtKind.NonArt, policies) == MirrorFolderPolicy.EXCLUDE) {
                disabledArtIds += a.id
                disabledDirs += sanitize(folderDirNameOf(a, activeFolders))
            }
        }
        activeFolders.all.forEach { f ->
            if (effectivePolicy(f.id, f.isNonArt, policies) == MirrorFolderPolicy.EXCLUDE) {
                disabledDirs += sanitize(f.name)
            }
        }

        val keep = items.mapTo(HashSet()) { it.rel.replace('\\', '/') }
        val old = saved.entries
        val toRemoveDisabled = ArrayList<String>()
        val toRemoveOther = ArrayList<String>()
        val seenRemove = HashSet<String>()

        if (autoCleanExtra) {
            for (rel in albumPaths(root)) {
                ensureActive()
                if (shouldStop()) break
                if (rel !in keep && seenRemove.add(rel)) {
                    val dName = dirOfRel(rel)
                    if (dName in disabledDirs) toRemoveDisabled += rel else toRemoveOther += rel
                    remByDir[dName] = (remByDir[dName] ?: 0) + 1
                }
            }
        } else {
            // 关闭自动清理时：只清理 manifest 里记过、非禁用文件夹且本次不再需要的旧文件
            old.forEach { (k, rawRel) ->
                val rel = rawRel.replace('\\', '/')
                val aid = k.substringBefore(':')
                if (aid in disabledArtIds) return@forEach
                if (rel !in keep && File(root, rel).isFile && seenRemove.add(rel)) {
                    val dName = dirOfRel(rel)
                    toRemoveOther += rel
                    remByDir[dName] = (remByDir[dName] ?: 0) + 1
                }
            }
        }

        toRemoveDisabled.sort()
        toRemoveOther.sort()

        val allDirs = (addByDir.keys + ovByDir.keys + skipByDir.keys + remByDir.keys).sorted()
        val summaries = allDirs.map { d ->
            DryRunFolderSummary(
                dirName = d,
                addCount = addByDir[d] ?: 0,
                overwriteCount = ovByDir[d] ?: 0,
                skipCount = skipByDir[d] ?: 0,
                removeCount = remByDir[d] ?: 0,
                disabledFolder = d in disabledDirs,
            )
        }.sortedWith(
            compareByDescending<DryRunFolderSummary> { it.addCount + it.overwriteCount + it.removeCount }
                .thenBy { it.dirName },
        )

        check(!shouldStop()) { "预览已取消" }
        DryRunReport(
            fields = fields.toList(), policies = policies.toMap(), items = items,
            removals = removalPlan(root, saved, toRemoveDisabled + toRemoveOther, checked.state),
            overwrites = toOverwrite.associateWith { albumStamp(albumFile(root, it)) },
            disabled = disabledArtIds,
            expectedTotal = items.size,
            toAdd = toAdd,
            toOverwrite = toOverwrite,
            skippedCount = skipped,
            toRemoveDisabled = toRemoveDisabled,
            toRemoveOther = toRemoveOther,
            folderSummaries = summaries,
            deepHashed = deepHash,
            autoCleanExtra = autoCleanExtra,
        )
    }

    /** 只执行上一个预览中明确列出的变更。重扫只用于拒绝过期计划，不能借此扩大写入或删除范围。 */
    suspend fun syncWithPolicies(
        ctx: android.content.Context,
        root: File,
        lib: Library,
        approved: DryRunReport,
        onProgress: ((Int, Int) -> Unit)? = null,
        shouldStop: () -> Boolean = { false },
    ): Result = withContext(writer) {
        if (shouldStop()) return@withContext Result(cancelled = true)
        val saved = approved.removals.manifest
        val actual = runCatching {
            check(saved.root == root && saved.current()) { "相册清单已变化，请重新预览" }
            val source = albumSources(root)
            dryRun(root, lib, source.arts, source.tax, source.folders, approved.fields, approved.policies,
                approved.autoCleanExtra, approved.deepHashed, shouldStop = shouldStop)
        }.getOrElse {
            if (shouldStop()) return@withContext Result(cancelled = true)
            VaultLog.failure("核验相册同步计划", it)
            return@withContext Result(error = it.message ?: "无法核验同步计划")
        }
        if (actual != approved || !saved.current()) return@withContext Result(error = "稿件或相册已变化，请重新预览")
        val next = linkedMapOf<String, String>()
        val additions = approved.toAdd.toHashSet()
        val fresh = mutableListOf<String>()
        val newFiles = linkedMapOf<String, AlbumStamp>()
        val failures = mutableListOf<String>()
        var skipped = 0
        for ((i, item) in approved.items.withIndex()) {
            if (shouldStop()) break
            runCatching {
                val old = approved.overwrites[item.rel]
                val adding = item.rel in additions
                when {
                    adding || old != null -> {
                        place(root, item, fresh, force = true, expected = old, requireAbsent = adding)
                        if (adding) {
                            val stamp = albumStamp(albumFile(root, item.rel))
                            check(stamp.digest.equals(item.sha?.takeIf { it.length == 64 } ?: fileDigest(item.src), true))
                            newFiles[item.rel] = stamp
                        }
                    }
                    else -> {
                        // 快速预览未列为覆盖的文件保持原状。深度复核可发现等长内容变化。
                        val dst = albumFile(root, item.rel)
                        check(dst.isFile && dst.length() == item.src.length())
                        skipped++
                    }
                }
                next[item.key] = item.rel
            }.onFailure {
                VaultLog.failure("相册同步", it)
                failures += item.rel
            }
            if (i % 20 == 0 || i == approved.items.lastIndex) onProgress?.invoke(i + 1, approved.items.size)
        }
        val stopped = shouldStop()
        if (stopped || failures.isNotEmpty()) {
            // 保留旧清单和已完成项，写失败或中止都不能进入删除分支。
            val published = saved.replace(saved.entries + next)
            val undo = if (published && newFiles.isNotEmpty()) runCatching {
                RemovalPlan(AlbumManifest.load(root), newFiles, approved.removals.sources)
            }.getOrNull() else null
            notifyGallery(ctx, fresh)
            return@withContext Result(
                written = fresh.size, skipped = skipped, failed = failures.size, failedPaths = failures,
                cancelled = stopped && published, newFiles = undo,
                error = when {
                    !published -> "已停止清理，相册清单写入失败"
                    failures.isNotEmpty() -> "${failures.size} 个文件写入失败，未清理旧文件"
                    else -> null
                },
            )
        }
        if (!approved.autoCleanExtra) {
            saved.entries.forEach { (key, path) ->
                if (key.substringBefore(':') in approved.disabled && albumFile(root, path).isFile) next[key] = path
            }
        }
        val removals = approved.removals
        val valid = runCatching {
            val source = albumSources(root)
            check(source.state == removals.sources && saved.current())
            check(approved.items.all { it.src.isFile && albumFile(root, it.rel).isFile })
            check(removals.files.keys.none { it in next.values } && removals.unchanged(root))
            check(!shouldStop())
        }
        if (valid.isFailure || !saved.replace(next)) {
            notifyGallery(ctx, fresh)
            return@withContext Result(written = fresh.size, skipped = skipped, error = "来源或清单已变化，未清理旧文件，请重新预览")
        }
        val removed = removeVerified(root, removals.files, shouldStop)
        val indexed = runCatching { Gallery.indexedPaths(ctx, File(root, DIR)) }.getOrDefault(emptySet())
        val unindexed = next.values.map { File(root, it).absolutePath }.filter { it !in indexed }
        notifyGallery(ctx, (fresh + unindexed + removed).distinct())
        Result(written = fresh.size, skipped = skipped, removed = removed.size,
            error = if (removed.size == removals.size) null else "部分文件发生变化，已停止清理，请重新预览")
    }

    private fun removalPlan(root: File, saved: AlbumManifest, rels: List<String>, sources: AlbumState) =
        RemovalPlan(saved, rels.associateWith { albumStamp(albumFile(root, it)) }, sources)

    private fun RemovalPlan.unchanged(root: File): Boolean =
        files.all { (rel, stamp) -> albumStamp(albumFile(root, rel)) == stamp }

    private fun removeVerified(
        root: File, approved: Map<String, AlbumStamp>, shouldStop: () -> Boolean = { false },
    ): List<String> = buildList {
        for ((path, stamp) in approved) {
            if (shouldStop()) break
            val deleted = runCatching {
                val f = albumFile(root, path)
                check(albumStamp(f) == stamp && f.delete())
                f.absolutePath
            }.getOrNull() ?: break
            add(deleted)
        }
    }

    private fun notifyGallery(ctx: android.content.Context, paths: List<String>) {
        if (paths.isNotEmpty()) runCatching {
            android.media.MediaScannerConnection.scanFile(ctx, paths.toTypedArray(), null, null)
        }
    }

    fun previewFolderRemoval(root: File, folderKey: String, dirName: String): RemovalPlan {
        val catalog = albumSources(root)
        val saved = AlbumManifest.load(root)
        val name = when (folderKey) {
            KEY_UNSORTED_ART -> "未分类"
            KEY_UNSORTED_NON_ART -> "非稿件"
            else -> catalog.folders.byId(folderKey)?.name
        }
        check(name == dirName) { "归档目录已变化，请重新核对" }
        val rels = folderRemovalPaths(saved, catalog.arts, catalog.folders)[folderKey].orEmpty()
        return removalPlan(root, saved, rels, catalog.state)
    }

    suspend fun deleteExtraFiles(ctx: android.content.Context, root: File, plan: RemovalPlan): Int =
        withContext(writer) {
            check(plan.manifest.root == root && plan.manifest.current() && albumSources(root).state == plan.sources &&
                plan.unchanged(root)) { "文件或清单已变化，请重新核对" }
            val next = plan.manifest.entries.filterValues { it !in plan.files }
            check(plan.manifest.replace(next)) { "相册清单未能保存，已停止清理" }
            val removed = removeVerified(root, plan.files)
            notifyGallery(ctx, removed)
            check(removed.size == plan.files.size) { "部分文件发生变化，已停止清理" }
            removed.size
        }

    fun lastCount(root: File): Int = readManifest(File(root, MANIFEST)).size

    /** 按稿件 / 非稿件分别统计 mirror.json 里已导出的版本数 */
    fun exportedCountsByKind(root: File, arts: List<Art>): Pair<Int, Int> {
        val m = readManifest(File(root, MANIFEST))
        if (m.isEmpty()) return 0 to 0
        val nonArtIds = arts.filter { !it.counted }.mapTo(HashSet()) { it.id }
        var artN = 0
        var nonArtN = 0
        m.keys.forEach { k ->
            val aid = k.substringBefore(':')
            if (aid in nonArtIds) nonArtN++ else artN++
        }
        return artN to nonArtN
    }

    /** 按相册子目录汇总已导出文件数（读 meta/mirror.json，按数量降序） */
    fun folderCounts(root: File): List<Pair<String, Int>> {
        val m = readManifest(File(root, MANIFEST))
        if (m.isEmpty()) return emptyList()
        val counts = LinkedHashMap<String, Int>()
        m.values.forEach { rel ->
            val parts = rel.replace('\\', '/').split('/').filter { it.isNotEmpty() }
            val dir = when {
                parts.size >= 3 && parts[0] == "相册" -> parts[1]
                parts.size >= 2 -> parts[0]
                else -> "未分类"
            }
            counts[dir] = (counts[dir] ?: 0) + 1
        }
        return counts.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }

    /** `artId:verId` → 相册里的绝对文件。没导出过 / 记账了但文件被删了 → null */
    fun exportedFile(root: File, artId: String, verId: String): File? =
        readManifest(File(root, MANIFEST))["$artId:$verId"]
            ?.let { File(root, it) }
            ?.takeIf { it.isFile }

    /** 整槽的任意一个版本导出过没有（用来决定入口显不显示） */
    fun anyExported(root: File, artId: String, verIds: List<String>): Boolean =
        verIds.any { exportedFile(root, artId, it) != null }

    private fun readManifest(f: File): Map<String, String> = runCatching {
        val root = checkNotNull(f.parentFile?.parentFile)
        AlbumManifest.load(root).entries
    }.getOrDefault(emptyMap())

    /** 去掉文件名里的非法字符，压掉多余空格 */
    private fun sanitize(s: String): String =
        s.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('.')
}
