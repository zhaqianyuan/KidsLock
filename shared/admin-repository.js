(function (global) {
  'use strict';

  function clone(v) { return JSON.parse(JSON.stringify(v)); }

  function normalizeBank(questions, subjects, meta, path) {
    return {
      questions: questions || [],
      subjects: subjects || [],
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
    saveQuestion: async function (q, bank) {
      var b = clone(bank);
      b.questions = b.questions || [];
      var oldId = q._old_id || q.id;
      var copy = clone(q);
      delete copy._old_id;
      var i = b.questions.findIndex(function (x) { return x.id === oldId; });
      if (i >= 0) b.questions[i] = copy;
      else b.questions.push(copy);
      await global.AdminApi.online.saveBank(b);
      return b;
    },
    deleteQuestions: async function (ids, bank) {
      var set = new Set(ids);
      var b = clone(bank);
      b.questions = (b.questions || []).filter(function (q) { return !set.has(q.id); });
      await global.AdminApi.online.saveBank(b);
      return b;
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
    get: function (mode) { return mode === 'builtin' ? builtin : online; }
  };
})(window);
