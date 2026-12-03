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
    clearedAll: '已清空全部掌握度',
    legendExcellent: '熟练 ≥80%',
    legendGood: '较好 60-79%',
    legendFair: '一般 40-59%',
    legendWeak: '薄弱 <40%',
    legendNone: '未练习',
    progress: '已练习 {0} 个知识点 / 题库共 {1} 个',
    todayLine: '今日答题 {0} 题 · 对 {1} · 错 {2} · 锁屏 {3} 轮 / 主动 {4} 轮',
    avgText: '平均 {0}%',
    untrainedSuffix: '（未练习）',
    loadFailed: '加载失败：{0}',
    resetChildConfirm: '确定清空孩子「{0}」的全部掌握度吗？此操作不可撤销。'
  };

  function fill(tpl, values) {
    return String(tpl).replace(/\{(\d+)\}/g, function (m, i) {
      return values[i] == null ? '' : values[i];
    });
  }

  var masteryModal = null, masteryBody = null, masteryPath = null, masteryBtn = null;
  var C = global.AdminCommon;

  function csrfHeaders() {
    var headers = {'Content-Type': 'application/json'};
    var token = global.Common && global.Common.csrfToken ? global.Common.csrfToken() : '';
    if (token) headers['X-CSRF-Token'] = token;
    return headers;
  }

  function levelClass(v) {
    if (v == null) return 'lv-none';
    if (v >= 0.8) return 'lv-excellent';
    if (v >= 0.6) return 'lv-good';
    if (v >= 0.4) return 'lv-fair';
    return 'lv-weak';
  }

  function statusBox(iconClass, text, extraClass) {
    var box = document.createElement('div');
    box.className = 'm-empty' + (extraClass ? ' ' + extraClass : '');
    var icon = document.createElement('i');
    icon.className = iconClass;
    box.appendChild(icon);
    box.appendChild(document.createTextNode(' ' + text));
    return box;
  }

  function setBody(node) {
    if (!masteryBody) return;
    masteryBody.textContent = '';
    masteryBody.appendChild(node);
  }

  async function openMastery() {
    if (!masteryModal) return;
    masteryModal.classList.add('active');
    await loadMastery();
  }

  async function loadMastery() {
    setBody(statusBox('fas fa-spinner fa-spin', TEXT.loading));
    try {
      var r = await fetch('/api/mastery', { cache: 'no-store' });
      var j = await r.json();
      if (!r.ok) throw new Error(j.error || ('HTTP ' + r.status));
      masteryPath.textContent = j.path || '';
      renderMastery(j.mastery || {}, j.all_knowledge || [], j.stats || {}, j.today || '');
    } catch (e) {
      setBody(statusBox('fas fa-exclamation-triangle', fill(TEXT.loadFailed, [e.message]), 'm-empty-error'));
    }
  }

  function renderMastery(mastery, allKnowledge, stats, today) {
    var kids = Object.keys(mastery).sort();
    if (!kids.length) {
      setBody(statusBox('fas fa-user-slash', TEXT.empty));
      return;
    }
    var knownSet = new Set(allKnowledge || []);
    Object.keys(mastery).forEach(function (cid) {
      Object.keys(mastery[cid] || {}).forEach(function (k) { knownSet.add(k); });
    });
    var allKeys = Array.from(knownSet).sort();

    var frag = document.createDocumentFragment();
    var legend = C.cloneTpl('masteryLegendTpl');
    if (legend) {
      C.applyText(legend, TEXT);
      frag.appendChild(legend);
    }

    kids.forEach(function (cid) {
      var m = mastery[cid] || {};
      var vals = Object.keys(m).map(function (k) { return m[k]; })
        .filter(function (v) { return typeof v === 'number'; });
      var avg = vals.length ? vals.reduce(function (a, b) { return a + b; }, 0) / vals.length : 0;
      var st = (stats[cid] || {})[today] || null;
      var child = C.cloneTpl('masteryChildTpl');
      if (!child) return;
      C.applyText(child, TEXT);
      child.querySelector('[data-field="name"]').textContent = cid || TEXT.emptyId;
      child.querySelector('[data-field="progress"]').textContent = fill(TEXT.progress, [vals.length, allKeys.length]);
      child.querySelector('[data-field="today"]').textContent = st
        ? fill(TEXT.todayLine, [st.answered || 0, st.correct || 0, st.wrong || 0,
          st.lock_rounds || 0, st.practice_rounds || 0])
        : TEXT.noData;
      child.querySelector('[data-field="avg"]').textContent = fill(TEXT.avgText, [(avg * 100).toFixed(0)]);
      child.querySelector('.resetChildBtn').onclick = function (e) {
        e.preventDefault();
        e.stopPropagation();
        resetMasteryChild(cid);
      };
      var list = child.querySelector('[data-field="list"]');
      allKeys.forEach(function (k) {
        var v = typeof m[k] === 'number' ? m[k] : null;
        var pct = v == null ? 0 : Math.round(v * 100);
        var row = C.cloneTpl('masteryRowTpl');
        if (!row) return;
        var keyEl = row.querySelector('[data-field="key"]');
        keyEl.setAttribute('title', k);
        if (v == null) {
          var span = document.createElement('span');
          span.className = 'untrained';
          span.textContent = k + TEXT.untrainedSuffix;
          keyEl.appendChild(span);
        } else {
          keyEl.textContent = k;
        }
        var bar = row.querySelector('[data-field="bar"]');
        bar.className = levelClass(v);
        bar.style.width = pct + '%';
        var valEl = row.querySelector('[data-field="value"]');
        if (v == null) {
          valEl.className = 'm-val m-val-empty';
          valEl.textContent = '—';
        } else {
          valEl.textContent = pct + '%';
        }
        list.appendChild(row);
      });
      frag.appendChild(child);
    });
    masteryBody.textContent = '';
    masteryBody.appendChild(frag);
  }

  async function resetMasteryChild(cid) {
    if (!confirm(fill(TEXT.resetChildConfirm, [cid]))) return;
    try {
      var r = await fetch('/api/mastery/reset', {
        method: 'POST', headers: csrfHeaders(), body: JSON.stringify({ child_id: cid })
      });
      var j = await r.json().catch(function () { return {}; });
      if (!r.ok || !j.ok) throw new Error(j.error || ('HTTP ' + r.status));
      AdminShell.toast(TEXT.clearedChild);
      await loadMastery();
    } catch (e) {
      AdminShell.toast(TEXT.failed + e.message, true);
    }
  }

  async function resetMasteryAll() {
    if (!confirm(TEXT.clearAllConfirm)) return;
    if (!confirm(TEXT.clearAllAgain)) return;
    try {
      var r = await fetch('/api/mastery/reset', {
        method: 'POST', headers: csrfHeaders(), body: JSON.stringify({ all: true })
      });
      var j = await r.json().catch(function () { return {}; });
      if (!r.ok || !j.ok) throw new Error(j.error || ('HTTP ' + r.status));
      AdminShell.toast(TEXT.clearedAll);
      await loadMastery();
    } catch (e) {
      AdminShell.toast(TEXT.failed + e.message, true);
    }
  }

  function init() {
    if (!masteryModal) {
      masteryModal = C.cloneTpl('masteryModalTpl');
      if (!masteryModal) return;
      C.applyText(masteryModal, TEXT);
      document.body.appendChild(masteryModal);
      masteryBody = masteryModal.querySelector('#masteryBody');
      masteryPath = masteryModal.querySelector('#masteryPath');
      masteryModal.querySelector('#masteryCloseBtn').onclick = function () {
        masteryModal.classList.remove('active');
      };
      masteryModal.querySelector('#masteryRefreshBtn').onclick = loadMastery;
      masteryModal.querySelector('#masteryResetAllBtn').onclick = resetMasteryAll;
      masteryModal.addEventListener('click', function (e) {
        if (e.target === masteryModal) masteryModal.classList.remove('active');
      });
    }
    masteryBtn = document.getElementById('masteryBtn');
    if (masteryBtn) masteryBtn.onclick = openMastery;
  }

  global.AdminMastery = { init: init };
})(window);
