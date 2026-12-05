package dev.phoneroot.claudeprivacy;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Reduces language detail just before encoding the verified startup request. */
final class StartupLanguage {
    private static final String HEADER = "Accept-Language";

    private StartupLanguage() {}

    static void install(ClassLoader loader, GuardEntry guard) {
        try {
            Class<?> request = loader.loadClass("q01.bn");
            Class<?> builder = loader.loadClass("q01.bm");
            Class<?> url = loader.loadClass("q01.bb");
            Class<?> headers = loader.loadClass("q01.b8");
            Class<?> exchange = loader.loadClass("b86.b");
            Field requestUrl = request.getField("B");
            Field requestMethod = request.getField("C");
            Field requestHeaders = request.getField("D");
            Field scheme = url.getField("B");
            Field host = url.getField("F");
            Field port = url.getField("G");
            Method path = url.getMethod("C");
            Method header = headers.getMethod("C", String.class);
            Method copy = request.getMethod("C");
            Method set = builder.getMethod("C", String.class, String.class);
            Constructor<?> create = request.getConstructor(builder);
            XposedBridge.hookMethod(exchange.getDeclaredMethod("L", request), new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    Object original = call.args[0];
                    if (!request.isInstance(original)) return;
                    try {
                        Object address = requestUrl.get(original);
                        if (!matches((String) scheme.get(address), (String) requestMethod.get(original),
                                (String) host.get(address), port.getInt(address), (String) path.invoke(address))
                                || !guard.enabled(GuardSettings.STARTUP_LANGUAGE)) return;
                        String value = (String) header.invoke(requestHeaders.get(original), HEADER);
                        String reduced = primary(value);
                        if (reduced == null || reduced.equals(value)) return;
                        Object draft = copy.invoke(original);
                        set.invoke(draft, HEADER, reduced);
                        call.args[0] = create.newInstance(draft);
                        call.setObjectExtra("claudeprivacy.startup_language", Boolean.TRUE);
                    } catch (ReflectiveOperationException | RuntimeException unavailable) {
                        guard.observe("STARTUP_LANGUAGE_UNAVAILABLE");
                    }
                }

                @Override protected void afterHookedMethod(MethodHookParam call) {
                    if (!call.hasThrowable() && Boolean.TRUE.equals(call.getObjectExtra("claudeprivacy.startup_language"))) {
                        guard.observe("STARTUP_LANGUAGE_APPLIED");
                    }
                }
            });
        } catch (ReflectiveOperationException unavailable) {
            throw new IllegalStateException("Startup language gate unavailable", unavailable);
        }
    }

    static boolean matches(String scheme, String method, String host, int port, String path) {
        return "https".equals(scheme) && "GET".equals(method) && "claude.ai".equalsIgnoreCase(host)
                && port == 443 && "/api/bootstrap".equals(path);
    }

    static String primary(String value) {
        if (value == null || value.isEmpty()) return null;
        try {
            List<Locale.LanguageRange> choices = Locale.LanguageRange.parse(value);
            Locale.LanguageRange choice = choices.get(0);
            if (choice.getWeight() == 0 || choice.getRange().contains("*")) return null;
            Locale preferred = new Locale.Builder().setLanguageTag(choice.getRange()).build();
            String language = preferred.getLanguage();
            if (language.isEmpty()) return null;
            String script = preferred.getScript();
            return script.isEmpty() ? language : language + "-" + script;
        } catch (IllegalArgumentException | IndexOutOfBoundsException unsupported) {
            return null;
        }
    }
}
