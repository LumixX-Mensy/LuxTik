/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.inbox;

import static org.junit.Assert.*;

import com.ss.android.ugc.aweme.feed.model.Aweme;
import com.ss.android.ugc.aweme.feed.model.AwemeRawAd;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import android.database.sqlite.SQLiteDatabase;

import app.morphe.extension.tiktok.SettingsContextRule;
import app.morphe.extension.tiktok.SignedInUser;

/** The pet's tasks: two different videos and ten messages, only to the people picked. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class StreakTasksTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();
    private final List<String> sent = new ArrayList<>();
    private StreakTasks.Share share;
    private StreakTasks.Write write;

    @Before public void setUp() {
        share = StreakTasks.share;
        write = StreakTasks.write;
        StreakTasks.pauseMillis = 0;
        StreakTasks.share = (context, video, uid, name) -> sent.add("video " + video.getAid() + " to " + uid);
        StreakTasks.write = (context, conversation, text) -> {
            assertFalse(text.isEmpty());
            sent.add("message to " + conversation);
        };
        StreakMessenger.readyForTests = true;
        SignedInUser.idForTests = "200";
        StreakTasks.forget();
        StreakFriends.forget();
        long end = System.currentTimeMillis() / 1000 + 90_000;
        File file = RuntimeEnvironment.getApplication().getDatabasePath("db_im_contact-200");
        file.getParentFile().mkdirs();
        try (SQLiteDatabase database = SQLiteDatabase.openOrCreateDatabase(file, null)) {
            database.execSQL("CREATE TABLE IM_USER_BASE_INFO (UID TEXT, NICK_NAME TEXT, UNIQUE_ID TEXT)");
            database.execSQL("CREATE TABLE USER_INTERACTION (ID TEXT, TARGET_TYPE INTEGER, BUSINESS_TYPE INTEGER, DATA TEXT)");
            for (int uid : new int[]{300, 400}) {
                database.execSQL("INSERT INTO USER_INTERACTION VALUES (?, 1, 1, ?)", new Object[]{"0:1:200:" + uid,
                        "{\"active_start\":1,\"active_before\":" + end + ",\"end_at\":" + end + ",\"streak\":" + uid + ",\"users\":[]}"});
            }
        }
    }

    @After public void tearDown() {
        StreakTasks.share = share;
        StreakTasks.write = write;
        StreakTasks.pauseMillis = 1_500L;
        StreakMessenger.readyForTests = null;
        SignedInUser.idForTests = null;
        StreakTasks.forget();
        StreakFriends.forget();
    }

    private static Aweme video(String id) {
        return new Aweme() {
            @Override public String getAid() { return id; }
            @Override public boolean isAd() { return false; }
            @Override public boolean isSoftAd() { return false; }
            @Override public boolean getIsTikTokStory() { return false; }
            @Override public AwemeRawAd getAwemeRawAd() { return null; }
            @Override public boolean isLiveReplay() { return false; }
            @Override public long getLiveId() { return 0; }
            @Override public String getLiveType() { return null; }
            @Override public int getAwemeType() { return 0; }
        };
    }

    @Test public void onePersonGetsTwoVideosAndTenMessagesAndNobodyElseAnything() {
        StreakTasks.seen(List.of(video("1"), video("2"), video("3")));
        List<StreakPeople.Person> people = StreakPeople.load(RuntimeEnvironment.getApplication());
        assertEquals(2, people.size());
        assertEquals(1, StreakTasks.run(RuntimeEnvironment.getApplication(), people.subList(1, 2)));
        assertEquals(12, sent.size());
        assertEquals("the same video twice", 3, new HashSet<>(sent).size());
        for (String each : sent) assertTrue(each, each.endsWith(" to 300") || each.equals("message to 0:1:200:300"));
    }

    @Test public void aRefusedVideoStopsThatChatOnly() {
        StreakTasks.seen(List.of(video("1"), video("2")));
        StreakTasks.share = (context, video, uid, name) -> {
            if (uid.equals("400")) throw new IllegalStateException("refused");
            sent.add("video");
        };
        assertEquals(1, StreakTasks.run(RuntimeEnvironment.getApplication(), StreakPeople.load(RuntimeEnvironment.getApplication())));
        assertEquals(12, sent.size());
    }

    @Test public void aPetsLevelIsTikToksOwnCount() throws Exception {
        assertEquals(3, StreakFriends.petLevel(new JSONObject("{\"experience_points\":60,\"exp_for_level\":[0,20,60,150]}")));
        assertEquals(0, StreakFriends.petLevel(null));
        assertEquals("without a pet the days pick the color", 2, StreakPetView.look(0, 41));
        assertEquals(5, StreakPetView.look(9, 1));
    }
}
