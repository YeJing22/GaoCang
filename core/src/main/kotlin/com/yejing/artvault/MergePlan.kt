package com.yejing.artvault

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant

data class MergeEdge(val fromId: String, val toId: String)

sealed interface MergePrice {
    data object Sum : MergePrice
    data class From(val artId: String) : MergePrice
    data class Manual(val yuan: Long) : MergePrice
}

data class MergeChoices(
    val price: MergePrice? = null,
    val labels: Map<MergeEdge, String> = emptyMap(),
)

/** 一次预览绑定到特定库、主槽和原文。切换主槽需重新预览。 */
class MergePreview internal constructor(
    internal val rootPath: String,
    val arts: List<Art>,
    internal val originals: Map<String, String>,
    internal val links: Map<MergeEdge, List<JSONObject>>,
    val names: Map<String, String>,
) {
    val primaryId = arts.first().id
    val externalCount = originals.size - arts.size
    val versionCount = arts.sumOf { it.versions.size }
    val priced = arts.filter { it.priceTotal != null }
    val sum: Long? = priced.takeIf { it.isNotEmpty() }?.fold(0L) { n, a -> Math.addExact(n, checkNotNull(a.priceTotal)) }
    val needsPriceChoice = priced.size > 1 && priced.any { it.priceTotal != 0L }
    val artistIds = arts.flatMap { it.allArtistIds }.distinct()
    val conflicts = links.mapValues { (_, candidates) ->
        candidates.mapNotNull { it.strOrNull("label") }.distinct()
    }.filterValues { it.size > 1 }
}

/** 保存每条原始出链上的未知字段。对同一目标的不同称谓留给确认页选择。 */
private fun rawLinks(o: JSONObject): List<JSONObject> = buildList {
    val seen = hashSetOf<String>()
    if (!o.isNull("links")) {
        val arr = o.getJSONArray("links")
        for (i in 0 until arr.length()) {
            val link = arr.getJSONObject(i)
            val id = checkNotNull(link.strOrNull("target_id")) { "作品关联缺少目标" }.checkedId()
            seen.add(id)
            add(link)
        }
    }
    o.strOrNull("source_art_id")?.let { id ->
        if (seen.add(id)) add(JSONObject().put("target_id", id.checkedId()).put("label", "原图"))
    }
}

suspend fun previewMerge(root: File, ids: List<String>, primaryId: String): MergePreview =
    withContext(Dispatchers.IO) {
        val selected = ids.toSet()
        require(ids.size >= 2 && selected.size == ids.size && primaryId in selected) { "请选择不同的稿件和有效主稿" }
        val order = listOf(primaryId) + ids.filter { it != primaryId }
        val sources = selected - primaryId
        val originals = linkedMapOf<String, String>()
        val names = hashMapOf<String, String>()
        val edgeRows = linkedMapOf<MergeEdge, MutableList<JSONObject>>()
        val files = ArtworkCommands.dir(root).jsonRecords().associateBy { it.nameWithoutExtension }
        val ordered = order.map { id -> files[id] ?: throw VaultFailure(VaultProblem.CHANGED, "所选稿件已不在库里，请刷新") }
        for (f in ordered + files.filterKeys { it !in selected }.values) {
            val id = f.nameWithoutExtension
            val (raw, o, outgoing) = f.verifyArtwork("合并预览 · 核对关联") {
                val text = f.readBytes().decodeToString(throwOnInvalidSequence = true)
                val obj = JSONObject(text)
                verifyPart(VaultProblem.ART_ID) { check(obj.strOrNull("id") == id.checkedId()) }
                Triple(text, obj, verifyPart(VaultProblem.LINKS) { rawLinks(obj) })
            }
            if (id !in selected && outgoing.none { it.strOrNull("target_id") in sources }) continue
            originals[id] = raw
            names[id] = o.strOrNull("title") ?: id
            val from = if (id in sources) primaryId else id
            for (link in outgoing) {
                val previous = link.getString("target_id").trim()
                val to = if (previous in sources) primaryId else previous
                if (from == to) continue
                edgeRows.getOrPut(MergeEdge(from, to)) { arrayListOf() }.add(link)
                if (to !in names) names[to] = files[to]?.let { target ->
                    target.verifyArtwork("合并预览 · 读取关联目标") { JSONObject(target.readBytes().strictText()).strOrNull("title") }
                } ?: to
            }
        }
        val arts = order.map { id ->
            files.getValue(id).verifyArtwork("合并预览 · 核对所选稿件") { checkedArt(originals.getValue(id), id) }
        }
        require(arts.all { it.kind == arts.first().kind }) { "不能把非稿件与稿件合并" }
        require(arts.all { it.selfMade == arts.first().selfMade }) { "自制与约稿的画师规则不同，请先核对作品类型" }
        require(arts.none { (it.priceTotal ?: 0) < 0 }) { "请先核对负数金额" }
        MergePreview(root.canonicalPath, arts, originals, edgeRows, names)
    }

private fun MergePreview.applyPrice(target: JSONObject, choice: MergePrice?) {
    require(!needsPriceChoice || choice != null) { "有多笔已填金额，请先选择合并后的记账方式" }
    val paidBy = when (choice) {
        null, MergePrice.Sum -> priced
        is MergePrice.From -> listOf(checkNotNull(priced.find { it.id == choice.artId }) { "选中的金额已无效" })
        is MergePrice.Manual -> {
            require(choice.yuan >= 0 && artistIds.size <= 1) { "合作稿请直接选用原有分账或合计各笔" }
            target.put("price_total", choice.yuan)
            return
        }
    }
    val amount = paidBy.takeIf { it.isNotEmpty() }?.sumOf { checkNotNull(it.priceTotal) }
    target.put("price_total", amount ?: JSONObject.NULL)
    if (artistIds.size < 2 || amount == null) return
    val shares = artistIds.associateWith { 0L }.toMutableMap()
    for (art in paidBy) {
        for (aid in art.allArtistIds) {
            shares[aid] = Math.addExact(shares.getValue(aid), checkNotNull(art.artistShareFor(aid)))
        }
    }
    checkVault(shares.values.fold(0L) { a, b -> Math.addExact(a, b) } == amount, VaultProblem.PRICE) {
        "画师分账和实付金额不一致，请先核对各件分账"
    }
    putArtistsToJson(target, artistIds, shares)
}

private fun MergePreview.buildChanges(tax: Taxonomy?, choices: MergeChoices): List<FileChange> {
    val selected = arts.map { it.id }
    val sources = selected.drop(1).toSet()
    val objects = originals.mapValues { JSONObject(it.value) }
    val target = ArtworkCommands.mergedArtwork(objects, selected, primaryId)
    applyPrice(target, choices.price)
    val byOwner = links.entries.groupBy { it.key.fromId }
    val changes = mutableListOf<FileChange>()
    for ((id, raw) in originals) {
        val path = "meta/artworks/$id.json"
        if (id in sources) {
            changes.add(FileChange(path, raw, null))
            continue
        }
        val o = if (id == primaryId) target else objects.getValue(id)
        val next = JSONArray()
        for ((edge, options) in byOwner[id].orEmpty()) {
            val labels = conflicts[edge]
            val pick = if (labels != null) {
                val label = choices.labels[edge]
                require(label != null && label in labels) { "请选择要保留的关联称谓" }
                options.first { it.strOrNull("label") == label }
            } else options.firstOrNull { it.strOrNull("label") != null } ?: options.first()
            next.put(JSONObject(pick.toString()).put("target_id", edge.toId))
        }
        if (next.length() == 0) o.remove("links") else o.put("links", next)
        o.remove("source_art_id")
        ArtworkCommands.normalize(o, tax)
        o.put("updated_at", Instant.now().toString())
        o.put("rev", Math.addExact(o.optInt("rev", 1), 1))
        changes.add(FileChange(path, raw, o.toString(2)))
    }
    return changes
}

suspend fun mergeArts(
    root: File,
    preview: MergePreview,
    choices: MergeChoices,
    tax: Taxonomy? = null,
    onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
): MergeResult = runCatching {
    OperationJournal.merge(root, "合并 ${preview.arts.size} 件稿件", onProgress) {
        check(root.canonicalPath == preview.rootPath) { "稿库已切换，请重新选择" }
        preview.buildChanges(tax, choices)
    }
    MergeResult(true, preview.versionCount, preview.arts.size - 1)
}.getOrElse {
    VaultLog.failure("合并提交", it)
    MergeResult(false, error = it.message ?: "合并失败，已停止写入", problem = it.vaultProblem(),
        trace = it.diagnosticTrace())
}
