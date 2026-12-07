(() => {
  // 跨页面持久化缓存（localStorage，同域名下在「我的订单 / 我的企划 / 合作视图 / 我的稿件」之间切换或刷新绝不丢失累计数据）
  const STORAGE_KEY = '__GAOCANG_MHS_RAW_STORE_V2__';
  const rawStore = new Map();

  const loadPersistedStore = () => {
    try {
      const saved = window.localStorage.getItem(STORAGE_KEY);
      if (!saved) return;
      const arr = JSON.parse(saved);
      if (Array.isArray(arr)) {
        for (const entry of arr) {
          if (Array.isArray(entry) && entry.length === 2 && entry[0] && entry[1]) {
            rawStore.set(entry[0], entry[1]);
          }
        }
      }
    } catch (_) {}
  };

  let saveTimer = null;
  const schedulePersist = () => {
    if (saveTimer) return;
    saveTimer = setTimeout(() => {
      saveTimer = null;
      try {
        window.localStorage.setItem(STORAGE_KEY, JSON.stringify(Array.from(rawStore.entries())));
      } catch (_) {}
    }, 350);
  };

  loadPersistedStore();

  // 注入主世界监听脚本
  const script = document.createElement('script');
  script.src = chrome.runtime.getURL('inject.js');
  script.onload = () => script.remove();
  (document.head || document.documentElement).appendChild(script);

  const FINAL_KW = ['成图', '终稿', '完稿', '最终', '成品', '成稿', '交付', '高清', '原图', '定稿'];
  const DRAFT_KW = ['草稿', '构图', '线稿', '铺色', '底色', '色草', '版型', '细化', '试色', '黑白', '草图', '分镜', '初稿', '精草', '平涂'];
  const isDraftPhase = (p) => {
    const s = String(p || '').trim().toLowerCase();
    if (!s) return false;
    if (FINAL_KW.some((k) => s.includes(k))) return false;
    return DRAFT_KW.some((k) => s.includes(k));
  };

  let badgeEl = null;
  const updateBadge = () => {
    if (!badgeEl) return;
    const orderIds = new Set();
    const pricedOrderIds = new Set();
    let draftCnt = 0;
    rawStore.forEach((o) => {
      if (o.orderId) {
        orderIds.add(o.orderId);
        if (o.price_yuan !== null && o.price_yuan !== undefined) pricedOrderIds.add(o.orderId);
      }
      if (isDraftPhase(o.phaseName)) draftCnt++;
    });
    const orderEl = badgeEl.querySelector('#gc-mhs-orders');
    const pricedEl = badgeEl.querySelector('#gc-mhs-priced');
    const msEl = badgeEl.querySelector('#gc-mhs-ms');
    if (orderEl) orderEl.textContent = String(orderIds.size);
    if (pricedEl) pricedEl.textContent = String(pricedOrderIds.size);
    if (msEl) msEl.textContent = String(rawStore.size);
  };

  const upsertRaw = (o) => {
    if (!o || !o.orderId) return;
    const key = o.manuscriptId ? `ms_${o.manuscriptId}_${o.price_yuan ?? 'na'}` : `${o.orderId}_${o.phaseName || ''}_${o.fileName || ''}_${(o.fileSizes || [])[0] || ''}`;
    rawStore.set(key, o);
    schedulePersist();
  };

  window.addEventListener('storage', (ev) => {
    if (ev.key === STORAGE_KEY) {
      rawStore.clear();
      loadPersistedStore();
      updateBadge();
    }
  });

  // DOM 兜底扫描：专门支持「稿件预览」弹窗与页面列表
  const scanDomFallback = () => {
    const bodyText = document.body ? document.body.innerText || '' : '';
    if (bodyText.includes('稿件信息') && bodyText.includes('合作画师') && bodyText.includes('合作稿酬')) {
      const mTitle = bodyText.match(/企划\/订单\s+([^\n]+)/);
      const mArtist = bodyText.match(/合作画师\s+([^\n]+)/);
      const mPrice = bodyText.match(/合作稿酬\s+[¥￥]?\s*(\d+(?:\.\d+)?)(?:\s+([^\n]+))?/);
      const mDate = bodyText.match(/上传时间\s+(20\d{2}-\d{2}-\d{2}(?:\s+\d{2}:\d{2}(?::\d{2})?)?)/);
      const mFile = bodyText.match(/文件名称\s+([^\n]+)/);
      if (mTitle || mArtist) {
        const artistName = mArtist ? mArtist[1].trim() : '';
        const title = mTitle ? mTitle[1].trim() : '';
        const price = mPrice ? Math.round(parseFloat(mPrice[1])) : null;
        const phaseName = mPrice && mPrice[2] ? mPrice[2].trim() : '';
        const date = mDate ? mDate[1].trim() : '';
        let artistHomepage = '';
        document.querySelectorAll('a[href*="/users/"]').forEach((a) => {
          if (artistName && (a.innerText || '').includes(artistName)) {
            artistHomepage = a.href.split('?')[0];
          }
        });
        upsertRaw({
          orderId: `dom_modal_${artistName}_${price ?? 'na'}_${title.slice(0, 18)}`,
          title,
          artistName,
          artistHomepage,
          price_yuan: price,
          date,
          phaseName,
          fileName: mFile ? mFile[1].trim() : '',
          platform: '米画师',
        });
      }
    }
    updateBadge();
  };

  const apiMetaMap = new Map();

  window.addEventListener('message', (ev) => {
    if (ev.source !== window || !ev.data) return;
    if (ev.data.source === 'GAOCANG_MHS_API_META' && ev.data.url) {
      const prev = apiMetaMap.get(ev.data.url) || { url: ev.data.url, calls: 0, total: 0, priced: 0 };
      prev.calls += 1;
      prev.total += ev.data.total || 0;
      prev.priced += ev.data.priced || 0;
      apiMetaMap.set(ev.data.url, prev);
      return;
    }
    if (ev.data.source === 'GAOCANG_MHS_PROGRESS') {
      const btn = badgeEl && badgeEl.querySelector('#gc-mhs-history');
      if (!btn) return;
      if (ev.data.status === 'running') {
        btn.textContent = `⏹ 拉取 ${ev.data.ym}...`;
        btn.style.background = '#3A2E1E';
        btn.style.borderColor = '#F2B45E';
      } else if (ev.data.status === 'done') {
        btn.textContent = ev.data.stopped ? `已停止 (${ev.data.monthsDone}月)` : `✓ 已补齐 (${ev.data.monthsDone}月)`;
        btn.style.background = '#1E3A2F';
        btn.style.borderColor = '#5BC8A8';
        setTimeout(() => {
          btn.textContent = '拉取全历史含价';
          btn.style.background = '#2E2923';
          btn.style.borderColor = '#C97A24';
        }, 4000);
      } else if (ev.data.status === 'error') {
        btn.textContent = ev.data.message || '拉取失败';
        btn.style.background = '#4A2222';
        setTimeout(() => {
          btn.textContent = '拉取全历史含价';
          btn.style.background = '#2E2923';
          btn.style.borderColor = '#C97A24';
        }, 4000);
      }
      return;
    }
    if (ev.data.source !== 'GAOCANG_MHS_BRIDGE') return;
    for (const o of ev.data.orders || []) {
      upsertRaw(o);
    }
    updateBadge();
  });

  const mountUi = () => {
    if (document.getElementById('gc-mhs-floating')) return;
    const box = document.createElement('div');
    box.id = 'gc-mhs-floating';
    box.style.cssText = 'position:fixed;right:18px;bottom:22px;z-index:2147483647;background:#1F1C18;color:#F6F3EE;padding:10px 14px;border-radius:12px;box-shadow:0 6px 24px rgba(0,0,0,0.38);font-family:system-ui,sans-serif;font-size:12.5px;display:flex;align-items:center;gap:8px;border:1px solid #C97A24;';
    box.innerHTML = `
      <span style="font-weight:700;color:#F2B45E;">稿仓助手</span>
      <span>已累计 <b id="gc-mhs-orders" style="color:#5BC8A8;">0</b> 单 (含价 <b id="gc-mhs-priced" style="color:#F2B45E;">0</b> · <span id="gc-mhs-ms">0</span> 稿 · 跨页记忆)</span>
      <button id="gc-mhs-history" title="按自然月拉取全部历史橱窗与企划单的最终结算价（点击中可随时停止）" style="background:#2E2923;color:#F2B45E;border:1px solid #C97A24;border-radius:6px;padding:4px 8px;cursor:pointer;font-weight:600;font-size:12px;">拉取全历史含价</button>
      <button id="gc-mhs-scan" style="background:#2E2923;color:#F6F3EE;border:1px solid #5B544B;border-radius:6px;padding:4px 8px;cursor:pointer;font-size:12px;">扫弹窗</button>
      <button id="gc-mhs-copy" style="background:#C97A24;color:#fff;border:none;border-radius:6px;padding:4px 10px;cursor:pointer;font-weight:600;font-size:12px;">复制给稿仓</button>
      <button id="gc-mhs-clear" title="清空跨页累计缓存" style="background:transparent;color:#9BA3B5;border:none;cursor:pointer;font-size:12px;padding:2px 4px;">清空</button>
    `;
    document.body.appendChild(box);
    badgeEl = box;

    box.querySelector('#gc-mhs-history').addEventListener('click', () => {
      window.postMessage({ source: 'GAOCANG_MHS_CMD', cmd: 'FETCH_ALL_HISTORY' }, '*');
    });
    box.querySelector('#gc-mhs-scan').addEventListener('click', () => {
      scanDomFallback();
    });
    box.querySelector('#gc-mhs-clear').addEventListener('click', () => {
      rawStore.clear();
      try { window.localStorage.removeItem(STORAGE_KEY); } catch (_) {}
      updateBadge();
    });
    box.querySelector('#gc-mhs-copy').addEventListener('click', async () => {
      if (rawStore.size === 0) scanDomFallback();
      const arr = Array.from(rawStore.values());
      const json = JSON.stringify(arr, null, 2);
      await navigator.clipboard.writeText(json);
      const btn = box.querySelector('#gc-mhs-copy');
      const old = btn.textContent;
      btn.textContent = `✓ 已复制 ${arr.length} 条记录`;
      setTimeout(() => { btn.textContent = old; }, 2600);
    });
    updateBadge();
  };

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', mountUi);
  } else {
    mountUi();
  }
})();
