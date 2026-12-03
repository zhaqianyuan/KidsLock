(function (global) {
  'use strict';

  var TEXT = {
    titleDefault: '题库后台 · 编辑器',
    titleBuiltin: '内置题库 · 编辑器',
    subtitleDefault: '正在读取题库文件...',
    subtitleBuiltin: '正在读取内置题库...',
    footerBuiltin: '内置题库暂不支持 Excel / 在线掌握度',
    shell: {
      addQuestion: '新增题目',
      deleteSelected: '删除选中',
      manageSubjects: '学科管理',
      mastery: '掌握度',
      importMenu: '导入题库',
      exportMenu: '导出题库',
      import: '导入',
      export: '导出',
      importExcel: '导入 Excel (.xlsx)',
      importJson: '导入 JSON (.json)',
      exportExcel: '导出 Excel',
      exportJson: '导出 JSON',
      importJsonShort: '导入 JSON',
      exportJsonShort: '导出 JSON',
      restoreBackup: '恢复备份',
      backDevices: '返回设备列表',
      resetDefault: '恢复默认',
      backWeb: '返回 Web 管理',
      filterSubject: '全部学科',
      filterGrade: '全部年级',
      filterType: '全部题型',
      filterUnit: '全部单元',
      filterKnowledge: '全部知识点',
      filterDupAll: '全部（含重复）',
      filterDupOnly: '仅疑似重复',
      filterDupNo: '仅非重复',
      clearFilters: '清空筛选',
      searchPlaceholder: '搜索ID/学科/知识点/题目/选项/答案...（多个关键字用空格分隔）',
      loading: '加载中...',
      waiting: '等待加载',
      loadingBank: '正在加载题库...'
    }
  }
  // 管理页弹窗：统一支持 Esc 关闭（复审 N-66）
  function bindModalEscape() {
    document.addEventListener('keydown', function (e) {
      var isEsc = e.key === 'Escape' || e.keyCode === 27;
      if (!isEsc) return;
      var modal = document.querySelector('.modal.active, .modal.open');
      if (!modal) return;
      modal.classList.remove('active');
      modal.classList.remove('open');
      modal.setAttribute('aria-hidden', 'true');
    });
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', bindModalEscape);
  } else {
    bindModalEscape();
  }

  function toolbarHtml(features) {
    var f = features || {};
    var html = [
      '<button class="primary" id="addBtn" disabled><i class="fas fa-plus-circle"></i> ' + TEXT.shell.addQuestion + '</button>',
      '<button id="delSelBtn" disabled><i class="fas fa-trash-alt"></i> ' + TEXT.shell.deleteSelected + '</button>',
      '<button id="subjectsBtn" disabled><i class="fas fa-tags"></i> ' + TEXT.shell.manageSubjects + '</button>'
    ];
    if (f.mastery) {
      html.push('<button id="masteryBtn" disabled><i class="fas fa-chart-simple"></i> ' + TEXT.shell.mastery + '</button>');
    }
    if (f.excel) {
      html.push(
        '<div class="import-menu-wrap">',
        '<button id="importBtn" title="' + TEXT.shell.importMenu + '"><i class="fas fa-file-import"></i> ' + TEXT.shell.import + ' <i class="fas fa-caret-down" style="font-size:11px"></i></button>',
        '<div class="import-menu" id="importMenu">',
        '<button id="importExcelBtn"><i class="fas fa-file-excel"></i> ' + TEXT.shell.importExcel + '</button>',
        '<button id="importJsonBtn"><i class="fas fa-file-code"></i> ' + TEXT.shell.importJson + '</button>',
        '</div></div>',
        '<div class="import-menu-wrap">',
        '<button id="exportMenuBtn" title="' + TEXT.shell.exportMenu + '"><i class="fas fa-file-export"></i> ' + TEXT.shell.export + ' <i class="fas fa-caret-down" style="font-size:11px"></i></button>',
        '<div class="import-menu" id="exportMenu">',
        '<button id="exportExcelBtn"><i class="fas fa-file-excel"></i> ' + TEXT.shell.exportExcel + '</button>',
        '<button id="exportJsonBtn"><i class="fas fa-file-code"></i> ' + TEXT.shell.exportJson + '</button>',
        '</div></div>'
      );
    } else {
      html.push(
        '<button id="importJsonBtn"><i class="fas fa-file-import"></i> ' + TEXT.shell.importJsonShort + '</button>',
        '<button id="exportJsonBtn" disabled><i class="fas fa-file-export"></i> ' + TEXT.shell.exportJsonShort + '</button>'
      );
    }
    if (f.restore) {
      html.push('<button id="restoreBtn"><i class="fas fa-clock-rotate-left"></i> ' + TEXT.shell.restoreBackup + '</button>');
    }
    if (f.backToDevices) {
      html.push('<button type="button" data-href="/devices"><i class="fas fa-server"></i> ' + TEXT.shell.backDevices + '</button>');
    }
    if (f.reset) {
      html.push('<button class="danger" id="resetBtn"><i class="fas fa-rotate-left"></i> ' + TEXT.shell.resetDefault + '</button>');
    }
    if (f.backToWeb) {
      html.push('<button type="button" data-href="/dashboard"><i class="fas fa-arrow-left"></i> ' + TEXT.shell.backWeb + '</button>');
    }
    return html.join('');
  }

  var filtersHtml = [
    '<select id="filterSubject"><option value="">' + TEXT.shell.filterSubject + '</option></select>',
    '<select id="filterGrade"><option value="">' + TEXT.shell.filterGrade + '</option></select>',
    '<select id="filterType"><option value="">' + TEXT.shell.filterType + '</option><option value="choice">选择题</option><option value="bool">判断题</option></select>',
    '<select id="filterUnit"><option value="">' + TEXT.shell.filterUnit + '</option></select>',
    '<select id="filterKnowledge"><option value="">' + TEXT.shell.filterKnowledge + '</option></select>',
    '<select id="filterDup"><option value="">' + TEXT.shell.filterDupAll + '</option><option value="dup">' + TEXT.shell.filterDupOnly + '</option><option value="nodup">' + TEXT.shell.filterDupNo + '</option></select>',
    '<button id="clearFiltersBtn" title="' + TEXT.shell.clearFilters + '"><i class="fas fa-filter-circle-xmark"></i></button>'
  ].join('');

  function mountFilters() {
    var box = document.getElementById('adminFilters');
    if (box) box.innerHTML = filtersHtml;
  }



  var searchStatsHtml = [
    '<div class="search-box"><i class="fas fa-search"></i><input type="text" id="searchInput" placeholder="' + TEXT.shell.searchPlaceholder + '"><button type="button" class="search-clear" id="searchClearBtn" title="清空搜索" aria-label="清空搜索"><i class="fas fa-times"></i></button></div>',
    '<span class="stats" id="statsText">' + TEXT.shell.loading + '</span>'
  ].join('');

  function bindSearchClear() {
    var input = document.getElementById('searchInput');
    var btn = document.getElementById('searchClearBtn');
    if (!input || !btn) return;
    function sync() { btn.style.display = input.value ? 'flex' : 'none'; }
    input.addEventListener('input', sync);
    btn.onclick = function () {
      input.value = '';
      sync();
      input.dispatchEvent(new Event('input', { bubbles: true }));
      input.focus();
    };
    sync();
  }

  function mountSearchStats() {
    var box = document.getElementById('adminSearchStats');
    if (box) { box.innerHTML = searchStatsHtml; bindSearchClear(); }
  }



  var esc = global.AdminCommon.escapeHtml;
;


  function mountHeader(config) {
    var c = config || {};
    var icon = safeClass(c.headerIcon, 'fa-pen-to-square');
    var color = safeColor(c.headerIconColor);
    var subIcon = c.subtitleIcon === undefined ? 'fa-database' : safeClass(c.subtitleIcon, '');
    var builtin = c.mode === 'builtin';
    var title = esc(c.title || (builtin ? TEXT.titleBuiltin : TEXT.titleDefault));
    var version = c.version ? ' <span class="admin-version">' + esc(c.version) + '</span>' : '';
    var subtitle = esc(c.subtitle || (builtin ? TEXT.subtitleBuiltin : TEXT.subtitleDefault));
    var box = document.getElementById('adminHeader');
    if (box) {
      box.innerHTML = '<h1><i class="fas ' + icon + '" style="color:' + color + '"></i> ' + title + version + '</h1>' +
        '<div class="subhead" id="subhead">' +
        (subIcon ? '<i class="fas ' + subIcon + '"></i> ' : '') + subtitle +
        ' <span class="status" id="saveStatus"><i class="fas fa-circle" style="color:#7f9eb3;font-size:8px"></i> ' + TEXT.shell.waiting + '</span>' +
        '</div>';
    }
  }

  /** 只允许 fa- 图标类名，防止注入额外 class/style。 */
  function safeClass(value, fallback) {
    var text = String(value == null ? '' : value).trim();
    if (!text) return fallback;
    return /^[a-z0-9-]+$/i.test(text) ? text : fallback;
  }

  /** 只允许 #rgb/#rrggbb 颜色，其余回退默认色。 */
  function safeColor(value) {
    var text = String(value == null ? '' : value).trim();
    return /^#[0-9a-fA-F]{3,8}$/.test(text) ? text : '#1d6f9c';
  }

  function mountFooter(config) {
    var c = config || {};
    var note = esc(c.footerNote || (c.mode === 'builtin' ? TEXT.footerBuiltin : ''));
    var box = document.getElementById('adminFooter');
    if (box) {
    box.innerHTML = note ? '<div class="footer"><span class="muted" style="margin-left:auto">' + note + '</span></div>' : '';
    }
  }

  var tableFrameHtml = '<div class="table-container" id="tableBox"><div class="loading"><i class="fas fa-spinner fa-spin"></i> ' + TEXT.shell.loadingBank + '</div></div>';

  function mountTableFrame() {
    var box = document.getElementById('adminTableFrame');
    if (box) box.innerHTML = tableFrameHtml;
  }



  function mountToast() {
    var box = document.getElementById('adminToast');
    if (box) box.innerHTML = '<div class="toast" id="toast"></div>';
  }



  function mountPageWarn() {
    var box = document.getElementById('adminPageWarn');
    if (box) box.innerHTML = '<div class="warn" id="pageWarn" style="display:none"></div>';
  }

  function showPageWarn(text) {
    var el = document.getElementById('pageWarn');
    if (!el) return;
    el.textContent = text;
    el.style.display = 'block';
  }


  var toastTimer = null;
  function toast(text, isError) {
    var el = document.getElementById('toast');
    if (!el) return;
    el.textContent = text;
    el.classList.add('show');
    el.classList.toggle('error', !!isError);
    if (toastTimer) clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { el.classList.remove('show', 'error'); }, isError ? 2600 : 2200);
  }


  function setStatus(state, text) {
    var el = document.getElementById('saveStatus');
    if (!el) return;
    var c = { saving: '#e6a23c', saved: '#67c23a', error: '#f56c6c', idle: '#7f9eb3' }[state] || '#7f9eb3';
    var ico = { saving: 'fa-spinner fa-spin', saved: 'fa-check-circle', error: 'fa-exclamation-circle', idle: 'fa-circle' }[state] || 'fa-circle';
    var sz = state === 'idle' ? '8px' : '14px';
    el.textContent = '';
    var icon = document.createElement('i');
    icon.className = 'fas ' + ico;
    icon.style.color = c;
    icon.style.fontSize = sz;
    el.appendChild(icon);
    el.appendChild(document.createTextNode(' ' + (text == null ? '' : String(text))));
  }

  function mountToolbar(features) {
    var box = document.getElementById('adminToolbar');
    if (!box) return;
    box.innerHTML = toolbarHtml(features);
    Array.prototype.forEach.call(box.querySelectorAll('[data-href]'), function (btn) {
      var href = btn.getAttribute('data-href') || '';
      if (href !== '/devices' && href !== '/dashboard') return;
      btn.addEventListener('click', function () { location.href = href; });
    });
  }

  function clearFieldError(fieldId, errorId) {
    var el = document.getElementById(fieldId);
    if (el) {
      el.classList.remove('bad-input', 'bad-action');
      el.removeAttribute('aria-invalid');
      el.removeAttribute('aria-describedby');
    }
    var w = document.getElementById(errorId || (fieldId + 'Error'));
    if (w) { w.style.display = 'none'; w.textContent = ''; }
  }

  function clearFieldErrors(rootId) {
    var root = typeof rootId === 'string' ? document.querySelector(rootId) : rootId;
    if (!root) return;
    root.querySelectorAll('.bad-input, .bad-action').forEach(function (el) {
      el.classList.remove('bad-input', 'bad-action');
      el.removeAttribute('aria-invalid');
      el.removeAttribute('aria-describedby');
    });
    root.querySelectorAll('.field-error').forEach(function (w) {
      w.style.display = 'none';
      w.textContent = '';
    });
    root.querySelectorAll('.warn').forEach(function (w) {
      w.style.display = 'none';
      w.textContent = '';
    });
  }

  function showFieldError(fieldId, msg, opts) {
    opts = opts || {};
    var el = document.getElementById(fieldId);
    var errorId = opts.errorId || (fieldId + 'Error');
    var w = document.getElementById(errorId);
    if (el) {
      if (opts.action) el.classList.add('bad-action');
      else if (opts.mark !== false) el.classList.add('bad-input');
      el.setAttribute('aria-invalid', 'true');
      el.setAttribute('aria-describedby', errorId);
      if (opts.focus !== false) {
        var focusEl = opts.focusEl ? document.querySelector(opts.focusEl) : el;
        if (focusEl && focusEl.focus) focusEl.focus();
      }
    }
    if (w) {
      w.textContent = msg;
      w.style.display = 'block';
    }
  }

  function showFormError(formId, msg) {
    var el = document.getElementById(formId);
    if (!el) return;
    el.textContent = msg;
    el.style.display = 'block';
  }

  function clearFormError(formId) {
    var el = document.getElementById(formId);
    if (!el) return;
    el.textContent = '';
    el.style.display = 'none';
  }
  global.AdminShell = { mountToolbar: mountToolbar, mountFilters: mountFilters, mountSearchStats: mountSearchStats, mountHeader: mountHeader, mountFooter: mountFooter, mountTableFrame: mountTableFrame, mountToast: mountToast, toast: toast, setStatus: setStatus, mountPageWarn: mountPageWarn, showPageWarn: showPageWarn, showFieldError: showFieldError, clearFieldError: clearFieldError, clearFieldErrors: clearFieldErrors, showFormError: showFormError, clearFormError: clearFormError };
})(window);
