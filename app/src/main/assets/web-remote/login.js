/* 登录页脚本（D-35）：SSO ticket 处理，文案在本页 TEXT。 */
(function () {
  'use strict';
  var TEXT = {
    ssoFailed: 'SSO 登录失败',
    notices: {
      SESSION_EXPIRED: '会话已过期，请重新登录',
      PIN_CHANGED: '家长 PIN 已修改，请重新登录'
    },
    errors: {
      PIN_WRONG: 'PIN 错误',
      PIN_RETRY: '尝试次数过多，请 {0} 秒后重试'
    }
  };

  function fill(tpl, values) {
    return tpl.replace(/\{(\d+)\}/g, function (m, i) {
      return values[i] == null ? '' : values[i];
    });
  }

  function readLogin() {
    var node = document.getElementById('loginData');
    if (!node) return {};
    try { return JSON.parse(node.textContent || '{}') || {}; } catch (e) { return {}; }
  }

  function renderAuth() {
    var data = readLogin();
    var notice = document.getElementById('loginNotice');
    var error = document.getElementById('loginError');
    if (notice && data.notice) {
      var n = String(data.notice).split('|');
      var nt = TEXT.notices[n[0]];
      if (nt) { notice.textContent = fill(nt, [n[1] || '']); notice.hidden = false; }
    }
    if (error && data.error) {
      var e = String(data.error).split('|');
      var et = TEXT.errors[e[0]];
      if (et) { error.textContent = fill(et, [e[1] || '']); error.hidden = false; }
    }
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', renderAuth);
  } else {
    renderAuth();
  }

  var m = (location.hash || '').match(/^#sso=(.+)$/);
  if (!m) return;
  var ticket = m[1];
  history.replaceState(null, '', location.pathname + location.search);
  fetch('/api/app/web-sso', {
    method: 'POST',
    credentials: 'same-origin',
    headers: {'Content-Type': 'application/x-www-form-urlencoded'},
    body: 'ticket=' + encodeURIComponent(ticket)
  }).then(function (r) {
    if (r.ok) location.replace('/dashboard');
    else document.body.insertAdjacentHTML('afterbegin', '<div class=err>' + TEXT.ssoFailed + '</div>');
  }).catch(function () {
    document.body.insertAdjacentHTML('afterbegin', '<div class=err>' + TEXT.ssoFailed + '</div>');
  });
})();

