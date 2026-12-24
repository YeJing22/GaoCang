package com.yejing.artvault

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 预览与执行只对比会实际改动的记录。无关稿件变化不会扩大已批准的范围。 */
@ConsistentCopyVisibility
data class ReferenceRepairPlan internal constructor(
    internal val rootPath: String,
    internal val edits: List<FileChange>,
    internal val tagSource: String?,
    internal val removedGroupRoles: Set<String>,
    val details: List<String>,
) {
    val summary: String get() = details.joinToString("\n")
    val count: Int get() = details.size
}

/** 面向写入的目录，不使用内存中可能过时的名字表。 */
internal class ReferenceSources(private val root: File) {
    private val tax = Taxonomy(File(root, "meta/taxonomy.json")).load()
    private val folders = FolderBook.load(root)
    private val artists = ArtistBook.load(root)
    val tags = TagBook.load(root)
    private val worlds = tax.worlds.mapTo(hashSetOf()) { it.id }
    private val roles = tax.roles.mapTo(hashSetOf()) { it.id }
    private val artistIds = artists.all.mapTo(hashSetOf()) { it.id }
    private val tagIds = tags.all.mapTo(hashSetOf()) { it.id }
    private val folderIds = folders.all.mapTo(hashSetOf()) { it.id }
    private val artistDir = File(root, "meta/artists")
    private val linkTargets by lazy {
        val ids = verifiedArtworks(root).mapTo(hashSetOf()) { it.id }
        visitTrashRecords(root, slot = { ids.add(it.id) }, version = { _, _ -> })
        ids
    }

    init {
        check(!OperationJournal.isBlocked(root)) { "上次操作尚未恢复" }
        check(syncConflicts(root).isEmpty()) { "请先核对同步冲突文件" }
        for (doc in listOfNotNull(tax.document, folders.document, tags.document)) {
            check(doc.valid) { "${doc.file.name} 无法核验，已停止清理" }
        }
        val files = artistDir.jsonRecords(optional = true)
        check(files.size == artists.documents.size && files.all { artists.documents[it.nameWithoutExtension]?.current() == true }) {
            "画师档案不完整，已停止清理"
        }
    }

    val missingGroupRoles: Set<String> get() {
        val missing = tags.groups.flatMap { it.roleIds }.toSet() - roles
        check(missing.isEmpty() || tax.document?.text != null) { "缺少角色表，无法核对标签分组" }
        return missing
    }

    /** 只改副本。缺失整张来源表时无法区分未同步与已删除，禁止按空表清除。 */
    fun clean(row: JSONObject): List<String> = buildList {
        fun single(key: String, valid: Set<String>, exists: Boolean, label: String) {
            val value = row.strOrNull(key) ?: return
            if (value !in valid) {
                check(exists) { "缺少$label 档案，已停止清理" }
                row.put(key, JSONObject.NULL)
                add(label)
            }
        }
        fun multiple(key: String, valid: Set<String>, exists: Boolean, label: String) {
            row.validateStrings(key)
            val old = row.strList(key)
            val kept = old.filter { it in valid }
            if (old.size != kept.size) {
                check(exists) { "缺少$label 档案，已停止清理" }
                row.put(key, JSONArray().also { a -> kept.forEach { a.put(it) } })
                add("$label ×${old.size - kept.size}")
            }
        }
        single("world_id", worlds, tax.document?.text != null, "世界观")
        single("folder_id", folderIds, folders.document?.text != null, "文件夹")
        multiple("character_ids", roles, tax.document?.text != null, "角色")
        multiple("tag_ids", tagIds, tags.document?.text != null, "标签")
        row.validateStrings("artist_ids")
        val old = ArtworkCommands.readArtistIdsFromJson(row)
        val artists = old.filter { it in artistIds }
        if (old.size != artists.size) {
            check(artistDir.isDirectory) { "缺少画师目录，已停止清理" }
            putArtistsToJson(row, artists, ArtworkCommands.readArtistPricesFromJson(row).filterKeys { it in artists })
            add("画师 ×${old.size - artists.size}")
        }
        if (!row.isNull("links")) {
            val links = row.getJSONArray("links")
            val kept = JSONArray()
            for (i in 0 until links.length()) {
                val edge = links.getJSONObject(i)
                val target = checkNotNull(edge.strOrNull("target_id")).checkedId()
                if (target in linkTargets) kept.put(edge)
            }
            if (kept.length() != links.length()) {
                if (kept.length() == 0) row.remove("links") else row.put("links", kept)
                add("关联 ×${links.length() - kept.length()}")
            }
        }
        row.strOrNull("source_art_id")?.let { id ->
            if (id.checkedId() !in linkTargets) {
                row.remove("source_art_id")
                add("原稿关联")
            }
        }
    }

    fun plan(): ReferenceRepairPlan {
        val details = mutableListOf<String>()
        val changes = mutableListOf<FileChange>()
        val dead = missingGroupRoles
        for (group in tags.groups) {
            val count = group.roleIds.count { it in dead }
            if (count != 0) details += "标签分组「${group.name}」 · 适用角色 ×$count"
        }
        for (f in ArtworkCommands.dir(root).jsonRecords().sortedBy { it.name }) {
            val raw = f.readText()
            val art = checkedArt(raw, f.nameWithoutExtension)
            val row = JSONObject(raw)
            val fields = clean(row)
            if (fields.isNotEmpty()) {
                details += "「${art.title.ifBlank { "未命名" }}」 · ${art.id.takeLast(6)} · ${fields.joinToString("、")}"
                changes += FileChange("meta/artworks/${f.name}", raw, row.toString())
            }
        }
        return ReferenceRepairPlan(root.absolutePath, changes, tags.document?.text.takeIf { dead.isNotEmpty() }, dead, details)
    }
}

suspend fun applyReferenceRepair(root: File, approved: ReferenceRepairPlan): Int = withContext(Dispatchers.IO) {
    OperationJournal.run(root, "repair", "清理已核对的悬空引用") {
        val fresh = ReferenceSources(root)
        check(approved == fresh.plan()) { "体检后资料已变化，请重新核对" }
        if (approved.removedGroupRoles.isNotEmpty()) {
            check(fresh.tags.stripRoleRefs(approved.removedGroupRoles)) { "标签分组保存失败" }
        }
        for (change in approved.edits) {
            val id = File(change.path).nameWithoutExtension
            check(ArtworkCommands.commit(root, id, JSONObject(checkNotNull(change.after)), origText = change.before)) {
                "稿件已变化，清理已停止"
            }
        }
        approved.count
    }
}
