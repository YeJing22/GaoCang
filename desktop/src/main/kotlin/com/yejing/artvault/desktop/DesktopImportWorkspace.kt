@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.yejing.artvault.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.*
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
private fun ImportThumbnail(file: File, modifier: Modifier) {
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, file) {
        value = DesktopImages.importPreview(file)
    }
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(CHigh), contentAlignment = Alignment.Center) {
        bitmap?.let { Image(it, file.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
    }
}

@Composable
private fun ColumnScope.ArrangeImports(plan: DesktopImportPlan) {
    var trying by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    val order = plan.order
    val grouping = plan.grouping
    val numbers = remember(grouping) {
        grouping.groups(order).flatMapIndexed { idx, group -> List(group.size) { idx + 1 } }
    }
    LaunchedEffect(trying, order) {
        if (!trying) return@LaunchedEffect
        val suggestion = withContext(Dispatchers.IO) {
            suggestGrouping(order.map {
                ensureActive()
                val file = plan.files[it]
                val size = DesktopImages.readBlobSize(file)
                FrameHint(file.name, size?.first ?: 0, size?.second ?: 0)
            })
        }
        if (suggestion != null) plan.changeGrouping(suggestion)
        feedback = if (suggestion == null) "没有找到同尺寸、同名的相邻差分，已保留原分组" else "已试分为 ${suggestion.works} 件，请核对每件的首张图"
        trying = false
    }
    fun setGrouping(next: ImportGrouping) {
        trying = false
        feedback = null
        plan.changeGrouping(next)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        DChip("每张一件", grouping.works == order.size) { setGrouping(ImportGrouping.separate(order.size)) }
        DChip("合为一件", grouping.works == 1) { setGrouping(ImportGrouping.together(order.size)) }
        DChip(if (trying) "正在核对尺寸…" else "按文件名试分") { trying = true }
    }
    Text(feedback ?: "点击「并入上一件」合并相邻版本，也可调整图片顺序。", color = Muted, fontSize = 12.sp,
        modifier = Modifier.padding(vertical = 10.dp))
    val scroll = rememberLazyListState()
    Box(Modifier.fillMaxWidth().heightIn(max = 426.dp).weight(1f, fill = false)) {
        LazyColumn(Modifier.fillMaxWidth().padding(end = 10.dp), state = scroll, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(order, key = { _, idx -> idx }) { pos, idx ->
                val file = plan.files[idx]
                val first = pos in grouping.cuts
                Row(
                    modifier = Modifier.fillMaxWidth().background(if (first) Accent.copy(alpha = 0.08f) else CHigh.copy(alpha = 0.35f), RoundedCornerShape(10.dp)).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    ImportThumbnail(file, Modifier.size(48.dp))
                    Column(Modifier.weight(1f)) {
                        Text("第 ${numbers[pos]} 件 · " + if (first) "主图" else "版本 ${pos - grouping.boundaries[numbers[pos] - 1] + 1}",
                            color = if (first) Accent else Muted, fontSize = 12.sp)
                        Text(file.name, fontSize = 13.sp, color = Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (pos > 0) DChip(if (first) "并入上一件" else "拆为新作品", !first) { setGrouping(grouping.toggle(pos)) }
                    fun move(delta: Int) {
                        trying = false
                        feedback = null
                        plan.move(pos, pos + delta)
                    }
                    DButton("上移", { move(-1) }, enabled = pos > 0, compact = true)
                    DButton("下移", { move(1) }, enabled = pos < order.lastIndex, compact = true)
                }
            }
        }
        Box(Modifier.matchParentSize()) { DVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight()) }
    }
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        DButton("返回", { trying = false; plan.arranging = false })
        Spacer(Modifier.weight(1f))
        DButton("填写 ${grouping.works} 件", { plan.grouped = true; plan.arranging = false }, primary = true, enabled = !trying)
    }
}

@Composable
internal fun ColumnScope.DesktopImportBody(state: DesktopVaultState, plan: DesktopImportPlan, target: Art?, dismiss: () -> Unit) {
    if (plan.arranging) {
        ArrangeImports(plan)
        return
    }
    val mode = plan.mode
    val files = plan.files
    val appending = !plan.grouped && mode == DesktopImportMode.AppendToSelected
    if (plan.grouped) {
        val nav = rememberLazyListState()
        LaunchedEffect(plan.page) {
            if (nav.layoutInfo.visibleItemsInfo.none { it.index == plan.page }) nav.scrollToItem(plan.page)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            DChip("调整分组") { plan.arranging = true }
            LazyRow(Modifier.weight(1f), nav, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                items(plan.grouping.works) { i ->
                    DChip("第 ${i + 1} 件", plan.page == i) { plan.select(i) }
                }
            }
            DChip("返回整批填写") { plan.grouped = false }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("第 ${plan.page + 1} / ${plan.grouping.works} 件  ·  ${plan.previews.size} 版", color = Accent, fontSize = 13.sp, modifier = Modifier.weight(1f))
            DButton("沿用上一件的画师、分类和标签", plan::copyPrevious, enabled = plan.page > 0, compact = true)
            DButton("上一件", { plan.select(plan.page - 1) }, enabled = plan.page > 0, compact = true)
            DButton("下一件", { plan.select(plan.page + 1) }, enabled = plan.page < plan.grouping.works - 1, compact = true)
        }
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DChip(if (files.size > 1) "每张一件 · 均摊" else "新作品", mode == DesktopImportMode.Separate) { plan.mode = DesktopImportMode.Separate }
            if (files.size > 1) {
                DChip("合为多版本", mode == DesktopImportMode.MultiVersion) { plan.mode = DesktopImportMode.MultiVersion }
                DChip("分组并逐件填写") { plan.arranging = true }
            }
            if (target != null) DChip("追加到现有稿件", appending) { plan.mode = DesktopImportMode.AppendToSelected }
        }
        if (appending && target != null) {
            Text("追加到「${target.title.ifBlank { "未命名" }}」 · 原有 ${target.versions.size} 版", color = Accent, fontSize = 13.sp)
        }
    }
    Spacer(Modifier.height(12.dp))
    key(plan.current) {
        val scroll = rememberScrollState()
        Box(Modifier.fillMaxWidth().heightIn(max = 448.dp).weight(1f, fill = false)) {
            Column(Modifier.padding(end = 12.dp).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(plan.previews) { file ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(78.dp)) {
                            ImportThumbnail(file, Modifier.size(72.dp))
                            Text(file.name, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (!appending) DesktopImportFields(state, plan)
            }
            Box(Modifier.matchParentSize()) { DVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight()) }
        }
    }
    val issue = plan.problem()
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (issue != null) {
            DChip("第 ${issue.first + 1} 件 · ${issue.second}", true, accentColor = Warn) { plan.select(issue.first) }
        }
        Spacer(Modifier.weight(1f))
        DButton("取消", dismiss)
        DButton(if (plan.grouped) "全部入库 · ${plan.grouping.works} 件" else "开始入库", onClick = {
            val done: (ImportResult) -> Unit = { res ->
                val message = buildList {
                    if (res.done > 0) add(if (appending) "已追加 ${res.done} 版" else "已入库 ${res.done} 件")
                    if (res.skipped > 0) add("跳过重复 ${res.skipped} 张")
                    if (res.failed > 0) add("失败 ${res.failed} 项 · ${res.firstError.orEmpty()}")
                }.joinToString(" · ")
                state.showToast(message.ifBlank { "没有新图片需要入库" })
            }
            if (plan.grouped) state.importGroupedFiles(plan.entries(), done)
            else state.importLocalFiles(files, mode, if (appending) ImportForm() else plan.common.form(), target?.id, done)
            dismiss()
        }, primary = true, enabled = issue == null && (!appending || target?.id in state.byId))
    }
}

@Composable
internal fun DesktopReceiptDialog(receipt: ImportReceipt, hidden: Boolean, dismiss: () -> Unit) {
    fun amount(price: Long?) = when {
        price == null -> "未记价"
        hidden -> "¥****"
        else -> "¥$price"
    }
    DModalCard("入库明细", receipt.summary(hidden), onDismiss = dismiss) {
        if (receipt.unread > 0) Text("${receipt.unread} 件无法读取，仅统计已核实稿件", color = Warn, fontSize = 12.sp)
        if (receipt.mismatch) Text("与填写的 ${amount(receipt.entered)} 不一致，请核对失败项", color = Warn, fontSize = 12.sp)
        receipt.result.firstError?.let { Text(it, color = Warn, fontSize = 12.sp) }
        val scroll = rememberLazyListState()
        Box(Modifier.fillMaxWidth().heightIn(max = 414.dp).weight(1f, fill = false)) {
            LazyColumn(Modifier.fillMaxWidth().padding(end = 12.dp), state = scroll) {
                itemsIndexed(receipt.lines, key = { _, line -> line.id }) { i, line ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Row {
                            Text("${i + 1}. ${line.title.ifBlank { "未命名" }} · ${line.versions} 版", color = Paper, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Text(if (line.counted) amount(line.price) else "副库", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                        if (line.shares.isNotEmpty()) Text(line.shares.joinToString(" · ") { (name, value) -> "$name ${amount(value)}" }, color = Muted, fontSize = 12.sp)
                        if (line.shareMismatch) Text("分账与本件金额不一致", color = Warn, fontSize = 12.sp)
                    }
                }
            }
            Box(Modifier.matchParentSize()) { DVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight()) }
        }
        DButton("完成", dismiss, modifier = Modifier.align(Alignment.End).padding(top = 12.dp), primary = true)
    }
}
