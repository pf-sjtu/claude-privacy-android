package dev.phoneroot.claudeprivacy;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import android.util.Log;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Test-only Storage Access Framework provider. It never opens shared storage. */
public final class FixtureDocumentsProvider extends DocumentsProvider {
    private static final String ROOT = "fixtures";
    private static final String TITLE = "Claude Privacy QA";
    private static final String[] ROOT_COLUMNS = {
        Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE,
        Root.COLUMN_FLAGS, Root.COLUMN_MIME_TYPES
    };
    private static final String[] DOCUMENT_COLUMNS = {
        Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS, Document.COLUMN_SIZE
    };
    private static final String[] FIXTURES = {
        "privacy-fixture-document.pdf", "privacy-fixture-photo.jpg", "privacy-fixture-video.mp4"
    };

    @Override public boolean onCreate() { return true; }

    @Override public Cursor queryRoots(String[] projection) {
        MatrixCursor cursor = cursor(projection, ROOT_COLUMNS);
        cursor.newRow().add(Root.COLUMN_ROOT_ID, ROOT).add(Root.COLUMN_DOCUMENT_ID, ROOT)
                .add(Root.COLUMN_TITLE, TITLE).add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY)
                .add(Root.COLUMN_MIME_TYPES, "application/pdf\nimage/jpeg\nvideo/mp4");
        return cursor;
    }

    @Override public Cursor queryDocument(String id, String[] projection)
            throws FileNotFoundException {
        MatrixCursor cursor = cursor(projection, DOCUMENT_COLUMNS);
        append(cursor, id);
        return cursor;
    }

    @Override public Cursor queryChildDocuments(String parent, String[] projection, String order)
            throws FileNotFoundException {
        if (!ROOT.equals(parent)) throw new FileNotFoundException("Unknown fixture folder");
        MatrixCursor cursor = cursor(projection, DOCUMENT_COLUMNS);
        for (String fixture : FIXTURES) append(cursor, fixture);
        Log.i("ClaudePrivacyQA", "fixture folder listed");
        return cursor;
    }

    @Override public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal signal)
            throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Read-only fixtures");
        if (signal != null) signal.throwIfCanceled();
        File file = fixture(id);
        Log.i("ClaudePrivacyQA", "fixture opened: " + mime(id));
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    private void append(MatrixCursor cursor, String id) throws FileNotFoundException {
        boolean root = ROOT.equals(id);
        long size = root ? 0 : fixture(id).length();
        cursor.newRow().add(Document.COLUMN_DOCUMENT_ID, id)
                .add(Document.COLUMN_DISPLAY_NAME, root ? TITLE : id)
                .add(Document.COLUMN_MIME_TYPE, root ? Document.MIME_TYPE_DIR : mime(id))
                .add(Document.COLUMN_FLAGS, 0).add(Document.COLUMN_SIZE, size);
    }

    private synchronized File fixture(String id) throws FileNotFoundException {
        mime(id);
        File file = new File(getContext().getCacheDir(), id);
        if (file.isFile() && file.length() > 0) return file;
        try (InputStream input = getContext().getAssets().open(id);
             FileOutputStream output = new FileOutputStream(file)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        } catch (IOException failure) {
            file.delete();
            throw new FileNotFoundException("Could not read bundled fixture");
        }
        return file;
    }

    private static MatrixCursor cursor(String[] projection, String[] defaults) {
        return new MatrixCursor(projection == null ? defaults : projection);
    }

    private static String mime(String id) throws FileNotFoundException {
        if (FIXTURES[0].equals(id)) return "application/pdf";
        if (FIXTURES[1].equals(id)) return "image/jpeg";
        if (FIXTURES[2].equals(id)) return "video/mp4";
        throw new FileNotFoundException("Unknown fixture");
    }
}
