(function (global) {
  'use strict';

  var modal = null, form = null, opts = null, editing = null;
  var C = global.AdminCommon;
  var boolAnswer = '正确';

  function esc(v) {
    return String(v == null ? '' : v).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }

  function byId(id) { return document.getElementById(id); }

  function html() {
    return '' +
      '<div class="modal" id="aqModal">' +
      '<div class="modal-box">' +
      '<h2 id="aqTitle"><i class="fas fa-plus-circle"></i> 新增题目</h2>' +
      '<form id="aqForm">' +
      '<div class="grid">' +
      '<div class="fld"><label>ID（唯一标识）</label><input id="aqId" placeholder="如 math_g5_q1" pattern="[a-z][a-z0-9_]*" title="只能包含小写字母、数字、下划线，且以字母开头"><div class="hint" id="aqIdHint"><span class="auto">自动生成</span>，或手动填写</div></div>' +
      '<div class="fld"><label>学科</label><select id="aqSubject"></select></div>' +
      '<div class="fld"><label>年级</label><select id="aqGrade"><option value="1">小学1年级</option><option value="2">小学2年级</option><option value="3">小学3年级</option><option value="4">小学4年级</option><option value="5">小学5年级</option><option value="6">小学6年级</option><option value="7">初一</option><option value="8">初二</option><option value="9">初三</option></select></div>' +
      '<div class="fld"><label>版本</label><input id="aqEdition" placeholder="人教版 / 译林版"></div>' +
      '<div class="fld"><label>单元</label><input id="aqUnit" placeholder="小数乘法"></div>' +
      '<div class="fld"><label>知识点</label><input id="aqKnowledge" placeholder="小数乘小数"></div>' +
      '<div class="fld"><label>题型</label><select id="aqType"><option value="choice">选择题</option><option value="bool">判断题</option></select></div>' +
      '<div class="fld"><label>难度（1-5）</label><input id="aqDifficulty" type="number" min="1" max="5" value="1"></div>' +
      '<div class="fld full"><label>题目</label><textarea id="aqStem" required placeholder="题目内容"></textarea></div>' +
      '<div class="fld full" id="aqOptionsBlock"><label>选项（每行一个）</label><div id="aqOptList"></div><button type="button" id="aqAddOpt" class="btn ghost" style="margin-top:8px"><i class="fas fa-plus"></i> 添加选项</button></div>' +
      '<div class="fld full" id="aqBoolBlock" style="display:none"><label>答案</label><div style="display:flex;gap:10px;flex-wrap:wrap"><button type="button" class="bool-choice" data-answer="正确">正确</button><button type="button" class="bool-choice" data-answer="错误">错误</button></div></div>' +
      '<div class="fld" id="aqAnswerBlock"><label>答案</label><input id="aqAnswer" placeholder="选择题填写选项内容"></div>' +
      '<div class="fld full"><label>解析</label><textarea id="aqExplanation" placeholder="可选"></textarea></div>' +
      '</div>' +
      '<div class="warn" id="aqWarn" style="display:none"></div>' +
      '<div class="modal-acts"><button type="button" id="aqCancel">取消</button><button type="submit" class="primary" id="aqSave"><i class="fas fa-save"></i> 保存</button></div>' +
      '</form></div></div>';
  }

  function clearBad() {
    ['aqId', 'aqSubject', 'aqStem', 'aqAnswer', 'aqOptList'].forEach(function (id) {
      var el = byId(id); if (el) el.classList.remove('bad-input');
    });
    document.querySelectorAll('#aqOptList .aqOpt').forEach(function (el) {
      el.classList.remove('bad-input');
    });
    var w = byId('aqWarn');
    if (w) { w.style.display = 'none'; w.textContent = ''; }
  }

  function showError(field, msg, useToast, target) {
    clearBad();
    if (useToast) {
      if (global.AdminShell) global.AdminShell.toast(msg, true);
      if (target === 'aqOptList') {
        var box = byId('aqOptList');
        if (box) {
          box.classList.add('bad-input');
          box.querySelectorAll('.aqOpt').forEach(function (el) {
            el.classList.add('bad-input');
          });
          var empty = Array.prototype.find.call(box.querySelectorAll('.aqOpt'), function (el) {
            return !el.value.trim();
          });
          if (empty) empty.focus();
        }
      } else {
        var focusEl = byId(field);
        if (focusEl) focusEl.focus();
      }
      return;
    }
    var el = byId(field);
    if (el) { el.classList.add('bad-input'); el.focus(); }
    var w = byId('aqWarn');
    if (w) { w.style.display = 'block'; w.textContent = msg; }
  }

  function renderSubjects(selected) {
    var sel = byId('aqSubject');
    sel.innerHTML = '';
    (opts.getSubjects() || []).forEach(function (s) {
      var o = document.createElement('option');
      o.value = s.name; o.textContent = s.name;
      if (s.name === selected) o.selected = true;
      sel.appendChild(o);
    });
  }

  function addOption(value) {
    var row = document.createElement('div');
    row.className = 'opt-row';
    row.innerHTML = '<input class="aqOpt" placeholder="选项内容"><button type="button" class="icon-btn danger aqDelOpt" title="删除"><i class="fas fa-times"></i></button>';
    row.querySelector('input').value = value || '';
    row.querySelector('.aqDelOpt').onclick = function () { row.remove(); };
    byId('aqOptList').appendChild(row);
  }

  function renderOptions(values) {
    var box = byId('aqOptList');
    box.innerHTML = '';
    (values || []).forEach(addOption);
    if (!values || values.length === 0) { addOption(''); addOption(''); }
  }

  function setBoolAnswer(ans) {
    boolAnswer = ans;
    document.querySelectorAll('#aqBoolBlock .bool-choice').forEach(function (b) {
      b.classList.toggle('selected-true', b.dataset.answer === ans && ans === '正确');
      b.classList.toggle('selected-false', b.dataset.answer === ans && ans === '错误');
    });
  }

  function updateType() {
    var isBool = byId('aqType').value === 'bool';
    byId('aqOptionsBlock').style.display = isBool ? 'none' : '';
    byId('aqAnswerBlock').style.display = isBool ? 'none' : '';
    byId('aqBoolBlock').style.display = isBool ? '' : 'none';
    if (isBool && boolAnswer !== '正确' && boolAnswer !== '错误') {
      setBoolAnswer('正确');
    }
  }

  function open(q) {
    editing = q || null;
    boolAnswer = editing && editing.type === 'bool' && (editing.answer === '正确' || editing.answer === '错误') ? editing.answer : '正确';
    clearBad();
    byId('aqWarn').style.display = 'none';
    byId('aqTitle').innerHTML = editing
      ? '<i class="fas fa-pen"></i> 编辑题目'
      : '<i class="fas fa-plus-circle"></i> 新增题目';
    byId('aqId').required = !!editing;
    byId('aqId').value = editing ? editing.id : '';
    byId('aqIdHint').innerHTML = editing
      ? '正在编辑已有题目，修改不可与其他ID重复'
      : '<span class="auto">自动生成</span>，或手动填写';
    renderSubjects(editing ? editing.subject : ((opts.getSubjects()[0] || {}).name || ''));
    byId('aqGrade').value = String(editing ? editing.grade : 5);
    byId('aqEdition').value = editing ? (editing.edition || '') : '';
    byId('aqUnit').value = editing ? (editing.unit || '') : '';
    byId('aqKnowledge').value = editing ? (editing.knowledge || '') : '';
    byId('aqType').value = (editing && editing.type) || 'choice';
    byId('aqDifficulty').value = editing ? (editing.difficulty || 1) : 1;
    byId('aqStem').value = editing ? (editing.stem || '') : '';
    byId('aqAnswer').value = editing ? (editing.answer || '') : '';
    byId('aqExplanation').value = editing ? (editing.explanation || '') : '';
    renderOptions(editing && editing.type !== 'bool' ? (editing.options || []) : []);
    updateType();
    if (editing && editing.type === 'bool') setBoolAnswer(boolAnswer);
    modal.classList.add('active');
    setTimeout(function () { byId('aqStem').focus(); }, 50);
  }

  function close() { modal.classList.remove('active'); }

  function collect() {
    var type = byId('aqType').value;
    var options = [];
    if (type === 'choice') {
      document.querySelectorAll('#aqOptList .aqOpt').forEach(function (i) {
        var v = i.value.trim(); if (v) options.push(v);
      });
    }
    var q = {
      id: byId('aqId').value.trim(),
      subject: byId('aqSubject').value,
      grade: parseInt(byId('aqGrade').value, 10) || 0,
      edition: byId('aqEdition').value.trim(),
      unit: byId('aqUnit').value.trim(),
      knowledge: byId('aqKnowledge').value.trim(),
      type: type,
      difficulty: parseInt(byId('aqDifficulty').value, 10) || 1,
      stem: byId('aqStem').value.trim(),
      answer: type === 'bool' ? boolAnswer : byId('aqAnswer').value.trim(),
      explanation: byId('aqExplanation').value.trim()
    };
    if (editing) q._old_id = editing.id;
    if (type === 'bool') q.options = ['正确', '错误'];
    else q.options = options;
    return q;
  }

  function validate(q) {
    if (q.id && !C.isValidId(q.id)) return { field: 'aqId', msg: C.text.idInvalid, toast: true };
    if (!q.subject) return { field: 'aqSubject', msg: C.text.subjectRequired };
    if (!q.stem) return { field: 'aqStem', msg: '题目不能为空' };
    if (q.type === 'bool') {
      if (q.answer !== '正确' && q.answer !== '错误') return { field: 'aqAnswer', msg: '判断题答案只能是「正确」或「错误」' };
    } else {
      if (q.options.length < C.rules.minChoiceOptions) return { field: 'aqOptList', msg: C.text.choiceOptionsMin, toast: true, target: 'aqOptList' };
      if (!q.answer) return { field: 'aqAnswer', msg: C.text.answerRequired };
      if (q.options.indexOf(q.answer) < 0) return { field: 'aqAnswer', msg: C.text.answerMustOption + '：' + q.options.join(' / ') };
    }
    var all = opts.getQuestions() || [];
    if (q.id && all.some(function (x) { return x.id === q.id && x.id !== (editing && editing.id); })) {
      return { field: 'aqId', msg: editing ? C.text.idConflict : C.text.idExists, toast: true };
    }
    var dup = all.find(function (x) {
      return x.id !== (editing && editing.id) && C.saveDupKey(x) === C.saveDupKey(q);
    });
    if (dup) return { field: 'aqStem', msg: '题目内容与已有题目 ' + dup.id + ' 重复（学科/题目/选项相同）' };
    return null;
  }

  async function submit(e) {
    e.preventDefault();
    var q = collect();
    var err = validate(q);
    if (err) { showError(err.field, err.msg, err.toast, err.target); return; }
    var btn = byId('aqSave'); btn.disabled = true;
    try {
      await opts.onSave(q, !!editing);
      close();
    } catch (ex) {
      showError(ex.field || 'aqStem', AdminCommon.errorText(ex), ex.field === 'aqId');
    } finally {
      btn.disabled = false;
    }
  }

  function init(options) {
    opts = options;
    if (modal) return;
    document.body.insertAdjacentHTML('beforeend', html());
    modal = byId('aqModal');
    form = byId('aqForm');
    byId('aqAddOpt').onclick = function () { addOption(''); };
    byId('aqType').addEventListener('change', function () {
      if (byId('aqType').value === 'bool') {
        renderOptions([]);
        setBoolAnswer('正确');
      } else if (!byId('aqOptList').children.length) {
        renderOptions([]);
      }
      updateType();
    });
    document.querySelectorAll('#aqBoolBlock .bool-choice').forEach(function (b) {
      b.onclick = function () { setBoolAnswer(b.dataset.answer); };
    });
    byId('aqCancel').onclick = close;
    form.addEventListener('submit', submit);
    modal.addEventListener('click', function (e) { if (e.target === modal) close(); });
  }

  global.AdminQuestionForm = { init: init, open: open, close: close };
})(window);
