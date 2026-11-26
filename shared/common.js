(function (global) {
  'use strict';

  function esc(value) {
    return String(value == null ? '' : value)
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
  }

  function escapeAttr(value) {
    return String(value == null ? '' : value)
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
  }

  function formatTime(value) {
    if (!value) return '-';
    var d = new Date(Number(value));
    if (isNaN(d.getTime())) return '-';
    function p(n) { return n < 10 ? '0' + n : String(n); }
    return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate())
      + ' ' + p(d.getHours()) + ':' + p(d.getMinutes()) + ':' + p(d.getSeconds());
  }

  async function fetchJson(url, options) {
    var res = await fetch(url, Object.assign({cache: 'no-store'}, options || {}));
    var text = await res.text();
    var data;
    try { data = text ? JSON.parse(text) : {}; } catch (e) { data = {error: text}; }
    if (!res.ok) {
      var message = data.error || ('HTTP ' + res.status);
      if (res.status === 413) {
        message = data.error && String(data.error).indexOf('<') < 0
          ? data.error : '请求内容过大，请减小文件或拆分后重试';
      }
      var err = new Error(message);
      err.code = res.status === 413 ? 'PAYLOAD_TOO_LARGE' : (data.code || '');
      throw err;
    }
    return data;
  }

  global.Common = {esc: esc, escapeAttr: escapeAttr, formatTime: formatTime, fetchJson: fetchJson};
})(window);
