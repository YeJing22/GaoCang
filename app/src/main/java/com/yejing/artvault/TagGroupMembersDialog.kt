package com.yejing.artvault

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon

@Composable
internal fun TagGroupMembersDialog(
    group: TagGroup,
    tags: TagBook,
    tagWorks: Map<String, Int>,
    onDismiss: () -> Unit,
    onConfirm: (Set<String>) -> Unit,
) {
    var picked by remember(group.id) {
        mutableStateOf(tags.all.filter { it.groupId == group.id }.mapTo(HashSet()) { it.id }.toSet())
    }
    var query by remember(group.id) { mutableStateOf("") }
    val groupNameById = remember(tags.groups) { tags.groups.associate { it.id to it.name } }
    // 排序固定：原组内 → 未分组 → 其他分组，勾选过程中列表不跳动
    val allSorted = remember(tags.all, group.id) {
        val collator = java.text.Collator.getInstance(java.util.Locale.CHINA)
        tags.all.sortedWith { a, b ->
            val ra = when (a.groupId) {
                group.id -> 0
                null -> 1
                else -> 2
            }
            val rb = when (b.groupId) {
                group.id -> 0
                null -> 1
                else -> 2
            }
            if (ra != rb) ra - rb else collator.compare(a.name, b.name)
        }
    }
    val q = query.trim()
    val filtered = remember(allSorted, q) {
        if (q.isEmpty()) allSorted
        else allSorted.filter { t ->
            t.name.contains(q, ignoreCase = true) || t.aliases.any { it.contains(q, ignoreCase = true) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("管理分组「${group.name}」", style = T.titleSm, color = Paper) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CHigh)
                        .border(1.dp, Outline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                "搜索标签（共 ${allSorted.size} 个）",
                                style = T.bodySm,
                                color = Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        androidx.compose.foundation.text.BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = T.bodySm.copy(color = Paper),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(Accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (query.isNotEmpty()) {
                        Spacer(Modifier.width(Space.xs))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { query = "" }
                                .padding(4.dp),
                        ) {
                            GIcon(GI.Close, Muted, size = 14.dp, strokeWidth = 2f)
                        }
                    }
                }
                Spacer(Modifier.height(Space.xs))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "已选 ${picked.size} 个",
                        style = T.micro,
                        color = Accent,
                        modifier = Modifier.weight(1f),
                    )
                    if (picked.isNotEmpty()) {
                        Text(
                            "清空",
                            style = T.micro,
                            color = Muted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { picked = emptySet() }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Spacer(Modifier.height(Space.s))
                if (allSorted.isEmpty()) {
                    Text("库里还没有标签", style = T.micro, color = Muted)
                } else if (filtered.isEmpty()) {
                    Text("没有匹配的标签", style = T.micro, color = Muted)
                } else {
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        items(filtered, key = { it.id }) { t ->
                            val on = t.id in picked
                            val otherGroup = if (t.groupId != null && t.groupId != group.id) {
                                groupNameById[t.groupId]
                            } else null
                            val works = tagWorks[t.id] ?: 0
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (on) AccentC else CHigh)
                                    .clickable {
                                        picked = if (on) picked - t.id else picked + t.id
                                    }
                                    .padding(horizontal = 13.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "#${t.name}",
                                        style = T.bodySm,
                                        color = if (on) Accent else Paper,
                                        fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (otherGroup != null) {
                                        Text(
                                            "当前：$otherGroup",
                                            style = T.micro,
                                            color = Muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (works > 0) {
                                    Spacer(Modifier.width(Space.s))
                                    Text(
                                        "$works 件",
                                        style = T.micro,
                                        color = if (on) Accent else Muted,
                                    )
                                }
                                if (on) {
                                    Spacer(Modifier.width(Space.xs))
                                    GIcon(GI.Check, Accent, size = 14.dp, strokeWidth = 2f)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(picked) }) {
                Text("确定", style = T.body, color = Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = T.body, color = Muted)
            }
        },
    )
}
