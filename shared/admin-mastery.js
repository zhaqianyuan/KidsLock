(function (global) {
  'use strict';

  var TEXT = {
    loading: '加载中...',
    empty: '暂无掌握度数据（孩子答题后自动生成）',
    emptyId: '(空ID)',
    resetChild: '清空该孩子掌握度',
    title: '掌握度数据',
    refresh: '刷新',
    resetAll: '清空全部',
    close: '关闭',
    noData: '今日暂无答题数据',
    clearedChild: '已清空该孩子掌握度',
    failed: '操作失败: ',
    clearAllConfirm: '确定清空所有孩子的掌握度数据吗？此操作不可撤销！',
    clearAllAgain: '再次确认：清空后所有答题记录将丢失。继续？',
    clearedAll: '已清空全部掌握度'
  };

  function csrfHeaders() {
    var headers = {'Content-Type': 'application/json'};
    var token = global.Common && global.Common.csrfToken ? global.Common.csrfToken() : '';
    if (token) headers['X-CSRF-Token'] = token;
    return headers;
  }

  var masteryModal = null, masteryBody = null, masteryPath = null, masteryBtn = null;

  function masteryColor(v){ if(v>=0.8) return '#4caf7d'; if(v>=0.6) return '#8fbe4a'; if(v>=0.4) return '#e6b23c'; return '#e07a5f'; }
  async function openMastery(){ masteryModal.classList.add('active'); await loadMastery(); }
  async function loadMastery(){
    masteryBody.innerHTML = '<div class="m-empty"><i class="fas fa-spinner fa-spin"></i> ' + TEXT.loading + '</div>';
    try{
      const r = await fetch('/api/mastery', {cache:'no-store'});
      const j = await r.json();
      if(!r.ok) throw new Error(j.error || ('HTTP '+r.status));
      masteryPath.textContent = j.path || '';
      renderMastery(j.mastery || {}, j.all_knowledge || [], j.stats || {}, j.today || '');
    }catch(e){
      masteryBody.innerHTML = `<div class="m-empty" style="color:#b13e3e"><i class="fas fa-exclamation-triangle"></i> 加载失败：${AdminCommon.escapeHtml(e.message)}</div>`;
    }
  }
  function renderMastery(mastery, allKnowledge, stats, today){
    const kids = Object.keys(mastery).sort();
    if(kids.length === 0){
      masteryBody.innerHTML = '<div class="m-empty"><i class="fas fa-user-slash"></i> ' + TEXT.empty + '</div>';
      return;
    }
    const legend = `<div class="m-legend">
      <span><i style="background:#4caf7d"></i> 熟练 ≥80%</span>
      <span><i style="background:#8fbe4a"></i> 较好 60-79%</span>
      <span><i style="background:#e6b23c"></i> 一般 40-59%</span>
      <span><i style="background:#e07a5f"></i> 薄弱 &lt;40%</span>
      <span><i style="background:#e6eef5"></i> 未练习</span>
    </div>`;
    const knownSet = new Set(allKnowledge);
    Object.values(mastery).forEach(m=>Object.keys(m||{}).forEach(k=>knownSet.add(k)));
    const allKeys = Array.from(knownSet).sort();

    let h = legend;
    kids.forEach(cid=>{
      const m = mastery[cid] || {};
      const vals = Object.values(m).filter(v=>typeof v === 'number');
      const avg = vals.length ? vals.reduce((a,b)=>a+b,0)/vals.length : 0;
      const safeId = AdminCommon.escapeAttr(cid);
      const st = ((stats[cid] || {})[today]) || null;
      const todayLine = st
        ? `今日答题 ${st.answered || 0} 题 · 对 ${st.correct || 0} · 错 ${st.wrong || 0} · 锁屏 ${st.lock_rounds || 0} 轮 / 主动 ${st.practice_rounds || 0} 轮`
        : TEXT.noData;
      h += `<details class="m-child">
        <summary class="m-child-head">
          <div class="m-child-summary">
            <div class="m-child-info">
              <div class="m-child-name"><span class="dot"></span>${AdminCommon.escapeHtml(cid || TEXT.emptyId)}</div>
              <div class="m-child-meta">
                <div class="m-child-progress">已练习 ${vals.length} 个知识点 / 题库共 ${allKeys.length} 个</div>
                <div class="m-child-today">${todayLine}</div>
              </div>
            </div>
            <div class="m-child-side">
              <span class="m-avg">平均 ${(avg*100).toFixed(0)}%</span>
              <div class="m-child-actions">
                <button class="icon-btn danger resetChildBtn" data-cid="${safeId}" title="' + TEXT.resetChild + '"><i class="fas fa-trash-can"></i></button>
              </div>
            </div>
          </div>
        </summary>
        <div class="m-list">`;
      allKeys.forEach(k=>{
        const v = typeof m[k] === 'number' ? m[k] : null;
        const pct = v == null ? 0 : Math.round(v*100);
        const color = v == null ? '#e6eef5' : masteryColor(v);
        const label = v == null ? `<span class="untrained">${AdminCommon.escapeHtml(k)}（未练习）</span>` : AdminCommon.escapeHtml(k);
        const valText = v == null ? '—' : pct + '%';
        h += `<div class="m-row">
          <div class="m-k" title="${AdminCommon.escapeAttr(k)}">${label}</div>
          <div class="m-bar"><i style="width:${v==null?0:pct}%;background:${color}"></i></div>
          <div class="m-val" style="color:${v==null?'#a8bccb':'#1e4a62'}">${valText}</div>
        </div>`;
      });
      h += `</div></details>`;
    });
    masteryBody.innerHTML = h;
    document.querySelectorAll('.resetChildBtn').forEach(btn=>{
      btn.addEventListener('click', (e)=>{
        e.preventDefault(); e.stopPropagation();
        resetMasteryChild(btn.dataset.cid);
      });
    });
  }
  async function resetMasteryChild(cid){
    if(!confirm(`确定清空孩子「${cid}」的全部掌握度吗？此操作不可撤销。`)) return;
    try{
      const r = await fetch('/api/mastery/reset', {method:'POST', headers: csrfHeaders(), body: JSON.stringify({child_id: cid})});
      const j = await r.json().catch(()=>({}));
      if(!r.ok || !j.ok) throw new Error(j.error || ('HTTP '+r.status));
      AdminShell.toast(TEXT.clearedChild); await loadMastery();
    }catch(e){ AdminShell.toast(TEXT.failed + e.message, true); }
  }
  async function resetMasteryAll(){
    if(!confirm(TEXT.clearAllConfirm)) return;
    if(!confirm(TEXT.clearAllAgain)) return;
    try{
      const r = await fetch('/api/mastery/reset', {method:'POST', headers: csrfHeaders(), body: JSON.stringify({all: true})});
      const j = await r.json().catch(()=>({}));
      if(!r.ok || !j.ok) throw new Error(j.error || ('HTTP '+r.status));
      AdminShell.toast(TEXT.clearedAll); await loadMastery();
    }catch(e){ AdminShell.toast(TEXT.failed + e.message, true); }
  }


  function createModal() {
    if (document.getElementById('masteryModal')) return;
    var html = '' +
      '<div class="modal" id="masteryModal">' +
      '<div class="modal-box" style="max-width:900px">' +
      '<h2><i class="fas fa-chart-simple"></i> ' + TEXT.title +
      '<span style="margin-left:auto;font-size:12px;font-weight:400;color:#7f9eb3;word-break:break-all" id="masteryPath"></span>' +
      '</h2>' +
      '<div style="display:flex;gap:10px;flex-wrap:wrap;margin-bottom:16px">' +
      '<button id="masteryRefreshBtn" type="button" style="padding:7px 14px;font-size:13px"><i class="fas fa-rotate"></i> ' + TEXT.refresh + '</button>' +
      '<button id="masteryResetAllBtn" type="button" class="danger" style="padding:7px 14px;font-size:13px"><i class="fas fa-trash-can"></i> ' + TEXT.resetAll + '</button>' +
      '</div>' +
      '<div id="masteryBody" style="min-height:120px"></div>' +
      '<div class="modal-acts"><button type="button" id="masteryCloseBtn">' + TEXT.close + '</button></div>' +
      '</div></div>';
    document.body.insertAdjacentHTML('beforeend', html);
  }

  function init() {
    createModal();
    masteryModal = document.getElementById('masteryModal');
    masteryBody = document.getElementById('masteryBody');
    masteryPath = document.getElementById('masteryPath');
    masteryBtn = document.getElementById('masteryBtn');
    if (masteryBtn) masteryBtn.onclick = openMastery;
    var close = document.getElementById('masteryCloseBtn');
    if (close) close.onclick = function () { masteryModal.classList.remove('active'); };
    var refresh = document.getElementById('masteryRefreshBtn');
    if (refresh) refresh.onclick = loadMastery;
    var reset = document.getElementById('masteryResetAllBtn');
    if (reset) reset.onclick = resetMasteryAll;
    if (masteryModal) {
      masteryModal.addEventListener('click', function (e) {
        if (e.target === masteryModal) masteryModal.classList.remove('active');
      });
    }
  }

  global.AdminMastery = { init: init };
})(window);
