package dev.phoneroot.claudeprivacy;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.TextStyle;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Presentation and local-input conversion for verified Android calendar tool models. */
final class CalendarTimeZone {
    private static final ThreadLocal<CreateFrame> parsing = new ThreadLocal<>();
    private static final BodyEvidence convertedEvents = new BodyEvidence();

    private CalendarTimeZone() {}

    static LocalDateTime localInput(String value) {
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeException invalidOrExplicit) {
            return null;
        }
    }

    static OffsetDateTime resolve(LocalDateTime local, String id) {
        List<ZoneOffset> offsets = ZoneId.of(id).getRules().getValidOffsets(local);
        if (offsets.size() != 1) {
            throw new DateTimeException("Specify an explicit UTC offset for this calendar time.");
        }
        return local.atOffset(offsets.get(0));
    }

    static void installRead(ClassLoader loader, GuardEntry guard) {
        Class<?> event = XposedHelpers.findClass("j94.k4", loader);
        XposedBridge.hookAllConstructors(event, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam call) {
                int base = call.args.length == 14 ? 0 : call.args.length == 15 ? 1 : -1;
                if (base < 0 || !Boolean.FALSE.equals(call.args[base]) || call.args[base + 9] != null
                        || !(call.args[base + 10] instanceof OffsetDateTime)) return;
                String id = guard.configuredCalendarZone();
                if (id.isEmpty()) return;
                OffsetDateTime start = UserTimeZone.inZone((OffsetDateTime) call.args[base + 10], id);
                call.args[base + 10] = start;
                if (call.args[base + 3] instanceof OffsetDateTime) {
                    call.args[base + 3] = UserTimeZone.inZone((OffsetDateTime) call.args[base + 3], id);
                }
                if (call.args[base + 11] instanceof String) {
                    call.args[base + 11] = start.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.US);
                }
                call.setObjectExtra("claudeprivacy.calendar_converted", Boolean.TRUE);
            }

            @Override protected void afterHookedMethod(MethodHookParam call) {
                if (!call.hasThrowable()
                        && Boolean.TRUE.equals(call.getObjectExtra("claudeprivacy.calendar_converted"))) {
                    guard.observe("CALENDAR_TIME_READ");
                }
            }
        });
    }

    static void installWrite(ClassLoader loader, GuardEntry guard) {
        Class<?> event = XposedHelpers.findClass("j94.gv", loader);
        XposedHelpers.findAndHookMethod("j94.hv", loader, "D", String.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam call) {
                CreateFrame frame = parsing.get();
                if (frame == null || call.hasThrowable() || !(call.getResult() instanceof OffsetDateTime)
                        || !(call.args[0] instanceof String)) return;
                LocalDateTime local = localInput((String) call.args[0]);
                if (local != null) frame.local.put((OffsetDateTime) call.getResult(), local);
            }
        });
        XposedHelpers.findAndHookMethod("j94.gt", loader, "deserialize", XposedHelpers.findClass("p93.d", loader),
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam call) {
                        call.setObjectExtra("claudeprivacy.previous_calendar_frame", parsing.get());
                        String id = guard.configuredCalendarZone();
                        if (id.isEmpty()) parsing.remove();
                        else parsing.set(new CreateFrame(id));
                    }

                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        CreateFrame frame = parsing.get();
                        CreateFrame previous = (CreateFrame) call.getObjectExtra("claudeprivacy.previous_calendar_frame");
                        if (previous == null) parsing.remove();
                        else parsing.set(previous);
                        Object value = call.getResult();
                        if (frame == null || call.hasThrowable() || !event.isInstance(value)
                                || Boolean.TRUE.equals(XposedHelpers.getObjectField(value, "B"))
                                || XposedHelpers.getObjectField(value, "L") != null) return;
                        OffsetDateTime start = (OffsetDateTime) XposedHelpers.getObjectField(value, "M");
                        OffsetDateTime end = (OffsetDateTime) XposedHelpers.getObjectField(value, "G");
                        LocalDateTime localStart = frame.local.get(start);
                        LocalDateTime localEnd = frame.local.get(end);
                        if (localStart == null && localEnd == null) return;
                        try {
                            OffsetDateTime convertedStart = localStart == null ? start : resolve(localStart, frame.zone);
                            OffsetDateTime convertedEnd = localEnd == null ? end : resolve(localEnd, frame.zone);
                            if (convertedEnd != null && !convertedEnd.isAfter(convertedStart)) {
                                throw new DateTimeException("The calendar end time must be after the start time.");
                            }
                            if (localStart != null) XposedHelpers.setObjectField(value, "M", convertedStart);
                            if (localEnd != null) XposedHelpers.setObjectField(value, "G", convertedEnd);
                            if (localStart != null) convertedEvents.record(value, Collections.singleton(frame.zone));
                            guard.observe("CALENDAR_TIME_INPUT");
                        } catch (DateTimeException invalid) {
                            call.setThrowable(new IllegalArgumentException(invalid.getMessage()));
                            guard.observe("CALENDAR_TIME_AMBIGUOUS");
                        }
                    }
                });
        XposedHelpers.findAndHookMethod("j20.b4", loader, "B8", event, String.class,
                XposedHelpers.findClass("p83.b3", loader), String.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam call) {
                        List<String> zone = convertedEvents.fields(call.args[0]);
                        if (zone == null || call.args[1] != null) return;
                        call.args[3] = zone.get(0);
                        guard.observe("CALENDAR_TIME_WRITE");
                    }
                });
    }

    private static final class CreateFrame {
        final String zone;
        final Map<OffsetDateTime, LocalDateTime> local = new IdentityHashMap<>();

        CreateFrame(String zone) { this.zone = zone; }
    }
}
