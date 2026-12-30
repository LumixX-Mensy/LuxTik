/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings.preference;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Looper;
import android.preference.Preference;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;

import com.bytedance.router.SmartRouter;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.Setting;
import app.morphe.extension.tiktok.SettingsContextRule;
import app.morphe.extension.tiktok.SignedInUser;
import app.morphe.extension.tiktok.UiCapture;
import app.morphe.extension.tiktok.inbox.FriendPhoto;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.settings.SettingsStatus;
import app.morphe.extension.tiktok.settings.preference.TikTokPreferenceFragment.Section;

/** The streak page: who is on it, their pictures and switches, and what waits under More settings. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SuppressWarnings("deprecation")
public class StreakPageTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();
    private static final long HOUR = 3_600_000L;
    private static final String PHOTO = "{\"uri\":\"u\",\"url_list\":[\"https://p16.example/%s.webp\"]}";

    private boolean patched;

    public static class PageActivity extends Activity {
        @Override public void onCreate(Bundle state) {
            setTheme(android.R.style.Theme_Material_Light_NoActionBar);
            super.onCreate(state);
        }
    }

    @Before public void somebodyIsSignedIn() {
        patched = SettingsStatus.autoStreakEnabled;
        SettingsStatus.autoStreakEnabled = true;
        SignedInUser.idForTests = "200";
        SmartRouter.OPENED.clear();
        clean();
    }

    @After public void putBack() {
        SettingsStatus.autoStreakEnabled = patched;
        SignedInUser.idForTests = null;
        SmartRouter.OPENED.clear();
        clean();
        Utils.setIsDarkModeEnabled(false);
    }

    private static void clean() {
        for (Setting<?> setting : List.of(Settings.AUTO_STREAK, Settings.AUTO_STREAK_RECIPIENT, Settings.AUTO_STREAK_SKIP,
                Settings.AUTO_STREAK_STATE, Settings.AUTO_STREAK_EVERYONE, Settings.SETTINGS_THEME,
                Settings.AUTO_STREAK_RANDOM)) setting.resetToDefault();
    }

    /** TikTok's contacts and streaks as 48.3.3 keeps them. */
    private static SQLiteDatabase contacts() {
        File file = Utils.getContext().getDatabasePath("db_im_contact-200");
        file.getParentFile().mkdirs();
        SQLiteDatabase database = SQLiteDatabase.openOrCreateDatabase(file, null);
        database.execSQL("CREATE TABLE IF NOT EXISTS IM_USER_BASE_INFO (UID TEXT, NICK_NAME TEXT, UNIQUE_ID TEXT, "
                + "AVATAR_THUMB TEXT, AVATAR_MEDIUM TEXT)");
        database.execSQL("CREATE TABLE IF NOT EXISTS USER_INTERACTION (ID TEXT NOT NULL, TARGET_TYPE INTEGER NOT NULL, "
                + "BUSINESS_TYPE INTEGER NOT NULL, DATA TEXT, PRIMARY KEY(ID, TARGET_TYPE, BUSINESS_TYPE))");
        return database;
    }

    private static void person(SQLiteDatabase database, int uid, String handle, String name) {
        database.execSQL("INSERT INTO IM_USER_BASE_INFO VALUES (?, ?, ?, ?, ?)", new Object[]{String.valueOf(uid), name, handle,
                null, String.format(PHOTO, handle)});
    }

    /** A streak with the person {@code uid} that ends in {@code hours}, or ended that long ago. */
    private static void streak(SQLiteDatabase database, int uid, int days, int hours, int restores) {
        long end = System.currentTimeMillis() + hours * HOUR;
        String chat = uid < 200 ? "0:1:" + uid + ":200" : "0:1:200:" + uid;
        database.execSQL("INSERT OR REPLACE INTO USER_INTERACTION VALUES (?, 1, 1, ?)", new Object[]{chat,
                "{\"active_start\":" + (end / 1000 - 72 * 3600) + ",\"active_before\":" + (end / 1000 - 24 * 3600)
                        + ",\"end_at\":" + end / 1000 + ",\"streak\":" + days + ",\"restorable_before\":" + (end / 1000 + 48 * 3600)
                        + ",\"remain_restore_cnt\":" + restores + ",\"users\":[{\"uid\":200},{\"uid\":" + uid + "}]}"});
    }

    private static void friends() {
        try (SQLiteDatabase database = contacts()) {
            person(database, 100, "lina.b", "Lina 🌸");
            person(database, 300, "max", "Максим Константинопольский-Задунайский");
            person(database, 400, "zoe", "Zoe");
            person(database, 500, "artem", "Артём");
            person(database, 600, "kate", "Kate");
            person(database, 700, "ivan", "Ivan");
            database.execSQL("INSERT OR REPLACE INTO USER_INTERACTION VALUES ('0:1:100:200:200', 1, 2, ?)", new Object[]{
                    "{\"streak_pet_data\":{\"experience_points\":512,\"exp_for_level\":[0,20,60,150,300,450,700]}}"});
            streak(database, 100, 41, 60, 3);
            streak(database, 300, 128, 60, 3);
            streak(database, 400, 7, 5, 3);
            streak(database, 500, 23, -6, 3);
            streak(database, 600, 9, -6, 0);
        }
        forget();
    }

    private static void forget() {
        try {
            Class<?> friends = Class.forName("app.morphe.extension.tiktok.inbox.StreakFriends");
            var forget = friends.getDeclaredMethod("forget");
            forget.setAccessible(true);
            forget.invoke(null);
        } catch (ReflectiveOperationException gone) {
            throw new AssertionError(gone);
        }
    }

    private static void settle(Activity activity) {
        activity.getFragmentManager().executePendingTransactions();
        for (int round = 0; round < 60; round++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            try {
                Thread.sleep(5);
            } catch (InterruptedException stopped) {
                throw new AssertionError(stopped);
            }
        }
    }

    private static TikTokPreferenceFragment page(Activity activity) {
        Utils.setContext(activity);
        TikTokPreferenceFragment home = new TikTokPreferenceFragment();
        activity.getFragmentManager().beginTransaction().replace(android.R.id.content, home).commit();
        settle(activity);
        home.selectSection(Section.STREAK);
        lay(home);
        settle(activity);
        lay(home);
        return home;
    }

    /** Lays the page out tall enough for every row to be there at once. */
    private static void lay(TikTokPreferenceFragment home) {
        View view = home.getView();
        view.measure(View.MeasureSpec.makeMeasureSpec(780, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(6000, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, 780, 6000);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static <T extends View> List<T> all(View view, Class<T> kind) {
        List<T> found = new ArrayList<>();
        if (kind.isInstance(view)) found.add(kind.cast(view));
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) found.addAll(all(group.getChildAt(index), kind));
        }
        return found;
    }

    private static List<View> people(TikTokPreferenceFragment home) {
        List<View> rows = new ArrayList<>();
        for (View view : all(home.getView(), View.class)) if (StreakPeoplePreference.ROW_TAG.equals(view.getTag())) rows.add(view);
        return rows;
    }

    private static View person(TikTokPreferenceFragment home, String name) {
        for (View row : people(home)) for (TextView text : all(row, TextView.class)) if (text.getText().toString().contains(name)) return row;
        throw new AssertionError("nobody called " + name);
    }

    private static TextView text(View view, String words) {
        for (TextView text : all(view, TextView.class)) if (text.getText().toString().equals(words)) return text;
        return null;
    }

    private static List<String> rows(TikTokPreferenceFragment home) {
        ListView list = home.getView().findViewById(android.R.id.list);
        List<String> keys = new ArrayList<>();
        for (int index = 0; index < list.getCount(); index++) {
            Object item = list.getItemAtPosition(index);
            if (item instanceof Preference && ((Preference) item).getKey() != null) keys.add(((Preference) item).getKey());
        }
        return keys;
    }

    @Test public void everybodyWithAStreakIsThereWithAPictureAndTheirDays() {
        friends();
        Settings.AUTO_STREAK.save(true);
        try (var owner = Robolectric.buildActivity(PageActivity.class).setup().visible()) {
            TikTokPreferenceFragment home = page(owner.get());
            List<View> rows = people(home);
            assertEquals("the one to bring back, then the longest first", 4, rows.size());
            String[] names = {"Артём", "Максим", "Lina", "Zoe"};
            String[] days = {"23", "128", "41", "7"};
            for (int index = 0; index < names.length; index++) {
                assertSame(names[index], person(home, names[index]), rows.get(index));
                assertNotNull(names[index], text(rows.get(index), days[index]));
                assertEquals(1, all(rows.get(index), FriendPhoto.class).size());
                assertEquals("a picture for " + names[index], 1,
                        all(rows.get(index), com.bytedance.lighten.loader.SmartImageView.class).size());
            }
            assertTrue(String.valueOf(rows.get(2).getContentDescription()),
                    String.valueOf(rows.get(2).getContentDescription()).startsWith("Lina 🌸. 41 days. Goes out "));
            assertTrue("a streak about to end says when", String.valueOf(rows.get(3).getContentDescription()).contains("Ends on "));
            for (Switch control : all(rows.get(2), Switch.class)) assertTrue(control.isChecked());
        }
    }

    @Test public void aTapLeavesSomebodyOutAndAnotherTakesThemBack() {
        friends();
        Settings.AUTO_STREAK.save(true);
        try (var owner = Robolectric.buildActivity(PageActivity.class).setup().visible()) {
            Activity activity = owner.get();
            TikTokPreferenceFragment home = page(activity);
            assertTrue(person(home, "Lina").performClick());
            settle(activity);
            assertEquals("0:1:100:200", Settings.AUTO_STREAK_SKIP.get());
            lay(home);
            assertFalse(all(person(home, "Lina"), Switch.class).get(0).isChecked());
            assertNotNull(text(person(home, "Lina"), "Gets no messages"));
            assertTrue(all(person(home, "Zoe"), Switch.class).get(0).isChecked());

            assertTrue(person(home, "Lina").performClick());
            settle(activity);
            lay(home);
            assertEquals("", Settings.AUTO_STREAK_SKIP.get());
            assertEquals("nobody had to be entered by hand", "", Settings.AUTO_STREAK_RECIPIENT.get());
            assertTrue(all(person(home, "Lina"), Switch.class).get(0).isChecked());
        }
    }

    @Test public void bringBackOpensTikToksOwnWindowInThatChat() {
        friends();
        try (var owner = Robolectric.buildActivity(PageActivity.class).setup().visible()) {
            TikTokPreferenceFragment home = page(owner.get());
            TextView back = text(person(home, "Артём"), "Bring back");
            assertNotNull(back);
            assertTrue(back.performClick());
            assertEquals(List.of("aweme://chat/message?conversation_id=0%3A1%3A200%3A500&preview=1&open_panel_type=streak_restore"
                    + "&enter_from=inner_push&enter_method=inner_streak_restore_reminder"), SmartRouter.OPENED);
        }
    }

    @Test public void theSwitchOnTheCardIsTheSetting() {
        friends();
        try (var owner = Robolectric.buildActivity(PageActivity.class).setup().visible()) {
            Activity activity = owner.get();
            TikTokPreferenceFragment home = page(activity);
            assertFalse("nobody is messaged while it is off", person(home, "Lina").isEnabled());
            assertNull(text(home.getView(), "Send it now") == null ? null
                    : text(home.getView(), "Send it now").isShown() ? "shown" : null);
            StreakSwitchPreference keep = (StreakSwitchPreference) home.findPreference(Settings.AUTO_STREAK.key);
            View title = text(home.getView(), "Keep a streak going");
            View top = (View) title.getParent().getParent();
            assertTrue(top.performClick());
            settle(activity);
            assertTrue(keep.isChecked());
            assertTrue(Settings.AUTO_STREAK.savedValue());
            lay(home);
            assertTrue(person(home, "Lina").isEnabled());
            assertTrue(text(home.getView(), "Send it now").isShown());
        }
    }

    @Test public void theSeldomUsedRowsWaitUnderMoreSettingsAndTheSearchOpensThem() {
        friends();
        try (var owner = Robolectric.buildActivity(PageActivity.class).setup().visible()) {
            Activity activity = owner.get();
            TikTokPreferenceFragment home = page(activity);
            assertTrue(rows(home).contains("action_more_streak"));
            assertFalse(rows(home).contains(Settings.AUTO_STREAK_SPARK.key));
            Preference more = home.findPreference("action_more_streak");
            assertEquals("More settings", more.getTitle());
            more.getOnPreferenceClickListener().onPreferenceClick(more);
            assertTrue(rows(home).contains(Settings.AUTO_STREAK_SPARK.key));
            assertEquals("Fewer settings", more.getTitle());
            more.getOnPreferenceClickListener().onPreferenceClick(more);
            assertFalse(rows(home).contains(Settings.AUTO_STREAK_SPARK.key));

            home.openSection(Section.STREAK, Settings.AUTO_STREAK_SPARK.key);
            settle(activity);
            assertTrue("a search result opens the fold", rows(home).contains(Settings.AUTO_STREAK_SPARK.key));
        }
    }

    @Test public void withNobodyThePageSaysHowStreaksGetThere() {
        contacts().close();
        forget();
        try (var owner = Robolectric.buildActivity(PageActivity.class).setup().visible()) {
            TikTokPreferenceFragment home = page(owner.get());
            assertTrue(people(home).isEmpty());
            assertNotNull(text(home.getView(), "No streaks yet. They show up here by themselves once TikTok starts counting one."));
            assertNotNull(text(home.getView(), "Add someone"));
        }
    }

    @Test public void addSomeoneShowsPicturesToPickFrom() throws Exception {
        friends();
        Settings.AUTO_STREAK.save(true);
        try (var owner = Robolectric.buildActivity(PageActivity.class).setup().visible()) {
            Activity activity = owner.get();
            TikTokPreferenceFragment home = page(activity);
            assertTrue(((View) text(home.getView(), "Add someone").getParent()).performClick());
            settle(activity);
            AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            GridView grid = all(dialog.getWindow().getDecorView(), GridView.class).get(0);
            assertEquals(6, grid.getCount());
            View decor = dialog.getWindow().getDecorView();
            decor.measure(View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.AT_MOST));
            decor.layout(0, 0, decor.getMeasuredWidth(), decor.getMeasuredHeight());
            assertEquals(6, all(grid, FriendPhoto.class).size());
            int ivan = -1;
            for (int index = 0; index < grid.getCount(); index++) if (text(grid.getChildAt(index), "Ivan") != null) ivan = index;
            assertTrue(ivan >= 0);
            grid.performItemClick(grid.getChildAt(ivan), ivan, ivan);
            settle(activity);
            paint(decor);
            decor.measure(View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.AT_MOST));
            UiCapture.save(decor, "streak/picker.png", 700, decor.getMeasuredHeight());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            settle(activity);
            assertEquals("@ivan", Settings.AUTO_STREAK_RECIPIENT.get());
            lay(home);
            assertNotNull("somebody without a streak is on the page too", person(home, "Ivan"));
        }
    }

    /** With the phone's text at its largest every name still has room, and no days are cut off. */
    @Test @Config(qualifiers = "ru-w390dp-h844dp-xhdpi") public void theLargestTextFits() throws Exception {
        friends();
        Settings.AUTO_STREAK.save(true);
        org.robolectric.RuntimeEnvironment.setFontScale(2f);
        try (var owner = Robolectric.buildActivity(PageActivity.class).setup().visible()) {
            TikTokPreferenceFragment home = page(owner.get());
            paint(home.getView());
            UiCapture.save(home.getView(), "streak/page-big.png", 780, 3600);
            for (View row : people(home)) {
                for (TextView text : all(row, TextView.class)) {
                    assertTrue(text.getText() + " takes " + text.getLineCount() + " lines", text.getLineCount() <= 3);
                }
            }
        } finally {
            org.robolectric.RuntimeEnvironment.setFontScale(1f);
        }
    }

    /** What the reader sees, light and dark, with something in place of the pictures the network brings. */
    @Test @Config(qualifiers = "ru-w390dp-h844dp-xhdpi") public void draws() throws Exception {
        friends();
        for (String look : new String[]{"light", "dark", "off"}) {
            Settings.AUTO_STREAK.save(!look.equals("off"));
            Settings.SETTINGS_THEME.save(look.equals("dark") ? "dark" : "light");
            try (var owner = Robolectric.buildActivity(PageActivity.class).setup().visible()) {
                TikTokPreferenceFragment home = page(owner.get());
                paint(home.getView());
                UiCapture.save(home.getView(), "streak/page-" + look + ".png", 780, 3100);
                if (!look.equals("light")) continue;
                Preference more = home.findPreference("action_more_streak");
                more.getOnPreferenceClickListener().onPreferenceClick(more);
                lay(home);
                UiCapture.save(home.getView(), "streak/page-more.png", 780, 5200);
            }
        }
    }

    private static void paint(View view) {
        int[][] colors = {{0xFF86A8E7, 0xFF7F7FD5}, {0xFFF6D365, 0xFFFDA085}, {0xFF84FAB0, 0xFF8FD3F4}, {0xFFD4FC79, 0xFF96E6A1}};
        int next = 0;
        for (ImageView image : all(view, com.bytedance.lighten.loader.SmartImageView.class)) {
            image.setImageDrawable(new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors[next++ % colors.length]));
        }
    }
}
