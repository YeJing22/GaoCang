package com.yejing.artvault

import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 单文件救援只发布一次原子替换，绝不写入五步历史。字符串操作历史不能表示非法 UTF-8。
 * 原始字节已经随恢复前的 ZIP 备份保存。日志只用于发现中断，不能提供任意写入路径或内容。
 */
internal class RescueWrite(
    val guard: RepairGuard,
    val before: ByteArray,
    val after: ByteArray,
    val rollback: Boolean,
) {
    fun validate(root: File) {
        check(guard.before != guard.after && before.recordDigest() == guard.before && after.recordDigest() == guard.after)
        val id = guard.id.checkedId()
        check(rescueTarget(root, id).readRescueBytes().contentEquals(before)) { "文件已变化，请重新体检" }
        if (rollback) {
            checkedArt(before.strictText(), id)
            requireBrokenRecord(after, id)
        } else {
            requireBrokenRecord(before, id)
            checkDependencies(root, checkedArt(after.strictText(), id))
        }
    }

    fun marker(opId: String): String = JSONObject()
        .put("type", "artwork-rescue-v1").put("id", opId).put("art_id", guard.id)
        .put("before_sha", guard.before).put("after_sha", guard.after)
        .put("rollback", rollback).toString()

    /** 失败时只还原明确属于本次操作的输出。必须精确还原，不能把坏编码替换成 U+FFFD。 */
    fun reverse() = RescueWrite(RepairGuard(guard.id, guard.after, guard.before), after, before, !rollback)
}

/** 调用方已经持有写锁。替换前再核对一次原件，禁止先移走原件或退化成复制覆盖。 */
internal fun replaceRescueBytes(root: File, write: RescueWrite) {
    val id = write.guard.id
    val file = rescueTarget(root, id)
    val tmp = File(file.parentFile, "$id.${newId()}.tmp")
    check(tmp.createNewFile())
    try {
        tmp.outputStream().use { it.write(write.after); it.fd.sync() }
        check(tmp.readRescueBytes().contentEquals(write.after)) { "救援临时文件写入不完整" }
        check(canWriteArtwork(root, id) && rescueTarget(root, id).readRescueBytes().contentEquals(write.before)) {
            "原文件已变化，已停止替换"
        }
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        check(file.readRescueBytes().contentEquals(write.after)) { "无法确认恢复后的文件" }
    } finally {
        if (tmp.exists()) tmp.delete()
    }
}

internal fun isRescueMarker(file: File): Boolean =
    file.name.matches(Regex("""rescue-[0-9A-HJKMNP-TV-Z]{26}\.json"""))

/** 断电后只可能是替换前或替换后。遇到第三种状态时保留现场，不做猜测性写入。 */
internal fun verifyRescueMarker(root: File, marker: File, text: String): String {
    check(isRescueMarker(marker))
    val journal = checkNotNull(marker.parentFile).safeDirectory()
    checkNotNull(journal.parentFile).safeDirectory()
    check(journal.jsonRecords() == listOf(marker)) { "存在其他待核验的写入" }
    check(syncConflicts(root).isEmpty()) { "存在同步冲突，保留救援记录" }
    val plan = JSONObject(text)
    check(plan.strOrNull("type") == "artwork-rescue-v1" && plan.strOrNull("id") == marker.nameWithoutExtension)
    val id = checkNotNull(plan.strOrNull("art_id")).checkedId()
    val before = plan.getString("before_sha")
    val after = plan.getString("after_sha")
    check(before != after && listOf(before, after).all { it.matches(Regex("[a-f0-9]{64}")) })
    val bytes = rescueTarget(root, id).readRescueBytes()
    val current = bytes.recordDigest()
    check(current == before || current == after) { "发现其他版本，保留救援记录" }
    val isBroken = (current == after) == plan.getBoolean("rollback")
    if (isBroken) requireBrokenRecord(bytes, id)
    else checkDependencies(root, checkedArt(bytes.strictText(), id), verifyingWrite = true)
    check(rescueTarget(root, id).readRescueBytes().contentEquals(bytes)) { "稿件在核验时发生变化" }
    return id
}
