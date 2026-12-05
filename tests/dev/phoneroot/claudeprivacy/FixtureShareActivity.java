package dev.phoneroot.claudeprivacy;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;

/** Shares only the bundled fixture requested by the device test. */
public final class FixtureShareActivity extends Activity {
    private static final String CONTROL = "dev.phoneroot.claudeprivacy.test.SYSTEM_PICKER";
    private static final String AUTHORITY = "dev.phoneroot.claudeprivacy.test.documents";
    private static final String PDF = "privacy-fixture-document.pdf";
    private static final int CONTROL_REQUEST = 62;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (CONTROL.equals(getIntent().getAction())) {
            if (state == null) {
                Intent request = new Intent(getIntent().getBooleanExtra("getContent", false)
                        ? Intent.ACTION_GET_CONTENT : Intent.ACTION_OPEN_DOCUMENT)
                        .setPackage("com.android.documentsui")
                        .setType("application/pdf")
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                request.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, getIntent().getBooleanExtra("multiple", false));
                startActivityForResult(request, CONTROL_REQUEST);
            }
            return;
        }
        boolean picker = Intent.ACTION_GET_CONTENT.equals(getIntent().getAction());
        String fixture = picker ? "pdf" : getIntent().getStringExtra("fixture");
        String name;
        String mime;
        if ("photo".equals(fixture)) {
            name = "privacy-fixture-photo.jpg";
            mime = "image/jpeg";
        } else if ("video".equals(fixture)) {
            name = "privacy-fixture-video.mp4";
            mime = "video/mp4";
        } else if ("pdf".equals(fixture)) {
            name = PDF;
            mime = "application/pdf";
        } else {
            finish();
            return;
        }
        Uri uri = DocumentsContract.buildDocumentUri(AUTHORITY, name);
        if (picker) {
            Intent result = new Intent().setDataAndType(uri, mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            result.setClipData(ClipData.newRawUri("Synthetic fixture", uri));
            setResult(RESULT_OK, result);
            finish();
            return;
        }
        Intent share = new Intent(Intent.ACTION_SEND).setType(mime)
                .setClassName("dev.phoneroot.claudeprivacy", "dev.phoneroot.claudeprivacy.ImportAttachments")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .putExtra(Intent.EXTRA_STREAM, uri);
        share.setClipData(ClipData.newRawUri("Synthetic fixture", uri));
        startActivity(share);
        finish();
    }

    @Override protected void onActivityResult(int requestCode, int result, Intent data) {
        super.onActivityResult(requestCode, result, data);
        if (requestCode != CONTROL_REQUEST) return;
        Uri uri = data == null ? null : data.getData();
        if (uri == null && data != null && data.getClipData() != null
                && data.getClipData().getItemCount() == 1) {
            uri = data.getClipData().getItemAt(0).getUri();
        }
        Uri expected = DocumentsContract.buildDocumentUri(AUTHORITY, PDF);
        String outcome = "cancelled";
        if (result == RESULT_OK) {
            outcome = "unexpected URI";
            if (expected.equals(uri)) {
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    outcome = input != null && input.read() == '%' && input.read() == 'P'
                            && input.read() == 'D' && input.read() == 'F'
                            ? "synthetic PDF opened" : "synthetic PDF header missing";
                } catch (IOException | SecurityException failure) {
                    outcome = "synthetic PDF unreadable";
                }
            }
        }
        Log.i("ClaudePrivacyQA", "system picker: " + outcome);
        finish();
    }
}
