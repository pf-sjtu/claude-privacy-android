package dev.phoneroot.claudeprivacy;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.util.Size;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/** Produces a private, metadata-stripped copy of a user-selected still photo. */
public final class MediaSanitizer {
    private static final int MAX_FILE_BYTES = 48 * 1024 * 1024;
    private static final int MAX_SIDE = 4096;
    private static final int MAX_PIXELS = 12 * 1024 * 1024;
    private static final byte[] PNG_SIGNATURE = {
        (byte) 137, 80, 78, 71, 13, 10, 26, 10
    };
    private static final int PNG_IHDR = 0x49484452;
    private static final int PNG_PLTE = 0x504c5445;
    private static final int PNG_IDAT = 0x49444154;
    private static final int PNG_IEND = 0x49454e44;
    private static final int PNG_TRNS = 0x74524e53;
    private static final int PNG_ACTL = 0x6163544c;

    private MediaSanitizer() {}

    public static final class Result {
        public final File file;
        public final String mimeType;

        Result(File file, String mimeType) {
            this.file = file;
            this.mimeType = mimeType;
        }
    }

    /**
     * The destination must be the caller's private job directory. No source file is
     * modified. Unsupported media, failures and cancellations never return the source URI.
     */
    public static Result sanitize(Context context, Uri input, String declaredMime, File directory)
            throws IOException {
        if (input == null || !"content".equals(input.getScheme())) {
            throw new IOException("请选择 Android 文件选择器提供的媒体。");
        }
        String mime = declaredMime == null ? "" : declaredMime.toLowerCase(Locale.ROOT);
        if (mime.startsWith("video/")) {
            throw unsupportedVideo();
        }
        if (!directory.isDirectory()) {
            throw new IOException("媒体处理目录不可用。");
        }

        File source = null;
        File encoded = null;
        File result = null;
        Bitmap bitmap = null;
        boolean complete = false;
        try {
            source = File.createTempFile("media-source-", ".tmp", directory);
            copyBoundedSource(context, input, source);
            checkStillContainer(source);
            bitmap = decodeStill(source);
            checkInterrupted();

            boolean png = bitmap.hasAlpha();
            encoded = File.createTempFile("media-encode-", ".tmp", directory);
            try (BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(encoded))) {
                if (!bitmap.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG,
                        93, out)) {
                    throw new IOException("无法生成净化后的照片。");
                }
            }
            bitmap.recycle();
            bitmap = null;

            result = File.createTempFile("attachment-", png ? ".png" : ".jpg", directory);
            try (DataInputStream in = open(encoded);
                    DataOutputStream out = new DataOutputStream(
                            new BufferedOutputStream(new FileOutputStream(result)))) {
                if (png) {
                    stripPngMetadata(in, out);
                } else {
                    stripJpegMetadata(in, out);
                }
            }
            checkInterrupted();
            complete = true;
            return new Result(result, png ? "image/png" : "image/jpeg");
        } catch (OutOfMemoryError error) {
            throw new IOException("照片超出手机可处理的内存范围。");
        } catch (RuntimeException error) {
            throw new IOException("无法安全处理选中的媒体，未返回原件。");
        } finally {
            if (bitmap != null) {
                bitmap.recycle();
            }
            delete(source);
            delete(encoded);
            if (!complete) {
                delete(result);
            }
        }
    }

    private static void copyBoundedSource(Context context, Uri uri, File target) throws IOException {
        try (InputStream in = context.getContentResolver().openInputStream(uri);
                BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(target))) {
            if (in == null) {
                throw new IOException("选中的媒体不可读取。");
            }
            byte[] buffer = new byte[32768];
            int remaining = MAX_FILE_BYTES;
            int size;
            while ((size = in.read(buffer)) != -1) {
                checkInterrupted();
                if (size > remaining) {
                    throw new IOException("媒体超过 48 MiB 的本地处理上限。");
                }
                out.write(buffer, 0, size);
                remaining -= size;
            }
        } catch (SecurityException error) {
            throw new IOException("Android 未授权读取选中的媒体。");
        }
    }

    private static void checkStillContainer(File source) throws IOException {
        byte[] header = new byte[12];
        try (DataInputStream input = open(source)) {
            input.readFully(header);
        }
        if (Arrays.equals(PNG_SIGNATURE, Arrays.copyOf(header, PNG_SIGNATURE.length))) {
            checkPngIsStatic(source);
        } else if ((header[0] & 255) == 255 && (header[1] & 255) == 216) {
            return;
        } else if (ascii(header, 0, "RIFF") && ascii(header, 8, "WEBP")) {
            checkWebpIsStatic(source);
        } else if (ascii(header, 4, "ftyp")) {
            checkHeifBrand(source);
        } else {
            throw new IOException("仅支持可解码的静态 JPEG、PNG、WebP 和 HEIF 照片。");
        }
    }

    private static void checkHeifBrand(File source) throws IOException {
        try (DataInputStream in = open(source)) {
            int boxBytes = in.readInt();
            if (boxBytes < 16 || boxBytes > 4096 || (boxBytes & 3) != 0) {
                throw unsupportedVideo();
            }
            if (in.readInt() != 0x66747970) {
                throw unsupportedVideo();
            }
            byte[] brand = new byte[4];
            in.readFully(brand);
            boolean stillImage = isStillHeifBrand(brand);
            rejectSequenceBrand(brand);
            in.readInt(); // Minor version
            for (int offset = 16; offset < boxBytes; offset += 4) {
                in.readFully(brand);
                stillImage |= isStillHeifBrand(brand);
                rejectSequenceBrand(brand);
            }
            if (!stillImage) {
                throw unsupportedVideo();
            }
        }
    }

    private static boolean isStillHeifBrand(byte[] brand) {
        return ascii(brand, 0, "heic") || ascii(brand, 0, "heix")
                || ascii(brand, 0, "heim") || ascii(brand, 0, "heis");
    }

    private static void rejectSequenceBrand(byte[] brand) throws IOException {
        if (ascii(brand, 0, "hevc") || ascii(brand, 0, "hevx")
                || ascii(brand, 0, "hevm") || ascii(brand, 0, "hevs")
                || ascii(brand, 0, "msf1") || ascii(brand, 0, "avis")) {
            throw new IOException("动态照片和图像序列暂不支持净化。");
        }
    }

    private static void checkWebpIsStatic(File source) throws IOException {
        try (DataInputStream in = open(source)) {
            skipFully(in, 12);
            while (true) {
                int first = in.read();
                if (first == -1) return;
                int chunk = (first << 24) | (in.readUnsignedByte() << 16)
                        | (in.readUnsignedByte() << 8) | in.readUnsignedByte();
                int length = checkedLength(Integer.reverseBytes(in.readInt()));
                if (chunk == 0x414e494d || chunk == 0x414e4d46) {
                    throw new IOException("动态 WebP 暂不支持净化。");
                }
                if (chunk == 0x56503858) {
                    if (length < 1 || (in.readUnsignedByte() & 2) != 0) {
                        throw new IOException("动态或无效的 WebP 暂不支持净化。");
                    }
                    skipFully(in, length - 1);
                } else {
                    skipFully(in, length);
                }
                skipFully(in, length & 1);
            }
        }
    }

    private static void checkPngIsStatic(File source) throws IOException {
        try (DataInputStream in = open(source)) {
            readPngSignature(in);
            while (true) {
                int length = checkedLength(in.readInt());
                int chunk = in.readInt();
                if (chunk == PNG_ACTL) {
                    throw new IOException("动态 PNG 暂不支持净化。");
                }
                skipFully(in, length + 4);
                if (chunk == PNG_IEND) return;
            }
        }
    }

    // The checked-in SDK stubs are older than ImageDecoder. Resolve these documented
    // API 28 members at runtime to use Android's orientation-aware still-image decoder.
    private static Bitmap decodeStill(File file) throws IOException {
        try {
            Class<?> decoder = Class.forName("android.graphics.ImageDecoder");
            Class<?> source = Class.forName("android.graphics.ImageDecoder$Source");
            Class<?> listener = Class.forName("android.graphics.ImageDecoder$OnHeaderDecodedListener");
            Class<?> info = Class.forName("android.graphics.ImageDecoder$ImageInfo");
            Class<?> colorSpace = Class.forName("android.graphics.ColorSpace");
            Class<?> namedColor = Class.forName("android.graphics.ColorSpace$Named");
            Object srgb = colorSpace.getMethod("get", namedColor)
                    .invoke(null, namedColor.getField("SRGB").get(null));
            Object imageSource = decoder.getMethod("createSource", File.class).invoke(null, file);
            Object headerListener = Proxy.newProxyInstance(listener.getClassLoader(),
                    new Class<?>[] {listener}, new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args)
                            throws Exception {
                        if (!"onHeaderDecoded".equals(method.getName())) return null;
                        String mime = (String) info.getMethod("getMimeType").invoke(args[1]);
                        if (!isSupportedPhoto(mime)
                                || Boolean.TRUE.equals(info.getMethod("isAnimated").invoke(args[1]))) {
                            throw new IllegalArgumentException("Unaccepted image format");
                        }
                        Size size = (Size) info.getMethod("getSize").invoke(args[1]);
                        int width = size.getWidth();
                        int height = size.getHeight();
                        if (width <= 0 || height <= 0) {
                            throw new IllegalArgumentException("Invalid image dimensions");
                        }
                        double scale = Math.min(1.0,
                                Math.min((double) MAX_SIDE / Math.max(width, height),
                                        Math.sqrt((double) MAX_PIXELS / ((long) width * height))));
                        decoder.getMethod("setTargetSize", int.class, int.class).invoke(args[0],
                                Math.max(1, (int) Math.floor(width * scale)),
                                Math.max(1, (int) Math.floor(height * scale)));
                        decoder.getMethod("setAllocator", int.class).invoke(args[0],
                                decoder.getField("ALLOCATOR_SOFTWARE").getInt(null));
                        decoder.getMethod("setTargetColorSpace", colorSpace).invoke(args[0], srgb);
                        return null;
                    }
                });
            Bitmap bitmap = (Bitmap) decoder.getMethod("decodeBitmap", source, listener)
                    .invoke(null, imageSource, headerListener);
            if (bitmap == null) {
                throw new IOException("Android 未返回可用的照片。");
            }
            return bitmap;
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof OutOfMemoryError) {
                throw (OutOfMemoryError) error.getCause();
            }
            throw new IOException("照片不可解码、为动态图片，或格式暂不支持。");
        } catch (ReflectiveOperationException | RuntimeException error) {
            throw new IOException("当前系统不支持安全的照片解码。");
        }
    }

    private static boolean isSupportedPhoto(String mime) {
        return "image/jpeg".equals(mime) || "image/png".equals(mime)
                || "image/webp".equals(mime) || "image/heif".equals(mime)
                || "image/heic".equals(mime);
    }

    static void stripPngMetadata(DataInputStream in, DataOutputStream out) throws IOException {
        readPngSignature(in);
        out.write(PNG_SIGNATURE);
        boolean first = true;
        boolean pixels = false;
        while (true) {
            checkInterrupted();
            int length = checkedLength(in.readInt());
            int chunk = in.readInt();
            if (first != (chunk == PNG_IHDR) || (first && length != 13)) {
                throw new IOException("净化后的 PNG 头无效。");
            }
            first = false;
            if (chunk == PNG_ACTL) {
                throw new IOException("净化后的 PNG 意外包含动画。");
            }
            if (chunk == PNG_IHDR || chunk == PNG_PLTE || chunk == PNG_IDAT
                    || chunk == PNG_IEND || (chunk == PNG_TRNS && length <= 256)) {
                out.writeInt(length);
                out.writeInt(chunk);
                copyExactly(in, out, length + 4);
            } else if ((chunk & 0x20000000) != 0) {
                skipFully(in, length + 4);
            } else {
                throw new IOException("净化后的 PNG 含未知必要数据。");
            }
            pixels |= chunk == PNG_IDAT;
            if (chunk == PNG_IEND) {
                if (!pixels || length != 0 || in.read() != -1) {
                    throw new IOException("净化后的 PNG 尾无效。");
                }
                return;
            }
        }
    }

    static void stripJpegMetadata(DataInputStream in, DataOutputStream out) throws IOException {
        if (in.readUnsignedShort() != 0xffd8) {
            throw new IOException("净化后的 JPEG 头无效。");
        }
        out.writeShort(0xffd8);
        boolean pixels = false;
        int marker = nextJpegMarker(in);
        while (marker != 0xd9) {
            checkInterrupted();
            if (marker == 0 || marker == 1 || (marker >= 0xd0 && marker <= 0xd8)) {
                throw new IOException("净化后的 JPEG 标记无效。");
            }
            int length = in.readUnsignedShort();
            if (length < 2) throw new IOException("净化后的 JPEG 段长度无效。");
            if ((marker >= 0xe0 && marker <= 0xef) || marker == 0xfe) {
                skipFully(in, length - 2);
            } else {
                out.writeShort(0xff00 | marker);
                out.writeShort(length);
                copyExactly(in, out, length - 2);
            }
            if (marker == 0xda) {
                pixels = true;
                marker = copyJpegScan(in, out);
            } else {
                marker = nextJpegMarker(in);
            }
        }
        if (!pixels || in.read() != -1) {
            throw new IOException("净化后的 JPEG 尾无效。");
        }
        out.writeShort(0xffd9);
    }

    private static int nextJpegMarker(DataInputStream in) throws IOException {
        if (in.readUnsignedByte() != 0xff) throw new IOException("净化后的 JPEG 缺少标记。");
        int marker;
        do {
            marker = in.readUnsignedByte();
        } while (marker == 0xff);
        return marker;
    }

    private static int copyJpegScan(DataInputStream in, DataOutputStream out) throws IOException {
        int bytes = 0;
        while (true) {
            if ((bytes++ & 32767) == 0) checkInterrupted();
            int value = in.readUnsignedByte();
            if (value != 0xff) {
                out.writeByte(value);
            } else {
                int marker;
                do {
                    marker = in.readUnsignedByte();
                } while (marker == 0xff);
                if (marker == 0 || (marker >= 0xd0 && marker <= 0xd7)) {
                    out.writeShort(0xff00 | marker);
                } else {
                    return marker;
                }
            }
        }
    }

    private static void readPngSignature(DataInputStream in) throws IOException {
        byte[] header = new byte[PNG_SIGNATURE.length];
        in.readFully(header);
        if (!Arrays.equals(PNG_SIGNATURE, header)) throw new IOException("PNG 文件头无效。");
    }

    private static int checkedLength(int length) throws IOException {
        if (length < 0 || length > MAX_FILE_BYTES) throw new IOException("媒体文件结构无效。");
        return length;
    }

    private static void copyExactly(DataInputStream in, DataOutputStream out, int remaining)
            throws IOException {
        byte[] bytes = new byte[32768];
        while (remaining > 0) {
            checkInterrupted();
            int size = Math.min(remaining, bytes.length);
            in.readFully(bytes, 0, size);
            out.write(bytes, 0, size);
            remaining -= size;
        }
    }

    private static void skipFully(DataInputStream in, int remaining) throws IOException {
        while (remaining > 0) {
            checkInterrupted();
            int count = in.skipBytes(remaining);
            if (count == 0) {
                if (in.read() == -1) throw new EOFException();
                count = 1;
            }
            remaining -= count;
        }
    }

    private static DataInputStream open(File file) throws IOException {
        return new DataInputStream(new BufferedInputStream(new FileInputStream(file)));
    }

    private static boolean ascii(byte[] bytes, int offset, String value) {
        byte[] expected = value.getBytes(StandardCharsets.US_ASCII);
        for (int i = 0; i < expected.length; i++) {
            if (bytes[offset + i] != expected[i]) return false;
        }
        return true;
    }

    private static IOException unsupportedVideo() {
        return new IOException("视频需要完整转码后才能安全发送。当前版本会保留原文件并阻止上传。");
    }

    private static void checkInterrupted() throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new IOException("媒体处理已取消。");
    }

    private static void delete(File file) {
        if (file != null) file.delete();
    }
}
