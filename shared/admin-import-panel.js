(function (global) {
  'use strict';

  var TEXT = {
    dialogTitle: '导入题库',
    fileType: '文件类型',
    chooseFile: '请选择 {0} 文件',
    chooseFileLabel: '选择文件',
    importMode: '导入方式',
    modeNew: '仅新增（推荐）',
    modeUpdate: '新增 + 更新（按 ID 覆盖）',
    cancel: '取消',
    start: '开始导入',
    noFile: '尚未选择文件',
    typeMismatch: '文件类型不匹配，请选择 {0}',
    tooBig: '文件超过 {0}，请拆分后再导入',
    added: '新增 {0} 道',
    updated: '更新 {0} 道',
    skippedDup: '跳过重复 {0} 道',
    skippedType: '跳过题型不支持 {0} 道',
    skippedHigh: '选项超限 {0} 道',
    skippedLow: '选项不足 {0} 道',
    done: '导入完成：{0}',
    failed: '导入失败'
  };

  function fill(tpl, values) {
    return String(tpl).replace(/\{(\d+)\}/g, function (m, i) {
      return values[i] == null ? '' : values[i];
    });
  }

  var modal = null, opts = null, file = null, type = 'json';
  var C = global.AdminCommon;

  function inModal(id) { return modal ? modal.querySelector('#' + id) : null; }

  function label(t) { return t === 'xlsx' ? 'Excel (.xlsx)' : 'JSON (.json)'; }

  function renderTypes() {
    var box = inModal('aiTypes');
    if (!box) return;
    box.textContent = '';
    var types = opts.allowedTypes || ['json'];
    types.forEach(function (t) {
      var b = document.createElement('button');
      b.type = 'button';
      b.textContent = label(t);
      b.className = t === type ? 'primary' : '';
      b.onclick = function () { setType(t); };
      box.appendChild(b);
    });
    inModal('aiTypeBlock').classList.toggle('hidden', types.length <= 1);
    inModal('aiFileInput').accept = type === 'xlsx' ? '.xlsx' : '.json';
  }

  function setType(t) {
    type = t;
    file = null;
    inModal('aiFileInput').value = '';
    inModal('aiFile').textContent = TEXT.noFile;
    renderTypes();
  }

  function pick() { inModal('aiFileInput').click(); }

  var MAX_IMPORT_BYTES = 32 * 1024 * 1024;
  var MAX_IMPORT_LABEL = '32MB';

  function onFile(e) {
    var f = e.target.files[0];
    if (!f) return;
    var ok = type === 'xlsx' ? /\.xlsx$/i.test(f.name) : /\.json$/i.test(f.name);
    if (!ok) {
      file = null;
      inModal('aiFile').textContent = fill(TEXT.typeMismatch, [label(type)]);
      if (opts.notify) opts.notify(fill(TEXT.chooseFile, [label(type)]), true);
      return;
    }
    if (f.size > MAX_IMPORT_BYTES) {
      file = null;
      var tooBig = fill(TEXT.tooBig, [MAX_IMPORT_LABEL]);
      inModal('aiFile').textContent = tooBig;
      if (opts.notify) opts.notify(tooBig, true);
      return;
    }
    file = f;
    inModal('aiFile').textContent = f.name + '（' + (f.size / 1024).toFixed(1) + ' KB）';
  }

  function success(j, update) {
    var parts = [fill(TEXT.added, [j.added || 0])];
    if (update) parts.push(fill(TEXT.updated, [j.updated || 0]));
    if (j.skipped_dup) parts.push(fill(TEXT.skippedDup, [j.skipped_dup]));
    if (j.skipped_type) parts.push(fill(TEXT.skippedType, [j.skipped_type]));
    if (j.skipped_options_high) parts.push(fill(TEXT.skippedHigh, [j.skipped_options_high]));
    if (j.skipped_options_low) parts.push(fill(TEXT.skippedLow, [j.skipped_options_low]));
    return fill(TEXT.done, [parts.join('，')]);
  }

  async function start() {
    if (!file) { if (opts.notify) opts.notify(fill(TEXT.chooseFile, [label(type)]), true); return; }
    var update = !!inModal('aiModeUpdate').checked;
    var btn = inModal('aiStart'); btn.disabled = true;
    try {
      var j = await opts.onImport(file, type, update);
      close();
      if (opts.notify) opts.notify(success(j || {}, update));
    } catch (e) {
      if (opts.notify) opts.notify(e && e.message ? e.message : TEXT.failed, true);
    } finally {
      btn.disabled = false;
    }
  }

  function open(t) {
    if (!modal) return;
    var types = opts.allowedTypes || ['json'];
    type = t || types[0];
    if (types.indexOf(type) < 0) type = types[0];
    file = null;
    inModal('aiFileInput').value = '';
    inModal('aiFile').textContent = TEXT.noFile;
    inModal('aiModeNew').checked = true;
    inModal('aiModeUpdate').checked = false;
    renderTypes();
    modal.classList.add('active');
  }

  function close() {
    if (modal) modal.classList.remove('active');
  }

  function init(options) {
    opts = options;
    if (modal) return;
    modal = C.cloneTpl('importModalTpl');
    if (!modal) return;
    C.applyText(modal, TEXT);
    document.body.appendChild(modal);
    inModal('aiPick').onclick = pick;
    inModal('aiFileInput').addEventListener('change', onFile);
    inModal('aiCancel').onclick = close;
    inModal('aiStart').onclick = start;
    modal.addEventListener('click', function (e) { if (e.target === modal) close(); });
  }

  global.AdminImportPanel = { init: init, open: open };
})(window);
