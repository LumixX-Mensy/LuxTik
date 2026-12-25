/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.share;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.diagnostics.HookStatus;
import app.morphe.extension.shared.settings.PausedProcess;
import app.morphe.extension.tiktok.SettingsContextRule;
import app.morphe.extension.tiktok.settings.Settings;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** How many people one share can go to. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ShareMorePeopleTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After public void tearDown() {
        PausedProcess.set(false);
        Utils.setContext(RuntimeEnvironment.getApplication());
        Settings.SHARE_MORE_PEOPLE.resetToDefault();
        HookStatus.clear();
    }

    @Test public void theLimitIsRaisedAndAHigherOneStays() {
        assertTrue("TikTok reads the number as it starts", Settings.SHARE_MORE_PEOPLE.rebootApp);
        assertEquals(ShareMorePeople.LIFTED_LIMIT, ShareMorePeople.limit(10));
        assertEquals(80, ShareMorePeople.limit(80));
    }

    @Test public void offPausedOrTooEarlyTheLimitIsTikToks() {
        Settings.SHARE_MORE_PEOPLE.save(false);
        assertEquals(10, ShareMorePeople.limit(10));
        Settings.SHARE_MORE_PEOPLE.save(true);
        PausedProcess.set(true);
        assertEquals(10, ShareMorePeople.limit(10));
        PausedProcess.set(false);
        Utils.setContext(null);
        assertEquals(10, ShareMorePeople.limit(10));
    }
}
