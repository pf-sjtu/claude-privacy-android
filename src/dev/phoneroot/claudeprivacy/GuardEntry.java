package dev.phoneroot.claudeprivacy;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.provider.MediaStore;
import android.widget.Toast;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.SSLException;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import dev.phoneroot.claudeprivacy.HookCoverage.Point;

public final class GuardEntry implements IXposedHookLoadPackage {
    static final String PICKER = "dev.phoneroot.claudeprivacy.PrivatePickerActivity";
    static final String PICK = "dev.phoneroot.claudeprivacy.PICK_CLEAN";
    private static final String DATADOG = "browser-intake-us5-datadoghq.com";
    private static final String LOG_PREFIX = "ClaudePrivacy: ";
    private final AtomicBoolean connected = new AtomicBoolean();
    private final AtomicBoolean reportedDiagnostic = new AtomicBoolean();
    private final ExecutorService events = Executors.newSingleThreadExecutor();
    private final java.util.Set<String> seen = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private final HookCoverage coverage = new HookCoverage();
    private volatile Context application;

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam target) {
        if (!GuardSettings.APP.equals(target.packageName)
                || !GuardSettings.APP.equals(target.processName)
                || !connected.compareAndSet(false, true)) {
            return;
        }
        safeHook(Point.LIFECYCLE, () -> XposedHelpers.findAndHookMethod(Application.class, "attach",
                Context.class, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        application = (Context) call.thisObject;
                        report("MODULE", "ENABLED");
                        long version = PrivacyLog.installedVersion(application);
                        if (version == VerifiedNetwork.VERSION) {
                            VerifiedNetwork.install(target.classLoader, GuardEntry.this);
                        } else observe("COVERAGE");
                        ((Application) application).registerActivityLifecycleCallbacks(new ForegroundEvents());
                        publishCoverage(version);
                    }
                }));
        safeHook(Point.PICKER, this::hookPicker);
        safeHook(Point.INSTRUMENTATION_ACTIVITY, () -> hookInstrumentationPicker(Activity.class));
        safeHook(Point.INSTRUMENTATION_FRAGMENT, () -> hookInstrumentationPicker(String.class));
        safeHook(Point.SHARE, this::hookIncomingMedia);
        safeHook(Point.DNS, this::hookDns);
        hookRead(Point.ANDROID_ID, android.provider.Settings.Secure.class, "getString", "ANDROID_ID",
                android.content.ContentResolver.class, String.class);
        hookRead(Point.INTERFACE, java.net.NetworkInterface.class, "getInetAddresses", "NETWORK_INTERFACE");
        hookRead(Point.SIM_COUNTRY, android.telephony.TelephonyManager.class, "getSimCountryIso", "SIM");
        hookRead(Point.NETWORK_OPERATOR, android.telephony.TelephonyManager.class, "getNetworkOperator", "SIM");
        Class<?> pm = XposedHelpers.findClassIfExists("android.app.ApplicationPackageManager", null);
        hookRead(Point.APPLICATIONS, pm, "getInstalledApplications", "APP_LIST", int.class);
        hookRead(Point.PACKAGES, pm, "getInstalledPackages", "APP_LIST", int.class);
        safeHook(Point.URL, () -> XposedHelpers.findAndHookConstructor(java.net.URL.class, String.class,
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        java.net.URL url = (java.net.URL) p.thisObject;
                        if (!p.hasThrowable() && isFirstPartyEvent(url.getHost(), url.getPath())) {
                            observe("FIRST_PARTY_EVENT");
                        } else if (!p.hasThrowable()) {
                            String kind = VerifiedNetwork.firebaseUrlKind(url.getProtocol(), url.getHost(), url.getPath());
                            if (kind != null) observe(kind);
                        }
                    }
                }));
        hookTls(Point.TLS_SOCKET, "com.android.org.conscrypt.ConscryptFileDescriptorSocket");
        hookTls(Point.TLS_ENGINE, "com.android.org.conscrypt.ConscryptEngineSocket");
        XposedBridge.log(LOG_PREFIX + "Claude main-process hooks initialized");
    }

    private void hookPicker() {
        XposedHelpers.findAndHookMethod(Activity.class, "startActivityForResult",
                Intent.class, int.class, Bundle.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam call) {
                        redirectPicker(call, 0, 1);
                    }
                });
    }

    private void hookInstrumentationPicker(Class<?> target) {
        XposedHelpers.findAndHookMethod(Instrumentation.class, "execStartActivity",
                Context.class, IBinder.class, IBinder.class, target, Intent.class,
                int.class, Bundle.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam call) {
                        redirectPicker(call, 4, 5);
                    }
                });
    }

    private void redirectPicker(XC_MethodHook.MethodHookParam call, int intentIndex, int requestIndex) {
        if ((Integer) call.args[requestIndex] < 0) {
            return;
        }
        Intent source = (Intent) call.args[intentIndex];
        try {
            Intent replacement = pickerFor(source);
            if (replacement != null) {
                call.args[intentIndex] = replacement;
                report("MEDIA_ACCESS", "ENABLED");
                XposedBridge.log(LOG_PREFIX + "file chooser routed through protected picker");
            }
        } catch (RuntimeException malformed) {
            // An unreadable chooser cannot be assumed safe to forward.
            if (source != null && Intent.ACTION_CHOOSER.equals(source.getAction())) {
                call.setThrowable(new SecurityException("Could not inspect file chooser"));
                report("MEDIA_ACCESS", "FAILED");
            }
        }
    }

    static Intent pickerFor(Intent source) {
        if (source == null) return null;
        Intent input = source;
        if (Intent.ACTION_CHOOSER.equals(source.getAction())) {
            input = source.getParcelableExtra(Intent.EXTRA_INTENT);
        }
        if (input == null) return null;
        String action = input.getAction();
        String type = input.getType();
        boolean capture = MediaStore.ACTION_IMAGE_CAPTURE.equals(action)
                || MediaStore.ACTION_VIDEO_CAPTURE.equals(action)
                || "android.media.action.IMAGE_CAPTURE_SECURE".equals(action);
        boolean knownPicker = Intent.ACTION_GET_CONTENT.equals(action)
                || Intent.ACTION_OPEN_DOCUMENT.equals(action)
                || "android.provider.action.PICK_IMAGES".equals(action)
                || "androidx.activity.result.contract.action.PICK_IMAGES".equals(action)
                || (Intent.ACTION_PICK.equals(action) && (isMedia(type)
                        || (input.getData() != null && "media".equals(input.getData().getAuthority()))));
        if (!capture && !knownPicker) return null;
        Intent replacement = new Intent(PICK).setClassName(GuardSettings.OWN, PICKER);
        replacement.setType(type == null ? "*/*" : type);
        replacement.putExtra(GuardSettings.REJECT_CAPTURE, capture);
        replacement.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,
                input.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false));
        String[] mime = input.getStringArrayExtra(Intent.EXTRA_MIME_TYPES);
        if (mime != null && mime.length <= 30) {
            replacement.putExtra(Intent.EXTRA_MIME_TYPES, mime);
        }
        return replacement;
    }

    private void hookIncomingMedia() {
        XposedHelpers.findAndHookMethod(Instrumentation.class, "callActivityOnCreate",
                Activity.class, Bundle.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam call) {
                        Activity activity = (Activity) call.args[0];
                        if (unsafeShare(activity.getIntent())) {
                            activity.setIntent(new Intent(Intent.ACTION_MAIN));
                            rejectedShare(activity);
                        }
                    }
                });
        XposedHelpers.findAndHookMethod(Instrumentation.class, "callActivityOnNewIntent",
                Activity.class, Intent.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam call) {
                        if (unsafeShare((Intent) call.args[1])) {
                            call.args[1] = new Intent(Intent.ACTION_MAIN);
                            rejectedShare((Activity) call.args[0]);
                        }
                    }
                });
    }

    private void rejectedShare(Activity activity) {
        report("MEDIA_ACCESS", "BLOCKED");
        Toast.makeText(activity, "请从 Claude 的「文件」添加，或先分享给「Claude 隐私」", Toast.LENGTH_LONG).show();
    }

    private static boolean unsafeShare(Intent intent) {
        if (intent == null || (!Intent.ACTION_SEND.equals(intent.getAction())
                && !Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction()))) return false;
        try {
            Uri data = intent.getData();
            if (data != null && !AttachmentProvider.isCleanUri(data)) return true;
            ClipData clip = intent.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    ClipData.Item item = clip.getItemAt(i);
                    if (item.getIntent() != null || (item.getUri() != null
                            && !AttachmentProvider.isCleanUri(item.getUri()))) return true;
                }
            }
            if (intent.hasExtra(Intent.EXTRA_STREAM)) {
                if (Intent.ACTION_SEND.equals(intent.getAction())) {
                    return !AttachmentProvider.isCleanUri(intent.getParcelableExtra(Intent.EXTRA_STREAM));
                }
                java.util.ArrayList<Uri> streams = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (streams == null || streams.isEmpty()) return true;
                for (Uri stream : streams) {
                    if (!AttachmentProvider.isCleanUri(stream)) return true;
                }
            }
            return false;
        } catch (RuntimeException malformed) {
            return true;
        }
    }

    private static boolean isMedia(String type) {
        return type != null && (type.startsWith("image/") || type.startsWith("video/"));
    }

    private void hookDns() {
        XposedHelpers.findAndHookMethod(InetAddress.class, "getAllByName", String.class,
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam call) {
                        String rule = blockedHost((String) call.args[0]);
                        if (rule != null) {
                            call.setThrowable(new UnknownHostException("Local Claude privacy rule"));
                            rejectConnection(rule, "DNS");
                        }
                    }
                });
    }

    private void hookTls(Point point, String className) {
        safeHook(point, () -> {
            Class<?> socket = XposedHelpers.findClass(className, null);
            XposedHelpers.findAndHookMethod(socket, "startHandshake", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    Object host;
                    try {
                        host = XposedHelpers.callMethod(call.thisObject, "getHostname");
                    } catch (RuntimeException | LinkageError unavailable) {
                        return;
                    }
                    String rule = host instanceof String ? blockedHost((String) host) : null;
                    if (rule != null) {
                        call.setThrowable(new SSLException("Local Claude privacy rule"));
                        rejectConnection(rule, "TLS");
                    } else if (host instanceof String) {
                        String kind = connectionKind((String) host);
                        if (kind != null) observe(kind);
                    }
                }
            });
        });
    }

    private final class ForegroundEvents implements Application.ActivityLifecycleCallbacks {
        private int started;
        @Override public void onActivityStarted(Activity activity) {
            if (started++ == 0) report("MODULE", "FOREGROUND");
        }
        @Override public void onActivityStopped(Activity activity) {
            if (started > 0 && --started == 0) report("MODULE", "BACKGROUND");
        }
        @Override public void onActivityCreated(Activity activity, Bundle state) {}
        @Override public void onActivityResumed(Activity activity) {}
        @Override public void onActivityPaused(Activity activity) {}
        @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
        @Override public void onActivityDestroyed(Activity activity) {}
    }

    private void hookRead(Point point, Class<?> owner, String method, String kind, Class<?>... arguments) {
        Object[] signature = new Object[arguments.length + 1];
        System.arraycopy(arguments, 0, signature, 0, arguments.length);
        signature[arguments.length] = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!p.hasThrowable() && (!"ANDROID_ID".equals(kind) || "android_id".equals(p.args[1]))) {
                    observe(kind);
                }
            }
        };
        safeHook(point, () -> XposedHelpers.findAndHookMethod(owner, method, signature));
    }

    void observe(String kind) {
        if (application != null && seen.add(kind)) report(kind, "OBSERVED");
    }

    static boolean isFirstPartyEvent(String host, String path) {
        return "claude.ai".equalsIgnoreCase(host) && "/api/event_logging/v2/batch".equals(path);
    }

    static String connectionKind(String host) {
        switch (host.toLowerCase(java.util.Locale.ROOT)) {
            case "api3.siftscience.com": return "SIFT";
            case "a-api.anthropic.com":
            case "a.claude.ai": return "SEGMENT";
            case DATADOG: return "DIAGNOSTIC";
            case "o1158394.ingest.us.sentry.io": return "SENTRY";
            case "firebaseinstallations.googleapis.com": return "FIREBASE_INSTALL";
            case "fcmregistrations.googleapis.com": return "FIREBASE_PUSH";
            case "claude.ai": return "FIRST_PARTY";
            default: return null;
        }
    }

    private String blockedHost(String host) {
        if (host == null) return null;
        String key = VerifiedNetwork.hostRule(host);
        return key != null && enabled(key) ? key : null;
    }

    boolean enabled(String key) {
        Bundle config = configuration();
        return config == null ? GuardSettings.defaultEnabled(key)
                : config.getBoolean(key, GuardSettings.defaultEnabled(key));
    }

    String configuredTimeZone() {
        return configuredTimeZone(configuration());
    }

    String configuredCalendarZone() {
        Bundle config = configuration();
        return config != null && config.getBoolean(GuardSettings.CALENDAR_TIME_ZONE, false)
                ? configuredTimeZone(config) : UserTimeZone.FOLLOW_PHONE;
    }

    String configuredWebZone() {
        Bundle config = configuration();
        return config != null && config.getBoolean(GuardSettings.WEB_TIME_ZONE, false)
                ? configuredTimeZone(config) : UserTimeZone.FOLLOW_PHONE;
    }

    private String configuredTimeZone(Bundle config) {
        String id = UserTimeZone.normalize(config == null ? "" : config.getString(GuardSettings.USER_TIME_ZONE, ""));
        return id == null ? UserTimeZone.FOLLOW_PHONE : id;
    }

    private Bundle configuration() {
        Context context = application;
        if (context != null) {
            try {
                return context.getContentResolver().call(GuardProvider.URI, "configuration", null, null);
            } catch (RuntimeException unavailable) {
                // Fall back to the documented defaults during companion updates.
            }
        }
        return null;
    }

    private void rejectConnection(String rule, String method) {
        if (GuardSettings.DATADOG.equals(rule)) {
            diagnosticDenied(method);
        } else {
            String kind = rule.toUpperCase(java.util.Locale.ROOT);
            block(kind);
        }
    }

    void block(String kind) {
        if (seen.add(kind + "_BLOCKED")) report(kind, "BLOCKED");
    }

    private void diagnosticDenied(String method) {
        if (reportedDiagnostic.compareAndSet(false, true)) {
            XposedBridge.log(LOG_PREFIX + "Datadog " + method + " denied");
            report("DIAGNOSTIC", "BLOCKED");
        }
    }

    private void report(String kind, String outcome) {
        Context context = application;
        if (context == null) return;
        events.execute(() -> {
            Bundle event = new Bundle();
            event.putString("kind", kind);
            event.putString("outcome", outcome);
            try {
                context.getContentResolver().call(GuardProvider.URI, "event", null, event);
            } catch (RuntimeException unavailable) {
                // The provider may be unavailable while the companion is being updated.
            }
        });
    }

    private void publishCoverage(long version) {
        HookCoverage.Snapshot snapshot = coverage.snapshot(version);
        if (snapshot.hasFailures()) observe("COVERAGE");
        Context context = application;
        Bundle payload = coverage.report(version);
        events.execute(() -> {
            try {
                context.getContentResolver().call(GuardProvider.URI, "coverage", null, payload);
            } catch (RuntimeException unavailable) {
                // Companion may be updating when Claude starts.
            }
        });
    }

    void safeHook(Point point, Runnable hook) {
        try {
            hook.run();
            coverage.record(point, true);
        } catch (RuntimeException | LinkageError unavailable) {
            coverage.record(point, false);
            XposedBridge.log(LOG_PREFIX + point.name() + " hook unavailable");
        }
    }
}
