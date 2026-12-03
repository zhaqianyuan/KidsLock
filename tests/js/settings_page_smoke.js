#!/usr/bin/env node
/**
 * 设置页脚本加载冒烟（无浏览器）：
 * 用最小 DOM stub 执行 settings.js，确认顶层不再因作用域问题抛错，
 * 且 renderCards 真正执行（会去取 #cardsData）。
 */
'use strict';

const path = require('path');

const requested = [];
global.window = global;
global.document = {
  readyState: 'complete',
  getElementById: function (id) {
    requested.push(id);
    return {
      addEventListener: function () {},
      removeEventListener: function () {},
      classList: { add: function () {}, remove: function () {}, contains: function () { return false; } },
      style: {},
      textContent: '',
      appendChild: function () {},
      setAttribute: function () {},
      removeAttribute: function () {},
      getAttribute: function () { return ''; },
      querySelector: function () { return null; },
      querySelectorAll: function () { return []; }
    };
  },
  querySelector: function () { return null; },
  querySelectorAll: function () { return []; },
  addEventListener: function () {},
  createElement: function () {
    return {
      style: {},
      classList: { add: function () {}, remove: function () {} },
      appendChild: function () {},
      setAttribute: function () {},
      removeAttribute: function () {}
    };
  }
};
global.XMLHttpRequest = function () {
  this.open = function () {};
  this.send = function () {};
};

require(path.join(__dirname, '..', '..', 'app', 'src', 'main', 'assets', 'web-remote', 'settings.js'));

var ok = requested.indexOf('cardsData') >= 0;
console.log(ok ? 'ok   renderCards executed' : 'FAIL renderCards not executed');
if (!ok) process.exit(1);
console.log('ALL OK');
