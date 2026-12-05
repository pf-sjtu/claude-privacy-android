package dev.phoneroot.claudeprivacy;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

public final class AttachmentFilesTest {
    public static void main(String[] args) throws Exception {
        check(AttachmentFiles.validCopy("SilentVideo-1.mp4"), "verified silent video is distributable");
        check(AttachmentFiles.validCopy("Video-1.mp4"), "old attachments remain readable");
        check(!AttachmentFiles.isMutedVideo("Video-1.mp4"), "old naming cannot bypass the mute policy");
        check(!AttachmentFiles.validCopy("SilentVideo-1.jpg"), "silent video requires an MP4 name");
        File root = Files.createTempDirectory(new File(args[0]).toPath(), "expiry-test-").toFile();
        File delivered = new File(root, "00000000000000000000000000000001");
        File pending = new File(root, "00000000000000000000000000000002");
        File unrelated = new File(root, "unrelated");
        File deliveredFile = new File(delivered, "Document-1.pdf");
        File pendingFile = new File(pending, "Photo-1.jpg");
        File temporary = new File(delivered, "staging-media.tmp");
        try {
            check(delivered.mkdir() && pending.mkdir() && unrelated.mkdir(), "test folders");
            check(deliveredFile.createNewFile() && pendingFile.createNewFile(), "test copies");
            check(temporary.createNewFile(), "interrupted staging copy");
            long now = System.currentTimeMillis();
            check(delivered.setLastModified(now - AttachmentFiles.RETENTION_MILLIS), "legacy timestamp");
            check(pending.setLastModified(now - 10_000), "fresh timestamp");
            long deadline = delivered.lastModified() + AttachmentFiles.RETENTION_MILLIS;
            check(AttachmentFiles.readable(delivered, deliveredFile, deadline - 1), "before expiry");
            check(!AttachmentFiles.readable(delivered, deliveredFile, deadline), "deny at expiry");
            check(deliveredFile.exists(), "URI rejection is separate from disk reclamation");
            long next = AttachmentFiles.reconcile(root, deadline);
            check(!delivered.exists() && !temporary.exists(), "reclaim delivered batch without new upload");
            check(pendingFile.isFile() && AttachmentFiles.readable(pending, pendingFile, deadline),
                    "fresh batch still readable");
            check(unrelated.isDirectory(), "unrelated sibling untouched");
            check(next == pending.lastModified() + AttachmentFiles.RETENTION_MILLIS, "next deadline");
            check(AttachmentFiles.reconcile(root, next) == AttachmentFiles.NO_DEADLINE,
                    "no alarm deadline after final batch");
            check(!pendingFile.exists(), "second expired file reclaimed");
        } finally {
            temporary.delete();
            deliveredFile.delete();
            pendingFile.delete();
            delivered.delete();
            pending.delete();
            unrelated.delete();
            root.delete();
        }
        checkManualCleanup(args[0]);
        System.out.println("Attachment read deadline and filesystem cleanup checks passed.");
    }

    private static void checkManualCleanup(String scratch) throws Exception {
        File root = Files.createTempDirectory(new File(scratch).toPath(), "handoff-test-").toFile();
        File issued = new File(root, "00000000000000000000000000000011");
        File protectedPending = new File(root, "00000000000000000000000000000012");
        File legacy = new File(root, "00000000000000000000000000000013");
        File newer = new File(root, "00000000000000000000000000000014");
        File blocked = new File(root, "00000000000000000000000000000015");
        File obstructingDirectory = new File(blocked, "unexpected-directory");
        File issuedFile = new File(issued, "Photo-1.jpg");
        try {
            check(issued.mkdir() && protectedPending.mkdir() && legacy.mkdir() && newer.mkdir()
                    && blocked.mkdir() && obstructingDirectory.mkdir(), "manual cleanup fixtures");
            check(issuedFile.createNewFile(), "issued fixture file");
            long now = System.currentTimeMillis();
            check(issued.setLastModified(now - 1000), "original handoff deadline");
            long previousTimestamp = issued.lastModified();
            AttachmentFiles.markDelivered(issued);
            AttachmentFiles.markDelivered(issued);
            AttachmentFiles.markDelivered(protectedPending);
            AttachmentFiles.markDelivered(blocked);
            check(issued.lastModified() == previousTimestamp, "handing off never renews lifetime");
            List<File> snapshot = AttachmentFiles.deliveredBatches(root);
            check(snapshot.size() == 3 && !snapshot.contains(legacy), "only explicitly handed-off batches");
            check(AttachmentFiles.countCopies(snapshot) == 1, "count only safe copy names in issued batches");
            AttachmentFiles.markDelivered(newer);
            check(AttachmentFiles.clearDelivered(root, snapshot, protectedPending.getName()) == 1,
                    "unremovable batch disclosed");
            check(!issued.exists() && !AttachmentFiles.readable(issued, issuedFile, now),
                    "manual clear unlinks and revokes new reads");
            check(protectedPending.isDirectory() && legacy.isDirectory() && newer.isDirectory(),
                    "pending, unmarked and new handoffs survive confirmation");
            check(AttachmentFiles.deliveredBatches(root).contains(blocked), "failed cleanup stays discoverable");
            check(obstructingDirectory.delete(), "remove synthetic obstruction");
            check(AttachmentFiles.clearDelivered(root, snapshot, protectedPending.getName()) == 0
                    && !blocked.exists(), "manual cleanup can retry");
        } finally {
            obstructingDirectory.delete();
            for (File job : new File[]{issued, protectedPending, legacy, newer, blocked}) {
                AttachmentFiles.eraseJob(job);
            }
            new File(root, ".delivered").delete();
            root.delete();
        }
    }

    private static void check(boolean condition, String test) {
        if (!condition) throw new AssertionError(test);
    }
}
