package com.yejing.artvault.desktop

import androidx.compose.runtime.*
import com.yejing.artvault.*
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 每份草稿只属于一件作品。切换作品或临时合并后再拆开，按首张图片找回原来的填写内容。 */
internal class DesktopImportDraft(first: File) {
    var kind by mutableStateOf(ArtKind.Artwork)
    var title by mutableStateOf("")
    var artistList by mutableStateOf<List<String>>(emptyList())
    var shareTexts by mutableStateOf<Map<String, String>>(emptyMap())
    var selfMade by mutableStateOf(false)
    var priceStr by mutableStateOf("")
    var platform by mutableStateOf("")
    var worldId by mutableStateOf<String?>(null)
    var folderId by mutableStateOf<String?>(null)
    var roleIds by mutableStateOf<List<String>>(emptyList())
    var chosenTags by mutableStateOf<List<String>>(emptyList())
    var note by mutableStateOf("")
    var receivedAt by mutableStateOf(first.lastModified().takeIf { it > 0 }?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
    } ?: Dates.now())
    var dateTouched by mutableStateOf(false)

    fun copyCommon(previous: DesktopImportDraft) {
        kind = previous.kind
        worldId = previous.worldId
        folderId = previous.folderId
        roleIds = previous.roleIds
        artistList = previous.artistList
        shareTexts = shareTexts.filterKeys { it in artistList }
        selfMade = previous.selfMade
        platform = previous.platform
        chosenTags = previous.chosenTags
    }

    private val hasShares get() = kind == ArtKind.Artwork && !selfMade && artistList.size >= 2

    fun problem(): String? = when {
        kind == ArtKind.Artwork && priceStr.isNotBlank() && priceStr.toLongOrNull() == null -> "金额超出范围"
        hasShares && artistList.any { name ->
            shareTexts[name]?.let { it.isNotBlank() && it.toLongOrNull() == null } == true
        } -> "分账金额超出范围"
        else -> null
    }

    fun form(): ImportForm {
        check(problem() == null)
        return ImportForm(
            worldId = worldId, folderId = folderId, roleIds = roleIds, title = title,
            artist = if (selfMade) "" else artistList.firstOrNull().orEmpty(),
            artists = if (selfMade) emptyList() else artistList,
            artistPrices = if (hasShares) artistList.mapNotNull { name ->
                shareTexts[name]?.toLongOrNull()?.let { name to it }
            }.toMap() else emptyMap(),
            selfMade = selfMade, platform = platform, note = note,
            priceTotal = priceStr.toLongOrNull()?.takeIf { kind == ArtKind.Artwork },
            receivedAt = receivedAt.ifBlank { Dates.now() }, dateGuessed = !dateTouched,
            tags = chosenTags, kind = kind,
        )
    }
}

internal class DesktopImportPlan(val files: List<File>) {
    var mode by mutableStateOf(if (files.size > 1) DesktopImportMode.MultiVersion else DesktopImportMode.Separate)
    val common = DesktopImportDraft(files.first())
    var grouped by mutableStateOf(false)
    var arranging by mutableStateOf(false)
    var grouping by mutableStateOf(ImportGrouping.separate(files.size))
        private set
    var order by mutableStateOf(files.indices.toList())
        private set
    var page by mutableIntStateOf(0)
        private set

    private val drafts = files.map { lazy { DesktopImportDraft(it) } }
    private val groups by derivedStateOf { grouping.groups(order) }
    private fun draftAt(index: Int) = drafts[groups[index].first()].value
    val current get() = if (grouped) draftAt(page) else common
    val previews get() = if (grouped) groups[page].map { files[it] } else files

    fun changeGrouping(next: ImportGrouping) {
        require(next.size == files.size)
        val selected = groups[page].first()
        grouping = next
        page = groups.indexOfFirst { selected in it }
    }

    fun move(from: Int, to: Int) {
        require(from in order.indices && to in order.indices)
        order = order.toMutableList().apply { add(to, removeAt(from)) }
    }

    fun select(index: Int) { page = index.coerceIn(groups.indices) }

    fun copyPrevious() {
        if (grouped && page > 0) current.copyCommon(draftAt(page - 1))
    }

    fun problem(): Pair<Int, String>? {
        if (!grouped) return if (mode == DesktopImportMode.AppendToSelected) null else common.problem()?.let { 0 to it }
        groups.indices.forEach { index ->
            if (drafts[groups[index].first()].isInitialized()) draftAt(index).problem()?.let { return index to it }
        }
        return null
    }

    fun entries(): List<Pair<List<File>, ImportForm>> = groups.mapIndexed { index, group ->
        group.map { files[it] } to draftAt(index).form()
    }
}
