/* 重启过渡页脚本（D-35）。 */
(function () {
  'use strict';
  var TEXT = {
    checking: '正在检测 Web 服务…',
    notReady: '重启未完成，请稍后再试'
  };
  window.checkWebHealth = function () {
    var s = document.getElementById('rebootStatus');
    if (s) s.textContent = TEXT.checking;
    fetch('/api/app/web-health', {cache: 'no-store'}).then(function (r) {
      if (!r.ok) throw new Error('not ready');
      return r.json();
    }).then(function () {
      location.href = '/settings';
    }).catch(function () {
      if (s) s.textContent = TEXT.notReady;
    });
  };

  document.addEventListener('click', function (e) {
    var el = e.target && e.target.closest ? e.target.closest('[data-action]') : null;
    if (el && el.getAttribute('data-action') === 'checkWebHealth') window.checkWebHealth();
  });
})();
