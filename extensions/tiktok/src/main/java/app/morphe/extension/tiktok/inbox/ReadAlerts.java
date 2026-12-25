/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.inbox;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.util.LinkedHashMap;
import java.util.Map;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.diagnostics.HookStatus;
import app.morphe.extension.tiktok.SignedInUser;
import app.morphe.extension.tiktok.settings.L10n;
import app.morphe.extension.tiktok.settings.Settings;

/**
 * Says when somebody read the last message you sent them. TikTok's server already tells the app the
 * moment a chat is read, so this only listens: it asks the server nothing, keeps nothing awake and
 * hears nothing while TikTok isn't running. One to one chats only.
 */
@SuppressWarnings("unused")
public final class ReadAlerts {
    private static final String HOOK_FAMILY = "read alerts";
    private static final String CHANNEL = "luxtik_read_alerts";
    private static final int NOTIFICATION_ID = 0x4c585241;
    private static final String ONE_TO_ONE = "0:1:";
    private static final int CHATS_REMEMBERED = 200;

    /** Finds a chat TikTok has loaded, so a test can stand in for it. */
    interface Chats {
        Object find(String conversation);
    }

    private static final Chats REAL = conversation -> chat(conversation, null);
    static volatile Chats chats = REAL;

    /** The last message of each chat an alert went out for: reading it a second time is no news. */
    private static final Map<String, Long> TOLD = new LinkedHashMap<String, Long>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > CHATS_REMEMBERED;
        }
    };

    private ReadAlerts() {
    }

    static void resetForTests() {
        chats = REAL;
        synchronized (TOLD) {
            TOLD.clear();
        }
    }

    /** TikTok's handler for "somebody read this chat", with the response body it was handed. */
    public static void pushed(Object body) {
        try {
            if (body == null || Utils.getContext() == null || !Settings.READ_ALERTS.get()) return;
            Object read = field(body, "mark_conversation_read_notify");
            if (read == null) return;
            Object uid = field(read, "user_id");
            Object index = field(read, "read_index");
            Object conversation = field(read, "conversation_id");
            if (!(uid instanceof Long) || !(index instanceof Long) || !(conversation instanceof String)) return;
            HookStatus.bound(HOOK_FAMILY, "read push");
            if (!isNews((String) conversation, (Long) uid, (Long) index)) return;
            Utils.runOnBackgroundThread(() -> tell((String) conversation, (Long) uid));
        } catch (Throwable error) {
            HookStatus.threw(HOOK_FAMILY, "read push", error);
            Logger.printDebug(() -> "[ReadAlerts] a read push was left out: " + error);
        }
    }

    /** Whether {@code uid} just read the last message of the chat, and that message is yours. */
    static boolean isNews(String conversation, long uid, long index) throws ReflectiveOperationException {
        String self = SignedInUser.id();
        if (self == null || !conversation.startsWith(ONE_TO_ONE) || self.equals(String.valueOf(uid))) return false;
        Object chat = chats.find(conversation);
        Object message = chat == null ? null : call(chat, "getLastShowMessage");
        if (message == null || !self.equals(String.valueOf(call(message, "getSender")))) return false;
        long place = ((Number) call(message, "getIndex")).longValue();
        if (place <= 0 || place > index) return false;
        synchronized (TOLD) {
            Long told = TOLD.get(conversation);
            if (told != null && told >= place) return false;
            TOLD.put(conversation, place);
        }
        return true;
    }

    private static void tell(String conversation, long uid) {
        try {
            Context context = Utils.getContext();
            if (context == null) return;
            String name = ImContacts.nameOf(context, SignedInUser.id(), String.valueOf(uid));
            String words = name == null ? L10n.t(context, "Your message was read")
                    : L10n.f(context, "%s read your message", name);
            if (inForeground()) Utils.showToastShort(words);
            else notify(context, conversation, words);
        } catch (Throwable error) {
            HookStatus.threw(HOOK_FAMILY, "alert", error);
            Logger.printInfo(() -> "[ReadAlerts] could not say a message was read: " + error);
        }
    }

    /** Android hides a toast from an app in the background, so that needs to be known for sure. */
    private static boolean inForeground() {
        ActivityManager.RunningAppProcessInfo state = new ActivityManager.RunningAppProcessInfo();
        ActivityManager.getMyMemoryState(state);
        return state.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
    }

    /** Quiet: it shows in the shade without a sound. A chat's newer alert takes its older one's place. */
    static void notify(Context context, String conversation, String words) {
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                    L10n.t(context, "Read messages"), NotificationManager.IMPORTANCE_LOW));
            builder = new Notification.Builder(context, CHANNEL);
        } else {
            builder = new Notification.Builder(context).setPriority(Notification.PRIORITY_LOW);
        }
        // TikTok's own status bar picture, which the icon patch turns into LuxTik's.
        int picture = ResourceUtils.getDrawableIdentifier("status_icon_l");
        builder.setSmallIcon(picture != 0 ? picture : context.getApplicationInfo().icon)
                .setContentTitle(words)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setAutoCancel(true);
        Intent open = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (open != null) {
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            builder.setContentIntent(PendingIntent.getActivity(context, NOTIFICATION_ID, open,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        }
        try {
            manager.notify(conversation, NOTIFICATION_ID, builder.build());
        } catch (SecurityException refused) {
            Logger.printInfo(() -> "[ReadAlerts] notifications are off");
        }
    }

    private static Object call(Object target, String name) throws ReflectiveOperationException {
        return target.getClass().getMethod(name).invoke(target);
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        return owner.getClass().getField(name).get(owner);
    }

    /**
     * The chat with this id if TikTok has it loaded. The patch replaces this body with TikTok's own
     * lookup; the second parameter gives that code a register of its own.
     */
    static Object chat(String conversation, Object spare) {
        return null;
    }
}
