(function (global) {
  'use strict';

  var TEXT = {
    titleAdd: '新增题目',
    titleEdit: '编辑题目',
    reviewDone: '复核完成',
    reviewStatusPending: '待复核 · {0} · {1}',
    reviewStatusDone: '已复核 · {0}',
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
    manualFill: '，或手动填写',
    editingHint: '正在编辑已有题目，修改不可与其他ID重复',
    difficultyInvalid: '难度必须是 1-5 的整数',
    stemEmpty: '题目不能为空',
    boolAnswerInvalid: '判断题答案只能是「正确」或「错误」',
    duplicate: '题目内容与已有题目 {0} 重复（学科/题目/选项相同）'
  };

  function fill(tpl, values) {
    return String(tpl).replace(/\{(\d+)\}/g, function (m, i) {
      return values[i] == null ? '' : values[i];
    });
  }

  var modal = null, form = null, opts = null, editing = null;
  var C = global.AdminCommon;
  var boolAnswer = '正确';
  var touched = false;

  function byId(id) {
    return modal ? modal.querySelector('#' + id) : null;
  }

  function fillGrades(sel) {
    if (!sel) return;
    TEXT.grades.forEach(function (name, i) {
      var o = document.createElement('option');
      o.value = String(i + 1);
      o.textContent = name;
      sel.appendChild(o);
    });
  }

  function clearBad() {
    if (global.AdminShell && global.AdminShell.clearFieldErrors) {
      global.AdminShell.clearFieldErrors('#aqForm');
    } else {
      ['aqId', 'aqSubject', 'aqStem', 'aqAnswer', 'aqOptList', 'aqAddOpt'].forEach(function (id) {
        var el = byId(id); if (el) el.classList.remove('bad-input', 'bad-action');
      });
      var list = byId('aqOptList');
      if (list) list.querySelectorAll('.aqOpt').forEach(function (el) {
        el.classList.remove('bad-input');
      });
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
    sel.textContent = '';
    (opts.getSubjects() || []).forEach(function (s) {
      var o = document.createElement('option');
      o.value = s.name; o.textContent = s.name;
      if (s.name === selected) o.selected = true;
      sel.appendChild(o);
    });
  }

  function optionRow(value) {
    var row = C.cloneTpl('questionOptionTpl');
    if (!row) return null;
    C.applyText(row, TEXT);
    row.querySelector('.aqOpt').value = value || '';
    row.querySelector('.aqDelOpt').onclick = function () { row.remove(); };
    return row;
  }

  function addOption(value) {
    var row = optionRow(value);
    if (row) byId('aqOptList').appendChild(row);
  }

  function renderOptions(values) {
    var box = byId('aqOptList');
    box.textContent = '';
    var list = values && values.length ? values : ['', ''];
    var frag = document.createDocumentFragment();
    list.forEach(function (value) {
      var row = optionRow(value);
      if (row) frag.appendChild(row);
    });
    box.appendChild(frag);
  }

  function setBoolAnswer(ans) {
    boolAnswer = ans;
    if (touched) liveCheck();
    var box = byId('aqBoolBlock');
    box.querySelectorAll('.bool-choice').forEach(function (b) {
      var on = b.getAttribute('data-answer') === ans;
      b.classList.toggle('selected-true', on && ans === '正确');
      b.classList.toggle('selected-false', on && ans === '错误');
    });
  }

  function updateType() {
    var isBool = byId('aqType').value === 'bool';
    byId('aqOptionsBlock').classList.toggle('hidden', isBool);
    byId('aqAnswerBlock').classList.toggle('hidden', isBool);
    byId('aqBoolBlock').classList.toggle('hidden', !isBool);
    if (isBool && boolAnswer !== '正确' && boolAnswer !== '错误') {
      setBoolAnswer('正确');
    }
  }

  function open(q) {
    if (!modal) return;
    editing = q || null;
    var isBool = !!editing && editing.type === 'bool';
    boolAnswer = isBool && (editing.answer === '正确' || editing.answer === '错误') ? editing.answer : '正确';
    touched = false;
    clearBad();
    byId('aqTitleIcon').className = editing ? 'fas fa-pen' : 'fas fa-plus-circle';
    byId('aqTitleText').textContent = editing ? TEXT.titleEdit : TEXT.titleAdd;
    byId('aqId').required = !!editing;
    byId('aqId').value = editing ? editing.id : '';
    byId('aqIdAuto').textContent = editing ? '' : TEXT.autoGenerate;
    byId('aqIdManual').textContent = editing ? TEXT.editingHint : TEXT.manualFill;
    renderSubjects(editing ? editing.subject : ((opts.getSubjects()[0] || {}).name || ''));
    byId('aqGrade').value = String(editing ? editing.grade : 5);
    var intent = byId('aqReviewIntent');
    if (intent) intent.value = '';
    var status = byId('aqReviewStatus');
    if (status) {
      if (editing && editing.review_pending) {
        var when = editing.review_flag_at ? new Date(editing.review_flag_at).toLocaleString() : '';
        status.textContent = fill(TEXT.reviewStatusPending, [when, editing.review_flag_by || '']).trim();
        status.classList.remove('hidden');
      } else if (editing && editing.review_done_at) {
        status.textContent = fill(TEXT.reviewStatusDone, [new Date(editing.review_done_at).toLocaleString()]);
        status.classList.remove('hidden');
      } else {
        status.textContent = '';
        status.classList.add('hidden');
      }
    }
    var doneBtn = byId('aqReviewDone');
    if (doneBtn) doneBtn.classList.toggle('hidden', !(editing && editing.review_pending));
    byId('aqEdition').value = editing ? (editing.edition || '') : '';
    byId('aqUnit').value = editing ? (editing.unit || '') : '';
    byId('aqKnowledge').value = editing ? (editing.knowledge || '') : '';
    byId('aqType').value = (editing && editing.type) || 'choice';
    byId('aqDifficulty').value = editing ? (editing.difficulty || 1) : 1;
    byId('aqStem').value = editing ? (editing.stem || '') : '';
    byId('aqAnswer').value = editing ? (editing.answer || '') : '';
    byId('aqExplanation').value = editing ? (editing.explanation || '') : '';
    renderOptions(isBool ? [] : (editing ? (editing.options || []) : []));
    updateType();
    if (isBool) setBoolAnswer(boolAnswer);
    modal.classList.add('active');
    setTimeout(function () { byId('aqStem').focus(); }, 50);
  }

  function close() {
    if (modal) modal.classList.remove('active');
  }

  function collect() {
    var type = byId('aqType').value;
    var options = [];
    if (type === 'choice') {
      byId('aqOptList').querySelectorAll('.aqOpt').forEach(function (i) {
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
    var reviewIntent = byId('aqReviewIntent');
    if (reviewIntent && reviewIntent.value === '1') {
      q.review_pending = false;
      q.review_done_at = Date.now();
      reviewIntent.value = '';
    }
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
    modal = C.cloneTpl('questionFormTpl');
    if (!modal) return;
    C.applyText(modal, TEXT);
    fillGrades(modal.querySelector('#aqGrade'));
    document.body.appendChild(modal);
    form = modal.querySelector('#aqForm');
    byId('aqAddOpt').onclick = function () {
      byId('aqAddOpt').classList.remove('bad-action');
      addOption('');
      if (touched) liveCheck();
    };
    byId('aqType').addEventListener('change', function () {
      if (byId('aqType').value === 'bool') {
        renderOptions([]);
        setBoolAnswer('正确');
      } else if (!byId('aqOptList').children.length) {
        renderOptions([]);
      }
      updateType();
    });
    byId('aqBoolBlock').querySelectorAll('.bool-choice').forEach(function (b) {
      b.onclick = function () { setBoolAnswer(b.getAttribute('data-answer')); };
    });
    byId('aqCancel').onclick = close;
    form.addEventListener('submit', submit);
    form.addEventListener('input', liveCheck);
    form.addEventListener('change', liveCheck);
    modal.addEventListener('click', function (e) { if (e.target === modal) close(); });
  }

  global.AdminQuestionForm = { init: init, open: open };
})(window);
