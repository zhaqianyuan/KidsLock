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
    cancel: '取消',
    save: '保存',
    empty: '暂无学科，点击「新增学科」添加',
    prefixMeta: '缩写词：',
    questionUnit: ' 道题目',
    editTitle: '编辑',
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

  var esc = global.AdminCommon.escapeHtml;
  var touched = false;

  function byId(id) { return document.getElementById(id); }

  function html() {
    return '' +
      '<div class="modal" id="asModal">' +
      '<div class="modal-box">' +
      '<h2><i class="fas fa-tags"></i> ' + TEXT.manageTitle + '</h2>' +
      '<div class="btn-group" style="margin-bottom:14px">' +
      '<button type="button" class="primary" id="asAdd"><i class="fas fa-plus"></i> ' + TEXT.addSubject + '</button>' +
      '<button type="button" id="asRefresh"><i class="fas fa-rotate"></i> ' + TEXT.refresh + '</button>' +
      '</div>' +
      '<div id="asList" style="display:flex;flex-direction:column;gap:10px"></div>' +
      '<div class="modal-acts"><button type="button" id="asClose">' + TEXT.close + '</button></div>' +
      '</div></div>' +
      '<div class="modal" id="asEditModal" style="z-index:1100">' +
      '<div class="modal-box" style="max-width:480px">' +
      '<h2 id="asFormTitle">' + TEXT.addSubject + '</h2>' +
      '<form id="asForm" novalidate>' +
      '<div style="display:flex;flex-direction:column;gap:14px">' +
      '<div class="fld"><label>' + TEXT.nameLabel + '</label><input id="asName" required placeholder="' + TEXT.namePlaceholder + '"><div class="field-error" id="asNameError" role="alert"></div></div>' +
      '<div class="fld"><label>' + TEXT.prefixLabel + '</label><input id="asPrefix" required placeholder="' + TEXT.prefixPlaceholder + '" pattern="[a-z][a-z0-9_]*" title="' + TEXT.prefixTitle + '"><div class="hint">用于自动生成题目 ID，如 <code>math_g5_q1</code></div><div class="field-error" id="asPrefixError" role="alert"></div></div>' +
      '</div>' +
      '<div class="warn" id="asEditWarn" style="display:none"></div>' +
      '<div class="modal-acts"><button type="button" id="asCancel">' + TEXT.cancel + '</button><button type="submit" class="primary" id="asSave"><i class="fas fa-save"></i> ' + TEXT.save + '</button></div>' +
      '</form></div></div>';
  }

  function notify(msg, isError) {
    if (opts.notify) opts.notify(msg, !!isError);
  }

  function showEditWarn(msg) {
    if (global.AdminShell && global.AdminShell.showFormError) {
      global.AdminShell.showFormError('asEditWarn', msg);
    } else {
      var w = byId('asEditWarn');
      if (w) { w.style.display = 'block'; w.textContent = msg; }
    }
  }

  function clearEditErrors() {
    if (global.AdminShell && global.AdminShell.clearFieldErrors) {
      global.AdminShell.clearFieldErrors('#asForm');
    }
    var w = byId('asEditWarn');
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

  function render() {
    var list = opts.getSubjects() || [];
    var box = byId('asList');
    if (!list.length) {
      box.innerHTML = '<div class="m-empty"><i class="fas fa-tags"></i> ' + TEXT.empty + '</div>';
      return;
    }
    box.innerHTML = list.map(function (s) {
      var n = count(s.name);
      return '<div class="subj-row" data-name="' + esc(s.name) + '">' +
        '<div class="subj-row-main"><div class="subj-name">' + esc(s.name) + '</div>' +
        '<div class="subj-meta">' + TEXT.prefixMeta + '<span class="subj-prefix">' + esc(s.prefix || '') + '</span> · ' + n + TEXT.questionUnit + '</div></div>' +
        '<div style="display:flex;gap:6px;align-items:center">' +
        '<button type="button" class="icon-btn asEdit" data-name="' + esc(s.name) + '" title="' + TEXT.editTitle + '"><i class="fas fa-pen"></i></button>' +
        '<button type="button" class="icon-btn danger asDelete" data-name="' + esc(s.name) + '" title="' + TEXT.deleteTitle + '"><i class="fas fa-trash"></i></button>' +
        '</div></div>';
    }).join('');
    box.querySelectorAll('.asEdit').forEach(function (b) {
      b.onclick = function () { openEdit(b.dataset.name); };
    });
    box.querySelectorAll('.asDelete').forEach(function (b) {
      b.onclick = function () { del(b.dataset.name); };
    });
  }

  function openForm(s) {
    editing = s || null;
    touched = false; clearEditErrors();
    byId('asFormTitle').textContent = editing ? TEXT.editTitle : TEXT.addTitle;
    byId('asName').value = editing ? editing.name : '';
    byId('asPrefix').value = editing ? (editing.prefix || '') : '';
    editModal.classList.add('active');
    setTimeout(function () { byId('asName').focus(); }, 50);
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
    var name = byId('asName').value.trim();
    var prefix = byId('asPrefix').value.trim().toLowerCase();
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
    var name = byId('asName').value.trim();
    var prefix = byId('asPrefix').value.trim().toLowerCase();
    if (!name) { fieldError('asName', C.text.subjectNameEmpty, false); return; }
    if (!C.isValidSubjectPrefix(prefix)) { fieldError('asPrefix', C.text.subjectPrefixInvalid, false); }
  }

  function open() {
    render();
    modal.classList.add('active');
  }

  function init(options) {
    opts = options;
    if (modal) return;
    document.body.insertAdjacentHTML('beforeend', html());
    modal = byId('asModal');
    editModal = byId('asEditModal');
    byId('asAdd').onclick = function () { openForm(null); };
    byId('asRefresh').onclick = refresh;
    byId('asClose').onclick = function () { modal.classList.remove('active'); };
    byId('asCancel').onclick = closeForm;
    byId('asForm').addEventListener('submit', save);
    byId('asForm').addEventListener('input', liveCheck);
    byId('asForm').addEventListener('change', liveCheck);
    modal.addEventListener('click', function (e) { if (e.target === modal) modal.classList.remove('active'); });
    editModal.addEventListener('click', function (e) { if (e.target === editModal) closeForm(); });
  }

  global.AdminSubjectPanel = { init: init, open: open };
})(window);
