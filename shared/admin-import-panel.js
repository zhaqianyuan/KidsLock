(function (global) {
  'use strict';

  var modal = null, opts = null, file = null, type = 'json';

  function byId(id) { return document.getElementById(id); }

  function html() {
    return '' +
      '<div class="modal" id="aiModal">' +
      '<div class="modal-box" style="max-width:520px">' +
      '<h2><i class="fas fa-file-import"></i> 导入题库</h2>' +
      '<div class="fld" id="aiTypeBlock"><label>文件类型</label>' +
      '<div class="btn-group" id="aiTypes"></div></div>' +
      '<div class="fld"><label>选择文件</label>' +
      '<button type="button" id="aiPick" class="primary"><i class="fas fa-folder-open"></i> 选择文件</button>' +
      '<div class="hint" id="aiFile">尚未选择文件</div>' +
      '<input type="file" id="aiFileInput" class="hidden">' +
      '</div>' +
      '<div class="fld"><label>导入方式</label>' +
      '<div style="display:flex;flex-direction:column;gap:10px">' +
      '<label style="display:flex;gap:8px;align-items:center"><input type="radio" name="aiMode" value="new" checked> 仅新增（推荐）</label>' +
      '<label style="display:flex;gap:8px;align-items:center"><input type="radio" name="aiMode" value="update"> 新增 + 更新（按 ID 覆盖）</label>' +
      '</div></div>' +
      '<div class="warn" id="aiWarn" style="display:none"></div>' +
      '<div class="modal-acts"><button type="button" id="aiCancel">取消</button><button type="button" class="primary" id="aiStart"><i class="fas fa-upload"></i> 开始导入</button></div>' +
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
    byId('aiFile').textContent = '尚未选择文件';
    hideWarn();
    renderTypes();
  }

  function showWarn(msg) {
    var w = byId('aiWarn'); w.style.display = 'block'; w.textContent = msg;
  }

  function hideWarn() {
    var w = byId('aiWarn'); w.style.display = 'none'; w.textContent = '';
  }

  function pick() { byId('aiFileInput').click(); }

  function onFile(e) {
    var f = e.target.files[0];
    if (!f) return;
    var ok = type === 'xlsx' ? /\.xlsx$/i.test(f.name) : /\.json$/i.test(f.name);
    if (!ok) {
      file = null;
      byId('aiFile').textContent = '文件类型不匹配，请选择 ' + label(type);
      showWarn('请选择 ' + label(type) + ' 文件');
      return;
    }
    file = f;
    hideWarn();
    byId('aiFile').textContent = f.name + '（' + (f.size / 1024).toFixed(1) + ' KB）';
  }

  function success(j, update) {
    var parts = ['新增 ' + (j.added || 0) + ' 道'];
    if (update) parts.push('更新 ' + (j.updated || 0) + ' 道');
    if (j.skipped) parts.push('跳过已存在 ' + j.skipped + ' 道');
    if (j.skipped_dup) parts.push('跳过重复 ' + j.skipped_dup + ' 道');
    return '导入完成：' + parts.join('，');
  }

  async function start() {
    if (!file) { showWarn('请选择 ' + label(type) + ' 文件'); return; }
    var mode = document.querySelector('input[name="aiMode"]:checked').value;
    var update = mode === 'update';
    var btn = byId('aiStart'); btn.disabled = true;
    hideWarn();
    try {
      var j = await opts.onImport(file, type, update);
      close();
      if (opts.notify) opts.notify(success(j || {}, update));
    } catch (e) {
      showWarn(e.message || '导入失败');
      if (opts.notify) opts.notify(e.message || '导入失败', true);
    } finally {
      btn.disabled = false;
    }
  }

  function open(t) {
    type = t || (opts.allowedTypes || ['json'])[0];
    if ((opts.allowedTypes || []).indexOf(type) < 0) type = (opts.allowedTypes || ['json'])[0];
    file = null;
    byId('aiFileInput').value = '';
    byId('aiFile').textContent = '尚未选择文件';
    document.querySelector('input[name="aiMode"][value="new"]').checked = true;
    hideWarn();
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

  global.AdminImportPanel = { init: init, open: open, close: close };
})(window);
