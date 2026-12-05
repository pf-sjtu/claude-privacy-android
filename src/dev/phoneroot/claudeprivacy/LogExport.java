package dev.phoneroot.claudeprivacy;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

final class LogExport {
    static final String DIRECTORY = "Download/ClaudePrivacy/";

    private LogExport() {}

    static String save(Context context, List<PrivacyLog.Entry> entries) throws IOException {
        SimpleDateFormat names = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT);
        String name = "ClaudePrivacy-" + names.format(new Date()) + ".tsv";
        ContentResolver resolver = context.getContentResolver();
        ContentValues metadata = new ContentValues();
        metadata.put("_display_name", name);
        metadata.put("mime_type", "text/tab-separated-values");
        metadata.put("relative_path", DIRECTORY);
        metadata.put("is_pending", 1);
        Uri target = resolver.insert(Uri.parse("content://media/external_primary/downloads"), metadata);
        if (target == null) throw new IOException("Downloads provider unavailable");
        boolean completed = false;
        try {
            OutputStream stream = resolver.openOutputStream(target);
            if (stream == null) throw new IOException("Could not open export");
            try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(
                    stream, StandardCharsets.UTF_8))) {
                writer.write("time\tclaude_version_code\tevent\toutcome\tstatus\tstage\tevidence\n");
                SimpleDateFormat times = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.ROOT);
                for (PrivacyLog.Entry row : entries) {
                    writer.write(times.format(new Date(row.timestampMillis)) + "\t"
                            + (row.claudeVersion > 0 ? Long.toString(row.claudeVersion) : "") + "\t"
                            + row.kind.name() + "\t" + row.outcome.name() + "\t"
                            + PrivacyLog.status(row.kind, row.outcome).name() + "\t" + row.kind.layer()
                            + "\t" + PrivacyLog.evidence(row.kind, row.outcome) + "\n");
                }
            }
            ContentValues ready = new ContentValues();
            ready.put("is_pending", 0);
            if (resolver.update(target, ready, null, null) != 1) throw new IOException("Could not publish export");
            completed = true;
            return DIRECTORY + name;
        } finally {
            if (!completed) resolver.delete(target, null, null);
        }
    }
}
