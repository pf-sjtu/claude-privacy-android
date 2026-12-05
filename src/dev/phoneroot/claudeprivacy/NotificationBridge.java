package dev.phoneroot.claudeprivacy;

import android.content.pm.PackageInfo;
import android.os.IBinder;
import android.os.Process;

import java.lang.reflect.Method;

/** Isolated app_process entry point. The Android installer does not expose it as a component. */
public final class NotificationBridge {
    private static final String PACKAGE = "com.anthropic.claude";

    private NotificationBridge() {}

    public static void main(String[] args) {
        try {
            boolean enabled = execute(args);
            System.out.println("CLAUDE_NOTIFICATION_VISIBILITY=" + (enabled ? "ENABLED" : "DISABLED"));
        } catch (Exception | LinkageError unavailable) {
            System.out.println("CLAUDE_NOTIFICATION_VISIBILITY=UNAVAILABLE");
            System.exit(2);
        }
        System.exit(0);
    }

    private static boolean execute(String[] args) throws ReflectiveOperationException {
        if (Process.myUid() != 1000 || args.length != 2
                || !("read".equals(args[0]) || "on".equals(args[0]) || "off".equals(args[0]))) {
            throw new IllegalArgumentException("Unsupported notification operation");
        }
        int expectedUid = Integer.parseInt(args[1]);
        int uid = resolveUid();
        if (uid < 10000 || uid >= 20000 || uid != expectedUid) {
            throw new IllegalStateException("Claude user-0 identity mismatch");
        }

        Class<?> notification = Class.forName("android.app.INotificationManager");
        Object manager = service("notification", notification);
        Method read = notification.getMethod("areNotificationsEnabledForPackage", String.class, int.class);
        boolean before = (Boolean) read.invoke(manager, PACKAGE, uid);
        if ("read".equals(args[0]) || before == "on".equals(args[0])) {
            return before;
        }
        boolean target = "on".equals(args[0]);
        Method set = notification.getMethod("setNotificationsEnabledForPackage",
                String.class, int.class, boolean.class);
        set.invoke(manager, PACKAGE, uid, target);
        return (Boolean) read.invoke(manager, PACKAGE, uid);
    }

    private static int resolveUid() throws ReflectiveOperationException {
        Class<?> packageManager = Class.forName("android.content.pm.IPackageManager");
        Object manager = service("package", packageManager);
        PackageInfo info;
        try {
            info = (PackageInfo) packageManager.getMethod("getPackageInfo", String.class, long.class, int.class)
                    .invoke(manager, PACKAGE, 0L, 0);
        } catch (NoSuchMethodException android11) {
            info = (PackageInfo) packageManager.getMethod("getPackageInfo", String.class, int.class, int.class)
                    .invoke(manager, PACKAGE, 0, 0);
        }
        if (info == null || !PACKAGE.equals(info.packageName) || info.applicationInfo == null
                || info.sharedUserId != null) {
            throw new IllegalStateException("Claude is unavailable or has a shared UID");
        }
        return info.applicationInfo.uid;
    }

    private static Object service(String name, Class<?> api) throws ReflectiveOperationException {
        Class<?> serviceManager = Class.forName("android.os.ServiceManager");
        IBinder binder = (IBinder) serviceManager.getMethod("getService", String.class).invoke(null, name);
        if (binder == null) {
            throw new IllegalStateException("Android service unavailable");
        }
        Class<?> stub = Class.forName(api.getName() + "$Stub");
        return stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
    }
}
