/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.inbox;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.os.SystemClock;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.diagnostics.HookStatus;
import app.morphe.extension.tiktok.SettingsContextRule;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Marking every chat as read in one go: what's asked of TikTok, and that it says what came of it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ReadAllChatsTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    /** TikTok's chat, by the name it keeps. */
    public static final class Chat {
        volatile long unread;

        Chat(long unread) {
            this.unread = unread;
        }

        public long getUnreadCount() {
            return unread;
        }
    }

    private static final class Fake implements ReadAllChats.TikTok {
        List<Chat> chats = new ArrayList<>();
        boolean works = true;
        boolean answers = true;
        volatile int reads;

        @Override public List<?> chats() {
            return chats;
        }

        @Override public void read(List<?> read, Runnable done) {
            reads++;
            assertEquals(chats, read);
            if (works) for (Chat chat : chats) chat.unread = 0;
            if (answers) done.run();
        }
    }

    private final Fake tikTok = new Fake();
    private final List<String> toasts = Collections.synchronizedList(new ArrayList<>());

    @Before public void setUp() {
        ReadAllChats.tikTok = tikTok;
        Utils.setToastObserver(toasts::add);
    }

    @After public void tearDown() {
        ReadAllChats.useRealForTests();
        Utils.setToastObserver(null);
        HookStatus.clear();
    }

    private void press() throws Exception {
        press(1);
    }

    private void press(int saying) throws Exception {
        ReadAllChats.run();
        for (int wait = 0; wait < 400 && toasts.size() < saying; wait++) {
            Thread.sleep(5);
            ShadowLooper.idleMainLooper();
        }
    }

    @Test public void everyUnreadChatIsReadAndCounted() throws Exception {
        tikTok.chats = Arrays.asList(new Chat(3), new Chat(0), new Chat(1));
        press();
        assertEquals(1, tikTok.reads);
        assertEquals(Collections.singletonList("Chats marked as read: 2"), toasts);
    }

    @Test public void withNothingUnreadTikTokIsLeftAlone() throws Exception {
        tikTok.chats = Collections.singletonList(new Chat(0));
        press();
        assertEquals(0, tikTok.reads);
        assertEquals(Collections.singletonList("You have no unread chats"), toasts);
    }

    @Test public void aReadThatChangedNothingIsNotCalledDone() throws Exception {
        tikTok.chats = Collections.singletonList(new Chat(5));
        tikTok.works = false;
        press();
        assertEquals(Collections.singletonList("Couldn't read the chats. Try again."), toasts);
    }

    @Test public void withoutTikToksMessagingItSaysSoAndCanBePressedAgain() throws Exception {
        tikTok.chats = null;
        press();
        tikTok.chats = Collections.singletonList(new Chat(1));
        press(2);
        assertEquals(Arrays.asList("Couldn't read the chats. Try again.", "Chats marked as read: 1"), toasts);
    }

    @Test public void aSecondPressWhileItWorksDoesNothing() throws Exception {
        tikTok.chats = Collections.singletonList(new Chat(1));
        tikTok.answers = false;
        ReadAllChats.run();
        for (int wait = 0; wait < 400 && tikTok.reads == 0; wait++) {
            Thread.sleep(5);
            ShadowLooper.idleMainLooper();
        }
        ReadAllChats.run();
        Thread.sleep(50);
        ShadowLooper.idleMainLooper();
        assertEquals(1, tikTok.reads);

        // TikTok never answered, so after a while a press counts again.
        SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + ReadAllChats.LONGEST_READ_MS + 1);
        tikTok.answers = true;
        tikTok.chats = Collections.singletonList(new Chat(1));
        press();
        assertEquals(2, tikTok.reads);
        assertEquals(Collections.singletonList("Chats marked as read: 1"), toasts);
    }

    @Test public void theBodiesThePatchFillsInDoNothingOnTheirOwn() {
        assertNull(ReadAllChats.listed(null, null));
        ReadAllChats.markRead(null, null, Collections.emptyList(), null, null, null);
    }
}
