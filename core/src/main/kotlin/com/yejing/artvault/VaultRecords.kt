package com.yejing.artvault

import kotlinx.coroutines.asContextElement
import org.json.JSONObject
import java.io.File
import java.nio.file.Files

internal val File.isSyncConflict: Boolean get() = name.contains(".sync-conflict-", ignoreCase = true)
internal val String.validRecordId: Boolean get() = isNotBlank() && all { it.isLetterOrDigit() || it == '-' || it == '_' }

/** 容错浏览允许跳过坏记录，但只接受与正式文件名一致的 ID。 */
fun readArtworkFile(file: File): Art? = readLibraryRow(file, null)

/** 同一份原文同时用于容错展示和缓存核验，避免冷启动为每个文件再次读盘。 */
internal fun readLibraryRow(file: File, onPartial: ((String) -> Unit)?): Art? = runCatching {
    if (!file.isFile || file.extension != "json" || !file.nameWithoutExtension.validRecordId ||
        Files.isSymbolicLink(file.toPath())) return null
    val obj = JSONObject(file.readBytes().strictText())
    val art = parseArt(obj)?.takeIf { it.id == file.nameWithoutExtension }
    if (onPartial != null && (art == null || runCatching {
            obj.checkArtworkShape()
            check(art.versions.size == obj.getJSONArray("versions").length())
        }.isFailure)) onPartial(file.nameWithoutExtension)
    art
}.onFailure {
    onPartial?.invoke(file.nameWithoutExtension)
    VaultLog.e("GaoCangRead", file.name, it)
}.getOrNull()

class ArtworkVerificationException internal constructor(val fileName: String, problem: VaultProblem, cause: Exception) :
    VaultFailure(problem, "无法核验稿件 $fileName，${problem.title}", cause)

/** 严格核验时保留文件上下文。Android 的 JSON 异常可能带出整个文件，禁止直接拼进提示。 */
internal inline fun <T> File.verifyArtwork(operation: String, read: () -> T): T = try {
    read()
} catch (e: Exception) {
    if (e is java.util.concurrent.CancellationException) throw e
    val problem = e.vaultProblem(VaultProblem.ART_JSON)
    val failure = ArtworkVerificationException(name, problem, e)
    VaultLog.failure(operation, failure, name)
    throw failure
}

/** 写入、回放和回收用严格读取。浏览用的容错解析会跳过坏版本，不能用来证明零引用。 */
internal fun File.jsonRecords(optional: Boolean = false, ignoreConflicts: Boolean = false): List<File> {
    if (optional && Files.notExists(toPath())) return emptyList()
    val files = listFiles() ?: throw VaultFailure(VaultProblem.IO, "无法读取目录 $name")
    return files.filter { it.extension == "json" && !(ignoreConflicts && it.isSyncConflict) }.onEach {
        if (it.isSyncConflict) throw VaultFailure(VaultProblem.CONFLICT, "存在同步冲突，请先核对 ${it.name}")
        if (!it.isFile || Files.isSymbolicLink(it.toPath())) throw VaultFailure(VaultProblem.METADATA, "无法核验 ${it.name}")
    }
}

internal fun String.checkedId(): String {
    require(validRecordId) { "无效的记录 ID" }
    return this
}

/** 容错解析可以跳过异常行，写入时不能让这些行跟着归一化消失。保留旧库缺少版本 ID 的兼容路径。 */
private fun JSONObject.checkVersions() {
    val versions = getJSONArray("versions")
    check(versions.length() > 0) { "稿件没有可用版本" }
    for (i in 0 until versions.length()) {
        val v = versions.getJSONObject(i)
        check((v.get("blob") as? String)?.validRecordId == true) { "版本原图标识无效" }
        if (!v.isNull("ext")) check((v.get("ext") as? String)?.let { it.isEmpty() || it.validRecordId } == true)
    }
}

internal fun JSONObject.checkArtworkShape() {
    verifyPart(VaultProblem.VERSION) { checkVersions() }
    for (key in listOf("character_ids", "tag_ids", "artist_ids", "world_ids")) validateStrings(key)
    for (key in listOf("world_id", "folder_id", "artist_id", "source_art_id")) {
        check(isNull(key) || get(key) is String) { "$key 引用格式异常" }
    }
    if (!isNull("artist_prices")) getJSONObject("artist_prices")
    if (!isNull("links")) verifyPart(VaultProblem.LINKS) {
        val rows = getJSONArray("links")
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            check((row.get("target_id") as? String)?.isNotBlank() == true) { "关联缺少有效目标" }
        }
    }
}

/** 一次批处理只枚举一次冲突副本。正式文件的原文仍在每次提交前独立核对。 */
internal class ArtworkChecks(val root: File) {
    /** 同步导入循环没有协程挂起点。只在本次创建期间共用目录检查，退出后恢复调用方。 */
    fun <T> run(block: () -> T): T {
        val prior = writeChecks.get()
        writeChecks.set(this)
        return try { block() } finally { writeChecks.set(prior) }
    }

    val conflicted by lazy {
        val dir = ArtworkCommands.dir(root)
        check(!Files.isSymbolicLink(dir.toPath()) && !Files.isSymbolicLink(dir.parentFile.toPath()))
        if (Files.notExists(dir.toPath())) emptySet() else checkNotNull(dir.list { _, name ->
            name.contains(".sync-conflict-", true)
        }) { "无法核验稿件目录" }.mapTo(hashSetOf()) { it.substringBefore('.').lowercase() }
    }
}

private val writeChecks = ThreadLocal<ArtworkChecks?>()
internal fun artworkChecks(root: File): kotlin.coroutines.CoroutineContext =
    writeChecks.asContextElement(ArtworkChecks(root))

internal fun canWriteArtwork(root: File, id: String): Boolean = runCatching {
    val scope = writeChecks.get() ?: ArtworkChecks(root)
    scope.root.absoluteFile == root.absoluteFile && OperationJournal.writable(root) &&
        id.validRecordId && id.lowercase() !in scope.conflicted
}.getOrDefault(false)

/** 回放和多步提交前再检查一次。新出现的同名冲突必须交给用户核对。 */
internal fun checkOperationConflicts(root: File, changes: List<FileChange>) {
    if (changes.isEmpty()) return
    val targets = changes.mapTo(hashSetOf()) { it.path.substringBeforeLast('.').lowercase() }
    val conflict = syncConflicts(root).firstOrNull { it.lowercase().substringBefore(".sync-conflict-") in targets }
    if (conflict != null) throw VaultFailure(VaultProblem.CONFLICT, "存在同步冲突，请先核对 $conflict")
}

internal fun checkedArt(raw: String, fileId: String? = null): Art {
    val obj = JSONObject(raw)
    if (fileId != null) verifyPart(VaultProblem.ART_ID) { check(obj.strOrNull("id") == fileId.checkedId()) }
    obj.checkArtworkShape()
    val art = parseArt(raw) ?: throw VaultFailure(VaultProblem.VERSION, "稿件缺少有效版本")
    verifyPart(VaultProblem.ART_ID) {
        check(obj.strOrNull("id") == art.id.checkedId() && (fileId == null || art.id == fileId))
    }
    if (obj.getJSONArray("versions").length() != art.versions.size)
        throw VaultFailure(VaultProblem.VERSION, "稿件包含无法读取的版本")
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
        if (file.absolutePath !in skipPaths) slot(checkedArt(file.readBytes().strictText()))
    }
    val dir = File(trash, "versions")
    if (Files.notExists(dir.toPath())) return
    for (file in dir.listFiles() ?: error("单版本回收记录无法读取")) {
        if (file.extension != "pending" && file.extension != "json" || file.absolutePath in skipPaths) continue
        check(!file.isSyncConflict && file.isFile && !Files.isSymbolicLink(file.toPath())) { "单版本记录异常" }
        val o = JSONObject(file.readBytes().strictText())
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
    for (f in ArtworkCommands.dir(root).jsonRecords()) add(checkedArt(f.readBytes().strictText(), f.nameWithoutExtension))
    used += rescueProtectedBlobs(root)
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
    checkVault((before.values + after.values).all { art ->
        art.versions.all { it.id.isNotBlank() } && art.versions.distinctBy { it.id }.size == art.versions.size
    }, VaultProblem.VERSION) { "存在缺失或重复的版本 ID，请先在版本管理中核对保存" }
    val images = versions(before)
    check(images == versions(after)) { "合并前后原图引用不一致" }
    for ((sha, ext) in images.keys) {
        val file = File(root, "blobs/${sha.take(2)}/$sha.${ext.checkedId()}")
        if (!file.isFile) throw VaultFailure(VaultProblem.ORIGINAL, "原图缺失，请先检查稿库")
    }

    val removed = before.keys - after.keys
    val added = after.keys - before.keys
    val moved = removed + added
    check(moved.isNotEmpty() && (removed.isEmpty() || added.isEmpty())) { "合并计划不完整" }
    val unrelated = hashSetOf<String>()
    for (f in ArtworkCommands.dir(root).jsonRecords()) {
        if (f.nameWithoutExtension in before) continue
        check(f.nameWithoutExtension !in after) { "原稿 ID 已被占用" }
        val obj = JSONObject(f.readBytes().strictText())
        obj.checkArtworkShape()
        check(obj.strOrNull("id") == f.nameWithoutExtension) { "有稿件 ID 与文件名不一致" }
        checkVault(ArtworkCommands.readLinksFromJson(obj).none { it.targetId in moved }, VaultProblem.CHANGED) {
            "预览后新增了指向来源的关联，请刷新后重试"
        }
        unrelated.add(f.nameWithoutExtension)
    }
    val trashed = hashSetOf<String>()
    visitTrashRecords(root, slot = { art ->
        checkVault(art.id !in moved && art.links.none { it.targetId in moved }, VaultProblem.LINKS) {
            "回收站仍有依赖来源稿件的记录，请先核对"
        }
        trashed.add(art.id)
    }, version = { owner, _ ->
        if (owner in moved) throw VaultFailure(VaultProblem.LINKS, "来源稿件还有已删除的版本，请先从回收站恢复或处理")
    })
    for (art in after.values) {
        checkVault(art.links.all { it.targetId in after || it.targetId in unrelated || it.targetId in trashed }, VaultProblem.LINKS) {
            "关联目标已缺失，无法安全写入"
        }
    }
    checkEntityReferences(root, before.values + after.values)
}

internal fun checkEntityReferences(root: File, arts: Collection<Art>) {
    fun checkRefs(file: String, key: String, ids: List<String>, type: String) {
        if (ids.isEmpty()) return
        val f = File(root, "meta/$file.json")
        val arr = if (f.isFile) JSONObject(f.readText()).optJSONArray(key) else null
        val valid = (0 until (arr?.length() ?: 0)).mapNotNull { arr?.optJSONObject(it)?.strOrNull("id") }.toSet()
        checkVault(ids.all { it in valid }, VaultProblem.REFERENCE) { "${type}档案已发生变化，请先核对" }
    }
    checkRefs("tags", "tags", arts.flatMap { it.tagIds }, "标签")
    checkRefs("folders", "folders", arts.mapNotNull { it.folderId }, "归档")
    checkRefs("taxonomy", "characters", arts.flatMap { it.roleIds }, "角色")
    checkRefs("taxonomy", "worlds", arts.mapNotNull { it.worldId }, "世界观")
    for (id in arts.flatMap { it.allArtistIds }.distinct()) {
        val f = File(root, "meta/artists/${id.checkedId()}.json")
        checkVault(f.isFile && JSONObject(f.readText()).strOrNull("id") == id, VaultProblem.REFERENCE) { "画师档案已发生变化，请先核对" }
    }
}
