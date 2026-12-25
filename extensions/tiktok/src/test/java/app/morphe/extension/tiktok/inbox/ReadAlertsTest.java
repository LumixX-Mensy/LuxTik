/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.inbox;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.diagnostics.HookStatus;
import app.morphe.extension.tiktok.SettingsContextRule;
import app.morphe.extension.tiktok.SignedInUser;
import app.morphe.extension.tiktok.settings.Settings;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

/** Saying a message was read: only your own last message, in a one to one chat, and once. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ReadAlertsTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private static final long ME = 100;
    private static final long LINA = 200;
    private static final String CHAT = "0:1:100:200";

    public static final class Message {
        final long sender;
        final long index;

        Message(long sender, long index) {
            this.sender = sender;
            this.index = index;
        }

        public long getSender() {
            return sender;
        }

        public long getIndex() {
            return index;
        }
    }

    public static final class Chat {
        final Message last;

        Chat(Message last) {
            this.last = last;
        }

        public Message getLastShowMessage() {
            return last;
        }
    }

    public static final class Body {
        public final Read mark_conversation_read_notify;

        Body(Read read) {
            mark_conversation_read_notify = read;
        }
    }

    public static final class Read {
        public final String conversation_id = CHAT;
        public final Long user_id = LINA;
        public final Long read_index = 7L;
    }

    private Chat chat = new Chat(new Message(ME, 7));

    @Before public void setUp() {
        SignedInUser.idForTests = String.valueOf(ME);
        ReadAlerts.chats = id -> CHAT.equals(id) ? chat : null;
    }

    @After public void tearDown() {
        SignedInUser.idForTests = null;
        ReadAlerts.resetForTests();
        Settings.READ_ALERTS.resetToDefault();
        HookStatus.clear();
    }

    @Test public void theSwitchStartsOff() {
        assertEquals("read_alerts", Settings.READ_ALERTS.key);
        assertEquals(Boolean.FALSE, Settings.READ_ALERTS.defaultValue);
        ReadAlerts.pushed(new Body(new Read()));
        assertTrue("an alert was worked out with the switch off", String.join("", HookStatus.report()).indexOf("read alerts") < 0);
    }

    @Test public void yourLastMessageReadIsNewsOnce() throws Exception {
        assertFalse("read up to the message before", ReadAlerts.isNews(CHAT, LINA, 6));
        assertTrue(ReadAlerts.isNews(CHAT, LINA, 7));
        assertFalse("the same message a second time", ReadAlerts.isNews(CHAT, LINA, 8));
        chat = new Chat(new Message(ME, 9));
        assertTrue("a newer message", ReadAlerts.isNews(CHAT, LINA, 9));
    }

    @Test public void theirMessageYourOwnReadingAndGroupsAreNoNews() throws Exception {
        assertFalse("you on another device", ReadAlerts.isNews(CHAT, ME, 7));
        assertFalse("a group", ReadAlerts.isNews("123456", LINA, 7));
        chat = new Chat(new Message(LINA, 7));
        assertFalse("their own message", ReadAlerts.isNews(CHAT, LINA, 7));
        chat = null;
        assertFalse("a chat TikTok hasn't loaded", ReadAlerts.isNews(CHAT, LINA, 7));
        chat = new Chat(null);
        assertFalse("an empty chat", ReadAlerts.isNews(CHAT, LINA, 7));
    }

    @Test public void somethingElseInThePushIsLeftOut() {
        Settings.READ_ALERTS.save(true);
        ReadAlerts.pushed(null);
        ReadAlerts.pushed(new Body(null));
        ReadAlerts.pushed(new Object());
    }

    @Test public void theNoticeIsQuietAndAChatHasOne() {
        Context context = RuntimeEnvironment.getApplication();
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        ReadAlerts.notify(context, CHAT, "Lina read your message");
        ReadAlerts.notify(context, CHAT, "Lina read your message");
        assertEquals(1, Shadows.shadowOf(manager).size());
        Notification shown = Shadows.shadowOf(manager).getAllNotifications().get(0);
        assertEquals("Lina read your message", shown.extras.getString(Notification.EXTRA_TITLE));
        assertEquals(NotificationManager.IMPORTANCE_LOW, manager.getNotificationChannel(shown.getChannelId()).getImportance());
    }

    @Test public void withoutThePatchThereIsNoChat() {
        assertNull(ReadAlerts.chat(CHAT, null));
        assertNull("no contacts file", ImContacts.nameOf(Utils.getContext(), String.valueOf(ME), String.valueOf(LINA)));
        assertNull("nobody signed in", ImContacts.nameOf(Utils.getContext(), null, String.valueOf(LINA)));
    }
}
