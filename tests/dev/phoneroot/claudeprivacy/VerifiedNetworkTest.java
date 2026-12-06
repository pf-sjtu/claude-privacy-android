package dev.phoneroot.claudeprivacy;

public final class VerifiedNetworkTest {
    public static void main(String[] args) {
        check("FIRST_PARTY_REQUEST".equals(VerifiedNetwork.requestKind("https", "POST",
                "claude.ai", "/api/event_logging/v2/batch")));
        check(VerifiedNetwork.requestKind("https", "POST", "claude.ai",
                "/api/organizations/example/chat_conversations") == null);
        check(VerifiedNetwork.requestKind("https", "GET", "claude.ai",
                "/api/event_logging/v2/batch") == null);
        check(VerifiedNetwork.requestKind("https", "POST", "not.claude.ai",
                "/api/event_logging/v2/batch") == null);
        check("SEGMENT_REQUEST".equals(VerifiedNetwork.requestKind("https", "POST",
                "a-api.anthropic.com", "/v1/b")));
        check("SIFT_REQUEST".equals(VerifiedNetwork.requestKind("https", "POST",
                "api3.siftscience.com", "/v3/accounts/synthetic/mobile_events")));
        check(VerifiedNetwork.hostRule("api3.siftscience.com") == null);
        check("SIFT_APPS_OMITTED".equals(VerifiedNetwork.siftAppsEncodingKind(1 << 13, false)));
        check(VerifiedNetwork.siftAppsEncodingKind(0, false) == null);
        check("SIFT_APPS_EMPTY_ARRAY".equals(VerifiedNetwork.siftAppsEncodingKind((1 << 13) | (1 << 14), false)));
        check(VerifiedNetwork.siftAppsEncodingKind(1 << 13, true) == null);
        check(VerifiedNetwork.hostRule("mtalk.google.com") == null);
        check(VerifiedNetwork.hostRule("claude.ai") == null);
        check(GuardSettings.FIREBASE_INSTALL.equals(
                VerifiedNetwork.hostRule("firebaseinstallations.googleapis.com")));
        check(GuardSettings.FIREBASE_PUSH.equals(
                VerifiedNetwork.hostRule("fcmregistrations.googleapis.com")));
        check("FID_CREATE".equals(VerifiedNetwork.firebaseUrlKind("https",
                "firebaseinstallations.googleapis.com", "/v1/projects/example/installations")));
        check("FID_REFRESH".equals(VerifiedNetwork.firebaseUrlKind("https",
                "firebaseinstallations.googleapis.com",
                "/v1/projects/example/installations/example/authTokens:generate")));
        check("FCM_TOPIC".equals(VerifiedNetwork.firebaseUrlKind("https", "fcmregistrations.googleapis.com",
                "/v1/projects/example/registrations/example/topicSubscriptions/example")));
        check(VerifiedNetwork.firebaseUrlKind("https", "mtalk.google.com",
                "/v1/projects/example/installations") == null);
        check(VerifiedNetwork.requestKind("https", "POST", "a.claude.ai", "/v1/b") != null);
        check(VerifiedNetwork.requestKind("https", "POST", "a-cdn.claude.ai", "/v1/b") == null);
        check(VerifiedNetwork.matchesSegmentWeb("https", "POST", "a.claude.ai", -1, null, "/v1/b"));
        check(VerifiedNetwork.matchesSegmentWeb("https", "POST", "A-API.ANTHROPIC.COM", 443, null, "/v1/b"));
        check(!VerifiedNetwork.matchesSegmentWeb("https", "POST", "a.claude.ai", 8443, null, "/v1/b"));
        check(!VerifiedNetwork.matchesSegmentWeb("https", "POST", "a.claude.ai", -1, "", "/v1/b"));
        check(!VerifiedNetwork.matchesSegmentWeb("https", "GET", "a.claude.ai", -1, null, "/v1/b"));
        check(!VerifiedNetwork.matchesSegmentWeb("https", "OPTIONS", "a.claude.ai", -1, null, "/v1/b"));
        check(!VerifiedNetwork.matchesSegmentWeb("http", "POST", "a.claude.ai", -1, null, "/v1/b"));
        check(!VerifiedNetwork.matchesSegmentWeb("https", "POST", "a-cdn.claude.ai", -1, null, "/v1/b"));
        check(!VerifiedNetwork.matchesSegmentWeb("https", "POST", "a.claude.ai.example", -1, null, "/v1/b"));
        check(!VerifiedNetwork.matchesSegmentWeb("https", "POST", "a.claude.ai", -1, null, "/v1/%62"));
        check(!VerifiedNetwork.matchesSegmentWeb("https", "POST", "a.claude.ai", -1, null, "/v1/b/other"));
        check("PDF_VIEWER_RESPONSE".equals(VerifiedNetwork.pdfPreviewKind("http", "GET",
                "pdfproxy.local", -1, null, "/viewer.html", true)));
        check(VerifiedNetwork.pdfPreviewKind("http", "GET", "pdfproxy.local", 80, null, "/viewer.html", false) == null);
        check(VerifiedNetwork.pdfPreviewKind("http", "GET", "pdfproxy.local", 80, null, "/document.pdf", true) == null);
        java.util.Map<String, String> existing = new java.util.HashMap<>();
        existing.put("referrer-policy", "unsafe-url");
        existing.put("permissions-policy", "autoplay=()");
        existing.put("Cache-Control", "no-store");
        java.util.Map<String, String> protectedHeaders = VerifiedNetwork.pdfPrivacyHeaders(existing);
        check("no-referrer".equals(protectedHeaders.get("Referrer-Policy")));
        check("unsafe-url".equals(existing.get("referrer-policy")));
        check("no-store".equals(protectedHeaders.get("Cache-Control")));
        check(protectedHeaders.get("Permissions-Policy").startsWith("autoplay=(), "));
        check(protectedHeaders.get("Permissions-Policy").contains("geolocation=(), camera=(), microphone=()"));
        check("no-referrer".equals(VerifiedNetwork.pdfPrivacyHeaders(null).get("referrer-policy")));
        check(GuardSettings.isPublishedKey(GuardSettings.PDF_VIEWER_PRIVACY));
        check(GuardSettings.defaultEnabled(GuardSettings.PDF_VIEWER_PRIVACY));
        String pdfScript = "/npm/pdfjs-dist@3.11.174/build/pdf.min.js";
        String pdfWorker = "/npm/pdfjs-dist@3.11.174/build/pdf.worker.min.js";
        String inline = "<html><head><script src=\"https://cdn.jsdelivr.net" + pdfScript
                + "\"></script></head><body>_claude_bridge pdfjsLib.getDocument( "
                + "https://cdn.jsdelivr.net" + pdfWorker + "</body></html>";
        check(VerifiedNetwork.protectInlinePdf(inline).contains("<head><meta name=\"referrer\" content=\"no-referrer\">"));
        String nonPreview = inline.replace("_claude_bridge", "other");
        check(VerifiedNetwork.protectInlinePdf(nonPreview).equals(nonPreview));

        check("PDF_SCRIPT_REQUEST".equals(VerifiedNetwork.pdfPreviewKind("https", "GET",
                "cdn.jsdelivr.net", -1, null, pdfScript, false)));
        check("PDF_SCRIPT_RESPONSE".equals(VerifiedNetwork.pdfPreviewKind("https", "GET",
                "CDN.JSDELIVR.NET", 443, null, pdfWorker, true)));
        check(VerifiedNetwork.pdfPreviewKind("https", "GET", "cdn.jsdelivr.net.example", -1, null, pdfScript, false) == null);
        check(VerifiedNetwork.pdfPreviewKind("https", "GET", "cdn.jsdelivr.net", 8443, null, pdfScript, false) == null);
        check(VerifiedNetwork.pdfPreviewKind("https", "GET", "cdn.jsdelivr.net", -1, "user", pdfScript, false) == null);
        check(VerifiedNetwork.pdfPreviewKind("http", "GET", "cdn.jsdelivr.net", -1, null, pdfScript, false) == null);
        check(VerifiedNetwork.pdfPreviewKind("https", "POST", "cdn.jsdelivr.net", -1, null, pdfScript, false) == null);
        check(VerifiedNetwork.pdfPreviewKind("https", "GET", "cdn.jsdelivr.net", -1, null, "/npm/other.js", false) == null);
        String channel = "/api/organizations/00000000-0000-4000-8000-000000000001/notification/channels";
        check("PUSH_BINDING_REQUEST".equals(VerifiedNetwork.requestKind("https", "POST", "claude.ai", channel)));
        check(GuardSettings.PUSH_BINDING.equals(VerifiedNetwork.requestRule("PUSH_BINDING_REQUEST")));
        check(VerifiedNetwork.requestKind("https", "GET", "claude.ai", channel) == null);
        check(VerifiedNetwork.requestKind("http", "POST", "claude.ai", channel) == null);
        check(VerifiedNetwork.requestKind("https", "POST", "other.claude.ai", channel) == null);
        check(VerifiedNetwork.requestKind("https", "POST", "claude.ai", channel + "/extra") == null);
        check(VerifiedNetwork.requestKind("https", "POST", "claude.ai",
                channel.replace("channels", "push/track_open")) == null);
        for (String host : new String[]{"browser-intake-us5-datadoghq.com", "o1158394.ingest.us.sentry.io",
                "a-api.anthropic.com", "firebaseinstallations.googleapis.com", "fcmregistrations.googleapis.com"}) {
            check(GuardSettings.isPublishedKey(VerifiedNetwork.hostRule(host)));
        }
        check(GuardSettings.isPublishedKey(GuardSettings.FIRST_PARTY));
        check(GuardSettings.defaultEnabled(GuardSettings.FIRST_PARTY));
        check(!GuardSettings.defaultEnabled(GuardSettings.FIREBASE_INSTALL));
        check(!GuardSettings.defaultEnabled(GuardSettings.FIREBASE_PUSH));
        check(!GuardSettings.defaultEnabled(GuardSettings.PUSH_BINDING));
        check(GuardSettings.isPublishedKey(GuardSettings.PUSH_BINDING));
        check(GuardSettings.isPublishedKey(GuardSettings.DEVICE_APP_SEARCH));
        check(GuardSettings.defaultEnabled(GuardSettings.DEVICE_APP_SEARCH));
        check(GuardSettings.isPublishedKey(GuardSettings.DEVICE_APP_USAGE));
        check(GuardSettings.defaultEnabled(GuardSettings.DEVICE_APP_USAGE));
        String sentryHost = "o1158394.ingest.us.sentry.io";
        check(SentryEvidence.matches("https", sentryHost, -1, "/api/123/envelope/"));
        check(SentryEvidence.matches("https", sentryHost, 443, "/api/123/envelope/"));
        check(!SentryEvidence.matches("https", sentryHost, 8443, "/api/123/envelope/"));
        check(!SentryEvidence.matches("http", sentryHost, -1, "/api/123/envelope/"));
        check(!SentryEvidence.matches("https", sentryHost, -1, "/api/123/envelope/extra"));
        check(!SentryEvidence.matches("https", sentryHost + ".invalid", -1, "/api/123/envelope/"));
        String datadogHost = "browser-intake-us5-datadoghq.com";
        check("DD_RUM_REQUEST".equals(VerifiedNetwork.requestKind("https", "POST", datadogHost, "/api/v2/rum")));
        check("DD_SPANS_REQUEST".equals(VerifiedNetwork.requestKind("https", "POST", datadogHost, "/api/v2/spans")));
        check(GuardSettings.DATADOG.equals(VerifiedNetwork.requestRule("DD_RUM_REQUEST")));
        check(VerifiedNetwork.requestKind("https", "GET", datadogHost, "/api/v2/rum") == null);
        check(VerifiedNetwork.requestKind("https", "POST", datadogHost, "/api/v2/logs") == null);
        check(ClipboardPrivacy.isClipboardReport("webview.paste_typed_as_text"));
        check(ClipboardPrivacy.isClipboardReport("webview.right_click_toolbar_copy"));
        check(!ClipboardPrivacy.isClipboardReport("webview.paste_typed_as_text.other"));
        check(!ClipboardPrivacy.isClipboardReport("webview.selection_changed"));
        check(!ClipboardPrivacy.isClipboardReport(null));
        System.out.println("Exact request boundaries and retained risk verification passed.");
    }

    private static void check(boolean okay) {
        if (!okay) throw new AssertionError("Unexpected audit routing");
    }
}
