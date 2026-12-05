package dev.phoneroot.claudeprivacy;

import java.io.File;
import java.nio.file.Files;

/** Retention for the original flat batch-directory layout. */
final class AttachmentFiles {
    static final long RETENTION_MILLIS = 24 * 60 * 60 * 1_000L;
    private static final long RETRY_MILLIS = 15 * 60 * 1_000L;
    static final long NO_DEADLINE = Long.MAX_VALUE;

    private AttachmentFiles() {}

    static boolean validJob(String name) {
        return name.matches("[a-f0-9]{32}");
    }

    static boolean readable(File job, File file, long now) {
        return !Files.isSymbolicLink(job.getParentFile().toPath())
                && !Files.isSymbolicLink(job.toPath()) && !Files.isSymbolicLink(file.toPath())
                && file.isFile() && job.lastModified() > 0 && expiresAt(job) > now;
    }

    /** Delete expired batches and return the next deadline or a retry time. */
    static long reconcile(File root, long now) {
        if (!root.exists()) return NO_DEADLINE;
        if (Files.isSymbolicLink(root.toPath())) return NO_DEADLINE;
        File[] jobs = root.listFiles();
        if (jobs == null) return now + RETRY_MILLIS;
        long next = NO_DEADLINE;
        for (File job : jobs) {
            if (!validJob(job.getName()) || !job.isDirectory() || Files.isSymbolicLink(job.toPath())) {
                continue;
            }
            long deadline = expiresAt(job);
            if (deadline <= now) {
                if (!eraseJob(job)) next = Math.min(next, now + RETRY_MILLIS);
            } else {
                next = Math.min(next, deadline);
            }
        }
        return next;
    }

    static boolean eraseJob(File job) {
        if (job == null || !validJob(job.getName()) || Files.isSymbolicLink(job.toPath())) return false;
        long timestamp = job.lastModified();
        File[] files = job.listFiles();
        if (files != null) {
            for (File file : files) {
                if (Files.isSymbolicLink(file.toPath()) || file.isFile()) file.delete();
            }
        }
        if (job.delete() || !job.exists()) return true;
        if (timestamp > 0) job.setLastModified(timestamp);
        return false;
    }

    private static long expiresAt(File job) {
        return job.lastModified() + RETENTION_MILLIS;
    }
}
