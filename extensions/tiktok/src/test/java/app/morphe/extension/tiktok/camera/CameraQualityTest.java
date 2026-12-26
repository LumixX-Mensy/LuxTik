/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.camera;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Intent;
import android.os.Looper;
import android.util.Range;
import android.widget.TextView;

import app.morphe.extension.tiktok.SettingsContextRule;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.settings.SettingsStatus;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CameraQualityTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();
    private static final int[] SERVER = {720, 1280};

    /** TikTok's holder of the recording size. */
    public static final class Holder {
        int renewed;
        public void invalidate() { renewed++; }
    }

    @Before public void setUp() {
        SettingsStatus.cameraQualityEnabled = true;
        CameraQuality.phoneForTests((width, height, rate) -> true);
    }

    @After public void tearDown() {
        SettingsStatus.cameraQualityEnabled = false;
        Settings.CAMERA_QUALITY.save(Settings.CAMERA_QUALITY.defaultValue);
        Settings.CAMERA_60_FPS.save(false);
        Settings.CAMERA_MORE_DETAIL.save(false);
        Settings.CAMERA_STEADY.save(false);
        Settings.CAMERA_BUTTON.save(false);
        Settings.FRONT_CAMERA_ZOOM.save(false);
        CameraQuality.phoneForTests(null);
    }

    @Test public void leftToTikTokNothingChanges() {
        assertEquals(CameraQuality.TIKTOK, Settings.CAMERA_QUALITY.defaultValue);
        assertSame(SERVER, CameraQuality.size(SERVER));
        assertSame(SERVER, CameraQuality.preview(SERVER));
        assertEquals(3.5f, CameraQuality.bitrate(3.5f), 0);
        assertFalse(CameraQuality.hardware(false));
        assertTrue(CameraQuality.hardware(true));
        Settings.CAMERA_60_FPS.save(true);
        assertFalse("TikTok decides on all of it", CameraQuality.fast());
        assertEquals(-1, CameraQuality.rate(-1));
    }

    @Test public void theChoiceSetsTheSizeTheRateAndTheCamerasPicture() {
        Settings.CAMERA_QUALITY.save("1080");
        assertArrayEquals(new int[]{1080, 1920}, CameraQuality.size(SERVER));
        assertEquals("TikTok asks the encoder for three times this", 14f, CameraQuality.bitrate(3.5f) * 3, 0.01f);
        Settings.CAMERA_MORE_DETAIL.save(true);
        assertEquals(24f, CameraQuality.bitrate(3.5f) * 3, 0.01f);
        assertArrayEquals(new int[]{1080, 1920}, CameraQuality.preview(SERVER));
        // TikTok's other shapes keep their shape, and an unset size takes the choice's own.
        assertArrayEquals(new int[]{1080, 1440}, CameraQuality.preview(new int[]{720, 960}));
        assertArrayEquals(new int[]{1080, 1080}, CameraQuality.preview(new int[]{720, 720}));
        assertArrayEquals(new int[]{1080, 1920}, CameraQuality.preview(new int[0]));
        assertArrayEquals(new int[]{1080, 1920}, CameraQuality.preview(null));
    }

    @Test public void aPhoneThatCantTakeTheChoiceGetsTheNextOneDown() {
        CameraQuality.phoneForTests((width, height, rate) -> width <= 1080);
        Settings.CAMERA_QUALITY.save("2160");
        assertArrayEquals(new int[]{1080, 1920}, CameraQuality.size(SERVER));
        assertEquals(14f, CameraQuality.bitrate(1) * 3, 0.01f);
        CameraQuality.phoneForTests((width, height, rate) -> false);
        assertSame("nothing fits, so TikTok's own", SERVER, CameraQuality.size(SERVER));
        CameraQuality.phoneForTests((width, height, rate) -> true);
        Settings.CAMERA_QUALITY.save("from a newer version");
        assertNull(CameraQuality.active());
    }

    @Test public void sixtyIsUsedOnlyWhereThePhoneFilmsThatSizeAtSixty() {
        CameraQuality.phoneForTests((width, height, rate) -> rate == 30 || width <= 1080);
        Settings.CAMERA_QUALITY.save("1080");
        assertEquals("TikTok asks for 15 to 60 by itself", 30, CameraQuality.rate(-1));
        Settings.CAMERA_60_FPS.save(true);
        assertEquals(60, CameraQuality.rate(-1));
        assertEquals("more pictures, more room", 21f, CameraQuality.bitrate(1) * 3, 0.01f);
        Settings.CAMERA_QUALITY.save("2160");
        assertEquals(30, CameraQuality.rate(-1));
        assertEquals(40f, CameraQuality.bitrate(1) * 3, 0.01f);
        Range<Integer> own = new Range<>(15, 30);
        assertSame("no camera to ask", own, CameraQuality.frames(null, own));
    }

    @Test public void theSteadiestRangeThatReachesTheRateWins() {
        @SuppressWarnings("unchecked") Range<Integer>[] ranges = new Range[]{
                new Range<>(15, 15), new Range<>(15, 30), new Range<>(24, 30), new Range<>(15, 60), new Range<>(60, 60), new Range<>(30, 60), new Range<>(30, 120)};
        assertEquals(new Range<>(60, 60), CameraQuality.steadiest(ranges, 60));
        assertEquals(new Range<>(24, 30), CameraQuality.steadiest(ranges, 30));
        assertNull(CameraQuality.steadiest(ranges, 90));
        assertNull(CameraQuality.steadiest(null, 60));
    }

    @Test public void withoutItsPatchASavedChoiceDoesNothing() {
        Settings.CAMERA_QUALITY.save("2160");
        SettingsStatus.cameraQualityEnabled = false;
        assertSame(SERVER, CameraQuality.size(SERVER));
        assertEquals(3.5f, CameraQuality.bitrate(3.5f), 0);
    }

    @Test public void aNewChoiceIsReadAgainOnceAndAnOldOneIsLeft() {
        Holder holder = new Holder();
        CameraQuality.fresh(holder);
        CameraQuality.fresh(holder);
        assertEquals(0, holder.renewed);
        Settings.CAMERA_QUALITY.save("1440");
        CameraQuality.fresh(holder);
        CameraQuality.fresh(holder);
        assertEquals(1, holder.renewed);
        CameraQuality.fresh(null);
    }

    @Test public void stabilizationTakesTheKindThatHoldsTikToksPictureToo() {
        assertEquals(2, CameraQuality.steadiness(new int[]{0, 1, 2}));
        assertEquals(1, CameraQuality.steadiness(new int[]{0, 1}));
        assertEquals(0, CameraQuality.steadiness(new int[]{0}));
        assertEquals(0, CameraQuality.steadiness(null));
        assertFalse(CameraQuality.steadyWanted());
        Settings.CAMERA_STEADY.save(true);
        assertTrue("also while TikTok picks the size", CameraQuality.steadyWanted());
        CameraQuality.steady(null, null);
        SettingsStatus.cameraQualityEnabled = false;
        assertFalse(CameraQuality.steadyWanted());
    }

    @Test public void frontZoomIsOnlyFreedWhenAskedFor() {
        assertTrue(CameraQuality.blocksFrontZoom(true));
        assertFalse(CameraQuality.blocksFrontZoom(false));
        Settings.FRONT_CAMERA_ZOOM.save(true);
        assertFalse(CameraQuality.blocksFrontZoom(true));
        SettingsStatus.cameraQualityEnabled = false;
        assertTrue(CameraQuality.blocksFrontZoom(true));
    }

    @Test public void everyChoiceSaysWhatAMinuteTakesUp() {
        String[] values = CameraQuality.values();
        String[] labels = CameraQuality.labels(RuntimeEnvironment.getApplication());
        assertEquals(values.length, labels.length);
        assertEquals(CameraQuality.TIKTOK, values[0]);
        int before = 0;
        for (CameraQuality.Choice choice : CameraQuality.CHOICES) {
            int size = choice.megabytesPerMinute(false, false);
            assertTrue("larger than the one before", size > before);
            assertTrue(choice.megabytesPerMinute(true, false) > size);
            assertTrue(choice.megabytesPerMinute(false, true) > size);
            before = size;
        }
        assertEquals("Quality \u25be", CameraButton.badge(RuntimeEnvironment.getApplication()).toString());
        assertEquals("TikTok decides", CameraQuality.line(RuntimeEnvironment.getApplication()));
        Settings.CAMERA_QUALITY.save("1080");
        Settings.CAMERA_MORE_DETAIL.save(true);
        assertEquals("24 of TikTok's megabits and the sound", 190, CameraQuality.minute());
        assertEquals("1080p · 30 FPS · 190 MB/min", CameraQuality.line(RuntimeEnvironment.getApplication()));
        Settings.CAMERA_60_FPS.save(true);
        assertEquals("1080p · 60 FPS \u25be\n280 MB/min",
                CameraButton.badge(RuntimeEnvironment.getApplication()).toString());
    }

    @Test public void thePageSetsSizeFramesAndDetailAndSaysWhenItChangedAnything() {
        CameraQuality.phoneForTests((width, height, rate) -> rate == 30 || width <= 1080);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        int[] changed = {0};
        CameraPanel page = CameraPanel.open(activity, () -> changed[0]++);
        assertTrue("TikTok decides", page.button("Auto").isSelected());
        for (String off : new String[]{"30", "60", "Normal", "High"}) {
            assertFalse(off, page.button(off).isEnabled());
            assertFalse(off, page.button(off).isSelected());
        }
        assertEquals("", page.total());

        page.button("1080p").performClick();
        assertEquals("1080", Settings.CAMERA_QUALITY.get());
        assertTrue(page.button("30").isSelected());
        assertTrue(page.button("Normal").isSelected());
        page.button("60").performClick();
        page.button("High").performClick();
        assertTrue(page.button("60").isSelected());
        assertTrue(CameraQuality.fast());
        assertTrue(Settings.CAMERA_MORE_DETAIL.get());
        assertEquals("About 280 MB a minute", page.total());

        page.button("On").performClick();
        assertTrue(Settings.CAMERA_STEADY.get());
        assertTrue(page.button("On").isSelected());

        page.button("4K").performClick();
        TextView sixty = page.button("60");
        assertFalse("this phone's 4K stops at 30", sixty.isEnabled());
        assertTrue(page.button("30").isSelected());
        assertTrue("and the wish stays for the other sizes", Settings.CAMERA_60_FPS.get());

        page.dialog().dismiss();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, changed[0]);
        CameraPanel again = CameraPanel.open(activity, () -> changed[0]++);
        again.dialog().dismiss();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("nothing was changed", 1, changed[0]);
    }

    /** TikTok's camera page, with its names. */
    public static class Page {
        public final Video LLLLII = new Video();
    }

    public static class Video {
        public final Model cameraComponentModel = new Model();
        String music;
        public String getMusicId() { return music; }
    }

    public static class Model {
        public List<Object> mDurings = new ArrayList<>();
        public boolean isRetakeMode;
    }

    @Test public void theCameraOpensAgainOnlyWhileNothingWouldBeLost() {
        Page page = new Page();
        assertTrue(CameraButton.nothingToLose(page));
        assertFalse(CameraButton.filmed(page));
        page.LLLLII.music = "7";
        assertFalse("a picked sound", CameraButton.nothingToLose(page));
        assertFalse("the button stays with it", CameraButton.filmed(page));
        page.LLLLII.music = null;
        page.LLLLII.cameraComponentModel.isRetakeMode = true;
        assertFalse("a retake", CameraButton.nothingToLose(page));
        assertTrue(CameraButton.filmed(page));
        page.LLLLII.cameraComponentModel.isRetakeMode = false;
        page.LLLLII.cameraComponentModel.mDurings.add(new Object());
        assertFalse("a clip", CameraButton.nothingToLose(page));
        assertTrue("TikTok's menu for the clip opens where the button is", CameraButton.filmed(page));
        assertFalse("a page LuxTik doesn't know", CameraButton.nothingToLose(new Object()));
    }

    /** Named after TikTok's page with nothing but the camera. */
    public static class SAASceneWrapperActivity extends Activity {
    }

    @Test public void theCameraPageIsReplacedByItsOwnCopyAndTheOneOverTheFeedIsLeftFirst() {
        Intent start = new Intent("test").putExtra("sound", "7");
        Activity camera = Robolectric.buildActivity(SAASceneWrapperActivity.class, start).setup().get();
        CameraButton.reopen(camera);
        assertTrue(camera.isFinishing());
        assertEquals("7", Shadows.shadowOf(camera).getNextStartedActivity().getStringExtra("sound"));

        boolean[] left = {false};
        Activity feed = Robolectric.buildActivity(Feed.class).setup().get();
        ((Feed) feed).left = left;
        CameraButton.reopen(feed);
        assertTrue(left[0]);
        assertNull("not before the camera is gone", Shadows.shadowOf(feed).getNextStartedActivity());
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
        Intent link = Shadows.shadowOf(feed).getNextStartedActivity();
        assertEquals(CameraButton.CAMERA_LINK, link.getDataString());
        assertEquals("never another TikTok", feed.getPackageName(), link.getPackage());
    }

    public static class Feed extends Activity {
        boolean[] left;
        @Override public void onBackPressed() { left[0] = true; }
    }

    @Test public void theButtonIsOffUntilAskedFor() {
        assertFalse(CameraButton.on());
        Settings.CAMERA_BUTTON.save(true);
        assertTrue(CameraButton.on());
        SettingsStatus.cameraQualityEnabled = false;
        assertFalse(CameraButton.on());
        CameraButton.recorder(null, null);
    }
}
