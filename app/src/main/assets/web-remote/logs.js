/* 日志页脚本（D-35）：flash 文案 + 设备操作卡数据渲染。 */
(function () {
  'use strict';
  var TEXT = {
    answerTitle: '答题日志',
    appTitle: '应用日志',
    start: '开始', end: '结束', type: '类型', total: '取题',
    subjects: '科目', correct: '对', wrong: '错', duration: '时长', result: '结果',
    opened: '打开', closed: '关闭', app: '应用', title: '标题',
    empty: '暂无日志',
    titleHint: '标题分段时长可能小于会话时长；加载中/无标题的时间不计入分段。',
    inProgress: '进行中', blocked: '受限', blockedPending: '命中未弹出',
    blockedSum: '含受限', blockedPendingSum: '含命中未弹出',
    allApps: '全部应用', allTypes: '全部类型',
    types: {active: '主动答题', interval: '间隔答题', timeout: '超时答题', challenge: '挑战答题'},
    results: {complete: '完成', exit: '退出', success: '成功', fail: '失败', abort: '中止', parent: '家长解锁', incomplete: '未完成'},
    range: '当前 {0}-{1} 条', rangeEmpty: '当前 0 条',
    entries: '{0} 条', pageInfo: '当前第 {0} 页 · 共 {1} 页',
    prev: '上一页', next: '下一页',
    retention: '当前保留：{0} 天',
    titleCount: '{0} 个标题', titleSegment: '{0}–{1}　{2}　{3}',
    unitSeconds: '秒', unitMinutes: '分钟', unitHours: '小时',
    flash: {
      LOGS_SAVED: '日志设置已保存',
      LOGS_CLEARED: '已清理 1 天以前的日志'
    },
    lastRebootNone: '上次重启：无',
    lastReboot: '上次重启：{0}{1}',
    rebootError: '失败原因：{0}',
    resultRequested: ' · 请求已发送',
    resultFailed: ' · 重启失败'
  };
  window.FLASH_TEXT = TEXT.flash;

  function fill(tpl, values) {
    return tpl.replace(/\{(\d+)\}/g, function (m, i) {
      return values[i] == null ? '' : values[i];
    });
  }

  function clock(ms) {
    if (!ms) return '-';
    var d = new Date(ms);
    function pad(n) { return n < 10 ? '0' + n : '' + n; }
    return pad(d.getMonth() + 1) + '-' + pad(d.getDate()) + ' '
      + pad(d.getHours()) + ':' + pad(d.getMinutes());
  }


  function durationText(seconds) {
    var safe = Math.max(0, seconds || 0);
    if (safe < 60) return safe + TEXT.unitSeconds;
    var minutes = Math.floor(safe / 60);
    var hours = Math.floor(minutes / 60);
    var mins = minutes % 60;
    return hours > 0 ? (hours + TEXT.unitHours + mins + TEXT.unitMinutes) : (mins + TEXT.unitMinutes);
  }

  function timeShort(ms) {
    if (!ms) return '';
    var d = new Date(ms);
    function p(n) { return n < 10 ? '0' + n : '' + n; }
    return p(d.getMonth() + 1) + '-' + p(d.getDate()) + ' '
      + p(d.getHours()) + ':' + p(d.getMinutes()) + ':' + p(d.getSeconds());
  }

  function subjectsText(raw) {
    try {
      var obj = JSON.parse(raw || '{}');
      var out = [];
      for (var k in obj) {
        if (Object.prototype.hasOwnProperty.call(obj, k)) out.push(k + ' ' + obj[k]);
      }
      return out.join(' ');
    } catch (e) { return raw || ''; }
  }

  function tag(blocked) {
    if (!blocked) return null;
    var span = document.createElement('span');
    span.className = blocked === 2 ? 'tag-blocked tag-blocked-pending' : 'tag-blocked';
    span.textContent = blocked === 2 ? TEXT.blockedPending : TEXT.blocked;
    return span;
  }

  function cell(tr, text) {
    var td = document.createElement('td');
    td.textContent = text;
    tr.appendChild(td);
    return td;
  }

  function renderFilter(data) {
    var box = document.getElementById('logFilter');
    if (!box) return;
    var select = document.createElement('select');
    select.style.cssText = 'width:auto;flex:1 1 220px;min-width:0';
    var all = document.createElement('option');
    all.value = '';
    all.textContent = data.kind === 'app' ? TEXT.allApps : TEXT.allTypes;
    select.appendChild(all);
    var filters = data.filters || [];
    for (var i = 0; i < filters.length; i++) {
      var option = document.createElement('option');
      option.value = filters[i].value;
      option.textContent = filters[i].value && filters[i].label
        ? filters[i].label : (TEXT.types[filters[i].value] || filters[i].value);
      select.appendChild(option);
    }
    select.name = data.kind === 'app' ? 'pkg' : 'type';
    select.value = data.kind === 'app' ? (data.pkg || '') : (data.type || '');
    box.appendChild(select);
  }

  function renderTable(data) {
    var box = document.getElementById('logsTable');
    if (!box) return;
    box.innerHTML = '';
    var card = document.createElement('div');
    card.className = 'card';
    var title = document.createElement('b');
    title.textContent = data.kind === 'app' ? TEXT.appTitle : TEXT.answerTitle;
    card.appendChild(title);
    if (data.kind === 'app') {
      var hint = document.createElement('div');
      hint.className = 'hint';
      hint.textContent = '\u5e94\u7528\u65e5\u5fd7\u9700\u8981\u65e0\u969c\u788d\u670d\u52a1\uff1b\u672a\u9009\u4e2d\u4efb\u4f55\u5e94\u7528\u65f6\u4e0d\u4f1a\u4ea7\u751f\u8bb0\u5f55\u3002';
      card.appendChild(hint);
    }
    var wrap = document.createElement('div');
    wrap.style.overflow = 'auto';
    var table = document.createElement('table');
    table.style.cssText = 'width:100%;border-collapse:collapse;font-size:13px;table-layout:fixed';
    var colgroup = document.createElement('colgroup');
    var widths = data.kind === 'app' ? [15, 15, 18, 0, 8] : [14, 14, 9, 7, 25, 6, 6, 8, 11];
    for (var w = 0; w < widths.length; w++) {
      var col = document.createElement('col');
      if (widths[w]) col.style.width = widths[w] + '%';
      colgroup.appendChild(col);
    }
    table.appendChild(colgroup);
    var head = document.createElement('tr');
    var cols = data.kind === 'app'
      ? [TEXT.opened, TEXT.closed, TEXT.app, TEXT.title, TEXT.duration]
      : [TEXT.start, TEXT.end, TEXT.type, TEXT.total, TEXT.subjects,
         TEXT.correct, TEXT.wrong, TEXT.duration, TEXT.result];
    for (var c = 0; c < cols.length; c++) {
      var th = document.createElement('th');
      th.textContent = cols[c];
      head.appendChild(th);
    }
    table.appendChild(head);
    var rows = data.rows || [];
    for (var r = 0; r < rows.length; r++) {
      var tr = document.createElement('tr');
      var row = rows[r];
      if (data.kind === 'app') {
        cell(tr, timeShort(row.openedAt));
        cell(tr, row.closedAt ? timeShort(row.closedAt) : TEXT.inProgress);
        var appTd = cell(tr, row.label);
        var appTag = tag(row.blocked);
        if (appTag) appTd.appendChild(appTag);
        var titleTd = document.createElement('td');
        var titles = row.titles || [];
        if (titles.length > 1) {
          var details = document.createElement('details');
          var summary = document.createElement('summary');
          summary.textContent = fill(TEXT.titleCount, [titles.length]);
          var blockedCount = 0;
          var pendingCount = 0;
          for (var c = 0; c < titles.length; c++) {
            if (titles[c].blocked === 1) blockedCount++;
            else if (titles[c].blocked === 2) pendingCount++;
          }
          if (blockedCount > 0) {
            var sumTag = document.createElement('span');
            sumTag.className = 'tag-blocked';
            sumTag.textContent = TEXT.blockedSum;
            summary.appendChild(sumTag);
          } else if (pendingCount > 0) {
            var sumPending = document.createElement('span');
            sumPending.className = 'tag-blocked tag-blocked-pending';
            sumPending.textContent = TEXT.blockedPendingSum;
            summary.appendChild(sumPending);
          }
          details.appendChild(summary);
          for (var t = 0; t < titles.length; t++) {
            var seg = titles[t];
            var line = document.createElement('div');
            line.textContent = fill(TEXT.titleSegment,
              [seg.startedAt ? timeShort(seg.startedAt).slice(6) : '',
               seg.endedAt ? timeShort(seg.endedAt).slice(6) : TEXT.inProgress,
               seg.title || '', durationText(seg.durationSeconds)]);
            var segTag = tag(seg.blocked);
            if (segTag) line.appendChild(segTag);
            details.appendChild(line);
          }
          titleTd.appendChild(details);
        } else if (titles.length === 1) {
          titleTd.textContent = titles[0].title || row.title || '';
          var oneTag = tag(titles[0].blocked);
          if (oneTag) titleTd.appendChild(oneTag);
        } else {
          titleTd.textContent = row.title || '';
        }
        tr.appendChild(titleTd);
        cell(tr, durationText(row.durationSeconds));
      } else {
        cell(tr, timeShort(row.startedAt));
        cell(tr, timeShort(row.endedAt));
        cell(tr, TEXT.types[row.type] || row.type || '');
        cell(tr, row.total);
        cell(tr, subjectsText(row.subjects));
        cell(tr, row.correct);
        cell(tr, row.wrong);
        cell(tr, durationText(row.durationSeconds));
        cell(tr, TEXT.results[row.result] || row.result || '');
      }
      table.appendChild(tr);
    }
    if (!rows.length) {
      var empty = document.createElement('tr');
      var td = document.createElement('td');
      td.colSpan = cols.length;
      td.textContent = TEXT.empty;
      empty.appendChild(td);
      table.appendChild(empty);
    }
    wrap.appendChild(table);
    card.appendChild(wrap);
    if (data.kind === 'app') {
      var hint2 = document.createElement('div');
      hint2.className = 'hint';
      hint2.textContent = TEXT.titleHint;
      card.appendChild(hint2);
    }
    card.appendChild(renderPager(data));
    box.appendChild(card);
  }

  function renderPager(data) {
    var total = data.total || 0;
    var limit = data.limit || 20;
    var page = data.page || 0;
    var totalPages = Math.max(1, Math.ceil(total / limit));
    var startNo = total <= 0 ? 0 : Math.min(total, page * limit + 1);
    var endNo = total <= 0 ? 0 : Math.min(total, (page + 1) * limit);
    var box = document.createElement('div');
    box.style.cssText = 'display:flex;gap:10px;margin-top:10px;align-items:center;flex-wrap:nowrap;overflow-x:auto';
    var info = document.createElement('span');
    info.className = 'hint';
    info.textContent = fill(TEXT.entries, [total]) + ' \u00b7 '
      + fill(total <= 0 ? TEXT.rangeEmpty : TEXT.range, [startNo, endNo]) + ' \u00b7 '
      + fill(TEXT.pageInfo, [page + 1, totalPages]);
    box.appendChild(info);
    var size = document.createElement('select');
    size.style.cssText = 'width:auto;padding:6px';
    var sizes = [20, 30, 50, 100];
    for (var i = 0; i < sizes.length; i++) {
      var option = document.createElement('option');
      option.value = sizes[i];
      option.textContent = fill(TEXT.entries, [sizes[i]]);
      option.selected = sizes[i] === limit;
      size.appendChild(option);
    }
    size.onchange = function () { location.href = logsHref(data, page, size.value); };
    box.appendChild(size);
    if (page > 0) box.appendChild(pagerLink(TEXT.prev, logsHref(data, page - 1, limit)));
    if ((page + 1) * limit < total) box.appendChild(pagerLink(TEXT.next, logsHref(data, page + 1, limit)));
    return box;
  }

  function pagerLink(text, href) {
    var a = document.createElement('a');
    a.className = 'btn-refresh';
    a.style.cssText = 'text-decoration:none;padding:8px 18px';
    a.href = href;
    a.textContent = text;
    return a;
  }

  function logsHref(data, page, size) {
    return '/logs?kind=' + encodeURIComponent(data.kind)
      + '&from=' + encodeURIComponent(data.from || '')
      + '&to=' + encodeURIComponent(data.to || '')
      + '&type=' + encodeURIComponent(data.type || '')
      + '&pkg=' + encodeURIComponent(data.pkg || '')
      + '&size=' + encodeURIComponent(size)
      + '&page=' + page + '&scroll=1';
  }

  function renderLogApps(data) {
    var box = document.getElementById('logApps');
    if (!box) return;
    box.innerHTML = '';
    var apps = data.logApps || [];
    for (var i = 0; i < apps.length; i++) {
      var app = apps[i];
      var label = document.createElement('label');
      label.setAttribute('data-name', (app.label + ' ' + app.pkg).toLowerCase());
      label.style.cssText = 'display:block;padding:4px 0';
      var cb = document.createElement('input');
      cb.type = 'checkbox';
      cb.name = 'logapp_' + app.pkg;
      cb.value = '1';
      cb.checked = !!app.selected;
      label.appendChild(cb);
      label.appendChild(document.createTextNode(' '));
      var img = document.createElement('img');
      img.src = '/app-icon?pkg=' + encodeURIComponent(app.pkg) + '&v=' + (app.version || 0);
      img.loading = 'lazy';
      img.style.cssText = 'width:24px;height:24px;vertical-align:middle;border-radius:4px;margin-right:6px';
      label.appendChild(img);
      label.appendChild(document.createTextNode(' ' + app.label + ' '));
      var hint = document.createElement('span');
      hint.className = 'hint';
      hint.textContent = app.pkg;
      label.appendChild(hint);
      box.appendChild(label);
    }
  }

  function renderForms(data) {
    var kind = document.getElementById('logKind');
    if (kind) kind.value = data.kind;
    var from = document.getElementById('logFrom');
    if (from) from.value = data.from || '';
    var to = document.getElementById('logTo');
    if (to) to.value = data.to || '';
    var enabled = document.getElementById('logEnabled');
    if (enabled) enabled.checked = !!data.logEnabled;
    var days = document.getElementById('retentionDays');
    if (days) days.value = data.retentionDays || 30;
    var retention = document.getElementById('retentionCurrent');
    if (retention) retention.textContent = fill(TEXT.retention, [data.retentionDays || 0]);
    var disabled = document.getElementById('logsDisabled');
    if (disabled) disabled.hidden = !!data.logEnabled;
    renderFilter(data);
    renderTable(data);
    renderLogApps(data);
  }

  function render() {
    var node = document.getElementById('logsData');
    if (!node) return;
    var data;
    try { data = JSON.parse(node.textContent || '{}'); } catch (e) { return; }
    var warn = document.getElementById('defaultPinWarning');
    if (warn) warn.hidden = !data.defaultPin;
    renderForms(data);
    var line = document.getElementById('lastRebootLine');
    var err = document.getElementById('lastRebootError');
    if (!line) return;
    var reboot = data.lastReboot;
    if (!reboot) {
      line.textContent = TEXT.lastRebootNone;
      if (err) err.hidden = true;
      return;
    }
    var suffix = reboot.source ? ' \u00b7 ' + reboot.source : '';
    if (reboot.result === 'requested') suffix += TEXT.resultRequested;
    else if (reboot.result === 'failed') suffix += TEXT.resultFailed;
    line.textContent = fill(TEXT.lastReboot, [clock(reboot.at), suffix]);
    if (reboot.error && err) {
      err.textContent = fill(TEXT.rebootError, [reboot.error]);
      err.hidden = false;
    }
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', render);
  } else {
    render();
  }
})();
