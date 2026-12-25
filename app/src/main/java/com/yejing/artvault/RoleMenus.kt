package com.yejing.artvault

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.HairLine

internal class RoleOption(
    val title: String,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
    val detail: String? = null,
    val section: String? = null,
    val line: String? = null,
    val onClick: () -> Unit,
)

/** 选择项共用一张底，细线只画在相邻项之间。长文字在菜单里完整换行。 */
@Composable
internal fun RoleMenu(
    onDismiss: () -> Unit,
    options: List<RoleOption>,
    width: Dp = 204.dp,
    expanded: Boolean = true,
) {
    var shownOptions by remember { mutableStateOf(options) }
    if (expanded && options.isNotEmpty()) shownOptions = options
    AppDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.width(width),
        maxHeight = 356.dp,
        shape = RoundedCornerShape(15.dp),
    ) {
        shownOptions.forEachIndexed { index, item ->
            if (index != 0) HairLine(Modifier.padding(horizontal = 15.dp), color = OutlineSoft)
            item.section?.let {
                Text(it, style = T.label, color = Muted, modifier = Modifier.padding(start = 15.dp, top = 9.dp, bottom = 2.dp))
            }
            val tint = when {
                !item.enabled -> Muted
                item.destructive -> Warn
                item.selected -> Accent
                else -> OnMid
            }
            AppDropdownMenuItem(
                text = {
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        item.line?.let {
                            RelationLine(it, Modifier.size(34.dp, 16.dp))
                            Spacer(Modifier.width(12.dp))
                        }
                        Text(item.title, style = T.bodySm, color = tint, modifier = Modifier.weight(1f))
                        item.detail?.let {
                            Spacer(Modifier.width(10.dp))
                            Text(it, style = T.label, color = if (item.selected) Accent else Muted)
                        }
                        if (item.selected) {
                            Spacer(Modifier.width(9.dp))
                            GIcon(GI.Check, Accent, size = 16.dp)
                        }
                    }
                },
                enabled = item.enabled,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                onClick = { onDismiss(); item.onClick() },
            )
        }
    }
}

@Composable
internal fun RelationLine(style: String, modifier: Modifier, tint: Color = OnMid) {
    Canvas(modifier) {
        val dash = if (style == "dashed") PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())) else null
        val dy = if (style == "double") 2.dp.toPx() else 0f
        fun stroke(y: Float) {
            drawLine(tint, Offset(0f, y), Offset(size.width, y), 1.4.dp.toPx(), StrokeCap.Round, pathEffect = dash)
        }
        stroke(center.y - dy)
        if (dy != 0f) stroke(center.y + dy)
    }
}

@Composable
internal fun RoleSelector(
    title: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    description: String = title,
    width: Dp = 204.dp,
    options: () -> List<RoleOption>,
) {
    var open by remember { mutableStateOf(false) }
    val tint = if (!enabled) Muted else if (active || open) Accent else OnMid
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(10.dp))
                .semantics { contentDescription = description }
                .clickable(enabled = enabled, role = SemanticRole.Button) { open = true }
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Text(title, style = T.bodySm, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(4.dp))
            GIcon(GI.ChevronDown, tint, size = 15.dp)
        }
        RoleMenu(
            onDismiss = { open = false },
            options = if (open && enabled) options() else emptyList(),
            width = width,
            expanded = open && enabled,
        )
    }
}
