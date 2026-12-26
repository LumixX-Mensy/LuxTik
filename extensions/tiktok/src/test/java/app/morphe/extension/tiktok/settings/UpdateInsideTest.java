/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowToast;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.PausedProcess;
import app.morphe.extension.tiktok.SettingsContextRule;

/** From GitHub's answer to the button, the download and Android's installer. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class UpdateInsideTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private final List<String> asked = new CopyOnWriteArrayList<>();
    private final List<String> downloaded = new CopyOnWriteArrayList<>();
    private volatile String answer;
    private volatile long now = 1_000_000_000L;
    private File old;
    private byte[] wanted;
    private byte[] update;
    private String id;

    @Before public void setUp() throws Exception {
        ShadowAlertDialog.reset();
        ShadowToast.reset();
        PausedProcess.set(false);
        UpdateNotice.resetForTests();
        UpdateButton.resetForTests();
        UpdateInstaller.resetForTests();
        SettingsStatus.updateInsideEnabled = true;

        old = UpdatePackTest.apk(folder.newFile("base.apk"), "one", "two");
        wanted = "the new LuxTik".getBytes("UTF-8");
        update = new UpdatePackTest.Writer().take(wanted).finish(old, wanted);
        id = UpdatePack.shortId(UpdatePack.idOf(old));
        RuntimeEnvironment.getApplication().getApplicationInfo().sourceDir = old.getPath();
        RuntimeEnvironment.getApplication().getApplicationInfo().splitSourceDirs = null;

        UpdateNotice.clock = () -> now;
        UpdateNotice.installed = () -> id;
        UpdateNotice.fetcher = userAgent -> {
            asked.add(userAgent);
            return answer;
        };
        UpdateInstaller.source = address -> {
            downloaded.add(address);
            return new ByteArrayInputStream(update);
        };
        // Two versions on: 1.0.1 and 1.0.2 were skipped, and there's a file from each of them too.
        answer = release("v1.0.3", id, "0123456789abcdef");
    }

    @After public void tearDown() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        UpdateNotice.resetForTests();
        UpdateButton.resetForTests();
        UpdateInstaller.resetForTests();
        SettingsStatus.updateInsideEnabled = false;
        Settings.UPDATE_CHECKED_AT.resetToDefault();
        Settings.UPDATE_DISMISSED.resetToDefault();
        Settings.UPDATE_OFFER.resetToDefault();
        new File(RuntimeEnvironment.getApplication().getCacheDir(), UpdateInstaller.CACHED).delete();
    }

    private String release(String tag, String... from) throws Exception {
        JSONArray files = new JSONArray().put(new JSONObject().put("name", "patches.mpp").put("size", 5));
        for (String one : from) {
            files.put(new JSONObject().put("name", UpdateOffer.fileName(tag, one)).put("state", "uploaded")
                    .put("size", update.length)
                    .put("digest", "sha256:" + UpdateInstaller.hex(UpdatePack.sha256().digest(update))));
        }
        return new JSONObject().put("tag_name", tag).put("body", "New\n\n- Small updates. More.\n")
                .put("assets", files).toString();
    }

    private static void settle() throws Exception {
        for (int i = 0; i < 3; i++) {
            Utils.awaitBackgroundTasksForTests();
            shadowOf(Looper.getMainLooper()).idle();
        }
    }

    /** What a start of TikTok does: onCreate asks, then the screen comes to the front. */
    private static ActivityController<Activity> start(String current) throws Exception {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class);
        UpdateButton.follow(controller.get());
        controller.setup();
        UpdateNotice.onOpening(controller.get(), current);
        settle();
        return controller;
    }

    private static PackageInstaller installer() {
        return RuntimeEnvironment.getApplication().getPackageManager().getPackageInstaller();
    }

    @Test public void theButtonLeadsStraightToTheNewest() throws Exception {
        try (ActivityController<Activity> controller = start("1.0.0")) {
            TextView button = UpdateButton.viewForTests();
            assertNotNull("no button", button);
            assertEquals(View.VISIBLE, button.getVisibility());
            assertEquals("Update · 1 MB", button.getText().toString());
            assertNull("a card came up as well", ShadowAlertDialog.getLatestAlertDialog());

            button.performClick();
            settle();
            assertEquals("one file, from 1.0.0 right to 1.0.3", 1, downloaded.size());
            assertEquals("https://github.com/LumixX-Mensy/LuxTik/releases/download/v1.0.3/LuxTik-1.0.3-from-"
                    + id + ".update", downloaded.get(0));
            assertEquals(1, installer().getMySessions().size());
            PackageInstaller.SessionInfo session = installer().getMySessions().get(0);
            assertEquals(RuntimeEnvironment.getApplication().getPackageName(), session.getAppPackageName());
            assertNull("it failed: " + ShadowToast.getTextOfLatestToast(), ShadowToast.getTextOfLatestToast());
        }
    }

    @Test public void theNextOpeningHasTheButtonWithoutAskingAgain() throws Exception {
        start("1.0.0").close();
        assertEquals(1, asked.size());
        UpdateButton.resetForTests();
        now += 1000;
        try (ActivityController<Activity> controller = start("1.0.0")) {
            assertEquals("asked again within the two hours", 1, asked.size());
            assertNotNull(UpdateButton.viewForTests());
        }
    }

    @Test public void onceItIsInTheButtonIsGone() throws Exception {
        start("1.0.0").close();
        UpdateButton.resetForTests();
        id = "fedcba9876543210";
        now += 1000;
        try (ActivityController<Activity> controller = start("1.0.3")) {
            assertNull(UpdateButton.viewForTests());
            assertEquals("", Settings.UPDATE_OFFER.get());
        }
    }

    @Test public void anApkNoFileIsForGetsTheCard() throws Exception {
        answer = release("v1.0.3", "0123456789abcdef");
        try (ActivityController<Activity> controller = start("1.0.0")) {
            assertNull(UpdateButton.viewForTests());
            assertNotNull(ShadowAlertDialog.getLatestAlertDialog());
        }
    }

    @Test public void holdingTheButtonShowsWhatIsNewAndDismissTakesItAway() throws Exception {
        try (ActivityController<Activity> controller = start("1.0.0")) {
            assertTrue(UpdateButton.viewForTests().performLongClick());
            AlertDialog card = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(card);
            assertEquals("Update downloads only what changed, 1 MB, and installs it. Your account and settings "
                    + "stay.\n\nNew\n• Small updates.", shadowOf(card).getMessage().toString());
            card.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            settle();
            assertNull(UpdateButton.viewForTests());
            assertEquals("v1.0.3", Settings.UPDATE_DISMISSED.get());
            assertEquals("", Settings.UPDATE_OFFER.get());
            assertTrue(downloaded.isEmpty());
        }
    }

    @Test public void aBrokenDownloadSaysSoAndCanBeTriedAgain() throws Exception {
        try (ActivityController<Activity> controller = start("1.0.0")) {
            byte[] right = update;
            update = "something else".getBytes("UTF-8");
            UpdateButton.viewForTests().performClick();
            settle();
            assertEquals("Couldn't download it. Check the internet.",
                    ShadowToast.getTextOfLatestToast());
            assertEquals(UpdateInstaller.Stage.READY, UpdateInstaller.stage());
            assertTrue(installer().getMySessions().isEmpty());

            update = right;
            UpdateButton.viewForTests().performClick();
            settle();
            assertEquals(2, downloaded.size());
            assertEquals(1, installer().getMySessions().size());
        }
    }

    @Test public void aRightDownloadIsNotFetchedTwice() throws Exception {
        File file = folder.newFile("kept");
        UpdateOffer offer = UpdateOffer.in(answer, "v1.0.3", id);
        UpdateInstaller.download(offer, file);
        UpdateInstaller.download(offer, file);
        assertEquals(1, downloaded.size());
        assertArrayEquals(update, Files.readAllBytes(file.toPath()));
    }

    @Test public void anUpdateForAnotherApkInstallsNothing() throws Exception {
        try (ActivityController<Activity> controller = start("1.0.0")) {
            RuntimeEnvironment.getApplication().getApplicationInfo().sourceDir =
                    UpdatePackTest.apk(folder.newFile("other.apk"), "one", "twO").getPath();
            UpdateButton.viewForTests().performClick();
            settle();
            assertEquals("Couldn't use it. Get LuxTik from its page.",
                    ShadowToast.getTextOfLatestToast());
            assertTrue("a half-written LuxTik was left behind", installer().getMySessions().isEmpty());
        }
    }

    @Test public void theSettingsRowSaysWhenThereIsNothingNewer() throws Exception {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            java.lang.ref.WeakReference<Activity> screen = new java.lang.ref.WeakReference<>(controller.get());
            UpdateNotice.checkNow(screen, "1.0.3");
            settle();
            assertEquals("You have the latest LuxTik", ShadowToast.getTextOfLatestToast());

            Settings.UPDATE_DISMISSED.save("v1.0.3");
            UpdateNotice.checkNow(screen, "1.0.0");
            settle();
            assertNotNull("asked for by hand, a dismissed one shows too", ShadowAlertDialog.getLatestAlertDialog());

            UpdateNotice.fetcher = userAgent -> { throw new IOException("offline"); };
            UpdateNotice.checkNow(screen, "1.0.0");
            settle();
            assertEquals("Couldn't ask GitHub. Check the internet.",
                    ShadowToast.getTextOfLatestToast());
        }
    }

    @Test public void onlyAndroidsOwnAnswerOpensAScreen() throws Exception {
        try (ActivityController<Activity> controller = start("1.0.0")) {
            UpdateButton.viewForTests().performClick();
            settle();
            Activity screen = controller.get();
            shadowOf(screen).clearNextStartedActivities();
            Utils.setActivity(screen);
            controller.windowFocusChanged(true);
            int session = installer().getMySessions().get(0).getSessionId();
            Intent asks = new Intent("anything").putExtra(PackageInstaller.EXTRA_SESSION_ID, session)
                    .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                    .putExtra(Intent.EXTRA_INTENT, new Intent("com.example.SCREEN"));
            UpdateInstaller.onAnswer(screen, asks);
            UpdateInstaller.showQuestion(screen);
            assertNull("another app's answer opened a screen", shadowOf(screen).getNextStartedActivity());

            UpdateInstaller.onAnswer(screen, asks.putExtra("token", UpdateInstaller.token));
            UpdateInstaller.showQuestion(screen);
            Intent shown = shadowOf(screen).getNextStartedActivity();
            assertNotNull("Android's question never showed", shown);
            assertEquals("com.example.SCREEN", shown.getAction());

            UpdateInstaller.onAnswer(screen, new Intent("anything").putExtra("token", UpdateInstaller.token)
                    .putExtra(PackageInstaller.EXTRA_SESSION_ID, session)
                    .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED));
            assertEquals("saying no leaves the button ready", UpdateInstaller.Stage.READY, UpdateInstaller.stage());
        }
    }

    @Test public void onlyGitHubIsAskedForTheFile() throws Exception {
        assertTrue(UpdateInstaller.isGitHub(new URL("https://github.com/a")));
        assertTrue(UpdateInstaller.isGitHub(new URL("https://release-assets.githubusercontent.com/a")));
        assertFalse(UpdateInstaller.isGitHub(new URL("http://github.com/a")));
        assertFalse(UpdateInstaller.isGitHub(new URL("https://evilgithubusercontent.com/a")));
        assertFalse(UpdateInstaller.isGitHub(new URL("https://github.com.example.org/a")));
    }

    @Test public void afterTheUpdateANotificationLeadsBack() {
        Context context = RuntimeEnvironment.getApplication();
        shadowOf(context.getPackageManager()).addActivityIfNotPresent(
                new android.content.ComponentName(context, "Main"));
        shadowOf(context.getPackageManager()).addIntentFilterForActivity(
                new android.content.ComponentName(context, "Main"), launcher());
        new UpdateReceiver().onReceive(context, new Intent(Intent.ACTION_BOOT_COMPLETED));
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        assertEquals(0, shadowOf(manager).size());
        new UpdateReceiver().onReceive(context, new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        assertEquals(1, shadowOf(manager).size());
        Notification said = shadowOf(manager).getAllNotifications().get(0);
        assertEquals("LuxTik is updated", said.extras.getString(Notification.EXTRA_TITLE));
    }

    private static android.content.IntentFilter launcher() {
        android.content.IntentFilter filter = new android.content.IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_LAUNCHER);
        return filter;
    }
}
