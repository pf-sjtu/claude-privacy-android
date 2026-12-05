package dev.phoneroot.claudeprivacy;

import static dev.phoneroot.claudeprivacy.ClaudePermissions.AppOpMode;

public final class ClaudePermissionsTest {
    public static void main(String[] args) {
        assertMode(AppOpMode.DENIED, "Uid mode: RECORD_AUDIO: ignore\nRECORD_AUDIO: allow");
        assertMode(AppOpMode.FOREGROUND, "RECORD_AUDIO: foreground; time=+123");
        assertMode(AppOpMode.ALLOWED, "Uid mode: RECORD_AUDIO: default\nRECORD_AUDIO: allow");
        assertMode(AppOpMode.DEFAULT, "No operations.\nDefault mode: allow");
        assertMode(AppOpMode.DENIED, "RECORD_AUDIO: errored");
        assertMode(AppOpMode.UNKNOWN, "permission denied");
        assertMode(AppOpMode.UNKNOWN, "CAMERA: allow");
        assertNotifications(NotificationControl.State.ENABLED,
                "Runtime diagnostic\r\nCLAUDE_NOTIFICATION_VISIBILITY=ENABLED\r\n");
        assertNotifications(NotificationControl.State.DISABLED, "CLAUDE_NOTIFICATION_VISIBILITY=DISABLED");
        assertNotifications(NotificationControl.State.UNKNOWN, "CLAUDE_NOTIFICATION_VISIBILITY=UNAVAILABLE");
        assertNotifications(NotificationControl.State.UNKNOWN,
                "CLAUDE_NOTIFICATION_VISIBILITY=DISABLED\nCLAUDE_NOTIFICATION_VISIBILITY=ENABLED");
        assertNotifications(NotificationControl.State.UNKNOWN, "Error: CLAUDE_NOTIFICATION_VISIBILITY=ENABLED");
        System.out.println("Claude permission and notification readback tests passed.");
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
