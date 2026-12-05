package dev.phoneroot.claudeprivacy;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

public final class PanelVisibility extends BroadcastReceiver {
    // AttachmentProvider rejects this path. The exact read grant only establishes package visibility.
    private static final Uri LINK = Uri.parse("content://" + AttachmentProvider.AUTHORITY + "/panel-link");

    static void connect(Context context) {
        try {
            context.grantUriPermission(GuardSettings.APP, LINK, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (IllegalArgumentException | SecurityException unavailable) {
            // Claude may have been removed, or the active profile may prohibit this grant.
        }
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            connect(context);
            AttachmentExpiry.reconcileAsync(context, goAsync());
        }
    }
}
