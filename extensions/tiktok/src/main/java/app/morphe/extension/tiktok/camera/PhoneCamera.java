/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.camera;

import android.app.Activity;
import android.app.Fragment;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.settings.L10n;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Films with the camera app the phone came with, then opens the video in TikTok's editor.
 *
 * <p>That app has the maker's own picture, stabilization and zoom on both cameras, which TikTok's
 * camera doesn't get. The video is written straight into the gallery, so nothing is encoded on
 * the way, and TikTok takes it the way it takes a video another app shares with it.
 */
@SuppressWarnings("deprecation")
public final class PhoneCamera {
    static final String EDITOR = "com.ss.android.ugc.aweme.share.SystemShareActivity";
    private static final String TAG = "luxtik_phone_camera";
    private static final String FOLDER = "Movies/LuxTik";

    private PhoneCamera() {
    }

    public static void open(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        activity.getFragmentManager().beginTransaction().add(new Film(), TAG).commitAllowingStateLoss();
    }

    /** What the camera app is asked for: the best quality it has, written to {@code target}. */
    static Intent request(Uri target) {
        Intent intent = new Intent(MediaStore.ACTION_VIDEO_CAPTURE).putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 1);
        if (target != null) {
            intent.putExtra(MediaStore.EXTRA_OUTPUT, target)
                    .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        return intent;
    }

    /** Hands the video to the page TikTok opens for one shared from another app. */
    static Intent edit(Context context, Uri video) {
        return new Intent(Intent.ACTION_SEND).setType("video/mp4")
                .setComponent(new ComponentName(context.getPackageName(), EDITOR))
                .putExtra(Intent.EXTRA_STREAM, video)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    /** A row in the gallery for the video. Before Android 10 the camera app picks the place itself. */
    private static Uri place(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null;
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,
                "LuxTik_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date()) + ".mp4");
        values.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER);
        return context.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
    }

    private static boolean hasVideo(ContentResolver resolver, Uri uri) {
        try (android.content.res.AssetFileDescriptor file = resolver.openAssetFileDescriptor(uri, "r")) {
            return file != null && file.getLength() != 0;
        } catch (java.io.IOException | RuntimeException missing) {
            return false;
        }
    }

    /** Waits for the camera app, then opens the editor and removes itself. */
    public static final class Film extends Fragment {
        private static final int REQUEST = 0x15E;
        private static final String TARGET = "target";
        private Uri target;

        public Film() {
        }

        @Override public void onCreate(Bundle state) {
            super.onCreate(state);
            // Android may drop TikTok while the camera app is open. The row is found again then.
            if (state != null) {
                target = state.getParcelable(TARGET);
                return;
            }
            try {
                target = place(getActivity());
                startActivityForResult(request(target), REQUEST);
            } catch (RuntimeException failure) {
                drop(getActivity());
                leave();
                Logger.printException(() -> "Could not open the phone's camera", failure);
                Utils.showToastShort(L10n.t("Couldn't open the camera. Try again."));
            }
        }

        @Override public void onSaveInstanceState(Bundle state) {
            super.onSaveInstanceState(state);
            state.putParcelable(TARGET, target);
        }

        @Override public void onActivityResult(int request, int result, Intent data) {
            if (request != REQUEST) return;
            Activity activity = getActivity();
            leave();
            if (activity == null) return;
            Uri video = target != null && hasVideo(activity.getContentResolver(), target) ? target
                    : result == Activity.RESULT_OK && data != null ? data.getData() : null;
            if (video == null || result != Activity.RESULT_OK) {
                // A take thrown away in the camera app leaves an empty row behind. One it wrote
                // and then reported as cancelled is the person's video, so that stays.
                if (video == null) drop(activity);
                return;
            }
            if (!video.equals(target)) drop(activity);
            try {
                activity.startActivity(edit(activity, video));
            } catch (RuntimeException failure) {
                Logger.printException(() -> "Could not open the video in TikTok's editor", failure);
                Utils.showToastLong(L10n.t("Couldn't open it. The video is in your gallery."));
            }
        }

        private void drop(Context context) {
            if (target == null || context == null) return;
            try {
                context.getContentResolver().delete(target, null, null);
            } catch (RuntimeException ignored) {
                Logger.printInfo(() -> "The unused gallery row stayed");
            }
            target = null;
        }

        private void leave() {
            if (getFragmentManager() != null) getFragmentManager().beginTransaction().remove(this).commitAllowingStateLoss();
        }
    }
}
