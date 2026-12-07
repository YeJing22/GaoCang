package com.yejing.artvault

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * 统一的金额展示格式化（严守 AGENTS.md：`0` 是有效价格，`null` 才是未填；开启隐藏金额时统一打码为 `¥****`）。
 */
fun formatDisplayMoney(
    priceTotal: Long?,
    hidePrices: Boolean,
    zeroLabel: String = "无偿",
    nullLabel: String = "未填",
): String = when {
    priceTotal == null -> nullLabel
    hidePrices -> "¥****"
    priceTotal == 0L -> zeroLabel
    else -> "¥$priceTotal"
}

/**
 * 外部约稿平台订单（米画师企划/橱窗/稿件柜、CSV 账单等）的标准化结构。
 */
data class ExternalOrder(
    val orderId: String,
    val title: String,
    val artistName: String,
    val artistHomepage: String? = null,
    val priceTotal: Long? = null,
    /** 标准化后的时间字符串 `yyyy-MM-dd[ HH:mm:ss]` */
    val date: String? = null,
    val platform: String = "米画师",
    val category: String = "",
    /** 节点名称（如 成图、终稿；已自动优先剔除草稿/线稿等过程节点噪声） */
    val phaseName: String = "",
    /** 米画师稿件原图精确字节数集合（仅保留有效/成品节点，用于与库内 blobs 字节级精确命中） */
    val fileSizes: Set<Long> = emptySet(),
    val fileName: String = "",
    /** 该笔合作下有效成品稿件张数（同橱窗一单含多图时 >1） */
    val finalFileCount: Int = 1,
    /** 已自动过滤的草稿/线稿/铺色等过程节点数 */
    val filteredDraftCount: Int = 0,
    /** 是否整单仅包含过程节点（尚未抓到成图） */
    val draftOnly: Boolean = false,
)

enum class OrderCandidateScope(val label: String) {
    Days7("前后 7 天"),
    Days30("前后 30 天"),
    SameArtistUnpriced("同画师 / 未记价"),
    All("全库搜索"),
}

data class OrderArtCandidate(
    val art: Art,
    /** 收稿日期相对订单日期的天数差（0=同日，>0=晚收稿，<0=早于订单日期） */
    val dayDelta: Long?,
    val sameArtist: Boolean,
    /** 库内该稿件任一版本原图字节数与米画师稿件 size 完全一致 */
    val exactSizeMatch: Boolean = false,
    val score: Int,
)

object OrderMatchCore {

    private val FINAL_PHASE_KEYWORDS = listOf(
        "成图", "终稿", "完稿", "最终", "成品", "成稿", "交付", "高清", "原图", "立绘完成", "定稿", "正稿",
    )
    private val DRAFT_PHASE_KEYWORDS = listOf(
        "草稿", "构图", "线稿", "铺色", "底色", "色草", "版型", "细化", "试色", "黑白",
        "草图", "火柴人", "分镜", "节点1", "节点2", "一审", "二审", "初稿", "半成",
        "白模", "灰模", "素模", "建模", "绑定", "拆分", "线色", "平涂", "勾线", "清线",
        "精草", "色稿", "草模", "预览", "小样", "水印", "打型", "人体", "线描",
        "阶段1", "阶段2", "进度", "测试", "审稿", "修改",
    )

    /** 判断米画师节点名是否属于前期过程噪声（草稿/线稿/铺色等）；明确含「成图/终稿」字样时不算过程噪声 */
    fun isDraftPhase(phaseName: String?): Boolean {
        val p = phaseName?.trim()?.lowercase().orEmpty()
        if (p.isEmpty()) return false
        if (FINAL_PHASE_KEYWORDS.any { p.contains(it) }) return false
        return DRAFT_PHASE_KEYWORDS.any { p.contains(it) }
    }

    fun isFinalPhase(phaseName: String?): Boolean {
        val p = phaseName?.trim()?.lowercase().orEmpty()
        if (p.isEmpty()) return false
        return FINAL_PHASE_KEYWORDS.any { p.contains(it) }
    }

    /**
     * 跨批次合并订单（例如先粘贴「我的订单 / 合作视图」的含价记录，再粘贴「我的稿件」的含原图字节数记录）：
     * 自动按单号、同画师+相近日期（±10天内）把价格与最后节点成图字节数融合为完整订单。
     */
    fun mergeOrders(existing: List<ExternalOrder>, incoming: List<ExternalOrder>): List<ExternalOrder> {
        if (existing.isEmpty()) return deduplicateAndSort(incoming)
        if (incoming.isEmpty()) return deduplicateAndSort(existing)
        return deduplicateAndSort(existing + incoming)
    }

    /** 将标准化订单列表编码为 JSON（用于本地跨重启持久化缓存，完整保留价格、节点与原图字节数） */
    fun encodeExternalOrders(list: List<ExternalOrder>): String {
        val arr = JSONArray()
        for (o in list) {
            val obj = JSONObject()
            obj.put("orderId", o.orderId)
            obj.put("title", o.title)
            obj.put("artistName", o.artistName)
            if (!o.artistHomepage.isNullOrBlank()) obj.put("artistHomepage", o.artistHomepage)
            if (o.priceTotal != null) obj.put("price_yuan", o.priceTotal)
            if (!o.date.isNullOrBlank()) obj.put("date", o.date)
            obj.put("platform", o.platform)
            if (o.category.isNotBlank()) obj.put("category", o.category)
            if (o.phaseName.isNotBlank()) obj.put("phaseName", o.phaseName)
            if (o.fileName.isNotBlank()) obj.put("fileName", o.fileName)
            if (o.fileSizes.isNotEmpty()) {
                val szArr = JSONArray()
                o.fileSizes.forEach { szArr.put(it) }
                obj.put("fileSizes", szArr)
            }
            obj.put("finalFileCount", o.finalFileCount)
            obj.put("filteredDraftCount", o.filteredDraftCount)
            obj.put("draftOnly", o.draftOnly)
            arr.put(obj)
        }
        return arr.toString(2)
    }

    /**
     * 宽容解析剪贴板或文件中的订单记录：
     * 1. JSON 数组或带 `orders` / `data` / `projects` / `items` / `list` / `records` 的 JSON 对象（兼容米画师提取插件与原始接口响应）；
     * 2. CSV / TSV 表格文本（首行含表头关键词如 标题/画师/金额/日期）；
     * 3. 多行纯文本兜底提取（含 `¥` 金额与日期行）。
     */
    fun parseExternalOrders(rawText: String): List<ExternalOrder> {
        val trimmed = rawText.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) return emptyList()

        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            val fromJson = runCatching { parseJsonOrders(trimmed) }.getOrNull()
            if (!fromJson.isNullOrEmpty()) return deduplicateAndSort(fromJson)
        }

        val fromCsv = parseDelimitedOrders(trimmed)
        if (fromCsv.isNotEmpty()) return deduplicateAndSort(fromCsv)

        return deduplicateAndSort(parseLooseTextOrders(trimmed))
    }

    /**
     * 按相近日期与画师/未记价特征为单笔订单对库内普通稿件打分排序。
     */
    fun rankCandidatesForOrder(
        order: ExternalOrder,
        arts: List<Art>,
        artists: ArtistBook,
        names: VaultNames,
        tax: Taxonomy,
        scope: OrderCandidateScope,
        searchQuery: String = "",
        blobSizesOf: (Art) -> Set<Long> = { emptySet() },
    ): List<OrderArtCandidate> {
        val orderDate: LocalDate? = Dates.parse(order.date)?.toLocalDate()
        val matchedArtistEntity = if (order.artistName.isNotBlank()) artists.byName(order.artistName) else null
        val q = searchQuery.trim().lowercase()
        val orderTitleNorm = order.title.trim().lowercase()

        return arts.asSequence()
            .filter { it.kind == ArtKind.Artwork }
            .filter { q.isEmpty() || names.searchText(it, tax).contains(q) }
            .mapNotNull { art ->
                val artDate = Dates.parse(art.receivedAt)?.toLocalDate()
                val delta = if (orderDate != null && artDate != null) {
                    ChronoUnit.DAYS.between(orderDate, artDate)
                } else null
                val sameArtist = when {
                    matchedArtistEntity != null && matchedArtistEntity.id in art.allArtistIds -> true
                    order.artistName.isNotBlank() && art.allArtistIds.any {
                        names.artist(it).equals(order.artistName.trim(), ignoreCase = true)
                    } -> true
                    else -> false
                }
                val exactSizeMatch = order.fileSizes.isNotEmpty() &&
                    blobSizesOf(art).any { it > 0L && it in order.fileSizes }

                val inScope = exactSizeMatch || when (scope) {
                    OrderCandidateScope.Days7 -> delta != null && abs(delta) <= 7L
                    OrderCandidateScope.Days30 -> delta != null && abs(delta) <= 30L
                    OrderCandidateScope.SameArtistUnpriced -> sameArtist || art.priceTotal == null
                    OrderCandidateScope.All -> true
                }
                if (!inScope) return@mapNotNull null

                var score = 0
                if (exactSizeMatch) score += 600
                if (sameArtist) score += 200
                if (art.priceTotal == null) score += 60
                else if (order.priceTotal != null && art.priceTotal == order.priceTotal) score += 45

                if (delta != null) {
                    val absDays = min(abs(delta), 90L).toInt()
                    score += (95 - absDays * 3).coerceAtLeast(0)
                }
                val artTitle = art.title.trim().lowercase()
                if (orderTitleNorm.length >= 2 && artTitle.length >= 2 &&
                    (artTitle.contains(orderTitleNorm) || orderTitleNorm.contains(artTitle))
                ) {
                    score += 55
                }

                OrderArtCandidate(
                    art = art,
                    dayDelta = delta,
                    sameArtist = sameArtist,
                    exactSizeMatch = exactSizeMatch,
                    score = score,
                )
            }
            .sortedWith(
                compareByDescending<OrderArtCandidate> { it.score }
                    .thenBy { it.dayDelta?.let(::abs) ?: Long.MAX_VALUE }
                    .thenByDescending { Dates.sortKey(it.art.receivedAt) }
            )
            .toList()
    }

    fun formatDayDelta(dayDelta: Long?): String = when {
        dayDelta == null -> "无日期"
        dayDelta == 0L -> "同日"
        dayDelta > 0L -> "晚 ${dayDelta} 天"
        else -> "早 ${abs(dayDelta)} 天"
    }

    // ── 内部解析细节 ──

    private fun parseJsonOrders(raw: String): List<ExternalOrder> {
        val out = ArrayList<ExternalOrder>()
        fun collectFrom(node: Any?) {
            when (node) {
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        val el = node.opt(i)
                        if (el is JSONObject) {
                            parseSingleJsonOrder(el)?.let(out::add) ?: collectFrom(el)
                        } else {
                            collectFrom(el)
                        }
                    }
                }
                is JSONObject -> {
                    val containerKeys = listOf(
                        "manuscript", "manuscripts", "orders", "data", "projects", "stalls",
                        "items", "list", "records", "results", "cabinets",
                    )
                    val isContainerOnly = containerKeys.any { node.has(it) }
                    if (!isContainerOnly) {
                        val direct = parseSingleJsonOrder(node)
                        if (direct != null) {
                            out.add(direct)
                            return
                        }
                    }
                    var descended = false
                    for (k in containerKeys) {
                        if (node.has(k)) {
                            descended = true
                            collectFrom(node.opt(k))
                        }
                    }
                    if (!descended) {
                        parseSingleJsonOrder(node)?.let(out::add)
                    }
                }
            }
        }
        val root: Any = if (raw.startsWith("[")) JSONArray(raw) else JSONObject(raw)
        collectFrom(root)
        return out
    }

    private fun parseSingleJsonOrder(o: JSONObject): ExternalOrder? {
        val entityObj = o.optJSONObject("entity")
        val isManuscript = entityObj != null || o.has("phase_name") || o.has("work_relationship_id") || o.has("manuscript_type")

        val title = if (isManuscript) {
            firstNonBlank(o, "title", "project_name", "stall_name")
                ?: entityObj?.let { firstNonBlank(it, "name", "title") }
                ?: o.optJSONObject("project")?.let { firstNonBlank(it, "name", "title") }
                ?: o.optJSONObject("stall")?.let { firstNonBlank(it, "name", "title") }
                ?: firstNonBlank(o, "name")
                ?: ""
        } else {
            firstNonBlank(o, "title", "name", "project_name", "stall_name", "goods_name", "work_title", "subject")
                ?: entityObj?.let { firstNonBlank(it, "name", "title") }
                ?: o.optJSONObject("project")?.let { firstNonBlank(it, "name", "title") }
                ?: o.optJSONObject("stall")?.let { firstNonBlank(it, "name", "title") }
                ?: ""
        }

        val artistObj = o.optJSONObject("artist")
            ?: o.optJSONObject("painter")
            ?: o.optJSONObject("author")
            ?: o.optJSONObject("creator")
            ?: o.optJSONObject("seller")
            ?: o.optJSONObject("target_user")

        val artistName = firstNonBlank(o, "artistName", "artist_name", "painter_name", "author_name", "seller_name", "nickname")
            ?: artistObj?.let { firstNonBlank(it, "name", "nickname", "username") }
            ?: ""

        val rawHome = firstNonBlank(o, "artistHomepage", "artist_homepage", "homepage", "artist_url", "painter_url")
            ?: artistObj?.let { firstNonBlank(it, "homepage", "url", "profile_url") }
            ?: run {
                val uid = firstNonBlank(o, "artist_uid", "painter_id", "artist_id")
                    ?: artistObj?.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" }
                uid?.takeIf { it.all(Char::isDigit) || it.length >= 4 }?.let { "https://www.mihuashi.com/users/$it" }
            }
        val artistHome = rawHome?.let(ArtistLink::normalize)

        val price = extractPriceYuan(o)
        val rawDate = firstNonBlank(
            o,
            "date", "deliveredAt", "delivered_at", "finished_at", "completed_at",
            "received_at", "paid_at", "confirm_at", "created_at", "createdAt", "updated_at",
        )
        val normDate = normalizeExternalDate(rawDate)

        // 至少要有画师、金额、标题中的两项（或明确的订单字段）才视为订单对象，防止把无关嵌套字典误判为订单
        val signalCount = listOf(title.isNotBlank(), artistName.isNotBlank(), price != null, normDate != null).count { it }
        if (signalCount < 2) return null

        val workRelId = firstNonBlank(o, "work_relationship_id", "workRelationshipId")
        val rawId = firstNonBlank(o, "orderId", "order_id", "order_no", "sn", "serial_no")
            ?: workRelId?.let { "mhs_rel_$it" }
            ?: entityObj?.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" }?.let { "mhs_ent_$it" }
            ?: firstNonBlank(o, "id", "uuid")
            ?: "${artistName}_${price ?: "na"}_${normDate ?: "nodate"}_${title.take(16)}"

        val platform = firstNonBlank(o, "platform", "source") ?: "米画师"
        val category = firstNonBlank(o, "category", "type_label", "order_type")
            ?: entityObj?.let { firstNonBlank(it, "entity_type") }
            ?: ""
        val phaseName = firstNonBlank(o, "phaseName", "phase_name") ?: ""
        val fileName = firstNonBlank(o, "fileName", "file_name")
            ?: if (isManuscript) firstNonBlank(o, "name").orEmpty() else ""

        val sizes = LinkedHashSet<Long>()
        val singleSize = o.optLong("size", -1L).takeIf { it > 0L }
            ?: o.optLong("file_size", -1L).takeIf { it > 0L }
        if (singleSize != null) sizes.add(singleSize)
        o.optJSONArray("fileSizes")?.let { arr ->
            for (i in 0 until arr.length()) {
                val v = arr.optLong(i, -1L)
                if (v > 0L) sizes.add(v)
            }
        }
        o.optJSONArray("file_sizes")?.let { arr ->
            for (i in 0 until arr.length()) {
                val v = arr.optLong(i, -1L)
                if (v > 0L) sizes.add(v)
            }
        }

        val isDraft = isDraftPhase(phaseName)
        return ExternalOrder(
            orderId = rawId,
            title = title,
            artistName = artistName,
            artistHomepage = artistHome,
            priceTotal = price,
            date = normDate,
            platform = platform,
            category = category,
            phaseName = phaseName,
            fileSizes = sizes,
            fileName = fileName,
            finalFileCount = o.optInt("finalFileCount", if (isDraft) 0 else 1).coerceAtLeast(0),
            filteredDraftCount = o.optInt("filteredDraftCount", if (isDraft) 1 else 0).coerceAtLeast(0),
            draftOnly = o.optBoolean("draftOnly", isDraft),
        )
    }

    private fun extractPriceYuan(o: JSONObject): Long? {
        // 1. 明确以「元」为单位的键
        for (k in listOf("priceTotal", "price_total", "price_yuan", "amount_yuan", "total_yuan")) {
            parseMoneyToken(o.opt(k), divideCents = false)?.let { return it }
        }
        // 2. 明确以「分」为单位的键
        for (k in listOf("price_cents", "amount_cents", "total_cents", "pay_fee_fen", "total_fen")) {
            parseMoneyToken(o.opt(k), divideCents = true)?.let { return it }
        }
        // 3. 通用价格键（元）
        for (k in listOf("price", "total_price", "pay_amount", "amount", "fee", "money", "budget")) {
            parseMoneyToken(o.opt(k), divideCents = false)?.let { return it }
        }
        return null
    }

    internal fun parseMoneyToken(raw: Any?, divideCents: Boolean): Long? {
        if (raw == null || raw == JSONObject.NULL) return null
        val s = raw.toString().trim()
        if (s.isEmpty() || s.equals("null", ignoreCase = true)) return null
        val cleaned = s
            .replace("¥", "")
            .replace("￥", "")
            .replace("元", "")
            .replace("RMB", "", ignoreCase = true)
            .replace(",", "")
            .trim()
        val num = Regex("""-?\d+(?:\.\d+)?""").find(cleaned)?.value?.toDoubleOrNull() ?: return null
        if (num < 0) return null
        return if (divideCents) (num / 100.0).roundToLong() else num.roundToLong()
    }

    internal fun normalizeExternalDate(raw: String?): String? {
        val s = raw?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) } ?: return null
        Dates.parse(s)?.let { dt ->
            return if (s.length <= 10) dt.toLocalDate().toString()
            else "%04d-%02d-%02d %02d:%02d:%02d".format(dt.year, dt.monthValue, dt.dayOfMonth, dt.hour, dt.minute, dt.second)
        }
        // 纯数字时间戳（秒或毫秒）
        if (s.all(Char::isDigit) && s.length in 10..13) {
            val epochMs = if (s.length == 10) s.toLong() * 1000L else s.toLong()
            runCatching {
                val dt = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).toLocalDateTime()
                return "%04d-%02d-%02d %02d:%02d:%02d".format(dt.year, dt.monthValue, dt.dayOfMonth, dt.hour, dt.minute, dt.second)
            }
        }
        // ISO-8601 带时区（如米画师 API 常见的 2026-08-15T14:22:10.000+08:00）
        runCatching {
            val dt = OffsetDateTime.parse(s).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime()
            return "%04d-%02d-%02d %02d:%02d:%02d".format(dt.year, dt.monthValue, dt.dayOfMonth, dt.hour, dt.minute, dt.second)
        }
        // 中文或斜杠日期（如 2026年8月5日 / 2026/08/05 14:20）
        val m = Regex("""(20\d{2})[年/.\-](\d{1,2})[月/.\-](\d{1,2})[日]?(?:\s+(\d{1,2}):(\d{1,2})(?::(\d{1,2}))?)?""").find(s)
        if (m != null) {
            val y = m.groupValues[1].toInt()
            val mo = m.groupValues[2].toInt().coerceIn(1, 12)
            val d = m.groupValues[3].toInt().coerceIn(1, 31)
            val hh = m.groupValues[4].toIntOrNull()
            val mm = m.groupValues[5].toIntOrNull()
            val ss = m.groupValues[6].toIntOrNull() ?: 0
            return if (hh != null && mm != null) {
                "%04d-%02d-%02d %02d:%02d:%02d".format(y, mo, d, hh.coerceIn(0, 23), mm.coerceIn(0, 59), ss.coerceIn(0, 59))
            } else {
                "%04d-%02d-%02d".format(y, mo, d)
            }
        }
        return null
    }

    private fun parseDelimitedOrders(text: String): List<ExternalOrder> {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size < 2) return emptyList()
        val sep = if (lines.first().count { it == '\t' } >= 2) '\t' else if (lines.first().count { it == ',' } >= 2) ',' else return emptyList()
        val headers = splitCsvRow(lines.first(), sep).map { it.trim().lowercase() }

        fun colOf(vararg keys: String): Int = headers.indexOfFirst { h -> keys.any { h.contains(it) } }
        val cId = colOf("单号", "订单", "order", "id", "编号")
        val cTitle = colOf("标题", "企划", "橱窗", "名称", "title", "name", "项目")
        val cArtist = colOf("画师", "作者", "昵称", "artist", "painter", "承接")
        val cPrice = colOf("金额", "价格", "总价", "稿酬", "花费", "price", "amount")
        val cDate = colOf("日期", "时间", "交稿", "完稿", "收稿", "date", "time")
        val cHome = colOf("主页", "链接", "url", "home", "link")
        val cPlat = colOf("平台", "渠道", "platform")

        if (listOf(cTitle, cArtist, cPrice, cDate).count { it >= 0 } < 2) return emptyList()

        val out = ArrayList<ExternalOrder>()
        for (i in 1 until lines.size) {
            val cols = splitCsvRow(lines[i], sep)
            fun at(idx: Int): String = if (idx in cols.indices) cols[idx].trim() else ""
            val title = at(cTitle)
            val artist = at(cArtist)
            val price = parseMoneyToken(at(cPrice), divideCents = false)
            val date = normalizeExternalDate(at(cDate))
            if (title.isBlank() && artist.isBlank() && price == null) continue
            val id = at(cId).ifBlank { "row_${i}_${artist}_${price ?: "na"}_${date ?: ""}" }
            out += ExternalOrder(
                orderId = id,
                title = title,
                artistName = artist,
                artistHomepage = ArtistLink.normalize(at(cHome)),
                priceTotal = price,
                date = date,
                platform = at(cPlat).ifBlank { "米画师" },
            )
        }
        return out
    }

    private fun splitCsvRow(line: String, sep: Char): List<String> {
        val res = ArrayList<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == sep && !inQuotes -> {
                    res.add(sb.toString())
                    sb.setLength(0)
                }
                else -> sb.append(c)
            }
            i++
        }
        res.add(sb.toString())
        return res
    }

    private fun parseLooseTextOrders(text: String): List<ExternalOrder> {
        val priceRe = Regex("""[¥￥]\s*(\d+(?:\.\d+)?)""")
        val out = ArrayList<ExternalOrder>()
        val blocks = text.split(Regex("""\n\s*\n+""")).map { it.trim() }.filter { it.isNotEmpty() }
        blocks.forEachIndexed { idx, blk ->
            val pMatch = priceRe.find(blk)
            val dNorm = normalizeExternalDate(blk)
            if (pMatch != null || dNorm != null) {
                val lines = blk.lines().map { it.trim() }.filter { it.isNotEmpty() }
                val firstLine = lines.firstOrNull().orEmpty()
                val price = pMatch?.groupValues?.get(1)?.toDoubleOrNull()?.roundToLong()
                out += ExternalOrder(
                    orderId = "txt_${idx}_${price ?: "na"}_${dNorm ?: ""}_${firstLine.take(12)}",
                    title = firstLine.take(40),
                    artistName = "",
                    priceTotal = price,
                    date = dNorm,
                )
            }
        }
        return out
    }

    private fun firstNonBlank(o: JSONObject, vararg keys: String): String? {
        for (k in keys) {
            val v = o.strOrNull(k)
            if (v != null) return v
        }
        return null
    }

    /**
     * 规范化节点名称以便归并同一节点的多个成图文件（忽略大小写与空白）。
     */
    private fun normPhaseKey(phase: String): String = phase.trim().lowercase().replace(Regex("""\s+"""), "")

    /**
     * 1. 消除「我的订单 (`mhs_<relId>`)」与「合作视图 (`mhs_ent_<entId>`)」之间的同单重复：
     *    若两笔有价订单同画师、同金额、且日期相差 ≤ 1 天，统一归并到带真实标题的那一笔 `orderId`。
     * 2. 自动将「无金额子稿件 (`mhs_ms_*`)」归并回同一画师、相近日期（±10天内，优先交稿日≥完稿/下单日）的有价父订单。
     * 3. 仍无父订单归属的散装无价稿件（例如企划内尚未抓到价格的多张成图/草稿），按「同画师 + 连续 ±3 天内」自动聚类为同一笔合作，
     *    避免一次交 8 张成图在左侧拆成 8 条「未填」条目，随后统一执行「只认定最后一个节点」去噪。
     */
    private fun normalizeAndFoldOrders(list: List<ExternalOrder>): List<ExternalOrder> {
        // 第 1 步：归并「同画师 + 同金额 + 相近日期(±1天)」的重复有价父订单（如 mhs_ent_xxx 与 mhs_xxx）
        val pricedParents = list.filter { it.priceTotal != null && it.artistName.isNotBlank() }
        val canonicalIdMap = HashMap<String, String>()
        val keptParents = ArrayList<ExternalOrder>()

        // 优先让带真实非空标题的条目作为主 orderId
        val sortedParents = pricedParents.sortedWith(
            compareByDescending<ExternalOrder> { it.title.isNotBlank() && !looksLikeImageFileName(it.title) }
                .thenByDescending { Dates.sortKey(it.date) }
        )
        for (p in sortedParents) {
            val pArtist = p.artistName.trim().lowercase()
            val pDate = Dates.parse(p.date)?.toLocalDate()
            val dupOf = keptParents.firstOrNull { existing ->
                existing.artistName.trim().lowercase() == pArtist &&
                    existing.priceTotal == p.priceTotal &&
                    run {
                        val eDate = Dates.parse(existing.date)?.toLocalDate()
                        eDate != null && pDate != null && abs(ChronoUnit.DAYS.between(eDate, pDate)) <= 1L
                    }
            }
            if (dupOf != null) {
                canonicalIdMap[p.orderId] = dupOf.orderId
            } else {
                keptParents.add(p)
            }
        }

        val step1 = list.map { item ->
            val mapped = canonicalIdMap[item.orderId]
            if (mapped != null) item.copy(orderId = mapped) else item
        }

        // 第 2 步：将无金额子稿件 (mhs_ms_* 或带 phaseName) 归并到同画师相近日期的有价父订单
        val parentsByArtist = keptParents.groupBy { it.artistName.trim().lowercase() }
        val step2 = step1.map { item ->
            val isOrphanChild = item.priceTotal == null &&
                item.artistName.isNotBlank() &&
                (item.orderId.startsWith("mhs_ms_") || item.phaseName.isNotBlank())
            if (!isOrphanChild) return@map item

            val candidates = parentsByArtist[item.artistName.trim().lowercase()] ?: return@map item
            val itemDate = Dates.parse(item.date)?.toLocalDate()
            val bestParent = candidates
                .mapNotNull { parent ->
                    val pDate = Dates.parse(parent.date)?.toLocalDate()
                    if (itemDate == null || pDate == null) return@mapNotNull null
                    val signedDays = ChronoUnit.DAYS.between(pDate, itemDate)
                    val absDays = abs(signedDays)
                    // 完稿验收时间通常与最终成稿上传仅差几分钟~2天；若父单只带下单时间则放宽至 10 天
                    if (absDays <= 10L) {
                        val rank = absDays * 2L + if (signedDays < 0L) 1L else 0L
                        parent to rank
                    } else null
                }
                .minByOrNull { it.second }
                ?.first

            if (bestParent != null) {
                item.copy(
                    orderId = bestParent.orderId,
                    title = bestParent.title.ifBlank { item.title },
                    artistHomepage = item.artistHomepage ?: bestParent.artistHomepage,
                    priceTotal = bestParent.priceTotal,
                )
            } else {
                item
            }
        }

        // 第 3 步：把仍未归属的散装无价稿件（mhs_ms_*）按「同画师 + 3天内连续上传会话」聚合成一笔合作
        val orphanMs = step2.filter { it.priceTotal == null && it.orderId.startsWith("mhs_ms_") && it.artistName.isNotBlank() }
        if (orphanMs.size <= 1) return step2

        val clusterIdOf = HashMap<String, String>()
        orphanMs.groupBy { it.artistName.trim().lowercase() }.forEach { (artistKey, group) ->
            val sorted = group.sortedBy { Dates.sortKey(it.date) }
            var clusterAnchorDate: LocalDate? = null
            var clusterId = ""
            var clusterIdx = 0
            for (ms in sorted) {
                val d = Dates.parse(ms.date)?.toLocalDate()
                val sameCluster = clusterAnchorDate != null && d != null && abs(ChronoUnit.DAYS.between(clusterAnchorDate, d)) <= 3L
                if (!sameCluster) {
                    clusterIdx++
                    clusterId = "mhs_grp_${artistKey}_${d ?: clusterIdx}_$clusterIdx"
                }
                clusterAnchorDate = d ?: clusterAnchorDate
                clusterIdOf[ms.orderId] = clusterId
            }
        }

        return step2.map { item ->
            val cid = clusterIdOf[item.orderId]
            if (cid != null) item.copy(orderId = cid) else item
        }
    }

    private fun deduplicateAndSort(list: List<ExternalOrder>): List<ExternalOrder> {
        val folded = normalizeAndFoldOrders(list)
        val grouped = LinkedHashMap<String, MutableList<ExternalOrder>>()
        for (item in folded) {
            grouped.getOrPut(item.orderId) { ArrayList() }.add(item)
        }
        return grouped.values.map { items ->
            if (items.size == 1) return@map items[0]

            // ── 核心规则：同一橱窗/企划订单只认定「最后一个节点」（如上色/成图），前面所有阶段一律视为过程噪声剔除 ──
            val phasedItems = items.filter { it.phaseName.isNotBlank() }
            val nonDraftPhased = phasedItems.filter { !it.draftOnly && !isDraftPhase(it.phaseName) }

            val chosen: List<ExternalOrder>
            val isDraftOnlyOrder: Boolean

            when {
                nonDraftPhased.isNotEmpty() -> {
                    val explicitFinals = nonDraftPhased.filter { isFinalPhase(it.phaseName) }
                    val anchorPool = if (explicitFinals.isNotEmpty()) explicitFinals else nonDraftPhased
                    val lastAnchor = anchorPool.maxBy { Dates.sortKey(it.date) }
                    val lastPhaseKey = normPhaseKey(lastAnchor.phaseName)
                    chosen = nonDraftPhased.filter { normPhaseKey(it.phaseName) == lastPhaseKey }
                    isDraftOnlyOrder = false
                }
                phasedItems.isNotEmpty() -> {
                    val latestDraft = phasedItems.maxBy { Dates.sortKey(it.date) }
                    chosen = listOf(latestDraft)
                    // 若该订单本身有真实成交金额，说明是已成交的正式单（只是还没抓到最终节点），不标为纯草稿误删
                    isDraftOnlyOrder = items.none { it.priceTotal != null }
                }
                else -> {
                    // 纯订单汇总记录：优先取带金额那条的完稿验收时间，避免无金额副本的「下单时间」与「收稿时间」打架
                    val pricedWithDate = items.filter { it.priceTotal != null && !it.date.isNullOrBlank() }
                    val latestItem = (if (pricedWithDate.isNotEmpty()) pricedWithDate else items).maxBy { Dates.sortKey(it.date) }
                    chosen = listOf(latestItem)
                    isDraftOnlyOrder = items.all { it.draftOnly }
                }
            }

            val latest = chosen.maxBy { Dates.sortKey(it.date) }
            val allSizes = chosen.flatMapTo(LinkedHashSet()) { it.fileSizes }
            val mergedPhase = latest.phaseName.trim()
            val droppedCount = (phasedItems.size - chosen.count { it.phaseName.isNotBlank() }).coerceAtLeast(0)

            // 日期优先级：最终成稿上传时间 > 有价订单完稿验收时间 > 其余日期（彻底杜绝下单时间覆盖收稿时间）
            val bestDate = when {
                nonDraftPhased.isNotEmpty() && !latest.date.isNullOrBlank() -> latest.date
                else -> items.filter { it.priceTotal != null && !it.date.isNullOrBlank() }
                    .maxByOrNull { Dates.sortKey(it.date) }?.date
                    ?: latest.date
                    ?: items.firstNotNullOfOrNull { it.date }
            }

            val bestTitle = items.firstNotNullOfOrNull { it.title.takeIf { t -> t.isNotBlank() && !looksLikeImageFileName(t) } }
                ?: items.firstNotNullOfOrNull { it.title.takeIf(String::isNotBlank) }
                ?: ""

            ExternalOrder(
                orderId = latest.orderId,
                title = bestTitle,
                artistName = items.firstNotNullOfOrNull { it.artistName.takeIf(String::isNotBlank) }.orEmpty(),
                artistHomepage = items.firstNotNullOfOrNull { it.artistHomepage },
                priceTotal = items.firstNotNullOfOrNull { it.priceTotal },
                date = bestDate,
                platform = items.firstNotNullOfOrNull { it.platform.takeIf(String::isNotBlank) } ?: "米画师",
                category = items.firstNotNullOfOrNull { it.category.takeIf(String::isNotBlank) }.orEmpty(),
                phaseName = mergedPhase,
                fileSizes = allSizes,
                fileName = latest.fileName.ifBlank { items.firstNotNullOfOrNull { it.fileName.takeIf(String::isNotBlank) }.orEmpty() },
                finalFileCount = if (!isDraftOnlyOrder) chosen.sumOf { it.finalFileCount.coerceAtLeast(1) } else 0,
                filteredDraftCount = droppedCount,
                draftOnly = isDraftOnlyOrder,
            )
        }.sortedByDescending { Dates.sortKey(it.date) }
    }

    /**
     * 多图配对金额分配：
     * - 平摊模式（splitEvenly = true）：整数元均摊，余数顺次 +1 元给前几件，确保总和与原订单精确一致；
     * - 赠图模式（splitEvenly = false）：首张主图记全额，其余赠图记 0 元（0 为有效免费稿价格）。
     */
    fun computeMultiPairPrices(totalPrice: Long?, count: Int, splitEvenly: Boolean): List<Long?> {
        if (count <= 0) return emptyList()
        if (totalPrice == null) return List(count) { null }
        if (count == 1) return listOf(totalPrice)
        if (!splitEvenly) {
            return List(count) { idx -> if (idx == 0) totalPrice else 0L }
        }
        val base = totalPrice / count
        val rem = (totalPrice % count).toInt()
        return List(count) { idx -> if (idx < rem) base + 1L else base }
    }

    private fun looksLikeImageFileName(s: String): Boolean {
        val lower = s.trim().lowercase()
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
            lower.endsWith(".gif") || lower.endsWith(".webp") || lower.endsWith(".psd")
    }
}
