package dev.phoneroot.claudeprivacy;

public final class StartupLanguageTest {
    public static void main(String[] args) {
        check("zh-Hant".equals(StartupLanguage.primary("zh-Hant-TW, en-US;q=0.9")));
        check("en".equals(StartupLanguage.primary("en-US;q=0.9, fr-CA;q=0.2")));
        check("fr".equals(StartupLanguage.primary("en-US;q=0.2, fr-CA;q=1")));
        check("pt".equals(StartupLanguage.primary("pt-BR")));
        check(StartupLanguage.primary("en;q=0") == null);
        check(StartupLanguage.primary("*") == null);
        check(StartupLanguage.primary("en_US") == null);
        check(StartupLanguage.primary(null) == null);
        check(StartupLanguage.matches("https", "GET", "claude.ai", 443, "/api/bootstrap"));
        check(!StartupLanguage.matches("https", "POST", "claude.ai", 443, "/api/bootstrap"));
        check(!StartupLanguage.matches("https", "GET", "claude.ai", 8443, "/api/bootstrap"));
        check(!StartupLanguage.matches("https", "GET", "claude.ai", 443, "/api/bootstrap/extra"));
        check(!StartupLanguage.matches("https", "GET", "api.claude.ai", 443, "/api/bootstrap"));
        check(!StartupLanguage.matches("https", "GET", "claude.ai", 443, "/api/organizations/abc/mcp/v2/bootstrap"));
        check(!GuardSettings.defaultEnabled(GuardSettings.STARTUP_LANGUAGE));
        System.out.println("Startup language preserves the primary language and script on only the verified route.");
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Startup language boundary check failed");
    }
}
