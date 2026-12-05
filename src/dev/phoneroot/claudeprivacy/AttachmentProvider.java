package dev.phoneroot.claudeprivacy;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class AttachmentProvider extends ContentProvider {
    static final String AUTHORITY = "dev.phoneroot.claudeprivacy.media";
    @Override public boolean onCreate() {
        AttachmentExpiry.reconcileAsync(getContext(), null);
        return true;
    }

    static File newJob(Context context) throws IOException {
        File root = root(context);
        if (!root.isDirectory() && !root.mkdirs()) {
            throw new IOException("无法创建净化目录");
        }
        File job = new File(root, UUID.randomUUID().toString().replace("-", ""));
        if (!job.mkdir()) throw new IOException("无法创建净化任务");
        AttachmentExpiry.reconcile(context);
        return job;
    }

    static void eraseJob(File job) {
        AttachmentFiles.eraseJob(job);
    }

    static void markDelivered(Context context, List<Uri> uris) throws IOException {
        File job = null;
        for (Uri uri : uris) {
            File parent = resolve(context, uri).getParentFile();
            if (job != null && !job.equals(parent)) throw new IOException("Mixed handoff batches");
            job = parent;
        }
        if (job == null) throw new IOException("Empty handoff batch");
        AttachmentFiles.markDelivered(job);
    }

    static Uri forFile(File file) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY)
                .appendPath(file.getParentFile().getName()).appendPath(file.getName()).build();
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Read-only attachment");
        return ParcelFileDescriptor.open(resolveForRead(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] columns, String s, String[] a, String o) {
        File file;
        try {
            file = resolveForRead(uri);
        } catch (FileNotFoundException missing) {
            return null;
        }
        String[] projection = columns == null
                ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : columns;
        MatrixCursor row = new MatrixCursor(projection, 1);
        Object[] values = new Object[projection.length];
        for (int i = 0; i < projection.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(projection[i])) values[i] = file.getName();
            if (OpenableColumns.SIZE.equals(projection[i])) values[i] = file.length();
        }
        row.addRow(values);
        return row;
    }

    @Override public String getType(Uri uri) {
        List<String> path = uri.getPathSegments();
        if (path.size() != 2) return null;
        String name = path.get(1).toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        if (dot < 0) return null;
        switch (name.substring(dot + 1)) {
            case "jpg": return "image/jpeg";
            case "png": return "image/png";
            case "mp4": return "video/mp4";
            case "pdf": return "application/pdf";
            case "txt": return "text/plain";
            case "csv": return "text/csv";
            case "json": return "application/json";
            case "html": return "text/html";
            case "docx": return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            default: return null;
        }
    }

    static boolean allowsRead(Context context, Uri uri, String type) {
        if (!isCleanUri(uri) || type == null) return false;
        if (type.startsWith("image/")) return GuardSettings.get(context, GuardSettings.PHOTO);
        if (type.startsWith("video/")) {
            return GuardSettings.get(context, GuardSettings.VIDEO)
                    && (!GuardSettings.get(context, GuardSettings.VIDEO_MUTE)
                        || AttachmentFiles.isMutedVideo(uri.getLastPathSegment()));
        }
        return GuardSettings.get(context, GuardSettings.DOCUMENT);
    }

    private File resolveForRead(Uri uri) throws FileNotFoundException {
        if (!allowsRead(getContext(), uri, getType(uri))) {
            throw new FileNotFoundException("Attachment unavailable under current settings");
        }
        return resolve(getContext(), uri);
    }

    static File resolve(Context context, Uri uri) throws FileNotFoundException {
        if (!isCleanUri(uri)) throw new FileNotFoundException("Invalid attachment identifier");
        List<String> parts = uri.getPathSegments();
        File job = jobDirectory(context, parts.get(0));
        File file = new File(job, parts.get(1));
        if (!AttachmentFiles.readable(job, file, System.currentTimeMillis())) {
            throw new FileNotFoundException("Attachment expired");
        }
        return file;
    }

    static File jobDirectory(Context context, String id) {
        if (!AttachmentFiles.validJob(id)) throw new IllegalArgumentException("Invalid job");
        return new File(root(context), id);
    }

    static File root(Context context) { return new File(context.getFilesDir(), "clean_attachments"); }

    static boolean isCleanUri(Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme()) || !AUTHORITY.equals(uri.getAuthority())) {
            return false;
        }
        List<String> parts = uri.getPathSegments();
        return parts.size() == 2 && AttachmentFiles.validJob(parts.get(0))
                && AttachmentFiles.validCopy(parts.get(1));
    }

    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
}
