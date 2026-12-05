package dev.phoneroot.claudeprivacy;

import java.io.IOException;
import java.util.Collection;
import java.util.Locale;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/** Request and serializer shapes verified for the audited Play DEX. */
final class VerifiedNetwork {
    static final long VERSION = 26120319L;

    private VerifiedNetwork() {}

    static String hostRule(String host) {
        switch (host.toLowerCase(Locale.ROOT)) {
            case "browser-intake-us5-datadoghq.com": return GuardSettings.DATADOG;
            case "o1158394.ingest.us.sentry.io": return GuardSettings.SENTRY;
            case "a-api.anthropic.com": return GuardSettings.SEGMENT;
            case "firebaseinstallations.googleapis.com":
            case "fcmregistrations.googleapis.com": return GuardSettings.FIREBASE;
            default: return null;
        }
    }

    static String requestKind(String scheme, String method, String host, String path) {
        if (!"https".equals(scheme) || !"POST".equals(method) || path == null) return null;
        if ("claude.ai".equalsIgnoreCase(host) && "/api/event_logging/v2/batch".equals(path)) {
            return "FIRST_PARTY_REQUEST";
        }
        if ("a-api.anthropic.com".equalsIgnoreCase(host) && "/v1/b".equals(path)) {
            return "SEGMENT_REQUEST";
        }
        if ("api3.siftscience.com".equalsIgnoreCase(host)
                && path.startsWith("/v3/accounts/") && path.endsWith("/mobile_events")) {
            return "SIFT_REQUEST";
        }
        return null;
    }

    static void install(ClassLoader loader, GuardEntry guard) {
        guard.safeHook(() -> hookChain(loader, guard), "verified request chain");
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
                                if (present(payload, "L")) guard.observe("SIFT_ID");
                                if (present(payload, "F") || present(payload, "G")) guard.observe("SIFT_RADIO");
                                if (present(payload, "J") || present(payload, "M")) guard.observe("SIFT_BUILD");
                                if (present(payload, "S")) guard.observe("SIFT_APPS");
                            } else if (present(payload, "J")) {
                                guard.observe("SIFT_ADDRESSES");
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
