package dev.phoneroot.claudeprivacy;

import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.media.AudioFormat;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.SystemClock;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;

/** Creates a new AVC/AAC MP4 from decoded pictures and PCM audio. */
public final class VideoSanitizer {
    private static final String AVC = "video/avc";
    private static final String AAC = "audio/mp4a-latm";
    private static final long MAX_DURATION_US = 60_000_000L;
    private static final long MAX_PREROLL_US = 500_000L;
    private static final int MAX_BYTES = 64 * 1024 * 1024;
    private static final int MAX_PACKET = 8 * 1024 * 1024;
    private static final long CODEC_WAIT_US = 10_000;
    private static final int YUV = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible;
    private static final int PARTIAL_FRAME_FLAG = 8; // MediaCodec.BUFFER_FLAG_PARTIAL_FRAME, API 26.

    private VideoSanitizer() {}

    public static File sanitize(Context context, Uri input, File directory) throws IOException {
        return sanitize(context, input, directory, false);
    }

    public static File sanitize(Context context, Uri input, File directory, boolean removeAudio) throws IOException {
        if (input == null || !"content".equals(input.getScheme()) || !directory.isDirectory()) {
            throw new IOException("请选择 Android 文件选择器提供的视频。");
        }
        long deadline = SystemClock.elapsedRealtime() + 150_000L;
        File source = null, videoPackets = null, audioPackets = null, result = null;
        boolean complete = false;
        try {
            source = File.createTempFile("video-source-", ".tmp", directory);
            copySource(context, input, source, deadline);
            checkInputTransform(source);
            Tracks inputTracks = inspect(source, removeAudio);
            videoPackets = File.createTempFile("video-frames-", ".tmp", directory);
            Encoded video = encode(source, inputTracks.video, videoPackets, deadline);
            Encoded audio = null;
            if (inputTracks.audio != null) {
                audioPackets = File.createTempFile("audio-frames-", ".tmp", directory);
                audio = encode(source, inputTracks.audio, audioPackets, deadline);
            }
            result = File.createTempFile("attachment-", ".mp4", directory);
            mux(result, video, audio, inputTracks.rotation, deadline);
            scrubOutput(result);
            // Inspect all output tracks even when input audio was excluded.
            Tracks outputTracks = inspect(result, false);
            if (outputTracks.rotation != inputTracks.rotation
                    || outputTracks.video.width != inputTracks.video.width
                    || outputTracks.video.height != inputTracks.video.height
                    || !matchesDuration(outputTracks.video, inputTracks.video)
                    || (outputTracks.audio != null) != (inputTracks.audio != null)
                    || (outputTracks.audio != null
                        && (outputTracks.audio.channels != inputTracks.audio.channels
                            || outputTracks.audio.sampleRate != inputTracks.audio.sampleRate
                            || !matchesDuration(outputTracks.audio, inputTracks.audio)))) {
                throw new IOException("净化后的画面朝向、尺寸、时长或音轨校验失败。");
            }
            checkTime(deadline);
            complete = true;
            return result;
        } catch (RuntimeException | ReflectiveOperationException error) {
            throw new IOException("手机无法安全转码此视频，原文件未交给 Claude。");
        } finally {
            discard(source);
            discard(videoPackets);
            discard(audioPackets);
            if (!complete) discard(result);
        }
    }

    private static void copySource(Context context, Uri uri, File target, long deadline)
            throws IOException {
        byte[] bytes = new byte[32 * 1024];
        int left = MAX_BYTES;
        try (InputStream in = context.getContentResolver().openInputStream(uri);
                BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(target))) {
            if (in == null) throw new IOException("无法读取选中的视频。");
            for (int count; (count = in.read(bytes)) != -1;) {
                checkTime(deadline);
                if (count > left) throw new IOException("视频超过 64 MiB 的本地处理上限。");
                out.write(bytes, 0, count);
                left -= count;
            }
        }
    }

    private static Tracks inspect(File source, boolean removeAudio) throws IOException {
        MediaExtractor reader = new MediaExtractor();
        MediaMetadataRetriever metadata = new MediaMetadataRetriever();
        try {
            reader.setDataSource(source.getPath());
            metadata.setDataSource(source.getPath());
            String angle = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            int rotation = angle == null ? 0 : Integer.parseInt(angle);
            if (rotation != 0 && rotation != 90 && rotation != 180 && rotation != 270) {
                throw new IOException("不支持此视频的显示变换。");
            }
            Track video = null, audio = null;
            for (int index = 0; index < reader.getTrackCount(); index++) {
                MediaFormat f = reader.getTrackFormat(index);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (removeAudio && mime != null && mime.startsWith("audio/")) continue;
                long duration = f.containsKey(MediaFormat.KEY_DURATION)
                        ? f.getLong(MediaFormat.KEY_DURATION) : -1;
                if (duration <= 0 || duration > MAX_DURATION_US + 150_000) {
                    throw new IOException("仅支持时长可确认且不超过约 60 秒的视频。");
                }
                if (mime != null && mime.startsWith("video/") && video == null) {
                    video = new Track(index, f, true);
                } else if (mime != null && mime.startsWith("audio/") && audio == null) {
                    audio = new Track(index, f, false);
                } else {
                    throw new IOException("无法完整保留此视频的轨道。");
                }
            }
            if (video == null) throw new IOException("没有找到可净化的视频轨道。");
            return new Tracks(video, audio, rotation);
        } finally {
            reader.release();
            metadata.release();
        }
    }

    private static Encoded encode(File source, Track track, File spool, long deadline)
            throws IOException, ReflectiveOperationException {
        MediaExtractor reader = new MediaExtractor();
        MediaCodec decoder = null, encoder = null;
        try (PacketSink sink = new PacketSink(spool, track.video)) {
            reader.setDataSource(source.getPath());
            reader.selectTrack(track.index);
            Method getSampleSize = MediaExtractor.class.getMethod("getSampleSize");
            long firstTime = reader.getSampleTime();
            if (firstTime < -MAX_PREROLL_US) throw new IOException("视频预滚超出处理范围。");
            long decoderOffset = Math.max(0, -firstTime);
            decoder = MediaCodec.createDecoderByType(track.format.getString(MediaFormat.KEY_MIME));
            encoder = MediaCodec.createEncoderByType(track.video ? AVC : AAC);
            decoder.configure(track.format, null, null, 0);
            encoder.configure(track.encoding(), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoder.start();
            decoder.start();

            boolean readerDone = false, decoderDone = false;
            int decoded = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (!decoderDone) {
                checkTime(deadline);
                sink.drain(encoder, 0);
                if (!readerDone) {
                    readerDone = feed(reader, decoder, getSampleSize, decoderOffset);
                }
                int index = decoder.dequeueOutputBuffer(info, CODEC_WAIT_US);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track.checkDecodedFormat(decoder.getOutputFormat());
                } else if (index >= 0) {
                    try {
                        if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            info.presentationTimeUs -= decoderOffset;
                            if (++decoded > (track.video ? 3_600 : 12_000)
                                    || info.presentationTimeUs > MAX_DURATION_US
                                    || (info.flags & PARTIAL_FRAME_FLAG) != 0) {
                                throw new IOException("视频轨道的时间戳或帧数超出处理范围。");
                            }
                            if (info.presentationTimeUs < 0) {
                                decoded--;
                            } else if (track.video) {
                                copyFrame(decoder, index, encoder, sink, track, info, deadline);
                            } else {
                                copyPcm(decoder, index, encoder, sink, track, info, deadline);
                            }
                        }
                        decoderDone = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    } finally {
                        decoder.releaseOutputBuffer(index, false);
                    }
                }
            }
            if (decoded == 0) throw new IOException("视频或音轨无法完整解码。");
            int end = encoderInput(encoder, sink, deadline);
            encoder.queueInputBuffer(end, 0, 0, Math.max(0, info.presentationTimeUs),
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            while (!sink.eos) {
                checkTime(deadline);
                sink.drain(encoder, CODEC_WAIT_US);
            }
            if (sink.format == null || sink.count == 0 || (track.video && sink.count != decoded)) {
                throw new IOException("视频或音轨无法完整编码。");
            }
            return new Encoded(spool, sink.format);
        } finally {
            release(encoder);
            release(decoder);
            reader.release();
        }
    }

    private static boolean feed(MediaExtractor reader, MediaCodec decoder, Method getSampleSize,
                                long decoderOffset)
            throws IOException, ReflectiveOperationException {
        int index = decoder.dequeueInputBuffer(0);
        if (index < 0) return false;
        ByteBuffer data = decoder.getInputBuffer(index);
        if (data == null) throw new IOException("解码缓冲区不可用。");
        data.clear();
        long pts = reader.getSampleTime();
        long size = ((Number) getSampleSize.invoke(reader)).longValue();
        if (size == -1) {
            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            return true;
        }
        int flags = reader.getSampleFlags();
        if (pts < -decoderOffset || pts > MAX_DURATION_US) throw new IOException("视频样本时间戳超出范围。");
        if (size < 1 || size > data.remaining()) throw new IOException("视频样本超过解码缓冲区容量。");
        if ((flags & ~MediaExtractor.SAMPLE_FLAG_SYNC) != 0) throw new IOException("视频样本分段或加密。");
        if (reader.readSampleData(data, 0) != size) {
            throw new IOException("视频样本读取不完整。");
        }
        decoder.queueInputBuffer(index, 0, (int) size, pts + decoderOffset,
                flags & MediaExtractor.SAMPLE_FLAG_SYNC);
        reader.advance();
        return false;
    }

    private static int encoderInput(MediaCodec encoder, PacketSink sink, long deadline)
            throws IOException {
        for (;;) {
            checkTime(deadline);
            sink.drain(encoder, 0);
            int index = encoder.dequeueInputBuffer(CODEC_WAIT_US);
            if (index >= 0) return index;
            if (sink.eos) throw new IOException("编码器提前结束。");
        }
    }

    private static void copyFrame(MediaCodec decoder, int index, MediaCodec encoder,
                                  PacketSink sink, Track track, MediaCodec.BufferInfo info,
                                  long deadline) throws IOException {
        Image frame = decoder.getOutputImage(index);
        int input = encoderInput(encoder, sink, deadline);
        ByteBuffer storage = encoder.getInputBuffer(input);
        if (storage == null || frame == null) {
            throw new IOException("手机编解码器未提供可用的视频图像。");
        }
        int length = storage.capacity();
        if (length < track.width * track.height * 3 / 2 || length > MAX_PACKET) {
            throw new IOException("手机视频编码器缓冲区尺寸不可用。");
        }
        Image target = encoder.getInputImage(input);
        if (target == null || frame.getFormat() != ImageFormat.YUV_420_888
                || target.getFormat() != ImageFormat.YUV_420_888) {
            throw new IOException("手机编解码器不支持安全的视频图像交接。");
        }
        Rect sourceCrop = frame.getCropRect();
        Rect targetCrop = target.getCropRect();
        if (sourceCrop.width() != track.width || sourceCrop.height() != track.height
                || targetCrop.width() < track.width || targetCrop.height() < track.height
                || ((sourceCrop.left | sourceCrop.top | targetCrop.left | targetCrop.top) & 1) != 0) {
            throw new IOException("无法保留此视频的画面裁剪和尺寸。");
        }
        Image.Plane[] source = frame.getPlanes(), dest = target.getPlanes();
        for (int i = 0; i < 3; i++) {
            int shift = i == 0 ? 0 : 1;
            copyPlane(source[i].getBuffer(), source[i].getRowStride(), source[i].getPixelStride(),
                    sourceCrop.left >> shift, sourceCrop.top >> shift,
                    dest[i].getBuffer(), dest[i].getRowStride(), dest[i].getPixelStride(),
                    targetCrop.left >> shift, targetCrop.top >> shift,
                    track.width >> shift, track.height >> shift);
        }
        encoder.queueInputBuffer(input, 0, length, info.presentationTimeUs, 0);
    }

    static void copyPlane(ByteBuffer source, int sourceRow, int sourcePixel, int sourceX, int sourceY,
                          ByteBuffer dest, int destRow, int destPixel, int destX, int destY,
                          int width, int height) throws IOException {
        ByteBuffer from = source.duplicate(), to = dest.duplicate();
        int sourceStart = planeStart(from, sourceRow, sourcePixel, sourceX, sourceY, width, height);
        int destStart = planeStart(to, destRow, destPixel, destX, destY, width, height);
        byte[] row = sourcePixel == 1 && destPixel == 1 ? new byte[width] : null;
        for (int y = 0; y < height; y++) {
            int a = sourceStart + y * sourceRow, b = destStart + y * destRow;
            if (row != null) {
                from.position(a);
                from.get(row, 0, width);
                to.position(b);
                to.put(row, 0, width);
            } else {
                for (int x = 0; x < width; x++) {
                    to.put(b + x * destPixel, from.get(a + x * sourcePixel));
                }
            }
        }
    }

    private static int planeStart(ByteBuffer plane, int stride, int pixel, int x, int y,
                                  int width, int height) throws IOException {
        long start = plane.position() + (long) y * stride + (long) x * pixel;
        long end = start + (long) (height - 1) * stride + (long) (width - 1) * pixel;
        if (x < 0 || y < 0 || width <= 0 || height <= 0 || pixel <= 0
                || stride < (long) (x + width - 1) * pixel + 1
                || start < plane.position() || end >= plane.limit()) {
            throw new IOException("视频平面的尺寸或步幅无效。");
        }
        return (int) start;
    }

    private static void copyPcm(MediaCodec decoder, int index, MediaCodec encoder,
                                PacketSink sink, Track track, MediaCodec.BufferInfo info,
                                long deadline) throws IOException {
        ByteBuffer pcm = sampleBuffer(decoder, index, info);
        int frameBytes = track.channels * 2;
        if (info.size % frameBytes != 0) throw new IOException("音轨 PCM 样本不完整。");
        int copied = 0;
        while (pcm.hasRemaining()) {
            int i = encoderInput(encoder, sink, deadline);
            ByteBuffer input = encoder.getInputBuffer(i);
            if (input == null || input.capacity() < frameBytes) {
                throw new IOException("手机音频编码器缓冲区不可用。");
            }
            input.clear();
            int length = Math.min(pcm.remaining(), input.remaining());
            length -= length % frameBytes;
            ByteBuffer part = pcm.duplicate();
            part.limit(pcm.position() + length);
            input.put(part);
            pcm.position(pcm.position() + length);
            long pts = info.presentationTimeUs + (copied / frameBytes) * 1_000_000L / track.sampleRate;
            encoder.queueInputBuffer(i, 0, length, pts, 0);
            copied += length;
        }
    }

    private static ByteBuffer sampleBuffer(MediaCodec codec, int index, MediaCodec.BufferInfo info)
            throws IOException {
        ByteBuffer buffer = codec.getOutputBuffer(index);
        if (buffer == null || info.offset < 0 || (long) info.offset + info.size > buffer.capacity()) {
            throw new IOException("编解码器返回了不完整的媒体缓冲区。");
        }
        ByteBuffer view = buffer.duplicate();
        view.clear();
        view.position(info.offset);
        view.limit(info.offset + info.size);
        return view;
    }

    private static void mux(File result, Encoded video, Encoded audio, int rotation, long deadline)
            throws IOException {
        MediaMuxer muxer = new MediaMuxer(result.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        try (PacketReader pictures = new PacketReader(video.spool);
                PacketReader sound = audio == null ? null : new PacketReader(audio.spool)) {
            int videoIndex = muxer.addTrack(video.format);
            int audioIndex = audio == null ? -1 : muxer.addTrack(audio.format);
            muxer.setOrientationHint(rotation);
            muxer.start();
            ByteBuffer sample = ByteBuffer.allocateDirect(MAX_PACKET);
            Packet v = pictures.next(), a = sound == null ? null : sound.next();
            while (v != null || a != null) {
                checkTime(deadline);
                if (a == null || (v != null && v.info.presentationTimeUs <= a.info.presentationTimeUs)) {
                    v.write(muxer, videoIndex, sample);
                    v = pictures.next();
                } else {
                    a.write(muxer, audioIndex, sample);
                    a = sound.next();
                }
                if (result.length() > MAX_BYTES) throw new IOException("净化输出超过本地大小上限。");
            }
            muxer.stop();
            if (result.length() == 0 || result.length() > MAX_BYTES) {
                throw new IOException("净化输出不完整或超出大小上限。");
            }
        } finally {
            muxer.release();
        }
    }

    private static void checkInputTransform(File file) throws IOException {
        try (RandomAccessFile data = new RandomAccessFile(file, "r")) {
            Box first = box(data, 0, data.length());
            if (first.type != code("ftyp")) throw new IOException("仅支持 MP4 或 MOV 容器的视频。");
            visitBoxes(data, 0, data.length(), 0, false);
        }
    }

    static void scrubOutput(File file) throws IOException {
        try (RandomAccessFile data = new RandomAccessFile(file, "rw")) {
            visitBoxes(data, 0, data.length(), 0, true);
        }
    }

    private static void visitBoxes(RandomAccessFile data, long position, long end,
                                   int depth, boolean scrub) throws IOException {
        if (depth > 8) throw new IOException("视频容器层级无效。");
        int count = 0;
        while (position < end) {
            if (++count > 1_000) throw new IOException("视频容器结构超出处理范围。");
            Box current = box(data, position, end);
            int type = current.type;
            if (type == code("moov") || type == code("trak") || type == code("mdia")
                    || (scrub && (type == code("minf") || type == code("stbl")
                                  || type == code("dinf") || type == code("edts")))) {
                visitBoxes(data, current.payload, current.end, depth + 1, scrub);
            } else if (scrub && (type == code("mvhd") || type == code("tkhd") || type == code("mdhd"))) {
                long timestamps = version(data, current) == 0 ? 8 : 16;
                if (current.end - current.payload < 4 + timestamps) {
                    throw new IOException("净化后的视频时间字段无效。");
                }
                zero(data, current.payload + 4, timestamps);
            } else if (!scrub && type == code("tkhd")) {
                verifyRotationMatrix(data, current);
            } else if (scrub && isMetadata(type)) {
                data.seek(position + 4);
                data.writeInt(code("free"));
                zero(data, current.payload, current.end - current.payload);
            }
            position = current.end;
        }
    }

    private static boolean isMetadata(int type) {
        return type == code("udta") || type == code("meta") || type == code("uuid")
                || type == code("XMP_") || type == code("loci") || type == code("free")
                || (type >>> 24) == 0xa9;
    }

    private static void verifyRotationMatrix(RandomAccessFile data, Box b) throws IOException {
        long offset = b.payload + (version(data, b) == 0 ? 40 : 52);
        if (b.end - offset < 36) throw new IOException("视频矩阵不完整。");
        data.seek(offset);
        int a = data.readInt(), c = data.readInt(), u = data.readInt();
        int d = data.readInt(), e = data.readInt(), v = data.readInt();
        data.readInt(); // Translation may vary for an orthogonal rotation.
        data.readInt();
        int w = data.readInt(), unit = 65_536;
        boolean orthogonal = ((a == unit || a == -unit) && a == e && c == 0 && d == 0)
                || ((c == unit || c == -unit) && c == -d && a == 0 && e == 0);
        if (!orthogonal || u != 0 || v != 0 || w != 0x40000000) {
            throw new IOException("无法完整保留视频的镜像、缩放或透视变换。");
        }
    }

    private static int version(RandomAccessFile data, Box box) throws IOException {
        if (box.payload == box.end) throw new IOException("视频容器头不完整。");
        data.seek(box.payload);
        int version = data.readUnsignedByte();
        if (version > 1) throw new IOException("不支持此版本的视频容器头。");
        return version;
    }

    private static Box box(RandomAccessFile data, long position, long parentEnd) throws IOException {
        if (parentEnd - position < 8) throw new IOException("视频容器盒不完整。");
        data.seek(position);
        long size = Integer.toUnsignedLong(data.readInt());
        int type = data.readInt();
        int header = 8;
        if (size == 1) {
            if (parentEnd - position < 16) throw new IOException("视频容器扩展头不完整。");
            size = data.readLong();
            header = 16;
        } else if (size == 0) {
            size = parentEnd - position;
        }
        if (size < header || size > parentEnd - position) throw new IOException("视频容器尺寸无效。");
        return new Box(type, position + header, position + size);
    }

    private static int code(String text) {
        return text.charAt(0) << 24 | text.charAt(1) << 16 | text.charAt(2) << 8 | text.charAt(3);
    }

    private static void zero(RandomAccessFile data, long offset, long size) throws IOException {
        byte[] bytes = new byte[4096];
        data.seek(offset);
        while (size > 0) {
            int n = (int) Math.min(size, bytes.length);
            data.write(bytes, 0, n);
            size -= n;
        }
    }

    private static int integer(MediaFormat f, String key, int fallback) {
        return f.containsKey(key) ? f.getInteger(key) : fallback;
    }

    private static boolean matchesDuration(Track actual, Track input) {
        return Math.abs(actual.durationUs - input.durationUs) <= 150_000;
    }

    private static void checkTime(long deadline) throws IOException {
        if (Thread.currentThread().isInterrupted() || SystemClock.elapsedRealtime() > deadline) {
            throw new IOException("视频净化超时或已取消。");
        }
    }

    private static void release(MediaCodec codec) {
        if (codec != null) {
            try { codec.release(); } catch (RuntimeException ignored) { }
        }
    }

    private static void discard(File file) {
        if (file != null) file.delete();
    }

    private static final class Track {
        final MediaFormat format;
        final int index, width, height, fps, channels, sampleRate;
        final long durationUs;
        final boolean video;

        Track(int index, MediaFormat f, boolean video) throws IOException {
            this.index = index;
            this.format = f;
            this.video = video;
            durationUs = f.getLong(MediaFormat.KEY_DURATION);
            if (video) {
                width = f.getInteger(MediaFormat.KEY_WIDTH);
                height = f.getInteger(MediaFormat.KEY_HEIGHT);
                fps = integer(f, MediaFormat.KEY_FRAME_RATE, 30);
                channels = sampleRate = 0;
                if (width < 16 || height < 16 || width > 1_920 || height > 1_920
                        || ((width | height) & 1) != 0 || (long) width * height > 2_073_600
                        || fps < 1 || fps > 60
                        || integer(f, "sar-width", 1) != integer(f, "sar-height", 1)
                        || integer(f, "color-standard", 0) == 6
                        || integer(f, "color-transfer", 0) >= 6) {
                    throw new IOException("仅支持尺寸、帧率及色彩可安全转码的 SDR 视频。");
                }
                f.setInteger(MediaFormat.KEY_COLOR_FORMAT, YUV);
                f.setInteger("rotation-degrees", 0);
            } else {
                width = height = fps = 0;
                channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                if (channels < 1 || channels > 2
                        || (sampleRate != 16_000 && sampleRate != 22_050 && sampleRate != 24_000
                            && sampleRate != 32_000 && sampleRate != 44_100 && sampleRate != 48_000)) {
                    throw new IOException("无法完整保留此视频的音轨格式。");
                }
            }
        }

        MediaFormat encoding() {
            if (video) {
                MediaFormat format = MediaFormat.createVideoFormat(AVC, width, height);
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT, YUV);
                format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
                format.setInteger(MediaFormat.KEY_BIT_RATE,
                        Math.min(8_000_000, Math.max(320_000, width * height * fps / 8)));
                format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
                format.setInteger("profile", MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline);
                for (String key : new String[]{"color-standard", "color-range", "color-transfer"}) {
                    if (this.format.containsKey(key)) format.setInteger(key, this.format.getInteger(key));
                }
                return format;
            }
            MediaFormat format = MediaFormat.createAudioFormat(AAC, sampleRate, channels);
            format.setInteger(MediaFormat.KEY_BIT_RATE, channels == 1 ? 96_000 : 160_000);
            format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            return format;
        }

        void checkDecodedFormat(MediaFormat decoded) throws IOException {
            if (!video && (decoded.getInteger(MediaFormat.KEY_SAMPLE_RATE) != sampleRate
                    || decoded.getInteger(MediaFormat.KEY_CHANNEL_COUNT) != channels
                    || integer(decoded, "pcm-encoding", AudioFormat.ENCODING_PCM_16BIT)
                        != AudioFormat.ENCODING_PCM_16BIT)) {
                throw new IOException("手机解码器改变了音轨格式。");
            }
        }
    }

    private static final class PacketSink implements AutoCloseable {
        final DataOutputStream out;
        final boolean video;
        final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        MediaFormat format;
        long total;
        long previousTime = Long.MIN_VALUE;
        int count;
        boolean eos;

        PacketSink(File spool, boolean video) throws IOException {
            out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(spool)));
            this.video = video;
        }

        void drain(MediaCodec codec, long firstWait) throws IOException {
            int index = codec.dequeueOutputBuffer(info, firstWait);
            while (index != MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (format != null) throw new IOException("编码器在处理过程中改变了输出格式。");
                    format = muxFormat(codec.getOutputFormat(), video);
                } else if (index >= 0) {
                    try {
                        if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            write(sampleBuffer(codec, index, info));
                        }
                        eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    } finally {
                        codec.releaseOutputBuffer(index, false);
                    }
                    if (eos) return;
                }
                index = codec.dequeueOutputBuffer(info, 0);
            }
        }

        private void write(ByteBuffer sample) throws IOException {
            if (info.size > MAX_PACKET || (total += info.size) > MAX_BYTES
                    || info.presentationTimeUs < previousTime || info.presentationTimeUs < 0
                    || (info.flags & PARTIAL_FRAME_FLAG) != 0) {
                throw new IOException("编码后的视频数据超出安全范围或顺序无效。");
            }
            previousTime = info.presentationTimeUs;
            out.writeInt(info.size);
            out.writeLong(info.presentationTimeUs);
            out.writeInt(info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME);
            byte[] chunk = new byte[Math.min(32 * 1024, info.size)];
            while (sample.hasRemaining()) {
                int n = Math.min(chunk.length, sample.remaining());
                sample.get(chunk, 0, n);
                out.write(chunk, 0, n);
            }
            count++;
        }

        @Override
        public void close() throws IOException {
            out.close();
        }
    }

    private static MediaFormat muxFormat(MediaFormat encoded, boolean video) throws IOException {
        MediaFormat result = video
                ? MediaFormat.createVideoFormat(AVC, encoded.getInteger(MediaFormat.KEY_WIDTH),
                        encoded.getInteger(MediaFormat.KEY_HEIGHT))
                : MediaFormat.createAudioFormat(AAC, encoded.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                        encoded.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
        for (String key : new String[]{"csd-0", "csd-1"}) {
            if (!encoded.containsKey(key)) {
                if ("csd-0".equals(key)) throw new IOException("编码器未生成必要的媒体配置。");
                continue;
            }
            ByteBuffer bytes = encoded.getByteBuffer(key).duplicate();
            if (bytes.remaining() > 64 * 1024) throw new IOException("媒体配置过大。");
            byte[] copy = new byte[bytes.remaining()];
            bytes.get(copy);
            result.setByteBuffer(key, ByteBuffer.wrap(copy));
        }
        if (video) {
            for (String key : new String[]{"color-standard", "color-range", "color-transfer"}) {
                if (encoded.containsKey(key)) result.setInteger(key, encoded.getInteger(key));
            }
        }
        return result;
    }

    private static final class PacketReader implements AutoCloseable {
        final DataInputStream in;

        PacketReader(File file) throws IOException {
            in = new DataInputStream(new BufferedInputStream(new FileInputStream(file)));
        }

        Packet next() throws IOException {
            if (in.available() == 0) return null;
            int size = in.readInt();
            if (size <= 0 || size > MAX_PACKET) throw new IOException("本地媒体样本尺寸无效。");
            long pts = in.readLong();
            int flags = in.readInt();
            byte[] bytes = new byte[size];
            in.readFully(bytes);
            return new Packet(bytes, pts, flags);
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }

    private static final class Packet {
        final byte[] bytes;
        final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

        Packet(byte[] bytes, long pts, int flags) {
            this.bytes = bytes;
            info.set(0, bytes.length, pts, flags);
        }

        void write(MediaMuxer muxer, int track, ByteBuffer buffer) {
            buffer.clear();
            buffer.put(bytes);
            buffer.flip();
            muxer.writeSampleData(track, buffer, info);
        }
    }

    private static final class Tracks {
        final Track video, audio;
        final int rotation;

        Tracks(Track video, Track audio, int rotation) {
            this.video = video;
            this.audio = audio;
            this.rotation = rotation;
        }
    }

    private static final class Encoded {
        final File spool;
        final MediaFormat format;

        Encoded(File spool, MediaFormat format) {
            this.spool = spool;
            this.format = format;
        }
    }

    private static final class Box {
        final int type;
        final long payload, end;

        Box(int type, long payload, long end) {
            this.type = type;
            this.payload = payload;
            this.end = end;
        }
    }
}
