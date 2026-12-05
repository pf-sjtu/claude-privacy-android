package dev.phoneroot.claudeprivacy;

import java.io.IOException;
import java.net.URL;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import dev.phoneroot.claudeprivacy.HookCoverage.Point;

/** Evidence for the verified Sentry SDK path. Never invokes a payload provider. */
final class SentryEvidence {
    private static final Pattern ENVELOPE_PATH = Pattern.compile("/api/[0-9]+/envelope/");
    private static final BodyEvidence ITEMS = new BodyEvidence();
    private static final int MAX_ITEMS = 32;

    private SentryEvidence() {}

    static boolean matches(String scheme, String host, int port, String path) {
        return "https".equals(scheme) && (port == -1 || port == 443)
                && "o1158394.ingest.us.sentry.io".equalsIgnoreCase(host)
                && path != null && ENVELOPE_PATH.matcher(path).matches();
    }

    static void install(ClassLoader loader, GuardEntry guard) {
        guard.safeHook(Point.SENTRY_ITEMS, () -> hookItems(loader, guard));
        guard.safeHook(Point.SENTRY_TRANSPORT, () -> hookTransport(loader, guard));
    }

    private static void hookTransport(ClassLoader loader, GuardEntry guard) {
        Class<?> envelope = XposedHelpers.findClass("i31.c", loader);
        XposedHelpers.findAndHookMethod("io.sentry.transport.g", loader, "F", envelope, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam call) {
                try {
                    Object connection = XposedHelpers.getObjectField(call.thisObject, "C");
                    Object endpoint = get(connection, "Z");
                    if (!(endpoint instanceof URL)) return;
                    URL url = (URL) endpoint;
                    if (!matches(url.getProtocol(), url.getHost(), url.getPort(), url.getPath())) return;
                    boolean blocked = guard.enabled(GuardSettings.SENTRY);
                    if (blocked) call.setThrowable(new IOException("Local Claude privacy rule"));
                    evidence(guard, "SE_ENV", blocked);
                    for (String category : envelopeCategories(call.args[0])) evidence(guard, category, blocked);
                } catch (RuntimeException | LinkageError unsupported) {
                    guard.observe("COVERAGE");
                }
            }
        });
    }

    private static void hookItems(ClassLoader loader, GuardEntry guard) {
        Class<?> session = XposedHelpers.findClass("io.sentry.jf", loader);
        XposedHelpers.findAndHookMethod("io.sentry.gp", loader, "G",
                XposedHelpers.findClass("io.sentry.cg", loader), session, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        if (call.hasThrowable() || call.getResult() == null) return;
                        try {
                            Set<String> fields = new LinkedHashSet<>();
                            present(fields, call.args[1], "DZ", "SE_SESSION_ID");
                            present(fields, call.args[1], "DX", "SE_DISTINCT_ID");
                            ITEMS.record(call.getResult(), fields);
                        } catch (RuntimeException | LinkageError unsupported) {
                            guard.observe("COVERAGE");
                        }
                    }
                });
        XposedHelpers.findAndHookMethod("io.sentry.gc", loader, "K",
                XposedHelpers.findClass("io.sentry.g9", loader), java.util.ArrayList.class, session,
                XposedHelpers.findClass("io.sentry.jp", loader), XposedHelpers.findClass("io.sentry.fh", loader),
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        if (call.hasThrowable() || call.args[0] == null || call.getResult() == null) return;
                        try {
                            Object items = get(call.getResult(), "DW");
                            if (!(items instanceof List) || ((List<?>) items).isEmpty()) return;
                            Object event = call.args[0];
                            Object user = get(event, "F3");
                            Set<String> fields = new LinkedHashSet<>();
                            present(fields, user, "Z", "SE_USER_ID");
                            present(fields, user, "X", "SE_EMAIL");
                            present(fields, user, "DW", "SE_USER_ID");
                            switch (event.getClass().getName()) {
                                case "io.sentry.gr": present(fields, event, "FJ", "SE_OPERATION"); break;
                                case "io.sentry.protocol.bb": present(fields, event, "FB", "SE_OPERATION"); break;
                                default: break;
                            }
                            deviceCategories(event, fields);
                            ITEMS.record(((List<?>) items).get(0), fields);
                        } catch (RuntimeException | LinkageError unsupported) {
                            guard.observe("COVERAGE");
                        }
                    }
                });
    }

    private static void deviceCategories(Object event, Set<String> fields) {
        Object contexts = get(get(event, "Z"), "X");
        if (!(contexts instanceof Map)) return;
        Object device = ((Map<?, ?>) contexts).get("device");
        if (device == null || !"io.sentry.protocol.k".equals(device.getClass().getName())) return;
        present(fields, device, "F2", "SE_BATTERY_LEVEL");
        present(fields, device, "F3", "SE_CHARGING");
        present(fields, device, "FS", "SE_BATTERY_TEMPERATURE");
        present(fields, device, "FM", "SE_BOOT_TIME");
        present(fields, device, "F8", "SE_FREE_MEMORY");
        present(fields, device, "FD", "SE_FREE_STORAGE");
        present(fields, device, "FG", "SE_FREE_STORAGE");
    }

    private static Set<String> envelopeCategories(Object envelope) {
        Set<String> categories = new LinkedHashSet<>();
        Object header = get(envelope, "Z");
        present(categories, header, "X", "SE_EVENT_ID");
        Object trace = get(header, "DW");
        present(categories, trace, "X", "SE_TRACE_ID");
        present(categories, trace, "DZ", "SE_USER_ID");
        present(categories, trace, "F0", "SE_OPERATION");
        present(categories, trace, "F4", "SE_REPLAY_ID");
        Object list = get(envelope, "DW");
        if (!(list instanceof Iterable)) return categories;
        int remaining = MAX_ITEMS;
        for (Object item : (Iterable<?>) list) {
            if (remaining-- == 0) {
                categories.add("SE_SCAN_LIMIT");
                break;
            }
            Object type = get(get(item, "B"), "DZ");
            if (!(type instanceof Enum)) continue;
            switch (((Enum<?>) type).name()) {
                case "Session": categories.add("SE_SESSION"); break;
                case "Event": categories.add("SE_ERROR"); break;
                case "Transaction": case "Span": categories.add("SE_TRANSACTION"); break;
                case "ReplayEvent": case "ReplayRecording": case "ReplayVideo":
                    categories.add("SE_REPLAY"); break;
                case "Attachment": categories.add("SE_ATTACHMENT"); break;
                case "ClientReport": categories.add("SE_CLIENT_REPORT"); break;
                default: categories.add("SE_OTHER");
            }
            List<String> fields = ITEMS.fields(item);
            if (fields != null) categories.addAll(fields);
        }
        return categories;
    }

    private static Object get(Object object, String field) {
        return object == null ? null : XposedHelpers.getObjectField(object, field);
    }

    private static void present(Set<String> categories, Object object, String field, String category) {
        Object value = get(object, field);
        if (value != null && (!(value instanceof String) || !((String) value).isEmpty())) {
            categories.add(category);
        }
    }

    private static void evidence(GuardEntry guard, String category, boolean blocked) {
        guard.observe(category);
        if (blocked) guard.block(category);
    }
}
