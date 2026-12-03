package com.kidslock.app;

/** Renders the shared admin page template for the built-in bank. */
final class BuiltinAdminPage {
    private BuiltinAdminPage() {
    }

    static String html(String template, String message, String title) {
        return html(template, message, title, "");
    }

    static String html(String template, String message, String title, String csrfToken) {
        String page = template == null ? "" : template;
        page = page.replace("{{TITLE}}", title == null ? "" : title)
                   .replace("{{MODE}}", "builtin")
                   .replace("{{ACCOUNT_ROW}}", "")
                   .replace("{{AUTH_WARNING}}", "")
                   .replace("{{BODY_CLASS}}", "admin-builtin")
                .replace("{{CSRF_META}}", csrfToken == null ? "" : csrfToken);
        // 内置题库没有管理员登录/改密（用家长 PIN）：剥掉 NAS 侧的鉴权资源（复审 R-06）
        page = page.replace("<link rel=\"stylesheet\" href=\"/auth.css?v=1\">", "")
                   .replace("<script src=\"/auth-modal.js?v=2\" defer></script>", "");
        if (message != null && !message.isEmpty()) {
            page = page.replace("<div id=\"adminPageWarn\"></div>",
                    "<div id=\"adminPageWarn\"></div><div class=\"msg\">" + message + "</div>");
        }
        return page;
    }
}
