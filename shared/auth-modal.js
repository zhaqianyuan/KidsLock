(function () {
  'use strict';

  var TEXT = {
    changeTitle: '修改管理员密码',
    current: '当前密码',
    newPassword: '新密码',
    confirm: '确认新密码',
    cancel: '取消',
    submit: '保存',
    passwordChanged: '密码已修改，请重新登录。',
    changeFailed: '修改失败'
  };

  if (document.getElementById('authPasswordModal')) return;

  var tpl = document.getElementById('authPasswordTpl');
  if (!tpl || !tpl.content) return;

  var modal = tpl.content.firstElementChild.cloneNode(true);
  [['changeTitle', TEXT.changeTitle], ['current', TEXT.current],
    ['newPassword', TEXT.newPassword], ['confirm', TEXT.confirm],
    ['cancel', TEXT.cancel], ['submit', TEXT.submit]].forEach(function (pair) {
    var el = modal.querySelector('[data-text="' + pair[0] + '"]');
    if (el) el.textContent = pair[1];
  });
  document.body.appendChild(modal);

  var form = modal.querySelector('#authPasswordForm');
  var msg = modal.querySelector('#authPasswordMsg');
  var currentInput = modal.querySelector('#authCurrent');
  var newInput = modal.querySelector('#authNew');
  var confirmInput = modal.querySelector('#authConfirm');

  function open() {
    msg.className = '';
    msg.textContent = '';
    modal.classList.add('active');
    modal.setAttribute('aria-hidden', 'false');
    if (currentInput) currentInput.focus();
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

  var cancel = modal.querySelector('#authCancel');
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
          current: currentInput ? currentInput.value : '',
          new_password: newInput ? newInput.value : '',
          confirm: confirmInput ? confirmInput.value : ''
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
