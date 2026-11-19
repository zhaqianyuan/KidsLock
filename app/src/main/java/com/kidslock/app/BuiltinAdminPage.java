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
          
          
          .append("<div id=adminToast></div>").append("<script>AdminBoot.startFromBootstrap().catch(function(e){document.getElementById('subhead').textContent='页面启动失败：'+(e&&e.message?e.message:e);});")
          .append("</script></body></html>");
        return sb.toString();
    }

}
