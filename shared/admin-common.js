(function (global) {
  'use strict';

  var UI = global.UiMessages || null;
  function ui(key, fallback) {
    return UI ? UI.get('admin', key, fallback) : fallback;
  }

  var RULES = {
    idPattern: /^[a-z][a-z0-9_]*$/,
    subjectPrefixPattern: /^[a-z][a-z0-9_]*$/,
    minChoiceOptions: 2
  };

  var TEXT = {
    get idEmpty() { return ui('VALIDATION_ID_EMPTY', 'ID 不能为空'); },
    get idExists() { return ui('VALIDATION_ID_EXISTS', 'ID 已存在'); },
    get idConflict() { return ui('VALIDATION_ID_CONFLICT', '新 ID 与已有题目冲突'); },
    get idInvalid() { return ui('VALIDATION_ID_INVALID', 'ID 只能包含小写字母、数字、下划线，且以字母开头'); },
    get subjectRequired() { return ui('VALIDATION_SUBJECT_REQUIRED', '请选择学科'); },
    get subjectNameEmpty() { return ui('VALIDATION_SUBJECT_NAME_EMPTY', '学科名称不能为空'); },
    get subjectPrefixInvalid() { return ui('VALIDATION_SUBJECT_PREFIX_INVALID', '缩写词只能包含小写字母、数字、下划线，且以字母开头'); },
    get answerRequired() { return ui('VALIDATION_ANSWER_REQUIRED', '答案不能为空'); },
    get choiceOptionsMin() { return ui('VALIDATION_CHOICE_OPTIONS_MIN', '选择题至少需要两个选项'); },
    get answerMustOption() { return ui('VALIDATION_ANSWER_MUST_OPTION', '答案必须是选项之一'); },
    get deletedOne() { return ui('VALIDATION_DELETED_ONE', '已删除题目'); },
    get subjectUpdated() { return ui('VALIDATION_SUBJECT_UPDATED', '学科已更新'); },
    get subjectAdded() { return ui('VALIDATION_SUBJECT_ADDED', '学科已新增'); }
  };

  function normText(s) {
    return String(s == null ? '' : s).replace(/\s+/g, ' ').trim();
  }

  function dupKey(q) {
    var subject = normText(q.subject);
    var stem = normText(q.stem);
    var type = (q.type || 'choice').trim();
    if (type === 'bool') return subject + '||' + stem + '||<BOOL>';
    var opts = (q.options || []).map(normText).filter(Boolean).sort();
    return subject + '||' + stem + '||' + opts.join('|');
  }

  function saveDupKey(q) {
    return String(q.grade == null ? 0 : q.grade) + '||' + dupKey(q);
  }

  function deletedBatch(n) {
    return ui('VALIDATION_DELETED_BATCH', '已删除 {n} 道题目').replace('{n}', String(n));
  }

  function confirmDeleteOne(id) {
    return ui('VALIDATION_CONFIRM_DELETE_ONE', '确定删除题目 {id} 吗？').replace('{id}', String(id));
  }

  function subjectInUse(name, count) {
    return ui('VALIDATION_SUBJECT_IN_USE', '学科「{name}」下仍有 {count} 道题目，不能删除。请先删除或迁移这些题目。')
      .replace('{name}', String(name)).replace('{count}', String(count));
  }

  function subjectDeleteConfirm(name) {
    return ui('VALIDATION_SUBJECT_DELETE_CONFIRM', '确定删除学科 {name} 吗？').replace('{name}', String(name));
  }

  function errorText(e) {
    if (!e) return ui('ERROR_API_ERROR', '操作失败');
    var code = e.code || '';
    var mapped = code ? ui('ERROR_' + code, '') : '';
    return e.message || mapped || ui('ERROR_API_ERROR', '操作失败');
  }

  function readFile(file, mode) {
    return new Promise(function (resolve, reject) {
      var reader = new FileReader();
      reader.onload = function () { resolve(reader.result); };
      reader.onerror = function () { reject(reader.error || new Error(ui('VALIDATION_READ_FILE_FAILED', '读取文件失败'))); };
      if (mode === 'text') reader.readAsText(file, 'utf-8');
      else reader.readAsArrayBuffer(file);
    });
  }


  function confirmDeleteBatch(n) {
    return ui('VALIDATION_CONFIRM_DELETE_BATCH', '确定删除选中的 {n} 道题目吗？').replace('{n}', String(n));
  }


  function escapeHtml(s) {
    return global.Common && global.Common.esc ? global.Common.esc(s) : String(s == null ? '' : s);
  }

  function escapeAttr(s) {
    return global.Common && global.Common.escapeAttr
      ? global.Common.escapeAttr(s) : String(s == null ? '' : s);
  }

  global.AdminCommon = {
    rules: RULES,
    text: TEXT,
    errorText: errorText,
    readFile: readFile,
    escapeHtml: escapeHtml,
    escapeAttr: escapeAttr,
    dupKey: dupKey,
    saveDupKey: saveDupKey,
    isValidId: function (id) { return RULES.idPattern.test(id); },
    isValidSubjectPrefix: function (p) { return RULES.subjectPrefixPattern.test(p); },
    deletedBatch: deletedBatch,
    confirmDeleteOne: confirmDeleteOne,
    confirmDeleteBatch: confirmDeleteBatch,
    subjectInUse: subjectInUse,
    subjectDeleteConfirm: subjectDeleteConfirm
  };
})(window);
