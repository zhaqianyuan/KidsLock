/* 概览页脚本（D-35）：数据在 #dashboardData，句子按本页 TEXT 渲染。
 * 同时承载 flash 文案（原来内联在 dashboard.html）。
 */
(function (root) {
  'use strict';

  var TEXT = {
    flash: {
      MESSAGE_EMPTY: '消息内容不能为空',
      MESSAGE_QUEUED: '消息已发送，电视上会立即显示',
      MESSAGE_SENT: '消息已发送',
      CHILD_MODE_ON: '已立即锁屏',
      LOCK_NOW_PARENT_PERIOD: '当前是家长时段，无需锁屏',
      SCHEDULE_MODE_ON: '已切换到日程模式',
      MODE_PARENT: '已切换到家长模式',
      MODE_CHILD: '已切换到孩子模式',
      REMOTE_UNLOCKED: '已远程解锁，进入自由观看',
      NOT_LOCKED: '当前未锁屏，无需解锁',
      REWARD_RESET: '奖励时长已重置',
      REWARD_RESET_LOCKED: '奖励时长已重置，已进入锁屏'
    },
    version: '版本：',
    mode: '当前模式：',
    modeChild: '孩子模式',
    modeParent: '家长模式',
    schedule: '日程模式（{0}）',
    statusLabel: '当前状态：',
    lockedReward: '已锁屏（剩余奖励时间 {0}）',
    lockedDailyChallenge: '已锁屏（今日观看已超 {0}，可答题挑战解锁）',
    lockedDailyParent: '已锁屏（今日观看已超 {0}，可家长解锁）',
    lockedDailyRemaining: '已锁屏（剩余观看时间 {0}）',
    lockedWait: '已锁屏（等待答题解锁）',
    practice: '主动答题中（计时暂停）',
    promptPaused: '家长留言/受限提示中（计时暂停）',
    free: '自由观看中，距下次答题 ',
    idle: '待命（未计时）',
    countdownDone: '时间到',
    scheduleStart: '切换到日程模式',
    scheduleOn: '日程模式已启用',
    toggleParent: '切换到家长模式',
    toggleChild: '切换到孩子模式',
    scheduleChild: '孩子时段',
    scheduleParent: '家长时段',
    foreground: '当前前台：',
    unknown: '未知',
    playing: '正在播放：',
    playingNone: '未检测到可读标题',
    uiFallback: '界面识别',
    todayAnswered: '答题：共 {0} 题 · 对 {1} · 错 {2}',
    todayRounds: '答题次数：锁屏 {0} 轮 · 主动 {1} 轮 · 限时用完 {2} 轮 · 答题挑战 {3} 轮',
    remainingOn: '今日可观看剩余：{0}',
    remainingOff: '今日可观看剩余：未启用',
    todayTotal: '今日已观看总时长：{0}',
    todayReward: '今日奖励时长：{0}',
    todayBadge: '集章：{0} 奖励 {1} 次 / 成功 {2} 次',
    rewardRemaining: '奖励时长剩余：{0}',
    run: '运行记录：启动 {0}（已用 {1}）· 最后活动 {2}（已用 {3}）',
    runNone: '运行记录：暂无',
    badgeDay: '今日',
    badgeWeek: '本周',
    badgeMonth: '本月',
    hour: '小时',
    minute: '分钟',
    none: '无'
  };
  root.FLASH_TEXT = TEXT.flash;

  function fill(tpl, values) {
    return tpl.replace(/\{(\d+)\}/g, function (m, i) {
      return values[i] == null ? '' : values[i];
    });
  }

  function duration(seconds, roundUp) {
    var safe = Math.max(0, seconds || 0);
    var minutes = roundUp ? Math.ceil(safe / 60) : Math.floor(safe / 60);
    var hours = Math.floor(minutes / 60);
    var mins = minutes % 60;
    return hours > 0 ? (hours + TEXT.hour + mins + TEXT.minute) : (mins + TEXT.minute);
  }


  function exceeded(minutes) {
    var safe = Math.max(0, minutes || 0);
    var hours = Math.floor(safe / 60);
    var mins = safe % 60;
    return hours > 0 ? (hours + TEXT.hour + mins + TEXT.minute) : (mins + TEXT.minute);
  }

  function pad(n) {
    return n < 10 ? '0' + n : '' + n;
  }

  function clock(ms) {
    if (!ms) return '-';
    var d = new Date(ms);
    return pad(d.getMonth() + 1) + '-' + pad(d.getDate()) + ' '
      + pad(d.getHours()) + ':' + pad(d.getMinutes());
  }

  function setText(id, value) {
    var el = document.getElementById(id);
    if (el) el.textContent = value;
  }

  function usedText(usedSeconds, limitMinutes) {
    if (usedSeconds <= 0) return duration(0) + ' / 剩 ' + duration((limitMinutes || 0) * 60, true);
    var remaining = Math.max(0, (limitMinutes || 0) * 60 - usedSeconds);
    return duration(usedSeconds) + ' / 剩 ' + duration(remaining, true);
  }

  function render() {
    var node = document.getElementById('dashboardData');
    if (!node) return;
    var data;
    try { data = JSON.parse(node.textContent || '{}'); } catch (e) { return; }

    var status = data.status || {};
    var mode = data.mode || {};
    var statusEl = document.getElementById('dashStatus');
    if (statusEl) {
      statusEl.textContent = '';
      var line = TEXT.statusLabel;
      var countdown = false;
      if (status.locked) {
        if (status.rewardActive) {
          line += fill(TEXT.lockedReward, [duration(status.rewardRemainingSeconds, true)]);
        } else if (status.dailyReached) {
          line += fill(status.challengeEnabled ? TEXT.lockedDailyChallenge : TEXT.lockedDailyParent,
            [exceeded(status.dailyLimitMinutes)]);
        } else if (status.dailyEnabled) {
          line += fill(TEXT.lockedDailyRemaining, [duration(status.dailyRemainingSeconds, true)]);
        } else {
          line += TEXT.lockedWait;
        }
      } else if (status.paused) {
        line += status.pauseReason === 'prompt' ? TEXT.promptPaused : TEXT.practice;
      } else if (status.timerActive) {
        line += TEXT.free;
        countdown = true;
      } else {
        line += TEXT.idle;
      }
      statusEl.appendChild(document.createTextNode(line));
      if (countdown) {
        var remain = Math.max(0, status.remainingSeconds || 0);
        var span = document.createElement('span');
        span.id = 'countdown';
        span.setAttribute('data-remain', remain);
        span.setAttribute('data-done', TEXT.countdownDone);
        span.textContent = (remain < 600 ? '0' : '') + Math.floor(remain / 60)
          + ':' + (remain % 60 < 10 ? '0' : '') + (remain % 60);
        statusEl.appendChild(span);
      }
    }
    var unlock = document.getElementById('unlockForm');
    if (unlock) unlock.hidden = !status.locked;
    var scheduleBtn = document.getElementById('btnSchedule');
    if (scheduleBtn) {
      scheduleBtn.disabled = !!mode.schedule;
      scheduleBtn.textContent = mode.schedule ? TEXT.scheduleOn : TEXT.scheduleStart;
    }
    var toggleBtn = document.getElementById('btnToggle');
    if (toggleBtn) toggleBtn.textContent = mode.child ? TEXT.toggleParent : TEXT.toggleChild;

    setText('dashVersion', TEXT.version + (data.version || ''));
    var mode = data.mode || {};
    if (mode.schedule) {
      setText('dashMode', TEXT.mode + fill(TEXT.schedule,
        [mode.child ? TEXT.scheduleChild : TEXT.scheduleParent]));
    } else {
      setText('dashMode', TEXT.mode + (mode.child ? TEXT.modeChild : TEXT.modeParent));
    }
    var fg = data.foreground;
    setText('dashForeground', TEXT.foreground + (fg ? (fg.label + ' · ' + fg.pkg) : TEXT.unknown));

    var playing = data.playing || {};
    var line = TEXT.playing;
    if (playing.none) {
      line += TEXT.playingNone;
    } else {
      line += playing.title || '';
      if (playing.artist) line += ' · ' + playing.artist;
      if (playing.label) line += ' · ' + playing.label;
      if (playing.uiFallback) line += ' · ' + TEXT.uiFallback;
    }
    setText('dashPlaying', line);

    var today = data.today || {};
    setText('todayAnswered', fill(TEXT.todayAnswered,
      [today.answered, today.correct, today.wrong]));
    setText('todayRounds', fill(TEXT.todayRounds,
      [today.lockRounds, today.practiceRounds, today.limitRounds, today.challengeRounds]));
    setText('todayRemaining', today.enabled
      ? fill(TEXT.remainingOn, [duration(today.remainingSeconds, true)])
      : TEXT.remainingOff);
    setText('todayTotal', fill(TEXT.todayTotal, [duration(today.totalSeconds)]));
    setText('todayReward', fill(TEXT.todayReward, [duration(today.rewardSeconds)]));
    var period = today.badgePeriod === 'week' ? TEXT.badgeWeek
      : (today.badgePeriod === 'month' ? TEXT.badgeMonth : TEXT.badgeDay);
    setText('todayBadge', fill(TEXT.todayBadge,
      [period, today.badgeReward, today.badgeSuccess]));
    setText('rewardRemaining', fill(TEXT.rewardRemaining,
      [data.reward && data.reward.active
        ? duration(data.reward.remainingSeconds, true) : TEXT.none]));

    if (data.run) {
      setText('todayRun', fill(TEXT.run, [
        clock(data.run.startAt),
        usedText(data.run.startUsed, today.limitMinutes),
        clock(data.run.aliveAt),
        usedText(data.run.aliveUsed, today.limitMinutes)
      ]));
    } else {
      setText('todayRun', TEXT.runNone);
    }
  }

  render();
})(typeof window !== 'undefined' ? window : null);
