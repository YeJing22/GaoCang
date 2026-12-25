package com.yejing.artvault.browse

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yejing.artvault.*
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role as SemanticRole

internal fun toggleAllGaps(current: Set<Gap>, available: Set<Gap> = Gap.entries.toSet()): Set<Gap> =
    if (current.containsAll(available)) emptySet() else available

@Composable
internal fun GapPicker(
    arts: List<Art>, active: Set<Gap>, dismiss: () -> Unit, scope: ArtKind, apply: (Set<Gap>) -> Unit,
) {
    val available = remember(scope) { scope.organizableGaps() }
    var chosen by remember(scope) { mutableStateOf(active.intersect(available)) }
    val counts = remember(arts, scope) { available.associateWith { arts.gapCount(setOf(it), scope) } }
    val total = remember(arts, chosen, scope) { if (chosen.isEmpty()) 0 else arts.gapCount(chosen, scope) }
    AlertDialog(
        onDismissRequest = dismiss, containerColor = CardBg,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (scope == ArtKind.NonArt) "副库待整理" else "待整理", Modifier.weight(1f), color = Paper)
                val all = chosen.size == available.size
                TextButton(onClick = { chosen = toggleAllGaps(chosen, available) }) {
                    Text(if (all) "全不选" else "全选", color = Accent)
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("满足任一项即可，重复稿件只计一次", color = Muted)
                Spacer(Modifier.height(8.dp))
                available.forEach { gap ->
                    val checked = gap in chosen
                    val count = counts.getValue(gap)
                    HorizontalDivider(color = OutlineSoft)
                    Row(Modifier.fillMaxWidth().background(if (checked) AccentC else CardBg)
                        .toggleable(checked, role = SemanticRole.Checkbox) { chosen = if (it) chosen + gap else chosen - gap }
                        .heightIn(min = 48.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked, onCheckedChange = null,
                            colors = CheckboxDefaults.colors(checkedColor = Accent, uncheckedColor = Muted, checkmarkColor = OnAccent))
                        Text(gap.label, Modifier.weight(1f).padding(start = 10.dp),
                            color = when { count == 0 -> Muted; checked -> Accent; else -> Paper })
                        Text(count.toString(), color = if (count == 0) Muted.copy(alpha = .6f) else Muted)
                    }
                }
                HorizontalDivider(color = OutlineSoft)
            }
        },
        dismissButton = { TextButton(onClick = { apply(emptySet()) }) { Text("重置筛选", color = Muted) } },
        confirmButton = { TextButton(enabled = chosen.isNotEmpty(), onClick = { apply(chosen) }) {
            Text("查看 $total 件", color = if (chosen.isEmpty()) Muted else Accent)
        } },
    )
}
