package dev.phoneroot.claudeprivacy;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

final class PreparedAttachments {
    private static final String BATCH = "batch";

    private PreparedAttachments() {}

    static synchronized ArrayList<Uri> read(Context context) {
        ArrayList<Uri> files = new ArrayList<>();
        String stored = settings(context).getString(BATCH, "").trim();
        if (stored.isEmpty()) return files;
        for (String row : stored.split("\n")) {
            Uri uri = Uri.parse(row.trim());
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
        StringJoiner value = new StringJoiner("\n");
        for (Uri uri : files) {
            AttachmentProvider.resolve(context, uri);
            value.add(uri.toString());
        }
        if (!settings.edit().putString(BATCH, value.toString()).commit()) {
            throw new IOException("Could not save prepared attachments");
        }
        if (!previous.isEmpty()) {
            String id = previous.get(0).getPathSegments().get(0);
            AttachmentProvider.eraseJob(AttachmentProvider.jobDirectory(context, id));
        }
    }

    static synchronized boolean claimForDelivery(Context context, ArrayList<Uri> expected) {
        if (expected.isEmpty() || !expected.equals(read(context))) return false;
        try {
            AttachmentProvider.markDelivered(context, expected);
        } catch (IOException failure) {
            return false;
        }
        if (settings(context).edit().remove(BATCH).commit()) return true;
        AttachmentFiles.unmarkDelivered(AttachmentProvider.jobDirectory(context, batchId(expected)));
        return false;
    }

    static synchronized boolean discard(Context context, ArrayList<Uri> expected) {
        if (expected.isEmpty() || !expected.equals(read(context))) return false;
        boolean deleted = AttachmentFiles.eraseJob(AttachmentProvider.jobDirectory(context, batchId(expected)));
        if (deleted) settings(context).edit().remove(BATCH).commit();
        AttachmentExpiry.reconcileAsync(context, null);
        return deleted;
    }

    static synchronized List<File> delivered(Context context) {
        List<File> jobs = AttachmentFiles.deliveredBatches(AttachmentProvider.root(context));
        String pending = batchId(read(context));
        jobs.removeIf(job -> job.getName().equals(pending));
        return jobs;
    }

    static synchronized int clearDelivered(Context context, List<File> snapshot) {
        int failed = AttachmentFiles.clearDelivered(AttachmentProvider.root(context), snapshot, batchId(read(context)));
        AttachmentExpiry.reconcileAsync(context, null);
        return failed;
    }

    private static String batchId(List<Uri> files) {
        return files.isEmpty() ? null : files.get(0).getPathSegments().get(0);
    }

    private static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("prepared_attachments", Context.MODE_PRIVATE);
    }
}
