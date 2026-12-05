package dev.phoneroot.claudeprivacy;

import android.os.Bundle;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Keeps selected, optional device details out of the verified tool result encoder. */
final class DeviceStatus {
    private static final String PRESENT = "claudeprivacy.device_status.present";
    private static final String REDACTED = "claudeprivacy.device_status.redacted";

    enum Group {
        BATTERY("B", GuardSettings.DEVICE_STATUS_BATTERY, "电池和充电", PrivacyLog.Kind.DEVICE_STATUS_BATTERY),
        DEVICE("C", GuardSettings.DEVICE_STATUS_DEVICE, "机型和系统信息", PrivacyLog.Kind.DEVICE_STATUS_DEVICE),
        MEMORY("D", GuardSettings.DEVICE_STATUS_MEMORY, "内存状态", PrivacyLog.Kind.DEVICE_STATUS_MEMORY),
        STORAGE("F", GuardSettings.DEVICE_STATUS_STORAGE, "存储空间", PrivacyLog.Kind.DEVICE_STATUS_STORAGE),
        THERMAL("G", GuardSettings.DEVICE_STATUS_THERMAL, "设备温度与热状态", PrivacyLog.Kind.DEVICE_STATUS_THERMAL);

        final String field;
        final String key;
        final String label;
        final PrivacyLog.Kind event;

        Group(String field, String key, String label, PrivacyLog.Kind event) {
            this.field = field;
            this.key = key;
            this.label = label;
            this.event = event;
        }

        int bit() {
            return 1 << ordinal();
        }
    }

    private DeviceStatus() {}

    static void install(ClassLoader loader, GuardEntry guard) {
        try {
            Class<?> output = loader.loadClass("j94.fl");
            Class<?> serializer = loader.loadClass("j94.fk");
            Class<?> encoder = loader.loadClass("p93.f");
            Group[] groups = Group.values();
            Field[] fields = new Field[groups.length];
            Class<?>[] types = new Class<?>[groups.length];
            for (Group group : groups) {
                int index = group.ordinal();
                fields[index] = output.getField(group.field);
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
                        for (Group group : groups) {
                            int index = group.ordinal();
                            Object value = fields[index].get(original);
                            if (value == null) continue;
                            present |= group.bit();
                            if (settings == null || settings.getBoolean(group.key, true)) {
                                redacted |= group.bit();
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
                    for (Group group : groups) {
                        if (((Integer) redacted & group.bit()) != 0) guard.block(group.event.name());
                        else if (((Integer) present & group.bit()) != 0) guard.observe(group.event.name());
                    }
                }
            });
        } catch (ReflectiveOperationException unsupported) {
            throw new IllegalStateException("Device status encoder unavailable", unsupported);
        }
    }
}
