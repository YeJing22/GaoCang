package com.yejing.artvault

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** 旧快照可能比损坏稿件少版本。恢复后，无法归属的原图不能突然变为可清理。 */
private const val PROTECTION = "rescue-protection"

internal fun rescueProtectedBlobs(root: File): Set<String> = buildSet {
    val local = File(root, ".artvault")
    if (Files.notExists(local.toPath(), NOFOLLOW_LINKS)) return@buildSet
    val dir = File(local.safeDirectory(), PROTECTION)
    if (Files.notExists(dir.toPath(), NOFOLLOW_LINKS)) return@buildSet
    for (file in dir.safeDirectory().jsonRecords()) {
        val data = JSONObject(file.readBytes().strictText())
        check(data.getInt("version") == 1 && data.strOrNull("id") == file.nameWithoutExtension)
        val hashes = data.getJSONArray("keep")
        val list = (0 until hashes.length()).map { hashes.getString(it).checkedId() }
        check(list.isNotEmpty() && data.strOrNull("digest") == list.joinToString("\n").toByteArray().recordDigest())
        addAll(list)
    }
}

/** 保护其他候选、坏原文可辨认的原图，以及目前无人认领的原图和缩略图。只加保护，不移动文件。 */
internal fun preserveRescueBlobs(root: File, opId: String, write: RescueWrite, known: Set<String>) {
    val id = write.guard.id
    val selected = checkedArt(write.after.strictText(), id).versions.mapTo(hashSetOf()) { it.blob }
    val accounted = selected.toMutableSet()
    for (file in ArtworkCommands.dir(root).jsonRecords()) {
        if (file.nameWithoutExtension == id) continue
        val art = runCatching { checkedArt(file.readBytes().strictText(), file.nameWithoutExtension) }.getOrNull()
        art?.versions?.forEach { accounted += it.blob }
    }
    val hold = known.toMutableSet()
    val raw = write.before.toString(Charsets.UTF_8)
    Regex("[0-9a-fA-F]{64}").findAll(raw).forEach { hold.add(it.value.lowercase()) }
    runCatching { parseArt(raw) }.getOrNull()?.versions?.forEach { if (it.blob.validRecordId) hold += it.blob }
    fun inspect(dir: File) {
        if (Files.notExists(dir.toPath(), NOFOLLOW_LINKS)) return
        for (item in checkNotNull(dir.safeDirectory().listFiles())) {
            if (item.name == ".staging") continue
            check(!Files.isSymbolicLink(item.toPath()))
            if (item.isDirectory) inspect(item)
            else {
                val hash = item.name.substringBefore('.')
                if (hash.validRecordId && hash !in accounted) hold += hash
            }
        }
    }
    inspect(File(root, "blobs"))
    inspect(File(root, "thumbs"))
    hold.removeAll(selected)
    hold.removeAll(rescueProtectedBlobs(root))
    if (hold.isEmpty()) return
    val list = hold.sorted()
    val data = JSONObject().put("version", 1).put("id", opId).put("keep", JSONArray(list))
        .put("digest", list.joinToString("\n").toByteArray().recordDigest())
    val dir = root.createChildDirectory(".artvault").createChildDirectory(PROTECTION)
    val file = File(dir, "$opId.json")
    check(!file.exists() && writeJsonAtomic(file, data, durable = true) && rescueProtectedBlobs(root).containsAll(hold)) {
        "未能保护待核对的原图，本次恢复已停止"
    }
}
