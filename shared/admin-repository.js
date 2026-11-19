(function (global) {
  'use strict';

  function clone(v) { return JSON.parse(JSON.stringify(v)); }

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

  var online = {
    mode: 'online',
    features: { excel: true, mastery: true, restore: false, timeSave: false },
    load: async function () {
      var j = await global.AdminApi.online.load();
      var d = j.data || {};
      return normalizeBank(d.questions, d.subjects, d.meta, j.path);
    },
    saveQuestion: async function (q) {
      await global.AdminApi.online.saveQuestion(q);
      return null;
    },
    deleteQuestions: async function (ids) {
      await global.AdminApi.online.deleteQuestions(ids);
      return null;
    },
    saveSubject: function (payload) { return global.AdminApi.online.saveSubject(payload); },
    deleteSubject: function (name) { return global.AdminApi.online.deleteSubject(name); },
    importFile: function (file, type, update) { return global.AdminApi.online.importFile(file, type, update); },
    exportUrl: function (kind) { return global.AdminApi.online.exportUrl(kind); }
  };

  var builtin = {
    mode: 'builtin',
    features: { excel: false, mastery: false, restore: true, timeSave: true },
    load: async function () {
      var j = await global.AdminApi.builtin.load();
      return normalizeBank(j.questions, j.subjects, {}, '');
    },
    saveQuestion: async function (q) {
      await global.AdminApi.builtin.saveQuestion(q);
      return null;
    },
    deleteQuestions: async function (ids) {
      await global.AdminApi.builtin.deleteQuestions(ids);
      return null;
    },
    saveSubject: function (payload) { return global.AdminApi.builtin.saveSubject(payload); },
    deleteSubject: function (name) { return global.AdminApi.builtin.deleteSubject(name); },
    importFile: function (file, type, update) { return global.AdminApi.builtin.importJson(file, update); },
    exportUrl: function () { return global.AdminApi.builtin.exportUrl(); }
  };

  global.AdminRepository = {
    online: online,
    builtin: builtin,
    get: function (mode) { return mode === 'builtin' ? builtin : online; },
    bootstrap: async function () {
      var j = await global.AdminApi.bootstrap();
      var bank = j.bank || {};
      return {
        mode: j.mode || 'online',
        title: j.title || '',
        path: j.path || '',
        bank: normalizeBank(bank.questions, bank.subjects, bank.meta, j.path),
        meta: j.meta || {},
        features: j.features || {}
      };
    }
  };
})(window);
