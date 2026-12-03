(function () {
  var TEXT = {loading: '加载中...', empty: '暂无记录', loadFailed: '加载失败：', time: '时间', event: '事件', admin: '管理员', device: '设备', action: '操作', result: '结果', duration: '耗时'};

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
        html += '<tr><td data-label="' + TEXT.time + '">' + esc(e.ts) + '</td><td data-label="' + TEXT.event + '">' + esc(e.event) + '</td>'
          + '<td data-label="' + TEXT.admin + '">' + esc(adm.session) + '<br>' + esc(adm.ip) + '</td>'
          + '<td data-label="' + TEXT.device + '">' + esc(dev.model || dev.key || '') + '<br>' + esc(dev.ip || '') + '</td>'
          + '<td data-label="' + TEXT.action + '">' + esc(action || e.path || '') + '</td>'
          + '<td data-label="' + TEXT.result + '">' + esc(e.result) + ' ' + esc(e.code || '') + '</td>'
          + '<td data-label="' + TEXT.duration + '">' + esc(e.duration_ms || '') + '</td></tr>';
      });
      rows.innerHTML = html || '<tr><td colspan="7">' + TEXT.empty + '</td></tr>';
    } catch (err) {
      rows.innerHTML = '<tr><td colspan="7">' + TEXT.loadFailed + esc(err.message || err) + '</td></tr>';
    }
  }

  document.getElementById('refresh').addEventListener('click', load);
  document.getElementById('type').addEventListener('change', load);
  fetch('/api/admin/bootstrap').then(function (r) { return r.json(); }).then(function (d) {
    var el = document.getElementById('auditVersion');
    if (el && d && d.version) el.textContent = d.version;
  }).catch(function () {});
  load();
})();
