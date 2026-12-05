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
        for (String host : new String[]{"browser-intake-us5-datadoghq.com", "o1158394.ingest.us.sentry.io",
                "a-api.anthropic.com", "firebaseinstallations.googleapis.com", "fcmregistrations.googleapis.com"}) {
            check(GuardSettings.isPublishedNetworkKey(VerifiedNetwork.hostRule(host)));
        }
        check(GuardSettings.isPublishedNetworkKey(GuardSettings.FIRST_PARTY));
        check(GuardSettings.defaultEnabled(GuardSettings.FIRST_PARTY));
        check(!GuardSettings.defaultEnabled(GuardSettings.FIREBASE_INSTALL));
        check(!GuardSettings.defaultEnabled(GuardSettings.FIREBASE_PUSH));
        System.out.println("Exact request boundaries and retained risk verification passed.");
    }

    private static void check(boolean okay) {
        if (!okay) throw new AssertionError("Unexpected audit routing");
    }
}
