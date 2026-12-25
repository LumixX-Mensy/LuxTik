/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.inbox;

import android.os.SystemClock;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.diagnostics.HookStatus;
import app.morphe.extension.tiktok.settings.L10n;

/**
 * Marks every chat in the Inbox as read in one go, with the batch action TikTok already has and
 * shows only to some accounts. The chats are the ones the Inbox lists, so message requests stay as
 * they are. TikTok clears the counts on the phone and then tells its server, and Hide read receipts
 * still holds that second part back.
 */
@SuppressWarnings("unused")
public final class ReadAllChats {
    private static final String HOOK_FAMILY = "read all chats";
    private static final String DONE_TYPE = "kotlin.jvm.functions.Function0";

    /** What TikTok does for this, so a test can stand in for it. */
    interface TikTok {
        /** The chats the Inbox lists, or null when TikTok's messaging isn't up. */
        List<?> chats() throws Exception;

        void read(List<?> chats, Runnable done) throws Exception;
    }

    private static final TikTok REAL = new TikTok() {
        @Override
        public List<?> chats() {
            return listed(null, null);
        }

        @Override
        public void read(List<?> chats, Runnable done) throws Exception {
            markRead(null, null, chats, null, null, callback(done));
        }
    };

    static volatile TikTok tikTok = REAL;
    /** How long a read may take before another press may start one, should TikTok never call back. */
    static final long LONGEST_READ_MS = 30_000;
    /** When the read that's going on started, or 0. */
    private static final AtomicLong BUSY_SINCE = new AtomicLong();

    private ReadAllChats() {
    }

    static void useRealForTests() {
        tikTok = REAL;
        BUSY_SINCE.set(0);
    }

    /** Reads everything and says how many chats it was. A second press while it works does nothing. */
    public static void run() {
        long now = Math.max(1, SystemClock.elapsedRealtime());
        long since = BUSY_SINCE.get();
        if (since != 0 && now - since < LONGEST_READ_MS || !BUSY_SINCE.compareAndSet(since, now)) return;
        // The list comes out of TikTok's database.
        if (!Utils.runOnBackgroundThread(ReadAllChats::start)) BUSY_SINCE.set(0);
    }

    private static void start() {
        try {
            List<?> chats = tikTok.chats();
            if (chats == null) {
                finish(L10n.t("Couldn't read the chats. Try again."));
                return;
            }
            int unread = unread(chats);
            HookStatus.bound(HOOK_FAMILY, "listed the chats");
            if (unread == 0) {
                finish(L10n.t("You have no unread chats"));
                return;
            }
            Utils.runOnMainThread(() -> {
                try {
                    tikTok.read(chats, () -> Utils.runOnBackgroundThread(() -> check(unread)));
                } catch (Throwable error) {
                    failed(error);
                }
            });
        } catch (Throwable error) {
            failed(error);
        }
    }

    /** TikTok calls back whether it worked or not, so the counts say which it was. */
    private static void check(int before) {
        try {
            List<?> chats = tikTok.chats();
            int left = chats == null ? before : unread(chats);
            if (left >= before) {
                finish(L10n.t("Couldn't read the chats. Try again."));
            } else {
                finish(L10n.f("Chats marked as read: %s", String.valueOf(before - left)));
            }
        } catch (Throwable error) {
            failed(error);
        }
    }

    private static void failed(Throwable error) {
        HookStatus.threw(HOOK_FAMILY, "mark read", error);
        Logger.printInfo(() -> "[ReadAllChats] TikTok's batch read failed: " + error);
        finish(L10n.t("Couldn't read the chats. Try again."));
    }

    private static void finish(String words) {
        BUSY_SINCE.set(0);
        Utils.showToastShort(words);
    }

    static int unread(List<?> chats) throws ReflectiveOperationException {
        int unread = 0;
        for (Object chat : chats) {
            if (chat == null) continue;
            Object count = chat.getClass().getMethod("getUnreadCount").invoke(chat);
            if (count instanceof Number && ((Number) count).longValue() > 0) unread++;
        }
        return unread;
    }

    /** {@code done} as the callback TikTok takes, answered at most once. */
    private static Object callback(Runnable done) throws ClassNotFoundException {
        ClassLoader loader = ReadAllChats.class.getClassLoader();
        AtomicBoolean called = new AtomicBoolean();
        return Proxy.newProxyInstance(loader, new Class<?>[]{Class.forName(DONE_TYPE, false, loader)},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "invoke":
                            if (called.compareAndSet(false, true)) done.run();
                            return null;
                        case "equals":
                            return proxy == args[0];
                        case "hashCode":
                            return System.identityHashCode(proxy);
                        case "toString":
                            return HOOK_FAMILY;
                        default:
                            return null;
                    }
                });
    }

    /**
     * The chats the Inbox lists right now, read from TikTok's database. The patch replaces this body
     * with TikTok's own query; the parameters are there to give that code registers of its own.
     */
    static List<?> listed(Object page, Object spare) {
        return null;
    }

    /**
     * TikTok's batch read. The patch replaces this body: the parameters are laid out the way
     * TikTok's method takes them, so its copy ends in one call over them.
     */
    static void markRead(Object from, Object ids, List<?> chats, Object page, Object kind, Object done) {
    }
}
