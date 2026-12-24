package com.yejing.artvault

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI

/* ────────────────────────────────────────────────────────────────
 * 实体层（v2-B「轻实体化」）。
 *
 * 规则只有一条：**稿件上存 id，名字只是实体的属性。**
 * 于是改名 = 改实体一个字段（稿件一个都不用动）、删除 = 摘引用、
 * "同一个画师写成两种字" 这类脏数据在 ensure() 里就被合并了。
 * 之前围绕「名字当 key」长出来的补偿机制（搬 key / vanishing 判断 / 别名表）
 * 在这个模型下全部不再需要。
 *
 * 两个实体仓库刻意长得不一样：
 * - 画师：每人一个文件 meta/artists/<id>.json（人少、字段多、以后要挂主页/头像）
 * - 标签：单文件 meta/tags.json（标签会到几百个，几百个小文件对 Syncthing 不友好）
 * ──────────────────────────────────────────────────────────────── */

data class ArtistEntity(
    val id: String,
    val name: String,
    /** 历史名字。改名自动追加；查名字时主名和别名都认 */
    val aliases: List<String> = emptyList(),
    val homepage: String? = null,
)

data class TagGroup(
    val id: String,
    val name: String,
    /** 空列表 = 全局通用；非空 = 仅对指定角色出场的稿件生效 */
    val roleIds: List<String> = emptyList(),
)

data class TagEntity(
    val id: String,
    val name: String,
    val aliases: List<String> = emptyList(),
    val groupId: String? = null,
)

/**
 * 画师仓库。可变方法是 synchronized + 复制整表：B 阶段写入点还分散在
 * 建档 / 编辑 / 批量赋值（有的在 IO 线程），先保证不撞；C 阶段收进统一命令层后
 * 这些锁就没有存在意义了。
 */
class ArtistBook private constructor(
    private val dir: File?,
    private val readOnly: Boolean,
    private var list: List<ArtistEntity>,
    internal val documents: MutableMap<String, MetaDocument> = linkedMapOf(),
) {
    val writable: Boolean get() = dir != null && !readOnly
    val all: List<ArtistEntity> get() = list

    fun byId(id: String?): ArtistEntity? = list.firstOrNull { it.id == id }

    /** 主名和别名都认（trim 后全等），和表单输入的匹配口径一致 */
    fun byName(name: String): ArtistEntity? {
        val k = name.trim()
        if (k.isEmpty()) return null
        return list.firstOrNull { e -> key(e.name) == k || e.aliases.any { key(it) == k } }
    }

    /** 名字 → id。没有就**当场建实体**：表单里随手的输入不该要求用户先去"建档再选" */
    @Synchronized
    fun ensure(name: String): String? {
        val k = name.trim()
        if (k.isEmpty()) return null
        byName(k)?.let { match ->
            val doc = documents[match.id] ?: return null
            return match.id.takeIf { doc.current() && doc.file.canUpdateMetadata() }
        }
        val e = ArtistEntity(newId(), k)
        if (!persist(e)) return null
        list = list + e
        return e.id
    }

    /** 改名：主名换掉，旧名进别名。稿件一个都不用动——它们只认 id */
    @Synchronized
    fun rename(id: String, newName: String): Boolean {
        val k = newName.trim()
        if (k.isEmpty()) return false
        val e = byId(id) ?: return false
        if (key(e.name) == k) return true
        // 新名字如果已经被别人（含别名）占用，那是两个身份撞了，不自动并
        val clash = byName(k)
        if (clash != null && clash.id != id) return false
        val next = e.copy(
            name = k,
            aliases = (e.aliases + e.name).map { it.trim() }.filter { key(it) != k }.distinct(),
        )
        if (!persist(next)) return false
        list = list.map { if (it.id == id) next else it }
        return true
    }

    /**
     * 直观管理画师主名与别名：直接设置主名与完整别名列表，支持主动新增/删除别名、一键提升别名为主名。
     * 返回 null 表示保存成功，非空字符串为具体错误原因（如名称与其他画师冲突）。
     */
    @Synchronized
    fun updateNames(id: String, primaryName: String, aliases: List<String>): String? {
        val primary = primaryName.trim()
        if (primary.isEmpty()) return "主名不能为空"
        val e = byId(id) ?: return "找不到该画师"
        val cleanAliases = aliases
            .map { it.trim() }
            .filter { it.isNotEmpty() && key(it) != key(primary) }
            .distinctBy { key(it) }
        val allNames = listOf(primary) + cleanAliases
        for (n in allNames) {
            val clash = byName(n)
            if (clash != null && clash.id != id) {
                return "「$n」已被画师「${clash.name}」占用"
            }
        }
        val next = e.copy(name = primary, aliases = cleanAliases)
        if (next == e) return null
        val prev = list
        list = list.map { if (it.id == id) next else it }
        return if (persist(next)) null else {
            list = prev
            "写入失败，检查库目录是否可写"
        }
    }

    @Synchronized
    fun setHomepage(id: String, url: String?): Boolean {
        val e = byId(id) ?: return false
        val u = url?.trim().orEmpty()
        val next = if (u.isEmpty()) e.copy(homepage = null) else e.copy(homepage = u)
        if (!persist(next)) return false
        list = list.map { if (it.id == id) next else it }
        return true
    }

    /** 实体没被任何稿件引用时才允许真删（防悬空引用）；调用方负责先查引用 */
    @Synchronized
    fun delete(id: String): Boolean {
        val doc = documents[id] ?: return false
        if (!writable || !doc.delete()) return false
        list = list.filterNot { it.id == id }
        documents.remove(id)
        refreshOnRollback()
        return true
    }

    private fun refreshOnRollback() {
        OperationJournal.onRollback(this) {
            val fresh = load(dir?.parentFile?.parentFile, readOnly)
            list = fresh.all
            documents.clear()
            documents.putAll(fresh.documents)
        }
    }

    private fun persist(e: ArtistEntity): Boolean {
        val d = dir ?: return false
        if (readOnly) return false
        val doc = documents[e.id] ?: MetaDocument.missing(File(d, "${e.id}.json"))
        val o = doc.json()
            .put("id", e.id)
            .put("name", e.name)
            .put("aliases", JSONArray().also { a -> e.aliases.forEach { a.put(it) } })
        if (e.homepage != null) o.put("homepage", e.homepage) else o.remove("homepage")
        return synchronized(ArtworkCommands.mutationLock) {
            if (doc.text == null && d.exists()) {
                val ids = d.list()?.filter { it.endsWith(".json") }?.mapTo(hashSetOf()) { it.removeSuffix(".json") }
                if (ids != documents.keys) return@synchronized false
            }
            if (!doc.write(o)) return@synchronized false
            documents[e.id] = doc
            refreshOnRollback()
            true
        }
    }

    companion object {
        private fun key(s: String) = s.trim()

        fun load(root: File?, readOnly: Boolean = false): ArtistBook {
            val d = root?.let { File(it, "meta/artists") } ?: return ArtistBook(null, true, emptyList())
            val documents = linkedMapOf<String, MetaDocument>()
            val list = d.listFiles { f -> f.extension == "json" && f.nameWithoutExtension.validRecordId }.orEmpty()
                .mapNotNull { file ->
                    val doc = MetaDocument.open(file)
                    if (!doc.valid || doc.text == null) return@mapNotNull null
                    val o = doc.json()
                    val id = file.nameWithoutExtension
                    documents[id] = doc
                    ArtistEntity(id, o.getString("name").trim(), o.optJSONArray("aliases").strList(), o.strOrNull("homepage"))
                }.sortedBy { it.name }
            return ArtistBook(d, readOnly, list, documents)
        }
    }
}

/** 标签仓库：单文件 meta/tags.json。几百个标签几百行 JSON，一次全量重写也就几 KB */
class TagBook private constructor(
    private val file: File?,
    private val readOnly: Boolean,
    private var list: List<TagEntity>,
    private var groupList: List<TagGroup>,
    internal var document: MetaDocument? = null,
) {
    val writable: Boolean get() = file != null && !readOnly && document?.valid == true
    val all: List<TagEntity> get() = list
    val groups: List<TagGroup> get() = groupList

    fun byId(id: String?): TagEntity? = list.firstOrNull { it.id == id }

    fun groupById(id: String?): TagGroup? = groupList.firstOrNull { it.id == id }

    fun byName(name: String): TagEntity? {
        val k = name.trim()
        if (k.isEmpty()) return null
        return list.firstOrNull { e -> key(e.name) == k || e.aliases.any { key(it) == k } }
    }

    @Synchronized
    fun ensure(name: String): String? {
        val k = name.trim()
        if (k.isEmpty()) return null
        byName(k)?.let { match ->
            val doc = document ?: return null
            return match.id.takeIf { doc.current() && doc.file.canUpdateMetadata() }
        }
        val e = TagEntity(newId(), k)
        val prev = list
        list = list + e
        if (!persist()) {
            list = prev
            return null
        }
        return e.id
    }

    @Synchronized
    fun rename(id: String, newName: String): Boolean {
        val k = newName.trim()
        if (k.isEmpty()) return false
        val e = byId(id) ?: return false
        if (key(e.name) == k) return true
        if (byName(k) != null) return false
        val next = e.copy(
            name = k,
            aliases = (e.aliases + e.name).map { it.trim() }.filter { key(it) != k }.distinct(),
        )
        val prev = list
        list = list.map { if (it.id == id) next else it }
        if (!persist()) {
            list = prev
            return false
        }
        return true
    }

    /** 实体没被任何稿件引用时才允许真删。标签是单文件，写失败要说出来，别只清内存 */
    @Synchronized
    fun delete(id: String): Boolean {
        byId(id) ?: return false
        // 同 ArtistBook.delete：写盘失败必须回滚内存，否则调用方的「还在不在」判断永远为假
        val prev = list
        list = list.filterNot { it.id == id }
        if (!persist()) {
            list = prev
            return false
        }
        return true
    }

    @Synchronized
    fun addGroup(name: String): TagGroup? {
        val k = name.trim()
        if (k.isEmpty()) return null
        if (groupList.any { key(it.name).equals(k, ignoreCase = true) }) return null
        val g = TagGroup(newId(), k)
        val prev = groupList
        groupList = groupList + g
        if (!persist()) {
            groupList = prev
            return null
        }
        return g
    }

    @Synchronized
    fun renameGroup(id: String, newName: String): Boolean {
        val k = newName.trim()
        if (k.isEmpty()) return false
        val cur = groupById(id) ?: return false
        if (key(cur.name) == k) return true
        if (groupList.any { it.id != id && key(it.name).equals(k, ignoreCase = true) }) return false
        val prev = groupList
        groupList = groupList.map { if (it.id == id) it.copy(name = k) else it }
        if (!persist()) {
            groupList = prev
            return false
        }
        return true
    }

    /** 删除标签分组：同时将组内所有标签的 groupId 置空（回到未分组），不删除标签实体本身 */
    @Synchronized
    fun deleteGroup(id: String): Boolean {
        groupById(id) ?: return false
        val prevGroups = groupList
        val prevTags = list
        groupList = groupList.filterNot { it.id == id }
        list = list.map { if (it.groupId == id) it.copy(groupId = null) else it }
        if (!persist()) {
            groupList = prevGroups
            list = prevTags
            return false
        }
        return true
    }

    @Synchronized
    fun reorderGroups(orderedIds: List<String>): Boolean {
        val byId = groupList.associateBy { it.id }
        val next = orderedIds.mapNotNull { byId[it] } + groupList.filterNot { it.id in orderedIds }
        if (next == groupList) return true
        val prev = groupList
        groupList = next
        if (!persist()) {
            groupList = prev
            return false
        }
        return true
    }

    @Synchronized
    fun setTagGroup(tagId: String, groupId: String?): Boolean {
        val e = byId(tagId) ?: return false
        if (groupId != null && groupById(groupId) == null) return false
        if (e.groupId == groupId) return true
        val prev = list
        list = list.map { if (it.id == tagId) it.copy(groupId = groupId) else it }
        if (!persist()) {
            list = prev
            return false
        }
        return true
    }

    /** 批量更新某个分组的成员标签：勾选的移入该组，原在该组但未勾选的移回未分组，单次原子写盘 */
    @Synchronized
    fun setGroupMembers(groupId: String, memberTagIds: Set<String>): Boolean {
        if (groupById(groupId) == null) return false
        val next = list.map { t ->
            when {
                t.id in memberTagIds -> if (t.groupId == groupId) t else t.copy(groupId = groupId)
                t.groupId == groupId -> t.copy(groupId = null)
                else -> t
            }
        }
        if (next == list) return true
        val prev = list
        list = next
        if (!persist()) {
            list = prev
            return false
        }
        return true
    }

    /** 设置分组适用的角色范围：空集合表示「全局通用」，非空表示仅对这些角色生效 */
    @Synchronized
    fun setGroupRoles(groupId: String, roleIds: Collection<String>): Boolean {
        val cur = groupById(groupId) ?: return false
        val clean = roleIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cur.roleIds == clean) return true
        val prev = groupList
        groupList = groupList.map { if (it.id == groupId) it.copy(roleIds = clean) else it }
        if (!persist()) {
            groupList = prev
            return false
        }
        return true
    }

    /** 删除角色实体时同步清理标签分组上的角色引用，避免悬空 role_ids */
    @Synchronized
    fun stripRoleRefs(deadRoleIds: Set<String>): Boolean {
        if (deadRoleIds.isEmpty()) return false
        val next = groupList.map { g ->
            if (g.roleIds.none { it in deadRoleIds }) g
            else g.copy(roleIds = g.roleIds.filterNot { it in deadRoleIds })
        }
        if (next == groupList) return false
        val prev = groupList
        groupList = next
        if (!persist()) {
            groupList = prev
            return false
        }
        return true
    }

    private fun persist(): Boolean {
        val doc = document ?: return false
        if (!writable) return false
        val body = doc.json()
        val oldGroups = body.rowsById("groups")
        val oldTags = body.rowsById("tags")
        val groupsArr = JSONArray()
        groupList.forEach { g ->
            val go = (oldGroups[g.id] ?: JSONObject()).put("id", g.id).put("name", g.name)
            if (g.roleIds.isNotEmpty()) {
                go.put("role_ids", JSONArray().also { a -> g.roleIds.forEach { a.put(it) } })
            } else go.remove("role_ids")
            groupsArr.put(go)
        }
        val arr = JSONArray()
        list.forEach { t ->
            val o = (oldTags[t.id] ?: JSONObject())
                .put("id", t.id)
                .put("name", t.name)
                .put("aliases", JSONArray().also { a -> t.aliases.forEach { a.put(it) } })
            if (t.groupId != null) o.put("group_id", t.groupId) else o.remove("group_id")
            arr.put(o)
        }
        val rootObj = body
            .put("version", 1)
            .put("tags", arr)
        if (groupList.isNotEmpty()) {
            rootObj.put("groups", groupsArr)
        } else rootObj.remove("groups")
        if (!doc.write(rootObj)) return false
        OperationJournal.onRollback(this) {
            val fresh = load(file?.parentFile?.parentFile, readOnly)
            list = fresh.all
            groupList = fresh.groups
            document = fresh.document
        }
        return true
    }

    companion object {
        private fun key(s: String) = s.trim()

        fun load(root: File?, readOnly: Boolean = false): TagBook {
            val f = root?.let { File(it, "meta/tags.json") }
                ?: return TagBook(null, true, emptyList(), emptyList())
            val doc = MetaDocument.open(f)
            val (groups, list) = runCatching {
                val obj = doc.json()
                val gArr = obj.optJSONArray("groups")
                val parsedGroups = if (gArr == null) emptyList() else {
                    (0 until gArr.length()).mapNotNull { i ->
                        val g = gArr.optJSONObject(i) ?: return@mapNotNull null
                        val name = g.optString("name").trim()
                        val id = g.strOrNull("id") ?: return@mapNotNull null
                        if (name.isEmpty()) return@mapNotNull null
                        TagGroup(
                            id = id,
                            name = name,
                            roleIds = g.optJSONArray("role_ids").strList().distinct(),
                        )
                    }
                }
                val validGroupIds = parsedGroups.mapTo(HashSet()) { it.id }
                val arr = obj.optJSONArray("tags")
                    ?: return@runCatching parsedGroups to emptyList<TagEntity>()
                val parsedTags = (0 until arr.length()).mapNotNull { i ->
                    val e = arr.optJSONObject(i) ?: return@mapNotNull null
                    val name = e.optString("name").trim()
                    if (name.isEmpty()) return@mapNotNull null
                    val gid = e.strOrNull("group_id")?.takeIf { it in validGroupIds }
                    TagEntity(
                        id = e.getString("id"),
                        name = name,
                        aliases = e.optJSONArray("aliases").strList(),
                        groupId = gid,
                    )
                }
                parsedGroups to parsedTags
            }.getOrDefault(emptyList<TagGroup>() to emptyList())
            return TagBook(f, readOnly, list, groups, doc)
        }
    }
}

private fun JSONArray?.strList(): List<String> {
    val a = this ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
}

/**
 * 读侧 join：id → 名字。所有展示画师/标签名字的地方都走这里，
 * **解析不出时显示「档案缺失」，绝不显示成空**——空会让人以为「没填」，缺失才是事实。
 */
class VaultNames(
    private val artists: ArtistBook,
    private val tags: TagBook,
) {
    fun artist(id: String?): String {
        if (id.isNullOrBlank()) return ""
        return artists.byId(id)?.name ?: MISSING
    }

    /** 多画师展示串（合作稿用 ` / ` 拼接，单画师与 [artist] 一致） */
    fun artistsText(art: Art, sep: String = " / "): String {
        val ids = art.allArtistIds
        if (ids.isEmpty()) return ""
        return ids.joinToString(sep) { artist(it) }
    }

    /** 表单回填用：解析不出给 null（回退到空字符串），别把「档案缺失」写进输入框 */
    fun artistName(id: String?): String? = artists.byId(id)?.name

    /** 多画师表单回填用：只保留实体存在的名字 */
    fun artistNamesOf(ids: List<String>): List<String> = ids.mapNotNull { artistName(it) }

    /** 画师主页。详情页拿它决定「主页 ›」这枚附注显不显示 */
    fun artistHome(id: String?): String? =
        artists.byId(id)?.homepage?.takeIf { it.isNotBlank() }

    fun tagsOf(ids: List<String>): List<String> = ids.mapNotNull { tags.byId(it)?.name }

    fun tagsText(ids: List<String>): String = tagsOf(ids).joinToString(" ")

    /** 每个 ID 只保留当前稿件的搜索串。分类变更时一次替换映射，旧查询只读旧映射。 */
    private class SearchIndex(val painters: List<ArtistEntity>, val labels: List<TagEntity>, val roles: List<Role>) {
        val artistsById = painters.associateBy { it.id }
        val tagsById = labels.associateBy { it.id }
        val rolesById = roles.associateBy { it.id }
        val texts = java.util.concurrent.ConcurrentHashMap<String, Pair<Art, String>>()
    }

    @Volatile private var index: SearchIndex? = null

    private fun lookup(tax: Taxonomy): SearchIndex {
        val current = index
        if (current != null && current.painters === artists.all && current.labels === tags.all &&
            current.roles === tax.roles) return current
        return SearchIndex(artists.all, tags.all, tax.roles).also { index = it }
    }

    fun bind(arts: List<Art>, tax: Taxonomy) {
        val active = lookup(tax).texts
        if (active.isEmpty()) return
        active.keys.retainAll(arts.mapTo(hashSetOf()) { it.id })
    }

    fun searchText(a: Art, tax: Taxonomy): String {
        val data = lookup(tax)
        data.texts[a.id]?.let { (art, text) -> if (art === a) return text }
        val text = buildString {
            append(a.title).append(' ').append(a.platform).append(' ').append(a.note).append(' ')
            for (id in a.allArtistIds) data.artistsById[id]?.let { artist ->
                append(artist.name).append(' ')
                artist.aliases.forEach { append(it).append(' ') }
            }
            for (id in a.tagIds) data.tagsById[id]?.let { append(it.name).append(' ') }
            for (id in a.roleIds) data.rolesById[id]?.let { append(it.name).append(' ') }
        }.lowercase()
        data.texts[a.id] = a to text
        return text
    }

    companion object {
        const val MISSING = "档案缺失"
    }
}

/**
 * 打开画师主页。
 *
 * **只交一个 ACTION_VIEW 给系统，不猜 deep link。** 米画师没公开过 scheme、
 * 也没确认注册 App Links；浏览器打开实际体验已经够顺（网页版自己会引导跳 App）。
 */
object ArtistLink {
    private val HOST_LABEL = listOf(
        "mihuashi.com" to "米画师",
        "weibo.com" to "微博",
        "weibo.cn" to "微博",
        "bilibili.com" to "B站",
        "b23.tv" to "B站",
        "pixiv.net" to "Pixiv",
        "lofter.com" to "LOFTER",
        "twitter.com" to "X",
        "x.com" to "X",
    )

    private val URL_RE = Regex("""https?://[^\s，。、；：）)\]】"'<>]+""")

    /** 分享文案里挑出链接；顺手补 `https://`，校验不出域名返回 null */
    fun normalize(raw: String): String? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        val u = URL_RE.find(t)?.value ?: t
        val withScheme = if (u.startsWith("http://") || u.startsWith("https://")) u else "https://" + u.trimStart('/')
        val host = runCatching { URI(withScheme).host }.getOrNull().orEmpty()
        return withScheme.takeIf { host.contains('.') }
    }

    fun label(url: String): String {
        val host = runCatching { URI(url).host }.getOrNull().orEmpty().removePrefix("www.")
        return HOST_LABEL.firstOrNull { (d, _) -> host == d || host.endsWith(".$d") }?.second ?: "主页"
    }
}
