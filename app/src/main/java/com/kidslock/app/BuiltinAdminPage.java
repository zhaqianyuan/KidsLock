package com.kidslock.app;

import org.json.JSONObject;

/** Web 内置题库编辑器；列表/筛选/弹窗结构参照在线题库后台。 */
final class BuiltinAdminPage {
    private BuiltinAdminPage() {
    }

    static String html(JSONObject data, JSONObject staticMeta, String message, String bankPath) {
        String json = data.toString().replace("</", "<\\/");
        String staticJson = staticMeta.toString().replace("</", "<\\/");
        String pathJson = JSONObject.quote(bankPath == null ? "" : bankPath);
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html lang=zh-CN><head><meta charset=utf-8>")
          .append("<meta name=viewport content='width=device-width,initial-scale=1'>")
          .append("<title>内置题库 · 编辑器</title>")
          .append("<link rel=stylesheet href='https://cdnjs.cloudflare.com/ajax/libs/font-awesome/6.0.0-beta3/css/all.min.css'>")
          .append("<link rel=stylesheet href='/admin.css?v=1'>")
          .append("<script src='/admin-common.js?v=1'></script><script src='/admin-core.js?v=1'></script><script src='/admin-api.js?v=1'></script><script src='/admin-question-form.js?v=1'></script><script src='/admin-subject-panel.js?v=1'></script><script src='/admin-import-panel.js?v=1'></script></head><body class=admin-builtin><div class=app>")
          .append("<h1><i class='fas fa-book'></i> 内置题库 · 编辑器</h1>")
          .append("<div class=subhead id=subhead>正在读取内置题库...</div>")
          .append("<div id=pageWarn class=warn style='display:none'></div>");
        if (message != null && !message.isEmpty()) sb.append("<div class=msg>").append(message).append("</div>");
        sb.append("<div class=toolbar><div class=btn-group>")
          .append("<button class=primary onclick='openQuestion()'><i class='fas fa-plus-circle'></i> 新增题目</button>")
          .append("<button id=delSel disabled onclick='deleteSelected()'><i class='fas fa-trash-alt'></i> 删除选中</button>")
          .append("<button onclick='openSubjects()'><i class='fas fa-tags'></i> 学科管理</button>")
          .append("<button onclick='pickJson()'><i class='fas fa-file-import'></i> 导入 JSON</button>")
          .append("<button onclick='exportJson()'><i class='fas fa-file-export'></i> 导出 JSON</button>")
          .append("<button disabled title='内置题库暂不支持 Excel/在线掌握度'><i class='fas fa-file-excel'></i> Excel</button>")
          .append("<button disabled title='内置题库暂不支持 Excel/在线掌握度'><i class='fas fa-chart-simple'></i> 在线掌握度</button>")
          .append("<button onclick='restoreBackup()'><i class='fas fa-clock-rotate-left'></i> 恢复备份</button>")
          .append("<button class=danger onclick='resetBank()'><i class='fas fa-rotate-left'></i> 恢复默认</button>")
          .append("<button onclick=\"location='/dashboard'\"><i class='fas fa-arrow-left'></i> 返回 Web 管理</button>")
          .append("</div><div style='display:flex;gap:14px;align-items:center;flex-wrap:wrap'>")
          .append("<div class=filters>")
          .append("<select id=filterSubject><option value=''>全部学科</option></select>")
          .append("<select id=filterGrade><option value=''>全部年级</option></select>")
          .append("<select id=filterType><option value=''>全部题型</option><option value=choice>选择题</option><option value=bool>判断题</option></select>")
          .append("<select id=filterUnit><option value=''>全部单元</option></select>")
          .append("<select id=filterKnowledge><option value=''>全部知识点</option></select>")
          .append("<select id=filterDup><option value=''>全部（含重复）</option><option value=dup>仅疑似重复</option><option value=nodup>仅非重复</option></select>")
          .append("<button id=clearFilters title='清空筛选'><i class='fas fa-filter-circle-xmark'></i></button></div>")
          .append("<div class=search-box><i class='fas fa-search'></i><input id=searchInput placeholder='搜索ID/学科/知识点/题目/选项/答案...'></div>")
          .append("<span class=stats id=statsText></span></div></div>")
          .append("<div class=table-container><div id=tableBox></div></div>")
          .append("<div class=footer><span class=muted>内置题库暂不支持 Excel / 在线掌握度</span></div></div>")
          
          
          .append("<div class=toast id=toast></div>").append("<script>const DATA=").append(json).append(";const STATIC=").append(staticJson).append(";const BANK_PATH=").append(pathJson).append(";")
          .append("const TYPE_LABEL={choice:'选择题',bool:'判断题'};let filters={subject:'',grade:'',type:'',unit:'',knowledge:'',dup:''};let selected=new Set();")
          .append("function esc(s){return String(s==null?'':s).replace(/[&<>\"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','\"':'&quot;',\"'\":'&#39;'}[c]))}")
          .append("function selectable(q){const subs=(STATIC.subjects||{})[q.grade]||[];const eds=(STATIC.editions||{})[q.grade+'|'+q.subject]||[];return subs.includes(q.subject)&&eds.some(e=>q.edition&&q.edition.startsWith(e))}")
          .append("const normText=AdminCommon.normText;const dupKey=AdminCommon.dupKey;")
          .append("const saveDupKey=AdminCommon.saveDupKey;")
          .append("function subjCount(name){return (DATA.questions||[]).filter(q=>q.subject===name).length}")
          .append("(function(){if(!DATA.subjects)DATA.subjects=[];(DATA.questions||[]).forEach(q=>{if(q.subject&&!DATA.subjects.some(s=>s.name===q.subject)){const id=q.id||'';const p=id.indexOf('_g')>0?id.substring(0,id.indexOf('_g')):('subj'+(DATA.subjects.length+1));DATA.subjects.push({name:q.subject,prefix:p});}});})();")
          .append("function initSubjectSelect(){const sel=document.getElementById('qSubject');if(!sel)return;sel.innerHTML='';(DATA.subjects||[]).forEach(s=>{const o=document.createElement('option');o.value=s.name;o.textContent=s.name;sel.appendChild(o);});}")
          .append("function fill(sel,values,all,cur){sel.innerHTML='<option value=\"\">'+all+'</option>';values.forEach(v=>{const o=document.createElement('option');o.value=v;o.textContent=v;sel.appendChild(o);});sel.value=cur||'';}")
          .append("function initFilters(){fill(document.getElementById('filterSubject'),(DATA.subjects||[]).map(s=>s.name),'全部学科',filters.subject);")
          .append("fill(document.getElementById('filterGrade'),Array.from(new Set((DATA.questions||[]).map(q=>q.grade))).sort((a,b)=>a-b),'全部年级',filters.grade);")
          .append("fill(document.getElementById('filterUnit'),Array.from(new Set((DATA.questions||[]).map(q=>q.unit).filter(Boolean))),'全部单元',filters.unit);")
          .append("fill(document.getElementById('filterKnowledge'),Array.from(new Set((DATA.questions||[]).map(q=>q.knowledge).filter(Boolean))),'全部知识点',filters.knowledge);")
          .append("document.getElementById('filterType').value=filters.type;document.getElementById('filterDup').value=filters.dup;")
          .append("['filterSubject','filterGrade','filterType','filterUnit','filterKnowledge','filterDup'].forEach(id=>document.getElementById(id).onchange=()=>{")
          .append("filters[id.replace('filter','').toLowerCase()]=document.getElementById(id).value;render();});")
          .append("document.getElementById('clearFilters').onclick=()=>{filters={subject:'',grade:'',type:'',unit:'',knowledge:'',dup:''};initFilters();render();};}")
          .append("function render(){const kw=(document.getElementById('searchInput').value||'').toLowerCase();const result=AdminCore.filterQuestions(DATA.questions||[],filters,kw,{sortDuplicates:true});const keyCount=result.keyCount;const isDup=result.isDup;const list=result.list;const totalDup=result.totalDup;document.getElementById('statsText').innerHTML='共 '+(DATA.questions||[]).length+' 题 · 显示 '+list.length+' 题'+(totalDup>0?'<span class=bad style=\"background:#fff8e6;color:#8a6d1b;border-color:#f0d58c\"><i class=\"fas fa-copy\"></i> '+totalDup+' 道疑似重复</span>':'');")
          .append("document.getElementById('tableBox').innerHTML=AdminCore.tableHtml(list,{selected:selected,isDup:isDup,typeLabel:TYPE_LABEL,appEligible:selectable,esc:esc});")
          .append("document.querySelectorAll('.rowCk').forEach(c=>c.onchange=()=>{if(c.checked)selected.add(c.dataset.id);else selected.delete(c.dataset.id);updateDel();});")
          .append("document.querySelectorAll('.editBtn').forEach(b=>b.onclick=()=>editQuestion(b.dataset.id));")
          .append("document.querySelectorAll('.delBtn').forEach(b=>b.onclick=()=>delQuestion(b.dataset.id));")
          .append("const all=document.querySelectorAll('.rowCk');const selAll=document.getElementById('selAll');if(selAll){selAll.checked=all.length>0&&Array.from(all).every(c=>c.checked);selAll.onchange=()=>{all.forEach(c=>{c.checked=selAll.checked;if(c.checked)selected.add(c.dataset.id);else selected.delete(c.dataset.id);});updateDel();};}")
          .append("updateDel();}")
          .append("function updateDel(){const b=document.getElementById('delSel');if(b)b.disabled=selected.size===0;}")
          .append("async function deleteSelected(){if(selected.size===0)return;if(!confirm('确定删除选中的 '+selected.size+' 道题目吗？'))return;const ids=Array.from(selected);")
          .append("try{await AdminApi.builtin.deleteQuestions(ids);}catch(e){showWarn('pageWarn',e.message);return;}")
          .append("await reloadData();toastOk(AdminCommon.deletedBatch(ids.length));}")
          .append("function toastError(text){const el=document.getElementById('toast');if(!el)return;el.textContent=text;el.classList.add('show','error');if(window.__toastTimer)clearTimeout(window.__toastTimer);window.__toastTimer=setTimeout(()=>el.classList.remove('show','error'),2600);}function toastOk(text){const el=document.getElementById('toast');if(!el)return;el.textContent=text;el.classList.add('show');el.classList.remove('error');if(window.__toastTimer)clearTimeout(window.__toastTimer);window.__toastTimer=setTimeout(()=>el.classList.remove('show'),2200);}function showWarn(id,text){toastError(text);}function hideWarn(id){}")
          .append("async function delQuestion(id){if(!confirm(AdminCommon.confirmDeleteOne(id)))return;try{await AdminApi.builtin.deleteQuestions([id]);}catch(e){showWarn('pageWarn',e.message);return;}")
          .append("await reloadData();toastOk(AdminCommon.text.deletedOne);}")
          .append("function updateSubhead(){document.getElementById('subhead').innerHTML='题库文件：<code style=\"background:#fff;padding:1px 6px;border-radius:6px\">'+esc(BANK_PATH)+'</code> · '+DATA.questions.length+' 题 · '+DATA.subjects.length+' 学科 · 修改立即保存 · 已加载题库';}")
          .append("async function reloadData(){const j=await AdminApi.builtin.load();DATA.questions=j.questions||[];DATA.subjects=j.subjects||[];selected.clear();updateSubhead();initSubjectSelect();initFilters();render();}")
          .append("function exportJson(){toastOk('正在生成 JSON 下载...');setTimeout(()=>{window.location=AdminApi.builtin.exportUrl();},300);}async function restoreBackup(){if(!confirm('恢复最近一次备份会覆盖当前内置题库，继续？'))return;try{await AdminApi.builtin.restore();}catch(e){showWarn('pageWarn',e.message);return;}await reloadData();toastOk('已恢复备份');}")
          .append("async function resetBank(){if(!confirm('恢复默认会覆盖当前内置题库，并先备份为 questions.json.bak。继续？'))return;try{await AdminApi.builtin.reset();}catch(e){showWarn('pageWarn',e.message);return;}")
          .append("await reloadData();toastOk('已恢复默认题库');}")
          .append("document.getElementById('searchInput').addEventListener('input',render);function pickJson(){AdminImportPanel.open('json');}AdminImportPanel.init({allowedTypes:['json'],onImport:async(file,type,update)=>{const j=await AdminApi.builtin.importJson(file,update);await reloadData();return j;},notify:(msg,isError)=>{isError?toastError(msg):toastOk(msg);}});function openSubjects(){AdminSubjectPanel.open();}AdminSubjectPanel.init({getSubjects:()=>DATA.subjects||[],getQuestions:()=>DATA.questions||[],onSave:async(payload)=>{await AdminApi.builtin.saveSubject(payload);await reloadData();},onDelete:async(name)=>{await AdminApi.builtin.deleteSubject(name);await reloadData();},onRefresh:async()=>{await reloadData();},notify:(msg,isError)=>{isError?toastError(msg):toastOk(msg);}});function openQuestion(){AdminQuestionForm.open(null);}function editQuestion(id){const q=(DATA.questions||[]).find(x=>x.id===id);if(q)AdminQuestionForm.open(q);}AdminQuestionForm.init({getSubjects:()=>DATA.subjects||[],getQuestions:()=>DATA.questions||[],onSave:async(q,isEdit)=>{await AdminApi.builtin.saveQuestion(q);await reloadData();toastOk(isEdit?'题目已更新':'题目已新增');}});updateSubhead();initSubjectSelect();initFilters();render();")
          .append("</script></body></html>");
        return sb.toString();
    }

}
