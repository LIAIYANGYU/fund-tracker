'use strict';

// context-path 兼容：项目部署在 /fund 下
const BASE = (function () {
    const p = window.location.pathname;
    const i = p.indexOf('/index.html');
    return i >= 0 ? p.substring(0, i) : (p.endsWith('/') ? p.slice(0, -1) : p);
})();
const API = BASE + '/api';

let holdings = [];
let chart = null;

// ---------- 工具 ----------
function fmtMoney(v) {
    if (v == null) v = 0;
    return '¥' + Number(v).toLocaleString('zh-CN', {minimumFractionDigits: 2, maximumFractionDigits: 2});
}
function fmtNum(v, d) {
    if (v == null) v = 0;
    return Number(v).toLocaleString('zh-CN', {minimumFractionDigits: d, maximumFractionDigits: d});
}
function colorClass(v) {
    v = Number(v || 0);
    return v > 0 ? 'up' : (v < 0 ? 'down' : 'flat');
}
function signed(v, digits, suffix) {
    const n = Number(v || 0);
    return (n > 0 ? '+' : '') + n.toFixed(digits == null ? 2 : digits) + (suffix || '');
}
async function api(path, options) {
    const res = await fetch(API + path, options);
    const json = await res.json();
    return json;
}
function esc(s) {
    if (s == null) return '';
    return String(s).replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
}

// ---------- 加载数据 ----------
async function loadAll() {
    try {
        const [hRes, sRes, ocrRes] = await Promise.all([
            api('/holdings'), api('/summary'), api('/ocr/status')
        ]);
        holdings = hRes.data || [];
        renderHoldings();
        renderSummary(sRes.data || {});
        renderFundSelect();
        updateOcrEntry(ocrRes.data || {});
        if (holdings.length) loadChart(holdings[0].fundCode);
    } catch (e) {
        document.getElementById('holding-body').innerHTML =
            '<tr><td colspan="10" class="empty">加载失败，请确认服务已启动：' + esc(e.message) + '</td></tr>';
    }
}

function renderSummary(s) {
    document.getElementById('sum-cost').textContent = fmtMoney(s.totalCost);
    document.getElementById('sum-value').textContent = fmtMoney(s.totalValue);
    const profitEl = document.getElementById('sum-profit');
    profitEl.textContent = fmtMoney(s.totalProfit);
    profitEl.className = 'card-value ' + colorClass(s.totalProfit);
    const rateEl = document.getElementById('sum-rate');
    rateEl.textContent = signed(s.totalRate, 2, '%');
    rateEl.className = 'card-sub ' + colorClass(s.totalRate);
    const dayEl = document.getElementById('sum-day');
    dayEl.textContent = fmtMoney(s.totalDayProfit);
    dayEl.className = 'card-value ' + colorClass(s.totalDayProfit);

    const badge = document.getElementById('market-status');
    if (s.tradingTime) {
        badge.textContent = '● 盘中估值中';
        badge.className = 'badge';
    } else {
        badge.textContent = '○ 已休市 · 官方净值';
        badge.className = 'badge closed';
    }
    document.getElementById('footnote').textContent =
        '更新于 ' + (s.updateTime ? new Date(s.updateTime).toLocaleString('zh-CN') : '--')
        + ' · 有效行情 ' + (s.validCount || 0) + '/' + (s.holdingCount || 0)
        + ' · 盘中估值仅供参考，最终以官方净值为准';
}

function renderHoldings() {
    const tbody = document.getElementById('holding-body');
    if (!holdings.length) {
        tbody.innerHTML = '<tr><td colspan="10" class="empty">暂无持仓，点击右上角「新增持仓」或「图片识别持仓」开始</td></tr>';
        return;
    }
    tbody.innerHTML = holdings.map(h => {
        const navTag = h.navType === 'estimate'
            ? '<span class="tag tag-estimate">盘中估值</span>'
            : h.navType === 'official'
                ? '<span class="tag tag-official">官方净值</span>'
                : '<span class="tag tag-unavailable">暂无行情</span>';
        return '<tr>' +
            '<td><div class="fund-cell"><span class="fund-name">' + esc(h.fundName || '—') + '</span>' +
            '<span class="fund-code">' + esc(h.fundCode) + '</span></div></td>' +
            '<td class="num">' + fmtNum(h.shares, 2) + '</td>' +
            '<td class="num">' + fmtNum(h.costPrice, 4) + '</td>' +
            '<td class="num">' + (h.currentNav != null ? fmtNum(h.currentNav, 4) : '—') + '</td>' +
            '<td class="num">' + fmtMoney(h.marketValue) + '</td>' +
            '<td class="num ' + colorClass(h.profit) + '">' + (h.marketValue != null ? fmtMoney(h.profit) : '—') + '</td>' +
            '<td class="num ' + colorClass(h.profitRate) + '">' + (h.profitRate != null ? signed(h.profitRate, 2, '%') : '—') + '</td>' +
            '<td class="num ' + colorClass(h.dayProfit) + '">' + (h.dayProfit != null ? signed(h.dayProfit, 2) : '—') + '</td>' +
            '<td>' + navTag + '</td>' +
            '<td class="ops">' +
            '<button class="op-btn" onclick="openEdit(' + h.id + ')">编辑</button>' +
            '<button class="op-btn danger" onclick="delHolding(' + h.id + ')">删除</button>' +
            '</td></tr>';
    }).join('');
}

// ---------- 新增/编辑弹窗 ----------
function openAdd() {
    document.getElementById('modal-title').textContent = '新增持仓';
    document.getElementById('f-id').value = '';
    document.getElementById('f-code').value = '';
    document.getElementById('f-code').disabled = false;
    document.getElementById('f-name').value = '';
    document.getElementById('shares').value = '';
    document.getElementById('cost').value = '';
    document.getElementById('buy-date').value = '';
    document.getElementById('remark').value = '';
    document.getElementById('quote-preview').textContent = '';
    document.getElementById('modal-error').textContent = '';
    document.getElementById('modal').classList.remove('hidden');
}
function openEdit(id) {
    const h = holdings.find(x => x.id === id);
    if (!h) return;
    document.getElementById('modal-title').textContent = '编辑持仓';
    document.getElementById('f-id').value = h.id;
    document.getElementById('f-code').value = h.fundCode;
    document.getElementById('f-code').disabled = true;
    document.getElementById('f-name').value = h.fundName || '';
    document.getElementById('shares').value = h.shares;
    document.getElementById('cost').value = h.costPrice;
    document.getElementById('buy-date').value = h.buyDate || '';
    document.getElementById('remark').value = h.remark || '';
    document.getElementById('quote-preview').textContent = '';
    document.getElementById('modal-error').textContent = '';
    document.getElementById('modal').classList.remove('hidden');
}
function closeModal() { document.getElementById('modal').classList.add('hidden'); }

// 输入基金代码后预览名称
let previewTimer = null;
document.getElementById('f-code').addEventListener('input', function () {
    clearTimeout(previewTimer);
    const code = this.value.trim();
    if (!/^\d{6}$/.test(code)) { document.getElementById('quote-preview').textContent = ''; return; }
    previewTimer = setTimeout(async () => {
        try {
            const r = await api('/quote/' + code);
            if (r.data && r.data.success) {
                document.getElementById('f-name').value = r.data.fundName || '';
                document.getElementById('quote-preview').textContent =
                    (r.data.navType === 'estimate' ? '估值 ' : '净值 ') + (r.data.displayNav || '—')
                    + ' · ' + (r.data.source || '');
            }
        } catch (e) {}
    }, 400);
});

async function saveHolding() {
    const err = document.getElementById('modal-error');
    const code = document.getElementById('f-code').value.trim();
    const shares = document.getElementById('shares').value;
    const cost = document.getElementById('cost').value;
    if (!/^\d{6}$/.test(code)) { err.textContent = '请输入 6 位基金代码'; return; }
    if (!shares || Number(shares) <= 0) { err.textContent = '请输入有效份额'; return; }
    if (!cost || Number(cost) <= 0) { err.textContent = '请输入有效成本价'; return; }
    const payload = {
        id: document.getElementById('f-id').value || null,
        fundCode: code,
        fundName: document.getElementById('f-name').value.trim(),
        shares: Number(shares),
        costPrice: Number(cost),
        buyDate: document.getElementById('buy-date').value || null,
        remark: document.getElementById('remark').value.trim()
    };
    try {
        const r = await api('/holding', {
            method: 'POST',
            headers: {'Content-Type': 'application/json'},
            body: JSON.stringify(payload)
        });
        if (r.code === 0) { closeModal(); loadAll(); }
        else err.textContent = r.message || '保存失败';
    } catch (e) { err.textContent = '保存失败：' + e.message; }
}

async function delHolding(id) {
    if (!confirm('确定删除这条持仓吗？')) return;
    await api('/holding/' + id, {method: 'DELETE'});
    loadAll();
}

// ---------- 走势图 ----------
function renderFundSelect() {
    const sel = document.getElementById('chart-fund-select');
    sel.innerHTML = holdings.map(h =>
        '<option value="' + esc(h.fundCode) + '">' + esc(h.fundName || h.fundCode) + '</option>'
    ).join('');
}
document.getElementById('chart-fund-select').addEventListener('change', function () {
    loadChart(this.value);
});
async function loadChart(code) {
    if (!code) return;
    try {
        const r = await api('/nav/' + code + '?days=60');
        const list = r.data || [];
        if (!list.length) {
            if (chart) chart.clear();
            return;
        }
        if (!chart) chart = echarts.init(document.getElementById('nav-chart'));
        const dates = list.map(x => x.navDate);
        const vals = list.map(x => x.unitNav);
        chart.setOption({
            tooltip: {trigger: 'axis'},
            grid: {left: 50, right: 20, top: 30, bottom: 30},
            xAxis: {type: 'category', data: dates, boundaryGap: false},
            yAxis: {type: 'value', scale: true, splitLine: {lineStyle: {color: '#eef1f5'}}},
            series: [{
                name: '单位净值', type: 'line', data: vals, smooth: true,
                symbol: 'none', lineStyle: {width: 2, color: '#2f6bff'},
                areaStyle: {color: 'rgba(47,107,255,0.10)'}
            }]
        }, true);
    } catch (e) {}
}

// ---------- OCR ----------
let ocrItems = [];
function updateOcrEntry(status) {
    const hint = document.getElementById('upload-area').querySelector('.upload-hint');
    if (status.enabled) {
        hint.textContent = '点击选择持仓截图，自动识别基金代码/份额/成本';
        document.getElementById('ocr-status-text').textContent = 'OCR 已就绪';
    } else {
        hint.textContent = 'OCR 未配置密钥 · 点击可查看说明';
        document.getElementById('ocr-status-text').textContent =
            '当前为手动录入模式。如需图片识别，请在配置中填写百度 OCR 密钥。';
    }
}
function openOcr() {
    document.getElementById('ocr-modal').classList.remove('hidden');
    document.getElementById('ocr-result').innerHTML = '';
    document.getElementById('ocr-import').classList.add('hidden');
    ocrItems = [];
}
function closeOcr() { document.getElementById('ocr-modal').classList.add('hidden'); }

document.getElementById('upload-area').addEventListener('click', () => {
    document.getElementById('ocr-file').click();
});
document.getElementById('ocr-file').addEventListener('change', async function () {
    const file = this.files[0];
    if (!file) return;
    const statusText = document.getElementById('ocr-status-text');
    const result = document.getElementById('ocr-result');
    statusText.textContent = '识别中，请稍候…';
    result.innerHTML = '';
    try {
        const fd = new FormData();
        fd.append('file', file);
        const res = await fetch(API + '/ocr', {method: 'POST', body: fd});
        const json = await res.json();
        if (json.code !== 0) { statusText.textContent = json.message; return; }
        const d = json.data || {};
        if (d.enabled === false) {
            statusText.textContent = d.message || 'OCR 未配置';
            return;
        }
        if (!d.success) { statusText.textContent = d.message || '识别失败'; return; }
        ocrItems = d.items || [];
        statusText.textContent = d.message || '';
        if (!ocrItems.length) {
            result.innerHTML = '<div class="empty">未识别到持仓，请尝试更清晰的截图或手动录入</div>';
            return;
        }
        result.innerHTML = ocrItems.map((it, i) =>
            '<div class="ocr-row">' +
            '<input type="checkbox" class="ocr-check" data-i="' + i + '" checked>' +
            '<input type="text" class="ocr-code" data-i="' + i + '" value="' + esc(it.fundCode) + '" placeholder="基金代码">' +
            '<input type="number" class="ocr-shares" data-i="' + i + '" value="' + (it.shares || '') + '" placeholder="份额" style="width:90px">' +
            '<input type="number" class="ocr-cost" data-i="' + i + '" value="' + (it.costPrice || '') + '" placeholder="成本价" style="width:90px">' +
            '</div>' +
            (it.rawLine ? '<div class="ocr-raw">识别原文：' + esc(it.rawLine) + '</div>' : '')
        ).join('');
        document.getElementById('ocr-import').classList.remove('hidden');
    } catch (e) {
        statusText.textContent = '识别失败：' + e.message;
    }
});

async function importOcr() {
    const checks = document.querySelectorAll('.ocr-check:checked');
    let count = 0;
    for (const chk of checks) {
        const i = chk.getAttribute('data-i');
        const code = document.querySelector('.ocr-code[data-i="' + i + '"]').value.trim();
        const shares = document.querySelector('.ocr-shares[data-i="' + i + '"]').value;
        const cost = document.querySelector('.ocr-cost[data-i="' + i + '"]').value;
        if (!/^\d{6}$/.test(code) || !shares || !cost) continue;
        const payload = {fundCode: code, shares: Number(shares), costPrice: Number(cost), fundName: ''};
        const r = await api('/holding', {
            method: 'POST', headers: {'Content-Type': 'application/json'}, body: JSON.stringify(payload)
        });
        if (r.code === 0) count++;
    }
    closeOcr();
    alert('已导入 ' + count + ' 条持仓');
    loadAll();
}

// ---------- 事件绑定 ----------
document.getElementById('btn-refresh').addEventListener('click', loadAll);
document.getElementById('btn-add').addEventListener('click', openAdd);
document.getElementById('modal-close').addEventListener('click', closeModal);
document.getElementById('modal-cancel').addEventListener('click', closeModal);
document.getElementById('modal-save').addEventListener('click', saveHolding);
document.getElementById('btn-ocr').addEventListener('click', openOcr);
document.getElementById('ocr-close').addEventListener('click', closeOcr);
document.getElementById('ocr-cancel').addEventListener('click', closeOcr);
document.getElementById('ocr-import').addEventListener('click', importOcr);
window.addEventListener('resize', () => { if (chart) chart.resize(); });

// 启动
loadAll();
setInterval(loadAll, 60 * 1000); // 每分钟自动刷新
