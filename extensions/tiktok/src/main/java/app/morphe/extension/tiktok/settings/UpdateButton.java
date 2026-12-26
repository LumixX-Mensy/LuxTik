/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.blockauthor.FeedVisibility;
import app.morphe.extension.tiktok.feed.SeeThroughStatusBar;
import app.morphe.extension.tiktok.navigation.FrontWindow;
import app.morphe.extension.tiktok.settings.preference.SettingsUi;
import app.morphe.extension.tiktok.wellbeing.SessionBudget;

/**
 * The Update button at the top right of the feed, under TikTok's search icon. It's there only while
 * a newer LuxTik waits. One tap downloads what changed and installs it, and the button says how far
 * that is. Holding it shows what's new, with a way to leave this version out.
 *
 * <p>While nothing waits there's no view and no listener, so it costs nothing.
 */
public final class UpdateButton {
    /** TikTok's row with the tabs and the search icon. */
    private static final int TOP_ROW_DP = 56;
    private static final int SIDE_DP = 10;
    private static final int TOUCH_DP = 48;
    /** What the coloured part leaves of the touch area above and below. */
    private static final int INSET_DP = 7;

    private static final FrontWindow FRONT = new FrontWindow(false, new FrontWindow.Listener() {
        @Override public void onFront(Activity activity) {
            attach(activity);
            UpdateInstaller.showQuestion(activity);
        }

        @Override public void onGone(Activity activity) {
            detach();
        }
    });

    @Nullable
    private static UpdateOffer offer;
    private static WeakReference<TextView> button = new WeakReference<>(null);
    private static WeakReference<ViewGroup> root = new WeakReference<>(null);
    private static ViewTreeObserver.OnGlobalLayoutListener layout;

    private UpdateButton() {
    }

    /** From the patched MainActivity.onCreate, for every main screen. Touches no window. */
    static void follow(Activity activity) {
        if (SettingsStatus.updateInsideEnabled) FRONT.add(activity);
    }

    /** A newer LuxTik waits, or none does anymore. Main thread. */
    static void offer(@Nullable UpdateOffer next) {
        offer = next;
        if (next == null) {
            detach();
            return;
        }
        attach(FRONT.get());
        refresh();
    }

    @Nullable
    static UpdateOffer offered() {
        return offer;
    }

    private static void attach(@Nullable Activity activity) {
        if (offer == null || activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            ViewGroup content = activity.findViewById(android.R.id.content);
            if (content == null) return;
            TextView there = button.get();
            if (there != null && there.getParent() == content) {
                show();
                return;
            }
            detach();
            TextView view = create(activity);
            FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, SettingsUi.dp(activity, TOUCH_DP), Gravity.TOP | Gravity.END);
            place.topMargin = SeeThroughStatusBar.statusBarHeight(activity.getWindow().getDecorView())
                    + SettingsUi.dp(activity, TOP_ROW_DP);
            place.setMarginEnd(SettingsUi.dp(activity, SIDE_DP));
            content.addView(view, place);
            button = new WeakReference<>(view);
            root = new WeakReference<>(content);
            layout = UpdateButton::show;
            content.getViewTreeObserver().addOnGlobalLayoutListener(layout);
            refresh();
            show();
        } catch (RuntimeException failure) {
            Logger.printException(() -> "Could not show the Update button", failure);
        }
    }

    private static TextView create(Activity activity) {
        TextView view = new TextView(activity);
        view.setTextColor(Color.WHITE);
        view.setTextSize(13);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setGravity(Gravity.CENTER);
        view.setSingleLine(true);
        int side = SettingsUi.dp(activity, 14);
        view.setPadding(side, 0, side, 0);
        GradientDrawable shape = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF6A32D6, 0xFFB03AAE});
        shape.setCornerRadius(SettingsUi.dp(activity, TOUCH_DP));
        int inset = SettingsUi.dp(activity, INSET_DP);
        view.setBackground(new InsetDrawable(shape, 0, inset, 0, inset));
        view.setPadding(side, inset, side, inset);
        view.setOnClickListener(ignored -> {
            UpdateOffer now = offer;
            if (now != null) UpdateInstaller.start(activity, now);
        });
        view.setOnLongClickListener(ignored -> {
            UpdateOffer now = offer;
            if (now == null || UpdateInstaller.stage() != UpdateInstaller.Stage.READY) return false;
            UpdateNotice.show(activity, now);
            return true;
        });
        return view;
    }

    /** How far the update is, on the button. From any thread. */
    static void refresh() {
        UpdateStatus.changed();
        Utils.runOnMainThread(() -> {
            TextView view = button.get();
            UpdateOffer now = offer;
            if (view == null || now == null) return;
            String words = words(view.getContext(), now);
            if (!words.contentEquals(view.getText())) view.setText(words);
        });
    }

    /** What a button for {@code waiting} says: its size, or how far it is. */
    static String words(Context context, UpdateOffer waiting) {
        switch (UpdateInstaller.stage()) {
            case DOWNLOADING:
                return L10n.f(context, "Downloading · %1$s%%", UpdateInstaller.percent());
            case INSTALLING:
                return L10n.t(context, "Installing…");
            default:
                return L10n.f(context, "Update · %1$s MB", waiting.megabytes());
        }
    }

    /** Only over the feed itself, and never over comments, a cleared screen or the time limit. */
    private static void show() {
        TextView view = button.get();
        Activity activity = FRONT.get();
        if (view == null || activity == null) return;
        boolean wanted = FeedVisibility.isOnFeedItself(activity) && !FeedVisibility.isFeedCleared(activity)
                && !FeedVisibility.isCommentSheetVisible(activity) && !SessionBudget.isLocked();
        int visibility = wanted ? View.VISIBLE : View.GONE;
        if (view.getVisibility() != visibility) view.setVisibility(visibility);
    }

    private static void detach() {
        ViewGroup content = root.get();
        TextView view = button.get();
        if (content != null) {
            if (layout != null && content.getViewTreeObserver().isAlive()) {
                content.getViewTreeObserver().removeOnGlobalLayoutListener(layout);
            }
            if (view != null) content.removeView(view);
        }
        layout = null;
        button = new WeakReference<>(null);
        root = new WeakReference<>(null);
    }

    @Nullable
    static TextView viewForTests() {
        return button.get();
    }

    static void resetForTests() {
        detach();
        offer = null;
        FRONT.resetForTests();
    }
}
