package com.yejing.artvault.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yejing.artvault.*
import com.yejing.artvault.ui.component.*

private sealed interface RulePanel {
    data class Add(val target: RuleTarget) : RulePanel
    data class Edit(val target: RuleTarget, val rule: FilterRule) : RulePanel
    data class Actions(val section: RuleSection) : RulePanel
    data object Templates : RulePanel
    data class ApplyTemplate(val template: FilterRuleTemplate) : RulePanel
    data object Preview : RulePanel
}

/** 第四页仅管理当前打开的面板。条件由 FilterSheet 持有，翻页、应用和清空共用同一份草稿。 */
@Composable
internal fun AdvancedFilterScreen(
    groups: List<FilterRuleGroup>,
    tax: Taxonomy,
    tags: TagBook,
    tagPool: List<Pair<String, Int>>,
    artists: ArtistBook?,
    artistPool: List<Pair<String, Int>>,
    resultCount: Int?,
    countFor: (List<FilterRuleGroup>) -> Int?,
    onChange: (List<FilterRuleGroup>) -> Unit,
) {
    val sections = remember(groups) { groups.ruleSections() }
    val templates = remember(tax.roles, tags.all, tags.groups) { FilterRuleEngine.defaultTemplates(tax, tags) }
    val listState = rememberLazyListState()
    var panel by remember { mutableStateOf<RulePanel?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    fun dismiss() { panel = null }
    fun commit(next: List<FilterRuleGroup>, reveal: Int? = null) {
        dismiss()
        onChange(next)
        if (reveal != null) {
            val position = next.ruleSections().indexOfFirst { it.index == reveal }
            if (position >= 0) listState.requestScrollToItem(position)
        }
    }
    fun applyTemplate(template: FilterRuleTemplate, append: Boolean) {
        val next = if (append) groups + template.groups else template.groups
        commit(next, if (append) groups.size else 0)
    }
    fun add(exclude: Boolean) { panel = RulePanel.Add(RuleTarget(null, exclude)) }

    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 6.dp)) {
        if (sections.isEmpty()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 22.dp)) {
                RuleAction("添加条件", Mark.Add, Accent) { add(false) }
                HairLine(color = OutlineSoft)
                RuleAction("添加排除组", Mark.Omit, OnMid) { add(true) }
                Spacer(Modifier.height(22.dp))
                Text("场景模板", style = T.bodySm, color = OnMid, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(8.dp))
                Column(Modifier.clip(RoundedCornerShape(14.dp)).background(CardBg).padding(horizontal = 14.dp)) {
                    TemplateList(templates) { applyTemplate(it, false) }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { panel = RulePanel.Preview }, contentPadding = PaddingValues(end = 8.dp)) {
                    Text("查看逻辑", style = T.bodySm, color = Accent)
                    GIcon(GI.ChevronRight, Accent, size = 14.dp)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { panel = RulePanel.Templates }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("模板", style = T.bodySm, color = OnMid)
                }
                TextButton(onClick = { confirmClear = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("清空高级", style = T.bodySm, color = OnMid)
                }
            }
            val onlyExclusions = sections.all { it.group.exclude }
            if (onlyExclusions) {
                Text("从当前范围中排除", style = T.bodySm, color = OnMid, modifier = Modifier.padding(bottom = 4.dp))
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState, contentPadding = PaddingValues(bottom = 22.dp)) {
                sections.forEachIndexed { idx, section ->
                    item(key = "sec_${section.index}") {
                        if (idx > 0) {
                            val entersExclude = section.group.exclude && !sections[idx - 1].group.exclude
                            Spacer(Modifier.height(if (entersExclude) 16.dp else 10.dp))
                        }
                        val target = RuleTarget(section.index, section.group.exclude)
                        RuleGroupBlock(
                            section, tax, tags,
                            onMenu = { panel = RulePanel.Actions(section) },
                            onEdit = { i -> panel = RulePanel.Edit(target.copy(row = i), section.group.rules[i]) },
                            onAdd = { panel = RulePanel.Add(target) },
                        )
                    }
                }
                item(key = "add_groups") {
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val newGroup = if (onlyExclusions) "添加条件" else "添加另一组"
                        GroupAddButton(newGroup, Mark.Add, Accent, Modifier.weight(1f)) { add(false) }
                        GroupAddButton("添加排除组", Mark.Omit, OnMid, Modifier.weight(1f)) { add(true) }
                    }
                }
            }
        }
    }

    // 浮层盖住外层的「保存 / 查看」，长名单选择器再覆盖单条编辑区。
    AppModalSheetHost(target = panel, onDismiss = ::dismiss) { current ->
        when (current) {
            is RulePanel.Add -> RuleSheet(if (current.target.exclude) "添加排除条件" else "添加条件", ::dismiss) {
                val choices = listOf(
                    FilterRule.TagMatch() to "任一、全含或均不含",
                    FilterRule.TagCount(groupId = tags.groups.firstOrNull()?.id.orEmpty()) to "按分组、名称或指定标签计数",
                    FilterRule.RoleRule(kind = RoleRuleKind.IncludeAny) to "指定角色或统计人数",
                    FilterRule.PriceRule() to "金额、未填或无偿",
                    FilterRule.TextRule() to "标题、备注、版本名、平台或画师名",
                    FilterRule.CountRule() to "版本数、画师人数或自制",
                )
                choices.forEachIndexed { index, (rule, hint) ->
                    if (index > 0) HairLine(color = OutlineSoft)
                    RuleLink(rule.editorTitle(), hint) { panel = RulePanel.Edit(current.target, rule) }
                }
            }
            is RulePanel.Edit -> {
                // 退场期间宿主暂留上一次内容，读打开时的下标和列表，避免已删除的行再次参与预览。
                val original = remember(current) { groups }
                RuleEditor(
                    initial = current.rule, exclude = current.target.exclude, isNew = current.target.row == null,
                    tax = tax, tags = tags, tagPool = tagPool, artists = artists, artistPool = artistPool,
                    onCancel = ::dismiss,
                    onRemove = if (current.target.row == null) null else ({ commit(current.target.remove(original)) }),
                    preview = { rule ->
                        val next = current.target.put(original, rule)
                        if (next.hasIncompleteRule(tax, tags)) null else countFor(next)
                    },
                    onDone = { rule ->
                        val next = current.target.put(original, rule)
                        commit(next, if (current.target.group == null) next.lastIndex else null)
                    },
                )
            }
            is RulePanel.Actions -> {
                val section = current.section
                val exclude = section.group.exclude
                val hits = remember(current) { section.hits(groups, resultCount, countFor) }
                RuleSheet(section.title, ::dismiss) {
                    if (hits != null) {
                        Text(if (exclude) "候选中匹配 $hits 件" else "本组单独匹配 $hits 件",
                            style = T.bodySm, color = OnMid, modifier = Modifier.padding(bottom = 8.dp))
                    }
                    RuleAction(if (exclude) "改为条件组" else "改为排除组", if (exclude) Mark.Add else Mark.Omit, Paper) {
                        val next = groups.toMutableList()
                        next[section.index] = section.group.copy(exclude = !exclude)
                        commit(next, section.index)
                    }
                    HairLine(color = OutlineSoft)
                    RuleAction("删除此组", Mark.Cross, Warn) {
                        commit(groups.filterIndexed { i, _ -> i != section.index })
                    }
                }
            }
            RulePanel.Templates -> RuleSheet("场景模板", ::dismiss) {
                TemplateList(templates) { panel = RulePanel.ApplyTemplate(it) }
            }
            is RulePanel.ApplyTemplate -> RuleSheet(current.template.title, ::dismiss) {
                val template = current.template
                RuleLink("追加到现有条件", if (template.groups.any { it.exclude }) "追加的排除组对所有条件组生效" else "满足任一条件组即可入选") {
                    applyTemplate(template, true)
                }
                HairLine(color = OutlineSoft)
                RuleLink("替换高级条件", "其他三页的筛选保持不变") { applyTemplate(template, false) }
            }
            RulePanel.Preview -> RuleSheet("筛选逻辑", ::dismiss) {
                val candidates = remember(groups, resultCount, countFor) {
                    if (resultCount == null || groups.none { it.exclude }) resultCount
                    else countFor(groups.filterNot { it.exclude })
                }
                if (resultCount != null && candidates != null) {
                    Text(
                        if (groups.any { it.exclude }) "候选 $candidates 件，剔除 ${candidates - resultCount} 件，保留 $resultCount 件"
                        else "当前范围内命中 $resultCount 件",
                        style = T.body, fontWeight = FontWeight.SemiBold, color = Paper,
                    )
                }
                val include = sections.filterNot { it.group.exclude }
                val exclude = sections.filter { it.group.exclude }
                if (include.isEmpty()) Text("从当前范围的全部稿件中筛选", style = T.bodySm, color = OnMid)
                else LogicBlock(if (include.size == 1) "符合以下条件" else "满足以下任一组", include, tax, tags, Accent)
                if (exclude.isNotEmpty()) {
                    val title = if (exclude.size == 1) "排除符合以下条件的稿件" else "排除符合以下任一组的稿件"
                    LogicBlock(title, exclude, tax, tags, Warn)
                }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false }, containerColor = CardBg,
            title = { Text("清空高级条件？", style = T.titleSm, color = Paper) },
            text = { Text("其他三页的筛选和已保存的组合会保留。", style = T.body, color = OnMid) },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消", color = OnMid) } },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; onChange(emptyList()) }) { Text("清空高级", color = Warn) }
            },
        )
    }
}

@Composable
private fun RuleGroupBlock(
    section: RuleSection,
    tax: Taxonomy,
    tags: TagBook,
    onMenu: () -> Unit,
    onEdit: (Int) -> Unit,
    onAdd: () -> Unit,
) {
    val group = section.group
    val tint = if (group.exclude) Warn else Accent
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (section.number > 1) {
            Text("或", style = T.bodySm, color = tint, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(12.dp))
        }
        val title = when {
            group.exclude && group.rules.size > 1 -> "${section.title} · 同时满足才排除"
            group.rules.size > 1 -> "${section.title} · 全部满足"
            else -> section.title
        }
        Text(title, style = T.body, color = if (group.exclude) Warn else Paper, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f))
        Tool(Mark.More, "${section.title}更多操作", OnMid, Modifier.size(48.dp), onMenu)
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardBg)) {
        group.rules.forEachIndexed { index, rule ->
            val line = remember(rule, tax.roles, tax.worlds, tags.groups) { rule.describe(tax, tags) }
            val problem = remember(rule, tax.roles, tags.groups, tags.all) { rule.problem(tax, tags) }
            Row(
                Modifier.fillMaxWidth().clickable(role = SemanticRole.Button, onClickLabel = "编辑条件") { onEdit(index) }
                    .heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(line.field, style = T.bodySm, color = OnMid, maxLines = 1, modifier = Modifier.width(68.dp))
                Text(problem ?: line.condition, style = T.body, color = if (problem == null) Paper else Warn,
                    modifier = Modifier.weight(1f))
                GIcon(GI.ChevronRight, Muted, size = 15.dp)
            }
            HairLine(Modifier.padding(horizontal = 14.dp), OutlineSoft)
        }
        RuleAction("添加条件", Mark.Add, tint, Modifier.padding(horizontal = 12.dp), onAdd)
    }
}

@Composable
private fun GroupAddButton(label: String, mark: Mark, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CardBg)
            .clickable(onClick = onClick, role = SemanticRole.Button)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(mark, color, 17.dp)
        Spacer(Modifier.width(7.dp))
        Text(label, style = T.bodySm, color = color, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun RuleAction(label: String, mark: Mark, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick, role = SemanticRole.Button).heightIn(min = 50.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Glyph(mark, color, 18.dp)
        Text(label, style = T.body, color = color, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun TemplateList(templates: List<FilterRuleTemplate>, choose: (FilterRuleTemplate) -> Unit) {
    templates.forEachIndexed { index, template ->
        if (index > 0) HairLine(color = OutlineSoft)
        RuleLink(template.title, "") { choose(template) }
    }
}

@Composable
internal fun RuleLink(title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = SemanticRole.Button, onClick = onClick)
            .heightIn(min = 54.dp).padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = T.body, color = Paper, fontWeight = FontWeight.Medium)
            if (value.isNotBlank()) Text(value, style = T.bodySm, color = OnMid)
        }
        GIcon(GI.ChevronRight, Muted, size = 16.dp)
    }
}

@Composable
private fun LogicBlock(title: String, sections: List<RuleSection>, tax: Taxonomy, tags: TagBook, tint: Color) {
    Text(title, style = T.bodySm, color = tint, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 18.dp))
    sections.forEachIndexed { index, section ->
        val summary = section.group.rules.joinToString("，且") { rule ->
            val line = rule.describe(tax, tags, full = true)
            rule.problem(tax, tags)?.let { "${line.field}（$it）" } ?: line.field + line.condition
        }
        Text((if (index > 0) "或　" else "") + summary, color = Paper, style = T.body,
            modifier = Modifier.padding(top = 8.dp))
    }
}

/** 弹层只滚内容，键盘弹出时仍保留标题和底部操作。 */
@Composable
internal fun SheetDragHandleScope.RuleSheet(
    title: String,
    close: () -> Unit,
    action: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().then(handleModifier), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = T.titleSm, color = Paper, modifier = Modifier.weight(1f))
            action?.invoke()
            Tool(Mark.Cross, "关闭", OnMid, Modifier.size(48.dp), close)
        }
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            content()
        }
        footer?.invoke()
    }
}
