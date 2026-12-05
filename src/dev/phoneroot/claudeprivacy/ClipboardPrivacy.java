package dev.phoneroot.claudeprivacy;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import dev.phoneroot.claudeprivacy.HookCoverage.Point;

final class ClipboardPrivacy {
    private ClipboardPrivacy() {}

    static void install(ClassLoader loader, GuardEntry guard) {
        guard.safeHook(Point.CLIPBOARD_SUGGESTION, () -> hookSuggestion(loader, guard));
        guard.safeHook(Point.CLIPBOARD_REPORTS, () -> hookReports(loader, guard));
    }

    private static void hookSuggestion(ClassLoader loader, GuardEntry guard) {
        try {
            Class<?> listener = loader.loadClass("i95.q");
            Field state = listener.getField("C");
            Method set = state.getType().getMethod("setValue", Object.class);
            XposedBridge.hookMethod(listener.getDeclaredMethod("onPrimaryClipChanged"), new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    if (!guard.enabled(GuardSettings.CLIPBOARD_SUGGESTION)) {
                        guard.observe("CLIPBOARD_SUGGESTION");
                        return;
                    }
                    call.setResult(null);
                    try {
                        set.invoke(state.get(call.thisObject), Boolean.FALSE);
                    } catch (ReflectiveOperationException | RuntimeException unavailable) {
                        guard.observe("COVERAGE");
                    }
                    guard.block("CLIPBOARD_SUGGESTION");
                }
            });
        } catch (ReflectiveOperationException unavailable) {
            throw new IllegalStateException("Clipboard suggestion callback unavailable", unavailable);
        }
    }

    private static void hookReports(ClassLoader loader, GuardEntry guard) {
        try {
            Class<?> reports = loader.loadClass("k66.cv");
            Class<?> attributes = Array.newInstance(loader.loadClass("p32.j"), 0).getClass();
            XposedBridge.hookMethod(reports.getDeclaredMethod("F", String.class, attributes), new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    if (!isClipboardReport(call.args[0])) return;
                    if (guard.enabled(GuardSettings.CLIPBOARD_REPORTS)) {
                        call.setResult(null);
                        guard.block("CLIPBOARD_REPORTS");
                    } else {
                        guard.observe("CLIPBOARD_REPORTS");
                    }
                }
            });
        } catch (ReflectiveOperationException unavailable) {
            throw new IllegalStateException("Clipboard report callback unavailable", unavailable);
        }
    }

    static boolean isClipboardReport(Object name) {
        return "webview.paste_typed_as_text".equals(name) || "webview.right_click_toolbar_copy".equals(name);
    }
}
