(function (global) {
  'use strict';

  var RULES = {
    idPattern: /^[a-z][a-z0-9_]*$/,
    subjectPrefixPattern: /^[a-z][a-z0-9_]*$/,
    minChoiceOptions: 2,
    maxChoiceOptions: 12
  };

  var TEXT = {
    confirmDeleteSelected: '确定删除选中的 {0} 道题目吗？',
    unknownModule: '未知模块：{0}',
    moduleLoadFailed: '模块加载失败：{0}',
    idEmpty: 'ID 不能为空',
    idExists: 'ID 已存在',
    idConflict: '新 ID 与已有题目冲突',
    idInvalid: 'ID 只能包含小写字母、数字、下划线，且以字母开头',
    subjectRequired: '请选择学科',
    subjectNameEmpty: '学科名称不能为空',
    subjectPrefixInvalid: '缩写词只能包含小写字母、数字、下划线，且以字母开头',
    answerRequired: '答案不能为空',
    choiceOptionsMin: '选择题至少需要两个选项',
    choiceOptionsMax: '选择题最多 12 个选项',
    answerMustOption: '答案必须是选项之一',
    deletedOne: '已删除题目',
    subjectUpdated: '学科已更新',
    subjectAdded: '学科已新增',
    deletedBatch: '已删除 {0} 道题目',
    confirmDeleteOne: '确定删除题目 {0} 吗？',
    subjectInUse: '学科「{0}」下仍有 {1} 道题目，不能删除。请先删除或迁移这些题目。',
    subjectDeleteConfirm: '确定删除学科 {0} 吗？',
    defaultError: '操作失败',
    readFileFailed: '读取文件失败',
    errors: {
      BAD_JSON: '数据格式错误',
      BAD_PARAMS: '参数错误',
      ANSWER_INVALID: '答案校验失败',
      DUPLICATE_QUESTION: '题目重复',
      SAVE_FAILED: '保存失败',
      SUBJECT_ERROR: '学科操作失败',
      UNKNOWN_ACTION: '未知操作',
      IMPORT_PARSE_FAILED: '文件解析失败',
      IMPORT_EMPTY: '文件中没有有效题目',
      IMPORT_FAILED: '导入失败',
      OPENPYXL_MISSING: '缺少 Excel 解析组件',
      PAYLOAD_TOO_LARGE: '请求内容过大，请减小文件或拆分后重试',
      HEADERS_TOO_LARGE: '请求头过大',
      LENGTH_REQUIRED: '请求缺少 Content-Length',
      BAD_CONTENT_LENGTH: 'Content-Length 无效',
      NOT_FOUND: '接口不存在',
      UNAUTHORIZED: '未登录',
      API_ERROR: '操作失败',
      NETWORK_ERROR: '网络请求失败'
    }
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

  function fill(tpl, values) {
    return String(tpl).replace(/\{(\d+)\}/g, function (m, i) {
      return values[i] == null ? '' : values[i];
    });
  }

  function deletedBatch(n) {
    return fill(TEXT.deletedBatch, [n]);
  }

  function confirmDeleteOne(id) {
    return fill(TEXT.confirmDeleteOne, [id]);
  }

  function subjectInUse(name, count) {
    return fill(TEXT.subjectInUse, [name, count]);
  }

  function subjectDeleteConfirm(name) {
    return fill(TEXT.subjectDeleteConfirm, [name]);
  }

  function errorText(e) {
    if (!e) return TEXT.defaultError;
    if (e.code && TEXT.errors[e.code] && !e.message) return TEXT.errors[e.code];
    return e.message || (e.code && TEXT.errors[e.code]) || TEXT.defaultError;
  }


  function readFile(file, mode) {
    return new Promise(function (resolve, reject) {
      var reader = new FileReader();
      reader.onload = function () { resolve(reader.result); };
      reader.onerror = function () { reject(reader.error || new Error(TEXT.readFileFailed)); };
      if (mode === 'text') reader.readAsText(file, 'utf-8');
      else reader.readAsArrayBuffer(file);
    });
  }


  function confirmDeleteBatch(n) {
    return fill(TEXT.confirmDeleteSelected, [n]);
  }


  function escapeHtml(s) {
    return global.Common && global.Common.esc ? global.Common.esc(s) : String(s == null ? '' : s);
  }

  function escapeAttr(s) {
    return global.Common && global.Common.escapeAttr
      ? global.Common.escapeAttr(s) : String(s == null ? '' : s);
  }

  function cloneTpl(id) {
    var tpl = document.getElementById(id);
    return tpl && tpl.content ? tpl.content.firstElementChild.cloneNode(true) : null;
  }

  /** 克隆多根模板（fragment），用于 `<template>` 内有多个并列根节点的情况。 */
  function cloneTplAll(id) {
    var tpl = document.getElementById(id);
    return tpl && tpl.content ? tpl.content.cloneNode(true) : null;
  }

  /** 支持 `shell.filterSubject` 这类嵌套键。 */
  function lookup(table, key) {
    if (!table || key == null) return undefined;
    if (key.indexOf('.') < 0) return table[key];
    var cur = table;
    key.split('.').forEach(function (part) {
      cur = cur == null ? cur : cur[part];
    });
    return cur;
  }

  /** 模板静态文案填充：data-text / data-placeholder / data-title（D-36 文案归前端 TEXT）。 */
  function applyText(root, table) {
    if (!root || !table) return root;
    root.querySelectorAll('[data-text]').forEach(function (el) {
      var value = lookup(table, el.getAttribute('data-text'));
      if (value != null) el.textContent = value;
    });
    root.querySelectorAll('[data-placeholder]').forEach(function (el) {
      var value = lookup(table, el.getAttribute('data-placeholder'));
      if (value != null) el.setAttribute('placeholder', value);
    });
    root.querySelectorAll('[data-title]').forEach(function (el) {
      var value = lookup(table, el.getAttribute('data-title'));
      if (value != null) el.setAttribute('title', value);
    });
    return root;
  }

  /** 按需加载的管理页模块；只在真正打开对应面板时下载。 */
  var MODULE_SRC = {
    form: '/admin-question-form.js?v=17',
    subjects: '/admin-subject-panel.js?v=10',
    import: '/admin-import-panel.js?v=12',
    mastery: '/admin-mastery.js?v=11'
  };
  var moduleLoads = {};

  function ensureModule(name) {
    var src = MODULE_SRC[name];
    if (!src) return Promise.reject(new Error(fill(TEXT.unknownModule, [name])));
    if (moduleLoads[name]) return moduleLoads[name];
    moduleLoads[name] = new Promise(function (resolve, reject) {
      var s = document.createElement('script');
      s.src = src;
      s.async = true;
      s.onload = function () { resolve(); };
      s.onerror = function () {
        delete moduleLoads[name];
        reject(new Error(fill(TEXT.moduleLoadFailed, [name])));
      };
      document.head.appendChild(s);
    });
    return moduleLoads[name];
  }

  global.AdminCommon = {
    rules: RULES,
    text: TEXT,
    errorText: errorText,
    readFile: readFile,
    escapeHtml: escapeHtml,
    escapeAttr: escapeAttr,
    cloneTpl: cloneTpl,
    cloneTplAll: cloneTplAll,
    applyText: applyText,
    ensureModule: ensureModule,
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
