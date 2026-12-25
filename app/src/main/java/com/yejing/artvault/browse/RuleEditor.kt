package com.yejing.artvault.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yejing.artvault.*
import com.yejing.artvault.ui.component.*
import kotlinx.coroutines.delay

internal fun FilterRule.editorTitle() = when (this) {
    is FilterRule.TagMatch -> "标签"
    is FilterRule.TagCount -> "标签数量"
    is FilterRule.RoleRule -> "角色"
    is FilterRule.PriceRule -> "价格"
    is FilterRule.TextRule -> "文本与正则"
    is FilterRule.CountRule -> "版本与创作"
}

@Composable
internal fun SheetDragHandleScope.RuleEditor(
    initial: FilterRule,
    exclude: Boolean,
    isNew: Boolean = false,
    tax: Taxonomy,
    tags: TagBook,
    tagPool: List<Pair<String, Int>>,
    artists: ArtistBook?,
    artistPool: List<Pair<String, Int>>,
    onCancel: () -> Unit,
    onRemove: (() -> Unit)?,
    preview: (FilterRule) -> Int?,
    onDone: (FilterRule) -> Unit,
) {
    var rule by remember(initial) { mutableStateOf(initial) }
    var numbers by remember(initial, isNew) {
        val blankNewPrice = isNew && initial is FilterRule.PriceRule &&
            initial.kind == PriceRuleKind.Compare && initial.value == 0L && initial.maxValue == null
        mutableStateOf(if (blankNewPrice) RuleNumbers("", "") else RuleNumbers.from(initial))
    }
    val candidate = numbers.applyTo(rule)
    val problem = remember(rule, numbers, tax.roles, tags.all, tags.groups) {
        if (candidate == null) numbers.error(rule) else candidate.problem(tax, tags)
    }
    // 输入期间只预览当前副本，快速连续输入时不反复扫描全库。
    var count by remember(candidate) { mutableStateOf<Int?>(null) }
    LaunchedEffect(candidate, problem) {
        if (candidate != null && problem == null) {
            delay(160)
            count = preview(candidate)
        }
    }
    RuleSheet(
        title = (if (exclude) "排除条件 · " else "") + rule.editorTitle(),
        close = onCancel,
        action = {
            if (onRemove != null) TextButton(onClick = onRemove) { Text("移除", color = Warn, style = T.bodySm) }
        },
        footer = {
            Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                if (problem != null && (initial != candidate || onRemove != null)) {
                    Text(problem, style = T.bodySm, color = Warn,
                        modifier = Modifier.padding(bottom = 10.dp))
                }
                PrimaryButton(
                    text = count?.let { "完成 · 保留 $it 件" } ?: "完成",
                    enabled = candidate != null && problem == null,
                    onClick = { if (candidate != null && problem == null) onDone(candidate) },
                )
            }
        },
    ) {
        Spacer(Modifier.height(8.dp))
        when (val r = rule) {
            is FilterRule.TagMatch -> {
                ChoiceTrack(listOf("任一", "全含", "均不含"), r.mode.ordinal, Modifier.fillMaxWidth(), 48.dp, trackColor = Ink) {
                    rule = r.copy(mode = TagMatchMode.entries[it])
                }
                PickTags(tax, tags, tagPool, r.tagNames) { rule = r.copy(tagNames = it) }
            }
            is FilterRule.TagCount -> TagCountEditor(r, tax, tags, tagPool) { rule = it }
            is FilterRule.RoleRule -> RoleRuleEditor(r, tax) { rule = it }
            is FilterRule.PriceRule -> {
                RuleChoice("价格条件", r.kind, PriceRuleKind.entries, { it.label }) { rule = r.copy(kind = it) }
            }
            is FilterRule.TextRule -> TextRuleEditor(r, artists, artistPool) { rule = it }
            is FilterRule.CountRule -> {
                RuleChoice("统计项目", r.kind, MetaCountKind.entries, { it.label }) { rule = r.copy(kind = it) }
            }
        }
        val current = rule
        val compareRoles = current is FilterRule.TagCount && current.targetKind == TagCountTarget.ActiveRoles
        val op = if (current is FilterRule.TagCount) current.op else current.numberOp
        if (op != null) {
            val choices = if (compareRoles) NumOp.entries - NumOp.Between else NumOp.entries
            RuleChoice("比较方式", op, choices, { if (it == NumOp.Between) "介于（含两端）" else "${it.label}  ${it.symbol}" }) { next ->
                rule = when (current) {
                    is FilterRule.TagCount -> current.copy(op = next)
                    is FilterRule.RoleRule -> current.copy(op = next)
                    is FilterRule.PriceRule -> current.copy(op = next)
                    is FilterRule.CountRule -> current.copy(op = next)
                    else -> current
                }
            }
            if (!compareRoles) {
                ValueFields(numbers, op == NumOp.Between, current is FilterRule.PriceRule) { numbers = it }
            }
            if (current is FilterRule.TagCount) {
                TagCountSemanticHint(current, numbers, tags)
            }
        }
    }
}

@Composable
private fun TagCountSemanticHint(rule: FilterRule.TagCount, numbers: RuleNumbers, tags: TagBook) {
    val scopeText = when (rule.scope) {
        TagScopeKind.All -> "全部标签数"
        TagScopeKind.Group -> {
            val g = if (rule.groupId.isEmpty()) "未分组" else tags.groupById(rule.groupId)?.name ?: "所选分组"
            "「$g」标签数"
        }
        TagScopeKind.Pattern -> {
            val p = rule.pattern.trim()
            if (p.isEmpty()) "匹配条件的标签数" else "匹配「$p」的标签数"
        }
        TagScopeKind.Picked -> if (rule.tagNames.isEmpty()) "所选标签命中数" else "所选 ${rule.tagNames.size} 个标签的命中数"
    }
    val opText = when (rule.op) {
        NumOp.Eq -> "等于"
        NumOp.Ne -> "不等于"
        NumOp.Lt -> "少于"
        NumOp.Lte -> "不超过"
        NumOp.Gt -> "多于"
        NumOp.Gte -> "至少为"
        NumOp.Between -> "介于"
    }
    val summary = when {
        rule.targetKind == TagCountTarget.ActiveRoles ->
            "$scopeText $opText 出场主角色数（适合排查多人图漏标）"
        rule.op == NumOp.Between -> {
            val lo = numbers.low.ifBlank { "?" }
            val hi = numbers.high.ifBlank { "?" }
            "$scopeText 介于 $lo ~ $hi 个之间"
        }
        else -> {
            val n = numbers.low.ifBlank { "?" }
            "$scopeText $opText $n 个"
        }
    }
    Spacer(Modifier.height(10.dp))
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Ink)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Text("含义：$summary", style = T.micro, color = OnMid)
    }
}

@Composable
private fun TagCountEditor(
    rule: FilterRule.TagCount,
    tax: Taxonomy,
    tags: TagBook,
    tagPool: List<Pair<String, Int>>,
    change: (FilterRule.TagCount) -> Unit,
) {
    RuleChoice("统计范围", rule.scope, TagScopeKind.entries, { it.label }) { nextScope ->
        val nextTarget = if (nextScope == TagScopeKind.All) TagCountTarget.Number else rule.targetKind
        change(rule.copy(scope = nextScope, targetKind = nextTarget))
    }
    when (rule.scope) {
        TagScopeKind.Group -> {
            val groups = remember(tags.groups) { tags.groups.map { it.id } + "" }
            RuleChoice("标签分组", rule.groupId, groups, { id ->
                if (id.isEmpty()) "未分组" else tags.groupById(id)?.name ?: "已删分组"
            }) { change(rule.copy(groupId = it)) }
        }
        TagScopeKind.Pattern -> {
            ChoiceTrack(listOf("名称包含", "匹配正则"), if (rule.useRegex) 1 else 0, Modifier.fillMaxWidth(), 48.dp, trackColor = Ink) {
                change(rule.copy(useRegex = it == 1))
            }
            Spacer(Modifier.height(10.dp))
            Field(rule.pattern, { change(rule.copy(pattern = it)) }, if (rule.useRegex) "例如 服|裙|装" else "标签名中的文字")
            if (rule.pattern.isNotBlank()) {
                val (hits, error) = remember(rule.pattern, rule.useRegex, tags.all) {
                    FilterRuleEngine.previewMatchingTags(rule, tags)
                }
                if (error == null) {
                    val sample = hits.joinToString("、", limit = 5, truncated = "等")
                    Text("匹配 ${hits.size} 个标签" + if (sample.isEmpty()) "" else " · $sample",
                        style = T.bodySm, color = OnMid, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        TagScopeKind.Picked -> PickTags(tax, tags, tagPool, rule.tagNames) { change(rule.copy(tagNames = it)) }
        TagScopeKind.All -> Unit
    }
    if (rule.scope != TagScopeKind.All || rule.targetKind == TagCountTarget.ActiveRoles) {
        Text("比较对象", style = T.bodySm, color = OnMid, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
        ChoiceTrack(
            labels = listOf("固定数字", "出场人数"),
            index = if (rule.targetKind == TagCountTarget.Number) 0 else 1,
            modifier = Modifier.fillMaxWidth(),
            height = 44.dp,
            trackColor = Ink,
        ) {
            val next = if (it == 0) TagCountTarget.Number else TagCountTarget.ActiveRoles
            val op = if (next == TagCountTarget.ActiveRoles && rule.op == NumOp.Between) NumOp.Lt else rule.op
            change(rule.copy(targetKind = next, op = op))
        }
    }
}

@Composable
private fun PickTags(
    tax: Taxonomy,
    tags: TagBook,
    pool: List<Pair<String, Int>>,
    selected: List<String>,
    onPicked: (List<String>) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    RuleLink("选择标签", selected.selectionText()) { open = true }
    TagPicker(
        visible = open, showFrequent = true, pool = pool, tags = tags, current = selected,
        title = "选择标签", allowCreate = false, tax = tax,
        onDismiss = { open = false }, onConfirm = { open = false; onPicked(it) },
    )
}

@Composable
private fun RoleRuleEditor(rule: FilterRule.RoleRule, tax: Taxonomy, change: (FilterRule.RoleRule) -> Unit) {
    val named = rule.kind.isPeople
    ChoiceTrack(listOf("指定角色", "统计人数"), if (named) 0 else 1, Modifier.fillMaxWidth(), 46.dp, trackColor = Ink) {
        if ((it == 0) != named) change(rule.copy(kind = if (it == 0) RoleRuleKind.IncludeAny else RoleRuleKind.ActiveCount))
    }
    if (named) {
        val kinds = listOf(RoleRuleKind.IncludeAny, RoleRuleKind.IncludeAll, RoleRuleKind.ExcludeAny)
        Text("出场要求", style = T.bodySm, color = OnMid, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
        ChoiceTrack(
            labels = listOf("任一", "同框", "均不含"),
            index = kinds.indexOf(rule.kind).coerceAtLeast(0),
            modifier = Modifier.fillMaxWidth(),
            height = 44.dp,
            selectedColor = if (rule.kind == RoleRuleKind.ExcludeAny) Warn else Accent,
            trackColor = Ink,
        ) { change(rule.copy(kind = kinds[it])) }
        Spacer(Modifier.height(4.dp))
        var open by remember { mutableStateOf(false) }
        RuleLink("选择角色", tax.ruleRoleNames(rule.roleIds).selectionText()) { open = true }
        RolePickerDialog(
            visible = open,
            tax = tax,
            initial = rule.roleIds,
            onDismiss = { open = false },
            onConfirm = { picked ->
                open = false
                change(rule.copy(roleIds = picked))
            },
            excludeTone = rule.kind == RoleRuleKind.ExcludeAny,
            allowEmpty = false,
        )
    } else {
        val kinds = listOf(RoleRuleKind.ActiveCount, RoleRuleKind.AllCount, RoleRuleKind.PetCount)
        Text("统计对象", style = T.bodySm, color = OnMid, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
        ChoiceTrack(
            labels = listOf("主角色", "全部角色", "附属角色"),
            index = kinds.indexOf(rule.kind).coerceAtLeast(0),
            modifier = Modifier.fillMaxWidth(),
            height = 44.dp,
            trackColor = Ink,
        ) { change(rule.copy(kind = kinds[it])) }
    }
}

@Composable
private fun TextRuleEditor(
    rule: FilterRule.TextRule,
    artists: ArtistBook?,
    artistPool: List<Pair<String, Int>>,
    change: (FilterRule.TextRule) -> Unit,
) {
    RuleChoice("匹配字段", rule.field, TextFieldKind.entries, { it.label }) { change(rule.copy(field = it)) }
    RuleChoice("匹配方式", rule.op, TextOp.entries, { it.label }) { change(rule.copy(op = it)) }
    if (!rule.op.needsValue) return
    Field(rule.pattern, { change(rule.copy(pattern = it)) }, if (rule.op.isRegex) "正则表达式（忽略大小写）" else "要匹配的文字")
    if (rule.field == TextFieldKind.ArtistName && artists != null && !rule.op.isRegex) {
        var open by remember { mutableStateOf(false) }
        RuleLink("从画师名册填入", "") { open = true }
        ArtistPickerDialog(
            visible = open, pool = artistPool, artists = artists, current = rule.pattern, allowCustom = false,
            onDismiss = { open = false }, onPick = { open = false; change(rule.copy(pattern = it)) },
        )
    }
}

@Composable
private fun ValueFields(values: RuleNumbers, range: Boolean, price: Boolean, change: (RuleNumbers) -> Unit) {
    if (!price) {
        CountField(if (range) "下限" else "数量", values.low) { change(values.copy(low = it)) }
        if (range) {
            Spacer(Modifier.height(8.dp))
            CountField("上限", values.high) { change(values.copy(high = it)) }
        }
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val name = if (range) "下限" else "金额"
        Field(values.low, { change(values.copy(low = it.filter(Char::isDigit))) }, name, kb = KeyboardType.Number,
            modifier = Modifier.weight(1f).semantics { contentDescription = name })
        if (range) {
            Text("至", style = T.bodySm, color = OnMid)
            Field(values.high, { change(values.copy(high = it.filter(Char::isDigit))) }, "上限", kb = KeyboardType.Number,
                modifier = Modifier.weight(1f).semantics { contentDescription = "上限" })
        }
        Text("元", style = T.body, color = OnMid)
    }
}

@Composable
private fun CountField(title: String, value: String, change: (String) -> Unit) {
    val current = value.toIntOrNull() ?: 0
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = T.bodySm, color = OnMid, modifier = Modifier.width(66.dp))
        TextButton(
            onClick = { change((current - 1).toString()) }, enabled = current > 0,
            modifier = Modifier.size(48.dp).semantics { contentDescription = "减少$title" },
            contentPadding = PaddingValues(0.dp),
        ) { Text("−", style = T.title, color = if (current > 0) Accent else Muted) }
        Field(value, { change(it.filter(Char::isDigit)) }, title, kb = KeyboardType.Number,
            modifier = Modifier.weight(1f).semantics { contentDescription = title })
        TextButton(
            onClick = { change((current + 1).toString()) }, enabled = current < Int.MAX_VALUE,
            modifier = Modifier.size(48.dp).semantics { contentDescription = "增加$title" },
            contentPadding = PaddingValues(0.dp),
        ) { Glyph(Mark.Add, Accent) }
    }
}

@Composable
private fun <V> RuleChoice(title: String, value: V, choices: List<V>, label: (V) -> String, change: (V) -> Unit) {
    var show by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable(role = SemanticRole.Button) { show = true }.heightIn(min = 52.dp)
        .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = T.bodySm, color = OnMid)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Text(label(value), style = T.body, color = Paper)
        }
        GIcon(GI.ChevronRight, Muted, size = 15.dp)
    }
    fun select(option: V) {
        change(option)
        show = false
    }
    if (choices.size > 10) {
        FullScreenSlideDialog(visible = show, onDismiss = { show = false }) {
            var query by remember { mutableStateOf("") }
            val state = rememberLazyListState()
            val shown = choices.filter { label(it).contains(query.trim(), true) }
            LaunchedEffect(query) { state.scrollToItem(0) }
            Column(Modifier.fillMaxSize()) {
                PageHeading(title, { show = false })
                FullScreenSearchBar(query, { query = it }, "搜索$title", Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f).selectableGroup(),
                    state = state,
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    if (shown.isEmpty()) item {
                        Text("没有匹配项", style = T.bodySm, color = Muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp))
                    }
                    items(shown) { option ->
                        val on = value == option
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 54.dp)
                                    .background(if (on) AccentC else Color.Transparent)
                                    .clickable { select(option) }
                                    .padding(horizontal = 16.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    label(option),
                                    style = T.body,
                                    color = if (on) Accent else Paper,
                                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (on) GIcon(GI.Check, Accent, size = 16.dp, strokeWidth = 2.1f)
                            }
                            HairLine(Modifier.padding(horizontal = 16.dp), color = OutlineSoft)
                        }
                    }
                }
            }
        }
    } else if (show) {
        AlertDialog(
            onDismissRequest = { show = false }, containerColor = CardBg,
            title = { Text(title, color = Paper, style = T.titleSm) },
            text = {
                LazyColumn(Modifier.fillMaxWidth().selectableGroup()) {
                    items(choices) { option -> OptionRow(label(option), value == option) { select(option) } }
                }
            },
            confirmButton = { TextButton(onClick = { show = false }) { Text("取消", color = OnMid) } },
        )
    }
}
