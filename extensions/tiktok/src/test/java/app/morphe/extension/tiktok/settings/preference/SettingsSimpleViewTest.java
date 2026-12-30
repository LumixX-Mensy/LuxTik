/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings.preference;

import static org.junit.Assert.*;

import android.app.Activity;
import android.os.Bundle;
import android.os.Looper;
import android.preference.Preference;
import android.view.View;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.settings.SettingsStatus;

/** The first page as a short list, its switches, and the way to the full page and back. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w390dp-h708dp-mdpi")
public class SettingsSimpleViewTest {
    private final Map<Field, Boolean> flags = new LinkedHashMap<>();

    public static class PageActivity extends Activity {
        @Override public void onCreate(Bundle state) {
            setTheme(android.R.style.Theme_Material_Light_NoActionBar);
            super.onCreate(state);
        }
    }

    @Before public void everythingPatched() throws Exception {
        // The settings read their storage the first time one is named.
        Utils.setContext(RuntimeEnvironment.getApplication());
        for (Field field : SettingsStatus.class.getDeclaredFields()) {
            if (field.getType() != boolean.class || !Modifier.isStatic(field.getModifiers())) continue;
            field.setAccessible(true);
            flags.put(field, field.getBoolean(null));
            field.setBoolean(null, true);
        }
    }

    @After public void putBack() throws Exception {
        for (var entry : flags.entrySet()) entry.getKey().setBoolean(null, entry.getValue());
        for (var setting : List.of(Settings.SETTINGS_SIMPLE, Settings.REMOVE_ADS, Settings.SETTINGS_AS_LIST)) {
            setting.save(setting.defaultValue);
        }
    }

    private static TikTokPreferenceFragment home(Activity activity) {
        Utils.setContext(activity);
        TikTokPreferenceFragment fragment = new TikTokPreferenceFragment();
        activity.getFragmentManager().beginTransaction().replace(android.R.id.content, fragment).commit();
        settle(activity);
        return fragment;
    }

    private static void settle(Activity activity) {
        activity.getFragmentManager().executePendingTransactions();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    /** The names the list shows, top to bottom. */
    private static List<String> shown(TikTokPreferenceFragment home) {
        ListView list = home.getView().findViewById(android.R.id.list);
        List<String> names = new ArrayList<>();
        for (int i = 0; i < list.getCount(); i++) {
            Object item = list.getItemAtPosition(i);
            if (item instanceof SectionHeadingPreference) names.add("# " + ((Preference) item).getTitle());
            else if (item instanceof SettingsMenuPreference) names.add(String.valueOf(((Preference) item).getTitle()));
        }
        return names;
    }

    private static View row(TikTokPreferenceFragment home, String key) {
        ListView list = home.getView().findViewById(android.R.id.list);
        for (int i = 0; i < list.getCount(); i++) {
            Object item = list.getItemAtPosition(i);
            if (item instanceof Preference && key.equals(((Preference) item).getKey())) {
                return list.getAdapter().getView(i, null, list);
            }
        }
        throw new AssertionError("no row " + key);
    }

    private static void tap(Activity activity, TikTokPreferenceFragment home, String key) {
        Preference row = home.findPreference(key);
        assertNotNull(key, row);
        assertTrue(key, row.getOnPreferenceClickListener().onPreferenceClick(row));
        settle(activity);
    }

    @Test public void theShortListStandsInForTheCategoriesAndLeadsToThem() {
        Settings.SETTINGS_SIMPLE.save(true);
        try (var owner = Robolectric.buildActivity(PageActivity.class).setup().visible()) {
            Activity activity = owner.get();
            TikTokPreferenceFragment home = home(activity);
            assertEquals(Arrays.asList("# Streaks", "Keep a streak going",
                    "# Filming and posting", "Recording quality", "Post without extra compression",
                    "# Saving", "Save without the watermark", "Ask for the quality on each save",
                    "# Feed", "Remove feed ads", "Hide LIVE videos", "Show follow status",
                    "# Privacy", "Block usage reports",
                    "# Look", "Colors and language", "Telegram channel", "All settings"), shown(home));

            tap(activity, home, SettingsSimpleView.ALL_KEY);
            assertFalse(Settings.SETTINGS_SIMPLE.savedValue());
            List<String> full = shown(home);
            assertTrue(full.toString(), full.containsAll(List.of("Downloads", "Inbox", "Backup and restore", "Show the short list")));
            assertFalse("a short row stayed on the full page", full.contains("All settings"));
            assertNull(home.findPreference("simple_look"));

            tap(activity, home, SettingsSimpleView.SHORT_KEY);
            assertTrue(Settings.SETTINGS_SIMPLE.savedValue());
            assertEquals("All settings", shown(home).get(shown(home).size() - 1));
        }
    }

    @Test public void aSwitchOnTheShortListFlipsItsSettingAndSaysWhatItDoes() {
        Settings.SETTINGS_SIMPLE.save(true);
        Settings.REMOVE_ADS.save(false);
        try (var owner = Robolectric.buildActivity(PageActivity.class).setup().visible()) {
            Activity activity = owner.get();
            TikTokPreferenceFragment home = home(activity);
            String key = "simple_" + Settings.REMOVE_ADS.key;
            View before = row(home, key);
            Switch control = before.findViewWithTag("luxtik_row_switch");
            assertNotNull("the row has no switch", control);
            assertFalse(control.isChecked());
            assertNull("a switch has an arrow beside it", before.findViewWithTag(ScreenColors.CHEVRON));
            assertFalse("the switch takes the row's tap", control.isClickable());
            assertEquals("No sponsored videos between the others",
                    ((TextView) before.findViewById(android.R.id.summary)).getText().toString());

            tap(activity, home, key);
            assertTrue(Settings.REMOVE_ADS.savedValue());
            assertTrue(((Switch) row(home, key).findViewWithTag("luxtik_row_switch")).isChecked());
            assertNull("a row that opens a page has a switch", row(home, "simple_look").findViewWithTag("luxtik_row_switch"));
        }
    }

    @Test public void theOneLongListAndAnOpenPageKeepTheShortRowsOut() {
        Settings.SETTINGS_SIMPLE.save(true);
        try (var owner = Robolectric.buildActivity(PageActivity.class).setup().visible()) {
            Activity activity = owner.get();
            TikTokPreferenceFragment home = home(activity);
            tap(activity, home, "simple_look");
            assertFalse("the page shows the short list too", shown(home).contains("All settings"));
        }
        Settings.SETTINGS_AS_LIST.save(true);
        try (var owner = Robolectric.buildActivity(PageActivity.class).setup().visible()) {
            assertFalse(shown(home(owner.get())).contains("All settings"));
        }
    }
}
