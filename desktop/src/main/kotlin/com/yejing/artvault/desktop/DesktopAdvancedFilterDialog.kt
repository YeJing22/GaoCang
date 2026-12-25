package com.yejing.artvault.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.yejing.artvault.FilterRule
import com.yejing.artvault.FilterRuleEngine
import com.yejing.artvault.FilterRuleGroup
import com.yejing.artvault.FilterRuleTemplate
import com.yejing.artvault.MetaCountKind
import com.yejing.artvault.NumOp
import com.yejing.artvault.PriceRuleKind
import com.yejing.artvault.RoleRuleKind
import com.yejing.artvault.TagCountTarget
import com.yejing.artvault.TagMatchMode
import com.yejing.artvault.TagScopeKind
import com.yejing.artvault.TextFieldKind
import com.yejing.artvault.TextOp
import com.yejing.artvault.tagPool

/**
 * 桌面端宽体「高级条件构建器」弹窗：
 * 两层条件组（组内 AND、组间 OR）+ 5 类积木原地胶囊编辑 + 实时命中件数与正则标签预览。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopAdvancedFilterDialog(
    state: DesktopVaultState,
    onDismiss: () -> Unit,
) {
    val repair = state.repairingPreset
    val baseFilter = repair?.filter ?: state.filter
    var groups by remember(baseFilter.ruleGroups) {
        val init = baseFilter.activeRuleGroups
        mutableStateOf(if (init.isNotEmpty()) init else listOf(FilterRuleGroup()))
    }
    var pickingTagFor by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var showTemplatePicker by remember { mutableStateOf(false) }

    val templates = remember(state.tax.roles, state.tags.all, state.tags.groups) {
        FilterRuleEngine.defaultTemplates(state.tax, state.tags)
    }
    val sections = remember(groups) { groups.sections() }
    var showLogic by remember { mutableStateOf(false) }
    val hasAnyRule = remember(groups) { groups.any { it.rules.isNotEmpty() } }
    val naturalSummary = remember(groups, state.tax.roles, state.tags.all, state.tags.groups) {
        FilterRuleEngine.summarizeGroupsNatural(groups, state.tax, state.tags)
    }

    val tagPool0 = remember(state.arts, state.tags.all) { tagPool(state.arts, state.tags) }
    val baseArts = remember(state.arts, baseFilter, state.activeTab.scope, state.nav, state.names, state.tax, state.tags) {
        state.queryGallery(baseFilter.copy(ruleGroups = emptyList()))
    }
    val issue = remember(groups, state.tax, state.tags) { groups.firstProblem(state.tax, state.tags) }
    val preview = remember(baseArts, groups, state.tax, state.tags, state.names) {
        if (issue == null) previewDesktopRules(baseArts, groups, FilterRuleEngine.EvalContext(state.tax, state.names, state.tags, groups))
        else null
    }
    val totalHits = preview?.total ?: 0

    fun updateGroup(gIdx: Int, transform: (FilterRuleGroup) -> FilterRuleGroup) {
        groups = groups.mapIndexed { i, g -> if (i == gIdx) transform(g) else g }
    }

    fun updateRule(gIdx: Int, rIdx: Int, next: FilterRule) {
        updateGroup(gIdx) { g ->
            g.copy(rules = g.rules.mapIndexed { j, r -> if (j == rIdx) next else r })
        }
    }

    fun removeRule(gIdx: Int, rIdx: Int) {
        updateGroup(gIdx) { g ->
            g.copy(rules = g.rules.filterIndexed { j, _ -> j != rIdx })
        }
    }

    fun addRule(gIdx: Int, rule: FilterRule) {
        updateGroup(gIdx) { g -> g.copy(rules = g.rules + rule) }
    }

    fun defaultTagRule(): FilterRule.TagCount {
        val firstGrp = state.tags.groups.firstOrNull()
        return if (firstGrp != null) {
            FilterRule.TagCount(scope = TagScopeKind.Group, groupId = firstGrp.id, op = NumOp.Eq, value = 1)
        } else {
            FilterRule.TagCount(scope = TagScopeKind.Pattern, pattern = "", useRegex = false, op = NumOp.Eq, value = 1)
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .width(700.dp)
                .glassModalSurface(shape = RoundedCornerShape(18.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(repair?.let { "补全预设 · ${it.name}" } ?: "高级筛选条件", color = Paper, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("组内全部满足，条件组之间取并集，最后剔除排除组。", color = Muted, fontSize = 11.5.sp)
                }
                if (hasAnyRule) {
                    DChip("常用模板…", selected = false) { showTemplatePicker = true }
                    Spacer(Modifier.width(6.dp))
                    DChip("清空全部", excluded = true) { groups = listOf(FilterRuleGroup()) }
                    Spacer(Modifier.width(6.dp))
                }
                DIconButton(DI.Close, onClick = onDismiss)
            }

            if (hasAnyRule) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CHigh)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(naturalSummary, color = Paper, fontSize = 12.sp, modifier = Modifier.weight(1f),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(10.dp))
                    DButton("查看逻辑", { showLogic = true }, compact = true)
                }
            }

            val scroll = rememberScrollState()
            Box(Modifier.fillMaxWidth().heightIn(max = 470.dp).weight(1f, fill = false)) {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(scroll).padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!hasAnyRule) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Ink)
                                .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("常用场景模板（点一下直接填入，再微调参数）", color = Accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            templates.forEach { tpl ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(CardBg)
                                        .border(1.dp, OutlineSoft, RoundedCornerShape(9.dp))
                                        .clickable { groups = tpl.groups }
                                        .padding(horizontal = 11.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(tpl.title, color = Paper, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                    Text(tpl.subtitle, color = Muted, fontSize = 11.sp)
                                }
                            }
                        }
                    }

                    sections.forEachIndexed { displayIndex, section ->
                        val gIdx = section.index
                        val grp = section.group
                        val isExc = grp.exclude
                        if (displayIndex > 0) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f).height(1.dp).background(OutlineSoft))
                                Text(
                                    when { !isExc -> "或"; section.ordinal == 1 -> "从以上结果排除"; else -> "再排除" },
                                    color = if (isExc) Warn else Accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .padding(horizontal = 10.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(if (isExc) Warn.copy(alpha = 0.16f) else AccentC)
                                        .padding(horizontal = 10.dp, vertical = 2.dp),
                                )
                                Box(Modifier.weight(1f).height(1.dp).background(OutlineSoft))
                            }
                        }

                    val grpHits = preview?.hits?.get(gIdx) ?: 0

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isExc) Warn.copy(alpha = 0.08f) else Ink)
                                .border(1.dp, if (isExc) Warn.copy(alpha = 0.5f) else OutlineSoft, RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    "${section.title} · 同时满足以下条件",
                                    color = if (isExc) Warn else Paper,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    if (grp.rules.isEmpty()) "空组不生效" else if (issue != null) "待补全" else if (isExc) "排除 $grpHits 件" else "命中 $grpHits 件",
                                    color = if (isExc) Warn else Accent,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                Spacer(Modifier.width(8.dp))
                                DChip(if (isExc) "切为满足组" else "切为排除组", false) {
                                    updateGroup(gIdx) { it.copy(exclude = !it.exclude) }
                                }
                                if (groups.size > 1) {
                                    Spacer(Modifier.width(6.dp))
                                    DChip("删除此组", excluded = true) {
                                        groups = groups.filterIndexed { i, _ -> i != gIdx }
                                            .ifEmpty { listOf(FilterRuleGroup()) }
                                    }
                                }
                            }

                            if (grp.rules.isEmpty()) {
                                Text(
                                    if (isExc) "同时符合这组条件的作品会从候选中移除。"
                                    else "选择下方条件开始筛选，同一组内的条件需全部满足。",
                                    color = Muted,
                                    fontSize = 11.5.sp,
                                )
                            } else {
                                grp.rules.forEachIndexed { rIdx, rule ->
                                    DesktopRuleCard(
                                        state = state,
                                        rule = rule,
                                        isExcludeGroup = isExc,
                                        onChange = { next -> updateRule(gIdx, rIdx, next) },
                                        onRemove = { removeRule(gIdx, rIdx) },
                                        onPickTags = { pickingTagFor = gIdx to rIdx },
                                    )
                                }
                            }

                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                DChip("＋ 标签(含/不含)", false) { addRule(gIdx, FilterRule.TagMatch()) }
                                DChip("＋ 标签数量", false) { addRule(gIdx, defaultTagRule()) }
                                DChip("＋ 角色条件", false) { addRule(gIdx, FilterRule.RoleRule()) }
                                DChip("＋ 价格条件", false) { addRule(gIdx, FilterRule.PriceRule()) }
                                DChip("＋ 文本/正则", false) { addRule(gIdx, FilterRule.TextRule()) }
                                DChip("＋ 版本/画师数", false) { addRule(gIdx, FilterRule.CountRule()) }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CHigh)
                                .border(1.dp, Outline, RoundedCornerShape(10.dp))
                                .clickable { groups = groups + FilterRuleGroup(exclude = false) }
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            DIcon(DI.Plus, Accent, size = 14.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("添加满足组", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Warn.copy(alpha = 0.12f))
                                .border(1.dp, Warn.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .clickable { groups = groups + FilterRuleGroup(exclude = true) }
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            DIcon(DI.Plus, Warn, size = 14.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("添加排除组", color = Warn, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Box(Modifier.matchParentSize()) { DVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight()) }
            }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                val activeCount = groups.sumOf { it.rules.size }
                Text(
                    issue ?: if (activeCount == 0) "当前未添加高级条件" else
                        "候选 ${preview?.included} 件 · 去重排除 ${(preview?.included ?: 0) - totalHits} 件 · 保留 $totalHits / ${baseArts.size} 件",
                    color = if (issue == null) Accent else Warn,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                DButton("取消", onClick = onDismiss)
                Spacer(Modifier.width(8.dp))
                DButton(
                    enabled = issue == null,
                    text = if (issue != null) "待补全" else if (activeCount == 0) "清空并关闭" else "应用筛选 ($totalHits 件)",
                    primary = true,
                    onClick = {
                        val cleaned = groups.filter { it.rules.isNotEmpty() }.map { g -> g.copy(rules = g.rules.map { it.forApply() }) }
                        state.filter = baseFilter.copy(ruleGroups = cleaned)
                        onDismiss()
                    },
                )
            }
        }
    }

    if (showLogic) {
        DModalCard("筛选逻辑", "满足组取并集，排除组只统计候选中的作品。同一件作品只扣一次。", { showLogic = false }) {
            val scrolling = rememberScrollState()
            Box(Modifier.fillMaxWidth().heightIn(max = 420.dp).weight(1f, fill = false)) {
                Column(Modifier.padding(end = 12.dp).verticalScroll(scrolling), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (sections.none { !it.group.exclude && it.group.rules.isNotEmpty() }) {
                        Text("没有满足组，当前范围内的 ${baseArts.size} 件作品全部作为候选。", color = OnMid, fontSize = 12.sp)
                    }
                    for (section in sections.filter { it.group.rules.isNotEmpty() }) {
                        val hits = preview?.hits?.get(section.index)
                        val color = if (section.group.exclude) Warn else Accent
                        Text(section.title + (hits?.let { " · $it 件" } ?: ""), color = color, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(FilterRuleEngine.summarizeGroup(section.group, state.tax, state.tags), color = Paper, fontSize = 13.sp)
                    }
                }
                Box(Modifier.matchParentSize()) { DVerticalScrollbar(scrolling, Modifier.align(Alignment.CenterEnd).fillMaxHeight()) }
            }
            Spacer(Modifier.height(12.dp))
            Text(issue ?: "去重后共 ${preview?.included} 件候选，排除 ${(preview?.included ?: 0) - totalHits} 件，保留 $totalHits 件。",
                color = if (issue == null) Accent else Warn, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }

    if (showTemplatePicker) {
        var pickedTpl by remember { mutableStateOf<FilterRuleTemplate?>(null) }
        Dialog(onDismissRequest = { showTemplatePicker = false }) {
            Column(
                modifier = Modifier
                    .width(460.dp)
                    .glassModalSurface(shape = RoundedCornerShape(16.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    if (pickedTpl == null) "选择常用场景模板" else "应用「${pickedTpl!!.title}」",
                    color = Paper,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                val sel = pickedTpl
                if (sel == null) {
                    templates.forEach { tpl ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(CHigh)
                                .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
                                .clickable { pickedTpl = tpl }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(tpl.title, color = Paper, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(tpl.subtitle, color = Muted, fontSize = 11.5.sp)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        DButton("取消", onClick = { showTemplatePicker = false })
                    }
                } else {
                    Text(sel.subtitle, color = Muted, fontSize = 12.sp)
                    Text("当前已有条件，你想替换当前条件还是追加到末尾？", color = Paper, fontSize = 12.5.sp)
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        DButton("取消", onClick = { showTemplatePicker = false })
                        Spacer(Modifier.width(8.dp))
                        DButton("追加到末尾", onClick = {
                            groups = groups.filter { it.rules.isNotEmpty() } + sel.groups
                            showTemplatePicker = false
                        })
                        Spacer(Modifier.width(8.dp))
                        DButton("替换当前", primary = true, onClick = {
                            groups = sel.groups
                            showTemplatePicker = false
                        })
                    }
                }
            }
        }
    }

    pickingTagFor?.let { (gIdx, rIdx) ->
        val rule = groups.getOrNull(gIdx)?.rules?.getOrNull(rIdx)
        when (rule) {
            is FilterRule.TagMatch -> DesktopTagPickerDialog(
                pool = tagPool0,
                tags = state.tags,
                current = rule.tagNames,
                title = "选择标签",
                allowCreate = false,
                tax = state.tax,
                onDismiss = { pickingTagFor = null },
                onConfirm = { picked ->
                    pickingTagFor = null
                    updateRule(gIdx, rIdx, rule.copy(tagNames = picked))
                },
            )
            is FilterRule.TagCount -> DesktopTagPickerDialog(
                pool = tagPool0,
                tags = state.tags,
                current = rule.tagNames,
                title = "选择要计数的标签",
                allowCreate = false,
                tax = state.tax,
                onDismiss = { pickingTagFor = null },
                onConfirm = { picked ->
                    pickingTagFor = null
                    updateRule(gIdx, rIdx, rule.copy(tagNames = picked))
                },
            )
            else -> pickingTagFor = null
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopRuleCard(
    state: DesktopVaultState,
    rule: FilterRule,
    isExcludeGroup: Boolean,
    onChange: (FilterRule) -> Unit,
    onRemove: () -> Unit,
    onPickTags: () -> Unit,
) {
    val label = when (rule) {
        is FilterRule.TagMatch -> "标签（含 / 不含）"
        is FilterRule.TagCount -> "标签数量"
        is FilterRule.RoleRule -> "角色条件"
        is FilterRule.PriceRule -> "价格条件"
        is FilterRule.TextRule -> "文本 / 正则"
        is FilterRule.CountRule -> "版本 / 画师数"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(CardBg)
            .border(1.dp, OutlineSoft, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(label, color = if (isExcludeGroup) Warn else Accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            DIconButton(DI.Close, size = 22.dp, iconSize = 12.dp, onClick = onRemove)
        }

        when (rule) {
            is FilterRule.TagMatch -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    TagMatchMode.entries.forEach { m ->
                        DChip(m.label, selected = rule.mode == m) { onChange(rule.copy(mode = m)) }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(CHigh)
                        .border(1.dp, Outline, RoundedCornerShape(8.dp))
                        .clickable(onClick = onPickTags)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (rule.tagNames.isEmpty()) "点击选择标签（如 #公式服）…"
                        else rule.tagNames.joinToString("  ") { "#$it" },
                        color = if (rule.tagNames.isEmpty()) Muted else Paper,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f),
                    )
                    DIcon(DI.ChevronRight, Muted, size = 14.dp)
                }
            }

            is FilterRule.TagCount -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    TagScopeKind.entries.forEach { sk ->
                        DChip(sk.label, selected = rule.scope == sk) { onChange(rule.copy(scope = sk, targetKind = if (sk == TagScopeKind.All) TagCountTarget.Number else rule.targetKind)) }
                    }
                }
                when (rule.scope) {
                    TagScopeKind.Group -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            state.tags.groups.forEach { g ->
                                DChip(g.name, selected = rule.groupId == g.id) { onChange(rule.copy(groupId = g.id)) }
                            }
                            DChip("未分组", selected = rule.groupId.isEmpty()) { onChange(rule.copy(groupId = "")) }
                        }
                    }
                    TagScopeKind.Pattern -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DTextField(
                                value = rule.pattern,
                                onValueChange = { onChange(rule.copy(pattern = it)) },
                                placeholder = if (rule.useRegex) "输入正则，如 服|裙|装" else "输入标签关键词，如 服",
                                modifier = Modifier.weight(1f),
                            )
                            DChip("正则", selected = rule.useRegex) { onChange(rule.copy(useRegex = !rule.useRegex)) }
                        }
                        val (matched, err) = remember(rule.pattern, rule.useRegex, state.tags.all) {
                            FilterRuleEngine.previewMatchingTags(rule, state.tags)
                        }
                        if (err != null) {
                            Text("正则有误：$err", color = Warn, fontSize = 11.sp)
                        } else if (rule.pattern.isNotBlank()) {
                            val txt = if (matched.isEmpty()) "当前库内暂无匹配标签"
                            else "命中 ${matched.size} 个标签：${matched.take(8).joinToString(" ") { "#$it" }}${if (matched.size > 8) " …" else ""}"
                            Text(txt, color = if (matched.isEmpty()) Muted else OnMid, fontSize = 11.sp)
                        }
                    }
                    TagScopeKind.Picked -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(CHigh)
                                .border(1.dp, Outline, RoundedCornerShape(8.dp))
                                .clickable(onClick = onPickTags)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (rule.tagNames.isEmpty()) "点击选择指定标签…" else rule.tagNames.joinToString(" ") { "#$it" },
                                color = if (rule.tagNames.isEmpty()) Muted else Paper,
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            DIcon(DI.ChevronRight, Muted, size = 14.dp)
                        }
                    }
                    TagScopeKind.All -> Unit
                }

                DesktopNumOpRow(rule.op, allowBetween = rule.targetKind == TagCountTarget.Number) { op ->
                    onChange(rule.copy(op = op, maxValue = if (op == NumOp.Between) (rule.maxValue ?: (rule.value + 1)) else null))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (rule.targetKind == TagCountTarget.Number) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DTextField(
                                value = rule.value.takeUnless { it < 0 }?.toString().orEmpty(),
                                onValueChange = { s -> onChange(rule.copy(value = s.filter(Char::isDigit).take(4).toIntOrNull() ?: -1)) },
                                placeholder = "数量",
                                modifier = Modifier.width(68.dp),
                            )
                            if (rule.op == NumOp.Between) {
                                Text("~", color = Muted, fontSize = 12.sp)
                                DTextField(
                                    value = (rule.maxValue ?: rule.value).takeUnless { it < 0 }?.toString().orEmpty(),
                                    onValueChange = { s -> onChange(rule.copy(maxValue = s.filter(Char::isDigit).take(4).toIntOrNull() ?: -1)) },
                                    placeholder = "上限",
                                    modifier = Modifier.width(68.dp),
                                )
                            } else {
                                Text("个", color = Muted, fontSize = 12.sp)
                            }
                        }
                    }
                    val cmpRoles = rule.targetKind == TagCountTarget.ActiveRoles
                    if (rule.scope != TagScopeKind.All || cmpRoles) DChip(
                        if (cmpRoles) "出场人数 · 切回固定数字" else "与出场人数比较（不含附属）",
                        selected = cmpRoles,
                    ) {
                        val nextTarget = if (cmpRoles) TagCountTarget.Number else TagCountTarget.ActiveRoles
                        val nextOp = if (nextTarget == TagCountTarget.ActiveRoles && rule.op == NumOp.Between) NumOp.Lt else rule.op
                        onChange(rule.copy(targetKind = nextTarget, op = nextOp))
                    }
                }
                if (rule.inputProblem(state.tax, state.tags) == null) {
                    Text(FilterRuleEngine.summarizeRule(rule, state.tax, state.tags), color = OnMid, fontSize = 11.5.sp)
                }
            }

            is FilterRule.RoleRule -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    RoleRuleKind.entries.forEach { rk ->
                        DChip(rk.label, selected = rule.kind == rk) { onChange(rule.copy(kind = rk)) }
                    }
                }
                when (rule.kind) {
                    RoleRuleKind.ActiveCount, RoleRuleKind.AllCount, RoleRuleKind.PetCount -> {
                        DesktopNumOpRow(rule.op, allowBetween = true) { op ->
                            onChange(rule.copy(op = op, maxValue = if (op == NumOp.Between) (rule.maxValue ?: (rule.value + 1)) else null))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DTextField(
                                value = rule.value.takeUnless { it < 0 }?.toString().orEmpty(),
                                onValueChange = { s -> onChange(rule.copy(value = s.filter(Char::isDigit).take(3).toIntOrNull() ?: -1)) },
                                placeholder = "数量",
                                modifier = Modifier.width(68.dp),
                            )
                            if (rule.op == NumOp.Between) {
                                Text("~", color = Muted, fontSize = 12.sp)
                                DTextField(
                                    value = (rule.maxValue ?: rule.value).takeUnless { it < 0 }?.toString().orEmpty(),
                                    onValueChange = { s -> onChange(rule.copy(maxValue = s.filter(Char::isDigit).take(3).toIntOrNull() ?: -1)) },
                                    placeholder = "上限",
                                    modifier = Modifier.width(68.dp),
                                )
                            }
                        }
                    }
                    RoleRuleKind.IncludeAny, RoleRuleKind.IncludeAll, RoleRuleKind.ExcludeAny -> {
                        DesktopWorldRolePicker(
                            tax = state.tax, activeWorldId = state.filter.worldId,
                            selectedRoleIds = rule.roleIds.toSet(),
                            onConfirm = { onChange(rule.copy(roleIds = it.included.toList())) },
                        )
                    }
                }
            }

            is FilterRule.PriceRule -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    PriceRuleKind.entries.forEach { pk ->
                        DChip(pk.label, selected = rule.kind == pk) { onChange(rule.copy(kind = pk)) }
                    }
                }
                if (rule.kind == PriceRuleKind.Compare) {
                    DesktopNumOpRow(rule.op, allowBetween = true) { op ->
                        onChange(rule.copy(op = op, maxValue = if (op == NumOp.Between) (rule.maxValue ?: (rule.value + 99L)) else null))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DTextField(
                            value = rule.value.takeUnless { it < 0 }?.toString().orEmpty(),
                            onValueChange = { s -> onChange(rule.copy(value = s.filter(Char::isDigit).take(8).toLongOrNull() ?: -1L)) },
                            placeholder = "金额 ¥",
                            modifier = Modifier.width(100.dp),
                        )
                        if (rule.op == NumOp.Between) {
                            Text("~", color = Muted, fontSize = 12.sp)
                            DTextField(
                                value = (rule.maxValue ?: rule.value).takeUnless { it < 0 }?.toString().orEmpty(),
                                onValueChange = { s -> onChange(rule.copy(maxValue = s.filter(Char::isDigit).take(8).toLongOrNull() ?: -1L)) },
                                placeholder = "上限 ¥",
                                modifier = Modifier.width(100.dp),
                            )
                        }
                    }
                }
            }

            is FilterRule.TextRule -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    TextFieldKind.entries.forEach { fk ->
                        DChip(fk.label, selected = rule.field == fk) { onChange(rule.copy(field = fk)) }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    TextOp.entries.forEach { op ->
                        DChip(op.label, selected = rule.op == op) { onChange(rule.copy(op = op)) }
                    }
                }
                if (rule.op != TextOp.IsEmpty && rule.op != TextOp.NotEmpty) {
                    val isRegex = rule.op == TextOp.RegexMatch || rule.op == TextOp.RegexNotMatch
                    DTextField(
                        value = rule.pattern,
                        onValueChange = { onChange(rule.copy(pattern = it)) },
                        placeholder = if (isRegex) "输入正则表达式（默认不区分大小写）" else "输入匹配文本",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (isRegex && rule.pattern.isNotBlank()) {
                        val err = remember(rule.pattern) {
                            FilterRuleEngine.compileRegex(rule.pattern.trim()).exceptionOrNull()?.message?.lineSequence()?.firstOrNull()
                        }
                        if (err != null) Text("正则有误：$err", color = Warn, fontSize = 11.sp)
                    }
                }
            }

            is FilterRule.CountRule -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    MetaCountKind.entries.forEach { mk ->
                        DChip(mk.label, selected = rule.kind == mk) { onChange(rule.copy(kind = mk)) }
                    }
                }
                if (rule.kind == MetaCountKind.VersionCount || rule.kind == MetaCountKind.ArtistCount) {
                    DesktopNumOpRow(rule.op, allowBetween = true) { op ->
                        onChange(rule.copy(op = op, maxValue = if (op == NumOp.Between) (rule.maxValue ?: (rule.value + 1)) else null))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DTextField(
                            value = rule.value.takeUnless { it < 0 }?.toString().orEmpty(),
                            onValueChange = { s -> onChange(rule.copy(value = s.filter(Char::isDigit).take(3).toIntOrNull() ?: -1)) },
                            placeholder = "数量",
                            modifier = Modifier.width(68.dp),
                        )
                        if (rule.op == NumOp.Between) {
                            Text("~", color = Muted, fontSize = 12.sp)
                            DTextField(
                                value = (rule.maxValue ?: rule.value).takeUnless { it < 0 }?.toString().orEmpty(),
                                onValueChange = { s -> onChange(rule.copy(maxValue = s.filter(Char::isDigit).take(3).toIntOrNull() ?: -1)) },
                                placeholder = "上限",
                                modifier = Modifier.width(68.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopNumOpRow(
    selected: NumOp,
    allowBetween: Boolean,
    onSelect: (NumOp) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        NumOp.entries.filter { allowBetween || it != NumOp.Between }.forEach { op ->
            DChip(if (op == NumOp.Between) "介于" else "${op.symbol} ${op.label}", selected = selected == op) {
                onSelect(op)
            }
        }
    }
}
