#!/usr/bin/env node
/**
 * admin 页面前端冒烟测试（无浏览器）：
 * 用最小 DOM stub 加载 shared/admin-*.js，验证按需加载与转义行为。
 * 由 tests/test_admin_js_smoke.py 在 CI 里调用。
 */
'use strict';

const fs = require('fs');
const path = require('path');

const ROOT = path.resolve(__dirname, '..', '..');
const SHARED = path.join(ROOT, 'shared');

const failures = [];
function check(name, cond, detail) {
  if (cond) {
    console.log('ok   ' + name);
  } else {
    console.log('FAIL ' + name + (detail ? ' :: ' + detail : ''));
    failures.push(name);
  }
}

// ---------- 最小 DOM stub ----------
const elements = {};

function makeNode(tag) {
  const node = {
    tagName: tag,
    nodeName: tag,
    childNodes: [],
    style: {},
    dataset: {},
    attributes: {},
    textContent: '',
    innerHTML: '',
    className: '',
    src: '',
    _listeners: [],
    classList: {
      add() {},
      remove() {},
      toggle() {},
      contains() { return false; }
    },
    setAttribute(k, v) { this.attributes[k] = v; },
    getAttribute(k) { return Object.prototype.hasOwnProperty.call(this.attributes, k) ? this.attributes[k] : null; },
    removeAttribute(k) { delete this.attributes[k]; },
    hasAttribute(k) { return Object.prototype.hasOwnProperty.call(this.attributes, k); },
    appendChild(child) { this.childNodes.push(child); return child; },
    insertBefore(child) { this.childNodes.push(child); return child; },
    removeChild(child) {
      const i = this.childNodes.indexOf(child);
      if (i >= 0) this.childNodes.splice(i, 1);
      return child;
    },
    replaceChild(next, prev) {
      const i = this.childNodes.indexOf(prev);
      if (i >= 0) this.childNodes[i] = next;
      return prev;
    },
    addEventListener(type, fn) { this._listeners.push({ type, fn }); },
    removeEventListener() {},
    querySelector() { return null; },
    querySelectorAll() { return []; },
    contains() { return false; },
    focus() {},
    click() {},
    cloneNode() { return makeNode(tag); }
  };
  return node;
}

const head = makeNode('head');
const body = makeNode('body');

const scriptLoads = [];

function fakeModuleFor(src) {
  if (src.indexOf('admin-question-form.js') >= 0) {
    global.AdminQuestionForm = {
      inited: false,
      openedWith: null,
      init() { this.inited = true; },
      open(q) { this.openedWith = q; }
    };
  } else if (src.indexOf('admin-subject-panel.js') >= 0) {
    global.AdminSubjectPanel = {
      inited: false,
      opened: false,
      init() { this.inited = true; },
      open() { this.opened = true; }
    };
  } else if (src.indexOf('admin-import-panel.js') >= 0) {
    global.AdminImportPanel = {
      inited: false,
      openedWith: null,
      init() { this.inited = true; },
      open(t) { this.openedWith = t; }
    };
  } else if (src.indexOf('admin-mastery.js') >= 0) {
    global.AdminMastery = { init() {} };
  }
}

head.appendChild = function (node) {
  head.childNodes.push(node);
  scriptLoads.push(node.src);
  fakeModuleFor(node.src || '');
  setTimeout(function () { if (node.onload) node.onload(); }, 0);
  return node;
};

global.window = global;
global.document = {
  head: head,
  body: body,
  documentElement: makeNode('html'),
  createElement: makeNode,
  createTextNode(text) { return { nodeValue: text, textContent: text }; },
  getElementById(id) { return elements[id] || null; },
  querySelector() { return null; },
  querySelectorAll() { return []; },
  addEventListener() {},
  removeEventListener() {}
};
global.location = { href: '' };
global.setTimeout = setTimeout;
global.clearTimeout = clearTimeout;
global.console = console;

function loadScriptFile(name) {
  const code = fs.readFileSync(path.join(SHARED, name), 'utf8');
  // eslint-disable-next-line no-eval
  (0, eval)(code);
}

// ---------- 题目表单模板（D-35 / D-36） ----------
// 表单已改成从 admin-page.html 的模板克隆；这里补上 dom_stub 缺失的事件/移除能力，
// 并用真实模板验证 init/open 的 DOM 结构，避免只靠静态检查。
function patchDomStub(NodeProto) {
  if (!NodeProto.addEventListener) {
    NodeProto.addEventListener = function (type, fn) {
      (this._listeners || (this._listeners = [])).push({ type: type, fn: fn });
    };
  }
  if (!NodeProto.removeChild) {
    NodeProto.removeChild = function (child) {
      const i = this.children.indexOf(child);
      if (i >= 0) this.children.splice(i, 1);
      if (child) child.parentNode = null;
      return child;
    };
  }
  if (!NodeProto.remove) {
    NodeProto.remove = function () {
      if (this.parentNode) this.parentNode.removeChild(this);
    };
  }
  if (!NodeProto.focus) NodeProto.focus = function () {};
}

function templateDocument() {
  const domStub = require('./dom_stub.js');
  const pageHtml = fs.readFileSync(path.join(SHARED, 'admin-page.html'), 'utf8');
  const doc = domStub.createDocument(pageHtml);
  patchDomStub(domStub.Node.prototype);
  doc.getElementById = function (id) {
    if (doc.templates[id]) return doc.templates[id];
    let found = null;
    (function walk(node) {
      (node.children || []).forEach(function (child) {
        if (found || child.nodeType === 3) return;
        if (child.getAttribute && child.getAttribute('id') === id) { found = child; return; }
        walk(child);
      });
    })(doc.body);
    return found;
  };
  doc.querySelector = function () { return null; };
  doc.querySelectorAll = function () { return []; };
  return doc;
}

function runQuestionFormDomChecks() {
  const doc = templateDocument();
  check('题库页含题目表单模板',
    !!doc.templates.questionFormTpl && !!doc.templates.questionOptionTpl);

  global.document = doc;
  delete global.AdminQuestionForm;
  loadScriptFile('admin-question-form.js');
  const Form = global.AdminQuestionForm;
  check('题目表单模块导出 init/open',
    !!Form && typeof Form.init === 'function' && typeof Form.open === 'function');

  const source = fs.readFileSync(path.join(SHARED, 'admin-question-form.js'), 'utf8');
  check('题目表单模块不再内联 HTML 标签',
    !/<(?:div|span|button|input|select|label|textarea)\b/i.test(source));

  Form.init({
    getSubjects: function () { return [{ name: '数学' }, { name: '语文' }]; },
    getQuestions: function () { return []; },
    onSave: function () { return Promise.resolve(); }
  });

  const modal = doc.getElementById('aqModal');
  check('init 从模板克隆 modal', !!modal && !!doc.getElementById('aqForm'));
  const idPlaceholder = doc.getElementById('aqId').getAttribute('placeholder');
  check('模板标签占位由 TEXT 填充', idPlaceholder === '如 math_g5_q1', String(idPlaceholder));
  check('年级下拉由 TEXT.grades 生成',
    doc.getElementById('aqGrade').querySelectorAll('option').length === 9);
  check('题型选项来自模板并填充',
    doc.getElementById('aqType').textContent.indexOf('选择题') >= 0);
  check('错误条默认隐藏', doc.getElementById('aqWarn').classList.contains('hidden'));
  check('判断题块默认隐藏', doc.getElementById('aqBoolBlock').classList.contains('hidden'));
  check('选项列表带 opt-list 类', doc.getElementById('aqOptList').classList.contains('opt-list'));
  check('添加选项按钮带 form-add-opt 类',
    doc.getElementById('aqAddOpt').classList.contains('form-add-opt'));
  const css = fs.readFileSync(path.join(SHARED, 'admin.css'), 'utf8');
  check('admin.css 用 .fld.hidden 覆盖 common.css 的 .hidden',
    /\.fld\.hidden\s*\{[^}]*display\s*:\s*none/.test(css));
  check('判断题块是 fld 且默认 hidden',
    doc.getElementById('aqBoolBlock').classList.contains('fld') &&
    doc.getElementById('aqBoolBlock').classList.contains('hidden'));

  Form.open(null);
  check('新增时 modal 激活', modal.classList.contains('active'));
  check('新增标题', doc.getElementById('aqTitleText').textContent === '新增题目',
    doc.getElementById('aqTitleText').textContent);
  check('新增默认两个空选项行',
    doc.getElementById('aqOptList').querySelectorAll('.opt-row').length === 2);
  const firstOpt = doc.getElementById('aqOptList').querySelectorAll('.aqOpt')[0];
  check('选项行占位来自 TEXT',
    !!firstOpt && firstOpt.getAttribute('placeholder') === '选项内容');
  check('新增时显示自动生成提示',
    doc.getElementById('aqIdAuto').textContent === '自动生成' &&
    doc.getElementById('aqIdManual').textContent === '，或手动填写');
  check('学科下拉来自 getSubjects',
    doc.getElementById('aqSubject').querySelectorAll('option').length === 2);

  const typeEl = doc.getElementById('aqType');
  function fireTypeChange() {
    (typeEl._listeners || []).forEach(function (l) {
      if (l.type === 'change') l.fn.call(typeEl, { target: typeEl });
    });
  }
  typeEl.value = 'bool';
  fireTypeChange();
  check('切到判断题隐藏选项与答案输入',
    doc.getElementById('aqOptionsBlock').classList.contains('hidden') &&
    doc.getElementById('aqAnswerBlock').classList.contains('hidden'));
  check('切到判断题显示正确/错误', !doc.getElementById('aqBoolBlock').classList.contains('hidden'));
  typeEl.value = 'choice';
  fireTypeChange();
  check('切回选择题恢复选项与答案输入',
    !doc.getElementById('aqOptionsBlock').classList.contains('hidden') &&
    !doc.getElementById('aqAnswerBlock').classList.contains('hidden') &&
    doc.getElementById('aqBoolBlock').classList.contains('hidden'));

  Form.open({
    id: 'q1', subject: '数学', grade: 5, type: 'choice',
    options: ['A', 'B', 'C'], answer: 'B', stem: 's', difficulty: 2
  });
  check('编辑选择题重建选项行',
    doc.getElementById('aqOptList').querySelectorAll('.aqOpt').length === 3);
  check('编辑标题', doc.getElementById('aqTitleText').textContent === '编辑题目');
  check('编辑时标题图标切换', doc.getElementById('aqTitleIcon').classList.contains('fa-pen'));

  Form.open({
    id: 'q2', subject: '数学', grade: 5, type: 'bool',
    answer: '正确', stem: 's', difficulty: 1
  });
  check('判断题显示 bool 块', !doc.getElementById('aqBoolBlock').classList.contains('hidden'));
  check('判断题隐藏选择题块', doc.getElementById('aqOptionsBlock').classList.contains('hidden'));
  const trueBtn = doc.getElementById('aqBoolBlock').querySelectorAll('.bool-choice')
    .filter(function (b) { return b.getAttribute('data-answer') === '正确'; })[0];
  check('判断题答案按钮高亮', !!trueBtn && trueBtn.classList.contains('selected-true'));

  doc.getElementById('aqCancel').onclick();
  check('取消关闭 modal', !modal.classList.contains('active'));
}

// ---------- 学科 / 导入 / 掌握度面板模板（D-35） ----------
async function runPanelDomChecks() {
  const doc = templateDocument();
  global.document = doc;
  delete global.AdminSubjectPanel;
  delete global.AdminImportPanel;
  delete global.AdminMastery;
  loadScriptFile('admin-subject-panel.js');
  loadScriptFile('admin-import-panel.js');
  loadScriptFile('admin-mastery.js');

  ['admin-subject-panel.js', 'admin-import-panel.js', 'admin-mastery.js'].forEach(function (name) {
    const src = fs.readFileSync(path.join(SHARED, name), 'utf8');
    check(name + ' 不再内联 HTML',
      !/<(?:div|span|button|input|select|label|details|summary|i|code)\b/i.test(src));
  });

  // 学科面板
  const subjects = [{ name: '数学', prefix: 'math' }, { name: '语文', prefix: 'yuwen' }];
  const questions = [{ subject: '数学' }, { subject: '数学' }, { subject: '语文' }];
  global.AdminSubjectPanel.init({
    getSubjects: function () { return subjects; },
    getQuestions: function () { return questions; },
    notify: function () {},
    onRefresh: async function () {},
    onSave: async function () {},
    onDelete: async function () {}
  });
  global.AdminSubjectPanel.open();
  const asModal = doc.getElementById('asModal');
  check('学科面板从模板克隆', !!asModal && !!doc.getElementById('asList'));
  check('学科面板打开', asModal.classList.contains('active'));
  const subjRows = doc.getElementById('asList').querySelectorAll('.subj-row');
  check('学科列表渲染两行', subjRows.length === 2, 'n=' + subjRows.length);
  const mathRow = subjRows.filter(function (r) {
    return r.querySelector('[data-field="name"]').textContent === '数学';
  })[0];
  check('学科行显示缩写与题数', !!mathRow
    && mathRow.querySelector('[data-field="prefix"]').textContent === 'math'
    && mathRow.querySelector('[data-field="count"]').textContent === '2');
  mathRow.querySelector('.asEdit').onclick();
  check('学科编辑弹窗回填',
    doc.getElementById('asEditModal').classList.contains('active')
    && doc.getElementById('asName').value === '数学'
    && doc.getElementById('asPrefix').value === 'math');
  check('学科编辑标题', doc.getElementById('asFormTitle').textContent === '编辑学科');
  doc.getElementById('asCancel').onclick();
  check('学科编辑关闭', !doc.getElementById('asEditModal').classList.contains('active'));

  // 导入面板
  global.AdminImportPanel.init({
    allowedTypes: ['json'], notify: function () {}, onImport: async function () { return {}; }
  });
  global.AdminImportPanel.open('json');
  const aiModal = doc.getElementById('aiModal');
  check('导入面板从模板克隆', !!aiModal && aiModal.classList.contains('active'));
  check('导入面板单类型隐藏类型块', doc.getElementById('aiTypeBlock').classList.contains('hidden'));
  check('导入面板类型按钮 1 个',
    doc.getElementById('aiTypes').querySelectorAll('button').length === 1);
  check('导入面板默认仅新增', doc.getElementById('aiModeNew').checked === true
    && doc.getElementById('aiModeUpdate').checked === false);
  check('导入面板未选文件提示', doc.getElementById('aiFile').textContent === '尚未选择文件');
  doc.getElementById('aiCancel').onclick();
  check('导入面板关闭', !aiModal.classList.contains('active'));

  // 掌握度面板（假 fetch 返回两个孩子：空 ID + childA）
  global.fetch = function () {
    return Promise.resolve({
      ok: true,
      json: function () {
        return Promise.resolve({
          path: '/data/mastery.json',
          mastery: { childA: { '小数乘法': 0.85 }, '': {} },
          all_knowledge: ['小数乘法', '分数'],
          stats: {
            childA: {
              '2026-12-03': {
                answered: 10, correct: 8, wrong: 2, lock_rounds: 3, practice_rounds: 1
              }
            }
          },
          today: '2026-12-03'
        });
      }
    });
  };
  global.AdminMastery.init();
  await doc.getElementById('masteryRefreshBtn').onclick();
  const body = doc.getElementById('masteryBody');
  check('掌握度面板从模板克隆', !!body && !!doc.getElementById('masteryModal'));
  check('掌握度路径回填',
    doc.getElementById('masteryPath').textContent === '/data/mastery.json');
  const legend = body.querySelector('.m-legend');
  check('掌握度图例 5 档', !!legend
    && legend.querySelectorAll('[data-text]').length === 5
    && legend.textContent.indexOf('熟练 ≥80%') >= 0
    && legend.textContent.indexOf('未练习') >= 0);
  const children = body.querySelectorAll('.m-child');
  check('掌握度两张孩子卡', children.length === 2, 'n=' + children.length);
  const emptyChild = children[0];
  check('空 ID 用占位并显示无数据',
    emptyChild.querySelector('[data-field="name"]').textContent === '(空ID)'
    && emptyChild.querySelector('[data-field="today"]').textContent === '今日暂无答题数据'
    && emptyChild.querySelector('[data-field="avg"]').textContent === '平均 0%');
  const childA = children[1];
  check('掌握度孩子进度/今日/平均',
    childA.querySelector('[data-field="progress"]').textContent === '已练习 1 个知识点 / 题库共 2 个'
    && childA.querySelector('[data-field="today"]').textContent.indexOf('今日答题 10 题') === 0
    && childA.querySelector('[data-field="avg"]').textContent === '平均 85%');
  const rows = childA.querySelectorAll('.m-row');
  check('掌握度按知识点出行', rows.length === 2, 'n=' + rows.length);
  const learned = rows.filter(function (r) {
    return r.querySelector('[data-field="value"]').textContent === '85%';
  })[0];
  check('已练习行用等级色并设宽度', !!learned
    && learned.querySelector('.m-bar').querySelector('i').classList.contains('lv-excellent')
    && learned.querySelector('.m-bar').querySelector('i').style.width === '85%');
  const untrained = rows.filter(function (r) {
    return r.querySelector('[data-field="value"]').textContent === '—';
  })[0];
  check('未练习行灰条与提示', !!untrained
    && untrained.querySelector('[data-field="key"]')
      .querySelector('.untrained').textContent === '分数（未练习）'
    && untrained.querySelector('.m-bar').querySelector('i').classList.contains('lv-none'));
}

['common.js', 'admin-common.js', 'admin-core.js', 'admin-api.js',
 'admin-page.js', 'admin-boot.js', 'admin-shell.js'].forEach(loadScriptFile);

// ---------- 1. 转义 ----------
check('escapeAttr 转义 & < > "',
  global.Common.escapeAttr('a&b<c>"d') === 'a&amp;b&lt;c&gt;&quot;d',
  global.Common.escapeAttr('a&b<c>"d'));

// ---------- 2. 头部图标/颜色清洗（P-27） ----------
elements.adminHeader = makeNode('div');
global.AdminShell.mountHeader({
  title: 't',
  headerIcon: 'fa-book" onload="alert(1)',
  headerIconColor: 'red;background:url(javascript:alert(1))',
  subtitleIcon: '<script>alert(1)</script>'
});
const headerHtml = elements.adminHeader.innerHTML;
check('header 注入的 icon 被回退', headerHtml.indexOf('fa-pen-to-square') >= 0, headerHtml);
check('header 注入的 color 被回退', headerHtml.indexOf('#1d6f9c') >= 0, headerHtml);
check('header 不含注入片段', headerHtml.indexOf('onload=') < 0 && headerHtml.indexOf('<script') < 0, headerHtml);

// ---------- 3. setStatus 走 textContent（P-27） ----------
elements.saveStatus = makeNode('span');
global.AdminShell.setStatus('saved', '<b>x</b>');
const statusText = (elements.saveStatus.childNodes || [])
  .map(function (n) { return n.nodeValue || ''; }).join('');
check('setStatus 用文本节点而非 innerHTML',
  elements.saveStatus.innerHTML === '' && statusText.indexOf('<b>x</b>') >= 0,
  'html=' + elements.saveStatus.innerHTML + ' text=' + statusText);

// ---------- 4. 按需加载（P-28） ----------
const before = scriptLoads.length;
global.AdminCommon.ensureModule('form').then(function () {
  return global.AdminCommon.ensureModule('form');
}).then(function () {
  const formLoads = scriptLoads.filter(function (s) { return s.indexOf('admin-question-form.js') >= 0; });
  check('ensureModule 重复调用只加载一次', formLoads.length === 1, JSON.stringify(formLoads));
  check('按需加载路径带版本号', /admin-question-form\.js\?v=\d+/.test(formLoads[0] || ''), formLoads[0]);
  check('首页不预加载 form/subjects/import',
    scriptLoads.length === before + 1,
    JSON.stringify(scriptLoads));

  // ---------- 5. 打开面板时先加载再初始化 ----------
  global.AdminPage.initPanels({
    adapter: {},
    getSubjects: function () { return []; },
    getQuestions: function () { return []; },
    importTypes: ['json'],
    importMenu: false
  });
  global.openAdd();
  return new Promise(function (resolve) { setTimeout(resolve, 30); });
}).then(function () {
  check('openAdd 加载并初始化 AdminQuestionForm', global.AdminQuestionForm.inited === true);
  check('openAdd 真正打开表单', global.AdminQuestionForm.openedWith === null && global.AdminQuestionForm.inited);
  global.openSubjects();
  return new Promise(function (resolve) { setTimeout(resolve, 30); });
}).then(function () {
  check('openSubjects 加载并打开学科面板',
    global.AdminSubjectPanel && global.AdminSubjectPanel.inited && global.AdminSubjectPanel.opened);
  global.pickJson();
  return new Promise(function (resolve) { setTimeout(resolve, 30); });
}).then(function () {
  check('pickJson 加载并打开导入面板',
    global.AdminImportPanel && global.AdminImportPanel.inited && global.AdminImportPanel.openedWith === 'json');
}).then(function () {
  runQuestionFormDomChecks();
  return runPanelDomChecks();
}).then(function () {
  if (failures.length) {
    console.log('\nFAILED: ' + failures.length + ' check(s): ' + failures.join(', '));
    process.exit(1);
  }
  console.log('\nALL CHECKS PASSED');
}).catch(function (err) {
  console.error('SMOKE ERROR: ' + (err && err.stack ? err.stack : err));
  process.exit(1);
});
