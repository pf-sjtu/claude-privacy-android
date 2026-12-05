package dev.phoneroot.claudeprivacy;

public final class PrivacyLogTest {
    public static void main(String[] args) {
        long now = 1_796_475_892_000L;
        check(PrivacyLog.cutoff(now, 1) == now - 86_400_000L, "One-day retention");
        check(PrivacyLog.cutoff(now, 90) == now - 7_776_000_000L, "Ninety-day retention");
        rejectRetention(now, 0);
        rejectRetention(now, 91);

        check(PrivacyLog.matchesSearch(PrivacyLog.Kind.MICROPHONE, PrivacyLog.Outcome.ENABLED,
                "  android  麦克风 Enabled "), "Mixed-language search");
        check(PrivacyLog.matchesSearch(PrivacyLog.Kind.PHOTO, PrivacyLog.Outcome.SUCCEEDED,
                "文件交接 照片 成功"), "Layer, event and result search");
        check(!PrivacyLog.matchesSearch(PrivacyLog.Kind.VIDEO, PrivacyLog.Outcome.FAILED,
                "视频 成功"), "Search requires all words");
        check(!PrivacyLog.matchesSearch(PrivacyLog.Kind.DIAGNOSTIC, PrivacyLog.Outcome.BLOCKED,
                "' OR 1 = 1 --"), "Search only matches fixed labels and names");
        check(PrivacyLog.status(PrivacyLog.Kind.PHOTO, PrivacyLog.Outcome.SUCCEEDED)
                == PrivacyLog.Status.HANDLED, "Sanitized media is handled");
        check(PrivacyLog.status(PrivacyLog.Kind.VIDEO_MUTED, PrivacyLog.Outcome.SUCCEEDED)
                == PrivacyLog.Status.HANDLED, "Successfully muted video is handled");
        check(PrivacyLog.isFirstPartyEvidence(PrivacyLog.Kind.FP_ACCOUNT), "Only fixed first-party fields are logged");
        check(!PrivacyLog.isFirstPartyEvidence(PrivacyLog.Kind.FIRST_PARTY_REQUEST), "Route-level evidence stays distinct");
        check(PrivacyLog.status(PrivacyLog.Kind.FP_CONVERSATION, PrivacyLog.Outcome.OBSERVED)
                == PrivacyLog.Status.REVIEW, "First-party field inspection alone is not a block");
        check(PrivacyLog.status(PrivacyLog.Kind.FP_CONVERSATION, PrivacyLog.Outcome.BLOCKED)
                == PrivacyLog.Status.HANDLED, "Correlated field can be marked safely handled");
        check(PrivacyLog.matchesSearch(PrivacyLog.Kind.FP_CONVERSATION, PrivacyLog.Outcome.BLOCKED,
                "聊天编号 已拦截"), "Plain-language searches identify a blocked record");
        check(PrivacyLog.matchesSearch(PrivacyLog.Kind.FP_CONVERSATION, PrivacyLog.Outcome.OBSERVED,
                "第一方 对话标识 FP_CONVERSATION"), "Older names and fixed codes stay searchable");
        check(PrivacyLog.displayOutcome(PrivacyLog.Kind.FP_CONVERSATION, PrivacyLog.Outcome.OBSERVED)
                .equals("未确认发出"), "Observation does not imply receipt");
        check(!GuardSettings.defaultEnabled(GuardSettings.VIDEO_MUTE), "Existing sound behavior stays the default");
        check(PrivacyLog.status(PrivacyLog.Kind.ANDROID_ID, PrivacyLog.Outcome.OBSERVED)
                == PrivacyLog.Status.REVIEW, "API observation is not a leak finding");
        check(PrivacyLog.status(PrivacyLog.Kind.SIFT_SDK_HTTP_2XX, PrivacyLog.Outcome.OBSERVED)
                == PrivacyLog.Status.REVIEW, "HTTP status alone does not identify a field");
        check(PrivacyLog.status(PrivacyLog.Kind.SIFT_BATCH_ADDRESSES, PrivacyLog.Outcome.OBSERVED)
                == PrivacyLog.Status.REVIEW, "Batch field alone does not establish a response");
        check(PrivacyLog.status(PrivacyLog.Kind.SIFT_SDK_HTTP_ADDRESSES, PrivacyLog.Outcome.OBSERVED)
                == PrivacyLog.Status.RISK, "Field correlated with a 2xx warrants notice");
        check(PrivacyLog.status(PrivacyLog.Kind.DOCUMENT, PrivacyLog.Outcome.OBSERVED)
                == PrivacyLog.Status.RISK, "Retained document metadata warrants notice");
        check(PrivacyLog.status(PrivacyLog.Kind.UPDATE, PrivacyLog.Outcome.CHANGED)
                == PrivacyLog.Status.REVIEW, "App updates warrant review");
        check(PrivacyLog.matchesSearch(PrivacyLog.Kind.SIFT, PrivacyLog.Outcome.OBSERVED,
                "sift 待核验 握手"), "Search crosses evidence and classification");
        System.out.println("PrivacyLog retention and search checks passed.");
    }

    private static void rejectRetention(long now, int days) {
        try {
            PrivacyLog.cutoff(now, days);
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Unexpected retention: " + days);
    }

    private static void check(boolean passed, String name) {
        if (!passed) {
            throw new AssertionError(name);
        }
    }
}
