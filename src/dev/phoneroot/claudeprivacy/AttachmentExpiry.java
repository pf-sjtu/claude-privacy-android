package dev.phoneroot.claudeprivacy;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** One alarm for the next local attachment deadline. */
public final class AttachmentExpiry extends BroadcastReceiver {
    private static final String EXPIRE = "dev.phoneroot.claudeprivacy.EXPIRE_ATTACHMENTS";
    private static final ScheduledExecutorService WORKER = Executors.newSingleThreadScheduledExecutor();
    private static ScheduledFuture<?> localDeadline;

    @Override public void onReceive(Context context, Intent intent) {
        if (EXPIRE.equals(intent.getAction())) reconcileAsync(context, goAsync());
    }

    static void reconcileAsync(Context context, PendingResult result) {
        Context candidate = context.getApplicationContext();
        Context application = candidate == null ? context : candidate;
        WORKER.execute(() -> {
            try {
                reconcile(application);
            } finally {
                if (result != null) result.finish();
            }
        });
    }

    static synchronized void reconcile(Context context) {
        long now = System.currentTimeMillis();
        long next = AttachmentFiles.reconcile(AttachmentProvider.root(context), now);
        if (localDeadline != null) localDeadline.cancel(false);
        localDeadline = next == AttachmentFiles.NO_DEADLINE ? null : WORKER.schedule(
                () -> reconcile(context), Math.max(0, next - now), TimeUnit.MILLISECONDS);
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        Intent intent = new Intent(context, AttachmentExpiry.class).setAction(EXPIRE);
        if (next == AttachmentFiles.NO_DEADLINE) {
            PendingIntent pending = PendingIntent.getBroadcast(context, 0, intent,
                    PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
            if (pending != null) alarms.cancel(pending);
        } else {
            PendingIntent pending = PendingIntent.getBroadcast(context, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            if (android.os.Build.VERSION.SDK_INT <= 30) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending);
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending);
            }
        }
    }
}
