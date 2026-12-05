package dev.phoneroot.claudeprivacy;

import android.os.Bundle;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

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
        SETTINGS_PERMISSIONS(GuardSettings.DEVICE_SETTINGS_PERMISSIONS, "应用权限详情", PrivacyLog.Kind.DEVICE_SETTINGS_PERMISSIONS),
        USAGE_APPS(GuardSettings.DEVICE_USAGE_APPS, "应用名单和安装记录", PrivacyLog.Kind.DEVICE_USAGE_APPS),
        USAGE_ACTIVITY(GuardSettings.DEVICE_USAGE_ACTIVITY, "应用使用时长与历史", PrivacyLog.Kind.DEVICE_USAGE_ACTIVITY),
        USAGE_TRAFFIC(GuardSettings.DEVICE_USAGE_TRAFFIC, "流量统计", PrivacyLog.Kind.DEVICE_USAGE_TRAFFIC),
        USAGE_STORAGE(GuardSettings.DEVICE_USAGE_STORAGE, "应用与媒体占用空间", PrivacyLog.Kind.DEVICE_USAGE_STORAGE),
        USAGE_NOTIFICATIONS(GuardSettings.DEVICE_USAGE_NOTIFICATIONS, "通知统计", PrivacyLog.Kind.DEVICE_USAGE_NOTIFICATIONS),
        USAGE_OVERNIGHT(GuardSettings.DEVICE_USAGE_OVERNIGHT, "夜间活动", PrivacyLog.Kind.DEVICE_USAGE_OVERNIGHT),
        USAGE_POWER(GuardSettings.DEVICE_USAGE_POWER, "应用电池优化状态", PrivacyLog.Kind.DEVICE_USAGE_POWER),
        USAGE_ACCESS(GuardSettings.DEVICE_USAGE_ACCESS, "使用情况访问授权状态", PrivacyLog.Kind.DEVICE_USAGE_ACCESS);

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

    static void installAppUsage(ClassLoader loader, GuardEntry guard) {
        try {
            Object unknown = loader.loadClass("j94.fc").getField("DX").get(null);
            if (!(unknown instanceof Enum) || !"UNKNOWN".equals(((Enum<?>) unknown).name())) {
                throw new IllegalStateException("Unknown usage access state unavailable");
            }
            ResultShape rows = new ResultShape(loader.loadClass("j94.dv"),
                    new String[]{"B", "C", "D", "F", "G", "H", "J", "K", "L", "M", "N", "P",
                        "Q", "R", "S", "T", "V", "W", "X", "Z", "B0", "B1", "B2"},
                    new Group[]{Group.USAGE_TRAFFIC, Group.USAGE_ACTIVITY, Group.USAGE_ACTIVITY,
                        Group.USAGE_POWER, Group.USAGE_ACTIVITY, Group.USAGE_STORAGE, Group.USAGE_STORAGE,
                        Group.USAGE_APPS, Group.USAGE_ACTIVITY, Group.USAGE_TRAFFIC, Group.USAGE_APPS,
                        Group.USAGE_ACTIVITY, Group.USAGE_NOTIFICATIONS, Group.USAGE_NOTIFICATIONS,
                        Group.USAGE_APPS, Group.USAGE_TRAFFIC, Group.USAGE_TRAFFIC, Group.USAGE_ACTIVITY,
                        Group.USAGE_ACTIVITY, Group.USAGE_TRAFFIC, Group.USAGE_APPS, Group.USAGE_STORAGE,
                        Group.USAGE_APPS}, -1, null);
            rows.limits[4] |= Group.USAGE_OVERNIGHT.bit();
            rows.limits[21] |= Group.USAGE_TRAFFIC.bit();
            ResultShape overnight = new ResultShape(loader.loadClass("j94.f6"),
                    new String[]{"B", "C", "D", "F", "G"},
                    new Group[]{Group.USAGE_TRAFFIC, Group.USAGE_OVERNIGHT, Group.USAGE_OVERNIGHT,
                        Group.USAGE_OVERNIGHT, Group.USAGE_OVERNIGHT}, -1, null);
            ResultShape usage = new ResultShape(loader.loadClass("j94.dp"),
                    new String[]{"B", "C", "D", "F", "G", "H", "J", "K", "L", "M", "N"},
                    new Group[]{Group.USAGE_ACTIVITY, Group.USAGE_APPS, Group.USAGE_ACTIVITY,
                        Group.USAGE_ACTIVITY, Group.USAGE_TRAFFIC, Group.USAGE_APPS, Group.USAGE_NOTIFICATIONS,
                        Group.USAGE_OVERNIGHT, Group.USAGE_STORAGE, Group.USAGE_ACTIVITY, Group.USAGE_ACCESS},
                    10, unknown);
            usage.children[1] = rows;
            usage.children[7] = overnight;
            // Free-form notes can repeat details removed from any of the structured fields.
            usage.noteField = 5;
            usage.limits[5] = Group.USAGE_APPS.bit() | Group.USAGE_ACTIVITY.bit() | Group.USAGE_TRAFFIC.bit()
                    | Group.USAGE_STORAGE.bit() | Group.USAGE_NOTIFICATIONS.bit() | Group.USAGE_OVERNIGHT.bit()
                    | Group.USAGE_POWER.bit() | Group.USAGE_ACCESS.bit();
            install(loader, guard, "j94.dn", usage);
        } catch (ReflectiveOperationException unsupported) {
            throw new IllegalStateException("App usage result unavailable", unsupported);
        }
    }

    private static void install(ClassLoader loader, GuardEntry guard, String model, String codec,
                                String[] names, Group[] groups, int mandatory, Object unavailable) {
        try {
            install(loader, guard, codec, new ResultShape(loader.loadClass(model), names, groups,
                    mandatory, unavailable));
        } catch (ReflectiveOperationException unsupported) {
            throw new IllegalStateException("Device tool model unavailable", unsupported);
        }
    }

    private static void install(ClassLoader loader, GuardEntry guard, String codec, ResultShape shape)
            throws ReflectiveOperationException {
        Class<?> output = shape.copy.getDeclaringClass();
        Class<?> serializer = loader.loadClass(codec);
        Class<?> encoder = loader.loadClass("p93.f");
        Method write = serializer.getDeclaredMethod("serialize", encoder, Object.class);
        XposedBridge.hookMethod(write, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam call) {
                Object original = call.args[1];
                if (!output.isInstance(original)) return;
                Bundle settings = guard.configuration();
                int restricted = 0;
                for (Group group : Group.values()) {
                    if (settings == null || settings.getBoolean(group.key, true)) restricted |= group.bit();
                }
                try {
                    Evidence evidence = new Evidence();
                    call.args[1] = shape.filter(original, restricted, evidence);
                    call.setObjectExtra(PRESENT, evidence.present);
                    call.setObjectExtra(REDACTED, evidence.redacted);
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
    }

    private static final class Evidence {
        int present;
        int redacted;
    }

    private static final class ResultShape {
        final Field[] fields;
        final int[] limits;
        final Constructor<?> copy;
        final int mandatory;
        final Object unavailable;
        final ResultShape[] children;
        int noteField = -1;

        ResultShape(Class<?> model, String[] names, Group[] groups, int mandatory, Object unavailable)
                throws ReflectiveOperationException {
            fields = new Field[names.length];
            limits = new int[names.length];
            children = new ResultShape[names.length];
            Class<?>[] types = new Class<?>[names.length];
            for (int index = 0; index < names.length; index++) {
                fields[index] = model.getField(names[index]);
                types[index] = fields[index].getType();
                limits[index] = groups[index].bit();
            }
            copy = model.getConstructor(types);
            this.mandatory = mandatory;
            this.unavailable = unavailable;
        }

        Object filter(Object original, int restricted, Evidence evidence) throws ReflectiveOperationException {
            Object[] sections = new Object[fields.length];
            boolean changed = false;
            for (int index = 0; index < fields.length; index++) {
                Object value = fields[index].get(original);
                if (value == null) continue;
                int blockedBy = limits[index] & restricted;
                if (blockedBy != 0) {
                    sections[index] = index == mandatory ? unavailable : null;
                    if (index != noteField && value != sections[index]) evidence.redacted |= blockedBy;
                } else {
                    ResultShape child = children[index];
                    sections[index] = child == null ? value : child.filterNested(value, restricted, evidence);
                    if (index != noteField && (index != mandatory || value != unavailable)) {
                        evidence.present |= limits[index];
                    }
                }
                changed |= sections[index] != value;
            }
            return changed ? copy.newInstance(sections) : original;
        }

        private Object filterNested(Object value, int restricted, Evidence evidence)
                throws ReflectiveOperationException {
            if (!(value instanceof List)) return filter(value, restricted, evidence);
            List<?> original = (List<?>) value;
            List<Object> filtered = null;
            for (int index = 0; index < original.size(); index++) {
                Object row = original.get(index);
                if (row == null) continue;
                Object replacement = filter(row, restricted, evidence);
                if (replacement == row) continue;
                if (filtered == null) filtered = new ArrayList<>(original);
                filtered.set(index, replacement);
            }
            return filtered == null ? original : filtered;
        }
    }
}
