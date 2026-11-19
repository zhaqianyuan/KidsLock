package com.kidslock.app;

/** Renders the shared admin page template for the built-in bank. */
final class BuiltinAdminPage {
    private BuiltinAdminPage() {
    }

    static String html(String template, String message) {
        String page = template == null ? "" : template;
        page = page.replace("{{TITLE}}", "内置题库 · 编辑器")
                   .replace("{{MODE}}", "builtin")
                   .replace("{{BODY_CLASS}}", "admin-builtin");
        if (message != null && !message.isEmpty()) {
            page = page.replace("<div id=\"adminPageWarn\"></div>",
                    "<div id=\"adminPageWarn\"></div><div class=\"msg\">" + message + "</div>");
        }
        return page;
    }
}
