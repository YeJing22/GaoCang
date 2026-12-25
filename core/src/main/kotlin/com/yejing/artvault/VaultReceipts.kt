package com.yejing.artvault

import java.io.File

fun readSavedArt(root: File, id: String): Art? = runCatching {
    parseArt(artworkFile(root, id).readText())?.takeIf { it.id == id }
}.getOrNull()

// 只记录本次导入结束时的实收快照，之后编辑稿件不会改变这份对账结果。
data class ReceiptLine(
    val id: String, val title: String, val versions: Int, val price: Long?,
    val counted: Boolean, val shares: List<Pair<String, Long?>>,
) {
    val shareMismatch get() = price != null && shares.isNotEmpty() && shares.all { it.second != null } &&
        shares.sumOf { it.second ?: 0L } != price
}

class ImportReceipt(
    val result: ImportResult, val entered: Long?, val lines: List<ReceiptLine>,
) {
    val unread = result.done - lines.size
    val total = lines.filter { it.counted }.mapNotNull { it.price }.takeIf { it.isNotEmpty() }?.sum()
    val unpriced = lines.count { it.counted && it.price == null }
    val mismatch = unread == 0 && entered != null && total != entered
    val warning = unread > 0 || mismatch || lines.any { it.shareMismatch }

    fun summary(hidden: Boolean): String = buildList {
        add("已建档 ${result.done} 件")
        if (result.versions > 0) add("${result.versions} 版")
        if (total != null) add(if (hidden) "¥****" else if (unread > 0) "已核实 ¥$total" else "合计 ¥$total")
        if (unpriced > 0) add("$unpriced 件未记价")
        if (result.skipped > 0) add("跳过 ${result.skipped} 张")
        if (result.failed > 0) add("失败 ${result.failed} 张")
        if (result.retainedDuplicates > 0) add("保留 ${result.retainedDuplicates} 个未清理的旧版本")
        if (warning) add("请核对明细")
    }.joinToString(" · ")

    companion object {
        fun load(root: File, result: ImportResult, entered: Long?, artists: ArtistBook): ImportReceipt {
            val names = artists.all.associate { it.id to it.name }
            val lines = result.createdIds.distinct().mapNotNull { id ->
                val art = readSavedArt(root, id) ?: return@mapNotNull null
                val shares = if (art.counted && art.allArtistIds.size > 1) art.allArtistIds.map {
                    (names[it] ?: "画师档案缺失") to art.artistShareFor(it)
                } else emptyList()
                ReceiptLine(id, art.title, art.versions.size, art.priceTotal, art.counted, shares)
            }
            return ImportReceipt(result, entered, lines)
        }

        /** 文件夹批量扫描结果转入库明细：零成功返回 null，避免误指向上一批。 */
        fun fromFolderBatch(root: File, result: FolderBatchResult, artists: ArtistBook): ImportReceipt? {
            if (result.createdIds.isEmpty()) return null
            val ir = ImportResult(
                done = result.done,
                versions = 0,
                skipped = result.skipped,
                failed = result.failed,
                firstError = result.firstError,
                createdIds = result.createdIds,
            )
            return load(root, ir, entered = null, artists = artists)
        }
    }
}
