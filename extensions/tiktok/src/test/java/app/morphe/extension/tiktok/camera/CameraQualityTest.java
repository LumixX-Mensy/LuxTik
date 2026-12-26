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

import android.content.Intent;
import android.net.Uri;
import android.provider.MediaStore;

import app.morphe.extension.tiktok.SettingsContextRule;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.settings.SettingsStatus;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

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
        CameraQuality.encoderForTests((width, height) -> true);
    }

    @After public void tearDown() {
        SettingsStatus.cameraQualityEnabled = false;
        Settings.CAMERA_QUALITY.save(Settings.CAMERA_QUALITY.defaultValue);
        Settings.CAMERA_BUTTON.save(false);
        Settings.FRONT_CAMERA_ZOOM.save(false);
        CameraQuality.encoderForTests(null);
    }

    @Test public void leftToTikTokNothingChanges() {
        assertEquals(CameraQuality.TIKTOK, Settings.CAMERA_QUALITY.defaultValue);
        assertSame(SERVER, CameraQuality.size(SERVER));
        assertSame(SERVER, CameraQuality.preview(SERVER));
        assertEquals(3.5f, CameraQuality.bitrate(3.5f), 0);
        assertFalse(CameraQuality.hardware(false));
        assertTrue(CameraQuality.hardware(true));
    }

    @Test public void theChoiceSetsTheSizeTheRateAndTheCamerasPicture() {
        Settings.CAMERA_QUALITY.save("1080_high");
        assertArrayEquals(new int[]{1080, 1920}, CameraQuality.size(SERVER));
        assertEquals(24f, CameraQuality.bitrate(3.5f), 0);
        assertArrayEquals(new int[]{1080, 1920}, CameraQuality.preview(SERVER));
        // TikTok's other shapes keep their shape, and an unset size takes the choice's own.
        assertArrayEquals(new int[]{1080, 1440}, CameraQuality.preview(new int[]{720, 960}));
        assertArrayEquals(new int[]{1080, 1080}, CameraQuality.preview(new int[]{720, 720}));
        assertArrayEquals(new int[]{1080, 1920}, CameraQuality.preview(new int[0]));
        assertArrayEquals(new int[]{1080, 1920}, CameraQuality.preview(null));
    }

    @Test public void aPhoneThatCantTakeTheChoiceGetsTheNextOneDown() {
        CameraQuality.encoderForTests((width, height) -> width <= 1080);
        Settings.CAMERA_QUALITY.save("2160");
        assertArrayEquals(new int[]{1080, 1920}, CameraQuality.size(SERVER));
        assertEquals("the best of that size", 24f, CameraQuality.bitrate(1), 0);
        CameraQuality.encoderForTests((width, height) -> false);
        assertSame("nothing fits, so TikTok's own", SERVER, CameraQuality.size(SERVER));
        assertNull(CameraQuality.choose("from a newer version", (width, height) -> true));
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
        for (int i = 1; i < values.length; i++) {
            int size = CameraQuality.CHOICES[i - 1].megabytesPerMinute();
            assertTrue("larger than the one before", size > before);
            assertTrue(labels[i], labels[i].endsWith("\nAbout " + size + " MB a minute"));
            before = size;
        }
        assertEquals("24 of TikTok's megabits and the sound", 190, CameraQuality.CHOICES[2].megabytesPerMinute());
        assertEquals("Quality", CameraQuality.badge(RuntimeEnvironment.getApplication()));
        Settings.CAMERA_QUALITY.save("1080_high");
        assertEquals("1080p · 190 MB/min", CameraQuality.badge(RuntimeEnvironment.getApplication()));
    }

    @Test public void thePhonesCameraWritesTheBestVideoItCanAndTikTokOpensIt() {
        Uri target = Uri.parse("content://media/external/video/media/7");
        Intent film = PhoneCamera.request(target);
        assertEquals(MediaStore.ACTION_VIDEO_CAPTURE, film.getAction());
        assertEquals(1, film.getIntExtra(MediaStore.EXTRA_VIDEO_QUALITY, 0));
        assertEquals(target, film.getParcelableExtra(MediaStore.EXTRA_OUTPUT));
        assertFalse(PhoneCamera.request(null).hasExtra(MediaStore.EXTRA_OUTPUT));

        Intent edit = PhoneCamera.edit(RuntimeEnvironment.getApplication(), target);
        assertEquals(Intent.ACTION_SEND, edit.getAction());
        assertEquals("video/mp4", edit.getType());
        assertEquals(PhoneCamera.EDITOR, edit.getComponent().getClassName());
        assertEquals("never another TikTok", RuntimeEnvironment.getApplication().getPackageName(),
                edit.getComponent().getPackageName());
        assertEquals(target, edit.getParcelableExtra(Intent.EXTRA_STREAM));
        assertTrue((edit.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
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
