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

internal fun toggleAllGaps(current: Set<Gap>): Set<Gap> =
    if (current.size == Gap.entries.size) emptySet() else Gap.entries.toSet()

@Composable
internal fun GapPicker(arts: List<Art>, active: Set<Gap>, dismiss: () -> Unit, apply: (Set<Gap>) -> Unit) {
    var chosen by remember { mutableStateOf(active) }
    val counts = remember(arts) { Gap.entries.associateWith { arts.gapCount(setOf(it)) } }
    val total = remember(arts, chosen) { if (chosen.isEmpty()) 0 else arts.gapCount(chosen) }
    AlertDialog(
        onDismissRequest = dismiss, containerColor = CardBg,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("待整理", Modifier.weight(1f), color = Paper)
                val all = chosen.size == Gap.entries.size
                TextButton(onClick = { chosen = toggleAllGaps(chosen) }) {
                    Text(if (all) "全不选" else "全选", color = Accent)
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("满足任一项即可，重复稿件只计一次", color = Muted)
                Spacer(Modifier.height(8.dp))
                Gap.entries.forEach { gap ->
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

internal data class BatchPreview(val additions: Int, val overwrites: List<Art>, val unchanged: Int, val clearedShares: Int = 0) {
    val changes get() = additions + overwrites.size
    val summary get() = "新增 $additions · 覆盖或移除 ${overwrites.size} · 不变 $unchanged" +
        if (clearedShares > 0) " · $clearedShares 件将清除原合作分账" else ""
}

// 预览只解析已有引用，真实写入时才由命令层 ensure 新名字。
internal fun AssignPatch.preview(targets: List<Art>, artistsBook: ArtistBook, tagBook: TagBook): BatchPreview {
    val artistKeys = artists?.map { artistsBook.byName(it)?.id ?: "new:$it" }?.distinct()
    val tagKeys = tags.map { tagBook.byName(it)?.id ?: "new:$it" }.distinct()
    val overwritten = mutableListOf<Art>()
    var additions = 0
    var clearedShares = 0
    for (a in targets) {
        var changed = false
        var replaces = false
        fun check(old: Any?, next: Any?, filled: Boolean = old != null) {
            if (old != next) { changed = true; if (filled) replaces = true }
        }
        fun group(old: List<String>, keys: List<String>, mode: FieldMode) {
            val next = when (mode) {
                FieldMode.Skip -> return
                FieldMode.Add -> (old + keys).distinct()
                FieldMode.Remove -> old - keys.toSet()
                FieldMode.Replace -> keys
                FieldMode.Clear -> emptyList()
            }
            check(old, next, old.isNotEmpty() && mode != FieldMode.Add)
        }
        worldId?.let { check(a.worldId, it.ifBlank { null }) }
        folderId?.let { check(a.folderId, it.ifBlank { null }) }
        if (hasRoleChange) group(a.roleIds, roleIds, roleMode)
        if (hasTagChange) group(a.tagIds, tagKeys, tagMode)
        receivedAt?.let { check(a.receivedAt, it); if (a.dateGuessed) changed = true }
        if (a.kind == ArtKind.Artwork) {
            artistKeys?.let {
                group(a.allArtistIds, it, FieldMode.Replace)
            }
            if (a.artistPrices.isNotEmpty() && (
                    (artistKeys != null && a.allArtistIds.toSet() != artistKeys.toSet()) ||
                    (priceTotal != null && priceTotal != a.priceTotal) || selfMade == true
                )) {
                clearedShares++
                replaces = true
            }
            selfMade?.let { check(a.selfMade, it, a.selfMade) }
            priceTotal?.let { check(a.priceTotal, it) }
            platform?.let { check(a.platform, it, a.platform.isNotBlank()) }
        }
        if (replaces) overwritten.add(a) else if (changed) additions++
    }
    return BatchPreview(additions, overwritten, targets.size - additions - overwritten.size, clearedShares)
}
