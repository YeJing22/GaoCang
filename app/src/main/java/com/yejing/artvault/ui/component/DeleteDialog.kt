package com.yejing.artvault.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.yejing.artvault.AppDialogCard
import com.yejing.artvault.FixedMotionScale
import com.yejing.artvault.Muted
import com.yejing.artvault.OnMid
import com.yejing.artvault.Paper
import com.yejing.artvault.Scrim
import com.yejing.artvault.T
import com.yejing.artvault.Warn
import kotlinx.coroutines.withContext

@Composable
internal fun SpringModalDialog(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        withContext(FixedMotionScale) {
            anim.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 520f))
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                w.setDimAmount(0f)
                w.setWindowAnimations(0)
            }
        }
        val p = anim.value
        val alphaP = p.coerceIn(0f, 1f)
        Box(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Scrim.copy(alpha = Scrim.alpha * alphaP))
                    .pointerInput(Unit) { detectTapGestures { onDismiss() } },
            )
            Box(
                Modifier
                    .padding(horizontal = 28.dp)
                    .widthIn(max = 360.dp)
                    .graphicsLayer {
                        alpha = alphaP
                        val s = 0.90f + 0.10f * p
                        scaleX = s
                        scaleY = s
                    }
                    .pointerInput(Unit) { detectTapGestures {} },
            ) {
                content()
            }
        }
    }
}

@Composable
fun DeleteConfirmCard(
    count: Int,
    versionCount: Int? = null,
    sample: List<String>,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    AppDialogCard(
        title = if (versionCount == null) "删除 $count 件稿子？" else "移入回收站 · $count 件共 $versionCount 版？",
        confirmText = "删除",
        onConfirm = onConfirm,
        confirmColor = Warn,
        dismissText = "取消",
        onDismiss = onCancel,
    ) {
        Column {
            Text(
                "只会把稿件记录移进 meta/artworks/.trash/，图片文件保留 —— 需要时可以手动找回。",
                style = T.micro,
                color = Muted,
            )
            if (sample.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    sample.joinToString("、"),
                    style = T.label,
                    color = OnMid,
                    maxLines = 3,
                )
            }
        }
    }
}

@Composable
fun DeleteConfirmDialog(
    count: Int,
    sample: List<String>,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    SpringModalDialog(onDismiss = onCancel) {
        DeleteConfirmCard(count = count, sample = sample, onCancel = onCancel, onConfirm = onConfirm)
    }
}
