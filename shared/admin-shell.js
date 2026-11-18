(function (global) {
  'use strict';

  var online = [
    '<button class="primary" id="addBtn" disabled><i class="fas fa-plus-circle"></i> 新增题目</button>',
    '<button id="delSelBtn" disabled><i class="fas fa-trash-alt"></i> 删除选中</button>',
    '<button id="subjectsBtn" disabled><i class="fas fa-tags"></i> 学科管理</button>',
    '<button id="masteryBtn" disabled><i class="fas fa-chart-simple"></i> 掌握度</button>',
    '<div class="import-menu-wrap">',
    '<button id="importBtn" title="导入题库"><i class="fas fa-file-import"></i> 导入 <i class="fas fa-caret-down" style="font-size:11px"></i></button>',
    '<div class="import-menu" id="importMenu">',
    '<button id="importExcelBtn"><i class="fas fa-file-excel"></i> 导入 Excel (.xlsx)</button>',
    '<button id="importJsonBtn"><i class="fas fa-file-code"></i> 导入 JSON (.json)</button>',
    '</div></div>',
    '<div class="import-menu-wrap">',
    '<button id="exportMenuBtn" title="导出题库"><i class="fas fa-file-export"></i> 导出 <i class="fas fa-caret-down" style="font-size:11px"></i></button>',
    '<div class="import-menu" id="exportMenu">',
    '<button id="exportBtn"><i class="fas fa-file-excel"></i> 导出 Excel</button>',
    '<button id="exportJsonBtn"><i class="fas fa-file-code"></i> 导出 JSON</button>',
    '</div></div>'
  ].join('');

  var builtin = [
    '<button class="primary" onclick="openQuestion()"><i class="fas fa-plus-circle"></i> 新增题目</button>',
    '<button id="delSel" disabled onclick="deleteSelected()"><i class="fas fa-trash-alt"></i> 删除选中</button>',
    '<button onclick="openSubjects()"><i class="fas fa-tags"></i> 学科管理</button>',
    '<button onclick="pickJson()"><i class="fas fa-file-import"></i> 导入 JSON</button>',
    '<button onclick="exportJson()"><i class="fas fa-file-export"></i> 导出 JSON</button>',
    '<button disabled title="内置题库暂不支持 Excel/在线掌握度"><i class="fas fa-file-excel"></i> Excel</button>',
    '<button disabled title="内置题库暂不支持 Excel/在线掌握度"><i class="fas fa-chart-simple"></i> 在线掌握度</button>',
    '<button onclick="restoreBackup()"><i class="fas fa-clock-rotate-left"></i> 恢复备份</button>',
    '<button class="danger" onclick="resetBank()"><i class="fas fa-rotate-left"></i> 恢复默认</button>',
    '<button onclick="location.href=\'/dashboard\'"><i class="fas fa-arrow-left"></i> 返回 Web 管理</button>'
  ].join('');

  function mountToolbar(mode) {
    var box = document.getElementById('adminToolbar');
    if (!box) return;
    box.innerHTML = mode === 'builtin' ? builtin : online;
  }

  global.AdminShell = { mountToolbar: mountToolbar };
})(window);
