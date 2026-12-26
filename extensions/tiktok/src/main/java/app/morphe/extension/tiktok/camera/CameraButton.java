/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.camera;

import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.settings.L10n;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.settings.SettingsStatus;
import app.morphe.extension.tiktok.settings.preference.SettingsUi;

import java.lang.ref.WeakReference;
import java.util.Arrays;

/**
 * The button on TikTok's camera that says what it records in and how much a minute takes up. A tap
 * opens the choice, with the phone's own camera beside it. It is gone while a video is recorded.
 */
@SuppressWarnings("unused")
public final class CameraButton implements View.OnAttachStateChangeListener, Runnable {
    private static final int LOOK_AGAIN = 400;
    private static WeakReference<CameraButton> current = new WeakReference<>(null);

    private final Object owner;
    private final View root;
    private final Activity activity;
    private final Rect bounds = new Rect();
    private Button button;

    /** TikTok's camera page {@code owner} made its picture, {@code view}. */
    public static void recorder(Object owner, View view) {
        try {
            if (owner == null || view == null || !on()) return;
            CameraButton before = current.get();
            if (before != null && before.root == view && before.owner == owner) return;
            Activity activity = activity(view.getContext());
            if (activity == null) return;
            if (before != null) before.unbind();
            CameraButton screen = new CameraButton(owner, view, activity);
            current = new WeakReference<>(screen);
            view.addOnAttachStateChangeListener(screen);
            if (view.isAttachedToWindow()) screen.onViewAttachedToWindow(view);
        } catch (RuntimeException error) {
            Logger.printException(() -> "Could not add the camera button", error);
        }
    }

    static boolean on() {
        return SettingsStatus.cameraQualityEnabled && Settings.CAMERA_BUTTON.get();
    }

    private static Activity activity(Context context) {
        while (context instanceof ContextWrapper wrapper && !(context instanceof Activity)) {
            context = wrapper.getBaseContext();
        }
        return context instanceof Activity found ? found : null;
    }

    private CameraButton(Object owner, View root, Activity activity) {
        this.owner = owner;
        this.root = root;
        this.activity = activity;
    }

    @Override public void onViewAttachedToWindow(View view) {
        view.post(this);
    }

    @Override public void onViewDetachedFromWindow(View view) {
        unbind();
    }

    private void unbind() {
        root.removeOnAttachStateChangeListener(this);
        root.removeCallbacks(this);
        if (current.get() == this) current.clear();
        if (button != null && button.getParent() instanceof FrameLayout parent) {
            Button gone = button;
            gone.setVisibility(View.GONE);
            parent.post(() -> parent.removeView(gone));
        }
        button = null;
    }

    private boolean ready() {
        return on() && !activity.isFinishing() && !activity.isDestroyed() && root.isShown()
                && root.getWindowVisibility() == View.VISIBLE && root.getAlpha() > 0
                && root.getGlobalVisibleRect(bounds) && GalleryVideoPreview.idle(owner, root, bounds);
    }

    /** The record controls come and go without a layout pass, so the button looks for itself. */
    @Override public void run() {
        if (!root.isAttachedToWindow() || activity.isDestroyed() || activity.isFinishing() || !on()) {
            unbind();
            return;
        }
        boolean ready = ready();
        if (ready && button == null && activity.getWindow().getDecorView() instanceof FrameLayout decor) {
            button = GalleryVideoPreview.action(activity, CameraQuality.badge(activity));
            button.setContentDescription(L10n.t(activity, "Recording quality"));
            button.setOnClickListener(tapped -> choose());
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                    WRAP_CONTENT, WRAP_CONTENT, Gravity.START | Gravity.TOP);
            params.setMarginStart(SettingsUi.dp(activity, 12));
            params.topMargin = SettingsUi.dp(activity, 112);
            decor.addView(button, params);
        }
        if (button != null) button.setVisibility(ready ? View.VISIBLE : View.GONE);
        root.postDelayed(this, LOOK_AGAIN);
    }

    private void choose() {
        if (!ready()) return;
        ask(activity, () -> {
            if (button != null) button.setText(CameraQuality.badge(activity));
            Utils.showToastShort(L10n.t(activity, "Reopen the camera to use this quality"));
        });
    }

    /** The list of qualities, on the camera and in the settings. {@code changed} runs after a new pick. */
    public static void ask(Activity activity, Runnable changed) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        SettingsUi.syncDarkMode(activity);
        String[] values = CameraQuality.values();
        int chosen = Math.max(0, Arrays.asList(values).indexOf(Settings.CAMERA_QUALITY.get()));
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(L10n.t(activity, "Recording quality"))
                .setSingleChoiceItems(CameraQuality.labels(activity), chosen, (shown, which) -> {
                    shown.dismiss();
                    if (which == chosen) return;
                    Settings.CAMERA_QUALITY.save(values[which]);
                    changed.run();
                })
                .setPositiveButton(L10n.t(activity, "Phone's camera"), (shown, which) -> PhoneCamera.open(activity))
                .setNegativeButton(L10n.t(activity, "Cancel"), null)
                .create();
        dialog.setOnShowListener(shown -> SettingsUi.styleStandardAlertDialog(dialog));
        dialog.show();
    }
}
