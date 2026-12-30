/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings.preference;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.settings.L10n;

/** LuxTik: the Telegram channel new versions come out in: open it, copy its link or send it to a friend. */
final class LuxChannel {
    static final String KEY = "action_lux_channel";
    static final String URL = "https://t.me/LuXGrame";

    private LuxChannel() {}

    static void ask(Activity activity) {
        if (activity == null || activity.isFinishing() || SettingsUi.dialogOpen(KEY, activity)) return;
        String[] choices = {L10n.t(activity, "Open the channel"), L10n.t(activity, "Copy the link"),
                L10n.t(activity, "Share with friends")};
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(L10n.t(activity, "Telegram channel"))
                .setItems(choices, (window, which) -> {
                    if (which == 0) {
                        SettingsHomePage.openWebPage(activity, URL);
                    } else if (which == 1) {
                        Utils.setClipboard(activity, "LuXGrame", URL);
                        Utils.showToastShort(L10n.t(activity, "Link copied"));
                    } else {
                        activity.startActivity(Intent.createChooser(shareIntent(L10n.f(activity,
                                "LuxTik and LuxGram, new versions: %1$s", URL)), L10n.t(activity, "Share with friends")));
                    }
                })
                .setNegativeButton(L10n.t(activity, "Close"), null)
                .show();
        SettingsUi.dialogOpened(KEY, activity, dialog);
        SettingsUi.styleStandardAlertDialog(dialog);
    }

    static Intent shareIntent(String text) {
        return new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
    }
}
