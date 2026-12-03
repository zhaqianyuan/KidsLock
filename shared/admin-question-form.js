(function (global) {
  'use strict';

  var TEXT = {
    titleAdd: '新增题目',
    titleEdit: '编辑题目',
    idLabel: 'ID（唯一标识）',
    idPlaceholder: '如 math_g5_q1',
    idTitle: '只能包含小写字母、数字、下划线，且以字母开头',
    subject: '学科',
    grade: '年级',
    grades: ['小学1年级', '小学2年级', '小学3年级', '小学4年级', '小学5年级', '小学6年级', '初一', '初二', '初三'],
    edition: '版本',
    editionPlaceholder: '人教版 / 译林版',
    unit: '单元',
    unitPlaceholder: '小数乘法',
    knowledge: '知识点',
    knowledgePlaceholder: '小数乘小数',
    type: '题型',
    typeChoice: '选择题',
    typeBool: '判断题',
    difficulty: '难度（1-5）',
    stem: '题目',
    stemPlaceholder: '题目内容',
    options: '选项（每行一个）',
    answer: '答案',
    answerPlaceholder: '选择题填写选项内容',
    explanation: '解析',
    explanationPlaceholder: '可选',
    addOption: '添加选项',
    cancel: '取消',
    save: '保存',
    optPlaceholder: '选项内容',
    delete: '删除',
    autoGenerate: '自动生成',
    manualFill: '手动填写',
    editingHint: '正在编辑已有题目，修改不可与其他ID重复',
    difficultyInvalid: '难度必须是 1-5 的整数',
    stemEmpty: '题目不能为空',
    boolAnswerInvalid: '判断题答案只能是「正确」或「错误」',
    duplicate: '题目内容与已有题目 {0} 重复（学科/题目/选项相同）'
  };

  function gradeOptions() {
    var out = '';
    for (var i = 0; i < TEXT.grades.length; i++) {
      out += '<option value="' + (i + 1) + '">' + TEXT.grades[i] + '</option>';
    }
    return out;
  }

  function fill(tpl, values) {
    return String(tpl).replace(/\{(\d+)\}/g, function (m, i) {
      return values[i] == null ? '' : values[i];
    });
  }

  var modal = null, form = null, opts = null, editing = null;
  var C = global.AdminCommon;
  var boolAnswer = '正确';
  var touched = false;

  var esc = global.AdminCommon.escapeHtml;

  function byId(id) { return document.getElementById(id); }

  function html() {
    return '' +
      '<div class="modal" id="aqModal">' +
      '<div class="modal-box">' +
      '<h2 id="aqTitle"><i class="fas fa-plus-circle"></i> ' + TEXT.titleAdd + '</h2>' +
      '<form id="aqForm" novalidate>' +
      '<div class="grid">' +
      '<div class="fld"><label>' + TEXT.idLabel + '</label><input id="aqId" placeholder="' + TEXT.idPlaceholder + '" pattern="[a-z][a-z0-9_]*" title="' + TEXT.idTitle + '"><div class="hint" id="aqIdHint"><span class="auto">自动生成</span>，或手动填写</div><div class="field-error" id="aqIdError" role="alert"></div></div>' +
      '<div class="fld"><label>' + TEXT.subject + '</label><select id="aqSubject"></select><div class="field-error" id="aqSubjectError" role="alert"></div></div>' +
      '<div class="fld"><label>' + TEXT.grade + '</label><select id="aqGrade">' + gradeOptions() + '</select></div>' +
      '<div class="fld"><label>' + TEXT.edition + '</label><input id="aqEdition" placeholder="' + TEXT.editionPlaceholder + '"></div>' +
      '<div class="fld"><label>' + TEXT.unit + '</label><input id="aqUnit" placeholder="' + TEXT.unitPlaceholder + '"></div>' +
      '<div class="fld"><label>' + TEXT.knowledge + '</label><input id="aqKnowledge" placeholder="' + TEXT.knowledgePlaceholder + '"></div>' +
      '<div class="fld"><label>' + TEXT.type + '</label><select id="aqType"><option value="choice">' + TEXT.typeChoice + '</option><option value="bool">' + TEXT.typeBool + '</option></select></div>' +
      '<div class="fld"><label>' + TEXT.difficulty + '</label><input id="aqDifficulty" type="number" min="1" max="5" value="1"><div class="field-error" id="aqDifficultyError" role="alert"></div></div>' +
      '<div class="fld full"><label>' + TEXT.stem + '</label><textarea id="aqStem" required placeholder="' + TEXT.stemPlaceholder + '"></textarea><div class="field-error" id="aqStemError" role="alert"></div></div>' +
      '<div class="fld full" id="aqOptionsBlock"><label>' + TEXT.options + '</label><div id="aqOptList"></div><button type="button" id="aqAddOpt" class="btn ghost" style="margin-top:8px"><i class="fas fa-plus"></i> ' + TEXT.addOption + '</button><div class="field-error" id="aqOptionsError" role="alert"></div></div>' +
      '<div class="fld full" id="aqBoolBlock" style="display:none"><label>' + TEXT.answer + '</label><div style="display:flex;gap:10px;flex-wrap:wrap"><button type="button" class="bool-choice" data-answer="正确">正确</button><button type="button" class="bool-choice" data-answer="错误">错误</button></div><div class="field-error" id="aqBoolError" role="alert"></div></div>' +
      '<div class="fld" id="aqAnswerBlock"><label>' + TEXT.answer + '</label><input id="aqAnswer" placeholder="' + TEXT.answerPlaceholder + '"><div class="field-error" id="aqAnswerError" role="alert"></div></div>' +
      '<div class="fld full"><label>' + TEXT.explanation + '</label><textarea id="aqExplanation" placeholder="' + TEXT.explanationPlaceholder + '"></textarea></div>' +
      '</div>' +
      '<div class="warn" id="aqWarn" style="display:none"></div>' +
      '<div class="modal-acts"><button type="button" id="aqCancel">' + TEXT.cancel + '</button><button type="submit" class="primary" id="aqSave"><i class="fas fa-save"></i> ' + TEXT.save + '</button></div>' +
      '</form></div></div>';
  }

  function clearBad() {
    if (global.AdminShell && global.AdminShell.clearFieldErrors) {
      global.AdminShell.clearFieldErrors('#aqForm');
    } else {
      ['aqId', 'aqSubject', 'aqStem', 'aqAnswer', 'aqOptList', 'aqAddOpt'].forEach(function (id) {
        var el = byId(id); if (el) el.classList.remove('bad-input', 'bad-action');
      });
      document.querySelectorAll('#aqOptList .aqOpt').forEach(function (el) { el.classList.remove('bad-input'); });
    }
    var w = byId('aqWarn');
    if (w) { w.style.display = 'none'; w.textContent = ''; }
  }

  function showFormError(msg) {
    clearBad();
    if (global.AdminShell && global.AdminShell.showFormError) {
      global.AdminShell.showFormError('aqWarn', msg);
    } else {
      var w = byId('aqWarn');
      if (w) { w.style.display = 'block'; w.textContent = msg; }
    }
  }

  function showError(field, msg, useToast, target, extra) {
    extra = extra || {};
    clearBad();
    if (useToast && global.AdminShell) {
      global.AdminShell.toast(msg, true);
      var f = byId(target || field);
      if (f) f.focus();
      return;
    }
    if (!global.AdminShell) return;
    if (target === 'aqAddOpt' || field === 'aqOptList') {
      global.AdminShell.showFieldError('aqAddOpt', msg, {
        errorId: 'aqOptionsError', action: true, focus: extra.focus !== false
      });
      return;
    }
    if (field === 'aqBoolBlock') {
      global.AdminShell.showFieldError('aqBoolBlock', msg, {
        errorId: 'aqBoolError', mark: false, focus: extra.focus !== false,
        focusEl: extra.focusEl || '#aqBoolBlock .bool-choice'
      });
      return;
    }
    global.AdminShell.showFieldError(field, msg, {
      errorId: extra.errorId || (field + 'Error'), focus: extra.focus !== false
    });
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
    row.innerHTML = '<input class="aqOpt" placeholder="' + TEXT.optPlaceholder + '"><button type="button" class="icon-btn danger aqDelOpt" title="' + TEXT.delete + '"><i class="fas fa-times"></i></button>';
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
    if (touched) liveCheck();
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
    touched = false;
    clearBad();
    byId('aqWarn').style.display = 'none';
    byId('aqTitle').innerHTML = editing
      ? '<i class="fas fa-pen"></i> ' + TEXT.titleEdit + ''
      : '<i class="fas fa-plus-circle"></i> ' + TEXT.titleAdd;
    byId('aqId').required = !!editing;
    byId('aqId').value = editing ? editing.id : '';
    byId('aqIdHint').innerHTML = editing
      ? TEXT.editingHint
      : '<span class="auto">' + TEXT.autoGenerate + '</span>，' + TEXT.manualFill + '';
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
      difficulty: parseInt(byId('aqDifficulty').value, 10),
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
    if (editing && !q.id) return { field: 'aqId', msg: C.text.idEmpty };
    if (q.id && !C.isValidId(q.id)) return { field: 'aqId', msg: C.text.idInvalid };
    if (!q.subject) return { field: 'aqSubject', msg: C.text.subjectRequired };
    if (!Number.isInteger(q.difficulty) || q.difficulty < 1 || q.difficulty > 5) {
      return { field: 'aqDifficulty', msg: TEXT.difficultyInvalid };
    }
    if (!q.stem) return { field: 'aqStem', msg: TEXT.stemEmpty };
    if (q.type === 'bool') {
      if (q.answer !== '正确' && q.answer !== '错误') {
        return { field: 'aqBoolBlock', errorId: 'aqBoolError', focusEl: '#aqBoolBlock .bool-choice', msg: TEXT.boolAnswerInvalid };
      }
    } else {
      if (q.options.length < C.rules.minChoiceOptions) {
        return { field: 'aqOptList', target: 'aqAddOpt', errorId: 'aqOptionsError', action: true, msg: C.text.choiceOptionsMin };
      }
      if (q.options.length > C.rules.maxChoiceOptions) {
        return { field: 'aqOptList', target: 'aqAddOpt', errorId: 'aqOptionsError', action: true, msg: C.text.choiceOptionsMax };
      }
      if (!q.answer) return { field: 'aqAnswer', msg: C.text.answerRequired };
      if (q.options.indexOf(q.answer) < 0) {
        return { field: 'aqAnswer', msg: C.text.answerMustOption + '：' + q.options.join(' / ') };
      }
    }
    var all = opts.getQuestions() || [];
    if (q.id && all.some(function (x) { return x.id === q.id && x.id !== (editing && editing.id); })) {
      return { field: 'aqId', msg: editing ? C.text.idConflict : C.text.idExists };
    }
    var dup = all.find(function (x) {
      return x.id !== (editing && editing.id) && C.saveDupKey(x) === C.saveDupKey(q);
    });
    if (dup) return { field: 'aqStem', msg: fill(TEXT.duplicate, [dup.id]) };
    return null;
  }

  async function submit(e) {
    e.preventDefault();
    var q = collect();
    var err = validate(q);
    if (err) {
      touched = true;
      showError(err.field, err.msg, false, err.target, err);
      return;
    }
    var btn = byId('aqSave'); btn.disabled = true;
    try {
      await opts.onSave(q, !!editing);
      close();
    } catch (ex) {
      touched = true;
      var text = AdminCommon.errorText(ex);
      var field = ({ id: 'aqId', subject: 'aqSubject', stem: 'aqStem', options: 'aqOptList', answer: 'aqAnswer', difficulty: 'aqDifficulty' })[ex.field] || '';
      if (field) showError(field, text, false, field === 'aqOptList' ? 'aqAddOpt' : '', { focus: true });
      else showFormError(text);
    } finally {
      btn.disabled = false;
    }
  }

  function liveCheck() {
    if (!touched) return;
    var err = validate(collect());
    if (!err) { clearBad(); return; }
    showError(err.field, err.msg, false, err.target, {
      errorId: err.errorId, action: err.action, focusEl: err.focusEl, focus: false
    });
  }

  function init(options) {
    opts = options;
    if (modal) return;
    document.body.insertAdjacentHTML('beforeend', html());
    modal = byId('aqModal');
    form = byId('aqForm');
    byId('aqAddOpt').onclick = function () { byId('aqAddOpt').classList.remove('bad-action'); addOption(''); if (touched) liveCheck(); };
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
    form.addEventListener('input', liveCheck);
    form.addEventListener('change', liveCheck);
    modal.addEventListener('click', function (e) { if (e.target === modal) close(); });
  }

  global.AdminQuestionForm = { init: init, open: open };
})(window);
