package com.yejing.artvault

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 外置 AI 语义标签读取与管理层（读取电脑端同步生成的 `meta/vision_tags.json`）。
 *
 * 手机端仅负责检索、热重载、屏蔽、自定义中文别名、单稿误判移出与批量追加正式标签，
 * 不在手机端内置 ONNX 推理引擎，以保持轻量包体与零上手门槛。
 */
object VisionTagger {

    private const val INDEX_DIR = "vision_index"
    private const val INDEX_FILE = "tags_v1.json"
    private const val VAULT_SYNC_FILE = "meta/vision_tags.json"
    private const val VAULT_META_FILE = "meta/vision_tags_meta.json"
    private const val LOCAL_META_FILE = "tags_meta_v1.json"

    /** 聚合后的单条 AI 标签条目，用于「识别打标」列表展示与管理 */
    data class AggregatedTag(
        val raw: String,
        /** 主显示名（用户自定义中文名首词 > 内置词典首词 > 英文去下划线） */
        val display: String,
        /** 用户自定义别名原文（空表示未自定义） */
        val customAlias: String,
        /** 内置词典译名（空表示未收录） */
        val builtinZh: String,
        /** 命中的稿件列表（已剔除单稿误判移出） */
        val arts: List<Art>,
        val hidden: Boolean,
    )

    private val cache = ConcurrentHashMap<String, List<String>>()
    @Volatile
    private var loadedPath: String? = null
    @Volatile
    private var loadedStamp: Long = -1L

    /** 用户手工管理元数据（与电脑打标原始文件分离，重跑永不覆盖） */
    private val hiddenTags = ConcurrentHashMap.newKeySet<String>()
    private val customAliases = ConcurrentHashMap<String, String>()
    private val removedBySha = ConcurrentHashMap<String, MutableSet<String>>()
    @Volatile
    private var metaLoadedPath: String? = null
    @Volatile
    private var metaLoadedStamp: Long = -1L

    /** 库内是否存在同步过来的 `meta/vision_tags.json`（仅在存在时向界面展示「识别打标」入口） */
    fun hasSyncData(vaultRoot: File?): Boolean {
        val f = vaultRoot?.let { File(it, VAULT_SYNC_FILE) } ?: return false
        return f.isFile && f.length() > 2L
    }

    /**
     * 优先落在 `<vaultRoot>/meta/vision_tags.json`，使电脑端打标结果可经 Syncthing 自动同步到手机；
     * 演示库（`vaultRoot == null`）回落到应用私有目录。
     */
    private fun indexFile(ctx: Context, vaultRoot: File?): File =
        if (vaultRoot != null) File(vaultRoot, VAULT_SYNC_FILE)
        else File(File(ctx.filesDir, INDEX_DIR), INDEX_FILE)

    private fun metaFile(ctx: Context, vaultRoot: File?): File =
        if (vaultRoot != null) File(vaultRoot, VAULT_META_FILE)
        else File(File(ctx.filesDir, INDEX_DIR), LOCAL_META_FILE)

    /**
     * 加载索引到内存；若 Syncthing 在后台更新了 `meta/vision_tags.json`（mtime 变化），自动热重载。
     */
    fun ensureLoaded(ctx: Context, vaultRoot: File?) {
        val f = indexFile(ctx, vaultRoot)
        val path = f.absolutePath
        val stamp = if (f.isFile) f.lastModified() else 0L
        if (loadedPath == path && loadedStamp == stamp) return
        synchronized(this) {
            val curStamp = if (f.isFile) f.lastModified() else 0L
            if (loadedPath == path && loadedStamp == curStamp) return
            cache.clear()
            if (f.isFile) {
                runCatching {
                    val root = JSONObject(f.readText())
                    val keys = root.keys()
                    while (keys.hasNext()) {
                        val sha = keys.next()
                        val arr = root.optJSONArray(sha) ?: continue
                        val list = ArrayList<String>(arr.length())
                        for (i in 0 until arr.length()) {
                            val s = arr.optString(i, "").trim()
                            if (s.isNotEmpty()) list += s
                        }
                        cache[sha] = list
                    }
                }
            }
            loadedPath = path
            loadedStamp = curStamp
        }
        ensureMetaLoaded(ctx, vaultRoot)
    }

    private fun ensureMetaLoaded(ctx: Context, vaultRoot: File?) {
        val f = metaFile(ctx, vaultRoot)
        val path = f.absolutePath
        val stamp = if (f.isFile) f.lastModified() else 0L
        if (metaLoadedPath == path && metaLoadedStamp == stamp) return
        synchronized(this) {
            val curStamp = if (f.isFile) f.lastModified() else 0L
            if (metaLoadedPath == path && metaLoadedStamp == curStamp) return
            hiddenTags.clear()
            customAliases.clear()
            removedBySha.clear()
            if (f.isFile) {
                runCatching {
                    val root = JSONObject(f.readText())
                    root.optJSONArray("hidden")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            arr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { hiddenTags.add(it) }
                        }
                    }
                    root.optJSONObject("aliases")?.let { obj ->
                        val keys = obj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = obj.optString(k, "").trim()
                            if (v.isNotEmpty()) customAliases[k] = v
                        }
                    }
                    root.optJSONObject("removed")?.let { obj ->
                        val keys = obj.keys()
                        while (keys.hasNext()) {
                            val sha = keys.next()
                            val arr = obj.optJSONArray(sha) ?: continue
                            val set = ConcurrentHashMap.newKeySet<String>()
                            for (i in 0 until arr.length()) {
                                arr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { set.add(it) }
                            }
                            if (set.isNotEmpty()) removedBySha[sha] = set
                        }
                    }
                }
            }
            metaLoadedPath = path
            metaLoadedStamp = curStamp
        }
    }

    private fun persistMeta(ctx: Context, vaultRoot: File?) {
        val f = metaFile(ctx, vaultRoot)
        f.parentFile?.mkdirs()
        val o = JSONObject()
        o.put("hidden", JSONArray().also { arr -> hiddenTags.sorted().forEach { arr.put(it) } })
        o.put("aliases", JSONObject().also { obj -> customAliases.forEach { (k, v) -> obj.put(k, v) } })
        o.put("removed", JSONObject().also { obj ->
            removedBySha.forEach { (sha, set) ->
                if (set.isNotEmpty()) {
                    obj.put(sha, JSONArray().also { arr -> set.sorted().forEach { arr.put(it) } })
                }
            }
        })
        writeJsonAtomic(f, o)
        metaLoadedPath = f.absolutePath
        metaLoadedStamp = if (f.isFile) f.lastModified() else 0L
    }

    private fun persist(ctx: Context, vaultRoot: File?) {
        val f = indexFile(ctx, vaultRoot)
        f.parentFile?.mkdirs()
        val o = JSONObject()
        cache.forEach { (sha, tags) ->
            val arr = JSONArray()
            tags.forEach { arr.put(it) }
            o.put(sha, arr)
        }
        writeJsonAtomic(f, o)
        loadedPath = f.absolutePath
        loadedStamp = if (f.isFile) f.lastModified() else 0L
    }

    /** 有效 AI 标签：过滤已屏蔽标签与单稿误判移出标签 */
    fun tagsOf(ctx: Context, vaultRoot: File?, art: Art): List<String> {
        ensureLoaded(ctx, vaultRoot)
        val sha = art.primary?.blob ?: return emptyList()
        val raw = cache[sha] ?: return emptyList()
        val removed = removedBySha[sha]
        return raw.filter { t ->
            t !in hiddenTags && (removed == null || t !in removed)
        }
    }

    /** 返回供全文搜索使用的中英双语语义文本（自动排除已屏蔽与单稿误判标签，并纳入自定义中文别名） */
    fun searchTextOf(ctx: Context, vaultRoot: File?, art: Art): String {
        val tags = tagsOf(ctx, vaultRoot, art)
        if (tags.isEmpty()) return ""
        val sb = StringBuilder(tags.size * 18)
        for (raw in tags) {
            val clean = raw.replace('_', ' ')
            sb.append(clean).append(' ')
            customAliases[raw]?.let { alias -> sb.append(alias).append(' ') }
            ZH_DICT[raw]?.let { zh -> sb.append(zh).append(' ') }
        }
        return sb.toString()
    }

    /** 返回友好展示标签（用户自定义中文名 > 内置词典 > 英文去下划线） */
    fun displayTag(raw: String, customAlias: String? = null): String =
        customAlias?.trim()?.takeIf { it.isNotEmpty() }?.substringBefore(' ')
            ?: ZH_DICT[raw]?.substringBefore(' ')
            ?: raw.replace('_', ' ')

    fun setHidden(ctx: Context, vaultRoot: File?, rawTag: String, hidden: Boolean) {
        ensureLoaded(ctx, vaultRoot)
        if (hidden) hiddenTags.add(rawTag) else hiddenTags.remove(rawTag)
        persistMeta(ctx, vaultRoot)
    }

    fun setAlias(ctx: Context, vaultRoot: File?, rawTag: String, alias: String) {
        ensureLoaded(ctx, vaultRoot)
        val clean = alias.trim()
        if (clean.isEmpty()) customAliases.remove(rawTag) else customAliases[rawTag] = clean
        persistMeta(ctx, vaultRoot)
    }

    fun removeTagFromArt(ctx: Context, vaultRoot: File?, art: Art, rawTag: String) {
        val sha = art.primary?.blob ?: return
        ensureLoaded(ctx, vaultRoot)
        val set = removedBySha.getOrPut(sha) { ConcurrentHashMap.newKeySet() }
        set.add(rawTag)
        persistMeta(ctx, vaultRoot)
    }

    /** 聚合全库稿件的 AI 语义标签，按命中件数降序排列 */
    fun aggregateTags(
        ctx: Context,
        vaultRoot: File?,
        arts: List<Art>,
        tagBook: TagBook? = null,
        showHidden: Boolean = false,
    ): List<AggregatedTag> {
        ensureLoaded(ctx, vaultRoot)
        val byTag = LinkedHashMap<String, ArrayList<Art>>()
        for (a in arts) {
            val sha = a.primary?.blob ?: continue
            val rawList = cache[sha] ?: continue
            val removed = removedBySha[sha]
            for (raw in rawList) {
                if (removed != null && raw in removed) continue
                val isHidden = raw in hiddenTags
                if (isHidden != showHidden) continue
                byTag.getOrPut(raw) { ArrayList() }.add(a)
            }
        }
        return byTag.entries.map { (raw, hitArts) ->
            val alias = customAliases[raw].orEmpty()
            val builtin = ZH_DICT[raw].orEmpty()
            AggregatedTag(
                raw = raw,
                display = displayTag(raw, alias),
                customAlias = alias,
                builtinZh = builtin,
                arts = hitArts,
                hidden = raw in hiddenTags,
            )
        }.sortedWith(compareByDescending<AggregatedTag> { it.arts.size }.thenBy { it.display })
    }

    /** 查询指定单个 AI 标签命中的有效稿件（按收稿时间新→旧） */
    fun artsForTag(ctx: Context, vaultRoot: File?, arts: List<Art>, rawTag: String): List<Art> {
        ensureLoaded(ctx, vaultRoot)
        return arts.filter { a ->
            val sha = a.primary?.blob ?: return@filter false
            val rawList = cache[sha] ?: return@filter false
            val removed = removedBySha[sha]
            rawTag in rawList && (removed == null || rawTag !in removed)
        }.sortedByDescending { Dates.sortKey(it.receivedAt) }
    }

    /**
     * 为当前命中的有效稿件（已剔除移出的误判稿件）统一追加自定义正式标签：
     * 直接复用标准 `OperationJournal.run` + `assignBatch` 写盘管道，确保详情页、标签管理与撤销完全一致。
     */
    suspend fun appendFormalTags(
        vaultRoot: File,
        targetArts: List<Art>,
        tagNames: List<String>,
        artists: ArtistBook,
        tagBook: TagBook,
        tax: Taxonomy,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Int = withContext(Dispatchers.IO) {
        val clean = tagNames.map { it.trim().removePrefix("#").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (clean.isEmpty() || targetArts.isEmpty()) return@withContext 0
        val label = clean.joinToString(" ") { "#$it" }
        val patch = AssignPatch(tagMode = FieldMode.Add, tags = clean)
        OperationJournal.run(vaultRoot, "assign", "批量追加标签 $label（${targetArts.size} 件）") {
            assignBatch(
                root = vaultRoot,
                ids = targetArts.map { it.id },
                patch = patch,
                artists = artists,
                tags = tagBook,
                tax = tax,
                onProgress = onProgress,
            )
        }
    }

    fun hiddenCount(ctx: Context, vaultRoot: File?): Int {
        ensureLoaded(ctx, vaultRoot)
        return hiddenTags.size
    }

    fun indexedCount(ctx: Context, vaultRoot: File?, arts: List<Art>): Int {
        ensureLoaded(ctx, vaultRoot)
        return arts.count { a ->
            val sha = a.primary?.blob
            !sha.isNullOrBlank() && cache.containsKey(sha)
        }
    }

    fun clear(ctx: Context, vaultRoot: File?) {
        val f = indexFile(ctx, vaultRoot)
        cache.clear()
        runCatching { f.delete() }
        loadedPath = f.absolutePath
        loadedStamp = 0L
    }

    /** 二次元画稿高频标签中英双语词典（支持中文搜英文 Danbooru 标签） */
    private val ZH_DICT: Map<String, String> = mapOf(
        // 人数与构图
        "1girl" to "单人 女生 少女",
        "1boy" to "单人 男生 少年",
        "2girls" to "双人 双女",
        "2boys" to "双人 双男",
        "1boy_1girl" to "双人 男女 情侣",
        "multiple_girls" to "多人 群像 女生",
        "multiple_boys" to "多人 群像 男生",
        "solo" to "单人 独照",
        "couple" to "情侣 双人 CP",
        "chibi" to "Q版 萌版 小人",
        "portrait" to "头像 大头 肖像",
        "upper_body" to "半身 半身像",
        "cowboy_shot" to "七分身 大半身",
        "full_body" to "全身 立绘 全身立绘",
        "close-up" to "特写 近景 大头",
        "profile" to "侧脸 侧面",
        "from_behind" to "背影 背面",
        "looking_at_viewer" to "正视 看镜头",
        "simple_background" to "纯色背景 简单背景 简约",
        "white_background" to "白底 白色背景",
        "transparent_background" to "透明底 抠图",
        "sketch" to "草稿 线稿 速写",
        "monochrome" to "黑白 单色",
        "greyscale" to "灰度 黑白",
        "lineart" to "线稿",
        "comic" to "漫画 条漫 四格",
        "reference_sheet" to "设定图 设定表 三视图 拆件",
        // 表情与动作
        "smile" to "微笑 笑 开心",
        "open_mouth" to "张嘴",
        "blush" to "脸红 害羞",
        "crying" to "哭泣 流泪 眼泪",
        "tears" to "眼泪 哭",
        "wink" to "眨眼",
        "closed_eyes" to "闭眼",
        "sitting" to "坐姿 坐着",
        "standing" to "站姿 站立",
        "lying" to "躺姿 躺着",
        "sleeping" to "睡觉 睡颜",
        "hugging" to "拥抱 抱抱 贴贴",
        "holding_hands" to "牵手 拉手",
        "kiss" to "亲吻 接吻",
        "eating" to "吃东西 进食",
        "drinking" to "喝茶 喝饮料",
        "dancing" to "跳舞 舞蹈",
        "fighting" to "战斗 打斗",
        // 发型与发色
        "long_hair" to "长发",
        "short_hair" to "短发",
        "twintails" to "双马尾",
        "ponytail" to "马尾 单马尾",
        "braid" to "麻花辫 编发 辫子",
        "blonde_hair" to "金发 黄发",
        "black_hair" to "黑发",
        "white_hair" to "白发 银发",
        "silver_hair" to "银发 白发",
        "blue_hair" to "蓝发",
        "red_hair" to "红发",
        "pink_hair" to "粉发",
        "purple_hair" to "紫发",
        "green_hair" to "绿发",
        "brown_hair" to "棕发 褐发",
        // 服饰与配饰
        "dress" to "连衣裙 裙子 礼服",
        "wedding_dress" to "婚纱 嫁衣",
        "school_uniform" to "校服 制服 JK",
        "sailor_collar" to "水手服 JK",
        "maid" to "女仆 女仆装",
        "kimono" to "和服 浴衣",
        "chinese_clothes" to "汉服 古风 中式 旗袍",
        "china_dress" to "旗袍 中式",
        "suit" to "西装 正装 西服",
        "armor" to "盔甲 铠甲 战甲",
        "hoodie" to "卫衣 连帽衫",
        "sweater" to "毛衣 针织衫",
        "coat" to "大衣 外套 风衣",
        "cloak" to "披风 斗篷",
        "swimsuit" to "泳装 泳衣 比基尼",
        "pajamas" to "睡衣",
        "glasses" to "眼镜",
        "hat" to "帽子",
        "witch_hat" to "魔女帽 巫师帽",
        "crown" to "皇冠 王冠",
        "ribbon" to "丝带 蝴蝶结",
        "bow" to "蝴蝶结",
        "jewelry" to "首饰 珠宝",
        "necklace" to "项链",
        "earrings" to "耳环 耳饰",
        "gloves" to "手套",
        "scarf" to "围巾",
        "umbrella" to "雨伞 伞",
        // 幻想与动物元素
        "animal_ears" to "兽耳 动物耳朵",
        "cat_ears" to "猫耳 猫娘",
        "fox_ears" to "狐耳 狐狸",
        "rabbit_ears" to "兔耳 兔子",
        "wolf_ears" to "狼耳 狼",
        "dog_ears" to "狗耳 犬耳",
        "tail" to "尾巴",
        "wings" to "翅膀 羽翼 天使",
        "angel_wings" to "天使翅膀 羽翼",
        "demon_wings" to "恶魔翅膀 蝙蝠翼",
        "horns" to "角 龙角 恶魔角",
        "halo" to "光环 天使光环",
        "elf" to "精灵 尖耳",
        "pointy_ears" to "尖耳 精灵耳",
        "cat" to "猫 猫咪",
        "dog" to "狗 小狗",
        "bird" to "鸟 飞鸟",
        "butterfly" to "蝴蝶",
        "dragon" to "龙",
        "sword" to "剑 刀 武器 持剑",
        "katana" to "武士刀 太刀 刀",
        "gun" to "枪 枪械",
        "staff" to "法杖 魔杖",
        "magic" to "魔法 法阵",
        "fire" to "火焰 火",
        "water" to "水 水花",
        "blood" to "血 战损",
        // 场景、植物与天气氛围
        "outdoors" to "室外 户外 风景",
        "indoors" to "室内 房间",
        "sky" to "天空 蓝天",
        "cloud" to "云 白云",
        "night" to "夜晚 夜景 黑夜",
        "night_sky" to "夜空 星空 夜景",
        "starry_sky" to "星空 星星",
        "moon" to "月亮 明月",
        "sunset" to "日落 黄昏 夕阳 晚霞",
        "sunrise" to "日出 黎明 晨光",
        "rain" to "雨 下雨 雨天",
        "snow" to "雪 下雪 雪景 冬天",
        "ocean" to "大海 海边 海洋",
        "beach" to "海滩 沙滩 海边",
        "forest" to "森林 树林",
        "city" to "城市 都市 街景",
        "street" to "街道 街头",
        "window" to "窗户 窗边",
        "bed" to "床 卧室",
        "classroom" to "教室 校园",
        "flower" to "花 花朵 花海",
        "flowers" to "花 花海 花束",
        "cherry_blossoms" to "樱花 春天",
        "rose" to "玫瑰 蔷薇",
        "sunflower" to "向日葵",
        "petals" to "花瓣 落花",
        "tree" to "树 树木",
        "autumn_leaves" to "枫叶 秋天 落叶",
        "food" to "美食 食物 甜点",
        "cake" to "蛋糕 生日 甜品",
        "coffee" to "咖啡 下午茶",
        "tea" to "茶 喝茶",
        "book" to "书 阅读 书本",
        "lantern" to "灯笼 提灯",
        "candle" to "蜡烛 烛光",
        "fireworks" to "烟花 焰火",
        "christmas" to "圣诞 圣诞节",
        "halloween" to "万圣节 南瓜",
        "new_year" to "新年 春节 贺图",
    )
}
