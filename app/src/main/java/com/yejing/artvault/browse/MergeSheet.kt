package com.yejing.artvault.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yejing.artvault.*
import com.yejing.artvault.ui.component.PrimaryButton
import com.yejing.artvault.ui.component.SectionLabel
import java.io.File

/** 普通多选和相似图共用，确认时提交预览绑定的原文和用户选择。 */
@Composable
internal fun SheetDragHandleScope.MergeSheet(
    targets: List<Art>,
    root: File?,
    lib: Library,
    artists: ArtistBook,
    initialPrimaryId: String?,
    onInspect: (DiagnosticEvent, String) -> Unit,
    onConfirm: (MergePreview, MergeChoices) -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var primaryId by remember(targets, initialPrimaryId) {
        mutableStateOf(initialPrimaryId?.takeIf { id -> targets.any { it.id == id } } ?: targets.first().id)
    }
    var preview by remember(root, targets, primaryId) { mutableStateOf<MergePreview?>(null) }
    var error by remember(root, targets, primaryId) { mutableStateOf<String?>(null) }
    var incident by remember(root, targets, primaryId) { mutableStateOf<DiagnosticEvent?>(null) }
    LaunchedEffect(root, targets, primaryId) {
        if (root == null) {
            error = "演示库不能合并"
            return@LaunchedEffect
        }
        runCatching { previewMerge(root, targets.map { it.id }, primaryId) }
            .onSuccess { preview = it }
            .onFailure { failure ->
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                if (failure is IllegalArgumentException) {
                    error = failure.message ?: "请重新选择稿件"
                    return@onFailure
                }
                if (failure !is ArtworkVerificationException) VaultLog.failure("合并预览", failure)
                val cause = failure.vaultProblem()
                incident = DiagnosticEvent("合并预览", cause, "未开始写入", failure.diagnosticTrace(),
                    (failure as? ArtworkVerificationException)?.fileName, targets.size, targets.sumOf { it.versions.size })
                error = "${cause.code} · ${cause.title}\n本次合并尚未修改稿件。${cause.nextStep()}"
            }
    }
    val plan = preview
    val hide = LocalHidePrices.current
    fun amount(n: Long?) = when {
        n == null -> "未填"
        hide -> "¥****"
        else -> "¥$n"
    }
    var chosen by remember(plan, hide) { mutableStateOf<MergePrice?>(null) }
    var manual by remember(plan, hide) { mutableStateOf(false) }
    var customPrice by remember(plan, hide) { mutableStateOf("") }
    var labels by remember(plan) { mutableStateOf<Map<MergeEdge, String>>(emptyMap()) }
    val price = if (manual) customPrice.toLongOrNull()?.let { MergePrice.Manual(it) } else chosen
    val ready = plan != null && (!plan.needsPriceChoice || price != null) && labels.keys.containsAll(plan.conflicts.keys)
    val totalVersions = plan?.versionCount ?: targets.sumOf { it.versions.size }

    Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(bottom = 12.dp)) {
        Column(Modifier.fillMaxWidth().then(handleModifier).padding(horizontal = 20.dp)) {
            Text("合并为一件", style = T.title, color = Paper)
            Spacer(Modifier.height(Space.xxs))
            Text("${targets.size} 件 → 1 件 · $totalVersions 个版本", style = T.label, color = Muted)
        }

        SectionLabel("主条目", modifier = Modifier.padding(horizontal = 20.dp))
        Text(
            "标题、备注、归档、世界观、角色和日期取自主稿，汇总标签和全部版本",
            style = T.micro,
            color = Muted,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Spacer(Modifier.height(9.dp))
        LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(targets) { idx, a ->
                val on = a.id == primaryId
                val v = a.primary
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable { primaryId = a.id },
                ) {
                    Box(
                        Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(CHigh)
                            .border(
                                width = if (on) 2.dp else 0.8.dp,
                                color = if (on) Accent else Color.White.copy(alpha = 0.06f),
                                shape = RoundedCornerShape(13.dp),
                            ),
                    ) {
                        if (v != null) {
                            AsyncImage(
                                model = lib.thumb(v),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Text(
                        if (on) "主 · ${idx + 1}" else "${idx + 1} · ${a.versions.size} 版",
                        style = T.micro,
                        color = if (on) Accent else Muted,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 68.dp).padding(top = 5.dp),
                    )
                }
            }
        }
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (plan == null) {
                Note(error ?: "正在核对金额与关联…", accent = error != null)
            } else {
                val main = plan.arts.first()
                Note("主稿 · ${main.title.ifBlank { "未命名" }}", true)
                if (plan.arts.any { it.note.isNotBlank() && it.note != main.note }) {
                    Note("其他稿件有不同备注，合并后只保留主稿备注。")
                }
                if (!plan.needsPriceChoice) {
                    if (plan.priced.isNotEmpty()) Note("合并后金额  ${amount(plan.sum)}", true)
                } else {
                    Note("哪几笔实际付过？", true)
                    MergeOption("合计各笔  ${amount(plan.sum)}", price == MergePrice.Sum) {
                        chosen = MergePrice.Sum
                        manual = false
                    }
                    plan.priced.forEach { art ->
                        val index = targets.indexOfFirst { it.id == art.id } + 1
                        val name = art.title.ifBlank { "未命名" }
                        val author = art.allArtistIds.mapNotNull { artists.byId(it)?.name }.joinToString("、")
                        val text = listOf("只记第 ${index} 件", name, author, amount(art.priceTotal))
                            .filter { it.isNotEmpty() }.joinToString(" · ")
                        MergeOption(text, price == MergePrice.From(art.id)) {
                            chosen = MergePrice.From(art.id)
                            manual = false
                        }
                    }
                    if (plan.artistIds.size > 1) {
                        Note("按选中的付款记录保留画师分账，其余画师记 0 元。")
                    } else if (!hide) {
                        MergeOption("手填实付金额", manual) { manual = true }
                        if (manual) Field(customPrice, { customPrice = it.filter(Char::isDigit) }, "整数元，0 元表示免费", KeyboardType.Number)
                    }
                }
                if (plan.externalCount > 0) Note("另有 ${plan.externalCount} 件作品的关联将指向主稿。")
                for ((edge, options) in plan.conflicts) {
                    val from = plan.names[edge.fromId] ?: edge.fromId
                    val to = plan.names[edge.toId] ?: edge.toId
                    Note("保留哪个称谓？  $from → $to", true)
                    options.forEach { label ->
                        MergeOption(label, labels[edge] == label) { labels = labels + (edge to label) }
                    }
                }
                Note("原图不变。可在本机操作历史中按顺序撤销，最近五步内有效。")
            }
        }
        Spacer(Modifier.height(Space.m))
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            val event = incident
            val inspect = event?.takeIf { it.problem.category == ProblemCategory.INTEGRITY }
            PrimaryButton(
                text = when {
                    inspect != null -> if (inspect.fileName != null) "全库体检并定位文件" else "进行全库体检"
                    error != null -> "关闭"
                    else -> "合并 ${targets.size} 件"
                },
                enabled = ready || error != null,
                onClick = {
                    if (inspect != null) onInspect(inspect, primaryId)
                    else if (error != null) onDismiss()
                    else if (plan != null && ready) onConfirm(plan, MergeChoices(price, labels))
                },
            )
            if (event != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Text("复制诊断信息", style = T.bodySm, color = Accent,
                        modifier = Modifier.clickable { copyFeedback(ctx, event) }.padding(12.dp))
                    if (inspect != null) Text("稍后处理", style = T.bodySm, color = OnMid,
                        modifier = Modifier.clickable(onClick = onDismiss).padding(12.dp))
                }
            }
        }
    }
}

@Composable
private fun MergeOption(text: String, selected: Boolean, select: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = select)
            .heightIn(min = 44.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = Muted),
        )
        Text(text, style = T.bodySm, color = Paper)
    }
}

@Composable
private fun Note(text: String, accent: Boolean = false) {
    Text(text, style = T.bodySm, color = if (accent) Accent else Muted, modifier = Modifier.fillMaxWidth())
}
