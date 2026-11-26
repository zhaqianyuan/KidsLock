package com.kidslock.app;

/** Renders the shared admin page template for the built-in bank. */
final class BuiltinAdminPage {
    private BuiltinAdminPage() {
    }

    static String html(String template, String message, String title) {
        String page = template == null ? "" : template;
        page = page.replace("{{TITLE}}", title == null ? "" : title)
                   .replace("{{MODE}}", "builtin")
                   .replace("{{ACCOUNT_ROW}}", "")
                   .replace("{{BODY_CLASS}}", "admin-builtin");
        if (message != null && !message.isEmpty()) {
            page = page.replace("<div id=\"adminPageWarn\"></div>",
                    "<div id=\"adminPageWarn\"></div><div class=\"msg\">" + message + "</div>");
        }
        return page;
    }
}
