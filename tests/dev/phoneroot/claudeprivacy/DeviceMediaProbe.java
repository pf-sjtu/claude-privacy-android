package dev.phoneroot.claudeprivacy;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.UUID;

/** Device-only instrumentation using bundled synthetic fixtures. */
public final class DeviceMediaProbe extends Instrumentation {
    private static final String FIXTURES = "content://dev.phoneroot.claudeprivacy.synthetic/";
    private boolean expiryOnly;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        expiryOnly = arguments != null && "true".equals(arguments.getString("expiryOnly"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        if (expiryOnly) {
            runExpiryProbe(result);
            return;
        }
        File directory = new File(getTargetContext().getCacheDir(), "synthetic-media-test");
        try {
            if (!directory.isDirectory() && !directory.mkdir()) throw new IOException("Missing test directory");
            runPhoto(directory);
            result.putString("photo", "ok");
        } catch (Exception failure) {
            result.putString("photo", failure.getClass().getSimpleName() + ": " + failure.getMessage());
        }
        try {
            runVideo(directory);
            result.putString("video", "ok");
        } catch (Exception failure) {
            result.putString("video", failure.getClass().getSimpleName() + ": " + failure.getMessage());
        }
        boolean passed = "ok".equals(result.getString("photo")) && "ok".equals(result.getString("video"));
        finish(passed ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    private void runExpiryProbe(Bundle result) {
        Context target = getTargetContext();
        File root = new File(target.getFilesDir(), "clean_attachments");
        String id = UUID.randomUUID().toString().replace("-", "");
        File batch = new File(root, id);
        File copy = new File(batch, "Document-1.pdf");
        boolean passed = false;
        try {
            if (!root.isDirectory() && !root.mkdirs()) throw new IOException("Missing attachment directory");
            if (!batch.mkdir()) throw new IOException("Could not isolate expiry fixture");
            Files.write(copy.toPath(), new byte[]{42});
            Uri uri = Uri.parse("content://dev.phoneroot.claudeprivacy.media/" + id + "/" + copy.getName());
            try (InputStream stream = target.getContentResolver().openInputStream(uri)) {
                if (stream == null || stream.read() != 42) throw new IOException("Fresh URI is unreadable");
            }
            result.putString("uriBeforeExpiry", "readable");

            // Change the isolated directory timestamp only. Keep the system clock unchanged.
            long ttl = 24 * 60 * 60 * 1_000L;
            if (!batch.setLastModified(System.currentTimeMillis() - ttl + 4_000L)) {
                throw new IOException("Could not set synthetic batch deadline");
            }
            long deadline = batch.lastModified() + ttl;
            Class<?> expiry = target.getClassLoader().loadClass("dev.phoneroot.claudeprivacy.AttachmentExpiry");
            java.lang.reflect.Method reconcile = expiry.getDeclaredMethod("reconcile", Context.class);
            reconcile.setAccessible(true);
            reconcile.invoke(null, target);
            SystemClock.sleep(Math.max(0, deadline - System.currentTimeMillis()) + 20);

            try (InputStream unexpected = target.getContentResolver().openInputStream(uri)) {
                throw new IOException("Expired URI is still readable");
            } catch (FileNotFoundException expected) {
                result.putString("uriAfterExpiry", "denied");
            }
            long waitUntil = SystemClock.elapsedRealtime() + 25_000L;
            while (batch.exists() && SystemClock.elapsedRealtime() < waitUntil) {
                SystemClock.sleep(250);
            }
            if (copy.exists() || batch.exists()) throw new IOException("Expiry alarm not delivered within observation window");
            result.putString("expiredCopyOnDisk", "removed by scheduled maintenance");
            passed = true;
        } catch (Exception failure) {
            result.putString("expiryFailure", failure.getClass().getSimpleName() + ": " + failure.getMessage());
        } finally {
            copy.delete();
            batch.delete();
            finish(passed ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
        }
    }

    private void runPhoto(File directory) throws ReflectiveOperationException, IOException {
        MediaSanitizer.Result photo = MediaSanitizer.sanitize(fixtureContext(directory),
                Uri.parse(FIXTURES + "photo"), "image/jpeg", directory);
        save(photo.file, new File(directory, "clean-photo.jpg"));
    }

    private void runVideo(File directory) throws ReflectiveOperationException, IOException {
        File video = VideoSanitizer.sanitize(fixtureContext(directory), Uri.parse(FIXTURES + "video"), directory);
        save(video, new File(directory, "clean-video.mp4"));
    }

    private Context fixtureContext(File directory) throws ReflectiveOperationException {
        ContentProvider provider = new SyntheticMediaProvider(getContext().getAssets(), directory);
        ContentResolver resolver = (ContentResolver) ContentResolver.class
                .getMethod("wrap", ContentProvider.class).invoke(null, provider);
        return new ContextWrapper(getTargetContext()) {
            @Override public ContentResolver getContentResolver() { return resolver; }
        };
    }

    private static void save(File result, File destination) throws IOException {
        if (!result.renameTo(destination)) throw new IOException("Could not finalize fixture");
    }
}
