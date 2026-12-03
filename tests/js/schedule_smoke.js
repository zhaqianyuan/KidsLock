#!/usr/bin/env node
/**
 * 日程浮窗前端冒烟测试（无浏览器）：
 * 直接 require app/src/main/assets/web-remote/schedule.js，
 * 验证文案表、实时校验（按天）、复制与排序的边界行为。
 * 由 tests/test_schedule_js_smoke.py 在 CI 里调用。
 */
'use strict';

const path = require('path');

const ROOT = path.resolve(__dirname, '..', '..');
const Schedule = require(path.join(ROOT, 'app', 'src', 'main', 'assets', 'web-remote', 'schedule.js'));

const failures = [];
function check(name, cond, detail) {
  if (cond) {
    console.log('ok   ' + name);
  } else {
    console.log('FAIL ' + name + (detail ? ' :: ' + detail : ''));
    failures.push(name);
  }
}

// ---- 文案表 ----
check('TEXT 有 7 个星期名', Schedule.TEXT.days.length === 7);
check('TEXT 行内标签齐全',
  !!Schedule.TEXT.start && !!Schedule.TEXT.end && !!Schedule.TEXT.mode
  && !!Schedule.TEXT.child && !!Schedule.TEXT.parent
  && !!Schedule.TEXT.remove && !!Schedule.TEXT.addSlot);
check('TEXT 含服务端错误码映射',
  !!Schedule.TEXT.errCodes.SCHEDULE_OVERLAP
  && !!Schedule.TEXT.errCodes.SCHEDULE_TOO_LARGE
  && !!Schedule.TEXT.errCodes.SCHEDULE_TIME_INVALID);
check('rowHtml 使用 TEXT 标签',
  Schedule.rowHtml({start: '08:00', end: '09:00', mode: 'CHILD'}).indexOf(Schedule.TEXT.remove) >= 0);

// ---- fmt ----
check('fmt 替换占位符', Schedule.fmt('{0}-{1}', ['a', 'b']) === 'a-b');
check('fmt 保留未知占位符', Schedule.fmt('{0}/{9}', ['a']) === 'a/{9}');

// ---- validateDayRows ----
check('当天无错返回 null', Schedule.validateDayRows([
  {start: '08:00', end: '09:00', mode: 'CHILD'}
]) === null);
const rangeRes = Schedule.validateDayRows([
  {start: '08:00', end: '09:00', mode: 'CHILD'},
  {start: '10:00', end: '09:00', mode: 'CHILD'}
]);
check('开始不早于结束定位到行', rangeRes && rangeRes.kind === 'range' && rangeRes.index === 1,
  JSON.stringify(rangeRes));
const overlapRes = Schedule.validateDayRows([
  {start: '09:00', end: '11:00', mode: 'CHILD'},
  {start: '08:00', end: '10:00', mode: 'CHILD'}
]);
check('乱序输入检出重叠且定位到原始行',
  overlapRes && overlapRes.kind === 'overlap' && overlapRes.index === 0
  && overlapRes.prev.start === '08:00' && overlapRes.row.start === '09:00',
  JSON.stringify(overlapRes));

// ---- validate（整份） ----
check('空日程合法', Schedule.validate({default: 'PARENT', days: {}}) === '');
check('合法时段通过',
  Schedule.validate({days: {mon: [{start: '08:00', end: '09:00', mode: 'CHILD'}]}}) === '');
const inverted = Schedule.validate({days: {mon: [{start: '10:00', end: '09:00', mode: 'CHILD'}]}});
check('范围错误带星期名与文案', inverted.indexOf(Schedule.TEXT.days[0]) === 0
  && inverted.indexOf('开始时间必须早于结束时间') > 0, inverted);
const overlap = Schedule.validate({days: {mon: [
  {start: '09:00', end: '11:00', mode: 'CHILD'},
  {start: '08:00', end: '10:00', mode: 'CHILD'}
]}});
check('重叠错误带星期名与重叠文案', overlap.indexOf('周一') === 0 && overlap.indexOf('重叠') > 0, overlap);

// ---- copyDays ----
const source = {mon: [{start: '08:00', end: '09:00', mode: 'CHILD'}]};
const copied = Schedule.copyDays(source, 'mon', ['tue', 'wed']);
check('复制到目标天', copied.tue.length === 1 && copied.wed[0].start === '08:00');
check('不修改入参', !source.tue && !source.wed);
copied.tue[0].start = '10:00';
check('复制是深拷贝', copied.mon[0].start === '08:00' && copied.wed[0].start === '08:00');

// ---- sortByStart ----
const sorted = Schedule.sortByStart([
  {start: '11:00', end: '12:00', mode: 'CHILD'},
  {start: '08:00', end: '09:00', mode: 'CHILD'}
]);
check('按开始时间排序', sorted[0].start === '08:00' && sorted[1].start === '11:00');

if (failures.length) {
  console.log('FAILURES ' + failures.length);
  process.exit(1);
}
console.log('ALL OK');
