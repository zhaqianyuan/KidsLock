#!/usr/bin/env node
/**
 * 操作日志页前端冒烟测试（无浏览器）：
 * 用 DOM stub 加载真实的 audit-page.html 模板 + audit.js，验证表格行/空态渲染。
 * 由 tests/test_audit_js_smoke.py 在 CI 里调用。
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

function patchDomStub(NodeProto) {
  if (!NodeProto.addEventListener) {
    NodeProto.addEventListener = function (type, fn) {
      (this._listeners || (this._listeners = [])).push({ type: type, fn: fn });
    };
  }
  if (!NodeProto.focus) NodeProto.focus = function () {};
}

function templateDocument(pageName) {
  const pageHtml = fs.readFileSync(path.join(SHARED, pageName), 'utf8');
  const doc = domStub.createDocument(pageHtml);
  patchDomStub(domStub.Node.prototype);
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

let eventsData = [
  {
    ts: '2026-12-04 08:00:00', event: '管理操作', result: 'ok', code: '',
    duration_ms: 12,
    admin: { session: 's1', ip: '192.168.21.10' },
    device: { model: 'T1', ip: '192.168.21.103' },
    permission: 'accessibility', action: '开启'
  },
  {
    ts: '2026-12-04 08:01:00', event: '登录成功', result: 'ok', code: 'OK',
    duration_ms: 3,
    admin: { session: 's2', ip: '192.168.21.11' },
    device: {}, path: '/login'
  }
];

global.window = global;
const doc = templateDocument('audit-page.html');
global.document = doc;
global.location = { href: '' };

global.fetch = function (url) {
  const u = String(url);
  if (u.indexOf('/api/admin/audit') === 0) {
    return Promise.resolve({ ok: true, json: async () => ({ events: eventsData }) });
  }
  return Promise.resolve({ ok: true, json: async () => ({ version: '2.3.7' }) });
};

function loadScriptFile(name) {
  const code = fs.readFileSync(path.join(SHARED, name), 'utf8');
  // eslint-disable-next-line no-eval
  (0, eval)(code);
}

function fire(el, type) {
  (el._listeners || []).forEach(function (l) {
    if (!type || l.type === type) l.fn.call(el, { target: el });
  });
}

(async function () {
  const source = fs.readFileSync(path.join(SHARED, 'audit.js'), 'utf8');
  check('audit.js 不再拼 HTML', !/<(?:tr|td|div|span)\b/i.test(source));
  check('audit 页含行/空态模板',
    !!doc.templates.auditRowTpl && !!doc.templates.auditEmptyTpl);

  loadScriptFile('audit.js');
  await new Promise(function (r) { setTimeout(r, 20); });

  const rows = doc.getElementById('rows');
  const trs = rows.querySelectorAll('tr');
  check('表格渲染两行', trs.length === 2, 'n=' + trs.length);
  const first = trs[0];
  check('首行时间/事件', first.querySelector('[data-field="ts"]').textContent === '2026-12-04 08:00:00'
    && first.querySelector('[data-field="event"]').textContent === '管理操作');
  check('管理员单元格两行', first.querySelector('[data-field="adminSession"]').textContent === 's1'
    && first.querySelector('[data-field="adminIp"]').textContent === '192.168.21.10');
  check('设备单元格两行', first.querySelector('[data-field="deviceName"]').textContent === 'T1'
    && first.querySelector('[data-field="deviceIp"]').textContent === '192.168.21.103');
  check('操作列拼接权限+动作',
    first.querySelector('[data-field="action"]').textContent === 'accessibility 开启');
  check('结果列含 code', first.querySelector('[data-field="result"]').textContent === 'ok'
    && first.querySelector('[data-field="code"]').textContent === '');
  check('耗时列', first.querySelector('[data-field="duration"]').textContent === '12');
  check('移动端 data-label 保留', first.querySelector('[data-field="ts"]').getAttribute('data-label') === '时间');

  const second = trs[1];
  check('无设备时回退 path', second.querySelector('[data-field="action"]').textContent === '/login');
  check('结果列显示 code', second.querySelector('[data-field="code"]').textContent === 'OK');

  check('版本号回填', doc.getElementById('auditVersion').textContent === '2.3.7');

  // 空列表 → 空态模板
  eventsData = [];
  fire(doc.getElementById('refresh'), 'click');
  await new Promise(function (r) { setTimeout(r, 20); });
  const emptyRows = rows.querySelectorAll('tr');
  check('空列表显示空态', emptyRows.length === 1
    && emptyRows[0].querySelector('[data-field="message"]').textContent === '暂无记录');
  check('空态 colspan=7', emptyRows[0].querySelector('[data-field="message"]').getAttribute('colspan') === '7');

  if (failures.length) {
    console.log('\nFAILED: ' + failures.length + ' check(s): ' + failures.join(', '));
    process.exit(1);
  }
  console.log('\nALL OK');
})().catch(function (err) {
  console.error('SMOKE ERROR: ' + (err && err.stack ? err.stack : err));
  process.exit(1);
});
