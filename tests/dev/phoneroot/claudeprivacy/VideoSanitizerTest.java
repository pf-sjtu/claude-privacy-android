package dev.phoneroot.claudeprivacy;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

public final class VideoSanitizerTest {
    public static void main(String[] args) throws IOException {
        testPlaneCopy();
        if (args.length != 1) throw new IllegalArgumentException("Pass a workspace temporary directory.");
        File scratch = new File(args[0]);
        testScrub(scratch);
        System.out.println("Video stride and MP4 metadata checks passed.");
    }

    private static void testPlaneCopy() throws IOException {
        ByteBuffer source = ByteBuffer.allocate(40);
        for (int i = 0; i < source.capacity(); i++) source.put(i, (byte) i);
        source.position(2);
        ByteBuffer target = ByteBuffer.allocate(40);
        for (int i = 0; i < target.capacity(); i++) target.put(i, (byte) -1);
        target.position(1);
        VideoSanitizer.copyPlane(source, 10, 2, 1, 1, target, 9, 2, 0, 0, 3, 2);
        check(source.position() == 2 && target.position() == 1, "Caller buffer positions");
        check(target.get(1) == 14 && target.get(3) == 16 && target.get(5) == 18, "First row");
        check(target.get(10) == 24 && target.get(12) == 26 && target.get(14) == 28, "Second row");
        check(target.get(2) == -1 && target.get(9) == -1, "Padding left intact");
        VideoSanitizer.copyPlane(source, 10, 1, 1, 0, target, 9, 1, 0, 0, 3, 2);
        check(target.get(1) == 3 && target.get(2) == 4 && target.get(3) == 5, "Bulk copy row");
        try {
            VideoSanitizer.copyPlane(source, 10, 2, 4, 0, target, 9, 2, 0, 0, 3, 2);
            throw new AssertionError("Out-of-range crop accepted");
        } catch (IOException expected) {
            check(source.position() == 2, "Out-of-range crop leaves source unchanged");
        }
    }

    private static void testScrub(File directory) throws IOException {
        byte[] location = "synthetic-position+01.2345".getBytes(StandardCharsets.US_ASCII);
        byte[] timezone = "synthetic-timezone+08:00".getBytes(StandardCharsets.US_ASCII);
        byte[] payload = {45, 16, 71, -128};
        byte[] timeHeader = ByteBuffer.allocate(16)
                .putInt(0).putInt(0x01020304).putInt(0x05060708).putInt(1000).array();
        byte[] mediaHeader = ByteBuffer.allocate(24)
                .putInt(0x01000000).putLong(12).putLong(34).putInt(48_000).array();
        File file = File.createTempFile("sanitizer-iso-test-", ".mp4", directory);
        try {
            byte[] original = join(box("ftyp", "isom".getBytes(StandardCharsets.US_ASCII)),
                    box("moov", join(box("mvhd", timeHeader),
                            box("trak", box("mdia", box("mdhd", mediaHeader))),
                            box("udta", box("loci", location)))), box("uuid", timezone),
                    box("mdat", payload));
            Files.write(file.toPath(), original);
            VideoSanitizer.scrubOutput(file);
            byte[] clean = Files.readAllBytes(file.toPath());
            check(original.length == clean.length, "Box positions maintained");
            String visible = new String(clean, StandardCharsets.ISO_8859_1);
            check(!visible.contains("synthetic-position") && !visible.contains("synthetic-timezone"),
                    "Sensitive box payload removed");
            check(visible.contains("free") && !visible.contains("udta") && !visible.contains("uuid"),
                    "Sensitive boxes converted to padding");
            assertHeader(clean, visible.indexOf("mvhd") + 4, 0, 8, 1000);
            assertHeader(clean, visible.indexOf("mdhd") + 4, 1, 16, 48_000);
            check(Arrays.equals(payload, Arrays.copyOfRange(clean, clean.length - payload.length,
                    clean.length)), "Encoded payload preserved");
            Files.write(file.toPath(), new byte[]{0, 0, 0, 50, 109, 111, 111, 118});
            try {
                VideoSanitizer.scrubOutput(file);
                throw new AssertionError("Truncated box accepted");
            } catch (IOException expected) {
                check(file.length() == 8, "Truncated box remains unpublishable");
            }
        } finally {
            Files.deleteIfExists(file.toPath());
        }
    }

    private static void assertHeader(byte[] file, int offset, int version, int bytes, int timescale) {
        ByteBuffer box = ByteBuffer.wrap(file, offset, 8 + bytes);
        check(box.getInt() == version << 24, "Header version preserved");
        for (int i = 0; i < bytes; i++) check(box.get() == 0, "Timestamp byte cleared");
        check(box.getInt() == timescale, "Timescale preserved");
    }

    private static byte[] box(String kind, byte[] contents) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(contents.length + 8);
            out.write(kind.getBytes(StandardCharsets.US_ASCII));
            out.write(contents);
        }
        return bytes.toByteArray();
    }

    private static byte[] join(byte[]... chunks) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (byte[] chunk : chunks) bytes.write(chunk);
        return bytes.toByteArray();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
