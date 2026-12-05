package dev.phoneroot.claudeprivacy;

import static dev.phoneroot.claudeprivacy.ClaudePermissions.AppOpMode;
import static dev.phoneroot.claudeprivacy.ClaudePermissions.Access;

public final class ClaudePermissionsTest {
    public static void main(String[] args) {
        assertMode(AppOpMode.DENIED, "Uid mode: RECORD_AUDIO: ignore\nRECORD_AUDIO: allow");
        assertMode(AppOpMode.FOREGROUND, "RECORD_AUDIO: foreground; time=+123");
        assertMode(AppOpMode.ALLOWED, "Uid mode: RECORD_AUDIO: default\nRECORD_AUDIO: allow");
        assertMode(AppOpMode.DEFAULT, "No operations.\nDefault mode: allow");
        assertMode(AppOpMode.DENIED, "RECORD_AUDIO: errored");
        assertMode(AppOpMode.UNKNOWN, "permission denied");
        assertMode(AppOpMode.UNKNOWN, "CAMERA: allow");
        assertMode(AppOpMode.DENIED, "Uid mode:\n  COARSE_LOCATION: allow\n  RECORD_AUDIO: ignore\nRECORD_AUDIO: allow");
        assertMode(AppOpMode.FOREGROUND, "Uid mode: COARSE_LOCATION: ignore\nREAD_CALENDAR: ignore\nRECORD_AUDIO: foreground");
        assertMode(AppOpMode.ALLOWED, "Uid mode:\n  RECORD_AUDIO: default\nRECORD_AUDIO: allow");
        assertAccess(Access.CLOSED, false, AppOpMode.ALLOWED);
        assertAccess(Access.SYSTEM_RESTRICTED, true, AppOpMode.DENIED);
        assertAccess(Access.FOREGROUND, true, AppOpMode.FOREGROUND);
        assertAccess(Access.GRANTED, true, AppOpMode.ALLOWED);
        assertAccess(Access.GRANT_ONLY, true, null);
        assertAccess(Access.GRANT_ONLY, true, AppOpMode.DEFAULT);
        assertNotifications(NotificationControl.State.ENABLED,
                "Runtime diagnostic\r\nCLAUDE_NOTIFICATION_VISIBILITY=ENABLED\r\n");
        assertNotifications(NotificationControl.State.DISABLED, "CLAUDE_NOTIFICATION_VISIBILITY=DISABLED");
        assertNotifications(NotificationControl.State.UNKNOWN, "CLAUDE_NOTIFICATION_VISIBILITY=UNAVAILABLE");
        assertNotifications(NotificationControl.State.UNKNOWN,
                "CLAUDE_NOTIFICATION_VISIBILITY=DISABLED\nCLAUDE_NOTIFICATION_VISIBILITY=ENABLED");
        assertNotifications(NotificationControl.State.UNKNOWN, "Error: CLAUDE_NOTIFICATION_VISIBILITY=ENABLED");
        System.out.println("Claude permission and notification readback tests passed.");
    }

    private static void assertAccess(Access expected, boolean granted, AppOpMode mode) {
        if (ClaudePermissions.access(granted, mode) != expected) {
            throw new AssertionError("Incorrect access state for platform grant and AppOps");
        }
    }

    private static void assertMode(AppOpMode expected, String output) {
        AppOpMode result = ClaudePermissions.parseAppOp(output, "RECORD_AUDIO");
        if (result != expected) {
            throw new AssertionError("Expected " + expected + " but received " + result);
        }
    }

    private static void assertNotifications(NotificationControl.State expected, String output) {
        NotificationControl.State result = NotificationControl.parseResult(output);
        if (result != expected) {
            throw new AssertionError("Expected " + expected + " but received " + result);
        }
    }
}
