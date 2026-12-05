package dev.phoneroot.claudeprivacy;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Reduces language detail before encoding verified Claude requests. */
final class RequestLanguage {
    private static final String HEADER = "Accept-Language";
    private static final String CONNECT_VERSION = "Connect-Protocol-Version";
    private static final String CONVERSATION_PATH =
            "/claudeai-rpc/anthropic.bard.api.v1alpha.ConversationService/PerformAction";

    private RequestLanguage() {}

    enum Route {
        STARTUP(GuardSettings.STARTUP_LANGUAGE, "STARTUP_LANGUAGE"),
        CONVERSATION(GuardSettings.CONVERSATION_LANGUAGE, "CONVERSATION_LANGUAGE");

        final String key;
        final String event;

        Route(String key, String event) {
            this.key = key;
            this.event = event;
        }
    }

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
                    Route route = null;
                    try {
                        Object address = requestUrl.get(original);
                        route = match((String) scheme.get(address), (String) requestMethod.get(original),
                                (String) host.get(address), port.getInt(address), (String) path.invoke(address));
                        if (route == null || !guard.enabled(route.key)) return;
                        Object currentHeaders = requestHeaders.get(original);
                        if (route == Route.CONVERSATION && !"1".equals(header.invoke(currentHeaders, CONNECT_VERSION))) return;
                        String value = (String) header.invoke(currentHeaders, HEADER);
                        String reduced = primary(value);
                        if (reduced == null || reduced.equals(value)) return;
                        Object draft = copy.invoke(original);
                        set.invoke(draft, HEADER, reduced);
                        call.args[0] = create.newInstance(draft);
                        call.setObjectExtra("claudeprivacy.request_language", route);
                    } catch (ReflectiveOperationException | RuntimeException unavailable) {
                        if (route != null) guard.observe(route.event + "_UNAVAILABLE");
                    }
                }

                @Override protected void afterHookedMethod(MethodHookParam call) {
                    Object route = call.getObjectExtra("claudeprivacy.request_language");
                    if (!call.hasThrowable() && route instanceof Route) {
                        guard.observe(((Route) route).event + "_APPLIED");
                    }
                }
            });
        } catch (ReflectiveOperationException unavailable) {
            throw new IllegalStateException("Request language gate unavailable", unavailable);
        }
    }

    static Route match(String scheme, String method, String host, int port, String path) {
        if (!"https".equals(scheme) || !"claude.ai".equalsIgnoreCase(host) || port != 443) return null;
        if ("GET".equals(method) && "/api/bootstrap".equals(path)) return Route.STARTUP;
        if ("POST".equals(method) && CONVERSATION_PATH.equals(path)) return Route.CONVERSATION;
        return null;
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
