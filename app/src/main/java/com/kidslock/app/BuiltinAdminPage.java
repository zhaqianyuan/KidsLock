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
          .append("<link rel=stylesheet href='/admin.css?v=2'>")
          .append("<script src='/admin-common.js?v=2'></script><script src='/admin-core.js?v=2'></script><script src='/admin-list.js?v=2'></script><script src='/admin-page.js?v=2'></script><script src='/admin-boot.js?v=2'></script><script src='/admin-api.js?v=2'></script><script src='/admin-repository.js?v=2'></script><script src='/admin-question-form.js?v=2'></script><script src='/admin-subject-panel.js?v=2'></script><script src='/admin-import-panel.js?v=2'></script><script src='/admin-shell.js?v=2'></script></head><body class=admin-builtin><div class=app>")
          .append("<div id=adminHeader></div>")
          
          .append("<div id=adminPageWarn></div>");
        if (message != null && !message.isEmpty()) sb.append("<div class=msg>").append(message).append("</div>");
        sb.append("<div class=toolbar><div class=btn-group id=adminToolbar></div>")
          .append("<div class='toolbar-secondary'>")
          .append("<div class=filters id=adminFilters></div>")
          .append("<div id=adminSearchStats></div></div></div>")
          .append("<div id=adminTableFrame></div>")
          .append("<div id=adminFooter></div></div>")
          
          
          .append("<div id=adminToast></div>").append("<script>const DATA=").append(json).append(";const STATIC=").append(staticJson).append(";const BANK_PATH=").append(pathJson).append(";")
          .append("const TYPE_LABEL={choice:'选择题',bool:'判断题'};function selectable(q){const subs=(STATIC.subjects||{})[q.grade]||[];const eds=(STATIC.editions||{})[q.grade+'|'+q.subject]||[];return subs.includes(q.subject)&&eds.some(e=>q.edition&&q.edition.startsWith(e));}")
          .append("AdminBoot.start({mode:'builtin',adapter:AdminRepository.builtin,bank:DATA,getBank:()=>DATA,onBank:(b)=>{DATA.questions=b.questions||[];DATA.subjects=b.subjects||[];},path:BANK_PATH,typeLabel:TYPE_LABEL,appEligible:selectable,importTypes:['json'],importMenu:false,features:{restore:true},notify:(msg,isError)=>AdminShell.toast(msg,!!isError),onRestore:async(reload)=>{if(!confirm('恢复最近一次备份会覆盖当前内置题库，继续？'))return;try{await AdminApi.builtin.restore();}catch(e){AdminShell.showPageWarn(e.message);return;}await reload();AdminShell.toast('已恢复备份',false);},onReset:async(reload)=>{if(!confirm('恢复默认会覆盖当前内置题库，并先备份为 questions.json.bak。继续？'))return;try{await AdminApi.builtin.reset();}catch(e){AdminShell.showPageWarn(e.message);return;}await reload();AdminShell.toast('已恢复默认题库',false);}});")
          .append("</script></body></html>");
        return sb.toString();
    }

}
