package com.yejing.artvault

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon

@Composable
internal fun RelationStatements(
    tax: Taxonomy,
    left: Role,
    right: Role,
    records: List<RoleRelation>,
    editor: PairEditor,
    canEdit: Boolean,
    noteVisible: Boolean,
    onEdit: (PairEditor) -> Unit,
    onOpenRole: (String) -> Unit,
) {
    val items = editor.statements(records)
    val shared = items.filterNot { it.directed }
    val outgoing = items.filter { it.directed && it.fromId == left.id }
    val incoming = items.filter { it.directed && it.fromId == right.id }
    val twoSides = shared.isEmpty() || outgoing.isNotEmpty() || incoming.isNotEmpty()
    val personWidth = if (maxOf(left.name.length, right.name.length) > 5) 82.dp else 55.dp

    @Composable fun person(role: Role) {
        Column(
            Modifier.width(personWidth).clip(RoundedCornerShape(12.dp))
                .clickable(role = SemanticRole.Button, onClickLabel = "查看角色页") { onOpenRole(role.id) }
                .padding(vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            RelationAvatar(tax, role, Modifier.size(46.dp))
            Spacer(Modifier.height(6.dp))
            Text(role.wrappingName, style = T.bodySm.copy(lineBreak = LineBreak.Heading, lineHeight = 19.sp),
                color = OnMid, textAlign = TextAlign.Center)
        }
    }

    @Composable fun sentence(item: RoleRelation) {
        key(item.statementKey) {
            val draft = editor.draft(item)
            val editing = draft != null && draft == editor.active
            val value = draft?.normalized ?: item
            val sentence = value.sentence(left, right, keepNamesIntact = true)
            val display = buildAnnotatedString {
                append(sentence.subject)
                if (sentence.quote) append('\n')
                withStyle(SpanStyle(
                    color = if (sentence.quote) Paper else Accent,
                    fontWeight = FontWeight.SemiBold,
                    textDecoration = if (canEdit && !sentence.quote) TextDecoration.Underline else null,
                )) { append(sentence.value) }
                if (canEdit && !editing) {
                    withStyle(SpanStyle(
                        color = if (draft?.changed == true) Accent else Muted,
                    )) { append(" ✎") }
                }
            }
            Column(
                Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(12.dp))
                    .background(
                        when {
                            editing -> CHigh
                            canEdit -> CHigh.copy(alpha = 0.52f)
                            else -> Color.Transparent
                        }
                    )
                    .then(
                        if (editing) Modifier.border(1.dp, AccentC2, RoundedCornerShape(12.dp))
                        else Modifier
                    )
                    .clickable(enabled = canEdit && !editing, onClickLabel = "编辑这条关系") {
                        onEdit(editor.start(item))
                    }
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(display, style = T.body.copy(lineBreak = LineBreak.Heading, lineHeight = 23.sp), color = OnMid, textAlign = TextAlign.Center)
                if (!editing && value.note.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(value.note, color = Muted, style = T.bodySm.copy(lineHeight = 20.sp), textAlign = TextAlign.Center)
                }
            }
        }
    }

    // 选中态跟着句子，输入框则是父级的独立一行，始终能使用完整面板宽度。
    @Composable fun editorAfter(item: RoleRelation) {
        val draft = editor.active ?: return
        if (canEdit && draft.base.statementKey == item.statementKey) {
            key(item.statementKey) {
                StatementForm(
                    draft = draft, all = tax.relations, noteVisible = noteVisible,
                    onChange = { onEdit(editor.change(it)) },
                )
            }
        }
    }

    @Composable fun side(a: Role, b: Role, entries: List<RoleRelation>, bottom: Boolean) {
        val visible = entries.any { it.id.isNotEmpty() || !editor.draft(it)?.value?.label.isNullOrBlank() }
        val index = entries.indexOfFirst { it.statementKey == editor.active?.base?.statementKey }
        val active = index >= 0
        val style = editor.active?.value?.takeIf { active }?.lineStyle ?: entries.firstOrNull()?.lineStyle ?: "solid"
        val split = if (active) index + 1 else entries.size
        val indent = personWidth + 7.dp
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!bottom) person(a)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                if (bottom && visible) PairArrow(personWidth, true, active, style)
                entries.take(split).forEach { sentence(it) }
                if (entries.isEmpty() && canEdit) {
                    val label = if (editor.tab == RelationKind.Thought) "写下${a.name}的想法" else "${a.name}是${b.name}的谁？"
                    RelationAction("＋ $label", modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        onEdit(editor.start(blankStatement(a, b, editor.tab)))
                    }
                }
                if (!bottom && visible && !active) PairArrow(personWidth, false, false, style)
            }
            if (bottom) person(a)
        }
        if (active) {
            editorAfter(entries[index])
            if (!bottom || split < entries.size) {
                Column(if (bottom) Modifier.padding(end = indent) else Modifier.padding(start = indent)) {
                    entries.drop(split).forEach { sentence(it) }
                    if (!bottom && visible) PairArrow(personWidth, false, true, style)
                }
            }
        }
    }

    if (twoSides && (items.isNotEmpty() || canEdit)) {
        side(left, right, outgoing, false)
        side(right, left, incoming, true)
    }
    if (!twoSides) {
        val inline = shared.size == 1
        val style = editor.active?.value?.lineStyle ?: shared.first().lineStyle
        val lineTint = if (editor.active == null) Muted else Accent
        if (inline) {
            sentence(shared.single())
            Spacer(Modifier.height(4.dp))
        }
        // 头像与关系线严格垂直居中对齐，人名排在各自头像正下方
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.width(personWidth).clip(RoundedCornerShape(12.dp))
                    .clickable(role = SemanticRole.Button, onClickLabel = "查看角色页") { onOpenRole(left.id) }
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                RelationAvatar(tax, left, Modifier.size(46.dp))
            }
            RelationLine(
                style = style,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp).height(10.dp),
                tint = lineTint,
            )
            Box(
                Modifier.width(personWidth).clip(RoundedCornerShape(12.dp))
                    .clickable(role = SemanticRole.Button, onClickLabel = "查看角色页") { onOpenRole(right.id) }
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                RelationAvatar(tax, right, Modifier.size(46.dp))
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                left.wrappingName,
                style = T.bodySm.copy(lineBreak = LineBreak.Heading, lineHeight = 19.sp),
                color = OnMid,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(personWidth),
            )
            Spacer(Modifier.weight(1f))
            Text(
                right.wrappingName,
                style = T.bodySm.copy(lineBreak = LineBreak.Heading, lineHeight = 19.sp),
                color = OnMid,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(personWidth),
            )
        }
        if (inline) editorAfter(shared.single())
    }
    if (twoSides || shared.size > 1) {
        shared.forEach { sentence(it); editorAfter(it) }
    }
    if (items.isEmpty()) {
        if (canEdit && editor.tab == RelationKind.Identity) {
            RelationAction("＋ ${left.name}和${right.name}是…", Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CHigh)) {
                onEdit(editor.start(blankStatement(left, right, editor.tab, shared = true)))
            }
        } else if (!canEdit) {
            Text("暂无${editor.tab.title}", color = OnMid, style = T.bodySm, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp))
        }
    }
}

/** 两条弧线都指向另一侧头像所在列，端点随姓名列宽移动。 */
@Composable
private fun PairArrow(personWidth: Dp, bottom: Boolean, active: Boolean, style: String) {
    val tint = if (active) Accent else Muted
    val stroke by rememberAppFloatAsState(if (active) 1.8f else 1.35f)
    Canvas(Modifier.fillMaxWidth().height(24.dp).rotate(if (bottom) 180f else 0f)) {
        val x = size.width - personWidth.toPx() * 0.5f
        val y = 5.dp.toPx()
        val r = 12.dp.toPx()
        val tip = size.height - 2.dp.toPx()
        val dash = if (style == "dashed") PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx())) else null
        fun curve(inset: Float) {
            val path = Path().apply {
                moveTo(4.dp.toPx(), y + inset)
                lineTo(x - r, y + inset)
                quadraticTo(x - inset, y + inset, x - inset, y + r)
                lineTo(x, tip)
            }
            drawPath(path, tint, style = Stroke(stroke.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash))
        }
        if (style == "double") {
            curve(-1.8.dp.toPx())
            curve(1.8.dp.toPx())
        } else curve(0f)
        val head = Path().apply {
            moveTo(x - 5.dp.toPx(), tip - 7.dp.toPx())
            lineTo(x, tip)
            lineTo(x + 5.dp.toPx(), tip - 7.dp.toPx())
        }
        drawPath(head, tint, style = Stroke(stroke.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun StatementForm(
    draft: RelationDraft,
    all: List<RoleRelation>,
    noteVisible: Boolean,
    onChange: (RoleRelation) -> Unit,
) {
    val item = draft.value
    var fieldValue by remember(draft.base.statementKey) {
        mutableStateOf(TextFieldValue(item.label, TextRange(item.label.length)))
    }
    val thought = item.category == RelationKind.Thought
    val focus = remember { FocusRequester() }
    val bring = remember { BringIntoViewRequester() }
    val words = remember(all, item.category, item.directed) { commonRelationWords(all, item) }
    val hint = if (thought) "写下想法" else "填写称谓"
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(noteVisible) {
        withFrameNanos { }
        bring.bringIntoView()
    }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(bring)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CardBg)
                .border(1.dp, AccentC2, RoundedCornerShape(12.dp)),
            verticalAlignment = Alignment.Top,
        ) {
            BasicTextField(
                value = fieldValue,
                onValueChange = {
                    if (it.text != fieldValue.text) onChange(item.copy(label = it.text))
                    fieldValue = it
                },
                singleLine = !thought, maxLines = if (thought) 6 else 1,
                textStyle = T.body.copy(color = Paper, lineHeight = 22.sp), cursorBrush = SolidColor(Accent),
                modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = hint },
                decorationBox = { field ->
                    Box(
                        Modifier.fillMaxWidth()
                            .heightIn(min = if (thought) 64.dp else 48.dp)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        contentAlignment = if (thought) Alignment.TopStart else Alignment.CenterStart,
                    ) {
                        if (item.label.isEmpty()) Text(hint, style = T.bodySm.copy(lineHeight = 22.sp), color = Muted)
                        field()
                    }
                },
            )
            if (!thought && words.isNotEmpty()) CommonWords(words, item.label) {
                fieldValue = TextFieldValue(it, TextRange(it.length))
                onChange(item.copy(label = it))
            }
        }
        if (noteVisible) {
            val noteFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) { noteFocus.requestFocus() }
            Text("备注", style = T.label, color = OnMid, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
            BasicTextField(
                value = item.note, onValueChange = { onChange(item.copy(note = it)) },
                maxLines = 4, textStyle = T.bodySm.copy(color = Paper, lineHeight = 20.sp), cursorBrush = SolidColor(Accent),
                modifier = Modifier.fillMaxWidth().focusRequester(noteFocus).semantics { contentDescription = "关系备注" },
                decorationBox = { field ->
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Ink)
                            .heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 11.dp),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        if (item.note.isEmpty()) Text("写下备注", style = T.bodySm, color = Muted)
                        field()
                    }
                },
            )
        }
    }
}

@Composable
private fun CommonWords(words: List<String>, current: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(9.dp))
                .clickable(role = SemanticRole.Button) { open = true }.padding(start = 6.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(1.dp).height(18.dp).background(Outline))
            Spacer(Modifier.width(8.dp))
            Text("已有称谓", style = T.label, color = OnMid)
            GIcon(GI.ChevronDown, OnMid, size = 15.dp)
        }
        RoleMenu(
            onDismiss = { open = false },
            options = if (open) words.map { word ->
                RoleOption(word, selected = word == current.trim()) { onSelect(word) }
            } else emptyList(),
            width = 178.dp,
            expanded = open,
        )
    }
}
