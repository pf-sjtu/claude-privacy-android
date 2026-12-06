package dev.phoneroot.claudeprivacy;

public final class RequestLanguageTest {
    public static void main(String[] args) {
        check("zh-Hant".equals(RequestLanguage.primary("zh-Hant-TW, en-US;q=0.9")));
        check("en".equals(RequestLanguage.primary("en-US;q=0.9, fr-CA;q=0.2")));
        check("fr".equals(RequestLanguage.primary("en-US;q=0.2, fr-CA;q=1")));
        check("pt".equals(RequestLanguage.primary("pt-BR")));
        check(RequestLanguage.primary("en;q=0") == null);
        check(RequestLanguage.primary("*") == null);
        check(RequestLanguage.primary("en_US") == null);
        check(RequestLanguage.primary(null) == null);
        check(RequestLanguage.match("https", "GET", "claude.ai", 443, "/api/bootstrap") == RequestLanguage.Route.STARTUP);
        check(RequestLanguage.match("https", "POST", "claude.ai", 443, "/api/bootstrap") == null);
        check(RequestLanguage.match("https", "GET", "claude.ai", 8443, "/api/bootstrap") == null);
        check(RequestLanguage.match("https", "GET", "claude.ai", 443, "/api/bootstrap/extra") == null);
        check(RequestLanguage.match("https", "GET", "api.claude.ai", 443, "/api/bootstrap") == null);
        check(RequestLanguage.match("https", "GET", "claude.ai", 443, "/api/organizations/abc/mcp/v2/bootstrap") == null);
        String conversation = "/claudeai-rpc/anthropic.bard.api.v1alpha.ConversationService/PerformAction";
        check(RequestLanguage.match("https", "POST", "claude.ai", 443, conversation) == RequestLanguage.Route.CONVERSATION);
        check(RequestLanguage.match("https", "GET", "claude.ai", 443, conversation) == null);
        check(RequestLanguage.match("https", "POST", "claude.ai", 443, conversation + "/") == null);
        check(RequestLanguage.match("https", "POST", "claude.ai", 443, "/other" + conversation) == null);
        check(RequestLanguage.match("https", "POST", "claude.ai", 443,
                conversation.replace("PerformAction", "GetNewConversationDefaults")) == null);
        check(!GuardSettings.defaultEnabled(GuardSettings.STARTUP_LANGUAGE));
        check(!GuardSettings.defaultEnabled(GuardSettings.CONVERSATION_LANGUAGE));
        check(!GuardSettings.defaultEnabled(GuardSettings.BROWSER_LANGUAGE));
        check(GuardSettings.isPublishedKey(GuardSettings.BROWSER_LANGUAGE));
        check(GuardSettings.isPublishedKey(GuardSettings.BROWSER_EPHEMERAL));
        check(!GuardSettings.defaultEnabled(GuardSettings.BROWSER_EPHEMERAL));
        check(BrowserLanguage.matches("https", "support.claude.com", "", null, null));
        check(BrowserLanguage.matches("https", "SUPPORT.ANTHROPIC.COM:443", "/", null, null));
        check(BrowserLanguage.matches("https", "privacy.claude.com", "/articles/10023580", null, null));
        check(BrowserLanguage.matches("https", "support.claude.com", "/articles/123-help-page/", null, null));
        check(!BrowserLanguage.matches("https", "support.claude.com", "/auth/login", null, null));
        check(!BrowserLanguage.matches("https", "support.claude.com", "/articles/123", "redirect=x", null));
        check(!BrowserLanguage.matches("https", "support.claude.com", "/articles/123", null, "section"));
        check(!BrowserLanguage.matches("https", "user@support.claude.com", "/", null, null));
        check(!BrowserLanguage.matches("http", "support.claude.com", "/", null, null));
        check(!BrowserLanguage.matches("https", "support.claude.com:8443", "/", null, null));
        check(!BrowserLanguage.matches("https", "support.claude.com.example.org", "/", null, null));
        check(!BrowserLanguage.matches("https", "support.claude.com", "/articles/123%2fother", null, null));
        System.out.println("Request language preserves the primary language and script on only the verified routes.");
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Startup language boundary check failed");
    }
}
