package com.yejing.artvault

import java.io.File

/**
 * 批量操作的写盘层。两条铁律：
 * 1. 只改传入的字段，其它字段（包括别的工具写的不认识的键）原样保留 —— 先读再改再写。
 * 2. 主动删除进回收站，手机合并占操作历史一步。
 */

/** 每个字段的意图。Skip = 不动；Remove = 移除所选项；Clear = 清空全部 */
enum class FieldMode { Skip, Add, Remove, Replace, Clear }

/**
 * 批量赋值：null / Skip 一律表示「不改」。
 * 这样多选里的稿件，没勾的字段不会被顺手清空。
 */
data class AssignPatch(
    /** 世界观：null = 不改；"" = 清空世界观 */
    val worldId: String? = null,
    /** 归档文件夹：null = 不改；"" = 清成未分类 */
    val folderId: String? = null,
    val roleMode: FieldMode = FieldMode.Skip,
    val roleIds: List<String> = emptyList(),
    val tagMode: FieldMode = FieldMode.Skip,
    val tags: List<String> = emptyList(),
    val artist: String? = null,
    /** 批量设合作画师（非 null 时优先于 [artist]，空列表表示清空画师） */
    val artists: List<String>? = null,
    /**
     * 「自制」标记。null = 不动这个键；false = 明确清掉（选了具体画师 / 手动画回普通稿）。
     *
     * 不写这条的后果：把一批「自制」稿赋成某个画师后，`self_made` 还留在 JSON 里，
     * 变成「有画师又自称自制」的自相矛盾状态（详见 Art.selfMade 的注释）。
     */
    val selfMade: Boolean? = null,
    val platform: String? = null,
    /** 改日期视为人工确认，不再标「推断」 */
    val receivedAt: String? = null,
    val priceTotal: Long? = null,
) {
    val hasRoleChange: Boolean
        get() = when (roleMode) {
            FieldMode.Skip -> false
            FieldMode.Add, FieldMode.Remove -> roleIds.isNotEmpty()
            FieldMode.Replace, FieldMode.Clear -> true
        }

    val hasTagChange: Boolean
        get() = when (tagMode) {
            FieldMode.Skip -> false
            FieldMode.Add, FieldMode.Remove -> tags.any { it.isNotBlank() }
            FieldMode.Replace, FieldMode.Clear -> true
        }

    val isEmpty: Boolean
        get() = worldId == null && folderId == null && !hasRoleChange &&
            !hasTagChange && artist == null && artists == null && selfMade == null &&
            platform == null && receivedAt == null && priceTotal == null
}

data class MergeResult(
    val ok: Boolean,
    val versions: Int = 0,
    val mergedIn: Int = 0,
    val error: String? = null,
    val problem: VaultProblem? = null,
    val trace: String? = null,
)

data class DeleteResult(
    val ok: Boolean,
    val moved: Int = 0,
    val error: String? = null,
)

// ── 入口（实现已收进 ArtworkCommands）──────────────────────────────────
// 保留这些顶层函数只是为了让 UI 不用改签名；真正的读写、归一、校验
// 全部在 ArtworkCommands 里，meta/artworks/*.json 只从那里写。

/** 批量赋值：只改 patch 里给了值的字段，没勾的保持原样 */
suspend fun assignBatch(
    root: File,
    ids: List<String>,
    patch: AssignPatch,
    artists: ArtistBook,
    tags: TagBook,
    tax: Taxonomy? = null,
    onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
): Int = ArtworkCommands.assign(root, ids, patch, artists, tags, tax, onProgress)

/** 无冲突时可直接合并，存在多笔价格或关系歧义时必须经过预览选择。 */
suspend fun mergeArts(
    root: File,
    ids: List<String>,
    primaryId: String,
    tax: Taxonomy? = null,
    onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
): MergeResult = runCatching {
    mergeArts(root, previewMerge(root, ids, primaryId), MergeChoices(), tax, onProgress)
}.getOrElse { MergeResult(false, error = it.message ?: "无法核验合并资料", problem = it.vaultProblem()) }

/** 删除整槽：JSON 进回收站，图片永不动 */
suspend fun deleteArts(
    root: File,
    ids: List<String>,
    onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
): DeleteResult = ArtworkCommands.delete(root, ids, onProgress)
