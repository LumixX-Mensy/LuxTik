/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.camera;

import android.content.Context;
import android.media.MediaFormat;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.settings.L10n;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.settings.SettingsStatus;
import app.morphe.extension.tiktok.upload.HdUpload;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * The size and bit rate TikTok's own camera records in.
 *
 * <p>TikTok's server picks both per phone, often 720p at a low bit rate. The recorder, the
 * camera's picture and the post all read them from one settings class, so one choice there
 * covers the whole way. A phone whose encoder can't take the chosen size gets the next one down.
 */
@SuppressWarnings("unused")
public final class CameraQuality {
    /** Leaves TikTok's own size and bit rate alone. */
    public static final String TIKTOK = "tiktok";
    /** What the sound adds, in megabits a second. */
    private static final float SOUND = 0.13f;
    private static final int RATE = 30;

    /** One choice. {@link #width} is the short side: TikTok's sizes are upright. */
    static final class Choice {
        final String value;
        final String name;
        final int width;
        final int height;
        /** In TikTok's unit, 1024 x 1024 bits a second. */
        final float megabits;

        Choice(String value, String name, int width, int height, float megabits) {
            this.value = value;
            this.name = name;
            this.width = width;
            this.height = height;
            this.megabits = megabits;
        }

        /** What a minute takes up, in megabytes, rounded to tens. */
        int megabytesPerMinute() {
            return Math.round((megabits + SOUND) * 1024 * 1024 * 60 / 8 / 1_000_000 / 10) * 10;
        }
    }

    /** Largest last, so stepping down is one step back. */
    static final Choice[] CHOICES = {
            new Choice("720", "HD, 720p", 720, 1280, 8),
            new Choice("1080", "Full HD, 1080p", 1080, 1920, 14),
            new Choice("1080_high", "Full HD, more detail", 1080, 1920, 24),
            new Choice("1440", "2K, 1440p", 1440, 2560, 34),
            new Choice("2160", "4K, 2160p", 2160, 3840, 55),
    };

    interface Encoder {
        boolean takes(int width, int height);
    }

    private static final Encoder PHONE = (width, height) ->
            HdUpload.supportsRate(MediaFormat.MIMETYPE_VIDEO_AVC, width, height, RATE)
                    || HdUpload.supportsRate(MediaFormat.MIMETYPE_VIDEO_HEVC, width, height, RATE);

    private static volatile Encoder encoder = PHONE;
    /** The answer for one choice. Reading the phone's codecs takes a while, and it never changes. */
    private static volatile String askedFor;
    private static volatile Choice answer;
    /** Which choice each of TikTok's size holders was filled with. */
    private static final Map<Object, String> FILLED = new WeakHashMap<>();

    private CameraQuality() {
    }

    /** The size to record in, upright, given TikTok's own. */
    public static int[] size(int[] own) {
        Choice choice = active();
        return choice == null ? own : new int[]{choice.width, choice.height};
    }

    /** The bit rate to record at, in 1024 x 1024 bits a second. */
    public static float bitrate(float own) {
        Choice choice = active();
        return choice == null ? own : choice.megabits;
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
        if (!wanted.equals(askedFor)) {
            answer = choose(wanted, encoder);
            askedFor = wanted;
        }
        return answer;
    }

    static Choice choose(String wanted, Encoder encoder) {
        int index = CHOICES.length - 1;
        while (index >= 0 && !CHOICES[index].value.equals(wanted)) index--;
        for (; index >= 0; index--) {
            if (encoder.takes(CHOICES[index].width, CHOICES[index].height)) return CHOICES[index];
        }
        return null;
    }

    public static String[] values() {
        String[] values = new String[CHOICES.length + 1];
        values[0] = TIKTOK;
        for (int i = 0; i < CHOICES.length; i++) values[i + 1] = CHOICES[i].value;
        return values;
    }

    /** Each choice with what a minute takes up, translated. */
    public static String[] labels(Context context) {
        String[] labels = new String[CHOICES.length + 1];
        labels[0] = L10n.t(context, "TikTok decides");
        for (int i = 0; i < CHOICES.length; i++) labels[i + 1] = label(context, CHOICES[i]);
        return labels;
    }

    private static String label(Context context, Choice choice) {
        return L10n.t(context, choice.name) + "\n"
                + L10n.f(context, "About %1$d MB a minute", choice.megabytesPerMinute());
    }

    /** For the settings' short list: the size and a minute's worth, or that TikTok picks. */
    public static String line(Context context) {
        return active() == null ? L10n.t(context, "TikTok decides") : badge(context);
    }

    /** For the button on the camera: the size, and what a minute of it takes up. */
    static String badge(Context context) {
        Choice choice = active();
        if (choice == null) return L10n.t(context, "Quality");
        return choice.width + "p · " + L10n.f(context, "%1$d MB/min", choice.megabytesPerMinute());
    }

    static void encoderForTests(Encoder other) {
        encoder = other == null ? PHONE : other;
        askedFor = null;
        answer = null;
        synchronized (FILLED) {
            FILLED.clear();
        }
    }
}
