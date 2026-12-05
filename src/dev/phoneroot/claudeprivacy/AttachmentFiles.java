package dev.phoneroot.claudeprivacy;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Retention for the original flat batch-directory layout. */
final class AttachmentFiles {
    static final long RETENTION_MILLIS = 24 * 60 * 60 * 1_000L;
    private static final long RETRY_MILLIS = 15 * 60 * 1_000L;
    private static final String DELIVERY_INDEX = ".delivered";
    static final long NO_DEADLINE = Long.MAX_VALUE;

    private AttachmentFiles() {}

    static boolean validJob(String name) {
        return name.matches("[a-f0-9]{32}");
    }

    static boolean validCopy(String name) {
        return name != null && (isMutedVideo(name)
                || name.matches("(Photo|Video|Document)-[1-8]\\.(jpg|png|mp4|pdf|txt|csv|json|html|docx)"));
    }

    static boolean isMutedVideo(String name) {
        return name != null && name.matches("SilentVideo-[1-8]\\.mp4");
    }

    static boolean readable(File job, File file, long now) {
        return !Files.isSymbolicLink(job.getParentFile().toPath())
                && !Files.isSymbolicLink(job.toPath()) && !Files.isSymbolicLink(file.toPath())
                && file.isFile() && job.lastModified() > 0 && expiresAt(job) > now;
    }

    /** Delete expired batches and return the next deadline or a retry time. */
    static synchronized long reconcile(File root, long now) {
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
        pruneMarkers(root);
        return next;
    }

    static synchronized boolean eraseJob(File job) {
        if (job == null || !validJob(job.getName()) || job.getParentFile() == null
                || Files.isSymbolicLink(job.getParentFile().toPath()) || Files.isSymbolicLink(job.toPath())) {
            return false;
        }
        long timestamp = job.lastModified();
        File[] files = job.listFiles();
        if (files != null) {
            for (File file : files) {
                if (Files.isSymbolicLink(file.toPath()) || file.isFile()) file.delete();
            }
        }
        if (job.delete() || !job.exists()) {
            unmarkDelivered(job);
            return true;
        }
        if (timestamp > 0) job.setLastModified(timestamp);
        return false;
    }

    static synchronized void markDelivered(File job) throws IOException {
        File root = job.getParentFile();
        if (root == null || !safeJob(job) || Files.isSymbolicLink(root.toPath())) {
            throw new IOException("Missing handoff batch");
        }
        File index = new File(root, DELIVERY_INDEX);
        if (Files.isSymbolicLink(index.toPath()) || (!index.isDirectory() && !index.mkdir())) {
            throw new IOException("Unavailable handoff index");
        }
        File marker = new File(index, job.getName());
        if (!safeMarker(marker) && !marker.createNewFile()) {
            throw new IOException("Could not mark handoff");
        }
    }

    static synchronized void unmarkDelivered(File job) {
        File index = new File(job.getParentFile(), DELIVERY_INDEX);
        if (index.isDirectory() && !Files.isSymbolicLink(index.toPath())) {
            File marker = new File(index, job.getName());
            if (safeMarker(marker)) marker.delete();
        }
    }

    static synchronized List<File> deliveredBatches(File root) {
        ArrayList<File> jobs = new ArrayList<>();
        if (Files.isSymbolicLink(root.toPath())) return jobs;
        File index = new File(root, DELIVERY_INDEX);
        if (Files.isSymbolicLink(index.toPath())) return jobs;
        File[] markers = index.listFiles();
        if (markers == null) return jobs;
        for (File marker : markers) {
            File job = new File(root, marker.getName());
            if (safeMarker(marker) && safeJob(job)) jobs.add(job);
        }
        return jobs;
    }

    static synchronized int clearDelivered(File root, List<File> snapshot, String pendingId) {
        List<File> current = deliveredBatches(root);
        int failed = 0;
        for (File job : snapshot) {
            if (current.contains(job) && !job.getName().equals(pendingId) && !eraseJob(job)) failed++;
        }
        return failed;
    }

    static synchronized int countCopies(List<File> jobs) {
        int count = 0;
        for (File job : jobs) {
            if (!safeJob(job)) continue;
            File[] files = job.listFiles();
            if (files == null) continue;
            for (File file : files) {
                if (validCopy(file.getName()) && !Files.isSymbolicLink(file.toPath()) && file.isFile()) count++;
            }
        }
        return count;
    }

    private static void pruneMarkers(File root) {
        File index = new File(root, DELIVERY_INDEX);
        if (Files.isSymbolicLink(index.toPath())) return;
        File[] markers = index.listFiles();
        if (markers == null) return;
        for (File marker : markers) {
            if (safeMarker(marker) && !safeJob(new File(root, marker.getName()))) marker.delete();
        }
    }

    private static boolean safeMarker(File file) {
        return validJob(file.getName()) && file.isFile() && !Files.isSymbolicLink(file.toPath());
    }

    private static boolean safeJob(File file) {
        return validJob(file.getName()) && file.isDirectory() && !Files.isSymbolicLink(file.toPath());
    }

    private static long expiresAt(File job) {
        return job.lastModified() + RETENTION_MILLIS;
    }
}
