package com.yejing.artvault

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 实体命令层（v2-C2）：**「改实体 + 清/搬稿件引用」必须成对发生。**
 *
 * 以前这两步靠页面自己记：删世界观调 `removeWorld`，再（如果想起来）扫一遍稿件；
 * 删文件夹调 `folders.delete`，再调 `stripFolderRefs`。漏第二步不会报错，只会留下一堆
 * 指向不存在 id 的引用——界面上只表现为「少显示一个标签」，人眼发现不了。
 *
 * 这个 object 的每个方法都是一次完整操作：实体改完立刻收拾引用，并返回受影响件数。
 * **UI 只该调这里**，不要再去直接调 `Taxonomy.deleteWorldEntity` 这类裸操作。
 *
 * 先核验和改写正式稿件，再移除实体。任一操作不完整时，外层日志负责整批回滚。
 */
object EntityCommands {
    /** 列表的显示范围不限制删除。只统计普通合作稿中将扣除的实际份额。 */
    fun artistDeletionSummary(affected: List<Art>, artistId: String, hidePrices: Boolean): String {
        val counted = affected.count { it.counted }
        val shared = affected.filter { it.counted && it.allArtistIds.size > 1 }
        return buildString {
            append("将从 $counted 件稿件和 ${affected.size - counted} 件副库作品中移除该画师。")
            if (shared.isNotEmpty()) {
                append("\n其中 ${shared.size} 件合作稿保留其余画师的原份额，总价按剩余份额重算")
                if (!hidePrices && shared.any { it.priceTotal != null }) {
                    append("，合计扣除 ¥${shared.sumOf { it.artistShareFor(artistId) ?: 0L }}")
                }
                append("。")
            }
            append("单人稿保留原价，原图不变。")
        }
    }

    private suspend fun mutate(root: File, label: String, block: suspend () -> Int): Int =
        OperationJournal.run(root, "entity", label) {
            withContext(Dispatchers.IO) {
                check(syncConflicts(root).isEmpty()) { "存在同步冲突，请先在体检中核对" }
            }
            block()
        }

    suspend fun deleteWorld(root: File, tax: Taxonomy, id: String): Int =
        mutate(root, "删除世界观") {
            check(tax.worlds.any { it.id == id }) { "世界观已变化" }
            val n = ArtworkCommands.stripRef(root, "world_id", id)
            tax.deleteWorldEntity(id)
            n
        }

    suspend fun deleteRole(root: File, tax: Taxonomy, id: String, tags: TagBook? = null): Int =
        deleteRoles(root, tax, listOf(id), tags)

    suspend fun deleteRoles(root: File, tax: Taxonomy, ids: Collection<String>, tags: TagBook? = null): Int {
        val dead = ids.toSet()
        if (dead.isEmpty()) return 0
        return mutate(root, "删除角色") {
            check(tax.roles.map { it.id }.containsAll(dead)) { "角色档案已变化" }
            val book = tags ?: TagBook.load(root)
            check(book.document?.current() == true) { "标签分组无法核验" }
            val n = ArtworkCommands.stripRefs(root, "character_ids", dead)
            if (book.groups.any { group -> group.roleIds.any { it in dead } }) {
                check(book.stripRoleRefs(dead)) { "未能移除标签分组中的角色" }
            }
            check(tax.deleteRoleEntities(dead)) { "未能更新角色档案" }
            n
        }
    }

    suspend fun deleteFolder(root: File, folders: FolderBook, id: String): Int {
        if (folders.byId(id)?.canModify != true) return 0
        return mutate(root, "删除文件夹") {
            val n = ArtworkCommands.stripRef(root, "folder_id", id)
            check(folders.delete(id)) { "未能保存文件夹" }
            n
        }
    }

    suspend fun deleteArtist(root: File, artists: ArtistBook, id: String, expected: List<Art>? = null): Int =
        mutate(root, "删除画师") {
            val n = ArtworkCommands.stripArtistRef(root, id, expected)
            check(artists.delete(id)) { "未能移除画师档案" }
            n
        }

    suspend fun deleteTag(root: File, tags: TagBook, id: String): Int =
        mutate(root, "删除标签") {
            val n = ArtworkCommands.stripRef(root, "tag_ids", id)
            check(tags.delete(id)) { "未能移除标签" }
            n
        }

    suspend fun mergeArtist(root: File, artists: ArtistBook, fromId: String, toId: String): Int =
        mutate(root, "合并画师") {
            check(fromId != toId && artists.documents[toId]?.current() == true) { "目标画师已变化" }
            val n = ArtworkCommands.remapArtistRef(root, fromId, toId)
            check(artists.documents[toId]?.current() == true && artists.delete(fromId)) { "画师档案已变化" }
            n
        }

    suspend fun mergeTag(root: File, tags: TagBook, fromId: String, toId: String): Int =
        mutate(root, "合并标签") {
            check(fromId != toId && tags.byId(toId) != null) { "目标标签已变化" }
            val n = ArtworkCommands.remapRef(root, "tag_ids", fromId, toId)
            check(tags.delete(fromId)) { "未能移除旧标签" }
            n
        }
}
