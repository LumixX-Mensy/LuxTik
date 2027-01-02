package app.morphe.extension.tiktok.upload;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import android.content.Context;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.Setting;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.settings.SettingsStatus;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/**
 * Always upload in HD hands TikTok's three readers of its stored HD choice a 1, the value its own
 * switch stores when turned on, and otherwise passes the stored value through: 0 (never touched),
 * 1 (turned on) and 2 (turned off) all reach TikTok as they were.
 */
@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public class HdUploadTest {
    private static final int NEVER_SET = 0;
    private static final int TURNED_ON = 1;
    private static final int TURNED_OFF = 2;

    private Context context;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        Utils.setContext(context);
        SettingsStatus.hdUploadEnabled = true;
    }

    @After public void tearDown() {
        Utils.setContext(context);
        setPaused(false);
        SettingsStatus.hdUploadEnabled = false;
        Settings.ALWAYS_UPLOAD_HD.save(Settings.ALWAYS_UPLOAD_HD.defaultValue);
        Settings.PRESERVE_UPLOAD_FPS.save(Settings.PRESERVE_UPLOAD_FPS.defaultValue);
    }

    @Test public void offByDefaultTikToksChoiceGoesThrough() {
        assertFalse(Settings.ALWAYS_UPLOAD_HD.defaultValue);
        assertEquals(NEVER_SET, HdUpload.userChoice(NEVER_SET));
        assertEquals(TURNED_ON, HdUpload.userChoice(TURNED_ON));
        assertEquals(TURNED_OFF, HdUpload.userChoice(TURNED_OFF));
    }

    @Test public void onEveryStoredChoiceReadsAsTurnedOn() {
        Settings.ALWAYS_UPLOAD_HD.save(true);
        assertEquals(TURNED_ON, HdUpload.userChoice(NEVER_SET));
        assertEquals(TURNED_ON, HdUpload.userChoice(TURNED_ON));
        assertEquals(TURNED_ON, HdUpload.userChoice(TURNED_OFF));
        assertEquals(TURNED_ON, HdUpload.USER_CHOSE_HD);
    }

    @Test public void pausedTikToksChoiceGoesThrough() {
        Settings.ALWAYS_UPLOAD_HD.save(true);
        setPaused(true);
        assertEquals(NEVER_SET, HdUpload.userChoice(NEVER_SET));
        assertEquals(TURNED_OFF, HdUpload.userChoice(TURNED_OFF));
    }

    /** A read before the extension has a context leaves Settings unloaded and TikTok's value alone. */
    @Test public void withoutAContextTikToksChoiceGoesThrough() {
        Settings.ALWAYS_UPLOAD_HD.save(true);
        Utils.setContext(null);
        try {
            assertEquals(NEVER_SET, HdUpload.userChoice(NEVER_SET));
            assertEquals(TURNED_OFF, HdUpload.userChoice(TURNED_OFF));
        } finally {
            Utils.setContext(context);
        }
    }

    /** A switch saved on by an earlier build does nothing after a repatch without the patch. */
    @Test public void aSavedSwitchDoesNothingWithoutItsPatch() {
        Settings.ALWAYS_UPLOAD_HD.save(true);
        SettingsStatus.hdUploadEnabled = false;
        assertEquals(TURNED_OFF, HdUpload.userChoice(TURNED_OFF));
    }

    public static final class Segment {
        public boolean isDeleted;
        public boolean isImageType;
        public int fps;
        public float speed = 1f;

        Segment(int fps) {
            this.fps = fps;
        }
    }

    public static final class Cut {
        public final java.util.List<Segment> segments;

        Cut(Segment... clips) {
            segments = java.util.Arrays.asList(clips);
        }
    }

    public static final class Post {
        private final float fps;
        boolean upload = true;
        boolean photos;

        public boolean isUploadVideo() { return upload; }
        public boolean isPhotoMvMode() { return photos; }
        public boolean isMvThemeVideoType() { return false; }
        public int videoWidth() { return 1080; }
        public int videoHeight() { return 1920; }

        Post(float fps) {
            this.fps = fps;
        }

        public float videoFpsFloat(boolean cachedOnly) {
            return fps;
        }

        public int maxFps4Videos() {
            return (int) fps;
        }
    }

    public static final class Output {
        public int width = 1080;
        public int height = 1920;
        public boolean useHWEncoder = true;
        int standard;
        int fps = 30;
        int publishFps = -1;
        float speed = 1f;

        public int getFps() { return fps; }
        public int getPublishFps() { return publishFps; }
        public float getSpeed() { return speed; }
        public int getEncodeStandard() { return standard; }
        public Output getVideoRes() { return this; }
        public Output getVideoCompileEncodeSetting() { return this; }
        public boolean isSupportHwEnc() { return true; }
        public void setVideoRes(int w, int h) {
            width = w;
            height = h;
        }
        public void setFps(int value) {
            fps = value;
            publishFps = -1;
        }
    }

    private static final HdUpload.Encoder AVC_60 = (mime, w, h, fps) ->
            mime.equals("video/avc") && w == 1080 && h == 1920 && fps <= 60;

    @Test public void importKeepsTheFastestActiveClipInsteadOfDividingItsRate() {
        Settings.PRESERVE_UPLOAD_FPS.save(true);
        Segment deleted = new Segment(120);
        deleted.isDeleted = true;
        Output out = new Output();
        Cut cut = new Cut(new Segment(30), new Segment(60), deleted);
        HdUpload.preserveFrameRate(cut, out, true, (mime, w, h, fps) -> true);
        assertEquals(60, out.fps);
        assertEquals(1f, out.speed, 0);
        assertEquals(NEVER_SET, HdUpload.userChoice(NEVER_SET));
    }

    @Test public void theLowerPublishCapWinsEvenWithAHigherEncoderSetting() {
        Settings.PRESERVE_UPLOAD_FPS.save(true);
        for (int source : new int[]{60, 120}) {
            Output out = new Output();
            out.fps = 120;
            out.publishFps = 30;
            HdUpload.preserveFrameRate(new Post(source), out, false, AVC_60);
            assertEquals(60, out.fps);
            assertEquals(-1, out.publishFps);
        }
    }

    @Test public void postingRemovesASeparateLowerCapEvenWhenTheEncoderAlreadyRunsAt60() {
        Settings.PRESERVE_UPLOAD_FPS.save(true);
        Output out = new Output();
        out.fps = 60;
        out.publishFps = 30;
        HdUpload.preserveFrameRate(new Post(59.94f), out, false, AVC_60);
        assertEquals(60, out.fps);
        assertEquals(-1, out.publishFps);
    }

    @Test public void a120SourceUses120WhenSupportedAnd60WhenTheEncoderTopsOutThere() {
        Settings.PRESERVE_UPLOAD_FPS.save(true);
        Output out = new Output();
        out.standard = 1;
        out.fps = 40;
        HdUpload.preserveFrameRate(new Cut(new Segment(120)), out, true,
                (mime, w, h, fps) -> mime.equals("video/hevc") && fps == 120);
        assertEquals(120, out.fps);
        out.standard = 0;
        out.fps = 40;
        HdUpload.preserveFrameRate(new Post(119.88f), out, false, AVC_60);
        assertEquals(60, out.fps);
    }

    @Test public void anImportJustBelow120CanStillKeep60Frames() {
        Settings.PRESERVE_UPLOAD_FPS.save(true);
        for (int rate : new int[]{90, 100, 119}) {
            Output out = new Output();
            HdUpload.preserveFrameRate(new Cut(new Segment(rate)), out, true, AVC_60);
            assertEquals(60, out.fps);
        }
        Output limited = new Output();
        HdUpload.preserveFrameRate(new Post(120), limited, false, (mime, w, h, rate) -> rate <= 50);
        assertEquals(40, limited.fps);
    }

    @Test public void noExtraFramesForSlowClipsSpeedEditsOrUnsupportedEncodes() {
        Settings.PRESERVE_UPLOAD_FPS.save(true);
        Output out = new Output();
        for (float rate : new float[] {-1, 0, Float.NaN, 24, 30, 240}) {
            HdUpload.preserveFrameRate(new Post(rate), out, false, AVC_60);
            assertEquals(30, out.fps);
        }
        Segment edited = new Segment(60);
        edited.speed = 0.5f;
        HdUpload.preserveFrameRate(new Cut(edited), out, true, AVC_60);
        assertEquals(30, out.fps);
        Post post = new Post(60);
        out.width = 3840;
        HdUpload.preserveFrameRate(post, out, false, AVC_60);
        assertEquals(30, out.fps);
        out.width = 1080;
        post.upload = false;
        post.photos = true;
        HdUpload.preserveFrameRate(post, out, false, AVC_60);
        assertEquals("photos have no rate to keep", 30, out.fps);
        post.photos = false;
        post.upload = true;
        out.useHWEncoder = false;
        HdUpload.preserveFrameRate(post, out, false, AVC_60);
        assertEquals(30, out.fps);
        out.useHWEncoder = true;
        out.speed = 0.5f;
        HdUpload.preserveFrameRate(post, out, false, AVC_60);
        assertEquals(30, out.fps);
        assertEquals(0.5f, out.speed, 0);
    }

    @Test public void theFrameRateSwitchIsIndependentOfHdAndHonorsPauseAndPatchStatus() {
        assertFalse(Settings.PRESERVE_UPLOAD_FPS.defaultValue);
        Settings.ALWAYS_UPLOAD_HD.save(true);
        Output out = new Output();
        Post post = new Post(60);
        HdUpload.preserveFrameRate(post, out, false, AVC_60);
        assertEquals(30, out.fps);
        Settings.PRESERVE_UPLOAD_FPS.save(true);
        setPaused(true);
        HdUpload.preserveFrameRate(post, out, false, AVC_60);
        assertEquals(30, out.fps);
        setPaused(false);
        SettingsStatus.hdUploadEnabled = false;
        HdUpload.preserveFrameRate(post, out, false, AVC_60);
        assertEquals(30, out.fps);
    }

    @Test public void aVideoFilmedHereKeepsItsRateToo() {
        Settings.PRESERVE_UPLOAD_FPS.save(true);
        for (float filmed : new float[] {57.3f, 59.94f, 60}) {
            Post post = new Post(filmed);
            post.upload = false;
            Output out = new Output();
            HdUpload.preserveFrameRate(post, out, false, AVC_60);
            assertEquals("a few missed pictures don't make another rate", 60, out.fps);
        }
        Post picked = new Post(57);
        Output out = new Output();
        HdUpload.preserveFrameRate(picked, out, false, AVC_60);
        assertEquals("a picked video is what it says", 57, out.fps);
    }

    /** What TikTok hands the page after filming, by the names it keeps them under. */
    public static final class Preview {
        public int mFps = 30;
        public int mPreviewMaxFPS = -1;
        public int mPreviewWidth;
        public int mPreviewHeight;
    }

    private static Preview shown(Post post, int width, int height) {
        Preview preview = new Preview();
        preview.mPreviewWidth = width;
        preview.mPreviewHeight = height;
        HdUpload.previewAsPosted(post, preview);
        return preview;
    }

    @Test public void thePageAfterFilmingPlaysAtTheRateThatIsPosted() {
        Post post = new Post(60);
        post.upload = false;
        assertEquals("off, TikTok's 30 stays", 30, shown(post, 0, 0).mFps);
        Settings.PRESERVE_UPLOAD_FPS.save(true);
        assertEquals(60, shown(post, 0, 0).mFps);
        assertEquals("no limit stays no limit", -1, shown(post, 0, 0).mPreviewMaxFPS);
        Preview limited = new Preview();
        limited.mPreviewMaxFPS = 30;
        HdUpload.previewAsPosted(post, limited);
        assertEquals(60, limited.mPreviewMaxFPS);
        assertEquals("nothing is made up for a slower video", 30, shown(new Post(24), 0, 0).mFps);
        setPaused(true);
        assertEquals(30, shown(post, 0, 0).mFps);
        setPaused(false);
        SettingsStatus.hdUploadEnabled = false;
        assertEquals(30, shown(post, 0, 0).mFps);
    }

    @Test public void aVideoWithTextIsNotMadeSmallerThanItWasFilmed() {
        Post post = new Post(60);
        Output out = new Output();
        out.setVideoRes(576, 1024);
        HdUpload.keepSize(post, out, (mime, w, h, fps) -> false);
        assertEquals("the chip can't, so TikTok's size stays", 576, out.width);
        HdUpload.keepSize(post, out, AVC_60);
        assertEquals(1080, out.width);
        assertEquals(1920, out.height);
        out.setVideoRes(1440, 2560);
        HdUpload.keepSize(post, out, AVC_60);
        assertEquals("a larger one stays", 1440, out.width);
        out.setVideoRes(576, 1024);
        post.photos = true;
        HdUpload.keepSize(post, out, AVC_60);
        assertEquals("photos are sized by TikTok", 576, out.width);
    }

    @Test public void thePageAfterFilmingIsAsSharpAsTheVideo() {
        Post post = new Post(30);
        Settings.UPLOAD_FULL_QUALITY.save(false);
        assertEquals(720, shown(post, 720, 1280).mPreviewWidth);
        Settings.UPLOAD_FULL_QUALITY.save(true);
        try {
            Preview small = shown(post, 720, 1280);
            assertEquals(1080, small.mPreviewWidth);
            assertEquals(1920, small.mPreviewHeight);
            assertEquals("a larger limit stays", 1440, shown(post, 1440, 2560).mPreviewWidth);
            assertEquals("no limit stays no limit", 0, shown(post, 0, 0).mPreviewWidth);
        } finally {
            Settings.UPLOAD_FULL_QUALITY.resetToDefault();
        }
    }

    private static void setPaused(boolean value) {
        ReflectionHelpers.callStaticMethod(Setting.class, "setPausedForProcess",
                ClassParameter.from(boolean.class, value));
    }
}
