package dev.phoneroot.claudeprivacy;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ContentProvider;
import android.content.Intent;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Device-only instrumentation using bundled synthetic fixtures. */
public final class DeviceMediaProbe extends Instrumentation {
    private static final String FIXTURES = "content://dev.phoneroot.claudeprivacy.synthetic/";
    private boolean expiryOnly;
    private boolean attachmentReadOnly;
    private boolean documentsOnly;
    private boolean networkConfigOnly;
    private boolean telemetryOnly;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        attachmentReadOnly = arguments != null && "true".equals(arguments.getString("attachmentReadOnly"));
        expiryOnly = arguments != null && "true".equals(arguments.getString("expiryOnly"));
        documentsOnly = arguments != null && "true".equals(arguments.getString("documentsOnly"));
        networkConfigOnly = arguments != null && "true".equals(arguments.getString("networkConfigOnly"));
        telemetryOnly = arguments != null && "true".equals(arguments.getString("telemetryOnly"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        if (telemetryOnly) {
            runDatadogProbe(result);
            return;
        }
        if (networkConfigOnly) {
            runNetworkConfigProbe(result);
            return;
        }
        if (attachmentReadOnly) {
            runAttachmentReadProbe(result);
            return;
        }
        if (expiryOnly) {
            runExpiryProbe(result);
            return;
        }
        if (documentsOnly) {
            runDocumentProbe(result);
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

    private void runDatadogProbe(Bundle result) {
        String rum = "{\"type\":\"action\",\"session\":{\"id\":\"synthetic-session\"},"
                + "\"view\":{\"id\":\"synthetic-view\"},\"action\":{\"id\":[\"synthetic-action\"]},"
                + "\"usr\":{\"id\":\"synthetic-user\"},\"context\":{\"account\":{\"id\":\"ignore\"}}}\n"
                + "{\"type\":\"error\",\"session\":{\"id\":null}}";
        String spans = "{\"spans\":[{\"trace_id\":\"synthetic-trace\",\"span_id\":42,\"parent_id\":0}]}";
        boolean passed = DatadogEvidence.categories(rum.getBytes(StandardCharsets.UTF_8), true).equals(
                new java.util.HashSet<>(java.util.Arrays.asList(
                        "DD_ACTION_EVENT", "DD_ERROR_EVENT", "DD_SESSION", "DD_VIEW", "DD_ACTION", "DD_USER")))
                && DatadogEvidence.categories(spans.getBytes(StandardCharsets.UTF_8), false).equals(
                        new java.util.HashSet<>(java.util.Arrays.asList("DD_TRACE", "DD_SPAN", "DD_PARENT")))
                && DatadogEvidence.categories("{\"action\":{\"id\":[]}}".getBytes(StandardCharsets.UTF_8),
                        true).isEmpty()
                && DatadogEvidence.categories("{malformed".getBytes(StandardCharsets.UTF_8), true).equals(
                        java.util.Collections.singleton("DD_SCAN_INCOMPLETE"));
        result.putString("datadog_categories", passed ? "ok" : "failed");
        finish(passed ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    private void runNetworkConfigProbe(Bundle result) {
        boolean passed = false;
        try {
            Context target = getTargetContext();
            Class<?> settings = target.getClassLoader().loadClass("dev.phoneroot.claudeprivacy.GuardSettings");
            java.lang.reflect.Method config = settings.getDeclaredMethod("config", Context.class);
            config.setAccessible(true);
            Bundle wire = (Bundle) config.invoke(null, target);
            String[] keys = {"datadog", "sentry", "segment", "first_party_events",
                    "firebase_install", "firebase_push", "push_binding"};
            for (String key : keys) {
                if (!wire.containsKey(key)) throw new IOException("Missing wire key: " + key);
                result.putBoolean(key, wire.getBoolean(key));
            }
            passed = wire.size() == keys.length;
        } catch (Exception failure) {
            result.putString("wireFailure", failure.getClass().getSimpleName());
        }
        finish(passed ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    private void runAttachmentReadProbe(Bundle result) {
        Context target = getTargetContext();
        String id = UUID.randomUUID().toString().replace("-", "");
        File root = new File(target.getFilesDir(), "clean_attachments");
        File batch = new File(root, id);
        String[] names = {"Photo-1.jpg", "Video-2.mp4", "SilentVideo-3.mp4", "Document-4.pdf"};
        String[] keys = {"photo", "video", "document", "video_mute"};
        boolean[] saved = new boolean[keys.length];
        java.lang.reflect.Method set = null;
        boolean passed = false;
        Uri[] uris = new Uri[names.length];
        try {
            Class<?> settings = target.getClassLoader().loadClass("dev.phoneroot.claudeprivacy.GuardSettings");
            java.lang.reflect.Method get = settings.getDeclaredMethod("get", Context.class, String.class);
            get.setAccessible(true);
            for (int i = 0; i < keys.length; i++) saved[i] = (boolean) get.invoke(null, target, keys[i]);
            set = settings.getDeclaredMethod("set", Context.class, String.class, boolean.class);
            set.setAccessible(true);
            if ((!root.isDirectory() && !root.mkdirs()) || !batch.mkdir()) throw new IOException("Fixture batch unavailable");
            for (String name : names) Files.write(new File(batch, name).toPath(), new byte[]{42});
            Class<?> provider = target.getClassLoader().loadClass("dev.phoneroot.claudeprivacy.AttachmentProvider");
            java.lang.reflect.Method mark = provider.getDeclaredMethod("markDelivered", Context.class, java.util.List.class);
            mark.setAccessible(true);
            for (int i = 0; i < uris.length; i++) {
                uris[i] = Uri.parse("content://dev.phoneroot.claudeprivacy.media/" + id + "/" + names[i]);
            }
            mark.invoke(null, target, java.util.Arrays.asList(uris));
            for (int i = 0; i < keys.length; i++) {
                if (!(boolean) set.invoke(null, target, keys[i], i != 3)) throw new IOException("Fixture setting failed");
            }
            checkAttachmentReads(target.getContentResolver(), uris, true, true, true, true);
            checkGrantedAttachmentReads(target, uris, false, false, false, false);
            for (Uri uri : uris) {
                target.grantUriPermission("dev.phoneroot.claudeprivacy.test", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            checkGrantedAttachmentReads(target, uris, true, true, true, true);
            int[][] denied = {{0}, {1, 2}, {3}, {1}};
            for (int i = 0; i < keys.length; i++) {
                boolean[] expected = {true, true, true, true};
                for (int index : denied[i]) expected[index] = false;
                if (!(boolean) set.invoke(null, target, keys[i], i == 3)) throw new IOException("Fixture setting failed");
                checkAttachmentReads(target.getContentResolver(), uris, expected);
                checkGrantedAttachmentReads(target, uris, expected);
                if (!(boolean) set.invoke(null, target, keys[i], i != 3)) throw new IOException("Fixture reset failed");
                checkGrantedAttachmentReads(target, uris, true, true, true, true);
            }
            for (Uri uri : uris) target.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            checkGrantedAttachmentReads(target, uris, false, false, false, false);
            result.putString("crossUidAttachmentReadPolicy", "no grant, granted, switched, restored, revoked");
            result.putString("attachmentReadPolicy", "all four switches enforced on delivered URIs");
            passed = true;
        } catch (Exception failure) {
            result.putString("attachmentReadFailure", failure.getClass().getSimpleName() + ": " + failure.getMessage());
        } finally {
            for (Uri uri : uris) {
                if (uri != null) target.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            if (set != null) {
                for (int i = 0; i < keys.length; i++) {
                    try {
                        passed &= (boolean) set.invoke(null, target, keys[i], saved[i]);
                    } catch (Exception failure) {
                        passed = false;
                    }
                }
            }
            for (String name : names) new File(batch, name).delete();
            new File(new File(root, ".delivered"), id).delete();
            batch.delete();
            finish(passed ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
        }
    }

    private static void checkGrantedAttachmentReads(Context target, Uri[] uris, boolean... expected)
            throws Exception {
        CountDownLatch response = new CountDownLatch(1);
        int[] result = {0};
        Intent request = new Intent("dev.phoneroot.claudeprivacy.test.CHECK_ATTACHMENT");
        request.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        request.setClassName("dev.phoneroot.claudeprivacy.test", AttachmentGrantReceiver.class.getName());
        request.putExtra("uris", uris);
        request.putExtra("expected", expected);
        request.putExtra("sourceUid", android.os.Process.myUid());
        request.putExtra("reply", new ResultReceiver(new Handler(Looper.getMainLooper())) {
            @Override protected void onReceiveResult(int code, Bundle data) {
                result[0] = code;
                response.countDown();
            }
        });
        target.startActivity(request);
        if (!response.await(8, TimeUnit.SECONDS) || result[0] != Activity.RESULT_OK) {
            throw new IOException("Cross-UID attachment check failed with result " + result[0]);
        }
    }

    static void checkAttachmentReads(ContentResolver resolver, Uri[] uris, boolean... expected)
            throws IOException {
        for (int i = 0; i < uris.length; i++) {
            boolean readable;
            try (InputStream stream = resolver.openInputStream(uris[i])) {
                readable = stream != null && stream.read() == 42;
            } catch (FileNotFoundException | SecurityException denied) {
                readable = false;
            }
            boolean metadata;
            try (android.database.Cursor row = resolver.query(uris[i], null, null, null, null)) {
                metadata = row != null && row.moveToFirst();
            } catch (SecurityException denied) {
                metadata = false;
            }
            if (readable != expected[i] || metadata != expected[i]) {
                throw new IOException("Delivered attachment policy mismatch at fixture index " + i);
            }
        }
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

    private void runDocumentProbe(Bundle result) {
        File directory = new File(getTargetContext().getCacheDir(), "synthetic-document-" + UUID.randomUUID());
        File input = new File(directory, "synthetic-input.pdf");
        File output = new File(directory, "synthetic-output.pdf");
        File word = new File(directory, "synthetic-input.docx");
        File text = new File(directory, "synthetic-output.txt");
        boolean passed = false;
        try {
            if (!directory.mkdir()) throw new IOException("Could not isolate the PDF fixture");
            Files.write(input.toPath(), syntheticPdf());
            int originalInk = countPdfInk(input);
            Class<?> sanitizer = getTargetContext().getClassLoader().loadClass(
                    "dev.phoneroot.claudeprivacy.DocumentSanitizer");
            java.lang.reflect.Method sanitize = sanitizer.getDeclaredMethod(
                    "sanitize", File.class, File.class, String.class);
            sanitize.setAccessible(true);
            sanitize.invoke(null, input, output, ".pdf");
            String rewritten = new String(Files.readAllBytes(output.toPath()), StandardCharsets.ISO_8859_1);
            if (rewritten.contains("PRIVATE_SYNTHETIC_AUTHOR")
                    || rewritten.contains("D:19991231235900") || rewritten.contains("urn:private-synthetic-link")
                    || rewritten.contains("SYNTHETIC PDF VISIBLE")) {
                throw new IOException("Source document objects survived rasterization");
            }
            int rewrittenInk = countPdfInk(output);
            if (originalInk < 40 || rewrittenInk < originalInk / 2 || rewrittenInk > originalInk * 2) {
                throw new IOException("PDF page image was lost");
            }
            result.putString("rasterPdf", "one usable rendered page, source author/date/link/text objects absent");
            try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(
                    new java.io.FileOutputStream(word))) {
                writeZipEntry(zip, "[Content_Types].xml", "<Types/>");
                writeZipEntry(zip, "word/document.xml",
                        "<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'>"
                        + "<w:body><w:p><w:r><w:t>Synthetic visible body</w:t></w:r>"
                        + "<w:del><w:r><w:delText>REMOVED_REVISION</w:delText></w:r></w:del>"
                        + "</w:p></w:body></w:document>");
                writeZipEntry(zip, "docProps/core.xml", "PRIVATE_AUTHOR");
                writeZipEntry(zip, "word/comments.xml", "PRIVATE_COMMENT");
            }
            sanitize.invoke(null, word, text, ".docx");
            if (!"Synthetic visible body\n".equals(new String(Files.readAllBytes(text.toPath()),
                    StandardCharsets.UTF_8))) throw new IOException("DOCX projection included non-body data");
            result.putString("docxProjection", "visible body only; source author, comment and revision absent");
            passed = true;
        } catch (Exception failure) {
            Throwable cause = failure.getCause() == null ? failure : failure.getCause();
            result.putString("documentFailure", cause.getClass().getSimpleName() + ": " + cause.getMessage());
        } finally {
            input.delete();
            output.delete();
            word.delete();
            text.delete();
            directory.delete();
            finish(passed ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
        }
    }

    private static void writeZipEntry(java.util.zip.ZipOutputStream zip, String name, String content)
            throws IOException {
        zip.putNextEntry(new java.util.zip.ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static byte[] syntheticPdf() throws IOException {
        String ink = "BT /F1 17 Tf 10 50 Td (SYNTHETIC PDF VISIBLE) Tj ET\n";
        String[] objects = {
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 200 120] /Contents 4 0 R "
                    + "/Resources << /Font << /F1 5 0 R >> >> /Annots [7 0 R] >>",
            "<< /Length " + ink.length() + " >>\nstream\n" + ink + "endstream",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
            "<< /Author (PRIVATE_SYNTHETIC_AUTHOR) /CreationDate (D:19991231235900) >>",
            "<< /Type /Annot /Subtype /Link /Rect [10 5 40 20] /Border [0 0 0] "
                    + "/A << /S /URI /URI (urn:private-synthetic-link) >> >>"
        };
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        writeAscii(bytes, "%PDF-1.4\n");
        int[] offsets = new int[objects.length];
        for (int i = 0; i < objects.length; i++) {
            offsets[i] = bytes.size();
            writeAscii(bytes, (i + 1) + " 0 obj\n" + objects[i] + "\nendobj\n");
        }
        int xref = bytes.size();
        writeAscii(bytes, "xref\n0 " + (objects.length + 1) + "\n0000000000 65535 f \n");
        for (int offset : offsets) writeAscii(bytes, String.format(Locale.ROOT, "%010d 00000 n \n", offset));
        writeAscii(bytes, "trailer\n<< /Size " + (objects.length + 1) + " /Root 1 0 R /Info 6 0 R >>"
                + "\nstartxref\n" + xref + "\n%%EOF\n");
        return bytes.toByteArray();
    }

    private static void writeAscii(ByteArrayOutputStream bytes, String value) throws IOException {
        bytes.write(value.getBytes(StandardCharsets.US_ASCII));
    }

    private static int countPdfInk(File file) throws IOException {
        try (ParcelFileDescriptor input = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(input)) {
            if (renderer.getPageCount() != 1) throw new IOException("Unexpected page count");
            try (PdfRenderer.Page page = renderer.openPage(0)) {
                if (page.getWidth() != 200 || page.getHeight() != 120) throw new IOException("Page bounds changed");
                Bitmap bitmap = Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888);
                try {
                    bitmap.eraseColor(Color.WHITE);
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    int ink = 0;
                    for (int y = 0; y < 120; y++) {
                        for (int x = 0; x < 200; x++) {
                            int pixel = bitmap.getPixel(x, y);
                            if (Color.alpha(pixel) > 240 && Color.red(pixel) < 140) ink++;
                        }
                    }
                    return ink;
                } finally {
                    bitmap.recycle();
                }
            }
        }
    }

    private void runPhoto(File directory) throws ReflectiveOperationException, IOException {
        MediaSanitizer.Result photo = MediaSanitizer.sanitize(fixtureContext(directory),
                Uri.parse(FIXTURES + "photo"), "image/jpeg", directory);
        save(photo.file, new File(directory, "clean-photo.jpg"));
    }

    private void runVideo(File directory) throws ReflectiveOperationException, IOException {
        Context fixture = fixtureContext(directory);
        Uri input = Uri.parse(FIXTURES + "video");
        File video = VideoSanitizer.sanitize(fixture, input, directory);
        verifyVideoTracks(video, 1);
        save(video, new File(directory, "clean-video.mp4"));
        File muted = VideoSanitizer.sanitize(fixture, input, directory, true);
        verifyVideoTracks(muted, 0);
        save(muted, new File(directory, "clean-silent-video.mp4"));
    }

    private static void verifyVideoTracks(File file, int expectedAudio) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(file.getPath());
            int pictures = 0;
            int audio = 0;
            for (int index = 0; index < extractor.getTrackCount(); index++) {
                String mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME);
                if ("video/avc".equals(mime)) pictures++;
                if ("audio/mp4a-latm".equals(mime)) audio++;
            }
            if (pictures != 1 || audio != expectedAudio || extractor.getTrackCount() != 1 + expectedAudio) {
                throw new IOException("Unexpected reconstructed video tracks");
            }
        } finally {
            extractor.release();
        }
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
