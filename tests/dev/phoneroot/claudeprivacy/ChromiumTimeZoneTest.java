package dev.phoneroot.claudeprivacy;

public final class ChromiumTimeZoneTest {
    public static void main(String[] args) {
        check(ChromiumTimeZone.supportedProvider("com.google.android.webview", 812709203));
        check(!ChromiumTimeZone.supportedProvider("com.google.android.webview", 812709204));
        check(!ChromiumTimeZone.supportedProvider("com.android.chrome", 812709203));
        check(ChromiumTimeZone.matchesReceiver("WV.pr2", 1, true));
        check(!ChromiumTimeZone.matchesReceiver("WV.pr2", 2, true));
        check(!ChromiumTimeZone.matchesReceiver("WV.pr2", 1, false));
        check(!ChromiumTimeZone.matchesReceiver("g17.q", 1, true));
        check(!GuardSettings.defaultEnabled(GuardSettings.WEB_TIME_ZONE));
        check(GuardSettings.isPublishedKey(GuardSettings.WEB_TIME_ZONE));
        System.out.println("WebView timezone is opt-in and restricted to the verified provider and receiver.");
    }

    private static void check(boolean valid) {
        if (!valid) throw new AssertionError("WebView timezone boundary check failed");
    }
}
