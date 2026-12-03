#!/usr/bin/env node
/**
 * 设置页摘要卡前端冒烟测试（无浏览器）：
 * 直接 require app/src/main/assets/web-remote/settings-cards.js，
 * 用固定 TEXT 夹具验证 format/duration 的文案拼装。
 */
'use strict';

const path = require('path');

const ROOT = path.resolve(__dirname, '..', '..');
const Cards = require(path.join(ROOT, 'app', 'src', 'main', 'assets', 'web-remote', 'settings-cards.js'));

const TEXT = {
  cards: {
    open: '设置',
    titles: {range: '出题范围', interval: '出题间隔', daily: '每日限时',
             challenge: '答题挑战', online: '在线题库', content: '内容限制'},
    gradeSuffix: ' 年级', noneSelected: '未选择', minute: ' 分钟',
    durationMinute: '分钟', hour: '小时',
    disabled: '未启用', wrongPrefix: '答错后：', wrongManual: '任意键',
    wrongDelayPrefix: '延时 ', second: ' 秒',
    dailyLimitPrefix: '限制 ', watchedPrefix: '已看 ',
    dailyRemainingPrefix: ' · 剩余 ', dailyReached: ' · 今日已用完',
    questionSuffix: ' 题', rewardPrefix: '奖励 ',
    onlineNoUrl: '已开启 · 未配置地址',
    appBlockPrefix: '应用限制 ', on: '开', off: '关',
    appCountPrefix: ' · ', appCountSuffix: ' 个应用',
    titleBlockPrefix: ' · 标题限制 ', keywordPrefix: ' · 关键词 ',
    keywordSet: '已设置', keywordNone: '无'
  }
};

const failures = [];
function check(name, cond, detail) {
  if (cond) {
    console.log('ok   ' + name);
  } else {
    console.log('FAIL ' + name + (detail ? ' :: ' + detail : ''));
    failures.push(name);
  }
}

function byKey(cards, key) {
  for (var i = 0; i < cards.length; i++) if (cards[i].key === key) return cards[i];
  return null;
}

const cards = Cards.format([
  {key: 'range', grade: 7, subjects: ['数学', '语文']},
  {key: 'interval', minutes: 20, wrongMode: 'delay', wrongSeconds: 5},
  {key: 'daily', enabled: true, limitMinutes: 120, watchedSeconds: 2100,
   remainingSeconds: 5100, reached: false},
  {key: 'daily', enabled: true, limitMinutes: 120, watchedSeconds: 7200,
   remainingSeconds: 0, reached: true},
  {key: 'challenge', enabled: true, questions: 10, rewardMinutes: 15},
  {key: 'online', enabled: false, url: 'http://nas:8000'},
  {key: 'content', appBlockEnabled: true, blockedCount: 3,
   titleBlockEnabled: false, hasKeywords: true},
  {key: 'unknown'}
], TEXT);

check('卡片数量（未知 key 跳过）', cards.length === 7);
check('出题范围标题', byKey(cards, 'range').title === '出题范围');
check('出题范围摘要', byKey(cards, 'range').summary === '7 年级 · 数学 / 语文',
  byKey(cards, 'range').summary);
check('出题间隔摘要', byKey(cards, 'interval').summary === '20 分钟 · 答错后：延时 5 秒',
  byKey(cards, 'interval').summary);
check('每日限时摘要', byKey(cards, 'daily').summary
  === '限制 120 分钟 · 已看 35分钟 · 剩余 85 分钟', byKey(cards, 'daily').summary);
check('每日限时已用完', cards[3].summary
  === '限制 120 分钟 · 已看 2小时0分钟 · 今日已用完', cards[3].summary);
check('答题挑战摘要', byKey(cards, 'challenge').summary === '10 题 · 奖励 15 分钟',
  byKey(cards, 'challenge').summary);
check('在线题库未启用', byKey(cards, 'online').summary === '未启用',
  byKey(cards, 'online').summary);
check('内容限制摘要', byKey(cards, 'content').summary
  === '应用限制 开 · 3 个应用 · 标题限制 关 · 关键词 已设置', byKey(cards, 'content').summary);
check('空学科显示未选择', Cards.format([{key: 'range', grade: 1, subjects: []}], TEXT)[0].summary
  === '1 年级 · 未选择');
check('时长 90 分钟', Cards.duration(5400, TEXT) === '1小时30分钟');
check('时长不足 1 小时', Cards.duration(59, TEXT) === '0分钟');

if (failures.length) {
  console.log('FAILURES ' + failures.length);
  process.exit(1);
}
console.log('ALL OK');
