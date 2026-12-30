/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings.preference;

import android.content.Context;
import android.preference.Preference;
import android.view.View;

import java.util.Map;
import java.util.WeakHashMap;

import app.morphe.extension.shared.settings.preference.ImmediateAction;
import app.morphe.extension.tiktok.settings.L10n;

/**
 * Folds the rows a page seldom needs away under one row, so the page opens on what matters. They
 * stay on the page all the same: the search finds them, and a result opens the fold.
 */
@SuppressWarnings("deprecation")
public final class MoreRowsPreference extends Preference implements ImmediateAction {
    /** The fold each folded row is under. */
    private static final Map<Preference, MoreRowsPreference> OVER = new WeakHashMap<>();

    private final Runnable changed;
    private boolean open;

    /** {@code changed} has the list work out again which rows it shows. */
    public MoreRowsPreference(Context context, String key, String summary, Runnable changed) {
        super(context);
        this.changed = changed;
        setKey(key);
        setPersistent(false);
        setSummary(L10n.t(context, summary));
        name();
        setOnPreferenceClickListener(preference -> {
            unfold(!open);
            changed.run();
            return true;
        });
    }

    @Override public boolean actsOnTap() {
        return true;
    }

    /** Puts {@code row} under the fold, and answers it so it can go on the page. */
    public <T extends Preference> T under(T row) {
        OVER.put(row, this);
        return row;
    }

    private void unfold(boolean show) {
        open = show;
        name();
    }

    private void name() {
        setTitle(L10n.t(getContext(), open ? "Fewer settings" : "More settings"));
    }

    public static boolean hides(Object row) {
        MoreRowsPreference fold = row instanceof Preference ? OVER.get(row) : null;
        return fold != null && !fold.open;
    }

    /** Opens the fold {@code row} is under. False when it was in sight already. */
    static boolean reveal(Preference row) {
        if (row == null || !hides(row)) return false;
        OVER.get(row).unfold(true);
        return true;
    }

    @Override protected void onBindView(View view) {
        super.onBindView(view);
        SettingsUi.styleTitleAndSummary(view);
    }
}
