package com.yejing.artvault

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yejing.artvault.ui.component.GI
import com.yejing.artvault.ui.component.GIcon
import com.yejing.artvault.ui.component.HairLine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 只保存角色 id。选人、预览和编辑共用一个面板，不叠弹窗。 */
internal sealed interface RoleOverlay {
    data class Pair(val left: String? = null, val right: String? = null, val tab: RelationKind? = null) : RoleOverlay
    data class CoArts(val a: Role, val b: Role) : RoleOverlay
}

private class PairSession(val request: RoleOverlay.Pair, initial: RelationKind) {
    var editor by mutableStateOf(PairEditor(initial))
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var prompt by mutableStateOf<Confirmation?>(null)

    class Confirmation(
        val title: String,
        val message: String,
        val button: String,
        val destructive: Boolean,
        val accept: () -> Unit,
    )

    fun leave(action: () -> Unit) {
        if (busy) return
        if (prompt != null) {
            prompt = null
        } else if (editor.dirty) {
            prompt = Confirmation("放弃未完成的修改？", "已完成的关系会保留。", "放弃修改", true, action)
        } else action()
    }
}

@Composable
internal fun RoleRelationPanel(
    request: RoleOverlay.Pair?,
    tax: Taxonomy,
    canEdit: Boolean,
    backLabel: String,
    pool: List<Role> = tax.roles,
    petOnly: Boolean = false,
    coCount: (String, String) -> Int,
    onRequest: (RoleOverlay.Pair?) -> Unit,
    onSaved: (Taxonomy) -> Unit,
    onOpenRole: (String) -> Unit,
    onOpenCoArts: (Role, Role) -> Unit,
) {
    val session = remember(request, tax.rootOf()) {
        request?.let { target ->
            val records = tax.relations.filter { it.connects(target.left, target.right) }
            val tab = target.tab ?: if (records.isNotEmpty() && records.all { it.category == RelationKind.Thought }) {
                RelationKind.Thought
            } else RelationKind.Identity
            PairSession(target, tab)
        }
    }
    // 确认删除/移动时正文暂时离开组合，写入任务必须归外层面板所有。
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState { session?.leave { onRequest(null) } }
    AppDialogHost(target = session, onDismiss = { dismiss() }, modifier = Modifier.systemBarsPadding()) { current ->
        val target = current.request
        val left = tax.roles.firstOrNull { it.id == target.left }
        val right = tax.roles.firstOrNull { it.id == target.right }
        val shape = RoundedCornerShape(20.dp)
        Box(
            Modifier.fillMaxWidth().heightIn(max = 660.dp).clip(shape).background(CardBg)
                .border(1.dp, OutlineSoft, shape),
        ) {
            val confirmation = current.prompt
            when {
                confirmation != null -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp)) {
                    Text(confirmation.title, color = Paper, style = T.titleSm)
                    Spacer(Modifier.height(8.dp))
                    Text(confirmation.message, color = OnMid, style = T.bodySm)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        RelationAction("取消", enabled = !current.busy) { current.prompt = null }
                        // 写完前保持确认页。不能先重建正在编辑的输入框，再立即将它移出组合。
                        RelationAction(
                            if (current.busy) "保存中…" else confirmation.button,
                            tint = if (confirmation.destructive) Warn else Accent,
                            enabled = !current.busy, onClick = confirmation.accept,
                        )
                    }
                }
                target.right == null && canEdit -> RelationPicker(
                    tax, pool, left, petOnly, onCancel = { onRequest(null) },
                    onPick = { a, b -> onRequest(RoleOverlay.Pair(a.id, b.id)) },
                )
                left == null || right == null || left.id == right.id -> {
                    Column(Modifier.padding(16.dp)) {
                        Text("角色已不存在", color = OnMid, style = T.body)
                        RelationAction("返回") { onRequest(null) }
                    }
                }
                else -> key(left.id, right.id) {
                    PairDetails(
                        current, scope, left, right, tax, canEdit, backLabel, coCount(left.id, right.id),
                        onSaved = onSaved,
                        onDismiss = { onRequest(null) },
                        onOpenRole = onOpenRole,
                        onCoArts = { onOpenCoArts(left, right) },
                    )
                }
            }
            if (current.busy && confirmation == null) {
                Box(Modifier.matchParentSize().background(CardBg.copy(alpha = 0.65f))
                    .pointerInput(Unit) { detectTapGestures {} }, contentAlignment = Alignment.Center) {
                    Text("正在保存…", color = Paper, style = T.body)
                }
            }
        }
    }
}

private fun RoleRelation.connects(a: String?, b: String?) =
    (fromId == a && toId == b) || (fromId == b && toId == a)

@Composable
private fun PairDetails(
    session: PairSession,
    scope: CoroutineScope,
    left: Role,
    right: Role,
    tax: Taxonomy,
    canEdit: Boolean,
    backLabel: String,
    coCount: Int,
    onSaved: (Taxonomy) -> Unit,
    onDismiss: () -> Unit,
    onOpenRole: (String) -> Unit,
    onCoArts: () -> Unit,
) {
    val editor = session.editor
    val draft = editor.active
    val focus = LocalFocusManager.current
    var noteVisible by remember(draft?.base?.statementKey) { mutableStateOf(false) }
    val records = remember(tax.relations, left.id, right.id) {
        tax.relations.filter { it.connects(left.id, right.id) }
    }
    fun save(draft: RelationDraft, next: RoleRelation?) {
        if (session.busy || !canEdit) return
        val snapshot = tax.copyForRelationEdit()
        focus.clearFocus()
        session.busy = true
        session.error = null
        scope.launch {
            val success = withContext(Dispatchers.IO) {
                runCatching { snapshot.saveStatement(draft.base, next) }.getOrDefault(false)
            }
            session.busy = false
            session.prompt = null
            if (!success) {
                session.error = "未能保存。请检查目录权限或重新打开稿库，草稿已保留。"
                return@launch
            }
            session.editor = editor.finish().select(next?.category ?: editor.tab)
            onSaved(snapshot)
        }
    }
    fun confirm(draft: RelationDraft, next: RoleRelation?) {
        next?.problem(records, draft.base)?.let { session.error = it; return }
        session.prompt = PairSession.Confirmation(
            title = if (next == null) "删除这条关系？" else "移到「${next.category.title}」？",
            message = (next ?: draft.base).sentence(left, right).text,
            button = if (next == null) "删除" else "确认移动",
            destructive = next == null,
            accept = { save(draft, next) },
        )
    }
    fun change(value: PairEditor) {
        session.error = null
        session.editor = value
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 11.dp)) {
        // 导航和操作始终独占一行，下面的两个页签等宽，不受返回文字与人数变化影响。
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(10.dp))
                    .clickable { session.leave(onDismiss) }.padding(end = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GIcon(GI.Back, OnMid, size = 17.dp)
                Text(backLabel, style = T.bodySm, color = OnMid)
            }
            Spacer(Modifier.weight(1f))
            RelationAction("角色页") { session.leave { onDismiss(); onOpenRole(right.id) } }
            if (coCount > 0) {
                RelationAction("同框稿 $coCount", tint = Accent) {
                    session.leave { onDismiss(); onCoArts() }
                }
            }
            if (canEdit && draft == null && records.any { it.category == editor.tab }) {
                AddStatementMenu(left, right, editor.tab) { change(editor.start(it)) }
            }
        }
        Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            RelationKind.entries.forEach { kind ->
                val count = records.count { it.category == kind }
                val selected = editor.tab == kind
                val progress by rememberAppFloatAsState(if (selected) 1f else 0f)
                Box(
                    Modifier.weight(1f).heightIn(min = 46.dp)
                        .selectable(selected, role = SemanticRole.Tab) { change(editor.select(kind)) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        kind.title + if (count == 0) "" else " $count",
                        style = T.bodySm, color = if (selected) Accent else OnMid,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 7.dp),
                    )
                    Box(Modifier.align(Alignment.BottomCenter).width(28.dp * progress.coerceIn(0f, 1.1f))
                        .height(2.dp).clip(CircleShape).background(Accent))
                }
            }
        }
        HairLine(color = OutlineSoft)
        key(editor.tab, records) {
            Column(
                Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RelationStatements(
                    tax, left, right, records, editor, canEdit, noteVisible,
                    onEdit = ::change,
                    onOpenRole = { id -> session.leave { onDismiss(); onOpenRole(id) } },
                )
            }
        }
        val problem = draft?.normalized?.problem(records, draft.base)
        val warning = session.error ?: problem?.takeIf { draft.value.label.isNotBlank() }
        warning?.let { Text(it, style = T.bodySm, color = Warn, modifier = Modifier.padding(6.dp)) }
        if (draft != null && canEdit) {
            HairLine(color = OutlineSoft)
            // 仅表单随正文滚动。键盘弹起或文字变长时，完成按钮始终贴在键盘上沿。
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                StatementMore(
                    draft, noteVisible,
                    onNote = { noteVisible = !noteVisible },
                    onStyle = { change(editor.change(draft.value.copy(lineStyle = it))) },
                    onConfirm = { confirm(draft, it) },
                )
                Spacer(Modifier.weight(1f))
                RelationAction("取消", Modifier.widthIn(min = 65.dp)) { change(editor.finish()) }
                RelationAction("完成", Modifier.widthIn(min = 74.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (problem == null) Accent else CHigh), tint = OnAccent, enabled = problem == null) {
                    save(draft, draft.normalized)
                }
            }
        }
    }
}

@Composable
private fun AddStatementMenu(left: Role, right: Role, tab: RelationKind, onAdd: (RoleRelation) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.size(46.dp).clip(CircleShape)
                .clickable(onClickLabel = "补充${tab.title}", role = SemanticRole.Button) { open = true },
            contentAlignment = Alignment.Center,
        ) {
            GIcon(GI.Plus, Accent, size = 20.dp)
        }
        if (open) {
            val actions = buildList {
                if (tab == RelationKind.Identity) {
                    add(RoleOption("两人是…") { onAdd(blankStatement(left, right, tab, shared = true)) })
                }
                for ((a, b) in listOf(left to right, right to left)) {
                    val title = if (tab == RelationKind.Thought) "${a.name}对${b.name}的想法" else "${a.name}是${b.name}的…"
                    add(RoleOption(title) { onAdd(blankStatement(a, b, tab)) })
                }
            }
            RoleMenu({ open = false }, actions, width = 238.dp)
        }
    }
}

private val lineChoices = listOf("solid" to "实线", "dashed" to "虚线", "double" to "双线")

@Composable
private fun StatementMore(
    draft: RelationDraft,
    noteVisible: Boolean,
    onNote: () -> Unit,
    onStyle: (String) -> Unit,
    onConfirm: (RoleRelation?) -> Unit,
) {
    val focus = LocalFocusManager.current
    var open by remember { mutableStateOf(false) }
    var chooseLine by remember { mutableStateOf(false) }
    val item = draft.value
    Box {
        Row(Modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(10.dp))
            .clickable(role = SemanticRole.Button) {
                focus.clearFocus()
                chooseLine = false
                open = true
            }.padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GIcon(GI.More, OnMid, size = 18.dp)
            Spacer(Modifier.width(5.dp))
            Text("更多", style = T.bodySm, color = OnMid)
        }
        if (open) {
            val options = if (chooseLine) {
                lineChoices.map { (value, label) ->
                    RoleOption(label, selected = item.lineStyle == value, line = value) { onStyle(value) }
                }
            } else buildList {
                val noteLabel = if (noteVisible) "收起备注" else if (item.note.isBlank()) "添加备注" else "编辑备注"
                add(RoleOption(noteLabel, onClick = onNote))
                val style = lineChoices.first { it.first == item.lineStyle }.second
                add(RoleOption("连线样式", detail = "$style  ›") {
                    chooseLine = true
                    open = true
                })
                if (item.id.isNotEmpty()) {
                    if (item.directed) {
                        val target = if (item.category == RelationKind.Thought) RelationKind.Identity else RelationKind.Thought
                        add(RoleOption("移到${target.title}", enabled = item.label.isNotBlank()) {
                            onConfirm(draft.normalized.copy(kind = target))
                        })
                    }
                    add(RoleOption("删除本条", destructive = true) { onConfirm(null) })
                }
            }
            RoleMenu({ open = false }, options)
        }
    }
}

@Composable
private fun RelationPicker(
    tax: Taxonomy, pool: List<Role>, fixed: Role?, petOnly: Boolean,
    onCancel: () -> Unit, onPick: (Role, Role) -> Unit,
) {
    var firstId by remember(fixed?.id) { mutableStateOf(fixed?.id) }
    val first = pool.firstOrNull { it.id == firstId }
    var query by remember(firstId) { mutableStateOf("") }
    val choices = remember(pool, first, query, petOnly) {
        pool.filter { r ->
            r.id != first?.id && (!petOnly || first == null || first.pet || r.pet) &&
                r.name.contains(query.trim(), ignoreCase = true)
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (first == null) "选择第一位角色" else "选择与${first.name}关联的角色",
                style = T.titleSm, color = Paper, modifier = Modifier.weight(1f))
            if (first != null && fixed == null) RelationAction("重选") { firstId = null }
            RelationAction("取消", onClick = onCancel)
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Ink)
                .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GIcon(GI.Search, Muted, size = 18.dp)
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                textStyle = T.body.copy(color = Paper), cursorBrush = SolidColor(Accent),
                modifier = Modifier.weight(1f),
                decorationBox = { field ->
                    if (query.isEmpty()) Text("搜索角色", style = T.bodySm, color = Muted)
                    field()
                },
            )
            if (query.isNotEmpty()) RelationAction("清空") { query = "" }
        }
        val listState = rememberLazyListState()
        LaunchedEffect(firstId, query) { listState.scrollToItem(0) }
        Spacer(Modifier.height(5.dp))
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 425.dp),
            state = listState,
        ) {
            if (choices.isEmpty()) item {
                Text("没有可选的角色", color = OnMid, style = T.bodySm, modifier = Modifier.padding(15.dp))
            }
            itemsIndexed(choices, key = { _, role -> role.id }) { index, role ->
                if (index != 0) HairLine(Modifier.padding(start = 60.dp, end = 6.dp), color = OutlineSoft)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 70.dp).clip(RoundedCornerShape(12.dp))
                        .clickable { if (first == null) firstId = role.id else onPick(first, role) }
                        .padding(horizontal = 6.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RelationAvatar(tax, role, Modifier.size(42.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(role.wrappingName, style = T.body.copy(lineBreak = LineBreak.Heading, lineHeight = 21.sp), color = Paper)
                        Text(tax.worldName(role.worldId) ?: "未归入世界观", style = T.label, color = Muted)
                    }
                    GIcon(GI.ChevronRight, Muted, size = 16.dp)
                }
            }
        }
    }
}

@Composable
internal fun RelationAvatar(tax: Taxonomy, role: Role, modifier: Modifier) {
    val portrait = rememberFileImageModel(tax.portrait(role))
    Box(modifier.clip(CircleShape).background(AccentC), contentAlignment = Alignment.Center) {
        if (portrait == null) {
            Text(role.name.take(1), color = Accent, style = T.titleSm)
        } else {
            AsyncImage(model = portrait, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun RelationAction(
    text: String, modifier: Modifier = Modifier, tint: Color = OnMid, enabled: Boolean = true, onClick: () -> Unit,
) {
    Box(
        modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, role = SemanticRole.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = T.bodySm, color = if (enabled) tint else Muted,
            textAlign = TextAlign.Center)
    }
}
