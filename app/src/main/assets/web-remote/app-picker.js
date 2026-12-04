(function () {
  'use strict';

  /* D-34：选择器文案集中在这里（组件级 TEXT，不建全局表）。 */
  var PICKER_TEXT = {
    all: '全选',
    none: '清空',
    cancel: '取消',
    done: '完成',
    countPrefix: '（已选 ',
    countSuffix: '）',
    selectedPrefix: '已选 ',
    selectedSuffix: ' 项',
    saved: '已保存',
    saveFailedPrefix: '保存失败：',
    saveFailedSuffix: '（请重试）'
  };

  var overlay = null;
  var current = null;

  function buildOverlay() {
    var d = document.createElement('div');
    d.className = 'app-picker-overlay';
    d.innerHTML = '<div class="app-picker-dialog">'
      + '<div class="app-picker-head"><b class="app-picker-title"></b></div>'
      + '<input type=text class="app-picker-search">'
      + '<div class="app-picker-body"></div>'
      + '<div class="app-picker-error" hidden></div>'
      + '<div class="app-picker-foot">'
      + '<span class="app-picker-selected"></span>'
      + '<button type=button data-act=all>' + PICKER_TEXT.all + '</button>'
      + '<button type=button data-act=none>' + PICKER_TEXT.none + '</button>'
      + '<button type=button data-act=cancel>' + PICKER_TEXT.cancel + '</button>'
      + '<button type=button data-act=done class="app-picker-ok">' + PICKER_TEXT.done + '</button>'
      + '</div></div>';
    document.body.appendChild(d);
    return d;
  }

  function csrf() {
    var input = document.querySelector('form[action="/save"] input[name=csrf]');
    return input ? input.value : '';
  }

  function open(btn) {
    var src = document.getElementById(btn.getAttribute('data-source'));
    if (!src) return;
    if (!overlay) overlay = buildOverlay();
    var boxes = src.querySelectorAll('input[type=checkbox]');
    var initial = [];
    for (var i = 0; i < boxes.length; i++) initial.push(boxes[i].checked);
    current = {
      btn: btn, src: src, parent: src.parentNode, next: src.nextSibling,
      boxes: boxes, initial: initial, saved: false
    };
    var body = overlay.querySelector('.app-picker-body');
    while (body.firstChild) body.removeChild(body.firstChild);
    src.hidden = false;
    body.appendChild(src);
    overlay.querySelector('.app-picker-title').textContent = btn.getAttribute('data-title') || '';
    var search = overlay.querySelector('.app-picker-search');
    search.value = '';
    search.placeholder = btn.getAttribute('data-search') || '';
    var labels = src.querySelectorAll('label[data-name]');
    for (var j = 0; j < labels.length; j++) labels[j].style.display = 'block';
    hideError();
    overlay.querySelector('.app-picker-ok').disabled = false;
    overlay.classList.add('open');
    update();
    search.focus();
  }

  function close() {
    if (!current) return;
    var src = current.src;
    src.hidden = true;
    if (current.next && current.next.parentNode === current.parent) {
      current.parent.insertBefore(src, current.next);
    } else {
      current.parent.appendChild(src);
    }
    overlay.classList.remove('open');
    current = null;
  }

  function cancel() {
    if (!current) return;
    for (var i = 0; i < current.boxes.length; i++) {
      current.boxes[i].checked = current.initial[i];
    }
    update();
    close();
  }

  function update() {
    if (!current) return;
    var n = selectedCount();
    var count = current.btn.querySelector('.ap-count');
    if (count) count.textContent = PICKER_TEXT.countPrefix + n + PICKER_TEXT.countSuffix;
    var label = overlay.querySelector('.app-picker-selected');
    if (label) label.textContent = PICKER_TEXT.selectedPrefix + n + PICKER_TEXT.selectedSuffix;
  }

  function selectedCount() {
    if (!current) return 0;
    var n = 0;
    for (var i = 0; i < current.boxes.length; i++) if (current.boxes[i].checked) n++;
    return n;
  }

  function collect() {
    var packages = [];
    for (var i = 0; i < current.boxes.length; i++) {
      var box = current.boxes[i];
      if (!box.checked) continue;
      var name = box.name || '';
      var idx = name.indexOf('_');
      if (idx >= 0 && idx + 1 < name.length) packages.push(name.slice(idx + 1));
    }
    return packages;
  }

  function showError(text) {
    if (!overlay) return;
    var el = overlay.querySelector('.app-picker-error');
    el.textContent = text;
    el.hidden = false;
  }

  function hideError() {
    if (!overlay) return;
    var el = overlay.querySelector('.app-picker-error');
    el.hidden = true;
    el.textContent = '';
  }

  function toast(text) {
    var d = document.createElement('div');
    d.className = 'app-picker-toast';
    d.textContent = text;
    document.body.appendChild(d);
    setTimeout(function () { d.classList.add('show'); }, 10);
    setTimeout(function () {
      d.classList.remove('show');
      setTimeout(function () { d.remove(); }, 250);
    }, 1400);
  }

  function saveAndClose() {
    if (!current) return;
    if (current.btn.getAttribute('data-defer') === '1') {
      close();
      return;
    }
    var kind = current.btn.getAttribute('data-kind') || '';
    var okBtn = overlay.querySelector('.app-picker-ok');
    okBtn.disabled = true;
    hideError();
    fetch('/api/app/settings/apps', {
      method: 'POST',
      headers: {'Content-Type': 'application/json', 'X-CSRF-Token': csrf()},
      body: JSON.stringify({kind: kind, packages: collect()})
    }).then(function (r) {
      return r.json().catch(function () { return {ok: false}; });
    }).then(function (j) {
      if (!j || !j.ok) throw new Error((j && j.error) || 'save failed');
      current.saved = true;
      update();
      close();
      toast(PICKER_TEXT.saved);
    }).catch(function (e) {
      okBtn.disabled = false;
      showError(PICKER_TEXT.saveFailedPrefix + e.message + PICKER_TEXT.saveFailedSuffix);
    });
  }

  function refreshCounts() {
    var btns = document.querySelectorAll('.app-picker-btn');
    for (var i = 0; i < btns.length; i++) {
      var src = document.getElementById(btns[i].getAttribute('data-source'));
      if (!src) continue;
      var boxes = src.querySelectorAll('input[type=checkbox]');
      var n = 0;
      for (var j = 0; j < boxes.length; j++) if (boxes[j].checked) n++;
      var count = btns[i].querySelector('.ap-count');
      if (count) count.textContent = PICKER_TEXT.countPrefix + n + PICKER_TEXT.countSuffix;
    }
  }
  function prepare() {
    if (overlay) overlay.classList.remove('open');
    current = null;
    refreshCounts();
  }
  window.AppPicker = {refreshCounts: refreshCounts, prepare: prepare};

  document.addEventListener('click', function (e) {
    var btn = e.target.closest && e.target.closest('.app-picker-btn');
    if (btn) {
      e.preventDefault();
      open(btn);
      return;
    }
    if (!overlay || !overlay.classList.contains('open')) return;
    if (e.target === overlay) {
      cancel();
      return;
    }
    var act = e.target.closest && e.target.closest('[data-act]');
    if (act) {
      var a = act.getAttribute('data-act');
      if (a === 'done') {
        saveAndClose();
      } else if (a === 'cancel') {
        cancel();
      } else {
        var boxes = current.src.querySelectorAll('input[type=checkbox]');
        for (var i = 0; i < boxes.length; i++) boxes[i].checked = (a === 'all');
        update();
      }
    }
  });

  document.addEventListener('input', function (e) {
    if (!overlay || !overlay.classList.contains('open') || !current) return;
    if (!e.target.classList.contains('app-picker-search')) return;
    var q = e.target.value.trim().toLowerCase();
    var labels = current.src.querySelectorAll('label[data-name]');
    for (var i = 0; i < labels.length; i++) {
      var name = labels[i].getAttribute('data-name') || '';
      labels[i].style.display = (!q || name.indexOf(q) >= 0) ? 'block' : 'none';
    }
  });

  document.addEventListener('change', function (e) {
    if (current && e.target && e.target.type === 'checkbox') update();
  });

  document.addEventListener('keydown', function (e) {
    if (e.key === 'Escape' && overlay && overlay.classList.contains('open')) cancel();
  });
})();
