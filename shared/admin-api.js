(function (global) {
  var TEXT = {payloadTooLarge: '请求内容过大，请减小文件或拆分后重试'};

  'use strict';

  async function call(url, options) {
    var opts = options || {};
    var token = global.Common && global.Common.csrfToken ? global.Common.csrfToken() : '';
    if (token && opts.method && String(opts.method).toUpperCase() !== 'GET') {
      opts.headers = Object.assign({'X-CSRF-Token': token}, opts.headers || {});
    }
    var r = await fetch(url, opts);
    var j = await r.json().catch(function () { return {}; });
    if (!r.ok || !j.ok) {
      var message = j.error || ('HTTP ' + r.status);
      if (r.status === 413) {
        message = j.error && String(j.error).indexOf('<') < 0
          ? j.error : TEXT.payloadTooLarge;
      }
      var e = new Error(message);
      e.code = r.status === 413 ? 'PAYLOAD_TOO_LARGE' : (j.code || (r.ok ? 'API_ERROR' : 'HTTP_' + r.status));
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

  function ensureSubjects(questions, subjects) {
    var qs = questions || [];
    var list = (subjects || []).map(function (s) {
      return { name: s.name, prefix: s.prefix || '' };
    });
    var known = new Map();
    var prefixes = new Map();
    list.forEach(function (s) {
      if (s.name) known.set(s.name, s);
    });
    qs.forEach(function (q) {
      if (!q.subject) return;
      if (!prefixes.has(q.subject)) {
        var id = String(q.id || '');
        var cut = id.indexOf('_g');
        prefixes.set(q.subject, cut > 0 ? id.substring(0, cut) : '');
      }
      if (!known.has(q.subject)) {
        var item = { name: q.subject, prefix: prefixes.get(q.subject) || '' };
        list.push(item);
        known.set(q.subject, item);
      }
    });
    list.forEach(function (s, i) {
      if (!s.prefix) s.prefix = prefixes.get(s.name) || ('subj' + (i + 1));
    });
    return list;
  }

  function normalizeBank(questions, subjects, meta, path) {
    var qs = questions || [];
    return {
      questions: qs,
      subjects: ensureSubjects(qs, subjects),
      meta: meta || {},
      path: path || ''
    };
  }

  var api = {
    bootstrap: async function () {
      var j = await call('/api/admin/bootstrap', { cache: 'no-store' });
      var bank = j.bank || {};
      return {
        mode: j.mode || 'online',
        title: j.title || '',
        version: j.version || '',
        headerIcon: j.headerIcon,
        headerIconColor: j.headerIconColor,
        subtitle: j.subtitle,
        subtitleIcon: j.subtitleIcon,
        footerNote: j.footerNote,
        path: j.path || '',
        bank: normalizeBank(bank.questions, bank.subjects, bank.meta, j.path),
        meta: j.meta || {},
        features: j.features || {}
      };
    },
    loadBank: async function () {
      var j = await call('/api/questions', { cache: 'no-store' });
      var d = j.data || j;
      return normalizeBank(d.questions, d.subjects, d.meta, j.path || d.path);
    },
    saveQuestion: function (q) {
      return jsonPost('/api/questions/save', { question: q, old_id: q._old_id || '' });
    },
    deleteQuestions: function (ids) {
      return jsonPost('/api/questions/delete', { ids: ids });
    },
    reviewDone: function (id) {
      return jsonPost('/api/questions/review-done', { id: id });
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
})(window);
