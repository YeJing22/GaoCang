package com.yejing.artvault

/**
 * 多角色筛选的匹配方式。
 * - [And] 同框：选中的角色都要出现（双人图 / 群像）
 * - [Or] 任一：出现其中一个就算
 *
 * 曾经还有一个 [Only]「只含」（角色集合恰好相等），2026-11-18 按用户要求删掉：
 * 要看"某个角色一个人出场的稿"直接进角色二级页就行，而在多角色筛选里它和「同框」几乎等价。
 */
/**
 * 「待整理」的缺口类型。批量分类时用来清尾：先筛出没填画师的，一次赋完；
 * 再筛没选角色的，依此类推。**多个缺口之间是「或」**——目的是"找出所有有缺的"。
 */
enum class Gap(val label: String) {
    NoArtist("待填画师"),
    NoRole("待选角色"),
    NoWorld("待分世界观"),
    NoFolder("待归档"),
    NoPrice("待记价格"),
    NoTitle("待填标题"),

    /**
     * 版本名还是导入时自动填的（`透明底` / `带背景` / `版本 2`），没人工命名过。
     * 版本多起来以后「透明底 / 带背景」这种名字在版本条上完全没法区分，所以单独列一个缺口。
     */
    NoVerLabel("待改版名"),

    /**
     * 收稿时间尚未经人工确认（来自文件时间/导入自动推断，无论是否带时分秒）或为空。
     * 与详情页「推断」角标、编辑页「就是这个」确认使用同一把尺子；确认或手选日期后即消除。
     */
    NoTime("待矫时"),

    /** 未打任何标签的普通稿（极简默认：0 标签即待补标；更复杂的组合查漏交给高级筛选预设） */
    NoTag("待补标"),
}

/** 筛选「自制（无画师）」的哨兵值，与具体画师实体 id 区分 */
const val SELF_MADE_ARTIST = "__self_made__"

enum class RoleMode(val short: String, val hint: String) {
    And("同框", "都要出现"),
    Or("任一", "出现其一"),
    Only("仅所选", "不含其他主角色"),
    ;

    /** 点一下切到下一种（三态循环） */
    fun next(): RoleMode = when (this) {
        And -> Or
        Or -> Only
        Only -> And
    }
}

/** 排序字段。方向由 [Sort.dir] 决定，同一个字段点第二次就翻转。 */
enum class SortKey(val label: String, val short: String) {
    Received("收稿时间", "收稿"),
    Updated("修改时间", "修改"),
    Price("价格", "价格"),
}

enum class SortDir {
    Desc, Asc;

    fun flip(): SortDir = if (this == Desc) Asc else Desc
}

data class Sort(val key: SortKey = SortKey.Received, val dir: SortDir = SortDir.Desc) {
    val short: String
        get() = key.short + if (dir == SortDir.Desc) "↓" else "↑"

    val label: String
        get() {
            val d = when (key) {
                SortKey.Price -> if (dir == SortDir.Desc) "高→低" else "低→高"
                else -> if (dir == SortDir.Desc) "新→旧" else "旧→新"
            }
            return "${key.label} $d"
        }

    fun flip(): Sort = copy(dir = dir.flip())
}

/**
 * 筛选条件。可叠加，任何一项为空即不生效。
 * 排序不参与「已启用条件」计数，但会一直生效。
 *
 * [tags] 存的是**标签名**（用户看到的口径），匹配时把稿件的 tag_ids 解析回名字再比——
 * 这样标签改名后筛选项自动跟着走，不会出现「筛一个已经不存在的名字」。
 * [query] 是关键词，匹配标题 / 画师（含别名）/ 标签 / 角色 / 平台 / 备注。
 */
/**
 * 「未分类」的筛选标记：`Filter.folderId` 用**空字符串**表示"只筛没分归档的稿"。
 * 不能用 null——那是"这一维不生效"，两者是相反的意思。
 */
const val UNSORTED_FOLDER = ""

/** 稿件类型筛选维度。默认只看稿件，搜索结果默认排除副库非稿件 */
enum class KindFilter(val label: String) {
    Artwork("稿件"),
    Showcase("展厅"),
    NonArt("副库"),
    All("全部"),
    ;

    fun accepts(art: Art): Boolean = when (this) {
        Artwork -> art.kind == ArtKind.Artwork
        Showcase -> art.kind == ArtKind.Artwork || art.starred
        NonArt -> art.kind == ArtKind.NonArt
        All -> true
    }
}

/** 图库首屏四视角：展厅（默认，稿件 + 星标副库） · 参考（常用参考 + 关联设定） · 副库（全部非稿件） · 全部（全库） */
enum class GalleryScope(val label: String) {
    Showcase("展厅"),
    Reference("参考"),
    SubLibrary("副库"),
    All("全部"),
    ;

    val defaultKindFilter: KindFilter get() = when (this) {
        Showcase -> KindFilter.Showcase
        Reference -> KindFilter.All
        SubLibrary -> KindFilter.NonArt
        All -> KindFilter.All
    }
}

/** 视为「关联设定」的关联关系标签 */
val REFERENCE_LINK_LABELS = setOf("设定图", "公式立绘", "服设")

data class ReferenceLinkStat(
    val artCount: Int,
    val totalCount: Int,
)

/** 汇总全库中被其他作品关联为「设定图 / 公式立绘 / 服设」的目标统计 */
fun referenceLinkStats(allArts: List<Art>): Map<String, ReferenceLinkStat> {
    val artCounts = HashMap<String, Int>()
    val totalCounts = HashMap<String, Int>()
    allArts.forEach { src ->
        src.links.forEach { l ->
            if (l.label in REFERENCE_LINK_LABELS) {
                totalCounts[l.targetId] = (totalCounts[l.targetId] ?: 0) + 1
                if (src.kind == ArtKind.Artwork) {
                    artCounts[l.targetId] = (artCounts[l.targetId] ?: 0) + 1
                }
            }
        }
    }
    return totalCounts.mapValues { (id, total) ->
        ReferenceLinkStat(artCount = artCounts[id] ?: 0, totalCount = total)
    }
}

/** 按图库视角过滤作品集（[GalleryScope.Reference] 同时包含手动标参考与被关联为设定/立绘/服设的作品） */
fun List<Art>.filterByGalleryScope(
    scope: GalleryScope,
    allArts: List<Art> = this,
    referenceIds: Set<String>? = null,
): List<Art> = when (scope) {
    GalleryScope.Showcase -> filter { it.kind == ArtKind.Artwork || it.starred }
    GalleryScope.Reference -> {
        val linkedIds = referenceIds ?: referenceLinkStats(allArts).keys
        filter { it.reference || it.id in linkedIds }
    }
    GalleryScope.SubLibrary -> filter { it.kind == ArtKind.NonArt }
    GalleryScope.All -> this
}

/** 只有普通稿计入回顾支出。副库可在自己的范围内整理资料。 */
val Art.counted: Boolean get() = kind == ArtKind.Artwork

fun List<Art>.countedOnly(): List<Art> = filter { it.counted }

/**
 * 这一件是否命中某个缺口。
 *
 * 抽成函数是为了让「筛选结果」和首屏「待整理 N」胶囊上的数字用**同一把尺子**：
 * 数字写在胶囊上，点进去却筛出另一个数，是最难解释的那类 bug。
 */
fun Art.matchesGap(g: Gap, scope: ArtKind = ArtKind.Artwork): Boolean {
    if (kind != scope) return false
    return when (g) {
        // **自制 不算"没填画师"**：`artistId = null` 有两种意思，
        // 只有 selfMade = false 才是没填（见 Art.selfMade 的注释）。
        // 漏了这半边会让"自制"的稿永远挂在「待整理」里，怎么填都消不掉。
        Gap.NoArtist -> allArtistIds.isEmpty() && !selfMade
        Gap.NoRole -> roleIds.isEmpty()
        Gap.NoWorld -> worldId == null
        Gap.NoFolder -> folderId == null
        Gap.NoPrice -> counted && priceTotal == null
        Gap.NoTitle -> title.isBlank()
        // 收稿时间是推断值（无论是否带文件/脚本生成的时分秒）或根本未填：点「就是这个」或手改日期后 dateGuessed 变 false 即清掉
        Gap.NoTime -> dateGuessed || receivedAt.isNullOrBlank()
        Gap.NoVerLabel -> verLabelsNeedFix()
        Gap.NoTag -> tagIds.isEmpty()
    }
}

/**
 * 多版本稿的版本名要不要改。
 *
 * - **单版本一律不算**：只有一个版本时名字根本不显示，全库 1700+ 件会被无差别命中。
 * - **「透明底」+「带背景」各一个不算**：交付图总有一个透明版，这两个名字本身是有信息的
 *   （2026-11-22 用户拍板）。只有**重名**才真的分不出谁是谁（`带背景` / `带背景`）。
 * - 该改的三种：空名、「版本 N」（合并去重时补的）、自动名重名。
 *
 * 合并去重会加序号（`透明底 2`），所以先剥掉尾部数字再判。
 * **刻意用启发式、不加 schema 字段**：两千件老数据一次就能扫出来，不用迁移、不改写盘契约。
 */
fun Art.verLabelsNeedFix(): Boolean {
    if (versions.size < 2) return false
    var bgCount = 0
    var alphaCount = 0
    for (v in versions) {
        val base = stripTrailingIndex(v.label)
        if (base.isEmpty() || base == "版本") return true
        if (base == "透明底") {
            if (++alphaCount > 1) return true
        } else if (base == "带背景") {
            if (++bgCount > 1) return true
        }
    }
    return false
}

/** 零正则剥离末尾「空格+数字」（如 `透明底 2` → `透明底`），避免 2000 稿主线程反复跑 Regex */
private fun stripTrailingIndex(raw: String): String {
    val t = raw.trim()
    var end = t.length
    while (end > 0 && t[end - 1] in '0'..'9') end--
    if (end < t.length && end > 0 && t[end - 1].isWhitespace()) {
        return t.substring(0, end).trimEnd()
    }
    return t
}

private val AUTO_VER_INDEX = Regex("\\s\\d+$")
private val QUERY_SPLIT = Regex("\\s+")

/** 有多少件「待整理」（命中 [gaps] 里任意一项）。默认全部缺口。 */
fun List<Art>.gapCount(gaps: Set<Gap> = Gap.entries.toSet(), scope: ArtKind = ArtKind.Artwork): Int =
    count { a -> gaps.any { a.matchesGap(it, scope) } }

fun List<Art>.matchingGaps(gaps: Set<Gap>, scope: ArtKind): List<Art> =
    if (gaps.isEmpty()) this else filter { art -> gaps.any { art.matchesGap(it, scope) } }

/** 混合视角和个人页仍只整理普通稿。明确进入副库或限定其文件夹时才整理副库。 */
fun Filter.gapKind(folders: FolderBook? = null, defaultKind: KindFilter? = null): ArtKind {
    val source = if (hasExplicitKind) kind else defaultKind ?: kind
    return if (source == KindFilter.NonArt || (source != KindFilter.Artwork && folders?.byId(folderId)?.isNonArt == true)) {
        ArtKind.NonArt
    } else ArtKind.Artwork
}

/** 保存副库待整理组合时记住类型，避免在展厅重新打开时整理到普通稿。 */
fun Filter.forGapPreset(scope: ArtKind): Filter =
    if (!hasExplicitKind && scope == ArtKind.NonArt && gaps.isNotEmpty()) chooseKind(KindFilter.NonArt) else this

fun ArtKind.organizableGaps(): Set<Gap> = if (this == ArtKind.NonArt) Gap.entries.toSet() - Gap.NoPrice else Gap.entries.toSet()

data class Filter(
    val worldId: String? = null,
    /** 画师筛选（实体 id；[SELF_MADE_ARTIST] 表示只看自制） */
    val artistId: String? = null,
    /** 归档分类（导出文件夹）筛选；和世界观互不影响的独立维度。空串见 [UNSORTED_FOLDER] */
    val folderId: String? = null,
    /** 排除文件夹：支持排除单个或多个文件夹，空串 [UNSORTED_FOLDER] 表示排除「未分类」 */
    val excludedFolderIds: Set<String> = emptySet(),
    val roleIds: Set<String> = emptySet(),
    /** 排除角色：稿件只要包含其中任意一个角色就不展示 */
    val excludedRoleIds: Set<String> = emptySet(),
    /** 多角色时：同框（都要出现）、任一（出现其一）、仅所选（不含其他主角色，附属不占人数） */
    val roleMode: RoleMode = RoleMode.And,
    /** 严格无附属：排除所有带附属角色的作品（若已明确包含某位附属，则不排除该附属） */
    val excludePets: Boolean = false,
    /** 包含任意附属角色：作品须至少包含一位带附属标记的角色（与 [excludePets] 互斥） */
    val requireAnyPet: Boolean = false,
    val tags: Set<String> = emptySet(),
    /** 多标签时：true = 全含（AND），false = 任一（OR） */
    val matchAllTags: Boolean = false,
    /** 排除标签：稿件只要命中其中任意一个标签就不展示 */
    val excludedTags: Set<String> = emptySet(),
    /** 待整理：勾中的缺口任意一项命中即保留 */
    val gaps: Set<Gap> = emptySet(),
    val query: String = "",
    val priceMin: Long? = null,
    val priceMax: Long? = null,
    val dateFrom: String? = null,
    val dateTo: String? = null,
    /** 只看星标 */
    val starredOnly: Boolean = false,
    val kind: KindFilter = KindFilter.Artwork,
    /** 是否由用户在筛选面板中显式指定了类型（用于区分「默认跟随顶栏视角」与「主动切回仅看稿件」）。 */
    val explicitKind: Boolean = false,
    /** 高级条件组：组内满足全部(AND)，多组之间满足任一(OR) */
    val ruleGroups: List<FilterRuleGroup> = emptyList(),
    val sort: Sort = Sort(),
) {
    val activeRuleGroups: List<FilterRuleGroup> get() = ruleGroups.filter { it.rules.isNotEmpty() }

    /** 用户在筛选/搜索中显式指定了作品类型（包括在「展厅」视角下显式切回「仅稿件」）。 */
    val hasExplicitKind: Boolean get() = explicitKind || kind != KindFilter.Artwork

    val condCount: Int
        get() = listOf(
            worldId != null,
            artistId != null,
            folderId != null,
            excludedFolderIds.isNotEmpty(),
            roleIds.isNotEmpty(),
            excludedRoleIds.isNotEmpty(),
            excludePets,
            requireAnyPet,
            tags.isNotEmpty(),
            excludedTags.isNotEmpty(),
            gaps.isNotEmpty(),
            query.isNotBlank(),
            priceMin != null || priceMax != null,
            dateFrom != null || dateTo != null,
            starredOnly,
            hasExplicitKind,
        ).count { it } + activeRuleGroups.size

    val isEmpty: Boolean get() = condCount == 0

    fun withSort(s: Sort): Filter = copy(sort = s)

    /** null 跟随图库，明确选「稿件」时仍保留用户意图。 */
    fun chooseKind(value: KindFilter?): Filter = copy(kind = value ?: KindFilter.Artwork, explicitKind = value != null)

    fun apply(
        arts: List<Art>,
        names: VaultNames,
        tax: Taxonomy,
        tagBook: TagBook? = null,
        gapScope: ArtKind = gapKind(),
        extraSearchText: ((Art) -> String)? = null,
    ): List<Art> {
        var out = when (kind) {
            KindFilter.Artwork -> arts.filter { it.kind == ArtKind.Artwork }
            KindFilter.Showcase -> arts.filter { it.kind == ArtKind.Artwork || it.starred }
            KindFilter.NonArt -> arts.filter { it.kind == ArtKind.NonArt }
            KindFilter.All -> arts
        }

        if (starredOnly) out = out.filter { it.starred }
        worldId?.let { w -> out = out.filter { it.worldId == w } }
        artistId?.let { aid ->
            out = if (aid == SELF_MADE_ARTIST) out.filter { it.selfMade }
            else out.filter { aid in it.allArtistIds }
        }
        folderId?.let { f ->
            out = if (f == UNSORTED_FOLDER) out.filter { it.folderId == null }
            else out.filter { it.folderId == f }
        }

        if (excludedFolderIds.isNotEmpty()) {
            out = out.filter { a ->
                val key = a.folderId ?: UNSORTED_FOLDER
                key !in excludedFolderIds
            }
        }

        val petIds = if (roleMode == RoleMode.Only || excludePets || requireAnyPet) {
            tax.roles.filter { it.pet }.mapTo(HashSet()) { it.id }
        } else {
            emptySet()
        }
        val selectedPets = if (petIds.isEmpty()) emptySet() else roleIds.intersect(petIds)

        if (roleIds.isNotEmpty()) {
            val selectedMain = roleIds - petIds
            out = when (roleMode) {
                // 同框：这几个角色必须同时出现在这个槽里（双人图 / 群像）
                RoleMode.And -> out.filter { a -> a.roleIds.toSet().containsAll(roleIds) }
                RoleMode.Or -> out.filter { a -> a.roleIds.any { it in roleIds } }
                // 仅所选：若选了主角色，则主角色集合必须恰好等于所选主角色（附属不占人数，且点名的附属须出现）；
                // 若只选了附属角色，则不限制主角色（同「同框」效果）
                RoleMode.Only -> if (selectedMain.isNotEmpty()) {
                    out.filter { a ->
                        val rs = a.roleIds.toSet()
                        (rs - petIds) == selectedMain && rs.containsAll(selectedPets)
                    }
                } else {
                    out.filter { a -> a.roleIds.toSet().containsAll(selectedPets) }
                }
            }
        }

        if (excludedRoleIds.isNotEmpty()) {
            out = out.filter { a -> a.roleIds.none { it in excludedRoleIds } }
        }

        if (excludePets && petIds.isNotEmpty()) {
            out = out.filter { a -> a.roleIds.none { it in petIds && it !in selectedPets } }
        }

        if (requireAnyPet) {
            out = out.filter { a -> a.roleIds.any { it in petIds } }
        }

        if (tags.isNotEmpty()) {
            out = out.filter { a ->
                val actual = names.tagsOf(a.tagIds)
                if (matchAllTags) actual.containsAll(tags) else actual.any { it in tags }
            }
        }

        if (excludedTags.isNotEmpty()) {
            out = out.filter { a -> names.tagsOf(a.tagIds).none { it in excludedTags } }
        }

        out = out.matchingGaps(gaps, gapScope)

        val activeGroups = activeRuleGroups
        if (activeGroups.isNotEmpty()) {
            val rCtx = FilterRuleEngine.EvalContext(tax, names, tagBook, activeGroups)
            out = out.filter { a -> FilterRuleEngine.matchesGroups(a, activeGroups, rCtx) }
        }

        if (query.isNotBlank()) {
            // 空格拆分为多关键词（AND 交叉命中，如「角色名 画师名」；若提供视觉索引则同时匹配 OCR 文字）
            val tokens = query.trim().lowercase().split(QUERY_SPLIT).filter { it.isNotEmpty() }
            val t0 = System.nanoTime()
            out = out.filter { a ->
                val base = names.searchText(a, tax)
                val extra = extraSearchText?.invoke(a)
                val hay = if (extra.isNullOrBlank()) base else "$base ${extra.lowercase()}"
                tokens.all { hay.contains(it) }
            }
            VaultLog.d(
                "GaoCangPerf",
                "search '${query.trim()}' hit=${out.size} ${(System.nanoTime() - t0) / 1_000_000.0}ms",
            )
        }

        if (priceMin != null || priceMax != null) {
            out = out.filter { a ->
                val p = a.priceTotal ?: return@filter false
                (priceMin == null || p >= priceMin) && (priceMax == null || p <= priceMax)
            }
        }

        if (dateFrom != null || dateTo != null) {
            // 不能拿字符串比大小：`"2026-11-15 14:30" <= "2026-11-15"` 是 false，
            // 会把「截止 11-15」那天带时刻的稿子漏掉。上限统一按当天 23:59:59 算。
            val from = Dates.startOfDay(dateFrom)
            val to = Dates.endOfDay(dateTo)
            out = out.filter { a ->
                val d = Dates.parse(a.receivedAt) ?: return@filter false
                (from == null || !d.isBefore(from)) && (to == null || !d.isAfter(to))
            }
        }

        // 缺该字段的条目一律沉底，升序降序都不影响这条规则
        // 时间用解析后的 epoch 排，不直接比字符串（日期串和日期+时刻串混在一起时字典序会错）
        return when (sort.key) {
            SortKey.Received -> {
                // 判空也走 sortKey：它和 sortedBy 必须用同一把尺子，
                // 否则一边"解析得出"一边"排不上"，条目会既不在 missing 也不进有序段
                val (missing, has) = out.partition { Dates.sortKey(it.receivedAt) == Long.MIN_VALUE }
                val s = has.sortedBy { Dates.sortKey(it.receivedAt) }
                (if (sort.dir == SortDir.Desc) s.reversed() else s) + missing
            }
            SortKey.Updated -> {
                val (missing, has) = out.partition {
                    Dates.sortKey(it.updatedAt ?: it.receivedAt) == Long.MIN_VALUE
                }
                val s = has.sortedBy { Dates.sortKey(it.updatedAt ?: it.receivedAt) }
                (if (sort.dir == SortDir.Desc) s.reversed() else s) + missing
            }
            SortKey.Price -> {
                val (missing, has) = out.partition { it.priceTotal == null }
                val s = has.sortedBy { it.priceTotal!! }
                (if (sort.dir == SortDir.Desc) s.reversed() else s) + missing
            }
        }
    }
}

/** 从现有数据里聚合出可选标签（名字 + 次数，只列被用到的），按出现次数排序 */
fun tagPool(arts: List<Art>, book: TagBook): List<Pair<String, Int>> =
    arts.asSequence()
        .flatMap { a -> a.tagIds.asSequence().mapNotNull { book.byId(it)?.name } }
        .groupingBy { it }
        .eachCount()
        .entries
        .sortedByDescending { it.value }
        .map { it.key to it.value }

/** 画师候选（名字 + 件数，只列被用到的），顺序和统计页的「画师」板块一致 */
fun artistPool(arts: List<Art>, book: ArtistBook): List<Pair<String, Int>> =
    arts.asSequence()
        .flatMap { it.allArtistIds.asSequence() }
        .mapNotNull { book.byId(it)?.name }
        .groupingBy { it }
        .eachCount()
        .entries
        .sortedByDescending { it.value }
        .map { it.key to it.value }
