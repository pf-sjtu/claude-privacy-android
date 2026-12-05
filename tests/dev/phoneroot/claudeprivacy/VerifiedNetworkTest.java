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
        System.out.println("Exact request boundaries and retained risk verification passed.");
    }

    private static void check(boolean okay) {
        if (!okay) throw new AssertionError("Unexpected audit routing");
    }
}
