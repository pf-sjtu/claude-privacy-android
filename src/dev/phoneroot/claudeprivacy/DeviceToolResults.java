package dev.phoneroot.claudeprivacy;

import android.os.Bundle;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Keeps selected device details out of verified tool result encoders. */
final class DeviceToolResults {
    private static final String PRESENT = "claudeprivacy.device_tool.present";
    private static final String REDACTED = "claudeprivacy.device_tool.redacted";

    enum Group {
        STATUS_BATTERY(GuardSettings.DEVICE_STATUS_BATTERY, "电池和充电", PrivacyLog.Kind.DEVICE_STATUS_BATTERY),
        STATUS_DEVICE(GuardSettings.DEVICE_STATUS_DEVICE, "机型和系统信息", PrivacyLog.Kind.DEVICE_STATUS_DEVICE),
        STATUS_MEMORY(GuardSettings.DEVICE_STATUS_MEMORY, "内存状态", PrivacyLog.Kind.DEVICE_STATUS_MEMORY),
        STATUS_STORAGE(GuardSettings.DEVICE_STATUS_STORAGE, "存储空间", PrivacyLog.Kind.DEVICE_STATUS_STORAGE),
        STATUS_THERMAL(GuardSettings.DEVICE_STATUS_THERMAL, "设备温度与热状态", PrivacyLog.Kind.DEVICE_STATUS_THERMAL),
        SETTINGS_APPS(GuardSettings.DEVICE_SETTINGS_APPS, "应用匹配与运行状态", PrivacyLog.Kind.DEVICE_SETTINGS_APPS),
        SETTINGS_POWER(GuardSettings.DEVICE_SETTINGS_POWER, "应用省电与后台限制", PrivacyLog.Kind.DEVICE_SETTINGS_POWER),
        SETTINGS_DATA(GuardSettings.DEVICE_SETTINGS_DATA, "省流量设置", PrivacyLog.Kind.DEVICE_SETTINGS_DATA),
        SETTINGS_NOTIFICATIONS(GuardSettings.DEVICE_SETTINGS_NOTIFICATIONS, "应用通知与勿扰状态", PrivacyLog.Kind.DEVICE_SETTINGS_NOTIFICATIONS),
        SETTINGS_PERMISSIONS(GuardSettings.DEVICE_SETTINGS_PERMISSIONS, "应用权限详情", PrivacyLog.Kind.DEVICE_SETTINGS_PERMISSIONS);

        final String key;
        final String label;
        final PrivacyLog.Kind event;

        Group(String key, String label, PrivacyLog.Kind event) {
            this.key = key;
            this.label = label;
            this.event = event;
        }

        int bit() {
            return 1 << ordinal();
        }
    }

    private DeviceToolResults() {}

    static void installStatus(ClassLoader loader, GuardEntry guard) {
        install(loader, guard, "j94.fl", "j94.fk",
                new String[]{"B", "C", "D", "F", "G"},
                new Group[]{Group.STATUS_BATTERY, Group.STATUS_DEVICE, Group.STATUS_MEMORY,
                    Group.STATUS_STORAGE, Group.STATUS_THERMAL}, -1, null);
    }

    static void installAppSettings(ClassLoader loader, GuardEntry guard) {
        try {
            Object unknown = loader.loadClass("j94.d6").getField("Z").get(null);
            if (!(unknown instanceof Enum) || !"UNKNOWN".equals(((Enum<?>) unknown).name())) {
                throw new IllegalStateException("Unknown match state unavailable");
            }
            install(loader, guard, "j94.d1", "j94.d0",
                    new String[]{"B", "C", "D", "F", "G", "H", "J", "K", "L", "M"},
                    new Group[]{Group.SETTINGS_APPS, Group.SETTINGS_POWER, Group.SETTINGS_POWER,
                        Group.SETTINGS_DATA, Group.SETTINGS_NOTIFICATIONS, Group.SETTINGS_APPS,
                        Group.SETTINGS_APPS, Group.SETTINGS_NOTIFICATIONS, Group.SETTINGS_PERMISSIONS,
                        Group.SETTINGS_APPS}, 5, unknown);
        } catch (ReflectiveOperationException unsupported) {
            throw new IllegalStateException("App settings match state unavailable", unsupported);
        }
    }

    private static void install(ClassLoader loader, GuardEntry guard, String model, String codec,
                                String[] names, Group[] groups, int mandatory, Object unavailable) {
        try {
            Class<?> output = loader.loadClass(model);
            Class<?> serializer = loader.loadClass(codec);
            Class<?> encoder = loader.loadClass("p93.f");
            Field[] fields = new Field[groups.length];
            Class<?>[] types = new Class<?>[groups.length];
            for (int index = 0; index < groups.length; index++) {
                fields[index] = output.getField(names[index]);
                types[index] = fields[index].getType();
            }
            Constructor<?> copy = output.getConstructor(types);
            Method write = serializer.getDeclaredMethod("serialize", encoder, Object.class);
            XposedBridge.hookMethod(write, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    Object original = call.args[1];
                    if (!output.isInstance(original)) return;
                    Bundle settings = guard.configuration();
                    Object[] sections = new Object[groups.length];
                    int present = 0;
                    int redacted = 0;
                    try {
                        for (int index = 0; index < groups.length; index++) {
                            Group group = groups[index];
                            Object value = fields[index].get(original);
                            if (value == null) continue;
                            if (index != mandatory || value != unavailable) present |= group.bit();
                            if (settings == null || settings.getBoolean(group.key, true)) {
                                sections[index] = index == mandatory ? unavailable : null;
                                if (value != sections[index]) redacted |= group.bit();
                            } else {
                                sections[index] = value;
                            }
                        }
                        if (redacted != 0) call.args[1] = copy.newInstance(sections);
                        call.setObjectExtra(PRESENT, present);
                        call.setObjectExtra(REDACTED, redacted);
                    } catch (ReflectiveOperationException | RuntimeException unsupported) {
                        guard.observe("COVERAGE");
                    }
                }

                @Override protected void afterHookedMethod(MethodHookParam call) {
                    Object present = call.getObjectExtra(PRESENT);
                    Object redacted = call.getObjectExtra(REDACTED);
                    if (call.hasThrowable() || !(present instanceof Integer) || !(redacted instanceof Integer)) return;
                    for (Group group : Group.values()) {
                        if (((Integer) redacted & group.bit()) != 0) guard.block(group.event.name());
                        else if (((Integer) present & group.bit()) != 0) guard.observe(group.event.name());
                    }
                }
            });
        } catch (ReflectiveOperationException unsupported) {
            throw new IllegalStateException("Device tool encoder unavailable", unsupported);
        }
    }
}
