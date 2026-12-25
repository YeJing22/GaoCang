package com.yejing.artvault

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yejing.artvault.browse.RuleSheet
import com.yejing.artvault.ui.component.PrimaryButton

/** 名称编辑共用输入框、收起手势与键盘避让。必须常驻组合树并由 [visible] 驱动显隐，才能完整播放弹簧进退场动画。 */
@Composable
internal fun TextPromptDialog(
    visible: Boolean,
    title: String,
    hint: String,
    initial: String = "",
    confirmLabel: String = "确定",
    allowBlank: Boolean = false,
    supportingText: String? = null,
    maxLength: Int? = null,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    LaunchedEffect(visible, initial) {
        if (visible) text = initial
    }
    AppModalSheetHost(visible = visible, onDismiss = onDismiss) {
        NamePromptContent(
            title = title,
            hint = hint,
            text = text,
            update = { text = if (maxLength != null) it.take(maxLength) else it },
            confirmLabel = confirmLabel,
            allowBlank = allowBlank,
            supportingText = supportingText,
            close = onDismiss,
            confirm = onConfirm,
        )
    }
}

/** 面向可空目标实体的底部重命名/输入表单，退场动画期间保留快照，不会闪字或硬切。 */
@Composable
internal fun <T : Any> TextPromptSheet(
    target: T?,
    title: (T) -> String,
    hint: String,
    initial: (T) -> String = { "" },
    confirmLabel: String = "确定",
    allowBlank: Boolean = false,
    supportingText: ((T) -> String?)? = null,
    maxLength: Int? = null,
    onDismiss: () -> Unit,
    onConfirm: (T, String) -> Unit,
) {
    AppModalSheetHost(target = target, onDismiss = onDismiss) { item ->
        var text by remember(item) { mutableStateOf(initial(item)) }
        NamePromptContent(
            title = title(item),
            hint = hint,
            text = text,
            update = { text = if (maxLength != null) it.take(maxLength) else it },
            confirmLabel = confirmLabel,
            allowBlank = allowBlank,
            supportingText = supportingText?.invoke(item),
            close = onDismiss,
            confirm = { onConfirm(item, it) },
        )
    }
}

@Composable
internal fun SheetDragHandleScope.NamePromptContent(
    title: String,
    hint: String,
    text: String,
    update: (String) -> Unit,
    confirmLabel: String,
    close: () -> Unit,
    allowBlank: Boolean = false,
    supportingText: String? = null,
    confirm: (String) -> Unit,
) {
    RuleSheet(title = title, close = close, footer = {
        PrimaryButton(
            text = confirmLabel,
            onClick = { confirm(text.trim()) },
            modifier = Modifier.padding(bottom = 12.dp),
            enabled = allowBlank || text.isNotBlank(),
        )
    }) {
        if (!supportingText.isNullOrBlank()) {
            Text(supportingText, style = T.micro, color = Muted)
            Spacer(Modifier.height(10.dp))
        }
        Field(text, update, hint)
    }
}
