package com.yejing.artvault.browse

import com.yejing.artvault.*

// 只有明确选择「清空」才删除全部。取消最后一项勾选不构成覆盖。
fun effectiveSelectionMode(mode: FieldMode, picked: Collection<String>): FieldMode =
    if (picked.isEmpty() && mode != FieldMode.Clear) FieldMode.Skip else mode

data class BatchPreview(val additions: Int, val overwrites: List<Art>, val unchanged: Int, val clearedShares: Int = 0) {
    val changes get() = additions + overwrites.size
    val summary get() = "新增 $additions · 覆盖或移除 ${overwrites.size} · 不变 $unchanged" +
        if (clearedShares > 0) " · $clearedShares 件将清除原合作分账" else ""
}

// 预览只解析已有引用，真实写入时才由命令层 ensure 新名字。
fun AssignPatch.preview(targets: List<Art>, artistsBook: ArtistBook, tagBook: TagBook): BatchPreview {
    val artistNames = artists ?: artist?.let { listOf(it) }
    val artistKeys = if (selfMade == true) emptyList() else artistNames
        ?.map(String::trim)?.filter(String::isNotEmpty)?.map { artistsBook.byName(it)?.id ?: "new:$it" }?.distinct()
    val tagKeys = tags.map(String::trim).filter(String::isNotEmpty).map { tagBook.byName(it)?.id ?: "new:$it" }.distinct()
    val overwritten = mutableListOf<Art>()
    var additions = 0
    var clearedShares = 0
    for (a in targets) {
        var changed = false
        var replaces = false
        fun check(old: Any?, next: Any?, filled: Boolean = old != null) {
            if (old != next) { changed = true; if (filled) replaces = true }
        }
        fun group(old: List<String>, keys: List<String>, mode: FieldMode) {
            val next = when (mode) {
                FieldMode.Skip -> return
                FieldMode.Add -> (old + keys).distinct()
                FieldMode.Remove -> old - keys.toSet()
                FieldMode.Replace -> keys.distinct()
                FieldMode.Clear -> emptyList()
            }
            check(old, next, old.isNotEmpty() && mode != FieldMode.Add)
        }
        worldId?.let { check(a.worldId, it.ifBlank { null }) }
        folderId?.let { check(a.folderId, it.ifBlank { null }) }
        if (hasRoleChange) group(a.roleIds, roleIds, roleMode)
        if (hasTagChange) group(a.tagIds, tagKeys, tagMode)
        receivedAt?.let { check(a.receivedAt, it); if (a.dateGuessed) changed = true }
        artistKeys?.let {
            group(a.allArtistIds, it, FieldMode.Replace)
        }
        selfMade?.let { check(a.selfMade, it, a.selfMade) }
        if (a.kind == ArtKind.Artwork) {
            if (a.artistPrices.isNotEmpty() && (
                    (artistKeys != null && a.allArtistIds.toSet() != artistKeys.toSet()) ||
                    (priceTotal != null && priceTotal != a.priceTotal) || selfMade == true
                )) {
                clearedShares++
                replaces = true
            }
            priceTotal?.let { check(a.priceTotal, it) }
            platform?.let { check(a.platform, it, a.platform.isNotBlank()) }
        }
        if (replaces) overwritten.add(a) else if (changed) additions++
    }
    return BatchPreview(additions, overwritten, targets.size - additions - overwritten.size, clearedShares)
}
