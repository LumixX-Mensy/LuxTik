/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.inbox;

import static org.junit.Assert.*;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.File;

import app.morphe.extension.tiktok.SettingsContextRule;
import app.morphe.extension.tiktok.SignedInUser;
import app.morphe.extension.tiktok.settings.Settings;

/** A streak that ended is told about once, and the notification opens TikTok's own window for it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class StreakRestoreTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();
    private static final long NOW = 1_790_000_000L;
    private Context context;
    private NotificationManager manager;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        SignedInUser.idForTests = "200";
        AutoStreak.nowForTests = NOW * 1000;
        Settings.AUTO_STREAK_STATE.resetToDefault();
        Settings.AUTO_STREAK.save(true);
        StreakFriends.forget();
    }

    @After public void tearDown() {
        SignedInUser.idForTests = null;
        AutoStreak.nowForTests = null;
        Settings.AUTO_STREAK.resetToDefault();
        Settings.AUTO_STREAK_RESTORE.resetToDefault();
        Settings.AUTO_STREAK_RESTORE_TOLD.resetToDefault();
        Settings.AUTO_STREAK_RESTORE_AUTO.resetToDefault();
        Settings.AUTO_STREAK_RESTORE_DONE.resetToDefault();
        Settings.AUTO_STREAK_EVERYONE.resetToDefault();
        Settings.AUTO_STREAK_SKIP.resetToDefault();
        Settings.AUTO_STREAK_RECIPIENT.resetToDefault();
        StreakCompensation.api = reflection;
        StreakFriends.forget();
    }

    private static final StreakCompensation.Api reflection = StreakCompensation.api;

    private void streak(int uid, long end, long until, int left) {
        File file = context.getDatabasePath("db_im_contact-200");
        file.getParentFile().mkdirs();
        try (SQLiteDatabase database = SQLiteDatabase.openOrCreateDatabase(file, null)) {
            database.execSQL("CREATE TABLE IF NOT EXISTS IM_USER_BASE_INFO (UID TEXT, NICK_NAME TEXT, UNIQUE_ID TEXT)");
            database.execSQL("CREATE TABLE IF NOT EXISTS USER_INTERACTION (ID TEXT NOT NULL, TARGET_TYPE INTEGER NOT NULL, "
                    + "BUSINESS_TYPE INTEGER NOT NULL, DATA TEXT, PRIMARY KEY(ID, TARGET_TYPE, BUSINESS_TYPE))");
            database.execSQL("INSERT INTO IM_USER_BASE_INFO VALUES (?, ?, ?)", new Object[]{String.valueOf(uid), "Friend " + uid, "f" + uid});
            database.execSQL("INSERT OR REPLACE INTO USER_INTERACTION VALUES (?, 1, 1, ?)", new Object[]{"0:1:200:" + uid,
                    "{\"active_start\":" + (end - 200_000) + ",\"active_before\":" + (end - 86_400) + ",\"end_at\":" + end
                            + ",\"streak\":12,\"restorable_before\":" + until + ",\"remain_restore_cnt\":" + left
                            + ",\"users\":[{\"uid\":200},{\"uid\":" + uid + "}]}"});
        }
        StreakFriends.forget();
    }

    @Test public void anEndedStreakIsToldAboutOnceAndOpensTikToksWindow() {
        streak(300, NOW - 3600, NOW + 100_000, 2);
        StreakRestore.check(context);
        var shown = Shadows.shadowOf(manager).getAllNotifications();
        assertEquals(1, shown.size());
        Notification notification = shown.get(0);
        assertEquals("Your streak with Friend 300 ended", notification.extras.getString(Notification.EXTRA_TITLE));
        Intent open = Shadows.shadowOf(notification.contentIntent).getSavedIntent();
        assertEquals(context.getPackageName(), open.getPackage());
        assertTrue(open.getDataString(), open.getDataString().startsWith("snssdk1233://chat/message?conversation_id=0%3A1%3A200%3A300"));
        assertEquals("streak_restore", open.getData().getQueryParameter("open_panel_type"));

        manager.cancelAll();
        StreakRestore.check(context);
        assertEquals("the same end was told about twice", 0, Shadows.shadowOf(manager).size());
    }

    @Test public void nothingIsSaidAboutAStreakTikTokWontTakeBack() {
        streak(300, NOW - 3600, NOW + 100_000, 0);
        streak(400, NOW - 200_000, NOW - 10, 2);
        streak(500, NOW + 3600, NOW + 100_000, 2);
        StreakRestore.check(context);
        assertEquals(0, Shadows.shadowOf(manager).size());
    }

    @Test public void theSwitchesKeepItQuiet() {
        streak(300, NOW - 3600, NOW + 100_000, 2);
        Settings.AUTO_STREAK_RESTORE.save(false);
        StreakRestore.check(context);
        Settings.AUTO_STREAK_RESTORE.save(true);
        Settings.AUTO_STREAK.save(false);
        StreakRestore.check(context);
        assertEquals(0, Shadows.shadowOf(manager).size());
    }

    @Test public void aStreakForSomeoneYouKeepComesBackByItself() {
        streak(300, NOW - 3600, NOW + 100_000, 2);
        Settings.AUTO_STREAK_EVERYONE.save(true);
        java.util.List<String> called = new java.util.ArrayList<>();
        StreakCompensation.api = conversation -> {
            called.add(conversation);
            return true;
        };
        StreakRestore.check(context);
        assertEquals(java.util.List.of("0:1:200:300"), called);
        var shown = Shadows.shadowOf(manager).getAllNotifications();
        assertEquals("one notification, that it came back", 1, shown.size());
        assertEquals("Your streak with Friend 300 is going again",
                shown.get(0).extras.getString(Notification.EXTRA_TITLE));

        manager.cancelAll();
        called.clear();
        StreakRestore.check(context);
        assertTrue("the same streak is not brought back twice", called.isEmpty());
        assertEquals(0, Shadows.shadowOf(manager).size());
    }

    @Test public void aFailedRestoreFallsBackToTheTapNotification() {
        streak(300, NOW - 3600, NOW + 100_000, 2);
        Settings.AUTO_STREAK_EVERYONE.save(true);
        StreakCompensation.api = conversation -> false;
        StreakRestore.check(context);
        var shown = Shadows.shadowOf(manager).getAllNotifications();
        assertEquals(1, shown.size());
        assertEquals("Your streak with Friend 300 ended", shown.get(0).extras.getString(Notification.EXTRA_TITLE));
    }

    @Test public void autoRestoreOffOnlyNotifies() {
        streak(300, NOW - 3600, NOW + 100_000, 2);
        Settings.AUTO_STREAK_EVERYONE.save(true);
        Settings.AUTO_STREAK_RESTORE_AUTO.save(false);
        StreakCompensation.api = conversation -> {
            throw new AssertionError("must not try to restore when auto is off");
        };
        StreakRestore.check(context);
        var shown = Shadows.shadowOf(manager).getAllNotifications();
        assertEquals(1, shown.size());
        assertEquals("Your streak with Friend 300 ended", shown.get(0).extras.getString(Notification.EXTRA_TITLE));
    }

    @Test public void nobodyYouDidNotKeepIsBroughtBack() {
        streak(300, NOW - 3600, NOW + 100_000, 2);
        Settings.AUTO_STREAK_EVERYONE.save(false);
        Settings.AUTO_STREAK_SKIP.save("0:1:200:300");
        // everyone is off and this chat is switched off, so the ended streak is only told about, not restored.
        StreakCompensation.api = conversation -> {
            throw new AssertionError("must not restore somebody not kept");
        };
        StreakRestore.check(context);
        var shown = Shadows.shadowOf(manager).getAllNotifications();
        assertEquals(1, shown.size());
        assertEquals("Your streak with Friend 300 ended", shown.get(0).extras.getString(Notification.EXTRA_TITLE));
    }
}
