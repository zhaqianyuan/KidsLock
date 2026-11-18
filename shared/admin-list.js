(function (global) {
  'use strict';


  function fillSelect(id, values, allText, current, labelFn) {
    var sel = document.getElementById(id);
    if (!sel) return;
    sel.innerHTML = '<option value="">' + allText + '</option>';
    values.forEach(function (v) {
      var o = document.createElement('option');
      o.value = v;
      o.textContent = labelFn ? labelFn(v) : v;
      sel.appendChild(o);
    });
    sel.value = current || '';
    sel.classList.toggle('active', current !== '' && current != null);
  }

  function initFilters(o) {
    o = o || {};
    var data = o.data || {};
    var f = o.filters;
    var qs = data.questions || [];
    var subjects = (data.subjects || []).map(function (s) { return s.name; });
    qs.forEach(function (q) { if (q.subject && subjects.indexOf(q.subject) < 0) subjects.push(q.subject); });

    fillSelect('filterSubject', subjects, '全部学科', f.subject);
    fillSelect('filterGrade', Array.from(new Set(qs.map(function (q) { return q.grade; }))).filter(function (v) { return v != null; }).sort(function (a, b) { return a - b; }), '全部年级', f.grade);
    var types = ['choice', 'bool'];
    qs.forEach(function (q) { if (q.type && types.indexOf(q.type) < 0) types.push(q.type); });
    fillSelect('filterType', types, '全部题型', f.type, function (v) { return (o.typeLabel || {})[v] || v; });
    fillSelect('filterUnit', Array.from(new Set(qs.map(function (q) { return q.unit; }).filter(Boolean))).sort(function (a, b) { return String(a).localeCompare(String(b), 'zh'); }), '全部单元', f.unit);
    fillSelect('filterKnowledge', Array.from(new Set(qs.map(function (q) { return q.knowledge; }).filter(Boolean))).sort(function (a, b) { return String(a).localeCompare(String(b), 'zh'); }), '全部知识点', f.knowledge);

    var dup = document.getElementById('filterDup');
    if (dup) { dup.value = f.dup || ''; dup.classList.toggle('active', !!f.dup); }

    ['filterSubject', 'filterGrade', 'filterType', 'filterUnit', 'filterKnowledge', 'filterDup'].forEach(function (id) {
      var el = document.getElementById(id);
      if (!el) return;
      el.onchange = function () {
        var v = el.value;
        f[id.replace('filter', '').toLowerCase()] = v;
        el.classList.toggle('active', v !== '');
        if (o.onChange) o.onChange();
      };
    });

    var clear = document.getElementById('clearFiltersBtn');
    if (clear) {
      clear.onclick = function () {
        Object.keys(f).forEach(function (k) { f[k] = ''; });
        ['filterSubject', 'filterGrade', 'filterType', 'filterUnit', 'filterKnowledge', 'filterDup'].forEach(function (id) {
          var el = document.getElementById(id);
          if (el) { el.value = ''; el.classList.remove('active'); }
        });
        if (o.onChange) o.onChange();
      };
    }
  }


  async function load(adapter, opts) {
    opts = opts || {};
    try {
      return await adapter.load();
    } catch (e) {
      var msg = global.AdminCommon ? global.AdminCommon.errorText(e) : (e && e.message ? e.message : '加载失败');
      if (global.AdminShell) {
        global.AdminShell.setStatus('error', '加载失败');
        global.AdminShell.showPageWarn('加载失败：' + msg);
        global.AdminShell.toast('加载失败：' + msg, true);
      }
      if (opts.onError) opts.onError(e);
      return null;
    }
  }


  async function remove(opts) {
    try {
      await opts.adapter.deleteQuestions(opts.ids, opts.bank);
      if (opts.reload) await opts.reload();
      if (opts.success) opts.success();
      return true;
    } catch (e) {
      var msg = global.AdminCommon ? global.AdminCommon.errorText(e) : (e && e.message ? e.message : '删除失败');
      if (global.AdminShell) {
        global.AdminShell.setStatus('error', msg);
        global.AdminShell.showPageWarn(msg);
        global.AdminShell.toast(msg, true);
      }
      if (opts.onError) opts.onError(e);
      return false;
    }
  }


  async function saveQuestion(opts) {
    try {
      await opts.adapter.saveQuestion(opts.question, opts.bank);
      if (opts.reload) await opts.reload();
      if (global.AdminShell) global.AdminShell.setStatus('saved', '已保存');
      if (opts.success) opts.success();
      return true;
    } catch (e) {
      if (global.AdminShell) global.AdminShell.setStatus('error', global.AdminCommon ? global.AdminCommon.errorText(e) : (e && e.message ? e.message : '保存失败'));
      throw e;
    }
  }

  function render(opts) {
    var list = opts.list || [];
    var total = opts.total || 0;
    var selected = opts.selected || new Set();
    var tableBox = opts.tableBox;
    var statsText = opts.statsText;

    if (statsText) {
      statsText.innerHTML = global.AdminCore.statsHtml({
        total: total,
        shown: list.length,
        hasFilter: opts.hasFilter,
        totalBad: opts.totalBad,
        totalDup: opts.totalDup
      });
    }

    if (!tableBox) return;

    if (list.length === 0) {
      tableBox.innerHTML = global.AdminCore.emptyHtml(opts.hasFilter);
      return;
    }

    tableBox.innerHTML = global.AdminCore.tableHtml(list, {
      selected: selected,
      isDup: opts.isDup,
      typeLabel: opts.typeLabel,
      appEligible: opts.appEligible,
      answerProblem: opts.answerProblem,
      esc: opts.esc,
      attr: opts.attr
    });

    tableBox.querySelectorAll('.rowCk').forEach(function (c) {
      c.onchange = function () {
        if (c.checked) selected.add(c.dataset.id);
        else selected.delete(c.dataset.id);
        if (opts.onSelectionChange) opts.onSelectionChange();
      };
    });
    tableBox.querySelectorAll('.editBtn').forEach(function (b) {
      b.onclick = function () { if (opts.onEdit) opts.onEdit(b.dataset.id); };
    });
    tableBox.querySelectorAll('.delBtn').forEach(function (b) {
      b.onclick = function () { if (opts.onDelete) opts.onDelete(b.dataset.id); };
    });

    var all = tableBox.querySelectorAll('.rowCk');
    var selAll = tableBox.querySelector('#selAll');
    if (selAll) {
      selAll.checked = all.length > 0 && Array.from(all).every(function (c) { return c.checked; });
      selAll.onchange = function () {
        all.forEach(function (c) {
          c.checked = selAll.checked;
          if (c.checked) selected.add(c.dataset.id);
          else selected.delete(c.dataset.id);
        });
        if (opts.onSelectionChange) opts.onSelectionChange();
      };
    }
    if (opts.onSelectionChange) opts.onSelectionChange();
  }

  global.AdminList = { load: load, saveQuestion: saveQuestion, render: render, initFilters: initFilters, remove: remove };
})(window);
