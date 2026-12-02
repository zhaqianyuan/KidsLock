#!/usr/bin/env node
/**
 * 日程浮窗前端冒烟测试（无浏览器）：
 * 直接 require app/src/main/assets/web-remote/schedule.js，
 * 验证纯函数（validate / copyDays / sortByStart）的边界行为。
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

// ---- validate ----
check('空日程合法', Schedule.validate({default: 'PARENT', days: {}}) === '');
check('合法时段通过',
  Schedule.validate({days: {mon: [{start: '08:00', end: '09:00', mode: 'CHILD'}]}}) === '');
const inverted = Schedule.validate({days: {mon: [{start: '10:00', end: '09:00', mode: 'CHILD'}]}});
check('开始不早于结束', /开始时间必须早于结束时间/.test(inverted), inverted);
const overlap = Schedule.validate({days: {mon: [
  {start: '09:00', end: '11:00', mode: 'CHILD'},
  {start: '08:00', end: '10:00', mode: 'CHILD'}
]}});
check('乱序输入也能检出重叠', /重叠/.test(overlap), overlap);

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
