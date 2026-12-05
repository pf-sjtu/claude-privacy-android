package dev.phoneroot.claudeprivacy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;

/** Host behavior tests for the output container filters. */
public final class MediaSanitizerTest {
    private static final String PRIVATE_MARKER = "SYNTHETIC_GPS_TIMEZONE_AUTHOR";
    private static int assertions;

    public static void main(String[] args) throws IOException {
        testJpegPixelsAndMetadata();
        testPngPixelsAndMetadata();
        testInvalidInput();
        System.out.println("MediaSanitizer passed " + assertions + " host assertions.");
    }

    private static void testJpegPixelsAndMetadata() throws IOException {
        byte[] base = fixture("jpeg", BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream decorated = new ByteArrayOutputStream();
        DataOutputStream segments = new DataOutputStream(decorated);
        segments.writeShort(0xffd8);
        for (int marker : new int[] {0xe1, 0xe2, 0xed, 0xfe}) {
            byte[] payload = PRIVATE_MARKER.getBytes(StandardCharsets.US_ASCII);
            segments.writeShort(0xff00 | marker);
            segments.writeShort(payload.length + 2);
            segments.write(payload);
        }
        segments.write(base, 2, base.length - 2);
        byte[] contaminated = decorated.toByteArray();
        byte[] cleaned = strip(contaminated, false);
        check(containsMarker(contaminated), "JPEG includes synthetic metadata");
        check(!containsMarker(cleaned), "JPEG metadata has been removed");
        checkSamePixels(base, cleaned);
    }

    private static void testPngPixelsAndMetadata() throws IOException {
        byte[] base = fixture("png", BufferedImage.TYPE_INT_ARGB);
        byte[] chunk = pngChunk("tEXt", "location\0" + PRIVATE_MARKER);
        byte[] contaminated = insert(base, 33, chunk); // Directly after IHDR.
        byte[] cleaned = strip(contaminated, true);
        check(containsMarker(contaminated), "PNG includes synthetic metadata");
        check(!containsMarker(cleaned), "PNG metadata has been removed");
        checkSamePixels(base, cleaned);
        BufferedImage result = ImageIO.read(new ByteArrayInputStream(cleaned));
        check((result.getRGB(0, 0) >>> 24) == 128, "PNG alpha preserved");
    }

    private static void testInvalidInput() throws IOException {
        byte[] jpeg = fixture("jpeg", BufferedImage.TYPE_INT_RGB);
        byte[] png = fixture("png", BufferedImage.TYPE_INT_ARGB);
        checkRejected(Arrays.copyOf(jpeg, jpeg.length - 3), false, "truncated JPEG");
        checkRejected(Arrays.copyOf(png, png.length - 3), true, "truncated PNG");
        checkRejected(insert(jpeg, jpeg.length, new byte[] {1}), false, "JPEG trailing bytes");
        checkRejected(insert(png, png.length, new byte[] {1}), true, "PNG trailing bytes");
        checkRejected(insert(png, 33, pngChunk("acTL", "12345678")), true, "animated PNG");
        checkRejected(new byte[] {1, 2, 3}, false, "unknown JPEG signature");
        checkRejected(new byte[] {1, 2, 3}, true, "unknown PNG signature");
    }

    private static byte[] fixture(String format, int type) throws IOException {
        BufferedImage image = new BufferedImage(13, 7, type);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                image.setRGB(x, y, 0x80234567 + x * 0x20000 + y * 0x100);
            }
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        check(ImageIO.write(image, format, bytes), "fixture encoder available");
        return bytes.toByteArray();
    }

    private static byte[] pngChunk(String type, String body) throws IOException {
        byte[] tag = type.getBytes(StandardCharsets.US_ASCII);
        byte[] payload = body.getBytes(StandardCharsets.US_ASCII);
        CRC32 crc = new CRC32();
        crc.update(tag);
        crc.update(payload);
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(result)) {
            out.writeInt(payload.length);
            out.write(tag);
            out.write(payload);
            out.writeInt((int) crc.getValue());
        }
        return result.toByteArray();
    }

    private static byte[] insert(byte[] source, int offset, byte[] bytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(source, 0, offset);
        out.write(bytes);
        out.write(source, offset, source.length - offset);
        return out.toByteArray();
    }

    private static byte[] strip(byte[] encoded, boolean png) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(encoded));
                DataOutputStream out = new DataOutputStream(bytes)) {
            if (png) {
                MediaSanitizer.stripPngMetadata(in, out);
            } else {
                MediaSanitizer.stripJpegMetadata(in, out);
            }
        }
        return bytes.toByteArray();
    }

    private static void checkSamePixels(byte[] before, byte[] after) throws IOException {
        BufferedImage original = ImageIO.read(new ByteArrayInputStream(before));
        BufferedImage clean = ImageIO.read(new ByteArrayInputStream(after));
        check(original != null && clean != null, "encoded pixels decode");
        check(original.getWidth() == clean.getWidth() && original.getHeight() == clean.getHeight(),
                "dimensions preserved");
        for (int y = 0; y < original.getHeight(); y++) {
            for (int x = 0; x < original.getWidth(); x++) {
                check(original.getRGB(x, y) == clean.getRGB(x, y), "pixel preserved");
            }
        }
    }

    private static boolean containsMarker(byte[] encoded) {
        return new String(encoded, StandardCharsets.ISO_8859_1).contains(PRIVATE_MARKER);
    }

    private static void checkRejected(byte[] encoded, boolean png, String name) throws IOException {
        try {
            strip(encoded, png);
        } catch (IOException rejected) {
            assertions++;
            return;
        }
        throw new AssertionError(name + " was accepted");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        assertions++;
    }
}
