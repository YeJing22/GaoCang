package com.yejing.artvault

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File

// 只记录本次导入结束时的实收快照，之后编辑稿件不会改变这份对账结果。
internal data class ReceiptLine(
    val id: String, val title: String, val versions: Int, val price: Long?,
    val counted: Boolean, val shares: List<Pair<String, Long?>>,
) {
    val shareMismatch get() = price != null && shares.isNotEmpty() && shares.all { it.second != null } &&
        shares.sumOf { it.second ?: 0L } != price
}

internal class ImportReceipt(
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

@Composable
internal fun ImportReceiptDialog(receipt: ImportReceipt, dismiss: () -> Unit) {
    val hidden = LocalHidePrices.current
    fun amount(price: Long?) = when {
        price == null -> "未记价"
        hidden -> "¥****"
        else -> "¥$price"
    }
    AlertDialog(
        onDismissRequest = dismiss, containerColor = CardBg,
        title = { Text("入库时的金额明细", color = Paper, style = T.titleSm) },
        text = {
            Column {
                Text(receipt.summary(hidden), color = Accent, style = T.bodySm)
                if (receipt.unread > 0) Text("${receipt.unread} 件无法读取，合计仅含已核实稿件", color = Warn)
                if (receipt.mismatch) Text("与填写的 ${amount(receipt.entered)} 不一致，请检查失败项", color = Warn)
                receipt.result.firstError?.let { Text(it, style = T.micro, color = Warn) }
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    itemsIndexed(receipt.lines, key = { _, item -> item.id }) { index, item ->
                        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = OutlineSoft)
                        Row(Modifier.fillMaxWidth()) {
                            Text("${index + 1}. ${item.title.ifBlank { "未命名" }} · ${item.versions} 版",
                                Modifier.weight(1f), style = T.bodySm, color = Paper)
                            Text(if (item.counted) amount(item.price) else "非稿件", color = Paper, style = T.bodySm)
                        }
                        if (item.shares.isNotEmpty()) Text(item.shares.joinToString(" · ") { (name, price) ->
                            "$name ${amount(price)}"
                        }, color = Muted, style = T.micro)
                        if (item.shareMismatch) Text("分账与本件金额不一致", color = Warn, style = T.micro)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text("完成", color = Accent) } },
    )
}
