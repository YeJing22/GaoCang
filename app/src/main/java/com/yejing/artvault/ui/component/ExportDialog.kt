package com.yejing.artvault.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yejing.artvault.Accent
import com.yejing.artvault.AppDialogCard
import com.yejing.artvault.Muted
import com.yejing.artvault.OnMid
import com.yejing.artvault.Space
import com.yejing.artvault.T
import com.yejing.artvault.Warn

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
