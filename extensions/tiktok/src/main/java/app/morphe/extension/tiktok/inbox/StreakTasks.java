/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.inbox;

import android.content.Context;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import com.ss.android.ugc.aweme.feed.model.Aweme;

import android.os.SystemClock;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.SignedInUser;
import app.morphe.extension.tiktok.feedfilter.FeedItemsFilter;
import app.morphe.extension.tiktok.settings.L10n;

/**
 * LuxTik: what a streak pet asks for each day, done with one tap: two videos out of the For You feed
 * and ten messages. Only ever from the button, with the people picked there.
 */
public final class StreakTasks {
    static final int VIDEOS = 2;
    static final int MESSAGES = 10;
    private static final int REMEMBERED = 40;
    private static final long READY_MILLIS = 40_000L;
    private static final String PACKAGE = "com.ss.android.ugc.aweme.share.improve.pkg.AwemeSharePackage";
    private static final String SHARE_PANEL = "com.ss.android.ugc.aweme.im.sharepanel.impl.IMSharePanelImpl";
    private static final String PERSON = "com.ss.android.ugc.aweme.im.contacts.api.model.IMUser";
    /** Between two messages, so they arrive one by one. Not final so a test can leave it out. */
    static volatile long pauseMillis = 1_500L;

    /** Sends one video, so a test can stand in for TikTok. */
    interface Share {
        void send(Context context, Aweme video, String uid, String name) throws Exception;
    }

    interface Write {
        void send(Context context, String conversation, String text) throws Exception;
    }

    static volatile Share share = StreakTasks::share;
    static volatile Write write = StreakMessenger::deliver;
    /** The newest videos of the For You feed, which are all public. */
    private static final Map<String, Aweme> VIDEOS_SEEN = new LinkedHashMap<>();
    private static final AtomicBoolean RUNNING = new AtomicBoolean();

    private StreakTasks() {}

    /** From the feed filter, with each page of the For You feed. Kept in memory only. */
    public static void seen(List<?> page) {
        if (page == null) return;
        try {
            synchronized (VIDEOS_SEEN) {
                for (Object item : page) {
                    if (!(item instanceof Aweme) || !FeedItemsFilter.isPlainVideo((Aweme) item)) continue;
                    String id = ((Aweme) item).getAid();
                    if (id != null && !id.isEmpty()) VIDEOS_SEEN.put(id, (Aweme) item);
                }
                while (VIDEOS_SEEN.size() > REMEMBERED) VIDEOS_SEEN.remove(VIDEOS_SEEN.keySet().iterator().next());
            }
        } catch (RuntimeException | LinkageError unreadable) {
            Logger.printException(() -> "Streak tasks: a feed page is unreadable", unreadable);
        }
    }

    static void forget() {
        synchronized (VIDEOS_SEEN) {
            VIDEOS_SEEN.clear();
        }
    }

    private static List<Aweme> videos() {
        List<Aweme> videos;
        synchronized (VIDEOS_SEEN) {
            videos = new ArrayList<>(VIDEOS_SEEN.values());
        }
        Collections.shuffle(videos);
        return videos;
    }

    /** Does the tasks for {@code people}, off the main thread. {@code done} runs on the main thread. */
    public static void start(Context context, List<StreakPeople.Person> people, Runnable done) {
        Context app = context.getApplicationContext();
        if (videos().size() < VIDEOS) {
            Utils.showToastLong(L10n.t(app, "Scroll the For You feed a little first"));
            return;
        }
        if (!RUNNING.compareAndSet(false, true)) {
            Utils.showToastShort(L10n.t(app, "A message is already on its way"));
            return;
        }
        Utils.showToastShort(L10n.t(app, "Doing the pet's tasks. Keep TikTok open."));
        Thread worker = new Thread(() -> {
            int finished = 0;
            try {
                finished = run(app, people);
            } catch (RuntimeException | LinkageError failure) {
                Logger.printException(() -> "Streak tasks failed", failure);
            } finally {
                RUNNING.set(false);
            }
            boolean all = finished == people.size();
            Utils.showToastLong(L10n.t(app, all ? "The pet's tasks are done on your side" : "Not every task went out. Try again later."));
            Utils.runOnMainThread(done);
        }, "luxtik-streak-tasks");
        worker.setDaemon(true);
        worker.start();
    }

    /** How many of {@code people} got everything. */
    static int run(Context context, List<StreakPeople.Person> people) {
        String self = SignedInUser.id();
        if (self == null || !StreakMessenger.awaitReady(context, SystemClock.elapsedRealtime() + READY_MILLIS)) return 0;
        List<String> emojis = AutoStreak.emojis();
        List<Aweme> videos = videos();
        int finished = 0;
        int next = 0;
        for (StreakPeople.Person person : people) {
            String peer = StreakMessenger.peerOf(self, person.conversation);
            // Another account signed in on the way: the chats aren't its own.
            if (peer.isEmpty() || !self.equals(SignedInUser.id())) continue;
            try {
                for (int count = 0; count < VIDEOS; count++) {
                    share.send(context, videos.get(next++ % videos.size()), peer, person.name);
                    SystemClock.sleep(pauseMillis);
                }
                for (int count = 0; count < MESSAGES; count++) {
                    write.send(context, person.conversation, emojis.get((int) (Math.random() * emojis.size())));
                    SystemClock.sleep(pauseMillis);
                }
                finished++;
            } catch (Exception | LinkageError failure) {
                Logger.printException(() -> "Streak tasks: one chat didn't get everything", failure);
            }
        }
        return finished;
    }

    /**
     * Sends a video the way a tap on a friend in TikTok's own share sheet does: the same package of
     * the video, handed to the same share service. Their classes keep their names; the methods are
     * found by what they take, since TikTok renames those.
     */
    private static void share(Context context, Aweme video, String uid, String name) throws Exception {
        Class<?> packageType = Class.forName(PACKAGE);
        Object maker = packageType.getField("Companion").get(null);
        Method make = null;
        for (Method method : maker.getClass().getDeclaredMethods()) {
            Class<?>[] takes = method.getParameterTypes();
            if (method.getReturnType() == packageType && takes.length == 7 && takes[0].isAssignableFrom(video.getClass())
                    && takes[1] == Context.class && takes[2] == int.class && takes[6] == boolean.class) make = method;
        }
        Object service = Class.forName(SHARE_PANEL).getMethod("getShareService")
                .invoke(Class.forName(SHARE_PANEL).getDeclaredConstructor().newInstance());
        Method send = null;
        for (Method method : service.getClass().getDeclaredMethods()) {
            Class<?>[] takes = method.getParameterTypes();
            if (method.getReturnType() == void.class && takes.length == 6 && takes[0].isAssignableFrom(packageType)
                    && takes[1] == String.class && takes[2] == List.class && takes[3] == Map.class
                    && takes[4] == boolean.class) send = method;
        }
        if (make == null || send == null) throw new NoSuchMethodException("TikTok's video share changed");
        make.setAccessible(true);
        send.setAccessible(true);
        Object person = Class.forName(PERSON).getDeclaredConstructor().newInstance();
        person.getClass().getMethod("setUid", String.class).invoke(person, uid);
        person.getClass().getMethod("setNickName", String.class).invoke(person, name);
        Method maker7 = make;
        Method send6 = send;
        java.util.concurrent.FutureTask<Void> task = new java.util.concurrent.FutureTask<>(() -> {
            Object packed = maker7.invoke(maker, video, context, 0, "homepage_hot", "share_panel", "share_panel", true);
            send6.invoke(service, packed, "", new ArrayList<>(Collections.singletonList(person)),
                    new LinkedHashMap<String, String>(), true, null);
            return null;
        });
        Utils.runOnMainThread(task);
        task.get(20, java.util.concurrent.TimeUnit.SECONDS);
    }
}
