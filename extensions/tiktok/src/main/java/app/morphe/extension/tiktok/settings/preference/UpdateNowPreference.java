/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings.preference;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.preference.Preference;
import android.view.View;

import app.morphe.extension.shared.settings.preference.ImmediateAction;
import app.morphe.extension.tiktok.settings.L10n;
import app.morphe.extension.tiktok.settings.UpdateNotice;

/** Asks GitHub for a newer LuxTik at once, without waiting for the next opening of TikTok. */
@SuppressWarnings("deprecation")
public final class UpdateNowPreference extends Preference implements ImmediateAction {
    /** The row's key, so the settings search can index it; no Setting has it. */
    static final String KEY = "action_update_now";

    @Override public boolean actsOnTap() {
        return true;
    }

    public UpdateNowPreference(Context context) {
        super(context);
        setKey(KEY);
        setTitle(L10n.t(context, "Look for an update now"));
        setSummary(L10n.t(context, "An update downloads only what changed and always goes straight to the "
                + "newest LuxTik, however many you skipped."));
        setOnPreferenceClickListener(preference -> {
            Activity activity = activityOf(context);
            if (activity != null) UpdateNotice.checkNow(activity);
            return true;
        });
    }

    private static Activity activityOf(Context context) {
        Context at = context;
        while (at instanceof ContextWrapper) {
            if (at instanceof Activity) return (Activity) at;
            at = ((ContextWrapper) at).getBaseContext();
        }
        return null;
    }

    @Override protected void onBindView(View view) {
        super.onBindView(view);
        SettingsUi.styleTitleAndSummary(view);
    }
}
