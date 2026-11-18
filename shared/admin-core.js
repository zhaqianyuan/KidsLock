(function (global) {
  'use strict';

  var Common = global.AdminCommon;

  function keyOf(q, options) {
    return (options && options.keyFn) ? options.keyFn(q) : Common.dupKey(q);
  }

  function duplicateInfo(questions, options) {
    var keyCount = {};
    (questions || []).forEach(function (q) {
      var k = keyOf(q, options);
      if (k) keyCount[k] = (keyCount[k] || 0) + 1;
    });
    var total = 0;
    Object.keys(keyCount).forEach(function (k) {
      if (keyCount[k] > 1) total += keyCount[k];
    });
    return {
      keyCount: keyCount,
      totalDup: total,
      isDup: function (q) { return (keyCount[keyOf(q, options)] || 0) > 1; }
    };
  }

  function filterQuestions(questions, filters, keyword, options) {
    options = options || {};
    filters = filters || {};
    var kw = String(keyword == null ? '' : keyword).trim().toLowerCase();
    var info = duplicateInfo(questions, options);
    var isDup = info.isDup;
    var list = (questions || []).filter(function (q) {
      if (filters.subject && q.subject !== filters.subject) return false;
      if (filters.grade !== '' && filters.grade != null &&
          String(q.grade) !== String(filters.grade)) return false;
      if (filters.type && (q.type || 'choice') !== filters.type) return false;
      if (filters.unit && q.unit !== filters.unit) return false;
      if (filters.knowledge && q.knowledge !== filters.knowledge) return false;
      if (filters.dup === 'dup' && !isDup(q)) return false;
      if (filters.dup === 'nodup' && isDup(q)) return false;
      if (!kw) return true;
      var hay = [
        q.id, q.subject, q.grade, q.edition, q.unit, q.knowledge,
        q.stem, q.answer, q.explanation || '', q.type || '',
        (q.options || []).join(' ')
      ].join(' ').toLowerCase();
      return hay.indexOf(kw) >= 0;
    });

    if (filters.dup === 'dup' && options.sortDuplicates && list.length > 1) {
      var firstIdx = {};
      (questions || []).forEach(function (q, i) {
        var k = keyOf(q, options);
        if (!(k in firstIdx)) firstIdx[k] = i;
      });
      list = list.slice().sort(function (a, b) {
        var ka = keyOf(a, options), kb = keyOf(b, options);
        var ia = firstIdx[ka] || 0, ib = firstIdx[kb] || 0;
        if (ia !== ib) return ia - ib;
        return String(ka).localeCompare(String(kb));
      });
    }

    return {
      list: list,
      keyCount: info.keyCount,
      totalDup: info.totalDup,
      isDup: isDup
    };
  }

  function nextQuestionId(subject, grade, questions, subjects) {
    var prefix = '';
    (subjects || []).some(function (s) {
      if (s && s.name === subject) { prefix = s.prefix || ''; return true; }
      return false;
    });
    if (!prefix) {
      prefix = String(subject || 'q').toLowerCase().replace(/[^a-z0-9]/g, '') || 'q';
      if (!/^[a-z]/.test(prefix)) prefix = 'subj' + prefix;
    }
    var head = prefix + '_g' + (grade || 0) + '_q';
    var max = 0;
    var re = new RegExp('^' + head.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '(\\d+)$');
    (questions || []).forEach(function (q) {
      var m = String(q.id || '').match(re);
      if (m) max = Math.max(max, parseInt(m[1], 10));
    });
    var n = max + 1;
    var id = head + n;
    while ((questions || []).some(function (q) { return q.id === id; })) {
      n += 1;
      id = head + n;
    }
    return id;
  }

  global.AdminCore = {
    filterQuestions: filterQuestions,
    duplicateInfo: duplicateInfo,
    nextQuestionId: nextQuestionId
  };
})(window);
