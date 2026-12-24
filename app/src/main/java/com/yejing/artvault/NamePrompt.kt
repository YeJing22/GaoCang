package com.yejing.artvault

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yejing.artvault.browse.RuleSheet
import com.yejing.artvault.ui.component.PrimaryButton

/** 名称编辑共用输入框、收起手势与键盘避让。写入被拒时由调用方决定是否保留草稿。 */
@Composable
internal fun TextPromptDialog(
    title: String,
    hint: String,
    initial: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    AppModalSheetHost(visible = true, onDismiss = onDismiss) {
        NamePromptContent(title, hint, text, { text = it }, "确定", onDismiss, onConfirm)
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
    confirm: (String) -> Unit,
) {
    RuleSheet(title = title, close = close, footer = {
        PrimaryButton(confirmLabel, { confirm(text.trim()) }, Modifier.padding(bottom = 12.dp), enabled = text.isNotBlank())
    }) {
        Field(text, update, hint)
    }
}
