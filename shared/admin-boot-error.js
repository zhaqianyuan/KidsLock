(function () {
  'use strict';
  var text = {error: ''};
  var node = document.getElementById('adminBootText');
  if (node) {
    try { text = JSON.parse(node.textContent || '{}'); } catch (e) { }
  }
  function showAdminBootError(e) {
    var detail = e && e.message ? e.message : e;
    var msg = String(text.error || '').replace('{0}', detail);
    var sub = document.getElementById('subhead');
    if (sub) { sub.textContent = msg; return; }
    var box = document.createElement('div');
    box.className = 'err admin-boot-error';
    box.textContent = msg;
    document.body.insertBefore(box, document.body.firstChild);
  }
  AdminBoot.startFromBootstrap().catch(function (e) {
    showAdminBootError(e);
    if (window.console && console.error) console.error(e);
  });
  window.addEventListener('unhandledrejection', function (ev) {
    showAdminBootError(ev.reason);
  });
})();
