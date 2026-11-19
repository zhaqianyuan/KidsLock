(function (global) {
  'use strict';

  async function call(url, options) {
    var r = await fetch(url, options || {});
    var j = await r.json().catch(function () { return {}; });
    if (!r.ok || !j.ok) {
      var e = new Error(j.error || ('HTTP ' + r.status));
      e.code = j.code || (r.ok ? 'API_ERROR' : 'HTTP_' + r.status);
      e.field = j.field || '';
      throw e;
    }
    return j;
  }

  function jsonPost(url, body) {
    return call(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body)
    });
  }

  var api = {
    bootstrap: function () { return call('/api/admin/bootstrap', { cache: 'no-store' }); },
    load: function () { return call('/api/questions', { cache: 'no-store' }); },
    saveQuestion: function (q) {
      return jsonPost('/api/questions/save', { question: q, old_id: q._old_id || '' });
    },
    deleteQuestions: function (ids) {
      return jsonPost('/api/questions/delete', { ids: ids });
    },
    saveSubject: function (payload) { return jsonPost('/api/subjects', payload); },
    deleteSubject: function (name) { return jsonPost('/api/subjects', { action: 'delete', name: name }); },
    importFile: async function (file, type, updateExisting) {
      var data = await global.AdminCommon.readFile(file, type === 'json' ? 'text' : 'buffer');
      return call('/api/import?type=' + encodeURIComponent(type) + (updateExisting ? '&update=1' : ''), {
        method: 'POST',
        headers: { 'Content-Type': 'application/octet-stream' },
        body: data
      });
    },
    exportUrl: function (kind) { return '/api/export.' + (kind === 'excel' ? 'xlsx' : 'json'); },
    restore: function () { return call('/api/restore', { method: 'POST' }); },
    reset: function () { return call('/api/reset', { method: 'POST' }); }
  };

  global.AdminApi = api;
  global.AdminApi.online = api;
  global.AdminApi.builtin = api;
})(window);
