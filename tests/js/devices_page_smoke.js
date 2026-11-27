#!/usr/bin/env node
/**
 * 设备页权限徽标冒烟测试（无浏览器）：
 * 用最小 DOM stub 加载 shared/devices-common.js，验证三排布局与全屏通知徽标。
 * 由 tests/test_devices_js_smoke.py 在 CI 里调用。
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
global.window = global;
global.document = {
  getElementById: () => null,
  querySelector: () => null,
  querySelectorAll: () => [],
  addEventListener: () => {},
  createElement: () => ({ style: {}, classList: { add() {}, remove() {} }, appendChild() {} }),
  body: { appendChild() {}, classList: { add() {}, remove() {} } },
};
global.location = { href: '' };
global.localStorage = { getItem: () => null, setItem: () => {} };
global.setTimeout = (fn) => 0;
global.clearTimeout = () => {};

// Common 工具（与 shared/common.js 行为一致的最小实现）
global.Common = {
  formatTime(value) {
    return String(value == null ? '' : value);
  },
  fetchJson() {
    return Promise.resolve({});
  },
  esc(value) {
    return String(value == null ? '' : value)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;');
  },
};

// 加载被测脚本
const source = fs.readFileSync(path.join(SHARED, 'devices-common.js'), 'utf8');
// eslint-disable-next-line no-new-func
new Function('window', 'document', 'Common', source)(global, global.document, global.Common);

const Devices = global.DevicesPage;
if (!Devices || typeof Devices.permissionHtml !== 'function') {
  console.log('FAIL 未导出 permissionHtml（导出名：' + Object.keys(global).join(',') + '）');
  process.exit(1);
}

const device = {
  permissions_reported: true,
  permissions_stale: false,
  permissions: {
    overlay: true,
    accessibility: true,
    full_screen_intent: false,
    notifications: true,
    device_owner: false,
    profile_owner: false,
    uninstall_blocked: false,
    notification_access: true,
  },
  battery_state: 'IGNORED',
  adb_state: 'ENABLED',
};

const html = Devices.permissionHtml(device);
const rows = (html.match(/perm-row/g) || []).length;
check('三排布局', rows === 3, 'perm-row 数量=' + rows);
check('包含全屏通知徽标', html.includes('全屏通知'));
check('通知权限已改名为通知栏', html.includes('通知栏') && !html.includes('通知权限'));
check('全屏通知为关闭状态', /perm bad[^>]*>[^<]*全屏通知/.test(html));
check('第一排列顺序：悬浮窗在无障碍之前',
  html.indexOf('悬浮窗') >= 0 && html.indexOf('悬浮窗') < html.indexOf('无障碍'));
const rowStarts = [];
const rowRe = /perm-row/g;
let rowMatch;
while ((rowMatch = rowRe.exec(html)) !== null) rowStarts.push(rowMatch.index);
const thirdRow = rowStarts[2];
check('电池与 ADB 在第三排',
  thirdRow != null && html.indexOf('电池') > thirdRow && html.indexOf('ADB') > thirdRow,
  'thirdRow=' + thirdRow + ' battery=' + html.indexOf('电池') + ' adb=' + html.indexOf('ADB'));

// 未知（None）时显示灰色 unknown
const unknown = Object.assign({}, device, {
  permissions: Object.assign({}, device.permissions, { full_screen_intent: null }),
});
const unknownHtml = Devices.permissionHtml(unknown);
check('未知全屏通知为 unknown 样式', /perm unknown[^>]*>[^<]*全屏通知/.test(unknownHtml));

// ---------- 重命名：卡片标题展示自定义名 + ✎ ----------
const renamed = Object.assign({}, device, {
  model: 'ross', display_name: '客厅电视', key: 'k1', device_id: 'abc',
  app_label: '在线', device_label: '在线', web_state: 'WEB_ON', web_status: 'Web 正常',
  web_port: 8081, can_edit_port: false, app_version: '2.0.4',
});
const cardHtml = Devices.card(renamed);
const titleMatch = cardHtml.match(/class="device-name"[\s\S]*?<\/div>/);
check('卡片标题用自定义名',
  cardHtml.includes('客厅电视') && (!titleMatch || titleMatch[0].indexOf('ross') < 0),
  titleMatch ? titleMatch[0].slice(0, 120) : 'no title');
check('含重命名按钮', cardHtml.includes('data-action="rename"'));
check('重命名按钮带当前自定义名', cardHtml.includes('data-name="客厅电视"'));

const plain = Object.assign({}, renamed, { display_name: '' });
const plainHtml = Devices.card(plain);
check('未重命名时显示 model', plainHtml.includes('ross'));

if (failures.length) {
  console.log('\nFAILED: ' + failures.join(', '));
  process.exit(1);
}
console.log('\nALL OK');
