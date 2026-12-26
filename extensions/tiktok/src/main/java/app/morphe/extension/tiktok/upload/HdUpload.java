/*
 * Copyright 2026 Hushfeed contributors
 * https://github.com/SysAdminDoc/hushfeed
 */
package app.morphe.extension.tiktok.upload;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.os.Build;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.settings.SettingsStatus;

import java.lang.reflect.Field;

/**
 * TikTok's own HD upload choice, read as on while Always upload in HD is.
 *
 * <p>TikTok keeps the post page's HD switch as an int in its publish Keva repository: 0 until you
 * touch it, 1 after you turn it on, 2 after you turn it off. Its upload decision reads that int
 * and, at 1, takes the HD path whatever the upload speed or the server's default says; the
 * clip still has to pass TikTok's own high quality check (larger than the standard size or a
 * bit rate over its recode threshold) before anything is encoded differently. The same int
 * feeds the post's analytics fields, so all three reads agree.
 */
@SuppressWarnings("unused")
public final class HdUpload {
    /** The value TikTok stores after you turn its HD switch on yourself. */
    static final int USER_CHOSE_HD = 1;

    private HdUpload() {
    }

    /**
     * The HD choice TikTok should act on, given the one it stored. Paused, before the extension
     * has a context, or with the switch off, TikTok's own value goes back untouched.
     */
    public static int userChoice(int stored) {
        return isOn() ? USER_CHOSE_HD : stored;
    }

    interface Encoder {
        boolean supports(String mime, int width, int height, int fps);
    }

    /** Runs after both the ordinary cut and Editor Pro have chosen their import caps. */
    public static void preserveImportRate(Object cut, Object settings) {
        preserveFrameRate(cut, settings, true, HdUpload::supportsRate);
    }

    /** Runs on the final settings, including the retry after smart encoding was reset. */
    public static void preservePublishRate(Object post, Object settings) {
        preserveFrameRate(post, settings, false, HdUpload::supportsRate);
        if (keepsQuality() && post != null && settings != null) keepQuality(post, settings, HdUpload::measure);
    }

    /** Above any video TikTok takes, in pixels and in bits a second. */
    private static final int ANY_SIZE = 8192 * 8192;
    private static final int ANY_RATE = 200_000_000;
    /** An encoded copy of an edited video never goes above this, so a post stays quick to send. */
    static final long MOST = 40_000_000;
    /** Below this TikTok's own choice is no worse than the source. */
    static final long LEAST = 12_000_000;
    /** Visually lossless for H.264. A lower number is better and larger. */
    static final int FINE = 17;

    interface Meter {
        /** Bits a second of the video at {@code path}, or 0. */
        long rate(String path);
    }

    /**
     * What TikTok compares with its limit before it copies a video into the post. Over the limit it
     * encodes the video again. This is the only reason in that check that is about size alone.
     */
    public static int measuredRate(int own) {
        return keepsQuality() ? 0 : own;
    }

    static boolean keepsQuality() {
        return SettingsStatus.hdUploadEnabled && Utils.getContext() != null && Settings.UPLOAD_FULL_QUALITY.get();
    }

    /**
     * Lifts the engine's own limits on what it may copy, and for a video that does need encoding
     * (stickers, text, effects) raises the bit rate to a little above the source's. TikTok's
     * servers make their own copies afterwards, and those start from this file.
     */
    static void keepQuality(Object post, Object settings, Meter meter) {
        try {
            Class<?> type = settings.getClass();
            type.getMethod("setEnableRemuxVideoRes", int.class).invoke(settings, ANY_SIZE);
            type.getMethod("setEnableRemuxVideoBitrate", int.class).invoke(settings, ANY_RATE);
            type.getMethod("setEnableRemuxVideoFPS", int.class).invoke(settings, -1);
            type.getMethod("setIgnoreJsonBitrate", boolean.class).invoke(settings, true);

            long source = meter.rate((String) post.getClass().getMethod("videoPath").invoke(post));
            // Each encoding loses a little, so the copy gets a third more than the source had.
            long target = Math.min(MOST, Math.max(LEAST, source + source / 3));
            Object compile = type.getMethod("getVideoCompileEncodeSetting").invoke(settings);
            if (compile == null) return;
            Object chip = compile.getClass().getField("mHWEncodeSetting").get(compile);
            if (chip != null) {
                Field rate = chip.getClass().getField("mBitrate");
                if (rate.getLong(chip) < target) rate.setLong(chip, target);
            }
            Object processor = compile.getClass().getField("mSWEncodeSetting").get(compile);
            if (processor != null) {
                Class<?> soft = processor.getClass();
                Field quality = soft.getField("mCrf");
                if (quality.getInt(processor) > FINE) quality.setInt(processor, FINE);
                Field most = soft.getField("mMaxRate");
                if (most.getLong(processor) > 0 && most.getLong(processor) < target) most.setLong(processor, target);
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            Logger.printException(() -> "Could not keep the video's quality", error);
        }
    }

    private static long measure(String path) {
        if (path == null || path.isEmpty()) return 0;
        // close() came with Android 10, release() is there on every one.
        MediaMetadataRetriever file = new MediaMetadataRetriever();
        try {
            file.setDataSource(path);
            String rate = file.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
            return rate == null ? 0 : Long.parseLong(rate);
        } catch (RuntimeException unreadable) {
            Logger.printInfo(() -> "Could not read the video's bit rate");
            return 0;
        } finally {
            try {
                file.release();
            } catch (java.io.IOException | RuntimeException ignored) {
                // Nothing was kept open for writing.
            }
        }
    }

    static void preserveFrameRate(Object source, Object settings, boolean importing, Encoder encoder) {
        if (!SettingsStatus.hdUploadEnabled || Utils.getContext() == null
                || !Settings.PRESERVE_UPLOAD_FPS.get() || source == null || settings == null) return;

        try {
            Class<?> type = settings.getClass();
            if ((float) type.getMethod("getSpeed").invoke(settings) != 1f
                    || !(boolean) type.getMethod("isSupportHwEnc").invoke(settings)) return;
            Object compile = type.getMethod("getVideoCompileEncodeSetting").invoke(settings);
            if (compile == null || !compile.getClass().getField("useHWEncoder").getBoolean(compile)) return;

            int fps = importing ? importRate(source) : publishRate(source);
            if (fps <= 30 || fps > 120) return;
            int current = (int) type.getMethod("getFps").invoke(settings);
            int cap = (int) type.getMethod("getPublishFps").invoke(settings);
            // The publish cap may be lower than the encoder rate. Only replace
            // these settings when doing so raises the effective output rate.
            int effective = cap > 0 ? Math.min(current, cap) : current;
            if (effective >= fps) return;

            int standard = (int) type.getMethod("getEncodeStandard").invoke(settings);
            // VE's H264 and ByteVC1 enum ordinals. Leave unfamiliar codecs alone.
            if (standard != 0 && standard != 1) return;
            String mime = standard == 0 ? MediaFormat.MIMETYPE_VIDEO_AVC : MediaFormat.MIMETYPE_VIDEO_HEVC;
            Object size = type.getMethod("getVideoRes").invoke(settings);
            if (size == null) return;
            int width = size.getClass().getField("width").getInt(size);
            int height = size.getClass().getField("height").getInt(size);
            if (width <= 0 || height <= 0) return;
            if (!encoder.supports(mime, width, height, fps)) {
                // A clip imported at 119.88 can arrive here as 119. Try 60
                // first, then an exact divisor rather than upsampling it.
                if (fps > 60 && effective < 60 && encoder.supports(mime, width, height, 60)) {
                    fps = 60;
                } else {
                    int lower = fps / 2;
                    while (lower > Math.max(effective, 30)
                            && (fps % lower != 0 || !encoder.supports(mime, width, height, lower))) lower--;
                    if (lower <= Math.max(effective, 30)) return;
                    fps = lower;
                }
            }
            // VE's one-argument setter also clears a separate lower publishFps.
            // Speed, timestamps, trim points and the audio encoder stay with TikTok.
            type.getMethod("setFps", int.class).invoke(settings, fps);
        } catch (ReflectiveOperationException | RuntimeException error) {
            Logger.printException(() -> "Could not keep the video's frame rate", error);
        }
    }

    private static int importRate(Object cut) throws ReflectiveOperationException {
        Object segments = cut.getClass().getField("segments").get(cut);
        if (!(segments instanceof Iterable<?>)) return 0;
        int fps = 0;
        for (Object clip : (Iterable<?>) segments) {
            if (clip == null) continue;
            Class<?> type = clip.getClass();
            if (type.getField("isDeleted").getBoolean(clip)
                    || type.getField("isImageType").getBoolean(clip)) continue;
            if (type.getField("speed").getFloat(clip) != 1f) return 0;
            fps = Math.max(fps, type.getField("fps").getInt(clip));
        }
        return fps;
    }

    private static int publishRate(Object post) throws ReflectiveOperationException {
        // Match TikTok's multi-clip decision, rounding 59.94 and 119.88 for VE's integer API.
        Class<?> type = post.getClass();
        if (!(boolean) type.getMethod("isUploadVideo").invoke(post)) return 0;
        int max = (int) type.getMethod("maxFps4Videos").invoke(post);
        float first = (float) type.getMethod("videoFpsFloat", boolean.class).invoke(post, true);
        return Math.max(max, Math.round(first));
    }

    /** Whether the phone has a video chip that takes this format at this size and rate. */
    public static boolean supportsRate(String mime, int width, int height, int fps) {
        for (MediaCodecInfo codec : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (!codec.isEncoder()) continue;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (!codec.isHardwareAccelerated()) continue;
            } else if (codec.getName().startsWith("OMX.google.") || codec.getName().startsWith("c2.android.")) {
                continue;
            }
            for (String type : codec.getSupportedTypes()) {
                if (!mime.equalsIgnoreCase(type)) continue;
                MediaCodecInfo.VideoCapabilities caps = codec.getCapabilitiesForType(type).getVideoCapabilities();
                if (caps != null && caps.areSizeAndRateSupported(width, height, fps)) return true;
            }
        }
        return false;
    }

    static boolean isOn() {
        return SettingsStatus.hdUploadEnabled
                && Utils.getContext() != null
                && Settings.ALWAYS_UPLOAD_HD.get();
    }
}
