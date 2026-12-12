var TEXT = {
  duration: {hour: '小时', minute: '分钟'},
  status: {
    locked_reward: '已锁屏（剩余奖励时间 {0}）',
    locked_daily_challenge: '已锁屏（今日观看已超 {0}，可答题挑战解锁）',
    locked_daily_parent: '已锁屏（今日观看已超 {0}，可家长解锁）',
    locked_daily_remaining: '已锁屏（剩余观看时间 {0}）',
    locked_wait: '已锁屏（等待答题解锁）',
    practice: '主动答题中（计时暂停）',
    prompt_paused: '家长留言/受限提示中（计时暂停）',
    free: '自由观看中，距下次答题 {0}',
    idle: '待命（未计时）'
  },
  service: {
    RUNNING: '运行中',
    IDLE: '无需常驻',
    STALE: '心跳过期',
    STOPPED: '无心跳',
    UNKNOWN: '未知'
  },
  messages: {
    loading: '正在读取设备状态...',
    deviceCount: '共 {0} 台设备',
    loadFailed: '读取失败：',
    empty: '还没有设备记录。新版 App 心跳或旧客户端取题后会自动出现。'
  },
  upgrade: {
    never: '尚未下发',
    unknown: '未知',
    status: {
      pending: '待设备取任务',
      offered: '已下发，等待设备下载',
      downloaded: '已下载（服务端已发送）',
      downloading: '设备下载中',
      installing: '设备安装中',
      success: '升级成功',
      failed: '升级失败'
    },
    reasons: {
      SHA_MISMATCH: 'APK 校验失败',
      SIGNATURE_MISMATCH: 'APK 签名不一致',
      PACKAGE_MISMATCH: '包名不一致',
      BAD_APK: 'APK 无法解析',
      SAME_VERSION: '与当前版本相同',
      DOWNGRADE_BLOCKED: '目标版本低于当前版本',
      NOT_ALLOWED: '缺少安装权限',
      NO_SPACE: '存储空间不足',
      TIMEOUT: '设备超时未完成',
      DOWNLOAD_FAILED: '下载失败',
      SAVE_FAILED: '保存失败'
    },
    sources: {
      remote: '远程升级',
      local: '本机升级',
      external: '外部安装'
    }
  },
  labels: {
    unknown: '未知',
    unknownDevice: '未知设备',
    appOnline: 'App 在线',
    webStatus: 'Web 状态',
    backendService: '后台服务',
    webPort: 'Web 端口',
    lastReport: '最近上报',
    lastWebProbe: '最后 Web 探测',
    lastFetch: '最近取题',
    foreground: '当前前台',
    playing: '正在播放',
    status: '当前状态',
    mode: '当前模式',
    noReadableTitle: '未检测到可读标题',
    uiTitleTag: ' · 界面识别',
    webUnknown: 'Web 未知',
    permissionUnavailable: '权限无法获取，请更新客户端版本',
    offlineHint: '客户端离线，显示最后一次上报的权限状态'
  },
  buttons: {
    editPort: '修改端口',
    refresh: '强制刷新',
    manage: '管理页',
    remoteUpgrade: '远程升级',
    adbGrant: 'ADB 权限',
    merge: '合并到…',
    cleanup: '清理',
    rename: '重命名（留空恢复原始命名）',
    lastUpgrade: '最近升级：'
  },
  perms: {
    accessibility: '无障碍',
    notification_access: '通知使用权',
    overlay: '悬浮窗',
    notifications: '通知栏',
    full_screen_intent: '全屏通知',
    device_owner: '设备所有者',
    profile_owner: '配置文件所有者',
    owner: '所有者',
    ownerNoneTitle: '没有设备所有者/配置文件所有者',
    ownerUnknownTitle: '所有者状态未知',
    uninstallOnTitle: '已显式开启禁止卸载',
    uninstallWarnTitle: '未显式开启，建议开启；所有者通常仍可阻止卸载',
    uninstallNoOwnerTitle: '没有所有者权限，禁止卸载无法保证',
    uninstallUnknownTitle: '状态未知',
    uninstall_blocked: '禁止卸载'
  },
  battery: {
    label: '电池优化',
    ignored: '电池优化 已忽略',
    notIgnored: '电池优化 未忽略',
    unsupported: '电池优化 系统不支持',
    unknown: '电池优化 未知'
  },
  mode: {
    desktop: '桌面应用',
    normal: '普通应用',
    unknown: '模式未知',
    schedule: '日程模式 · ',
    childPeriod: '孩子时段',
    parentPeriod: '家长时段',
    child: '孩子模式',
    parent: '家长模式',
    roleUnknown: '角色未知'
  },
  adb: {
    portOn: '端口 5555：监听',
    portOff: '端口 5555：未监听',
    portUnknown: '端口 5555：未探测',
    enabled: 'ADB 已启用',
    disabled: 'ADB 未启用',
    unknown: 'ADB 未知'
  },
  upgradeUi: {
    ownerRequired: '需要设备所有者',
    adbRequired: '需要设备开启 ADB 且服务端已安装 adb',
    adbInstall: '通过 ADB 安装',
    upload: '上传并升级',
    adbHint: '服务端通过 adb 直接安装到设备，需要设备已开启 ADB 并授权。',
    heartbeatHint: '设备会在下一次心跳（约 1 分钟）下载并静默安装。',
    title: '升级设备',
    ownerButton: '设备所有者',
    adbButton: '通过 ADB',
    sourceLabel: '升级包来源：',
    uploadOption: '上传新文件',
    existingOption: '选择服务端已有 APK',
    forceReinstall: '允许同版本重装',
    never: '尚未下发',
    downloadLog: '下载失败日志',
    close: '关闭',
    submit: '上传并升级',
    editPortTitle: '修改端口',
    manageTitle: '打开管理页'
  },
  hints: {
    loading: '加载中…',
    noApk: '（服务端还没有可用 APK）',
    readFailed: '（读取失败：',
    closeParen: '）',
    selectExisting: '请选择服务端已有的 APK',
    selectApk: '请先选择 APK 文件',
    apkTooLarge: 'APK 不能超过 20 MB',
    installingAdb: '正在通过 ADB 安装…',
    creatingTask: '正在创建任务…',
    uploading: '正在上传…',
    adbSuccess: 'ADB 安装成功：',
    uploadedWait: '已上传，等待设备取任务…',
    failed: '失败：',
    enabled: '已开启',
    disabled: '未开启',
    unknown: '未知',
    closeAction: '关闭',
    openAction: '开启',
    releaseAdmin: '需在 App 内释放管理员',
    unavailable: '不可用',
    blockedTitle: ' disabled title="需先释放另一个所有者"',
    blockedReason: '需先释放另一个所有者',
    ownerTitle: '开启设备所有者',
    profileTitle: '开启配置文件所有者',
    ownerHint: '开启后，关闭入口只有 App 内的「释放管理员」按钮；服务端无法通过 ADB 关闭。',
    cancel: '取消',
    confirmOwner: '确认开启',
    executing: '正在执行…',
    opened: '已开启：',
    closed: '已关闭：',
    namePrompt: '设备名称（留空或纯空格恢复原始命名）',
    nameSaved: '名称已保存',
    nameRestored: '已恢复原始命名',
    portPrompt: '请输入 Web 管理端口（1024~65535）',
    portSaved: '端口已保存',
    refresh: '强制刷新',
    refreshing: '刷新中…',
    refreshRequested: '已请求设备刷新',
    cleanupConfirm: '清理这台设备？清理后心跳或取题时会重新加入。',
    cleaned: '设备已清理',
    noMergeTarget: '没有可合并的目标设备',
    mergeConfirm: '确认把来源设备合并到目标设备？来源记录会被删除。',
    merged: '设备已合并',
    saveFailed: '保存失败：',
    refreshFailed: '刷新失败：',
    cleanupFailed: '清理失败：',
    mergeFailed: '合并失败：'
  }
};

function statusMinutes(totalSeconds) {
  var minutes = Math.max(0, Math.floor((totalSeconds || 0) / 60));
  var h = Math.floor(minutes / 60);
  var m = minutes % 60;
  return h > 0 ? h + TEXT.duration.hour + m + TEXT.duration.minute : m + TEXT.duration.minute;
}

function statusDuration(totalSeconds) {
  var minutes = Math.ceil(Math.max(0, totalSeconds || 0) / 60);
  var h = Math.floor(minutes / 60);
  var m = minutes % 60;
  return h > 0 ? h + TEXT.duration.hour + m + TEXT.duration.minute : m + TEXT.duration.minute;
}

function statusText(d) {
  var status = d.status || {};
  var tpl = TEXT.status[status.code];
  if (!tpl) return '';
  var arg;
  if (status.code === 'locked_daily_challenge' || status.code === 'locked_daily_parent') {
    arg = statusMinutes((d.today && d.today.total_seconds) || 0);
  } else {
    arg = statusDuration(status.remaining_seconds);
  }
  return tpl.replace('{0}', arg);
}

(function (global) {
  'use strict';

  var Common = global.Common;
  var PERM_LABELS = TEXT.perms;

  // 三排展示：第一排能力权限、第二排所有权、第三排辅助状态
  var PERM_ROWS = [
    ['accessibility', 'overlay', 'full_screen_intent', 'notifications'],
    [],
    ['notification_access']
  ];
  var currentDevices = [];
  var mergeSource = '';

  /** 只接受 http/https 链接，避免 javascript: 等 scheme 进入 href。 */
  function isHttpUrl(value) {
    var text = String(value == null ? '' : value).trim();
    return /^https?:\/\//i.test(text);
  }

  function toast(msg, error) {
    var el = document.getElementById('adminToast');
    if (!el) return;
    el.textContent = msg;
    el.className = 'toast show' + (error ? ' error' : '');
    clearTimeout(el._timer);
    el._timer = setTimeout(function () { el.className = 'toast'; }, 2500);
  }

  function badgeClass(state) {
    if (state === 'WEB_ON') return 'web-ok';
    if (state === 'WEB_OFF' || state === 'WEB_ON_ERROR') return 'web-bad';
    return 'web-unknown';
  }

  function appClass(d) {
    if (d.device_state === 'DEVICE_ONLY_ONLINE') return 'device-only';
    if (d.device_state === 'ONLINE') return 'online';
    if (d.device_state === 'OLD_ONLINE') return 'old';
    return 'offline';
  }

  function appBadgeClass(d) {
    if (d.app_state === 'ONLINE') return 'online';
    if (d.app_state === 'NO_HEARTBEAT') return 'web-unknown';
    return 'offline';
  }

  function cloneTpl(id) {
    var tpl = document.getElementById(id);
    return tpl && tpl.content ? tpl.content.firstElementChild.cloneNode(true) : null;
  }

  function fieldNode(label, value, labelExtra) {
    var node = cloneTpl('deviceFieldTpl');
    if (!node) return null;
    var labelNode = node.querySelector('[data-field="label"]');
    labelNode.textContent = label;
    if (labelExtra) labelNode.appendChild(labelExtra);
    var box = node.querySelector('[data-field="value"]');
    if (value && value.nodeType) box.appendChild(value);
    else box.textContent = value == null ? '' : String(value);
    return node;
  }

  function badgeNode(text, cls) {
    var el = document.createElement('span');
    el.className = 'device-badge ' + cls;
    el.textContent = text;
    return el;
  }

  function batteryChip(d) {
    var state = d.battery_state;
    if (state === 'IGNORED') return badgeNode('✔ ' + TEXT.battery.ignored, 'perm ok');
    if (state === 'NOT_IGNORED') return badgeNode('⚠ ' + TEXT.battery.notIgnored, 'perm warn');
    if (state === 'UNSUPPORTED') return badgeNode(TEXT.battery.unsupported, 'perm unknown');
    return badgeNode(TEXT.battery.unknown, 'perm unknown');
  }

  function serviceClass(state) {
    if (state === 'RUNNING') return 'online';
    if (state === 'IDLE') return 'web-unknown';
    if (state === 'STALE') return 'service-stale';
    if (state === 'STOPPED') return 'service-stopped';
    return 'web-unknown';
  }

  function homeModeBadge(d) {
    if (d.home_mode === true) return badgeNode(TEXT.mode.desktop, 'mode-desktop');
    if (d.home_mode === false) return badgeNode(TEXT.mode.normal, 'mode-normal');
    return badgeNode(TEXT.mode.unknown, 'web-unknown');
  }

  function roleBadge(d) {
    // 离线时保留角色颜色，只做半透明（与服务端 permissions_stale 的语义一致）
    var suffix = d.app_online === false ? ' stale' : '';
    if (d.schedule_mode === true) {
      return badgeNode(TEXT.mode.schedule + (d.child_mode === true ? TEXT.mode.childPeriod : TEXT.mode.parentPeriod), 'mode-schedule' + suffix);
    }
    if (d.child_mode === true) return badgeNode(TEXT.mode.child, 'mode-child' + suffix);
    if (d.child_mode === false) return badgeNode(TEXT.mode.parent, 'mode-parent' + suffix);
    return badgeNode(TEXT.mode.roleUnknown, 'web-unknown');
  }

  function serviceLabel(state) {
    return TEXT.service[state] || TEXT.service.UNKNOWN;
  }

  function adbChip(d) {
    var port = d.adb_port_5555;
    var tip = port === true ? TEXT.adb.portOn
      : (port === false ? TEXT.adb.portOff : TEXT.adb.portUnknown);
    var node;
    if (d.adb_state === 'ENABLED') node = badgeNode('⚠ ' + TEXT.adb.enabled, 'perm warn');
    else if (d.adb_state === 'DISABLED') node = badgeNode('✔ ' + TEXT.adb.disabled, 'perm ok');
    else node = badgeNode(TEXT.adb.unknown, 'perm unknown');
    node.title = tip;
    return node;
  }

  /** 兼容旧 NAS：顶层没有 owner 时从 permissions 里取；明确 true/false，缺失返回 null。 */
  function ownerState(d, key) {
    var v = d ? d[key] : null;
    if (v === true || v === false) return v;
    if (d && d.permissions) {
      v = d.permissions[key];
      if (v === true || v === false) return v;
    }
    return null;
  }

  function ownerChip(d) {
    var dev = ownerState(d, 'device_owner');
    var prof = ownerState(d, 'profile_owner');
    var text, cls, title;
    if (dev === true) {
      text = '✔ ' + TEXT.perms.device_owner;
      cls = 'ok';
      title = TEXT.perms.device_owner;
    } else if (prof === true) {
      text = '✔ ' + TEXT.perms.profile_owner;
      cls = 'ok';
      title = TEXT.perms.profile_owner;
    } else if (dev === false && prof === false) {
      text = '✘ ' + TEXT.perms.owner;
      cls = 'bad';
      title = TEXT.perms.ownerNoneTitle;
    } else {
      text = TEXT.perms.owner;
      cls = 'unknown';
      title = TEXT.perms.ownerUnknownTitle;
    }
    var node = badgeNode(text, 'perm ' + cls);
    node.title = title;
    return node;
  }

  function uninstallChip(d) {
    var owns = ownerState(d, 'device_owner') === true
      || ownerState(d, 'profile_owner') === true;
    var value = d.permissions ? d.permissions.uninstall_blocked : null;
    if (value === null || value === undefined) value = d.uninstall_blocked;
    var text, cls, title;
    if (value === true) {
      text = '✔ ' + TEXT.perms.uninstall_blocked;
      if (owns) { cls = 'ok'; title = TEXT.perms.uninstallOnTitle; }
      else { cls = 'bad'; title = TEXT.perms.uninstallNoOwnerTitle; }
    } else if (value === false) {
      text = '✘ ' + TEXT.perms.uninstall_blocked;
      if (owns) { cls = 'warn'; title = TEXT.perms.uninstallWarnTitle; }
      else { cls = 'bad'; title = TEXT.perms.uninstallNoOwnerTitle; }
    } else {
      text = TEXT.perms.uninstall_blocked;
      cls = 'unknown';
      title = TEXT.perms.uninstallUnknownTitle;
    }
    var node = badgeNode(text, 'perm ' + cls);
    node.title = title;
    return node;
  }

  function permissionHtml(d) {
    var frag = document.createDocumentFragment();
    if (!d.permissions_reported) {
      var hint = document.createElement('div');
      hint.className = 'permissions-hint';
      var icon = document.createElement('i');
      icon.className = 'fas fa-circle-info';
      hint.appendChild(icon);
      hint.appendChild(document.createTextNode(' ' + TEXT.labels.permissionUnavailable));
      frag.appendChild(hint);
      return frag;
    }
    var box = document.createElement('div');
    box.className = 'permissions' + (d.permissions_stale ? ' stale' : '');
    PERM_ROWS.forEach(function (row, index) {
      var rowNode = cloneTpl('permRowTpl');
      if (!rowNode) return;
      if (index === 1) {
        rowNode.appendChild(ownerChip(d));
        rowNode.appendChild(uninstallChip(d));
        box.appendChild(rowNode);
        return;
      }
      row.forEach(function (key) {
        var value = d.permissions ? d.permissions[key] : null;
        var chip = cloneTpl('permChipTpl');
        if (!chip) return;
        chip.classList.add(value === true ? 'ok' : (value === false ? 'bad' : 'unknown'));
        chip.querySelector('[data-field="mark"]').textContent =
          value === true ? '✔ ' : (value === false ? '✘ ' : '');
        chip.querySelector('[data-field="label"]').textContent = TEXT.perms[key];
        rowNode.appendChild(chip);
      });
      if (index === PERM_ROWS.length - 1) {
        rowNode.appendChild(batteryChip(d));
        rowNode.appendChild(adbChip(d));
      }
      box.appendChild(rowNode);
    });
    frag.appendChild(box);
    return frag;
  }

  function renameButton(key, currentName) {
    var btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'device-rename';
    btn.setAttribute('data-action', 'rename');
    btn.setAttribute('data-key', key);
    btn.setAttribute('data-name', currentName || '');
    btn.title = TEXT.buttons.rename;
    var icon = document.createElement('i');
    icon.className = 'fas fa-pen';
    btn.appendChild(icon);
    return btn;
  }

  function appendIconLabel(node, iconClass, label) {
    var icon = document.createElement('i');
    icon.className = 'fas ' + iconClass;
    node.appendChild(icon);
    node.appendChild(document.createTextNode(' ' + label));
    return node;
  }

  function actionButton(label, iconClass, action, key, danger) {
    var btn = document.createElement('button');
    btn.type = 'button';
    btn.setAttribute('data-action', action);
    btn.setAttribute('data-key', key);
    if (danger) btn.className = 'danger';
    return appendIconLabel(btn, iconClass, label);
  }

  function card(d) {
    var node = cloneTpl('deviceCardTpl');
    if (!node) return node;
    var q = function (name) { return node.querySelector('[data-field="' + name + '"]'); };
    var key = String(d.key || '');
    node.setAttribute('data-key', key);
    q('name').textContent = d.display_name || d.model || TEXT.labels.unknownDevice;
    q('rename').appendChild(renameButton(key, d.display_name || ''));
    q('os').textContent = d.android_version || TEXT.labels.unknown;
    q('appBadge').appendChild(badgeNode(d.device_label || d.app_label || '', appClass(d)));
    q('ip').textContent = d.ip || '-';
    q('appVersion').textContent = d.app_version || '-';
    q('mode').appendChild(homeModeBadge(d));
    if (d.last_upgrade && d.last_upgrade.at) {
      var up = q('upgrade');
      up.hidden = false;
      up.textContent = TEXT.buttons.lastUpgrade
        + (d.last_upgrade.version || '-') + '（'
        + Common.formatTime(d.last_upgrade.at) + '，'
        + upgradeSourceLabel(d.last_upgrade.source) + '）';
    }
    var fields = q('fields');
    fields.appendChild(fieldNode(TEXT.labels.appOnline, badgeNode(d.app_label || '', appBadgeClass(d))));
    fields.appendChild(fieldNode(TEXT.labels.webStatus, badgeNode(d.web_status || TEXT.labels.webUnknown, badgeClass(d.web_state || ''))));
    fields.appendChild(fieldNode(TEXT.labels.backendService, badgeNode(serviceLabel(d.service_state), serviceClass(d.service_state))));
    var port = document.createElement('span');
    port.textContent = String(d.web_port || 8080);
    if (d.can_edit_port) {
      var edit = document.createElement('button');
      edit.type = 'button';
      edit.className = 'device-port-edit';
      edit.setAttribute('data-action', 'port');
      edit.setAttribute('data-key', key);
      edit.setAttribute('data-port', String(Number(d.web_port || 8080)));
      edit.title = TEXT.upgradeUi.editPortTitle;
      appendIconLabel(edit, 'fa-pen', TEXT.buttons.editPort);
      port.appendChild(edit);
    }
    fields.appendChild(fieldNode(TEXT.labels.webPort, port));
    var canRefresh = d.web_enabled === true && d.web_listening === true
      && d.refresh_supported === true;
    var refreshBtn = null;
    if (canRefresh) {
      refreshBtn = actionButton(TEXT.buttons.refresh, 'fa-rotate', 'refresh', key, false);
      refreshBtn.className = 'device-refresh-btn';
    }
    fields.appendChild(fieldNode(TEXT.labels.lastReport, Common.formatTime(d.last_seen), refreshBtn));
    fields.appendChild(fieldNode(TEXT.labels.lastWebProbe, Common.formatTime(d.last_web_probe)));
    fields.appendChild(fieldNode(TEXT.labels.lastFetch, Common.formatTime(d.last_fetch)));
    var live = q('live');
    var liveCount = 0;
    if (d.foreground && (d.foreground.label || d.foreground.package)) {
      var fg = document.createElement('span');
      fg.textContent = d.foreground.label || d.foreground.package;
      if (d.foreground.label && d.foreground.package) {
        var pkg = document.createElement('span');
        pkg.className = 'device-pkg';
        pkg.textContent = d.foreground.package;
        fg.appendChild(pkg);
      }
      live.appendChild(fieldNode(TEXT.labels.foreground, fg));
      liveCount++;
    }
    if (d.playing) {
      var play = TEXT.labels.noReadableTitle;
      if (d.playing.active && d.playing.title) {
        play = d.playing.title + (d.playing.artist ? ' · ' + d.playing.artist : '');
        if (d.playing.uiFallback) play += TEXT.labels.uiTitleTag;
      }
      live.appendChild(fieldNode(TEXT.labels.playing, play));
      liveCount++;
    }
    var liveStatus = statusText(d);
    if (liveStatus) {
      live.appendChild(fieldNode(TEXT.labels.status, liveStatus));
      liveCount++;
    }
    if (typeof d.child_mode === 'boolean') {
      live.appendChild(fieldNode(TEXT.labels.mode, roleBadge(d)));
      liveCount++;
    }
    live.hidden = liveCount === 0;
    q('permissions').appendChild(permissionHtml(d));
    var actions = q('actions');
    var row1 = document.createElement('div');
    row1.className = 'device-action-row';
    if (d.web_url && isHttpUrl(d.web_url)) {
      var link = document.createElement('a');
      link.href = d.web_url;
      link.target = '_blank';
      link.rel = 'noopener';
      link.setAttribute('data-sso-key', key);
      link.title = TEXT.upgradeUi.manageTitle;
      appendIconLabel(link, 'fa-arrow-up-right-from-square', TEXT.buttons.manage);
      row1.appendChild(link);
    }
    if ((d.device_owner === true && d.update_supported === true) || d.adb_state === 'ENABLED') {
      row1.appendChild(actionButton(TEXT.buttons.remoteUpgrade, 'fa-cloud-arrow-up', 'upgrade', key, false));
    }
    if (d.adb_state === 'ENABLED') {
      row1.appendChild(actionButton(TEXT.buttons.adbGrant, 'fa-key', 'adb-grant', key, false));
    }
    if (row1.children.length) actions.appendChild(row1);
    var row2 = document.createElement('div');
    row2.className = 'device-action-row';
    row2.appendChild(actionButton(TEXT.buttons.merge, 'fa-code-merge', 'merge', key, false));
    row2.appendChild(actionButton(TEXT.buttons.cleanup, 'fa-trash-alt', 'delete', key, true));
    actions.appendChild(row2);
    return node;
  }

  function mountVersion(version) {
    var title = document.getElementById('devicesTitle');
    if (!title || !version) return;
    var badge = title.querySelector('.admin-version');
    if (!badge) {
      badge = document.createElement('span');
      badge.className = 'admin-version';
      title.appendChild(badge);
    }
    badge.textContent = version;
  }

  var loadSeq = 0;

  async function load() {
    var seq = ++loadSeq;
    var list = document.getElementById('devicesList');
    var status = document.getElementById('devicesStatus');
    if (!list) return;
    status.textContent = TEXT.messages.loading;
    try {
      var data = await Common.fetchJson('/api/devices');
      if (seq !== loadSeq) return; // 旧响应直接丢弃（复审 N-69）
      mountVersion(data.version);
      adbAvailable = data.adb_available === true;
  currentDevices = (data.devices || []).slice().sort(function (a, b) {
    var af = Number(a.first_seen || 0), bf = Number(b.first_seen || 0);
    if (af !== bf) return af - bf;
    return String(a.key || '').localeCompare(String(b.key || ''));
  });
      status.textContent = TEXT.messages.deviceCount.replace('{0}', currentDevices.length);
      list.textContent = '';
      if (!currentDevices.length) {
        var empty = document.createElement('div');
        empty.className = 'empty';
        empty.textContent = TEXT.messages.empty;
        list.appendChild(empty);
      } else {
        var wrap = document.createElement('div');
        wrap.className = 'devices-list';
        var frag = document.createDocumentFragment();
        currentDevices.forEach(function (d) {
          var node = card(d);
          if (node) frag.appendChild(node);
        });
        wrap.appendChild(frag);
        list.appendChild(wrap);
      }
    } catch (e) {
      if (seq !== loadSeq) return;
      currentDevices = [];
      status.textContent = TEXT.messages.loadFailed + (e.message || e);
      list.innerHTML = '';
    }
  }

  // ===== 远程升级（v1：DO + API>=22 静默安装） =====
  var upgradeTimer = null;
  var upgradeKey = '';

  function upgradeStatusText(u) {
    if (!u) return TEXT.upgrade.never;
    var text = TEXT.upgrade.status[u.status] || u.status || TEXT.upgrade.unknown;
    var at = u.finished_at ? Common.formatTime(u.finished_at) : '';
    if (u.status === 'failed' && u.reason) {
      text += (at ? ' ' + at : '') + '：' + (TEXT.upgrade.reasons[u.reason] || u.reason);
    }
    if (u.status === 'success') {
      if (u.version) text += '：' + u.version;
      if (at || u.source) {
        text += '（';
        if (at) text += at;
        if (at && u.source) text += '，';
        if (u.source) text += upgradeSourceLabel(u.source);
        text += '）';
      }
    }
    return text;
  }

  function upgradeSourceLabel(source) {
    return TEXT.upgrade.sources[source] || TEXT.upgrade.sources.external;
  }

  var upgradeMethod = 'owner';
var upgradeDevice = null;
var adbAvailable = false;
var lastAdbSha = '';

function upgradeMethodAvailable(device, method) {
  if (!device) return false;
  if (method === 'adb') return device.adb_state === 'ENABLED' && adbAvailable;
  return ownerState(device, 'device_owner') === true && device.update_supported === true;
}

function renderUpgradeMethods() {
  var m = document.getElementById('upgradeModal');
  if (!m || !upgradeDevice) return;
  var ownerOk = upgradeMethodAvailable(upgradeDevice, 'owner');
  var adbOk = upgradeMethodAvailable(upgradeDevice, 'adb');
  if (!ownerOk && !adbOk) return;
  if (!upgradeMethodAvailable(upgradeDevice, upgradeMethod)) {
    upgradeMethod = ownerOk ? 'owner' : 'adb';
  }
  m.querySelectorAll('.upgrade-method').forEach(function (btn) {
    var method = btn.getAttribute('data-method');
    var ok = method === 'owner' ? ownerOk : adbOk;
    btn.disabled = !ok;
    btn.classList.toggle('active', method === upgradeMethod);
    btn.title = ok ? '' : (method === 'owner' ? TEXT.upgradeUi.ownerRequired : TEXT.upgradeUi.adbRequired);
  });
  m.querySelector('#upgradeSubmit').textContent =
    upgradeMethod === 'adb' ? TEXT.upgradeUi.adbInstall : TEXT.upgradeUi.upload;
  m.querySelector('#upgradeHint').textContent = upgradeMethod === 'adb'
    ? TEXT.upgradeUi.adbHint
    : TEXT.upgradeUi.heartbeatHint;
}

function ensureUpgradeModal() {
  var m = document.getElementById('upgradeModal');
  if (m) return m;
  var tpl = document.getElementById('upgradeModalTpl');
  if (!tpl) return null;
  m = tpl.content.firstElementChild.cloneNode(true);
  var ui = TEXT.upgradeUi;
  var fields = {
    title: ui.title, ownerButton: ui.ownerButton, adbButton: ui.adbButton,
    sourceLabel: ui.sourceLabel, uploadOption: ui.uploadOption, existingOption: ui.existingOption,
    forceReinstall: ui.forceReinstall, downloadLog: ui.downloadLog, close: ui.close, submit: ui.submit
  };
  Object.keys(fields).forEach(function (key) {
    var node = m.querySelector('[data-text="' + key + '"]');
    if (node) node.textContent = fields[key];
  });
  m.querySelector('#upgradeStatus').textContent = ui.never;
  document.body.appendChild(m);
  m.querySelector('#upgradeClose').addEventListener('click', closeUpgrade);
  m.querySelector('#upgradeSubmit').addEventListener('click', submitUpgrade);
  m.querySelectorAll('.upgrade-method').forEach(function (btn) {
    btn.addEventListener('click', function () {
      upgradeMethod = btn.getAttribute('data-method');
      var log = document.getElementById('upgradeLog');
      if (log) log.classList.add('hidden');
      renderUpgradeMethods();
    });
  });
  m.querySelector('#upgradeSource').addEventListener('change', function () {
    var existing = this.value === 'existing';
    m.querySelector('#upgradeFile').classList.toggle('hidden', existing);
    m.querySelector('#upgradeExisting').classList.toggle('hidden', !existing);
  });
  return m;
}

function openUpgrade(key) {
  var device = currentDevices.find(function (d) { return d.key === key; });
  if (!device) return;
  if (!upgradeMethodAvailable(device, 'owner') && !upgradeMethodAvailable(device, 'adb')) return;
  upgradeKey = key;
  upgradeDevice = device;
  var m = ensureUpgradeModal();
  m.classList.add('open');
  m.querySelector('#upgradeFile').value = '';
  m.querySelector('#upgradeForce').checked = false;
  m.querySelector('#upgradeSource').value = 'upload';
  m.querySelector('#upgradeFile').classList.remove('hidden');
  m.querySelector('#upgradeExisting').classList.add('hidden');
  m.querySelector('#upgradeStatus').textContent = '';
  m.querySelector('#upgradeLog').classList.add('hidden');
  m.querySelector('#upgradeSubmit').disabled = false;
  upgradeMethod = upgradeMethodAvailable(device, 'owner') ? 'owner' : 'adb';
  renderUpgradeMethods();
  loadUpdateFiles();
  if (upgradeMethod === 'owner') pollUpgrade();
}

function selectPlaceholder(select, text) {
  select.textContent = '';
  var opt = document.createElement('option');
  opt.value = '';
  opt.textContent = text;
  select.appendChild(opt);
}

async function loadUpdateFiles() {
  var m = document.getElementById('upgradeModal');
  if (!m) return;
  var select = m.querySelector('#upgradeExisting');
  selectPlaceholder(select, TEXT.hints.loading);
  try {
    var data = await Common.fetchJson('/api/device-updates');
    var files = data.files || [];
    select.textContent = '';
    if (!files.length) {
      selectPlaceholder(select, TEXT.hints.noApk);
      return;
    }
    files.forEach(function (f) {
      var opt = document.createElement('option');
      opt.value = f.sha256;
      opt.textContent = (f.original_name || (f.sha256 + '.apk'))
        + '（' + Math.max(1, Math.round((f.size || 0) / 1024)) + ' KB，'
        + Common.formatTime(f.uploaded_at) + '）';
      select.appendChild(opt);
    });
  } catch (e) {
    selectPlaceholder(select, TEXT.hints.readFailed + (e.message || e) + TEXT.hints.closeParen);
  }
}

function closeUpgrade() {
  var m = document.getElementById('upgradeModal');
  if (m) m.classList.remove('open');
  if (upgradeTimer) { clearTimeout(upgradeTimer); upgradeTimer = null; }
  load();
}

async function pollUpgrade() {
  if (!upgradeKey || upgradeMethod !== 'owner') return;
  try {
    var data = await Common.fetchJson('/api/devices/upgrade?key=' + encodeURIComponent(upgradeKey));
    var u = data.update;
    var el = document.getElementById('upgradeStatus');
    if (el) el.textContent = upgradeStatusText(u);
    if (u && (u.status === 'success' || u.status === 'failed')) return;
  } catch (e) {
  }
  upgradeTimer = setTimeout(pollUpgrade, 2000);
}

async function submitUpgrade() {
  var m = document.getElementById('upgradeModal');
  var input = m.querySelector('#upgradeFile');
  var status = m.querySelector('#upgradeStatus');
  var log = m.querySelector('#upgradeLog');
  var mode = m.querySelector('#upgradeSource').value;
  var existing = m.querySelector('#upgradeExisting').value;
  var force = m.querySelector('#upgradeForce').checked ? '1' : '0';
  var file = input.files && input.files[0];
  var isAdb = upgradeMethod === 'adb';
  var base = isAdb
    ? '/api/devices/' + encodeURIComponent(upgradeKey) + '/adb-upgrade'
    : '/api/devices/upgrade?key=' + encodeURIComponent(upgradeKey);
  var queryStart = isAdb ? '?' : '&';
  var url;
  var body = null;
  var headers = {};
  if (mode === 'existing') {
    if (!existing) { status.textContent = TEXT.hints.selectExisting; return; }
    url = base + queryStart + 'sha=' + encodeURIComponent(existing) + '&force=' + force;
  } else {
    if (!file) { status.textContent = TEXT.hints.selectApk; return; }
    if (file.size > 20 * 1024 * 1024) { status.textContent = TEXT.hints.apkTooLarge; return; }
    url = base + queryStart + 'name=' + encodeURIComponent(file.name) + '&force=' + force;
    body = file;
    headers['Content-Type'] = 'application/octet-stream';
  }
  status.textContent = isAdb ? TEXT.hints.installingAdb
    : (mode === 'existing' ? TEXT.hints.creatingTask : TEXT.hints.uploading);
  m.querySelector('#upgradeSubmit').disabled = true;
  log.classList.add('hidden');
  try {
    var res = await fetch(url, {method: 'POST', body: body, headers: headers});
    var data = await res.json().catch(function () { return {}; });
    if (!res.ok || !data.ok) {
      if (data.log_url) {
        log.href = data.log_url;
        log.classList.remove('hidden');
      }
      throw new Error(data.error || data.code || ('HTTP ' + res.status));
    }
    if (isAdb) {
      lastAdbSha = data.sha256 || '';
      status.textContent = TEXT.hints.adbSuccess + (data.name || '');
    } else {
      status.textContent = TEXT.hints.uploadedWait;
      if (upgradeTimer) clearTimeout(upgradeTimer);
      pollUpgrade();
    }
    var device = currentDevices.find(function (d) { return d.key === upgradeKey; });
    if (device && device.refresh_supported === true) {
      refreshDevice(upgradeKey, null);
    } else {
      setTimeout(load, 1500);
    }
  } catch (e) {
    status.textContent = TEXT.hints.failed + (e.message || e);
    m.querySelector('#upgradeSubmit').disabled = false;
  }
}

var adbGrantKey = '';

  var ADB_GRANTS = ['accessibility', 'overlay', 'battery', 'notification_access',
    'notifications', 'device_owner', 'profile_owner'];

  function grantLabel(key) {
    if (key === 'battery') return TEXT.battery.label;
    return TEXT.perms[key] || key;
  }

  var adbOwnerConfirmed = false;

  function adbGrantState(d, permission) {
    if (permission === 'device_owner' || permission === 'profile_owner') {
      return ownerState(d, permission);
    }
    if (permission === 'battery') {
      if (d.battery_state === 'IGNORED') return true;
      if (d.battery_state === 'NOT_IGNORED') return false;
      return null;
    }
    if (!d.permissions) return null;
    return d.permissions[permission] === true ? true
      : (d.permissions[permission] === false ? false : null);
  }

  function ensureAdbGrantModal() {
  var m = document.getElementById('adbGrantModal');
  if (m) return m;
  var tpl = document.getElementById('adbGrantModalTpl');
  if (!tpl) return null;
  m = tpl.content.firstElementChild.cloneNode(true);
  m.querySelector('[data-text="title"]').textContent = TEXT.buttons.adbGrant;
  m.querySelector('[data-text="hint"]').textContent = TEXT.upgradeUi.adbHint;
  m.querySelector('[data-text="close"]').textContent = TEXT.hints.closeAction;
  document.body.appendChild(m);
  m.querySelector('#adbGrantClose').addEventListener('click', closeAdbGrant);
  m.querySelector('#adbGrantList').addEventListener('click', function (event) {
    var btn = event.target.closest('button[data-perm]');
    if (!btn) return;
    adbGrant(btn.getAttribute('data-perm'), btn.getAttribute('data-act'), btn);
  });
  return m;
}

function openAdbGrant(key, keepStatus) {
    var d = currentDevices.find(function (item) { return item.key === key; });
    if (!d) return;
    adbGrantKey = key;
    var m = ensureAdbGrantModal();
    var list = m.querySelector('#adbGrantList');
    list.textContent = '';
    var frag = document.createDocumentFragment();
    ADB_GRANTS.forEach(function (perm) {
      var state = adbGrantState(d, perm);
      var text = state === true ? TEXT.hints.enabled : (state === false ? TEXT.hints.disabled : TEXT.hints.unknown);
      var owner = perm === 'device_owner' || perm === 'profile_owner';
      var other = perm === 'device_owner' ? 'profile_owner' : 'device_owner';
      var blocked = owner && state === false && adbGrantState(d, other) === true;
      var action = state === true ? 'off' : 'on';
      var actionText = state === true ? TEXT.hints.closeAction : TEXT.hints.openAction;
      if (owner && state === true) action = 'release';
      if (owner && state === true) actionText = TEXT.hints.releaseAdmin;
      if (blocked) {
        action = '';
        actionText = TEXT.hints.unavailable;
      }
      var row = cloneTpl('adbGrantRowTpl');
      if (!row) return;
      row.querySelector('[data-field="name"]').textContent = grantLabel(perm);
      row.querySelector('[data-field="state"]').textContent = text;
      var btn = row.querySelector('[data-field="action"]');
      btn.setAttribute('data-perm', perm);
      btn.setAttribute('data-act', action);
      btn.textContent = actionText;
      if (blocked) {
        btn.disabled = true;
        btn.title = TEXT.hints.blockedReason;
      }
      frag.appendChild(row);
    });
    list.appendChild(frag);
    if (!keepStatus) m.querySelector('#adbGrantStatus').textContent = '';
    m.classList.add('open');
  }

  function closeAdbGrant() {
    var m = document.getElementById('adbGrantModal');
    if (m) m.classList.remove('open');
  }

  function ensureOwnerConfirm() {
  var m = document.getElementById('ownerConfirmModal');
  if (m) return m;
  var tpl = document.getElementById('ownerConfirmTpl');
  if (!tpl) return null;
  m = tpl.content.firstElementChild.cloneNode(true);
  m.querySelector('[data-text="title"]').textContent = TEXT.hints.ownerTitle;
  m.querySelector('[data-text="hint"]').textContent = TEXT.hints.ownerHint;
  m.querySelector('[data-text="cancel"]').textContent = TEXT.hints.cancel;
  m.querySelector('[data-text="confirm"]').textContent = TEXT.hints.confirmOwner;
  document.body.appendChild(m);
  return m;
}

function confirmOwnerEnable(permission, btn) {
    var m = ensureOwnerConfirm();
    m.querySelector('h2').textContent = permission === 'profile_owner'
      ? TEXT.hints.profileTitle : TEXT.hints.ownerTitle;
    m.classList.add('open');
    m.querySelector('#ownerConfirmCancel').onclick = function () {
      m.classList.remove('open');
    };
    m.querySelector('#ownerConfirmOk').onclick = function () {
      m.classList.remove('open');
      adbOwnerConfirmed = true;
      adbGrant(permission, 'on', btn).finally(function () {
        adbOwnerConfirmed = false;
      });
    };
  }

  async function adbGrant(permission, action, btn) {
    var m = document.getElementById('adbGrantModal');
    var status = m.querySelector('#adbGrantStatus');
    if (action === 'release') {
      status.textContent = TEXT.hints.releaseAdmin;
      return;
    }
    if (action === 'on' && (permission === 'device_owner' || permission === 'profile_owner')
        && !adbOwnerConfirmed) {
      confirmOwnerEnable(permission, btn);
      return;
    }
    btn.disabled = true;
    status.textContent = TEXT.hints.executing;
    try {
      var res = await fetch('/api/devices/' + encodeURIComponent(adbGrantKey) + '/adb-grant', {
        method: 'POST',
        headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({permission: permission, action: action})
      });
      var data = await res.json().catch(function () { return {}; });
      if (!res.ok || !data.ok) throw new Error(data.error || data.code || ('HTTP ' + res.status));
      status.textContent = (action === 'on' ? TEXT.hints.opened : TEXT.hints.closed) + permission;
      await load();
      openAdbGrant(adbGrantKey, true);
      var dev = currentDevices.find(function (item) { return item.key === adbGrantKey; });
      if (dev && dev.refresh_supported === true) {
        refreshDevice(adbGrantKey, null);
      } else {
        setTimeout(load, 1500);
        setTimeout(load, 5000);
      }
      setTimeout(function () {
        if (document.getElementById('adbGrantModal').classList.contains('open')) {
          openAdbGrant(adbGrantKey, true);
        }
      }, 4500);
    } catch (e) {
      status.textContent = TEXT.hints.failed + (e.message || e);
      btn.disabled = false;
    }
  }

  async function renameDevice(key, current) {
    var value = global.prompt(TEXT.hints.namePrompt, current || '');
    if (value == null) return;
    try {
      await Common.fetchJson('/api/devices/rename', {
        method: 'POST', headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({key: key, name: value})
      });
      toast(value.trim() ? TEXT.hints.nameSaved : TEXT.hints.nameRestored);
      load();
    } catch (e) {
      toast(TEXT.hints.saveFailed + (e.message || e), true);
    }
  }

  async function editPort(key, current) {
    var value = global.prompt(TEXT.hints.portPrompt, String(current || 8080));
    if (value == null || value === '') return;
    try {
      await Common.fetchJson('/api/devices/port', {
        method: 'POST', headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({key: key, port: Number(value)})
      });
      toast(TEXT.hints.portSaved);
      load();
    } catch (e) {
      toast(TEXT.hints.saveFailed + (e.message || e), true);
    }
  }

  async function refreshDevice(key, btn) {
    var oldText = btn ? btn.textContent : TEXT.hints.refresh;
    if (btn) {
      btn.disabled = true;
      btn.textContent = TEXT.hints.refreshing;
    }
    try {
      await Common.fetchJson('/api/devices/refresh', {
        method: 'POST', headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({key: key})
      });
      toast(TEXT.hints.refreshRequested);
      setTimeout(load, 1200);
      setTimeout(load, 4000);
    } catch (e) {
      toast(TEXT.hints.refreshFailed + (e.message || e), true);
      if (btn) {
        btn.disabled = false;
        btn.textContent = oldText;
      }
    }
  }

  async function removeDevice(key) {
    if (!global.confirm(TEXT.hints.cleanupConfirm)) return;
    try {
      await Common.fetchJson('/api/devices/delete', {
        method: 'POST', headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({key: key})
      });
      toast(TEXT.hints.cleaned);
      load();
    } catch (e) {
      toast(TEXT.hints.cleanupFailed + (e.message || e), true);
    }
  }

  function closeMerge() {
    var modal = document.getElementById('mergeModal');
    if (modal) {
      modal.classList.remove('open');
      modal.setAttribute('aria-hidden', 'true');
    }
    mergeSource = '';
    var sourceBtn = document.getElementById('mergeSourceBtn');
    if (sourceBtn && sourceBtn.focus) sourceBtn.focus();
  }

  function openMerge(key) {
    var source = currentDevices.filter(function (d) { return d.key === key; })[0];
    var targets = currentDevices.filter(function (d) { return d.key !== key; });
    if (!source || !targets.length) {
      toast(TEXT.hints.noMergeTarget, true);
      return;
    }
    var select = document.getElementById('mergeTarget');
    select.textContent = '';
    var frag = document.createDocumentFragment();
    targets.forEach(function (d) {
      var opt = document.createElement('option');
      opt.value = d.key;
      opt.textContent = (d.model || d.key) + ' · ' + (d.ip || '-')
        + ' · ' + (d.child_id || d.device_id || '');
      frag.appendChild(opt);
    });
    select.appendChild(frag);
    mergeSource = key;
    var modal = document.getElementById('mergeModal');
    if (modal) {
      modal.classList.add('open');
      modal.setAttribute('aria-hidden', 'false');
      var target = document.getElementById('mergeTarget');
      if (target && target.focus) target.focus();
    }
  }

  async function confirmMerge() {
    var target = document.getElementById('mergeTarget').value;
    if (!mergeSource || !target) return;
    if (!global.confirm(TEXT.hints.mergeConfirm)) return;
    try {
      await Common.fetchJson('/api/devices/merge', {
        method: 'POST', headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({source_key: mergeSource, target_key: target})
      });
      closeMerge();
      toast(TEXT.hints.merged);
      load();
    } catch (e) {
      toast(TEXT.hints.mergeFailed + (e.message || e), true);
    }
  }

  async function openWebSso(key, fallback) {
    var win = window.open('', '_blank');
    try {
      var res = await fetch('/api/devices/' + encodeURIComponent(key) + '/web-sso', {method: 'POST'});
      var data = await res.json().catch(function () { return {}; });
      if (!res.ok || !data.ok) throw new Error(data.error || data.code || ('HTTP ' + res.status));
      if (win) win.location.href = data.url;
      else window.open(data.url, '_blank');
    } catch (e) {
      if (win) win.close();
      window.open(fallback, '_blank');
    }
  }

  global.DevicesPage = {load: load, editPort: editPort, renameDevice: renameDevice,
    permissionHtml: permissionHtml, card: card};

  document.addEventListener('DOMContentLoaded', function () {
    var refresh = document.getElementById('devicesRefreshBtn');
    var list = document.getElementById('devicesList');
    var cancel = document.getElementById('mergeCancel');
    var confirm = document.getElementById('mergeConfirm');
    if (refresh) refresh.addEventListener('click', load);
    if (cancel) cancel.addEventListener('click', closeMerge);
    if (confirm) confirm.addEventListener('click', confirmMerge);
    if (list) list.addEventListener('click', function (event) {
      var sso = event.target.closest('a[data-sso-key]');
      if (sso) {
        event.preventDefault();
        openWebSso(sso.getAttribute('data-sso-key'), sso.getAttribute('href'));
        return;
      }
      var btn = event.target.closest('button[data-action]');
      if (!btn) return;
      var key = btn.getAttribute('data-key');
      if (btn.getAttribute('data-action') === 'port') {
        editPort(key, btn.getAttribute('data-port'));
      } else if (btn.getAttribute('data-action') === 'rename') {
        renameDevice(key, btn.getAttribute('data-name'));
      } else if (btn.getAttribute('data-action') === 'delete') {
        removeDevice(key);
      } else if (btn.getAttribute('data-action') === 'merge') {
        openMerge(key);
      } else if (btn.getAttribute('data-action') === 'refresh') {
        refreshDevice(key, btn);
      } else if (btn.getAttribute('data-action') === 'upgrade') {
        openUpgrade(key);
      } else if (btn.getAttribute('data-action') === 'adb-grant') {
        openAdbGrant(key);
      }
    });
    load();
  });
})(window);
