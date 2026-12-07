package com.yejing.artvault.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.yejing.artvault.ArtKind
import com.yejing.artvault.Dates
import com.yejing.artvault.ExternalOrder
import com.yejing.artvault.OrderArtCandidate
import com.yejing.artvault.OrderCandidateScope
import com.yejing.artvault.OrderMatchCore
import com.yejing.artvault.formatDisplayMoney
import java.io.File
import kotlin.math.abs

/**
 * 米画师约稿记录提取脚本（零外部网络请求，可在浏览器控制台直接运行，也可通过 `tools/mihuashi-bridge` 扩展自动采集）：
 * 自动扫描当前已加载页面的 DOM 卡片与内存性能数据，提取企划/橱窗/稿件柜条目的标题、画师名、画师主页、价格与日期并复制为 JSON。
 */
internal val MIHUASHI_CONSOLE_SCRIPT: String = """
(() => {
  const map = new Map();
  const normPrice = (s) => {
    if (!s) return null;
    const m = String(s).replace(/,/g, '').match(/[¥￥]\s*(\d+(?:\.\d+)?)/);
    return m ? Math.round(parseFloat(m[1])) : null;
  };
  const normDate = (s) => {
    if (!s) return null;
    const m = String(s).match(/(20\d{2})[年\/.\-](\d{1,2})[月\/.\-](\d{1,2})/);
    if (!m) return null;
    return `${'$'}{m[1]}-${'$'}{m[2].padStart(2,'0')}-${'$'}{m[3].padStart(2,'0')}`;
  };
  document.querySelectorAll('a[href*="/users/"]').forEach((uLink) => {
    const card = uLink.closest('li, tr, [class*="card"], [class*="item"], [class*="order"], [class*="row"], article, section');
    if (!card) return;
    const text = card.innerText || '';
    const price = normPrice(text);
    const date = normDate(text);
    if (price === null && !date) return;
    const artistName = (uLink.innerText || '').trim().split('\n')[0] || '';
    const artistHomepage = uLink.href.split('?')[0];
    const titleEl = card.querySelector('h1,h2,h3,h4,[class*="title"],[class*="name"],a[href*="/projects/"],a[href*="/stalls/"]');
    const title = (titleEl ? titleEl.innerText : text.split('\n')[0] || '').trim();
    const orderMatch = text.match(/(?:单号|编号|ID)[：:\s]*([A-Za-z0-9\-_]{5,})/i);
    const orderId = orderMatch ? orderMatch[1] : `${'$'}{artistName}_${'$'}{price ?? 'na'}_${'$'}{date ?? ''}_${'$'}{title.slice(0,16)}`;
    map.set(orderId, { orderId, title, artistName, artistHomepage, price_yuan: price, date, platform: '米画师' });
  });
  const arr = Array.from(map.values());
  const json = JSON.stringify(arr, null, 2);
  if (navigator.clipboard && navigator.clipboard.writeText) {
    navigator.clipboard.writeText(json).then(() => alert(`已提取 ${'$'}{arr.length} 条米画师约稿记录到剪贴板！请切回【稿仓】点击「从剪贴板粘贴订单」。`));
  } else {
    prompt('请复制以下 JSON 粘贴到稿仓：', json);
  }
  return arr;
})();
""".trimIndent()

private enum class OrderQueueTab { Pending, Deferred, All }

private enum class MultiPairPriceMode(val label: String) {
    SplitEven("平摊模式"),
    GiftOthers("赠图模式"),
}

/**
 * 约稿订单对账与相近日期手动配对工作台：
 * - 左栏：待配 / 延后 / 全部订单队列（支持起点→终点选区批量跳过/延后、Shift 连选、跨页持久化、可拖拽滚动条）；
 * - 右栏：按订单完稿日期自动列出库内 `±7 天` / `±30 天` / `同画师未记价` 候选稿件，支持单图快配与多选「平摊/赠图」批量配对。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
fun DesktopOrderMatcherView(state: DesktopVaultState) {
    var orders by remember {
        mutableStateOf(
            runCatching {
                val f = DesktopPaths.ordersCacheFile()
                if (f.isFile) OrderMatchCore.parseExternalOrders(f.readText(Charsets.UTF_8)) else emptyList()
            }.getOrDefault(emptyList())
        )
    }
    var selectedOrderId by remember { mutableStateOf<String?>(null) }
    var orderQuery by remember { mutableStateOf("") }
    var queueTab by remember { mutableStateOf(OrderQueueTab.Pending) }
    var hideDraftOnly by remember { mutableStateOf(true) }
    var onlyPriced by remember { mutableStateOf(false) }

    // 批量选区（选起点和终点自动勾选中间全部订单，支持批量跳过 / 批量延后）
    var rangeSelectMode by remember { mutableStateOf(false) }
    var rangeAnchorId by remember { mutableStateOf<String?>(null) }
    var batchSelectedOrderIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var scopeMode by remember { mutableStateOf(OrderCandidateScope.Days7) }
    var artQuery by remember { mutableStateOf("") }
    var keepExistingTitle by remember { mutableStateOf(true) }
    var writeArtistHomepage by remember { mutableStateOf(true) }
    var autoOpenInspectorOnPair by remember { mutableStateOf(true) }

    // 多图配对选择（有序列表：赠图模式下索引 0 为主图，其余为 ¥0 赠图）
    var selectedCandidateIds by remember(selectedOrderId) { mutableStateOf<List<String>>(emptyList()) }
    var multiPriceMode by remember { mutableStateOf(MultiPairPriceMode.SplitEven) }

    var showPasteModal by remember { mutableStateOf(false) }
    var showGuideModal by remember { mutableStateOf(false) }

    val orderListState = rememberLazyListState()
    val candGridState = rememberLazyGridState()

    fun persistMergedOrders(list: List<ExternalOrder>) {
        runCatching {
            val f = DesktopPaths.ordersCacheFile()
            if (list.isEmpty()) f.delete()
            else com.yejing.artvault.writeRawAtomic(f, OrderMatchCore.encodeExternalOrders(list))
        }
    }

    fun mergeImportedOrders(incoming: List<ExternalOrder>) {
        if (incoming.isEmpty()) {
            state.showToast("未识别到有效订单记录，请检查粘贴内容是否为米画师 JSON 或带表头的 CSV")
            return
        }
        val list = OrderMatchCore.mergeOrders(orders, incoming)
        orders = list
        persistMergedOrders(list)
        if (selectedOrderId == null || list.none { it.orderId == selectedOrderId }) {
            selectedOrderId = list.firstOrNull {
                it.orderId !in state.matchedOrderIds && it.orderId !in state.deferredOrderIds && !it.draftOnly
            }?.orderId ?: list.firstOrNull()?.orderId
        }
        val pricedCnt = list.count { it.priceTotal != null }
        state.showToast("已融合为 ${list.size} 笔订单（含价 $pricedCnt 单，每单自动仅保留最后节点）")
    }

    val visibleOrders = remember(
        orders, orderQuery, queueTab, hideDraftOnly, onlyPriced, state.matchedOrderIds, state.deferredOrderIds
    ) {
        val q = orderQuery.trim().lowercase()
        orders.filter { o ->
            val tabOk = when (queueTab) {
                OrderQueueTab.Pending -> o.orderId !in state.matchedOrderIds && o.orderId !in state.deferredOrderIds
                OrderQueueTab.Deferred -> o.orderId in state.deferredOrderIds
                OrderQueueTab.All -> true
            }
            tabOk &&
                (!hideDraftOnly || !o.draftOnly) &&
                (!onlyPriced || o.priceTotal != null) &&
                (q.isEmpty() || o.title.lowercase().contains(q) || o.artistName.lowercase().contains(q) || o.date.orEmpty().contains(q))
        }
    }

    /** 移除（跳过/延后/配对）指定订单后，平滑定位到当前队列中紧邻的下一条，绝不跳回列表最顶上 */
    fun nextAdjacentOrderId(removingIds: Set<String>): String? {
        if (visibleOrders.isEmpty()) return null
        val curIdx = visibleOrders.indexOfFirst { it.orderId == selectedOrderId }
            .takeIf { it >= 0 }
            ?: visibleOrders.indexOfFirst { it.orderId in removingIds }.coerceAtLeast(0)
        for (i in (curIdx + 1) until visibleOrders.size) {
            val id = visibleOrders[i].orderId
            if (id !in removingIds) return id
        }
        for (i in (curIdx - 1) downTo 0) {
            val id = visibleOrders[i].orderId
            if (id !in removingIds) return id
        }
        return null
    }

    fun selectOrderRange(fromId: String, toId: String) {
        val i1 = visibleOrders.indexOfFirst { it.orderId == fromId }
        val i2 = visibleOrders.indexOfFirst { it.orderId == toId }
        if (i1 < 0 || i2 < 0) {
            batchSelectedOrderIds = setOf(toId)
            rangeAnchorId = toId
            return
        }
        val lo = minOf(i1, i2)
        val hi = maxOf(i1, i2)
        batchSelectedOrderIds = visibleOrders.subList(lo, hi + 1).mapTo(LinkedHashSet()) { it.orderId }
    }

    val activeOrder = remember(orders, visibleOrders, selectedOrderId) {
        visibleOrders.firstOrNull { it.orderId == selectedOrderId } ?: visibleOrders.firstOrNull()
    }

    val candidates: List<OrderArtCandidate> = remember(
        activeOrder, state.arts, state.artists.all, state.names, state.tax, scopeMode, artQuery, state.dataRevision
    ) {
        if (activeOrder == null) emptyList()
        else OrderMatchCore.rankCandidatesForOrder(
            order = activeOrder,
            arts = state.arts,
            artists = state.artists,
            names = state.names,
            tax = state.tax,
            scope = scopeMode,
            searchQuery = artQuery,
            blobSizesOf = { art ->
                art.versions.mapNotNull { v ->
                    state.lib?.blob(v)?.takeIf { it.isFile }?.length()
                }.toSet()
            },
        )
    }

    val unpricedVaultCount = remember(state.arts) {
        state.arts.count { it.kind == ArtKind.Artwork && it.priceTotal == null }
    }
    val pendingOrderCount = remember(orders, state.matchedOrderIds, state.deferredOrderIds) {
        orders.count { it.orderId !in state.matchedOrderIds && it.orderId !in state.deferredOrderIds }
    }
    val deferredOrderCount = remember(orders, state.deferredOrderIds) {
        orders.count { it.orderId in state.deferredOrderIds }
    }

    Column(Modifier.fillMaxSize().background(Ink)) {
        // ── 顶部工作台标题与导入工具栏（窄屏/高缩放自动换行，绝不挤压折叠文字） ──
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardBg)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(end = 8.dp),
            ) {
                DIcon(DI.Receipt, Accent, size = 20.dp)
                Column {
                    Text("约稿订单对账与相近日期配对", color = Paper, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "已载入 ${orders.size} 单 · 待配 $pendingOrderCount · 延后 $deferredOrderCount · 库内未记价 $unpricedVaultCount 件（本地离线，随时 Ctrl+Z 撤销）",
                        color = Muted,
                        fontSize = 11.sp,
                    )
                }
            }
            DButton("📋 粘贴订单", primary = true, compact = true, onClick = {
                val txt = DesktopOsActions.readClipboardText()
                if (txt.isNullOrBlank()) {
                    showPasteModal = true
                } else {
                    mergeImportedOrders(OrderMatchCore.parseExternalOrders(txt))
                }
            })
            DButton("导入 JSON / CSV…", compact = true, onClick = {
                val f = DesktopOsActions.pickOrderDataFile()
                if (f != null && f.isFile) {
                    val txt = runCatching { f.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
                    mergeImportedOrders(OrderMatchCore.parseExternalOrders(txt))
                }
            })
            DButton("手动粘贴…", compact = true, onClick = { showPasteModal = true })
            DButton("🧩 提取助手", compact = true, onClick = { showGuideModal = true })
            DIconButton(
                icon = DI.SidebarCollapse,
                bg = if (state.inspectorOpen) AccentC else CHigh,
                tint = if (state.inspectorOpen) Accent else OnMid,
                size = 30.dp,
                iconSize = 15.dp,
                onClick = { state.toggleInspector() },
            )
        }

        Box(Modifier.fillMaxWidth().height(1.dp).background(OutlineSoft))

        if (orders.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier
                        .width(560.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(CardBg)
                        .border(1.dp, Outline, RoundedCornerShape(16.dp))
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("轻松补齐历史约稿账单、画师主页与精确日期", color = Paper, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "无需让软件联网登录你的账号：\n" +
                            "1. 在浏览器打开米画师「我的企划 / 橱窗订单 / 合作记录」，用附带的【米画师提取助手】扩展或一键脚本复制订单 JSON；\n" +
                            "2. 点上方「📋 从剪贴板粘贴订单」，右侧会自动筛出每个订单完稿前后的库内稿件；\n" +
                            "3. 看缩略图认出后点一下「✓ 配对」，自动写入价格、画师、米画师主页链接与日期！",
                        color = OnMid,
                        fontSize = 12.5.sp,
                        lineHeight = 20.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DButton("📋 直接从剪贴板粘贴", primary = true, onClick = {
                            val txt = DesktopOsActions.readClipboardText()
                            if (txt.isNullOrBlank()) showPasteModal = true
                            else mergeImportedOrders(OrderMatchCore.parseExternalOrders(txt))
                        })
                        DButton("🧩 获取米画师提取插件 / 脚本", onClick = { showGuideModal = true })
                    }
                }
            }
        } else {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                // ── 左栏：订单队列 ──
                Column(
                    modifier = Modifier
                        .width(340.dp)
                        .fillMaxHeight()
                        .background(CardBg)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val draftOnlyCount = remember(orders) { orders.count { it.draftOnly } }
                    val unpricedCount = remember(orders) { orders.count { it.priceTotal == null } }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        DChip("待配 ($pendingOrderCount)", selected = queueTab == OrderQueueTab.Pending) {
                            queueTab = OrderQueueTab.Pending
                            batchSelectedOrderIds = emptySet()
                            rangeAnchorId = null
                        }
                        DChip("延后 ($deferredOrderCount)", selected = queueTab == OrderQueueTab.Deferred, accentColor = Amber) {
                            queueTab = OrderQueueTab.Deferred
                            batchSelectedOrderIds = emptySet()
                            rangeAnchorId = null
                        }
                        DChip("全部 (${orders.size})", selected = queueTab == OrderQueueTab.All) {
                            queueTab = OrderQueueTab.All
                            batchSelectedOrderIds = emptySet()
                            rangeAnchorId = null
                        }
                        DChip(
                            text = if (rangeSelectMode) "✓ 选区中" else "选区批量",
                            selected = rangeSelectMode,
                            accentColor = Mint,
                        ) {
                            rangeSelectMode = !rangeSelectMode
                            if (!rangeSelectMode) {
                                batchSelectedOrderIds = emptySet()
                                rangeAnchorId = null
                            }
                        }
                        if (draftOnlyCount > 0) {
                            DChip(if (hideDraftOnly) "已滤纯草稿($draftOnlyCount)" else "含纯草稿($draftOnlyCount)", selected = hideDraftOnly) {
                                hideDraftOnly = !hideDraftOnly
                            }
                        }
                        if (unpricedCount > 0) {
                            DChip(if (onlyPriced) "仅看有价单" else "含未填价($unpricedCount)", selected = onlyPriced) {
                                onlyPriced = !onlyPriced
                            }
                        }
                        if (orders.isNotEmpty()) {
                            DChip("清空", excluded = true) {
                                state.requestConfirm(
                                    title = "清空当前已载入的订单列表",
                                    message = "将清空左侧已载入的 ${orders.size} 条临时订单记录（已配对入账到稿仓的数据不受影响）。",
                                    confirmLabel = "确认清空",
                                    danger = true,
                                ) {
                                    orders = emptyList()
                                    selectedOrderId = null
                                    batchSelectedOrderIds = emptySet()
                                    rangeAnchorId = null
                                    persistMergedOrders(emptyList())
                                }
                            }
                        }
                    }
                    DTextField(orderQuery, { orderQuery = it }, "筛选订单标题 / 画师 / 日期…")

                    // ── 批量选区操作栏（选起点和终点自动勾选中间全部订单） ──
                    if (rangeSelectMode || batchSelectedOrderIds.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(AccentC)
                                .border(1.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = when {
                                    batchSelectedOrderIds.isEmpty() -> "请点选「起点」订单，再点「终点」订单自动连选"
                                    batchSelectedOrderIds.size == 1 && rangeAnchorId != null -> "已选起点 1 单，再点「终点」订单自动勾选中间全部（或直接操作）"
                                    else -> "已选 ${batchSelectedOrderIds.size} 单（也可按住 Shift 点任意单连选）"
                                },
                                color = Paper,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (batchSelectedOrderIds.isNotEmpty()) {
                                    DButton(
                                        text = "批量跳过 (${batchSelectedOrderIds.size})",
                                        danger = true,
                                        compact = true,
                                        onClick = {
                                            val snap = batchSelectedOrderIds
                                            state.requestConfirm(
                                                title = "批量跳过 ${snap.size} 笔订单",
                                                message = "确认将所选的 ${snap.size} 笔订单全部标记为「已处理/跳过」吗？\n（可随时切到「全部」取消标记）",
                                                confirmLabel = "确认跳过 (${snap.size} 单)",
                                                danger = true,
                                            ) {
                                                val nextId = nextAdjacentOrderId(snap)
                                                state.markOrdersMatchedBatch(snap, true)
                                                selectedOrderId = nextId
                                                batchSelectedOrderIds = emptySet()
                                                rangeAnchorId = null
                                                rangeSelectMode = false
                                                state.showToast("已批量跳过 ${snap.size} 笔订单")
                                            }
                                        },
                                    )
                                    val isDefTab = queueTab == OrderQueueTab.Deferred
                                    DButton(
                                        text = if (isDefTab) "移回待配 (${batchSelectedOrderIds.size})" else "批量延后 (${batchSelectedOrderIds.size})",
                                        compact = true,
                                        onClick = {
                                            val snap = batchSelectedOrderIds
                                            val nextId = nextAdjacentOrderId(snap)
                                            state.markOrdersDeferredBatch(snap, !isDefTab)
                                            selectedOrderId = nextId
                                            batchSelectedOrderIds = emptySet()
                                            rangeAnchorId = null
                                            rangeSelectMode = false
                                            state.showToast(if (isDefTab) "已将 ${snap.size} 单移回待配" else "已将 ${snap.size} 单移入「延后」列表")
                                        },
                                    )
                                }
                                DButton(
                                    text = "退出选区",
                                    compact = true,
                                    onClick = {
                                        batchSelectedOrderIds = emptySet()
                                        rangeAnchorId = null
                                        rangeSelectMode = false
                                    },
                                )
                            }
                        }
                    }

                    if (visibleOrders.isEmpty()) {
                        DEmptyState(
                            title = when (queueTab) {
                                OrderQueueTab.Deferred -> "「延后」列表暂无订单"
                                OrderQueueTab.Pending -> "全部待配订单已处理完毕 🎉"
                                OrderQueueTab.All -> "没有符合筛选条件的订单"
                            },
                            subtitle = when (queueTab) {
                                OrderQueueTab.Deferred -> "对账时遇到还没入库的订单可点「延后」，稍后统一补齐"
                                else -> "可切换到「延后」或「全部」查看其他订单"
                            },
                        )
                    } else {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            LazyColumn(
                                state = orderListState,
                                modifier = Modifier.fillMaxSize().padding(end = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(bottom = 16.dp),
                            ) {
                                items(visibleOrders, key = { it.orderId }) { ord ->
                                    val active = activeOrder?.orderId == ord.orderId
                                    val matched = ord.orderId in state.matchedOrderIds
                                    val deferred = ord.orderId in state.deferredOrderIds
                                    val inBatch = ord.orderId in batchSelectedOrderIds
                                    val isAnchor = rangeAnchorId == ord.orderId && rangeSelectMode
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                when {
                                                    inBatch -> Mint.copy(alpha = 0.16f)
                                                    active -> AccentC
                                                    else -> CHigh
                                                }
                                            )
                                            .border(
                                                width = if (active || inBatch) 1.5.dp else 1.dp,
                                                color = when {
                                                    inBatch -> Mint
                                                    active -> Accent
                                                    else -> OutlineSoft
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                            )
                                            .onPointerEvent(PointerEventType.Press) { ev ->
                                                if (ev.keyboardModifiers.isShiftPressed) {
                                                    val from = rangeAnchorId ?: selectedOrderId ?: ord.orderId
                                                    rangeAnchorId = from
                                                    selectOrderRange(from, ord.orderId)
                                                }
                                            }
                                            .clickable {
                                                if (rangeSelectMode) {
                                                    val anchor = rangeAnchorId
                                                    if (anchor == null) {
                                                        rangeAnchorId = ord.orderId
                                                        batchSelectedOrderIds = setOf(ord.orderId)
                                                    } else if (anchor == ord.orderId && batchSelectedOrderIds.size == 1) {
                                                        rangeAnchorId = null
                                                        batchSelectedOrderIds = emptySet()
                                                    } else {
                                                        selectOrderRange(anchor, ord.orderId)
                                                        rangeAnchorId = null
                                                    }
                                                } else {
                                                    selectedOrderId = ord.orderId
                                                    rangeAnchorId = ord.orderId
                                                }
                                            }
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            if (inBatch || isAnchor) {
                                                Text(
                                                    text = if (isAnchor) "起点" else "✓",
                                                    color = Mint,
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                            Text(
                                                text = ord.title.ifBlank { "未命名订单" },
                                                color = if (active) Accent else Paper,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = formatDisplayMoney(ord.priceTotal, state.hidePrices),
                                                color = Amber,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                        if (ord.artistName.isNotBlank() || !ord.artistHomepage.isNullOrBlank()) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(
                                                    text = if (ord.artistName.isNotBlank()) "画师：${ord.artistName}" else "未填画师",
                                                    color = OnMid,
                                                    fontSize = 11.5.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                if (!ord.artistHomepage.isNullOrBlank()) {
                                                    Text("含主页", color = Mint, fontSize = 10.sp)
                                                }
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = listOfNotNull(
                                                    ord.date?.let { Dates.datePart(it) },
                                                    ord.phaseName.takeIf { it.isNotBlank() },
                                                    if (ord.finalFileCount > 1) "含${ord.finalFileCount}张成图" else null,
                                                    if (ord.filteredDraftCount > 0) "已滤${ord.filteredDraftCount}草稿" else null,
                                                ).joinToString(" · ").ifBlank { ord.platform },
                                                color = Muted,
                                                fontSize = 10.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (!matched) {
                                                Text(
                                                    text = if (deferred) "移回" else "延后",
                                                    color = Amber,
                                                    fontSize = 10.5.sp,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .clickable {
                                                            val nextId = if (queueTab != OrderQueueTab.All) nextAdjacentOrderId(setOf(ord.orderId)) else selectedOrderId
                                                            state.markOrderDeferred(ord.orderId, !deferred)
                                                            if (queueTab != OrderQueueTab.All) selectedOrderId = nextId
                                                        }
                                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                                )
                                            }
                                            Text(
                                                text = if (matched) "✓ 已配" else "跳过",
                                                color = if (matched) Mint else Muted,
                                                fontSize = 10.5.sp,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .clickable {
                                                        val nextId = if (!matched && queueTab != OrderQueueTab.All) nextAdjacentOrderId(setOf(ord.orderId)) else selectedOrderId
                                                        state.markOrderMatched(ord.orderId, !matched)
                                                        if (!matched && queueTab != OrderQueueTab.All) selectedOrderId = nextId
                                                    }
                                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            DVerticalScrollbar(orderListState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                    }
                }

                Box(Modifier.width(1.dp).fillMaxHeight().background(OutlineSoft))

                // ── 右栏：相近日期候选稿件网格 ──
                Column(Modifier.weight(1f).fillMaxHeight().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (activeOrder == null) {
                        DEmptyState("请在左侧选择一笔订单", "右侧将自动列出完稿日期前后的候选稿件")
                    } else {
                        // 当前选中订单摘要横幅 + 写入策略开关
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(CardBg)
                                .border(1.dp, Outline, RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text("当前对账订单：", color = Muted, fontSize = 12.sp)
                                Text(activeOrder.title.ifBlank { "未命名企划/橱窗" }, color = Paper, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text(formatDisplayMoney(activeOrder.priceTotal, state.hidePrices), color = Amber, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                if (activeOrder.artistName.isNotBlank()) {
                                    Text("画师：${activeOrder.artistName}", color = Accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Text("订单日期：${activeOrder.date ?: "无日期"}", color = OnMid, fontSize = 12.sp)
                                if (activeOrder.phaseName.isNotBlank()) {
                                    Text("终稿节点：${activeOrder.phaseName}", color = Mint, fontSize = 12.sp)
                                }
                                if (!activeOrder.artistHomepage.isNullOrBlank()) {
                                    DChip("打开画师主页 ↗", false) {
                                        DesktopOsActions.openUrlInBrowser(activeOrder.artistHomepage!!)
                                    }
                                }
                                val actMatched = activeOrder.orderId in state.matchedOrderIds
                                val actDeferred = activeOrder.orderId in state.deferredOrderIds
                                if (!actMatched) {
                                    DChip(
                                        text = if (actDeferred) "↩ 移回待配" else "⏳ 延后处理",
                                        selected = actDeferred,
                                        accentColor = Amber,
                                    ) {
                                        val nextId = if (queueTab != OrderQueueTab.All) nextAdjacentOrderId(setOf(activeOrder.orderId)) else selectedOrderId
                                        state.markOrderDeferred(activeOrder.orderId, !actDeferred)
                                        if (queueTab != OrderQueueTab.All) selectedOrderId = nextId
                                    }
                                    DChip("跳过此单", excluded = true) {
                                        val nextId = if (queueTab != OrderQueueTab.All) nextAdjacentOrderId(setOf(activeOrder.orderId)) else selectedOrderId
                                        state.markOrderMatched(activeOrder.orderId, true)
                                        if (queueTab != OrderQueueTab.All) selectedOrderId = nextId
                                    }
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                OrderCandidateScope.entries.forEach { sc ->
                                    DChip(sc.label, selected = scopeMode == sc) { scopeMode = sc }
                                }
                                Spacer(Modifier.width(8.dp))
                                DChip(
                                    if (keepExistingTitle) "✓ 保留库内已有自定义标题" else "用订单标题覆盖原稿标题",
                                    selected = keepExistingTitle,
                                ) { keepExistingTitle = !keepExistingTitle }
                                DChip(
                                    if (writeArtistHomepage) "✓ 自动补全画师主页链接" else "不改画师主页",
                                    selected = writeArtistHomepage,
                                ) { writeArtistHomepage = !writeArtistHomepage }
                                DChip(
                                    if (autoOpenInspectorOnPair) "✓ 配对后弹出检查器" else "配对后不弹检查器",
                                    selected = autoOpenInspectorOnPair,
                                ) { autoOpenInspectorOnPair = !autoOpenInspectorOnPair }
                            }
                            DTextField(artQuery, { artQuery = it }, "在候选稿件中进一步搜索标题 / 角色 / 标签…")

                            // ── 多图配对结算栏（适配一次约稿产生多张成图 / 赠图） ──
                            if (selectedCandidateIds.isNotEmpty()) {
                                val selArts = selectedCandidateIds.mapNotNull { id -> state.arts.firstOrNull { it.id == id } }
                                val previewPrices = OrderMatchCore.computeMultiPairPrices(
                                    totalPrice = activeOrder.priceTotal,
                                    count = selArts.size,
                                    splitEvenly = multiPriceMode == MultiPairPriceMode.SplitEven,
                                )
                                val priceSummary = when {
                                    activeOrder.priceTotal == null -> "未填价（仅写入画师/平台/日期）"
                                    state.hidePrices -> "¥**** × ${selArts.size} 件"
                                    multiPriceMode == MultiPairPriceMode.SplitEven -> {
                                        val distinct = previewPrices.filterNotNull().distinct()
                                        if (distinct.size == 1) "平摊：每件 ¥${distinct[0]}"
                                        else "平摊：" + previewPrices.joinToString(" + ") { "¥${it ?: 0}" }
                                    }
                                    else -> "赠图：主图(#1) ¥${activeOrder.priceTotal}，其余 ${(selArts.size - 1).coerceAtLeast(0)} 件记 ¥0"
                                }
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(AccentC)
                                        .border(1.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        "多图配对已选 ${selArts.size} 件",
                                        color = Accent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    MultiPairPriceMode.entries.forEach { pm ->
                                        DChip(pm.label, selected = multiPriceMode == pm, accentColor = if (pm == MultiPairPriceMode.GiftOthers) Mint else Accent) {
                                            multiPriceMode = pm
                                        }
                                    }
                                    Text(priceSummary, color = Paper, fontSize = 11.5.sp)
                                    DButton(
                                        text = "✓ 确认多图配对 (${selArts.size} 件)",
                                        primary = true,
                                        compact = true,
                                        enabled = selArts.isNotEmpty(),
                                        onClick = {
                                            val curOrdId = activeOrder.orderId
                                            val nextId = if (queueTab != OrderQueueTab.All) nextAdjacentOrderId(setOf(curOrdId)) else selectedOrderId
                                            state.pairExternalOrderToArts(
                                                order = activeOrder,
                                                targetArts = selArts,
                                                splitEvenly = multiPriceMode == MultiPairPriceMode.SplitEven,
                                                keepExistingTitle = keepExistingTitle,
                                                writeArtistHomepage = writeArtistHomepage,
                                                onSuccess = {
                                                    state.selectArtsIfUnlocked(selArts.map { it.id })
                                                    selectedCandidateIds = emptyList()
                                                    if (autoOpenInspectorOnPair && !state.inspectorOpen) {
                                                        state.toggleInspector()
                                                    }
                                                    if (queueTab != OrderQueueTab.All) selectedOrderId = nextId
                                                },
                                            )
                                        },
                                    )
                                    DButton(
                                        text = "清空已选",
                                        compact = true,
                                        onClick = { selectedCandidateIds = emptyList() },
                                    )
                                }
                            }
                        }

                        if (candidates.isEmpty()) {
                            DEmptyState(
                                title = "「${scopeMode.label}」范围内没有找到候选稿件",
                                subtitle = if (scopeMode == OrderCandidateScope.Days7) "有些收稿存盘晚了几周，可点下方按钮放宽到前后 30 天或搜全库" else "可尝试切换到「全库搜索」手动指定",
                                actionLabel = if (scopeMode != OrderCandidateScope.All) "放宽到前后 30 天 / 全库" else null,
                                onAction = {
                                    scopeMode = if (scopeMode == OrderCandidateScope.Days7) OrderCandidateScope.Days30 else OrderCandidateScope.All
                                },
                            )
                        } else {
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                LazyVerticalGrid(
                                    columns = GridCells.Adaptive(minSize = 215.dp),
                                    state = candGridState,
                                    modifier = Modifier.fillMaxSize().padding(end = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    contentPadding = PaddingValues(bottom = 20.dp),
                                ) {
                                    items(candidates, key = { it.art.id }) { cand ->
                                        val art = cand.art
                                        val pv = art.primary
                                        val tf = pv?.let { state.lib?.thumb(it)?.takeIf { f -> f.isFile } ?: state.lib?.blob(it) }
                                        val bmp = rememberThumbBitmap(tf)
                                        val curArtist = when {
                                            art.selfMade -> "自制"
                                            art.artistId != null -> state.names.artist(art.artistId)
                                            else -> "未填画师"
                                        }
                                        val multiIdx = selectedCandidateIds.indexOf(art.id)
                                        val isMultiPicked = multiIdx >= 0

                                        Column(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(if (isMultiPicked) AccentC else CardBg)
                                                .border(
                                                    width = if (isMultiPicked || cand.exactSizeMatch || cand.sameArtist) 2.dp else 1.dp,
                                                    color = when {
                                                        isMultiPicked -> Accent
                                                        cand.exactSizeMatch -> Mint
                                                        cand.sameArtist -> Accent
                                                        else -> OutlineSoft
                                                    },
                                                    shape = RoundedCornerShape(12.dp),
                                                )
                                                .padding(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(1f)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(CHigh)
                                                    .clickable {
                                                        val pIdx = art.versions.indexOfFirst { it.isPrimary }.coerceAtLeast(0)
                                                        state.openLightbox(art.id, pIdx)
                                                    },
                                            ) {
                                                if (pv?.hasAlpha == true) CheckerBoard(Modifier.fillMaxSize(), tileDp = 9.dp)
                                                if (bmp != null) {
                                                    Image(bmp, art.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                                }
                                                // 左上角：原图字节精确匹配 / 相差天数角标
                                                val d = cand.dayDelta
                                                val deltaTxt = if (cand.exactSizeMatch) "🎯 原图精确一致" else OrderMatchCore.formatDayDelta(d)
                                                val deltaBg = when {
                                                    cand.exactSizeMatch -> Mint
                                                    d == 0L -> Mint
                                                    d != null && abs(d) <= 3L -> Accent
                                                    else -> Ink60
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopStart)
                                                        .padding(6.dp)
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(deltaBg)
                                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                                ) {
                                                    Text(
                                                        text = deltaTxt,
                                                        color = if (deltaBg == Ink60) Color.White else OnAccent,
                                                        fontSize = 10.5.sp,
                                                        fontWeight = FontWeight.Bold,
                                                    )
                                                }
                                                // 右上角：同画师 / 未记价提示
                                                Row(
                                                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    if (cand.sameArtist) {
                                                        Box(Modifier.clip(RoundedCornerShape(5.dp)).background(Ink60).padding(horizontal = 5.dp, vertical = 2.dp)) {
                                                            Text("同画师", color = Amber, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                        }
                                                    }
                                                    if (art.priceTotal == null) {
                                                        Box(Modifier.clip(RoundedCornerShape(5.dp)).background(Ink60).padding(horizontal = 5.dp, vertical = 2.dp)) {
                                                            Text("未记价", color = Mint, fontSize = 10.sp)
                                                        }
                                                    }
                                                }
                                                // 左下角：多选顺序与平摊/赠图角色角标
                                                if (isMultiPicked) {
                                                    val tagText = when {
                                                        multiPriceMode == MultiPairPriceMode.GiftOthers && multiIdx == 0 -> "✓ 主图 #1"
                                                        multiPriceMode == MultiPairPriceMode.GiftOthers -> "✓ 赠图 ¥0 (#${multiIdx + 1})"
                                                        else -> "✓ 已选 #${multiIdx + 1}"
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.BottomStart)
                                                            .padding(6.dp)
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(if (multiPriceMode == MultiPairPriceMode.GiftOthers && multiIdx > 0) Mint else Accent)
                                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                                    ) {
                                                        Text(tagText, color = OnAccent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                            }

                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .clickable {
                                                        state.focusArtIfUnlocked(art.id)
                                                        if (!state.inspectorOpen) state.toggleInspector()
                                                    }
                                                    .padding(vertical = 2.dp),
                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                            ) {
                                                Text(
                                                    art.title.ifBlank { "未命名稿件" },
                                                    color = Paper,
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    "$curArtist · ${Dates.datePart(art.receivedAt)} · 现价 ${formatDisplayMoney(art.priceTotal, state.hidePrices)}",
                                                    color = Muted,
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }

                                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                                                DButton(
                                                    text = "✓ 配对",
                                                    primary = true,
                                                    compact = true,
                                                    modifier = Modifier.weight(1f),
                                                    onClick = {
                                                        val curOrdId = activeOrder.orderId
                                                        val nextId = if (queueTab != OrderQueueTab.All) nextAdjacentOrderId(setOf(curOrdId)) else selectedOrderId
                                                        state.pairExternalOrderToArt(
                                                            order = activeOrder,
                                                            art = art,
                                                            keepExistingTitle = keepExistingTitle,
                                                            writeArtistHomepage = writeArtistHomepage,
                                                            onSuccess = {
                                                                state.focusArtIfUnlocked(art.id)
                                                                selectedCandidateIds = emptyList()
                                                                if (autoOpenInspectorOnPair && !state.inspectorOpen) {
                                                                    state.toggleInspector()
                                                                }
                                                                if (queueTab != OrderQueueTab.All) selectedOrderId = nextId
                                                            },
                                                        )
                                                    },
                                                )
                                                DButton(
                                                    text = if (isMultiPicked) "✓ 已选#${multiIdx + 1}" else "+ 多选",
                                                    primary = isMultiPicked,
                                                    compact = true,
                                                    onClick = {
                                                        selectedCandidateIds = if (isMultiPicked) {
                                                            selectedCandidateIds - art.id
                                                        } else {
                                                            selectedCandidateIds + art.id
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                                DVerticalScrollbar(candGridState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPasteModal) {
        var rawTxt by remember { mutableStateOf("") }
        Dialog(onDismissRequest = { showPasteModal = false }) {
            Column(
                modifier = Modifier
                    .width(560.dp)
                    .glassModalSurface(shape = RoundedCornerShape(16.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("粘贴订单 JSON 或 CSV 表格文本", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("支持米画师提取插件导出的 JSON、浏览器 Network 原始响应 JSON，或包含「标题,画师,金额,日期」表头的 CSV/TSV：", color = Muted, fontSize = 11.5.sp)
                DTextField(
                    value = rawTxt,
                    onValueChange = { rawTxt = it },
                    placeholder = "[{\"title\":\"双人插画\",\"artistName\":\"某画师\",\"price_yuan\":680,\"date\":\"2026-09-18\"}]",
                    singleLine = false,
                    minHeight = 200.dp,
                )
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    DButton("取消", onClick = { showPasteModal = false })
                    Spacer(Modifier.width(8.dp))
                    DButton("解析并载入", primary = true, enabled = rawTxt.isNotBlank(), onClick = {
                        mergeImportedOrders(OrderMatchCore.parseExternalOrders(rawTxt))
                        showPasteModal = false
                    })
                }
            }
        }
    }

    if (showGuideModal) {
        val bridgeDir = remember {
            val candidates = listOf(
                File("tools/mihuashi-bridge"),
                File("../tools/mihuashi-bridge"),
            )
            candidates.firstOrNull { it.isDirectory }
        }
        Dialog(onDismissRequest = { showGuideModal = false }) {
            Column(
                modifier = Modifier
                    .width(580.dp)
                    .glassModalSurface(shape = RoundedCornerShape(16.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("米画师约稿记录本地提取指南（零隐私风险）", color = Paper, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                Text(
                    "方式一（推荐 · Chrome/Edge 扩展自动静默采集）：\n" +
                        "1. 打开 Chrome 或 Edge 地址栏输入 edge://extensions（或 chrome://extensions），开启右上角「开发者模式」；\n" +
                        "2. 点击「加载解压缩的扩展」，选择项目内的 tools/mihuashi-bridge 文件夹；\n" +
                        "3. 打开米画师「我的稿件 (/dashboard/manuscripts)」按 F5 刷新一次，往下滚动或点开稿件预览，右下角黑色「稿仓助手」浮条会自动累计单数与原图字节数；\n" +
                        "4. 点击浮条上的「复制给稿仓」，再切回本页点「📋 从剪贴板粘贴订单」，库内原图若大小一致会直接标出「🎯 原图精确一致」！\n\n" +
                        "方式二（免安装 · 控制台提取脚本）：\n" +
                        "点击下方「复制免安装提取脚本」，在米画师网页按 F12 打开 Console 粘贴回车即可。",
                    color = OnMid,
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DButton("📋 复制免安装提取脚本", primary = true, onClick = {
                        DesktopOsActions.copyTextToClipboard(MIHUASHI_CONSOLE_SCRIPT)
                        state.showToast("已复制控制台提取脚本！去米画师网页按 F12 粘贴回车即可")
                    })
                    if (bridgeDir != null) {
                        DButton("打开扩展目录 tools/mihuashi-bridge", icon = DI.FolderOpen, onClick = {
                            DesktopOsActions.openWithSystemDefault(bridgeDir.absoluteFile)
                        })
                    }
                    Spacer(Modifier.weight(1f))
                    DButton("关闭", onClick = { showGuideModal = false })
                }
            }
        }
    }
}
