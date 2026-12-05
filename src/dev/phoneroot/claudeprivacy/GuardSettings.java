package dev.phoneroot.claudeprivacy;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;

final class GuardSettings {
    static final String APP = "com.anthropic.claude";
    static final String OWN = "dev.phoneroot.claudeprivacy";
    static final String PHOTO = "photo";
    static final String VIDEO = "video";
    static final String DOCUMENT = "document";
    static final String DATADOG = "datadog";
    static final String SENTRY = "sentry";
    static final String SEGMENT = "segment";
    static final String FIRST_PARTY = "first_party_events";
    static final String FIREBASE = "firebase_registrations";
    static final String FIREBASE_INSTALL = "firebase_install";
    static final String FIREBASE_PUSH = "firebase_push";
    static final String CHECK_ONLY = "check_only";
    static final String REJECT_CAPTURE = "reject_capture";

    private GuardSettings() {}

    static boolean get(Context context, String key) {
        SharedPreferences prefs = preferences(context);
        if (FIREBASE_INSTALL.equals(key) || FIREBASE_PUSH.equals(key)) {
            return prefs.getBoolean(key, prefs.getBoolean(FIREBASE, false));
        }
        return prefs.getBoolean(key, !FIREBASE.equals(key));
    }

    static boolean set(Context context, String key, boolean value) {
        return preferences(context).edit().putBoolean(key, value).commit();
    }

    static Bundle config(Context context) {
        Bundle config = new Bundle();
        config.putBoolean(DATADOG, get(context, DATADOG));
        return config;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("privacy_controls", Context.MODE_PRIVATE);
    }
}
