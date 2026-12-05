package dev.phoneroot.claudeprivacy;

import java.util.HashSet;
import java.util.Set;

import java.io.IOException;
import java.util.Collection;
import java.util.Locale;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/** Request and serializer shapes verified for the audited Play DEX. */
final class VerifiedNetwork {
    static final long VERSION = 26120319L;

    private static final ThreadLocal<Set<String>> siftBatch = new ThreadLocal<>();
    private static final String CHECKED_APPS = "checked_app_list";

    private VerifiedNetwork() {}

    static String hostRule(String host) {
        switch (host.toLowerCase(Locale.ROOT)) {
            case "browser-intake-us5-datadoghq.com": return GuardSettings.DATADOG;
            case "o1158394.ingest.us.sentry.io": return GuardSettings.SENTRY;
            case "a-api.anthropic.com": return GuardSettings.SEGMENT;
            case "firebaseinstallations.googleapis.com": return GuardSettings.FIREBASE_INSTALL;
            case "fcmregistrations.googleapis.com": return GuardSettings.FIREBASE_PUSH;
            default: return null;
        }
    }

    static String requestKind(String scheme, String method, String host, String path) {
        if (!"https".equals(scheme) || !"POST".equals(method) || path == null) return null;
        if ("claude.ai".equalsIgnoreCase(host) && "/api/event_logging/v2/batch".equals(path)) {
            return "FIRST_PARTY_REQUEST";
        }
        if (("a-api.anthropic.com".equalsIgnoreCase(host) || "a.claude.ai".equalsIgnoreCase(host))
                && "/v1/b".equals(path)) {
            return "SEGMENT_REQUEST";
        }
        if ("api3.siftscience.com".equalsIgnoreCase(host)
                && path.startsWith("/v3/accounts/") && path.endsWith("/mobile_events")) {
            return "SIFT_REQUEST";
        }
        return null;
    }

    static String firebaseUrlKind(String scheme, String host, String path) {
        if (!"https".equals(scheme) || path == null) return null;
        if ("firebaseinstallations.googleapis.com".equalsIgnoreCase(host)) {
            if (path.matches("/v1/projects/[^/]+/installations")) return "FID_CREATE";
            if (path.matches("/v1/projects/[^/]+/installations/[^/]+/authTokens:generate")) return "FID_REFRESH";
        }
        if ("fcmregistrations.googleapis.com".equalsIgnoreCase(host)
                && path.matches("/v1/projects/[^/]+/registrations/[^/]+/topicSubscriptions/[^/]+")) {
            return "FCM_TOPIC";
        }
        return null;
    }

    static void install(ClassLoader loader, GuardEntry guard) {
        guard.safeHook(() -> hookChain(loader, guard), "verified request chain");
        guard.safeHook(() -> hookOuterBatch(loader, guard), "Sift outer upload batch");
        guard.safeHook(() -> XposedHelpers.findAndHookMethod(
                "com.google.firebase.messaging.FirebaseMessaging", loader, "B", new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam call) {
                        guard.observe("FCM_TOKEN");
                    }
                }), "Firebase token access");
        guard.safeHook(() -> hookSerializer(loader, guard, "j60.f", "j60.g"), "Sift device serializer");
        guard.safeHook(() -> hookSerializer(loader, guard, "j60.b", "j60.c"), "Sift app state serializer");
    }

    private static void hookChain(ClassLoader loader, GuardEntry guard) {
        Class<?> request = XposedHelpers.findClass("q01.bn", loader);
        XposedHelpers.findAndHookMethod("q08.h", loader, "C", request, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam call) {
                try {
                    Object input = call.args[0];
                    Object url = XposedHelpers.getObjectField(input, "B");
                    String kind = requestKind((String) XposedHelpers.getObjectField(url, "B"),
                            (String) XposedHelpers.getObjectField(input, "C"),
                            (String) XposedHelpers.getObjectField(url, "F"),
                            (String) XposedHelpers.callMethod(url, "C"));
                    if (kind == null) return;
                    guard.observe(kind);
                    String rule = "FIRST_PARTY_REQUEST".equals(kind) ? GuardSettings.FIRST_PARTY
                            : "SEGMENT_REQUEST".equals(kind) ? GuardSettings.SEGMENT : null;
                    if (rule != null && guard.enabled(rule)) {
                        guard.block(kind);
                        call.setThrowable(new IOException("Local Claude privacy rule"));
                    }
                } catch (RuntimeException | LinkageError unsupported) {
                    guard.observe("COVERAGE");
                }
            }
        });
    }

    private static void hookOuterBatch(ClassLoader loader, GuardEntry guard) {
        XposedHelpers.findAndHookMethod("j60.n", loader, "serialize",
                XposedHelpers.findClass("p93.f", loader), Object.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam call) {
                        siftBatch.set(new HashSet<>());
                    }

                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        Set<String> fields = siftBatch.get();
                        siftBatch.remove();
                        if (!call.hasThrowable() && fields != null) {
                            guard.observe("SIFT_BATCH");
                            boolean checkedApps = fields.remove(CHECKED_APPS);
                            if (checkedApps && !fields.contains("SIFT_APPS")) {
                                guard.observe("SIFT_BATCH_APPS_EMPTY");
                            }
                            for (String field : fields) guard.observe("SIFT_BATCH_" + field.substring(5));
                        }
                    }
                });
    }

    private static void siftField(GuardEntry guard, String kind) {
        guard.observe(kind);
        Set<String> fields = siftBatch.get();
        if (fields != null) fields.add(kind);
    }

    private static void hookSerializer(ClassLoader loader, GuardEntry guard, String serializer,
                                       String model) {
        Class<?> shape = XposedHelpers.findClass(model, loader);
        XposedHelpers.findAndHookMethod(serializer, loader, "serialize",
                XposedHelpers.findClass("p93.f", loader), Object.class, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        if (call.hasThrowable() || !shape.isInstance(call.args[1])) return;
                        Object payload = call.args[1];
                        try {
                            if ("j60.g".equals(model)) {
                                Set<String> batch = siftBatch.get();
                                if (batch != null) batch.add(CHECKED_APPS);
                                if (present(payload, "L")) siftField(guard, "SIFT_ID");
                                if (present(payload, "F") || present(payload, "G")) siftField(guard, "SIFT_RADIO");
                                if (present(payload, "J") || present(payload, "M")) siftField(guard, "SIFT_BUILD");
                                if (present(payload, "S")) siftField(guard, "SIFT_APPS");
                            } else if (present(payload, "J")) {
                                siftField(guard, "SIFT_ADDRESSES");
                            }
                        } catch (RuntimeException | LinkageError unsupported) {
                            guard.observe("COVERAGE");
                        }
                    }
                });
    }

    private static boolean present(Object model, String field) {
        Object value = XposedHelpers.getObjectField(model, field);
        if (value instanceof CharSequence) return ((CharSequence) value).length() != 0;
        return value instanceof Collection && !((Collection<?>) value).isEmpty();
    }
}
