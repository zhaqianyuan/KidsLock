(function (global) {
  'use strict';

  var modal = null, opts = null, editing = null;
  var C = global.AdminCommon;

  function esc(v) {
    return String(v == null ? '' : v).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }

  function byId(id) { return document.getElementById(id); }

  function html() {
    return '' +
      '<div class="modal" id="asModal">' +
      '<div class="modal-box">' +
      '<h2><i class="fas fa-tags"></i> 学科管理</h2>' +
      '<div class="warn" id="asWarn" style="display:none"></div>' +
      '<div id="asList" style="display:flex;flex-direction:column;gap:10px"></div>' +
      '<div class="modal-acts" style="justify-content:flex-start;margin-top:16px">' +
      '<button type="button" class="primary" id="asAdd"><i class="fas fa-plus"></i> 新增学科</button>' +
      '</div>' +
      '<form id="asForm" style="display:none;margin-top:18px;border-top:1px dashed #cbdae6;padding-top:16px">' +
      '<h2 id="asFormTitle" style="font-size:17px">新增学科</h2>' +
      '<div class="grid">' +
      '<div class="fld"><label>学科名称</label><input id="asName" required placeholder="如 数学"></div>' +
      '<div class="fld"><label>缩写词</label><input id="asPrefix" required placeholder="如 math" pattern="[a-z][a-z0-9_]*" title="只能包含小写字母、数字、下划线，且以字母开头"><div class="hint">用于自动生成题目 ID，如 <code>math_g5_q1</code></div></div>' +
      '</div>' +
      '<div class="modal-acts" style="justify-content:flex-end"><button type="button" id="asCancel">取消</button><button type="submit" class="primary" id="asSave"><i class="fas fa-save"></i> 保存</button></div>' +
      '</form>' +
      '<div class="modal-acts"><button type="button" id="asClose">关闭</button></div>' +
      '</div></div>';
  }

  function showWarn(msg) {
    var w = byId('asWarn');
    w.style.display = 'block'; w.textContent = msg;
  }

  function hideWarn() {
    var w = byId('asWarn'); w.style.display = 'none'; w.textContent = '';
  }

  function count(name) {
    return (opts.getQuestions() || []).filter(function (q) { return q.subject === name; }).length;
  }

  function render() {
    var list = opts.getSubjects() || [];
    var box = byId('asList');
    if (!list.length) {
      box.innerHTML = '<div class="m-empty"><i class="fas fa-tags"></i> 暂无学科，点击「新增学科」添加</div>';
      return;
    }
    box.innerHTML = list.map(function (s) {
      var n = count(s.name);
      return '<div class="subj-row" data-name="' + esc(s.name) + '">' +
        '<div class="subj-row-main"><div class="subj-name">' + esc(s.name) + '</div>' +
        '<div class="subj-meta">缩写词：<span class="subj-prefix">' + esc(s.prefix || '') + '</span> · ' + n + ' 道题目</div></div>' +
        '<div style="display:flex;gap:6px;align-items:center">' +
        '<button type="button" class="icon-btn asEdit" data-name="' + esc(s.name) + '" title="编辑"><i class="fas fa-pen"></i></button>' +
        '<button type="button" class="icon-btn danger asDelete" data-name="' + esc(s.name) + '" title="删除"><i class="fas fa-trash"></i></button>' +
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
    hideWarn();
    byId('asForm').style.display = '';
    byId('asFormTitle').textContent = editing ? '编辑学科' : '新增学科';
    byId('asName').value = editing ? editing.name : '';
    byId('asPrefix').value = editing ? (editing.prefix || '') : '';
    byId('asName').focus();
  }

  function closeForm() {
    editing = null;
    byId('asForm').style.display = 'none';
    hideWarn();
  }

  function openEdit(name) {
    var s = (opts.getSubjects() || []).find(function (x) { return x.name === name; });
    if (s) openForm(s);
  }

  async function del(name) {
    var n = count(name);
    if (n > 0) {
      showWarn(C.subjectInUse(name, n));
      return;
    }
    if (!confirm(C.subjectDeleteConfirm(name))) return;
    byId('asWarn').style.display = 'none';
    try {
      await opts.onDelete(name);
      render();
    } catch (e) {
      showWarn(e.message || '删除失败');
    }
  }

  async function save(e) {
    e.preventDefault();
    hideWarn();
    var name = byId('asName').value.trim();
    var prefix = byId('asPrefix').value.trim().toLowerCase();
    if (!name) { showWarn(C.text.subjectNameEmpty); byId('asName').focus(); return; }
    if (!C.isValidSubjectPrefix(prefix)) { showWarn(C.text.subjectPrefixInvalid); byId('asPrefix').focus(); return; }
    if (editing) {
      var msgs = [];
      var n = count(editing.name);
      if (name !== editing.name && n > 0) msgs.push(n + ' 道题目的「学科」将改为「' + name + '」');
      if (prefix !== (editing.prefix || '') && n > 0) msgs.push(n + ' 道题目的 ID 前缀将从「' + (editing.prefix || '') + '」改为「' + prefix + '」');
      if (msgs.length && !confirm('此操作将同步修改已有题目：\n' + msgs.join('\n') + '\n\n继续？')) return;
    }
    var payload = editing
      ? { action: 'update', old_name: editing.name, subject: { name: name, prefix: prefix } }
      : { action: 'add', subject: { name: name, prefix: prefix } };
    try {
      await opts.onSave(payload);
      closeForm();
      render();
    } catch (err) {
      showWarn(err.message || '保存失败');
    }
  }

  function open() {
    hideWarn();
    closeForm();
    render();
    modal.classList.add('active');
  }

  function init(options) {
    opts = options;
    if (modal) return;
    document.body.insertAdjacentHTML('beforeend', html());
    modal = byId('asModal');
    byId('asAdd').onclick = function () { openForm(null); };
    byId('asCancel').onclick = closeForm;
    byId('asClose').onclick = function () { modal.classList.remove('active'); };
    byId('asForm').addEventListener('submit', save);
    modal.addEventListener('click', function (e) { if (e.target === modal) modal.classList.remove('active'); });
  }

  global.AdminSubjectPanel = { init: init, open: open };
})(window);
