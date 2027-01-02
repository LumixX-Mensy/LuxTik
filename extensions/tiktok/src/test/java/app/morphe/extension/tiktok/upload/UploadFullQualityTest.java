/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.upload;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import app.morphe.extension.tiktok.SettingsContextRule;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.settings.SettingsStatus;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class UploadFullQualityTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    public static final class Post {
        public String videoPath() { return "/video.mp4"; }
    }

    public static final class Chip {
        public long mBitrate = 5_000_000;
    }

    public static final class Processor {
        public int mCrf = 23;
        public long mMaxRate = 8_000_000;
    }

    public static final class Encoding {
        public Chip mHWEncodeSetting = new Chip();
        public Processor mSWEncodeSetting = new Processor();
    }

    public static final class Output {
        int size = -1;
        int rate = 3_000_000;
        int fps = 30;
        int story = -1;
        public int bps = 3_200_000;
        Encoding encoding = new Encoding();
        Encoding marked = new Encoding();
        public void setEnableRemuxVideoRes(int value) { size = value; }
        public void setEnableRemuxVideoBitrate(int value) { rate = value; }
        public void setEnableRemuxVideoFPS(int value) { fps = value; }
        public int getHwBps() { return story; }
        public void setHwBps(int value) { story = value; }
        public Encoding getWatermarkCompileEncodeSetting() { return marked; }
        public Encoding getVideoCompileEncodeSetting() { return encoding; }
    }

    @Before public void setUp() {
        SettingsStatus.hdUploadEnabled = true;
    }

    @After public void tearDown() {
        SettingsStatus.hdUploadEnabled = false;
        Settings.UPLOAD_FULL_QUALITY.save(false);
    }

    @Test public void offTikTokMeasuresAndEncodesAsBefore() {
        assertFalse(Settings.UPLOAD_FULL_QUALITY.defaultValue);
        assertEquals(24_000, HdUpload.measuredRate(24_000));
        Output out = new Output();
        HdUpload.preservePublishRate(new Post(), out);
        assertEquals(3_000_000, out.rate);
        assertEquals(5_000_000, out.encoding.mHWEncodeSetting.mBitrate);
    }

    @Test public void onTheSizeOfAFileIsNoReasonToEncodeItAgain() {
        Settings.UPLOAD_FULL_QUALITY.save(true);
        assertEquals(0, HdUpload.measuredRate(24_000));
        SettingsStatus.hdUploadEnabled = false;
        assertEquals(24_000, HdUpload.measuredRate(24_000));
    }

    @Test public void theEnginesCopyLimitsLetAnyVideoThrough() {
        Output out = new Output();
        HdUpload.keepQuality(new Post(), out, path -> 24_000_000);
        assertTrue(out.size >= 3840 * 2160);
        assertTrue(out.rate > 100_000_000);
        assertEquals("no limit", -1, out.fps);
    }

    /** The engine took 3.2 million from the first of these while the chip's own said 12. */
    @Test public void everyPlaceTheEngineReadsTheRateFromIsRaised() {
        Output out = new Output();
        HdUpload.keepQuality(new Post(), out, path -> 24_000_000);
        assertEquals(32_000_000, out.bps);
        assertEquals("not a story on a slow connection", -1, out.story);
        assertEquals("the copy saved to the phone", 32_000_000, out.marked.mHWEncodeSetting.mBitrate);
        out = new Output();
        out.story = 1_500_000;
        out.bps = 60_000_000;
        HdUpload.keepQuality(new Post(), out, path -> 24_000_000);
        assertEquals(32_000_000, out.story);
        assertEquals("a better one stays", 60_000_000, out.bps);
    }

    @Test public void aStoryIsNotMadeWorseForASlowConnection() {
        assertFalse(HdUpload.keepStory());
        Settings.UPLOAD_FULL_QUALITY.save(true);
        assertTrue(HdUpload.keepStory());
        SettingsStatus.hdUploadEnabled = false;
        assertFalse(HdUpload.keepStory());
    }

    @Test public void anEditedVideoIsEncodedALittleAboveItsOwnRate() {
        Output out = new Output();
        HdUpload.keepQuality(new Post(), out, path -> 24_000_000);
        assertEquals(32_000_000, out.encoding.mHWEncodeSetting.mBitrate);
        assertEquals(HdUpload.FINE, out.encoding.mSWEncodeSetting.mCrf);
        assertEquals(32_000_000, out.encoding.mSWEncodeSetting.mMaxRate);

        out = new Output();
        HdUpload.keepQuality(new Post(), out, path -> 90_000_000);
        assertEquals(HdUpload.MOST, out.encoding.mHWEncodeSetting.mBitrate);
        out = new Output();
        HdUpload.keepQuality(new Post(), out, path -> 0);
        assertEquals("unreadable", HdUpload.LEAST, out.encoding.mHWEncodeSetting.mBitrate);
    }

    @Test public void aBetterChoiceOfTikToksStays() {
        Output out = new Output();
        out.encoding.mHWEncodeSetting.mBitrate = 60_000_000;
        out.encoding.mSWEncodeSetting.mCrf = 12;
        out.encoding.mSWEncodeSetting.mMaxRate = 0;
        HdUpload.keepQuality(new Post(), out, path -> 24_000_000);
        assertEquals(60_000_000, out.encoding.mHWEncodeSetting.mBitrate);
        assertEquals(12, out.encoding.mSWEncodeSetting.mCrf);
        assertEquals("no ceiling", 0, out.encoding.mSWEncodeSetting.mMaxRate);
        out.encoding.mHWEncodeSetting = null;
        out.encoding.mSWEncodeSetting = null;
        HdUpload.keepQuality(new Post(), out, path -> 24_000_000);
        out.encoding = null;
        HdUpload.keepQuality(new Post(), out, path -> 24_000_000);
    }
}
