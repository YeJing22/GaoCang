package com.yejing.artvault

internal val RelationKind.title get() = if (this == RelationKind.Identity) "身份称谓" else "感情与想法"

/** 仅为头像下的窄列增加西文复姓断行机会，不改原名或写盘内容。 */
internal val Role.wrappingName: String get() = name.replace("-", "-\u200B")

private val individualTitles = listOf("师父", "徒弟", "老师", "学生", "前辈", "后辈", "上司", "下属", "对手")
private val togetherTitles = (DEFAULT_ROLE_RELATION_LABELS + listOf("同学", "伴侣", "姐妹", "青梅竹马", "挚友")).distinct()

internal fun commonRelationWords(records: List<RoleRelation>, item: RoleRelation): List<String> {
    if (item.category == RelationKind.Thought) return emptyList()
    // 原有词表只供理解旧标签的句式，不向输入框注入未使用的预设。
    return records.asSequence()
        .filter { it.category == RelationKind.Identity && it.directed == item.directed }
        .map { it.label.trim() }
        .filter { it.isNotEmpty() && '\n' !in it && '\r' !in it }
        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
}

internal data class RelationSentence(val subject: String, val value: String, val quote: Boolean = false) {
    val text get() = subject + value
}

/** 列表和角色页要能直接读出主语；想法的正文只在两人详情里展示。 */
internal fun RoleConnection.summary(left: Role, right: Role, compact: Boolean = false): String {
    if (compact && !directed) return "${right.name} · $label"
    if (primary.category == RelationKind.Identity) return primary.sentence(left, right).text
    if (!directed) return "${left.name}和${right.name}的想法"
    return if (fromId == left.id) "${left.name}对${right.name}的想法"
    else "${right.name}对${left.name}的想法"
}

/** 在展示句中用零宽词连接符保护短人名，避免 Katakana/汉字人名在中间被截断换行（不改原名与写盘数据）。 */
internal fun Role.atomicDisplayName(): String =
    if (name.length in 2..12) name.toCharArray().joinToString("\u2060") else name

/** 顺序由关系的角色 ID 确定，与从哪个角色页进来无关。未分类的旧词不强套称谓句。 */
internal fun RoleRelation.sentence(left: Role, right: Role, keepNamesIntact: Boolean = false): RelationSentence {
    val reversed = directed && fromId == right.id
    val a = if (reversed) (if (keepNamesIntact) right.atomicDisplayName() else right.name) else (if (keepNamesIntact) left.atomicDisplayName() else left.name)
    val b = if (reversed) (if (keepNamesIntact) left.atomicDisplayName() else left.name) else (if (keepNamesIntact) right.atomicDisplayName() else right.name)
    val word = label.trim().ifEmpty { "……" }
    val space = if (a.any { it in 'A'..'Z' || it in 'a'..'z' } || b.any { it in 'A'..'Z' || it in 'a'..'z' }) " " else ""
    val from = a + space
    val to = space + b + space
    return when {
        category == RelationKind.Thought -> RelationSentence("${from}对${to}的想法是", "“$word”", quote = true)
        !directed && kind == null && word !in togetherTitles -> RelationSentence("${from}和${to}的关系是", "“$word”")
        !directed -> RelationSentence("${from}和${to}是", word)
        kind == null && word !in individualTitles -> RelationSentence("$a → $b  ", "「$word」")
        else -> RelationSentence("${from}是${to}的", word)
    }
}

/** 已有记录按 id，未保存的新句按类别、发起人区分；共同称谓没有发起人。 */
internal data class StatementKey(val category: RelationKind, val source: String?, val id: String?)

internal val RoleRelation.statementKey: StatementKey
    get() = StatementKey(category, fromId.takeIf { directed }, id.ifBlank { null })

internal fun blankStatement(a: Role, b: Role, category: RelationKind, shared: Boolean = false) =
    RoleRelation("", a.id, b.id, "", directed = !shared, kind = category)

internal data class RelationDraft(val base: RoleRelation, val value: RoleRelation = base) {
    val changed: Boolean get() = value != base
    val normalized: RoleRelation
        get() = value.copy(
            label = value.label.trim(),
            note = value.note.trim(),
            kind = value.kind ?: RelationKind.Identity.takeIf { base.label != value.label.trim() },
        )
}

/** 切换句子、切换页签都保留草稿。每次完成只提交选中的这一条。 */
internal data class PairEditor(
    val tab: RelationKind,
    private val open: Map<RelationKind, StatementKey> = emptyMap(),
    private val drafts: Map<StatementKey, RelationDraft> = emptyMap(),
) {
    val active get() = open[tab]?.let(drafts::get)
    val dirty get() = drafts.values.any { it.changed }

    fun select(kind: RelationKind) = copy(tab = kind)

    fun start(item: RoleRelation): PairEditor {
        val key = item.statementKey
        val previous = open[tab]
        val retained = if (previous != null && drafts[previous]?.changed == false) drafts - previous else drafts
        return copy(
            tab = key.category,
            open = open + (key.category to key),
            drafts = retained + (key to (drafts[key] ?: RelationDraft(item))),
        )
    }

    fun change(next: RoleRelation): PairEditor {
        val edit = active ?: return this
        return copy(drafts = drafts + (edit.base.statementKey to edit.copy(value = next)))
    }

    fun finish(): PairEditor {
        val key = open[tab] ?: return this
        return copy(open = open - tab, drafts = drafts - key)
    }

    fun draft(item: RoleRelation) = drafts[item.statementKey]

    fun statements(saved: List<RoleRelation>): List<RoleRelation> =
        saved.filter { it.category == tab } + drafts.values.mapNotNull {
            it.base.takeIf { row -> row.category == tab && row.id.isBlank() }
        }
}

/** 一次修改只触及一个 id。单独判断重复，避免把幂等添加当成对已有备注的更新。 */
internal fun RoleRelation.problem(records: List<RoleRelation>, original: RoleRelation): String? = when {
    original.id.isNotEmpty() && records.singleOrNull { it.id == original.id } != original -> "这条关系已变更，请重新打开"
    label.isBlank() -> if (category == RelationKind.Thought) "先写下想法" else "先填写称谓"
    records.any { it.id != original.id && it.sameStatement(this) } -> "这条关系已存在"
    else -> null
}

internal fun Taxonomy.saveStatement(original: RoleRelation, next: RoleRelation?): Boolean {
    if (original.id.isNotBlank() && relations.singleOrNull { it.id == original.id } != original) return false
    if (next == null) return original.id.isNotBlank() && deleteRelation(original.id)
    if (next.problem(relations, original) != null || next.id != original.id ||
        next.fromId != original.fromId || next.toId != original.toId
    ) return false
    return if (next.id.isEmpty()) {
        addRelation(next.fromId, next.toId, next.label, next.directed, next.note, next.lineStyle, next.kind) != null
    } else {
        updateRelation(next.id, next.label, next.directed, next.note, next.lineStyle, kind = next.kind)
    }
}
