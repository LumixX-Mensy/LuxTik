/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.SettingsContextRule;

/** The top of LuxTik settings: which version is the newest. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class UpdateStatusTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private final List<String> asked = new CopyOnWriteArrayList<>();
    private volatile String answer = "{\"tag_name\":\"v1.0.2\"}";
    private volatile long now = 1_000_000_000L;
    private int redrawn;
    private final Runnable watcher = () -> redrawn++;

    @Before public void setUp() {
        UpdateNotice.resetForTests();
        UpdateStatus.resetForTests();
        UpdateStatus.currentForTests = "1.0.2";
        UpdateNotice.clock = () -> now;
        UpdateNotice.fetcher = userAgent -> {
            asked.add(userAgent);
            if (answer == null) throw new IOException("offline");
            return answer;
        };
        UpdateStatus.watch(watcher);
    }

    @After public void tearDown() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        UpdateNotice.resetForTests();
        UpdateStatus.resetForTests();
        UpdateButton.resetForTests();
        Settings.CHECK_FOR_UPDATES.resetToDefault();
        Settings.UPDATE_CHECKED_AT.resetToDefault();
        Settings.UPDATE_DISMISSED.resetToDefault();
        Settings.UPDATE_OFFER.resetToDefault();
    }

    private static void settle() throws Exception {
        for (int i = 0; i < 3; i++) {
            Utils.awaitBackgroundTasksForTests();
            shadowOf(Looper.getMainLooper()).idle();
        }
    }

    private static String line() {
        return UpdateStatus.line(RuntimeEnvironment.getApplication()).replaceAll("[\u2066-\u2069]", "");
    }

    private static String button() {
        return UpdateStatus.button(RuntimeEnvironment.getApplication());
    }

    @Test public void openingTheSettingsAsksOnceInTenMinutes() throws Exception {
        assertEquals("", line());
        UpdateStatus.onSettingsShown();
        settle();
        assertEquals(List.of("LuxTik/1.0.2"), asked);
        assertEquals("This is the newest version", line());
        assertEquals("Check", button());
        assertFalse(UpdateStatus.waits());
        assertTrue("the header wasn't told", redrawn >= 2);

        now += UpdateStatus.FRESH_MS - 1;
        UpdateStatus.onSettingsShown();
        settle();
        assertEquals("asked again too soon", 1, asked.size());

        now += 1;
        answer = "{\"tag_name\":\"v1.0.7\"}";
        UpdateStatus.onSettingsShown();
        settle();
        assertEquals(2, asked.size());
        assertEquals("straight to the newest, whatever came between", "Newest version: 1.0.7", line());
        assertEquals("Update", button());
        assertTrue(UpdateStatus.waits());
    }

    @Test public void withTheCheckOffOnlyATapAsks() throws Exception {
        Settings.CHECK_FOR_UPDATES.save(false);
        UpdateStatus.onSettingsShown();
        settle();
        assertTrue(asked.isEmpty());
        assertEquals("Check", button());
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        UpdateStatus.tap(activity);
        assertEquals("Looking for a newer version…", line());
        assertNull("nothing to tap while it looks", button());
        settle();
        assertEquals(1, asked.size());
        assertEquals("This is the newest version", line());
    }

    @Test public void withNoReleaseOutItDoesntBlameTheInternet() throws Exception {
        UpdateNotice.fetcher = agent -> { throw new UpdateNotice.NoneOut(); };
        UpdateStatus.onSettingsShown();
        settle();
        assertEquals("No newer version is out yet", line());
        assertEquals("Check", button());
        assertFalse(UpdateStatus.waits());
    }

    @Test public void aFailedCheckSaysSoAndKeepsWhatWasFound() throws Exception {
        answer = null;
        UpdateStatus.onSettingsShown();
        settle();
        assertEquals("Couldn't ask GitHub. Check the internet.", line());
        assertEquals("Check", button());

        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        answer = "{\"tag_name\":\"v1.0.3\"}";
        UpdateStatus.tap(activity);
        settle();
        assertEquals("Newest version: 1.0.3", line());

        now += UpdateStatus.FRESH_MS;
        answer = null;
        UpdateStatus.onSettingsShown();
        settle();
        assertEquals("an earlier find is gone", "Newest version: 1.0.3", line());
    }

    @Test public void aDismissedVersionStillShowsHereAndUpdateOpensItsCard() throws Exception {
        Settings.UPDATE_DISMISSED.save("v1.0.3");
        answer = "{\"tag_name\":\"v1.0.3\"}";
        UpdateStatus.onSettingsShown();
        settle();
        assertEquals("Newest version: 1.0.3", line());
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShadowAlertDialog.reset();
        UpdateStatus.tap(activity);
        settle();
        assertTrue("nothing opened", ShadowAlertDialog.getLatestAlertDialog() != null
                && ShadowAlertDialog.getLatestAlertDialog().isShowing());
    }

    @Test public void aBuildWithoutAVersionAsksNothing() throws Exception {
        UpdateStatus.currentForTests = "";
        UpdateStatus.onSettingsShown();
        settle();
        assertTrue(asked.isEmpty());
    }
}
