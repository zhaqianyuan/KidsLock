(function (global) {
  'use strict';

  function start(c) {
    global.AdminPage.mountShell(c.mode);

    var state = {
      bank: c.bank || { meta: {}, subjects: [], questions: [], path: '' },
      filters: { subject: '', grade: '', type: '', unit: '', knowledge: '', dup: '' },
      selected: new Set()
    };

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
            bank: getBank(),
            reload: function () { return load(true); }
          });
        },
        onSelectionChange: function () {
          global.AdminPage.updateDeleteButton(state.selected);
        }
      });
    }

    async function load(silent) {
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
          var box = byId('tableBox');
          if (box) {
            box.innerHTML = '<div class="empty" style="color:#b13e3e"><i class="fas fa-exclamation-triangle"></i> 加载失败：' +
              global.AdminCommon.escapeHtml(e.message) + '</div>';
          }
          global.AdminShell.setStatus('error', '加载失败');
        },
        onLoaded: function () {
          ['addBtn', 'subjectsBtn', 'masteryBtn', 'exportJsonBtn'].forEach(function (id) {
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
        bank: getBank(),
        reload: function () { return load(true); }
      });
    });
    bind('subjectsBtn', function () { if (global.openSubjects) global.openSubjects(); });
    bind('exportJsonBtn', function () { global.AdminPage.exportFile('json', c.adapter); });
    bind('exportBtn', function () { global.AdminPage.exportFile('excel', c.adapter); });

    var search = byId('searchInput');
    if (search) search.addEventListener('input', render);

    if (c.importMenu) {
      bind('importBtn', function () { global.AdminPage.toggleImportMenu(); });
      var importMenu = byId('importMenu');
      var exportMenu = byId('exportMenu');
      bind('exportMenuBtn', function () {
        if (exportMenu) exportMenu.classList.toggle('show');
      });
      document.addEventListener('click', function (e) {
        if (importMenu && !importMenu.contains(e.target) && e.target.id !== 'importBtn') {
          global.AdminPage.toggleImportMenu(false);
        }
        if (exportMenu && !exportMenu.contains(e.target) && e.target.id !== 'exportMenuBtn') {
          exportMenu.classList.remove('show');
        }
      });
    } else {
      bind('importJsonBtn', function () { global.AdminImportPanel.open('json'); });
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

    load();
    return { load: load, render: render, getBank: getBank, selected: state.selected };
  }

  global.AdminBoot = { start: start };
})(window);
