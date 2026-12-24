package com.yejing.artvault

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files

/** 单文件实体表的读取结果。只有确认不存在时才允许按新表创建。 */
internal class MetaDocument private constructor(val file: File, initial: String?, val problem: String?) {
    var text: String? = initial
        private set

    val valid get() = problem == null

    fun json(): JSONObject = text?.let { JSONObject(it) } ?: JSONObject()

    fun current(): Boolean = valid && runCatching {
        !Files.isSymbolicLink(file.toPath()) &&
            if (text == null) Files.notExists(file.toPath()) else file.isFile && file.readText() == text
    }.getOrDefault(false)

    fun write(o: JSONObject): Boolean = synchronized(ArtworkCommands.mutationLock) {
        if (!valid || !file.canUpdateMetadata() || !writeJsonChecked(file, o, text)) return@synchronized false
        text = o.toString(2)
        true
    }

    fun delete(): Boolean = synchronized(ArtworkCommands.mutationLock) {
        if (text == null || !file.canUpdateMetadata() || !current()) return@synchronized false
        if (!OperationJournal.guardedWrite(file, null) { current() && file.delete() }) return@synchronized false
        text = null
        true
    }

    fun copy() = MetaDocument(file, text, problem)

    companion object {
        fun missing(file: File) = MetaDocument(file, null, null)

        fun open(file: File): MetaDocument = runCatching {
            check(!file.isSyncConflict && !Files.isSymbolicLink(file.toPath())) { "记录路径异常" }
            if (Files.notExists(file.toPath())) return missing(file)
            val text = file.readText()
            validate(file, text)
            MetaDocument(file, text, null)
        }.getOrElse { MetaDocument(file, null, it.message ?: "无法读取") }

        private fun validate(f: File, text: String) {
            if (f.name == "filter_presets.json" && text.trimStart().startsWith("[")) {
                val a = JSONArray(text)
                check(FilterPresets.decodeArray(a).size == a.length())
                return
            }
            val o = JSONObject(text)
            if (f.parentFile?.name == "artists") {
                check(f.nameWithoutExtension.validRecordId && (if (o.has("id")) o.strOrNull("id") else f.nameWithoutExtension) == f.nameWithoutExtension)
                check(!o.strOrNull("name").isNullOrBlank())
                o.validateStrings("aliases")
                return
            }
            check(!o.has("version") || o.optInt("version", -1) == 1) { "暂不支持此表版本" }
            fun rows(key: String, optional: Boolean = false) {
                if (optional && !o.has(key)) return
                val array = o.getJSONArray(key)
                val seen = hashSetOf<String>()
                for (i in 0 until array.length()) {
                    val row = array.getJSONObject(i)
                    val id = checkNotNull(row.strOrNull("id")).checkedId()
                    check(seen.add(id) && !row.strOrNull("name").isNullOrBlank()) { "$key 中存在重复 ID 或缺少名称" }
                    if (key == "tags") row.validateStrings("aliases")
                    if (key == "groups") row.validateStrings("role_ids")
                }
            }
            when (f.name) {
                "taxonomy.json" -> {
                    rows("worlds", optional = true)
                    rows("characters")
                    if (o.has("relations")) o.getJSONArray("relations")
                }
                "folders.json" -> rows("folders")
                "tags.json" -> { rows("tags"); rows("groups", optional = true) }
                "filter_presets.json" -> {
                    val a = o.getJSONArray("presets")
                    check(FilterPresets.decodeArray(a).size == a.length())
                }
            }
        }
    }
}

internal fun JSONObject.validateStrings(key: String) {
    if (isNull(key)) return
    val a = getJSONArray(key)
    for (i in 0 until a.length()) check(a.get(i) is String) { "$key 包含无效的值" }
}

internal fun JSONObject.rowsById(key: String): Map<String, JSONObject> {
    val a = optJSONArray(key) ?: return emptyMap()
    return buildMap {
        for (i in 0 until a.length()) {
            val row = a.optJSONObject(i) ?: continue
            row.strOrNull("id")?.let { put(it, row) }
        }
    }
}

internal fun File.canUpdateMetadata(): Boolean {
    val parent = parentFile ?: return false
    val meta = if (parent.name == "artists" || parent.name == "avatars") parent.parentFile else parent
    val root = meta?.takeIf { it.name == "meta" }?.parentFile
    if (root != null && !OperationJournal.writable(root)) return false
    if (Files.isSymbolicLink(parent.toPath()) || Files.isSymbolicLink(toPath())) return false
    if (Files.notExists(parent.toPath())) return true
    return parent.list()?.none { it.startsWith("$nameWithoutExtension.sync-conflict-", true) } == true
}

/** 仅展示相对路径，既不选边也不移动同步副本。 */
fun syncConflicts(root: File): List<String> = buildList {
    for (path in listOf("meta", "meta/artworks", "meta/artists", "meta/avatars", "meta/artworks/.trash", "meta/artworks/.trash/versions")) {
        val dir = File(root, path)
        if (Files.notExists(dir.toPath())) continue
        check(!Files.isSymbolicLink(dir.toPath())) { "无法核验 $path" }
        val names = checkNotNull(dir.list()) { "无法读取 $path" }
        names.filter { it.contains(".sync-conflict-", true) }.forEach { add("$path/$it") }
    }
}.sorted()

/** 涉及全库判断时使用严格扫描，容错浏览列表不能用于证明某条记录不存在。 */
fun verifiedArtworks(root: File): List<Art> {
    check(!OperationJournal.isBlocked(root)) { "请先恢复未完成的操作" }
    return ArtworkCommands.dir(root).jsonRecords().map { file ->
        try { checkedArt(file.readText(), file.nameWithoutExtension) }
        catch (e: Exception) { throw IllegalStateException("无法核验 ${file.name}，请先检查稿库", e) }
    }.sortedByDescending { Dates.sortKey(it.receivedAt) }
}
