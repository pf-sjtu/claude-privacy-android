package dev.phoneroot.claudeprivacy;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import java.io.IOException;
import java.util.ArrayList;

final class PreparedAttachments {
    private static final String BATCH = "batch";

    private PreparedAttachments() {}

    static synchronized ArrayList<Uri> read(Context context) {
        ArrayList<Uri> files = new ArrayList<>();
        String stored = settings(context).getString(BATCH, "");
        if (stored.isEmpty()) return files;
        for (String row : stored.split("\n")) {
            Uri uri = Uri.parse(row);
            try {
                AttachmentProvider.resolve(context, uri);
            } catch (IOException missing) {
                return new ArrayList<>();
            }
            files.add(uri);
        }
        return files;
    }

    static synchronized void stage(Context context, ArrayList<Uri> files) throws IOException {
        SharedPreferences settings = settings(context);
        ArrayList<Uri> previous = read(context);
        StringBuilder value = new StringBuilder();
        for (Uri uri : files) {
            AttachmentProvider.resolve(context, uri);
            value.append(uri).append('\n');
        }
        if (!settings.edit().putString(BATCH, value.toString()).commit()) {
            throw new IOException("Could not save prepared attachments");
        }
        if (!previous.isEmpty()) {
            String id = previous.get(0).getPathSegments().get(0);
            AttachmentProvider.eraseJob(AttachmentProvider.jobDirectory(context, id));
        }
    }

    static synchronized boolean claim(Context context, ArrayList<Uri> expected) {
        return !expected.isEmpty() && expected.equals(read(context))
                && settings(context).edit().remove(BATCH).commit();
    }

    static synchronized boolean discard(Context context, ArrayList<Uri> expected) {
        if (!claim(context, expected)) return false;
        String id = expected.get(0).getPathSegments().get(0);
        boolean deleted = AttachmentFiles.eraseJob(AttachmentProvider.jobDirectory(context, id));
        AttachmentExpiry.reconcileAsync(context, null);
        return deleted;
    }

    private static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("prepared_attachments", Context.MODE_PRIVATE);
    }
}
