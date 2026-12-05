package dev.phoneroot.claudeprivacy;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Process;

import java.io.File;
import java.io.IOException;
import java.util.regex.Pattern;

/** Worker-thread control for the Claude system notification visibility switch. */
public final class NotificationControl {
    public enum State { ENABLED, DISABLED, UNKNOWN }

    private static final String MODULE = "dev.phoneroot.claudeprivacy";
    private static final String BRIDGE = "dev.phoneroot.claudeprivacy.NotificationBridge";
    private static final String MARKER = "CLAUDE_NOTIFICATION_VISIBILITY=";
    private static final Pattern INSTALLED_APK = Pattern.compile(
            "^/data/app/(?:[A-Za-z0-9_~+=.-]+/)?"
                    + Pattern.quote(MODULE) + "-[A-Za-z0-9_~+=.-]+/base\\.apk$");

    private final Context context;

    public NotificationControl(Context context) {
        this.context = context.getApplicationContext();
    }

    public synchronized State read() throws IOException {
        return invoke("read");
    }

    public synchronized State set(boolean enabled) throws IOException {
        State observed = invoke(enabled ? "on" : "off");
        if (observed != (enabled ? State.ENABLED : State.DISABLED)) {
            throw new IOException("无法从系统确认 Claude 通知状态，请打开系统通知设置。");
        }
        return observed;
    }

    public Intent settingsIntent() {
        return new ClaudePermissions(context).notificationsIntent();
    }

    private State invoke(String command) throws IOException {
        if (!MODULE.equals(context.getPackageName()) || Process.myUid() >= 100000) {
            throw new IOException("仅支持从用户 0 的 Claude 隐私面板管理通知。");
        }
        String apk = new File(context.getApplicationInfo().sourceDir).getCanonicalPath();
        if (!INSTALLED_APK.matcher(apk).matches() || !new File(apk).isFile()) {
            throw new IOException("无法确认面板 APK 的安装路径，请打开系统通知设置。");
        }
        int uid;
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(ClaudePermissions.PACKAGE, 0);
            uid = info.uid;
        } catch (PackageManager.NameNotFoundException unavailable) {
            throw new IOException("当前用户未安装 Claude。", unavailable);
        }
        if (uid < 10000 || uid >= 20000) {
            throw new IOException("无法确认 Claude 用户 0 的应用 UID。");
        }

        // Every shell component is a constant, a checked Android install path, or an integer.
        String output = ClaudePermissions.rootAsSystem("CLASSPATH='" + apk
                + "' /system/bin/app_process /system/bin " + BRIDGE + " " + command + " " + uid);
        return parseResult(output);
    }

    static State parseResult(String output) {
        State state = State.UNKNOWN;
        for (String line : output.split("\\r?\\n")) {
            if (line.equals(MARKER + "ENABLED") || line.equals(MARKER + "DISABLED")) {
                if (state != State.UNKNOWN) {
                    return State.UNKNOWN;
                }
                state = line.equals(MARKER + "ENABLED") ? State.ENABLED : State.DISABLED;
            }
        }
        return state;
    }
}
