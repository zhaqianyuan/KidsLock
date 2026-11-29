(function () {
  'use strict';

  var overlay = null;
  var current = null;

  function buildOverlay() {
    var d = document.createElement('div');
    d.className = 'app-picker-overlay';
    d.innerHTML = '<div class="app-picker-dialog">'
      + '<div class="app-picker-head"><b class="app-picker-title"></b>'
      + '<button type=button class="app-picker-close" aria-label="close">×</button></div>'
      + '<input type=text class="app-picker-search">'
      + '<div class="app-picker-body"></div>'
      + '<div class="app-picker-foot">'
      + '<span class="app-picker-selected"></span>'
      + '<button type=button data-act=all>全选</button>'
      + '<button type=button data-act=none>清空</button>'
      + '<button type=button data-act=done class="app-picker-ok">完成</button>'
      + '</div></div>';
    document.body.appendChild(d);
    return d;
  }

  function open(btn) {
    var src = document.getElementById(btn.getAttribute('data-source'));
    if (!src) return;
    if (!overlay) overlay = buildOverlay();
    current = { btn: btn, src: src, parent: src.parentNode, next: src.nextSibling };
    var body = overlay.querySelector('.app-picker-body');
    while (body.firstChild) body.removeChild(body.firstChild);
    src.hidden = false;
    body.appendChild(src);
    overlay.querySelector('.app-picker-title').textContent = btn.getAttribute('data-title') || '';
    var search = overlay.querySelector('.app-picker-search');
    search.value = '';
    search.placeholder = btn.getAttribute('data-search') || '';
    var labels = src.querySelectorAll('label[data-name]');
    for (var i = 0; i < labels.length; i++) labels[i].style.display = 'block';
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

  function update() {
    if (!current) return;
    var n = current.src.querySelectorAll('input[type=checkbox]:checked').length;
    var count = current.btn.querySelector('.ap-count');
    if (count) count.textContent = '（已选 ' + n + '）';
    var label = overlay.querySelector('.app-picker-selected');
    if (label) label.textContent = '已选 ' + n + ' 项';
  }

  document.addEventListener('click', function (e) {
    var btn = e.target.closest && e.target.closest('.app-picker-btn');
    if (btn) {
      e.preventDefault();
      open(btn);
      return;
    }
    if (!overlay || !overlay.classList.contains('open')) return;
    if (e.target === overlay || (e.target.closest && e.target.closest('.app-picker-close'))) {
      close();
      return;
    }
    var act = e.target.closest && e.target.closest('[data-act]');
    if (act) {
      var a = act.getAttribute('data-act');
      if (a === 'done') {
        update();
        close();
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
    if (e.key === 'Escape' && overlay && overlay.classList.contains('open')) close();
  });
})();
