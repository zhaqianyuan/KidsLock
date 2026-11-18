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
          .append("<link rel=stylesheet href='/builtin-admin.css'>")
          .append("<style>.msg{background:#e7f6ec;border:1px solid #a9d9b8;color:#1d6b3a;padding:10px 14px;border-radius:12px;margin-bottom:14px}.muted{color:#7f9eb3;font-size:12.5px}.field-error{display:none;margin-top:5px;background:#fff;border:1px solid #e6b23c;color:#8a6d1b;border-radius:10px;padding:7px 10px;font-size:12.5px;box-shadow:0 2px 6px rgba(0,0,0,.12)}.field-error i{margin-right:5px;color:#d97706}.bool-choice{cursor:pointer;user-select:none}.bool-choice.selected-true{background:#d4edda;border-color:#7bc496;color:#0d5e2e;font-weight:700}.bool-choice.selected-false{background:#fdecea;border-color:#e0857c;color:#b13e3e;font-weight:700}</style>")
          .append("</head><body><div class=app>")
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
          .append("<input type=file id=jsonFile accept='.json,application/json' class=hidden>")
          .append(questionModal()).append(subjectModal()).append(subjectEditModal()).append(importModal())
          .append("<div class=toast id=toast></div>").append("<script>const DATA=").append(json).append(";const STATIC=").append(staticJson).append(";const BANK_PATH=").append(pathJson).append(";")
          .append("const TYPE_LABEL={choice:'选择题',bool:'判断题'};let filters={subject:'',grade:'',type:'',unit:'',knowledge:'',dup:''};let selected=new Set();")
          .append("function esc(s){return String(s==null?'':s).replace(/[&<>\"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','\"':'&quot;',\"'\":'&#39;'}[c]))}")
          .append("function selectable(q){const subs=(STATIC.subjects||{})[q.grade]||[];const eds=(STATIC.editions||{})[q.grade+'|'+q.subject]||[];return subs.includes(q.subject)&&eds.some(e=>q.edition&&q.edition.startsWith(e))}")
          .append("function normText(s){return String(s==null?'':s).replace(/\\s+/g,' ').trim();}function dupKey(q){const subject=normText(q.subject),stem=normText(q.stem),type=(q.type||'choice').trim();if(type==='bool')return subject+'||'+stem+'||<BOOL>';const opts=(q.options||[]).map(normText).filter(Boolean).sort();return subject+'||'+stem+'||'+opts.join('|');}")
          .append("function saveDupKey(q){return String(q.grade==null?0:q.grade)+'||'+dupKey(q);}")
          .append("function subjCount(name){return (DATA.questions||[]).filter(q=>q.subject===name).length}")
          .append("(function(){if(!DATA.subjects)DATA.subjects=[];(DATA.questions||[]).forEach(q=>{if(q.subject&&!DATA.subjects.some(s=>s.name===q.subject)){const id=q.id||'';const p=id.indexOf('_g')>0?id.substring(0,id.indexOf('_g')):('subj'+(DATA.subjects.length+1));DATA.subjects.push({name:q.subject,prefix:p});}});})();")
          .append("function initSubjectSelect(){const sel=document.getElementById('qSubject');sel.innerHTML='';(DATA.subjects||[]).forEach(s=>{const o=document.createElement('option');o.value=s.name;o.textContent=s.name;sel.appendChild(o);});}")
          .append("function fill(sel,values,all,cur){sel.innerHTML='<option value=\"\">'+all+'</option>';values.forEach(v=>{const o=document.createElement('option');o.value=v;o.textContent=v;sel.appendChild(o);});sel.value=cur||'';}")
          .append("function initFilters(){fill(document.getElementById('filterSubject'),(DATA.subjects||[]).map(s=>s.name),'全部学科',filters.subject);")
          .append("fill(document.getElementById('filterGrade'),Array.from(new Set((DATA.questions||[]).map(q=>q.grade))).sort((a,b)=>a-b),'全部年级',filters.grade);")
          .append("fill(document.getElementById('filterUnit'),Array.from(new Set((DATA.questions||[]).map(q=>q.unit).filter(Boolean))),'全部单元',filters.unit);")
          .append("fill(document.getElementById('filterKnowledge'),Array.from(new Set((DATA.questions||[]).map(q=>q.knowledge).filter(Boolean))),'全部知识点',filters.knowledge);")
          .append("document.getElementById('filterType').value=filters.type;document.getElementById('filterDup').value=filters.dup;")
          .append("['filterSubject','filterGrade','filterType','filterUnit','filterKnowledge','filterDup'].forEach(id=>document.getElementById(id).onchange=()=>{")
          .append("filters[id.replace('filter','').toLowerCase()]=document.getElementById(id).value;render();});")
          .append("document.getElementById('clearFilters').onclick=()=>{filters={subject:'',grade:'',type:'',unit:'',knowledge:'',dup:''};initFilters();render();};}")
          .append("function render(){const kw=(document.getElementById('searchInput').value||'').toLowerCase();")
          .append("const keyCount={};(DATA.questions||[]).forEach(q=>{const k=dupKey(q);keyCount[k]=(keyCount[k]||0)+1;});")
          .append("const isDup=q=>(keyCount[dupKey(q)]||0)>1;")
          .append("const list=(DATA.questions||[]).filter(q=>{if(filters.subject&&q.subject!==filters.subject)return false;if(filters.grade!==''&&String(q.grade)!==String(filters.grade))return false;")
          .append("if(filters.type&&(q.type||'choice')!==filters.type)return false;if(filters.unit&&q.unit!==filters.unit)return false;if(filters.knowledge&&q.knowledge!==filters.knowledge)return false;")
          .append("if(filters.dup==='dup'&&!isDup(q))return false;if(filters.dup==='nodup'&&isDup(q))return false;")
          .append("if(kw&&!((q.id||'')+' '+(q.subject||'')+' '+(q.knowledge||'')+' '+(q.stem||'')+' '+(q.options||[]).join(' ')+' '+(q.answer||'')).toLowerCase().includes(kw))return false;return true;});")
          .append("let totalDup=0;Object.values(keyCount).forEach(c=>{if(c>1)totalDup+=c;});")
          .append("document.getElementById('statsText').innerHTML='共 '+(DATA.questions||[]).length+' 题 · 显示 '+list.length+' 题'+(totalDup>0?'<span class=bad style=\"background:#fff8e6;color:#8a6d1b;border-color:#f0d58c\"><i class=\"fas fa-copy\"></i> '+totalDup+' 道疑似重复</span>':'');")
          .append("let h='<table><colgroup><col style=width:34px><col style=width:96px><col style=width:64px><col style=width:48px><col style=width:84px><col style=width:74px><col style=width:130px><col style=width:220px><col style=width:130px><col style=width:70px><col style=width:84px></colgroup><thead><tr><th style=width:34px><input type=checkbox id=selAll></th><th>ID</th><th>学科</th><th>年级</th><th>版本</th><th>题型</th><th>单元 / 知识点</th><th>题目</th><th>选项</th><th>答案</th><th>操作</th></tr></thead><tbody>';")
          .append("list.forEach(q=>{const ok=selectable(q);const dup=isDup(q);const t=q.type||'choice';const typeCls=t==='bool'?'badge type type-bool':'badge type';const ansCls=(t==='bool'&&q.answer!=='正确')?'ans ans-bad':'ans';const opts=(q.options||[]).map(x=>`<span class=opt>${esc(x)}</span>`).join('');")
          .append("h+=`<tr data-id='${esc(q.id)}' class='${ok?'':'row-bad'}'>"
                  + "<td><input type=checkbox class=rowCk data-id='${esc(q.id)}' ${selected.has(q.id)?'checked':''}></td>"
                  + "<td><span class=code>${esc(q.id)}</span></td><td><span class='badge sub'>${esc(q.subject)}</span></td>"
                  + "<td><span class='badge grade'>${esc(q.grade)}</span></td><td>${esc(q.edition||'')}</td>"
                  + "<td><span class='${typeCls}'>${esc(TYPE_LABEL[t]||t)}</span></td>"
                  + "<td style='max-width:180px'><div style='font-weight:500'>${esc(q.unit||'-')}</div><div style='font-size:12px;color:#5f7d91'>${esc(q.knowledge||'')}</div></td>"
                  + "<td style='max-width:320px'>${esc(q.stem)}${!ok?'<br><span class=warn-tag><i class=\"fas fa-triangle-exclamation\"></i> App当前不可选</span>':''}</td>"
                  + "<td><div class=opts>${opts||'<span style=\"color:#9ab0c0\">—</span>'}</div></td>"
                  + "<td>${dup?'<span class=warn-tag style=\"color:#8a6d1b\" title=\"与其他题目内容重复\"><i class=\"fas fa-copy\"></i></span>':''}<span class='${ansCls}'>${esc(q.answer)}</span></td>"
                  + "<td><div class=acts><button class='icon-btn editBtn' data-id='${esc(q.id)}' title=编辑><i class=\"fas fa-pen\"></i></button>"
                  + "<button class='icon-btn danger delBtn' data-id='${esc(q.id)}' title=删除><i class=\"fas fa-trash\"></i></button></div></td></tr>`;});")
          .append("h+='</tbody></table>';document.getElementById('tableBox').innerHTML=h;")
          .append("document.querySelectorAll('.rowCk').forEach(c=>c.onchange=()=>{if(c.checked)selected.add(c.dataset.id);else selected.delete(c.dataset.id);updateDel();});")
          .append("document.querySelectorAll('.editBtn').forEach(b=>b.onclick=()=>editQuestion(b.dataset.id));")
          .append("document.querySelectorAll('.delBtn').forEach(b=>b.onclick=()=>delQuestion(b.dataset.id));")
          .append("const all=document.querySelectorAll('.rowCk');const selAll=document.getElementById('selAll');if(selAll){selAll.checked=all.length>0&&Array.from(all).every(c=>c.checked);selAll.onchange=()=>{all.forEach(c=>{c.checked=selAll.checked;if(c.checked)selected.add(c.dataset.id);else selected.delete(c.dataset.id);});updateDel();};}")
          .append("updateDel();}")
          .append("function updateDel(){const b=document.getElementById('delSel');if(b)b.disabled=selected.size===0;}")
          .append("async function deleteSelected(){if(selected.size===0)return;if(!confirm('确定删除选中的 '+selected.size+' 道题目吗？'))return;const ids=Array.from(selected);")
          .append("const r=await fetch('/api/builtin/delete',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({ids})});")
          .append("const j=await r.json().catch(()=>({}));if(!r.ok||!j.ok){showWarn('pageWarn',j.error||'删除失败');return;}await reloadData();toastOk('已删除 '+ids.length+' 道题目');}")
          .append("let editingId=null;function openQuestion(){editingId=null;hideWarn('qWarn');clearBad();document.getElementById('qTitle').innerHTML=`<i class='fas fa-plus-circle'></i> 新增题目`;")
          .append("document.getElementById('qForm').reset();document.getElementById('qId').value='';document.getElementById('qIdHint').innerHTML='<span class=auto>自动生成</span>，或手动填写';document.getElementById('qGrade').value=5;document.getElementById('qType').value='choice';document.getElementById('qDifficulty').value=1;const qs=document.getElementById('qSubject');if(qs.options.length)qs.value=qs.options[0].value;")
          .append("setOptions(['','']);updateTypeUi();document.getElementById('qModal').classList.add('active');}")
          .append("function editQuestion(id){const q=(DATA.questions||[]).find(x=>x.id===id);if(!q)return;editingId=id;hideWarn('qWarn');clearBad();")
          .append("document.getElementById('qTitle').innerHTML=`<i class='fas fa-edit'></i> 编辑题目`;document.getElementById('qIdHint').textContent='正在编辑已有题目，修改不可与其他ID重复';document.getElementById('qId').value=q.id||'';document.getElementById('qGrade').value=q.grade||1;")
          .append("const qsel=document.getElementById('qSubject');if(q.subject&&!Array.from(qsel.options).some(o=>o.value===q.subject)){const o=document.createElement('option');o.value=q.subject;o.textContent=q.subject;qsel.appendChild(o);}qsel.value=q.subject||'';document.getElementById('qEdition').value=q.edition||'';")
          .append("document.getElementById('qUnit').value=q.unit||'';document.getElementById('qKnowledge').value=q.knowledge||'';")
          .append("document.getElementById('qType').value=q.type||'choice';document.getElementById('qDifficulty').value=q.difficulty||1;")
          .append("document.getElementById('qStem').value=q.stem||'';document.getElementById('qAnswer').value=q.answer||'';document.getElementById('qExplanation').value=q.explanation||'';")
          .append("setOptions(q.options||[]);updateTypeUi();document.getElementById('qModal').classList.add('active');}")
          .append("function setOptions(opts){const list=document.getElementById('optList');list.innerHTML='';opts.forEach(v=>addOpt(v));}")
          .append("function addOpt(value){const list=document.getElementById('optList');const row=document.createElement('div');row.className='opt-row';")
          .append("const input=document.createElement('input');input.value=value||'';input.placeholder='选项内容';input.addEventListener('input',validateAnswer);row.appendChild(input);")
          .append("const del=document.createElement('button');del.type='button';del.className='icon-btn danger';del.innerHTML='<i class=\"fas fa-trash\"></i>';del.onclick=()=>row.remove();row.appendChild(del);list.appendChild(row);}")
          .append("function currentOptions(){return Array.from(document.querySelectorAll('#optList input')).map(i=>i.value.trim()).filter(Boolean);}")
          .append("function setBoolAnswer(v){document.getElementById('qAnswer').value=v;const t=document.getElementById('qBoolTrue'),f=document.getElementById('qBoolFalse');if(t)t.classList.toggle('selected-true',v==='正确');if(f)f.classList.toggle('selected-false',v==='错误');validateAnswer();}function updateBoolHighlight(){const v=document.getElementById('qAnswer').value;const t=document.getElementById('qBoolTrue'),f=document.getElementById('qBoolFalse');if(t)t.classList.toggle('selected-true',v==='正确');if(f)f.classList.toggle('selected-false',v==='错误');}function updateTypeUi(){const bool=document.getElementById('qType').value==='bool';document.getElementById('optionsBlock').style.display=bool?'none':'';document.getElementById('boolBlock').style.display=bool?'':'none';const ab=document.getElementById('answerBlock');if(ab)ab.style.display=bool?'none':'';updateBoolHighlight();")
          .append("document.getElementById('answerHint').textContent=bool?'（只能填「正确」或「错误」）':'（必须是选项之一）';validateAnswer();}")
          .append("function validateAnswer(){const t=document.getElementById('qType').value;const el=document.getElementById('qAnswer');const a=el.value.trim();if(a===''){el.classList.remove('bad-input');return true;}let ok;")
          .append("if(t==='bool')ok=(a==='正确'||a==='错误');else{const opts=currentOptions();ok=a!==''&&opts.includes(a);}el.classList.toggle('bad-input',!ok);return ok;}")
          .append("function closeQ(){document.getElementById('qModal').classList.remove('active')}")
          .append("function bad(id){const e=document.getElementById(id);if(e)e.classList.add('bad-input');}")
          .append("function clearBad(){document.querySelectorAll('.bad-input').forEach(e=>e.classList.remove('bad-input'));}")
          .append("function toastError(text){const el=document.getElementById('toast');if(!el)return;el.textContent=text;el.classList.add('show','error');if(window.__toastTimer)clearTimeout(window.__toastTimer);window.__toastTimer=setTimeout(()=>el.classList.remove('show','error'),2600);}")
          .append("function toastOk(text){const el=document.getElementById('toast');if(!el)return;el.textContent=text;el.classList.add('show');el.classList.remove('error');if(window.__toastTimer)clearTimeout(window.__toastTimer);window.__toastTimer=setTimeout(()=>el.classList.remove('show'),2200);}function refreshSubjects(){renderSubjects();toastOk('已刷新');}function showWarn(id,text){toastError(text);}")
          .append("function hideWarn(id){}")
          .append("async function saveQ(){const wasEdit=!!editingId;clearBad();hideWarn('qWarn');const old=editingId?((DATA.questions||[]).find(x=>x.id===editingId)||{}):{};const q=Object.assign({},old);")
          .append("q.id=document.getElementById('qId').value.trim();if(editingId){q._old_id=editingId;if(!q.id){toastError('ID 不能为空');return;}}if(q.id&&!/^[a-z][a-z0-9_]*$/.test(q.id)){bad('qId');toastError('ID 只能包含小写字母、数字、下划线，且以字母开头');return;}if(q.id&&DATA.questions.some(x=>x.id===q.id&&x.id!==editingId)){toastError(editingId?'新 ID 与已有题目冲突':'ID 已存在');return;}q.grade=parseInt(document.getElementById('qGrade').value,10);")
          .append("q.subject=document.getElementById('qSubject').value;q.edition=document.getElementById('qEdition').value.trim();")
          .append("q.unit=document.getElementById('qUnit').value.trim();q.knowledge=document.getElementById('qKnowledge').value.trim();")
          .append("q.type=document.getElementById('qType').value;q.difficulty=parseInt(document.getElementById('qDifficulty').value||'1',10);")
          .append("q.stem=document.getElementById('qStem').value.trim();q.answer=document.getElementById('qAnswer').value.trim();q.explanation=document.getElementById('qExplanation').value.trim();")
          .append("if(!q.subject){bad('qSubject');showWarn('qWarn','请选择学科');return;}")
          .append("if(q.type==='bool'){q.options=['正确','错误'];if(q.answer!=='正确'&&q.answer!=='错误'){bad('qAnswer');showWarn('qWarn','判断题答案只能是「正确」或「错误」');return;}}")
          .append("else{q.options=currentOptions();if(q.options.length<2){document.querySelectorAll('#optList input').forEach(i=>i.classList.add('bad-input'));showWarn('qWarn','选择题至少需要两个选项');return;}")
          .append("if(!q.answer){bad('qAnswer');showWarn('qWarn','答案不能为空');return;}if(!q.options.includes(q.answer)){bad('qAnswer');showWarn('qWarn','答案必须是选项之一：'+q.options.join(' / '));return;}}")
          .append("const dup=DATA.questions.find(x=>x.id!==editingId&&saveDupKey(x)===saveDupKey(q));if(dup){toastError('题目内容与已有题目 '+dup.id+' 重复（学科/题目/选项相同）');return;}")
          .append("const r=await fetch('/api/builtin/save',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(q)});")
          .append("const j=await r.json().catch(()=>({}));if(!r.ok||!j.ok){showWarn('qWarn',j.error||'保存失败');return;}closeQ();await reloadData();toastOk(wasEdit?'已更新题目':'已新增题目');}")
          .append("async function delQuestion(id){if(!confirm('确定删除题目 '+id+' 吗？'))return;const r=await fetch('/api/builtin/delete',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({id})});")
          .append("const j=await r.json().catch(()=>({}));if(!r.ok||!j.ok){showWarn('pageWarn',j.error||'删除失败');return;}await reloadData();toastOk('已删除题目');}")
          .append("let oldSubject='';function openSubjects(){hideWarn('subjWarn');renderSubjects();document.getElementById('sModal').classList.add('active');}")
          .append("function renderSubjects(){const box=document.getElementById('sList');const list=DATA.subjects||[];")
          .append("if(list.length===0){box.innerHTML='<div class=m-empty><i class=\"fas fa-tags\"></i> 暂无学科，点击「新增学科」添加</div>';return;}")
          .append("box.innerHTML=list.map(s=>{const cnt=subjCount(s.name);return `<div class=subj-row data-name='${esc(s.name)}'>"
                  + "<div class=subj-row-main><div class=subj-name>${esc(s.name)}</div>"
                  + "<div class=subj-meta>缩写词：<span class=subj-prefix>${esc(s.prefix)}</span></div></div>"
                  + "<div class=subj-count>${cnt} 题</div><div class=subj-actions>"
                  + "<button class='icon-btn subjEditBtn' data-name='${esc(s.name)}' title=编辑><i class=\"fas fa-pen\"></i></button>"
                  + "<button class='icon-btn danger subjDelBtn' data-name='${esc(s.name)}' title='${cnt>0?'有题目，不可删除':'删除'}'><i class=\"fas fa-trash\"></i></button>"
                  + "</div></div>`;}).join('');")
          .append("document.querySelectorAll('.subjEditBtn').forEach(b=>b.onclick=()=>openSubjectEdit(b.dataset.name));")
          .append("document.querySelectorAll('.subjDelBtn').forEach(b=>b.onclick=()=>delSubject(b.dataset.name));}")
          .append("function openSubjectEdit(name){oldSubject=name||'';hideWarn('sEditWarn');clearBad();")
          .append("document.getElementById('sEditTitle').innerHTML=name?`<i class='fas fa-edit'></i> 编辑学科`:`<i class='fas fa-plus'></i> 新增学科`;")
          .append("document.getElementById('sName').value=name?name:'';document.getElementById('sPrefix').value=name?(DATA.subjects.find(x=>x.name===name)||{}).prefix||'':'';")
          .append("document.getElementById('sEditModal').classList.add('active');}")
          .append("function closeS(){document.getElementById('sModal').classList.remove('active')}")
          .append("function closeSEdit(){document.getElementById('sEditModal').classList.remove('active')}")
          .append("async function saveSubject(){const wasEdit=!!oldSubject;const form=document.getElementById('sEditForm');if(form&&!form.reportValidity())return;clearBad();hideWarn('sEditWarn');const name=document.getElementById('sName').value.trim();const prefix=document.getElementById('sPrefix').value.trim().toLowerCase();")
          .append("if(!name){bad('sName');showWarn('sEditWarn','学科名称不能为空');return;}if(!/^[a-z][a-z0-9_]*$/.test(prefix)){bad('sPrefix');showWarn('sEditWarn','缩写词只能包含小写字母、数字、下划线，且以字母开头');return;}")
          .append("if(wasEdit){const old=(DATA.subjects||[]).find(x=>x.name===oldSubject)||{};const oldPrefix=old.prefix||'';const cnt=(DATA.questions||[]).filter(q=>q.subject===oldSubject).length;const msgs=[];if(name!==oldSubject&&cnt>0)msgs.push(cnt+' 道题目的「学科」将改为「'+name+'」');if(prefix!==oldPrefix&&cnt>0)msgs.push(cnt+' 道题目的 ID 前缀将从「'+oldPrefix+'」改为「'+prefix+'」');if(msgs.length&&!confirm('此操作将同步修改已有题目：\\n'+msgs.join('\\n')+'\\n\\n继续？'))return;}const body={action:oldSubject?'update':'add',old_name:oldSubject,subject:{name,prefix}};")
          .append("const r=await fetch('/api/builtin/subject',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});")
          .append("const j=await r.json().catch(()=>({}));if(!r.ok||!j.ok){showWarn('sEditWarn',j.error||'保存失败');return;}closeSEdit();await reloadData();renderSubjects();toastOk(wasEdit?'学科已更新':'学科已新增');}")
          .append("async function delSubject(name){if(!confirm('确定删除学科 '+name+' 吗？'))return;hideWarn('subjWarn');const r=await fetch('/api/builtin/subject',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({action:'delete',name})});")
          .append("const j=await r.json().catch(()=>({}));if(!r.ok||!j.ok){showWarn('subjWarn',j.error||'删除失败');return;}await reloadData();renderSubjects();toastOk('学科已删除');}")
          .append("function pickJson(){const f=document.getElementById('jsonFile');f.value='';f.click();}")
          .append("document.getElementById('jsonFile').addEventListener('change',e=>{const f=e.target.files[0];if(!f)return;")
          .append("document.getElementById('importFileName').textContent='已选择：'+f.name+'（'+(f.size/1024).toFixed(1)+' KB）';document.getElementById('impModal').classList.add('active');});")
          .append("function closeImp(){document.getElementById('impModal').classList.remove('active')}")
          .append("async function doImport(){const f=document.getElementById('jsonFile').files[0];if(!f){showWarn('impWarn','请选择 JSON 文件');return;}const mode=document.querySelector('input[name=importMode]:checked').value;const txt=await f.text();")
          .append("const r=await fetch('/api/builtin/import?update='+(mode==='update'?'1':'0'),{method:'POST',body:txt,headers:{'Content-Type':'application/json'}});")
          .append("const j=await r.json().catch(()=>({}));if(!r.ok||!j.ok){showWarn('impWarn',j.error||'导入失败');return;}closeImp();await reloadData();const parts=['新增 '+j.added+' 道'];if(mode==='update')parts.push('更新 '+j.updated+' 道');if(j.skipped)parts.push('跳过已存在 '+j.skipped+' 道');if(j.skipped_dup)parts.push('跳过重复 '+j.skipped_dup+' 道');toastOk('导入完成：'+parts.join('，'));}")
          .append("function updateSubhead(){document.getElementById('subhead').innerHTML='题库文件：<code style=\"background:#fff;padding:1px 6px;border-radius:6px\">'+esc(BANK_PATH)+'</code> · '+DATA.questions.length+' 题 · '+DATA.subjects.length+' 学科 · 修改立即保存 · 已加载题库';}")
          .append("async function reloadData(){const r=await fetch('/api/builtin/data');const j=await r.json();DATA.questions=j.questions||[];DATA.subjects=j.subjects||[];selected.clear();updateSubhead();initSubjectSelect();initFilters();render();}")
          .append("function exportJson(){toastOk('正在生成 JSON 下载...');setTimeout(()=>{window.location='/api/builtin/export';},300);}async function restoreBackup(){if(!confirm('恢复最近一次备份会覆盖当前内置题库，继续？'))return;const r=await fetch('/api/builtin/restore',{method:'POST'});const j=await r.json().catch(()=>({}));if(!r.ok||!j.ok){showWarn('pageWarn',j.error||'恢复备份失败');return;}await reloadData();toastOk('已恢复备份');}")
          .append("async function resetBank(){if(!confirm('恢复默认会覆盖当前内置题库，并先备份为 questions.json.bak。继续？'))return;const r=await fetch('/api/builtin/reset',{method:'POST'});")
          .append("const j=await r.json().catch(()=>({}));if(!r.ok||!j.ok){showWarn('pageWarn',j.error||'恢复失败');return;}await reloadData();toastOk('已恢复默认题库');}")
          .append("document.getElementById('qType').addEventListener('change',updateTypeUi);document.getElementById('addOptBtn').onclick=()=>addOpt('');document.getElementById('qBoolTrue').onclick=()=>setBoolAnswer('正确');document.getElementById('qBoolFalse').onclick=()=>setBoolAnswer('错误');document.getElementById('qAnswer').addEventListener('input',validateAnswer);")
          .append("document.getElementById('searchInput').addEventListener('input',render);updateSubhead();initSubjectSelect();initFilters();render();['qModal','sModal','sEditModal','impModal'].forEach(id=>{const m=document.getElementById(id);m.addEventListener('click',e=>{if(e.target===m)m.classList.remove('active');});});")
          .append("</script></body></html>");
        return sb.toString();
    }

    private static String questionModal() {
        return "<div class='modal' id=qModal><div class=modal-box><h2 id=qTitle><i class='fas fa-plus-circle'></i> 新增题目</h2><form id=qForm onsubmit='event.preventDefault();saveQ()'>"
                + "<div class=grid>"
                + "<div class=fld><label>ID（唯一标识）</label><input id=qId placeholder='如 math_g5_q1' pattern='[a-z][a-z0-9_]*' title='只能包含小写字母、数字、下划线，且以字母开头'><div class=hint id=qIdHint><span class=auto>自动生成</span>，或手动填写</div></div>"
                + "<div class=fld><label>学科</label><select id=qSubject></select></div>"
                + "<div class=fld><label>年级</label><select id=qGrade><option value=1>小学1年级</option><option value=2>小学2年级</option><option value=3>小学3年级</option><option value=4>小学4年级</option><option value=5>小学5年级</option><option value=6>小学6年级</option><option value=7>初一</option><option value=8>初二</option><option value=9>初三</option></select></div>"
                + "<div class=fld><label>版本</label><input id=qEdition placeholder='人教版 / 译林版'></div>"
                + "<div class=fld><label>单元</label><input id=qUnit placeholder='小数乘法'></div>"
                + "<div class=fld><label>知识点</label><input id=qKnowledge placeholder='小数乘小数'></div>"
                + "<div class=fld><label>题型</label><select id=qType><option value=choice>选择题</option><option value=bool>判断题</option></select></div>"
                + "<div class=fld><label>难度（1-5）</label><input id=qDifficulty type=number min=1 max=5 value=1></div>"
                + "<div class='fld full'><label>题目</label><textarea id=qStem required placeholder='题目内容'></textarea></div>"
                + "<div class='fld full' id=optionsBlock><label>选项（每行一个）</label><div class=opt-list id=optList></div>"
                + "<button type=button id=addOptBtn style='margin-top:6px;align-self:flex-start;padding:6px 12px;font-size:12.5px'><i class='fas fa-plus'></i> 添加选项</button></div>"
                + "<div class='fld full' id=boolBlock style='display:none'><label>判断题选项（固定）</label><div style='display:flex;gap:10px'>"
                + "<span class='opt bool-choice' id=qBoolTrue style='padding:6px 14px;font-size:13px'>正确</span><span class='opt bool-choice' id=qBoolFalse style='padding:6px 14px;font-size:13px'>错误</span></div></div>"
                + "<div class=fld id=answerBlock><label>答案 <span id=answerHint style='color:#7f9eb3;font-weight:400'></span></label><input id=qAnswer></div>"
                + "<div class='fld full'><label>解析</label><textarea id=qExplanation placeholder='题目解析'></textarea></div>"
                + "<div id=qWarn class=warn style='display:none'></div></div><div class=modal-acts><button type=button onclick=closeQ()>取消</button><button type=submit class=primary><i class='fas fa-save'></i> 保存</button></div></form></div></div>";
    }

    private static String subjectModal() {
        return "<div class='modal' id=sModal><div class=modal-box style='max-width:820px'><h2><i class='fas fa-tags'></i> 学科管理</h2>"
                + "<div id=subjWarn class=warn style='display:none'></div>"
                + "<div style='display:flex;gap:10px;margin-bottom:16px;flex-wrap:wrap'>"
                + "<button class=primary style='padding:8px 16px;font-size:13px' onclick=\"openSubjectEdit('')\"><i class='fas fa-plus'></i> 新增学科</button>"
                + "<button style='padding:8px 16px;font-size:13px' onclick='refreshSubjects()'><i class='fas fa-rotate'></i> 刷新</button></div>"
                + "<div id=sList class=subj-list></div>"
                + "<div class=modal-acts><button onclick=closeS()>关闭</button></div></div></div>";
    }

    private static String subjectEditModal() {
        return "<div class='modal' id=sEditModal><div class=modal-box style='max-width:480px'><h2 id=sEditTitle><i class='fas fa-plus'></i> 新增学科</h2>"
                + "<form id=sEditForm onsubmit='event.preventDefault();saveSubject()'>"
                + "<div id=sEditWarn class=warn style='display:none'></div>"
                + "<div class=grid style='grid-template-columns:1fr'>"
                + "<div class=fld><label>学科名称</label><input id=sName required placeholder='如 数学'></div>"
                + "<div class=fld><label>ID 缩写词（小写字母/数字/下划线，字母开头）</label>"
                + "<input id=sPrefix required placeholder='如 math' pattern='[a-z][a-z0-9_]*' title='只能包含小写字母、数字、下划线，且以字母开头'>"
                + "<div class=hint>用于自动生成题目 ID，如 <code>math_g5_q1</code></div></div></div>"
                + "<div class=modal-acts><button type=button onclick=closeSEdit()>取消</button>"
                + "<button type=submit class=primary><i class='fas fa-save'></i> 保存</button></div></form></div></div>";
    }

    private static String importModal() {
        return "<div class='modal' id=impModal><div class=modal-box style='max-width:520px'><h2><i class='fas fa-file-import'></i> 导入</h2>"
                + "<div style='font-size:14px;color:#2b5c76;line-height:1.7;margin-bottom:18px'>请选择导入方式：</div>"
                
                + "<div style='display:flex;flex-direction:column;gap:12px'>"
                + "<label style='display:flex;gap:10px;align-items:flex-start;padding:14px 16px;border:2px solid #cbdae6;border-radius:16px;cursor:pointer'>"
                + "<input type=radio name=importMode value=new checked style='margin-top:3px'><div><div style='font-weight:600;color:#1e4a62'>仅新增（推荐）</div>"
                + "<div style='font-size:12.5px;color:#6b8a9e;margin-top:2px'>只添加文件中的题目；新增题目会重新编排 ID（不沿用文件 ID）；重复题目自动跳过</div></div></label>"
                + "<label style='display:flex;gap:10px;align-items:flex-start;padding:14px 16px;border:2px solid #cbdae6;border-radius:16px;cursor:pointer'>"
                + "<input type=radio name=importMode value=update style='margin-top:3px'><div><div style='font-weight:600;color:#1e4a62'>新增 + 更新</div>"
                + "<div style='font-size:12.5px;color:#6b8a9e;margin-top:2px'>按文件 ID 匹配已有题目覆盖；新题重新编排 ID；重复题目自动跳过</div></div></label></div>"
                + "<div id=importFileName style='font-size:12.5px;color:#54738a;margin-top:14px;background:#f0f7fc;padding:8px 12px;border-radius:10px;word-break:break-all'></div>"
                + "<div id=impWarn class=warn style='display:none'></div><div class=modal-acts><button onclick=closeImp()>取消</button><button class=primary onclick=doImport()>开始导入</button></div></div></div>";
    }
}
