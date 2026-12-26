/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.camera;

import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.graphics.Rect;
import android.net.Uri;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.blockauthor.Reflect;
import app.morphe.extension.tiktok.settings.L10n;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.settings.SettingsStatus;
import app.morphe.extension.tiktok.settings.preference.SettingsUi;

import java.lang.ref.WeakReference;
import java.util.List;

/**
 * The button on TikTok's camera that says what it records in and how much a minute takes up. A tap
 * opens {@link CameraPanel}. It is gone while a video is recorded and once a clip is there: a new
 * choice can't change that clip, and TikTok opens its menu to delete or keep it in the same place.
 */
@SuppressWarnings("unused")
public final class CameraButton implements View.OnAttachStateChangeListener, Runnable {
    private static final int LOOK_AGAIN = 400;
    /** TikTok's page that holds nothing but the camera. The other way in is a page over the feed. */
    static final String CAMERA_ONLY = "SAASceneWrapperActivity";
    /** Opens the camera, the way a link in a message does. */
    static final String CAMERA_LINK = "snssdk1233://openRecord";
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
                && root.getGlobalVisibleRect(bounds) && GalleryVideoPreview.idle(owner, root, bounds) && !filmed(owner);
    }

    /** The record controls come and go without a layout pass, so the button looks for itself. */
    @Override public void run() {
        if (!root.isAttachedToWindow() || activity.isDestroyed() || activity.isFinishing() || !on()) {
            unbind();
            return;
        }
        boolean ready = ready();
        if (ready && button == null && activity.getWindow().getDecorView() instanceof FrameLayout decor) {
            button = GalleryVideoPreview.action(activity, "");
            button.setContentDescription(L10n.t(activity, "Recording quality"));
            button.setOnClickListener(tapped -> choose());
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                    WRAP_CONTENT, WRAP_CONTENT, Gravity.START | Gravity.TOP);
            params.setMarginStart(SettingsUi.dp(activity, 12));
            params.topMargin = SettingsUi.dp(activity, 112);
            decor.addView(button, params);
        }
        if (button != null) {
            SettingsUi.setTextIfChanged(button, badge(activity));
            button.setVisibility(ready ? View.VISIBLE : View.GONE);
        }
        root.postDelayed(this, LOOK_AGAIN);
    }

    /** The size and frame rate, and under them what a minute takes up. */
    static CharSequence badge(Context context) {
        SpannableStringBuilder text = new SpannableStringBuilder(CameraQuality.picture(context)).append(" \u25be");
        if (CameraQuality.active() == null) return text;
        int start = text.append('\n').length();
        text.append(L10n.f(context, "%1$d MB/min", CameraQuality.minute()));
        text.setSpan(new RelativeSizeSpan(0.85f), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    private void choose() {
        if (!ready()) return;
        ask(activity, () -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            if (nothingToLose(owner)) reopen(activity);
            else Utils.showToastShort(L10n.t(activity, "Reopen the camera to use this quality"));
        });
    }

    /** What the camera films in, on the camera and in the settings. {@code changed} runs after a new pick. */
    public static void ask(Activity activity, Runnable changed) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        SettingsUi.syncDarkMode(activity);
        CameraPanel.open(activity, changed);
    }

    /** Whether the page holds a clip already, or is there to film one again. */
    static boolean filmed(Object owner) {
        Object model = Reflect.readField(Reflect.readField(owner, "LLLLII"), "cameraComponentModel");
        return Reflect.readField(model, "mDurings") instanceof List<?> clips && !clips.isEmpty()
                || Boolean.TRUE.equals(Reflect.readField(model, "isRetakeMode"));
    }

    /** Whether opening the camera page again loses nothing: no clip, no retake and no sound picked. */
    static boolean nothingToLose(Object owner) {
        Object video = Reflect.readField(owner, "LLLLII");
        return video != null && !filmed(owner) && Reflect.invoke(video, "getMusicId") == null;
    }

    /** The camera takes its size and the recorder its bit rate as the page opens, so it opens again. */
    static void reopen(Activity activity) {
        if (activity.getClass().getSimpleName().equals(CAMERA_ONLY)) {
            Intent again = new Intent(activity.getIntent());
            activity.finish();
            activity.startActivity(again);
            return;
        }
        activity.onBackPressed();
        Utils.runOnMainThreadDelayed(() -> activity.startActivity(
                new Intent(Intent.ACTION_VIEW, Uri.parse(CAMERA_LINK)).setPackage(activity.getPackageName())), 400);
    }
}
