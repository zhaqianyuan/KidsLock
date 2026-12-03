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
    chooseFile: '请选择 {0} 文件',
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

  function byId(id) { return document.getElementById(id); }

  function html() {
    return '' +
      '<div class="modal" id="aiModal">' +
      '<div class="modal-box" style="max-width:520px">' +
      '<h2><i class="fas fa-file-import"></i> ' + TEXT.dialogTitle + '</h2>' +
      '<div class="fld" id="aiTypeBlock"><label>' + TEXT.fileType + '</label>' +
      '<div class="btn-group" id="aiTypes"></div></div>' +
      '<div class="fld"><label>' + TEXT.chooseFileLabel + '</label>' +
      '<button type="button" id="aiPick" class="primary"><i class="fas fa-folder-open"></i> ' + TEXT.chooseFileLabel + '</button>' +
      '<div class="hint" id="aiFile">' + TEXT.noFile + '</div>' +
      '<input type="file" id="aiFileInput" class="hidden">' +
      '</div>' +
      '<div class="fld"><label>' + TEXT.importMode + '</label>' +
      '<div style="display:flex;flex-direction:column;gap:10px">' +
      '<label style="display:flex;gap:8px;align-items:center"><input type="radio" name="aiMode" value="new" checked> ' + TEXT.modeNew + '</label>' +
      '<label style="display:flex;gap:8px;align-items:center"><input type="radio" name="aiMode" value="update"> ' + TEXT.modeUpdate + '</label>' +
      '</div></div>' +
      '<div class="modal-acts"><button type="button" id="aiCancel">' + TEXT.cancel + '</button><button type="button" class="primary" id="aiStart"><i class="fas fa-upload"></i> ' + TEXT.start + '</button></div>' +
      '</div></div>';
  }

  function label(t) { return t === 'xlsx' ? 'Excel (.xlsx)' : 'JSON (.json)'; }

  function renderTypes() {
    var box = byId('aiTypes');
    box.innerHTML = '';
    (opts.allowedTypes || ['json']).forEach(function (t) {
      var b = document.createElement('button');
      b.type = 'button';
      b.textContent = label(t);
      b.className = t === type ? 'primary' : '';
      b.onclick = function () { setType(t); };
      box.appendChild(b);
    });
    byId('aiTypeBlock').style.display = (opts.allowedTypes || []).length > 1 ? '' : 'none';
    byId('aiFileInput').accept = type === 'xlsx' ? '.xlsx' : '.json';
  }

  function setType(t) {
    type = t;
    file = null;
    byId('aiFileInput').value = '';
    byId('aiFile').textContent = TEXT.noFile;
    renderTypes();
  }

  function pick() { byId('aiFileInput').click(); }

  var MAX_IMPORT_BYTES = 32 * 1024 * 1024;
  var MAX_IMPORT_LABEL = '32MB';

  function onFile(e) {
    var f = e.target.files[0];
    if (!f) return;
    var ok = type === 'xlsx' ? /\.xlsx$/i.test(f.name) : /\.json$/i.test(f.name);
    if (!ok) {
      file = null;
      byId('aiFile').textContent = fill(TEXT.typeMismatch, [label(type)]);
      if (opts.notify) opts.notify(fill(TEXT.chooseFile, [label(type)]), true);
      return;
    }
    if (f.size > MAX_IMPORT_BYTES) {
      file = null;
      var tooBig = fill(TEXT.tooBig, [MAX_IMPORT_LABEL]);
      byId('aiFile').textContent = tooBig;
      if (opts.notify) opts.notify(tooBig, true);
      return;
    }
    file = f;
    byId('aiFile').textContent = f.name + '（' + (f.size / 1024).toFixed(1) + ' KB）';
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
    var mode = document.querySelector('input[name="aiMode"]:checked').value;
    var update = mode === 'update';
    var btn = byId('aiStart'); btn.disabled = true;
    try {
      var j = await opts.onImport(file, type, update);
      close();
      if (opts.notify) opts.notify(success(j || {}, update));
    } catch (e) {
      if (opts.notify) opts.notify(e && e.message ? e.message : '导入失败', true);
    } finally {
      btn.disabled = false;
    }
  }

  function open(t) {
    type = t || (opts.allowedTypes || ['json'])[0];
    if ((opts.allowedTypes || []).indexOf(type) < 0) type = (opts.allowedTypes || ['json'])[0];
    file = null;
    byId('aiFileInput').value = '';
    byId('aiFile').textContent = TEXT.noFile;
    document.querySelector('input[name="aiMode"][value="new"]').checked = true;
    renderTypes();
    modal.classList.add('active');
  }

  function close() { modal.classList.remove('active'); }

  function init(options) {
    opts = options;
    if (modal) return;
    document.body.insertAdjacentHTML('beforeend', html());
    modal = byId('aiModal');
    byId('aiPick').onclick = pick;
    byId('aiFileInput').addEventListener('change', onFile);
    byId('aiCancel').onclick = close;
    byId('aiStart').onclick = start;
    modal.addEventListener('click', function (e) { if (e.target === modal) close(); });
  }

  global.AdminImportPanel = { init: init, open: open };
})(window);
