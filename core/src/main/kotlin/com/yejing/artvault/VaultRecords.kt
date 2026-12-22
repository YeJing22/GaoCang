package com.yejing.artvault

import org.json.JSONObject
import java.io.File
import java.nio.file.Files

/** 写入、回放和回收用严格读取。浏览用的容错解析会跳过坏版本，不能用来证明零引用。 */
internal fun File.jsonRecords(optional: Boolean = false): List<File> {
    if (optional && Files.notExists(toPath())) return emptyList()
    val files = listFiles() ?: error("无法读取目录 $name")
    return files.filter { it.extension == "json" }.onEach {
        check(it.isFile && !Files.isSymbolicLink(it.toPath())) { "无法核验 ${it.name}" }
    }
}

internal fun String.checkedId(): String {
    require(isNotBlank() && all { it.isLetterOrDigit() || it == '-' || it == '_' }) { "无效的记录 ID" }
    return this
}

internal fun checkedArt(raw: String, fileId: String? = null): Art {
    val obj = JSONObject(raw)
    val art = checkNotNull(parseArt(raw)) { "稿件缺少有效版本" }
    check(obj.strOrNull("id") == art.id.checkedId() && (fileId == null || art.id == fileId)) { "稿件 ID 与文件名不符" }
    check(obj.getJSONArray("versions").length() == art.versions.size) { "稿件包含无法读取的版本" }
    art.versions.forEach { it.blob.checkedId() }
    return art
}

internal fun artworkFile(root: File, id: String) = File(ArtworkCommands.dir(root), "${id.checkedId()}.json")

/** 只读扫描，包含旧合并快照和还没发布的单版本回收记录。异常必须上抛，禁止降级为空集。 */
internal fun visitTrashRecords(
    root: File,
    skipPaths: Set<String> = emptySet(),
    slot: (Art) -> Unit,
    version: (String, String) -> Unit,
) {
    val trash = File(ArtworkCommands.dir(root), ".trash")
    for (file in trash.jsonRecords(optional = true)) {
        if (file.absolutePath !in skipPaths) slot(checkedArt(file.readText()))
    }
    val dir = File(trash, "versions")
    if (Files.notExists(dir.toPath())) return
    for (file in dir.listFiles() ?: error("单版本回收记录无法读取")) {
        if (file.extension != "pending" && file.extension != "json" || file.absolutePath in skipPaths) continue
        check(file.isFile && !Files.isSymbolicLink(file.toPath())) { "单版本记录异常" }
        val o = JSONObject(file.readText())
        check(o.strOrNull("type") == "version") { "单版本记录无效" }
        val owner = checkNotNull(o.strOrNull("art_id")).checkedId()
        val sha = checkNotNull(o.getJSONObject("version").strOrNull("blob")).checkedId()
        version(owner, sha)
    }
}

internal fun protectedBlobs(root: File): Set<String>? = runCatching {
    check(!OperationJournal.recoveryPending(root)) { "尚有未恢复的写入" }
    val used = hashSetOf<String>()
    fun add(art: Art) { art.versions.forEach { used += it.blob } }
    for (f in ArtworkCommands.dir(root).jsonRecords()) add(checkedArt(f.readText(), f.nameWithoutExtension))
    visitTrashRecords(root, slot = ::add, version = { _, sha -> used += sha })
    used
}.onFailure { VaultLog.w("GaoCangIO", "未能核验全部原图引用，已暂停清理。${it.message}") }.getOrNull()

/** 预览之后可能发生同步。重新查找入链、回收站依赖和即将恢复的实体引用。 */
internal fun checkMergeDependencies(root: File, tx: List<FileChange>) {
    val before = linkedMapOf<String, Art>()
    val after = linkedMapOf<String, Art>()
    for (c in tx) {
        val id = File(c.path).nameWithoutExtension
        c.before?.let { before[id] = checkedArt(it, id) }
        c.after?.let { after[id] = checkedArt(it, id) }
    }
    fun versions(map: Map<String, Art>) = map.values.flatMap { it.versions }
        .groupingBy { it.blob to it.ext }.eachCount()
    check((before.values + after.values).all { art ->
        art.versions.all { it.id.isNotBlank() } && art.versions.distinctBy { it.id }.size == art.versions.size
    }) { "存在缺失或重复的版本 ID，请先在版本管理中核对保存" }
    val images = versions(before)
    check(images == versions(after)) { "合并前后原图引用不一致" }
    for ((sha, ext) in images.keys) {
        val file = File(root, "blobs/${sha.take(2)}/$sha.${ext.checkedId()}")
        check(file.isFile) { "原图缺失，请先检查稿库" }
    }

    val removed = before.keys - after.keys
    val added = after.keys - before.keys
    val moved = removed + added
    check(moved.isNotEmpty() && (removed.isEmpty() || added.isEmpty())) { "合并计划不完整" }
    val unrelated = hashSetOf<String>()
    for (f in ArtworkCommands.dir(root).jsonRecords()) {
        if (f.nameWithoutExtension in before) continue
        check(f.nameWithoutExtension !in after) { "原稿 ID 已被占用" }
        val obj = JSONObject(f.readText())
        check(obj.strOrNull("id") == f.nameWithoutExtension) { "有稿件 ID 与文件名不一致" }
        check(ArtworkCommands.readLinksFromJson(obj).none { it.targetId in moved }) {
            "预览后新增了指向来源的关联，请刷新后重试"
        }
        unrelated.add(f.nameWithoutExtension)
    }
    val trashed = hashSetOf<String>()
    visitTrashRecords(root, slot = { art ->
        check(art.id !in moved && art.links.none { it.targetId in moved }) {
            "回收站仍有依赖来源稿件的记录，请先核对"
        }
        trashed.add(art.id)
    }, version = { owner, _ ->
        check(owner !in moved) { "来源稿件还有已删除的版本，请先从回收站恢复或处理" }
    })
    for (art in after.values) {
        check(art.links.all { it.targetId in after || it.targetId in unrelated || it.targetId in trashed }) {
            "关联目标已缺失，无法安全写入"
        }
    }
    checkEntityReferences(root, before.values + after.values)
}

private fun checkEntityReferences(root: File, arts: Collection<Art>) {
    fun checkRefs(file: String, key: String, ids: List<String>, type: String) {
        if (ids.isEmpty()) return
        val f = File(root, "meta/$file.json")
        val arr = if (f.isFile) JSONObject(f.readText()).optJSONArray(key) else null
        val valid = (0 until (arr?.length() ?: 0)).mapNotNull { arr?.optJSONObject(it)?.strOrNull("id") }.toSet()
        check(ids.all { it in valid }) { "${type}档案已发生变化，请先核对" }
    }
    checkRefs("tags", "tags", arts.flatMap { it.tagIds }, "标签")
    checkRefs("folders", "folders", arts.mapNotNull { it.folderId }, "归档")
    checkRefs("taxonomy", "characters", arts.flatMap { it.roleIds }, "角色")
    checkRefs("taxonomy", "worlds", arts.mapNotNull { it.worldId }, "世界观")
    for (id in arts.flatMap { it.allArtistIds }.distinct()) {
        val f = File(root, "meta/artists/${id.checkedId()}.json")
        check(f.isFile && JSONObject(f.readText()).strOrNull("id") == id) { "画师档案已发生变化，请先核对" }
    }
}
