package com.yejing.artvault.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.yejing.artvault.ExportOptions
import com.yejing.artvault.ExportPlan
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yejing.artvault.Accent
import com.yejing.artvault.AccentC
import com.yejing.artvault.AppDialogCard
import com.yejing.artvault.CHigh
import com.yejing.artvault.CardBg
import com.yejing.artvault.Muted
import com.yejing.artvault.OnAccent
import com.yejing.artvault.OnMid
import com.yejing.artvault.Outline
import com.yejing.artvault.OutlineSoft
import com.yejing.artvault.Paper
import com.yejing.artvault.Space
import com.yejing.artvault.T
import com.yejing.artvault.TempExport
import com.yejing.artvault.TempClearDialog
import com.yejing.artvault.Warn
import com.yejing.artvault.WarnC
import com.yejing.artvault.pressBounce
import com.yejing.artvault.toast
import kotlinx.coroutines.launch

@Composable
fun ExportConfirmCard(
    title: String,
    detail: String? = null,
    note: String? = null,
    extra: (@Composable () -> Unit)? = null,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    AppDialogCard(
        title = title,
        confirmText = "导出",
        onConfirm = onConfirm,
        confirmColor = Accent,
        dismissText = "取消",
        onDismiss = onCancel,
    ) {
        Column {
            Text(
                detail ?: "会按归档分类复制到「相册」目录下，已经在相册里且内容没变的会自动跳过。",
                style = T.micro,
                color = OnMid,
            )
            if (extra != null) {
                Spacer(Modifier.height(12.dp))
                extra()
            }
            if (note != null) {
                Spacer(Modifier.height(10.dp))
                Text(note, style = T.micro, color = Muted)
            }
            Spacer(Modifier.height(10.dp))
            Text("不动库数据，原图也不动。", style = T.micro, color = Muted)
        }
    }
}

@Composable
fun ExportConfirmDialog(
    title: String,
    detail: String? = null,
    note: String? = null,
    extra: (@Composable () -> Unit)? = null,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    SpringModalDialog(onDismiss = onCancel) {
        ExportConfirmCard(
            title = title,
            detail = detail,
            note = note,
            extra = extra,
            onCancel = onCancel,
            onConfirm = onConfirm,
        )
    }
}

/**
 * 双模式导出选择面板：
 * 1. 「临时导出副本（排在相册最前）」—— 写到 `Pictures/稿仓临时/` 并刷新全套时间戳为当前时刻，发图专用；
 * 2. 「归档导出到库相册」—— 原有 `Mirror.export` 归档镜像，保留收稿日期；
 * 3. 若 `稿仓临时` 内已有旧副本，底部自动浮现「现有 X 张 · 清理副本」（物理直删，不进最近删除）。
 */
@Composable
internal fun ExportChoiceCard(
    options: ExportOptions,
    onCancel: () -> Unit,
    onExport: (ExportPlan) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tempAllVersions by remember(options) { mutableStateOf(false) }
    var cleanTick by remember { mutableIntStateOf(0) }
    var confirmTemp by remember { mutableStateOf<TempExport.Stats?>(null) }
    var clearing by remember { mutableStateOf(false) }

    val tempStats by produceState(TempExport.Stats(), cleanTick) {
        value = TempExport.stats(ctx)
    }

    val tempInter = remember { MutableInteractionSource() }
    val archInter = remember { MutableInteractionSource() }
    val cancelInter = remember { MutableInteractionSource() }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(24.dp))
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 14.dp),
    ) {
        Text(options.title, style = T.titleSm, color = Paper)
        Spacer(Modifier.height(14.dp))

        // 选项 1：临时导出副本（排在相册最前）
        Column(
            Modifier
                .fillMaxWidth()
                .pressBounce(tempInter, pressedScale = 0.97f)
                .clip(RoundedCornerShape(16.dp))
                .background(AccentC.copy(alpha = 0.72f))
                .border(1.dp, Accent.copy(alpha = 0.48f), RoundedCornerShape(16.dp))
                .clickable(
                    interactionSource = tempInter,
                    indication = null,
                    onClick = { onExport(options.temporary(tempAllVersions)) },
                )
                .padding(14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "临时导出副本",
                    style = T.body,
                    color = Paper,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Accent)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text("排在相册最前", style = T.micro, color = OnAccent, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.weight(1f))
                Text("›", style = T.titleSm, color = Accent)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Pictures/${TempExport.DIR_NAME} · ${options.temporary(tempAllVersions).count} 张 · 不参与同步",
                style = T.micro,
                color = OnMid,
            )
            if (options.allowAll) {
                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ScopeChip(
                        modifier = Modifier.weight(1f),
                        label = options.primaryLabel,
                        selected = !tempAllVersions,
                        onClick = { tempAllVersions = false },
                    )
                    ScopeChip(
                        modifier = Modifier.weight(1f),
                        label = "全部 ${options.archive.count} 张",
                        selected = tempAllVersions,
                        onClick = { tempAllVersions = true },
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // 选项 2：归档导出到库相册
        Column(
            Modifier
                .fillMaxWidth()
                .pressBounce(archInter, pressedScale = 0.97f)
                .clip(RoundedCornerShape(16.dp))
                .background(CHigh)
                .border(1.dp, OutlineSoft, RoundedCornerShape(16.dp))
                .clickable(
                    interactionSource = archInter,
                    indication = null,
                    onClick = { onExport(options.archive) },
                )
                .padding(14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "归档导出到库相册",
                    style = T.body,
                    color = Paper,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.width(8.dp))
                Text(options.archiveLabel, style = T.micro, color = Muted)
                Spacer(Modifier.weight(1f))
                Text("›", style = T.titleSm, color = Muted)
            }
            Spacer(Modifier.height(6.dp))
            Text("${options.archivePath} · 保留收稿日期，已是最新自动跳过", style = T.micro, color = Muted)
        }

        confirmTemp?.let { confirmed ->
            TempClearDialog(confirmed, dismiss = { confirmTemp = null }) {
                clearing = true
                scope.launch {
                    try {
                        val removed = TempExport.clearConfirmed(ctx, confirmed)
                        toast(ctx, "已清理 $removed 张，保留 ${confirmed.count - removed} 张")
                    } finally {
                        clearing = false
                        cleanTick++
                    }
                }
            }
        }
        if (tempStats.count > 0) {
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CHigh.copy(alpha = 0.65f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "本机已登记  ${tempStats.count} 张（${TempExport.formatBytes(tempStats.totalBytes)}）",
                    style = T.micro,
                    color = Muted,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (clearing) "清理中…" else "清理副本",
                    style = T.micro,
                    color = Warn,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(WarnC)
                        .clickable(enabled = !clearing) { confirmTemp = tempStats }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .pressBounce(cancelInter, pressedScale = 0.92f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(interactionSource = cancelInter, indication = null, onClick = onCancel)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text("取消", style = T.body, color = Muted)
            }
        }
    }
}

@Composable
private fun ScopeChip(
    modifier: Modifier,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Accent else CardBg.copy(alpha = 0.85f))
            .border(
                1.dp,
                if (selected) Accent else Outline,
                RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            style = T.micro,
            color = if (selected) OnAccent else OnMid,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
internal fun ExportChoiceDialog(
    options: ExportOptions,
    onCancel: () -> Unit,
    onExport: (ExportPlan) -> Unit,
) {
    SpringModalDialog(onDismiss = onCancel) {
        ExportChoiceCard(options, onCancel, onExport)
    }
}

@Composable
fun MirrorCancelCard(
    count: Int,
    onKeep: () -> Unit,
    onDelete: () -> Unit,
) {
    AppDialogCard(
        title = "同步已取消",
        confirmText = "删除这些文件",
        onConfirm = onDelete,
        confirmColor = Warn,
        dismissText = "保留",
        onDismiss = onKeep,
    ) {
        Column {
            Text("已经导出 $count 个文件。", style = T.micro, color = OnMid)
            Spacer(Modifier.height(10.dp))
            Text("保留：下次同步会跳过它们（内容没变的不会重导）。", style = T.micro, color = Muted)
            Spacer(Modifier.height(Space.xxs))
            Text("删除：把它们从「相册」里删掉，下次重新导出。", style = T.micro, color = Muted)
        }
    }
}

@Composable
fun MirrorCancelDialog(
    count: Int,
    onKeep: () -> Unit,
    onDelete: () -> Unit,
) {
    SpringModalDialog(onDismiss = onKeep) {
        MirrorCancelCard(count = count, onKeep = onKeep, onDelete = onDelete)
    }
}
