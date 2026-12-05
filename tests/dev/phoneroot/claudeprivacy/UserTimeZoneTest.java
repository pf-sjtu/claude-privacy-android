package dev.phoneroot.claudeprivacy;

import java.time.OffsetDateTime;

public final class UserTimeZoneTest {
    public static void main(String[] args) {
        check(UserTimeZone.normalize(" America/New_York ").equals(UserTimeZone.EASTERN));
        check(UserTimeZone.normalize("").isEmpty());
        check(UserTimeZone.normalize("UTC").equals("UTC"));
        check(UserTimeZone.normalize("asia/tokyo").equals("Asia/Tokyo"));
        check(UserTimeZone.choices("Los Angeles").contains(UserTimeZone.PACIFIC));
        check(UserTimeZone.choices("tokyo").contains("Asia/Tokyo"));
        check(UserTimeZone.normalize("America/Not_A_Zone") == null);
        check(UserTimeZone.normalize("-05:00") == null);
        OffsetDateTime winter = OffsetDateTime.parse("2026-12-06T01:30:00+08:00");
        OffsetDateTime summer = OffsetDateTime.parse("2026-07-05T17:00:00Z");
        check(UserTimeZone.inZone(winter, UserTimeZone.EASTERN)
                .equals(OffsetDateTime.parse("2026-12-05T12:30:00-05:00")));
        check(UserTimeZone.inZone(summer, UserTimeZone.EASTERN)
                .equals(OffsetDateTime.parse("2026-07-05T13:00:00-04:00")));
        check(UserTimeZone.inZone(winter, UserTimeZone.EASTERN).toInstant().equals(winter.toInstant()));
        check(UserTimeZone.toolLocalTime(UserTimeZone.inZone(winter, UserTimeZone.EASTERN))
                .equals("Saturday, December 5, 2026, 12:30:00"));
        System.out.println("User time zone preserves the instant across date changes and daylight saving.");
    }

    private static void check(boolean valid) {
        if (!valid) throw new AssertionError("User time zone check failed");
    }
}
