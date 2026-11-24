(function (global) {
  'use strict';

  var Common = global.Common;
  var UI = global.UiMessages || {
    get: function (section, key, fallback) { return fallback == null ? key : fallback; },
    load: function () { return Promise.resolve({}); },
    apply: function () {}
  };
  var PERM_LABELS = {
    accessibility: ['LABEL_PERM_ACCESSIBILITY', '无障碍'],
    notification_access: ['LABEL_PERM_NOTIFICATION_ACCESS', '通知使用权'],
    overlay: ['LABEL_PERM_OVERLAY', '悬浮窗'],
    notifications: ['LABEL_PERM_NOTIFICATIONS', '通知权限']
  };
  var currentDevices = [];
  var mergeSource = '';

  function ui(key, vars, fallback) {
    var text = UI.get('devices', key, fallback == null ? key : fallback);
    Object.keys(vars || {}).forEach(function (name) {
      text = text.replace('{' + name + '}', String(vars[name]));
    });
    return text;
  }

  function toast(msg, error) {
    var el = document.getElementById('adminToast');
    if (!el) return;
    el.textContent = msg;
    el.className = 'toast show' + (error ? ' error' : '');
    clearTimeout(el._timer);
    el._timer = setTimeout(function () { el.className = 'toast'; }, 2500);
  }

  function badgeClass(state) {
    if (state === 'WEB_ON') return 'web-ok';
    if (state === 'WEB_OFF' || state === 'WEB_ON_ERROR') return 'web-bad';
    return 'web-unknown';
  }

  function appClass(d) {
    if (d.device_state === 'DEVICE_ONLY_ONLINE') return 'device-only';
    if (d.device_state === 'ONLINE') return 'online';
    if (d.device_state === 'OLD_ONLINE') return 'old';
    return 'offline';
  }

  function permissionHtml(d) {
    if (!d.permissions_reported) {
      return '<div class="permissions-hint"><i class="fas fa-circle-info"></i> '
        + Common.esc(ui('PERMISSION_UNAVAILABLE')) + '</div>';
    }
    var html = '<div class="permissions' + (d.permissions_stale ? ' stale' : '') + '">';
    Object.keys(PERM_LABELS).forEach(function (key) {
      var ok = !!(d.permissions && d.permissions[key]);
      html += '<span class="perm ' + (ok ? 'ok' : 'bad') + '">'
        + (ok ? '✔ ' : '✘ ') + Common.esc(ui(PERM_LABELS[key][0], null, PERM_LABELS[key][1])) + '</span>';
    });
    html += '</div>';
    if (d.permissions_stale) {
      html += '<div class="permissions-hint">' + Common.esc(ui('PERMISSION_STALE')) + '</div>';
    }
    return html;
  }

  function card(d) {
    var key = Common.esc(d.key);
    var html = '<div class="device-card" data-key="' + key + '">';
    html += '<div class="device-head"><div><div class="device-name"><i class="fas fa-tv"></i> '
      + Common.esc(d.model || ui('UNKNOWN_DEVICE')) + '</div><div class="device-id">'
      + Common.esc(d.device_id || d.child_id || '') + '</div></div>'
      + '<span class="device-badge ' + appClass(d) + '">' + Common.esc(d.device_label || d.app_label) + '</span></div>';
    html += '<div class="device-meta">' + Common.esc(d.ip || '-') + ' · App '
      + Common.esc(d.app_version || '-') + '</div>';
    html += '<div class="device-grid">';
    html += '<div class="device-field"><label>' + Common.esc(ui('LABEL_APP_ONLINE')) + '</label><span>' + Common.esc(d.app_label) + '</span></div>';
    html += '<div class="device-field"><label>' + Common.esc(ui('LABEL_WEB_STATUS')) + '</label><span><span class="device-badge '
      + badgeClass(d.web_state || '') + '">' + Common.esc(d.web_status || ui('WEB_UNKNOWN')) + '</span></span></div>';
    html += '<div class="device-field"><label>' + Common.esc(ui('LABEL_LAST_HEARTBEAT')) + '</label><span>' + Common.esc(Common.formatTime(d.last_seen)) + '</span></div>';
    html += '<div class="device-field"><label>' + Common.esc(ui('LABEL_LAST_FETCH')) + '</label><span>' + Common.esc(Common.formatTime(d.last_fetch)) + '</span></div>';
    html += '<div class="device-field"><label>' + Common.esc(ui('LABEL_WEB_PORT')) + '</label><span>' + Common.esc(String(d.web_port || 8080)) + '</span></div>';
    html += '<div class="device-field"><label>' + Common.esc(ui('LABEL_LAST_WEB_PROBE')) + '</label><span>' + Common.esc(Common.formatTime(d.last_web_probe)) + '</span></div>';
    html += '</div>';
    html += permissionHtml(d);
    html += '<div class="device-actions">';
    if (d.web_url) {
      html += '<a href="' + Common.esc(d.web_url) + '" target="_blank" rel="noopener">'
        + '<i class="fas fa-arrow-up-right-from-square"></i> ' + Common.esc(ui('OPEN_ADMIN')) + '</a>';
    }
    if (d.can_edit_port) {
      html += '<button type="button" data-action="port" data-key="' + key + '" data-port="'
        + Number(d.web_port || 8080) + '"><i class="fas fa-pen"></i> ' + Common.esc(ui('EDIT_PORT')) + '</button>';
    }
    html += '<button type="button" data-action="merge" data-key="' + key + '">'
      + '<i class="fas fa-code-merge"></i> ' + Common.esc(ui('MERGE_ACTION')) + '</button>';
    html += '<button type="button" class="danger" data-action="delete" data-key="' + key + '">'
      + '<i class="fas fa-trash-alt"></i> ' + Common.esc(ui('DELETE_DEVICE')) + '</button>';
    html += '</div></div>';
    return html;
  }

  async function load() {
    var list = document.getElementById('devicesList');
    var status = document.getElementById('devicesStatus');
    if (!list) return;
    status.textContent = ui('LOADING');
    try {
      var data = await Common.fetchJson('/api/devices');
      currentDevices = data.devices || [];
      status.textContent = ui('DEVICE_COUNT', {count: currentDevices.length});
      list.innerHTML = currentDevices.length
        ? '<div class="devices-list">' + currentDevices.map(card).join('') + '</div>'
        : '<div class="empty">' + Common.esc(ui('NO_DEVICES')) + '</div>';
    } catch (e) {
      currentDevices = [];
      status.textContent = ui('LOAD_FAILED', {detail: e.message || e});
      list.innerHTML = '';
    }
  }

  async function editPort(key, current) {
    var value = global.prompt(ui('PORT_PROMPT'), String(current || 8080));
    if (value == null || value === '') return;
    try {
      await Common.fetchJson('/api/devices/port', {
        method: 'POST', headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({key: key, port: Number(value)})
      });
      toast(ui('TOAST_PORT_SAVED'));
      load();
    } catch (e) {
      toast(ui('TOAST_PORT_FAILED', {detail: e.message || e}), true);
    }
  }

  async function removeDevice(key) {
    if (!global.confirm(ui('DELETE_CONFIRM'))) return;
    try {
      await Common.fetchJson('/api/devices/delete', {
        method: 'POST', headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({key: key})
      });
      toast(ui('TOAST_DEVICE_DELETED'));
      load();
    } catch (e) {
      toast(ui('TOAST_DELETE_FAILED', {detail: e.message || e}), true);
    }
  }

  function closeMerge() {
    var modal = document.getElementById('mergeModal');
    if (modal) modal.classList.remove('open');
    mergeSource = '';
  }

  function openMerge(key) {
    var source = currentDevices.filter(function (d) { return d.key === key; })[0];
    var targets = currentDevices.filter(function (d) { return d.key !== key; });
    if (!source || !targets.length) {
      toast(ui('NO_MERGE_TARGET'), true);
      return;
    }
    var select = document.getElementById('mergeTarget');
    select.innerHTML = targets.map(function (d) {
      return '<option value="' + Common.esc(d.key) + '">'
        + Common.esc(d.model || d.key) + ' · ' + Common.esc(d.ip || '-')
        + ' · ' + Common.esc(d.child_id || d.device_id || '') + '</option>';
    }).join('');
    mergeSource = key;
    var modal = document.getElementById('mergeModal');
    if (modal) modal.classList.add('open');
  }

  async function confirmMerge() {
    var target = document.getElementById('mergeTarget').value;
    if (!mergeSource || !target) return;
    if (!global.confirm(ui('MERGE_CONFIRM_PROMPT'))) return;
    try {
      await Common.fetchJson('/api/devices/merge', {
        method: 'POST', headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({source_key: mergeSource, target_key: target})
      });
      closeMerge();
      toast(ui('TOAST_DEVICE_MERGED'));
      load();
    } catch (e) {
      toast(ui('TOAST_MERGE_FAILED', {detail: e.message || e}), true);
    }
  }

  global.DevicesPage = {load: load, editPort: editPort};

  document.addEventListener('DOMContentLoaded', function () {
    var refresh = document.getElementById('devicesRefreshBtn');
    var list = document.getElementById('devicesList');
    var cancel = document.getElementById('mergeCancel');
    var confirm = document.getElementById('mergeConfirm');
    if (refresh) refresh.addEventListener('click', load);
    if (cancel) cancel.addEventListener('click', closeMerge);
    if (confirm) confirm.addEventListener('click', confirmMerge);
    if (list) list.addEventListener('click', function (event) {
      var btn = event.target.closest('button[data-action]');
      if (!btn) return;
      var key = btn.getAttribute('data-key');
      if (btn.getAttribute('data-action') === 'port') {
        editPort(key, btn.getAttribute('data-port'));
      } else if (btn.getAttribute('data-action') === 'delete') {
        removeDevice(key);
      } else if (btn.getAttribute('data-action') === 'merge') {
        openMerge(key);
      }
    });
    UI.load().then(function () {
      UI.apply(document);
      load();
    });
  });
})(window);
