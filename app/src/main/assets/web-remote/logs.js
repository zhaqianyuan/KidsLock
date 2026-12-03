/* 日志页脚本（D-35）：flash 文案 + 设备操作卡数据渲染。 */
(function () {
  'use strict';
  var TEXT = {
    flash: {
      LOGS_SAVED: '日志设置已保存',
      LOGS_CLEARED: '已清理 1 天以前的日志'
    },
    lastRebootNone: '上次重启：无',
    lastReboot: '上次重启：{0}{1}',
    rebootError: '失败原因：{0}',
    resultRequested: ' · 请求已发送',
    resultFailed: ' · 重启失败'
  };
  window.FLASH_TEXT = TEXT.flash;

  function fill(tpl, values) {
    return tpl.replace(/\{(\d+)\}/g, function (m, i) {
      return values[i] == null ? '' : values[i];
    });
  }

  function clock(ms) {
    if (!ms) return '-';
    var d = new Date(ms);
    function pad(n) { return n < 10 ? '0' + n : '' + n; }
    return pad(d.getMonth() + 1) + '-' + pad(d.getDate()) + ' '
      + pad(d.getHours()) + ':' + pad(d.getMinutes());
  }

  function render() {
    var node = document.getElementById('logsData');
    if (!node) return;
    var data;
    try { data = JSON.parse(node.textContent || '{}'); } catch (e) { return; }
    var warn = document.getElementById('defaultPinWarning');
    if (warn) warn.hidden = !data.defaultPin;
    var line = document.getElementById('lastRebootLine');
    var err = document.getElementById('lastRebootError');
    if (!line) return;
    var reboot = data.lastReboot;
    if (!reboot) {
      line.textContent = TEXT.lastRebootNone;
      if (err) err.hidden = true;
      return;
    }
    var suffix = reboot.source ? ' \u00b7 ' + reboot.source : '';
    if (reboot.result === 'requested') suffix += TEXT.resultRequested;
    else if (reboot.result === 'failed') suffix += TEXT.resultFailed;
    line.textContent = fill(TEXT.lastReboot, [clock(reboot.at), suffix]);
    if (reboot.error && err) {
      err.textContent = fill(TEXT.rebootError, [reboot.error]);
      err.hidden = false;
    }
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', render);
  } else {
    render();
  }
})();
