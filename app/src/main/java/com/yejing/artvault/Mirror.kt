package com.yejing.artvault

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** 单个归档文件夹（或未分类/非稿件分类）的相册导出三态策略 */
enum class MirrorFolderPolicy(val label: String) {
    ALL_VERSIONS("全部版本"),
    PRIMARY_ONLY("仅主图"),
    EXCLUDE("不导出"),
}

/**
 * 相册镜像：把稿件按「世界观」摊成普通文件夹，让系统图库能当相册翻。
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
    const val DIR = "相册"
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
        /** 被用户取消（不是失败）。取消时 manifest **不写**，下次会重新覆盖。 */
        val cancelled: Boolean = false,
        /** 取消前已经写出去的文件（绝对路径），供调用方决定保留还是删掉 */
        val writtenPaths: List<String> = emptyList(),
        /** 写入失败的目标相对路径（`相册/xxx/yyy.png`）。空列表 = 全部成功 */
        val failedPaths: List<String> = emptyList(),
    ) {
        val ok: Boolean get() = error == null
    }

    /** 只导主图；没有原图时退回缩略图（演示库就是这种情况） */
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
        val owners = readManifest(File(root, MANIFEST)).entries.groupBy { it.value.lowercase() }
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
                    rel = "$DIR/${sanitize(world)}/$name"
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

    suspend fun sync(
        ctx: android.content.Context,
        root: File,
        lib: Library,
        arts: List<Art>,
        tax: Taxonomy,
        folders: FolderBook,
        fields: List<NameField> = DEFAULT_FIELDS,
        /** 全量同步默认不导非稿件；取消勾选时绝不删已导出文件，也不抹掉 manifest 记录 */
        includeNonArt: Boolean = false,
        /** 进度回调（IO 线程）：2230 个版本要复制几分钟，没有进度用户会以为卡死 */
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
        /**
         * 外部取消标志（每复制一个文件前查一次）。
         *
         * **不用协程取消实现**：`job.cancel()` 会让 `withContext` 在返回时抛 CancellationException，
         * 那样调用方就拿不到"已经写了哪些文件"，也就没法问用户"保留还是删掉"。用标志位则正常返回。
         */
        shouldStop: () -> Boolean = { false },
    ): Result =
        withContext(writer) {
            // 先把 blobs/thumbs/meta 藏起来并清掉历史索引，
            // 否则图库里会多出几十个哈希名碎片相册（用户实际踩过）
            runCatching { Gallery.tidy(ctx, root) }

            val included = arts.filter {
                when (it.kind) {
                    ArtKind.Artwork -> true
                    ArtKind.NonArt -> includeNonArt
                }
            }
            val excludedIds = arts.filter {
                it.kind == ArtKind.NonArt && !includeNonArt
            }.mapTo(HashSet()) { it.id }

            val items = runCatching { plan(root, lib, included, tax, folders, fields, allArts = arts) }
                .getOrElse { return@withContext Result(error = it.message ?: "规划失败") }
            if (items.isEmpty()) return@withContext Result(error = "没有可导出的稿件")

            if (items.any { !it.src.isFile }) return@withContext Result(error = "原图缺失或尚未同步，本次未导出")
            val manifestFile = File(root, MANIFEST)
            val old = readManifest(manifestFile)
            val next = LinkedHashMap<String, String>()
            // 新写出的文件要主动告诉媒体库，否则图库相册页根本看不到「相册/」——
            // .nomedia 挡住的是隐私目录，不是自动索引；新建的文件没人扫就不会出现。
            val fresh = ArrayList<String>()
            var written = 0
            var skipped = 0
            var failed = 0
            val failedPaths = ArrayList<String>()

            // 取消点：全量要复制几千个文件、几分钟，用户中途取消必须能在**下一个文件之前**停下
            var cancelled = false
            for ((idx, it2) in items.withIndex()) {
                if (shouldStop()) {
                    cancelled = true
                    break
                }
                runCatching {
                    if (place(root, it2, fresh)) written++ else skipped++
                    next[it2.key] = it2.rel
                }.onFailure {
                    failed++
                    failedPaths += it2.rel
                    old[it2.key]?.let { next[it2.key] = it }
                }
                // 每 20 个报一次，太频繁反而拖慢
                if (idx % 20 == 0 || idx == items.lastIndex) onProgress?.invoke(idx + 1, items.size)
            }
            if (cancelled) {
                // 取消时必须**把已经处理过的条目写进 manifest**，哪怕用户之后选了"删除"。
                //
                // 不写会长出"幽灵副本"：文件已经躺在「相册」里，但账本上没有它；
                // 用户随后改了标题 / 版本名再导出，新名字落一份新文件，而旧名字那份
                // 谁都认不出来（清理逻辑只删「账本上有、这次不需要」的文件），永远留在相册里。
                //
                // 写进去之后：下次导出 `prev != rel` → 正常删掉旧文件，不会产生副本。
                // 「删除」分支也一样 —— 文件被删了但账本还记着，下次 place 发现目标不存在会重导，自愈。
                runCatching {
                    val merged = LinkedHashMap(old)
                    merged.putAll(next)
                    writeManifest(manifestFile, merged)
                }
                return@withContext Result(
                    written = written,
                    skipped = skipped,
                    failed = failed,
                    cancelled = true,
                    writtenPaths = fresh.toList(),
                    failedPaths = failedPaths.toList(),
                )
            }

            // 未勾选导出的制品/制图：把它们在旧账本里的条目原样拷进 next，
            // 这样下面的清理段（keep = next.values）和末尾 writeManifest(next) 同时保住文件与账本。
            old.forEach { (k, v) ->
                if (k.substringBefore(':') in excludedIds) next[k] = v
            }

            // 全量镜像要清理：只删上一次记录过、这次不再需要的文件，
            // 绝不碰用户自己往相册目录里丢的东西。
            var removed = 0
            val keep = next.values.toSet()
            old.values.filter { it !in keep }.forEach { rel ->
                val f = File(root, rel)
                if (f.isFile && f.delete()) removed++
            }
            // 清掉空目录（世界观改名 / 稿件清空后留下的壳）
            File(root, DIR).walkBottomUp().forEach { d ->
                if (d.isDirectory && d.name != DIR && d.list()?.isEmpty() == true) d.delete()
            }

            // 写过的文件必扫；另外把「文件在、但媒体库还没有」的也补扫一次
            // —— 首次同步后用户可能没重启图库，或者文件是上次遗留的。
            val indexed = runCatching { Gallery.indexedPaths(ctx, File(root, DIR)) }
                .getOrDefault(emptySet())
            val missing = next.values
                .map { File(root, it).absolutePath }
                .filter { it !in indexed }
            val toScan = (fresh + missing).distinct()
            if (toScan.isNotEmpty()) {
                runCatching {
                    android.media.MediaScannerConnection.scanFile(ctx, toScan.toTypedArray(), null, null)
                }
            }

            val saved = writeManifest(manifestFile, next)
            Result(written, skipped, removed, failed, error = if (saved) null else "相册清单保存失败，请重新核对", failedPaths = failedPaths.toList())
        }

    /**
     * 放一个条目：复制（目标长度相同就跳过）+ 设 mtime + 记入待扫描。
     *
     * **全量镜像和单导出共用这一个函数**。路径与命名一律由 [plan] 算好，
     * 这里不拼任何字符串 —— 两套算路径是最容易长出"两份副本"的地方。
     *
     * 返回 true 表示真的复制了；false 表示目标已经是最新。
     */
    internal fun place(root: File, item: Item, fresh: MutableList<String>?, force: Boolean = false): Boolean {
        val dst = File(root, item.rel)
        dst.parentFile?.mkdirs()
        val needCopy = force || !dst.isFile || dst.length() != item.src.length() ||
            !sha256Hex(dst).equals(item.sha ?: sha256Hex(item.src), ignoreCase = true)
        if (needCopy) {
            val tmp = File.createTempFile(".mirror-", ".tmp", dst.parentFile)
            try {
                item.src.copyTo(tmp, overwrite = true)
                check(replaceFileAtomic(tmp, dst)) { "写入相册失败" }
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
        val items = plan(root, lib, arts, tax, folders, fields, allArts = allArts)
            .filter { it.key in requiredKeys }
        if (items.mapTo(hashSetOf()) { it.key } != requiredKeys) {
            return@withContext Result(error = "存在无法读取的版本，本次未导出")
        }
        if (items.isEmpty()) return@withContext Result(error = "没有可导出的版本")
        if (items.any { !it.src.isFile }) return@withContext Result(error = "原图缺失或尚未同步，本次未导出")

        val manifestFile = File(root, MANIFEST)
        val manifest = LinkedHashMap(readManifest(manifestFile))
        val fresh = ArrayList<String>()
        var written = 0
        var skipped = 0
        var failed = 0
        val failedPaths = ArrayList<String>()

        items.forEachIndexed { idx, it2 ->
            runCatching {
                if (place(root, it2, fresh)) written++ else skipped++
                // 改了标题/版本名 → 文件名变了，旧的那份要删掉，否则会一直留着
                val prev = manifest[it2.key]
                if (prev != null && !prev.equals(it2.rel, ignoreCase = true)) {
                    val stillUsed = manifest.any { (k, v) -> k != it2.key && v.equals(prev, ignoreCase = true) }
                    if (!stillUsed) File(root, prev).takeIf { it.isFile }?.delete()
                }
                manifest[it2.key] = it2.rel
            }.onFailure {
                failed++
                failedPaths += it2.rel
            }
            if (idx % 5 == 0 || idx == items.lastIndex) onProgress?.invoke(idx + 1, items.size)
        }

        runCatching {
            if (fresh.isNotEmpty()) {
                android.media.MediaScannerConnection.scanFile(
                    ctx,
                    fresh.toTypedArray(),
                    null,
                    null,
                )
            }
        }
        if (!writeManifest(manifestFile, manifest)) return@withContext Result(written, skipped, failed = failed, error = "相册清单保存失败，请重新核对")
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
        reconcileManifest(root)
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
            val actual = runCatching { sha256Hex(dst) }.getOrNull()
            if (actual != null && actual.equals(expected, ignoreCase = true)) {
                ok++
            } else {
                mismatch += item.rel
            }
        }
        // 扫描「相册/」目录下不在当前计划内的多余文件（忽略 .nomedia）
        val expectedRels = items.mapTo(HashSet()) { it.rel.replace('\\', '/') }
        val extra = ArrayList<String>()
        val albumDir = File(root, DIR)
        if (albumDir.isDirectory && !shouldStop()) {
            val rootPath = root.absolutePath.trimEnd('/', '\\')
            albumDir.walkTopDown().forEach { f ->
                if (shouldStop()) return@forEach
                if (!f.isFile || f.name == ".nomedia") return@forEach
                val rel = f.absolutePath.removePrefix(rootPath).trimStart('/', '\\').replace('\\', '/')
                if (rel !in expectedRels) extra += rel
            }
            extra.sort()
        }
        VerifyReport(
            total = items.size,
            ok = ok,
            mismatch = mismatch,
            missing = missing,
            unchecked = unchecked,
            extra = extra,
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
    fun reconcileManifest(root: File): Int {
        val f = File(root, MANIFEST)
        val cur = readManifest(f)
        if (cur.isEmpty()) return 0
        val alive = LinkedHashMap<String, String>(cur.size)
        var dropped = 0
        cur.forEach { (k, rel) ->
            if (File(root, rel).isFile) alive[k] = rel else dropped++
        }
        if (dropped > 0) writeManifest(f, alive)
        return dropped
    }

    /** 快速统计 `相册/<dirName>/` 磁盘上实际存在的文件数（跳过 `.nomedia`） */
    fun diskCountInDir(root: File, dirName: String): Int {
        val d = File(File(root, DIR), sanitize(dirName))
        if (!d.isDirectory) return 0
        return d.walkTopDown().count { it.isFile && it.name != ".nomedia" }
    }

    /**
     * 同步前变更预览（Dry-Run）：不写不删任何文件，完整列出本次同步将新增、覆盖、跳过与清理的明细。
     * - [deepHash] 为 false 时按「存在 + 字节长度」快速比对；为 true 时对同长度文件计算 SHA-256 深度复核。
     */
    suspend fun dryRun(
        root: File,
        lib: Library,
        arts: List<Art>,
        tax: Taxonomy,
        folders: FolderBook,
        fields: List<NameField> = DEFAULT_FIELDS,
        policies: Map<String, MirrorFolderPolicy> = emptyMap(),
        autoCleanExtra: Boolean = false,
        deepHash: Boolean = false,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
        shouldStop: () -> Boolean = { false },
    ): DryRunReport = withContext(Dispatchers.IO) {
        reconcileManifest(root)
        val items = planWithPolicies(root, lib, arts, tax, folders, fields, policies)
        val toAdd = ArrayList<String>()
        val toOverwrite = ArrayList<String>()
        var skipped = 0

        val addByDir = HashMap<String, Int>()
        val ovByDir = HashMap<String, Int>()
        val skipByDir = HashMap<String, Int>()
        val remByDir = HashMap<String, Int>()

        for ((idx, item) in items.withIndex()) {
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
                    val actual = runCatching { sha256Hex(dst) }.getOrNull()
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
        arts.forEach { a ->
            val fk = folderKeyOf(a)
            if (effectivePolicy(fk, a.kind == ArtKind.NonArt, policies) == MirrorFolderPolicy.EXCLUDE) {
                disabledArtIds += a.id
                disabledDirs += sanitize(folderDirNameOf(a, folders))
            }
        }
        folders.all.forEach { f ->
            if (effectivePolicy(f.id, f.isNonArt, policies) == MirrorFolderPolicy.EXCLUDE) {
                disabledDirs += sanitize(f.name)
            }
        }

        val keep = items.mapTo(HashSet()) { it.rel.replace('\\', '/') }
        val old = readManifest(File(root, MANIFEST))
        val toRemoveDisabled = ArrayList<String>()
        val toRemoveOther = ArrayList<String>()
        val seenRemove = HashSet<String>()

        if (autoCleanExtra) {
            val albumDir = File(root, DIR)
            if (albumDir.isDirectory && !shouldStop()) {
                val rootPath = root.absolutePath.trimEnd('/', '\\')
                albumDir.walkTopDown().forEach { f ->
                    if (!f.isFile || f.name == ".nomedia") return@forEach
                    val rel = f.absolutePath.removePrefix(rootPath).trimStart('/', '\\').replace('\\', '/')
                    if (rel !in keep && seenRemove.add(rel)) {
                        val dName = dirOfRel(rel)
                        if (dName in disabledDirs) toRemoveDisabled += rel else toRemoveOther += rel
                        remByDir[dName] = (remByDir[dName] ?: 0) + 1
                    }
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

        DryRunReport(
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

    /**
     * 按文件夹三态策略执行全量增量同步。
     * 所有删除均直接调用 `File.delete()`（彻底释放空间，绝不进系统相册「最近删除」），
     * 并对新增与已删除路径一并通知 MediaStore，消除图库灰块。
     */
    suspend fun syncWithPolicies(
        ctx: android.content.Context,
        root: File,
        lib: Library,
        arts: List<Art>,
        tax: Taxonomy,
        folders: FolderBook,
        fields: List<NameField> = DEFAULT_FIELDS,
        policies: Map<String, MirrorFolderPolicy> = emptyMap(),
        autoCleanExtra: Boolean = false,
        forceOverwriteRels: Set<String> = emptySet(),
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
        shouldStop: () -> Boolean = { false },
    ): Result = withContext(writer) {
        runCatching { Gallery.tidy(ctx, root) }
        reconcileManifest(root)

        val items = runCatching { planWithPolicies(root, lib, arts, tax, folders, fields, policies) }
            .getOrElse { return@withContext Result(error = it.message ?: "规划失败") }

        if (items.any { !it.src.isFile }) return@withContext Result(error = "原图缺失或尚未同步，本次未导出")
        val disabledArtIds = arts.filter { a ->
            effectivePolicy(folderKeyOf(a), a.kind == ArtKind.NonArt, policies) == MirrorFolderPolicy.EXCLUDE
        }.mapTo(HashSet()) { it.id }

        val manifestFile = File(root, MANIFEST)
        val old = readManifest(manifestFile)
        val next = LinkedHashMap<String, String>()
        val fresh = ArrayList<String>()
        val deletedAbs = ArrayList<String>()
        var written = 0
        var skipped = 0
        var failed = 0
        val failedPaths = ArrayList<String>()

        var cancelled = false
        for ((idx, it2) in items.withIndex()) {
            if (shouldStop()) {
                cancelled = true
                break
            }
            runCatching {
                val forceOv = it2.rel in forceOverwriteRels || it2.rel.replace('\\', '/') in forceOverwriteRels
                val copied = place(root, it2, fresh, forceOv)
                if (copied) written++ else skipped++
                next[it2.key] = it2.rel
            }.onFailure {
                failed++
                failedPaths += it2.rel
                old[it2.key]?.let { next[it2.key] = it }
            }
            if (idx % 20 == 0 || idx == items.lastIndex) onProgress?.invoke(idx + 1, items.size)
        }

        if (cancelled) {
            runCatching {
                val merged = LinkedHashMap(old)
                merged.putAll(next)
                writeManifest(manifestFile, merged)
            }
            return@withContext Result(
                written = written,
                skipped = skipped,
                failed = failed,
                cancelled = true,
                writtenPaths = fresh.toList(),
                failedPaths = failedPaths.toList(),
            )
        }

        // 未开启自动清理时，保留禁用文件夹在旧账本中的记录（不删其旧文件）
        if (!autoCleanExtra) {
            old.forEach { (k, v) ->
                if (k.substringBefore(':') in disabledArtIds && File(root, v).isFile) {
                    next[k] = v
                }
            }
        }

        var removed = 0
        val keep = next.values.mapTo(HashSet()) { it.replace('\\', '/') }
        if (autoCleanExtra) {
            val albumDir = File(root, DIR)
            if (albumDir.isDirectory) {
                val rootPath = root.absolutePath.trimEnd('/', '\\')
                albumDir.walkTopDown().forEach { f ->
                    if (!f.isFile || f.name == ".nomedia") return@forEach
                    val rel = f.absolutePath.removePrefix(rootPath).trimStart('/', '\\').replace('\\', '/')
                    if (rel !in keep && f.delete()) {
                        removed++
                        deletedAbs += f.absolutePath
                    }
                }
            }
        } else {
            old.values.map { it.replace('\\', '/') }.filter { it !in keep }.distinct().forEach { rel ->
                val f = File(root, rel)
                if (f.isFile && f.delete()) {
                    removed++
                    deletedAbs += f.absolutePath
                }
            }
        }

        // 清空目录
        File(root, DIR).walkBottomUp().forEach { d ->
            if (d.isDirectory && d.name != DIR && d.list()?.isEmpty() == true) d.delete()
        }

        // 通知系统图库：新增 + 未索引 + 已删除路径一并扫描，彻底避免幽灵灰块
        val indexed = runCatching { Gallery.indexedPaths(ctx, File(root, DIR)) }.getOrDefault(emptySet())
        val unindexed = next.values.map { File(root, it).absolutePath }.filter { it !in indexed }
        val toScan = (fresh + unindexed + deletedAbs).distinct()
        if (toScan.isNotEmpty()) {
            runCatching {
                android.media.MediaScannerConnection.scanFile(ctx, toScan.toTypedArray(), null, null)
            }
        }

        val saved = writeManifest(manifestFile, next)
        Result(written, skipped, removed, failed, error = if (saved) null else "相册清单保存失败，请重新核对", failedPaths = failedPaths.toList())
    }

    /** 直接删除指定相对路径列表（不进系统最近删除），同步清理账本、空目录与 MediaStore */
    suspend fun deleteExtraFiles(ctx: android.content.Context, root: File, relPaths: List<String>): Int =
        withContext(Dispatchers.IO) {
            if (relPaths.isEmpty()) return@withContext 0
            val deletedAbs = ArrayList<String>()
            var count = 0
            relPaths.forEach { rel ->
                val f = File(root, rel)
                if (f.isFile && f.delete()) {
                    count++
                    deletedAbs += f.absolutePath
                }
            }
            forget(root, relPaths)
            File(root, DIR).walkBottomUp().forEach { d ->
                if (d.isDirectory && d.name != DIR && d.list()?.isEmpty() == true) d.delete()
            }
            if (deletedAbs.isNotEmpty()) {
                runCatching {
                    android.media.MediaScannerConnection.scanFile(ctx, deletedAbs.toTypedArray(), null, null)
                }
            }
            count
        }

    /** 清空单个相册子目录内已导出的文件（绝不动库内原图，直接 File.delete 不进最近删除） */
    suspend fun clearFolderDir(ctx: android.content.Context, root: File, dirName: String): Int =
        withContext(Dispatchers.IO) {
            val dir = File(File(root, DIR), sanitize(dirName))
            if (!dir.isDirectory) return@withContext 0
            val rootPath = root.absolutePath.trimEnd('/', '\\')
            val rels = ArrayList<String>()
            dir.walkTopDown().forEach { f ->
                if (f.isFile && f.name != ".nomedia") {
                    rels += f.absolutePath.removePrefix(rootPath).trimStart('/', '\\').replace('\\', '/')
                }
            }
            deleteExtraFiles(ctx, root, rels)
        }

    private fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        file.inputStream().use { ins ->
            while (true) {
                val n = ins.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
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

    /**
     * 把指定的若干「相册里的文件路径」从 manifest 里摘掉。
     * 用于"取消后删掉已导出文件"：文件没了，账本也不该再记着它，否则 `lastCount` 虚高。
     */
    fun forget(root: File, paths: Collection<String>) {
        if (paths.isEmpty()) return
        val f = File(root, MANIFEST)
        val m = LinkedHashMap(readManifest(f))
        val drop = m.filterValues { it in paths }.keys.toList()
        if (drop.isEmpty()) return
        drop.forEach { m.remove(it) }
        writeManifest(f, m)
    }

    private fun readManifest(f: File): Map<String, String> {
        if (!f.isFile) return emptyMap()
        return runCatching {
            val o = JSONObject(f.readText())
            val out = LinkedHashMap<String, String>()
            o.keys().forEach { k -> o.optString(k).takeIf { it.isNotBlank() }?.let { out[k] = it } }
            out
        }.getOrDefault(emptyMap())
    }

    private fun writeManifest(f: File, map: Map<String, String>): Boolean {
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, v) }
        return writeJsonAtomic(f, o)
    }

    /** 去掉文件名里的非法字符，压掉多余空格 */
    private fun sanitize(s: String): String =
        s.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('.')
}
