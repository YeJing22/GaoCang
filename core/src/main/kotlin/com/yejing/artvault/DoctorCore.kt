package com.yejing.artvault

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class HealthIssue(
    val kind: String,
    val detail: String,
    val artId: String? = null,
    /** 来自稿件目录的实际文件名。无法解析时不能用作可跳转的稿件 ID。 */
    val artworkFileName: String? = null,
    val versionId: String? = null,
    /** 只为核验失败且成功读到原始字节的文件生成，不写入报告或日志。 */
    val failedRecord: FailedRecord? = null,
    val problem: VaultProblem = healthProblem(kind),
)

data class FailedRecord(val size: Long, val digest: String)

enum class HealthPriority(val label: String) {
    RECOVERY("先确认写入状态"), CURRENT("本次合并遇到的问题"), FIRST("优先处理"),
    RELATED("可能相关"), LATER("建议核对"),
}

data class HealthGroup(val priority: HealthPriority, val kind: String, val problem: VaultProblem)

data class HealthReport(
    val rootPath: String,
    val artCount: Int,
    val blobCount: Int,
    val issues: List<HealthIssue>,
    val repairPlan: ReferenceRepairPlan? = null,
    val fileCount: Int? = null,
    /** 仅本轮首个核验失败的脱敏堆栈，不借用其他稿库的诊断。 */
    val trace: String? = null,
    val protectedCount: Int = 0,
) {
    val safeToRepair get() = issues.none { it.kind == "同步冲突" || it.kind == "资料未能核验" }
    val ok: Boolean get() = issues.isEmpty()
    val kindCount get() = issues.distinctBy { it.kind }.size
    val hasDangling: Boolean get() = issues.any { it.kind.endsWith("引用悬空") }
    val hasDimMismatch: Boolean get() = issues.any { it.kind == "版本尺寸不符" }
    val hasOneWayLinks: Boolean get() = issues.any { it.kind == "单向关联待补齐" }

    /** 仅调整展示顺序。当前问题按实际异常文件匹配，不按标题或用户所选稿件猜测。 */
    fun groups(focusFile: String? = null): Map<HealthGroup, List<HealthIssue>> {
        val unreadable = issues.any { it.artworkFileName != null }
        return issues.groupBy { issue ->
            val priority = when {
                issue.problem == VaultProblem.RECOVERY -> HealthPriority.RECOVERY
                focusFile != null && issue.artworkFileName == focusFile -> HealthPriority.CURRENT
                unreadable && issue.problem == VaultProblem.COUNT -> HealthPriority.RELATED
                issue.problem.category == ProblemCategory.INPUT -> HealthPriority.LATER
                else -> HealthPriority.FIRST
            }
            HealthGroup(priority, issue.kind, issue.problem)
        }.entries.sortedWith(compareBy(
            { it.key.priority }, { it.key.kind != "资料未能核验" && it.key.kind != "同步冲突" }, { it.key.problem.code }
        )).associate { it.toPair() }
    }

    fun text(focusFile: String? = null): String = buildString {
        appendLine("稿仓 · 一致性检查")
        appendLine("库：$rootPath")
        appendLine("$artCount 件稿件 · $blobCount 个 blob")
        if (ok) {
            appendLine("结果：全部通过")
        } else {
            val grouped = groups(focusFile)
            appendLine("结果：${issues.size} 个问题，分 $kindCount 类")
            grouped.forEach { (group, list) ->
                appendLine()
                appendLine("【${group.kind}】${list.size} 条 · ${group.problem.code} · ${group.priority.label}")
                list.forEach { appendLine("  - ${it.detail}") }
            }
        }
    }
}

/** 只报差异字段，不泄漏金额、备注或组内名字。同步副本仍由用户在库外核对和处理。 */
private val conflictFields = mapOf(
    "title" to "标题", "note" to "备注", "received_at" to "收稿日期", "price_total" to "价格",
    "artist_id" to "画师", "artist_ids" to "画师", "artist_prices" to "分账", "links" to "关联",
    "folder_id" to "归档", "world_id" to "世界观", "character_ids" to "角色", "tag_ids" to "标签",
    "versions" to "版本", "reference" to "参考", "starred" to "星标", "platform" to "平台",
    "characters" to "角色", "worlds" to "世界观", "relations" to "角色关系", "folders" to "归档",
    "tags" to "标签", "groups" to "标签分组", "presets" to "组合", "name" to "名称",
    "aliases" to "别名", "homepage" to "主页", "rev" to "修订号", "updated_at" to "修改时间",
)

private fun compareConflict(root: File, path: String): String = runCatching {
    val copy = File(root, path)
    val marker = copy.name.indexOf(".sync-conflict-", ignoreCase = true)
    check(marker > 0)
    val main = File(copy.parentFile, copy.name.take(marker) + "." + copy.extension)
    if (java.nio.file.Files.notExists(main.toPath())) return "未找到正式文件，请先核对同步状态"
    check(listOf(main, copy).all {
        it.isFile && !java.nio.file.Files.isSymbolicLink(it.toPath()) && it.canonicalFile.parentFile == copy.parentFile.canonicalFile
    })
    if (copy.extension != "json" || main.length() > 4_000_000 || copy.length() > 4_000_000) {
        return "请核对两份文件，已保留原件"
    }
    // 忽略缩进和对象内键顺序。数组顺序有意义（版本主图、角色排序等）。
    fun value(v: Any?): Any? = when (v) {
        is JSONObject -> v.keys().asSequence().associateWith { value(v.get(it)) }
        is JSONArray -> (0 until v.length()).map { value(v.get(it)) }
        else -> v
    }
    val mainText = main.readText()
    val copyText = copy.readText()
    if (mainText == copyText) return "两份内容相同，已保留副本"
    val a = JSONObject(mainText)
    val b = JSONObject(copyText)
    val changed = (a.keys().asSequence() + b.keys().asSequence()).distinct()
        .filter { !a.has(it) || !b.has(it) || value(a.get(it)) != value(b.get(it)) }
        .map { conflictFields[it] ?: "其他字段" }.distinct().toList()
    if (changed.isEmpty()) "两份内容相同，已保留副本"
    else "两份文件的" + changed.take(5).joinToString("、") + (if (changed.size > 5) "等" else "") + "不同"
}.getOrElse { "无法比较两份内容，请先核对原文件" }

suspend fun inspectVaultCore(
    root: File,
    arts: List<Art>,
    artists: ArtistBook,
    tags: TagBook,
    folders: FolderBook,
    tax: Taxonomy,
    readBlobSize: (File) -> Pair<Int, Int>?,
    onProgress: ((done: Int, total: Int) -> Unit)? = null,
): HealthReport = withContext(Dispatchers.IO) {
    val cap = 20
    val issues = ArrayList<HealthIssue>()
    val sizeCache = ConcurrentHashMap<String, Pair<Int, Int>>()
    val blobDir = File(root, "blobs")
    val thumbDir = File(root, "thumbs")

    val uniqueBlobs = LinkedHashMap<String, File>()
    arts.forEach { a ->
        a.versions.forEach { v ->
            if (v.blob.isNotBlank()) {
                val b = File(File(blobDir, v.blob.take(2)), "${v.blob}.${v.ext}")
                if (b.isFile) uniqueBlobs.putIfAbsent(b.absolutePath, b)
            }
        }
    }
    val blobList = uniqueBlobs.values.toList()
    val totalBlobs = blobList.size
    onProgress?.invoke(0, totalBlobs)
    if (totalBlobs > 0) {
        val doneCounter = AtomicInteger(0)
        val workers = 4
        val chunkSize = (totalBlobs + workers - 1) / workers
        coroutineScope {
            blobList.chunked(chunkSize).map { chunk ->
                async(Dispatchers.IO) {
                    chunk.forEach { f ->
                        readBlobSize(f)?.let { sizeCache[f.absolutePath] = it }
                        val d = doneCounter.incrementAndGet()
                        if (d % 25 == 0 || d == totalBlobs) onProgress?.invoke(d, totalBlobs)
                    }
                }
            }.awaitAll()
        }
    }
    fun cachedSize(f: File): Pair<Int, Int>? = sizeCache[f.absolutePath]
    fun add(kind: String, detail: String, artId: String? = null, versionId: String? = null) {
        if (issues.count { it.kind == kind } < cap) issues += HealthIssue(kind, detail, artId, versionId = versionId)
    }

    val artworkDir = File(root, "meta/artworks")
    var scanTrace: String? = null
    fun unverified(message: String, problem: VaultProblem = VaultProblem.METADATA) {
        issues += HealthIssue("资料未能核验", message, problem = problem)
    }
    val conflicts = runCatching { syncConflicts(root) }
        .onFailure { unverified("无法枚举元数据目录", it.vaultProblem(VaultProblem.METADATA)) }.getOrDefault(emptyList())
    conflicts.forEach { path -> issues += HealthIssue("同步冲突", "$path\n${compareConflict(root, path)}") }
    if (OperationJournal.recoveryPending(root)) unverified("有未恢复的写入记录", VaultProblem.RECOVERY)
    val protectedCount = runCatching { rescueProtectedBlobs(root).size }.getOrElse {
        VaultLog.failure("体检 · 核对原图保护", VaultFailure(VaultProblem.PROTECTION, "保护记录异常", it))
        unverified("无法确认救援中保留的原图，已暂停清理", VaultProblem.PROTECTION)
        0
    }
    for (name in listOf("folders", "tags", "taxonomy", "filter_presets")) {
        val f = File(root, "meta/$name.json")
        val doc = MetaDocument.open(f)
        if (!doc.valid) unverified("meta/${f.name} 无法解析，已保留原文件")
    }
    runCatching {
        for (file in File(root, "meta/artists").jsonRecords(optional = true, ignoreConflicts = true)) {
            if (!MetaDocument.open(file).valid) unverified("画师档案 ${file.name} 无法解析或 ID 不符")
        }
        val files = artworkDir.jsonRecords(ignoreConflicts = true)
        val records = files.mapNotNull { file ->
            var bytes: ByteArray? = null
            try {
                file.verifyArtwork("一致性检查 · 核对稿件") {
                    val original = file.readBytes()
                    bytes = original
                    checkedArt(original.strictText(), file.nameWithoutExtension)
                }
            } catch (e: ArtworkVerificationException) {
                if (scanTrace == null) scanTrace = e.diagnosticTrace()
                // 只读体检继续列出其他坏档。每个失败都必须阻止后续修复，不能当成零引用。
                val record = bytes?.let { FailedRecord(it.size.toLong(), sha256OfStream(it.inputStream())) }
                issues += HealthIssue("资料未能核验", e.message ?: "无法读取 ${file.name}",
                    artworkFileName = file.name, failedRecord = record, problem = e.problem)
                null
            }
        }
        if (records.size == files.size && records.associateBy { it.id } != arts.associateBy { it.id }) {
            unverified("稿件与当前列表不同，请刷新后重新体检")
        }
        if (conflicts.none { it.startsWith("meta/artworks/.trash/") }) visitTrashRecords(root, slot = {}, version = { _, _ -> })
    }.onFailure {
        VaultLog.failure("一致性检查 · 核对资料", it)
        unverified(if (it is VaultFailure) it.message ?: it.problem.title else "稿件或回收记录无法读取",
            it.vaultProblem(VaultProblem.METADATA))
    }
    val jsonCount = artworkDir.listFiles { f -> f.isFile && f.extension == "json" && !f.isSyncConflict }?.size ?: 0
    if (jsonCount != arts.size) {
        add("稿件文件数与解析数不一致", "目录中有 $jsonCount 个 .json，图库读取到 ${arts.size} 件稿件")
    }

    val blobCount = runCatching {
        blobDir.walkTopDown()
            .onEnter { it.name != ".staging" }
            .count { it.isFile && it.name != ".nomedia" }
    }.getOrDefault(0)

    val artistNames = HashMap<String, String>()
    artists.all.forEach { e ->
        (listOf(e.name) + e.aliases).forEach { n ->
            val k = n.trim()
            if (k.isEmpty()) return@forEach
            val prev = artistNames.put(k, e.id)
            if (prev != null && prev != e.id) add("画师名字重复", "「$k」同时属于 $prev 和 ${e.id}")
        }
    }
    val tagNames = HashMap<String, String>()
    tags.all.forEach { e ->
        (listOf(e.name) + e.aliases).forEach { n ->
            val k = n.trim()
            if (k.isEmpty()) return@forEach
            val prev = tagNames.put(k, e.id)
            if (prev != null && prev != e.id) add("标签名字重复", "「$k」同时属于 $prev 和 ${e.id}")
        }
    }

    folders.all.forEach { f ->
        val sys = f.system
        if (sys != null && sys !in VALID_SYSTEM_FOLDER_KEYS) {
            add("系统归档标记未知", "归档「${f.name}」(${f.id}) → system=$sys")
        }
    }
    val validRoleIds = tax.roles.mapTo(HashSet()) { it.id }
    tax.relations.forEach { rel ->
        if (rel.fromId !in validRoleIds || rel.toId !in validRoleIds) {
            add("角色关系悬空", "关系「${rel.label}」(${rel.fromId} → ${rel.toId}) 指向不存在的角色")
        }
    }
    tags.groups.forEach { g ->
        g.roleIds.forEach { rid ->
            if (rid !in validRoleIds) {
                add("标签分组角色引用悬空", "分组「${g.name}」→ role_id=$rid 不存在")
            }
        }
    }

    val artById = arts.associateBy { it.id }
    val artIds = artById.keys
    val trashedArtIds = File(artworkDir, ".trash")
        .listFiles { f -> f.isFile && f.extension == "json" }
        ?.mapTo(HashSet()) { it.nameWithoutExtension.substringBefore('.') }
        ?: emptySet()

    arts.forEach { a ->
        fun addArt(kind: String, detail: String) = add(kind, detail, artId = a.id)
        val label = buildString {
            append("「").append(a.title.takeIf { it.isNotBlank() }?.take(14) ?: "未命名").append("」")
            a.receivedAt?.let { append(" ").append(Dates.datePart(it)) }
            append(" · ${a.id.take(8)}")
        }

        val file = File(artworkDir, "${a.id}.json")
        if (!file.isFile) addArt("文件名与 id 不一致", "稿件 $label 找不到 ${a.id}.json")

        if (a.rawKind != null && a.kind == ArtKind.Artwork) {
            addArt("未知 kind", "稿件 $label → kind=${a.rawKind}")
        }
        if (a.kind == ArtKind.NonArt) {
            val fld = a.folderId?.let { folders.byId(it) }
            if (fld != null && !fld.isNonArt) {
                addArt("归档与类型不符", "非稿件 $label 放在普通文件夹「${fld.name}」里")
            }
            if (a.priceTotal != null) addArt("非稿件带价格", "非稿件 $label → price_total=${a.priceTotal}")
        }
        a.links.forEach { l ->
            val target = artById[l.targetId]
            if (target == null) {
                if (l.targetId in trashedArtIds) {
                    addArt("关联目标在回收站", "稿件 $label → target_id=${l.targetId}（恢复后自动生效）")
                } else {
                    addArt("关联引用悬空", "稿件 $label → target_id=${l.targetId} 已永久不存在")
                }
            } else if (target.links.none { it.targetId == a.id }) {
                val targetTitle = target.title.takeIf { it.isNotBlank() }?.take(14) ?: "未命名"
                val fwdDesc = l.label.ifBlank { "无标签" }
                val inferred = inferInverseLinkLabel(l.label, a, folders)
                val revDesc = when {
                    inferred == null -> "无标签（原向：$fwdDesc，补齐后可点角标微调）"
                    inferred.isEmpty() -> "无标签"
                    else -> "「$inferred」"
                }
                addArt("单向关联待补齐", "$label →「$targetTitle」($fwdDesc) 缺反向关联，可补齐为 $revDesc")
            }
        }

        val primaries = a.versions.count { it.isPrimary }
        if (primaries == 0) addArt("没有主图", "稿件 $label 的 ${a.versions.size} 个版本都没有 is_primary")
        if (primaries > 1) addArt("多个主图", "稿件 $label 有 $primaries 个 is_primary")

        val vIds = a.versions.map { it.id }
        if (vIds.any { it.isBlank() }) addArt("版本缺少 id", "稿件 $label 有版本没有 id")
        val dupV = vIds.filter { it.isNotBlank() }.groupingBy { it }.eachCount().filterValues { it > 1 }
        dupV.keys.forEach { addArt("版本 id 重复", "稿件 $label 的版本 $it 出现 ${dupV[it]} 次") }

        a.allArtistIds.forEach { aid ->
            if (artists.byId(aid) == null) addArt("画师引用悬空", "稿件 $label → artist_id=$aid 不存在")
        }
        a.worldId?.let { if (tax.worlds.none { w -> w.id == it }) addArt("世界观引用悬空", "稿件 $label → world_id=$it 不存在") }
        a.roleIds.forEach { id ->
            if (tax.roles.none { r -> r.id == id }) addArt("角色引用悬空", "稿件 $label → character_id=$id 不存在")
        }
        a.tagIds.forEach { id ->
            if (tags.byId(id) == null) addArt("标签引用悬空", "稿件 $label → tag_id=$id 不存在")
        }
        a.folderId?.let { id ->
            if (folders.byId(id) == null) addArt("归档引用悬空", "稿件 $label → folder_id=$id 不存在")
        }

        a.versions.forEach { v ->
            val versionId = v.id.takeIf { it.isNotBlank() && it !in dupV }
            if (v.blob.isBlank()) {
                add("版本缺少 blob", "稿件 $label 版本「${v.label}」没有 blob", a.id, versionId)
                return@forEach
            }
            val b = File(File(blobDir, v.blob.take(2)), "${v.blob}.${v.ext}")
            if (!b.isFile) {
                add("原图缺失", "稿件 $label 版本「${v.label}」→ blobs/${v.blob.take(2)}/${v.blob}.${v.ext}", a.id, versionId)
            } else {
                val real = cachedSize(b)
                if (real != null && (v.w != real.first || v.h != real.second)) {
                    add("版本尺寸不符", "稿件 $label 版本「${v.label}」记为 ${v.w}×${v.h}，原图实际 ${real.first}×${real.second}", a.id, versionId)
                }
            }
            if (!File(thumbDir, "${v.blob}.w640.webp").isFile) {
                add("缩略图缺失", "稿件 $label 版本「${v.label}」→ thumbs/${v.blob}.w640.webp", a.id, versionId)
            }
        }

        a.priceTotal?.let { if (it < 0) addArt("价格为负", "稿件 $label → $it") }
        if (a.receivedAt != null && Dates.parse(a.receivedAt) == null) {
            addArt("日期解析失败", "稿件 $label → 「${a.receivedAt}」")
        }
    }

    val plan = if (issues.any { it.kind.endsWith("引用悬空") } &&
        issues.none { it.kind == "同步冲突" || it.kind == "资料未能核验" }) {
        runCatching { ReferenceSources(root).plan() }
            .onFailure { unverified(it.message ?: "无法安全生成清理清单") }.getOrNull()?.takeIf { it.count > 0 }
    } else null
    HealthReport(
        repairPlan = plan,
        rootPath = root.absolutePath,
        artCount = arts.size,
        blobCount = blobCount,
        issues = issues,
        fileCount = jsonCount,
        trace = scanTrace,
        protectedCount = protectedCount,
    )
}

suspend fun purgeDanglingRefs(
    root: File,
    arts: List<Art>,
    artists: ArtistBook,
    tags: TagBook,
    folders: FolderBook,
    tax: Taxonomy,
): Int = withContext(Dispatchers.IO) {
    // 旧调用必须传入完整、仍然有效的快照。新界面直接传用户确认过的清单。
    check(verifiedArtworks(root).associateBy { it.id } == arts.associateBy { it.id } &&
        artists.all == ArtistBook.load(root).all && tags.all == TagBook.load(root).all &&
        tags.groups == TagBook.load(root).groups && folders.all == FolderBook.load(root).all &&
        tax.document?.current() == true) { "当前资料已变化，请重新体检" }
    applyReferenceRepair(root, ReferenceSources(root).plan())
}

suspend fun fixVersionDimensionsCore(
    root: File,
    arts: List<Art>,
    readBlobSize: (File) -> Pair<Int, Int>?,
): Int = withContext(Dispatchers.IO) {
    val dir = File(root, "meta/artworks")
    val blobDir = File(root, "blobs")
    val sizeCache = HashMap<String, Pair<Int, Int>?>()
    fun cachedSize(blob: String, ext: String): Pair<Int, Int>? {
        if (blob.isBlank()) return null
        val f = File(File(blobDir, blob.take(2)), "$blob.$ext")
        if (!f.isFile) return null
        return sizeCache.getOrPut(f.absolutePath) { readBlobSize(f) }
    }

    var fixed = 0
    arts.forEach { a ->
        val needsFix = a.versions.any { v ->
            val real = cachedSize(v.blob, v.ext)
            real != null && (v.w != real.first || v.h != real.second)
        }
        if (!needsFix) return@forEach
        val f = File(dir, "${a.id}.json")
        if (!f.isFile) return@forEach
        runCatching {
            val raw = f.readText()
            if (checkedArt(raw, a.id) != a) return@runCatching
            val o = JSONObject(raw)
            val arr = o.optJSONArray("versions") ?: return@runCatching
            var changed = false
            for (i in 0 until arr.length()) {
                val vo = arr.optJSONObject(i) ?: continue
                val blob = vo.optString("blob", "")
                val ext = vo.optString("ext", "png")
                val real = cachedSize(blob, ext) ?: continue
                if (vo.optInt("w", 0) != real.first || vo.optInt("h", 0) != real.second) {
                    vo.put("w", real.first)
                    vo.put("h", real.second)
                    changed = true
                }
            }
            if (changed && ArtworkCommands.commit(root, a.id, o, origText = raw)) fixed++
        }
    }
    fixed
}

/**
 * 一键将全库残缺的单向关联补齐为双向互链（同时顺手将旧 `source_art_id` 升级写入 `links[]`）：
 * - 能由 [inferInverseLinkLabel] 唯一反推的关系词（如 草稿→正稿、设定图→正稿、制品→原图、对图→对图）自动填入对应反向词；
 * - 无法唯一反推的词补为空标签 `""`（建立合法双向链接后可在详情页点「设标签」微调）。
 * 返回实际写盘更新的文件数。
 */
suspend fun repairOneWayLinks(
    root: File,
    arts: List<Art>,
    folders: FolderBook,
    tax: Taxonomy? = null,
): Int = withContext(Dispatchers.IO) {
    val artById = arts.associateBy { it.id }
    check(syncConflicts(root).isEmpty() && verifiedArtworks(root).associateBy { it.id } == artById) {
        "稿件已变化，请重新体检"
    }
    val artworkDir = File(root, "meta/artworks")
    val additionsByArt = LinkedHashMap<String, MutableList<ArtLink>>()

    arts.forEach { a ->
        if (a.links.isEmpty()) return@forEach
        val selfFile = File(artworkDir, "${a.id}.json")
        val hasLegacySourceKey = runCatching {
            selfFile.isFile && selfFile.readText(Charsets.UTF_8).contains("\"source_art_id\"")
        }.getOrDefault(false)
        if (hasLegacySourceKey) {
            additionsByArt.getOrPut(a.id) { ArrayList() }.addAll(a.links)
        }
        a.links.forEach { l ->
            val target = artById[l.targetId] ?: return@forEach
            if (target.links.none { it.targetId == a.id }) {
                val revLabel = inferInverseLinkLabel(l.label, a, folders).orEmpty()
                additionsByArt.getOrPut(target.id) { ArrayList() }.add(ArtLink(a.id, revLabel))
            }
        }
    }

    var updated = 0
    additionsByArt.forEach { (artId, linksToAdd) ->
        check(ArtworkCommands.addLinks(root, artId, linksToAdd, tax)) { "补齐关联失败" }
        updated++
    }
    updated
}

/** 账单明细 CSV 导出（UTF-8 BOM + RFC 4180 转义，走原子替换落盘） */
object CsvExport {
    private val tsFmt = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")

    fun exportLedger(
        root: File,
        arts: List<Art>,
        tax: Taxonomy,
        names: VaultNames,
        folders: FolderBook,
        targetFile: File? = null,
    ): File {
        val out = targetFile ?: File(root, "稿仓账单_${LocalDateTime.now().format(tsFmt)}.csv")
        val sorted = arts.sortedByDescending { Dates.sortKey(it.receivedAt) }
        val sb = StringBuilder(sorted.size * 96 + 128)
        sb.append('\uFEFF')
        sb.appendLine("收稿日期,标题,类型,价格(元),画师,自制,平台,世界观,角色,标签,文件夹,版本数,备注")
        for (a in sorted) {
            val kindStr = when (a.kind) {
                ArtKind.Artwork -> "稿件"
                ArtKind.NonArt -> folders.byId(a.folderId)?.name?.let { "非稿件/$it" } ?: "非稿件"
            }
            val priceStr = a.priceTotal?.toString() ?: ""
            val artistStr = when {
                a.selfMade -> "自制"
                a.allArtistIds.isEmpty() -> ""
                else -> names.artistsText(a)
            }
            val worldStr = a.worldId?.let { tax.worldName(it) }.orEmpty()
            val rolesStr = a.roleIds.mapNotNull { tax.roleName(it) }.joinToString(" / ")
            val tagsStr = names.tagsOf(a.tagIds).joinToString(" / ")
            val folderStr = folders.byId(a.folderId)?.name ?: "未分类"
            val cols = listOf(
                a.receivedAt.orEmpty(),
                a.title,
                kindStr,
                priceStr,
                artistStr,
                if (a.selfMade) "是" else "否",
                a.platform,
                worldStr,
                rolesStr,
                tagsStr,
                folderStr,
                a.versions.size.toString(),
                a.note,
            )
            sb.appendLine(cols.joinToString(",") { escape(it) })
        }
        check(writeRawAtomic(out, sb.toString())) { "无法写入账单文件，请检查目录和可用空间" }
        return out
    }

    fun escape(field: String): String {
        val needQuote = field.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (!needQuote) field else "\"" + field.replace("\"", "\"\"") + "\""
    }
}

/** 画师聚合结果：一件稿只算一次（多版本、多角色都不影响计数） */
data class ArtistStat(
    val id: String,
    val name: String,
    val count: Int,
    val spend: Long,
    val pricedCount: Int,
    val latest: String?,
    val preview: List<Art>,
)

fun artistStats(arts: List<Art>, book: ArtistBook): List<ArtistStat> =
    arts.asSequence()
        .flatMap { a -> a.allArtistIds.asSequence().map { id -> id to a } }
        .groupBy({ it.first }, { it.second })
        .map { (id, list) ->
            val priced = list.mapNotNull { it.artistShareFor(id) }
            val sorted = list.sortedByDescending { Dates.sortKey(it.receivedAt) }
            ArtistStat(
                id = id,
                name = book.byId(id)?.name ?: VaultNames.MISSING,
                count = list.size,
                spend = priced.sum(),
                pricedCount = priced.size,
                latest = sorted.firstOrNull { Dates.sortKey(it.receivedAt) != Long.MIN_VALUE }?.receivedAt,
                preview = sorted.take(3),
            )
        }
        .sortedWith(
            compareByDescending<ArtistStat> { it.count }
                .thenByDescending { it.spend }
                .thenBy { it.name }
        )

data class SixMonthSpend(
    val months: List<Pair<String, Long>>,
    val undated: Int,
)

/** 快速提取合法日期串的前缀 `yyyy-MM`（零 DateTimeFormatter 分配，避免切账本 Tab 首帧主线程卡顿） */
private fun fastYearMonthOf(s: String?): Pair<Int, Int>? {
    if (Dates.sortKey(s) == Long.MIN_VALUE) return null
    val t = s!!.trim()
    val y = t.substring(0, 4).toIntOrNull() ?: return null
    val m = t.substring(5, 7).toIntOrNull() ?: return null
    return if (m in 1..12) y to m else null
}

fun recentMonthsSpend(arts: List<Art>, count: Int = 6): SixMonthSpend {
    var maxY = -1
    var maxM = -1
    var undated = 0
    for (a in arts) {
        val ym = fastYearMonthOf(a.receivedAt)
        if (ym == null) {
            undated++
        } else if (ym.first > maxY || (ym.first == maxY && ym.second > maxM)) {
            maxY = ym.first
            maxM = ym.second
        }
    }
    if (maxY < 0) {
        return SixMonthSpend(months = List(count) { "" to 0L }, undated = undated)
    }
    val endMonth = YearMonth.of(maxY, maxM)
    val keys = ((count - 1) downTo 0).map { offset ->
        val ym = endMonth.minusMonths(offset.toLong())
        "%04d-%02d".format(Locale.US, ym.year, ym.monthValue)
    }
    val keySet = keys.toHashSet()
    val byMonth = HashMap<String, Long>(count)
    for (a in arts) {
        val price = a.priceTotal ?: continue
        val ym = fastYearMonthOf(a.receivedAt) ?: continue
        val k = "%04d-%02d".format(Locale.US, ym.first, ym.second)
        if (k in keySet) {
            byMonth[k] = (byMonth[k] ?: 0L) + price
        }
    }
    return SixMonthSpend(
        months = keys.map { it to (byMonth[it] ?: 0L) },
        undated = undated,
    )
}
