(function (global) {
  'use strict';

  var TEXT = {
    pageInfo: '第 {0}/{1} 页',
    pageRange: '第 {0}-{1} 题 · 共 {2} 题',
    perPage: '{0} 题/页',
    prevPage: '上一页',
    nextPage: '下一页',
    deleteSelected: '删除选中',
    bankFile: '题库文件：',
    questionsUnit: ' 题 · ',
    subjectsUnit: ' 学科 · ',
    autoSave: '修改立即保存',
    allSubjects: '全部学科',
    allTypes: '全部题型',
    allGrades: '全部年级',
    allUnits: '全部单元',
    allKnowledge: '全部知识点',
    reviewPendingTag: '待复核',
    loadFailed: '加载失败',
    deleteFailed: '删除失败',
    saved: '已保存',
    generatingExcel: '正在生成 Excel 下载...',
    generatingJson: '正在生成 JSON 下载...',
    loaded: '已加载题库',
    updated: '题目已更新',
    added: '题目已新增',
    panelFailed: '面板加载失败'
  };



  function fillSelect(id, values, allText, current, labelFn) {
    var sel = document.getElementById(id);
    if (!sel) return;
    sel.textContent = '';
    var all = document.createElement('option');
    all.value = '';
    all.textContent = allText;
    sel.appendChild(all);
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

    fillSelect('filterSubject', subjects, TEXT.allSubjects, f.subject);
    fillSelect('filterGrade', Array.from(new Set(qs.map(function (q) { return q.grade; }))).filter(function (v) { return v != null; }).sort(function (a, b) { return a - b; }), TEXT.allGrades, f.grade);
    var types = ['choice', 'bool'];
    qs.forEach(function (q) { if (q.type && types.indexOf(q.type) < 0) types.push(q.type); });
    fillSelect('filterType', types, TEXT.allTypes, f.type, function (v) { return (o.typeLabel || {})[v] || v; });
    fillSelect('filterUnit', Array.from(new Set(qs.map(function (q) { return q.unit; }).filter(Boolean))).sort(function (a, b) { return String(a).localeCompare(String(b), 'zh'); }), TEXT.allUnits, f.unit);
    fillSelect('filterKnowledge', Array.from(new Set(qs.map(function (q) { return q.knowledge; }).filter(Boolean))).sort(function (a, b) { return String(a).localeCompare(String(b), 'zh'); }), TEXT.allKnowledge, f.knowledge);

    var dup = document.getElementById('filterDup');
    if (dup) { dup.value = f.dup || ''; dup.classList.toggle('active', !!f.dup); }
    var review = document.getElementById('filterReview');
    if (review) { review.value = f.review || ''; review.classList.toggle('active', !!f.review); }

    ['filterSubject', 'filterGrade', 'filterType', 'filterUnit', 'filterKnowledge', 'filterDup', 'filterReview'].forEach(function (id) {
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
        ['filterSubject', 'filterGrade', 'filterType', 'filterUnit', 'filterKnowledge', 'filterDup', 'filterReview'].forEach(function (id) {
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
      return await adapter.loadBank();
    } catch (e) {
      var msg = global.AdminCommon ? global.AdminCommon.errorText(e) : (e && e.message ? e.message : TEXT.loadFailed);
      if (global.AdminShell) {
        global.AdminShell.showPageWarn(TEXT.loadFailed + '：' + msg);
      }
      if (opts.onError) opts.onError(e);
      return null;
    }
  }


  async function remove(opts) {
    try {
      await opts.adapter.deleteQuestions(opts.ids);
      if (opts.reload) await opts.reload();
      if (opts.success) opts.success();
      return true;
    } catch (e) {
      var msg = global.AdminCommon ? global.AdminCommon.errorText(e) : (e && e.message ? e.message : TEXT.deleteFailed);
      if (global.AdminShell) {
        global.AdminShell.toast(msg, true);
      }
      if (opts.onError) opts.onError(e);
      return false;
    }
  }


  async function saveQuestion(opts) {
    try {
      await opts.adapter.saveQuestion(opts.question);
      if (opts.reload) await opts.reload();
      if (global.AdminShell) global.AdminShell.setStatus('saved', TEXT.saved);
      if (opts.success) opts.success();
      return true;
    } catch (e) {
      throw e;
    }
  }

  function fill(tpl, values) {
    return String(tpl).replace(/\{(\d+)\}/g, function (m, i) { return values[i] == null ? '' : values[i]; });
  }

  var lastOpts = null;
  var page = 1;
  var pageSize = 50;

  function render(opts) {
    lastOpts = opts;
    if (opts.resetPage) page = 1;
    var list = opts.list || [];
    var total = opts.total || 0;
    var totalShown = list.length;
    var pages = Math.max(1, Math.ceil(totalShown / pageSize));
    if (page > pages) page = pages;
    var start = (page - 1) * pageSize;
    var pageList = list.slice(start, start + pageSize);
    var selected = opts.selected || new Set();
    var tableBox = opts.tableBox;
    var statsText = opts.statsText;

    if (statsText) {
      statsText.textContent = '';
      statsText.appendChild(global.AdminCore.statsNode({
        total: total,
        shown: list.length,
        hasFilter: opts.hasFilter,
        totalBad: opts.totalBad,
        totalDup: opts.totalDup
      }));
    }

    if (!tableBox) return;
    var oldPager = document.querySelector('.table-pager');
    if (oldPager) oldPager.remove();

    if (list.length === 0) {
      tableBox.textContent = '';
      tableBox.appendChild(global.AdminCore.emptyNode(opts.hasFilter));
      return;
    }

    var table = global.AdminCore.tableHtml(pageList, {
      selected: selected,
      isDup: opts.isDup,
      typeLabel: opts.typeLabel,
      appEligible: opts.appEligible,
      answerProblem: opts.answerProblem,
      reviewLabel: TEXT.reviewPendingTag,
      esc: opts.esc,
      attr: opts.attr
    });
    tableBox.textContent = '';
    tableBox.appendChild(table);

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

    if (totalShown > 0) {
      var end = Math.min(start + pageSize, totalShown);
      var pager = document.createElement('div');
      pager.className = 'table-pager';
      var info = document.createElement('span');
      info.textContent = fill(TEXT.pageRange, [start + 1, end, totalShown]);
      var pageInfo = document.createElement('span');
      pageInfo.textContent = fill(TEXT.pageInfo, [page, pages]);
      var prev = document.createElement('button');
      prev.type = 'button';
      prev.textContent = TEXT.prevPage;
      prev.disabled = page <= 1;
      prev.onclick = function () {
        if (page <= 1) return;
        page--;
        render(Object.assign({}, lastOpts, {resetPage: false}));
      };
      var next = document.createElement('button');
      next.type = 'button';
      next.textContent = TEXT.nextPage;
      next.disabled = page >= pages;
      next.onclick = function () {
        if (page >= pages) return;
        page++;
        render(Object.assign({}, lastOpts, {resetPage: false}));
      };
      var size = document.createElement('select');
      [50, 100, 200].forEach(function (n) {
        var opt = document.createElement('option');
        opt.value = String(n);
        opt.textContent = fill(TEXT.perPage, [n]);
        if (n === pageSize) opt.selected = true;
        size.appendChild(opt);
      });
      size.onchange = function () {
        pageSize = parseInt(size.value, 10) || 50;
        page = 1;
        render(Object.assign({}, lastOpts, {resetPage: false}));
      };
      var infoWrap = document.createElement('div');
      infoWrap.className = 'pager-info';
      infoWrap.appendChild(info);
      infoWrap.appendChild(pageInfo);
      var actions = document.createElement('div');
      actions.className = 'pager-actions';
      actions.appendChild(prev);
      actions.appendChild(size);
      actions.appendChild(next);
      pager.appendChild(infoWrap);
      pager.appendChild(actions);
      if (tableBox.parentNode) tableBox.parentNode.insertBefore(pager, tableBox.nextSibling);
    }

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







  function updateDeleteButton(selected) {
    var btn = document.getElementById('delSelBtn');
    if (!btn) return;
    btn.disabled = !selected || selected.size === 0;
    btn.textContent = '';
    var icon = document.createElement('i');
    icon.className = 'fas fa-trash-alt';
    btn.appendChild(icon);
    btn.appendChild(document.createTextNode(' ' + TEXT.deleteSelected +
      (selected && selected.size ? ' (' + selected.size + ')' : '')));
  }

  async function deleteQuestions(o) {
    var list = Array.isArray(o.ids) ? o.ids : Array.from(o.selected || []);
    if (list.length === 0) return;
    var single = list.length === 1;
    var text = single
      ? global.AdminCommon.confirmDeleteOne(list[0])
      : global.AdminCommon.confirmDeleteBatch(list.length);
    if (!confirm(text)) return;
    await remove({
      adapter: o.adapter,
      ids: list,
      reload: o.reload,
      success: function () {
        global.AdminShell.toast(
          single ? global.AdminCommon.text.deletedOne : global.AdminCommon.deletedBatch(list.length),
          false
        );
      }
    });
  }

  function exportFile(kind, adapter) {
    var isExcel = kind === 'excel';
    global.AdminShell.toast(isExcel ? TEXT.generatingExcel : TEXT.generatingJson, false);
    setTimeout(function () {
      window.location.href = adapter.exportUrl(kind);
    }, 300);
  }

  function toggleImportMenu(show) {
    var menu = document.getElementById('importMenu');
    if (!menu) return;
    if (show === undefined) menu.classList.toggle('show');
    else if (show) menu.classList.add('show');
    else menu.classList.remove('show');
  }

  function mountShell(config) {
    var c = config || {};
    global.AdminShell.mountToolbar(c.features);
    global.AdminShell.mountFilters();
    global.AdminShell.mountSearchStats();
    global.AdminShell.mountHeader(c);
    global.AdminShell.mountPageWarn();
    global.AdminShell.mountFooter(c);
    global.AdminShell.mountTableFrame();
    global.AdminShell.mountToast();
  }


  function renderQuestionList(o) {
    var data = o.data || {};
    var input = document.getElementById('searchInput');
    var keyword = input ? input.value.trim().toLowerCase() : '';
    var result = global.AdminCore.filterQuestions(data.questions || [], o.filters || {}, keyword, { sortDuplicates: true });
    var hasFilter = (o.filters || {}).subject || (o.filters || {}).grade !== '' ||
      (o.filters || {}).type || (o.filters || {}).unit ||
      (o.filters || {}).knowledge || (o.filters || {}).dup || (o.filters || {}).review;

    var totalBad = 0;
    if (o.answerProblem) {
      (data.questions || []).forEach(function (q) { if (o.answerProblem(q)) totalBad++; });
    }
    var totalDup = 0;
    Object.keys(result.keyCount || {}).forEach(function (k) {
      if (result.keyCount[k] > 1) totalDup += result.keyCount[k];
    });

    render({
      resetPage: true,
      tableBox: document.getElementById('tableBox'),
      statsText: document.getElementById('statsText'),
      list: result.list,
      total: (data.questions || []).length,
      hasFilter: hasFilter,
      totalBad: totalBad,
      totalDup: totalDup,
      selected: o.selected,
      isDup: result.isDup,
      typeLabel: o.typeLabel,
      appEligible: o.appEligible,
      answerProblem: o.answerProblem,
      esc: o.esc || global.AdminCommon.escapeHtml,
      attr: o.attr || global.AdminCommon.escapeAttr,
      onEdit: o.onEdit,
      onDelete: o.onDelete,
      onSelectionChange: o.onSelectionChange
    });
  }

  async function loadPage(o) {
    var bank = await load(o.adapter, {
      onError: o.onError
    });
    if (!bank) return null;
    if (o.onBank) o.onBank(bank);
    var data = o.getBank ? o.getBank() : bank;
    var path = o.path != null ? o.path : (bank.path || '');
    updateSubhead({
      path: path,
      questions: (data.questions || []).length,
      subjects: (data.subjects || []).length,
      esc: o.esc || global.AdminCommon.escapeHtml
    });
    if (o.selected) o.selected.clear();
    initFilters({
      data: data,
      filters: o.filters,
      typeLabel: o.typeLabel,
      onChange: o.onChange
    });
    if (o.render) o.render();
    if (o.onLoaded) o.onLoaded(bank);
    if (!o.silent) global.AdminShell.setStatus('saved', TEXT.loaded);
    return bank;
  }

  function updateSubhead(o) {
    var el = document.getElementById('subhead');
    if (!el) return;
    var statusNode = document.getElementById('saveStatus');
    if (statusNode && statusNode.parentNode === el) el.removeChild(statusNode);
    el.textContent = '';
    var icon = document.createElement('i');
    icon.className = 'fas fa-database';
    el.appendChild(icon);
    el.appendChild(document.createTextNode(' ' + TEXT.bankFile));
    var code = document.createElement('code');
    code.className = 'subhead-code';
    code.textContent = o.path == null ? '' : String(o.path);
    el.appendChild(code);
    el.appendChild(document.createTextNode(' · ' + (o.questions || 0) + TEXT.questionsUnit
      + (o.subjects || 0) + TEXT.subjectsUnit + TEXT.autoSave + ' '));
    if (!statusNode || statusNode.parentNode !== el) {
      statusNode = document.createElement('span');
      statusNode.className = 'status';
      statusNode.setAttribute('id', 'saveStatus');
    }
    el.appendChild(statusNode);
  }

  function initPanels(o) {
    o = o || {};
    var Common = global.AdminCommon;
    var inited = { import: false, subjects: false, form: false };
    function notify(msg, isError) {
      if (o.notify) o.notify(msg, isError);
      else if (global.AdminShell) global.AdminShell.toast(msg, !!isError);
    }

    // 面板模块按需加载：只在真正打开时才下载并初始化
    function ensurePanel(name) {
      return Common.ensureModule(name).then(function () {
        if (name === 'import' && !inited.import) {
          global.AdminImportPanel.init({
            allowedTypes: o.importTypes || ['json'],
            onImport: async function (file, type, update) {
              var j = await o.adapter.importFile(file, type, update);
              if (o.reload) await o.reload();
              return j;
            },
            notify: notify
          });
          inited.import = true;
        }
        if (name === 'subjects' && !inited.subjects) {
          global.AdminSubjectPanel.init({
            getSubjects: function () { return o.getSubjects ? o.getSubjects() : []; },
            getQuestions: function () { return o.getQuestions ? o.getQuestions() : []; },
            onSave: async function (payload) {
              await o.adapter.saveSubject(payload);
              if (o.reload) await o.reload();
            },
            onDelete: async function (name) {
              await o.adapter.deleteSubject(name);
              if (o.reload) await o.reload();
            },
            onRefresh: async function () { if (o.reload) await o.reload(); },
            notify: notify
          });
          inited.subjects = true;
        }
        if (name === 'form' && !inited.form) {
          global.AdminQuestionForm.init({
            getSubjects: function () { return o.getSubjects ? o.getSubjects() : []; },
            getQuestions: function () { return o.getQuestions ? o.getQuestions() : []; },
            onSave: async function (q, isEdit) {
              if (!q.id && o.autoId) q.id = o.autoId(q);
              await saveQuestion({
                adapter: o.adapter,
                question: q,
                reload: o.reload,
                success: function () {
                  var text = o.successText ? o.successText(isEdit) : (isEdit ? TEXT.updated : TEXT.added);
                  notify(text, false);
                }
              });
            }
          });
          inited.form = true;
        }
      });
    }

    function fail(e) { notify(e && e.message ? e.message : TEXT.panelFailed, true); }

    function bindReviewDone() {
      var btn = document.getElementById('aqReviewDone');
      var form = document.getElementById('aqForm');
      var intent = document.getElementById('aqReviewIntent');
      if (!btn || !form || !intent || btn.dataset.bound === '1') return;
      btn.dataset.bound = '1';
      btn.onclick = function () {
        intent.value = '1';
        if (form.requestSubmit) form.requestSubmit();
        else form.dispatchEvent(new Event('submit', { cancelable: true }));
      };
    }
    function openQuestion() {
      ensurePanel('form').then(function () {
        global.AdminQuestionForm.open(null);
        bindReviewDone();
      }).catch(fail);
    }
    function editQuestion(id) {
      var q = (o.getQuestions ? o.getQuestions() : []).find(function (x) { return x.id === id; });
      if (!q) return;
      ensurePanel('form').then(function () {
        global.AdminQuestionForm.open(q);
        bindReviewDone();
      }).catch(fail);
    }
    function openSubjects() {
      ensurePanel('subjects').then(function () { global.AdminSubjectPanel.open(); }).catch(fail);
    }
    function pickJson() {
      ensurePanel('import').then(function () { global.AdminImportPanel.open('json'); }).catch(fail);
    }
    function pickType(type) {
      ensurePanel('import').then(function () { global.AdminImportPanel.open(type); }).catch(fail);
    }

    global.openAdd = openQuestion;
    global.openQuestion = openQuestion;
    global.openEdit = editQuestion;
    global.editQuestion = editQuestion;
    global.openSubjects = openSubjects;
    global.pickJson = pickJson;

    if (o.importMenu) {
      ['importExcelBtn', 'importJsonBtn'].forEach(function (id) {
        var old = document.getElementById(id);
        if (!old) return;
        var clone = old.cloneNode(true);
        old.parentNode.replaceChild(clone, old);
        clone.addEventListener('click', function (e) {
          e.stopPropagation();
          toggleImportMenu(false);
          pickType(id === 'importExcelBtn' ? 'xlsx' : 'json');
        });
      });
    }
  }


  global.AdminPage = { mountShell: mountShell, initPanels: initPanels, updateSubhead: updateSubhead, updateDeleteButton: updateDeleteButton, deleteQuestions: deleteQuestions, exportFile: exportFile, toggleImportMenu: toggleImportMenu, renderQuestionList: renderQuestionList, loadPage: loadPage };
})(window);
