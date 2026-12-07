(function (global) {
  'use strict';

  var TEXT = {
    titleDefault: '题库后台 · 编辑器',
    titleBuiltin: '内置题库 · 编辑器',
    reviewDone: '复核完成',
    reviewPendingTag: '待复核',
    reviewStatusPending: '待复核 · {0} · {1}',
    reviewStatusDone: '已复核 · {0}',
    reviewDoneOk: '已复核完成',
    subtitleDefault: '正在读取题库文件...',
    subtitleBuiltin: '正在读取内置题库...',
    footerBuiltin: '内置题库暂不支持 Excel / 在线掌握度',
    shell: {
      addQuestion: '新增题目',
      deleteSelected: '删除选中',
      manageSubjects: '学科管理',
      refresh: '刷新',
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
      filterReviewAll: '全部复核状态',
      filterReviewPending: '待复核',
      filterReviewDone: '已复核',
      filterDupAll: '全部（含重复）',
      filterDupOnly: '仅疑似重复',
      filterDupNo: '仅非重复',
      clearFilters: '清空筛选',
      clearSearch: '清空搜索',
      searchPlaceholder: '搜索ID/学科/知识点/题目/选项/答案...（多个关键字用空格分隔）',
      loading: '加载中...',
      waiting: '等待加载',
      loadingBank: '正在加载题库...'
    }
  };

  var C = global.AdminCommon;

  function byId(id) { return document.getElementById(id); }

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

  /** 工具栏按钮：模板克隆 + 属性/文案填充。 */
  function toolbarButton(spec, tplId) {
    var btn = C.cloneTpl(tplId || 'adminToolbarBtnTpl');
    if (!btn) return null;
    if (spec.id) btn.setAttribute('id', spec.id);
    if (spec.className) btn.className = spec.className;
    if (spec.title) btn.setAttribute('title', spec.title);
    if (spec.href) btn.setAttribute('data-href', spec.href);
    if (spec.disabled) btn.disabled = true;
    var icon = btn.querySelector('i');
    if (icon && spec.icon) icon.className = 'fas ' + spec.icon;
    var label = btn.querySelector('[data-field="label"]');
    if (label) label.textContent = spec.label || '';
    return btn;
  }

  /** 导入/导出下拉组：外层模板 + 菜单项模板。 */
  function menuGroup(spec) {
    var wrap = C.cloneTpl('adminMenuTpl');
    if (!wrap) return null;
    var btn = wrap.querySelector('button');
    btn.setAttribute('id', spec.id);
    btn.setAttribute('title', spec.title);
    btn.querySelector('i').className = 'fas ' + spec.icon;
    btn.querySelector('[data-field="label"]').textContent = spec.label;
    var menu = wrap.querySelector('.import-menu');
    menu.setAttribute('id', spec.menuId);
    (spec.items || []).forEach(function (item) {
      var node = toolbarButton(item, 'adminMenuItemTpl');
      if (node) menu.appendChild(node);
    });
    return wrap;
  }

  function toolbarNodes(features) {
    var f = features || {};
    var nodes = [
      toolbarButton({ id: 'addBtn', className: 'primary', icon: 'fa-plus-circle', label: TEXT.shell.addQuestion, disabled: true }),
      toolbarButton({ id: 'delSelBtn', icon: 'fa-trash-alt', label: TEXT.shell.deleteSelected, disabled: true }),
      toolbarButton({ id: 'subjectsBtn', icon: 'fa-tags', label: TEXT.shell.manageSubjects, disabled: true }),
      toolbarButton({ id: 'refreshBtn', icon: 'fa-rotate', label: TEXT.shell.refresh, disabled: true })
    ];
    if (f.mastery) {
      nodes.push(toolbarButton({ id: 'masteryBtn', icon: 'fa-chart-simple', label: TEXT.shell.mastery, disabled: true }));
    }
    if (f.excel) {
      nodes.push(menuGroup({
        id: 'importBtn', title: TEXT.shell.importMenu, icon: 'fa-file-import',
        label: TEXT.shell.import, menuId: 'importMenu',
        items: [
          { id: 'importExcelBtn', icon: 'fa-file-excel', label: TEXT.shell.importExcel },
          { id: 'importJsonBtn', icon: 'fa-file-code', label: TEXT.shell.importJson }
        ]
      }));
      nodes.push(menuGroup({
        id: 'exportMenuBtn', title: TEXT.shell.exportMenu, icon: 'fa-file-export',
        label: TEXT.shell.export, menuId: 'exportMenu',
        items: [
          { id: 'exportExcelBtn', icon: 'fa-file-excel', label: TEXT.shell.exportExcel },
          { id: 'exportJsonBtn', icon: 'fa-file-code', label: TEXT.shell.exportJson }
        ]
      }));
    } else {
      nodes.push(toolbarButton({ id: 'importJsonBtn', icon: 'fa-file-import', label: TEXT.shell.importJsonShort }));
      nodes.push(toolbarButton({ id: 'exportJsonBtn', icon: 'fa-file-export', label: TEXT.shell.exportJsonShort, disabled: true }));
    }
    if (f.restore) {
      nodes.push(toolbarButton({ id: 'restoreBtn', icon: 'fa-clock-rotate-left', label: TEXT.shell.restoreBackup }));
    }
    if (f.backToDevices) {
      nodes.push(toolbarButton({ icon: 'fa-server', label: TEXT.shell.backDevices, href: '/devices' }));
    }
    if (f.reset) {
      nodes.push(toolbarButton({ id: 'resetBtn', className: 'danger', icon: 'fa-rotate-left', label: TEXT.shell.resetDefault }));
    }
    if (f.backToWeb) {
      nodes.push(toolbarButton({ icon: 'fa-arrow-left', label: TEXT.shell.backWeb, href: '/dashboard' }));
    }
    return nodes.filter(Boolean);
  }

  function mountToolbar(features) {
    var box = byId('adminToolbar');
    if (!box) return;
    box.textContent = '';
    var frag = document.createDocumentFragment();
    toolbarNodes(features).forEach(function (node) { frag.appendChild(node); });
    box.appendChild(frag);
    Array.prototype.forEach.call(box.querySelectorAll('[data-href]'), function (btn) {
      var href = btn.getAttribute('data-href') || '';
      if (href !== '/devices' && href !== '/dashboard') return;
      btn.addEventListener('click', function () { location.href = href; });
    });
  }

  function mountFilters() {
    var box = byId('adminFilters');
    if (!box) return;
    var frag = C.cloneTplAll('adminFiltersTpl');
    if (!frag) return;
    C.applyText(frag, TEXT);
    box.textContent = '';
    box.appendChild(frag);
  }

  function bindSearchClear() {
    var input = byId('searchInput');
    var btn = byId('searchClearBtn');
    if (!input || !btn) return;
    function sync() { btn.classList.toggle('show', !!input.value); }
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
    var box = byId('adminSearchStats');
    if (!box) return;
    var frag = C.cloneTplAll('adminSearchStatsTpl');
    if (!frag) return;
    C.applyText(frag, TEXT);
    box.textContent = '';
    box.appendChild(frag);
    bindSearchClear();
  }

  function mountHeader(config) {
    var c = config || {};
    var box = byId('adminHeader');
    if (!box) return;
    var frag = C.cloneTplAll('adminHeaderTpl');
    if (!frag) return;
    var builtin = c.mode === 'builtin';
    var icon = safeClass(c.headerIcon, 'fa-pen-to-square');
    var color = safeColor(c.headerIconColor);
    var subIcon = c.subtitleIcon === undefined ? 'fa-database' : safeClass(c.subtitleIcon, '');

    var iconEl = frag.querySelector('#headerIcon');
    iconEl.className = 'fas ' + icon;
    iconEl.style.color = color;
    frag.querySelector('#headerTitle').textContent =
      c.title || (builtin ? TEXT.titleBuiltin : TEXT.titleDefault);
    var versionEl = frag.querySelector('#headerVersion');
    if (c.version) versionEl.textContent = c.version;
    else versionEl.remove();
    var subEl = frag.querySelector('#subheadIcon');
    if (subIcon) subEl.className = 'fas ' + subIcon;
    else subEl.remove();
    frag.querySelector('#subheadText').textContent =
      c.subtitle || (builtin ? TEXT.subtitleBuiltin : TEXT.subtitleDefault);
    frag.querySelector('#saveStatusText').textContent = TEXT.shell.waiting;

    box.textContent = '';
    box.appendChild(frag);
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
    var note = c.footerNote || (c.mode === 'builtin' ? TEXT.footerBuiltin : '');
    var box = byId('adminFooter');
    if (!box) return;
    box.textContent = '';
    if (!note) return;
    var frag = C.cloneTplAll('adminFooterTpl');
    if (!frag) return;
    frag.querySelector('[data-field="note"]').textContent = note;
    box.appendChild(frag);
  }

  function mountTableFrame() {
    var box = byId('adminTableFrame');
    if (!box) return;
    var node = C.cloneTpl('adminTableFrameTpl');
    if (!node) return;
    C.applyText(node, TEXT);
    box.textContent = '';
    box.appendChild(node);
  }

  function mountToast() {
    var box = byId('adminToast');
    if (!box) return;
    var node = C.cloneTpl('adminToastTpl');
    if (!node) return;
    box.textContent = '';
    box.appendChild(node);
  }

  function mountPageWarn() {
    var box = byId('adminPageWarn');
    if (!box) return;
    var node = C.cloneTpl('adminPageWarnTpl');
    if (!node) return;
    box.textContent = '';
    box.appendChild(node);
  }

  function showPageWarn(text) {
    var el = byId('pageWarn');
    if (!el) return;
    el.textContent = text;
    el.classList.remove('hidden');
  }

  var toastTimer = null;
  function toast(text, isError) {
    var el = byId('toast');
    if (!el) return;
    el.textContent = text;
    el.classList.add('show');
    el.classList.toggle('error', !!isError);
    if (toastTimer) clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { el.classList.remove('show', 'error'); }, isError ? 2600 : 2200);
  }

  function setStatus(state, text) {
    var icon = byId('saveStatusIcon');
    var label = byId('saveStatusText');
    if (!icon && !label) return;
    var color = { saving: '#e6a23c', saved: '#67c23a', error: '#f56c6c', idle: '#7f9eb3' }[state] || '#7f9eb3';
    var ico = { saving: 'fa-spinner fa-spin', saved: 'fa-check-circle', error: 'fa-exclamation-circle', idle: 'fa-circle' }[state] || 'fa-circle';
    var size = state === 'idle' ? '8px' : '14px';
    if (icon) {
      icon.className = 'fas ' + ico + ' status-dot';
      icon.style.color = color;
      icon.style.fontSize = size;
    }
    if (label) label.textContent = text == null ? '' : String(text);
  }

  function clearFieldError(fieldId, errorId) {
    var el = byId(fieldId);
    if (el) {
      el.classList.remove('bad-input', 'bad-action');
      el.removeAttribute('aria-invalid');
      el.removeAttribute('aria-describedby');
    }
    var w = byId(errorId || (fieldId + 'Error'));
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
    var el = byId(fieldId);
    var errorId = opts.errorId || (fieldId + 'Error');
    var w = byId(errorId);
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
    var el = byId(formId);
    if (!el) return;
    el.textContent = msg;
    el.style.display = 'block';
  }

  function clearFormError(formId) {
    var el = byId(formId);
    if (!el) return;
    el.textContent = '';
    el.style.display = 'none';
  }

  global.AdminShell = { mountToolbar: mountToolbar, mountFilters: mountFilters, mountSearchStats: mountSearchStats, mountHeader: mountHeader, mountFooter: mountFooter, mountTableFrame: mountTableFrame, mountToast: mountToast, toast: toast, setStatus: setStatus, mountPageWarn: mountPageWarn, showPageWarn: showPageWarn, showFieldError: showFieldError, clearFieldError: clearFieldError, clearFieldErrors: clearFieldErrors, showFormError: showFormError, clearFormError: clearFormError };
})(window);
