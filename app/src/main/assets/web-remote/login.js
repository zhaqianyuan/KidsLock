/* 登录页脚本（D-35）：SSO ticket 处理，文案在本页 TEXT。 */
(function () {
  'use strict';
  var TEXT = {ssoFailed: 'SSO 登录失败'};
  var m = (location.hash || '').match(/^#sso=(.+)$/);
  if (!m) return;
  var ticket = m[1];
  history.replaceState(null, '', location.pathname + location.search);
  fetch('/api/web-sso', {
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
