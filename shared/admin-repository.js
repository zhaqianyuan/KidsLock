(function (global) {
  'use strict';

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

  var repo = {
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
    },
    load: async function () {
      var j = await global.AdminApi.load();
      var d = j.data || j;
      return normalizeBank(d.questions, d.subjects, d.meta, j.path || d.path);
    },
    saveQuestion: async function (q) {
      await global.AdminApi.saveQuestion(q);
      return null;
    },
    deleteQuestions: async function (ids) {
      await global.AdminApi.deleteQuestions(ids);
      return null;
    },
    saveSubject: function (payload) { return global.AdminApi.saveSubject(payload); },
    deleteSubject: function (name) { return global.AdminApi.deleteSubject(name); },
    importFile: function (file, type, update) { return global.AdminApi.importFile(file, type, update); },
    exportUrl: function (kind) { return global.AdminApi.exportUrl(kind); },
    restore: function () { return global.AdminApi.restore(); },
    reset: function () { return global.AdminApi.reset(); }
  };

  global.AdminRepository = repo;
  global.AdminRepository.online = repo;
  global.AdminRepository.builtin = repo;
  global.AdminRepository.get = function () { return repo; };
})(window);
