/* 设置页摘要卡（D-34）：服务端只给数据，文案与渲染在本文件。
 * 浏览器：settings.html 先定义 window.SETTINGS_TEXT 与 window.__SECTION_CARDS__，
 * 再加载本文件；本文件把卡片渲染进 #sectionCards。
 * Node：require 本文件只拿到纯函数 format/duration，用于无浏览器测试。
 */
(function (root) {
  'use strict';

  function duration(sec, text) {
    var minutes = Math.floor(Math.max(0, sec || 0) / 60);
    var hours = Math.floor(minutes / 60);
    var mins = minutes % 60;
    return hours > 0
      ? (hours + text.cards.hour + mins + text.cards.durationMinute)
      : (mins + text.cards.durationMinute);
  }

  /** 把服务端数据格式化成 [{key,title,summary}]；未知 key 跳过。 */
  function format(data, text) {
    var cards = [];
    for (var i = 0; i < (data || []).length; i++) {
      var item = data[i];
      var summary = '';
      if (item.key === 'range') {
        var subjects = item.subjects || [];
        summary = item.grade + text.cards.gradeSuffix + ' · '
          + (subjects.length ? subjects.join(' / ') : text.cards.noneSelected);
      } else if (item.key === 'interval') {
        summary = item.minutes + text.cards.minute + ' · ' + text.cards.wrongPrefix
          + (item.wrongMode === 'manual'
            ? text.cards.wrongManual
            : text.cards.wrongDelayPrefix + item.wrongSeconds + text.cards.second);
      } else if (item.key === 'daily') {
        var limit = text.cards.dailyLimitPrefix + item.limitMinutes + text.cards.minute;
        var watched = text.cards.watchedPrefix + duration(item.watchedSeconds, text);
        if (!item.enabled) {
          summary = text.cards.disabled + ' · ' + limit + ' · ' + watched;
        } else if (item.reached) {
          summary = limit + ' · ' + watched + text.cards.dailyReached;
        } else {
          summary = limit + ' · ' + watched + text.cards.dailyRemainingPrefix
            + Math.floor((item.remainingSeconds || 0) / 60) + text.cards.minute;
        }
      } else if (item.key === 'challenge') {
        summary = item.enabled
          ? item.questions + text.cards.questionSuffix + ' · ' + text.cards.rewardPrefix
            + item.rewardMinutes + text.cards.minute
          : text.cards.disabled;
      } else if (item.key === 'online') {
        summary = item.enabled
          ? (item.url || text.cards.onlineNoUrl)
          : text.cards.disabled;
      } else if (item.key === 'content') {
        summary = text.cards.appBlockPrefix
          + (item.appBlockEnabled ? text.cards.on : text.cards.off)
          + text.cards.appCountPrefix + item.blockedCount + text.cards.appCountSuffix
          + text.cards.titleBlockPrefix + (item.titleBlockEnabled ? text.cards.on : text.cards.off)
          + text.cards.keywordPrefix + (item.hasKeywords ? text.cards.keywordSet : text.cards.keywordNone);
      } else {
        continue;
      }
      cards.push({
        key: item.key,
        title: (text.cards.titles && text.cards.titles[item.key]) || item.key,
        summary: summary
      });
    }
    return cards;
  }

  function render(data, text, doc) {
    var box = doc.getElementById('sectionCards');
    if (!box) return;
    var cards = format(data, text);
    box.innerHTML = '';
    for (var i = 0; i < cards.length; i++) {
      var card = doc.createElement('div');
      card.className = 'card';
      var title = doc.createElement('b');
      title.textContent = cards[i].title;
      card.appendChild(title);
      var hint = doc.createElement('div');
      hint.className = 'hint';
      hint.textContent = cards[i].summary;
      card.appendChild(hint);
      var btn = doc.createElement('button');
      btn.type = 'button';
      btn.className = 'btn-refresh';
      btn.setAttribute('data-section', cards[i].key);
      btn.textContent = text.cards.open;
      card.appendChild(btn);
      box.appendChild(card);
    }
  }

  var api = {format: format, duration: duration, render: render};
  if (root && root.document) root.SettingsCards = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  if (!root || !root.document) return;
  render(root.__SECTION_CARDS__, root.SETTINGS_TEXT, root.document);
})(typeof window !== 'undefined' ? window : null);
