package com.yejing.artvault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yejing.artvault.ui.component.EmptyState
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.RoundIconButton
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 隔离区管理页（与回收站同风格）：
 * 展示已隔离的孤儿原图预览、来源线索（原槽位、原版本、删除/隔离原因）、体积与时间，
 * 支持单张搬回稿库（原槽位仍在时可选挂回原槽位或另建新稿）、单张彻底删除与一键清空。
 */
@Composable
fun QuarantineScreen(
    root: File,
    lib: Library,
    tax: Taxonomy,
    onChanged: () -> Unit,
    onOpenArt: (String) -> Unit = {},
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reloadTick by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<QuarantineItem>?>(null) }
    var busy by remember { mutableStateOf(false) }

    var previewItem by remember { mutableStateOf<QuarantineItem?>(null) }
    var restoreTarget by remember { mutableStateOf<QuarantineItem?>(null) }
    var deleteTarget by remember { mutableStateOf<QuarantineItem?>(null) }
    var showEmptyConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(root, reloadTick) {
        items = Purge.listQuarantine(root)
    }

    BackHandler(enabled = !busy) { onClose() }

    val list = items
    val totalBytes = remember(list) { list?.sumOf { it.bytes } ?: 0L }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .navigationBarsPadding(),
    ) {
        // ── 顶栏 ──
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(GI.Back, onClick = { if (!busy) onClose() }, background = Color.Transparent)
            Spacer(Modifier.width(Space.xxs))
            Column(Modifier.weight(1f)) {
                Text("隔离区", style = T.titleSm, color = Paper)
                Text(
                    when {
                        list == null -> "正在读取…"
                        list.isEmpty() -> "当前为空"
                        else -> "${list.size} 张图片 · ${formatFileSize(totalBytes).ifBlank { "0 B" }}"
                    },
                    style = T.micro,
                    color = Muted,
                )
            }
            if (!list.isNullOrEmpty() && !busy) {
                Text(
                    "清空",
                    style = T.micro,
                    color = Warn,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(WarnC)
                        .border(0.8.dp, Warn.copy(alpha = 0.35f), RoundedCornerShape(50))
                        .clickable { showEmptyConfirm = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        when {
            list == null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("正在扫描隔离区…", style = T.bodySm, color = Muted)
                }
            }
            list.isEmpty() -> {
                EmptyState(
                    title = "隔离区是空的",
                    sub = "清空回收站后，若在「清理无效图片」中隔离了无效图片，会在这里保留预览和来源线索，随时可搬回稿库。",
                    action = "返回",
                    onAction = onClose,
                )
            }
            else -> {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "quarantine-tip") {
                        Text(
                            "点缩略图可查看大图；点「搬回稿库」会自动移回原图并重新建档（原槽位仍在时可选挂回原槽位）。",
                            style = T.micro,
                            color = Muted,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                    items(list, key = { it.sha }) { item ->
                        QuarantineRowCard(
                            item = item,
                            busy = busy,
                            onPreview = { previewItem = item },
                            onOpenOriginArt = { id -> onOpenArt(id) },
                            onRestore = { restoreTarget = item },
                            onDelete = { deleteTarget = item },
                        )
                    }
                }
            }
        }
    }

    // ── 大图预览弹窗 ──
    previewItem?.let { item ->
        Dialog(
            onDismissRequest = { previewItem = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.92f))
                    .clickable { previewItem = null },
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(ctx).data(item.blobFile).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                )
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.65f))
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val title = item.hint?.artTitle?.takeIf { it.isNotBlank() } ?: "未记录原槽位"
                    Text(title, style = T.body, color = Color.White, fontWeight = FontWeight.Medium)
                    val meta = buildList {
                        item.hint?.versionLabel?.takeIf { it.isNotBlank() }?.let { add("原版本：$it") }
                        add(item.hint?.reason ?: "未被引用的图片")
                        add("${item.ext.uppercase()} · ${formatFileSize(item.bytes).ifBlank { "0 B" }}")
                    }.joinToString(" · ")
                    Text(meta, style = T.micro, color = Color.White.copy(alpha = 0.78f))
                }
            }
        }
    }

    // ── 搬回稿库弹窗（原槽位仍在时可选「挂回原槽位 / 另建新稿」） ──
    restoreTarget?.let { item ->
        val origTitle = item.originalArtTitleNow
        AlertDialog(
            onDismissRequest = { if (!busy) restoreTarget = null },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("搬回稿库", style = T.titleSm, color = Paper) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (origTitle != null) {
                        val origArtId = item.hint?.artId
                        Text(
                            "检测到这张图原本属于以下稿件（仍在库里），请选择搬回方式：",
                            style = T.bodySm,
                            color = OnMid,
                        )
                        if (origArtId != null) {
                            Text(
                                "查看原稿件「$origTitle」›",
                                style = T.bodySm.copy(textDecoration = TextDecoration.Underline),
                                color = Accent,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        restoreTarget = null
                                        onOpenArt(origArtId)
                                    }
                                    .padding(vertical = 2.dp),
                            )
                        }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(AccentC)
                                .border(1.dp, AccentC2, RoundedCornerShape(14.dp))
                                .clickable(enabled = !busy) {
                                    busy = true
                                    scope.launch {
                                        val ok = Purge.restoreToOriginalArt(root, item, tax)
                                        busy = false
                                        restoreTarget = null
                                        if (ok) {
                                            reloadTick++
                                            onChanged()
                                            toast(ctx, "已挂回「$origTitle」")
                                        } else {
                                            toast(ctx, "挂回失败，请核对同名文件和存储权限")
                                        }
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text("挂回原槽位「$origTitle」", style = T.bodySm, color = Accent, fontWeight = FontWeight.SemiBold)
                            Text(
                                "将原图移回 blobs/ 并追加为该稿件的一个版本",
                                style = T.micro,
                                color = OnMid,
                            )
                        }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Ink)
                                .border(1.dp, Outline, RoundedCornerShape(14.dp))
                                .clickable(enabled = !busy) {
                                    busy = true
                                    scope.launch {
                                        val newArtId = Purge.restoreAsNewArt(root, item, tax)
                                        busy = false
                                        restoreTarget = null
                                        if (newArtId != null) {
                                            reloadTick++
                                            onChanged()
                                            toast(ctx, "已搬回并新建稿件")
                                        } else {
                                            toast(ctx, "搬回失败，请核对同名文件和存储权限")
                                        }
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text("另建为一件新稿件", style = T.bodySm, color = Paper, fontWeight = FontWeight.Medium)
                            Text(
                                "移回原图并在稿库里新建一条独立记录",
                                style = T.micro,
                                color = Muted,
                            )
                        }
                    } else {
                        Text(
                            buildString {
                                append("将把这张原图从隔离区移回 blobs/，并在稿库中新建一条独立稿件记录")
                                item.hint?.artTitle?.takeIf { it.isNotBlank() }?.let {
                                    append("（自动沿用原标题「$it」）")
                                }
                                append("。")
                            },
                            style = T.bodySm,
                            color = OnMid,
                        )
                    }
                }
            },
            confirmButton = {
                if (origTitle == null) {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            scope.launch {
                                val newArtId = Purge.restoreAsNewArt(root, item, tax)
                                busy = false
                                restoreTarget = null
                                if (newArtId != null) {
                                    reloadTick++
                                    onChanged()
                                    toast(ctx, "已搬回并新建稿件")
                                } else {
                                    toast(ctx, "搬回失败，请核对同名文件和存储权限")
                                }
                            }
                        },
                    ) { Text("搬回并新建稿件", color = Accent, fontWeight = FontWeight.SemiBold) }
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { restoreTarget = null }) {
                    Text("取消", color = Muted)
                }
            },
        )
    }

    // ── 单张彻底删除确认 ──
    deleteTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { if (!busy) deleteTarget = null },
            containerColor = CardBg,
            shape = RoundedCornerShape(24.dp),
            title = { Text("彻底删除这张图片？", style = T.titleSm, color = Paper) },
            text = {
                Text(
                    "将永久删除原图文件（${formatFileSize(item.bytes).ifBlank { "0 B" }}）及其缩略图，删除后无法恢复。",
                    style = T.bodySm,
                    color = OnMid,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val ok = Purge.deleteItem(root, item)
                            busy = false
                            deleteTarget = null
                            if (ok) {
                                reloadTick++
                                onChanged()
                                toast(ctx, "已彻底删除")
                            } else {
                                toast(ctx, "删除失败")
                            }
                        }
                    },
                ) { Text("彻底删除", color = Warn, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { deleteTarget = null }) {
                    Text("取消", color = Muted)
                }
            },
        )
    }

    // ── 一键清空隔离区 ──
    if (showEmptyConfirm) {
        PurgeDeleteDialog(
            root = root,
            lib = lib,
            onDismiss = {
                showEmptyConfirm = false
                reloadTick++
                onChanged()
            },
        )
    }
}

@Composable
private fun QuarantineRowCard(
    item: QuarantineItem,
    busy: Boolean,
    onPreview: () -> Unit,
    onOpenOriginArt: (String) -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
) {
    val ctx = LocalContext.current
    val previewFile = item.thumbFile ?: item.blobFile
    val title = item.originalArtTitleNow ?: item.hint?.artTitle?.takeIf { it.isNotBlank() } ?: "未记录原槽位"
    val originArtId = item.hint?.artId?.takeIf { item.originalArtTitleNow != null }
    val reason = item.hint?.reason ?: "未被引用的图片"
    val verLabel = item.hint?.versionLabel?.takeIf { it.isNotBlank() }
    val dateStr = remember(item.modifiedAt) {
        if (item.modifiedAt <= 0L) ""
        else runCatching {
            Instant.ofEpochMilli(item.modifiedAt)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        }.getOrDefault("")
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(width = 68.dp, height = 88.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CHigh)
                    .border(0.8.dp, Outline, RoundedCornerShape(10.dp))
                    .clickable(onClick = onPreview),
            ) {
                if (item.hint?.hasAlpha == true || item.ext == "png" || item.ext == "webp") {
                    CheckerBoard(cell = 8.dp)
                }
                AsyncImage(
                    model = ImageRequest.Builder(ctx).data(previewFile).size(240).build(),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                if (originArtId != null) {
                    Text(
                        title,
                        style = T.bodySm.copy(textDecoration = TextDecoration.Underline),
                        color = Accent,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onOpenOriginArt(originArtId) },
                    )
                } else {
                    Text(
                        title,
                        style = T.bodySm,
                        color = Paper,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (verLabel != null) {
                        Text(
                            verLabel,
                            style = T.micro,
                            color = Accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(AccentC)
                                .padding(horizontal = 7.dp, vertical = 1.dp),
                        )
                    }
                    Text(
                        reason,
                        style = T.micro,
                        color = OnMid,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val hint = item.hint
                val dims = if (hint != null && hint.w > 0 && hint.h > 0) {
                    "${hint.w}×${hint.h} · "
                } else ""
                Text(
                    "${item.ext.uppercase()} · $dims${formatFileSize(item.bytes).ifBlank { "0 B" }}",
                    style = T.micro,
                    color = Muted,
                )
                if (dateStr.isNotEmpty()) {
                    Text(dateStr, style = T.micro, color = Muted)
                }
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AccentC)
                    .border(0.8.dp, AccentC2, RoundedCornerShape(10.dp))
                    .clickable(enabled = !busy, onClick = onRestore)
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (item.originalArtTitleNow != null) "搬回稿库…" else "搬回稿库",
                    style = T.micro,
                    color = Accent,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(WarnC)
                    .border(0.8.dp, Warn.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .clickable(enabled = !busy, onClick = onDelete)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("彻底删除", style = T.micro, color = Warn, fontWeight = FontWeight.Medium)
            }
        }
    }
}
