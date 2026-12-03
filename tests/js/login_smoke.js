#!/usr/bin/env node
/** 登录页脚本冒烟：code → 文案，验证 renderAuth 真正执行。 */
'use strict';

const path = require('path');

const elements = {};
function el(id) {
  if (!elements[id]) {
    elements[id] = {
      id: id, textContent: '', hidden: true,
      addEventListener: function () {}, setAttribute: function () {},
      removeAttribute: function () {}
    };
  }
  return elements[id];
}

global.window = global;
el('loginData').textContent = JSON.stringify({error: 'PIN_WRONG', notice: ''});
global.location = {hash: '', pathname: '/', search: ''};
global.history = {replaceState: function () {}};
global.document = {
  readyState: 'complete',
  getElementById: el,
  addEventListener: function () {},
  body: {insertAdjacentHTML: function () {}}
};

require(path.join(__dirname, '..', '..', 'app', 'src', 'main', 'assets', 'web-remote', 'login.js'));

const error = el('loginError');
const ok = error.textContent === 'PIN 错误' && error.hidden === false;
console.log(ok ? 'ok   PIN_WRONG rendered' : 'FAIL ' + JSON.stringify(error.textContent));
if (!ok) process.exit(1);
console.log('ALL OK');
