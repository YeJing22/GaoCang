package com.yejing.artvault

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

/**
 * 稿件写入命令层（v2-C1）。
 *
 * **`meta/artworks` 下的稿件 JSON 只从这个 object 写。** 之前编辑、批量赋值、合并、版本管理、
 * 恢复各写各的，规则靠“每个地方都记得”维持——漏一处就是脏数据，而且没人会发现。
 *
 * 这里只有一条主干：读 → 改 → [normalize] 归一 → `commit` 原子写（补 rev / updated_at）。
 * 归一做的事都是**可自动修且不丢信息**的：
 * - 版本 id 缺失/重复 → 重新分配（排序也一并归一）
 * - 主图不是恰好一个 → 留第一个命中项，一个都没有就把第一张设为主图
 * - id 列表里的空项/重复项 → 清掉
 * - 价格为负 → 清空
 * 真正会丢信息的（没有任何版本、版本没有 blob）不在这里修，交给调用方当失败处理。
 *
 * 引用完整性：删实体 / 合并实体对稿件的批量改动也走这里（[stripRef]、[remapRef]）；
 * 把「改实体 + 清引用」包成一次操作的是 [EntityCommands]。
 * C3 会用 OperationJournal 记录 before/after，让合并这类多文件操作可崩溃恢复。
 */
object ArtworkCommands {
    /** 合并、回放、版本变更和空间回收的盘上临界区，持有时不挂起。 */
    internal val mutationLock = Any()

    fun dir(root: File): File = File(root, "meta/artworks")

    /**
     * 把稿件 JSON 移进回收站。
     *
     * 主动删除和桌面端旧式合并走此处，手机端的可撤销合并独立提交。
     * 历史只管"改内容"，两边都管会逼出「撤销恢复要挪回回收站」这种自相矛盾的实现。
     */
    private fun moveToTrash(root: File, src: File, dst: File): Boolean = synchronized(mutationLock) {
        if (OperationJournal.isBlocked(root)) return false
        val ok = moveFileSafe(src, dst)
        // 挪进回收站 = 这条稿在库里消失了，刷新时要把它从列表里摘掉
        if (ok) VaultChanges.mark(src.nameWithoutExtension)
        return ok
    }

    fun read(root: File, id: String): JSONObject? {
        val f = File(dir(root), "$id.json")
        if (!f.isFile) return null
        return runCatching { JSONObject(f.readText()) }.getOrNull()
    }

    /**
     * 归一化（原地修改并返回改了什么）。
     * 返回的说明目前只用于排查；界面上不弹——这些都是「本来就不该出现」的状态。
     */
    fun normalize(o: JSONObject, tax: Taxonomy? = null): List<String> {
        val notes = ArrayList<String>()

        // 版本：id 必填且唯一，sort 按当前顺序重排
        val arr = o.optJSONArray("versions") ?: JSONArray()
        val seen = HashSet<String>()
        var primary: JSONObject? = null
        for (i in 0 until arr.length()) {
            val v = arr.optJSONObject(i) ?: continue
            var id = v.strOrNull("id").orEmpty()
            if (id.isBlank() || id in seen) {
                id = newId()
                v.put("id", id)
                notes += "版本 ${i + 1} 的 id 缺失或重复，已重新分配"
            }
            seen += id
            v.put("sort", i)
            if (v.optBoolean("is_primary") && primary == null) primary = v
        }
        if (arr.length() > 0) {
            if (primary == null) {
                primary = arr.optJSONObject(0)
                notes += "没有主图，已把第一张设为主图"
            }
            for (i in 0 until arr.length()) {
                val v = arr.optJSONObject(i) ?: continue
                v.put("is_primary", v === primary)
            }
        }

        // 注意：**不校验「角色必须属于 world_id」**。
        // 角色是内容，world_id 是归档文件夹（相册导出只认一级子目录，必须单值）。
        // 一张跨作品联动的稿可以有 A 世界的角色、归到 B 世界的文件夹里——
        // 以前这里会把它们当脏数据删掉，等于替用户否决了合法排版。

        // id 列表：去空、去重（顺序保持）
        listOf("character_ids", "tag_ids").forEach { key ->
            val list = o.strList(key)
            val clean = list.distinct()
            if (clean.size != list.size) {
                o.put(key, JSONArray().also { a -> clean.forEach { a.put(it) } })
                notes += "$key 里有空项或重复项，已清理"
            }
        }

        // 画师与分账归一：自制或非稿件一律清画师；单画师只留 artist_id；多画师保持 artist_id == artist_ids[0] 并剔除悬空/负值分账
        if (o.optBoolean("self_made") || isNonArtRaw(o.strOrNull("kind"))) {
            o.put("artist_id", JSONObject.NULL)
            o.remove("artist_ids")
            o.remove("artist_prices")
        } else {
            val curIds = readArtistIdsFromJson(o)
            val curPrices = readArtistPricesFromJson(o)
            putArtistsToJson(o, curIds, curPrices)
        }

        // 负数不入账，0 是免费，null 才是未填。
        if (!o.isNull("price_total") && o.optLong("price_total", 0) < 0) {
            o.put("price_total", JSONObject.NULL)
            notes += "价格为负，已清空"
        }

        return notes
    }

    /**
     * 唯一的写盘点：归一 → **内容没变就什么都不做** → 补时间戳/rev → 原子写。
     *
     * 「内容没变」的判断放在补时间戳之前：`updated_at` / `rev` 每次都会变，
     * 早先无条件先补再写，于是「打开编辑、原样保存」也会 rev+1 并白记一条历史
     * （用户 2026-11-18 报的现象）。归一之后和盘上的内容比一次，只差这两个字段就不写。
     *
     * 返回 true 表示「盘上已经是这个内容」（可能是刚写的，也可能本来就没变）；
     * false 才是写失败。
     */
    fun commit(
        root: File,
        id: String,
        o: JSONObject,
        tax: Taxonomy? = null,
        bumpRev: Boolean = true,
        /** 调用方已经读过原文件时传入原文，避免 `sameIgnoringStamps` 二次读盘 */
        origText: String? = null,
        durable: Boolean = false,
    ): Boolean = synchronized(mutationLock) {
        if (OperationJournal.isBlocked(root)) return false
        normalize(o, tax)
        val file = File(dir(root), "$id.json")
        if (file.isFile && sameIgnoringStamps(file, o, origText)) return true
        if (bumpRev) {
            o.put("updated_at", Instant.now().toString())
            o.put("rev", o.optInt("rev", 1) + 1)
        }
        val ok = writeJsonAtomic(file, o, durable)
        if (ok) VaultChanges.mark(id)
        return ok
    }

    /**
     * 盘上那份和待写的这份，去掉 `updated_at` / `rev` 后是否完全相同。
     *
     * 偏保守：键顺序不同、或者一边有 `null` 一边没有这个键，都会判成「有变化」，
     * 结果只是多写一次（等于旧行为）。真正要避免的误判是「有变化却说没变」，那不可能发生。
     */
    private fun sameIgnoringStamps(file: File, next: JSONObject, origText: String? = null): Boolean = runCatching {
        val a = JSONObject(origText ?: file.readText()).apply {
            remove("updated_at")
            remove("rev")
        }
        val b = JSONObject(next.toString()).apply {
            remove("updated_at")
            remove("rev")
        }
        a.toString() == b.toString()
    }.getOrDefault(false)

    // ── 编辑 ───────────────────────────────────────────────────────────

    /**
     * 只改星标一个键。不碰任何其他字段，也不重建 versions。
     * false 时直接 remove —— 让「没标」与「老文件本来就没这个键」在盘上长得一样。
     *
     * **星标不进操作历史、也不算「上次修改」**（2026-11-24 用户要求）：
     * 调用方不要再包 `OperationJournal.run`；这里额外登记一份 starOnly，
     * 让刷新时能把「只改了星标」从「上次修改」的候选里剔掉。
     */
    suspend fun setStarred(root: File, artId: String, on: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val o = read(root, artId) ?: return@withContext false
            runCatching {
                if (on) o.put("starred", true) else o.remove("starred")
                val ok = commit(root, artId, o)
                if (ok) VaultChanges.markStarOnly(artId)
                ok
            }.getOrDefault(false)
        }

    /**
     * 只改「常用参考」一个键，与星标、作品关联完全独立。
     * false 时直接 remove；同样不进操作历史、不污染「上次修改」定位。
     */
    suspend fun setReference(root: File, artId: String, on: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val o = read(root, artId) ?: return@withContext false
            runCatching {
                if (on) o.put("reference", true) else o.remove("reference")
                val ok = commit(root, artId, o)
                if (ok) VaultChanges.markStarOnly(artId)
                ok
            }.getOrDefault(false)
        }

    /** 批量设置/取消星标：值未变化的文件不重写、不增 rev；不进操作历史。 */
    suspend fun setStarredBatch(
        root: File,
        ids: List<String>,
        on: Boolean,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Int = setFlagBatch(root, ids, "starred", on, onProgress)

    /** 批量设置/移出常用参考：值未变化的文件不重写、不增 rev；不进操作历史。 */
    suspend fun setReferenceBatch(
        root: File,
        ids: List<String>,
        on: Boolean,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Int = setFlagBatch(root, ids, "reference", on, onProgress)

    private suspend fun setFlagBatch(
        root: File,
        ids: List<String>,
        key: String,
        on: Boolean,
        onProgress: (done: Int, total: Int) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        val unique = ids.distinct()
        val total = unique.size
        if (total == 0) return@withContext 0

        fun writeOne(id: String): Boolean {
            val o = read(root, id) ?: return false
            if (o.optBoolean(key, false) == on) return true
            return runCatching {
                if (on) o.put(key, true) else o.remove(key)
                val ok = commit(root, id, o)
                if (ok) VaultChanges.markStarOnly(id)
                ok
            }.getOrDefault(false)
        }

        if (total < 8) {
            var n = 0
            unique.forEachIndexed { i, id ->
                if (writeOne(id)) n++
                onProgress(i + 1, total)
            }
            return@withContext n
        }

        val done = AtomicInteger(0)
        val okCount = AtomicInteger(0)
        val parts = minOf(4, total)
        val chunkSize = (total + parts - 1) / parts
        coroutineScope {
            unique.chunked(chunkSize).map { chunk ->
                async(Dispatchers.IO) {
                    for (id in chunk) {
                        if (writeOne(id)) okCount.incrementAndGet()
                        onProgress(done.incrementAndGet(), total)
                    }
                }
            }.awaitAll()
        }
        okCount.get()
    }

    suspend fun edit(
        root: File,
        artId: String,
        form: ImportForm,
        artists: ArtistBook,
        tags: TagBook,
        tax: Taxonomy? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val o = read(root, artId) ?: return@withContext false
        runCatching {
            o.put("title", form.title.trim())
            o.put("note", form.note.trim())
            o.put("world_id", form.worldId ?: JSONObject.NULL)
            o.put("folder_id", form.folderId ?: JSONObject.NULL)
            o.put("character_ids", JSONArray().also { a -> form.roleIds.forEach { a.put(it) } })
            o.put("tag_ids", JSONArray().also { a ->
                form.tags.map { it.trim() }.filter { it.isNotEmpty() }
                    .mapNotNull { tags.ensure(it) }.forEach { a.put(it) }
            })
            val (artistIds, artistPrices) = resolveFormArtists(form, artists)
            putArtistsToJson(o, artistIds, artistPrices)
            // 自制与「没填」必须分开存：没有这个键 = 没填，有且为 true = 自制
            if (form.selfMade) o.put("self_made", true) else o.remove("self_made")

            // 「推断」标记**完全信任表单**（EditScreen 没碰过日期时传 art.dateGuessed，碰过就传 false）。
            //
            // 以前这里还有一层「日期串没变就把旧标记 OR 回来」，本意是"没改就别丢标记"。但它让
            // **推断是对的、只想确认一下** 这种情况永远清不掉：用户点开日期、点确定，值没变，
            // 标记被 OR 回 true —— 待整理里的「待矫时」就永远消不掉（2026-11-22 用户报的）。
            // 现在「确认」由界面显式表达（`dateTouched = true`），数据层不再猜。
            // 旧键 received_inferred 必须删掉：留着会和 received_at_guessed 自相矛盾。
            o.put("received_at", form.receivedAt)
            o.put("received_at_guessed", form.dateGuessed)
            o.remove("received_inferred")
            if (form.priceTotal != null) o.put("price_total", form.priceTotal)
            else o.put("price_total", JSONObject.NULL)
            o.put("platform", form.platform.trim())
            commit(root, artId, o, tax)
        }.getOrDefault(false)
    }

    // ── 批量赋值 ───────────────────────────────────────────────────────

    private fun isNonArtRaw(rawKind: String?): Boolean =
        rawKind == ArtKind.NonArt.wire || rawKind == "derived" || rawKind == "fill"

    private fun applyPatch(o: JSONObject, patch: AssignPatch, artistIds: List<String>, tagIds: List<String>) {
        val isNonArt = isNonArtRaw(o.strOrNull("kind"))
        val isArtwork = !isNonArt

        // 非稿件拥有独立的世界观 / 角色 / 标签 / 时间 / 二级分类；不记价格、无画师与平台。
        patch.worldId?.let { w ->
            o.put("world_id", if (w.isNotBlank()) w else JSONObject.NULL)
        }
        patch.folderId?.let { f ->
            o.put("folder_id", if (f.isNotBlank()) f else JSONObject.NULL)
        }

        when (patch.roleMode) {
            FieldMode.Skip -> Unit
            FieldMode.Add -> {
                if (patch.roleIds.isNotEmpty()) {
                    val next = (o.strList("character_ids") + patch.roleIds).distinct()
                    o.put("character_ids", JSONArray().also { a -> next.forEach { a.put(it) } })
                }
            }
            FieldMode.Remove -> {
                if (patch.roleIds.isNotEmpty()) {
                    val drop = patch.roleIds.toSet()
                    val next = o.strList("character_ids").filterNot { it in drop }
                    o.put("character_ids", JSONArray().also { a -> next.forEach { a.put(it) } })
                }
            }
            FieldMode.Replace -> {
                o.put("character_ids", JSONArray().also { a -> patch.roleIds.distinct().forEach { a.put(it) } })
            }
            FieldMode.Clear -> {
                o.put("character_ids", JSONArray())
            }
        }

        when (patch.tagMode) {
            FieldMode.Skip -> Unit
            FieldMode.Add -> {
                val fresh = tagIds
                if (fresh.isNotEmpty()) {
                    val next = (o.strList("tag_ids") + fresh).distinct()
                    o.put("tag_ids", JSONArray().also { a -> next.forEach { a.put(it) } })
                    o.remove("tags")
                }
            }
            FieldMode.Remove -> {
                // 移除时只按已有标签名/别名查 id，绝不调 ensure() 建幽灵标签实体
                val dropIds = tagIds.toSet()
                if (dropIds.isNotEmpty()) {
                    val next = o.strList("tag_ids").filterNot { it in dropIds }
                    o.put("tag_ids", JSONArray().also { a -> next.forEach { a.put(it) } })
                    o.remove("tags")
                }
            }
            FieldMode.Replace -> {
                val fresh = tagIds
                o.put("tag_ids", JSONArray().also { a -> fresh.forEach { a.put(it) } })
                o.remove("tags")
            }
            FieldMode.Clear -> {
                o.put("tag_ids", JSONArray())
                o.remove("tags")
            }
        }

        if (isArtwork) {
            if (patch.artists != null || patch.artist != null) {
                val oldIds = readArtistIdsFromJson(o)
                if (oldIds != artistIds) {
                    val shares = if (oldIds.toSet() == artistIds.toSet()) readArtistPricesFromJson(o) else emptyMap()
                    putArtistsToJson(o, artistIds, shares)
                    o.remove("artist")
                }
            }
            // 自制与「没填」必须分开存：没有这个键 = 没填，有且为 true = 自制。
            // 批量赋值里点「自制」= artist_id 置空 + self_made=true（见 AssignPatch.selfMade）；
            // 赋成具体画师时要显式清掉它，否则会留下「有画师又自称自制」的矛盾状态。
            patch.selfMade?.let { sm ->
                if (sm) {
                    o.put("self_made", true)
                    putArtistsToJson(o, emptyList())
                } else {
                    o.remove("self_made")
                }
            }
            patch.platform?.let { o.put("platform", it.trim()) }
        }

        patch.receivedAt?.let {
            o.put("received_at", it)
            o.put("received_at_guessed", false)
            o.remove("received_inferred")
        }

        if (isArtwork) {
            patch.priceTotal?.takeIf { o.isNull("price_total") || o.optLong("price_total") != it }?.let {
                o.put("price_total", it)
                o.remove("artist_prices")
            }
        }
    }

    suspend fun assign(
        root: File,
        ids: List<String>,
        patch: AssignPatch,
        artists: ArtistBook,
        tags: TagBook,
        tax: Taxonomy? = null,
        /** 每写完一件报一次（含读不到的那几件）。默认空实现，老调用点不用改 */
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Int = assignReviewed(root, ids, patch, artists, tags, tax, null, {}, onProgress = onProgress)

    /** 预览后提交时校验读到的版本。onSuccess 可能从多个 IO 协程调用。 */
    suspend fun assignReviewed(
        root: File,
        ids: List<String>,
        patch: AssignPatch,
        artists: ArtistBook,
        tags: TagBook,
        tax: Taxonomy?,
        expectedRevisions: Map<String, Long>?,
        onSuccess: (String) -> Unit,
        onEntityFailure: (String) -> Unit = {},
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): Int = withContext(Dispatchers.IO) {
        if (patch.isEmpty) return@withContext 0
        // 一次解析整批引用。创建失败时原稿件一律不动，移除只查询已有 ID。
        val tagNames = patch.tags.map(String::trim).filter(String::isNotEmpty).distinct()
        val tagIds = when (patch.tagMode) {
            FieldMode.Add, FieldMode.Replace -> tagNames.map { tags.ensure(it) ?: run { onEntityFailure("标签「$it」保存失败"); return@withContext 0 } }.distinct()
            FieldMode.Remove -> tagNames.mapNotNull { tags.byName(it)?.id }.distinct()
            else -> emptyList()
        }
        val artistIds = (patch.artists ?: listOfNotNull(patch.artist)).map(String::trim)
            .filter(String::isNotEmpty).distinct().map { artists.ensure(it) ?: run { onEntityFailure("画师「$it」保存失败"); return@withContext 0 } }.distinct()

        fun writeOne(id: String): Boolean {
            val f = File(dir(root), "$id.json")
            if (!f.isFile) return false
            val ok = runCatching {
                val raw = f.readText()
                val o = JSONObject(raw)
                if (expectedRevisions != null && expectedRevisions[id] != o.optLong("rev", 1L)) {
                    VaultChanges.mark(id)
                    return@runCatching false
                }
                if (o.strOrNull("id") != id) return@runCatching false
                val before = parseArt(raw) ?: return@runCatching false
                applyPatch(o, patch, artistIds, tagIds)
                if (f.readText() != raw) {
                    VaultChanges.mark(id)
                    return@runCatching false
                }
                if (parseArt(o.toString()) == before) true else commit(root, id, o, tax, origText = raw)
            }.getOrDefault(false)
            if (ok) onSuccess(id)
            return ok
        }
        val total = ids.size
        if (total < 8) {
            var n = 0
            ids.forEachIndexed { i, id ->
                if (writeOne(id)) n++
                onProgress(i + 1, total)
            }
            return@withContext n
        }

        // 大批量分 4 路并发 IO，进度原子累加
        val done = AtomicInteger(0)
        val okCount = AtomicInteger(0)
        val parts = minOf(4, total)
        val chunkSize = (total + parts - 1) / parts
        coroutineScope {
            ids.chunked(chunkSize).map { chunk ->
                async(Dispatchers.IO) {
                    for (id in chunk) {
                        if (writeOne(id)) okCount.incrementAndGet()
                        onProgress(done.incrementAndGet(), total)
                    }
                }
            }.awaitAll()
        }
        okCount.get()
    }

    // ── 版本管理（改名 / 排序 / 主图 / 删除） ──────────────────────────

    suspend fun setVersions(
        root: File,
        artId: String,
        edits: List<VerEdit>,
        primaryIndex: Int,
        tax: Taxonomy? = null,
        expected: Art,
        allowDelete: Boolean = false,
    ): Boolean = withContext(Dispatchers.IO) {
        synchronized(mutationLock) {
            runCatching {
                if (edits.isEmpty() || expected.id != artId) return@runCatching false
                val file = File(dir(root), "$artId.json")
                val raw = file.readText()
                val current = parseArt(raw)
                if (current == null || current.id != artId || current.revision != expected.revision ||
                    current.versions != expected.versions) {
                    VaultChanges.mark(artId)
                    return@runCatching false
                }
                val o = JSONObject(raw)
                val old = o.getJSONArray("versions")
                if (old.length() != current.versions.size) return@runCatching false
                val pool = (0 until old.length()).map { old.getJSONObject(it) }.toMutableList()
                val legacy = current.versions.any { it.id.isBlank() } ||
                    current.versions.distinctBy { it.id }.size != old.length()
                // 旧库先无损补 ID。身份不唯一时禁止通过猜测来删除。
                if (legacy && edits.size != old.length()) return@runCatching false
                val ordered = edits.toMutableList()
                ordered.add(0, ordered.removeAt(primaryIndex.coerceIn(edits.indices)))
                val arr = JSONArray()
                for ((i, edit) in ordered.withIndex()) {
                    val index = pool.indexOfFirst {
                        it.strOrNull("id").orEmpty() == edit.id && it.strOrNull("blob") == edit.blob
                    }
                    if (index < 0) return@runCatching false
                    val obj = pool.removeAt(index)
                    obj.put("label", edit.label).put("is_primary", i == 0).put("sort", i)
                    arr.put(obj)
                }
                if (pool.isNotEmpty() && !allowDelete) return@runCatching false
                o.put("versions", arr)
                val pending = mutableListOf<File>()
                var committed = false
                try {
                    if (pool.isNotEmpty()) {
                        val trash = File(dir(root), ".trash/versions")
                        if (!trash.isDirectory && !trash.mkdirs()) return@runCatching false
                        recoverVersionTrash(root)
                        for (removed in pool) {
                            val vid = removed.getString("id")
                            val stage = File(trash, "$artId.$vid.pending")
                            val final = File(trash, "$artId.$vid.json")
                            if (stage.exists() || (final.exists() && !final.isFile)) return@runCatching false
                            val snapshot = JSONObject().put("type", "version").put("art_id", artId)
                                .put("art_title", o.strOrNull("title").orEmpty()).put("version", removed)
                            if (!writeJsonAtomic(stage, snapshot)) return@runCatching false
                            pending += stage
                        }
                    }
                    if (file.readText() != raw) {
                        VaultChanges.mark(artId)
                        return@runCatching false
                    }
                    committed = commit(root, artId, o, tax, origText = raw)
                    committed && pending.all { publishVersionSnapshot(it) }
                } finally {
                    if (!committed) pending.forEach { it.delete() }
                }
            }.getOrDefault(false)
        }
    }

    private fun publishVersionSnapshot(stage: File): Boolean {
        // replaceFileAtomic 失败时会清理传入的临时文件，不能把唯一的恢复记录直接交给它。
        val dst = File(stage.parentFile, "${stage.nameWithoutExtension}.json")
        if (dst.isDirectory || !writeJsonAtomic(dst, JSONObject(stage.readText()))) return false
        stage.delete()
        return true
    }

    // 进程可能在稿件提交与快照发布之间退出。仅在原版本确实离开后发布，不把暂存计入回收站。
    internal fun recoverVersionTrash(root: File) = synchronized(mutationLock) {
        val trash = File(dir(root), ".trash/versions")
        trash.listFiles { f -> f.isFile && f.extension == "pending" }?.forEach { stage ->
            runCatching {
                val snap = JSONObject(stage.readText())
                val id = snap.getString("art_id")
                val vid = snap.getJSONObject("version").getString("id")
                if (stage.name != "$id.$vid.pending") return@runCatching
                val live = read(root, id)?.getJSONArray("versions") ?: return@runCatching
                if ((0 until live.length()).any { live.getJSONObject(it).strOrNull("id") == vid }) {
                    stage.delete()
                } else publishVersionSnapshot(stage)
            }
        }
    }

    /**
     * 把 [artId] 里的若干个版本拆成一个新槽。
     *
     * - 源槽：摘掉这些版本后写回（主图若被摘走，`normalize` 会自动把第一张补为主图）
     * - 新槽：新 ULID，除价格外复制源槽；价格置 null —— 拆出来的是同一笔约稿的另一个形态，钱只记在源槽上，
     *   版本 = 被拆走的那几条（保持原顺序与原 id，不重建）
     * - 不动 blob：版本只是引用，内容寻址，两边共享同一批文件
     *
     * @return 新槽 id；参数非法（没有要拆的版本 / 全选）返回 null
     */
    suspend fun splitVersions(
        root: File,
        artId: String,
        verIds: Collection<String>,
        tax: Taxonomy? = null,
    ): String? = withContext(Dispatchers.IO) {
        if (verIds.isEmpty()) return@withContext null
        val src = read(root, artId) ?: return@withContext null
        val arr = src.optJSONArray("versions") ?: return@withContext null

        val moved = ArrayList<JSONObject>()
        val kept = ArrayList<JSONObject>()
        for (i in 0 until arr.length()) {
            val v = arr.optJSONObject(i) ?: continue
            val id = v.strOrNull("id").orEmpty()
            // 深拷贝：不能和源槽共享同一个 JSONObject 引用，否则先写源槽会污染新槽
            if (id.isNotEmpty() && id in verIds) moved += JSONObject(v.toString())
            else kept += v
        }
        // 全选 = 等于"搬空这个槽"，那是删除的语义，不是拆分
        if (moved.isEmpty() || kept.isEmpty()) return@withContext null

        val newSlotId = newId()
        val neu = JSONObject(src.toString())
        neu.put("id", newSlotId)
        val baseTitle = src.strOrNull("title").orEmpty().ifBlank { "未命名" }
        neu.put("title", "$baseTitle · 拆出")
        // 价格**不复制**：拆出来的是同一笔约稿的另一个形态，钱只记在源槽上。
        // 统计是逐槽累加 price_total 的（StatsScreen / ArtistScreen / TaxonomyScreen），
        // 复制过去等于让这一笔钱算两遍 —— 与「总价按张拆」那条口径直接冲突。
        neu.put("price_total", JSONObject.NULL)
        neu.remove("artist_prices")
        // 新槽是「现在」建的文件：不继承源槽的入仓时间，rev 也从 1 起
        val now = Instant.now().toString()
        neu.put("created_at", now)
        neu.put("updated_at", now)
        neu.put("rev", 1)
        moved.forEachIndexed { i, v -> v.put("is_primary", i == 0) }
        neu.put("versions", JSONArray().also { a -> moved.forEach { a.put(it) } })

        src.put("versions", JSONArray().also { a -> kept.forEach { a.put(it) } })

        // **先建新槽、后改源槽**。反过来的话，第二步失败 = 源槽已经少了几个版本、新槽又没建起来，
        // 而函数此时只能返回 null（不抛异常）→ journal 把这次操作当成成功，界面上只弹一句「拆分失败」。
        // 现在这个顺序：第一步失败什么都没发生（before/after 都没变，journal 自动丢弃这条记录）；
        // 第二步失败就把刚建的新槽删掉再抛，让 journal 用 before 把源槽也还原。
        if (!commit(root, newSlotId, neu, tax, bumpRev = false)) return@withContext null
        if (!commit(root, artId, src, tax)) {
            runCatching { File(dir(root), "$newSlotId.json").delete() }
            error("源稿写盘失败，已撤销这次拆分")
        }
        newSlotId
    }

    /**
     * 把源槽勾选的若干版本移入另一件已有稿件（不建新槽、不动原价格、不丢目标主图）。
     * 先写目标槽再写源槽：源槽写盘失败时抛异常，由 OperationJournal 用 before 全量回滚目标槽。
     * @return 实际移入的版本数；参数非法返回 0
     */
    suspend fun moveVersionsToArt(
        root: File,
        srcArtId: String,
        dstArtId: String,
        verIds: Collection<String>,
        tax: Taxonomy? = null,
    ): Int = withContext(Dispatchers.IO) {
        if (verIds.isEmpty() || srcArtId == dstArtId) return@withContext 0
        val src = read(root, srcArtId) ?: return@withContext 0
        val dst = read(root, dstArtId) ?: return@withContext 0
        val srcArr = src.optJSONArray("versions") ?: return@withContext 0
        val dstArr = dst.optJSONArray("versions") ?: JSONArray()

        val moved = ArrayList<JSONObject>()
        val kept = ArrayList<JSONObject>()
        for (i in 0 until srcArr.length()) {
            val v = srcArr.optJSONObject(i) ?: continue
            val id = v.strOrNull("id").orEmpty()
            if (id.isNotEmpty() && id in verIds) {
                moved += JSONObject(v.toString()).apply { put("is_primary", false) }
            } else {
                kept += v
            }
        }
        if (moved.isEmpty() || kept.isEmpty()) return@withContext 0

        val nextDst = JSONArray()
        for (i in 0 until dstArr.length()) {
            dstArr.optJSONObject(i)?.let { nextDst.put(it) }
        }
        moved.forEach { nextDst.put(it) }
        dst.put("versions", nextDst)
        src.put("versions", JSONArray().also { a -> kept.forEach { a.put(it) } })

        if (!commit(root, dstArtId, dst, tax)) return@withContext 0
        if (!commit(root, srcArtId, src, tax)) {
            error("源稿写盘失败，已撤销本次移动")
        }
        moved.size
    }

    // ── 合并 ───────────────────────────────────────────────────────────

    /** 两端共用版本、标签与画师处理。构造副本，保留合并前原文供校验与撤回。 */
    internal fun mergedArtwork(objs: Map<String, JSONObject>, ids: List<String>, primary: String): JSONObject {
        val target = JSONObject(objs.getValue(primary).toString())
        val merged = ArrayList<JSONObject>()
        (listOf(primary) + ids.filter { it != primary }).forEach { id ->
            val arr = objs.getValue(id).optJSONArray("versions") ?: JSONArray()
            for (k in 0 until arr.length()) {
                arr.optJSONObject(k)?.let { merged += JSONObject(it.toString()) }
            }
        }
        require(merged.isNotEmpty()) { "没有可合并的版本" }

        dedupeLabels(merged)

        var hasPrimary = false
        merged.forEach { v ->
            val keep = !hasPrimary && v.optBoolean("is_primary")
            v.put("is_primary", keep)
            if (keep) hasPrimary = true
        }
        if (!hasPrimary) merged.first().put("is_primary", true)

        target.put("versions", JSONArray().also { a -> merged.forEach { a.put(it) } })
        // 合并所有被并入槽的标签（主槽优先保序 + 其余槽去重并入），不再只保留主图标签
        val mergedTagIds = LinkedHashSet<String>()
        (listOf(primary) + ids.filter { it != primary }).forEach { id ->
            objs.getValue(id).strList("tag_ids").forEach { tid ->
                if (tid.isNotBlank()) mergedTagIds.add(tid)
            }
        }
        target.put("tag_ids", JSONArray().also { a -> mergedTagIds.forEach { a.put(it) } })
        // 合并所有被并入槽自身的出链到主槽（去重且剔除指向本批合并槽的自链），防止合并后丢失服设等关联
        val mergedIdSet = ids.toSet()
        val mergedLinksMap = LinkedHashMap<String, ArtLink>()
        (listOf(primary) + ids.filter { it != primary }).forEach { id ->
            readLinksFromJson(objs.getValue(id)).forEach { l ->
                if (l.targetId !in mergedIdSet && l.targetId !in mergedLinksMap) {
                    mergedLinksMap[l.targetId] = l
                }
            }
        }
        if (mergedLinksMap.isNotEmpty()) {
            writeLinksToJson(target, primary, mergedLinksMap.values.toList())
        }
        // 价格取合计，不再清空：统计是逐槽累加的，清空等于让花过的钱凭空消失。
        // 如果这次合并其实是「同一笔付款被误拆成两个槽」，合计会翻倍——在详情里改一下即可，
        // 这比清空后可恢复（清空的信息是找不回来的）。
        val orderedIds = listOf(primary) + ids.filter { it != primary }
        val mergedArtistIds = LinkedHashSet<String>()
        var anyCustomPriceOrMixedArtists = false
        var firstArtistList: List<String>? = null
        orderedIds.forEach { id ->
            val so = objs.getValue(id)
            val sArtists = readArtistIdsFromJson(so)
            if (sArtists.isNotEmpty()) {
                if (firstArtistList == null) firstArtistList = sArtists
                else if (firstArtistList != sArtists) anyCustomPriceOrMixedArtists = true
            }
            if (readArtistPricesFromJson(so).isNotEmpty()) anyCustomPriceOrMixedArtists = true
            sArtists.forEach { mergedArtistIds.add(it) }
        }
        val priceValues = ids.mapNotNull { id ->
            objs.getValue(id).let { if (it.isNull("price_total")) null else it.optLong("price_total", 0L) }
        }
        // 全都没记价格才算空；只要有值就写合计（0 元稿参与合计但不影响总数）
        target.put(
            "price_total",
            if (priceValues.isEmpty()) JSONObject.NULL else priceValues.sumOf { it.coerceAtLeast(0L) },
        )
        val mergedPrices = LinkedHashMap<String, Long>()
        if (mergedArtistIds.size >= 2 && priceValues.isNotEmpty() && anyCustomPriceOrMixedArtists) {
            orderedIds.forEach { id ->
                val parsed = runCatching { parseArt(objs.getValue(id).toString()) }.getOrNull() ?: return@forEach
                if (parsed.priceTotal == null) return@forEach
                parsed.allArtistIds.forEach { aid ->
                    val share = parsed.artistShareFor(aid) ?: return@forEach
                    mergedPrices[aid] = (mergedPrices[aid] ?: 0L) + share.coerceAtLeast(0L)
                }
            }
        }
        if (!target.optBoolean("self_made") && !isNonArtRaw(target.strOrNull("kind"))) {
            putArtistsToJson(target, mergedArtistIds.toList(), mergedPrices)
        }
        return target
    }

    /** 桌面端兼容入口，仍将旧槽放进回收站。手机端从 mergeArts 进入带历史的事务。 */
    suspend fun merge(
        root: File,
        ids: List<String>,
        primaryId: String,
        tax: Taxonomy? = null,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): MergeResult = withContext(Dispatchers.IO) {
        if (ids.size < 2) return@withContext MergeResult(false, error = "至少选两件")
        val files = ids.associateWith { File(dir(root), "$it.json") }
        if (files.values.any { !it.isFile }) return@withContext MergeResult(false, error = "有稿件找不到")

        runCatching {
            val objs = ids.associateWith { id -> JSONObject(files.getValue(id).readText()) }
            val kinds = objs.values.map { if (isNonArtRaw(it.strOrNull("kind"))) "non_art" else "artwork" }.toSet()
            if (kinds.size > 1) return@withContext MergeResult(false, error = "不能把非稿件与稿件合并")
            val primary = if (primaryId in ids) primaryId else ids.first()
            val targetBackup = objs.getValue(primary)
            val targetFile = files.getValue(primary)
            val target = mergedArtwork(objs, ids, primary)
            if (!commit(root, primary, target, tax)) {
                return@withContext MergeResult(false, error = "主槽写盘失败，其他槽都没动")
            }
            onProgress(1, ids.size)

            val trash = File(dir(root), ".trash").apply { mkdirs() }
            val others = ids.filter { it != primary }
            val done = ArrayList<Pair<File, File>>()
            var moved = 0
            var moveFailed = 0
            others.forEachIndexed { idx, id ->
                val src = File(dir(root), "$id.json")
                // 回收站里已有同名（之前删/合并过一次）就加时间戳，不覆盖上一份
                var dst = File(trash, "$id.json")
                if (dst.exists()) dst = File(trash, "$id.${System.currentTimeMillis()}.json")
                // 桌面兼容路径只保留来源快照。
                val ok = moveToTrash(root, src, dst)
                onProgress(idx + 2, ids.size)
                if (ok) {
                    done += src to dst
                    moved++
                    // 打上「来自合并」标记：回收站里既有用户删的稿、也有合并时并掉的槽
                    runCatching {
                        val o = JSONObject(dst.readText())
                        o.put("deleted_via", "merge")
                        o.put("merged_into", primary)
                        writeJsonAtomic(dst, o)
                    }
                } else moveFailed++
            }
            if (moveFailed > 0) {
                // 1) 把已经移走的按内存里的原文写回活库，再删掉回收站里的副本。
                //    不要 rename 回去：那份已经被打上 deleted_via / merged_into 标记了。
                done.forEach { (src, dst) ->
                    runCatching {
                        val restoredId = src.nameWithoutExtension
                        if (writeJsonAtomic(src, objs.getValue(restoredId))) {
                            VaultChanges.mark(restoredId)
                            dst.delete()
                        }
                    }
                }
                // 2) 还原主槽：宁可让用户重试，也不留下半合并
                if (writeJsonAtomic(targetFile, targetBackup)) {
                    VaultChanges.mark(primary)
                }
                return@withContext MergeResult(
                    false,
                    error = "有 $moveFailed 件移不进回收站，已全部还原，请重试合并",
                )
            }
            // 合并已彻底落盘且不再回滚：一次全库扫描把所有指向被并掉槽的关联改挂到主槽
            remapLinkTargets(root, others.toSet(), primary)
            MergeResult(true, target.getJSONArray("versions").length(), moved)
        }.getOrElse { MergeResult(false, error = it.message ?: "合并失败") }
    }

    /** 同名版本自动加序号：透明底 / 透明底 2 / 透明底 3。只改 label，一条都不丢 */
    private fun dedupeLabels(versions: List<JSONObject>) {
        val used = HashMap<String, Int>()
        versions.forEachIndexed { i, v ->
            val base = v.optString("label").trim().ifBlank { "版本 ${i + 1}" }
            val n = (used[base] ?: 0) + 1
            used[base] = n
            v.put("label", if (n == 1) base else "$base $n")
        }
    }

    // ── 删除 ───────────────────────────────────────────────────────────

    /**
     * 删除稿件：JSON 移进 `.trash/`，图片文件一律不动（内容寻址，可能多槽共享）。
     *
     * **刻意不清子件的 `source_art_id`**：删稿进回收站、可恢复；清掉后从回收站恢复原稿，
     * 制品与原稿的关联就永远找不回来了（画师/标签/世界观删除不可恢复，那才必须立刻清）。
     * 原稿在回收站期间由详情页「原稿已删除」与 Doctor「原稿缺失」兜住。
     */
    suspend fun delete(
        root: File,
        ids: List<String>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): DeleteResult = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext DeleteResult(false, error = "没有选中任何稿件")
        val live = dir(root)
        val trash = File(live, ".trash").apply { mkdirs() }
        val total = ids.size
        if (total < 8) {
            var moved = 0
            var fail = 0
            ids.forEachIndexed { i, id ->
                val src = File(live, "$id.json")
                if (!src.isFile) {
                    fail++
                    onProgress(i + 1, total)
                    return@forEachIndexed
                }
                var dst = File(trash, "$id.json")
                if (dst.exists()) dst = File(trash, "$id.${System.currentTimeMillis()}.json")
                val ok = moveToTrash(root, src, dst)
                if (ok) moved++ else fail++
                onProgress(i + 1, total)
            }
            return@withContext DeleteResult(
                ok = fail == 0,
                moved = moved,
                error = if (fail == 0) null else "有 $fail 件没删掉",
            )
        }

        val moved = AtomicInteger(0)
        val fail = AtomicInteger(0)
        val done = AtomicInteger(0)
        val parts = minOf(4, total)
        val chunkSize = (total + parts - 1) / parts
        coroutineScope {
            ids.chunked(chunkSize).map { chunk ->
                async(Dispatchers.IO) {
                    for (id in chunk) {
                        val src = File(live, "$id.json")
                        if (!src.isFile) {
                            fail.incrementAndGet()
                        } else {
                            var dst = File(trash, "$id.json")
                            if (dst.exists()) dst = File(trash, "$id.${System.nanoTime()}.json")
                            if (moveToTrash(root, src, dst)) moved.incrementAndGet() else fail.incrementAndGet()
                        }
                        onProgress(done.incrementAndGet(), total)
                    }
                }
            }.awaitAll()
        }
        val f = fail.get()
        DeleteResult(
            ok = f == 0,
            moved = moved.get(),
            error = if (f == 0) null else "有 $f 件没删掉",
        )
    }

    // ── 双向关联（单边出链）与类型转换 ────────────────────────────────────

    internal fun readLinksFromJson(o: JSONObject): List<ArtLink> = buildList {
        val seen = HashSet<String>()
        val arr = o.optJSONArray("links")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val lo = arr.optJSONObject(i) ?: continue
                val tid = lo.strOrNull("target_id") ?: continue
                if (seen.add(tid)) add(ArtLink(tid, lo.strOrNull("label").orEmpty()))
            }
        }
        val legacy = o.strOrNull("source_art_id")
        if (legacy != null && seen.add(legacy)) {
            add(ArtLink(legacy, "原图"))
        }
    }

    private fun writeLinksToJson(o: JSONObject, selfId: String, links: List<ArtLink>) {
        val seen = HashSet<String>()
        val arr = JSONArray()
        links.forEach { l ->
            val tid = l.targetId.trim()
            if (tid.isNotEmpty() && tid != selfId && seen.add(tid)) {
                arr.put(JSONObject().put("target_id", tid).apply {
                    val lbl = l.label.trim()
                    if (lbl.isNotEmpty()) put("label", lbl)
                })
            }
        }
        if (arr.length() > 0) o.put("links", arr) else o.remove("links")
        o.remove("source_art_id")
    }

    /** 替换单条稿件/非稿件的全部出链（自动去重、防自引用并清理旧 source_art_id 键）。 */
    suspend fun setLinks(
        root: File,
        artId: String,
        links: List<ArtLink>,
        tax: Taxonomy? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val o = read(root, artId) ?: return@withContext false
        runCatching {
            writeLinksToJson(o, artId, links)
            commit(root, artId, o, tax)
        }.getOrDefault(false)
    }

    /** 给单条稿件/非稿件追加或更新关联出链（同一 targetId 会更新其关系标签）。 */
    suspend fun addLinks(
        root: File,
        artId: String,
        additions: List<ArtLink>,
        tax: Taxonomy? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        if (additions.isEmpty()) return@withContext true
        val o = read(root, artId) ?: return@withContext false
        runCatching {
            val cur = readLinksFromJson(o).associateBy { it.targetId }.toMutableMap()
            additions.forEach { l ->
                val tid = l.targetId.trim()
                if (tid.isNotEmpty() && tid != artId) {
                    cur[tid] = ArtLink(tid, l.label.trim())
                }
            }
            writeLinksToJson(o, artId, cur.values.toList())
            commit(root, artId, o, tax)
        }.getOrDefault(false)
    }

    /** 批量给多件稿件/非稿件挂上同一批出链（例如选中 10 张正稿一键关联到同一张设定图）。 */
    suspend fun batchAddLinks(
        root: File,
        artIds: List<String>,
        additions: List<ArtLink>,
        tax: Taxonomy? = null,
    ): Int = withContext(Dispatchers.IO) {
        if (artIds.isEmpty() || additions.isEmpty()) return@withContext 0
        var ok = 0
        artIds.distinct().forEach { id ->
            val filtered = additions.filter { it.targetId != id }
            if (filtered.isNotEmpty() && addLinks(root, id, filtered, tax)) ok++
        }
        ok
    }

    /** 解除单条出链。 */
    suspend fun removeLink(
        root: File,
        artId: String,
        targetId: String,
        tax: Taxonomy? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val o = read(root, artId) ?: return@withContext false
        runCatching {
            val cur = readLinksFromJson(o)
            val next = cur.filterNot { it.targetId == targetId }
            if (next.size == cur.size) return@withContext false
            writeLinksToJson(o, artId, next)
            commit(root, artId, o, tax)
        }.getOrDefault(false)
    }

    /**
     * 强制双向建立或更新关联：
     * - 对每个 `srcId` 写入指向所有 `dstIds` 的出链，标签为 [labelForDst]（即右图在左图眼里的身份）；
     * - 对每个 `dstId` 写入指向所有 `srcIds` 的出链，标签为 [labelForSrc]（即左图在右图眼里的身份）。
     * 返回实际写盘更新的文件数。
     */
    suspend fun linkBidirectional(
        root: File,
        srcIds: List<String>,
        dstIds: List<String>,
        labelForDst: String,
        labelForSrc: String,
        tax: Taxonomy? = null,
    ): Int = withContext(Dispatchers.IO) {
        val cleanSrc = srcIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val cleanDst = dstIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanSrc.isEmpty() || cleanDst.isEmpty()) return@withContext 0
        val dstLinks = cleanDst.map { ArtLink(it, labelForDst.trim()) }
        val srcLinks = cleanSrc.map { ArtLink(it, labelForSrc.trim()) }
        var changed = 0
        changed += batchAddLinks(root, cleanSrc, dstLinks, tax)
        changed += batchAddLinks(root, cleanDst, srcLinks, tax)
        changed
    }

    /** 双向解除一对条目之间的正反向关联（两边任一存在即清除）。 */
    suspend fun unlinkBidirectional(
        root: File,
        artAId: String,
        artBId: String,
        tax: Taxonomy? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val a = removeLink(root, artAId, artBId, tax)
        val b = removeLink(root, artBId, artAId, tax)
        a || b
    }

    /** 清空某条目与全库其他条目的所有双向关联（同时清除自身的 `links` 与其他条目指向它的反链）。 */
    suspend fun clearAllLinksBidirectional(
        root: File,
        artId: String,
        tax: Taxonomy? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        if (artId.isBlank()) return@withContext false
        var anyChanged = setLinks(root, artId, emptyList(), tax)
        val live = dir(root)
        val files = live.listFiles { f -> f.isFile && f.extension == "json" } ?: return@withContext anyChanged
        files.forEach { f ->
            val selfId = f.nameWithoutExtension
            if (selfId == artId) return@forEach
            runCatching {
                val raw = f.readText()
                if (!raw.contains(artId)) return@runCatching
                if (removeLink(root, selfId, artId, tax)) anyChanged = true
            }
        }
        anyChanged
    }

    /** 把普通稿件转为非稿件（归入指定非稿件二级分类，保留世界观/角色/标签/备注/时间/关联，清画师与价格）。 */
    suspend fun convertToNonArt(
        root: File,
        artId: String,
        nonArtFolderId: String,
        tax: Taxonomy? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        if (nonArtFolderId.isBlank()) return@withContext false
        val o = read(root, artId) ?: return@withContext false
        runCatching {
            o.put("kind", ArtKind.NonArt.wire)
            o.put("folder_id", nonArtFolderId)
            o.put("price_total", JSONObject.NULL)
            putArtistsToJson(o, emptyList())
            o.remove("self_made")
            o.remove("platform")
            commit(root, artId, o, tax)
        }.getOrDefault(false)
    }

    /** 把非稿件转回普通稿件（移出非稿件分类，保留世界观/角色/标签/备注/时间/关联）。 */
    suspend fun convertToArtwork(
        root: File,
        artId: String,
        artworkFolderId: String? = null,
        tax: Taxonomy? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val o = read(root, artId) ?: return@withContext false
        runCatching {
            o.remove("kind")
            o.put("folder_id", artworkFolderId ?: JSONObject.NULL)
            commit(root, artId, o, tax)
        }.getOrDefault(false)
    }

    /** 合并稿件后，把全库 `links[].target_id` 与旧 `source_art_id` 中指向 [fromIds] 的引用统一改指向 [toId]。 */
    suspend fun remapLinkTargets(root: File, fromIds: Set<String>, toId: String): Int =
        withContext(Dispatchers.IO) {
            val targets = fromIds.filter { it.isNotBlank() && it != toId }.toSet()
            if (targets.isEmpty() || toId.isBlank()) return@withContext 0
            val live = dir(root)
            val files = live.listFiles { f -> f.isFile && f.extension == "json" } ?: return@withContext 0
            var n = 0
            files.forEach { f ->
                runCatching {
                    val raw = f.readText()
                    if (!raw.contains("\"links\"") && !raw.contains("\"source_art_id\"")) return@runCatching
                    val o = JSONObject(raw)
                    val selfId = o.strOrNull("id") ?: f.nameWithoutExtension
                    val cur = readLinksFromJson(o)
                    var changed = false
                    val next = cur.mapNotNull { l ->
                        val mapped = if (l.targetId in targets) {
                            changed = true
                            toId
                        } else l.targetId
                        if (mapped == selfId) {
                            changed = true
                            null
                        } else l.copy(targetId = mapped)
                    }
                    if (changed) {
                        writeLinksToJson(o, selfId, next)
                        if (commit(root, selfId, o, origText = raw)) n++
                    }
                }
            }
            n
        }

    internal fun readArtistIdsFromJson(o: JSONObject): List<String> {
        if (o.optBoolean("self_made")) return emptyList()
        val single = o.strOrNull("artist_id")
        if (o.has("artist_id") && o.isNull("artist_id")) return emptyList()
        val arr = o.strList("artist_ids").distinct()
        return when {
            arr.isNotEmpty() -> if (single != null && single !in arr) listOf(single) + arr else arr
            single != null -> listOf(single)
            else -> emptyList()
        }
    }

    internal fun readArtistPricesFromJson(o: JSONObject): MutableMap<String, Long> {
        val out = LinkedHashMap<String, Long>()
        val po = o.optJSONObject("artist_prices") ?: return out
        val keys = po.keys()
        while (keys.hasNext()) {
            val k = keys.next()?.trim().orEmpty()
            if (k.isNotEmpty() && !po.isNull(k)) {
                val v = po.optLong(k, -1L)
                if (v >= 0L) out[k] = v
            }
        }
        return out
    }

    /** 删画师实体时：同步清理 `artist_id` / `artist_ids` / `artist_prices`，合作稿自动递补剩余画师 */
    suspend fun stripArtistRef(root: File, id: String): Int = withContext(Dispatchers.IO) {
        if (id.isBlank()) return@withContext 0
        val live = dir(root)
        val files = live.listFiles { f -> f.isFile && f.extension == "json" } ?: return@withContext 0
        var n = 0
        files.forEach { f ->
            runCatching {
                val raw = f.readText()
                if (!raw.contains(id)) return@runCatching
                val o = JSONObject(raw)
                val curIds = readArtistIdsFromJson(o)
                if (id !in curIds) return@runCatching
                val nextIds = curIds.filter { it != id }
                val curPrices = readArtistPricesFromJson(o)
                curPrices.remove(id)
                putArtistsToJson(o, nextIds, curPrices)
                if (commit(root, o.strOrNull("id") ?: f.nameWithoutExtension, o, origText = raw)) n++
            }
        }
        n
    }

    /** 合并画师实体时：同步替换 `artist_id` / `artist_ids`（去重）并累加 `artist_prices` 中的分账份额 */
    suspend fun remapArtistRef(root: File, fromId: String, toId: String): Int = withContext(Dispatchers.IO) {
        if (fromId.isBlank() || toId.isBlank() || fromId == toId) return@withContext 0
        val live = dir(root)
        val files = live.listFiles { f -> f.isFile && f.extension == "json" } ?: return@withContext 0
        var n = 0
        files.forEach { f ->
            runCatching {
                val raw = f.readText()
                if (!raw.contains(fromId)) return@runCatching
                val o = JSONObject(raw)
                val curIds = readArtistIdsFromJson(o)
                if (fromId !in curIds) return@runCatching
                val nextIds = curIds.map { if (it == fromId) toId else it }.distinct()
                val curPrices = readArtistPricesFromJson(o)
                if (curPrices.isNotEmpty()) {
                    if (nextIds.size <= 1) {
                        curPrices.clear()
                    } else if (curPrices.containsKey(fromId)) {
                        val fromShare = curPrices.remove(fromId) ?: 0L
                        curPrices[toId] = (curPrices[toId] ?: 0L) + fromShare
                    }
                }
                putArtistsToJson(o, nextIds, curPrices)
                if (commit(root, o.strOrNull("id") ?: f.nameWithoutExtension, o, origText = raw)) n++
            }
        }
        n
    }

    // ── 引用完整性（C2）──────────────────────────────────────────

    /** 单值引用字段：删实体时置 null，合并时直接替换。其余 ref 都是数组 */
    private val SINGLE_REF_KEYS = setOf("world_id", "artist_id", "folder_id", "source_art_id")

    /**
     * 摘掉稿件上指向 [id] 的所有引用（**删实体时用**）。
     *
     * 为什么扫全库而不是用调用方内存里的 arts：那份快照可能是修改前的，而悬空引用是
     * 「删完就看不见」的东西——界面上只是少显示一个标签，谁都发现不了。宁可多读几百个
     * 几 KB 的 JSON。只有真正命中的文件才会重写（rev +1）。
     *
     * [key] 必须跟 schema 走：world_id / folder_id / artist_id 是单值，
     * character_ids / tag_ids 是数组。传错（比如当年的 world_ids）会一个都清不掉。
     */
    suspend fun stripRef(root: File, key: String, id: String): Int =
        if (id.isBlank()) 0 else stripRefs(root, key, setOf(id))

    /**
     * 批量版：一次扫库摘掉一批 id。
     *
     * 删十个角色调十次 [stripRef] 会把全库 JSON 读十遍——两千件时是两万次读盘。
     * 这里只扫一遍，命中的文件逐个重写。
     */
    suspend fun stripRefs(root: File, key: String, ids: Set<String>): Int =
        withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext 0
        val live = dir(root)
        val files = live.listFiles { f -> f.isFile && f.extension == "json" } ?: return@withContext 0
        var n = 0
        files.forEach { f ->
            runCatching {
                val raw = f.readText()
                // 快速预筛：全文不含目标 key 或任何目标 id 时跳过 JSON 解析
                if (!raw.contains(key)) return@runCatching
                val o = JSONObject(raw)
                var changed = false
                if (key in SINGLE_REF_KEYS) {
                    if (o.strOrNull(key) in ids) {
                        o.put(key, JSONObject.NULL)
                        changed = true
                    }
                } else {
                    val arr = o.optJSONArray(key) ?: return@runCatching
                    val next = (0 until arr.length())
                        .mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
                        .filter { it !in ids }
                    if (next.size != arr.length()) {
                        o.put(key, JSONArray().also { a -> next.forEach { a.put(it) } })
                        changed = true
                    }
                }
                if (changed && commit(root, o.strOrNull("id") ?: f.nameWithoutExtension, o, origText = raw)) n++
            }
        }
        n
    }

    /**
     * 把引用 [fromId] 改指向 [toId]（**合并两个实体时用**）。
     *
     * 数组字段会去重：合并标签后「A B」和「B」两件稿都应该只剩一个「B」。
     * 调用方负责删掉 [fromId] 那个实体本身（见 [EntityCommands]）。
     */
    suspend fun remapRef(root: File, key: String, fromId: String, toId: String): Int =
        if (fromId.isBlank() || toId.isBlank() || fromId == toId) 0
        else remapRefs(root, key, setOf(fromId), toId)

    /** 批量版：一次扫库将集合 [fromIds] 内的引用全部改指向 [toId]（合并多件稿件时避免扫库 N 遍） */
    suspend fun remapRefs(root: File, key: String, fromIds: Set<String>, toId: String): Int =
        withContext(Dispatchers.IO) {
            val targets = fromIds.filter { it.isNotBlank() && it != toId }.toSet()
            if (targets.isEmpty() || toId.isBlank()) return@withContext 0
            val live = dir(root)
            val files = live.listFiles { f -> f.isFile && f.extension == "json" } ?: return@withContext 0
            var n = 0
            files.forEach { f ->
                runCatching {
                    val raw = f.readText()
                    // 绝大多数稿件不含 source_art_id，快速预筛跳过 JSON 解析，合并速度提升数十倍
                    if (!raw.contains(key)) return@runCatching
                    val o = JSONObject(raw)
                    var changed = false
                    if (key in SINGLE_REF_KEYS) {
                        val selfId = o.strOrNull("id") ?: f.nameWithoutExtension
                        // 自引用防护：合并原稿与它自己的制品时，不能把主槽改成自己指自己
                        if (selfId != toId && o.strOrNull(key) in targets) {
                            o.put(key, toId)
                            changed = true
                        }
                    } else {
                        val arr = o.optJSONArray(key) ?: return@runCatching
                        val cur = (0 until arr.length())
                            .mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
                        val next = cur.map { if (it in targets) toId else it }.distinct()
                        if (next != cur) {
                            o.put(key, JSONArray().also { a -> next.forEach { a.put(it) } })
                            changed = true
                        }
                    }
                    if (changed && commit(root, o.strOrNull("id") ?: f.nameWithoutExtension, o, origText = raw)) n++
                }
            }
            n
        }
}
