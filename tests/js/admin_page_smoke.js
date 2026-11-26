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
  if (failures.length) {
    console.log('\nFAILED: ' + failures.length + ' check(s): ' + failures.join(', '));
    process.exit(1);
  }
  console.log('\nALL CHECKS PASSED');
}).catch(function (err) {
  console.error('SMOKE ERROR: ' + (err && err.stack ? err.stack : err));
  process.exit(1);
});
