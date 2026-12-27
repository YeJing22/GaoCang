package com.yejing.artvault

import org.json.JSONException
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.util.concurrent.CancellationException

enum class ProblemCategory(val label: String) {
    INPUT("操作提示"), ENVIRONMENT("设备与权限"), INTEGRITY("稿库核验"),
    RECOVERY("写入恢复"), UNKNOWN("其他异常"),
}

/** 供单次故障反馈复用。禁止拼接 message，JSON 和文件异常可能包含整条稿件或本机路径。 */
fun Throwable.diagnosticTrace(): String = buildString {
    for (cause in generateSequence(this@diagnosticTrace) { it.cause }.take(3)) {
        appendLine(cause.javaClass.name)
        if (cause is JSONException) {
            when {
                cause.message?.endsWith("of type java.lang.String cannot be converted to JSONObject") == true ->
                    appendLine("应为 JSON 对象，读到字符串")
                cause.message?.startsWith("End of input") == true -> appendLine("JSON 内容不完整")
            }
        }
        for (frame in cause.stackTrace.take(12)) appendLine("  at $frame")
        cause.suppressed.take(2).forEach { appendLine("  suppressed ${it.javaClass.name}") }
    }
}.trimEnd().take(3800)

/** 编号供用户反馈和日志检索使用。文案可以调整，编号不随枚举顺序或语言变化。 */
enum class VaultProblem(val code: String, val title: String, val category: ProblemCategory) {
    ART_JSON("GC-1001", "稿件记录无法解析", ProblemCategory.INTEGRITY),
    ART_ID("GC-1002", "稿件编号与文件名不符", ProblemCategory.INTEGRITY),
    VERSION("GC-1003", "版本记录异常", ProblemCategory.INTEGRITY),
    COUNT("GC-1004", "稿件数量不一致", ProblemCategory.INTEGRITY),
    METADATA("GC-1101", "资料未能核验", ProblemCategory.INTEGRITY),
    REFERENCE("GC-1102", "找不到引用的档案", ProblemCategory.INTEGRITY),
    ORIGINAL("GC-1201", "原图缺失", ProblemCategory.INTEGRITY),
    THUMBNAIL("GC-1202", "缩略图缺失", ProblemCategory.INTEGRITY),
    SIZE("GC-1301", "版本尺寸不符", ProblemCategory.INPUT),
    PRICE("GC-1302", "价格需要核对", ProblemCategory.INPUT),
    DATE("GC-1303", "日期需要核对", ProblemCategory.INPUT),
    NAME("GC-1304", "档案名称重复", ProblemCategory.INPUT),
    FOLDER("GC-1305", "类型或归档需要核对", ProblemCategory.INPUT),
    RELATION("GC-1306", "关联需要核对", ProblemCategory.INPUT),
    ACCESS("GC-2001", "没有文件访问权限", ProblemCategory.ENVIRONMENT),
    SPACE("GC-2002", "存储空间不足", ProblemCategory.ENVIRONMENT),
    WRITE("GC-2003", "文件写入失败", ProblemCategory.ENVIRONMENT),
    IO("GC-2004", "文件访问失败", ProblemCategory.ENVIRONMENT),
    LINKS("GC-3001", "稿件关联无法核验", ProblemCategory.INTEGRITY),
    CHANGED("GC-3002", "合并资料已变化", ProblemCategory.INPUT),
    CONFLICT("GC-4001", "存在同步冲突", ProblemCategory.INTEGRITY),
    RECOVERY("GC-5001", "上次操作尚未恢复", ProblemCategory.RECOVERY),
    BACKUP("GC-6001", "备份未能核验", ProblemCategory.INTEGRITY),
    RESCUE("GC-6002", "恢复来源未能核验", ProblemCategory.INTEGRITY),
    STALE_RESCUE("GC-6003", "恢复资料已变化", ProblemCategory.INPUT),
    PROTECTION("GC-6004", "原图保护记录未能核验", ProblemCategory.INTEGRITY),
    UNKNOWN("GC-9001", "操作遇到未知异常", ProblemCategory.UNKNOWN),
}

open class VaultFailure(
    val problem: VaultProblem, message: String, cause: Throwable? = null,
) : IllegalStateException(message, cause)

/** 先使用出错位置提供的类型。只在 I/O 异常上识别系统错误码，绝不解析 JSON 原文或中文提示。 */
fun Throwable.vaultProblem(fallback: VaultProblem = VaultProblem.UNKNOWN): VaultProblem {
    var result = fallback
    for (cause in generateSequence(this) { it.cause }.take(8)) {
        when (cause) {
            is VaultFailure -> return cause.problem
            is java.nio.charset.CharacterCodingException -> return if (fallback == VaultProblem.ART_JSON)
                VaultProblem.ART_JSON else VaultProblem.METADATA
            is SecurityException, is AccessDeniedException -> return VaultProblem.ACCESS
            is IOException -> {
                val reason = cause.message.orEmpty()
                if ("ENOSPC" in reason || "No space left on device" in reason) return VaultProblem.SPACE
                if ("EACCES" in reason || "EPERM" in reason) return VaultProblem.ACCESS
                if (result != VaultProblem.WRITE) result = VaultProblem.IO
            }
            is JSONException -> if (result == VaultProblem.UNKNOWN) result = VaultProblem.METADATA
        }
    }
    return result
}

internal inline fun <T> verifyPart(problem: VaultProblem, block: () -> T): T = try {
    block()
} catch (e: Exception) {
    if (e is CancellationException || e is VaultFailure) throw e
    val classified = e.vaultProblem(problem)
    throw VaultFailure(classified, classified.title, e)
}

internal inline fun checkVault(condition: Boolean, problem: VaultProblem, reason: () -> String) {
    if (!condition) throw VaultFailure(problem, reason())
}

internal fun healthProblem(kind: String): VaultProblem = when (kind) {
    "资料未能核验" -> VaultProblem.METADATA
    "同步冲突" -> VaultProblem.CONFLICT
    "文件名与 id 不一致" -> VaultProblem.ART_ID
    "稿件文件数与解析数不一致" -> VaultProblem.COUNT
    "没有主图", "多个主图", "版本缺少 id", "版本 id 重复", "版本缺少 blob" -> VaultProblem.VERSION
    "原图缺失" -> VaultProblem.ORIGINAL
    "缩略图缺失" -> VaultProblem.THUMBNAIL
    "版本尺寸不符" -> VaultProblem.SIZE
    "日期解析失败" -> VaultProblem.DATE
    "价格为负", "非稿件带价格" -> VaultProblem.PRICE
    "画师名字重复", "标签名字重复" -> VaultProblem.NAME
    "归档与类型不符", "未知 kind", "系统归档标记未知" -> VaultProblem.FOLDER
    "单向关联待补齐", "角色关系悬空" -> VaultProblem.RELATION
    "关联目标在回收站" -> VaultProblem.REFERENCE
    else -> if (kind.endsWith("引用悬空")) VaultProblem.REFERENCE else VaultProblem.UNKNOWN
}
