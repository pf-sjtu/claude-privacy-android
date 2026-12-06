package dev.phoneroot.claudeprivacy;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.Process;
import android.os.ResultReceiver;

import java.io.IOException;

/** Exercises normal ContentResolver access from the separately installed test UID. */
public final class AttachmentGrantReceiver extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent intent = getIntent();
        ResultReceiver reply = intent.getParcelableExtra("reply");
        try {
            if (reply != null) reply.send(check(intent), null);
        } finally {
            finish();
        }
    }

    private int check(Intent intent) {
        if (!"dev.phoneroot.claudeprivacy.test.CHECK_ATTACHMENT".equals(intent.getAction())) return 3;
        int sourceUid = intent.getIntExtra("sourceUid", -1);
        Parcelable[] values = intent.getParcelableArrayExtra("uris");
        boolean[] expected = intent.getBooleanArrayExtra("expected");
        if (sourceUid < 0 || sourceUid == Process.myUid() || values == null || values.length != 4
                || expected == null || expected.length != values.length) return 4;
        Uri[] uris = new Uri[values.length];
        for (int i = 0; i < values.length; i++) {
            if (!(values[i] instanceof Uri)) return 5;
            uris[i] = (Uri) values[i];
            if (!"content".equals(uris[i].getScheme())
                    || !"dev.phoneroot.claudeprivacy.media".equals(uris[i].getAuthority())) return 5;
        }
        try {
            DeviceMediaProbe.checkAttachmentReads(getContentResolver(), uris, expected);
            return RESULT_OK;
        } catch (IOException failure) {
            return 2;
        }
    }
}
