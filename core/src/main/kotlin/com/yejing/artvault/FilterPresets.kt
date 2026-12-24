package com.yejing.artvault

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 一条筛选预设。随库同步存于 `meta/filter_presets.json`（兼容读取旧设备本地配置并自动迁移）。
 * 刻意不存 [Sort]：排序是浏览习惯，不应被预设覆盖。
 */
data class FilterPreset(val name: String, val filter: Filter)

/**
 * 随库同步的筛选预设仓库（`meta/filter_presets.json`，走原子写盘）。
 * 手机与电脑共用同一套预设，支持无上限保存、重命名、覆盖更新与删除。
 */
class FilterPresetBook private constructor(
    private val file: File?,
    private val readOnly: Boolean,
    private var list: List<FilterPreset>,
    internal val document: MetaDocument? = null,
) {
    val writable: Boolean get() = file != null && !readOnly && document?.valid == true
    val all: List<FilterPreset> get() = list

    @Synchronized
    fun upsert(name: String, filter: Filter): Boolean {
        val k = name.trim()
        if (k.isEmpty()) return false
        val clean = filter.copy(sort = Sort())
        val idx = list.indexOfFirst { it.name == k }
        val prev = list
        list = if (idx >= 0) {
            list.mapIndexed { i, p -> if (i == idx) FilterPreset(k, clean) else p }
        } else {
            list + FilterPreset(k, clean)
        }
        if (file != null && !persist()) {
            list = prev
            return false
        }
        return true
    }

    @Synchronized
    fun rename(oldName: String, newName: String): Boolean {
        val k = newName.trim()
        if (k.isEmpty() || oldName == k) return oldName == k
        if (list.any { it.name == k }) return false
        val idx = list.indexOfFirst { it.name == oldName }
        if (idx < 0) return false
        val prev = list
        list = list.mapIndexed { i, p -> if (i == idx) p.copy(name = k) else p }
        if (file != null && !persist()) {
            list = prev
            return false
        }
        return true
    }

    @Synchronized
    fun delete(name: String): Boolean {
        if (list.none { it.name == name }) return false
        val prev = list
        list = list.filterNot { it.name == name }
        if (file != null && !persist()) {
            list = prev
            return false
        }
        return true
    }

    private fun persist(): Boolean {
        val doc = document ?: return false
        if (!writable) return false
        val body = if (doc.text?.trimStart()?.startsWith("[") == true) JSONObject() else doc.json()
        return doc.write(body.put("version", 1).put("presets", FilterPresets.encodeToArray(list)))
    }

    companion object {
        const val REL_PATH = "meta/filter_presets.json"

        /**
         * 加载库内预设。若 `meta/filter_presets.json` 尚不存在且传入了旧版设备本地预设 [legacyPresets]，
         * 自动迁移落盘（演示库/只读库仅保留在内存，不写盘）。
         */
        fun load(
            root: File?,
            legacyPresets: List<FilterPreset> = emptyList(),
            readOnly: Boolean = false,
        ): FilterPresetBook {
            val f = root?.let { File(it, REL_PATH) }
                ?: return FilterPresetBook(null, true, legacyPresets)
            val doc = MetaDocument.open(f)
            val txt = doc.text?.trim()
            if (txt != null || !doc.valid) {
                val parsed = when {
                    txt == null -> emptyList()
                    txt.startsWith("[") -> FilterPresets.decode(txt)
                    else -> FilterPresets.decodeArray(JSONObject(txt).optJSONArray("presets"))
                }
                return FilterPresetBook(f, readOnly, parsed, doc)
            }
            val book = FilterPresetBook(f, readOnly, legacyPresets, doc)
            if (legacyPresets.isNotEmpty() && !readOnly) {
                book.persist()
            }
            return book
        }
    }
}

object FilterPresets {
    const val MAX = 100

    fun decode(raw: String): List<FilterPreset> {
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return decodeArray(arr)
    }

    fun decodeArray(arr: JSONArray?): List<FilterPreset> {
        if (arr == null) return emptyList()
        val out = ArrayList<FilterPreset>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.strOrNull("name") ?: continue
            val f = parseFilter(o) ?: continue
            out += FilterPreset(name, f)
        }
        return out
    }

    fun encode(list: List<FilterPreset>): String = encodeToArray(list).toString()

    fun encodeToArray(list: List<FilterPreset>): JSONArray {
        val arr = JSONArray()
        list.forEach { p ->
            val f = p.filter
            val o = JSONObject()
            o.put("name", p.name)
            o.put("worldId", f.worldId ?: JSONObject.NULL)
            o.put("artistId", f.artistId ?: JSONObject.NULL)
            o.put("folderId", f.folderId ?: JSONObject.NULL)
            o.put("excludedFolderIds", JSONArray().apply { f.excludedFolderIds.forEach { put(it) } })
            o.put("roleIds", JSONArray().apply { f.roleIds.forEach { put(it) } })
            o.put("excludedRoleIds", JSONArray().apply { f.excludedRoleIds.forEach { put(it) } })
            o.put("roleMode", f.roleMode.name)
            if (f.excludePets) o.put("excludePets", true)
            if (f.requireAnyPet) o.put("requireAnyPet", true)
            o.put("tags", JSONArray().apply { f.tags.forEach { put(it) } })
            if (f.matchAllTags) o.put("matchAllTags", true)
            o.put("excludedTags", JSONArray().apply { f.excludedTags.forEach { put(it) } })
            o.put("gaps", JSONArray().apply { f.gaps.forEach { put(it.name) } })
            o.put("query", f.query)
            o.put("priceMin", f.priceMin ?: JSONObject.NULL)
            o.put("priceMax", f.priceMax ?: JSONObject.NULL)
            o.put("dateFrom", f.dateFrom ?: JSONObject.NULL)
            o.put("dateTo", f.dateTo ?: JSONObject.NULL)
            o.put("starredOnly", f.starredOnly)
            o.put("kind", f.kind.name)
            if (f.explicitKind) o.put("explicitKind", true)
            if (f.activeRuleGroups.isNotEmpty()) {
                o.put("ruleGroups", FilterRuleEngine.encodeGroups(f.activeRuleGroups))
            }
            arr.put(o)
        }
        return arr
    }

    private fun parseFilter(o: JSONObject): Filter? = runCatching {
        // folderId 与 excludedFolderIds 允许空串（UNSORTED_FOLDER = "" 表示「未分类」），不能过滤空串
        val folderId = if (o.isNull("folderId")) null else o.optString("folderId")
        val excludedFolderIds = o.optJSONArray("excludedFolderIds")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                if (arr.isNull(i)) null else arr.optString(i)
            }.toSet()
        }.orEmpty()
        val roleMode = o.strOrNull("roleMode")
            ?.let { runCatching { RoleMode.valueOf(it) }.getOrNull() }
            ?: RoleMode.And
        val gaps = o.optJSONArray("gaps").toStringList()
            .mapNotNull { runCatching { Gap.valueOf(it) }.getOrNull() }
            .toSet()
        val kind = o.strOrNull("kind")
            ?.let { runCatching { KindFilter.valueOf(it) }.getOrNull() }
            ?: KindFilter.Artwork
        Filter(
            worldId = o.strOrNull("worldId"),
            artistId = o.strOrNull("artistId"),
            folderId = folderId,
            excludedFolderIds = excludedFolderIds,
            roleIds = o.optJSONArray("roleIds").toStringList().toSet(),
            excludedRoleIds = o.optJSONArray("excludedRoleIds").toStringList().toSet(),
            roleMode = roleMode,
            excludePets = o.optBoolean("excludePets"),
            requireAnyPet = o.optBoolean("requireAnyPet"),
            tags = o.optJSONArray("tags").toStringList().toSet(),
            matchAllTags = o.optBoolean("matchAllTags"),
            excludedTags = o.optJSONArray("excludedTags").toStringList().toSet(),
            gaps = gaps,
            query = o.strOrNull("query").orEmpty(),
            priceMin = if (o.isNull("priceMin")) null else o.optLong("priceMin"),
            priceMax = if (o.isNull("priceMax")) null else o.optLong("priceMax"),
            dateFrom = o.strOrNull("dateFrom"),
            dateTo = o.strOrNull("dateTo"),
            starredOnly = o.optBoolean("starredOnly"),
            kind = kind,
            explicitKind = o.optBoolean("explicitKind"),
            ruleGroups = FilterRuleEngine.decodeGroups(o.optJSONArray("ruleGroups")),
        )
    }.getOrNull()

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { i ->
            if (isNull(i)) null else optString(i).trim().takeIf { it.isNotEmpty() }
        }
    }

    /**
     * 清理已被删除的实体引用，防止点预设后得到「永远 0 件」。
     * 只清理内存对象，不改写盘上预设。
     */
    fun sanitize(
        f: Filter,
        tax: Taxonomy,
        tags: TagBook,
        folders: FolderBook,
        artists: ArtistBook? = null,
    ): Filter {
        val validWorlds = tax.worlds.mapTo(HashSet()) { it.id }
        val validRoles = tax.roles.mapTo(HashSet()) { it.id }
        val validTags = tags.all.mapTo(HashSet()) { it.name }
        val validFolders = folders.all.mapTo(HashSet()) { it.id }
        val validArtists = artists?.all?.mapTo(HashSet()) { it.id }
        return f.copy(
            worldId = f.worldId?.takeIf { it in validWorlds },
            artistId = f.artistId?.takeIf { it == SELF_MADE_ARTIST || validArtists == null || it in validArtists },
            folderId = f.folderId?.takeIf { it == UNSORTED_FOLDER || it in validFolders },
            excludedFolderIds = f.excludedFolderIds.filterTo(LinkedHashSet()) { it == UNSORTED_FOLDER || it in validFolders },
            roleIds = f.roleIds.filterTo(LinkedHashSet()) { it in validRoles },
            excludedRoleIds = f.excludedRoleIds.filterTo(LinkedHashSet()) { it in validRoles },
            tags = f.tags.filterTo(LinkedHashSet()) { it in validTags },
            excludedTags = f.excludedTags.filterTo(LinkedHashSet()) { it in validTags },
            ruleGroups = FilterRuleEngine.sanitizeGroups(f.ruleGroups, tax, tags),
        )
    }

    /** 存预设时的默认名：按优先级最多取两段，用「 · 」拼接，总长截到 16 字。 */
    fun autoName(f: Filter, tax: Taxonomy, tags: TagBook, folders: FolderBook): String {
        val parts = ArrayList<String>(4)
        f.worldId?.let { id -> tax.worlds.firstOrNull { it.id == id }?.name }?.takeIf { it.isNotBlank() }?.let { parts += it }
        f.folderId?.let { id ->
            if (id == UNSORTED_FOLDER) "未分类" else folders.byId(id)?.name
        }?.takeIf { it.isNotBlank() }?.let { parts += it }
        f.excludedFolderIds.firstOrNull()?.let { id ->
            if (id == UNSORTED_FOLDER) "未分类" else folders.byId(id)?.name
        }?.takeIf { it.isNotBlank() }?.let { parts += "不含 $it" }
        f.tags.firstOrNull()?.takeIf { it.isNotBlank() }?.let { parts += it }
        f.excludedTags.firstOrNull()?.takeIf { it.isNotBlank() }?.let { parts += "不含 $it" }
        f.roleIds.firstOrNull()?.let { id -> tax.roles.firstOrNull { it.id == id }?.name }?.takeIf { it.isNotBlank() }?.let { parts += it }
        f.excludedRoleIds.firstOrNull()?.let { id -> tax.roles.firstOrNull { it.id == id }?.name }?.takeIf { it.isNotBlank() }?.let { parts += "不含 $it" }
        f.query.trim().take(10).takeIf { it.isNotEmpty() }?.let { parts += it }
        if (parts.isEmpty() && f.activeRuleGroups.isNotEmpty()) {
            val firstRule = f.activeRuleGroups.first().rules.firstOrNull()
            if (firstRule != null) parts += FilterRuleEngine.summarizeRule(firstRule, tax, tags)
        }
        if (parts.isEmpty() && f.requireAnyPet) parts += "含附属"
        if (parts.isEmpty() && f.excludePets) parts += "无附属"
        if (parts.isEmpty() && f.starredOnly) parts += "星标"
        if (parts.isEmpty() && f.gaps.size == 1) parts += f.gaps.first().label
        if (parts.isEmpty() && f.hasExplicitKind) parts += f.kind.label
        val joined = parts.distinct().take(2).joinToString(" · ")
        return (if (joined.isNotBlank()) joined else "筛选 ${f.condCount} 项").take(16)
    }
}
