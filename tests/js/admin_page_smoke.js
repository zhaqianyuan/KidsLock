#!/usr/bin/env node
/**
 * admin 页面前端冒烟测试（无浏览器）：
 * 用最小 DOM stub 加载 shared/admin-*.js，验证模板渲染、按需加载与转义行为。
 * 由 tests/test_admin_js_smoke.py 在 CI 里调用。
 */
'use strict';

const fs = require('fs');
const path = require('path');
const domStub = require('./dom_stub.js');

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

// ---------- DOM stub 补齐（事件/移除/模板 id 查找） ----------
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
  const pageHtml = fs.readFileSync(path.join(SHARED, 'admin-page.html'), 'utf8');
  const doc = domStub.createDocument(pageHtml);
  patchDomStub(domStub.Node.prototype);
  // createDocument 只解析 <template>；把 body 的静态结构也灌进 stub
  const bodyMatch = pageHtml.match(/<body[^>]*>([\s\S]*)<\/body>/i);
  if (bodyMatch) {
    const bodyHtml = bodyMatch[1]
      .replace(/<template[\s\S]*?<\/template>/gi, '')
      .replace(/<script[\s\S]*?<\/script>/gi, '');
    doc.body.appendChild(domStub.parseFragment(bodyHtml));
  }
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

global.window = global;
const doc = templateDocument();
global.document = doc;
global.location = { href: '' };

// ---------- 脚本加载拦截（验证按需加载） ----------
const scriptLoads = [];
const head = doc.createElement('head');
head.appendChild = function (node) {
  scriptLoads.push(node.src);
  fakeModuleFor(node.src || '');
  setTimeout(function () { if (node.onload) node.onload(); }, 0);
  return node;
};
doc.head = head;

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

// ---------- 2. 工具栏模板 ----------
global.AdminShell.mountToolbar({
  mastery: true, excel: true, restore: true, backToDevices: true, backToWeb: true
});
const toolbar = doc.getElementById('adminToolbar');
check('工具栏从模板渲染按钮', !!toolbar && toolbar.querySelectorAll('button').length > 0);
check('新增题目按钮带文案',
  !!doc.getElementById('addBtn') && doc.getElementById('addBtn').textContent.indexOf('新增题目') >= 0,
  doc.getElementById('addBtn') ? doc.getElementById('addBtn').textContent : 'null');
check('新增题目按钮为主按钮', !!doc.getElementById('addBtn') && doc.getElementById('addBtn').className === 'primary');
check('新增题目按钮默认禁用', doc.getElementById('addBtn').disabled === true);
check('导入菜单两项', doc.getElementById('importMenu').querySelectorAll('button').length === 2);
check('导出菜单两项', doc.getElementById('exportMenu').querySelectorAll('button').length === 2);
check('导入按钮带 title', doc.getElementById('importBtn').getAttribute('title') === '导入题库');
check('刷新按钮带文案并默认禁用',
  !!doc.getElementById('refreshBtn')
  && doc.getElementById('refreshBtn').textContent.indexOf('刷新') >= 0
  && doc.getElementById('refreshBtn').disabled === true);
check('返回设备按钮带 data-href',
  !!toolbar.querySelector('[data-href="/devices"]'));

global.AdminShell.mountToolbar({});
check('无 excel 时只有 JSON 导入导出',
  !!doc.getElementById('importJsonBtn') && !!doc.getElementById('exportJsonBtn')
  && !doc.getElementById('importMenu'), 'has importMenu=' + !!doc.getElementById('importMenu'));
check('无 excel 时导出默认禁用', doc.getElementById('exportJsonBtn').disabled === true);

// ---------- 3. 筛选器 / 搜索模板 ----------
global.AdminShell.mountFilters();
const filters = doc.getElementById('adminFilters');
check('筛选器 7 个下拉', filters.querySelectorAll('select').length === 7,
  'n=' + filters.querySelectorAll('select').length);
check('复核状态筛选含待复核/已复核',
  doc.getElementById('filterReview').textContent.indexOf('待复核') >= 0
  && doc.getElementById('filterReview').textContent.indexOf('已复核') >= 0);
check('筛选器文案来自 TEXT',
  doc.getElementById('filterSubject').textContent.indexOf('全部学科') >= 0);
check('题型筛选含选择题/判断题',
  doc.getElementById('filterType').textContent.indexOf('选择题') >= 0
  && doc.getElementById('filterType').textContent.indexOf('判断题') >= 0);
check('清空筛选按钮带 title',
  doc.getElementById('clearFiltersBtn').getAttribute('title') === '清空筛选');

const revQ = [{ id: 'a', review_pending: true }, { id: 'b', review_done_at: 1 }, { id: 'c' }];
const revPending = global.AdminCore.filterQuestions(revQ, { review: 'pending' }, '').list;
const revDone = global.AdminCore.filterQuestions(revQ, { review: 'done' }, '').list;
check('复核状态筛选：待复核只留标记题',
  revPending.length === 1 && revPending[0].id === 'a', JSON.stringify(revPending));
check('复核状态筛选：已复核只留复核过的题',
  revDone.length === 1 && revDone[0].id === 'b', JSON.stringify(revDone));

global.AdminShell.mountSearchStats();
check('搜索框占位文案来自 TEXT',
  (doc.getElementById('searchInput').getAttribute('placeholder') || '').indexOf('搜索ID') === 0);
check('搜索框清空按钮默认隐藏',
  !doc.getElementById('searchClearBtn').classList.contains('show'));
check('统计栏初始文案',
  doc.getElementById('statsText').textContent === '加载中...');

// ---------- 4. 头部图标/颜色清洗（P-27） ----------
global.AdminShell.mountHeader({
  title: 't',
  version: '1.2.3',
  headerIcon: 'fa-book" onload="alert(1)',
  headerIconColor: 'red;background:url(javascript:alert(1))',
  subtitleIcon: '<script>alert(1)</script>'
});
const header = doc.getElementById('adminHeader');
const headerIcon = doc.getElementById('headerIcon');
check('header 注入的 icon 被回退',
  !!headerIcon && headerIcon.className.indexOf('fa-pen-to-square') >= 0,
  headerIcon ? headerIcon.className : 'null');
check('header 注入的 color 被回退',
  !!headerIcon && headerIcon.style.color === '#1d6f9c',
  headerIcon ? headerIcon.style.color : 'null');
check('header 不含注入片段',
  header.textContent.indexOf('onload=') < 0 && header.textContent.indexOf('<script') < 0,
  header.textContent);
check('header 版本号由 textContent 写入',
  doc.getElementById('headerVersion').textContent === '1.2.3');

// ---------- 5. setStatus 走 textContent（P-27） ----------
global.AdminShell.setStatus('saved', '<b>x</b>');
check('setStatus 用 textContent 而非 innerHTML',
  doc.getElementById('saveStatusText').textContent === '<b>x</b>',
  doc.getElementById('saveStatusText').textContent);
check('setStatus 切换图标',
  doc.getElementById('saveStatusIcon').classList.contains('fa-check-circle'));

// ---------- 6. 页脚 / 表格 / toast / 页面警告 ----------
global.AdminShell.mountFooter({ footerNote: 'note' });
check('页脚便签文案', doc.getElementById('adminFooter').textContent === 'note');
global.AdminShell.mountFooter({});
check('无便签时页脚为空', doc.getElementById('adminFooter').textContent === '');

global.AdminShell.mountTableFrame();
check('表格外壳含加载文案',
  doc.getElementById('tableBox').textContent.indexOf('正在加载题库') >= 0);

global.AdminShell.mountToast();
check('toast 容器存在', !!doc.getElementById('toast'));

global.AdminShell.mountPageWarn();
check('页面警告默认隐藏', doc.getElementById('pageWarn').classList.contains('hidden'));
global.AdminShell.showPageWarn('提示');
check('页面警告显示并写入文案',
  !doc.getElementById('pageWarn').classList.contains('hidden')
  && doc.getElementById('pageWarn').textContent === '提示');

// ---------- 6b. AdminCore 统计/空态 + 副标题/删除按钮（DOM 渲染） ----------
const statsHost = doc.createElement('span');
statsHost.appendChild(global.AdminCore.statsNode({
  total: 12, shown: 5, hasFilter: true, totalBad: 2, totalDup: 1
}));
check('统计栏文字与徽标',
  statsHost.textContent.indexOf('共 12 题 · 显示 5 题（已筛选）') === 0
  && statsHost.querySelectorAll('.bad').length === 2,
  statsHost.textContent);
const emptyNode = global.AdminCore.emptyNode(true);
check('空态节点',
  emptyNode.className === 'empty'
  && emptyNode.textContent.indexOf('没有匹配的题目（试试清空筛选）') >= 0,
  emptyNode.textContent);

global.AdminPage.updateDeleteButton(new Set(['a', 'b']));
const delBtn = doc.getElementById('delSelBtn');
check('删除按钮文案带计数',
  !!delBtn && delBtn.textContent.indexOf('删除选中 (2)') >= 0,
  delBtn ? delBtn.textContent : 'null');

global.AdminPage.updateSubhead({ path: '/data/questions.json', questions: 12, subjects: 3 });
const subhead = doc.getElementById('subhead');
check('副标题改用 DOM 填充',
  !!subhead && subhead.textContent.indexOf('/data/questions.json') >= 0
  && !!doc.getElementById('saveStatus'),
  subhead ? subhead.textContent : 'null');
check('副标题路径用 subhead-code 类',
  !!subhead && !!subhead.querySelector('code')
  && subhead.querySelector('code').className === 'subhead-code');

// ---------- 7. 按需加载（P-28） ----------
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

  // ---------- 8. 打开面板时先加载再初始化 ----------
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
  runAuthModalChecks();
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

// ---------- 改密弹窗模板（admin / audit / devices 三页共用） ----------
function runAuthModalChecks() {
  const authDoc = templateDocument();
  global.document = authDoc;
  check('题库页含改密弹窗模板', !!authDoc.templates.authPasswordTpl);
  loadScriptFile('auth-modal.js');
  const modal = authDoc.getElementById('authPasswordModal');
  check('改密弹窗从模板克隆', !!modal && !!authDoc.getElementById('authPasswordForm'));
  check('改密弹窗标题',
    !!modal && modal.querySelector('h2').textContent === '修改管理员密码');
  check('改密弹窗字段标签', !!modal && ['当前密码', '新密码', '确认新密码'].every(function (t) {
    return modal.textContent.indexOf(t) >= 0;
  }), modal ? modal.textContent.slice(0, 80) : 'null');
  check('改密弹窗无 undefined 文案',
    !!modal && modal.textContent.indexOf('undefined') < 0);
  check('改密弹窗三个密码框',
    !!modal && modal.querySelectorAll('input').length === 3);
}

// ---------- 题目表单模板（D-35 / D-36） ----------
function runQuestionFormDomChecks() {
  const formDoc = templateDocument();
  check('题库页含题目表单模板',
    !!formDoc.templates.questionFormTpl && !!formDoc.templates.questionOptionTpl);

  global.document = formDoc;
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

  const modal = formDoc.getElementById('aqModal');
  check('init 从模板克隆 modal', !!modal && !!formDoc.getElementById('aqForm'));
  const idPlaceholder = formDoc.getElementById('aqId').getAttribute('placeholder');
  check('模板标签占位由 TEXT 填充', idPlaceholder === '如 math_g5_q1', String(idPlaceholder));
  check('年级下拉由 TEXT.grades 生成',
    formDoc.getElementById('aqGrade').querySelectorAll('option').length === 9);
  check('题型选项来自模板并填充',
    formDoc.getElementById('aqType').textContent.indexOf('选择题') >= 0);
  check('错误条默认隐藏', formDoc.getElementById('aqWarn').classList.contains('hidden'));
  check('判断题块默认隐藏', formDoc.getElementById('aqBoolBlock').classList.contains('hidden'));
  check('选项列表带 opt-list 类', formDoc.getElementById('aqOptList').classList.contains('opt-list'));
  check('添加选项按钮带 form-add-opt 类',
    formDoc.getElementById('aqAddOpt').classList.contains('form-add-opt'));
  const css = fs.readFileSync(path.join(SHARED, 'admin.css'), 'utf8');
  check('admin.css 用 .fld.hidden 覆盖 common.css 的 .hidden',
    /\.fld\.hidden\s*\{[^}]*display\s*:\s*none/.test(css));
  check('判断题块是 fld 且默认 hidden',
    formDoc.getElementById('aqBoolBlock').classList.contains('fld') &&
    formDoc.getElementById('aqBoolBlock').classList.contains('hidden'));

  Form.open(null);
  check('新增时 modal 激活', modal.classList.contains('active'));
  check('新增标题', formDoc.getElementById('aqTitleText').textContent === '新增题目',
    formDoc.getElementById('aqTitleText').textContent);
  check('新增默认两个空选项行',
    formDoc.getElementById('aqOptList').querySelectorAll('.opt-row').length === 2);
  const firstOpt = formDoc.getElementById('aqOptList').querySelectorAll('.aqOpt')[0];
  check('选项行占位来自 TEXT',
    !!firstOpt && firstOpt.getAttribute('placeholder') === '选项内容');
  check('新增时显示自动生成提示',
    formDoc.getElementById('aqIdAuto').textContent === '自动生成' &&
    formDoc.getElementById('aqIdManual').textContent === '，或手动填写');
  check('学科下拉来自 getSubjects',
    formDoc.getElementById('aqSubject').querySelectorAll('option').length === 2);

  const typeEl = formDoc.getElementById('aqType');
  function fireTypeChange() {
    (typeEl._listeners || []).forEach(function (l) {
      if (l.type === 'change') l.fn.call(typeEl, { target: typeEl });
    });
  }
  typeEl.value = 'bool';
  fireTypeChange();
  check('切到判断题隐藏选项与答案输入',
    formDoc.getElementById('aqOptionsBlock').classList.contains('hidden') &&
    formDoc.getElementById('aqAnswerBlock').classList.contains('hidden'));
  check('切到判断题显示正确/错误', !formDoc.getElementById('aqBoolBlock').classList.contains('hidden'));
  typeEl.value = 'choice';
  fireTypeChange();
  check('切回选择题恢复选项与答案输入',
    !formDoc.getElementById('aqOptionsBlock').classList.contains('hidden') &&
    !formDoc.getElementById('aqAnswerBlock').classList.contains('hidden') &&
    formDoc.getElementById('aqBoolBlock').classList.contains('hidden'));

  Form.open({
    id: 'q1', subject: '数学', grade: 5, type: 'choice',
    options: ['A', 'B', 'C'], answer: 'B', stem: 's', difficulty: 2
  });
  check('编辑选择题重建选项行',
    formDoc.getElementById('aqOptList').querySelectorAll('.aqOpt').length === 3);
  check('编辑标题', formDoc.getElementById('aqTitleText').textContent === '编辑题目');
  check('编辑时标题图标切换', formDoc.getElementById('aqTitleIcon').classList.contains('fa-pen'));

  Form.open({
    id: 'q2', subject: '数学', grade: 5, type: 'bool',
    answer: '正确', stem: 's', difficulty: 1
  });
  check('判断题显示 bool 块', !formDoc.getElementById('aqBoolBlock').classList.contains('hidden'));
  check('判断题隐藏选择题块', formDoc.getElementById('aqOptionsBlock').classList.contains('hidden'));
  const trueBtn = formDoc.getElementById('aqBoolBlock').querySelectorAll('.bool-choice')
    .filter(function (b) { return b.getAttribute('data-answer') === '正确'; })[0];
  check('判断题答案按钮高亮', !!trueBtn && trueBtn.classList.contains('selected-true'));

  formDoc.getElementById('aqCancel').onclick();
  check('取消关闭 modal', !modal.classList.contains('active'));

  // ---------- 复核状态（D-42 PR-C） ----------
  const pendingQ = {
    id: 'review_q1', subject: '数学', grade: 5, type: 'choice',
    stem: '待复核测试题', options: ['甲', '乙'], answer: '甲',
    review_pending: true, review_flag_at: 1765000000000, review_flag_by: 'test107'
  };
  Form.open(pendingQ);
  const rvBtn = formDoc.getElementById('aqReviewDone');
  const rvStatus = formDoc.getElementById('aqReviewStatus');
  check('待复核时显示复核完成按钮', !!rvBtn && !rvBtn.classList.contains('hidden'));
  check('复核完成按钮有文案',
    (rvBtn.textContent || '').indexOf('复核完成') >= 0, rvBtn ? rvBtn.textContent : 'null');
  check('待复核状态行含反馈来源',
    (rvStatus.textContent || '').indexOf('待复核') >= 0
    && (rvStatus.textContent || '').indexOf('test107') >= 0, rvStatus.textContent);
  check('待复核状态行不出现 undefined',
    (rvStatus.textContent || '').indexOf('undefined') < 0, rvStatus.textContent);

  Form.open({ id: 'review_q2', subject: '数学', grade: 5, type: 'choice',
    stem: '普通题', options: ['甲', '乙'], answer: '甲' });
  check('非待复核时隐藏按钮与状态行',
    rvBtn.classList.contains('hidden') && rvStatus.classList.contains('hidden'));
  formDoc.getElementById('aqCancel').onclick();
}

// ---------- 学科 / 导入 / 掌握度面板模板（D-35） ----------
async function runPanelDomChecks() {
  const panelDoc = templateDocument();
  global.document = panelDoc;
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
  const asModal = panelDoc.getElementById('asModal');
  check('学科面板从模板克隆', !!asModal && !!panelDoc.getElementById('asList'));
  check('学科面板打开', asModal.classList.contains('active'));
  const subjRows = panelDoc.getElementById('asList').querySelectorAll('.subj-row');
  check('学科列表渲染两行', subjRows.length === 2, 'n=' + subjRows.length);
  const mathRow = subjRows.filter(function (r) {
    return r.querySelector('[data-field="name"]').textContent === '数学';
  })[0];
  check('学科行显示缩写与题数', !!mathRow
    && mathRow.querySelector('[data-field="prefix"]').textContent === 'math'
    && mathRow.querySelector('[data-field="count"]').textContent === '2');
  mathRow.querySelector('.asEdit').onclick();
  check('学科编辑弹窗回填',
    panelDoc.getElementById('asEditModal').classList.contains('active')
    && panelDoc.getElementById('asName').value === '数学'
    && panelDoc.getElementById('asPrefix').value === 'math');
  check('学科编辑标题', panelDoc.getElementById('asFormTitle').textContent === '编辑学科');
  panelDoc.getElementById('asCancel').onclick();
  check('学科编辑关闭', !panelDoc.getElementById('asEditModal').classList.contains('active'));

  // 导入面板
  global.AdminImportPanel.init({
    allowedTypes: ['json'], notify: function () {}, onImport: async function () { return {}; }
  });
  global.AdminImportPanel.open('json');
  const aiModal = panelDoc.getElementById('aiModal');
  check('导入面板从模板克隆', !!aiModal && aiModal.classList.contains('active'));
  check('导入面板单类型隐藏类型块', panelDoc.getElementById('aiTypeBlock').classList.contains('hidden'));
  check('导入面板类型按钮 1 个',
    panelDoc.getElementById('aiTypes').querySelectorAll('button').length === 1);
  check('导入面板默认仅新增', panelDoc.getElementById('aiModeNew').checked === true
    && panelDoc.getElementById('aiModeUpdate').checked === false);
  check('导入面板未选文件提示', panelDoc.getElementById('aiFile').textContent === '尚未选择文件');
  panelDoc.getElementById('aiCancel').onclick();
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
  await panelDoc.getElementById('masteryRefreshBtn').onclick();
  const body = panelDoc.getElementById('masteryBody');
  check('掌握度面板从模板克隆', !!body && !!panelDoc.getElementById('masteryModal'));
  check('掌握度路径回填',
    panelDoc.getElementById('masteryPath').textContent === '/data/mastery.json');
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
