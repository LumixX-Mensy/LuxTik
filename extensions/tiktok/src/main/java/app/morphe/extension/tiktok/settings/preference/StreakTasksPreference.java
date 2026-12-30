/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings.preference;

import android.app.AlertDialog;
import android.content.Context;
import android.preference.Preference;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.inbox.StreakPeople;
import app.morphe.extension.shared.settings.preference.ImmediateAction;
import app.morphe.extension.tiktok.inbox.StreakTasks;
import app.morphe.extension.tiktok.settings.L10n;

/** LuxTik: does a streak pet's daily tasks for the people picked in the window it opens. */
@SuppressWarnings("deprecation")
public final class StreakTasksPreference extends Preference implements ImmediateAction {
    static final String KEY = "action_streak_tasks";
    private final Runnable done;

    public StreakTasksPreference(Context context, Runnable done) {
        super(context);
        this.done = done;
        setKey(KEY);
        setPersistent(false);
        setTitle(L10n.t(context, "Do the streak pet's tasks"));
        setSummary(L10n.t(context, "Sends 2 videos from For You and 10 messages to whoever you pick."));
        setOnPreferenceClickListener(tapped -> {
            open();
            return true;
        });
    }

    @Override public boolean actsOnTap() {
        return true;
    }

    private void open() {
        Context context = getContext();
        Utils.runOnBackgroundThread(() -> {
            List<StreakPeople.Person> alive = new ArrayList<>();
            for (StreakPeople.Person person : StreakPeople.load(context)) {
                if (!person.ended && person.days > 0) alive.add(person);
            }
            Utils.runOnMainThread(() -> pick(context, alive));
        });
    }

    private void pick(Context context, List<StreakPeople.Person> people) {
        if (people.isEmpty()) {
            Utils.showToastShort(L10n.t(context, "No streaks yet"));
            return;
        }
        if (SettingsUi.dialogOpen(KEY, context)) return;
        String[] names = new String[people.size()];
        boolean[] picked = new boolean[names.length];
        for (int index = 0; index < names.length; index++) {
            names[index] = L10n.f(context, "%1$s, %2$s", people.get(index).name,
                    L10n.quantity(context, people.get(index).days, "%1$s day", "%1$s days"));
        }
        // One streak needs no picking. With more, nobody gets twelve messages by accident.
        picked[0] = names.length == 1;
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(L10n.t(context, "Whose tasks to do?"))
                .setMultiChoiceItems(names, picked, (window, index, on) -> {
                    picked[index] = on;
                    boolean any = false;
                    for (boolean each : picked) any |= each;
                    ((AlertDialog) window).getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(any);
                })
                .setNegativeButton(L10n.t(context, "Cancel"), null)
                .setPositiveButton(L10n.t(context, "Send"), (window, which) -> {
                    List<StreakPeople.Person> chosen = new ArrayList<>();
                    for (int index = 0; index < picked.length; index++) if (picked[index]) chosen.add(people.get(index));
                    StreakTasks.start(context, chosen, done);
                })
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(picked[0]);
        SettingsUi.dialogOpened(KEY, context, dialog);
        SettingsUi.styleStandardAlertDialog(dialog);
    }

    @Override protected void onBindView(View view) {
        super.onBindView(view);
        SettingsUi.styleTitleAndSummary(view);
    }
}
