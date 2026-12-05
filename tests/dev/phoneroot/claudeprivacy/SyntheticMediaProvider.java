package dev.phoneroot.claudeprivacy;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.res.AssetManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Test-only provider for two bundled synthetic assets. */
public final class SyntheticMediaProvider extends ContentProvider {
    private final AssetManager assets;
    private final File directory;

    SyntheticMediaProvider(AssetManager assets, File directory) {
        this.assets = assets;
        this.directory = directory;
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) {
        if ("/photo".equals(uri.getPath())) return "image/jpeg";
        if ("/video".equals(uri.getPath())) return "video/mp4";
        return null;
    }

    @Override public synchronized ParcelFileDescriptor openFile(Uri uri, String mode)
            throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Read-only synthetic fixture");
        String asset;
        if ("/photo".equals(uri.getPath())) asset = "privacy-fixture-photo.jpg";
        else if ("/video".equals(uri.getPath())) asset = "privacy-fixture-video.mp4";
        else throw new FileNotFoundException("Unknown fixture");
        File fixture = new File(directory, asset);
        try (InputStream input = assets.open(asset);
             FileOutputStream output = new FileOutputStream(fixture)) {
            byte[] bytes = new byte[16384];
            int count;
            while ((count = input.read(bytes)) != -1) output.write(bytes, 0, count);
        } catch (IOException failure) {
            throw new FileNotFoundException("Synthetic fixture copy failed");
        }
        return ParcelFileDescriptor.open(fixture, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
}
