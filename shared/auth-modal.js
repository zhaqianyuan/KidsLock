(function () {
  var TEXT = {
    title: '管理员登录', account: '账号', password: '密码', cancel: '取消', submit: '登录',
    passwordChanged: '密码已修改，请重新登录。', changeFailed: '修改失败'};

  'use strict';

  if (document.getElementById('authPasswordModal')) return;

  var html = ''
    + '<div class="modal" id="authPasswordModal" aria-hidden="true">'
    + '  <div class="modal-box auth-modal-box">'
    + '    <h2>' + TEXT.changeTitle + '</h2>'
    + '    <p class="auth-hint">默认密码期间管理页为全局只读，修改密码后即可恢复管理。</p>'
    + '    <div id="authPasswordMsg"></div>'
    + '    <form id="authPasswordForm" class="auth-form">'
    + '      <label>' + TEXT.current + '<input type="password" id="authCurrent" autocomplete="current-password"></label>'
    + '      <label>' + TEXT.newPassword + '<input type="password" id="authNew" autocomplete="new-password"></label>'
    + '      <label>' + TEXT.confirm + '<input type="password" id="authConfirm" autocomplete="new-password"></label>'
    + '      <div class="auth-actions">'
    + '        <button type="button" id="authCancel">' + TEXT.cancel + '</button>'
    + '        <button type="submit" class="primary">' + TEXT.submit + '</button>'
    + '      </div>'
    + '    </form>'
    + '  </div>'
    + '</div>';

  document.body.insertAdjacentHTML('beforeend', html);

  var modal = document.getElementById('authPasswordModal');
  var form = document.getElementById('authPasswordForm');
  var msg = document.getElementById('authPasswordMsg');

  function open() {
    msg.className = '';
    msg.textContent = '';
    modal.classList.add('active');
    modal.setAttribute('aria-hidden', 'false');
    var input = document.getElementById('authCurrent');
    if (input) input.focus();
  }

  function close() {
    modal.classList.remove('active');
    modal.setAttribute('aria-hidden', 'true');
  }

  document.addEventListener('click', function (event) {
    var link = event.target.closest('[data-auth-password]');
    if (!link) return;
    event.preventDefault();
    open();
  });

  var cancel = document.getElementById('authCancel');
  if (cancel) cancel.addEventListener('click', close);

  form.addEventListener('submit', async function (event) {
    event.preventDefault();
    msg.className = '';
    msg.textContent = '';
    try {
      var res = await fetch('/api/admin/password', {
        method: 'POST',
        headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({
          current: document.getElementById('authCurrent').value,
          new_password: document.getElementById('authNew').value,
          confirm: document.getElementById('authConfirm').value
        })
      });
      var data = await res.json().catch(function () { return {}; });
      if (!res.ok || !data.ok) throw new Error(data.error || ('HTTP ' + res.status));
      msg.className = 'auth-ok';
      msg.textContent = TEXT.passwordChanged;
      setTimeout(function () { location.href = '/login'; }, 900);
    } catch (err) {
      msg.className = 'auth-error';
      msg.textContent = err.message || TEXT.changeFailed;
    }
  });
})();
