package dev.phoneroot.claudeprivacy;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;

final class GuardSettings {
    static final String APP = "com.anthropic.claude";
    static final String OWN = "dev.phoneroot.claudeprivacy";
    static final String PHOTO = "photo";
    static final String VIDEO = "video";
    static final String VIDEO_MUTE = "video_mute";
    static final String DOCUMENT = "document";
    static final String DATADOG = "datadog";
    static final String SENTRY = "sentry";
    static final String SEGMENT = "segment";
    static final String FIRST_PARTY = "first_party_events";
    static final String FIREBASE = "firebase_registrations";
    static final String FIREBASE_INSTALL = "firebase_install";
    static final String FIREBASE_PUSH = "firebase_push";
    static final String PUSH_BINDING = "push_binding";
    static final String DEVICE_APP_SEARCH = "device_app_search";
    static final String DEVICE_APP_USAGE = "device_app_usage";
    static final String DEVICE_STATUS_BATTERY = "device_status_battery";
    static final String DEVICE_STATUS_DEVICE = "device_status_device";
    static final String DEVICE_STATUS_MEMORY = "device_status_memory";
    static final String DEVICE_STATUS_STORAGE = "device_status_storage";
    static final String DEVICE_STATUS_THERMAL = "device_status_thermal";
    static final String DEVICE_SETTINGS_APPS = "device_settings_apps";
    static final String DEVICE_SETTINGS_POWER = "device_settings_power";
    static final String DEVICE_SETTINGS_DATA = "device_settings_data";
    static final String DEVICE_SETTINGS_NOTIFICATIONS = "device_settings_notifications";
    static final String DEVICE_SETTINGS_PERMISSIONS = "device_settings_permissions";
    static final String DEVICE_USAGE_APPS = "device_usage_apps";
    static final String DEVICE_USAGE_ACTIVITY = "device_usage_activity";
    static final String DEVICE_USAGE_TRAFFIC = "device_usage_traffic";
    static final String DEVICE_USAGE_STORAGE = "device_usage_storage";
    static final String DEVICE_USAGE_NOTIFICATIONS = "device_usage_notifications";
    static final String DEVICE_USAGE_OVERNIGHT = "device_usage_overnight";
    static final String DEVICE_USAGE_POWER = "device_usage_power";
    static final String DEVICE_USAGE_ACCESS = "device_usage_access";
    static final String CLIPBOARD_SUGGESTION = "clipboard_suggestion";
    static final String CLIPBOARD_REPORTS = "clipboard_reports";
    static final String USER_TIME_ZONE = "user_time_zone";
    static final String CALENDAR_TIME_ZONE = "calendar_time_zone";
    static final String WEB_TIME_ZONE = "web_time_zone";
    static final String WIDGET_ENVIRONMENT = "widget_environment";
    static final String STARTUP_LANGUAGE = "startup_language";
    static final String CONVERSATION_LANGUAGE = "conversation_language";
    static final String BROWSER_LANGUAGE = "browser_language";
    static final String BROWSER_EPHEMERAL = "browser_ephemeral";
    static final String PDF_VIEWER_PRIVACY = "pdf_viewer_privacy";
    private static final String[] PUBLISHED_KEYS = {
        DATADOG, SENTRY, SEGMENT, FIRST_PARTY, FIREBASE_INSTALL, FIREBASE_PUSH, PUSH_BINDING,
        DEVICE_APP_SEARCH, DEVICE_APP_USAGE, CALENDAR_TIME_ZONE, WEB_TIME_ZONE, WIDGET_ENVIRONMENT,
        STARTUP_LANGUAGE, CONVERSATION_LANGUAGE, BROWSER_LANGUAGE, BROWSER_EPHEMERAL, PDF_VIEWER_PRIVACY,
        DEVICE_STATUS_BATTERY, DEVICE_STATUS_DEVICE, DEVICE_STATUS_MEMORY,
        DEVICE_STATUS_STORAGE, DEVICE_STATUS_THERMAL,
        DEVICE_SETTINGS_APPS, DEVICE_SETTINGS_POWER, DEVICE_SETTINGS_DATA,
        DEVICE_SETTINGS_NOTIFICATIONS, DEVICE_SETTINGS_PERMISSIONS,
        DEVICE_USAGE_APPS, DEVICE_USAGE_ACTIVITY, DEVICE_USAGE_TRAFFIC, DEVICE_USAGE_STORAGE,
        DEVICE_USAGE_NOTIFICATIONS, DEVICE_USAGE_OVERNIGHT, DEVICE_USAGE_POWER, DEVICE_USAGE_ACCESS,
        CLIPBOARD_SUGGESTION, CLIPBOARD_REPORTS
    };
    static final String CHECK_ONLY = "check_only";
    static final String REJECT_CAPTURE = "reject_capture";

    private GuardSettings() {}

    static boolean get(Context context, String key) {
        SharedPreferences prefs = preferences(context);
        if (FIREBASE_INSTALL.equals(key) || FIREBASE_PUSH.equals(key)) {
            return prefs.getBoolean(key, prefs.getBoolean(FIREBASE, false));
        }
        return prefs.getBoolean(key, defaultEnabled(key));
    }

    static boolean defaultEnabled(String key) {
        return !VIDEO_MUTE.equals(key)
                && !FIREBASE.equals(key) && !FIREBASE_INSTALL.equals(key) && !FIREBASE_PUSH.equals(key)
                && !PUSH_BINDING.equals(key) && !CALENDAR_TIME_ZONE.equals(key) && !WEB_TIME_ZONE.equals(key)
                && !WIDGET_ENVIRONMENT.equals(key) && !STARTUP_LANGUAGE.equals(key)
                && !CONVERSATION_LANGUAGE.equals(key) && !BROWSER_LANGUAGE.equals(key) && !BROWSER_EPHEMERAL.equals(key);
    }

    static boolean isPublishedKey(String key) {
        return java.util.Arrays.asList(PUBLISHED_KEYS).contains(key);
    }

    static boolean set(Context context, String key, boolean value) {
        return preferences(context).edit().putBoolean(key, value).commit();
    }

    static Bundle config(Context context) {
        Bundle config = new Bundle();
        for (String key : PUBLISHED_KEYS) config.putBoolean(key, get(context, key));
        config.putString(USER_TIME_ZONE, timeZone(context));
        return config;
    }

    static String timeZone(Context context) {
        String id = UserTimeZone.normalize(preferences(context).getString(USER_TIME_ZONE, ""));
        return id == null ? UserTimeZone.FOLLOW_PHONE : id;
    }

    static boolean setTimeZone(Context context, String id) {
        String valid = UserTimeZone.normalize(id);
        return valid != null && preferences(context).edit().putString(USER_TIME_ZONE, valid).commit();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("privacy_controls", Context.MODE_PRIVATE);
    }
}
