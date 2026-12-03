/* 一次性提示（flash，D-34）：服务端只给 code，本文件按页面 FLASH_TEXT 渲染。
 * code 支持逗号分隔多条，参数用 | 分隔（如 PIN_RETRY|12）。
 * 设置页文案在 SETTINGS_TEXT.flash；概览/日志页各自定义 window.FLASH_TEXT。
 */
(function (root) {
  'use strict';

  function texts() {
    if (root.FLASH_TEXT) return root.FLASH_TEXT;
    if (root.SETTINGS_TEXT && root.SETTINGS_TEXT.flash) return root.SETTINGS_TEXT.flash;
    return {};
  }

  function readFlash() {
    var node = root.document.getElementById('flashData');
    if (!node) return '';
    try {
      var value = JSON.parse(node.textContent || '""');
      return typeof value === 'string' ? value : '';
    } catch (e) {
      return '';
    }
  }

  function present() {
    var code = readFlash();
    if (!code) return;
    var box = root.document.getElementById('flashBox');
    if (!box) return;
    var table = texts();
    var parts = String(code).split(',');
    var out = [];
    for (var i = 0; i < parts.length; i++) {
      var seg = parts[i].split('|');
      var tpl = table[seg[0]];
      if (!tpl) continue;
      out.push(tpl.replace(/\{0\}/g, seg[1] || ''));
    }
    if (!out.length) return;
    box.textContent = out.join('；');
    box.hidden = false;
  }

  if (root.document.readyState === 'loading') {
    root.document.addEventListener('DOMContentLoaded', present);
  } else {
    present();
  }
})(typeof window !== 'undefined' ? window : null);
