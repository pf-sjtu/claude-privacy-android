package dev.phoneroot.claudeprivacy;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class UserTimeZone {
    static final String FOLLOW_PHONE = "";
    static final String EASTERN = "America/New_York";
    static final String PACIFIC = "America/Los_Angeles";
    private static final Set<String> ZONES = ZoneId.getAvailableZoneIds();
    private static final DateTimeFormatter TOOL_LOCAL =
            DateTimeFormatter.ofPattern("EEEE, MMMM d, uuuu, HH:mm:ss", Locale.US);

    private UserTimeZone() {}

    static String normalize(String value) {
        if (value == null) return null;
        String id = value.trim();
        if (id.isEmpty()) return id;
        if ("UTC".equalsIgnoreCase(id)) return "UTC";
        if (ZONES.contains(id)) return id;
        for (String zone : ZONES) if (zone.equalsIgnoreCase(id)) return zone;
        return null;
    }

    static List<String> choices(String query) {
        String term = searchable(query);
        ArrayList<String> choices = new ArrayList<>();
        for (String zone : ZONES) {
            if (searchable(zone).contains(term)) choices.add(zone);
        }
        Collections.sort(choices);
        return choices;
    }

    private static String searchable(String value) {
        return value.trim().replace('_', ' ').toLowerCase(Locale.ROOT);
    }

    static OffsetDateTime inZone(OffsetDateTime time, String id) {
        return time.atZoneSameInstant(ZoneId.of(id)).toOffsetDateTime();
    }

    static String toolLocalTime(OffsetDateTime time) {
        return TOOL_LOCAL.format(time);
    }
}
