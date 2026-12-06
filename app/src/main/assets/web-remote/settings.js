/* 设置页脚本（D-35）：文案在 SETTINGS_TEXT，数据由页面注入。
 * 依赖：settings-cards.js（摘要卡渲染）、schedule.js、app-picker.js、flash.js。
 */


// D-34：设置页 Web 文案集中在这里（页面 TEXT 表）；服务端只返回 code。
window.SETTINGS_TEXT = {
  errors: {
    unknownSection: '未知设置分区，请刷新后重试',
    modeInvalid: '运行模式无效，请刷新后重试',
    unauthorized: '登录已过期，请重新登录'
  },
  apiErrors: {
    ADB_CONFIRM_REQUIRED: '请先勾选确认后再操作',
    ADB_PIN_WRONG: '家长 PIN 错误',
    ADB_PIN_LOCKED: 'PIN 错误次数过多，请稍后重试',
    ADB_RESTORE_FAILED: '已尝试恢复开启但失败，请立刻在系统设置或工厂模式中开启 ADB 调试。',
    ADB_RESTORE_UNSUPPORTED: '该设备固件不支持通过本应用设置 ADB 调试开关，需在系统设置或工厂模式中修改。已自动恢复为开启，避免 ADB 被锁死。',
    ADB_TOGGLE_FAILED: '修改 ADB 调试失败，请查看日志',
    ADB_TCP_UNSUPPORTED: '调试开关已开，但 5555 未监听：当前固件未开启 TCP ADB，无法通过本应用切换。',
    ADB_NOT_OWNER: '修改失败：需要设备所有者权限',
    UPDATE_NOT_OWNER: '需要设备所有者',
    INTERVAL_BAD_PACKAGE: '应用包名无效',
    INTERVAL_APP_MISSING: '应用未安装',
    INTERVAL_SELF: '不能把儿童锁屏自己加入白名单'
  },
  adb: {
    checking: '检测中…',
    listening: '监听中',
    notListening: '未监听',
    restricted: '检测受限',
    switchOn: '开',
    switchOff: '关',
    switchUnknown: '未知',
    portPrefix: '端口：',
    switchPrefix: '；调试开关：',
    tcpUnsupported: '调试开关已开，但 5555 未监听：当前固件未开启 TCP ADB，无法通过本应用切换。',
    statusReadFailed: '状态读取失败：',
    pinRequired: '请输入家长 PIN',
    executing: '正在执行…',
    opFailed: '操作失败：',
    opFailedBare: '操作失败',
    restoredToast: '已自动恢复为开启',
    onToast: 'ADB 已开启',
    offToast: 'ADB 已关闭'
  },
  common: {
    loginExpired: '登录已过期',
    requestFailed: '请求失败',
    readFailed: '读取失败',
    saveFailed: '保存失败',
    saveRetry: '保存失败，请重试',
    saving: '保存中…',
    saved: '已保存',
    networkError: '网络错误',
    unknownError: '未知错误'
  },
  foreground: {
    a11yRequired: '请先在电视上开启无障碍服务，才能读取前台应用',
    noForeground: '当前没有检测到前台应用',
    currentApp: '当前前台应用：',
    packageLabel: '\n包名：',
    alreadyWhitelisted: '\n已在白名单中',
    noLauncher: '\n该应用没有桌面入口，将作为额外白名单加入',
    addConfirm: '\n\n加入间隔锁屏白名单？',
    addFailed: '加入失败',
    addFailedPrefix: '加入失败：',
    readFailedPrefix: '读取失败：'
  },
  update: {
    sameVersionHint: '与当前版本相同，请勾选「允许同版本重装」',
    signatureMismatch: 'APK 签名不一致',
    packageMismatch: '包名不一致',
    downgradeBlocked: '目标版本低于当前版本',
    badApk: 'APK 无法解析',
    notAllowed: '系统不允许安装',
    chooseApk: '请先选择 APK 文件',
    uploading: '正在上传并解析…',
    currentPrefix: '当前：',
    targetPrefix: '目标：',
    packageMismatchNoInstall: '\n包名不一致，不能安装',
    signatureMismatchNoInstall: '\n签名不一致，不能安装',
    sameVersionForce: '\n与当前版本相同，安装需勾选「允许同版本重装」',
    silentInstall: '\n可静默安装',
    confirmOnTv: '\n需要电视上确认安装',
    parseFailed: '解析失败',
    parseFailedPrefix: '解析失败：',
    installing: '正在安装…',
    installFailedPrefix: '安装失败：',
    submittedConfirm: '已提交，请在电视上确认安装',
    installingRefresh: '正在安装，页面稍后会自动刷新…',
    refreshHint: '升级已完成，请点「立即刷新」；若仍打不开，请回到电视打开儿童锁屏。',
  },
  section: {
    loadingHtml: '<p class=hint>加载中…</p>',
    fieldLoadFailed: '字段加载失败，请重试',
    fieldNetworkFailed: '网络错误，字段加载失败',
    unsavedConfirm: '当前分区有未保存修改，确定放弃？',
    fieldNotLoaded: '字段还没加载完成，请稍后重试',
    networkNotSaved: '网络错误，分区未保存'
  },
  mode: {
    choose: '请选择运行模式',
    networkSaveFailed: '网络错误，保存失败'
  },
  cards: {
    open: '设置',
    titles: {
      range: '出题范围',
      interval: '出题间隔',
      daily: '每日限时',
      challenge: '答题挑战',
      online: '在线题库',
      content: '内容限制'
    },
    gradeSuffix: ' 年级',
    noneSelected: '未选择',
    minute: ' 分钟',
    durationMinute: '分钟',
    hour: '小时',
    disabled: '未启用',
    wrongPrefix: '答错后：',
    wrongManual: '任意键',
    wrongDelayPrefix: '延时 ',
    second: ' 秒',
    dailyLimitPrefix: '限制 ',
    watchedPrefix: '已看 ',
    dailyRemainingPrefix: ' · 剩余 ',
    dailyReached: ' · 今日已用完',
    questionSuffix: ' 题',
    rewardPrefix: '奖励 ',
    onlineNoUrl: '已开启 · 未配置地址',
    appBlockPrefix: '应用限制 ',
    on: '开',
    off: '关',
    appCountPrefix: ' · ',
    appCountSuffix: ' 个应用',
    titleBlockPrefix: ' · 标题限制 ',
    keywordPrefix: ' · 关键词 ',
    keywordSet: '已设置',
    keywordNone: '无'
  },
  flash: {
    PIN_CSRF: '页面已过期，请刷新后重试',
    REBOOT_CONFIRM: '请先勾选确认',
    PIN_LOCKED: 'PIN 尝试次数过多，请稍后再试',
    PIN_WRONG: '家长 PIN 错误',
    REBOOT_PIN_WRONG: '家长 PIN 错误，已取消重启',
    REBOOT_UNSUPPORTED: '当前设备不支持远程重启',
    SUBJECT_REQUIRED: '请至少选择一个学科',
    SAVED: '已保存，设置立即生效',
    WARN_APP_BLOCK: '应用使用限制已保存，但缺少无障碍权限，当前不生效；权限恢复后自动生效',
    WARN_TITLE_BLOCK: '标题关键词限制已保存，但缺少无障碍或通知使用权，当前不生效；权限恢复后自动生效',
    PIN_RETRY: '尝试次数过多，请 {0} 秒后重试',
    PIN_INVALID: '新 PIN 必须是 4 位数字',
    PIN_MISMATCH: '两次输入的新 PIN 不一致',
    PIN_SAME: '新 PIN 不能与当前 PIN 相同',
    PIN_DEFAULT_NOT_ALLOWED: '不能使用默认 PIN 1234，请换一个'
  },
  statusCards: {
    appModeDesktop: '桌面应用',
    appModeNormal: '普通应用',
    on: '已开启',
    off: '未开启',
    supported: '支持',
    unsupported: '不支持',
    reasonVersion: '（系统低于 Android 7.0）',
    reasonOwner: '（需要设备所有者权限）',
    lastRebootNone: '上次重启：无',
    lastReboot: '上次重启：{0}{1}',
    rebootError: '失败原因：{0}',
    resultRequested: ' · 请求已发送',
    resultFailed: ' · 重启失败',
    prompt: {
      none: '尚未拉起',
      failed: '拉起失败',
      inline: '内嵌提示',
      activity: '锁屏页拉起',
      notification: '通知兜底'
    },
    service: {
      running: '运行中（最近心跳 {0}）',
      stale: '未运行/心跳过期（最近 {0}）',
      stopped: '未运行（无心跳记录）',
      idle: '当前无需常驻（未锁屏、未计时）'
    },
    battery: {
      ignored: '已忽略（后台更稳）',
      not_ignored: '未忽略（可能被系统清理）',
      unsupported: '系统不支持（Android 6 以下）',
      unknown: '无法读取'
    },
    lastLockNone: '上次锁屏：无',
    lastLock: '上次锁屏：{0} · {1}',
    scheduleToday: '今日：{0}',
    overrideToday: '今日独立覆盖生效中（日程模式未启用）',
    scheduleCurrent: '当前：{0} {1}-{2}',
    scheduleEmpty: '当前空档，按默认{0}',
    scheduleNext: '下一段：{0} {1}-{2}',
    scheduleSlots: '今日时段：{0}',
    scheduleNoSlots: '今天未设置时段，按默认模式',
    scheduleChild: '孩子',
    scheduleParent: '家长',
    scheduleChildPeriod: '孩子时段',
    scheduleParentPeriod: '家长时段',
    dailySummary: '每日限时：{0} · {1}',
    dailyOn: '已开启 {0} · 已用 {1} · 剩余 {2}',
    dailyOff: '未开启',
    challengeSummary: '答题挑战：{0} · {1}',
    challengeOn: '已开启 · {0}题/允许错{1}题 · 奖励{2} · 奖励次数 {3}',
    challengeUnlimited: '不限',
    challengeOff: '未开启',
    sourceIndependent: '独立',
    sourceGlobal: '全局',
    lockError: '上次锁屏失败：{0}',
    surface: {
      shown: '已显示',
      overlay: '悬浮窗覆盖',
      activity: '直接拉起答题页',
      denied: '覆盖被系统拒绝',
      activity_unavailable: '锁屏界面未启动',
      not_shown: '未显示（缺悬浮窗或无障碍）'
    },
    updateCurrent: '当前版本：{0}（{1}）',
    lockErrorText: {
      overlay_denied: '创维系统拒绝悬浮窗',
      accessibility_unavailable: '无障碍服务不可用',
      activity_unavailable: '后台启动锁屏界面被拒绝',
      overlay_exception: '悬浮窗创建异常'
    }
  },
  content: {
    blockedCount: '已受限应用：{0} 个'
  },
  range: {
    primary: '小学', suffix: '年级',
    j1: '初一', j2: '初二', j3: '初三',
    anyEdition: '任意版本',
    noSubjects: '该年级暂无内置学科题库。',
    includePending: '包含待复核题',
    includePendingTip: '默认不包含：孩子标记「这题有问题」的题目，复核完成前不再出现。'
  },
  coverage: {
    bankLabel: '题库数：',
    unit: ' 题',
    quota: '已选 {0} 科，每轮 {1} 题：单轮无法覆盖所有学科，在线取题会自动轮换；可调大解锁题数。',
    status: {
      fallback: '（回退内置题库）',
      fallback_any: '（回退内置题库·同科任意版本）',
      builtin_any: '（内置同科任意版本）',
      same_subject_any: '（同科任意版本）'
    },
    last: {
      online_ok: '上次在线取题：成功',
      online_partial_local: '上次取题：部分学科回退内置题库',
      online_empty_local: '上次在线取题：该范围无题，已回退内置题库',
      online_error_local: '上次在线取题：连接失败，已回退内置题库',
      local_empty: '上次取题：内置题库该范围无题',
      local_ok: '上次取题：使用内置题库'
    },
    empty: '题库该范围无题，需家长 PIN 解锁或补充题库。'
  },
  daily: {
    remainingPrefix: '今日可观看剩余：',
    reached: '（已达上限）',
    off: '今日可观看剩余：未启用',
    totalPrefix: '今日已观看总时长：',
    hour: '小时',
    minute: '分钟'
  },
  sections: {
    range: '出题范围',
    interval: '出题间隔',
    daily: '每日限时',
    challenge: '答题挑战',
    online: '在线题库',
    content: '内容限制'
  }
};
window.settingsErrorText = function (res, fallback) {
  var code = res && res.code;
  var table = window.SETTINGS_TEXT.errors;
  return (code && table[code]) || fallback;
};


/* 摘要卡：数据在 __SECTION_CARDS__，文案在 SETTINGS_TEXT.cards。 */
(function () {
  if (window.SettingsCards) {
    var sectionCardsNode = document.getElementById('sectionCardsData');
  var sectionCards = [];
  if (sectionCardsNode) {
    try { sectionCards = JSON.parse(sectionCardsNode.textContent || '[]') || []; } catch (e) { }
  }
  window.SettingsCards.render(sectionCards, window.SETTINGS_TEXT, document);
  }
})();


// 白名单模式/无障碍警告：片段注入后元素才在浮窗里，用文档级 change 事件即可。
document.addEventListener('change', function (e) {
  if (e.target && e.target.name === 'interval_lock_mode') {
    var s = document.getElementById('intervalWhitelistSection');
    if (s) s.hidden = (e.target.value !== 'whitelist');
    var w = document.getElementById('whitelistA11yWarning');
    if (w) w.hidden = !(e.target.value === 'whitelist' && w.dataset.a11y === '0');
  }
});

(function () {
  // 分区字段模板：六个分区都在打开/改年级时向服务端请求片段，
  // 页面本身只保留摘要卡片，不再隐藏整张分区卡片。
  var SECTIONS = {
    range: {title: SETTINGS_TEXT.sections.range, remote: 'range'},
    interval: {title: SETTINGS_TEXT.sections.interval, remote: 'interval'},
    daily: {title: SETTINGS_TEXT.sections.daily, remote: 'daily'},
    challenge: {title: SETTINGS_TEXT.sections.challenge, remote: 'challenge'},
    online: {title: SETTINGS_TEXT.sections.online, remote: 'online'},
    content: {title: SETTINGS_TEXT.sections.content, remote: 'content'}
  };
  var currentSection = '';
  var openedInputs = [];
  var sectionSaved = false;
  var remoteDirty = false;
  var remoteLoaded = false;
  var remoteSeq = 0;
  var remoteSavedGrade = '';
  function snapshotInputs(root) {
    openedInputs = [];
    var inputs = root.querySelectorAll('input,select,textarea');
    for (var i = 0; i < inputs.length; i++) {
      openedInputs.push({el: inputs[i], value: inputs[i].value, checked: inputs[i].checked});
    }
  }
  function showSectionError(text) {
    var box = document.getElementById('sectionError');
    if (!box) return;
    box.textContent = text || '';
    box.style.display = text ? 'block' : 'none';
  }
  function fill(tpl, values) {
    return tpl.replace(/\{(\d+)\}/g, function (m, i) {
      return values[i] == null ? '' : values[i];
    });
  }

  function durationText(seconds, roundUp) {
    var safe = Math.max(0, seconds || 0);
    var minutes = roundUp ? Math.ceil(safe / 60) : Math.floor(safe / 60);
    var hours = Math.floor(minutes / 60);
    var mins = minutes % 60;
    return hours > 0
      ? (hours + SETTINGS_TEXT.daily.hour + mins + SETTINGS_TEXT.daily.minute)
      : (mins + SETTINGS_TEXT.daily.minute);
  }

  function renderCoverage(body) {
    var box = body.querySelector('#coverageBox');
    var data = body.querySelector('#coverageData');
    if (!box || !data) return;
    var info;
    try { info = JSON.parse(data.textContent || '{}'); } catch (e) { return; }
    box.innerHTML = '';
    var texts = SETTINGS_TEXT.coverage;
    if (info.quota) {
      var quota = document.createElement('p');
      quota.className = 'hint';
      quota.textContent = fill(texts.quota, [info.quota.subjects, info.quota.unlock]);
      box.appendChild(quota);
    }
    var items = info.items || [];
    if (!items.length) return;
    var line = texts.bankLabel;
    for (var i = 0; i < items.length; i++) {
      if (i > 0) line += ' \u00b7 ';
      line += items[i].subject + ' ' + items[i].count + texts.unit;
      var suffix = texts.status[items[i].status];
      if (suffix) line += suffix;
    }
    var p = document.createElement('p');
    p.className = 'hint';
    p.textContent = line;
    box.appendChild(p);
    var lastText = texts.last[info.last];
    if (lastText) {
      var last = document.createElement('p');
      last.className = 'hint';
      last.textContent = lastText;
      box.appendChild(last);
    }
    if (info.empty) {
      var empty = document.createElement('p');
      empty.className = 'hint';
      empty.textContent = texts.empty;
      box.appendChild(empty);
    }
  }

  function renderDaily(body) {
    var status = body.querySelector('#dailyStatus');
    var total = body.querySelector('#dailyTotal');
    if (!status || !total) return;
    var texts = SETTINGS_TEXT.daily;
    if (status.getAttribute('data-enabled') === '1') {
      status.textContent = texts.remainingPrefix
        + durationText(parseInt(status.getAttribute('data-remaining'), 10), true)
        + (status.getAttribute('data-reached') === '1' ? texts.reached : '');
    } else {
      status.textContent = texts.off;
    }
    total.textContent = texts.totalPrefix
      + durationText(parseInt(total.getAttribute('data-total'), 10));
  }

  function gradeLabel(grade) {
    if (grade <= 6) return SETTINGS_TEXT.range.primary + grade + SETTINGS_TEXT.range.suffix;
    if (grade === 7) return SETTINGS_TEXT.range.j1;
    if (grade === 8) return SETTINGS_TEXT.range.j2;
    if (grade === 9) return SETTINGS_TEXT.range.j3;
    return grade + SETTINGS_TEXT.range.suffix;
  }

  function renderRange(body) {
    var node = body.querySelector('#rangeData');
    if (!node) return;
    var data;
    try { data = JSON.parse(node.textContent || '{}'); } catch (e) { return; }
    var includeCb = body.querySelector('input[name=include_review_pending]');
    if (includeCb) includeCb.checked = !!data.include_review_pending;
    var includeLabel = body.querySelector('#includeReviewPendingLabel');
    if (includeLabel) includeLabel.textContent = SETTINGS_TEXT.range.includePending;
    var includeTip = body.querySelector('#includeReviewPendingTip');
    if (includeTip) includeTip.textContent = SETTINGS_TEXT.range.includePendingTip;
    var select = body.querySelector('select[name=grade]');
    if (select) {
      select.innerHTML = '';
      for (var g = 1; g <= 9; g++) {
        var option = document.createElement('option');
        option.value = g;
        option.textContent = gradeLabel(g);
        select.appendChild(option);
      }
      select.value = String(data.grade || 1);
    }
    var box = body.querySelector('#subjectRows');
    if (!box) return;
    box.innerHTML = '';
    var subjects = data.subjects || [];
    if (!subjects.length) {
      var empty = document.createElement('p');
      empty.className = 'hint';
      empty.textContent = SETTINGS_TEXT.range.noSubjects;
      box.appendChild(empty);
      return;
    }
    for (var i = 0; i < subjects.length; i++) {
      var subject = subjects[i];
      var row = document.createElement('div');
      row.className = 'subject';
      var label = document.createElement('label');
      var cb = document.createElement('input');
      cb.type = 'checkbox';
      cb.name = 'sub' + i;
      cb.value = '1';
      cb.checked = !!subject.selected;
      label.appendChild(cb);
      label.appendChild(document.createTextNode(' ' + subject.name));
      row.appendChild(label);
      var ed = document.createElement('select');
      ed.name = 'ed' + i;
      var any = document.createElement('option');
      any.value = '';
      any.textContent = SETTINGS_TEXT.range.anyEdition;
      ed.appendChild(any);
      var editions = subject.editions || [];
      for (var e = 0; e < editions.length; e++) {
        var opt = document.createElement('option');
        opt.value = editions[e];
        opt.textContent = editions[e];
        opt.selected = editions[e] === subject.edition;
        ed.appendChild(opt);
      }
      row.appendChild(ed);
      box.appendChild(row);
    }
  }

  function renderInterval(body) {
    var node = body.querySelector('#intervalData');
    if (!node) return;
    var data;
    try { data = JSON.parse(node.textContent || '{}'); } catch (e) { return; }
    var mode = body.querySelector('select[name=interval_lock_mode]');
    if (mode) mode.value = data.mode || 'all';
    var section = body.querySelector('#intervalWhitelistSection');
    if (section) section.hidden = !data.whitelist;
    var warning = body.querySelector('#whitelistA11yWarning');
    if (warning) warning.hidden = !(data.whitelist && !data.a11y);
    var radios = body.querySelectorAll('input[name=wrong]');
    for (var i = 0; i < radios.length; i++) {
      radios[i].checked = (radios[i].value === 'delay') === !!data.wrongDelay;
    }
    var box = body.querySelector('#intervalApps');
    if (!box) return;
    box.innerHTML = '';
    var apps = data.apps || [];
    for (var a = 0; a < apps.length; a++) {
      var app = apps[a];
      var label = document.createElement('label');
      label.setAttribute('data-name', (app.label + ' ' + app.pkg).toLowerCase());
      label.className = 'app-list-row';
      var cb = document.createElement('input');
      cb.type = 'checkbox';
      cb.name = 'intervalapp_' + app.pkg;
      cb.value = '1';
      cb.checked = !!app.selected;
      label.appendChild(cb);
      label.appendChild(document.createTextNode(' '));
      var img = document.createElement('img');
      img.src = '/app-icon?pkg=' + encodeURIComponent(app.pkg) + '&v=' + (app.version || 0);
      img.loading = 'lazy';
      img.className = 'app-list-icon';
      label.appendChild(img);
      label.appendChild(document.createTextNode(' ' + app.label));
      box.appendChild(label);
    }
    if (window.AppPicker && window.AppPicker.prepare) window.AppPicker.prepare();
  }

  function renderChallenge(body) {
    var node = body.querySelector('#challengeData');
    if (!node) return;
    var data;
    try { data = JSON.parse(node.textContent || '{}'); } catch (e) { return; }
    function val(name, value) {
      var el = body.querySelector('[name=' + name + ']');
      if (el) el.value = value;
    }
    function check(name, on) {
      var el = body.querySelector('[name=' + name + ']');
      if (el) el.checked = !!on;
    }
    val('reward_hour', Math.floor((data.rewardMinutes || 0) / 60));
    val('reward_min', (data.rewardMinutes || 0) % 60);
    check('challenge_on', data.enabled);
    val('challenge_questions', data.questions);
    val('challenge_max_wrong', data.maxWrong);
    check('challenge_reward_limit_enabled', data.rewardLimitEnabled);
    val('challenge_reward_limit', data.rewardLimit);
    var period = body.querySelector('[name=badge_period]');
    if (period) period.value = data.badgePeriod || 'day';
    check('challenge_badge_visible', data.badgeVisible);
  }

  function renderOnline(body) {
    var node = body.querySelector('#onlineData');
    if (!node) return;
    var data;
    try { data = JSON.parse(node.textContent || '{}'); } catch (e) { return; }
    var on = body.querySelector('[name=online]');
    if (on) on.checked = !!data.enabled;
    var url = body.querySelector('[name=server_url]');
    if (url) url.value = data.url || '';
    var child = body.querySelector('[name=child_id]');
    if (child) child.value = data.childId || '';
  }

  function renderAppList(box, apps, prefix) {
    box.innerHTML = '';
    for (var i = 0; i < apps.length; i++) {
      var app = apps[i];
      var label = document.createElement('label');
      label.setAttribute('data-name', (app.label + ' ' + app.pkg).toLowerCase());
      label.className = 'app-list-row';
      var cb = document.createElement('input');
      cb.type = 'checkbox';
      cb.name = prefix + app.pkg;
      cb.value = '1';
      cb.checked = !!app.selected;
      label.appendChild(cb);
      label.appendChild(document.createTextNode(' '));
      var img = document.createElement('img');
      img.src = '/app-icon?pkg=' + encodeURIComponent(app.pkg) + '&v=' + (app.version || 0);
      img.loading = 'lazy';
      img.className = 'app-list-icon';
      label.appendChild(img);
      label.appendChild(document.createTextNode(' ' + app.label));
      box.appendChild(label);
    }
  }

  function renderContent(body) {
    var node = body.querySelector('#contentData');
    if (!node) return;
    var data;
    try { data = JSON.parse(node.textContent || '{}'); } catch (e) { return; }
    var appBlock = body.querySelector('[name=app_block]');
    if (appBlock) appBlock.checked = !!data.appBlock;
    var titleBlock = body.querySelector('[name=title_block]');
    if (titleBlock) titleBlock.checked = !!data.titleBlock;
    var count = body.querySelector('#blockedCount');
    if (count) count.textContent = fill(SETTINGS_TEXT.content.blockedCount,
      [data.blockedCount == null ? (data.blocked || []).length : data.blockedCount]);
    var appWarn = body.querySelector('#appBlockWarning');
    if (appWarn) appWarn.hidden = !(data.appBlock && !data.a11y);
    var titleWarn = body.querySelector('#titleBlockWarning');
    if (titleWarn) titleWarn.hidden = !(data.titleBlock && (!data.a11y || !data.notificationAccess));
    var keywords = body.querySelector('[name=title_keywords]');
    if (keywords) keywords.value = data.titleKeywords || '';
    var blockedBox = body.querySelector('#blockedApps');
    if (blockedBox) renderAppList(blockedBox, data.blocked || [], 'blocked_');
    var titleBox = body.querySelector('#titleApps');
    if (titleBox) renderAppList(titleBox, data.titleApps || [], 'titleapp_');
    var home = body.querySelector('[name=custom_home_pkg]');
    if (home) {
      home.innerHTML = '';
      var def = document.createElement('option');
      def.value = '';
      def.textContent = '使用系统默认桌面';
      home.appendChild(def);
      var options = data.homeOptions || [];
      for (var i = 0; i < options.length; i++) {
        var opt = document.createElement('option');
        opt.value = options[i].pkg;
        opt.textContent = options[i].label + ' (' + options[i].pkg + ')';
        home.appendChild(opt);
      }
      if (data.customHome) {
        var found = false;
        for (var j = 0; j < home.options.length; j++) {
          if (home.options[j].value === data.customHome) found = true;
        }
        if (!found) {
          var extra = document.createElement('option');
          extra.value = data.customHome;
          extra.textContent = data.customHome;
          home.appendChild(extra);
        }
        home.value = data.customHome;
      }
    }
    if (window.AppPicker && window.AppPicker.prepare) window.AppPicker.prepare();
  }

  function renderSectionData(body) {
    renderRange(body);
    renderInterval(body);
    renderChallenge(body);
    renderOnline(body);
    renderContent(body);
    renderCoverage(body);
    renderDaily(body);
  }

  function clock(ms) {
    if (!ms) return '-';
    var d = new Date(ms);
    function pad(n) { return n < 10 ? '0' + n : '' + n; }
    return pad(d.getMonth() + 1) + '-' + pad(d.getDate()) + ' '
      + pad(d.getHours()) + ':' + pad(d.getMinutes());
  }

  function cardText(id, value) {
    var el = document.getElementById(id);
    if (el) el.textContent = value == null ? '' : value;
  }

  function cardShow(id, visible) {
    var el = document.getElementById(id);
    if (!el) return;
    if (visible) el.removeAttribute('hidden');
    else el.setAttribute('hidden', 'hidden');
  }

  function cardStatus(id, value, tone) {
    var el = document.getElementById(id);
    if (!el) return;
    el.textContent = value == null ? '' : value;
    el.className = tone ? 'status-' + tone : '';
  }

  function renderAppMode() {
    var node = document.getElementById('appModeData');
    var box = document.getElementById('desktopApps');
    if (!node || !box) return;
    var data;
    try { data = JSON.parse(node.textContent || '{}'); } catch (e) { return; }
    var state = document.getElementById('appModeValue');
    if (state) {
      state.textContent = data.desktop ? SETTINGS_TEXT.statusCards.appModeDesktop
        : SETTINGS_TEXT.statusCards.appModeNormal;
      state.className = data.desktop ? 'status-ok' : 'status-idle';
    }
    var detail = document.getElementById('appModeDetail');
    if (detail) detail.hidden = !data.desktop;
    if (!data.desktop) return;
    box.innerHTML = '';
    var apps = data.apps || [];
    for (var i = 0; i < apps.length; i++) {
      var app = apps[i];
      var label = document.createElement('label');
      label.setAttribute('data-name', (app.label + ' ' + app.pkg).toLowerCase());
      var cb = document.createElement('input');
      cb.type = 'checkbox';
      cb.name = 'deskapp_' + app.pkg;
      cb.value = '1';
      cb.checked = !!app.selected;
      label.appendChild(cb);
      label.appendChild(document.createTextNode(' '));
      var img = document.createElement('img');
      img.src = '/app-icon?pkg=' + encodeURIComponent(app.pkg) + '&v=' + (app.version || 0);
      img.loading = 'lazy';
      img.className = 'app-list-icon';
      label.appendChild(img);
      label.appendChild(document.createTextNode(' ' + app.label));
      box.appendChild(label);
    }
    if (window.AppPicker && window.AppPicker.prepare) window.AppPicker.prepare();
  }

  function renderScheduleSummary(data) {
    var box = document.getElementById('scheduleTodaySummary');
    if (!box) return;
    var s = data.schedule;
    if (!s) {
      box.hidden = true;
      box.textContent = '';
      return;
    }
    var scheduled = data.mode === 'schedule';
    var daily = s.daily || {};
    var challenge = s.challenge || {};
    var dailyOverride = !!daily.independent;
    var challengeOverride = !!challenge.independent;
    // 非日程模式：只有今天存在独立覆盖时才提示（D-41），否则保持隐藏
    if (!scheduled && !dailyOverride && !challengeOverride) {
      box.hidden = true;
      box.textContent = '';
      return;
    }
    var t = SETTINGS_TEXT.statusCards;
    var dayNames = {mon: '周一', tue: '周二', wed: '周三', thu: '周四',
                    fri: '周五', sat: '周六', sun: '周日'};
    var modeName = function (mode) {
      return mode === 'child' ? t.scheduleChildPeriod : t.scheduleParentPeriod;
    };
    var source = function (independent) {
      return independent ? t.sourceIndependent : t.sourceGlobal;
    };
    var dailyLine = function () {
      if (!daily.enabled) {
        return fill(t.dailySummary, [source(dailyOverride), t.dailyOff]);
      }
      return fill(t.dailySummary, [source(dailyOverride),
        fill(t.dailyOn, [durationText((daily.minutes || 0) * 60),
          durationText(daily.usedSeconds || 0), durationText(daily.remainingSeconds || 0, true)])]);
    };
    var challengeLine = function () {
      if (!challenge.enabled) {
        return fill(t.challengeSummary, [source(challengeOverride), t.challengeOff]);
      }
      var limit = challenge.rewardLimitEnabled
        ? (challenge.rewardsUsed || 0) + '/' + challenge.rewardLimit
        : t.challengeUnlimited;
      return fill(t.challengeSummary, [source(challengeOverride),
        fill(t.challengeOn, [challenge.questions, challenge.maxWrong,
          durationText((challenge.rewardMinutes || 0) * 60), limit])]);
    };
    var lines = [];
    if (scheduled) {
      lines.push(fill(t.scheduleToday, [dayNames[s.dayKey] || s.dayKey || '']));
      var current = s.current;
      if (current) {
        lines.push(fill(t.scheduleCurrent, [modeName(current.mode), current.start, current.end]));
      } else {
        var fallback = s.effectiveMode === 'child' ? t.scheduleChild : t.scheduleParent;
        lines.push(fill(t.scheduleEmpty, [fallback]));
      }
      if (s.next) {
        lines.push(fill(t.scheduleNext, [modeName(s.next.mode), s.next.start, s.next.end]));
      }
      var slots = s.slots || [];
      if (slots.length) {
        lines.push(fill(t.scheduleSlots, [slots.map(function (slot) {
          return slot.start + '-' + slot.end + ' ' + modeName(slot.mode);
        }).join(' · ')]));
      } else {
        lines.push(t.scheduleNoSlots);
      }
      lines.push(dailyLine());
      lines.push(challengeLine());
    } else {
      lines.push(t.overrideToday);
      if (dailyOverride) lines.push(dailyLine());
      if (challengeOverride) lines.push(challengeLine());
    }
    box.textContent = lines.join('\n');
    box.hidden = false;
  }

  function renderCards() {
    var node = document.getElementById('cardsData');
    if (!node) return;
    var data;
    try { data = JSON.parse(node.textContent || '{}'); } catch (e) { return; }
    var t = SETTINGS_TEXT.statusCards;
    var mode = data.mode || '';
    var modeIds = {child: 'modeChild', parent: 'modeParent', schedule: 'modeSchedule'};
    for (var key in modeIds) {
      if (!Object.prototype.hasOwnProperty.call(modeIds, key)) continue;
      var radio = document.getElementById(modeIds[key]);
      if (radio) radio.checked = (key === mode);
    }
    renderScheduleSummary(data);
    var version = document.getElementById('updateCurrentVersion');
    if (version) {
      version.textContent = fill(t.updateCurrent,
        [data.versionName || '', data.versionCode || 0]);
    }
    var upgrade = document.getElementById('lastUpgrade');
    if (upgrade) {
      if (data.lastUpgrade) {
        upgrade.textContent = data.lastUpgrade;
        upgrade.hidden = false;
      } else {
        upgrade.hidden = true;
      }
    }
    renderAppMode();
    var onOff = function (v) { return v ? t.on : t.off; };

    var d = data.device || {};
    cardText('deviceAndroid', d.android);
    cardStatus('deviceRebootState', d.rebootSupported ? t.supported : t.unsupported, d.rebootSupported ? 'ok' : 'bad');
    cardText('deviceRebootReason', d.rebootSupported ? ''
      : (d.rebootReason === 'version' ? t.reasonVersion : t.reasonOwner));
    var reboot = d.lastReboot;
    if (!reboot) {
      cardText('lastRebootLine', t.lastRebootNone);
    } else {
      var suffix = reboot.source ? ' \u00b7 ' + reboot.source : '';
      if (reboot.result === 'requested') suffix += t.resultRequested;
      else if (reboot.result === 'failed') suffix += t.resultFailed;
      cardText('lastRebootLine', fill(t.lastReboot, [clock(reboot.at), suffix]));
      cardText('lastRebootError', reboot.error ? fill(t.rebootError, [reboot.error]) : '');
      cardShow('lastRebootError', !!reboot.error);
    }
    cardStatus('deviceAdbState', d.owner ? t.supported : t.unsupported, d.owner ? 'ok' : 'bad');
    cardText('deviceAdbReason', d.owner ? '' : t.reasonOwner);
    cardStatus('deviceUpdateState', d.owner ? t.supported : t.unsupported, d.owner ? 'ok' : 'bad');
    cardText('deviceUpdateReason', d.owner ? '' : t.reasonOwner);
    cardShow('btnReboot', !!d.rebootSupported);
    cardShow('rebootHint', !!d.rebootSupported);
    cardShow('btnAdb', !!d.owner);
    cardShow('btnUpdate', !!d.owner);

    var p = data.permissions || {};
    cardStatus('permAccessibility', onOff(p.accessibility), p.accessibility ? 'ok' : 'bad');
    cardStatus('permOverlay', onOff(p.overlay), p.overlay ? 'ok' : 'bad');
    cardShow('permFullScreenRow', p.fullScreen !== null && p.fullScreen !== undefined);
    cardStatus('permFullScreen', onOff(p.fullScreen), p.fullScreen ? 'ok' : 'bad');
    cardStatus('permNotifications', onOff(p.notifications), p.notifications ? 'ok' : 'bad');
    cardText('permLastPrompt', t.prompt[p.lastPrompt] || '');
    cardStatus('permNotificationAccess', onOff(p.notificationAccess), p.notificationAccess ? 'ok' : 'bad');
    cardStatus('permDeviceOwner', onOff(p.deviceOwner), p.deviceOwner ? 'ok' : 'bad');
    cardStatus('permProfileOwner', onOff(p.profileOwner), p.profileOwner ? 'ok' : 'bad');
    cardStatus('permUninstallBlock', onOff(p.uninstallBlocked), p.uninstallBlocked ? 'ok' : 'bad');

    var g = data.diagnostics || {};
    var service = g.service || {};
    var serviceTpl = t.service[service.state];
    cardStatus('diagnosticService', serviceTpl
      ? fill(serviceTpl, [clock(service.heartbeat)]) : '',
      service.state === 'running' ? 'ok' : (service.state === 'idle' ? 'idle' : 'bad'));
    cardStatus('diagnosticBattery', t.battery[g.battery] || '',
      (g.battery === 'ignored' || g.battery === 'unsupported') ? 'ok' : 'bad');
    var lock = g.lastLock;
    if (!lock) {
      cardText('lastLockLine', t.lastLockNone);
    } else {
      cardText('lastLockLine', fill(t.lastLock,
        [clock(lock.at), t.surface[lock.surface] || '']));
    }
    cardText('lockErrorLine', g.lockError
      ? fill(t.lockError, [t.lockErrorText[g.lockError] || g.lockError]) : '');
    cardShow('lockErrorLine', !!g.lockError);
  }

  renderCards();

  function loadRemoteSection(name, grade) {
    var body = document.getElementById('sectionBody');
    var seq = ++remoteSeq;
    var url = '/settings/section/' + encodeURIComponent(name);
    if (grade) url += '?grade=' + encodeURIComponent(grade);
    var xhr = new XMLHttpRequest();
    xhr.open('GET', url, true);
    xhr.onload = function () {
      if (seq !== remoteSeq) return;
      if (xhr.status !== 200) {
        remoteLoaded = false;
        body.innerHTML = '';
        showSectionError(SETTINGS_TEXT.section.fieldLoadFailed);
        return;
      }
      body.innerHTML = xhr.responseText;
      remoteLoaded = true;
      renderSectionData(body);
      snapshotInputs(body);
      showSectionError('');
      if (window.AppPicker && window.AppPicker.prepare) window.AppPicker.prepare();
      var sel = body.querySelector('select[name=grade]');
      if (sel) {
        // 记住打开时的年级：切回原年级不算未保存修改。
        if (!remoteSavedGrade) remoteSavedGrade = sel.value;
        remoteDirty = (sel.value !== remoteSavedGrade);
        sel.focus();
      }
    };
    xhr.onerror = function () {
      if (seq !== remoteSeq) return;
      remoteLoaded = false;
      body.innerHTML = '';
      showSectionError(SETTINGS_TEXT.section.fieldNetworkFailed);
    };
    xhr.send();
  }
  function openSection(key) {
    var conf = SECTIONS[key];
    if (!conf) return;
    var body = document.getElementById('sectionBody');
    body.innerHTML = '';
    currentSection = key;
    remoteDirty = false;
    remoteLoaded = false;
    remoteSavedGrade = '';
    remoteSeq++;
    document.getElementById('sectionTitle').textContent = conf.title;
    showSectionError('');
    sectionSaved = false;
    openedInputs = [];
    body.innerHTML = SETTINGS_TEXT.section.loadingHtml;
    document.getElementById('sectionModal').classList.add('open');
    loadRemoteSection(conf.remote, '');
  }
  window.openSectionModal = openSection;
  function sectionDirty() {
    if (remoteDirty) return true;
    for (var i = 0; i < openedInputs.length; i++) {
      var item = openedInputs[i], el = item.el;
      if (el.type === 'checkbox' || el.type === 'radio') {
        if (el.checked !== item.checked) return true;
      } else if (el.value !== item.value) {
        return true;
      }
    }
    return false;
  }
  window.closeSectionModal = function () {
    if (!sectionSaved && sectionDirty() && !confirm(SETTINGS_TEXT.section.unsavedConfirm)) return;
    var body = document.getElementById('sectionBody');
    remoteSeq++;
    // 服务端片段：关闭即丢弃，不留在页面上。
    body.innerHTML = '';
    openedInputs = [];
    remoteDirty = false;
    remoteLoaded = false;
    remoteSavedGrade = '';
    if (window.AppPicker && window.AppPicker.refreshCounts) window.AppPicker.refreshCounts();
    document.getElementById('sectionModal').classList.remove('open');
  };
  function collectSection() {
    var body = document.getElementById('sectionBody');
    var els = body.querySelectorAll('input,select,textarea');
    var parts = [];
    for (var i = 0; i < els.length; i++) {
      var el = els[i];
      if (!el.name || el.disabled) continue;
      var type = (el.type || '').toLowerCase();
      if ((type === 'checkbox' || type === 'radio') && !el.checked) continue;
      if (type === 'submit' || type === 'button' || type === 'file') continue;
      parts.push(encodeURIComponent(el.name) + '=' + encodeURIComponent(el.value || ''));
    }
    var csrf = document.querySelector('form[action="/save"] input[name=csrf]');
    parts.push('section=' + encodeURIComponent(currentSection));
    parts.push('csrf=' + encodeURIComponent(csrf ? csrf.value : ''));
    return parts.join('&');
  }
  window.saveSectionModal = function () {
    showSectionError('');
    var conf = SECTIONS[currentSection] || {};
    if (!conf.remote || !remoteLoaded) {
      showSectionError(SETTINGS_TEXT.section.fieldNotLoaded);
      return;
    }
    var xhr = new XMLHttpRequest();
    // 分区独立保存：POST /settings/section/<分区>，只写该分区字段。
    xhr.open('POST', '/settings/section/' + encodeURIComponent(conf.remote), true);
    xhr.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded');
    xhr.setRequestHeader('X-Requested-With', 'XMLHttpRequest');
    xhr.onload = function () {
      var res = null;
      try { res = JSON.parse(xhr.responseText); } catch (e) {}
      if (xhr.status === 200 && res && res.ok) {
        sectionSaved = true;
        closeSectionModal();
        location.reload();
      } else {
        showSectionError(window.settingsErrorText(res, SETTINGS_TEXT.common.saveRetry));
      }
    };
    xhr.onerror = function () {
      showSectionError(SETTINGS_TEXT.section.networkNotSaved);
    };
    xhr.send(collectSection());
  };
  document.getElementById('sectionBody').addEventListener('change', function (e) {
    if (!e.target || e.target.name !== 'grade') return;
    var conf = SECTIONS[currentSection];
    if (!conf || !conf.remote) return;
    // 片段按新年级重新生成，是否算未保存由加载结果里的年级判定。
    loadRemoteSection(conf.remote, e.target.value);
  });
  var sectionButtons = document.querySelectorAll('[data-section]');
  for (var bi = 0; bi < sectionButtons.length; bi++) {
    (function (btn) {
      btn.addEventListener('click', function () { openSection(btn.getAttribute('data-section')); });
    })(sectionButtons[bi]);
  }
  document.getElementById('sectionModal').addEventListener('click', function (e) {
    if (e.target === this) closeSectionModal();
  });
  var mainForm = document.querySelector('form[action="/save"]');
  if (mainForm) mainForm.addEventListener('submit', function (e) { e.preventDefault(); });
})();

(function () {
  var btn = document.getElementById('modeSaveBtn');
  if (!btn) return;
  btn.addEventListener('click', function () {
    var checked = document.querySelector('input[name=mode]:checked');
    var msg = document.getElementById('modeSaveMsg');
    if (!checked) { if (msg) msg.textContent = SETTINGS_TEXT.mode.choose; return; }
    btn.disabled = true;
    if (msg) msg.textContent = SETTINGS_TEXT.common.saving;
    var xhr = new XMLHttpRequest();
    xhr.open('POST', '/settings/mode', true);
    xhr.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded');
    xhr.setRequestHeader('X-Requested-With', 'XMLHttpRequest');
    xhr.onload = function () {
      var res = null;
      try { res = JSON.parse(xhr.responseText); } catch (e) {}
      if (xhr.status === 200 && res && res.ok) {
        if (msg) msg.textContent = SETTINGS_TEXT.common.saved;
        location.reload();
      } else {
        btn.disabled = false;
        if (msg) msg.textContent = window.settingsErrorText(res, SETTINGS_TEXT.common.saveFailed);
      }
    };
    xhr.onerror = function () {
      btn.disabled = false;
      if (msg) msg.textContent = SETTINGS_TEXT.mode.networkSaveFailed;
    };
    var csrf = document.querySelector('form[action="/save"] input[name=csrf]');
    xhr.send('mode=' + encodeURIComponent(checked.value)
      + '&csrf=' + encodeURIComponent(csrf ? csrf.value : ''));
  });
})();

(function () {
  var btn = document.getElementById('saveDesktopApps');
  if (!btn) return;
  btn.addEventListener('click', function () {
    var src = document.getElementById('desktopApps');
    if (!src) return;
    var boxes = src.querySelectorAll('input[type=checkbox]');
    var packages = [];
    for (var i = 0; i < boxes.length; i++) {
      if (!boxes[i].checked) continue;
      var name = boxes[i].name || '';
      var idx = name.indexOf('_');
      if (idx >= 0) packages.push(name.slice(idx + 1));
    }
    var msg = document.getElementById('desktopAppsMsg');
    btn.disabled = true; if (msg) msg.textContent = SETTINGS_TEXT.common.saving;
    var csrf = document.querySelector('form[action="/save"] input[name=csrf]');
    var xhr = new XMLHttpRequest();
    xhr.open('POST', '/api/app/settings/apps', true);
    xhr.setRequestHeader('Content-Type', 'application/json');
    xhr.setRequestHeader('X-CSRF-Token', csrf ? csrf.value : '');
    xhr.onload = function () {
      var res = null; try { res = JSON.parse(xhr.responseText); } catch (e) {}
      btn.disabled = false;
      if (xhr.status === 200 && res && res.ok) {
        if (msg) msg.textContent = SETTINGS_TEXT.common.saved;
      } else {
        if (msg) msg.textContent = (res && res.error) ? res.error : SETTINGS_TEXT.common.saveFailed;
      }
    };
    xhr.onerror = function () { btn.disabled = false; if (msg) msg.textContent = SETTINGS_TEXT.common.networkError; };
    xhr.send(JSON.stringify({kind: 'desktop', packages: packages}));
  });
})();

function openPinModal() {
  document.getElementById('pinModal').classList.add('open');
  var first = document.querySelector('#pinModal input[name=current_pin]');
  if (first) first.focus();
}
function closePinModal() { document.getElementById('pinModal').classList.remove('open'); }
function openRebootModal() {
  document.getElementById('rebootModal').classList.add('open');
  var first = document.querySelector('#rebootModal input[name=pin]');
  if (first) first.focus();
}
function closeRebootModal() {
  var m = document.getElementById('rebootModal');
  m.classList.remove('open');
  var c = document.getElementById('rebootConfirm');
  var b = document.getElementById('rebootSubmit');
  if (c) c.checked = false;
  if (b) b.disabled = true;
}

var adbBlocked = false;

function adbToggleButtons() {
  var ok = document.getElementById('adbConfirm').checked && !adbBlocked;
  document.getElementById('adbOn').disabled = !ok;
  document.getElementById('adbOff').disabled = !ok;
}

function openAdbModal() {
  document.getElementById('adbModal').classList.add('open');
  document.getElementById('adbPin').value = '';
  document.getElementById('adbConfirm').checked = false;
  adbToggleButtons();
  var s = document.getElementById('adbStatus');
  adbBlocked = false;
  s.style.color = '';
  s.textContent = SETTINGS_TEXT.adb.checking;
  fetch('/api/app/adb/status', {cache: 'no-store'}).then(function (r) {
    if (!r.ok) throw new Error('unauthorized');
    return r.json();
  }).then(function (j) {
    if (!j.ok) throw new Error(apiErrorText(j.code || j.error));
    var port = j.listening === true ? SETTINGS_TEXT.adb.listening : (j.listening === false ? SETTINGS_TEXT.adb.notListening : SETTINGS_TEXT.adb.restricted);
    var sw = j.enabled === 1 ? SETTINGS_TEXT.adb.switchOn : (j.enabled === 0 ? SETTINGS_TEXT.adb.switchOff : SETTINGS_TEXT.adb.switchUnknown);
    adbBlocked = j.tcpUnsupported === true;
    s.textContent = adbBlocked ? SETTINGS_TEXT.adb.tcpUnsupported
      : SETTINGS_TEXT.adb.portPrefix + port + SETTINGS_TEXT.adb.switchPrefix + sw;
    adbToggleButtons();
  }).catch(function (e) {
    s.textContent = SETTINGS_TEXT.adb.statusReadFailed + e.message;
  });
}

function closeAdbModal() {
  var m = document.getElementById('adbModal');
  m.classList.remove('open');
  document.getElementById('adbConfirm').checked = false;
  adbBlocked = false;
  adbToggleButtons();
}

function addForegroundApp() {
  fetch('/api/app/foreground-app', {cache: 'no-store'}).then(function (r) {
    if (r.status === 401) throw new Error(SETTINGS_TEXT.common.loginExpired);
    return r.json();
  }).then(function (j) {
    if (!j.ok) throw new Error(j.error || SETTINGS_TEXT.common.readFailed);
    if (j.a11y !== 1) { alert(SETTINGS_TEXT.foreground.a11yRequired); return; }
    if (!j.pkg) { alert(SETTINGS_TEXT.foreground.noForeground); return; }
    var msg = SETTINGS_TEXT.foreground.currentApp + (j.label || j.pkg) + SETTINGS_TEXT.foreground.packageLabel + j.pkg;
    if (j.whitelisted) { alert(msg + SETTINGS_TEXT.foreground.alreadyWhitelisted); return; }
    if (!j.enumerable) msg += SETTINGS_TEXT.foreground.noLauncher;
    if (!confirm(msg + SETTINGS_TEXT.foreground.addConfirm)) return;
    var csrfInput = document.querySelector('form[action="/save"] input[name=csrf]');
    var csrf = csrfInput ? csrfInput.value : '';
    fetch('/api/app/settings/interval-whitelist', {
      method: 'POST',
      headers: {'Content-Type': 'application/json', 'X-CSRF-Token': csrf},
      body: JSON.stringify({action: 'add', pkg: j.pkg})
    }).then(function (r) {
      return r.json().catch(function () { return {ok: false, error: SETTINGS_TEXT.common.requestFailed}; });
    }).then(function (k) {
      if (!k.ok) throw new Error(apiErrorText(k.code || k.error));
      location.reload();
    }).catch(function (e) { alert(SETTINGS_TEXT.foreground.addFailedPrefix + e.message); });
  }).catch(function (e) { alert(SETTINGS_TEXT.foreground.readFailedPrefix + e.message); });
}

var updateReady = false;
var updateTimer = null;
var updatePolling = false;
var updatePollStartedAt = 0;
var UPDATE_POLL_INTERVAL_MS = 3000;
var UPDATE_POLL_MAX_MS = 60000;
var UPDATE_POLL_REQUEST_TIMEOUT_MS = 5000;

var updateRefreshBtn = document.getElementById('updateRefresh');
if (updateRefreshBtn) updateRefreshBtn.addEventListener('click', function () { location.reload(); });
document.addEventListener('visibilitychange', function () {
  if (!document.hidden && updatePolling) pollUpdateHealth();
});

function openUpdateModal() {
  updateReady = false;
  stopUpdatePolling();
  var refresh = document.getElementById('updateRefresh');
  if (refresh) refresh.hidden = true;
  var m = document.getElementById('updateModal');
  m.classList.add('open');
  document.getElementById('updateFile').value = '';
  document.getElementById('updateForce').checked = false;
  document.getElementById('updateStatus').textContent = '';
  document.getElementById('updateInstall').disabled = true;
}

function closeUpdateModal() {
  var m = document.getElementById('updateModal');
  if (m) m.classList.remove('open');
  stopUpdatePolling();
  var refresh = document.getElementById('updateRefresh');
  if (refresh) refresh.hidden = true;
}

function updateCsrf() {
  var input = document.querySelector('form[action="/save"] input[name=csrf]');
  return input ? input.value : '';
}

function apiErrorText(code) {
  if (code && SETTINGS_TEXT.apiErrors[code]) return SETTINGS_TEXT.apiErrors[code];
  return code || SETTINGS_TEXT.common.unknownError;
}

function updateErrorText(code) {
  var map = {
    SAME_VERSION: SETTINGS_TEXT.update.sameVersionHint,
    SIGNATURE_MISMATCH: SETTINGS_TEXT.update.signatureMismatch,
    PACKAGE_MISMATCH: SETTINGS_TEXT.update.packageMismatch,
    DOWNGRADE_BLOCKED: SETTINGS_TEXT.update.downgradeBlocked,
    BAD_APK: SETTINGS_TEXT.update.badApk,
    SAVE_FAILED: SETTINGS_TEXT.common.saveFailed,
    NOT_ALLOWED: SETTINGS_TEXT.update.notAllowed,
    UPDATE_NOT_OWNER: SETTINGS_TEXT.apiErrors.UPDATE_NOT_OWNER
  };
  return map[code] || code || SETTINGS_TEXT.common.unknownError;
}

function updateInspect() {
  var file = document.getElementById('updateFile').files[0];
  var s = document.getElementById('updateStatus');
  if (!file) { s.textContent = SETTINGS_TEXT.update.chooseApk; return; }
  s.textContent = SETTINGS_TEXT.update.uploading;
  updateReady = false;
  document.getElementById('updateInstall').disabled = true;
  fetch('/api/app/update/inspect?name=' + encodeURIComponent(file.name), {
    method: 'POST',
    headers: {'Content-Type': 'application/octet-stream', 'X-CSRF-Token': updateCsrf()},
    body: file
  }).then(function (r) { return r.json().catch(function () { return {ok: false, error: SETTINGS_TEXT.common.requestFailed}; }); })
    .then(function (j) {
      if (!j.ok) throw new Error(apiErrorText(j.code || j.error));
      var msg = SETTINGS_TEXT.update.currentPrefix + j.currentVersionName + '（' + j.currentVersionCode + '）\n'
        + SETTINGS_TEXT.update.targetPrefix + j.versionName + '（' + j.versionCode + '）';
      if (!j.packageOk) { s.textContent = msg + SETTINGS_TEXT.update.packageMismatchNoInstall; return; }
      if (!j.signatureOk) { s.textContent = msg + SETTINGS_TEXT.update.signatureMismatchNoInstall; return; }
      if (j.versionCode === j.currentVersionCode
        && !document.getElementById('updateForce').checked) {
      msg += SETTINGS_TEXT.update.sameVersionForce;
    }
    s.textContent = msg + (j.silent ? SETTINGS_TEXT.update.silentInstall : SETTINGS_TEXT.update.confirmOnTv);
      updateReady = true;
      document.getElementById('updateInstall').disabled = false;
    })
    .catch(function (e) { s.textContent = SETTINGS_TEXT.update.parseFailedPrefix + e.message; });
}

async function updateInstall() {
  if (!updateReady) return;
  var s = document.getElementById('updateStatus');
  var btn = document.getElementById('updateInstall');
  var force = document.getElementById('updateForce').checked;
  s.textContent = SETTINGS_TEXT.update.installing;
  btn.disabled = true;
  try {
    var res = await fetch('/api/app/update/install', {
      method: 'POST',
      headers: {'Content-Type': 'application/json', 'X-CSRF-Token': updateCsrf()},
      body: JSON.stringify({force: force})
    });
    var text = await res.text();
    var j = null;
    try { j = JSON.parse(text); } catch (e) { }
    if (!res.ok || !j || j.ok === false) {
      var code = (j && (j.error || j.code)) || ('HTTP ' + res.status);
      s.textContent = SETTINGS_TEXT.update.installFailedPrefix + updateErrorText(code);
      btn.disabled = false;
      return;
    }
    s.textContent = (j.silent === false)
      ? SETTINGS_TEXT.update.submittedConfirm
      : SETTINGS_TEXT.update.installingRefresh;
    beginUpdatePolling();
  } catch (e) {
    // 静默安装时进程会被杀，fetch 可能直接断连，按“安装中”处理
    s.textContent = SETTINGS_TEXT.update.installingRefresh;
    beginUpdatePolling();
  }
}

function beginUpdatePolling() {
  updatePolling = true;
  updatePollStartedAt = Date.now();
  var refresh = document.getElementById('updateRefresh');
  if (refresh) refresh.hidden = true;
  pollUpdateHealth();
}

function stopUpdatePolling() {
  updatePolling = false;
  if (updateTimer) { clearTimeout(updateTimer); updateTimer = null; }
}

function showUpdateRefreshHint() {
  stopUpdatePolling();
  var s = document.getElementById('updateStatus');
  if (s) s.textContent = SETTINGS_TEXT.update.refreshHint;
  var b = document.getElementById('updateRefresh');
  if (b) b.hidden = false;
}

function pollUpdateHealth() {
  if (!updatePolling) return;
  if (Date.now() - updatePollStartedAt > UPDATE_POLL_MAX_MS) {
    showUpdateRefreshHint();
    return;
  }
  if (updateTimer) clearTimeout(updateTimer);
  updateTimer = setTimeout(function () {
    updateTimer = null;
    if (!updatePolling) return;
    var finished = false;
    var controller = window.AbortController ? new AbortController() : null;
    var requestTimer = setTimeout(function () {
      if (finished) return;
      finished = true;
      if (controller) controller.abort();
      pollUpdateHealth();
    }, UPDATE_POLL_REQUEST_TIMEOUT_MS);
    var opts = {cache: 'no-store'};
    if (controller) opts.signal = controller.signal;
    fetch('/api/app/web-health', opts).then(function (r) {
      if (finished) return;
      finished = true;
      clearTimeout(requestTimer);
      if (r.ok) {
        updatePolling = false;
        location.reload();
      } else {
        pollUpdateHealth();
      }
    }, function () {
      if (finished) return;
      finished = true;
      clearTimeout(requestTimer);
      pollUpdateHealth();
    });
  }, UPDATE_POLL_INTERVAL_MS);
}

function adbSubmit(action) {
  var pin = document.getElementById('adbPin').value.trim();
  var s = document.getElementById('adbStatus');
  if (!pin) { s.textContent = SETTINGS_TEXT.adb.pinRequired; return; }
  var csrfInput = document.querySelector('form[action="/save"] input[name=csrf]');
  var csrf = csrfInput ? csrfInput.value : '';
  s.textContent = SETTINGS_TEXT.adb.executing;
  fetch('/api/app/adb', {
    method: 'POST',
    headers: {'Content-Type': 'application/json', 'X-CSRF-Token': csrf},
    body: JSON.stringify({pin: pin, confirm: true, action: action})
  }).then(function (r) {
    return r.json().catch(function () { return {ok: false, error: SETTINGS_TEXT.common.requestFailed}; });
  }).then(function (j) {
    if (!j.ok) {
      if (j.code === 'ADB_TCP_UNSUPPORTED') {
        adbBlocked = true;
        adbToggleButtons();
      }
      throw new Error(apiErrorText(j.code || j.error));
    }
    var port = j.listening === true ? SETTINGS_TEXT.adb.listening : (j.listening === false ? SETTINGS_TEXT.adb.notListening : SETTINGS_TEXT.adb.restricted);
    var sw = j.enabled === 1 ? SETTINGS_TEXT.adb.switchOn : (j.enabled === 0 ? SETTINGS_TEXT.adb.switchOff : SETTINGS_TEXT.adb.switchUnknown);
    if (j.restored) {
      s.style.color = '#e63946';
      var warnText = j.warning || (j.warningCode ? apiErrorText(j.warningCode) : '');
      s.textContent = SETTINGS_TEXT.adb.portPrefix + port + SETTINGS_TEXT.adb.switchPrefix + sw + '。' + warnText;
      var warnToast = document.createElement('div');
      warnToast.className = 'app-picker-toast';
      warnToast.textContent = SETTINGS_TEXT.adb.restoredToast;
      document.body.appendChild(warnToast);
      setTimeout(function () { warnToast.classList.add('show'); }, 10);
      setTimeout(function () {
        warnToast.classList.remove('show');
        setTimeout(function () { warnToast.remove(); }, 250);
      }, 2200);
      return;
    }
    s.textContent = SETTINGS_TEXT.adb.portPrefix + port + SETTINGS_TEXT.adb.switchPrefix + sw;
    closeAdbModal();
    var t = document.createElement('div');
    t.className = 'app-picker-toast';
    t.textContent = action === 'on' ? SETTINGS_TEXT.adb.onToast : SETTINGS_TEXT.adb.offToast;
    document.body.appendChild(t);
    setTimeout(function () { t.classList.add('show'); }, 10);
    setTimeout(function () { t.classList.remove('show'); setTimeout(function () { t.remove(); }, 250); }, 1400);
  }).catch(function (e) {
    s.textContent = SETTINGS_TEXT.adb.opFailed + e.message;
  });
}
document.addEventListener('keydown', function (e) {
  if (e.key === 'Escape' || e.keyCode === 27) { closePinModal(); closeRebootModal(); }
});

document.addEventListener('DOMContentLoaded', function () {
  if (window.AppPicker && window.AppPicker.refreshCounts) window.AppPicker.refreshCounts();
});

