package dev.phoneroot.claudeprivacy;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;

/** Shares only the bundled fixture requested by the device test. */
public final class FixtureShareActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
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
            name = "privacy-fixture-document.pdf";
            mime = "application/pdf";
        } else {
            finish();
            return;
        }
        Uri uri = DocumentsContract.buildDocumentUri(
                "dev.phoneroot.claudeprivacy.test.documents", name);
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
}
