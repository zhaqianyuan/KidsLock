(function (global) {
  'use strict';

  var RULES = {
    idPattern: /^[a-z][a-z0-9_]*$/,
    subjectPrefixPattern: /^[a-z][a-z0-9_]*$/,
    minChoiceOptions: 2
  };

  var TEXT = {
    idEmpty: 'ID 不能为空',
    idExists: 'ID 已存在',
    idConflict: '新 ID 与已有题目冲突',
    idInvalid: 'ID 只能包含小写字母、数字、下划线，且以字母开头',
    subjectRequired: '请选择学科',
    subjectNameEmpty: '学科名称不能为空',
    subjectPrefixInvalid: '缩写词只能包含小写字母、数字、下划线，且以字母开头',
    answerRequired: '答案不能为空',
    choiceOptionsMin: '选择题至少需要两个选项',
    answerMustOption: '答案必须是选项之一',
    deletedOne: '已删除题目',
    subjectUpdated: '学科已更新',
    subjectAdded: '学科已新增'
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
    return '已删除 ' + n + ' 道题目';
  }

  function confirmDeleteOne(id) {
    return '确定删除题目 ' + id + ' 吗？';
  }

  function subjectInUse(name, count) {
    return '学科「' + name + '」下仍有 ' + count + ' 道题目，不能删除。请先删除或迁移这些题目。';
  }

  function subjectDeleteConfirm(name) {
    return '确定删除学科 ' + name + ' 吗？';
  }

  global.AdminCommon = {
    rules: RULES,
    text: TEXT,
    normText: normText,
    dupKey: dupKey,
    saveDupKey: saveDupKey,
    isValidId: function (id) { return RULES.idPattern.test(id); },
    isValidSubjectPrefix: function (p) { return RULES.subjectPrefixPattern.test(p); },
    deletedBatch: deletedBatch,
    confirmDeleteOne: confirmDeleteOne,
    subjectInUse: subjectInUse,
    subjectDeleteConfirm: subjectDeleteConfirm
  };
})(window);
