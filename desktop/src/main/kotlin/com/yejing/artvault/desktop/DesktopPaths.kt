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
    fun ordersCacheFile(): File = File(baseDir, "orders_cache.json")
    fun cacheDirFor(root: File): File = File(baseDir, "cache/${vaultKey(root)}").apply { mkdirs() }
    fun journalDirFor(root: File): File = File(baseDir, "journal/${vaultKey(root)}").apply { mkdirs() }
    fun tempClipboardDir(): File = File(baseDir, "tmp_clipboard").apply { mkdirs() }
    fun tempExportDir(): File = File(baseDir, "tmp_export").apply { mkdirs() }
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

    /** 液态玻璃底色模式：false=日间玻璃 / true=夜间玻璃（自动兼容旧 4 主题迁移） */
    var isDarkTheme: Boolean
        @Synchronized get() = if (data.has("is_dark_theme")) {
            data.optBoolean("is_dark_theme", false)
        } else {
            DesktopThemePreset.fromId(themePreset).isDark
        }
        @Synchronized set(v) {
            data.put("is_dark_theme", v)
            save()
        }

    /** 强调色 id（焦糖琥珀 / 晴岚靛蓝 / 翠微薄荷 / 暮紫丁香 / 绯红玫瑰） */
    var accentId: String
        @Synchronized get() = data.strOrNull("accent_id") ?: DesktopThemePreset.fromId(themePreset).accent.id
        @Synchronized set(v) {
            data.put("accent_id", v)
            save()
        }

    /** 左侧玻璃栏是否折叠为 64dp 图标轨 */
    var sidebarCollapsed: Boolean
        @Synchronized get() = data.optBoolean("sidebar_collapsed", false)
        @Synchronized set(v) {
            data.put("sidebar_collapsed", v)
            save()
        }

    /** 右侧检查器上次停驻的分段页：0=信息 / 1=分类 / 2=关联 */
    var inspectorTab: Int
        @Synchronized get() = data.optInt("inspector_tab", 0).coerceIn(0, 2)
        @Synchronized set(v) {
            data.put("inspector_tab", v.coerceIn(0, 2))
            save()
        }

    /** 桌面端应用内全局界面与字号缩放倍率（1.0f ~ 1.45f，适配高分屏护眼阅读） */
    var uiScale: Float
        @Synchronized get() = data.optDouble("ui_scale", 1.0).toFloat().coerceIn(0.9f, 1.5f)
        @Synchronized set(v) {
            data.put("ui_scale", v.coerceIn(0.9f, 1.5f).toDouble())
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

    var hidePrices: Boolean
        @Synchronized get() = data.optBoolean("hide_prices", false)
        @Synchronized set(v) {
            data.put("hide_prices", v)
            save()
        }

    var matchedOrderIds: Set<String>
        @Synchronized get() {
            val arr = data.optJSONArray("matched_order_ids") ?: return emptySet()
            return (0 until arr.length()).mapNotNullTo(LinkedHashSet()) { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        }
        @Synchronized set(v) {
            data.put("matched_order_ids", JSONArray().also { a -> v.forEach { a.put(it) } })
            save()
        }

    var deferredOrderIds: Set<String>
        @Synchronized get() {
            val arr = data.optJSONArray("deferred_order_ids") ?: return emptySet()
            return (0 until arr.length()).mapNotNullTo(LinkedHashSet()) { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        }
        @Synchronized set(v) {
            data.put("deferred_order_ids", JSONArray().also { a -> v.forEach { a.put(it) } })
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

    var autoFoldRoleTagGroups: Boolean
        @Synchronized get() = data.optBoolean("auto_fold_role_tag_groups", true)
        @Synchronized set(v) {
            data.put("auto_fold_role_tag_groups", v)
            save()
        }

    var showFilmstrip: Boolean
        @Synchronized get() = data.optBoolean("show_filmstrip", true)
        @Synchronized set(v) {
            data.put("show_filmstrip", v)
            save()
        }

    var expandVersions: Boolean
        @Synchronized get() = data.optBoolean("expand_versions", false)
        @Synchronized set(v) {
            data.put("expand_versions", v)
            save()
        }

    var posterStyle: String
        @Synchronized get() = data.strOrNull("poster_style") ?: "Editorial"
        @Synchronized set(v) {
            data.put("poster_style", v)
            save()
        }

    var posterColumns: Int
        @Synchronized get() = data.optInt("poster_columns", 2).coerceIn(2, 4)
        @Synchronized set(v) {
            data.put("poster_columns", v.coerceIn(2, 4))
            save()
        }

    var posterTheme: String
        @Synchronized get() = data.strOrNull("poster_theme") ?: "FollowApp"
        @Synchronized set(v) {
            data.put("poster_theme", v)
            save()
        }

    var posterGroupByMonth: Boolean
        @Synchronized get() = data.optBoolean("poster_group_by_month", false)
        @Synchronized set(v) {
            data.put("poster_group_by_month", v)
            save()
        }

    var posterShowWatermark: Boolean
        @Synchronized get() = data.optBoolean("poster_show_watermark", true)
        @Synchronized set(v) {
            data.put("poster_show_watermark", v)
            save()
        }

    var posterShowAvatars: Boolean
        @Synchronized get() = data.optBoolean("poster_show_avatars", true)
        @Synchronized set(v) {
            data.put("poster_show_avatars", v)
            save()
        }

    var posterShowRoleNames: Boolean
        @Synchronized get() = data.optBoolean("poster_show_role_names", false)
        @Synchronized set(v) {
            data.put("poster_show_role_names", v)
            save()
        }

    var posterIncludePets: Boolean
        @Synchronized get() = data.optBoolean("poster_include_pets", false)
        @Synchronized set(v) {
            data.put("poster_include_pets", v)
            save()
        }

    var posterSwapDualRoles: Boolean
        @Synchronized get() = data.optBoolean("poster_swap_dual_roles", false)
        @Synchronized set(v) {
            data.put("poster_swap_dual_roles", v)
            save()
        }

    var posterExportWidth: Int
        @Synchronized get() = if (data.optInt("poster_export_width", 1080) >= 2000) 2160 else 1080
        @Synchronized set(v) {
            data.put("poster_export_width", if (v >= 2000) 2160 else 1080)
            save()
        }
}
