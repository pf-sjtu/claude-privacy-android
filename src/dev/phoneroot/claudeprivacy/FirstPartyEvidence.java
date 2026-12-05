package dev.phoneroot.claudeprivacy;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import de.robv.android.xposed.XposedHelpers;

/** Fixed field categories from the version-checked EventLoggingRequest serializers. */
final class FirstPartyEvidence {
    private static final int SCAN_LIMIT = 256;

    private FirstPartyEvidence() {}

    static Set<String> categories(Object batch) {
        Object contents = XposedHelpers.getObjectField(batch, "B");
        Set<String> observed = new LinkedHashSet<>();
        observed.add("FP_BATCH");
        if (!(contents instanceof List)) return observed;
        int remaining = SCAN_LIMIT;
        for (Object entry : (List<?>) contents) {
            if (remaining-- == 0) {
                observed.add("FP_SCAN_LIMIT");
                break;
            }
            if (entry != null) addEvent(entry, observed);
        }
        return observed;
    }

    private static void addEvent(Object entry, Set<String> observed) {
        switch (entry.getClass().getName()) {
            case "d01.k": {
                observed.add("FP_EXPERIMENT");
                Object data = XposedHelpers.getObjectField(entry, "B");
                field(data, "J", "FP_DEVICE", observed);
                field(data, "K", "FP_SESSION", observed);
                break;
            }
            case "d01.m": {
                observed.add("FP_FEATURE");
                Object data = XposedHelpers.getObjectField(entry, "B");
                field(data, "H", "FP_EXPERIMENT_UNIT", observed);
                break;
            }
            case "d01.p": {
                observed.add("FP_METRIC");
                Object data = XposedHelpers.getObjectField(entry, "B");
                field(data, "Q", "FP_SESSION", observed);
                field(data, "R", "FP_CONVERSATION", observed);
                field(data, "B0", "FP_DEVICE", observed);
                break;
            }
            case "d01.r": {
                observed.add("FP_PRODUCT");
                Object data = XposedHelpers.getObjectField(entry, "B");
                field(data, "F", "FP_ACCOUNT", observed);
                field(data, "G", "FP_ORGANIZATION", observed);
                field(data, "H", "FP_ANONYMOUS", observed);
                field(data, "L", "FP_PROPERTIES", observed);
                break;
            }
            case "d01.t": {
                observed.add("FP_LAYOUT");
                Object data = XposedHelpers.getObjectField(entry, "B");
                field(data, "Q", "FP_DEVICE", observed);
                field(data, "R", "FP_MODEL", observed);
                break;
            }
            default: observed.add("FP_EVENT_UNKNOWN");
        }
    }

    private static void field(Object data, String field, String category, Set<String> observed) {
        if (data == null) return;
        Object value = XposedHelpers.getObjectField(data, field);
        if (value instanceof String && !((String) value).isEmpty()) observed.add(category);
    }
}
