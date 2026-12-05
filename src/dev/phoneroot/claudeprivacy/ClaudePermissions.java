package dev.phoneroot.claudeprivacy;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** User-0 permission control for exactly the official Claude package. Run mutations on a worker. */
public final class ClaudePermissions {
    public static final String PACKAGE = "com.anthropic.claude";

    public enum Permission {
        MICROPHONE("RECORD_AUDIO", "RECORD_AUDIO", 23),
        CAMERA("CAMERA", "CAMERA", 23),
        CALENDAR_READ("READ_CALENDAR", "READ_CALENDAR", 23),
        CALENDAR_WRITE("WRITE_CALENDAR", "WRITE_CALENDAR", 23),
        STORAGE("READ_EXTERNAL_STORAGE", "READ_EXTERNAL_STORAGE", 23),
        PHOTOS("READ_MEDIA_IMAGES", "READ_MEDIA_IMAGES", 33),
        VIDEOS("READ_MEDIA_VIDEO", "READ_MEDIA_VIDEO", 33),
        MEDIA_AUDIO("READ_MEDIA_AUDIO", "READ_MEDIA_AUDIO", 33),
        BLUETOOTH_SCAN("BLUETOOTH_SCAN", "BLUETOOTH_SCAN", 31),
        BLUETOOTH_CONNECT("BLUETOOTH_CONNECT", "BLUETOOTH_CONNECT", 31),
        BLUETOOTH_ADVERTISE("BLUETOOTH_ADVERTISE", "BLUETOOTH_ADVERTISE", 31),
        NEARBY_WIFI("NEARBY_WIFI_DEVICES", "NEARBY_WIFI_DEVICES", 33),
        NOTIFICATIONS("POST_NOTIFICATIONS", null, 33),
        COARSE_LOCATION("ACCESS_COARSE_LOCATION", "COARSE_LOCATION", 23),
        FINE_LOCATION("ACCESS_FINE_LOCATION", "FINE_LOCATION", 23),
        BACKGROUND_LOCATION("ACCESS_BACKGROUND_LOCATION", null, 29),
        CONTACTS_READ("READ_CONTACTS", "READ_CONTACTS", 23),
        CONTACTS_WRITE("WRITE_CONTACTS", "WRITE_CONTACTS", 23),
        PHONE_STATE("READ_PHONE_STATE", "READ_PHONE_STATE", 23),
        PHONE_NUMBER("READ_PHONE_NUMBERS", "READ_PHONE_NUMBERS", 26),
        SMS_READ("READ_SMS", "READ_SMS", 23),
        SMS_SEND("SEND_SMS", "SEND_SMS", 23),
        BODY_SENSORS("BODY_SENSORS", "BODY_SENSORS", 23),
        BACKGROUND_SENSORS("BODY_SENSORS_BACKGROUND", null, 33),
        ACTIVITY_RECOGNITION("ACTIVITY_RECOGNITION", "ACTIVITY_RECOGNITION", 29);

        final String name;
        final String appOpName;
        final int minSdk;

        Permission(String name, String appOpName, int minSdk) {
            this.name = "android.permission." + name;
            this.appOpName = appOpName;
            this.minSdk = minSdk;
        }
    }

    public enum LocationMode { OFF, APPROXIMATE, PRECISE }
    public enum AppOpMode { ALLOWED, FOREGROUND, DENIED, DEFAULT, UNKNOWN }

    public static final class Snapshot {
        public final boolean installed;
        public final LocationMode location;
        private final boolean writable;
        private final EnumSet<Permission> declared;
        private final EnumSet<Permission> granted;

        private Snapshot(boolean installed, boolean writable, EnumSet<Permission> declared,
                EnumSet<Permission> granted) {
            this.installed = installed;
            this.writable = writable;
            this.declared = declared;
            this.granted = granted;
            location = granted.contains(Permission.FINE_LOCATION) ? LocationMode.PRECISE
                    : granted.contains(Permission.COARSE_LOCATION)
                    ? LocationMode.APPROXIMATE : LocationMode.OFF;
        }

        public boolean declared(Permission permission) {
            return declared.contains(permission);
        }

        public boolean granted(Permission permission) {
            return granted.contains(permission);
        }

        public boolean canChange() {
            return writable;
        }
    }

    private final PackageManager packages;

    public ClaudePermissions(Context context) {
        packages = context.getApplicationContext().getPackageManager();
    }

    /** Reads platform grants. A grant does not override AppOps or the system privacy switch. */
    public Snapshot read() {
        EnumSet<Permission> declared = EnumSet.noneOf(Permission.class);
        EnumSet<Permission> granted = EnumSet.noneOf(Permission.class);
        try {
            PackageInfo info = packages.getPackageInfo(PACKAGE, PackageManager.GET_PERMISSIONS);
            for (Permission permission : Permission.values()) {
                if (Build.VERSION.SDK_INT < permission.minSdk
                        || permission == Permission.STORAGE && Build.VERSION.SDK_INT >= 33
                        && info.applicationInfo.targetSdkVersion >= 33
                        || !isRuntimePermission(permission)) {
                    continue;
                }
                String[] requested = info.requestedPermissions;
                if (requested == null) {
                    break;
                }
                for (int i = 0; i < requested.length; i++) {
                    if (permission.name.equals(requested[i])) {
                        declared.add(permission);
                        if (info.requestedPermissionsFlags != null
                                && i < info.requestedPermissionsFlags.length
                                && (info.requestedPermissionsFlags[i]
                                & PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0) {
                            granted.add(permission);
                        }
                        break;
                    }
                }
            }
            // A shared app ID can make permission/AppOps changes affect another package.
            boolean writable = Process.myUid() < 100000 && info.applicationInfo.uid < 100000
                    && info.sharedUserId == null;
            return new Snapshot(true, writable, declared, granted);
        } catch (PackageManager.NameNotFoundException unavailable) {
            return new Snapshot(false, false, declared, granted);
        }
    }

    private boolean isRuntimePermission(Permission permission) {
        try {
            PermissionInfo info = packages.getPermissionInfo(permission.name, 0);
            return (info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE)
                    == PermissionInfo.PROTECTION_DANGEROUS;
        } catch (PackageManager.NameNotFoundException unavailable) {
            return false;
        }
    }

    /**
     * Changes the Android runtime grant. Revocation can stop Claude's process, not the phone.
     * Location grants use setLocation so the coarse and fine grants stay consistent.
     */
    public synchronized Snapshot set(Permission permission, boolean enabled) throws IOException {
        Objects.requireNonNull(permission, "permission");
        if (permission == Permission.FINE_LOCATION || permission == Permission.COARSE_LOCATION) {
            throw new IllegalArgumentException("Use setLocation for foreground location.");
        }
        Snapshot before = read();
        requireWritable(before);
        if (!before.declared(permission)) {
            throw new IOException("系统未向当前版本提供此运行时权限。");
        }
        if (permission == Permission.BACKGROUND_LOCATION && enabled
                && before.location == LocationMode.OFF) {
            throw new IOException("先启用前台定位，再调整后台定位。");
        }
        return apply(before, new Permission[]{permission}, new boolean[]{enabled});
    }

    public synchronized Snapshot setLocation(LocationMode target) throws IOException {
        Objects.requireNonNull(target, "target");
        Snapshot before = read();
        requireWritable(before);
        if (target != LocationMode.OFF && !before.declared(Permission.COARSE_LOCATION)
                || target == LocationMode.PRECISE && !before.declared(Permission.FINE_LOCATION)) {
            throw new IOException("当前系统或 Claude 版本不提供所选定位权限。");
        }
        if (target == LocationMode.OFF) {
            return apply(before,
                    new Permission[]{Permission.BACKGROUND_LOCATION, Permission.FINE_LOCATION,
                            Permission.COARSE_LOCATION},
                    new boolean[]{false, false, false});
        }
        return apply(before, new Permission[]{Permission.COARSE_LOCATION, Permission.FINE_LOCATION},
                new boolean[]{true, target == LocationMode.PRECISE});
    }

    private static void requireWritable(Snapshot current) throws IOException {
        if (!current.installed || !current.writable) {
            throw new IOException("仅支持用户 0 中独立 UID 的官方 Claude。");
        }
    }

    private Snapshot apply(Snapshot before, Permission[] order, boolean[] desired)
            throws IOException {
        EnumSet<Permission> attempted = EnumSet.noneOf(Permission.class);
        try {
            for (int i = 0; i < order.length; i++) {
                Permission item = order[i];
                if (before.declared(item) && read().granted(item) != desired[i]) {
                    attempted.add(item);
                    write(item, desired[i]);
                }
            }
            return verify(before, order, desired);
        } catch (IOException failure) {
            // Restore only the grants that this operation attempted to change.
            boolean rollbackVerified = true;
            for (int i = order.length - 1; i >= 0; i--) {
                Permission item = order[i];
                if (attempted.contains(item)) {
                    try {
                        Snapshot current = read();
                        requireWritable(current);
                        if (current.granted(item) != before.granted(item)) {
                            write(item, before.granted(item));
                        }
                    } catch (IOException rollbackError) {
                        rollbackVerified = false;
                        failure.addSuppressed(rollbackError);
                    }
                }
            }
            for (Permission item : attempted) {
                Snapshot current = read();
                rollbackVerified &= current.installed
                        && current.granted(item) == before.granted(item);
            }
            if (!rollbackVerified) {
                throw new IOException("无法确认已恢复原权限，请在 Android 权限页面核对。", failure);
            }
            throw failure;
        }
    }

    private Snapshot verify(Snapshot before, Permission[] order, boolean[] desired)
            throws IOException {
        for (int retry = 0; retry < 6; retry++) {
            Snapshot next = read();
            requireWritable(next);
            boolean matches = true;
            for (int i = 0; i < order.length; i++) {
                if (before.declared(order[i])) {
                    matches &= next.declared(order[i]) && next.granted(order[i]) == desired[i];
                }
            }
            if (matches) {
                return next;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("权限核对被中断。", interrupted);
            }
        }
        throw new IOException("系统回读的权限状态与请求不一致。");
    }

    private void write(Permission permission, boolean grant) throws IOException {
        Snapshot latest = read();
        requireWritable(latest);
        if (!latest.declared(permission)) {
            throw new IOException("Claude 已更新或未声明此权限。");
        }
        // Every command component is chosen from internal constants, never from user text.
        root("pm " + (grant ? "grant" : "revoke") + " --user 0 " + PACKAGE + " "
                + permission.name);
    }

    /** Read the package once so every visible permission uses the same AppOps snapshot. */
    public EnumMap<Permission, AppOpMode> appOps(Snapshot snapshot) throws IOException {
        EnumMap<Permission, AppOpMode> modes = new EnumMap<>(Permission.class);
        if (!snapshot.canChange()) return modes;
        String result = root("cmd appops get --user 0 " + PACKAGE);
        for (Permission permission : Permission.values()) {
            if (snapshot.declared(permission) && permission.appOpName != null) {
                modes.put(permission, parseAppOp(result, permission.appOpName));
            }
        }
        return modes;
    }

    enum Access { CLOSED, SYSTEM_RESTRICTED, FOREGROUND, GRANTED, GRANT_ONLY }

    static Access access(boolean granted, AppOpMode mode) {
        if (!granted) return Access.CLOSED;
        if (mode == AppOpMode.DENIED) return Access.SYSTEM_RESTRICTED;
        if (mode == AppOpMode.FOREGROUND) return Access.FOREGROUND;
        if (mode == AppOpMode.ALLOWED) return Access.GRANTED;
        return Access.GRANT_ONLY;
    }

    static AppOpMode parseAppOp(String output, String op) {
        Pattern line = Pattern.compile("(?i)^[ \\t]*" + Pattern.quote(op) + ":[ \\t]*([a-z_]+)");
        boolean uidSection = false;
        Matcher matches = line.matcher(output);
        AppOpMode packageMode = AppOpMode.UNKNOWN;
        for (String row : output.split("\\r?\\n")) {
            String trimmed = row.trim();
            boolean inlineUid = trimmed.regionMatches(true, 0, "Uid mode:", 0, 9);
            if (inlineUid) {
                trimmed = trimmed.substring(9).trim();
                uidSection = trimmed.isEmpty();
            } else if (!row.isEmpty() && !Character.isWhitespace(row.charAt(0))) {
                uidSection = false;
            }
            matches.reset(trimmed);
            if (!matches.find()) continue;
            AppOpMode mode = parseMode(matches.group(1));
            if (inlineUid || uidSection) {
                if (mode != AppOpMode.DEFAULT) return mode;
            } else {
                packageMode = mode;
            }
        }
        if (packageMode == AppOpMode.UNKNOWN && output.contains("Default mode:")) {
            return AppOpMode.DEFAULT;
        }
        return packageMode;
    }

    private static AppOpMode parseMode(String value) {
        switch (value.toLowerCase(Locale.ROOT)) {
            case "allow": return AppOpMode.ALLOWED;
            case "foreground": return AppOpMode.FOREGROUND;
            case "deny":
            case "ignore":
            case "errored": return AppOpMode.DENIED;
            case "default": return AppOpMode.DEFAULT;
            default: return AppOpMode.UNKNOWN;
        }
    }

    public Intent notificationsIntent() {
        return new Intent("android.settings.APP_NOTIFICATION_SETTINGS")
                .putExtra("android.provider.extra.APP_PACKAGE", PACKAGE);
    }

    public Intent appDetailsIntent() {
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", PACKAGE, null));
    }

    public Intent permissionsIntent() {
        return appDetailsIntent();
    }

    private static String root(String command) throws IOException {
        return runSu("su", "-c", command);
    }

    static String rootAsSystem(String command) throws IOException {
        return runSu("su", "1000", "-c", command);
    }

    private static String runSu(String... command) throws IOException {
        java.lang.Process process;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
        } catch (IOException unavailable) {
            throw new IOException("无法启动 Magisk 权限操作。", unavailable);
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream(1024);
        Thread reader = new Thread(new Runnable() {
            @Override
            public void run() {
                drain(process.getInputStream(), output);
            }
        }, "claude-permission-output");
        reader.setDaemon(true);
        reader.start();
        try {
            if (!process.waitFor(25, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("等待 Magisk 授权或系统响应超时。");
            }
            reader.join(1000);
            if (reader.isAlive() || process.exitValue() != 0) {
                throw new IOException("系统或 Magisk 拒绝了权限操作，请检查应用权限。");
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } catch (InterruptedException interrupted) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("权限操作被中断。", interrupted);
        }
    }

    private static void drain(InputStream pipe, ByteArrayOutputStream output) {
        try (InputStream stream = pipe) {
            byte[] chunk = new byte[1024];
            int count;
            while ((count = stream.read(chunk)) != -1) {
                int retain = Math.min(8192 - output.size(), count);
                if (retain > 0) {
                    output.write(chunk, 0, retain);
                }
            }
        } catch (IOException ignored) {
            // Command exit and platform readback determine the outcome.
        }
    }
}
