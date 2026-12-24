package com.yejing.artvault

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.MatchControls
import com.yejing.artvault.ui.component.RoundIconButton
import com.yejing.artvault.ui.component.TagLabel
import java.text.Collator
import java.util.Locale

/**
 * 标签分组的「适用角色范围」设置弹窗：可设为「全局通用」或「仅对指定角色出场的稿件生效」。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagGroupRoleScopeDialog(
    group: TagGroup,
    tax: Taxonomy,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    var globalMode by remember(group.id, group.roleIds) { mutableStateOf(group.roleIds.isEmpty()) }
    var pickedRoleIds by remember(group.id, group.roleIds) {
        mutableStateOf(group.roleIds.filter { rid -> tax.roles.any { it.id == rid } }.toSet())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        shape = RoundedCornerShape(24.dp),
        title = { Text("分组适用范围 · ${group.name}", style = T.titleSm, color = Paper) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "选择「仅对指定角色生效」后，此分组的「待补标」最少标签数规则只对有对应角色出场的稿件生效；未包含这些角色的稿件不要求打此分组标签。",
                    style = T.micro,
                    color = Muted,
                )
                AppSpringSegmentBar(
                    labels = listOf("全局通用", "指定角色"),
                    selectedIndex = if (globalMode) 0 else 1,
                    onSelect = { globalMode = it == 0 },
                    height = 38.dp,
                )
                if (!globalMode) {
                    if (tax.roles.isEmpty()) {
                        Text("库里还没有创建角色，请先在「分类 → 世界观·角色」里新建。", style = T.micro, color = Amber)
                    } else {
                        val groups = buildList {
                            tax.worlds.forEach { w ->
                                val rs = tax.rolesOf(w.id)
                                if (rs.isNotEmpty()) add(w.name to rs)
                            }
                            val loose = tax.roles.filter { it.worldId == null }
                            if (loose.isNotEmpty()) add("未归入世界观" to loose)
                        }
                        groups.forEach { (gTitle, rs) ->
                            GroupHint(gTitle)
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Ink),
                            ) {
                                rs.forEachIndexed { idx, r ->
                                    if (idx > 0) HairLine(Modifier.padding(horizontal = 12.dp), color = OutlineSoft)
                                    val on = r.id in pickedRoleIds
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 44.dp)
                                            .clickable {
                                                pickedRoleIds = if (on) pickedRoleIds - r.id else pickedRoleIds + r.id
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RelationAvatar(tax, r, Modifier.size(26.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            r.name,
                                            style = T.bodySm,
                                            color = if (on) Accent else Paper,
                                            fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (on) GIcon(GI.Check, Accent, size = 16.dp, strokeWidth = 2f)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = globalMode || pickedRoleIds.isNotEmpty(),
                onClick = {
                    val ordered = if (globalMode) emptyList() else tax.roles.map { it.id }.filter { it in pickedRoleIds }
                    onConfirm(ordered)
                },
            ) {
                Text(
                    "保存",
                    style = T.body,
                    color = if (globalMode || pickedRoleIds.isNotEmpty()) Accent else Muted,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = T.body, color = Muted)
            }
        },
    )
}

/** 标签字段：点开二级弹窗，搜索框同时就是新建框（多选） */
@Composable
internal fun TagField(
    selected: List<String>,
    placeholder: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CardBg)
            .border(1.dp, Outline, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (selected.isEmpty()) placeholder else selected.joinToString(" · "),
            style = T.bodySm,
            color = if (selected.isEmpty()) Muted else Paper,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected.isNotEmpty()) {
            Spacer(Modifier.width(Space.xs))
            Text("${selected.size}", style = T.num, color = Accent)
        }
        Spacer(Modifier.width(Space.xxs))
        GIcon(GI.ChevronRight, Muted, size = 15.dp, strokeWidth = 1.8f)
    }
}

private data class TagDialogSection(
    val key: String,
    val label: String,
    val roleScopeHint: String? = null,
    val muted: Boolean,
    val items: List<Triple<String, Int, List<String>>>,
)

internal data class TagFilterSelection(
    val included: Set<String> = emptySet(),
    val excluded: Set<String> = emptySet(),
    val matchAll: Boolean = false,
) {
    val active: Boolean get() = included.isNotEmpty() || excluded.isNotEmpty()
    val count: Int get() = included.size + excluded.size

    fun matches(artTags: List<String>): Boolean {
        if (included.isNotEmpty()) {
            val ok = if (matchAll) included.all { it in artTags } else included.any { it in artTags }
            if (!ok) return false
        }
        if (excluded.isNotEmpty() && excluded.any { it in artTags }) return false
        return true
    }

    fun summary(): String {
        val parts = ArrayList<String>(2)
        if (included.isNotEmpty()) {
            val sep = if (matchAll) " 且 " else " / "
            val head = included.take(2).joinToString(sep) { "#$it" }
            parts += if (included.size > 2) "$head +${included.size - 2}" else head
        }
        if (excluded.isNotEmpty()) {
            val first = excluded.first()
            parts += if (excluded.size == 1) "排除 #$first" else "排除 ${excluded.size} 个"
        }
        return parts.joinToString(" · ")
    }
}

/**
 * 全屏标签筛选页（复用筛选页「标签」Tab 交互：任一 OR / 全含 AND / 排除 + 分组折叠 + 实时命中件数）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagFilterDialog(
    pool: List<Pair<String, Int>>,
    tags: TagBook,
    current: TagFilterSelection,
    title: String,
    visible: Boolean,
    onDismiss: () -> Unit,
    onApply: (TagFilterSelection) -> Unit,
    previewMatchCount: ((TagFilterSelection) -> Int)? = null,
    tax: Taxonomy? = null,
    activeRoleIds: Set<String> = emptySet(),
    autoFoldIrrelevantRoles: Boolean = true,
) {
    FullScreenSlideDialog(visible = visible, onDismiss = onDismiss) {
        var included by remember(current) { mutableStateOf(current.included) }
        var excluded by remember(current) { mutableStateOf(current.excluded) }
        var matchAll by remember(current) { mutableStateOf(current.matchAll) }
        var includeMode by remember(current) {
            mutableStateOf(!(current.included.isEmpty() && current.excluded.isNotEmpty()))
        }
        var query by remember { mutableStateOf("") }
        var showCounts by rememberSaveable { mutableStateOf(true) }
        val listState = rememberLazyListState()

        val draft = TagFilterSelection(included = included, excluded = excluded, matchAll = matchAll)
        val previewCount = remember(draft, previewMatchCount) { previewMatchCount?.invoke(draft) }

        val allSorted = remember(pool, tags.all, included, excluded) {
            val counts = pool.toMap()
            val aliasesByName = tags.all.associate { it.name to it.aliases }
            val names = linkedSetOf<String>()
            pool.forEach { names.add(it.first) }
            included.forEach { names.add(it) }
            excluded.forEach { names.add(it) }
            val collator = Collator.getInstance(Locale.CHINA)
            names.map { name -> Triple(name, counts[name] ?: 0, aliasesByName[name].orEmpty()) }
                .sortedWith { a, b -> collator.compare(a.first, b.first) }
        }

        val gidByName = remember(tags.all) { tags.all.associate { it.name to it.groupId } }
        fun isIrrelevantGroup(g: TagGroup): Boolean =
            g.roleIds.isNotEmpty() && activeRoleIds.none { it in g.roleIds }

        val baseSections = remember(allSorted, tags.groups, tags.all, activeRoleIds, autoFoldIrrelevantRoles) {
            val byGroup = LinkedHashMap<String, MutableList<Triple<String, Int, List<String>>>>()
            tags.groups.forEach { g -> byGroup[g.id] = ArrayList() }
            val ungrouped = ArrayList<Triple<String, Int, List<String>>>()
            allSorted.forEach { item ->
                val gid = gidByName[item.first]
                val bucket = if (gid != null) byGroup[gid] else null
                if (bucket != null) bucket.add(item) else ungrouped.add(item)
            }
            val curRoleGroups = ArrayList<TagDialogSection>()
            val generalGroups = ArrayList<TagDialogSection>()
            val irrelevantGroups = ArrayList<TagDialogSection>()
            tags.groups.forEach { g ->
                val items = byGroup[g.id].orEmpty()
                if (items.isNotEmpty()) {
                    val scopeHint = if (g.roleIds.isNotEmpty()) {
                        val rNames = tax?.let { tx -> g.roleIds.mapNotNull { tx.roleName(it) } }.orEmpty()
                        if (rNames.isNotEmpty()) rNames.joinToString("·") else "指定角色"
                    } else null
                    val isCurRole = g.roleIds.isNotEmpty() && activeRoleIds.any { it in g.roleIds }
                    val irr = isIrrelevantGroup(g)
                    val sec = TagDialogSection(
                        key = "grp:${g.id}",
                        label = g.name,
                        roleScopeHint = scopeHint,
                        muted = irr && autoFoldIrrelevantRoles,
                        items = items,
                    )
                    when {
                        isCurRole -> curRoleGroups += sec
                        irr && autoFoldIrrelevantRoles -> irrelevantGroups += sec
                        else -> generalGroups += sec
                    }
                }
            }
            val hasRealGroups = curRoleGroups.isNotEmpty() || generalGroups.isNotEmpty() || irrelevantGroups.isNotEmpty()
            buildList {
                addAll(curRoleGroups)
                addAll(generalGroups)
                if (ungrouped.isNotEmpty()) {
                    add(
                        TagDialogSection(
                            key = "grp:__ungrouped__",
                            label = if (hasRealGroups) "未分组" else "",
                            muted = false,
                            items = ungrouped,
                        ),
                    )
                }
                addAll(irrelevantGroups)
            }
        }

        var collapsedKeys by remember(autoFoldIrrelevantRoles, activeRoleIds, tags.groups) {
            mutableStateOf(
                baseSections.filter { it.muted }.mapTo(HashSet()) { it.key }.toSet(),
            )
        }

        val q = query.trim()
        val visibleSections = remember(baseSections, q) {
            if (q.isEmpty()) baseSections
            else baseSections.mapNotNull { sec ->
                val groupMatched = sec.label.isNotBlank() && sec.label.contains(q, ignoreCase = true)
                val list = if (groupMatched) sec.items else sec.items.filter { (name, _, aliases) ->
                    name.contains(q, ignoreCase = true) || aliases.any { it.contains(q, ignoreCase = true) }
                }
                if (list.isEmpty()) null else sec.copy(items = list)
            }
        }

        val collapsibleKeys = remember(baseSections) {
            baseSections.filter { it.label.isNotBlank() }.map { it.key }.toSet()
        }
        val allCollapsed = collapsibleKeys.isNotEmpty() && collapsibleKeys.all { it in collapsedKeys }
        val hasCurPicked = if (includeMode) included.isNotEmpty() else excluded.isNotEmpty()

        LaunchedEffect(q) { listState.scrollToItem(0) }

        fun toggleTag(name: String) {
            if (includeMode) {
                if (name in included) {
                    included = included - name
                } else {
                    included = included + name
                    excluded = excluded - name
                }
            } else {
                if (name in excluded) {
                    excluded = excluded - name
                } else {
                    excluded = excluded + name
                    included = included - name
                }
            }
        }

        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIconButton(GI.Back, onClick = onDismiss, background = Color.Transparent)
                Spacer(Modifier.width(Space.xs))
                Text(
                    title,
                    style = T.titleSm,
                    color = Paper,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (draft.active) {
                    TextButton(onClick = {
                        included = emptySet()
                        excluded = emptySet()
                        matchAll = false
                        includeMode = true
                    }) {
                        Text("重置", style = T.label, color = Muted)
                    }
                }
                TextButton(onClick = { onApply(draft) }) {
                    val actionLabel = when {
                        previewCount != null -> "查看 $previewCount 件"
                        draft.active -> "应用 (${draft.count})"
                        else -> "确定"
                    }
                    Text(actionLabel, style = T.label, color = Accent, fontWeight = FontWeight.SemiBold)
                }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 15.dp),
            ) {
                Spacer(Modifier.height(6.dp))
                MatchControls(
                    choices = listOf("任一  OR", "全含  AND"),
                    current = if (matchAll) 1 else 0,
                    excluding = !includeMode,
                    setOperator = { op ->
                        includeMode = true
                        matchAll = (op == 1)
                    },
                    toggleExclusion = { includeMode = !includeMode },
                )
                Spacer(Modifier.height(10.dp))
                FullScreenSearchBar(query, { query = it }, "搜索标签、别名或分组")

                Row(
                    Modifier.fillMaxWidth().heightIn(min = 42.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (showCounts) "隐藏件数" else "显示件数",
                        style = T.label,
                        color = OnMid,
                        modifier = Modifier.clickable { showCounts = !showCounts }.padding(vertical = 9.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    if (collapsibleKeys.isNotEmpty() && q.isEmpty()) {
                        Text(
                            if (allCollapsed) "全部展开" else "全部折叠",
                            style = T.label,
                            color = OnMid,
                            modifier = Modifier
                                .clickable {
                                    collapsedKeys = if (allCollapsed) emptySet() else collapsibleKeys
                                }
                                .padding(8.dp),
                        )
                    }
                    if (hasCurPicked) {
                        Text(
                            if (includeMode) "清除包含" else "清除排除",
                            style = T.label,
                            color = if (includeMode) Accent else Warn,
                            modifier = Modifier
                                .clickable {
                                    if (includeMode) included = emptySet() else excluded = emptySet()
                                }
                                .padding(8.dp),
                        )
                    }
                }

                if (draft.active) {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        included.forEach { name ->
                            Text(
                                "#$name  ×",
                                style = T.bodySm,
                                color = Accent,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(AccentC)
                                    .border(1.dp, AccentC2, RoundedCornerShape(10.dp))
                                    .clickable { included = included - name }
                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                            )
                        }
                        excluded.forEach { name ->
                            Text(
                                "排除 #$name  ×",
                                style = T.bodySm,
                                color = Warn,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(WarnC)
                                    .border(1.dp, Warn.copy(alpha = 0.36f), RoundedCornerShape(10.dp))
                                    .clickable { excluded = excluded - name }
                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                if (allSorted.isEmpty()) {
                    Text(
                        "当前范围内暂无可用标签",
                        style = T.bodySm,
                        color = Muted,
                        modifier = Modifier.padding(vertical = 20.dp),
                    )
                } else {
                    LazyColumn(
                        Modifier.fillMaxWidth().weight(1f),
                        state = listState,
                        contentPadding = PaddingValues(bottom = 20.dp),
                    ) {
                        if (visibleSections.isEmpty()) {
                            item(key = "empty_match") {
                                Text("没有匹配的标签", color = Muted, style = T.bodySm, modifier = Modifier.padding(vertical = 12.dp))
                            }
                        }
                        visibleSections.forEach { sec ->
                            val folded = sec.key in collapsedKeys && q.isEmpty()
                            val hasSelected = sec.items.any { it.first in included || it.first in excluded }
                            if (sec.label.isNotBlank()) {
                                item(key = "heading:${sec.key}") {
                                    HairLine(color = OutlineSoft)
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clickable(enabled = q.isEmpty()) {
                                                collapsedKeys = if (folded) collapsedKeys - sec.key else collapsedKeys + sec.key
                                            },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (q.isEmpty()) {
                                            GIcon(
                                                if (folded) GI.ChevronRight else GI.ChevronDown,
                                                Muted,
                                                size = 15.dp,
                                            )
                                        }
                                        Text(
                                            sec.label,
                                            color = if (sec.muted) Muted else Paper,
                                            style = T.bodySm,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 6.dp),
                                        )
                                        sec.roleScopeHint?.let { hint ->
                                            Text(
                                                hint,
                                                style = T.micro,
                                                color = Muted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                        } ?: Spacer(Modifier.weight(1f))
                                        if (folded && hasSelected) {
                                            Text("已选", style = T.label, color = Accent)
                                        }
                                    }
                                }
                            }
                            if (!folded) {
                                item(key = "labels:${sec.key}") {
                                    FlowRow(
                                        Modifier.fillMaxWidth().padding(bottom = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        sec.items.forEach { (name, count, _) ->
                                            TagLabel(
                                                name = name,
                                                selected = name in included,
                                                excluded = name in excluded,
                                                count = count.takeIf { showCounts && count > 0 },
                                            ) { toggleTag(name) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 标签选择器（全屏 / 内嵌通用，复用筛选页的分组折叠 + 全宽 TagLabel 布局）：
 * - 独立打开时走全屏滑入页面，彻底避免窄弹窗挤压胶囊宽度；
 * - 顶部：搜索框（匹配标签名、别名与分组名，支持一键新建）+ 显示件数 / 全部折叠。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagPicker(
    pool: List<Pair<String, Int>>,
    tags: TagBook,
    current: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
    title: String = "标签",
    onlyFromPool: Boolean = false,
    allowCreate: Boolean = true,
    tax: Taxonomy? = null,
    activeRoleIds: Set<String> = emptySet(),
    autoFoldIrrelevantRoles: Boolean = false,
    embedded: Boolean = false,
    showFrequent: Boolean = false,
    visible: Boolean = true,
) {
    TagPickerFrame(embedded, visible, onDismiss) {
        var draft by remember(current) { mutableStateOf(current.distinct()) }
        val picked = if (embedded) current else draft
        // 高级筛选的长名单通过「仅看已选」核对，避免固定的已选区挤掉整个候选列表。
        val reviewable = !allowCreate && !embedded
        var onlyPicked by remember { mutableStateOf(false) }
        fun updatePicked(next: List<String>) {
            if (next.isEmpty()) onlyPicked = false
            if (embedded) onConfirm(next) else draft = next
        }
        var query by remember { mutableStateOf("") }
        var showCounts by rememberSaveable { mutableStateOf(false) }
        val listState = rememberLazyListState()
        val focusManager = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current

        val allSorted = remember(pool, tags.all, picked, onlyFromPool) {
            val counts = pool.toMap()
            val aliasesByName = tags.all.associate { it.name to it.aliases }
            val names = linkedSetOf<String>()
            if (!onlyFromPool) {
                tags.all.forEach { names.add(it.name) }
            }
            pool.forEach { names.add(it.first) }
            picked.forEach { names.add(it) }
            val collator = Collator.getInstance(Locale.CHINA)
            names.map { name -> Triple(name, counts[name] ?: 0, aliasesByName[name].orEmpty()) }
                .sortedWith { a, b -> collator.compare(a.first, b.first) }
        }

        val groupById = remember(tags.groups) { tags.groups.associateBy { it.id } }
        val gidByName = remember(tags.all) { tags.all.associate { it.name to it.groupId } }

        fun isIrrelevantGroup(g: TagGroup): Boolean =
            g.roleIds.isNotEmpty() && activeRoleIds.none { it in g.roleIds }

        val baseSections = remember(allSorted, tags.groups, tags.all, activeRoleIds, autoFoldIrrelevantRoles, showFrequent) {
            val byGroup = LinkedHashMap<String, MutableList<Triple<String, Int, List<String>>>>()
            tags.groups.forEach { g -> byGroup[g.id] = ArrayList() }
            val ungrouped = ArrayList<Triple<String, Int, List<String>>>()
            allSorted.forEach { item ->
                val gid = gidByName[item.first]
                val bucket = if (gid != null) byGroup[gid] else null
                if (bucket != null) bucket.add(item) else ungrouped.add(item)
            }

            val favItems = if (!showFrequent) emptyList() else allSorted
                .filter { item ->
                    val g = gidByName[item.first]?.let { groupById[it] }
                    g == null || !isIrrelevantGroup(g)
                }
                .sortedWith(compareByDescending<Triple<String, Int, List<String>>> { it.second }.thenBy { it.first })
                .take(20)

            val curRoleGroups = ArrayList<TagDialogSection>()
            val generalGroups = ArrayList<TagDialogSection>()
            val irrelevantGroups = ArrayList<TagDialogSection>()
            tags.groups.forEach { g ->
                val items = byGroup[g.id].orEmpty()
                if (items.isNotEmpty()) {
                    val scopeHint = if (g.roleIds.isNotEmpty()) {
                        val rNames = tax?.let { tx -> g.roleIds.mapNotNull { tx.roleName(it) } }.orEmpty()
                        if (rNames.isNotEmpty()) rNames.joinToString("·") else "指定角色"
                    } else null
                    val isCurRole = g.roleIds.isNotEmpty() && activeRoleIds.any { it in g.roleIds }
                    val irr = isIrrelevantGroup(g)
                    val sec = TagDialogSection(
                        key = "grp:${g.id}",
                        label = g.name,
                        roleScopeHint = scopeHint,
                        muted = irr && autoFoldIrrelevantRoles,
                        items = items,
                    )
                    when {
                        isCurRole -> curRoleGroups += sec
                        irr && autoFoldIrrelevantRoles -> irrelevantGroups += sec
                        else -> generalGroups += sec
                    }
                }
            }

            val hasRealGroups = curRoleGroups.isNotEmpty() || generalGroups.isNotEmpty() || irrelevantGroups.isNotEmpty()
            buildList {
                if (showFrequent && favItems.isNotEmpty()) {
                    add(TagDialogSection("__fav__", "常用", roleScopeHint = "高频 ${favItems.size}", muted = false, items = favItems))
                }
                addAll(curRoleGroups)
                addAll(generalGroups)
                if (ungrouped.isNotEmpty()) {
                    add(
                        TagDialogSection(
                            key = "grp:__ungrouped__",
                            label = if (hasRealGroups || (showFrequent && favItems.isNotEmpty())) "未分组" else "",
                            muted = false,
                            items = ungrouped,
                        ),
                    )
                }
                addAll(irrelevantGroups)
            }
        }

        var collapsedKeys by remember(autoFoldIrrelevantRoles, activeRoleIds, tags.groups) {
            mutableStateOf(
                baseSections.filter { it.muted }.mapTo(HashSet()) { it.key }.toSet(),
            )
        }

        val q = query.trim()
        val pickedSet = remember(picked) { picked.toSet() }
        val sections = remember(onlyPicked, pickedSet, allSorted, baseSections) {
            if (onlyPicked) listOf(TagDialogSection("__picked__", "", muted = false, items = allSorted.filter { it.first in pickedSet }))
            else baseSections
        }
        val visibleSections = remember(sections, q) {
            if (q.isEmpty()) sections
            else sections.mapNotNull { sec ->
                if (sec.key == "__fav__") return@mapNotNull null
                val groupMatched = sec.label.isNotBlank() && sec.label.contains(q, ignoreCase = true)
                val list = if (groupMatched) sec.items else sec.items.filter { (name, _, aliases) ->
                    name.contains(q, ignoreCase = true) || aliases.any { it.contains(q, ignoreCase = true) }
                }
                if (list.isEmpty()) null else sec.copy(items = list)
            }
        }

        val collapsibleKeys = remember(baseSections) {
            baseSections.filter { it.label.isNotBlank() }.map { it.key }.toSet()
        }
        val allCollapsed = collapsibleKeys.isNotEmpty() && collapsibleKeys.all { it in collapsedKeys }

        val hasExactInPool = remember(allSorted, q) {
            q.isNotEmpty() && allSorted.any { it.first.equals(q, ignoreCase = true) }
        }
        LaunchedEffect(q, onlyPicked) { listState.scrollToItem(0) }

        fun handleTagClick(name: String) {
            updatePicked(if (name in pickedSet) picked - name else picked + name)
            if (q.isNotEmpty()) {
                query = ""
                focusManager.clearFocus()
                keyboard?.hide()
            }
        }

        if (!embedded) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIconButton(GI.Back, onClick = onDismiss, background = Color.Transparent)
                Spacer(Modifier.width(Space.xs))
                Text(
                    title,
                    style = T.titleSm,
                    color = Paper,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (picked.isNotEmpty()) {
                    TextButton(onClick = { updatePicked(emptyList()) }) {
                        Text("清空", style = T.label, color = Muted)
                    }
                }
                TextButton(onClick = { onConfirm(picked) }) {
                    Text(
                        if (picked.isEmpty()) "确定" else "确定 (${picked.size})",
                        style = T.label,
                        color = Accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = if (embedded) 0.dp else 15.dp),
        ) {
            if (!embedded) Spacer(Modifier.height(4.dp))
            FullScreenSearchBar(query, { query = it }, if (onlyPicked) "搜索已选标签" else "搜索标签、别名或分组")

            Row(
                Modifier.fillMaxWidth().heightIn(min = 42.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (showCounts) "隐藏件数" else "显示件数",
                    style = T.label,
                    color = OnMid,
                    modifier = Modifier.clickable { showCounts = !showCounts }.padding(vertical = 9.dp),
                )
                Spacer(Modifier.weight(1f))
                if (reviewable && picked.isNotEmpty()) {
                    Text(
                        if (onlyPicked) "查看全部" else "仅看已选",
                        style = T.label, color = if (onlyPicked) Accent else OnMid,
                        modifier = Modifier.clickable { onlyPicked = !onlyPicked }.padding(8.dp),
                    )
                }
                if (!onlyPicked && collapsibleKeys.isNotEmpty() && q.isEmpty()) {
                    Text(
                        if (allCollapsed) "全部展开" else "全部折叠",
                        style = T.label,
                        color = OnMid,
                        modifier = Modifier
                            .clickable {
                                collapsedKeys = if (allCollapsed) emptySet() else collapsibleKeys
                            }
                            .padding(8.dp),
                    )
                }
            }

            if (picked.isNotEmpty() && !reviewable) {
                FlowRow(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    picked.forEach { name ->
                        Text(
                            "#$name  ×",
                            style = T.bodySm,
                            color = Accent,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(AccentC)
                                .border(1.dp, AccentC2, RoundedCornerShape(10.dp))
                                .clickable { updatePicked(picked - name) }
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            if (allowCreate && q.isNotEmpty() && !hasExactInPool) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentC)
                        .clickable {
                            if (q !in pickedSet) updatePicked(picked + q)
                            query = ""
                            focusManager.clearFocus()
                            keyboard?.hide()
                        }
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GIcon(GI.Plus, Accent, size = 15.dp, strokeWidth = 2f)
                    Spacer(Modifier.width(Space.s))
                    Text(
                        "添加新标签「$q」",
                        style = T.body,
                        color = Accent,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            if (allSorted.isEmpty()) {
                Text(
                    if (allowCreate) "库里还没有标签，在上面输入即可新建" else "暂无可选标签",
                    style = T.bodySm,
                    color = Muted,
                    modifier = Modifier.padding(vertical = 20.dp),
                )
            } else {
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f),
                    state = listState,
                    contentPadding = PaddingValues(bottom = 20.dp),
                ) {
                    if (visibleSections.isEmpty()) {
                        item(key = "empty_match") {
                            Text("没有匹配的标签", color = Muted, style = T.bodySm, modifier = Modifier.padding(vertical = 12.dp))
                        }
                    }
                    visibleSections.forEach { sec ->
                        val folded = sec.key in collapsedKeys && q.isEmpty()
                        val selCount = sec.items.count { it.first in pickedSet }
                        if (sec.label.isNotBlank()) {
                            item(key = "heading:${sec.key}") {
                                HairLine(color = OutlineSoft)
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clickable(enabled = q.isEmpty()) {
                                            collapsedKeys = if (folded) collapsedKeys - sec.key else collapsedKeys + sec.key
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (q.isEmpty()) {
                                        GIcon(
                                            if (folded) GI.ChevronRight else GI.ChevronDown,
                                            Muted,
                                            size = 15.dp,
                                        )
                                    }
                                    Text(
                                        sec.label,
                                        color = if (sec.muted) Muted else Paper,
                                        style = T.bodySm,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 6.dp),
                                    )
                                    sec.roleScopeHint?.let { hint ->
                                        Text(
                                            hint,
                                            style = T.micro,
                                            color = Muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                    } ?: Spacer(Modifier.weight(1f))
                                    if (folded && selCount > 0) {
                                        Text("已选 $selCount", style = T.label, color = Accent)
                                    }
                                }
                            }
                        }
                        if (!folded) {
                            item(key = "labels:${sec.key}") {
                                FlowRow(
                                    Modifier.fillMaxWidth().padding(bottom = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    sec.items.forEach { (name, count, _) ->
                                        TagLabel(
                                            name = name,
                                            selected = name in pickedSet,
                                            count = count.takeIf { showCounts && count > 0 },
                                        ) { handleTagClick(name) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TagPickerFrame(
    embedded: Boolean,
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    if (embedded) {
        if (visible) Column(Modifier.fillMaxSize(), content = content)
        return
    }
    FullScreenSlideDialog(visible = visible, onDismiss = onDismiss) {
        Column(Modifier.fillMaxSize(), content = content)
    }
}
