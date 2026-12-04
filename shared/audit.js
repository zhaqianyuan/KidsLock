(function () {
  var TEXT = {loading: '加载中...', empty: '暂无记录', loadFailed: '加载失败：', time: '时间', event: '事件', admin: '管理员', device: '设备', action: '操作', result: '结果', duration: '耗时'};

  function cloneTpl(id) {
    var tpl = document.getElementById(id);
    return tpl && tpl.content ? tpl.content.firstElementChild.cloneNode(true) : null;
  }

  function setField(root, name, value) {
    var el = root.querySelector('[data-field="' + name + '"]');
    if (el) el.textContent = value == null ? '' : String(value);
  }

  async function load() {
    var type = document.getElementById('type').value;
    var rows = document.getElementById('rows');
    try {
      var res = await fetch('/api/admin/audit?limit=200' + (type ? '&type=' + encodeURIComponent(type) : ''));
      if (res.status === 401) {
        location.href = '/login';
        return;
      }
      var data = await res.json();
      var frag = document.createDocumentFragment();
      var list = data.events || [];
      if (!list.length) {
        var empty = cloneTpl('auditEmptyTpl');
        if (empty) { setField(empty, 'message', TEXT.empty); frag.appendChild(empty); }
      } else {
        list.forEach(function (e) {
          var tr = cloneTpl('auditRowTpl');
          if (!tr) return;
          var dev = e.device || {};
          var adm = e.admin || {};
          var action = [e.permission, e.action].filter(Boolean).join(' ');
          setField(tr, 'ts', e.ts);
          setField(tr, 'event', e.event);
          setField(tr, 'adminSession', adm.session);
          setField(tr, 'adminIp', adm.ip);
          setField(tr, 'deviceName', dev.model || dev.key || '');
          setField(tr, 'deviceIp', dev.ip || '');
          setField(tr, 'action', action || e.path || '');
          setField(tr, 'result', e.result);
          setField(tr, 'code', e.code || '');
          setField(tr, 'duration', e.duration_ms || '');
          frag.appendChild(tr);
        });
      }
      rows.textContent = '';
      rows.appendChild(frag);
    } catch (err) {
      var row = cloneTpl('auditEmptyTpl');
      if (!row) return;
      setField(row, 'message', TEXT.loadFailed + (err.message || err));
      rows.textContent = '';
      rows.appendChild(row);
    }
  }

  document.getElementById('refresh').addEventListener('click', load);
  document.getElementById('type').addEventListener('change', load);
  fetch('/api/admin/bootstrap').then(function (r) {
    if (r.status === 401) {
      location.href = '/login';
      return null;
    }
    return r.json();
  }).then(function (d) {
    if (!d) return;
    var el = document.getElementById('auditVersion');
    if (el && d && d.version) el.textContent = d.version;
  }).catch(function () {});
  load();
})();
