/* 日程设置浮窗（ES5，兼容旧 WebView）。
 *
 * 浏览器：settings.html 先执行 window.__SCHEDULE__ = {...}，再加载本文件；
 * 本文件负责把浮窗内的动态时间段渲染成 DOM，并处理增删/复制/实时校验/保存。
 *
 * Node：require 本文件只拿到纯函数（validate / validateDayRows / copyDays /
 * sortByStart / TEXT），用于 tests/js/schedule_smoke.js 的无浏览器测试。
 */
(function (root) {
  'use strict';

  /* 行内文案集中在这里，避免散落在渲染/校验/保存逻辑里。 */
  var TEXT = {
    days: ['周一', '周二', '周三', '周四', '周五', '周六', '周日'],
    start: '开始',
    end: '结束',
    mode: '模式',
    child: '孩子',
    parent: '家长',
    remove: '删除',
    addSlot: '+ 添加时段',
    useGlobal: '使用全局设置',
    advanced: '每日覆盖设置',
    useGlobalSummary: '使用全局',
    independentSummary: '独立设置',
    dailyTitle: '每日自由观看总时长',
    dailyEnabled: '启用每日总时长限制（0:00 = 关闭）',
    dailyHour: '小时（0~23）',
    dailyMinute: '分钟（0~59）',
    challengeTitle: '答题挑战',
    challengeEnabled: '启用答题挑战',
    challengeQuestions: '挑战题数（1~100）',
    challengeMaxWrong: '允许错题数（0~50）',
    rewardHour: '奖励小时（0~23）',
    rewardMinute: '奖励分钟（0~59）',
    challengeRewardLimitEnabled: '限制每日奖励次数',
    challengeRewardLimit: '每日奖励次数（1~20）',
    errDaily: '{0}：每日限时设置不正确',
    errChallenge: '{0}：答题挑战设置不正确',
    copyWeekdaysEmpty: '周一没有时段可复制',
    copyWeekdaysConfirm: '用周一的时段覆盖周二到周五？',
    copyWeekendEmpty: '周六没有时段可复制',
    copyWeekendConfirm: '用周六的时段覆盖周日？',
    errStartBeforeEnd: '{0}：开始时间必须早于结束时间（{1} → {2}）',
    errOverlap: '{0}：{1}-{2} 与 {3}-{4} 重叠',
    errCodes: {
      SCHEDULE_TOO_LARGE: '日程数据过大，未保存',
      SCHEDULE_INVALID_JSON: '日程数据格式错误，未保存',
      SCHEDULE_TOO_MANY_SLOTS: '{0}：同一天时段不能超过 24 个',
      SCHEDULE_SLOT_INVALID: '{0}：时段格式错误',
      SCHEDULE_TIME_INVALID: '{0}：时间必须使用 HH:mm',
      SCHEDULE_TIME_ORDER: '{0}：开始时间必须早于结束时间（{1} → {2}）',
      SCHEDULE_MODE_INVALID: '{0}：时段模式错误',
      SCHEDULE_DAILY_INVALID: '{0}：每日限时设置不正确',
      SCHEDULE_CHALLENGE_INVALID: '{0}：答题挑战设置不正确',
      SCHEDULE_OVERLAP: '{0}：{1}-{2} 与 {3}-{4} 重叠'
    },
    saveFailed: '保存失败，请重试',
    saveNetwork: '网络错误，日程未保存'
  };

  var DAYS = [['mon', TEXT.days[0]], ['tue', TEXT.days[1]], ['wed', TEXT.days[2]],
              ['thu', TEXT.days[3]], ['fri', TEXT.days[4]], ['sat', TEXT.days[5]],
              ['sun', TEXT.days[6]]];
  var DAY_NAMES = {mon: TEXT.days[0], tue: TEXT.days[1], wed: TEXT.days[2],
                   thu: TEXT.days[3], fri: TEXT.days[4], sat: TEXT.days[5],
                   sun: TEXT.days[6]};

  function pad(n) { return (n < 10 ? '0' : '') + n; }
  function splitTime(v) {
    var parts = String(v || '00:00').split(':');
    var h = parseInt(parts[0], 10), m = parseInt(parts[1], 10);
    if (isNaN(h) || h < 0 || h > 23) h = 0;
    if (isNaN(m) || m < 0 || m > 59) m = 0;
    return {h: h, m: m};
  }
  function toMin(v) { var t = splitTime(v); return t.h * 60 + t.m; }
  function fmt(tpl, args) {
    return String(tpl).replace(/\{(\d)\}/g, function (m, i) {
      var v = args[parseInt(i, 10)];
      return v === undefined ? m : v;
    });
  }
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
      '<div class="sched-time"><span class=sched-label>' + TEXT.start + '</span>' +
      '<select class=schedStartHour>' + hourOptions(start.h) + '</select><span>:</span>' +
      '<select class=schedStartMin>' + minuteOptions(start.m) + '</select></div>' +
      '<div class="sched-time"><span class=sched-label>' + TEXT.end + '</span>' +
      '<select class=schedEndHour>' + hourOptions(end.h) + '</select><span>:</span>' +
      '<select class=schedEndMin>' + minuteOptions(end.m) + '</select></div>' +
      '<div class="sched-mode-wrap"><span class=sched-label>' + TEXT.mode + '</span>' +
      '<select class=schedMode><option value=CHILD>' + TEXT.child
        + '</option><option value=PARENT>' + TEXT.parent + '</option></select></div>' +
      '<button type=button class="btn-refresh sched-delete">' + TEXT.remove + '</button>' +
      '</div>';
  }

  function cloneRow(t) { return {start: t.start, end: t.end, mode: t.mode}; }

  function inputValue(name, fallback) {
    var el = doc.querySelector('[name="' + name + '"]');
    if (!el) return fallback;
    var n = parseInt(el.value, 10);
    return isNaN(n) ? fallback : n;
  }

  function inputChecked(name) {
    var el = doc.querySelector('[name="' + name + '"]');
    return !!(el && el.checked);
  }

  function globalDaily() {
    return {
      enabled: inputChecked('daily_on'),
      minutes: inputValue('daily_hour', 0) * 60 + inputValue('daily_min', 0)
    };
  }

  function globalChallenge() {
    return {
      enabled: inputChecked('challenge_on'),
      questions: inputValue('challenge_questions', 20),
      maxWrong: inputValue('challenge_max_wrong', 3),
      rewardMinutes: inputValue('reward_hour', 0) * 60 + inputValue('reward_min', 30),
      rewardLimitEnabled: inputChecked('challenge_reward_limit_enabled'),
      rewardLimit: inputValue('challenge_reward_limit', 3)
    };
  }

  function overrideHtml() {
    return '<div class=sched-overrides>'
      + '<button type=button class=sched-overrides-toggle>'
      + '<span class=sched-overrides-arrow>▸</span> '
      + '<span class=sched-overrides-title>' + TEXT.advanced + '</span>'
      + '<span class=sched-overrides-summary></span></button>'
      + '<div class=sched-overrides-body hidden>'
      + '<div class=sched-override-group><b>' + TEXT.dailyTitle + '</b>'
      + '<label><input type=checkbox class=schedDailyInherit> ' + TEXT.useGlobal + '</label>'
      + '<div class=schedDailyFields>'
      + '<label><input type=checkbox class=schedDailyEnabled> ' + TEXT.dailyEnabled + '</label>'
      + '<div class=sched-override-row>'
      + '<label>' + TEXT.dailyHour + '<input type=number class=schedDailyHour min=0 max=23></label>'
      + '<label>' + TEXT.dailyMinute + '<input type=number class=schedDailyMinute min=0 max=59></label>'
      + '</div></div></div>'
      + '<div class=sched-override-group><b>' + TEXT.challengeTitle + '</b>'
      + '<label><input type=checkbox class=schedChallengeInherit> ' + TEXT.useGlobal + '</label>'
      + '<div class=schedChallengeFields>'
      + '<label><input type=checkbox class=schedChallengeEnabled> ' + TEXT.challengeEnabled + '</label>'
      + '<label>' + TEXT.challengeQuestions + '<input type=number class=schedChallengeQuestions min=1 max=100></label>'
      + '<label>' + TEXT.challengeMaxWrong + '<input type=number class=schedChallengeMaxWrong min=0 max=50></label>'
      + '<div class=sched-override-row>'
      + '<label>' + TEXT.rewardHour + '<input type=number class=schedChallengeRewardHour min=0 max=23></label>'
      + '<label>' + TEXT.rewardMinute + '<input type=number class=schedChallengeRewardMinute min=0 max=59></label>'
      + '</div>'
      + '<label><input type=checkbox class=schedChallengeRewardLimitEnabled> ' + TEXT.challengeRewardLimitEnabled + '</label>'
      + '<label>' + TEXT.challengeRewardLimit + '<input type=number class=schedChallengeRewardLimit min=1 max=20></label>'
      + '</div></div></div></div>';
  }

  function setOverrideFields(wrap, ov) {
    var daily = ov && ov.daily;
    var challenge = ov && ov.challenge;
    var gd = globalDaily();
    var gc = globalChallenge();
    var dailyIndependent = !!(daily && daily.inherit === false);
    var challengeIndependent = !!(challenge && challenge.inherit === false);
    var dailyValues = dailyIndependent ? daily : gd;
    var challengeValues = challengeIndependent ? challenge : gc;
    var di = wrap.querySelector('.schedDailyInherit');
    var ci = wrap.querySelector('.schedChallengeInherit');
    di.checked = !dailyIndependent;
    ci.checked = !challengeIndependent;
    wrap.querySelector('.schedDailyEnabled').checked = !!dailyValues.enabled;
    wrap.querySelector('.schedDailyHour').value = Math.floor((dailyValues.minutes || 0) / 60);
    wrap.querySelector('.schedDailyMinute').value = (dailyValues.minutes || 0) % 60;
    wrap.querySelector('.schedChallengeEnabled').checked = !!challengeValues.enabled;
    wrap.querySelector('.schedChallengeQuestions').value = challengeValues.questions || 20;
    wrap.querySelector('.schedChallengeMaxWrong').value = challengeValues.maxWrong || 0;
    var rewardMinutes = challengeValues.rewardMinutes || 30;
    wrap.querySelector('.schedChallengeRewardHour').value = Math.floor(rewardMinutes / 60);
    wrap.querySelector('.schedChallengeRewardMinute').value = rewardMinutes % 60;
    wrap.querySelector('.schedChallengeRewardLimitEnabled').checked = !!challengeValues.rewardLimitEnabled;
    wrap.querySelector('.schedChallengeRewardLimit').value = challengeValues.rewardLimit || 3;
    toggleOverrideFields(wrap);
  }

  function updateOverrideSummary(wrap) {
    var dailyOn = !wrap.querySelector('.schedDailyInherit').checked;
    var challengeOn = !wrap.querySelector('.schedChallengeInherit').checked;
    var summary = wrap.querySelector('.sched-overrides-summary');
    if (!summary) return;
    if (!dailyOn && !challengeOn) {
      summary.textContent = ' · ' + TEXT.useGlobalSummary;
      return;
    }
    var parts = [];
    if (dailyOn) {
      var hours = parseInt(wrap.querySelector('.schedDailyHour').value, 10) || 0;
      var mins = parseInt(wrap.querySelector('.schedDailyMinute').value, 10) || 0;
      parts.push(TEXT.dailyTitle + ' ' + (hours > 0 ? hours + '小时' : '') + mins + '分钟');
    }
    if (challengeOn) {
      var questions = parseInt(wrap.querySelector('.schedChallengeQuestions').value, 10) || 0;
      var wrong = parseInt(wrap.querySelector('.schedChallengeMaxWrong').value, 10) || 0;
      var reward = (parseInt(wrap.querySelector('.schedChallengeRewardHour').value, 10) || 0) * 60
        + (parseInt(wrap.querySelector('.schedChallengeRewardMinute').value, 10) || 0);
      parts.push(TEXT.challengeTitle + ' ' + questions + '题/错' + wrong
        + ' · 奖励' + reward + '分钟');
    }
    summary.textContent = ' · ' + TEXT.independentSummary + '：' + parts.join('；');
  }

  function toggleOverrideFields(wrap) {
    var dailyOn = !wrap.querySelector('.schedDailyInherit').checked;
    var challengeOn = !wrap.querySelector('.schedChallengeInherit').checked;
    var dailyFields = wrap.querySelector('.schedDailyFields');
    var challengeFields = wrap.querySelector('.schedChallengeFields');
    var inputs = dailyFields.querySelectorAll('input');
    for (var i = 0; i < inputs.length; i++) inputs[i].disabled = !dailyOn;
    inputs = challengeFields.querySelectorAll('input');
    for (var j = 0; j < inputs.length; j++) inputs[j].disabled = !challengeOn;
    updateOverrideSummary(wrap);
  }

  function readOverrides(wrap) {
    var out = {};
    if (!wrap.querySelector('.schedDailyInherit').checked) {
      var minutes = Math.max(0, Math.min(1439,
        parseInt(wrap.querySelector('.schedDailyHour').value, 10) * 60
        + parseInt(wrap.querySelector('.schedDailyMinute').value, 10)));
      out.daily = {
        inherit: false,
        enabled: wrap.querySelector('.schedDailyEnabled').checked,
        minutes: minutes
      };
    }
    if (!wrap.querySelector('.schedChallengeInherit').checked) {
      var rewardMinutes = (parseInt(wrap.querySelector('.schedChallengeRewardHour').value, 10) || 0) * 60
        + (parseInt(wrap.querySelector('.schedChallengeRewardMinute').value, 10) || 0);
      out.challenge = {
        inherit: false,
        enabled: wrap.querySelector('.schedChallengeEnabled').checked,
        questions: parseInt(wrap.querySelector('.schedChallengeQuestions').value, 10),
        maxWrong: parseInt(wrap.querySelector('.schedChallengeMaxWrong').value, 10),
        rewardMinutes: rewardMinutes,
        rewardLimitEnabled: wrap.querySelector('.schedChallengeRewardLimitEnabled').checked,
        rewardLimit: parseInt(wrap.querySelector('.schedChallengeRewardLimit').value, 10)
      };
    }
    return out;
  }

  function copyOverrides(source, sourceKey, targetKeys) {
    var out = {};
    for (var key in source) {
      if (!Object.prototype.hasOwnProperty.call(source, key)) continue;
      out[key] = clone(source[key]);
    }
    var src = out[sourceKey];
    for (var i = 0; i < targetKeys.length; i++) {
      if (src) out[targetKeys[i]] = clone(src);
      else delete out[targetKeys[i]];
    }
    return out;
  }

  /** 按开始时间排序并返回新数组（不修改入参）。 */
  function sortByStart(list) {
    var copy = [];
    for (var i = 0; i < (list || []).length; i++) copy.push(cloneRow(list[i]));
    copy.sort(function (a, b) { return toMin(a.start) - toMin(b.start); });
    return copy;
  }

  /**
   * 校验一天内的时段。返回 null 或 {index, kind, row, prev}；
   * index 指向入参数组里的原始行，便于 UI 高亮。
   */
  function validateDayRows(rows) {
    rows = rows || [];
    for (var i = 0; i < rows.length; i++) {
      if (toMin(rows[i].start) >= toMin(rows[i].end)) {
        return {index: i, kind: 'range', row: rows[i]};
      }
    }
    var order = [];
    for (var j = 0; j < rows.length; j++) order.push(j);
    order.sort(function (a, b) { return toMin(rows[a].start) - toMin(rows[b].start); });
    for (var k = 1; k < order.length; k++) {
      var prev = rows[order[k - 1]], cur = rows[order[k]];
      if (toMin(cur.start) < toMin(prev.end)) {
        return {index: order[k], kind: 'overlap', row: cur, prev: prev};
      }
    }
    return null;
  }

  function dayMessage(dayName, res) {
    if (res.kind === 'range') {
      return fmt(TEXT.errStartBeforeEnd, [dayName, res.row.start, res.row.end]);
    }
    return fmt(TEXT.errOverlap, [dayName, res.prev.start, res.prev.end,
                                 res.row.start, res.row.end]);
  }

  /** 服务端错误：只认 code，按页面 TEXT 映射；找不到用兜底文案。 */
  function serverErrorText(res) {
    var tpl = (res && res.code && TEXT.errCodes[res.code]) || '';
    if (!tpl) return TEXT.saveFailed;
    var dayName = (res.day && DAY_NAMES[res.day]) || res.day || '';
    return fmt(tpl, [dayName, res.start || '', res.end || '',
                     res.prevStart || '', res.prevEnd || '']);
  }

  /** 校验整份日程：返回第一条错误文案，全部合法返回 ''。入参不会被修改。 */
  function validate(data) {
    data = data || {};
    var days = data.days || {};
    for (var k = 0; k < DAYS.length; k++) {
      var key = DAYS[k][0], name = DAY_NAMES[key];
      var res = validateDayRows(days[key] || []);
      if (res) return dayMessage(name, res);
    }
    var overrides = data.overrides || {};
    for (var oi = 0; oi < DAYS.length; oi++) {
      var okey = DAYS[oi][0], oname = DAY_NAMES[okey];
      var ov = overrides[okey];
      if (!ov) continue;
      if (ov.daily && ov.daily.inherit !== true) {
        var minutes = parseInt(ov.daily.minutes, 10);
        if (isNaN(minutes) || minutes < 0 || minutes > 1439) {
          return fmt(TEXT.errDaily, [oname]);
        }
      }
      if (ov.challenge && ov.challenge.inherit !== true) {
        var questions = parseInt(ov.challenge.questions, 10);
        var wrong = parseInt(ov.challenge.maxWrong, 10);
        var rewardMinutes = parseInt(ov.challenge.rewardMinutes, 10);
        var reward = parseInt(ov.challenge.rewardLimit, 10);
        if (isNaN(questions) || questions < 1 || questions > 100
            || isNaN(wrong) || wrong < 0 || wrong > questions - 1
            || isNaN(rewardMinutes) || rewardMinutes < 1 || rewardMinutes > 1439
            || isNaN(reward) || reward < 1 || reward > 20) {
          return fmt(TEXT.errChallenge, [oname]);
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
    TEXT: TEXT,
    DAYS: DAYS,
    DAY_NAMES: DAY_NAMES,
    pad: pad,
    splitTime: splitTime,
    toMin: toMin,
    fmt: fmt,
    hourOptions: hourOptions,
    minuteOptions: minuteOptions,
    rowHtml: rowHtml,
    sortByStart: sortByStart,
    validateDayRows: validateDayRows,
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
    var out = {default: data.default === 'CHILD' ? 'CHILD' : 'PARENT', days: {}, overrides: {}};
    for (var k = 0; k < DAYS.length; k++) {
      var key = DAYS[k][0];
      out.days[key] = sortByStart((data.days && data.days[key]) || []);
      var ov = data.overrides && data.overrides[key];
      if (ov && typeof ov === 'object') out.overrides[key] = clone(ov);
    }
    return out;
  }
  try {
    var scheduleText = '{}';
    var scheduleNode = root.document.getElementById('scheduleData');
    if (scheduleNode) {
      try {
        var parsed = JSON.parse(scheduleNode.textContent || '""');
        scheduleText = typeof parsed === 'string' ? parsed : JSON.stringify(parsed);
      } catch (e) { }
    }
    saved = normalize(JSON.parse(scheduleText || '{}') || {});
  } catch (e) {
    saved = normalize({});
  }

  function setSchedError(msg) {
    var box = doc.getElementById('schedError');
    box.textContent = msg || '';
    box.style.display = msg ? 'block' : 'none';
  }

  function dayWraps() {
    return doc.querySelectorAll('#schedDays > .card');
  }

  function wrapIndex(wrap) {
    var all = dayWraps();
    for (var i = 0; i < all.length; i++) {
      if (all[i] === wrap) return i;
    }
    return -1;
  }

  function rowTime(row, which) {
    var h = row.querySelector('.sched' + which + 'Hour').value;
    var m = row.querySelector('.sched' + which + 'Min').value;
    return h + ':' + m;
  }

  function collectDay(wrap) {
    var list = [];
    var rows = wrap.querySelectorAll('.sched-row');
    for (var i = 0; i < rows.length; i++) {
      list.push({start: rowTime(rows[i], 'Start'), end: rowTime(rows[i], 'End'),
                 mode: rows[i].querySelector('.schedMode').value});
    }
    return sortByStart(list);
  }

  /** 实时校验某一天：高亮首个出错行并在当天卡片下提示；返回错误文案。 */
  function validateDayAt(wi) {
    var wrap = dayWraps()[wi];
    if (!wrap) return '';
    var rows = wrap.querySelectorAll('.sched-row');
    var list = [];
    for (var i = 0; i < rows.length; i++) {
      list.push({start: rowTime(rows[i], 'Start'), end: rowTime(rows[i], 'End'),
                 mode: rows[i].querySelector('.schedMode').value});
    }
    for (var c = 0; c < rows.length; c++) rows[c].classList.remove('sched-row-invalid');
    var errBox = wrap.querySelector('.sched-day-error');
    var res = validateDayRows(list);
    if (!res) {
      errBox.textContent = '';
      errBox.hidden = true;
      return '';
    }
    rows[res.index].classList.add('sched-row-invalid');
    errBox.textContent = dayMessage(TEXT.days[wi], res);
    errBox.hidden = false;
    return errBox.textContent;
  }

  function validateVisibleDays() {
    var first = '';
    for (var i = 0; i < DAYS.length; i++) {
      var msg = validateDayAt(i);
      if (!first && msg) first = msg;
    }
    return first;
  }

  function render() {
    var box = doc.getElementById('schedDays');
    box.innerHTML = '';
    DAYS.forEach(function (d, wi) {
      var arr = (draft.days && draft.days[d[0]]) || [];
      var wrap = doc.createElement('div');
      wrap.className = 'card';
      wrap.style.margin = '8px 0';
      wrap.innerHTML = '<b>' + d[1] + '</b><div class=schedRows></div>'
        + '<p class=sched-day-error hidden></p>';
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
      add.textContent = TEXT.addSlot;
      add.onclick = function () {
        var div = doc.createElement('div');
        div.innerHTML = rowHtml({start: '16:00', end: '18:00', mode: 'CHILD'});
        rows.appendChild(div.firstChild);
        validateDayAt(wi);
      };
      wrap.appendChild(add);
      wrap.insertAdjacentHTML('beforeend', overrideHtml());
      setOverrideFields(wrap, (draft.overrides && draft.overrides[d[0]]) || null);
      box.appendChild(wrap);
    });
    doc.getElementById('schedDefault').value = draft.default === 'CHILD' ? 'CHILD' : 'PARENT';
  }

  function collect() {
    var out = {default: doc.getElementById('schedDefault').value, days: {}, overrides: {}};
    var wraps = dayWraps();
    for (var wi = 0; wi < wraps.length; wi++) {
      var key = DAYS[wi][0];
      out.days[key] = collectDay(wraps[wi]);
      var ov = readOverrides(wraps[wi]);
      if (ov.daily || ov.challenge) out.overrides[key] = ov;
    }
    return out;
  }

  function copyWeekdays() {
    var data = collect();
    if (!(data.days.mon || []).length) { setSchedError(TEXT.copyWeekdaysEmpty); return; }
    if (!root.confirm(TEXT.copyWeekdaysConfirm)) return;
    data.days = copyDays(data.days, 'mon', ['tue', 'wed', 'thu', 'fri']);
    data.overrides = copyOverrides(data.overrides || {}, 'mon', ['tue', 'wed', 'thu', 'fri']);
    draft = data;
    render();
    setSchedError(validateVisibleDays());
  }

  function copyWeekend() {
    var data = collect();
    if (!(data.days.sat || []).length) { setSchedError(TEXT.copyWeekendEmpty); return; }
    if (!root.confirm(TEXT.copyWeekendConfirm)) return;
    data.days = copyDays(data.days, 'sat', ['sun']);
    data.overrides = copyOverrides(data.overrides || {}, 'sat', ['sun']);
    draft = data;
    render();
    setSchedError(validateVisibleDays());
  }

  root.openScheduleModal = function () {
    // 每次打开都从已保存的日程重建，取消后不会残留上一次的复制/增删结果。
    draft = clone(saved);
    render();
    setSchedError('');
    validateVisibleDays();
    doc.getElementById('scheduleModal').classList.add('open');
  };
  root.closeScheduleModal = function () {
    doc.getElementById('scheduleModal').classList.remove('open');
    draft = null;
  };

  doc.getElementById('copyWeekdaysBtn').addEventListener('click', copyWeekdays);
  doc.getElementById('copyWeekendBtn').addEventListener('click', copyWeekend);

  // 实时校验：改时间/模式只重算当天，不阻塞编辑。
  doc.getElementById('schedDays').addEventListener('change', function (e) {
    if (!e.target) return;
    if (e.target.classList
        && (e.target.classList.contains('schedDailyInherit')
            || e.target.classList.contains('schedChallengeInherit'))) {
      var node = e.target;
      while (node && node.className !== 'card') node = node.parentNode;
      if (node) toggleOverrideFields(node);
      return;
    }
    if (e.target.classList
        && (e.target.classList.contains('schedDailyEnabled')
            || e.target.classList.contains('schedDailyHour')
            || e.target.classList.contains('schedDailyMinute')
            || e.target.classList.contains('schedChallengeEnabled')
            || e.target.classList.contains('schedChallengeQuestions')
            || e.target.classList.contains('schedChallengeMaxWrong')
            || e.target.classList.contains('schedChallengeRewardHour')
            || e.target.classList.contains('schedChallengeRewardMinute')
            || e.target.classList.contains('schedChallengeRewardLimitEnabled')
            || e.target.classList.contains('schedChallengeRewardLimit'))) {
      var fieldNode = e.target;
      while (fieldNode && fieldNode.className !== 'card') fieldNode = fieldNode.parentNode;
      if (fieldNode) updateOverrideSummary(fieldNode);
      return;
    }
    if (e.target.tagName !== 'SELECT') return;
    var wrap = e.target;
    while (wrap && wrap.className !== 'card') wrap = wrap.parentNode;
    if (!wrap) return;
    var wi = wrapIndex(wrap);
    if (wi >= 0) validateDayAt(wi);
    setSchedError('');
  });

  // 删除行后重算当天（不再用 inline onclick）。
  doc.getElementById('schedDays').addEventListener('click', function (e) {
    var toggle = e.target;
    while (toggle && toggle !== doc && !(toggle.classList
        && toggle.classList.contains('sched-overrides-toggle'))) {
      toggle = toggle.parentNode;
    }
    if (toggle && toggle !== doc && toggle.classList
        && toggle.classList.contains('sched-overrides-toggle')) {
      var body = toggle.parentNode.querySelector('.sched-overrides-body');
      if (body) {
        body.hidden = !body.hidden;
        var arrow = toggle.querySelector('.sched-overrides-arrow');
        if (arrow) arrow.textContent = body.hidden ? '▸' : '▾';
      }
      return;
    }
    var btn = e.target;
    if (!btn || !btn.classList || !btn.classList.contains('sched-delete')) return;
    var row = btn.parentNode;
    var rowsBox = row.parentNode;
    var wrap = rowsBox.parentNode;
    rowsBox.removeChild(row);
    var wi = wrapIndex(wrap);
    if (wi >= 0) validateDayAt(wi);
    setSchedError('');
  });

  doc.getElementById('schedForm').addEventListener('submit', function (e) {
    e.preventDefault();
    var data = collect();
    var err = validate(data);
    if (err) { setSchedError(err); validateVisibleDays(); return; }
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
        setSchedError(serverErrorText(res));
      }
    };
    xhr.onerror = function () { setSchedError(TEXT.saveNetwork); };
    var csrf = doc.querySelector('#schedForm input[name=csrf]').value;
    xhr.send('csrf=' + encodeURIComponent(csrf)
      + '&schedule_json=' + encodeURIComponent(JSON.stringify(data)));
  });
  doc.getElementById('scheduleModal').addEventListener('click', function (e) {
    if (e.target === this) root.closeScheduleModal();
  });
})(typeof window !== 'undefined' ? window : null);
