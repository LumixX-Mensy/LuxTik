/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.camera;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.MediaFormat;
import android.util.Range;
import android.util.Size;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.settings.L10n;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.settings.SettingsStatus;
import app.morphe.extension.tiktok.upload.HdUpload;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The size, frame rate and bit rate TikTok's own camera records in.
 *
 * <p>TikTok's server picks the size and the bit rate per phone, often 720p at a low one. The
 * recorder, the camera's picture and the post all read them from one settings class, so one choice
 * there covers the whole way. A phone whose encoder can't take the chosen size gets the next one
 * down. The frame rate is asked of the camera itself, and TikTok never asks for more than 30.
 */
@SuppressWarnings("unused")
public final class CameraQuality {
    /** Leaves TikTok's own size and bit rate alone. */
    public static final String TIKTOK = "tiktok";
    /** What the sound adds, in megabits a second. */
    private static final float SOUND = 0.13f;
    private static final int RATE = 30;
    private static final int FAST = 60;
    /** Twice the pictures need more room, though neighbors look alike, so not twice as much. */
    private static final float FAST_COSTS = 1.5f;
    /**
     * TikTok's recorder asks for four times its own number, and its encoder class takes three
     * quarters of that for the High and Main profiles every phone picks.
     */
    private static final float TIMES = 3;

    /** One choice. {@link #width} is the short side: TikTok's sizes are upright. */
    static final class Choice {
        final String value;
        final String name;
        /** For the row of buttons. */
        final String brief;
        final int width;
        final int height;
        /** What the video gets at 30 pictures, in 1024 x 1024 bits a second. */
        final float normal;
        final float detailed;

        Choice(String value, String name, String brief, int width, int height, float normal, float detailed) {
            this.value = value;
            this.name = name;
            this.brief = brief;
            this.width = width;
            this.height = height;
            this.normal = normal;
            this.detailed = detailed;
        }

        float megabits(boolean detail, boolean fast) {
            return (detail ? detailed : normal) * (fast ? FAST_COSTS : 1);
        }

        /** What a minute takes up, in megabytes, rounded to tens. */
        int megabytesPerMinute(boolean detail, boolean fast) {
            return Math.round((megabits(detail, fast) + SOUND) * 1024 * 1024 * 60 / 8 / 1_000_000 / 10) * 10;
        }
    }

    /** Largest last, so stepping down is one step back. */
    static final Choice[] CHOICES = {
            new Choice("720", "HD, 720p", "720p", 720, 1280, 8, 12),
            new Choice("1080", "Full HD, 1080p", "1080p", 1080, 1920, 14, 24),
            new Choice("1440", "2K, 1440p", "2K", 1440, 2560, 24, 36),
            new Choice("2160", "4K, 2160p", "4K", 2160, 3840, 40, 60),
    };

    interface Phone {
        boolean takes(int width, int height, int rate);
    }

    private static final Phone THIS_PHONE = (width, height, rate) ->
            (HdUpload.supportsRate(MediaFormat.MIMETYPE_VIDEO_AVC, width, height, rate)
                    || HdUpload.supportsRate(MediaFormat.MIMETYPE_VIDEO_HEVC, width, height, rate))
                    && (rate <= RATE || anyCameraFilms(width, height, rate));

    private static volatile Phone phone = THIS_PHONE;
    /** What the phone can do never changes, and reading its codecs and cameras takes a while. */
    private static final Map<Integer, Boolean> TAKES = new ConcurrentHashMap<>();
    /** Which choice each of TikTok's size holders was filled with. */
    private static final Map<Object, String> FILLED = new WeakHashMap<>();

    private CameraQuality() {
    }

    /** The size to record in, upright, given TikTok's own. */
    public static int[] size(int[] own) {
        Choice choice = active();
        return choice == null ? own : new int[]{choice.width, choice.height};
    }

    /** The bit rate to record at, in the unit TikTok multiplies. */
    public static float bitrate(float own) {
        Choice choice = active();
        return choice == null ? own : choice.megabits(Settings.CAMERA_MORE_DETAIL.get(), fast()) / TIMES;
    }

    /** The frame rate the recorder writes the video at. TikTok leaves it unset. */
    public static int rate(int own) {
        return active() == null ? own : fast() ? FAST : RATE;
    }

    /**
     * The least and most pictures a second to ask of {@code camera}, given what TikTok would ask.
     * That can be anything from 15 to 60, so 30 is asked for too. A camera that can't film the
     * chosen size at 60 stays at 30.
     */
    public static Range<Integer> frames(CameraCharacteristics camera, Range<Integer> own) {
        try {
            Choice choice = camera == null ? null : active();
            if (choice == null) return own;
            int rate = fast() && films(camera, choice.width, choice.height, FAST) ? FAST : RATE;
            Range<Integer> best = steadiest(
                    camera.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES), rate);
            return best == null ? own : best;
        } catch (RuntimeException error) {
            Logger.printException(() -> "Could not ask the camera for its frame rate", error);
            return own;
        }
    }

    /** Of the ranges that reach {@code rate}, the one that falls the least below it, or null. */
    static Range<Integer> steadiest(Range<Integer>[] ranges, int rate) {
        Range<Integer> best = null;
        if (ranges == null) return null;
        for (Range<Integer> range : ranges) {
            if (range.getUpper() == rate && (best == null || range.getLower() > best.getLower())) best = range;
        }
        return best;
    }

    /** Whether {@code camera} gives pictures of this upright size {@code rate} times a second. */
    private static boolean films(CameraCharacteristics camera, int width, int height, int rate) {
        StreamConfigurationMap sizes = camera.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (sizes == null || steadiest(
                camera.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES), rate) == null) return false;
        Size[] offered = sizes.getOutputSizes(SurfaceTexture.class);
        if (offered == null) return false;
        for (Size size : offered) {
            // A camera lies on its side in the phone.
            if (size.getWidth() != height || size.getHeight() != width) continue;
            return sizes.getOutputMinFrameDuration(SurfaceTexture.class, size) <= 1_020_000_000L / rate;
        }
        return false;
    }

    /**
     * Has the camera hold a filmed picture still. TikTok turns that off each time it sets the
     * camera up, and this comes right after. A photo's request is left alone.
     */
    public static void steady(CameraCharacteristics camera, CaptureRequest.Builder request) {
        try {
            if (camera == null || request == null || !steadyWanted()) return;
            Integer intent = request.get(CaptureRequest.CONTROL_CAPTURE_INTENT);
            if (intent == null || intent != CaptureRequest.CONTROL_CAPTURE_INTENT_VIDEO_RECORD) return;
            int mode = steadiness(camera.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES));
            if (mode != 0) {
                request.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, mode);
            } else if (has(camera.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION),
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)) {
                // Android advises against both at once.
                request.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON);
            }
        } catch (RuntimeException error) {
            Logger.printException(() -> "Could not turn stabilization on", error);
        }
    }

    static boolean steadyWanted() {
        return SettingsStatus.cameraQualityEnabled && Utils.getContext() != null && Settings.CAMERA_STEADY.get();
    }

    /** The best kind on offer: 2 also holds the picture TikTok records from, 1 may not, 0 is none. */
    static int steadiness(int[] offered) {
        return has(offered, 2) ? 2 : has(offered, 1) ? 1 : 0;
    }

    private static boolean has(int[] offered, int mode) {
        if (offered != null) for (int one : offered) if (one == mode) return true;
        return false;
    }

    private static boolean anyCameraFilms(int width, int height, int rate) {
        CameraManager cameras = Utils.getContext().getSystemService(CameraManager.class);
        if (cameras == null) return false;
        try {
            for (String id : cameras.getCameraIdList()) {
                if (films(cameras.getCameraCharacteristics(id), width, height, rate)) return true;
            }
        } catch (CameraAccessException | RuntimeException error) {
            Logger.printException(() -> "Could not read what the cameras can do", error);
        }
        return false;
    }

    /**
     * The size of the picture asked of the camera itself. Recording is no sharper than that, so it
     * follows the choice and keeps the shape TikTok asked for. An empty answer means the server's
     * upright size.
     */
    public static int[] preview(int[] own) {
        Choice choice = active();
        if (choice == null) return own;
        if (own == null || own.length < 2 || own[0] <= 0 || own[1] <= 0) {
            return new int[]{choice.width, choice.height};
        }
        if (own[0] == choice.width) return own;
        return new int[]{choice.width, Math.round((float) own[1] * choice.width / own[0]) / 2 * 2};
    }

    /**
     * Whether to record with the phone's video chip. The larger sizes are too much for the
     * processor. TikTok marks the chip as unusable after it failed once, and that stands.
     */
    public static boolean hardware(boolean own) {
        if (own || active() == null) return own;
        try {
            Object failed = Class.forName("com.ss.android.ugc.aweme.property.AVSettingsWrapper")
                    .getMethod("isIsHardCodeFallbackForRecord").invoke(null);
            return !Boolean.TRUE.equals(failed);
        } catch (ReflectiveOperationException | RuntimeException error) {
            Logger.printException(() -> "Could not read whether the video chip works", error);
            return own;
        }
    }

    /** Whether the front camera's wide picture keeps zoom off, given TikTok's answer. */
    public static boolean blocksFrontZoom(boolean own) {
        return own && !(SettingsStatus.cameraQualityEnabled && Utils.getContext() != null
                && Settings.FRONT_CAMERA_ZOOM.get());
    }

    /** TikTok keeps the size it read first. A new choice has it read again, without a restart. */
    public static void fresh(Object holder) {
        if (holder == null || !SettingsStatus.cameraQualityEnabled || Utils.getContext() == null) return;
        String now = Settings.CAMERA_QUALITY.get();
        synchronized (FILLED) {
            String before = FILLED.put(holder, now);
            if (before == null || before.equals(now)) return;
        }
        try {
            holder.getClass().getMethod("invalidate").invoke(holder);
        } catch (ReflectiveOperationException | RuntimeException error) {
            Logger.printException(() -> "Could not renew the recording size", error);
        }
    }

    /** The choice this phone records in, or null for TikTok's own. */
    static Choice active() {
        if (!SettingsStatus.cameraQualityEnabled || Utils.getContext() == null) return null;
        String wanted = Settings.CAMERA_QUALITY.get();
        int index = CHOICES.length - 1;
        while (index >= 0 && !CHOICES[index].value.equals(wanted)) index--;
        for (; index >= 0; index--) {
            if (takes(CHOICES[index], RATE)) return CHOICES[index];
        }
        return null;
    }

    /** Whether this phone records {@code choice} at 30 pictures a second. */
    static boolean takes(Choice choice) {
        return takes(choice, RATE);
    }

    /** Whether the chosen size can be filmed at 60 here. Not a question while TikTok decides. */
    static boolean canBeFast() {
        Choice choice = active();
        return choice != null && takes(choice, FAST);
    }

    /** Whether the camera is to film at 60. */
    static boolean fast() {
        return SettingsStatus.cameraQualityEnabled && Utils.getContext() != null
                && Settings.CAMERA_60_FPS.get() && canBeFast();
    }

    private static boolean takes(Choice choice, int rate) {
        int key = choice.width * 1000 + rate;
        Boolean known = TAKES.get(key);
        if (known == null) {
            known = phone.takes(choice.width, choice.height, rate);
            TAKES.put(key, known);
        }
        return known;
    }

    public static String[] values() {
        String[] values = new String[CHOICES.length + 1];
        values[0] = TIKTOK;
        for (int i = 0; i < CHOICES.length; i++) values[i + 1] = CHOICES[i].value;
        return values;
    }

    /** Each choice for the list in the settings, translated. */
    public static String[] labels(Context context) {
        String[] labels = new String[CHOICES.length + 1];
        labels[0] = L10n.t(context, "TikTok decides");
        for (int i = 0; i < CHOICES.length; i++) labels[i + 1] = L10n.t(context, CHOICES[i].name);
        return labels;
    }

    /** What a minute takes up as it is set now, in megabytes, or 0 while TikTok decides. */
    static int minute() {
        Choice choice = active();
        return choice == null ? 0 : choice.megabytesPerMinute(Settings.CAMERA_MORE_DETAIL.get(), fast());
    }

    /** For the settings' short list: size, frame rate and a minute's worth, or that TikTok picks. */
    public static String line(Context context) {
        return active() == null ? L10n.t(context, "TikTok decides")
                : picture(context) + " · " + L10n.f(context, "%1$d MB/min", minute());
    }

    /** For the button on the camera: the size and the frame rate. */
    static String picture(Context context) {
        Choice choice = active();
        if (choice == null) return L10n.t(context, "Quality");
        return choice.brief + " · " + L10n.f(context, "%1$d FPS", fast() ? FAST : RATE);
    }

    static void phoneForTests(Phone other) {
        phone = other == null ? THIS_PHONE : other;
        TAKES.clear();
        synchronized (FILLED) {
            FILLED.clear();
        }
    }
}
