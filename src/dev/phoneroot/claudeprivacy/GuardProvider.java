package dev.phoneroot.claudeprivacy;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;

import java.util.HashMap;
import java.util.Map;

public final class GuardProvider extends ContentProvider {
    static final Uri URI = Uri.parse("content://dev.phoneroot.claudeprivacy.control");
    private final Map<String, Long> lastEvent = new HashMap<>();

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Context context = getContext();
        enforceClaude(context);
        if ("configuration".equals(method)) {
            return GuardSettings.config(context);
        }
        if ("coverage".equals(method) && extras != null) {
            long identity = Binder.clearCallingIdentity();
            try {
                HookCoverage.save(context, extras, PrivacyLog.installedVersion(context),
                        (int) PrivacyLog.packageVersion(context, GuardSettings.OWN));
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
            return new Bundle();
        }
        if ("event".equals(method) && extras != null) {
            PrivacyLog.Kind kind = PrivacyLog.Kind.valueOf(extras.getString("kind", ""));
            PrivacyLog.Outcome outcome = PrivacyLog.Outcome.valueOf(extras.getString("outcome", ""));
            if (!allowed(kind, outcome)) throw new SecurityException("Unsupported event");
            String key = kind.name() + outcome.name();
            synchronized (lastEvent) {
                long now = android.os.SystemClock.elapsedRealtime();
                Long previous = lastEvent.get(key);
                if (previous != null && now - previous < 2_000) {
                    return new Bundle();
                }
                lastEvent.put(key, now);
            }
            long identity = Binder.clearCallingIdentity();
            try (PrivacyLog log = new PrivacyLog(context)) {
                log.add(kind, outcome);
                if (kind == PrivacyLog.Kind.MODULE && outcome == PrivacyLog.Outcome.ENABLED) {
                    recordVersionChange(context, log);
                }
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
            return new Bundle();
        }
        throw new SecurityException("Unsupported request");
    }

    private static boolean allowed(PrivacyLog.Kind kind, PrivacyLog.Outcome outcome) {
        if (PrivacyLog.isFirstPartyEvidence(kind) || PrivacyLog.isSentryEvidence(kind)
                || PrivacyLog.isDatadogEvidence(kind)) {
            return outcome == PrivacyLog.Outcome.OBSERVED || outcome == PrivacyLog.Outcome.BLOCKED;
        }
        switch (kind) {
            case MODULE:
                return outcome == PrivacyLog.Outcome.ENABLED || outcome == PrivacyLog.Outcome.FOREGROUND
                        || outcome == PrivacyLog.Outcome.BACKGROUND;
            case MEDIA_ACCESS:
                return outcome == PrivacyLog.Outcome.ENABLED || outcome == PrivacyLog.Outcome.BLOCKED
                        || outcome == PrivacyLog.Outcome.FAILED;
            case DIAGNOSTIC:
                if (outcome == PrivacyLog.Outcome.BLOCKED) return true;
                return outcome == PrivacyLog.Outcome.OBSERVED;
            case COVERAGE: case ANDROID_ID: case NETWORK_INTERFACE: case SIM: case APP_LIST:
            case SIFT: case FIRST_PARTY: case FIRST_PARTY_EVENT: case SIFT_REQUEST:
            case SIFT_ID: case SIFT_RADIO: case SIFT_BUILD: case SIFT_ADDRESSES: case SIFT_APPS:
            case SIFT_BATCH: case SIFT_BATCH_ID: case SIFT_BATCH_RADIO: case SIFT_BATCH_BUILD:
            case SIFT_BATCH_ADDRESSES: case SIFT_BATCH_APPS: case SIFT_BATCH_APPS_EMPTY: case FID_CREATE: case FID_REFRESH:
            case FCM_TOPIC: case FCM_TOKEN: case FCM_TOKEN_CACHE_PATH: case FCM_TOKEN_REFRESH_PATH:
            case FCM_TOKEN_FAILED: case FCM_NEW_TOKEN_CALLBACK: case FCM_MESSAGE_RECEIVED:
            case PUSH_BINDING_BUILD: case PUSH_BINDING_SERIALIZED: case PUSH_BINDING_PROTOCOL:
            case PUSH_BINDING_HTTP_2XX:
            case PUSH_BINDING_HTTP_OTHER:
            case SIFT_BODY_ENCODED: case SIFT_BODY_LINKED: case SIFT_DIRECT_POST: case SIFT_HTTP_2XX: case SIFT_HTTP_OTHER:
            case SIFT_HTTP_ADDRESSES: case SIFT_HTTP_BUILD: case SIFT_HTTP_ID: case SIFT_HTTP_RADIO:
            case SIFT_HTTP_APPS: case SIFT_SDK_SUBMIT: case SIFT_SDK_NO_STATUS: case SIFT_SDK_HTTP_2XX:
            case SIFT_SDK_HTTP_OTHER: case SIFT_SDK_HTTP_ADDRESSES: case SIFT_SDK_HTTP_BUILD:
            case SIFT_SDK_HTTP_ID: case SIFT_SDK_HTTP_RADIO: case SIFT_SDK_HTTP_APPS:
                return outcome == PrivacyLog.Outcome.OBSERVED;
            case SIFT_APPS_OMITTED: case SIFT_BATCH_APPS_OMITTED:
            case SIFT_HTTP_APPS_OMITTED: case SIFT_SDK_HTTP_APPS_OMITTED:
            case SIFT_APPS_EMPTY_ARRAY: case SIFT_BATCH_APPS_EMPTY_ARRAY:
            case SIFT_HTTP_APPS_EMPTY_ARRAY: case SIFT_SDK_HTTP_APPS_EMPTY_ARRAY:
            case PDF_VIEWER_RESPONSE: case PDF_SCRIPT_RESPONSE: case PDF_SCRIPT_REQUEST:
            case PDF_VIEWER_PRIVACY_APPLIED: case PDF_VIEWER_PRIVACY_UNAVAILABLE: case PDF_INLINE_PRIVACY_APPLIED:
            case USER_TIME_ZONE_APPLIED: case USER_TIME_ZONE_PHONE:
            case CHAT_TIME_ZONE_APPLIED: case CHAT_TIME_ZONE_PHONE:
            case APP_TIME_ZONE_SOURCE: case CHAT_TIME_ZONE_UNCONFIRMED:
            case CALENDAR_TIME_READ: case CALENDAR_TIME_INPUT: case CALENDAR_TIME_WRITE:
            case CALENDAR_TIME_AMBIGUOUS: case WEB_TIME_ZONE_APPLIED: case WEB_TIME_ZONE_UNAVAILABLE:
            case WIDGET_ENVIRONMENT_APPLIED: case WIDGET_ENVIRONMENT_UNAVAILABLE:
            case STARTUP_LANGUAGE_APPLIED: case STARTUP_LANGUAGE_UNAVAILABLE:
            case CONVERSATION_LANGUAGE_APPLIED: case CONVERSATION_LANGUAGE_UNAVAILABLE:
            case BROWSER_LANGUAGE_APPLIED: case BROWSER_EPHEMERAL_REQUESTED: case BROWSER_EPHEMERAL_UNAVAILABLE:
                return outcome == PrivacyLog.Outcome.OBSERVED;
            case SENTRY: case SEGMENT: case FIREBASE: case FIREBASE_INSTALL: case FIREBASE_PUSH:
            case DEVICE_APP_SEARCH: case DEVICE_APP_USAGE:
            case DEVICE_STATUS_BATTERY: case DEVICE_STATUS_DEVICE: case DEVICE_STATUS_MEMORY:
            case DEVICE_STATUS_STORAGE: case DEVICE_STATUS_THERMAL:
            case DEVICE_SETTINGS_APPS: case DEVICE_SETTINGS_POWER: case DEVICE_SETTINGS_DATA:
            case DEVICE_SETTINGS_NOTIFICATIONS: case DEVICE_SETTINGS_PERMISSIONS:
            case DEVICE_USAGE_APPS: case DEVICE_USAGE_ACTIVITY: case DEVICE_USAGE_TRAFFIC:
            case DEVICE_USAGE_STORAGE: case DEVICE_USAGE_NOTIFICATIONS: case DEVICE_USAGE_OVERNIGHT:
            case DEVICE_USAGE_POWER: case DEVICE_USAGE_ACCESS:
            case CLIPBOARD_SUGGESTION: case CLIPBOARD_REPORTS:
            case FIRST_PARTY_REQUEST: case SEGMENT_REQUEST: case SEGMENT_WEB_REQUEST: case PUSH_BINDING_REQUEST:
                return outcome == PrivacyLog.Outcome.OBSERVED || outcome == PrivacyLog.Outcome.BLOCKED;
            default: return false;
        }
    }

    private synchronized void recordVersionChange(Context context, PrivacyLog log) {
        long current = PrivacyLog.installedVersion(context);
        if (current <= 0) return;
        android.content.SharedPreferences prefs = context.getSharedPreferences("observed_version", 0);
        long previous = prefs.getLong("claude", 0);
        if (previous != 0 && previous != current) log.add(PrivacyLog.Kind.UPDATE, PrivacyLog.Outcome.CHANGED);
        if (previous != current) prefs.edit().putLong("claude", current).commit();
    }

    private static void enforceClaude(Context context) {
        int caller = Binder.getCallingUid();
        PackageManager pm = context.getPackageManager();
        try {
            int expected = pm.getApplicationInfo(GuardSettings.APP, 0).uid;
            String[] packages = pm.getPackagesForUid(caller);
            if (caller != expected || packages == null || packages.length != 1
                    || !GuardSettings.APP.equals(packages[0])) {
                throw new SecurityException("Claude process required");
            }
        } catch (PackageManager.NameNotFoundException missing) {
            throw new SecurityException("Claude unavailable");
        }
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { throw denied(); }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { throw denied(); }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { throw denied(); }
    @Override public int delete(Uri u, String s, String[] a) { throw denied(); }

    private SecurityException denied() {
        return new SecurityException("No direct access");
    }
}
