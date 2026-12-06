package dev.phoneroot.claudeprivacy;

import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;

import java.io.ByteArrayInputStream;
import java.util.HashSet;
import java.util.Set;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.ZoneId;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import dev.phoneroot.claudeprivacy.HookCoverage.Point;

/** Request and serializer shapes verified for the audited Play DEX. */
final class VerifiedNetwork {
    static final long VERSION = 26120319L;

    private static final ThreadLocal<Set<String>> siftBatch = new ThreadLocal<>();
    private static final ThreadLocal<Set<String>> encoding = new ThreadLocal<>();
    private static final BodyEvidence bodies = new BodyEvidence();
    private static final BodyEvidence pendingUploads = new BodyEvidence();
    private static final BodyEvidence pushExchanges = new BodyEvidence();
    private static final BodyEvidence firstPartyBodies = new BodyEvidence();
    private static final String FIRST_PARTY_ROUTE = "event_logging/v2/batch";
    private static final ThreadLocal<FirstPartyFrame> firstPartyEncoding = new ThreadLocal<>();
    private static final String CHECKED_APPS = "checked_app_list";
    private static final int SIFT_REQUIRED_LIST = 1 << 13;
    private static final int SIFT_INSTALLED_APPS = 1 << 14;
    private static final ThreadLocal<int[]> siftDeviceWrites = new ThreadLocal<>();
    private static final String SIFT_ROUTE = "v3/accounts/{account}/mobile_events";
    private static final Pattern PUSH_CHANNEL_ROUTE = Pattern.compile("/api/organizations/"
            + "[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}/notification/channels");
    private static final ThreadLocal<Boolean> tokenLookup = new ThreadLocal<>();
    private static final ThreadLocal<DatadogBatch> datadogUpload = new ThreadLocal<>();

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
        if ("claude.ai".equalsIgnoreCase(host) && PUSH_CHANNEL_ROUTE.matcher(path).matches()) {
            return "PUSH_BINDING_REQUEST";
        }
        if ("browser-intake-us5-datadoghq.com".equalsIgnoreCase(host)) {
            if ("/api/v2/rum".equals(path)) return "DD_RUM_REQUEST";
            if ("/api/v2/spans".equals(path)) return "DD_SPANS_REQUEST";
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
        SentryEvidence.install(loader, guard);
        guard.safeHook(Point.REQUESTS, () -> hookChain(loader, guard));
        guard.safeHook(Point.SEGMENT_WEB, () -> hookSegmentWeb(loader, guard));
        guard.safeHook(Point.PDF_PREVIEW, () -> hookPdfPreview(loader, guard));
        guard.safeHook(Point.PDF_PREVIEW_INLINE, () -> hookInlinePdfPreview(guard));
        guard.safeHook(Point.USER_TIME_ZONE, () -> hookUserTimeZone(loader, guard));
        guard.safeHook(Point.CHAT_TIME_ZONE, () -> hookChatTimeZone(loader, guard));
        guard.safeHook(Point.APP_TIME_ZONE_SOURCE, () -> hookAppTimeZone(loader, guard));
        guard.safeHook(Point.CALENDAR_TIME_READ, () -> CalendarTimeZone.installRead(loader, guard));
        guard.safeHook(Point.CALENDAR_TIME_WRITE, () -> CalendarTimeZone.installWrite(loader, guard));
        guard.safeHook(Point.WEB_TIME_ZONE, () -> ChromiumTimeZone.install(guard));
        guard.safeHook(Point.WIDGET_ENVIRONMENT, () -> WidgetEnvironment.install(loader, guard));
        guard.safeHook(Point.STARTUP_LANGUAGE, () -> RequestLanguage.install(loader, guard));
        guard.safeHook(Point.BROWSER_LANGUAGE, () -> BrowserLanguage.install(loader, guard));
        guard.safeHook(Point.DEVICE_STATUS, () -> DeviceToolResults.installStatus(loader, guard));
        guard.safeHook(Point.DEVICE_APP_SETTINGS, () -> DeviceToolResults.installAppSettings(loader, guard));
        guard.safeHook(Point.DEVICE_USAGE_RESULT, () -> DeviceToolResults.installAppUsage(loader, guard));
        ClipboardPrivacy.install(loader, guard);
        guard.safeHook(Point.DEVICE_APP_SEARCH, () -> hookOptionalDeviceRead(loader, guard,
                "j85.l", "C", GuardSettings.DEVICE_APP_SEARCH, "DEVICE_APP_SEARCH",
                Collections.emptyList(), String.class));
        guard.safeHook(Point.DEVICE_APP_USAGE, () -> hookOptionalDeviceRead(loader, guard,
                "j85.j", "G", GuardSettings.DEVICE_APP_USAGE, "DEVICE_APP_USAGE", null, long.class, long.class));
        guard.safeHook(Point.DATADOG_BATCH, () -> hookDatadogBatch(loader, guard));
        guard.safeHook(Point.FIRST_PARTY_BATCH, () -> hookFirstPartyEncoding(loader, guard));
        guard.safeHook(Point.SIFT_BATCH, () -> hookOuterBatch(loader, guard));
        guard.safeHook(Point.SIFT_BODY, () -> hookBodyEncoding(loader, guard));
        guard.safeHook(Point.SIFT_UPLOAD, () -> hookSiftUpload(loader, guard));
        guard.safeHook(Point.FCM_TOKEN, () -> hookFirebaseToken(loader, guard));
        guard.safeHook(Point.PUSH_BINDING, () -> hookPushBinding(loader, guard));
        guard.safeHook(Point.PUSH_RESPONSE, () -> hookPushExchange(loader, guard));
        guard.safeHook(Point.PUSH_DELIVERY, () -> hookPushDelivery(loader, guard));
        guard.safeHook(Point.SIFT_DEVICE, () -> hookSerializer(loader, guard, "j60.f", "j60.g"));
        guard.safeHook(Point.SIFT_APP_ENCODING, () -> hookSiftAppEncoding(loader));
        guard.safeHook(Point.SIFT_APP, () -> hookSerializer(loader, guard, "j60.b", "j60.c"));
    }

    private static void hookAppTimeZone(ClassLoader loader, GuardEntry guard) {
        for (String clock : new String[]{"g51.b", "g51.g"}) {
            XposedHelpers.findAndHookMethod(clock, loader, "H", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    String id = appClockZone(guard);
                    if (id.isEmpty()) return;
                    call.setResult(id);
                    guard.observe("APP_TIME_ZONE_SOURCE");
                }
            });
            XposedHelpers.findAndHookMethod(clock, loader, "C", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    String id = appClockZone(guard);
                    if (id.isEmpty()) return;
                    call.setResult(ZoneId.of(id).getRules().getOffset(Instant.now()).getTotalSeconds() / 60);
                    guard.observe("APP_TIME_ZONE_SOURCE");
                }
            });
        }
    }

    private static String appClockZone(GuardEntry guard) {
        String id = guard.configuredTimeZone();
        if (id.isEmpty()) return id;
        for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
            String owner = frame.getClassName();
            if (owner.startsWith("j60.") || owner.startsWith("com.google.")
                    || owner.startsWith("com.sift") || owner.startsWith("com.datadog.")
                    || owner.startsWith("io.sentry.") || owner.startsWith("com.plaid.")
                    || owner.equals("e22.c") || owner.equals("f97.c") || owner.equals("i31.c")
                    || owner.equals("j94.hv") || owner.equals("j94.hx")
                    || owner.equals("j20.b4") || (owner.startsWith("j81.") && !owner.equals("j81.bd"))) {
                return UserTimeZone.FOLLOW_PHONE;
            }
        }
        return id;
    }

    private static void hookChatTimeZone(ClassLoader loader, GuardEntry guard) {
        Class<?> completion = XposedHelpers.findClass("c86.j", loader);
        XposedHelpers.findAndHookMethod("c86.h", loader, "serialize", XposedHelpers.findClass("p93.f", loader),
                Object.class, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        if (call.hasThrowable() || !completion.isInstance(call.args[1])) return;
                        String id = guard.configuredTimeZone();
                        if (id.isEmpty()) guard.observe("CHAT_TIME_ZONE_PHONE");
                        else if (id.equals(XposedHelpers.getObjectField(call.args[1], "C"))) {
                            guard.observe("CHAT_TIME_ZONE_APPLIED");
                        } else {
                            guard.observe("CHAT_TIME_ZONE_UNCONFIRMED");
                        }
                    }
                });
    }

    private static void hookUserTimeZone(ClassLoader loader, GuardEntry guard) {
        Class<?> toolResult = XposedHelpers.findClass("j94.v0", loader);
        XposedHelpers.findAndHookMethod("j94.tz", loader, "serialize", XposedHelpers.findClass("p93.f", loader),
                Object.class, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        if (call.hasThrowable() || !toolResult.isInstance(call.args[1])) return;
                        String id = guard.configuredTimeZone();
                        if (id.isEmpty()) guard.observe("USER_TIME_ZONE_PHONE");
                        else if (id.equals(XposedHelpers.getObjectField(call.args[1], "D"))) {
                            guard.observe("USER_TIME_ZONE_APPLIED");
                        }
                    }
                });
    }

    private static void hookOptionalDeviceRead(ClassLoader loader, GuardEntry guard, String owner,
                                               String method, String key, String kind, Object unavailable,
                                               Class<?>... arguments) {
        Object[] signature = new Object[arguments.length + 1];
        System.arraycopy(arguments, 0, signature, 0, arguments.length);
        signature[arguments.length] = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam call) {
                if (guard.enabled(key)) {
                    call.setResult(unavailable);
                    guard.block(kind);
                } else {
                    guard.observe(kind);
                }
            }
        };
        XposedHelpers.findAndHookMethod(owner, loader, method, signature);
    }

    static boolean matchesSegmentWeb(String scheme, String method, String host,
                                     int port, String userInfo, String path) {
        return (port == -1 || port == 443) && userInfo == null
                && "SEGMENT_REQUEST".equals(requestKind(scheme, method, host, path));
    }

    private static void hookSegmentWeb(ClassLoader loader, GuardEntry guard) {
        XposedHelpers.findAndHookMethod("k68.bd", loader, "shouldInterceptRequest",
                WebView.class, WebResourceRequest.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        WebResourceRequest request = (WebResourceRequest) param.args[1];
                        if (request == null) return;
                        Uri url = request.getUrl();
                        if (url == null || !matchesSegmentWeb(url.getScheme(), request.getMethod(),
                                url.getHost(), url.getPort(), url.getEncodedUserInfo(), url.getEncodedPath())) {
                            return;
                        }
                        String kind = "SEGMENT_WEB_REQUEST";
                        if (guard.enabled(GuardSettings.SEGMENT)) {
                            param.setResult(new WebResourceResponse("text/plain", "UTF-8", 403,
                                    "Forbidden", Collections.emptyMap(), new ByteArrayInputStream(new byte[0])));
                            guard.block(kind);
                        } else {
                            guard.observe(kind);
                        }
                    }
                });
    }

    static String pdfPreviewKind(String scheme, String method, String host, int port,
                                 String userInfo, String path, boolean suppliedResponse) {
        if (userInfo != null || !"GET".equals(method)) return null;
        if ("http".equals(scheme) && (port == -1 || port == 80)
                && "pdfproxy.local".equalsIgnoreCase(host) && "/viewer.html".equals(path)) {
            return suppliedResponse ? "PDF_VIEWER_RESPONSE" : null;
        }
        if ("https".equals(scheme) && (port == -1 || port == 443)
                && "cdn.jsdelivr.net".equalsIgnoreCase(host)
                && ("/npm/pdfjs-dist@3.11.174/build/pdf.min.js".equals(path)
                || "/npm/pdfjs-dist@3.11.174/build/pdf.worker.min.js".equals(path))) {
            return suppliedResponse ? "PDF_SCRIPT_RESPONSE" : "PDF_SCRIPT_REQUEST";
        }
        return null;
    }

    static Map<String, String> pdfPrivacyHeaders(Map<String, String> original) {
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (original != null) headers.putAll(original);
        headers.remove("Referrer-Policy");
        headers.put("Referrer-Policy", "no-referrer");
        String previous = headers.remove("Permissions-Policy");
        String denied = "geolocation=(), camera=(), microphone=(), accelerometer=(), gyroscope=(), magnetometer=()";
        headers.put("Permissions-Policy", previous == null || previous.trim().isEmpty()
                ? denied : previous + ", " + denied);
        return headers;
    }

    private static void hookPdfPreview(ClassLoader loader, GuardEntry guard) {
        XposedHelpers.findAndHookMethod("h29.bk", loader, "shouldInterceptRequest",
                WebView.class, WebResourceRequest.class, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        if (param.hasThrowable()) return;
                        WebResourceRequest request = (WebResourceRequest) param.args[1];
                        if (request == null) return;
                        Uri url = request.getUrl();
                        if (url == null) return;
                        String kind = pdfPreviewKind(url.getScheme(), request.getMethod(), url.getHost(),
                                url.getPort(), url.getEncodedUserInfo(), url.getEncodedPath(),
                                param.getResult() instanceof WebResourceResponse);
                        if (kind == null) return;
                        guard.observe(kind);
                        if (!"PDF_VIEWER_RESPONSE".equals(kind) || !request.isForMainFrame()
                                || !guard.enabled(GuardSettings.PDF_VIEWER_PRIVACY)) return;
                        WebResourceResponse response = (WebResourceResponse) param.getResult();
                        if (!"text/html".equalsIgnoreCase(response.getMimeType())) return;
                        try {
                            response.setResponseHeaders(pdfPrivacyHeaders(response.getResponseHeaders()));
                            guard.observe("PDF_VIEWER_PRIVACY_APPLIED");
                        } catch (IllegalStateException immutableResponse) {
                            guard.observe("PDF_VIEWER_PRIVACY_UNAVAILABLE");
                        }
                    }
                });
    }

    static String protectInlinePdf(String html) {
        int head = html.indexOf("<head>");
        if (head < 0 || !html.contains("_claude_bridge") || !html.contains("pdfjsLib.getDocument(")
                || !html.contains("cdn.jsdelivr.net/npm/pdfjs-dist@3.11.174/build/pdf.min.js")
                || !html.contains("cdn.jsdelivr.net/npm/pdfjs-dist@3.11.174/build/pdf.worker.min.js")) return html;
        int insertion = head + "<head>".length();
        return html.substring(0, insertion) + "<meta name=\"referrer\" content=\"no-referrer\">"
                + html.substring(insertion);
    }

    private static void hookInlinePdfPreview(GuardEntry guard) {
        XposedHelpers.findAndHookMethod(WebView.class, "loadDataWithBaseURL", String.class, String.class,
                String.class, String.class, String.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args[0] != null || param.args[4] != null || !"text/html".equals(param.args[2])
                                || !(param.args[1] instanceof String)) return;
                        String html = (String) param.args[1];
                        if (!guard.enabled(GuardSettings.PDF_VIEWER_PRIVACY)) return;
                        String protectedHtml = protectInlinePdf(html);
                        if (protectedHtml == html) return;
                        for (StackTraceElement caller : new Throwable().getStackTrace()) {
                            if ("h29.c3".equals(caller.getClassName())) {
                                param.args[1] = protectedHtml;
                                param.setObjectExtra("claudeprivacy.inline_pdf", Boolean.TRUE);
                                return;
                            }
                        }
                    }

                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        if (!param.hasThrowable() && Boolean.TRUE.equals(param.getObjectExtra("claudeprivacy.inline_pdf"))) {
                            guard.observe("PDF_INLINE_PRIVACY_APPLIED");
                        }
                    }
                });
    }

    private static final class DatadogBatch {
        final String route;
        final Set<String> categories;
        DatadogBatch(String route, Set<String> categories) {
            this.route = route;
            this.categories = categories;
        }
    }

    private static void hookDatadogBatch(ClassLoader loader, GuardEntry guard) {
        XposedHelpers.findAndHookMethod("l89.b", loader, "B", XposedHelpers.findClass("l79.b", loader),
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam call) {
                        call.setObjectExtra("claudeprivacy.previous_datadog", datadogUpload.get());
                        datadogUpload.remove();
                        try {
                            Object batch = call.args[0];
                            URI url = new URI((String) XposedHelpers.getObjectField(batch, "D"));
                            String route = requestKind(url.getScheme(), "POST", url.getHost(), url.getRawPath());
                            if (!isDatadogRoute(route)) return;
                            Object raw = XposedHelpers.getObjectField(batch, "G");
                            if (!(raw instanceof byte[])) return;
                            Set<String> categories = DatadogEvidence.categories((byte[]) raw, "DD_RUM_REQUEST".equals(route));
                            datadogUpload.set(new DatadogBatch(route, categories));
                            guard.observe("DD_SDK_BATCH");
                            for (String category : categories) guard.observe(category);
                        } catch (URISyntaxException | RuntimeException | LinkageError unsupported) {
                            guard.observe("COVERAGE");
                        }
                    }

                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        Object previous = call.getObjectExtra("claudeprivacy.previous_datadog");
                        if (previous instanceof DatadogBatch) datadogUpload.set((DatadogBatch) previous);
                        else datadogUpload.remove();
                    }
                });
    }

    private static final class FirstPartyFrame {
        final Object batch;
        Set<String> categories;
        FirstPartyFrame(Object batch) { this.batch = batch; }
    }

    private static void hookFirstPartyEncoding(ClassLoader loader, GuardEntry guard) {
        Class<?> batch = XposedHelpers.findClass("d01.c", loader);
        XposedHelpers.findAndHookMethod("d01.b", loader, "serialize",
                XposedHelpers.findClass("p93.f", loader), Object.class, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        FirstPartyFrame frame = firstPartyEncoding.get();
                        if (frame == null || frame.batch != call.args[1] || call.hasThrowable()) return;
                        try {
                            frame.categories = FirstPartyEvidence.categories(frame.batch);
                        } catch (RuntimeException | LinkageError unsupported) {
                            guard.observe("COVERAGE");
                        }
                    }
                });
        XposedHelpers.findAndHookMethod("i14.p", loader, "F", XposedHelpers.findClass("i14.n", loader),
                XposedHelpers.findClass("p95.c", loader), XposedHelpers.findClass("i14.bp", loader),
                boolean.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam call) {
                        call.setObjectExtra("claudeprivacy.previous_first_party", firstPartyEncoding.get());
                        firstPartyEncoding.remove();
                        try {
                            if (!FIRST_PARTY_ROUTE.equals(XposedHelpers.getObjectField(call.args[0], "C"))) return;
                            Object model = XposedHelpers.getObjectField(call.args[2], "B");
                            if (batch.isInstance(model)) firstPartyEncoding.set(new FirstPartyFrame(model));
                        } catch (RuntimeException | LinkageError unsupported) {
                            guard.observe("COVERAGE");
                        }
                    }

                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        FirstPartyFrame frame = firstPartyEncoding.get();
                        Object previous = call.getObjectExtra("claudeprivacy.previous_first_party");
                        if (previous instanceof FirstPartyFrame) firstPartyEncoding.set((FirstPartyFrame) previous);
                        else firstPartyEncoding.remove();
                        if (frame == null || frame.categories == null || call.hasThrowable() || call.getResult() == null) return;
                        firstPartyBodies.record(call.getResult(), frame.categories);
                        for (String category : frame.categories) guard.observe(category);
                    }
                });
    }

    private static void hookPushExchange(ClassLoader loader, GuardEntry guard) {
        Class<?> exchange = XposedHelpers.findClass("b86.b", loader);
        XposedHelpers.findAndHookMethod(exchange, "L", XposedHelpers.findClass("q01.bn", loader),
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        if (call.hasThrowable()) return;
                        try {
                            if (!"PUSH_BINDING_REQUEST".equals(kindOf(call.args[0]))) return;
                            pushExchanges.record(call.thisObject, Collections.emptyList());
                            guard.observe("PUSH_BINDING_PROTOCOL");
                        } catch (RuntimeException | LinkageError unsupported) {
                            guard.observe("COVERAGE");
                        }
                    }
                });
        XposedHelpers.findAndHookMethod(exchange, "H", boolean.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam call) {
                if (pushExchanges.fields(call.thisObject) == null) return;
                if (call.hasThrowable()) {
                    pushExchanges.take(call.thisObject);
                    return;
                }
                Object headers = call.getResult();
                if (headers == null) return; // Protocol can wait for final headers after 100 Continue.
                try {
                    if (XposedHelpers.getObjectField(headers, "R") != call.thisObject) return;
                    int status = XposedHelpers.getIntField(headers, "D");
                    if (status < 200 || status > 599 || pushExchanges.take(call.thisObject) == null) return;
                    guard.observe(status < 300 ? "PUSH_BINDING_HTTP_2XX" : "PUSH_BINDING_HTTP_OTHER");
                } catch (RuntimeException | LinkageError unsupported) {
                    guard.observe("COVERAGE");
                }
            }
        });
    }

    private static void hookFirebaseToken(ClassLoader loader, GuardEntry guard) {
        Class<?> messaging = XposedHelpers.findClass("com.google.firebase.messaging.FirebaseMessaging", loader);
        XposedHelpers.findAndHookMethod(messaging, "B", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam call) {
                call.setObjectExtra("claudeprivacy.previous_token_lookup", tokenLookup.get());
                tokenLookup.set(Boolean.TRUE);
                guard.observe("FCM_TOKEN");
            }

            @Override protected void afterHookedMethod(MethodHookParam call) {
                if (call.getObjectExtra("claudeprivacy.previous_token_lookup") == null) tokenLookup.remove();
                if (call.hasThrowable()) guard.observe("FCM_TOKEN_FAILED");
            }
        });
        XposedHelpers.findAndHookMethod(messaging, "K",
                XposedHelpers.findClass("c34.j", loader), new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        if (tokenLookup.get() == null || call.hasThrowable()) return;
                        if (Boolean.TRUE.equals(call.getResult())) guard.observe("FCM_TOKEN_REFRESH_PATH");
                        if (Boolean.FALSE.equals(call.getResult())) guard.observe("FCM_TOKEN_CACHE_PATH");
                    }
                });
    }

    private static void hookPushBinding(ClassLoader loader, GuardEntry guard) {
        Class<?> payload = XposedHelpers.findClass("d17.w", loader);
        XposedHelpers.findAndHookMethod("d17.j", loader, "B", String.class, payload, boolean.class,
                XposedHelpers.findClass("p39.f", loader), new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam call) {
                        guard.observe("PUSH_BINDING_BUILD");
                    }
                });
        XposedHelpers.findAndHookMethod("d17.v", loader, "serialize",
                XposedHelpers.findClass("p93.f", loader), Object.class, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        if (!call.hasThrowable() && payload.isInstance(call.args[1])) {
                            guard.observe("PUSH_BINDING_SERIALIZED");
                        }
                    }
                });
    }

    private static void hookPushDelivery(ClassLoader loader, GuardEntry guard) {
        String service = "com.anthropic.claude.firebase.fcm.AnthropicFirebaseMessagingService";
        XposedHelpers.findAndHookMethod(service, loader, "F", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam call) {
                guard.observe("FCM_NEW_TOKEN_CALLBACK");
            }
        });
        XposedHelpers.findAndHookMethod(service, loader, "D", XposedHelpers.findClass("o76.q", loader),
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam call) {
                        guard.observe("FCM_MESSAGE_RECEIVED");
                    }
                });
    }

    private static void hookChain(ClassLoader loader, GuardEntry guard) {
        Class<?> request = XposedHelpers.findClass("q01.bn", loader);
        XposedHelpers.findAndHookMethod("q08.h", loader, "C", request, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam call) {
                try {
                    Object input = call.args[0];
                    String kind = kindOf(input);
                    String rule = requestRule(kind);
                    boolean blocked = rule != null && guard.enabled(rule);
                    if (blocked) call.setThrowable(new IOException("Local Claude privacy rule"));
                    if (kind != null) guard.observe(kind);
                    if (blocked) guard.block(kind);

                    // Optional evidence must never determine whether an already matched route is refused.
                    Object bytes = requestBytes(input);
                    if (isDatadogRoute(kind)) {
                        observeDatadog(guard, bytes, kind, blocked);
                        return;
                    }
                    List<String> fields = bodies.fields(bytes);
                    if (fields != null) {
                        guard.observe("SIFT_BODY_LINKED");
                        if ("SIFT_REQUEST".equals(kind)) {
                            guard.observe("SIFT_DIRECT_POST");
                            call.setObjectExtra("claudeprivacy.sift_fields", fields);
                        }
                    }
                    if (blocked && "FIRST_PARTY_REQUEST".equals(kind)) {
                        List<String> categories = firstPartyBodies.fields(bytes);
                        if (categories != null) {
                            for (String category : categories) guard.block(category);
                        }
                    }
                } catch (RuntimeException | LinkageError unsupported) {
                    guard.observe("COVERAGE");
                }
            }

            @Override protected void afterHookedMethod(MethodHookParam call) {
                Object metadata = call.getObjectExtra("claudeprivacy.sift_fields");
                if (!(metadata instanceof List) || call.hasThrowable()
                        || call.getResult() == null) return;
                try {
                    Object response = call.getResult();
                    Object exchange = XposedHelpers.getObjectField(call.thisObject, "F");
                    if (exchange == null || exchange != XposedHelpers.getObjectField(response, "F8")
                            || call.args[0] != XposedHelpers.getObjectField(response, "X")) return;
                    int status = XposedHelpers.getIntField(response, "DX");
                    if (status < 100 || status > 599) return;
                    guard.observe(status >= 200 && status < 300 ? "SIFT_HTTP_2XX" : "SIFT_HTTP_OTHER");
                    if (status >= 200 && status < 300) {
                        for (Object field : (List<?>) metadata) {
                            guard.observe("SIFT_HTTP_" + ((String) field).substring(5));
                        }
                    }
                } catch (RuntimeException | LinkageError unsupported) {
                    guard.observe("COVERAGE");
                }
            }
        });
    }

    private static String kindOf(Object request) {
        Object url = XposedHelpers.getObjectField(request, "B");
        return requestKind((String) XposedHelpers.getObjectField(url, "B"),
                (String) XposedHelpers.getObjectField(request, "C"),
                (String) XposedHelpers.getObjectField(url, "F"),
                (String) XposedHelpers.callMethod(url, "C"));
    }

    static String requestRule(String kind) {
        if ("FIRST_PARTY_REQUEST".equals(kind)) return GuardSettings.FIRST_PARTY;
        if ("SEGMENT_REQUEST".equals(kind)) return GuardSettings.SEGMENT;
        if ("PUSH_BINDING_REQUEST".equals(kind)) return GuardSettings.PUSH_BINDING;
        if (isDatadogRoute(kind)) return GuardSettings.DATADOG;
        return null;
    }

    private static boolean isDatadogRoute(String kind) {
        return "DD_RUM_REQUEST".equals(kind) || "DD_SPANS_REQUEST".equals(kind);
    }

    private static void observeDatadog(GuardEntry guard, Object bytes, String route, boolean blocked) {
        DatadogBatch batch = datadogUpload.get();
        Set<String> categories;
        if (batch != null && route.equals(batch.route)) {
            categories = batch.categories;
            if (blocked) guard.block("DD_SDK_BATCH");
        } else {
            Object raw = bytes == null ? null : XposedHelpers.getObjectField(bytes, "X");
            if (!(raw instanceof byte[])) {
                guard.observe("DD_SCAN_INCOMPLETE");
                return;
            }
            categories = DatadogEvidence.categories((byte[]) raw, "DD_RUM_REQUEST".equals(route));
        }
        for (String category : categories) {
            guard.observe(category);
            if (blocked && !"DD_SCAN_INCOMPLETE".equals(category)) guard.block(category);
        }
    }

    private static Object requestBytes(Object request) {
        if (!"POST".equals(XposedHelpers.getObjectField(request, "C"))) return null;
        Object body = XposedHelpers.getObjectField(request, "F");
        if (body == null) return null;
        if ("i15.m".equals(body.getClass().getName())) body = XposedHelpers.getObjectField(body, "C");
        if (body == null || !"q01.bp".equals(body.getClass().getName())) return null;
        return XposedHelpers.getObjectField(body, "D");
    }

    private static void hookBodyEncoding(ClassLoader loader, GuardEntry guard) {
        XposedHelpers.findAndHookMethod("j60.w", loader, "invokeSuspend", Object.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam call) {
                call.setObjectExtra("claudeprivacy.previous_encoder", encoding.get());
                encoding.set(new HashSet<>());
            }

            @Override protected void afterHookedMethod(MethodHookParam call) {
                Object previous = call.getObjectExtra("claudeprivacy.previous_encoder");
                if (previous == null) encoding.remove();
                else restoreEncoder(previous);
            }
        });
        XposedHelpers.findAndHookMethod("i14.m", loader, "D", String.class, String.class,
                XposedHelpers.findClass("q22.p", loader), new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        Set<String> fields = encoding.get();
                        if (call.hasThrowable() || fields == null || !fields.contains("SIFT_BATCH")
                                || !"application/json".equals(call.args[0]) || !"gzip".equals(call.args[1])) return;
                        try {
                            if (!SIFT_ROUTE.equals(
                                    XposedHelpers.getObjectField(call.thisObject, "C"))) return;
                            Object body = XposedHelpers.getObjectField(call.thisObject, "N");
                            if (body == null || !"i14.bm".equals(body.getClass().getName())
                                    || call.args[2] != XposedHelpers.getObjectField(body, "C")) return;
                            Set<String> snapshot = new HashSet<>(fields);
                            snapshot.remove("SIFT_BATCH");
                            bodies.record(call.args[2], snapshot);
                            guard.observe("SIFT_BODY_ENCODED");
                        } catch (RuntimeException | LinkageError unsupported) {
                            guard.observe("COVERAGE");
                        }
                    }
                });
    }

    private static void hookSiftUpload(ClassLoader loader, GuardEntry guard) {
        Class<?> request = XposedHelpers.findClass("i14.n", loader);
        Class<?> continuation = XposedHelpers.findClass("d54.pd", loader);
        Object suspended = XposedHelpers.getStaticObjectField(
                XposedHelpers.findClass("p40.b", loader), "X");
        XposedHelpers.findAndHookMethod("e22.c", loader, "BK", request, continuation,
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam call) {
                        Object input = call.args[0];
                        if (input == null) return; // Coroutine resumed with the original continuation.
                        try {
                            if (!SIFT_ROUTE.equals(XposedHelpers.getObjectField(input, "C"))) return;
                            Object body = XposedHelpers.getObjectField(input, "K");
                            if (body == null || !"i14.bm".equals(body.getClass().getName())) return;
                            List<String> fields = bodies.fields(XposedHelpers.getObjectField(body, "C"));
                            if (fields == null) return;
                            pendingUploads.record(call.args[1], fields);
                            guard.observe("SIFT_SDK_SUBMIT");
                        } catch (RuntimeException | LinkageError unsupported) {
                            guard.observe("COVERAGE");
                        }
                    }

                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        Object result = call.getResult();
                        if (!call.hasThrowable() && result == suspended) return;
                        List<String> fields = pendingUploads.take(call.args[1]);
                        if (fields == null) return;
                        if (!(result instanceof Integer) || call.hasThrowable()) {
                            guard.observe("SIFT_SDK_NO_STATUS");
                            return;
                        }
                        int status = (Integer) result;
                        if (status < 100 || status > 599) {
                            guard.observe("SIFT_SDK_NO_STATUS");
                            return;
                        }
                        boolean success = status >= 200 && status < 300;
                        guard.observe(success ? "SIFT_SDK_HTTP_2XX" : "SIFT_SDK_HTTP_OTHER");
                        if (success) {
                            for (String field : fields) guard.observe("SIFT_SDK_HTTP_" + field.substring(5));
                        }
                    }
                });
    }

    @SuppressWarnings("unchecked")
    private static void restoreEncoder(Object previous) {
        encoding.set((Set<String>) previous);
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
                            Set<String> body = encoding.get();
                            if (body != null) {
                                body.add("SIFT_BATCH");
                                body.addAll(fields);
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

    private static void hookSiftAppEncoding(ClassLoader loader) {
        Class<?> serializer = XposedHelpers.findClass("j60.f", loader);
        Object descriptor = XposedHelpers.callMethod(
                XposedHelpers.getStaticObjectField(serializer, "B"), "getDescriptor");
        Class<?> type = XposedHelpers.findClass("p92.g", loader);
        Class<?> encoder = XposedHelpers.findClass("p90.k", loader);
        Class<?> tree = XposedHelpers.findClass("p96.b5", loader);
        Class<?> streaming = XposedHelpers.findClass("p96.bk", loader);
        XC_MethodHook writes = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam call) {
                int[] frame = siftDeviceWrites.get();
                if (frame == null || call.hasThrowable() || call.args[0] != descriptor
                        || (!tree.isInstance(call.thisObject) && !streaming.isInstance(call.thisObject))) return;
                int index = (Integer) call.args[1];
                if (index == 13 || index == 14) frame[0] |= 1 << index;
            }
        };
        XposedHelpers.findAndHookMethod(tree, "L", type, int.class, encoder, Object.class, writes);
        XposedHelpers.findAndHookMethod("m76.gg", loader, "L", type, int.class, encoder, Object.class, writes);
    }

    static String siftAppsEncodingKind(int writes, boolean hasApps) {
        if (hasApps || (writes & SIFT_REQUIRED_LIST) == 0) return null;
        return (writes & SIFT_INSTALLED_APPS) == 0 ? "SIFT_APPS_OMITTED" : "SIFT_APPS_EMPTY_ARRAY";
    }

    private static void hookSerializer(ClassLoader loader, GuardEntry guard, String serializer,
                                       String model) {
        Class<?> shape = XposedHelpers.findClass(model, loader);
        boolean device = "j60.g".equals(model);
        XposedHelpers.findAndHookMethod(serializer, loader, "serialize",
                XposedHelpers.findClass("p93.f", loader), Object.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam call) {
                        if (!device) return;
                        call.setObjectExtra("claudeprivacy.previous_device_writes", siftDeviceWrites.get());
                        siftDeviceWrites.set(new int[1]);
                    }

                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        int[] writes = device ? siftDeviceWrites.get() : null;
                        if (device) {
                            int[] previous = (int[]) call.getObjectExtra("claudeprivacy.previous_device_writes");
                            if (previous == null) siftDeviceWrites.remove();
                            else siftDeviceWrites.set(previous);
                        }
                        if (call.hasThrowable() || !shape.isInstance(call.args[1])) return;
                        Object payload = call.args[1];
                        try {
                            if (device) {
                                Set<String> batch = siftBatch.get();
                                if (batch != null) batch.add(CHECKED_APPS);
                                if (present(payload, "L")) siftField(guard, "SIFT_ID");
                                if (present(payload, "F") || present(payload, "G")) siftField(guard, "SIFT_RADIO");
                                if (present(payload, "J") || present(payload, "M")) siftField(guard, "SIFT_BUILD");
                                boolean hasApps = present(payload, "S");
                                if (hasApps) siftField(guard, "SIFT_APPS");
                                String appsEncoding = siftAppsEncodingKind(writes == null ? 0 : writes[0], hasApps);
                                if (appsEncoding != null) siftField(guard, appsEncoding);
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
