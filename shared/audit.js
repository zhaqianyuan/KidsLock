(function () {
  function esc(value) {
    return String(value == null ? '' : value).replace(/[&<>"']/g, function (c) {
      return {'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'}[c];
    });
  }

  async function load() {
    var type = document.getElementById('type').value;
    var rows = document.getElementById('rows');
    try {
      var res = await fetch('/api/audit?limit=200' + (type ? '&type=' + encodeURIComponent(type) : ''));
      var data = await res.json();
      var html = '';
      (data.events || []).forEach(function (e) {
        var dev = e.device || {};
        var adm = e.admin || {};
        var action = [e.permission, e.action].filter(Boolean).join(' ');
        html += '<tr><td>' + esc(e.ts) + '</td><td>' + esc(e.event) + '</td>'
          + '<td>' + esc(adm.session) + '<br>' + esc(adm.ip) + '</td>'
          + '<td>' + esc(dev.model || dev.key || '') + '<br>' + esc(dev.ip || '') + '</td>'
          + '<td>' + esc(action || e.path || '') + '</td>'
          + '<td>' + esc(e.result) + ' ' + esc(e.code || '') + '</td>'
          + '<td>' + esc(e.duration_ms || '') + '</td></tr>';
      });
      rows.innerHTML = html || '<tr><td colspan="7">暂无记录</td></tr>';
    } catch (err) {
      rows.innerHTML = '<tr><td colspan="7">加载失败：' + esc(err.message || err) + '</td></tr>';
    }
  }

  document.getElementById('refresh').addEventListener('click', load);
  document.getElementById('type').addEventListener('change', load);
  load();
})();
