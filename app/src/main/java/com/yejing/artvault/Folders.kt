package com.yejing.artvault

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/* ────────────────────────────────────────────────────────────────
 * 归档文件夹（`meta/folders.json`）。
 *
 * 为什么和世界观分开：**世界观是设定归属，归档是"这张图放进哪个文件夹"**。
 * 系统相册只认一级子目录，所以导出必须有一个**单值**的归档位；而角色常常是复数、
 * 还跨世界观（联动图），拿角色或世界观去推文件夹一定推错——只有人工指定才稳。
 * 所以这里是独立实体，稿件上单独一个 `folder_id`，与世界观的筛选互不干扰。
 * ──────────────────────────────────────────────────────────────── */

const val SYS_NON_ART_DERIVED = "non_art:derived"
const val SYS_NON_ART_PICREW = "non_art:picrew"
const val SYS_NON_ART_SHEET = "non_art:sheet"
const val SYS_NON_ART_CUSTOM = "non_art:custom"
internal val BUILTIN_NON_ART_KEYS = setOf(SYS_NON_ART_DERIVED, SYS_NON_ART_PICREW, SYS_NON_ART_SHEET)
internal val VALID_SYSTEM_FOLDER_KEYS = BUILTIN_NON_ART_KEYS + setOf(SYS_NON_ART_CUSTOM, "derived", "fill")

data class FolderEntity(
    val id: String,
    val name: String,
    /**
     * 归属/分区标记：
     * - `null` = 普通稿件文件夹
     * - `"non_art:derived"` / `"non_art:picrew"` / `"non_art:sheet"` = 非稿件默认二级分类（制品 / 捏人 / 表格）
     * - `"non_art:custom"` = 用户新建的非稿件自定义二级分类
     * - 兼容历史 `"derived"` / `"fill"`（ensureSystem 启动时自动原地升级）
     */
    val system: String? = null,
) {
    /** 是否属于「非稿件」二级分类 */
    val isNonArt: Boolean
        get() = system != null && (system.startsWith("non_art:") || system == "derived" || system == "fill")

    /** 是否为内置不可删的 3 个非稿件默认分类（制品 / 捏人 / 表格） */
    val isBuiltinNonArt: Boolean
        get() = system in BUILTIN_NON_ART_KEYS

    /** 能否改名或删除（普通文件夹 + 非稿件自定义分类均可） */
    val canModify: Boolean
        get() = !isBuiltinNonArt
}

class FolderBook private constructor(
    private val file: File?,
    private val readOnly: Boolean,
    private var list: List<FolderEntity>,
) {
    val writable: Boolean get() = file != null && !readOnly
    val all: List<FolderEntity> get() = list
    val artworkFolders: List<FolderEntity> get() = list.filter { !it.isNonArt }
    val nonArtFolders: List<FolderEntity> get() = list.filter { it.isNonArt }

    fun byId(id: String?): FolderEntity? = list.firstOrNull { it.id == id }
    fun byName(name: String): FolderEntity? =
        list.firstOrNull { it.name.trim() == name.trim() }

    /** 查找非稿件的默认二级分类（优先按 [sysKey]，兜底取第一个非稿件分类） */
    fun defaultNonArtFolder(sysKey: String = SYS_NON_ART_DERIVED): FolderEntity? =
        list.firstOrNull { it.system == sysKey } ?: nonArtFolders.firstOrNull()

    /**
     * 补齐并一次性原地升级非稿件默认二级分类：
     * - 历史 `"derived"`（「制品」）→ `"non_art:derived"`（保留原 id 与名字）
     * - 历史 `"fill"`（「制图」）→ `"non_art:sheet"` 并改名「表格」（保留原 id，旧制图自动归入表格）
     * - 补齐 `"non_art:picrew"`（「捏人」）
     * 幂等：都已是最新状态时不写盘。演示库直接返回 false。
     */
    fun ensureSystem(): Boolean = synchronized(FolderBook) {
        if (!writable) return@synchronized false
        var changed = false
        var cur = list.map { e ->
            when (e.system) {
                "derived" -> {
                    changed = true
                    e.copy(system = SYS_NON_ART_DERIVED)
                }
                "fill" -> {
                    changed = true
                    // 一次性归并：原「制图」原地改为「表格」，id 不变，旧稿 folder_id 无需逐个重写
                    e.copy(name = "表格", system = SYS_NON_ART_SHEET)
                }
                else -> e
            }
        }
        val defs = listOf(
            SYS_NON_ART_DERIVED to "制品",
            SYS_NON_ART_PICREW to "捏人",
            SYS_NON_ART_SHEET to "表格",
        )
        for ((sysKey, defaultName) in defs) {
            if (cur.any { it.system == sysKey }) continue
            val idx = cur.indexOfFirst { it.name.trim() == defaultName }
            if (idx >= 0) {
                val old = cur[idx]
                cur = cur.toMutableList().also { it[idx] = old.copy(system = sysKey) }
                changed = true
            } else {
                cur = cur + FolderEntity(newId(), defaultName, system = sysKey)
                changed = true
            }
        }
        if (!changed) return@synchronized false
        list = cur
        persist()
    }

    /** 名字 → id（普通稿件文件夹）；没有就当场建 */
    @Synchronized
    fun ensure(name: String): String? {
        val k = name.trim()
        if (k.isEmpty()) return null
        byName(k)?.let { return it.id }
        val e = FolderEntity(newId(), k)
        list = list + e
        return if (persist()) e.id else null
    }

    /** 新建非稿件自定义二级分类 */
    @Synchronized
    fun ensureNonArt(name: String): String? {
        val k = name.trim()
        if (k.isEmpty()) return null
        byName(k)?.let { return it.id }
        val e = FolderEntity(newId(), k, system = SYS_NON_ART_CUSTOM)
        list = list + e
        return if (persist()) e.id else null
    }

    @Synchronized
    fun rename(id: String, newName: String): Boolean {
        val k = newName.trim()
        if (k.isEmpty()) return false
        val e = byId(id) ?: return false
        if (!e.canModify) return false
        if (e.name == k) return true
        if (byName(k) != null) return false
        list = list.map { if (it.id == id) e.copy(name = k) else it }
        return persist()
    }

    @Synchronized
    fun delete(id: String): Boolean {
        val e = byId(id) ?: return false
        if (!e.canModify) return false
        list = list.filterNot { it.id == id }
        return persist()
    }

    /** 按给定 id 顺序重排普通文件夹；非稿件分类与未列出的项保持原相对顺序不丢失 */
    @Synchronized
    fun reorder(orderedIds: List<String>): Boolean {
        val user = list.filter { !it.isNonArt }
        val nonArt = list.filter { it.isNonArt }
        val byId = user.associateBy { it.id }
        val seen = HashSet<String>()
        val nextUser = ArrayList<FolderEntity>(user.size)
        orderedIds.forEach { id ->
            val e = byId[id]
            if (e != null && seen.add(id)) nextUser += e
        }
        user.forEach { if (seen.add(it.id)) nextUser += it }
        list = nextUser + nonArt
        return persist()
    }

    /** 按给定 id 顺序重排非稿件二级分类；普通文件夹与未列出的项保持原相对顺序不丢失 */
    @Synchronized
    fun reorderNonArt(orderedIds: List<String>): Boolean {
        val user = list.filter { !it.isNonArt }
        val nonArt = list.filter { it.isNonArt }
        val byId = nonArt.associateBy { it.id }
        val seen = HashSet<String>()
        val nextNonArt = ArrayList<FolderEntity>(nonArt.size)
        orderedIds.forEach { id ->
            val e = byId[id]
            if (e != null && seen.add(id)) nextNonArt += e
        }
        nonArt.forEach { if (seen.add(it.id)) nextNonArt += it }
        list = user + nextNonArt
        return persist()
    }

    private fun persist(): Boolean {
        val f = file ?: return false
        if (readOnly) return false
        val arr = JSONArray()
        list.forEach {
            val obj = JSONObject().put("id", it.id).put("name", it.name)
            if (it.system != null) obj.put("system", it.system)
            arr.put(obj)
        }
        return writeJsonAtomic(f, JSONObject().put("version", 1).put("folders", arr))
    }

    companion object {
        fun load(root: File?, readOnly: Boolean = false): FolderBook {
            val f = root?.let { File(it, "meta/folders.json") } ?: return FolderBook(null, true, emptyList())
            val list = runCatching {
                val arr = JSONObject(f.readText()).optJSONArray("folders") ?: return@runCatching emptyList()
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val name = o.strOrNull("name") ?: return@mapNotNull null
                    FolderEntity(o.strOrNull("id") ?: newId(), name, system = o.strOrNull("system"))
                }
            }.getOrDefault(emptyList())
            return FolderBook(f, readOnly, list)
        }
    }
}
