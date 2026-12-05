package dev.phoneroot.claudeprivacy;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Substitutes presentation preferences only at the verified widget script boundary. */
final class WidgetEnvironment {
    private WidgetEnvironment() {}

    static void install(ClassLoader loader, GuardEntry guard) {
        try {
            Class<?> preferences = loader.loadClass("h86.d");
            Class<?> context = loader.loadClass("h82.c4");
            Class<?> serializer = loader.loadClass("h86.b6");
            Object neutral = preferences.getConstructor(String.class, boolean.class, String.class,
                    boolean.class, float.class).newInstance("en-US", true, "us", false, 1f);
            XposedBridge.hookMethod(serializer.getDeclaredMethod("C", context, preferences), new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    if (!preferences.isInstance(call.args[1]) || !guard.enabled(GuardSettings.WIDGET_ENVIRONMENT)) {
                        return;
                    }
                    call.args[1] = neutral;
                    call.setObjectExtra("claudeprivacy.widget_environment", Boolean.TRUE);
                }

                @Override protected void afterHookedMethod(MethodHookParam call) {
                    if (!Boolean.TRUE.equals(call.getObjectExtra("claudeprivacy.widget_environment"))) return;
                    guard.observe(!call.hasThrowable() && call.getResult() instanceof String
                            ? "WIDGET_ENVIRONMENT_APPLIED" : "WIDGET_ENVIRONMENT_UNAVAILABLE");
                }
            });
        } catch (ReflectiveOperationException unavailable) {
            throw new IllegalStateException("Widget parameter gate unavailable", unavailable);
        }
    }
}
