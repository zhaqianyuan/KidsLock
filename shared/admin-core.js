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
      if (filters.review === 'pending' && !q.review_pending) return false;
      if (filters.review === 'done' && !q.review_done_at) return false;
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


  function cloneTpl(id) {
    var tpl = document.getElementById(id);
    return tpl && tpl.content ? tpl.content.firstElementChild.cloneNode(true) : null;
  }

  function tableHtml(list, opts) {
    opts = opts || {};
    var typeLabel = opts.typeLabel || {};
    var selected = opts.selected || new Set();
    var isDup = opts.isDup || function () { return false; };
    var appEligible = opts.appEligible || null;
    var answerProblem = opts.answerProblem || null;

    var table = document.createElement('table');
    var colgroup = document.createElement('colgroup');
    ['34px', '96px', '64px', '48px', '84px', '74px', '130px', '220px', '260px', '84px'].forEach(function (w) {
      var col = document.createElement('col');
      col.style.width = w;
      colgroup.appendChild(col);
    });
    table.appendChild(colgroup);

    var thead = document.createElement('thead');
    var headRow = document.createElement('tr');
    var selTh = document.createElement('th');
    var selAll = document.createElement('input');
    selAll.type = 'checkbox';
    selAll.id = 'selAll';
    selTh.appendChild(selAll);
    headRow.appendChild(selTh);
    [TEXT.cols.id, TEXT.cols.subject, TEXT.cols.grade, TEXT.cols.edition, TEXT.cols.type,
      TEXT.cols.unitKnowledge, TEXT.cols.stem, TEXT.cols.answer, TEXT.cols.actions].forEach(function (label) {
      var th = document.createElement('th');
      th.textContent = label;
      headRow.appendChild(th);
    });
    thead.appendChild(headRow);
    table.appendChild(thead);

    var tbody = document.createElement('tbody');
    (list || []).forEach(function (q) {
      var row = cloneTpl('adminRowTpl');
      if (!row) return;
      var qid = q.id == null ? '' : String(q.id);
      row.setAttribute('data-id', qid);
      var ok = appEligible ? !!appEligible(q) : true;
      var prob = answerProblem ? (answerProblem(q) || '') : '';
      var dup = !!isDup(q);
      var t = q.type || 'choice';
      var ansText = String(q.answer == null ? '' : q.answer).trim();
      var ansBad = !!prob || (t === 'bool' && ansText !== '正确');
      if (!ok || prob) row.className = 'row-bad';

      var ck = row.querySelector('.rowCk');
      ck.checked = selected.has(q.id);
      ck.setAttribute('data-id', qid);
      row.querySelector('[data-field="id"]').textContent = qid;
      row.querySelector('[data-field="subject"]').textContent = q.subject || '';
      row.querySelector('[data-field="grade"]').textContent = q.grade == null ? '' : q.grade;
      row.querySelector('[data-field="edition"]').textContent = q.edition || '';
      var typeEl = row.querySelector('[data-field="type"]');
      typeEl.textContent = typeLabel[t] || t;
      if (t === 'bool') typeEl.classList.add('type-bool');
      row.querySelector('[data-field="unit"]').textContent = q.unit || '-';
      row.querySelector('[data-field="knowledge"]').textContent = q.knowledge || '';

      var stem = row.querySelector('[data-field="stem"]');
      stem.textContent = q.stem || '';
      if (!ok) {
        var warn = document.createElement('span');
        warn.className = 'warn-tag';
        warn.appendChild(document.createTextNode(' ' + TEXT.appUnavailable));
        stem.appendChild(warn);
      }
      if (q.review_pending && opts.reviewLabel) {
        var rtag = document.createElement('span');
        rtag.className = 'review-tag';
        rtag.textContent = opts.reviewLabel;
        stem.appendChild(rtag);
      }

      var optsBox = row.querySelector('[data-field="opts"]');
      var ansTitle = prob || q.answer || '';
      if (ansTitle) row.querySelector('.cell-answer').title = ansTitle;
      if (prob) {
        var probIcon = document.createElement('span');
        probIcon.className = 'warn-tag';
        probIcon.title = prob;
        var pIcon = document.createElement('i');
        pIcon.className = 'fas fa-triangle-exclamation';
        probIcon.appendChild(pIcon);
        optsBox.appendChild(probIcon);
      }
      if (dup) {
        var dupIcon = document.createElement('span');
        dupIcon.className = 'warn-tag dup';
        dupIcon.title = TEXT.duplicateTitle;
        var dIcon = document.createElement('i');
        dIcon.className = 'fas fa-copy';
        dupIcon.appendChild(dIcon);
        optsBox.appendChild(dupIcon);
      }
      (q.options || []).forEach(function (o) {
        var opt = cloneTpl('adminOptTpl');
        if (!opt) return;
        var isAnswer = ansText !== '' && String(o).trim() === ansText;
        if (isAnswer) opt.classList.add('ans');
        if (isAnswer && ansBad) opt.classList.add('ans-bad');
        opt.title = String(o);
        opt.textContent = String(o);
        optsBox.appendChild(opt);
      });
      if (!(q.options || []).length) {
        var empty = document.createElement('span');
        empty.className = 'opt-empty';
        empty.textContent = '—';
        optsBox.appendChild(empty);
      }

      var acts = row.querySelector('.acts');
      acts.querySelector('.editBtn').setAttribute('data-id', qid);
      acts.querySelector('.editBtn').title = TEXT.edit;
      acts.querySelector('.delBtn').setAttribute('data-id', qid);
      acts.querySelector('.delBtn').title = TEXT.delete;
      tbody.appendChild(row);
    });
    table.appendChild(tbody);
    return table;
  }

  function badSpan(iconClass, text) {
    var span = document.createElement('span');
    span.className = 'bad';
    var icon = document.createElement('i');
    icon.className = 'fas ' + iconClass;
    span.appendChild(icon);
    span.appendChild(document.createTextNode(' ' + text));
    return span;
  }

  function statsNode(o) {
    o = o || {};
    var frag = document.createDocumentFragment();
    frag.appendChild(document.createTextNode(
      TEXT.summary.replace('{0}', o.total || 0).replace('{1}', o.shown || 0)
      + (o.hasFilter ? TEXT.filtered : '')));
    if (o.totalBad > 0) frag.appendChild(badSpan('fa-triangle-exclamation', o.totalBad + TEXT.badAnswers));
    if (o.totalDup > 0) frag.appendChild(badSpan('fa-copy', o.totalDup + TEXT.dupQuestions));
    return frag;
  }

  function emptyNode(hasFilter) {
    var box = document.createElement('div');
    box.className = 'empty';
    var icon = document.createElement('i');
    icon.className = 'fas fa-inbox';
    box.appendChild(icon);
    box.appendChild(document.createTextNode(' ' + TEXT.noMatch + (hasFilter ? TEXT.clearFilterHint : '')));
    return box;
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
    statsNode: statsNode,
    emptyNode: emptyNode
  };
})(window);
