(function () {
  'use strict';
  var text = {ok: '', fail: ''};
  var node = document.getElementById('passwordText');
  if (node) {
    try { text = JSON.parse(node.textContent || '{}'); } catch (e) { }
  }
  document.getElementById('pwdForm').addEventListener('submit', async function (e) {
    e.preventDefault();
    var msg = document.getElementById('msg');
    msg.className = '';
    msg.textContent = '';
    try {
      var res = await fetch('/api/admin/password', {
        method: 'POST',
        headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({
          current: document.getElementById('current').value,
          new_password: document.getElementById('newPassword').value,
          confirm: document.getElementById('confirm').value
        })
      });
      var data = await res.json().catch(function () { return {}; });
      if (!res.ok || !data.ok) throw new Error(data.error || ('HTTP ' + res.status));
      msg.className = 'auth-ok';
      msg.textContent = text.ok;
      setTimeout(function () { location.href = '/login'; }, 800);
    } catch (err) {
      msg.className = 'auth-error';
      msg.textContent = err.message || text.fail;
    }
  });
})();
