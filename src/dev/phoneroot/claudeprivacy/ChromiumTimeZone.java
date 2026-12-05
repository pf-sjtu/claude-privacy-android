package dev.phoneroot.claudeprivacy;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.os.Looper;
import android.webkit.WebView;

import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Uses the verified WebView provider's normal renderer timezone update. */
final class ChromiumTimeZone {
    private static final String PROVIDER = "com.google.android.webview";
    private static final int PROVIDER_BUILD = 812709203;
    private static final String RECEIVER = "WV.pr2";
    private static final String EXTRA = "time-zone";

    private ChromiumTimeZone() {}

    static void install(GuardEntry guard) {
        Class<?> contextClass = XposedHelpers.findClass("android.app.ContextImpl", null);
        AtomicReference<BroadcastReceiver> active = new AtomicReference<>();
        AtomicBoolean receiverHooked = new AtomicBoolean();
        Set<XC_MethodHook.Unhook> removals = XposedBridge.hookAllMethods(contextClass, "unregisterReceiver",
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam call) {
                        if (call.args.length == 1 && call.args[0] instanceof BroadcastReceiver) {
                            active.compareAndSet((BroadcastReceiver) call.args[0], null);
                        }
                    }
                });
        Set<XC_MethodHook.Unhook> registrations = XposedBridge.hookAllMethods(contextClass, "registerReceiverInternal",
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        if (call.hasThrowable() || !(call.thisObject instanceof Context)) return;
                        BroadcastReceiver receiver = null;
                        IntentFilter filter = null;
                        for (Object argument : call.args) {
                            if (argument instanceof BroadcastReceiver) receiver = (BroadcastReceiver) argument;
                            if (argument instanceof IntentFilter) filter = (IntentFilter) argument;
                        }
                        if (receiver == null || filter == null || !matchesReceiver(receiver.getClass().getName(),
                                filter.countActions(), filter.hasAction(Intent.ACTION_TIMEZONE_CHANGED))) return;
                        Context context = (Context) call.thisObject;
                        if (!GuardSettings.APP.equals(context.getPackageName())) return;
                        String zone = guard.configuredWebZone();
                        if (zone.isEmpty()) return;
                        if (!currentProviderSupported()) {
                            guard.observe("WEB_TIME_ZONE_UNAVAILABLE");
                            return;
                        }
                        if (Looper.myLooper() != Looper.getMainLooper()) {
                            guard.observe("WEB_TIME_ZONE_UNAVAILABLE");
                            return;
                        }
                        BroadcastReceiver selected = receiver;
                        if (receiverHooked.compareAndSet(false, true)) {
                            try {
                                XposedHelpers.findAndHookMethod(selected.getClass(), "onReceive",
                                        Context.class, Intent.class, new XC_MethodHook() {
                                            @Override protected void beforeHookedMethod(MethodHookParam receive) {
                                                if (receive.thisObject == active.get()
                                                        && receive.args[1] instanceof Intent) {
                                                    Intent intent = (Intent) receive.args[1];
                                                    if (Intent.ACTION_TIMEZONE_CHANGED.equals(intent.getAction())) {
                                                        receive.args[1] = new Intent(intent).putExtra(EXTRA, zone);
                                                    }
                                                }
                                            }
                                        });
                            } catch (RuntimeException | LinkageError unavailable) {
                                receiverHooked.set(false);
                                guard.observe("WEB_TIME_ZONE_UNAVAILABLE");
                                return;
                            }
                        }
                        active.set(selected);
                        try {
                            // The verified factory sets the native pointer before registering the receiver.
                            // Update it on the registration thread before Chromium starts the document.
                            selected.onReceive(context, new Intent(Intent.ACTION_TIMEZONE_CHANGED)
                                    .putExtra(EXTRA, zone));
                            guard.observe("WEB_TIME_ZONE_APPLIED");
                        } catch (RuntimeException | LinkageError unavailable) {
                            guard.observe("WEB_TIME_ZONE_UNAVAILABLE");
                        }
                    }
                });
        if (registrations.isEmpty() || removals.isEmpty()) {
            for (XC_MethodHook.Unhook hook : registrations) hook.unhook();
            for (XC_MethodHook.Unhook hook : removals) hook.unhook();
            throw new IllegalStateException("WebView receiver lifecycle unavailable");
        }
    }

    private static boolean currentProviderSupported() {
        try {
            PackageInfo provider = (PackageInfo) WebView.class.getMethod("getCurrentWebViewPackage").invoke(null);
            return provider != null && supportedProvider(provider.packageName, provider.versionCode);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    static boolean supportedProvider(String packageName, int version) {
        return PROVIDER.equals(packageName) && version == PROVIDER_BUILD;
    }

    static boolean matchesReceiver(String className, int actionCount, boolean listensForTimeZone) {
        return RECEIVER.equals(className) && actionCount == 1 && listensForTimeZone;
    }
}
