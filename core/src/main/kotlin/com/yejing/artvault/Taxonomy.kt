package com.yejing.artvault

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom

data class World(val id: String, val name: String)
data class Role(
    val id: String,
    val name: String,
    val worldId: String?,
    /** 头像相对 meta/ 的路径，例 avatars/<roleId>.webp；一个角色固定一个文件名 */
    val avatar: String? = null,
    /** 宠物（宝可梦之类）：照常算件数，但不计入人均分摊的分母 */
    val pet: Boolean = false,
)

enum class RelationKind(val key: String) {
    Identity("identity"), Thought("thought"),
}

/**
 * 角色关系边（落在 `meta/taxonomy.json` 顶层 `relations` 数组，天然支持跨世界观角色互链）。
 * - `directed = false`：对称无向关系（如 CP / 亲友 / 搭档 / 亲属 / 敌对）
 * - `directed = true` ：有向关系（如 师徒 / 主仆 / 上司 / 暗恋，方向 fromId → toId）
 * - `kind`：旧记录未区分称谓和想法，保留原文，等用户主动归类。想法必须有明确的发起人。
 * - `lineStyle`：连线样式 `"solid"`（实线，默认）/ `"dashed"`（虚线）/ `"double"`（双线）
 */
data class RoleRelation(
    val id: String,
    val fromId: String,
    val toId: String,
    val label: String,
    val directed: Boolean = false,
    val note: String = "",
    val lineStyle: String = "solid",
    val kind: RelationKind? = null,
) {
    val category: RelationKind get() = kind ?: RelationKind.Identity

    fun sameStatement(other: RoleRelation): Boolean =
        directed == other.directed && category == other.category && label == other.label &&
            ((fromId == other.fromId && toId == other.toId) ||
                (!directed && fromId == other.toId && toId == other.fromId))

    internal fun json(row: JSONObject = JSONObject()): JSONObject = row.apply {
        put("id", this@RoleRelation.id)
        put("from_id", fromId)
        put("to_id", toId)
        put("label", label)
        if (directed) put("directed", true) else remove("directed")
        if (note.isNotBlank()) put("note", note) else remove("note")
        if (lineStyle != "solid") put("line_style", lineStyle) else remove("line_style")
        if (kind != null) put("kind", kind.key)
    }
}

/** 角色关系内置快捷标签 */
val DEFAULT_ROLE_RELATION_LABELS = listOf("CP", "亲友", "搭档", "亲属", "师徒", "主仆", "敌对")

private const val ULID_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
private val idRandom = SecureRandom()

/** 新记录使用 ULID，旧短 ID 继续作为不透明标识读取，无需改名。 */
fun newId(): String {
    var time = System.currentTimeMillis()
    val chars = CharArray(26)
    for (i in 9 downTo 0) {
        chars[i] = ULID_ALPHABET[(time and 31).toInt()]
        time = time ushr 5
    }
    for (i in 10..25) chars[i] = ULID_ALPHABET[idRandom.nextInt(32)]
    return chars.concatToString()
}

/**
 * 世界观 / 角色。落在 <root>/meta/taxonomy.json 一个文件里。
 */
class Taxonomy(private val file: File?) {
    var worlds: List<World> = emptyList()
        private set
    var roles: List<Role> = emptyList()
        private set
    var relations: List<RoleRelation> = emptyList()
        private set
    internal var document = file?.let(MetaDocument::missing)
        private set
    private val loadedText get() = document?.text
    private var missingRelationIds = emptyMap<Int, String>()

    fun load(): Taxonomy {
        val f = file ?: return this
        val doc = MetaDocument.open(f)
        document = doc
        if (doc.text == null) return this
        runCatching {
            val o = doc.json()
            worlds = o.optJSONArray("worlds").objects().mapNotNull {
                World(it.optString("id"), it.optString("name"))
                    .takeIf { w -> w.id.isNotBlank() && w.name.isNotBlank() }
            }
            roles = o.optJSONArray("characters").objects().mapNotNull {
                Role(
                    it.optString("id"),
                    it.optString("name"),
                    it.strOrNull("world_id"),
                    it.strOrNull("avatar"),
                    it.optBoolean("pet", false),
                ).takeIf { r -> r.id.isNotBlank() && r.name.isNotBlank() }
            }
            val missing = mutableMapOf<Int, String>()
            val rows = o.optJSONArray("relations") ?: JSONArray()
            relations = (0 until rows.length()).mapNotNull { index ->
                val row = rows.optJSONObject(index) ?: return@mapNotNull null
                val fromId = row.strOrNull("from_id") ?: return@mapNotNull null
                val toId = row.strOrNull("to_id") ?: return@mapNotNull null
                val label = row.strOrNull("label") ?: return@mapNotNull null
                if (fromId == toId) return@mapNotNull null
                val directed = row.optBoolean("directed", false)
                val kind = row.strOrNull("kind")
                RoleRelation(
                    id = row.strOrNull("id") ?: newId().also { missing[index] = it },
                    fromId = fromId,
                    toId = toId,
                    label = label,
                    directed = directed,
                    note = row.strOrNull("note").orEmpty(),
                    lineStyle = row.strOrNull("line_style")
                        ?.takeIf { s -> s == "solid" || s == "dashed" || s == "double" }
                        ?: "solid",
                    kind = RelationKind.entries.find { it.key == kind && (directed || it != RelationKind.Thought) },
                )
            }
            missingRelationIds = missing
            rememberContent()
        }
        return this
    }

    private var savedWorlds = worlds
    private var savedRoles = roles
    private var savedRelations = relations
    private fun rememberContent() {
        savedWorlds = worlds
        savedRoles = roles
        savedRelations = relations
    }

    private fun refreshOnRollback() {
        OperationJournal.onRollback(this) {
            val fresh = Taxonomy(file).load()
            worlds = fresh.worlds
            roles = fresh.roles
            relations = fresh.relations
            document = fresh.document
            missingRelationIds = fresh.missingRelationIds
            rememberContent()
        }
    }

    /** 原表仅修改已知字段；旧版或未来版本添加的字段和无法识别的关系原样保留。 */
    private fun persist(): Boolean {
        val doc = document
        val ok = doc != null && doc.valid && runCatching {
            val body = doc.json().put("version", 1)
            val worldRows = body.rowsById("worlds")
            val roleRows = body.rowsById("characters")
            body.put("worlds", JSONArray().also { a ->
                worlds.forEach { w ->
                    a.put((worldRows[w.id] ?: JSONObject()).put("id", w.id).put("name", w.name))
                }
            })
            body.put("characters", JSONArray().also { a ->
                roles.forEach { r ->
                    val row = (roleRows[r.id] ?: JSONObject()).put("id", r.id).put("name", r.name)
                        .put("world_id", r.worldId ?: "")
                    if (!r.avatar.isNullOrBlank()) row.put("avatar", r.avatar) else row.remove("avatar")
                    if (r.pet) row.put("pet", true) else row.remove("pet")
                    a.put(row)
                }
            })
            val rows = body.optJSONArray("relations")
            if (rows != null) {
                missingRelationIds.forEach { (i, id) -> rows.getJSONObject(i).put("id", id) }
                val removed = savedRelations.map { it.id }.toSet() - relations.map { it.id }.toSet()
                for (i in rows.length() - 1 downTo 0) {
                    if (rows.optJSONObject(i)?.strOrNull("id") in removed) rows.remove(i)
                }
                if (rows.length() == 0) body.remove("relations")
            }
            doc.write(body)
        }.getOrDefault(false)
        if (ok) {
            refreshOnRollback()
            missingRelationIds = emptyMap()
            rememberContent()
        } else {
            worlds = savedWorlds
            roles = savedRoles
            relations = savedRelations
            VaultLog.w("GaoCangTax", "未能写入分类表，已保留原文件")
        }
        return ok
    }

    fun addWorld(name: String): World {
        val w = World(newId(), name.trim())
        if (w.name.isEmpty()) return w
        worlds = worlds + w
        check(persist()) { "世界观未能保存，请刷新稿库后重试" }
        return w
    }

    fun addRole(name: String, worldId: String?): Role {
        val r = Role(newId(), name.trim(), worldId)
        if (r.name.isEmpty()) return r
        roles = roles + r
        check(persist()) { "角色未能保存，请刷新稿库后重试" }
        return r
    }

    fun renameWorld(id: String, name: String): Boolean {
        if (name.isBlank() || worlds.none { it.id == id }) return false
        worlds = worlds.map { if (it.id == id) it.copy(name = name.trim()) else it }
        return persist()
    }

    fun renameRole(id: String, name: String): Boolean {
        if (name.isBlank() || roles.none { it.id == id }) return false
        roles = roles.map { if (it.id == id) it.copy(name = name.trim()) else it }
        return persist()
    }

    fun setPet(id: String, pet: Boolean): Boolean {
        val prev = roles
        if (prev.none { it.id == id }) return false
        roles = prev.map { if (it.id == id) it.copy(pet = pet) else it }
        if (!persist()) {
            roles = prev
            return false
        }
        return true
    }

    /** 把角色移到另一个世界观；worldId 为 null 表示移出世界观 */
    fun moveRole(id: String, worldId: String?): Boolean {
        if (roles.none { it.id == id } || (worldId != null && worlds.none { it.id == worldId })) return false
        roles = roles.map { if (it.id == id) it.copy(worldId = worldId) else it }
        return persist()
    }

    /** 批量移动：一次写盘（逐个调 [moveRole] 会写 N 次文件） */
    fun moveRoles(ids: Collection<String>, worldId: String?) {
        val set = ids.toSet()
        if (set.isEmpty()) return
        val next = roles.map { if (it.id in set) it.copy(worldId = worldId) else it }
        if (next == roles) return
        roles = next
        persist()
    }

    /**
     * 按给定 id 顺序重排角色（拖动排序落盘用）。
     *
     * 名单里没出现过的角色（拖动途中别处新建的）按原相对顺序补在末尾——
     * 宁可排到后面，也不能因为名单不全就把角色弄丢。
     */
    fun reorderRoles(orderedIds: List<String>): Boolean {
        if (orderedIds.isEmpty()) return true
        if (orderedIds.distinct().size != orderedIds.size) return false
        val byId = roles.associateBy { it.id }
        val head = orderedIds.mapNotNull { byId[it] }
        val taken = head.mapTo(HashSet()) { it.id }
        val next = head + roles.filter { it.id !in taken }
        if (next.map { it.id } == roles.map { it.id }) return true
        roles = next
        return persist()
    }

    /** 按给定 id 顺序重排世界观（拖动排序落盘用）；未出现在名单里的按原顺序补在末尾 */
    fun reorderWorlds(orderedIds: List<String>): Boolean {
        if (orderedIds.isEmpty()) return true
        if (orderedIds.distinct().size != orderedIds.size) return false
        val byId = worlds.associateBy { it.id }
        val head = orderedIds.mapNotNull { byId[it] }
        val taken = head.mapTo(HashSet()) { it.id }
        val next = head + worlds.filter { it.id !in taken }
        if (next.map { it.id } == worlds.map { it.id }) return true
        worlds = next
        return persist()
    }

    /**
     * 只重排**某个世界观内**的角色，其它世界观的角色在全局列表里的位置一动不动。
     *
     * 为什么不能直接用 [reorderRoles]：角色在数据层是一个扁平列表（`roles`），
     * 界面却按世界观分组显示。在某一组里拖完，拿到的是「这一组的局部顺序」；
     * 直接交给 [reorderRoles] 会把这一组整体提到最前面，别的世界观的角色全被挤到后面。
     * 分组视图上看不出来，但「未归入」这一组和换分组显示时就会露出乱序。
     *
     * 做法：在全局列表里，凡属于该组的槽位按新顺序依次填回去（占位替换）。
     * 传进来的名单必须正好是这一组角色的全集，否则整个忽略——宁可不动，也不做半个重排。
     */
    fun reorderRolesWithin(worldId: String?, orderedIds: List<String>): Boolean {
        val local = rolesOf(worldId).mapTo(LinkedHashSet()) { it.id }
        if (orderedIds.size != local.size || orderedIds.toSet() != local) return false
        var i = 0
        val next = roles.map { r -> if (r.id in local) orderedIds[i++] else r.id }
        return reorderRoles(next)
    }

    /**
     * 只删实体：世界观从列表消失，名下角色变成「未归入世界观」。
     *
     * **不动稿件引用**——那是 [EntityCommands.deleteWorld] 的活（它改完实体立刻扫稿件）。
     * 别直接调这个方法，否则稿件上会留下一堆悬空 world_id。
     */
    fun deleteWorldEntity(id: String) {
        val before = worlds.size
        worlds = worlds.filterNot { it.id == id }
        roles = roles.map { if (it.worldId == id) it.copy(worldId = null) else it }
        VaultLog.d("GaoCangTax", "deleteWorld id=$id worlds $before -> ${worlds.size}")
        if (!persist()) throw java.io.IOException("taxonomy.json 写入失败")
    }

    /**
     * 只删实体：角色连头像一起删。
     *
     * **不动稿件引用**——见 [EntityCommands.deleteRole]。
     */
    fun deleteRoleEntity(id: String): Boolean = deleteRoleEntities(setOf(id))

    /** 批量版：先写盘（同时清理涉及被删角色的关系边），成功后才删头像文件 */
    fun deleteRoleEntities(ids: Set<String>): Boolean {
        if (ids.isEmpty()) return true
        val victims = roles.filter { it.id in ids }
        if (victims.isEmpty()) return true
        val beforeRoles = roles
        val beforeRels = relations
        roles = roles.filterNot { it.id in ids }
        relations = relations.filterNot { it.fromId in ids || it.toId in ids }
        if (!persist()) {
            roles = beforeRoles
            relations = beforeRels
            return false
        }
        victims.forEach { deleteAvatarFile(it) }
        return true
    }

    // ── 角色关系网 CRUD ──────────────────────────────────────────────

    /** 手机在 IO 线程操作快照，成功后才把它交给界面。其余实体列表均为只读快照。 */
    fun copyForRelationEdit(): Taxonomy = Taxonomy(file).also {
        it.worlds = worlds
        it.roles = roles
        it.relations = relations
        it.document = document?.copy()
        it.rememberContent()
        it.missingRelationIds = missingRelationIds
    }

    // 只修改目标记录。保留未识别的字段及记录，拒绝覆盖打开面板后同步进来的版本。
    private fun commitRelation(previous: RoleRelation?, next: RoleRelation?): Boolean {
        val f = file ?: return false
        val text = loadedText ?: return false
        if (next != null) {
            if (next.fromId == next.toId || next.label.isBlank()) return false
            if (next.category == RelationKind.Thought && !next.directed) return false
            if (roles.none { it.id == next.fromId } || roles.none { it.id == next.toId }) return false
            if (relations.any { it.id != previous?.id && it.sameStatement(next) }) return false
        }
        val document = JSONObject(text)
        val rows = if (document.isNull("relations")) JSONArray() else document.optJSONArray("relations") ?: return false
        missingRelationIds.forEach { (index, id) -> rows.getJSONObject(index).put("id", id) }
        val updated = if (previous == null) {
            if (next == null || relations.any { it.id == next.id }) return false
            rows.put(next.json())
            relations + next
        } else {
            val index = (0 until rows.length()).singleOrNull {
                rows.optJSONObject(it)?.strOrNull("id") == previous.id
            } ?: return false
            if (next == null) {
                rows.remove(index)
                relations.filterNot { it.id == previous.id }
            } else {
                next.json(rows.getJSONObject(index))
                relations.map { if (it.id == previous.id) next else it }
            }
        }
        if (rows.length() == 0) document.remove("relations") else document.put("relations", rows)
        if (runCatching { f.readText() }.getOrNull() != text) return false
        if (this.document?.write(document) != true) return false
        missingRelationIds = emptyMap()
        relations = updated
        refreshOnRollback()
        rememberContent()
        return true
    }

    fun addRelation(
        fromId: String,
        toId: String,
        label: String,
        directed: Boolean = false,
        note: String = "",
        lineStyle: String = "solid",
        kind: RelationKind? = null,
    ): RoleRelation? {
        val lbl = label.trim()
        if (fromId.isBlank() || toId.isBlank() || fromId == toId || lbl.isEmpty()) return null
        val style = if (lineStyle == "dashed" || lineStyle == "double") lineStyle else "solid"
        val rel = RoleRelation(newId(), fromId, toId, lbl, directed, note.trim(), style, kind)
        // 保留原接口对重复添加的幂等语义，两个类别即使同名也各自独立。
        return relations.firstOrNull { it.sameStatement(rel) } ?: rel.takeIf { commitRelation(null, it) }
    }

    fun updateRelation(
        id: String,
        label: String,
        directed: Boolean,
        note: String,
        lineStyle: String = "solid",
        fromId: String? = null,
        toId: String? = null,
        kind: RelationKind? = null,
    ): Boolean {
        val previous = relations.singleOrNull { it.id == id } ?: return false
        val style = if (lineStyle == "dashed" || lineStyle == "double") lineStyle else "solid"
        val next = previous.copy(
            fromId = fromId ?: previous.fromId, toId = toId ?: previous.toId,
            label = label.trim(), directed = directed, note = note.trim(), lineStyle = style,
            kind = kind ?: previous.kind,
        )
        return commitRelation(previous, next)
    }

    fun deleteRelation(id: String): Boolean {
        val previous = relations.singleOrNull { it.id == id } ?: return false
        return commitRelation(previous, null)
    }

    fun relationsOf(roleId: String): List<RoleRelation> =
        relations.filter { it.fromId == roleId || it.toId == roleId }

    /** 头像字节和路径共用一步撤销。先核对分类表，禁止旧表单覆盖已被移除或同步冲突的头像。 */
    suspend fun replaceAvatar(id: String, bytes: ByteArray): Boolean {
        val root = rootOf() ?: return false
        if (bytes.isEmpty()) return false
        return OperationJournal.run(root, "entity", "更换角色头像") {
            withContext(Dispatchers.IO) {
                synchronized(ArtworkCommands.mutationLock) {
                    if (document?.current() != true || file?.canUpdateMetadata() != true ||
                        roles.none { it.id == id }) return@synchronized false
                    val dst = avatarTarget(id) ?: return@synchronized false
                    if (!dst.canUpdateMetadata()) return@synchronized false
                    val after = java.util.Base64.getEncoder().encodeToString(bytes)
                    val saved = OperationJournal.guardedWrite(dst, after) {
                        writeBinaryAtomic(dst) { it.write(bytes); true }
                    }
                    saved && setAvatar(id, "avatars/$id.webp")
                }
            }
        }
    }

    /** 设置/清除头像。relPath 为 null 表示移除 */
    fun setAvatar(id: String, relPath: String?): Boolean {
        if (roles.none { it.id == id } || (relPath != null && relPath != "avatars/$id.webp")) return false
        roles = roles.map { if (it.id == id) it.copy(avatar = relPath) else it }
        return persist()
    }

    /** 移除头像：删文件 + 清字段，不能只清字段（那会留下孤儿文件） */
    fun clearAvatar(id: String): Boolean {
        val role = roles.firstOrNull { it.id == id } ?: return false
        if (!setAvatar(id, null)) return false
        deleteAvatarFile(role)
        return true
    }

    /** 从 meta/taxonomy.json 反推库根，媒体选择器要拿它排除自己产出的目录 */
    fun rootOf(): File? = file?.parentFile?.parentFile

    /** 头像的绝对路径。文件名固定，所以换头像直接覆盖，不会有历史文件堆积 */
    fun avatarFile(r: Role): File? {
        val rel = r.avatar?.takeIf { it.isNotBlank() } ?: return null
        val dir = file?.parentFile ?: return null // file 是 meta/taxonomy.json
        if (!r.id.validRecordId || rel.replace('\\', '/') != "avatars/${r.id}.webp") return null
        return File(dir, rel).takeIf { it.isFile && !java.nio.file.Files.isSymbolicLink(it.toPath()) }
    }

    /** 固定的头像目标路径；目录在这里建好 */
    fun avatarTarget(id: String): File? {
        val dir = file?.parentFile ?: return null
        if (!id.validRecordId) return null
        val avatars = File(dir, "avatars").apply { mkdirs() }
        return File(avatars, "$id.webp")
    }

    private fun deleteAvatarFile(r: Role) {
        val f = avatarFile(r) ?: return
        if (!f.canUpdateMetadata() || !OperationJournal.guardedWrite(f, null) { f.delete() }) {
            if (OperationJournal.isRecording()) error("头像未能移除，已停止删除角色")
            VaultLog.w("GaoCangTax", "保留了未能移除的头像")
        }
    }

    fun rolesOf(worldId: String?): List<Role> =
        if (worldId == null) roles.filter { it.worldId == null } else roles.filter { it.worldId == worldId }

    fun worldName(id: String?): String? = worlds.firstOrNull { it.id == id }?.name
    fun roleName(id: String?): String? = roles.firstOrNull { it.id == id }?.name
}

private fun JSONArray?.objects(): List<JSONObject> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { optJSONObject(it) }
}

/** 把 string_array 这类字段安全读出来 */
fun JSONObject.strList(key: String): List<String> {
    val a = optJSONArray(key) ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
}
