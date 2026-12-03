(function () {
  'use strict';

  window.filterAppList = function (id, q) {
    q = (q || '').toLowerCase();
    var box = document.getElementById(id);
    if (!box) return;
    var labels = box.getElementsByTagName('label');
    for (var i = 0; i < labels.length; i++) {
      var name = labels[i].getAttribute('data-name') || '';
      labels[i].style.display = name.indexOf(q) >= 0 ? 'block' : 'none';
    }
  };

  if (location.search.indexOf('scroll=1') >= 0) {
    var logList = document.getElementById('logList');
    if (logList) {
      window.addEventListener('load', function () { logList.scrollIntoView(); });
    }
  }

  var el = document.getElementById('countdown');
  if (!el) return;
  var remain = parseInt(el.getAttribute('data-remain') || '0', 10);
  if (!remain) return;
  var done = el.getAttribute('data-done') || '';
  var timer = setInterval(function () {
    remain--;
    if (remain <= 0) {
      el.textContent = done;
      clearInterval(timer);
      return;
    }
    var m = Math.floor(remain / 60);
    var s = remain % 60;
    el.textContent = (m < 10 ? '0' : '') + m + ':' + (s < 10 ? '0' : '') + s;
  }, 1000);

})();

  document.addEventListener('click', function (e) {
    var el = e.target && e.target.closest ? e.target.closest('[data-action]') : null;
    if (!el) return;
    var action = el.getAttribute('data-action');
    if (action === 'reload') { location.reload(); return; }
    var fn = window[action];
    if (typeof fn === 'function') fn(el.getAttribute('data-arg') || undefined);
  });

  document.addEventListener('change', function (e) {
    var el = e.target;
    if (!el || !el.matches) return;
    var change = el.getAttribute('data-action-change');
    if (change && typeof window[change] === 'function') window[change](el);
    var sel = el.getAttribute('data-toggle-disable');
    if (sel) {
      var target = document.querySelector(sel);
      if (target) target.disabled = !el.checked;
    }
  });

  document.addEventListener('input', function (e) {
    var el = e.target;
    if (!el || !el.getAttribute) return;
    var list = el.getAttribute('data-filter-list');
    if (list && typeof window.filterAppList === 'function') {
      window.filterAppList(list, el.value);
    }
  });
