/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.camera;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import app.morphe.extension.tiktok.settings.L10n;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.settings.preference.SettingsUi;

/**
 * What TikTok's camera films in, on one page: the size, the pictures a second, the detail and the
 * stabilization, with about how much a minute takes up. A tap counts at once. The same page opens
 * from the camera and from the settings.
 */
final class CameraPanel {
    private interface Pick {
        void at(int index);
    }

    /** One line of buttons of which one is picked, under its name and over what it is for. */
    private final class Row {
        final TextView[] buttons;
        final TextView note;

        Row(LinearLayout page, String name, String[] labels, Pick pick) {
            TextView title = SettingsUi.text(activity, L10n.t(activity, name), 15,
                    SettingsUi.textPrimary(), Typeface.BOLD);
            SettingsUi.markHeading(title);
            LinearLayout.LayoutParams below = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            below.topMargin = SettingsUi.dp(activity, 16);
            page.addView(title, below);

            buttons = new TextView[labels.length];
            // Large type gets three to a line, so no label is cut off.
            int most = activity.getResources().getConfiguration().fontScale > 1.3f ? 3 : labels.length;
            LinearLayout line = null;
            for (int i = 0; i < labels.length; i++) {
                if (i % most == 0) {
                    line = new LinearLayout(activity);
                    LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
                    under.topMargin = SettingsUi.dp(activity, 8);
                    page.addView(line, under);
                }
                int index = i;
                TextView button = SettingsUi.text(activity, labels[i], 14, SettingsUi.textPrimary(), Typeface.NORMAL);
                button.setGravity(Gravity.CENTER);
                button.setSingleLine(true);
                button.setMinHeight(SettingsUi.dp(activity, 48));
                button.setContentDescription(L10n.f(activity, "%1$s: %2$s", L10n.t(activity, name), labels[i]));
                button.setOnClickListener(tapped -> {
                    pick.at(index);
                    refresh();
                });
                SettingsUi.markAsButton(button);
                LinearLayout.LayoutParams share = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
                if (i % most != 0) share.setMarginStart(SettingsUi.dp(activity, 6));
                line.addView(button, share);
                buttons[i] = button;
            }
            note = SettingsUi.text(activity, "", 13, SettingsUi.textSecondary(), Typeface.NORMAL);
            LinearLayout.LayoutParams last = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            last.topMargin = SettingsUi.dp(activity, 6);
            page.addView(note, last);
        }

        void show(int picked, String what) {
            for (int i = 0; i < buttons.length; i++) {
                TextView button = buttons[i];
                boolean on = i == picked;
                button.setSelected(on);
                GradientDrawable fill = SettingsUi.borderedSurface(activity, 12, false);
                if (on) fill.setColor(SettingsUi.accent());
                button.setBackground(SettingsUi.pressAndFocusOver(activity, 12, fill));
                button.setTextColor(on ? SettingsUi.onAccentOn(SettingsUi.isDarkMode()) : SettingsUi.textPrimary());
                button.setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
                button.setAlpha(button.isEnabled() ? 1 : 0.4f);
            }
            note.setText(what);
        }
    }

    private final Activity activity;
    private final Dialog dialog;
    private final Row size;
    private final Row frames;
    private final Row detail;
    private final Row steady;
    private final TextView total;

    /** {@code changed} runs once the page is closed, if it filmed in something else before. */
    static CameraPanel open(Activity activity, Runnable changed) {
        CameraPanel panel = new CameraPanel(activity);
        String before = state();
        panel.dialog.setOnDismissListener(closed -> {
            if (!before.equals(state())) changed.run();
        });
        panel.refresh();
        SettingsUi.styleFramedDialog(panel.dialog);
        panel.dialog.show();
        return panel;
    }

    private static String state() {
        return Settings.CAMERA_QUALITY.get() + CameraQuality.fast() + Settings.CAMERA_MORE_DETAIL.get()
                + Settings.CAMERA_STEADY.get();
    }

    private CameraPanel(Activity activity) {
        this.activity = activity;
        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        int side = SettingsUi.dp(activity, 20);
        page.setPadding(side, 0, side, SettingsUi.dp(activity, 8));

        String[] sizes = new String[CameraQuality.CHOICES.length + 1];
        sizes[0] = L10n.t(activity, "Auto");
        for (int i = 1; i < sizes.length; i++) sizes[i] = CameraQuality.CHOICES[i - 1].brief;
        size = new Row(page, "Quality", sizes, index -> Settings.CAMERA_QUALITY.save(CameraQuality.values()[index]));
        frames = new Row(page, "Frames per second", new String[]{"30", "60"},
                index -> Settings.CAMERA_60_FPS.save(index == 1));
        detail = new Row(page, "Detail", new String[]{L10n.t(activity, "Normal"), L10n.t(activity, "High")},
                index -> Settings.CAMERA_MORE_DETAIL.save(index == 1));
        steady = new Row(page, "Stabilization", new String[]{L10n.t(activity, "Off"), L10n.t(activity, "On")},
                index -> Settings.CAMERA_STEADY.save(index == 1));

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(page);

        LinearLayout actions = new LinearLayout(activity);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        int edge = SettingsUi.dp(activity, 12);
        actions.setPaddingRelative(side, SettingsUi.dp(activity, 4), edge, edge);
        total = SettingsUi.text(activity, "", 15, SettingsUi.textPrimary(), Typeface.BOLD);
        actions.addView(total, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        Button done = new Button(activity);
        done.setText(L10n.t(activity, "Done"));
        SettingsUi.styleActionButton(done, true);
        done.setOnClickListener(tapped -> dialog.dismiss());
        actions.addView(done);

        LinearLayout all = new LinearLayout(activity);
        all.setOrientation(LinearLayout.VERTICAL);
        TextView title = SettingsUi.dialogTitle(activity, L10n.t(activity, "Recording quality"));
        title.setPadding(side, side, side, 0);
        all.addView(title);
        all.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1));
        all.addView(actions, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        dialog.setContentView(all);
    }

    /** Marks what is picked now, and what this phone can't do. */
    private void refresh() {
        CameraQuality.Choice choice = CameraQuality.active();
        boolean own = choice == null;
        int picked = 0;
        for (int i = 0; i < CameraQuality.CHOICES.length; i++) {
            if (CameraQuality.CHOICES[i] == choice) picked = i + 1;
            size.buttons[i + 1].setEnabled(CameraQuality.takes(CameraQuality.CHOICES[i]));
        }
        size.show(picked, L10n.t(activity, own ? "TikTok picks the size, frame rate and detail itself."
                : "The larger the number, the sharper the picture."));

        boolean fast = CameraQuality.canBeFast();
        frames.buttons[0].setEnabled(!own);
        frames.buttons[1].setEnabled(fast);
        frames.show(own ? -1 : CameraQuality.fast() ? 1 : 0, own ? "" : L10n.t(activity, fast
                ? "60 looks smoother when things move. 30 is better in the dark."
                : "This phone films this size at 30 only."));

        for (TextView button : detail.buttons) button.setEnabled(!own);
        detail.show(own ? -1 : Settings.CAMERA_MORE_DETAIL.get() ? 1 : 0, own ? ""
                : L10n.t(activity, "High keeps the picture cleaner and makes a larger file."));
        for (Row row : new Row[]{frames, detail}) row.note.setVisibility(own ? View.GONE : View.VISIBLE);

        steady.show(Settings.CAMERA_STEADY.get() ? 1 : 0,
                L10n.t(activity, "Smooths out shaky hands. The picture gets a bit narrower."));

        total.setText(own ? "" : L10n.f(activity, "About %1$d MB a minute", CameraQuality.minute()));
    }

    /** For the test: the buttons by what they say. */
    TextView button(String label) {
        for (Row row : new Row[]{size, frames, detail, steady}) {
            for (TextView button : row.buttons) if (label.contentEquals(button.getText())) return button;
        }
        return null;
    }

    String total() {
        return total.getText().toString();
    }

    Dialog dialog() {
        return dialog;
    }
}
