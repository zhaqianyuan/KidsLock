(function (global) {
  'use strict';

  function fill(tpl, values) {
    return String(tpl).replace(/\{(\d+)\}/g, function (m, i) {
      return values[i] == null ? '' : values[i];
    });
  }

  var TEXT = {
    summary: '共 {0} 题 · 显示 {1} 题',
    cols: {
      id: 'ID', subject: '学科', grade: '年级', edition: '版本', type: '题型',
      unitKnowledge: '单元 / 知识点', stem: '题目', answer: '选项/答案', actions: '操作'
    },
    appUnavailable: 'App当前不可选',
    duplicateTitle: '与其他题目内容重复',
    edit: '编辑',
    delete: '删除',
    badAnswers: ' 道答案异常',
    dupQuestions: ' 道疑似重复',
    noMatch: '没有匹配的题目',
    clearFilterHint: '（试试清空筛选）',
    answerNotInOptions: '答案「{0}」不在选项中',

    filtered: '（已筛选）',
    boolAnswerInvalid: '判断题答案只能是「正确」或「错误」',
    noOptions: '没有选项',
    answerEmpty: '答案为空'
  };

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
    var kws = String(keyword == null ? '' : keyword).trim().toLowerCase()
      .split(/[\s\u3000]+/).filter(Boolean);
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
      if (!kws.length) return true;
      var hay = [
        q.id, q.subject, q.grade, q.edition, q.unit, q.knowledge,
        q.stem, q.answer, q.explanation || '', q.type || '',
        (q.options || []).join(' ')
      ].join(' ').toLowerCase();
      return kws.every(function (k) { return hay.indexOf(k) >= 0; });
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


  function tableHtml(list, opts) {
    opts = opts || {};
    var esc = opts.esc || function (v) { return String(v == null ? '' : v); };
    var attr = opts.attr || esc;
    var typeLabel = opts.typeLabel || {};
    var selected = opts.selected || new Set();
    var isDup = opts.isDup || function () { return false; };
    var appEligible = opts.appEligible || null;
    var answerProblem = opts.answerProblem || null;

    var h = '<table><colgroup><col style="width:34px"><col style="width:96px"><col style="width:64px"><col style="width:48px"><col style="width:84px"><col style="width:74px"><col style="width:130px"><col style="width:220px"><col style="width:260px"><col style="width:84px"></colgroup><thead><tr>' +
      '<th style="width:34px"><input type="checkbox" id="selAll"></th>' +
      '<th>' + TEXT.cols.id + '</th><th>' + TEXT.cols.subject + '</th><th>' + TEXT.cols.grade + '</th><th>' + TEXT.cols.edition + '</th><th>' + TEXT.cols.type + '</th><th>' + TEXT.cols.unitKnowledge + '</th><th>' + TEXT.cols.stem + '</th><th>' + TEXT.cols.answer + '</th><th>' + TEXT.cols.actions + '</th>' +
      '</tr></thead><tbody>';

    (list || []).forEach(function (q) {
      var ok = appEligible ? !!appEligible(q) : true;
      var prob = answerProblem ? (answerProblem(q) || '') : '';
      var dup = !!isDup(q);
      var rowCls = (!ok || prob) ? 'row-bad' : '';
      var t = q.type || 'choice';
      var typeCls = t === 'bool' ? 'badge type type-bool' : 'badge type';
      var ansText = String(q.answer == null ? '' : q.answer).trim();
      var ansBad = !!prob || (t === 'bool' && ansText !== '正确');
      var optsHtml = (q.options || []).map(function (o) {
        var isAnswer = ansText !== '' && String(o).trim() === ansText;
        var optCls = 'opt' + (isAnswer ? (ansBad ? ' ans ans-bad' : ' ans') : '');
        return '<span class="' + optCls + '" title="' + attr(o) + '">' + esc(o) + '</span>';
      }).join('');
      var appWarn = !ok ? '<br><span class="warn-tag"><i class="fas fa-triangle-exclamation"></i> ' + TEXT.appUnavailable + '</span>' : '';
      var probIcon = prob ? '<span class="warn-tag" title="' + attr(prob) + '"><i class="fas fa-triangle-exclamation"></i></span>' : '';
      var dupIcon = dup ? '<span class="warn-tag" style="color:#8a6d1b" title="' + TEXT.duplicateTitle + '"><i class="fas fa-copy"></i></span>' : '';
      var ansTitle = prob || q.answer || '';

      h += '<tr data-id="' + attr(q.id) + '" class="' + rowCls + '">' +
        '<td><input type="checkbox" class="rowCk" data-id="' + attr(q.id) + '"' + (selected.has(q.id) ? ' checked' : '') + '></td>' +
        '<td><span class="code">' + esc(q.id) + '</span></td>' +
        '<td><span class="badge sub">' + esc(q.subject) + '</span></td>' +
        '<td><span class="badge grade">' + esc(q.grade) + '</span></td>' +
        '<td>' + esc(q.edition || '') + '</td>' +
        '<td><span class="' + typeCls + '">' + esc(typeLabel[t] || t) + '</span></td>' +
        '<td style="max-width:170px"><div style="font-weight:500">' + esc(q.unit || '-') + '</div>' +
        '<div style="font-size:12px;color:#5f7d91">' + esc(q.knowledge || '') + '</div></td>' +
        '<td style="max-width:300px">' + esc(q.stem) + appWarn + '</td>' +
        '<td title="' + attr(ansTitle) + '"><div class="opts">' + probIcon + dupIcon + (optsHtml || '<span style="color:#9ab0c0">—</span>') + '</div></td>' +
        '<td><div class="acts">' +
        '<button class="icon-btn editBtn" data-id="' + attr(q.id) + '" title="' + TEXT.edit + '"><i class="fas fa-pen"></i></button>' +
        '<button class="icon-btn danger delBtn" data-id="' + attr(q.id) + '" title="' + TEXT.delete + '"><i class="fas fa-trash"></i></button>' +
        '</div></td></tr>';
    });

    return h + '</tbody></table>';
  }



  function statsHtml(o) {
    o = o || {};
    var s = TEXT.summary.replace('{0}', o.total || 0).replace('{1}', o.shown || 0)
      + (o.hasFilter ? TEXT.filtered : '');
    if (o.totalBad > 0) s += '<span class="bad"><i class="fas fa-triangle-exclamation"></i> ' + o.totalBad + TEXT.badAnswers + '</span>';
    if (o.totalDup > 0) s += '<span class="bad"><i class="fas fa-copy"></i> ' + o.totalDup + TEXT.dupQuestions + '</span>';
    return s;
  }

  function emptyHtml(hasFilter) {
    return '<div class="empty"><i class="fas fa-inbox"></i> ' + TEXT.noMatch + (hasFilter ? TEXT.clearFilterHint : '') + '</div>';
  }


  function answerProblem(q) {
    var type = q.type || 'choice';
    var ans = String(q.answer == null ? '' : q.answer).trim();
    var opts = (q.options || []).map(function (o) { return String(o).trim(); });
    if (type === 'bool') {
      if (ans !== '正确' && ans !== '错误') return TEXT.boolAnswerInvalid;
      return null;
    }
    if (type === 'choice' || type === '' || type === undefined) {
      if (opts.length === 0) return TEXT.noOptions;
      if (!ans) return TEXT.answerEmpty;
      if (opts.indexOf(ans) < 0) return fill(TEXT.answerNotInOptions, [ans]);
      return null;
    }
    return null;
  }

  global.AdminCore = {
    filterQuestions: filterQuestions,
    answerProblem: answerProblem,
    nextQuestionId: nextQuestionId,
    tableHtml: tableHtml,
    statsHtml: statsHtml,
    emptyHtml: emptyHtml
  };
})(window);
