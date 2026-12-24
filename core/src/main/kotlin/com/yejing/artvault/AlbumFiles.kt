package com.yejing.artvault

import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/** 只有在预览中出现过且内容未变化的相册文件才能覆盖或删除。 */
data class AlbumStamp(val size: Long, val modified: Long, val digest: String)

fun fileDigest(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

fun albumStamp(file: File): AlbumStamp {
    check(file.isFile && !Files.isSymbolicLink(file.toPath())) { "无法核验相册文件 ${file.name}" }
    val size = file.length()
    val mtime = file.lastModified()
    val hash = fileDigest(file)
    check(file.isFile && size == file.length() && mtime == file.lastModified()) { "相册文件已变化" }
    return AlbumStamp(size, mtime, hash)
}

const val ALBUM_DIR = "相册"

/** 同步清单是普通文件，必须像新输入一样验证相对路径。 */
fun albumFile(root: File, path: String): File {
    val parts = path.replace('\\', '/').split('/')
    require(parts.size >= 2 && parts.first() == ALBUM_DIR && parts.none {
        it.isBlank() || it.startsWith('.') || ':' in it || it.startsWith("~syncthing", true) ||
            it.contains(".sync-conflict-", true)
    }) { "相册清单中有无效路径" }
    var target = root
    for (part in parts) {
        target = File(target, part)
        check(!Files.isSymbolicLink(target.toPath())) { "相册路径中有链接" }
    }
    val base = root.canonicalFile.toPath().resolve(ALBUM_DIR)
    check(target.canonicalFile.toPath().startsWith(base)) { "相册目标不在导出目录" }
    return target
}

fun albumPaths(root: File, directory: String? = null): List<String> {
    val parent = if (directory == null) File(root, ALBUM_DIR) else albumFile(root, "$ALBUM_DIR/$directory")
    if (Files.notExists(parent.toPath())) return emptyList()
    check(!Files.isSymbolicLink(parent.toPath()) && parent.isDirectory) { "相册目录不可用" }
    return parent.walkTopDown()
        .onEnter { it == parent || !it.name.startsWith('.') && !Files.isSymbolicLink(it.toPath()) }
        .onFail { _, _ -> error("无法完整读取相册目录") }
        .filter { it.isFile && !it.name.startsWith('.') && !it.name.startsWith("~syncthing", true) &&
            !it.name.endsWith(".tmp", true) && !it.isSyncConflict && !Files.isSymbolicLink(it.toPath()) }
        .map { it.relativeTo(root).invariantSeparatorsPath }
        .onEach { albumFile(root, it) }
        .sorted().toList()
}

@ConsistentCopyVisibility
data class AlbumManifest private constructor(
    val root: File,
    private val raw: String?,
    val entries: Map<String, String>,
) {
    private val file get() = File(root, "meta/mirror.json")

    fun current(): Boolean = runCatching {
        if (raw == null) Files.notExists(file.toPath()) else file.readText() == raw
    }.getOrDefault(false)

    fun replace(next: Map<String, String>): Boolean = runCatching {
        check(!OperationJournal.recoveryPending(root) && file.canUpdateMetadata() && current())
        if (next == entries) return true
        val o = JSONObject()
        next.forEach { (k, path) ->
            albumFile(root, path)
            o.put(k, path)
        }
        writeJsonChecked(file, o, raw, durable = true)
    }.getOrDefault(false)

    companion object {
        fun load(root: File): AlbumManifest {
            val f = File(root, "meta/mirror.json")
            if (Files.notExists(f.toPath())) return AlbumManifest(root, null, emptyMap())
            check(!Files.isSymbolicLink(f.toPath())) { "相册清单路径异常" }
            val text = f.readText()
            val obj = JSONObject(text)
            val entries = linkedMapOf<String, String>()
            obj.keys().forEach { key ->
                val path = (obj.get(key) as? String)?.replace('\\', '/')
                check(!path.isNullOrBlank() && key.isNotBlank()) { "相册清单无法解析" }
                albumFile(root, path)
                entries[key] = path
            }
            return AlbumManifest(root, text, entries)
        }
    }
}

/** 角色、文件夹会参与命名。即使稿件本身没有变化，表被替换后也必须重新核对。 */
data class AlbumState(val arts: List<Art>, val taxonomy: String?, val folders: String?)

data class AlbumSources(val arts: List<Art>, val tax: Taxonomy, val folders: FolderBook) {
    val state = AlbumState(arts, tax.document?.text, folders.document?.text)
}

/** 重新读取来源，绝不以容错浏览的空列表证明某一项已经删除。 */
fun albumSources(root: File): AlbumSources {
    check(!OperationJournal.recoveryPending(root)) { "存在未恢复的写入，请重新打开稿库" }
    check(syncConflicts(root).isEmpty()) { "检测到同步冲突，请先在体检中核对" }
    val tax = Taxonomy(File(root, "meta/taxonomy.json")).load()
    val folders = FolderBook.load(root)
    check(tax.document?.valid == true && folders.document?.valid == true) { "请先核对角色与文件夹记录" }
    val arts = verifiedArtworks(root)
    val folderIds = folders.all.mapTo(hashSetOf()) { it.id }
    val roles = tax.roles.mapTo(hashSetOf()) { it.id }
    check(arts.all { (it.folderId == null || it.folderId in folderIds) && roles.containsAll(it.roleIds) }) {
        "角色或文件夹尚未同步完整，请先核对稿库"
    }
    return AlbumSources(arts, tax, folders)
}
