package com.yejing.artvault

import android.content.Context

/** 设备本地偏好：库路径是每台设备自己的，不能写进随库同步的 settings.json */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("artvault", Context.MODE_PRIVATE)

    var vaultPath: String?
        get() = sp.getString("vault_path", null)
        set(v) = sp.edit().putString("vault_path", v).apply()

    // 每个稿库只保留上次体检的数量和是否阻止修复，文件名与诊断正文不进偏好。
    fun lastHealth(key: String): Pair<Int, Boolean>? {
        val count = sp.getInt("checked_count_$key", -1)
        return if (count < 0) null else count to sp.getBoolean("checked_blocked_$key", false)
    }

    fun recordHealth(key: String, report: HealthReport) {
        sp.edit().putInt("checked_count_$key", report.issues.size)
            .putBoolean("checked_blocked_$key", !report.safeToRepair).apply()
    }

    fun automaticBackup(key: String) = sp.getBoolean("meta_backup_$key", true)
    fun setAutomaticBackup(key: String, value: Boolean) {
        sp.edit().putBoolean("meta_backup_$key", value).apply()
    }

    /** 网格列数：2 = 大图，3 = 密排。默认 3。 */
    var gridColumns: Int
        get() = sp.getInt("grid_columns", 3).coerceIn(2, 3)
        set(v) = sp.edit().putInt("grid_columns", v.coerceIn(2, 3)).apply()

    /** 关系网浮卡记录的最低高度（dp），沿用原来的本机存储格式。 */
    var roleCardMinHeightDp: Int
        get() = RoleCardRows.fromOffset(sp.getInt("role_card_gap", RoleCardRows.toOffset(RoleCardRows.defaultDp)))
        set(v) = sp.edit().putInt("role_card_gap", RoleCardRows.toOffset(v)).apply()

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

    /** 全局隐藏金额开关（晒库录屏/投屏防窥，全界面价格打码为 ¥****） */
    var hidePrices: Boolean
        get() = sp.getBoolean("hide_prices", false)
        set(v) = sp.edit().putBoolean("hide_prices", v).apply()

    /** 稿库主界面是否全局摊开多版本槽位（方便肉眼扫图与排查误合并） */
    var expandVersions: Boolean
        get() = sp.getBoolean("expand_versions", false)
        set(v) = sp.edit().putBoolean("expand_versions", v).apply()

    /** 网格卡片下方是否显示标题文字 */
    var showCardTitle: Boolean
        get() = sp.getBoolean("show_card_title", true)
        set(v) = sp.edit().putBoolean("show_card_title", v).apply()

    /** 多版本卡片底部是否显示次版本缩略胶片条 */
    var showFilmstrip: Boolean
        get() = sp.getBoolean("show_filmstrip", true)
        set(v) = sp.edit().putBoolean("show_filmstrip", v).apply()

    /** 展示长图：列数（2 / 3 / 4），默认 2 列 */
    var posterColumns: Int
        get() = sp.getInt("poster_columns", 2).coerceIn(2, 4)
        set(v) = sp.edit().putInt("poster_columns", v.coerceIn(2, 4)).apply()

    /** 展示长图：主题枚举名，默认 FOLLOW_APP（使用当前主题） */
    var posterTheme: String
        get() = sp.getString("poster_theme", "FollowApp") ?: "FollowApp"
        set(v) = sp.edit().putString("poster_theme", v).apply()

    /** 展示长图：是否按月分隔，默认不按月分隔 */
    var posterGroupByMonth: Boolean
        get() = sp.getBoolean("poster_group_by_month", false)
        set(v) = sp.edit().putBoolean("poster_group_by_month", v).apply()

    /** 展示长图：是否显示底部水印，默认有水印 */
    var posterShowWatermark: Boolean
        get() = sp.getBoolean("poster_show_watermark", true)
        set(v) = sp.edit().putBoolean("poster_show_watermark", v).apply()

    /** 展示海报：排版模板（Editorial / Polaroid / Museum），默认独立杂志 */
    var posterStyle: String
        get() = sp.getString("poster_style", "Editorial") ?: "Editorial"
        set(v) = sp.edit().putString("poster_style", v).apply()

    /** 展示海报：是否显示角色头像（支持单人/多人头像栈），默认开启 */
    var posterShowAvatars: Boolean
        get() = sp.getBoolean("poster_show_avatars", true)
        set(v) = sp.edit().putBoolean("poster_show_avatars", v).apply()

    /** 展示海报：是否显示角色名列表，默认关闭 */
    var posterShowRoleNames: Boolean
        get() = sp.getBoolean("poster_show_role_names", false)
        set(v) = sp.edit().putBoolean("poster_show_role_names", v).apply()

    /** 展示海报：角色头像与名字是否包含附属角色，默认不包含 */
    var posterIncludePets: Boolean
        get() = sp.getBoolean("poster_include_pets", false)
        set(v) = sp.edit().putBoolean("poster_include_pets", v).apply()

    /** 展示海报：双人头像时是否互换左右顺序，默认 false */
    var posterSwapDualRoles: Boolean
        get() = sp.getBoolean("poster_swap_dual_roles", false)
        set(v) = sp.edit().putBoolean("poster_swap_dual_roles", v).apply()

    /** 保留已有偏好键。自定义文案、选图顺序和版本选择只属于本次海报。 */
    internal fun loadPosterOptions() = PosterOptions(
        style = PosterStyle.entries.find { it.name == posterStyle } ?: PosterStyle.Editorial,
        theme = PosterTheme.entries.find { it.name == posterTheme } ?: PosterTheme.FollowApp,
        columns = posterColumns,
        width = sp.getInt("poster_width", POSTER_EXPORT_WIDTH).takeIf { it in listOf(1080, 1440, 2160) } ?: POSTER_EXPORT_WIDTH,
        fit = PosterFit.entries.find { it.name == sp.getString("poster_fit", null) } ?: PosterFit.Whole,
        mat = PosterMat.entries.find { it.name == sp.getString("poster_mat", null) } ?: PosterMat.Paper,
        groupByMonth = posterGroupByMonth, showWatermark = posterShowWatermark,
        showAvatars = posterShowAvatars, showRoleNames = posterShowRoleNames,
        includePets = posterIncludePets, swapDualRoles = posterSwapDualRoles,
        showCount = sp.getBoolean("poster_count", true), showDates = sp.getBoolean("poster_dates", false),
        showCredits = sp.getBoolean("poster_credits", false),
    )

    internal fun savePosterOptions(options: PosterOptions) {
        sp.edit()
            .putString("poster_style", options.style.name)
            .putString("poster_theme", options.theme.name)
            .putInt("poster_columns", options.columns)
            .putInt("poster_width", options.width)
            .putString("poster_fit", options.fit.name)
            .putString("poster_mat", options.mat.name)
            .putBoolean("poster_group_by_month", options.groupByMonth)
            .putBoolean("poster_show_watermark", options.showWatermark)
            .putBoolean("poster_show_avatars", options.showAvatars)
            .putBoolean("poster_show_role_names", options.showRoleNames)
            .putBoolean("poster_include_pets", options.includePets)
            .putBoolean("poster_swap_dual_roles", options.swapDualRoles)
            .putBoolean("poster_count", options.showCount)
            .putBoolean("poster_dates", options.showDates)
            .putBoolean("poster_credits", options.showCredits)
            .apply()
    }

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

    /** 选标签时是否根据当前出场角色自动折叠不相关角色的专属分组（true = 联动折叠，false = 始终同权展开） */
    var autoFoldRoleTagGroups: Boolean
        get() = sp.getBoolean("auto_fold_role_tag_groups", true)
        set(v) = sp.edit().putBoolean("auto_fold_role_tag_groups", v).apply()

    /** 是否在启动稿仓时通过 Shizuku 自动拉起「屏幕取字」无障碍服务 */
    var shizukuAutoSense: Boolean
        get() = sp.getBoolean("shizuku_auto_sense", false)
        set(v) = sp.edit().putBoolean("shizuku_auto_sense", v).apply()

    /** 灵动取字胶囊中心点横向比例（0f..1f；< 0f 表示默认顶部居中） */
    var senseIslandX: Float
        get() = sp.getFloat("sense_island_x", -1f)
        set(v) = sp.edit().putFloat("sense_island_x", v).apply()

    /** 灵动取字胶囊纵向坐标（dp；< 0 表示默认紧贴状态栏下方） */
    var senseIslandYDp: Int
        get() = sp.getInt("sense_island_y_dp", -1)
        set(v) = sp.edit().putInt("sense_island_y_dp", v).apply()

    /** 相册导出：按文件夹的三态策略覆盖表（folderKey -> ALL_VERSIONS / PRIMARY_ONLY / EXCLUDE） */
    var mirrorFolderPolicies: Map<String, MirrorFolderPolicy>
        get() {
            val raw = sp.getString("mirror_folder_policies", null)?.takeIf { it.isNotBlank() } ?: return emptyMap()
            return runCatching {
                val o = org.json.JSONObject(raw)
                val out = LinkedHashMap<String, MirrorFolderPolicy>()
                o.keys().forEach { k ->
                    val v = o.optString(k)
                    MirrorFolderPolicy.entries.firstOrNull { it.name == v }?.let { out[k] = it }
                }
                out
            }.getOrDefault(emptyMap())
        }
        set(v) {
            val o = org.json.JSONObject()
            v.forEach { (k, p) -> o.put(k, p.name) }
            sp.edit().putString("mirror_folder_policies", o.toString()).apply()
        }

    /** 相册同步时是否自动删除「相册/」下不在本次导出计划内的多余文件（直接 File.delete，不进系统最近删除） */
    var mirrorAutoCleanExtra: Boolean
        get() = sp.getBoolean("mirror_auto_clean_extra", false)
        set(v) = sp.edit().putBoolean("mirror_auto_clean_extra", v).apply()
}
