(function (global) {
  'use strict';

  var TEXT = {
    loadFailed: '加载失败：',
    refreshing: '刷新中…',
    refreshed: '已刷新',
    unitQuestions: ' 题',
    titleBuiltin: '内置题库 · 编辑器',
    typeLabel: {choice: '选择题', bool: '判断题'},
    successUpdated: '题目已更新',
    successAdded: '题目已新增',
    restoreConfirm: '恢复最近一次备份会覆盖当前题库，继续？',
    restored: '已恢复备份',
    defaultConfirm: '恢复默认会覆盖当前内置题库，并先备份为 questions.json.bak。继续？',
    defaultRestored: '已恢复默认题库'
  };

  function start(c) {
    global.AdminPage.mountShell(c);

    var state = {
      bank: c.bank || { meta: {}, subjects: [], questions: [], path: '' },
      filters: { subject: '', grade: '', type: '', unit: '', knowledge: '', dup: '', review: '' },
      selected: new Set()
    };
    var loadFailed = false;

    function byId(id) { return document.getElementById(id); }
    function getBank() { return c.getBank ? c.getBank() : state.bank; }
    function getQuestions() { return getBank().questions || []; }
    function getSubjects() { return getBank().subjects || []; }

    function render() {
      global.AdminPage.renderQuestionList({
        data: getBank(),
        filters: state.filters,
        selected: state.selected,
        typeLabel: c.typeLabel,
        appEligible: c.appEligible,
        answerProblem: global.AdminCore.answerProblem,
        onEdit: function (id) { if (global.openEdit) global.openEdit(id); },
        onDelete: function (id) {
          global.AdminPage.deleteQuestions({
            adapter: c.adapter,
            ids: [id],
            selected: state.selected,
            reload: function () { return load(true); }
          });
        },
        onSelectionChange: function () {
          global.AdminPage.updateDeleteButton(state.selected);
        }
      });
    }

    async function load(silent) {
      loadFailed = false;
      await global.AdminPage.loadPage({
        adapter: c.adapter,
        getBank: getBank,
        onBank: function (b) {
          state.bank = b;
          if (c.onBank) c.onBank(b);
        },
        path: c.path,
        filters: state.filters,
        selected: state.selected,
        typeLabel: c.typeLabel,
        appEligible: c.appEligible,
        answerProblem: global.AdminCore.answerProblem,
        onChange: render,
        render: render,
        onError: c.onError || function (e) {
          loadFailed = true;
          var box = byId('tableBox');
          if (!box) return;
          box.textContent = '';
          box.appendChild(statusBox('empty empty-error', 'fa-exclamation-triangle',
            TEXT.loadFailed + (e && e.message ? e.message : e)));
        },
        onLoaded: function () {
          ['addBtn', 'subjectsBtn', 'refreshBtn', 'masteryBtn', 'exportJsonBtn'].forEach(function (id) {
            var el = byId(id); if (el) el.disabled = false;
          });
          global.AdminPage.updateDeleteButton(state.selected);
          if (c.onLoaded) c.onLoaded();
        },
        silent: silent
      });
    }

    global.AdminPage.initPanels({
      adapter: c.adapter,
      importTypes: c.importTypes || ['json'],
      importMenu: !!c.importMenu,
      getBank: getBank,
      getSubjects: getSubjects,
      getQuestions: getQuestions,
      reload: function () { return load(true); },
      autoId: c.autoId ? function (q) { return c.autoId(q, getBank()); } : null,
      notify: c.notify || function (msg, isError) {
        global.AdminShell.toast(msg, !!isError);
      },
      successText: c.successText
    });

    function bind(id, fn) {
      var el = byId(id);
      if (el) el.onclick = fn;
    }

    bind('addBtn', function () { if (global.openAdd) global.openAdd(); });
    bind('delSelBtn', function () {
      global.AdminPage.deleteQuestions({
        adapter: c.adapter,
        selected: state.selected,
        reload: function () { return load(true); }
      });
    });
    bind('subjectsBtn', function () { if (global.openSubjects) global.openSubjects(); });

    var refreshing = false;
    async function refreshNow() {
      if (refreshing) return;
      refreshing = true;
      var btn = byId('refreshBtn');
      var label = btn ? btn.querySelector('[data-field="label"]') : null;
      var oldLabel = label ? label.textContent : '';
      if (btn) btn.disabled = true;
      if (label) label.textContent = TEXT.refreshing;
      try {
        state.selected.clear();
        global.AdminPage.updateDeleteButton(state.selected);
        await load(true);
        if (loadFailed) {
          render();
          global.AdminShell.toast(TEXT.loadFailed, true);
          return;
        }
        global.AdminShell.toast(TEXT.refreshed + ' · ' + getQuestions().length + TEXT.unitQuestions);
      } finally {
        refreshing = false;
        if (btn) btn.disabled = false;
        if (label) label.textContent = oldLabel;
      }
    }
    bind('refreshBtn', refreshNow);
    bind('exportJsonBtn', function () { global.AdminPage.exportFile('json', c.adapter); });
    bind('exportExcelBtn', function () { global.AdminPage.exportFile('excel', c.adapter); });

    var search = byId('searchInput');
    if (search) {
      // 每次按键都全库重算重复键会很卡：输入停顿 180ms 再渲染（复审 N-70）
      var searchTimer = null;
      search.addEventListener('input', function () {
        if (searchTimer) clearTimeout(searchTimer);
        searchTimer = setTimeout(render, 180);
      });
    }

    if (c.importMenu) {
      bind('importBtn', function () { global.AdminPage.toggleImportMenu(); });
      var importMenu = byId('importMenu');
      var exportMenu = byId('exportMenu');
      bind('exportMenuBtn', function () {
        if (exportMenu) exportMenu.classList.toggle('show');
      });
      document.addEventListener('click', function (e) {
        // 用按钮包含判断：点在图标元素上时 e.target 不是按钮本身（复审 N-35）
        var importBtn = byId('importBtn');
        var exportBtn = byId('exportMenuBtn');
        if (importMenu && !importMenu.contains(e.target)
            && !(importBtn && importBtn.contains(e.target))) {
          global.AdminPage.toggleImportMenu(false);
        }
        if (exportMenu && !exportMenu.contains(e.target)
            && !(exportBtn && exportBtn.contains(e.target))) {
          exportMenu.classList.remove('show');
        }
      });
    } else {
      bind('importJsonBtn', function () { global.pickJson(); });
    }

    bind('restoreBtn', function () {
      if (c.onRestore) c.onRestore(function () { return load(true); });
    });
    bind('resetBtn', function () {
      if (c.onReset) c.onReset(function () { return load(true); });
    });

    if (c.features && c.features.mastery && global.AdminMastery) {
      global.AdminMastery.init();
    }

    load().catch(function (e) {
      if (global.console && console.error) console.error(e);
      renderLoadError(e);
    });
    return { load: load, render: render, getBank: getBank, selected: state.selected };
  }


  function statusBox(className, iconClass, text) {
    var box = document.createElement('div');
    box.className = className;
    var icon = document.createElement('i');
    icon.className = 'fas ' + iconClass;
    box.appendChild(icon);
    box.appendChild(document.createTextNode(' ' + text));
    return box;
  }

  function renderLoadError(e) {
    var frame = document.getElementById('adminTableFrame');
    var msg = TEXT.loadFailed + (e && e.message ? e.message : e);
    if (frame) {
      frame.textContent = '';
      var box = document.createElement('div');
      box.className = 'err';
      box.textContent = msg;
      frame.appendChild(box);
    }
    var stats = document.getElementById('adminSearchStats');
    if (stats) stats.textContent = '';
  }

  async function startFromBootstrap() {
    var b = await global.AdminApi.bootstrap();
    if (b.features && b.features.mastery && !global.AdminMastery) {
      try { await global.AdminCommon.ensureModule('mastery'); }
      catch (e) { if (global.console && console.warn) console.warn(e); }
    }
    var pageTitle = b.title || (b.mode === 'builtin' ? TEXT.titleBuiltin : '');
    if (b.version) pageTitle += ' ' + b.version;
    if (pageTitle) document.title = pageTitle;
    document.body.className = 'admin-' + b.mode;
    var liveBank = b.bank;
    var meta = b.meta || {};
    var appEligible = null;
    if (b.features.appEligible) {
      appEligible = function (q) {
        var subs = (meta.subjects || {})[q.grade] || [];
        var eds = (meta.editions || {})[q.grade + '|' + q.subject] || [];
        return subs.indexOf(q.subject) >= 0 && eds.some(function (e) {
          return q.edition && q.edition.startsWith(e);
        });
      };
    }
    return start({
      mode: b.mode,
      title: b.title,
      version: b.version,
      headerIcon: b.headerIcon,
      headerIconColor: b.headerIconColor,
      subtitle: b.subtitle,
      subtitleIcon: b.subtitleIcon,
      footerNote: b.footerNote,
      adapter: global.AdminApi,
      bank: b.bank,
      getBank: function () { return liveBank; },
      onBank: function (x) { liveBank = x; },
      path: b.path,
      typeLabel: TEXT.typeLabel,
      appEligible: appEligible,
      autoId: b.features.autoId ? function (q, bank) {
        return global.AdminCore.nextQuestionId(q.subject, q.grade, bank.questions || [], bank.subjects || []);
      } : null,
      importTypes: b.features.excel ? ['json', 'xlsx'] : ['json'],
      importMenu: !!b.features.importMenu,
      features: b.features,
      notify: function (msg, isError) { global.AdminShell.toast(msg, !!isError); },
      successText: function (isEdit) { return isEdit ? TEXT.successUpdated : TEXT.successAdded; },
      onRestore: async function (reload) {
        if (!confirm(TEXT.restoreConfirm)) return;
        try { await global.AdminApi.restore(); } catch (e) { global.AdminShell.toast(e.message, true); return; }
        await reload();
        global.AdminShell.toast(TEXT.restored, false);
      },
      onReset: async function (reload) {
        if (!confirm(TEXT.defaultConfirm)) return;
        try { await global.AdminApi.reset(); } catch (e) { global.AdminShell.toast(e.message, true); return; }
        await reload();
        global.AdminShell.toast(TEXT.defaultRestored, false);
      }
    });
  }

  global.AdminBoot = { startFromBootstrap: startFromBootstrap };
})(window);
