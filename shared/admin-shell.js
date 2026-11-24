(function (global) {
  'use strict';

  var UI = global.UiMessages || {get: function (s, k, f) { return f == null ? k : f; }};
  function ui(key, fallback) { return UI.get('admin', key, fallback == null ? key : fallback); }

  function toolbarHtml(features) {
    var f = features || {};
    var html = [
      '<button class="primary" id="addBtn" disabled><i class="fas fa-plus-circle"></i> ' + ui('ADD', '新增题目') + '</button>',
      '<button id="delSelBtn" disabled><i class="fas fa-trash-alt"></i> ' + ui('DELETE_SELECTED', '删除选中') + '</button>',
      '<button id="subjectsBtn" disabled><i class="fas fa-tags"></i> ' + ui('SUBJECTS', '学科管理') + '</button>'
    ];
    if (f.mastery) {
      html.push('<button id="masteryBtn" disabled><i class="fas fa-chart-simple"></i> ' + ui('MASTERY', '掌握度') + '</button>');
    }
    if (f.excel) {
      html.push(
        '<div class="import-menu-wrap">',
        '<button id="importBtn" title="' + ui('IMPORT_TITLE', '导入题库') + '"><i class="fas fa-file-import"></i> ' + ui('IMPORT', '导入') + ' <i class="fas fa-caret-down" style="font-size:11px"></i></button>',
        '<div class="import-menu" id="importMenu">',
        '<button id="importExcelBtn"><i class="fas fa-file-excel"></i> ' + ui('IMPORT_EXCEL', '导入 Excel (.xlsx)') + '</button>',
        '<button id="importJsonBtn"><i class="fas fa-file-code"></i> ' + ui('IMPORT_JSON', '导入 JSON (.json)') + '</button>',
        '</div></div>',
        '<div class="import-menu-wrap">',
        '<button id="exportMenuBtn" title="' + ui('EXPORT_TITLE', '导出题库') + '"><i class="fas fa-file-export"></i> ' + ui('EXPORT', '导出') + ' <i class="fas fa-caret-down" style="font-size:11px"></i></button>',
        '<div class="import-menu" id="exportMenu">',
        '<button id="exportExcelBtn"><i class="fas fa-file-excel"></i> ' + ui('EXPORT_EXCEL', '导出 Excel') + '</button>',
        '<button id="exportJsonBtn"><i class="fas fa-file-code"></i> ' + ui('EXPORT_JSON', '导出 JSON') + '</button>',
        '</div></div>'
      );
    } else {
      html.push(
        '<button id="importJsonBtn"><i class="fas fa-file-import"></i> ' + ui('IMPORT_JSON', '导入 JSON') + '</button>',
        '<button id="exportJsonBtn" disabled><i class="fas fa-file-export"></i> ' + ui('EXPORT_JSON', '导出 JSON') + '</button>'
      );
    }
    if (f.restore) {
      html.push('<button id="restoreBtn"><i class="fas fa-clock-rotate-left"></i> ' + ui('RESTORE', '恢复备份') + '</button>');
    }
    html.push('<button type="button" onclick="location.href=\'/devices\'"><i class="fas fa-server"></i> ' + ui('BACK_DEVICES', '返回设备列表') + '</button>');
    if (f.reset) {
      html.push('<button class="danger" id="resetBtn"><i class="fas fa-rotate-left"></i> ' + ui('RESET', '恢复默认') + '</button>');
    }
    if (f.backToWeb) {
      html.push('<button onclick="location.href=\'/dashboard\'"><i class="fas fa-arrow-left"></i> ' + ui('BACK_WEB', '返回 Web 管理') + '</button>');
    }
    return html.join('');
  }

  function filtersHtml() {
    return [
      '<select id="filterSubject"><option value="">' + ui('ALL_SUBJECTS', '全部学科') + '</option></select>',
      '<select id="filterGrade"><option value="">' + ui('ALL_GRADES', '全部年级') + '</option></select>',
      '<select id="filterType"><option value="">' + ui('ALL_TYPES', '全部题型') + '</option><option value="choice">' + ui('CHOICE', '选择题') + '</option><option value="bool">' + ui('BOOL', '判断题') + '</option></select>',
      '<select id="filterUnit"><option value="">' + ui('ALL_UNITS', '全部单元') + '</option></select>',
      '<select id="filterKnowledge"><option value="">' + ui('ALL_KNOWLEDGE', '全部知识点') + '</option></select>',
      '<select id="filterDup"><option value="">' + ui('ALL_DUPLICATES', '全部（含重复）') + '</option><option value="dup">' + ui('DUP_ONLY', '仅疑似重复') + '</option><option value="nodup">' + ui('NODUP_ONLY', '仅非重复') + '</option></select>',
      '<button id="clearFiltersBtn" title="' + ui('CLEAR_FILTERS', '清空筛选') + '"><i class="fas fa-filter-circle-xmark"></i></button>'
    ].join('');
  }

  function mountFilters() {
    var box = document.getElementById('adminFilters');
    if (box) box.innerHTML = filtersHtml();
  }

  function searchStatsHtml() {
    return [
      '<div class="search-box"><i class="fas fa-search"></i><input type="text" id="searchInput" placeholder="' + ui('SEARCH_PLACEHOLDER', '搜索ID/学科/知识点/题目/选项/答案...（多个关键字用空格分隔）') + '"><button type="button" class="search-clear" id="searchClearBtn" title="' + ui('CLEAR_SEARCH', '清空搜索') + '" aria-label="' + ui('CLEAR_SEARCH', '清空搜索') + '"><i class="fas fa-times"></i></button></div>',
      '<span class="stats" id="statsText">' + ui('LOADING', '加载中...') + '</span>'
    ].join('');
  }

  function bindSearchClear() {
    var input = document.getElementById('searchInput');
    var btn = document.getElementById('searchClearBtn');
    if (!input || !btn) return;
    function sync() { btn.style.display = input.value ? 'flex' : 'none'; }
    input.addEventListener('input', sync);
    btn.onclick = function () {
      input.value = '';
      sync();
      input.dispatchEvent(new Event('input', {bubbles: true}));
      input.focus();
    };
    sync();
  }

  function mountSearchStats() {
    var box = document.getElementById('adminSearchStats');
    if (box) { box.innerHTML = searchStatsHtml(); bindSearchClear(); }
  }

  var esc = global.AdminCommon.escapeHtml;

  function mountHeader(config) {
    var c = config || {};
    var icon = c.headerIcon || 'fa-pen-to-square';
    var color = c.headerIconColor || '#1d6f9c';
    var subIcon = c.subtitleIcon === undefined ? 'fa-database' : c.subtitleIcon;
    var title = esc(c.title || ui('HEADER_TITLE', '题库后台 · 编辑器'));
    var version = c.version ? ' <span class="admin-version">' + esc(c.version) + '</span>' : '';
    var subtitle = esc(c.subtitle || ui('HEADER_SUBTITLE', '正在读取题库文件...'));
    var box = document.getElementById('adminHeader');
    if (box) {
      box.innerHTML = '<h1><i class="fas ' + icon + '" style="color:' + color + '"></i> ' + title + version + '</h1>' +
        '<div class="subhead" id="subhead">' +
        (subIcon ? '<i class="fas ' + subIcon + '"></i> ' : '') + subtitle +
        ' <span class="status" id="saveStatus"><i class="fas fa-circle" style="color:#7f9eb3;font-size:8px"></i> ' + ui('WAITING', '等待加载') + '</span>' +
        '</div>';
    }
  }

  function mountFooter(config) {
    var c = config || {};
    var note = esc(c.footerNote || '');
    var box = document.getElementById('adminFooter');
    if (box) {
      box.innerHTML = note ? '<div class="footer"><span class="muted" style="margin-left:auto">' + note + '</span></div>' : '';
    }
  }

  function mountTableFrame() {
    var box = document.getElementById('adminTableFrame');
    if (box) box.innerHTML = '<div class="table-container" id="tableBox"><div class="loading"><i class="fas fa-spinner fa-spin"></i> ' + ui('LOADING_BANK', '正在加载题库...') + '</div></div>';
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
    var c = {saving: '#e6a23c', saved: '#67c23a', error: '#f56c6c', idle: '#7f9eb3'}[state] || '#7f9eb3';
    var ico = {saving: 'fa-spinner fa-spin', saved: 'fa-check-circle', error: 'fa-exclamation-circle', idle: 'fa-circle'}[state] || 'fa-circle';
    var sz = state === 'idle' ? '8px' : '14px';
    el.innerHTML = '<i class="fas ' + ico + '" style="color:' + c + ';font-size:' + sz + '"></i> ' + text;
  }

  function mountToolbar(features) {
    var box = document.getElementById('adminToolbar');
    if (!box) return;
    box.innerHTML = toolbarHtml(features);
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
    if (w) { w.textContent = msg; w.style.display = 'block'; }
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

  global.AdminShell = {
    mountToolbar: mountToolbar, mountFilters: mountFilters, mountSearchStats: mountSearchStats,
    mountHeader: mountHeader, mountFooter: mountFooter, mountTableFrame: mountTableFrame,
    mountToast: mountToast, toast: toast, setStatus: setStatus, mountPageWarn: mountPageWarn,
    showPageWarn: showPageWarn, showFieldError: showFieldError, clearFieldError: clearFieldError,
    clearFieldErrors: clearFieldErrors, showFormError: showFormError, clearFormError: clearFormError
  };
})(window);
