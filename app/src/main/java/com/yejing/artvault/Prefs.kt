package com.yejing.artvault

import android.content.Context

/** 设备本地偏好：库路径是每台设备自己的，不能写进随库同步的 settings.json */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("artvault", Context.MODE_PRIVATE)

    var vaultPath: String?
        get() = sp.getString("vault_path", null)
        set(v) = sp.edit().putString("vault_path", v).apply()

    /** 网格列数：2 = 大图，3 = 密排。默认 3。 */
    var gridColumns: Int
        get() = sp.getInt("grid_columns", 3).coerceIn(2, 3)
        set(v) = sp.edit().putInt("grid_columns", v.coerceIn(2, 3)).apply()

    /** 演示模式是否已经被用户主动跳过 */
    var seenPicker: Boolean
        get() = sp.getBoolean("seen_picker", false)
        set(v) = sp.edit().putBoolean("seen_picker", v).apply()

    /** 最近一次修改/编辑过的稿件 id（键名保持兼容） */
    var lastCleanedId: String?
        get() = sp.getString("last_cleaned_id", null)
        set(v) = sp.edit().putString("last_cleaned_id", v).apply()

    /** 最近一次设为星标的稿件 id */
    var lastStarredId: String?
        get() = sp.getString("last_starred_id", null)
        set(v) = sp.edit().putString("last_starred_id", v).apply()

    /** 附属角色（不计入人均分摊）在角色页显示的自定义标签文字；默认「附属」 */
    var petLabel: String
        get() = sp.getString("pet_label", null)?.takeIf { it.isNotBlank() } ?: "附属"
        set(v) = sp.edit().putString("pet_label", v.trim().ifBlank { "附属" }).apply()

    /**
     * 筛选预设，JSON 数组字符串。设备本地，不进 meta/。
     * 结构见 FilterPresets.kt。
     */
    var filterPresets: String
        get() = sp.getString("filter_presets", "[]") ?: "[]"
        set(v) = sp.edit().putString("filter_presets", v).apply()

    /** 主题配色预设 id（见 ThemePreset），默认宣纸暖砂 */
    var themePreset: String
        get() = sp.getString("theme_preset", ThemePreset.WarmPaper.id) ?: ThemePreset.WarmPaper.id
        set(v) = sp.edit().putString("theme_preset", v).apply()

    /** 详情页是否自动播放 GIF 动图；关闭后仅在点开全屏看图浮层时播放 */
    var autoPlayGif: Boolean
        get() = sp.getBoolean("auto_play_gif", true)
        set(v) = sp.edit().putBoolean("auto_play_gif", v).apply()

    /** 屏幕取字未能识别时，是否将当前屏原始节点写入 <库>/.debug/ 供排查适配；公开发布默认关闭以保护隐私 */
    var senseDebugDump: Boolean
        get() = sp.getBoolean("sense_debug_dump", false)
        set(v) = sp.edit().putBoolean("sense_debug_dump", v).apply()

    /** 最近搜索关键词（最多 5 条，设备本地，不进 meta/） */
    var searchHistory: List<String>
        get() {
            val raw = sp.getString("search_history", null) ?: return emptyList()
            return runCatching {
                val arr = org.json.JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i, "").trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
            }.getOrDefault(emptyList())
        }
        set(v) {
            val arr = org.json.JSONArray()
            v.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(5).forEach { arr.put(it) }
            sp.edit().putString("search_history", arr.toString()).apply()
        }

    fun addSearchHistory(query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return searchHistory
        val next = (listOf(q) + searchHistory.filterNot { it.equals(q, ignoreCase = true) }).take(5)
        searchHistory = next
        return next
    }

    fun clearSearchHistory() {
        searchHistory = emptyList()
    }

    /**
     * 相册镜像的文件名带哪些字段及其顺序（存 enum 名有序列表）。
     * 默认四项全要；全空会让文件名退化成「未命名」，所以在 setter 里兜住。
     * 向后兼容旧版无序 StringSet（`mirror_name_fields`）。
     */
    var mirrorNameFields: List<String>
        get() {
            val ordered = sp.getString("mirror_name_fields_order", null)
            if (ordered != null) {
                val parsed = ordered.split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                if (parsed.isNotEmpty()) return parsed
            }
            val legacy = sp.getStringSet("mirror_name_fields", null)
            if (legacy != null) {
                val migrated = Mirror.DEFAULT_FIELDS.map { it.name }.filter { it in legacy }
                if (migrated.isNotEmpty()) return migrated
            }
            return Mirror.DEFAULT_FIELDS.map { it.name }
        }
        set(v) {
            val clean = v.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                .ifEmpty { listOf(Mirror.NameField.DATE.name) }
            sp.edit()
                .putString("mirror_name_fields_order", clean.joinToString(","))
                .putStringSet("mirror_name_fields", clean.toSet())
                .apply()
        }

    /** 外置语义分类模型目录（包含 model.onnx 与 selected_tags.csv）；null 时自动探测 <库>/models/wd14 */
    var visionTaggerModelDir: String?
        get() = sp.getString("vision_tagger_model_dir", null)?.takeIf { it.isNotBlank() }
        set(v) = sp.edit().putString("vision_tagger_model_dir", v?.trim()?.takeIf { it.isNotEmpty() }).apply()

    /** 外置语义分类置信度阈值（0.20..0.70），默认 0.35 */
    var visionTaggerThreshold: Float
        get() = sp.getFloat("vision_tagger_threshold", 0.35f).coerceIn(0.20f, 0.70f)
        set(v) = sp.edit().putFloat("vision_tagger_threshold", v.coerceIn(0.20f, 0.70f)).apply()
}
