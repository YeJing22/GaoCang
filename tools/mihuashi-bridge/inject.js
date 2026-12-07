// 运行在页面主上下文 (MAIN world)，只读监听米画师自身接口返回的 JSON 数据，绝不向任何外部服务器发送请求。
// 已精准适配「我的稿件 (/dashboard/manuscripts)」的 manuscript / manuscripts 结构与企划/橱窗订单结构。
(() => {
  if (window.__GAOCANG_MHS_HOOKED__) return;
  window.__GAOCANG_MHS_HOOKED__ = true;

  const emitOrders = (items) => {
    if (!items || !items.length) return;
    window.postMessage({ source: 'GAOCANG_MHS_BRIDGE', orders: items }, '*');
  };

  const pickStr = (obj, keys) => {
    if (!obj || typeof obj !== 'object') return '';
    for (const k of keys) {
      const v = obj[k];
      if (typeof v === 'string' && v.trim() && v !== 'null') return v.trim();
      if (typeof v === 'number') return String(v);
    }
    return '';
  };

  const parsePriceYuan = (obj) => {
    if (!obj || typeof obj !== 'object') return null;
    const centKeys = ['price_cents', 'amount_cents', 'total_cents', 'pay_fee_fen', 'total_fen'];
    for (const k of centKeys) {
      if (obj[k] !== undefined && obj[k] !== null && obj[k] !== '') {
        const n = Number(String(obj[k]).replace(/[^\d.-]/g, ''));
        if (!Number.isNaN(n) && n >= 0) return Math.round(n / 100);
      }
    }
    const yuanKeys = ['price_yuan', 'price_total', 'total_price', 'pay_amount', 'price', 'amount', 'fee', 'budget'];
    for (const k of yuanKeys) {
      if (obj[k] !== undefined && obj[k] !== null && obj[k] !== '') {
        const n = Number(String(obj[k]).replace(/[¥￥,元\s]/g, ''));
        if (!Number.isNaN(n) && n >= 0) return Math.round(n);
      }
    }
    return null;
  };

  const extractManuscript = (node, parentCtx) => {
    const painter = node.painter || node.artist || {};
    const entity = node.entity || {};
    const painterId = pickStr(painter, ['id']);
    const artistName = pickStr(painter, ['name', 'nickname']) || pickStr(node, ['painter_name', 'artist_name']) || (parentCtx && parentCtx.artistName) || '';
    const title = pickStr(entity, ['name', 'title']) || pickStr(node, ['title', 'project_name', 'stall_name']) || (parentCtx && parentCtx.title) || pickStr(node, ['name']);
    const ownPrice = parsePriceYuan(node) ??
      parsePriceYuan(node.entity) ??
      parsePriceYuan(node.order) ??
      parsePriceYuan(node.contract) ??
      parsePriceYuan(node.payment);
    const price = ownPrice !== null ? ownPrice : (parentCtx && parentCtx.price !== undefined ? parentCtx.price : null);
    const date = pickStr(node, ['finished_at', 'completed_at', 'delivered_at', 'confirm_at', 'created_at', 'updated_at']) || (parentCtx && parentCtx.date) || '';
    const relId = pickStr(node, ['work_relationship_id']);
    const entId = pickStr(entity, ['id']);
    const msId = pickStr(node, ['id']);
    const phaseName = pickStr(node, ['phase_name']);
    // 若无 phase_name 但有 entity，说明这是「合作视图」的 work_relationship 对象，其 id 本身就是 work_relationship_id！
    const isWorkRel = !phaseName && Boolean(entId) && Boolean(msId);
    const orderId = relId ? `mhs_rel_${relId}` : (isWorkRel ? `mhs_rel_${msId}` : ((parentCtx && parentCtx.orderId) || (entId ? `mhs_ent_${entId}` : `mhs_ms_${msId}`)));
    const size = typeof node.size === 'number' && node.size > 0 ? node.size : null;
    const artistHomepage = (painterId ? `https://www.mihuashi.com/users/${painterId}` : '') || (parentCtx && parentCtx.artistHomepage) || '';
    return {
      orderId,
      manuscriptId: msId,
      title,
      artistName,
      artistHomepage,
      price_yuan: price,
      date,
      phaseName,
      fileName: phaseName ? pickStr(node, ['name']) : '',
      fileSizes: size ? [size] : [],
      category: pickStr(entity, ['entity_type']) || (parentCtx && parentCtx.category) || '',
      platform: '米画师',
    };
  };

  const walkJson = (node, out, parentCtx) => {
    if (!node || typeof node !== 'object') return;
    if (Array.isArray(node)) {
      for (const item of node) walkJson(item, out, parentCtx);
      return;
    }

    // 优先精准识别米画师「我的稿件」对象结构（含 entity / phase_name / work_relationship_id / painter）
    const isManuscript = Boolean(
      (node.painter && (node.entity || node.phase_name || node.work_relationship_id || node.manuscript_type)) ||
      (node.work_relationship_id && node.price !== undefined)
    );
    if (isManuscript) {
      out.push(extractManuscript(node, parentCtx));
      return;
    }

    // 通用企划 / 橱窗订单识别：若内部还嵌套了 manuscripts/nodes，将父订单上下文向下透传，避免子稿件丢失金额与归属单号
    const artistObj = node.artist || node.painter || node.author || node.creator || node.seller || node.target_user;
    const title = pickStr(node, ['title', 'project_name', 'stall_name', 'goods_name', 'work_title']) ||
      pickStr(node.project, ['name', 'title']) ||
      pickStr(node.stall, ['name', 'title']) ||
      pickStr(node.entity, ['name', 'title']);
    const artistName = pickStr(node, ['artist_name', 'painter_name', 'author_name', 'seller_name']) ||
      pickStr(artistObj, ['name', 'nickname', 'username']);
    const artistUid = pickStr(node, ['artist_uid', 'painter_id', 'artist_id']) || pickStr(artistObj, ['id']);
    const artistHomepage = pickStr(node, ['artist_homepage', 'homepage']) ||
      pickStr(artistObj, ['homepage', 'url']) ||
      (artistUid ? `https://www.mihuashi.com/users/${artistUid}` : '');
    const price = parsePriceYuan(node);
    const date = pickStr(node, [
      'delivered_at', 'finished_at', 'completed_at', 'received_at', 'confirm_at', 'paid_at', 'created_at', 'updated_at'
    ]);

    let nextCtx = parentCtx;
    const signals = [Boolean(title), Boolean(artistName), price !== null, Boolean(date)].filter(Boolean).length;
    const looksLikeOrder = signals >= 3 || (signals >= 2 && (node.order_no || node.serial_no || node.project || node.stall));
    if (looksLikeOrder && (price !== null || date)) {
      const id = pickStr(node, ['work_relationship_id', 'order_no', 'serial_no', 'sn', 'order_id', 'id']) ||
        `${artistName}_${price ?? 'na'}_${date}_${title.slice(0, 16)}`;
      const orderId = node.work_relationship_id ? `mhs_rel_${node.work_relationship_id}` : `mhs_${id}`;
      nextCtx = {
        orderId,
        title,
        artistName,
        artistHomepage,
        price,
        date,
        category: pickStr(node.entity, ['entity_type']),
      };
      out.push({
        orderId,
        title,
        artistName,
        artistHomepage,
        price_yuan: price,
        date,
        platform: '米画师',
      });
    }

    for (const k of Object.keys(node)) {
      const child = node[k];
      if (child && typeof child === 'object') walkJson(child, out, nextCtx);
    }
  };

  let detectedUserId = '';
  let historyRunning = false;
  let historyStopRequested = false;

  const detectUserFromUrl = (u) => {
    if (!u) return;
    const m = String(u).match(/\/api\/v1\/users\/(\d+)\//);
    if (m && m[1]) detectedUserId = m[1];
  };

  const inspectPayload = (data, apiUrl) => {
    detectUserFromUrl(apiUrl);
    try {
      const found = [];
      walkJson(data, found);
      if (found.length) {
        emitOrders(found);
        const pricedCount = found.filter((x) => x.price_yuan !== null && x.price_yuan !== undefined).length;
        window.postMessage({
          source: 'GAOCANG_MHS_API_META',
          url: String(apiUrl || ''),
          total: found.length,
          priced: pricedCount,
        }, '*');
      }
      return found.length;
    } catch (_) {
      return 0;
    }
  };

  // Hook fetch
  const origFetch = window.fetch;
  window.fetch = async function (...args) {
    const resp = await origFetch.apply(this, args);
    try {
      const ct = resp.headers.get('content-type') || '';
      if (ct.includes('json')) {
        const reqUrl = resp.url || (typeof args[0] === 'string' ? args[0] : (args[0] && args[0].url) || '');
        detectUserFromUrl(reqUrl);
        resp.clone().json().then((d) => inspectPayload(d, reqUrl)).catch(() => {});
      }
    } catch (_) {}
    return resp;
  };

  // Hook XMLHttpRequest
  const origOpen = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function (...args) {
    const reqUrl = typeof args[1] === 'string' ? args[1] : '';
    detectUserFromUrl(reqUrl);
    this.addEventListener('load', function () {
      try {
        if (!this.responseType || this.responseType === 'text' || this.responseType === 'json') {
          const data = typeof this.response === 'object' ? this.response : JSON.parse(this.responseText);
          inspectPayload(data, this.responseURL || reqUrl);
        }
      } catch (_) {}
    });
    return origOpen.apply(this, args);
  };

  // 按自然月温和拉取米画师「截稿日历」全历史（同时覆盖所有橱窗 StallOrder 与企划 Project 的最终结算价）
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
  const fetchAllCalendarHistory = async () => {
    if (historyRunning) {
      historyStopRequested = true;
      return;
    }
    if (!detectedUserId) {
      window.postMessage({
        source: 'GAOCANG_MHS_PROGRESS',
        status: 'error',
        message: '未检测到用户ID，请刷新页面后再点',
      }, '*');
      return;
    }
    historyRunning = true;
    historyStopRequested = false;
    const now = new Date();
    let y = now.getFullYear();
    let m = now.getMonth() + 2; // 从下个月开始（覆盖进行中订单），逐月往回拉
    if (m > 12) { y += 1; m = 1; }

    let monthsDone = 0;
    let emptyStreak = 0;
    const minYear = 2018;

    try {
      while (!historyStopRequested && y >= minYear && emptyStreak < 18) {
        const ym = `${y}-${String(m).padStart(2, '0')}`;
        const url = `https://www.mihuashi.com/api/v1/users/${detectedUserId}/deadline_calendar/month?role=employer&date=${ym}`;
        window.postMessage({
          source: 'GAOCANG_MHS_PROGRESS',
          status: 'running',
          ym,
          monthsDone,
        }, '*');

        let resp = await origFetch(url, { credentials: 'include', headers: { Accept: 'application/json' } });
        if (resp.status === 429) {
          await sleep(2200);
          resp = await origFetch(url, { credentials: 'include', headers: { Accept: 'application/json' } });
        }
        if (!resp.ok) {
          window.postMessage({
            source: 'GAOCANG_MHS_PROGRESS',
            status: 'error',
            message: `请求中断 (HTTP ${resp.status})，已完成 ${monthsDone} 个月`,
          }, '*');
          break;
        }
        const data = await resp.json();
        const cnt = inspectPayload(data, url);
        monthsDone += 1;
        if (cnt > 0) emptyStreak = 0;
        else emptyStreak += 1;

        m -= 1;
        if (m < 1) { m = 12; y -= 1; }
        await sleep(350);
      }
      window.postMessage({
        source: 'GAOCANG_MHS_PROGRESS',
        status: 'done',
        monthsDone,
        stopped: historyStopRequested,
      }, '*');
    } catch (e) {
      window.postMessage({
        source: 'GAOCANG_MHS_PROGRESS',
        status: 'error',
        message: `拉取异常：${e && e.message ? e.message : '网络错误'}`,
      }, '*');
    } finally {
      historyRunning = false;
      historyStopRequested = false;
    }
  };

  window.addEventListener('message', (ev) => {
    if (ev.source !== window || !ev.data || ev.data.source !== 'GAOCANG_MHS_CMD') return;
    if (ev.data.cmd === 'FETCH_ALL_HISTORY') {
      fetchAllCalendarHistory();
    }
  });
})();
