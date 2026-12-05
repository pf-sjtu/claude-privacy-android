package dev.phoneroot.claudeprivacy;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

final class PrivacyAlerts {
    private static final String CHANNEL = "privacy_review";
    private static final long COOLDOWN = 30 * 60_000L;
    static final String[] LEVELS = {"关闭", "仅需要关注", "待核验及以上"};

    private PrivacyAlerts() {}

    static int level(Context context) {
        int value = prefs(context).getInt("threshold", 0);
        return value >= 0 && value < LEVELS.length ? value : 0;
    }

    static void setLevel(Context context, int value) {
        if (value >= 0 && value < LEVELS.length) prefs(context).edit().putInt("threshold", value).apply();
    }

    static synchronized void maybePost(Context context, PrivacyLog.Kind kind, PrivacyLog.Outcome outcome) {
        int selected = level(context);
        PrivacyLog.Status status = PrivacyLog.status(kind, outcome);
        if (selected == 0 || status.level < (selected == 1 ? 3 : 2)) return;
        long now = System.currentTimeMillis();
        String key = "last_" + status.name();
        long last = prefs(context).getLong(key, 0);
        if (now >= last && now - last < COOLDOWN) return;
        if (post(context, status.label)) prefs(context).edit().putLong(key, now).apply();
    }

    static boolean post(Context context, String title) {
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null || !canNotify(context)) return false;
        try {
            Notification.Builder builder = new Notification.Builder(context);
            if (Build.VERSION.SDK_INT >= 26) {
                Class<?> type = Class.forName("android.app.NotificationChannel");
                Object channel = type.getConstructor(String.class, CharSequence.class, int.class)
                        .newInstance(CHANNEL, "隐私风险提醒", 3);
                NotificationManager.class.getMethod("createNotificationChannel", type).invoke(manager, channel);
                Notification.Builder.class.getMethod("setChannelId", String.class).invoke(builder, CHANNEL);
            }
            Intent open = new Intent(context, PrivacyActivity.class)
                    .putExtra("open_logs", true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
            manager.notify(13, builder.setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Claude 隐私 · " + title)
                    .setContentText("打开面板查看本机证据。")
                    .setVisibility(Notification.VISIBILITY_SECRET)
                    .setContentIntent(PendingIntent.getActivity(context, 13, open, PendingIntent.FLAG_IMMUTABLE))
                    .setAutoCancel(true).build());
            return true;
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return false;
        }
    }

    static boolean canNotify(Context context) {
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return false;
        try {
            if (!(Boolean) NotificationManager.class.getMethod("areNotificationsEnabled").invoke(manager)) return false;
            Object channel = NotificationManager.class.getMethod("getNotificationChannel", String.class)
                    .invoke(manager, CHANNEL);
            return channel == null || (Integer) channel.getClass().getMethod("getImportance").invoke(channel) != 0;
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return false;
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("privacy_alerts", Context.MODE_PRIVATE);
    }
}
