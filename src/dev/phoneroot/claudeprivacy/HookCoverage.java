package dev.phoneroot.claudeprivacy;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;

/** One fixed-schema snapshot from the most recent successfully reported Claude startup. */
final class HookCoverage {
    private static final String STORE = "hook_coverage";
    private static final int REVISION = 1;
    static final int MODULE_VERSION = BuildVersion.CODE;

    enum Point {
        LIFECYCLE("启动与前后台"),
        PICKER("Activity 文件选择"),
        INSTRUMENTATION_ACTIVITY("系统选择器 · Activity"),
        INSTRUMENTATION_FRAGMENT("系统选择器 · Fragment"),
        SHARE("分享附件接收"),
        DNS("指定主机 DNS"),
        TLS_SOCKET("TLS · 文件描述符"),
        TLS_ENGINE("TLS · 引擎"),
        URL("已知遥测与 Firebase URL 构造"),
        ANDROID_ID("Android ID 读取"),
        INTERFACE("本地网络接口读取"),
        SIM_COUNTRY("SIM 国家读取"),
        NETWORK_OPERATOR("运营商读取"),
        APPLICATIONS("可见应用枚举"),
        PACKAGES("可见包枚举"),
        REQUESTS("使用统计、诊断和通知上传拦截", true),
        SIFT_BATCH("Sift 批次序列化", true),
        SIFT_BODY("Sift 压缩体关联", true),
        SIFT_UPLOAD("Sift SDK 回执", true),
        SIFT_DEVICE("Sift 设备条目", true),
        SIFT_APP("Sift 应用条目", true),
        FCM_TOKEN("Firebase 取令牌与缓存", true),
        PUSH_BINDING("Claude 组织绑定构造与序列化", true),
        PUSH_RESPONSE("Claude 绑定协议回执", true),
        PUSH_DELIVERY("Claude 推送接收与令牌更新", true),
        FIRST_PARTY_BATCH("第一方批次字段与压缩体", true),
        SENTRY_ITEMS("Sentry 诊断内容类别", true),
        SENTRY_TRANSPORT("Sentry 上传前拒绝", true),
        DATADOG_BATCH("Datadog 诊断内容类别", true),
        SEGMENT_WEB("内嵌网页统计请求", true),
        PDF_PREVIEW("PDF 预览加载方式", true),
        SIFT_APP_ENCODING("风控报告的应用列表写入", true),
        DEVICE_APP_SEARCH("设备工具搜索本机应用", true),
        DEVICE_APP_USAGE("设备工具读取应用使用时间", true),
        USER_TIME_ZONE("Claude 用户时间工具", true),
        CHAT_TIME_ZONE("普通聊天请求中的时区", true),
        APP_TIME_ZONE_SOURCE("Claude 时区读取层", true),
        CALENDAR_TIME_READ("本机日历搜索时间显示", true),
        CALENDAR_TIME_WRITE("本机日历新建定时事件", true),
        WEB_TIME_ZONE("内嵌网页时区接收器", true),
        WIDGET_ENVIRONMENT("小组件脚本的显示偏好", true),
        STARTUP_LANGUAGE("启动与会话请求的语言偏好", true),
        BROWSER_LANGUAGE("帮助页交接的语言偏好", true),
        DEVICE_STATUS("设备状态工具的结果", true),
        DEVICE_APP_SETTINGS("应用设置工具的结果", true),
        DEVICE_USAGE_RESULT("应用用量工具的结果", true),
        CLIPBOARD_SUGGESTION("剪贴板类型自动检查", true),
        CLIPBOARD_REPORTS("内嵌网页的复制与粘贴统计", true),
        PDF_PREVIEW_INLINE("PDF 内嵌预览的来源隐藏", true);

        final String label;
        final boolean versionSpecific;

        Point(String label) { this(label, false); }
        Point(String label, boolean versionSpecific) {
            this.label = label;
            this.versionSpecific = versionSpecific;
        }

        long bit() { return 1L << ordinal(); }
    }

    enum State {
        INSTALLED("已安装"), FAILED("安装失败"), UNVERIFIED_VERSION("版本未核验"), UNKNOWN("未报告");
        final String label;
        State(String label) { this.label = label; }
    }

    private static final long KNOWN = (1L << Point.values().length) - 1;
    private long attempted;
    private long installed;

    synchronized void record(Point point, boolean available) {
        attempted |= point.bit();
        if (available) installed |= point.bit();
        else installed &= ~point.bit();
    }

    synchronized Bundle report(long claudeVersion) {
        Bundle payload = new Bundle();
        payload.putInt("revision", REVISION);
        payload.putInt("module", MODULE_VERSION);
        payload.putLong("claude", claudeVersion);
        payload.putLong("attempted", attempted);
        payload.putLong("installed", installed);
        return payload;
    }

    synchronized Snapshot snapshot(long claudeVersion) {
        return new Snapshot(claudeVersion, 0, attempted, installed);
    }

    static boolean valid(long attempted, long installed) {
        return (attempted & ~KNOWN) == 0 && (installed & ~attempted) == 0;
    }

    static boolean matchesVersion(int reportRevision, int module, long claude,
                                  int currentModule, long currentClaude) {
        return reportRevision == REVISION && currentClaude > 0 && claude == currentClaude
                && module == currentModule;
    }

    static void save(Context context, Bundle report, long currentClaude, int currentModule) {
        long attempted = report.getLong("attempted", -1);
        long installed = report.getLong("installed", -1);
        if (!matchesVersion(report.getInt("revision"), report.getInt("module"), report.getLong("claude"),
                currentModule, currentClaude)
                || !valid(attempted, installed)) return;
        preferences(context).edit().putInt("module", currentModule).putInt("revision", REVISION)
                .putLong("claude", currentClaude).putLong("timestamp", System.currentTimeMillis())
                .putLong("attempted", attempted).putLong("installed", installed).apply();
    }

    static Snapshot read(Context context, long currentClaude, int currentModule) {
        SharedPreferences preferences = preferences(context);
        if (!matchesVersion(preferences.getInt("revision", 0), preferences.getInt("module", 0),
                preferences.getLong("claude", 0), currentModule, currentClaude)) return null;
        long attempted = preferences.getLong("attempted", -1);
        long installed = preferences.getLong("installed", -1);
        long timestamp = preferences.getLong("timestamp", 0);
        return valid(attempted, installed) && timestamp > 0
                ? new Snapshot(currentClaude, timestamp, attempted, installed) : null;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    static final class Snapshot {
        final long claudeVersion;
        final long timestamp;
        private final long attempted;
        private final long installed;

        Snapshot(long claudeVersion, long timestamp, long attempted, long installed) {
            this.claudeVersion = claudeVersion;
            this.timestamp = timestamp;
            this.attempted = attempted;
            this.installed = installed;
        }

        State state(Point point) {
            if (point.versionSpecific && claudeVersion != VerifiedNetwork.VERSION) {
                return State.UNVERIFIED_VERSION;
            }
            if ((attempted & point.bit()) == 0) return State.UNKNOWN;
            return (installed & point.bit()) != 0 ? State.INSTALLED : State.FAILED;
        }

        boolean hasFailures() {
            return (attempted & ~installed) != 0;
        }
    }
}
