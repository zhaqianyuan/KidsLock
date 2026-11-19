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

  var online = {
    load: function () { return call('/api/questions', { cache: 'no-store' }); },
    saveBank: function (data) { return jsonPost('/api/save', data); },
    saveQuestion: function (q) { return jsonPost('/api/questions/save', { question: q, old_id: q._old_id || '' }); },
    deleteQuestions: function (ids) { return jsonPost('/api/questions/delete', { ids: ids }); },
    saveSubject: function (payload) { return jsonPost('/api/subjects', payload); },
    deleteSubject: function (name) { return jsonPost('/api/subjects', { action: 'delete', name: name }); },
    importFile: async function (file, type, updateExisting) {
      var buf = await AdminCommon.readFile(file, type === 'json' ? 'text' : 'buffer');
      var path = (type === 'json' ? '/api/import.json' : '/api/import.xlsx') +
        (updateExisting ? '?update=1' : '');
      return call(path, {
        method: 'POST',
        headers: { 'Content-Type': 'application/octet-stream' },
        body: buf
      });
    },
    loadMastery: function () { return call('/api/mastery', { cache: 'no-store' }); },
    resetMastery: function (payload) { return jsonPost('/api/mastery/reset', payload); },
    exportUrl: function (kind) { return kind === 'excel' ? '/api/export.xlsx' : '/api/export.json'; }
  };

  var builtin = {
    load: async function () { var r = await fetch('/api/builtin/data', {cache:'no-store'}); var j = await r.json().catch(function(){return {};}); if (!r.ok) { var e = new Error(j.error || ('HTTP ' + r.status)); e.code = j.code || ('HTTP ' + r.status); e.field = j.field || ''; throw e; } return j; },
    saveQuestion: function (q) { return jsonPost('/api/questions/save', { question: q, old_id: q._old_id || '' }); },
    deleteQuestions: function (ids) { return jsonPost('/api/questions/delete', { ids: ids }); },
    saveSubject: function (payload) { return jsonPost('/api/builtin/subject', payload); },
    deleteSubject: function (name) { return jsonPost('/api/builtin/subject', { action: 'delete', name: name }); },
    importJson: async function (file, updateExisting) {
      var txt = await AdminCommon.readFile(file, 'text');
      return call('/api/builtin/import?update=' + (updateExisting ? '1' : '0'), {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: txt
      });
    },
    restore: function () { return call('/api/builtin/restore', { method: 'POST' }); },
    reset: function () { return call('/api/builtin/reset', { method: 'POST' }); },
    exportUrl: function () { return '/api/builtin/export'; }
  };

  global.AdminApi = {
    online: online,
    builtin: builtin,
    bootstrap: function () { return call('/api/admin/bootstrap', { cache: 'no-store' }); }
  };
})(window);
