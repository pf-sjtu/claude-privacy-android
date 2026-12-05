package dev.phoneroot.claudeprivacy;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;

public final class CalendarTimeZoneTest {
    public static void main(String[] args) {
        String eastern = UserTimeZone.EASTERN;
        check(CalendarTimeZone.localInput("2026-07-05T09:30:00-04:00") == null);
        check(CalendarTimeZone.localInput("2026-07-05") == null);
        check(CalendarTimeZone.resolve(LocalDateTime.parse("2026-07-05T09:30"), eastern)
                .equals(OffsetDateTime.parse("2026-07-05T09:30:00-04:00")));
        check(CalendarTimeZone.resolve(LocalDateTime.parse("2026-12-06T09:30"), eastern)
                .equals(OffsetDateTime.parse("2026-12-06T09:30:00-05:00")));
        expectAmbiguous("2026-03-08T02:30");
        expectAmbiguous("2026-11-01T01:30");
        check(!GuardSettings.defaultEnabled(GuardSettings.CALENDAR_TIME_ZONE));
        check(GuardSettings.isPublishedKey(GuardSettings.CALENDAR_TIME_ZONE));
        System.out.println("Calendar time resolves only unambiguous wall times and retains explicit offsets.");
    }

    private static void expectAmbiguous(String time) {
        try {
            CalendarTimeZone.resolve(LocalDateTime.parse(time), UserTimeZone.EASTERN);
        } catch (DateTimeException expected) {
            return;
        }
        throw new AssertionError("Accepted a nonexistent or ambiguous calendar time");
    }

    private static void check(boolean valid) {
        if (!valid) throw new AssertionError("Calendar time zone check failed");
    }
}
