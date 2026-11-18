(function (global) {
  'use strict';

  function render(opts) {
    var list = opts.list || [];
    var total = opts.total || 0;
    var selected = opts.selected || new Set();
    var tableBox = opts.tableBox;
    var statsText = opts.statsText;

    if (statsText) {
      statsText.innerHTML = global.AdminCore.statsHtml({
        total: total,
        shown: list.length,
        hasFilter: opts.hasFilter,
        totalBad: opts.totalBad,
        totalDup: opts.totalDup
      });
    }

    if (!tableBox) return;

    if (list.length === 0) {
      tableBox.innerHTML = global.AdminCore.emptyHtml(opts.hasFilter);
      return;
    }

    tableBox.innerHTML = global.AdminCore.tableHtml(list, {
      selected: selected,
      isDup: opts.isDup,
      typeLabel: opts.typeLabel,
      appEligible: opts.appEligible,
      answerProblem: opts.answerProblem,
      esc: opts.esc,
      attr: opts.attr
    });

    tableBox.querySelectorAll('.rowCk').forEach(function (c) {
      c.onchange = function () {
        if (c.checked) selected.add(c.dataset.id);
        else selected.delete(c.dataset.id);
        if (opts.onSelectionChange) opts.onSelectionChange();
      };
    });
    tableBox.querySelectorAll('.editBtn').forEach(function (b) {
      b.onclick = function () { if (opts.onEdit) opts.onEdit(b.dataset.id); };
    });
    tableBox.querySelectorAll('.delBtn').forEach(function (b) {
      b.onclick = function () { if (opts.onDelete) opts.onDelete(b.dataset.id); };
    });

    var all = tableBox.querySelectorAll('.rowCk');
    var selAll = tableBox.querySelector('#selAll');
    if (selAll) {
      selAll.checked = all.length > 0 && Array.from(all).every(function (c) { return c.checked; });
      selAll.onchange = function () {
        all.forEach(function (c) {
          c.checked = selAll.checked;
          if (c.checked) selected.add(c.dataset.id);
          else selected.delete(c.dataset.id);
        });
        if (opts.onSelectionChange) opts.onSelectionChange();
      };
    }
    if (opts.onSelectionChange) opts.onSelectionChange();
  }

  global.AdminList = { render: render };
})(window);
