(function (global) {
  'use strict';




  function updateDeleteButton(selected) {
    var btn = document.getElementById('delSelBtn');
    if (!btn) return;
    btn.disabled = !selected || selected.size === 0;
    btn.innerHTML = '<i class="fas fa-trash-alt"></i> 删除选中' +
      (selected && selected.size ? ' (' + selected.size + ')' : '');
  }

  async function deleteQuestions(o) {
    var list = Array.isArray(o.ids) ? o.ids : Array.from(o.selected || []);
    if (list.length === 0) return;
    var single = list.length === 1;
    var text = single
      ? global.AdminCommon.confirmDeleteOne(list[0])
      : global.AdminCommon.confirmDeleteBatch(list.length);
    if (!confirm(text)) return;
    await global.AdminList.remove({
      adapter: o.adapter,
      ids: list,
      bank: o.bank,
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
    global.AdminShell.toast(isExcel ? '正在生成 Excel 下载...' : '正在生成 JSON 下载...', false);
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

  function mountShell(mode) {
    global.AdminShell.mountToolbar(mode);
    global.AdminShell.mountFilters();
    global.AdminShell.mountSearchStats();
    global.AdminShell.mountHeader(mode);
    global.AdminShell.mountPageWarn();
    global.AdminShell.mountFooter(mode);
    global.AdminShell.mountTableFrame();
    global.AdminShell.mountToast();
  }

  function updateSubhead(o) {
    var el = document.getElementById('subhead');
    if (!el) return;
    var esc = o.esc || function (v) { return String(v == null ? '' : v); };
    el.innerHTML = '<i class="fas fa-database"></i> 题库文件：<code style="background:#fff;padding:1px 6px;border-radius:6px">' + esc(o.path) + '</code> · ' +
      (o.questions || 0) + ' 题 · ' + (o.subjects || 0) + ' 学科 · 修改立即保存 · 已加载题库';
  }

  function initPanels(o) {
    o = o || {};
    function notify(msg, isError) {
      if (o.notify) o.notify(msg, isError);
      else if (global.AdminShell) global.AdminShell.toast(msg, !!isError);
    }

    function openQuestion() { global.AdminQuestionForm.open(null); }
    function editQuestion(id) {
      var q = (o.getQuestions ? o.getQuestions() : []).find(function (x) { return x.id === id; });
      if (q) global.AdminQuestionForm.open(q);
    }
    function openSubjects() { global.AdminSubjectPanel.open(); }
    function pickJson() { global.AdminImportPanel.open('json'); }

    global.openAdd = openQuestion;
    global.openQuestion = openQuestion;
    global.openEdit = editQuestion;
    global.editQuestion = editQuestion;
    global.openSubjects = openSubjects;
    global.pickJson = pickJson;

    global.AdminImportPanel.init({
      allowedTypes: o.importTypes || ['json'],
      onImport: async function (file, type, update) {
        var j = await o.adapter.importFile(file, type, update);
        if (o.reload) await o.reload();
        return j;
      },
      notify: notify
    });

    if (o.importMenu) {
      ['importExcelBtn', 'importJsonBtn'].forEach(function (id) {
        var old = document.getElementById(id);
        if (!old) return;
        var clone = old.cloneNode(true);
        old.parentNode.replaceChild(clone, old);
        clone.addEventListener('click', function (e) {
          e.stopPropagation();
          if (global.AdminPage && global.AdminPage.toggleImportMenu) global.AdminPage.toggleImportMenu(false);
          global.AdminImportPanel.open(id === 'importExcelBtn' ? 'xlsx' : 'json');
        });
      });
    }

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

    global.AdminQuestionForm.init({
      getSubjects: function () { return o.getSubjects ? o.getSubjects() : []; },
      getQuestions: function () { return o.getQuestions ? o.getQuestions() : []; },
      onSave: async function (q, isEdit) {
        if (!q.id && o.autoId) q.id = o.autoId(q);
        await global.AdminList.saveQuestion({
          adapter: o.adapter,
          question: q,
          bank: o.getBank ? o.getBank() : null,
          reload: o.reload,
          success: function () {
            var text = o.successText ? o.successText(isEdit) : (isEdit ? '题目已更新' : '题目已新增');
            notify(text, false);
          }
        });
      }
    });
  }

  global.AdminPage = { mountShell: mountShell, initPanels: initPanels, updateSubhead: updateSubhead, updateDeleteButton: updateDeleteButton, deleteQuestions: deleteQuestions, exportFile: exportFile, toggleImportMenu: toggleImportMenu };
})(window);
