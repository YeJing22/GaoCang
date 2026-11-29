package com.yejing.artvault.desktop

import com.yejing.artvault.FilterPreset
import com.yejing.artvault.FilterPresets
import com.yejing.artvault.strOrNull
import com.yejing.artvault.writeRawAtomic
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 桌面端本机数据目录解析（便携优先）：
 * - 若程序运行目录旁存在 `data/` 或 `.portable` 标记，且目录可写（非受保护的 Program Files），则使用 `<appDir>/data/`；
 * - 否则回落到 `%LOCALAPPDATA%\GaoCang\`。
 *
 * 所有本机配置、快照缓存、相似图缓存与 `OperationJournal` 均落在此处，绝不写进 `<VaultRoot>` 同步目录。
 */
object DesktopPaths {

    val baseDir: File by lazy { resolveBaseDir().apply { mkdirs() } }

    private fun resolveBaseDir(): File {
        val codeDir = runCatching {
            val uri = DesktopPaths::class.java.protectionDomain.codeSource.location.toURI()
            val f = File(uri)
            if (f.isFile) f.parentFile else f
        }.getOrNull()

        if (codeDir != null) {
            val candidates = listOfNotNull(codeDir, codeDir.parentFile)
            for (dir in candidates) {
                val pathLower = dir.absolutePath.lowercase()
                val isProtected = pathLower.contains("\\program files") || pathLower.contains("\\windows\\")
                val portableData = File(dir, "data")
                val portableMarker = File(dir, ".portable")
                if (!isProtected && (portableData.isDirectory || portableMarker.isFile)) {
                    return portableData
                }
            }
        }

        val localAppData = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
        if (localAppData != null) {
            return File(localAppData, "GaoCang")
        }
        return File(System.getProperty("user.home"), ".gaocang")
    }

    private fun vaultKey(root: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(root.canonicalPath.lowercase().toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }

    fun prefsFile(): File = File(baseDir, "desktop_prefs.json")
    fun cacheDirFor(root: File): File = File(baseDir, "cache/${vaultKey(root)}").apply { mkdirs() }
    fun journalDirFor(root: File): File = File(baseDir, "journal/${vaultKey(root)}").apply { mkdirs() }
    fun tempClipboardDir(): File = File(baseDir, "tmp_clipboard").apply { mkdirs() }
}

/** 桌面端本地偏好设置（JSON 原子落盘，不污染稿仓 meta/） */
class DesktopPrefs(private val file: File = DesktopPaths.prefsFile()) {
    private var data: JSONObject = load()

    private fun load(): JSONObject = runCatching {
        if (file.isFile) JSONObject(file.readText(Charsets.UTF_8)) else JSONObject()
    }.getOrDefault(JSONObject())

    @Synchronized
    private fun save() {
        writeRawAtomic(file, data.toString(2))
    }

    var vaultPath: String?
        @Synchronized get() = data.strOrNull("vault_path")
        @Synchronized set(v) {
            if (v.isNullOrBlank()) data.remove("vault_path") else data.put("vault_path", v)
            if (!v.isNullOrBlank()) addRecentVaultLocked(v)
            save()
        }

    val recentVaults: List<String>
        @Synchronized get() {
            val arr = data.optJSONArray("recent_vaults") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        }

    private fun addRecentVaultLocked(path: String) {
        val cur = recentVaults.filterNot { it.equals(path, ignoreCase = true) }
        val next = (listOf(path) + cur).take(8)
        data.put("recent_vaults", JSONArray().also { a -> next.forEach { a.put(it) } })
    }

    var themePreset: String
        @Synchronized get() = data.strOrNull("theme_preset") ?: DesktopThemePreset.WarmPaper.id
        @Synchronized set(v) {
            data.put("theme_preset", v)
            save()
        }

    var gridColumns: Int
        @Synchronized get() = data.optInt("grid_columns", 5).coerceIn(2, 10)
        @Synchronized set(v) {
            data.put("grid_columns", v.coerceIn(2, 10))
            save()
        }

    /** 网格展示比例模式："crop"（方格裁切）/ "fit"（完整比例留白）/ "masonry"（瀑布流） */
    var gridViewMode: String
        @Synchronized get() = data.strOrNull("grid_view_mode") ?: "crop"
        @Synchronized set(v) {
            data.put("grid_view_mode", v)
            save()
        }

    var sidebarWidth: Int
        @Synchronized get() = data.optInt("sidebar_width", 242).coerceIn(196, 360)
        @Synchronized set(v) {
            data.put("sidebar_width", v.coerceIn(196, 360))
            save()
        }

    var inspectorWidth: Int
        @Synchronized get() = data.optInt("inspector_width", 356).coerceIn(300, 480)
        @Synchronized set(v) {
            data.put("inspector_width", v.coerceIn(300, 480))
            save()
        }

    var autoPlayGif: Boolean
        @Synchronized get() = data.optBoolean("auto_play_gif", true)
        @Synchronized set(v) {
            data.put("auto_play_gif", v)
            save()
        }

    var collapsedSidebarKeys: Set<String>
        @Synchronized get() {
            val arr = data.optJSONArray("collapsed_sidebar_keys") ?: return emptySet()
            return (0 until arr.length()).mapNotNullTo(LinkedHashSet()) { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        }
        @Synchronized set(v) {
            data.put("collapsed_sidebar_keys", JSONArray().also { a -> v.forEach { a.put(it) } })
            save()
        }

    var inspectorOpen: Boolean
        @Synchronized get() = data.optBoolean("inspector_open", true)
        @Synchronized set(v) {
            data.put("inspector_open", v)
            save()
        }

    var windowWidth: Int
        @Synchronized get() = data.optInt("window_width", 1360).coerceIn(960, 3840)
        @Synchronized set(v) {
            data.put("window_width", v.coerceIn(960, 3840))
            save()
        }

    var windowHeight: Int
        @Synchronized get() = data.optInt("window_height", 860).coerceIn(640, 2160)
        @Synchronized set(v) {
            data.put("window_height", v.coerceIn(640, 2160))
            save()
        }

    var lastCleanedId: String?
        @Synchronized get() = data.strOrNull("last_cleaned_id")
        @Synchronized set(v) {
            if (v.isNullOrBlank()) data.remove("last_cleaned_id") else data.put("last_cleaned_id", v)
            save()
        }

    var lastStarredId: String?
        @Synchronized get() = data.strOrNull("last_starred_id")
        @Synchronized set(v) {
            if (v.isNullOrBlank()) data.remove("last_starred_id") else data.put("last_starred_id", v)
            save()
        }

    var petLabel: String
        @Synchronized get() = data.strOrNull("pet_label") ?: "附属"
        @Synchronized set(v) {
            data.put("pet_label", v.trim().ifBlank { "附属" })
            save()
        }

    var filterPresets: List<FilterPreset>
        @Synchronized get() = FilterPresets.decode(data.optString("filter_presets", "[]"))
        @Synchronized set(v) {
            data.put("filter_presets", FilterPresets.encode(v.take(FilterPresets.MAX)))
            save()
        }

    var searchHistory: List<String>
        @Synchronized get() {
            val arr = data.optJSONArray("search_history") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotEmpty() } }
        }
        @Synchronized set(v) {
            val arr = JSONArray()
            v.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(8).forEach { arr.put(it) }
            data.put("search_history", arr)
            save()
        }

    fun addSearchHistory(query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return searchHistory
        val next = (listOf(q) + searchHistory.filterNot { it.equals(q, ignoreCase = true) }).take(8)
        searchHistory = next
        return next
    }
}
