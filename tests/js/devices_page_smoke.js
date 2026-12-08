#!/usr/bin/env node
/**
 * 设备页冒烟测试：用 DOM stub 加载真实 shared/common.js + devices-common.js，
 * 校验模板化后的权限徽章与设备卡结构。
 */
'use strict';

const fs = require('fs');
const path = require('path');
const {createDocument} = require('./dom_stub.js');

const ROOT = path.resolve(__dirname, '..', '..');
const SHARED = path.join(ROOT, 'shared');

const failures = [];
function check(name, cond, detail) {
  if (cond) console.log('ok   ' + name);
  else { console.log('FAIL ' + name + (detail ? ' :: ' + detail : '')); failures.push(name); }
}

const pageHtml = fs.readFileSync(path.join(SHARED, 'devices-page.html'), 'utf8');
global.window = global;
global.document = createDocument(pageHtml);
global.location = {href: ''};
global.localStorage = {getItem: () => null, setItem: () => {}};
global.setTimeout = () => 0;
global.clearTimeout = () => {};

function loadScriptFile(name) {
  const code = fs.readFileSync(path.join(SHARED, name), 'utf8');
  (0, eval)(code);
}

loadScriptFile('common.js');
loadScriptFile('devices-common.js');

const Devices = global.DevicesPage;
if (!Devices || typeof Devices.permissionHtml !== 'function' || typeof Devices.card !== 'function') {
  console.log('FAIL 未导出 permissionHtml/card');
  process.exit(1);
}

const device = {
  permissions_reported: true,
  permissions_stale: false,
  permissions: {
    overlay: true, accessibility: true, full_screen_intent: false, notifications: true,
    device_owner: false, profile_owner: false, uninstall_blocked: false, notification_access: true,
  },
  battery_state: 'IGNORED',
  adb_state: 'ENABLED',
  adb_port_5555: true,
};

const perm = Devices.permissionHtml(device);
const rows = perm.querySelectorAll('.perm-row');
check('三排布局', rows.length === 3, 'perm-row=' + rows.length);

const text = perm.textContent;
check('包含全屏通知徽标', text.indexOf('全屏通知') >= 0);
check('通知权限已改名为通知栏', text.indexOf('通知栏') >= 0 && text.indexOf('通知权限') < 0);

const chips = perm.querySelectorAll('.perm');
const full = chips.filter(function (c) { return c.textContent.indexOf('全屏通知') >= 0; })[0];
check('全屏通知为关闭状态', !!full && full.classList.contains('bad'));

const firstRow = rows[0].textContent;
check('第一排顺序：无障碍在悬浮窗之前',
  firstRow.indexOf('无障碍') >= 0 && firstRow.indexOf('无障碍') < firstRow.indexOf('悬浮窗'));

const third = rows[2].textContent;
check('电池与 ADB 在第三排', third.indexOf('电池优化') >= 0 && third.indexOf('ADB') >= 0);

const unknown = Object.assign({}, device, {
  permissions: Object.assign({}, device.permissions, {full_screen_intent: null}),
});
const unknownChip = Devices.permissionHtml(unknown).querySelectorAll('.perm')
  .filter(function (c) { return c.textContent.indexOf('全屏通知') >= 0; })[0];
check('未知全屏通知为 unknown 样式', !!unknownChip && unknownChip.classList.contains('unknown'));

const renamed = Object.assign({}, device, {
  model: 'ross', display_name: '客厅电视', key: 'k1', device_id: 'abc',
  app_label: '在线', device_label: '在线', web_state: 'WEB_ON', web_status: 'Web 正常',
  web_port: 8081, can_edit_port: false, app_version: '2.0.4',
});
const card = Devices.card(renamed);
const name = card.querySelector('.device-name').textContent;
check('卡片标题用自定义名', name.indexOf('客厅电视') >= 0 && name.indexOf('ross') < 0, name);
const rename = card.querySelector('[data-action="rename"]');
check('含重命名按钮', !!rename);
check('重命名按钮带当前自定义名', !!rename && rename.getAttribute('data-name') === '客厅电视');

const plain = Object.assign({}, renamed, {display_name: ''});
const plainName = Devices.card(plain).querySelector('.device-name').textContent;
check('未重命名时显示 model', plainName.indexOf('ross') >= 0, plainName);


const refreshCard = Devices.card(Object.assign({}, renamed, {
  web_enabled: true, web_listening: true, refresh_supported: true,
}));
const refreshBtn = refreshCard.querySelector('.device-refresh-btn');
check('强制刷新按钮使用 device-refresh-btn 样式', !!refreshBtn && refreshBtn.getAttribute('data-action') === 'refresh');
const portCard = Devices.card(Object.assign({}, renamed, {can_edit_port: true}));
check('可编辑端口时显示修改端口按钮', !!portCard.querySelector('[data-action="port"]'));
const portEdit = portCard.querySelector('[data-action="port"]');
check('修改端口按钮带图标文案',
  !!portEdit && portEdit.textContent.indexOf('修改端口') >= 0,
  portEdit ? portEdit.textContent : 'null');

// ---------- 升级弹窗默认隐藏（D-36：不用内联 style） ----------
const upgradeTpl = global.document.templates.upgradeModalTpl
  && global.document.templates.upgradeModalTpl.content;
const upgradeExisting = upgradeTpl && upgradeTpl.querySelector('#upgradeExisting');
const upgradeLog = upgradeTpl && upgradeTpl.querySelector('#upgradeLog');
check('升级弹窗：已有 APK 下拉默认 hidden 类',
  !!upgradeExisting && upgradeExisting.classList.contains('hidden'));
check('升级弹窗：日志链接默认 hidden 类',
  !!upgradeLog && upgradeLog.classList.contains('hidden'));

if (failures.length) {
  console.log('\nFAILED: ' + failures.join(', '));
  process.exit(1);
}
console.log('\nALL OK');
