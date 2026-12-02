/* 日程设置浮窗（ES5，兼容旧 WebView）。
 *
 * 浏览器：settings.html 先执行 window.__SCHEDULE__ = {...}，再加载本文件；
 * 本文件负责把浮窗内的动态时间段渲染成 DOM，并处理增删/复制/保存。
 *
 * Node：require 本文件只拿到纯函数（validate / copyDays / sortByStart 等），
 * 用于 tests/js/schedule_smoke.js 的无浏览器测试。
 */
(function (root) {
  'use strict';

  var DAYS = [['mon', '周一'], ['tue', '周二'], ['wed', '周三'], ['thu', '周四'],
              ['fri', '周五'], ['sat', '周六'], ['sun', '周日']];
  var DAY_NAMES = {mon: '周一', tue: '周二', wed: '周三', thu: '周四',
                   fri: '周五', sat: '周六', sun: '周日'};

  function pad(n) { return (n < 10 ? '0' : '') + n; }
  function splitTime(v) {
    var parts = String(v || '00:00').split(':');
    var h = parseInt(parts[0], 10), m = parseInt(parts[1], 10);
    if (isNaN(h) || h < 0 || h > 23) h = 0;
    if (isNaN(m) || m < 0 || m > 59) m = 0;
    return {h: h, m: m};
  }
  function toMin(v) { var t = splitTime(v); return t.h * 60 + t.m; }
  function hourOptions(selected) {
    var out = '';
    for (var h = 0; h < 24; h++) {
      out += '<option value="' + pad(h) + '"' + (h === selected ? ' selected' : '') + '>' + pad(h) + '</option>';
    }
    return out;
  }
  function minuteOptions(selected) {
    var out = '';
    for (var m = 0; m < 60; m++) {
      out += '<option value="' + pad(m) + '"' + (m === selected ? ' selected' : '') + '>' + pad(m) + '</option>';
    }
    return out;
  }
  function rowHtml(t) {
    var start = splitTime(t.start), end = splitTime(t.end);
    return '<div class="sched-row">' +
      '<div class="sched-time"><span class=sched-label>开始</span>' +
      '<select class=schedStartHour>' + hourOptions(start.h) + '</select><span>:</span>' +
      '<select class=schedStartMin>' + minuteOptions(start.m) + '</select></div>' +
      '<div class="sched-time"><span class=sched-label>结束</span>' +
      '<select class=schedEndHour>' + hourOptions(end.h) + '</select><span>:</span>' +
      '<select class=schedEndMin>' + minuteOptions(end.m) + '</select></div>' +
      '<div class="sched-mode-wrap"><span class=sched-label>模式</span>' +
      '<select class=schedMode><option value=CHILD>孩子</option><option value=PARENT>家长</option></select></div>' +
      '<button type=button class="btn-refresh sched-delete" onclick="this.parentNode.parentNode.removeChild(this.parentNode)">删除</button>' +
      '</div>';
  }

  function cloneRow(t) { return {start: t.start, end: t.end, mode: t.mode}; }

  /** 按开始时间排序并返回新数组（不修改入参）。 */
  function sortByStart(list) {
    var copy = [];
    for (var i = 0; i < (list || []).length; i++) copy.push(cloneRow(list[i]));
    copy.sort(function (a, b) { return toMin(a.start) - toMin(b.start); });
    return copy;
  }

  /** 校验日程：返回第一条错误文案，全部合法返回 ''。入参不会被修改。 */
  function validate(data) {
    data = data || {};
    var days = data.days || {};
    for (var k = 0; k < DAYS.length; k++) {
      var key = DAYS[k][0], name = DAY_NAMES[key];
      var list = sortByStart(days[key] || []);
      for (var i = 0; i < list.length; i++) {
        if (toMin(list[i].start) >= toMin(list[i].end)) {
          return name + '：开始时间必须早于结束时间（' + list[i].start + ' → ' + list[i].end + '）';
        }
        if (i > 0 && toMin(list[i].start) < toMin(list[i - 1].end)) {
          return name + '：' + list[i - 1].start + '-' + list[i - 1].end + ' 与 '
            + list[i].start + '-' + list[i].end + ' 重叠';
        }
      }
    }
    return '';
  }

  /** 把 sourceKey 的时段复制到 targetKeys；返回新 days，不修改入参。 */
  function copyDays(days, sourceKey, targetKeys) {
    days = days || {};
    var out = {};
    for (var key in days) {
      if (!Object.prototype.hasOwnProperty.call(days, key)) continue;
      out[key] = sortByStart(days[key]);
    }
    var src = out[sourceKey] || [];
    for (var t = 0; t < targetKeys.length; t++) {
      out[targetKeys[t]] = [];
      for (var j = 0; j < src.length; j++) out[targetKeys[t]].push(cloneRow(src[j]));
    }
    return out;
  }

  var Schedule = {
    DAYS: DAYS,
    DAY_NAMES: DAY_NAMES,
    pad: pad,
    splitTime: splitTime,
    toMin: toMin,
    hourOptions: hourOptions,
    minuteOptions: minuteOptions,
    rowHtml: rowHtml,
    sortByStart: sortByStart,
    validate: validate,
    copyDays: copyDays
  };
  if (root && root.document) root.KidsSchedule = Schedule;
  if (typeof module !== 'undefined' && module.exports) module.exports = Schedule;

  if (!root || !root.document) return;

  var doc = root.document;
  // saved 是服务端下发的已保存日程，永不修改；draft 是本次打开浮窗的编辑副本。
  var saved = {default: 'PARENT', days: {}};
  var draft = null;

  function clone(o) { return JSON.parse(JSON.stringify(o)); }
  function normalize(data) {
    var out = {default: data.default === 'CHILD' ? 'CHILD' : 'PARENT', days: {}};
    for (var k = 0; k < DAYS.length; k++) {
      var key = DAYS[k][0];
      out.days[key] = sortByStart((data.days && data.days[key]) || []);
    }
    return out;
  }
  try {
    saved = normalize(JSON.parse(root.__SCHEDULE__ || '{}') || {});
  } catch (e) {
    saved = normalize({});
  }

  function setSchedError(msg) {
    var box = doc.getElementById('schedError');
    box.textContent = msg || '';
    box.style.display = msg ? 'block' : 'none';
  }

  function render() {
    var box = doc.getElementById('schedDays');
    box.innerHTML = '';
    DAYS.forEach(function (d) {
      var arr = (draft.days && draft.days[d[0]]) || [];
      var wrap = doc.createElement('div');
      wrap.className = 'card';
      wrap.style.margin = '8px 0';
      wrap.innerHTML = '<b>' + d[1] + '</b><div class=schedRows></div>';
      var rows = wrap.querySelector('.schedRows');
      arr.forEach(function (t) {
        var div = doc.createElement('div');
        div.innerHTML = rowHtml(t);
        var row = div.firstChild;
        row.querySelector('.schedMode').value = (t.mode === 'PARENT' ? 'PARENT' : 'CHILD');
        rows.appendChild(row);
      });
      var add = doc.createElement('button');
      add.type = 'button'; add.className = 'btn-refresh';
      add.textContent = '+ 添加时段';
      add.onclick = function () {
        var div = doc.createElement('div');
        div.innerHTML = rowHtml({start: '16:00', end: '18:00', mode: 'CHILD'});
        rows.appendChild(div.firstChild);
      };
      wrap.appendChild(add);
      box.appendChild(wrap);
    });
    doc.getElementById('schedDefault').value = draft.default === 'CHILD' ? 'CHILD' : 'PARENT';
  }

  function rowTime(row, which) {
    var h = row.querySelector('.sched' + which + 'Hour').value;
    var m = row.querySelector('.sched' + which + 'Min').value;
    return h + ':' + m;
  }

  function collect() {
    var out = {default: doc.getElementById('schedDefault').value, days: {}};
    var wraps = doc.querySelectorAll('#schedDays > .card');
    for (var wi = 0; wi < wraps.length; wi++) {
      var wrap = wraps[wi];
      var key = DAYS[wi][0], list = [];
      var rows = wrap.querySelectorAll('.sched-row');
      for (var ri = 0; ri < rows.length; ri++) {
        var row = rows[ri];
        list.push({start: rowTime(row, 'Start'), end: rowTime(row, 'End'),
                   mode: row.querySelector('.schedMode').value});
      }
      out.days[key] = sortByStart(list);
    }
    return out;
  }

  function copyWeekdays() {
    var data = collect();
    if (!(data.days.mon || []).length) { setSchedError('周一没有时段可复制'); return; }
    if (!root.confirm('用周一的时段覆盖周二到周五？')) return;
    data.days = copyDays(data.days, 'mon', ['tue', 'wed', 'thu', 'fri']);
    draft = data;
    render();
    setSchedError('');
  }

  function copyWeekend() {
    var data = collect();
    if (!(data.days.sat || []).length) { setSchedError('周六没有时段可复制'); return; }
    if (!root.confirm('用周六的时段覆盖周日？')) return;
    data.days = copyDays(data.days, 'sat', ['sun']);
    draft = data;
    render();
    setSchedError('');
  }

  root.openScheduleModal = function () {
    // 每次打开都从已保存的日程重建，取消后不会残留上一次的复制/增删结果。
    draft = clone(saved);
    render();
    setSchedError('');
    doc.getElementById('scheduleModal').classList.add('open');
  };
  root.closeScheduleModal = function () {
    doc.getElementById('scheduleModal').classList.remove('open');
    draft = null;
  };

  doc.getElementById('copyWeekdaysBtn').addEventListener('click', copyWeekdays);
  doc.getElementById('copyWeekendBtn').addEventListener('click', copyWeekend);
  doc.getElementById('schedForm').addEventListener('submit', function (e) {
    e.preventDefault();
    var data = collect();
    var err = validate(data);
    if (err) { setSchedError(err); return; }
    var xhr = new root.XMLHttpRequest();
    xhr.open('POST', '/settings/schedule', true);
    xhr.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded');
    xhr.setRequestHeader('X-Requested-With', 'XMLHttpRequest');
    xhr.onload = function () {
      var res = null;
      try { res = JSON.parse(xhr.responseText); } catch (e2) {}
      if (xhr.status === 200 && res && res.ok) {
        root.closeScheduleModal();
        root.location.reload();
      } else {
        setSchedError((res && res.error) ? res.error : '保存失败，请重试');
      }
    };
    xhr.onerror = function () { setSchedError('网络错误，日程未保存'); };
    var csrf = doc.querySelector('#schedForm input[name=csrf]').value;
    xhr.send('csrf=' + encodeURIComponent(csrf)
      + '&schedule_json=' + encodeURIComponent(JSON.stringify(data)));
  });
  doc.getElementById('scheduleModal').addEventListener('click', function (e) {
    if (e.target === this) root.closeScheduleModal();
  });
})(typeof window !== 'undefined' ? window : null);
