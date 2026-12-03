(function (global) {
  'use strict';

  var TEXT = {
    manageTitle: '学科管理',
    addSubject: '新增学科',
    refresh: '刷新',
    close: '关闭',
    nameLabel: '学科名称',
    namePlaceholder: '如 数学',
    prefixLabel: '缩写词（小写字母/数字/下划线，字母开头）',
    prefixPlaceholder: '如 math',
    prefixTitle: '只能包含小写字母、数字、下划线，且以字母开头',
    prefixHint: '用于自动生成题目 ID，如 ',
    cancel: '取消',
    save: '保存',
    empty: '暂无学科，点击「新增学科」添加',
    prefixMeta: '缩写词：',
    questionUnit: ' 道题目',
    editBtnTitle: '编辑',
    deleteTitle: '删除',
    editTitle: '编辑学科',
    addTitle: '新增学科',
    deleted: '学科已删除',
    deleteFailed: '删除失败',
    refreshFailed: '刷新失败',
    renameSubject: '{0} 道题目的「学科」将改为「{1}」',
    renamePrefix: '{0} 道题目的 ID 前缀将从「{1}」改为「{2}」',
    renameConfirm: '此操作将同步修改已有题目：\n{0}\n\n继续？',
    updated: '学科已更新',
    added: '学科已新增',
    saveFailed: '保存失败'
  };

  function fill(tpl, values) {
    return String(tpl).replace(/\{(\d+)\}/g, function (m, i) {
      return values[i] == null ? '' : values[i];
    });
  }

  var modal = null, editModal = null, opts = null, editing = null;
  var C = global.AdminCommon;
  var touched = false;

  function inModal(id) { return modal ? modal.querySelector('#' + id) : null; }
  function inForm(id) { return editModal ? editModal.querySelector('#' + id) : null; }

  function notify(msg, isError) {
    if (opts.notify) opts.notify(msg, !!isError);
  }

  function showEditWarn(msg) {
    if (global.AdminShell && global.AdminShell.showFormError) {
      global.AdminShell.showFormError('asEditWarn', msg);
    } else {
      var w = inForm('asEditWarn');
      if (w) { w.style.display = 'block'; w.textContent = msg; }
    }
  }

  function clearEditErrors() {
    if (global.AdminShell && global.AdminShell.clearFieldErrors) {
      global.AdminShell.clearFieldErrors('#asForm');
    }
    var w = inForm('asEditWarn');
    if (w) { w.style.display = 'none'; w.textContent = ''; }
  }

  function fieldError(field, msg, focus) {
    if (global.AdminShell && global.AdminShell.showFieldError) {
      global.AdminShell.showFieldError(field, msg, { focus: focus !== false });
    } else {
      showEditWarn(msg);
    }
  }

  function count(name) {
    return (opts.getQuestions() || []).filter(function (q) { return q.subject === name; }).length;
  }

  function emptyState() {
    var box = document.createElement('div');
    box.className = 'm-empty';
    var icon = document.createElement('i');
    icon.className = 'fas fa-tags';
    box.appendChild(icon);
    box.appendChild(document.createTextNode(' ' + TEXT.empty));
    return box;
  }

  function render() {
    var list = opts.getSubjects() || [];
    var box = inModal('asList');
    if (!box) return;
    box.textContent = '';
    if (!list.length) {
      box.appendChild(emptyState());
      return;
    }
    var frag = document.createDocumentFragment();
    list.forEach(function (s) {
      var row = C.cloneTpl('subjectRowTpl');
      if (!row) return;
      C.applyText(row, TEXT);
      var n = count(s.name);
      row.querySelector('[data-field="name"]').textContent = s.name;
      row.querySelector('[data-field="prefix"]').textContent = s.prefix || '';
      row.querySelector('[data-field="count"]').textContent = String(n);
      row.querySelector('[data-field="unit"]').textContent = TEXT.questionUnit;
      row.querySelector('.asEdit').onclick = function () { openEdit(s.name); };
      row.querySelector('.asDelete').onclick = function () { del(s.name); };
      frag.appendChild(row);
    });
    box.appendChild(frag);
  }

  function openForm(s) {
    editing = s || null;
    touched = false;
    clearEditErrors();
    inForm('asFormTitle').textContent = editing ? TEXT.editTitle : TEXT.addTitle;
    inForm('asName').value = editing ? editing.name : '';
    inForm('asPrefix').value = editing ? (editing.prefix || '') : '';
    editModal.classList.add('active');
    setTimeout(function () { inForm('asName').focus(); }, 50);
  }

  function closeForm() {
    editing = null;
    editModal.classList.remove('active');
  }

  function openEdit(name) {
    var s = (opts.getSubjects() || []).find(function (x) { return x.name === name; });
    if (s) openForm(s);
  }

  async function del(name) {
    var n = count(name);
    if (n > 0) {
      notify(C.subjectInUse(name, n), true);
      return;
    }
    if (!confirm(C.subjectDeleteConfirm(name))) return;
    try {
      await opts.onDelete(name);
      render();
      notify(TEXT.deleted);
    } catch (e) {
      notify(e.message || TEXT.deleteFailed, true);
    }
  }

  async function refresh() {
    try {
      if (opts.onRefresh) await opts.onRefresh();
      render();
    } catch (e) {
      notify(e.message || TEXT.refreshFailed, true);
    }
  }

  async function save(e) {
    e.preventDefault();
    clearEditErrors();
    var name = inForm('asName').value.trim();
    var prefix = inForm('asPrefix').value.trim().toLowerCase();
    if (!name) { touched = true; fieldError('asName', C.text.subjectNameEmpty); return; }
    if (!C.isValidSubjectPrefix(prefix)) { touched = true; fieldError('asPrefix', C.text.subjectPrefixInvalid); return; }
    if (editing) {
      var msgs = [];
      var n = count(editing.name);
      if (name !== editing.name && n > 0) msgs.push(fill(TEXT.renameSubject, [n, name]));
      if (prefix !== (editing.prefix || '') && n > 0) msgs.push(fill(TEXT.renamePrefix, [n, editing.prefix || '', prefix]));
      if (msgs.length && !confirm(fill(TEXT.renameConfirm, [msgs.join('\n')]))) return;
    }
    var isEdit = !!editing;
    var payload = isEdit
      ? { action: 'update', old_name: editing.name, subject: { name: name, prefix: prefix } }
      : { action: 'add', subject: { name: name, prefix: prefix } };
    try {
      await opts.onSave(payload);
      closeForm();
      render();
      notify(isEdit ? TEXT.updated : TEXT.added);
    } catch (err) {
      touched = true;
      var field = ({ name: 'asName', prefix: 'asPrefix' })[err.field] || '';
      if (field) fieldError(field, err.message || TEXT.saveFailed);
      else showEditWarn(err.message || TEXT.saveFailed);
    }
  }

  function liveCheck() {
    if (!touched) return;
    clearEditErrors();
    var name = inForm('asName').value.trim();
    var prefix = inForm('asPrefix').value.trim().toLowerCase();
    if (!name) { fieldError('asName', C.text.subjectNameEmpty, false); return; }
    if (!C.isValidSubjectPrefix(prefix)) { fieldError('asPrefix', C.text.subjectPrefixInvalid, false); }
  }

  function open() {
    if (!modal) return;
    render();
    modal.classList.add('active');
  }

  function init(options) {
    opts = options;
    if (modal) return;
    modal = C.cloneTpl('subjectPanelTpl');
    editModal = C.cloneTpl('subjectFormTpl');
    if (!modal || !editModal) return;
    C.applyText(modal, TEXT);
    C.applyText(editModal, TEXT);
    document.body.appendChild(modal);
    document.body.appendChild(editModal);
    inModal('asAdd').onclick = function () { openForm(null); };
    inModal('asRefresh').onclick = refresh;
    inModal('asClose').onclick = function () { modal.classList.remove('active'); };
    inForm('asCancel').onclick = closeForm;
    inForm('asForm').addEventListener('submit', save);
    inForm('asForm').addEventListener('input', liveCheck);
    inForm('asForm').addEventListener('change', liveCheck);
    modal.addEventListener('click', function (e) { if (e.target === modal) modal.classList.remove('active'); });
    editModal.addEventListener('click', function (e) { if (e.target === editModal) closeForm(); });
  }

  global.AdminSubjectPanel = { init: init, open: open };
})(window);
