package com.yejing.artvault.browse

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yejing.artvault.Accent
import com.yejing.artvault.AccentC
import com.yejing.artvault.AccentC2
import com.yejing.artvault.Art
import com.yejing.artvault.CHigh
import com.yejing.artvault.CardBg
import com.yejing.artvault.Filter
import com.yejing.artvault.FilterRule
import com.yejing.artvault.FilterRuleEngine
import com.yejing.artvault.FilterRuleGroup
import com.yejing.artvault.FilterRuleTemplate
import com.yejing.artvault.Ink
import com.yejing.artvault.MetaCountKind
import com.yejing.artvault.Muted
import com.yejing.artvault.NumOp
import com.yejing.artvault.OnMid
import com.yejing.artvault.Outline
import com.yejing.artvault.OutlineSoft
import com.yejing.artvault.Paper
import com.yejing.artvault.Paper70
import com.yejing.artvault.PriceRuleKind
import com.yejing.artvault.RoleRuleKind
import com.yejing.artvault.Space
import com.yejing.artvault.T
import com.yejing.artvault.TagBook
import com.yejing.artvault.TagCountTarget
import com.yejing.artvault.TagMatchMode
import com.yejing.artvault.TagPicker
import com.yejing.artvault.TagScopeKind
import com.yejing.artvault.Taxonomy
import com.yejing.artvault.TextFieldKind
import com.yejing.artvault.TextOp
import com.yejing.artvault.VaultNames
import com.yejing.artvault.Warn
import com.yejing.artvault.WarnC
import com.yejing.artvault.tagPool
import com.yejing.artvault.ui.component.ChipPill
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.HairLine
import com.yejing.artvault.ui.component.PrimaryButton
import com.yejing.artvault.ui.component.RoundIconButton

/**
 * 手机端全屏「高级条件构建器」：
 * - 两层条件组：组内「满足全部 (AND)」，多组之间「满足任一组 (OR)」；
 * - 5 类积木均在卡片内原地胶囊直选（仅多选具体标签时复用 TagPicker），底部实时预览总命中数。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdvancedFilterScreen(
    arts: List<Art>,
    baseFilter: Filter,
    tax: Taxonomy,
    names: VaultNames,
    tags: TagBook,
    onApply: (List<FilterRuleGroup>) -> Unit,
    onClose: () -> Unit,
    embedded: Boolean = false,
    onGroupsChange: ((List<FilterRuleGroup>) -> Unit)? = null,
) {
    if (!embedded) BackHandler { onClose() }

    var groups by remember(baseFilter.ruleGroups.isEmpty()) {
        val init = baseFilter.ruleGroups.filter { it.rules.isNotEmpty() }
        mutableStateOf(if (init.isNotEmpty()) init else listOf(FilterRuleGroup()))
    }
    fun setGroups(next: List<FilterRuleGroup>) {
        groups = next
        onGroupsChange?.invoke(next.filter { it.rules.isNotEmpty() })
    }
    /** 正在打开标签选择器编辑的 (groupIndex, ruleIndex) */
    var pickingTagFor by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var showTemplateDialog by remember { mutableStateOf(false) }
    var summaryExpanded by remember { mutableStateOf(false) }
    var summaryCanExpand by remember { mutableStateOf(false) }

    val templates = remember(tax.roles, tags.all, tags.groups) {
        FilterRuleEngine.defaultTemplates(tax, tags)
    }
    val hasAnyRule = remember(groups) { groups.any { it.rules.isNotEmpty() } }
    val naturalSummary = remember(groups, tax.roles, tags.all, tags.groups) {
        FilterRuleEngine.summarizeGroupsNatural(groups, tax, tags)
    }

    val tagPool0 = remember(arts, tags.all) { tagPool(arts, tags) }
    val baseArts = remember(arts, baseFilter, names, tax, tags) {
        baseFilter.copy(ruleGroups = emptyList()).apply(arts, names, tax, tagBook = tags)
    }
    val evalCtx = remember(tax, names, tags, groups) {
        FilterRuleEngine.EvalContext(tax, names, tags, groups)
    }
    val totalHits = remember(baseArts, groups, evalCtx) {
        baseArts.count { FilterRuleEngine.matchesGroups(it, groups, evalCtx) }
    }

    fun updateGroup(gIdx: Int, transform: (FilterRuleGroup) -> FilterRuleGroup) {
        setGroups(groups.mapIndexed { i, g -> if (i == gIdx) transform(g) else g })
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
        val firstGrp = tags.groups.firstOrNull()
        return if (firstGrp != null) {
            FilterRule.TagCount(scope = TagScopeKind.Group, groupId = firstGrp.id, op = NumOp.Eq, value = 1)
        } else {
            FilterRule.TagCount(scope = TagScopeKind.Pattern, pattern = "", useRegex = false, op = NumOp.Eq, value = 1)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .then(if (embedded) Modifier else Modifier.pointerInput(Unit) { detectTapGestures {} }),
    ) {
        Column(Modifier.fillMaxSize().then(if (embedded) Modifier else Modifier.imePadding())) {
            // ── 顶栏（内嵌模式用紧凑单行工具栏，全屏模式用完整顶栏） ──
            if (embedded) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "蓝组满足(OR) · 红组排除(NOT)",
                        style = T.micro,
                        color = Muted,
                        modifier = Modifier.weight(1f),
                    )
                    if (hasAnyRule) {
                        Text(
                            "模板",
                            style = T.micro,
                            color = Accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(AccentC)
                                .clickable { showTemplateDialog = true }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "清空",
                            style = T.micro,
                            color = Warn,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(WarnC)
                                .clickable { setGroups(listOf(FilterRuleGroup())) }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundIconButton(GI.Back, onClick = onClose, background = Color.Transparent)
                    Spacer(Modifier.width(Space.xxs))
                    Column(Modifier.weight(1f)) {
                        Text("高级条件", style = T.titleSm, color = Paper)
                        Text(
                            "蓝组满足(OR) · 红组排除(NOT)",
                            style = T.micro,
                            color = Muted,
                        )
                    }
                    if (hasAnyRule) {
                        Text(
                            "模板",
                            style = T.label,
                            color = Accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(AccentC)
                                .clickable { showTemplateDialog = true }
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "清空",
                            style = T.label,
                            color = Warn,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(WarnC)
                                .clickable { setGroups(listOf(FilterRuleGroup())) }
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                        )
                    }
                }
                HairLine(color = OutlineSoft)
            }

            // ── 顶部自然语言逻辑翻译条（自动换行，超过 3 行可点按展开，绝不用省略号截断） ──
            if (hasAnyRule) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(CardBg)
                        .clickable(enabled = summaryCanExpand || summaryExpanded) { summaryExpanded = !summaryExpanded }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = naturalSummary,
                        style = T.micro,
                        color = Paper,
                        maxLines = if (summaryExpanded) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Clip,
                        onTextLayout = { res ->
                            if (!summaryExpanded) summaryCanExpand = res.hasVisualOverflow
                        },
                    )
                    if (summaryCanExpand || summaryExpanded) {
                        Text(
                            text = if (summaryExpanded) "收起 ▴" else "展开完整逻辑 ▾",
                            style = T.micro,
                            color = Accent,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                HairLine(color = OutlineSoft)
            }

            // ── 条件组列表 ──
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 空状态：直接平铺高频场景模板卡片
                if (!hasAnyRule) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(CardBg)
                            .border(1.dp, OutlineSoft, RoundedCornerShape(16.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("常用场景模板（点一下直接填入，再微调参数）", style = T.micro, color = Accent, fontWeight = FontWeight.SemiBold)
                        templates.forEach { tpl ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CHigh)
                                    .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
                                    .clickable { setGroups(tpl.groups) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(tpl.title, style = T.label, color = Paper, fontWeight = FontWeight.SemiBold)
                                Text(tpl.subtitle, style = T.micro, color = Muted)
                            }
                        }
                    }
                }

                var posSeq = 0
                var excSeq = 0
                groups.forEachIndexed { gIdx, grp ->
                    val isExc = grp.exclude
                    val seqNum = if (isExc) ++excSeq else ++posSeq
                    if (gIdx > 0) {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.weight(1f).height(1.dp).background(OutlineSoft))
                            Text(
                                if (isExc) "但排除 (NOT)" else "或者 (OR)",
                                style = T.micro,
                                color = if (isExc) Warn else Accent,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .padding(horizontal = 10.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(if (isExc) WarnC else AccentC)
                                    .padding(horizontal = 10.dp, vertical = 3.dp),
                            )
                            Box(Modifier.weight(1f).height(1.dp).background(OutlineSoft))
                        }
                    }

                    val grpHits = remember(baseArts, grp, evalCtx) {
                        if (grp.rules.isEmpty()) if (isExc) 0 else baseArts.size
                        else baseArts.count { FilterRuleEngine.matchesGroup(it, grp, evalCtx) }
                    }

                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (isExc) WarnC.copy(alpha = 0.28f) else CardBg)
                            .border(
                                1.dp,
                                if (isExc) Warn.copy(alpha = 0.55f) else OutlineSoft,
                                RoundedCornerShape(16.dp),
                            )
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = if (isExc) "排除组 $seqNum · 但排除同时满足" else "条件组 $seqNum · 满足以下全部",
                                style = T.label,
                                color = if (isExc) Warn else Paper,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (isExc) "排除 $grpHits 件" else "命中 $grpHits 件",
                                style = T.micro,
                                color = if (isExc) Warn else Accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (isExc) WarnC else AccentC)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                            Text(
                                text = if (isExc) "切为满足组" else "切为排除组",
                                style = T.micro,
                                color = OnMid,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CHigh)
                                    .clickable { updateGroup(gIdx) { it.copy(exclude = !it.exclude) } }
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                            if (groups.size > 1) {
                                Text(
                                    "删组",
                                    style = T.micro,
                                    color = Warn,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            setGroups(
                                                groups.filterIndexed { i, _ -> i != gIdx }
                                                    .ifEmpty { listOf(FilterRuleGroup()) },
                                            )
                                        }
                                        .padding(horizontal = 6.dp, vertical = 3.dp),
                                )
                            }
                        }

                        if (grp.rules.isEmpty()) {
                            Text(
                                if (isExc) "添加需要同时满足才会从结果中剔除的条件（如：含角色B 且 含#公式服）。"
                                else "点下方按钮添加条件，可自由组合标签、角色、价格与文字。",
                                style = T.micro,
                                color = Muted,
                            )
                        } else {
                            grp.rules.forEachIndexed { rIdx, rule ->
                                RuleEditorCard(
                                    rule = rule,
                                    isExcludeGroup = isExc,
                                    tax = tax,
                                    tags = tags,
                                    onChange = { next -> updateRule(gIdx, rIdx, next) },
                                    onRemove = { removeRule(gIdx, rIdx) },
                                    onPickTags = { pickingTagFor = gIdx to rIdx },
                                )
                            }
                        }

                        // 6 类积木快捷添加栏（最常用的「标签含/不含」排第一）
                        Text("＋ 添加条件", style = T.micro, color = Muted)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ChipPill("＋ 标签(含/不含)", outlined = true) { addRule(gIdx, FilterRule.TagMatch()) }
                            ChipPill("＋ 标签数量", outlined = true) { addRule(gIdx, defaultTagRule()) }
                            ChipPill("＋ 角色", outlined = true) { addRule(gIdx, FilterRule.RoleRule()) }
                            ChipPill("＋ 价格", outlined = true) { addRule(gIdx, FilterRule.PriceRule()) }
                            ChipPill("＋ 文本/正则", outlined = true) { addRule(gIdx, FilterRule.TextRule()) }
                            ChipPill("＋ 版本/画师数", outlined = true) { addRule(gIdx, FilterRule.CountRule()) }
                        }
                    }
                }

                // 新增 OR 满足组 / NOT 排除组入口
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(CardBg)
                            .border(1.dp, AccentC2, RoundedCornerShape(14.dp))
                            .clickable { setGroups(groups + FilterRuleGroup(exclude = false)) }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GIcon(GI.Plus, Accent, size = 14.dp, strokeWidth = 2f)
                        Spacer(Modifier.width(5.dp))
                        Text("添加「或者 (OR)」组", style = T.label, color = Accent, fontWeight = FontWeight.Medium)
                    }
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(WarnC.copy(alpha = 0.35f))
                            .border(1.dp, Warn.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                            .clickable { setGroups(groups + FilterRuleGroup(exclude = true)) }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GIcon(GI.Plus, Warn, size = 14.dp, strokeWidth = 2f)
                        Spacer(Modifier.width(5.dp))
                        Text("添加「但排除 (NOT)」组", style = T.label, color = Warn, fontWeight = FontWeight.Medium)
                    }
                }

                Spacer(Modifier.height(24.dp))
            }

            // ── 底部应用按钮（内嵌模式下由外层 FilterSheet 统一呈现） ──
            if (!embedded) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(CardBg)
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    val activeCount = groups.sumOf { it.rules.size }
                    PrimaryButton(
                        text = if (activeCount == 0) "返回（无高级条件）" else "应用 $activeCount 条条件（命中 $totalHits 件）",
                        onClick = { onApply(groups.filter { it.rules.isNotEmpty() }) },
                    )
                }
            }
        }
    }

    // 模板选择弹窗（已有规则时，支持「替换当前」或「追加到末尾」）
    if (showTemplateDialog) {
        var pickedTpl by remember { mutableStateOf<FilterRuleTemplate?>(null) }
        AlertDialog(
            onDismissRequest = { showTemplateDialog = false },
            containerColor = CardBg,
            titleContentColor = Paper,
            title = { Text(if (pickedTpl == null) "选择常用场景模板" else "应用「${pickedTpl!!.title}」", style = T.titleSm) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val sel = pickedTpl
                    if (sel == null) {
                        templates.forEach { tpl ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CHigh)
                                    .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
                                    .clickable { pickedTpl = tpl }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(tpl.title, style = T.label, color = Paper, fontWeight = FontWeight.SemiBold)
                                Text(tpl.subtitle, style = T.micro, color = Muted)
                            }
                        }
                    } else {
                        Text(sel.subtitle, style = T.bodySm, color = Muted)
                        Text("当前已有高级条件，你想替换还是追加到末尾？", style = T.bodySm, color = Paper)
                    }
                }
            },
            confirmButton = {
                val sel = pickedTpl
                if (sel != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            setGroups(groups.filter { it.rules.isNotEmpty() } + sel.groups)
                            showTemplateDialog = false
                        }) { Text("追加到末尾", color = Accent) }
                        TextButton(onClick = {
                            setGroups(sel.groups)
                            showTemplateDialog = false
                        }) { Text("替换当前", color = Warn) }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showTemplateDialog = false }) { Text("取消", color = Muted) }
            },
        )
    }

    // 多选指定标签弹窗（复用 TagPicker，同时支持 TagMatch 与 TagCount）
    pickingTagFor?.let { (gIdx, rIdx) ->
        val rule = groups.getOrNull(gIdx)?.rules?.getOrNull(rIdx)
        when (rule) {
            is FilterRule.TagMatch -> TagPicker(
                showFrequent = true,
                pool = tagPool0,
                tags = tags,
                current = rule.tagNames,
                title = "选择标签",
                allowCreate = false,
                tax = tax,
                onDismiss = { pickingTagFor = null },
                onConfirm = { picked ->
                    pickingTagFor = null
                    updateRule(gIdx, rIdx, rule.copy(tagNames = picked))
                },
            )
            is FilterRule.TagCount -> TagPicker(
                showFrequent = true,
                pool = tagPool0,
                tags = tags,
                current = rule.tagNames,
                title = "选择要计数的标签",
                allowCreate = false,
                tax = tax,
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
private fun RuleEditorCard(
    rule: FilterRule,
    isExcludeGroup: Boolean,
    tax: Taxonomy,
    tags: TagBook,
    onChange: (FilterRule) -> Unit,
    onRemove: () -> Unit,
    onPickTags: () -> Unit,
) {
    val header = when (rule) {
        is FilterRule.TagMatch -> "标签（含 / 不含）"
        is FilterRule.TagCount -> "标签数量"
        is FilterRule.RoleRule -> "角色条件"
        is FilterRule.PriceRule -> "价格条件"
        is FilterRule.TextRule -> "文本 / 正则"
        is FilterRule.CountRule -> "版本 / 画师数"
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CHigh)
            .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                header,
                style = T.micro,
                color = if (isExcludeGroup) Warn else Accent,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                GIcon(GI.Close, Muted, size = 13.dp, strokeWidth = 2f)
            }
        }

        when (rule) {
            is FilterRule.TagMatch -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TagMatchMode.entries.forEach { m ->
                        ChipPill(m.label, selected = rule.mode == m) {
                            onChange(rule.copy(mode = m))
                        }
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CardBg)
                        .border(1.dp, Outline, RoundedCornerShape(10.dp))
                        .clickable(onClick = onPickTags)
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (rule.tagNames.isEmpty()) "点击选择标签（如 #公式服）…"
                        else rule.tagNames.joinToString("  ") { "#$it" },
                        style = T.bodySm,
                        color = if (rule.tagNames.isEmpty()) Muted else Paper,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    GIcon(GI.ChevronDown, Muted, size = 14.dp)
                }
            }

            is FilterRule.TagCount -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TagScopeKind.entries.forEach { sk ->
                        ChipPill(sk.label, selected = rule.scope == sk) {
                            onChange(rule.copy(scope = sk))
                        }
                    }
                }
                when (rule.scope) {
                    TagScopeKind.Group -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            tags.groups.forEach { g ->
                                ChipPill(g.name, selected = rule.groupId == g.id) {
                                    onChange(rule.copy(groupId = g.id))
                                }
                            }
                            ChipPill("未分组", selected = rule.groupId.isEmpty()) {
                                onChange(rule.copy(groupId = ""))
                            }
                        }
                    }
                    TagScopeKind.Pattern -> {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            InlineInputBox(
                                value = rule.pattern,
                                onValueChange = { onChange(rule.copy(pattern = it)) },
                                placeholder = if (rule.useRegex) "输入正则，如 服|裙|装" else "标签名包含关键词，如 服",
                                modifier = Modifier.weight(1f),
                            )
                            ChipPill("正则", selected = rule.useRegex) {
                                onChange(rule.copy(useRegex = !rule.useRegex))
                            }
                        }
                        val (matched, errMsg) = remember(rule.pattern, rule.useRegex, tags.all) {
                            FilterRuleEngine.previewMatchingTags(rule, tags)
                        }
                        if (errMsg != null) {
                            Text("正则有误：$errMsg", style = T.micro, color = Warn)
                        } else if (rule.pattern.isNotBlank()) {
                            val preview = if (matched.isEmpty()) "当前库内暂无匹配标签"
                            else "命中 ${matched.size} 个标签：${matched.take(6).joinToString(" ") { "#$it" }}${if (matched.size > 6) " …" else ""}"
                            Text(preview, style = T.micro, color = if (matched.isEmpty()) Muted else OnMid)
                        }
                    }
                    TagScopeKind.Picked -> {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(CardBg)
                                .border(1.dp, Outline, RoundedCornerShape(10.dp))
                                .clickable(onClick = onPickTags)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (rule.tagNames.isEmpty()) "点击选择指定标签…" else rule.tagNames.joinToString("  ") { "#$it" },
                                style = T.bodySm,
                                color = if (rule.tagNames.isEmpty()) Muted else Paper,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(6.dp))
                            GIcon(GI.ChevronDown, Muted, size = 14.dp)
                        }
                    }
                    TagScopeKind.All -> Unit
                }

                // 比较符 + 数值输入 / 对比出场角色数（去掉令人困惑的「固定数」字样）
                NumOpRow(
                    selected = rule.op,
                    allowBetween = rule.targetKind == TagCountTarget.Number,
                    onSelect = { op ->
                        onChange(
                            rule.copy(
                                op = op,
                                maxValue = if (op == NumOp.Between) (rule.maxValue ?: (rule.value + 1)) else null,
                            )
                        )
                    },
                )
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (rule.targetKind == TagCountTarget.Number) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            IntStepper(rule.value, min = 0) { v -> onChange(rule.copy(value = v)) }
                            if (rule.op == NumOp.Between) {
                                Text("~", style = T.micro, color = Muted)
                                IntStepper(rule.maxValue ?: rule.value, min = 0) { v -> onChange(rule.copy(maxValue = v)) }
                            } else {
                                Text("个", style = T.micro, color = Muted)
                            }
                        }
                    }
                    val cmpRoles = rule.targetKind == TagCountTarget.ActiveRoles
                    ChipPill(
                        text = if (cmpRoles) "✓ 对比：出场角色数(不含附属)" else "改为对比：出场角色数(不含附属)",
                        selected = cmpRoles,
                        singleLine = false,
                    ) {
                        val nextTarget = if (cmpRoles) TagCountTarget.Number else TagCountTarget.ActiveRoles
                        val nextOp = if (nextTarget == TagCountTarget.ActiveRoles && rule.op == NumOp.Between) NumOp.Lt else rule.op
                        onChange(rule.copy(targetKind = nextTarget, op = nextOp))
                    }
                }
            }

            is FilterRule.RoleRule -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RoleRuleKind.entries.forEach { rk ->
                        ChipPill(rk.label, selected = rule.kind == rk) {
                            onChange(rule.copy(kind = rk))
                        }
                    }
                }
                when (rule.kind) {
                    RoleRuleKind.ActiveCount, RoleRuleKind.AllCount, RoleRuleKind.PetCount -> {
                        NumOpRow(rule.op, allowBetween = true) { op ->
                            onChange(rule.copy(op = op, maxValue = if (op == NumOp.Between) (rule.maxValue ?: (rule.value + 1)) else null))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("数量", style = T.micro, color = Muted)
                            IntStepper(rule.value, min = 0) { v -> onChange(rule.copy(value = v)) }
                            if (rule.op == NumOp.Between) {
                                Text("~", style = T.micro, color = Muted)
                                IntStepper(rule.maxValue ?: rule.value, min = 0) { v -> onChange(rule.copy(maxValue = v)) }
                            }
                        }
                    }
                    RoleRuleKind.IncludeAny, RoleRuleKind.IncludeAll, RoleRuleKind.ExcludeAny -> {
                        if (tax.roles.isEmpty()) {
                            Text("库里还没有创建角色", style = T.micro, color = Muted)
                        } else {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                tax.roles.forEach { r ->
                                    val on = r.id in rule.roleIds
                                    ChipPill(r.name, selected = on) {
                                        val next = if (on) rule.roleIds - r.id else rule.roleIds + r.id
                                        onChange(rule.copy(roleIds = next))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            is FilterRule.PriceRule -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PriceRuleKind.entries.forEach { pk ->
                        ChipPill(pk.label, selected = rule.kind == pk) {
                            onChange(rule.copy(kind = pk))
                        }
                    }
                }
                if (rule.kind == PriceRuleKind.Compare) {
                    NumOpRow(rule.op, allowBetween = true) { op ->
                        onChange(rule.copy(op = op, maxValue = if (op == NumOp.Between) (rule.maxValue ?: (rule.value + 99L)) else null))
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InlineInputBox(
                            value = rule.value.toString(),
                            onValueChange = { s ->
                                val d = s.filter(Char::isDigit).take(8).toLongOrNull() ?: 0L
                                onChange(rule.copy(value = d))
                            },
                            placeholder = "金额 ¥",
                            digitsOnly = true,
                            modifier = Modifier.weight(1f),
                        )
                        if (rule.op == NumOp.Between) {
                            Text("~", style = T.bodySm, color = Muted)
                            InlineInputBox(
                                value = (rule.maxValue ?: rule.value).toString(),
                                onValueChange = { s ->
                                    val d = s.filter(Char::isDigit).take(8).toLongOrNull() ?: 0L
                                    onChange(rule.copy(maxValue = d))
                                },
                                placeholder = "上限 ¥",
                                digitsOnly = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            is FilterRule.TextRule -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextFieldKind.entries.forEach { fk ->
                        ChipPill(fk.label, selected = rule.field == fk) {
                            onChange(rule.copy(field = fk))
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextOp.entries.forEach { op ->
                        ChipPill(op.label, selected = rule.op == op) {
                            onChange(rule.copy(op = op))
                        }
                    }
                }
                if (rule.op != TextOp.IsEmpty && rule.op != TextOp.NotEmpty) {
                    val isRegex = rule.op == TextOp.RegexMatch || rule.op == TextOp.RegexNotMatch
                    InlineInputBox(
                        value = rule.pattern,
                        onValueChange = { onChange(rule.copy(pattern = it)) },
                        placeholder = if (isRegex) "输入正则表达式（默认不区分大小写）" else "输入要匹配的文本",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (isRegex && rule.pattern.isNotBlank()) {
                        val err = remember(rule.pattern) {
                            FilterRuleEngine.compileRegex(rule.pattern.trim()).exceptionOrNull()?.message?.lineSequence()?.firstOrNull()
                        }
                        if (err != null) Text("正则有误：$err", style = T.micro, color = Warn)
                    }
                }
            }

            is FilterRule.CountRule -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MetaCountKind.entries.forEach { mk ->
                        ChipPill(mk.label, selected = rule.kind == mk) {
                            onChange(rule.copy(kind = mk))
                        }
                    }
                }
                if (rule.kind == MetaCountKind.VersionCount || rule.kind == MetaCountKind.ArtistCount) {
                    NumOpRow(rule.op, allowBetween = true) { op ->
                        onChange(rule.copy(op = op, maxValue = if (op == NumOp.Between) (rule.maxValue ?: (rule.value + 1)) else null))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("数量", style = T.micro, color = Muted)
                        IntStepper(rule.value, min = 0) { v -> onChange(rule.copy(value = v)) }
                        if (rule.op == NumOp.Between) {
                            Text("~", style = T.micro, color = Muted)
                            IntStepper(rule.maxValue ?: rule.value, min = 0) { v -> onChange(rule.copy(maxValue = v)) }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NumOpRow(
    selected: NumOp,
    allowBetween: Boolean,
    onSelect: (NumOp) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        NumOp.entries.filter { allowBetween || it != NumOp.Between }.forEach { op ->
            ChipPill(
                text = if (op == NumOp.Between) "介于" else "${op.symbol} ${op.label}",
                selected = selected == op,
            ) { onSelect(op) }
        }
    }
}

@Composable
private fun IntStepper(value: Int, min: Int = 0, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(CardBg)
                .border(1.dp, Outline, CircleShape)
                .clickable(enabled = value > min) { onChange((value - 1).coerceAtLeast(min)) },
            contentAlignment = Alignment.Center,
        ) {
            Text("−", style = T.bodySm, color = if (value > min) Paper else Muted)
        }
        Text(value.toString(), style = T.num, color = Accent, fontWeight = FontWeight.SemiBold)
        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(AccentC)
                .border(1.dp, AccentC2, CircleShape)
                .clickable { onChange((value + 1).coerceAtMost(999)) },
            contentAlignment = Alignment.Center,
        ) {
            Text("+", style = T.bodySm, color = Accent)
        }
    }
}

@Composable
private fun InlineInputBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    digitsOnly: Boolean = false,
) {
    Box(
        modifier
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(CardBg)
            .border(1.dp, Outline, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            Text(placeholder, style = T.micro, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = if (digitsOnly) KeyboardType.Number else KeyboardType.Text),
            textStyle = T.bodySm.copy(color = Paper),
            cursorBrush = SolidColor(Accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
