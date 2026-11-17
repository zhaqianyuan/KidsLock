package com.kidslock.app;

import org.json.JSONObject;

/** Web 内置题库编辑器页面；样式复用在线题库后台 CSS。 */
final class BuiltinAdminPage {
    private BuiltinAdminPage() {
    }

    static String html(JSONObject data, JSONObject staticMeta, String message) {
        String json = data.toString().replace("</", "<\\/");
        String staticJson = staticMeta.toString().replace("</", "<\\/");
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html lang=zh-CN><head><meta charset=utf-8>")
          .append("<meta name=viewport content='width=device-width,initial-scale=1'>")
          .append("<title>内置题库 · 编辑器</title>")
          .append("<link rel=stylesheet href='https://cdnjs.cloudflare.com/ajax/libs/font-awesome/6.0.0-beta3/css/all.min.css'>")
          .append("<link rel=stylesheet href='/builtin-admin.css'>")
          .append("<style>.subj-row{display:flex;align-items:center;gap:10px;padding:10px 0;border-bottom:1px solid #e6eef5}.subj-row .grow{flex:1}.subj-prefix{background:#e8f0f7;color:#1d6f9c;font-family:ui-monospace,Menlo,Consolas,monospace;font-size:12px;padding:2px 8px;border-radius:8px}.msg{background:#e7f6ec;border:1px solid #a9d9b8;color:#1d6b3a;padding:10px 14px;border-radius:12px;margin-bottom:14px}.warn-text{color:#b13e3e}.muted{color:#7f9eb3;font-size:12.5px}</style>")
          .append("</head><body><div class=app>")
          .append("<h1><i class='fas fa-book'></i> 内置题库 · 编辑器</h1>")
          .append("<div class=subhead>内置题库修改保存后下一轮锁屏生效。非 App 静态学科/版本会标记“App当前不可选”。</div>");
        if (message != null && !message.isEmpty()) {
            sb.append("<div class=msg>").append(message).append("</div>");
        }
        sb.append("<div class=toolbar><div class=btn-group>")
          .append("<button class=primary onclick='openQuestion()'><i class='fas fa-plus'></i> 新增题目</button>")
          .append("<button onclick='openSubjects()'><i class='fas fa-tags'></i> 学科管理</button>")
          .append("<button onclick='openImport()'><i class='fas fa-file-import'></i> 导入 JSON</button>")
          .append("<button onclick=\"location='/api/builtin/export'\"><i class='fas fa-file-export'></i> 导出 JSON</button>")
          .append("<button disabled title='内置题库暂不支持 Excel/在线掌握度'><i class='fas fa-file-excel'></i> Excel</button>")
          .append("<button disabled title='内置题库暂不支持 Excel/在线掌握度'><i class='fas fa-chart-simple'></i> 在线掌握度</button>")
          .append("<button class=danger onclick='resetBank()'><i class='fas fa-rotate-left'></i> 恢复默认</button>")
          .append("</div><div class=stats id=stats></div></div>")
          .append("<div class=filters>")
          .append("<div class=search-box><i class='fas fa-search'></i><input id=qSearch placeholder='搜索题干 / 知识点 / ID' oninput='render()'></div>")
          .append("<select id=fGrade onchange='render()'><option value=''>全部年级</option></select>")
          .append("<select id=fSubject onchange='render()'><option value=''>全部学科</option></select>")
          .append("</div>")
          .append("<div class=table-container><table><thead><tr>")
          .append("<th>ID</th><th>科目</th><th>年级</th><th>版本</th><th>单元</th><th>知识点</th>")
          .append("<th>题型</th><th>难度</th><th>题干</th><th>选项</th><th>答案</th><th>操作</th>")
          .append("</tr></thead><tbody id=rows></tbody></table></div>")
          .append("<div class=footer><span class=muted>内置题库暂不支持 Excel / 在线掌握度</span></div>")
          .append("</div>")
          .append(questionModal())
          .append(subjectModal())
          .append(importModal())
          .append("<script>const DATA=").append(json).append(";const STATIC=").append(staticJson).append(";")
          .append("function esc(s){return String(s==null?'':s).replace(/[&<>\"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','\"':'&quot;',\"'\":'&#39;'}[c]))}")
          .append("function selectable(q){const subs=(STATIC.subjects||{})[q.grade]||[];")
          .append("const eds=(STATIC.editions||{})[q.grade+'|'+q.subject]||[];")
          .append("return subs.includes(q.subject)&&eds.includes(q.edition)}")
          .append("function initFilters(){const g=document.getElementById('fGrade');for(let i=1;i<=9;i++){const o=document.createElement('option');o.value=i;o.textContent=i+'年级';g.appendChild(o);}")
          .append("const s=document.getElementById('fSubject');(DATA.subjects||[]).forEach(x=>{const o=document.createElement('option');o.value=x.name;o.textContent=x.name;s.appendChild(o);});}")
          .append("function render(){const kw=(document.getElementById('qSearch').value||'').toLowerCase();")
          .append("const fg=document.getElementById('fGrade').value;const fs=document.getElementById('fSubject').value;")
          .append("const list=(DATA.questions||[]).filter(q=>{if(fg&&String(q.grade)!==fg)return false;if(fs&&q.subject!==fs)return false;")
          .append("if(!kw)return true;return ((q.id||'')+' '+(q.stem||'')+' '+(q.knowledge||'')).toLowerCase().includes(kw);});")
          .append("document.getElementById('stats').textContent='共 '+(DATA.questions||[]).length+' 题 / 当前 '+list.length+' 题';")
          .append("document.getElementById('rows').innerHTML=list.map(q=>{const ok=selectable(q);")
          .append("const opts=(q.options||[]).map(x=>`<span class=opt>${esc(x)}</span>`).join('');")
          .append("return `<tr class='${ok?'':'row-bad'}'>"
                  + "<td><span class=code>${esc(q.id)}</span></td>"
                  + "<td><span class='badge sub'>${esc(q.subject)}</span></td>"
                  + "<td><span class='badge grade'>${esc(q.grade)}</span></td>"
                  + "<td>${esc(q.edition)}</td><td>${esc(q.unit)}</td><td>${esc(q.knowledge)}</td>"
                  + "<td><span class='badge type'>${esc(q.type)}</span></td><td>${esc(q.difficulty)}</td>"
                  + "<td style='max-width:360px'>${esc(q.stem)}${!ok?'<br><span class=warn-tag><i class=\"fas fa-triangle-exclamation\"></i> App当前不可选</span>':''}</td>"
                  + "<td><div class=opts>${opts}</div></td>"
                  + "<td><span class=ans>${esc(q.answer)}</span></td>"
                  + "<td><div class=acts><button class=icon-btn onclick='editQuestion(${JSON.stringify(q.id)})' title=编辑><i class=\"fas fa-pen\"></i></button>"
                  + "<button class='icon-btn danger' onclick='delQuestion(${JSON.stringify(q.id)})' title=删除><i class=\"fas fa-trash\"></i></button></div></td></tr>`;}).join('');}")
          .append("let editingId=null;function openQuestion(){editingId=null;")
          .append("document.getElementById('qTitle').textContent='新增题目';")
          .append("['qId','qSubject','qEdition','qUnit','qKnowledge','qStem','qOptions','qAnswer','qExplanation'].forEach(k=>document.getElementById(k).value='');")
          .append("document.getElementById('qGrade').value=5;document.getElementById('qType').value='choice';document.getElementById('qDifficulty').value='1';")
          .append("document.getElementById('qModal').classList.add('active');}")
          .append("function editQuestion(id){const q=(DATA.questions||[]).find(x=>x.id===id);if(!q)return;editingId=id;")
          .append("document.getElementById('qTitle').textContent='编辑题目';")
          .append("document.getElementById('qId').value=q.id||'';document.getElementById('qGrade').value=q.grade||1;")
          .append("document.getElementById('qSubject').value=q.subject||'';document.getElementById('qEdition').value=q.edition||'';")
          .append("document.getElementById('qUnit').value=q.unit||'';document.getElementById('qKnowledge').value=q.knowledge||'';")
          .append("document.getElementById('qType').value=q.type||'choice';document.getElementById('qDifficulty').value=q.difficulty||1;")
          .append("document.getElementById('qStem').value=q.stem||'';document.getElementById('qOptions').value=(q.options||[]).join('\\n');")
          .append("document.getElementById('qAnswer').value=q.answer||'';document.getElementById('qExplanation').value=q.explanation||'';")
          .append("document.getElementById('qModal').classList.add('active');}")
          .append("function closeQ(){document.getElementById('qModal').classList.remove('active')}")
          .append("async function saveQ(){const old=editingId?((DATA.questions||[]).find(x=>x.id===editingId)||{}):{};const q=Object.assign({},old);")
          .append("q.id=document.getElementById('qId').value.trim();q.grade=parseInt(document.getElementById('qGrade').value||'0',10);")
          .append("q.subject=document.getElementById('qSubject').value.trim();q.edition=document.getElementById('qEdition').value.trim();")
          .append("q.unit=document.getElementById('qUnit').value.trim();q.knowledge=document.getElementById('qKnowledge').value.trim();")
          .append("q.type=document.getElementById('qType').value;q.difficulty=parseInt(document.getElementById('qDifficulty').value||'1',10);")
          .append("q.stem=document.getElementById('qStem').value.trim();q.options=document.getElementById('qOptions').value.split('\\n').map(s=>s.trim()).filter(Boolean);")
          .append("q.answer=document.getElementById('qAnswer').value.trim();q.explanation=document.getElementById('qExplanation').value.trim();")
          .append("if(!q.subject||!q.stem){alert('学科和题干不能为空');return;}")
          .append("const r=await fetch('/api/builtin/save',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(q)});")
          .append("const j=await r.json().catch(()=>({}));if(!r.ok||!j.ok){alert(j.error||'保存失败');return;}location.reload();}")
          .append("async function delQuestion(id){if(!confirm('确定删除题目 '+id+' 吗？'))return;")
          .append("const r=await fetch('/api/builtin/delete',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({id})});")
          .append("const j=await r.json().catch(()=>({}));if(!r.ok||!j.ok){alert(j.error||'删除失败');return;}location.reload();}")
          .append("let oldSubject='';function openSubjects(){oldSubject='';document.getElementById('sName').value='';")
          .append("document.getElementById('sPrefix').value='';document.getElementById('sTitle').textContent='新增学科';renderSubjects();")
          .append("document.getElementById('sModal').classList.add('active');}")
          .append("function renderSubjects(){const box=document.getElementById('sList');box.innerHTML='';")
          .append("(DATA.subjects||[]).forEach(s=>{const d=document.createElement('div');d.className='subj-row';")
          .append("const b=document.createElement('b');b.textContent=s.name;d.appendChild(b);")
          .append("const h=document.createElement('span');h.className='subj-prefix';h.textContent=s.prefix;d.appendChild(h);")
          .append("const g=document.createElement('span');g.className='grow';d.appendChild(g);")
          .append("const e=document.createElement('button');e.className='icon-btn';e.innerHTML='<i class=\"fas fa-pen\"></i>';e.onclick=()=>editSubject(s.name);d.appendChild(e);")
          .append("const x=document.createElement('button');x.className='icon-btn danger';x.innerHTML='<i class=\"fas fa-trash\"></i>';x.onclick=()=>delSubject(s.name);d.appendChild(x);box.appendChild(d);});}")
          .append("function editSubject(name){const s=(DATA.subjects||[]).find(x=>x.name===name);if(!s)return;oldSubject=name;")
          .append("document.getElementById('sTitle').textContent='编辑学科';document.getElementById('sName').value=s.name;")
          .append("document.getElementById('sPrefix').value=s.prefix;}")
          .append("async function saveSubject(){const name=document.getElementById('sName').value.trim();")
          .append("const prefix=document.getElementById('sPrefix').value.trim().toLowerCase();if(!name||!prefix){alert('名称和缩写词不能为空');return;}")
          .append("const body={action:oldSubject?'update':'add',old_name:oldSubject,subject:{name,prefix}};")
          .append("const r=await fetch('/api/builtin/subject',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});")
          .append("const j=await r.json().catch(()=>({}));if(!r.ok||!j.ok){alert(j.error||'保存失败');return;}location.reload();}")
          .append("async function delSubject(name){if(!confirm('确定删除学科 '+name+' 吗？'))return;")
          .append("const r=await fetch('/api/builtin/subject',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({action:'delete',name})});")
          .append("const j=await r.json().catch(()=>({}));if(!r.ok||!j.ok){alert(j.error||'删除失败');return;}location.reload();}")
          .append("function closeS(){document.getElementById('sModal').classList.remove('active')}")
          .append("function openImport(){document.getElementById('impFile').value='';document.getElementById('impModal').classList.add('active')}")
          .append("function closeImp(){document.getElementById('impModal').classList.remove('active')}")
          .append("async function doImport(){const f=document.getElementById('impFile').files[0];if(!f){alert('请选择 JSON 文件');return;}")
          .append("const mode=document.querySelector('input[name=impMode]:checked').value;const txt=await f.text();")
          .append("const r=await fetch('/api/builtin/import?update='+(mode==='update'?'1':'0'),{method:'POST',body:txt,headers:{'Content-Type':'application/json'}});")
          .append("const j=await r.json().catch(()=>({}));if(!r.ok||!j.ok){alert(j.error||'导入失败');return;}")
          .append("alert('导入完成：新增 '+j.added+'，更新 '+j.updated+'，跳过重复 '+j.skipped_dup);location.reload();}")
          .append("async function resetBank(){if(!confirm('恢复默认会覆盖当前内置题库，并先备份为 questions.json.bak。继续？'))return;")
          .append("const r=await fetch('/api/builtin/reset',{method:'POST'});const j=await r.json().catch(()=>({}));")
          .append("if(!r.ok||!j.ok){alert(j.error||'恢复失败');return;}location.reload();}")
          .append("initFilters();render();</script></body></html>");
        return sb.toString();
    }

    private static String questionModal() {
        return "<div class='modal' id=qModal><div class=modal-box><h2 id=qTitle>新增题目</h2>"
                + "<div class=grid>"
                + "<div class=fld><label>ID（留空自动生成）</label><input id=qId></div>"
                + "<div class=fld><label>年级</label><input id=qGrade type=number min=1 max=9></div>"
                + "<div class=fld><label>学科</label><input id=qSubject></div>"
                + "<div class=fld><label>版本（手工填写）</label><input id=qEdition></div>"
                + "<div class=fld><label>单元</label><input id=qUnit></div>"
                + "<div class=fld><label>知识点</label><input id=qKnowledge></div>"
                + "<div class=fld><label>题型</label><select id=qType><option value=choice>选择题</option>"
                + "<option value=judge>判断题</option></select></div>"
                + "<div class=fld><label>难度</label><input id=qDifficulty type=number min=1></div>"
                + "<div class='fld full'><label>题干</label><textarea id=qStem></textarea></div>"
                + "<div class='fld full'><label>选项（每行一个）</label><textarea id=qOptions></textarea></div>"
                + "<div class=fld><label>答案</label><input id=qAnswer></div>"
                + "<div class=fld><label>解析</label><input id=qExplanation></div>"
                + "</div><div class=modal-acts><button onclick=closeQ()>取消</button>"
                + "<button class=primary onclick=saveQ()>保存</button></div></div></div>";
    }

    private static String subjectModal() {
        return "<div class='modal' id=sModal><div class=modal-box><h2 id=sTitle>学科管理</h2>"
                + "<div id=sList style='margin-bottom:14px'></div>"
                + "<div class=grid><div class=fld><label>学科名称</label><input id=sName></div>"
                + "<div class=fld><label>缩写词（用于生成题目 ID）</label><input id=sPrefix placeholder='如 math'>"
                + "<span class=hint>只能包含小写字母、数字、下划线，且以字母开头</span></div></div>"
                + "<div class=modal-acts><button onclick=closeS()>关闭</button>"
                + "<button class=primary onclick=saveSubject()>保存学科</button></div></div></div>";
    }

    private static String importModal() {
        return "<div class='modal' id=impModal><div class=modal-box><h2>导入 JSON</h2>"
                + "<input type=file id=impFile accept='.json,application/json'>"
                + "<div style='margin-top:14px'><label><input type=radio name=impMode value=new checked> "
                + "仅新增（重编 ID，按内容判重）</label><br>"
                + "<label><input type=radio name=impMode value=update> "
                + "新增 + 更新（按文件 ID 覆盖，新题重编 ID）</label></div>"
                + "<div class=hint style='margin-top:8px'>照在线题库现状：空行/非法/重复跳过，不整批回滚；缺 ID 自动生成。</div>"
                + "<div class=modal-acts><button onclick=closeImp()>取消</button>"
                + "<button class=primary onclick=doImport()>开始导入</button></div></div></div>";
    }
}
