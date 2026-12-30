/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.inbox;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.navigation.ProfileTabWatchHistory;
import app.morphe.extension.tiktok.settings.L10n;
import app.morphe.extension.tiktok.settings.Settings;

/**
 * LuxTik: brings a streak that ended back. TikTok gives a few of those a month and takes them only
 * in a window of its own, so this finds the streak by itself, says so, and opens that window. It
 * never spends one: the last tap is the reader's.
 */
public final class StreakRestore {
    static final String CHANNEL = "luxtik_streaks";
    private static final int NOTIFICATION = 0x4C55_5300;
    /** How many are told about at once, and how many are remembered. */
    private static final int AT_ONCE = 3;
    private static final int REMEMBERED = 50;
    /**
     * How long TikTok gets after opening to fetch the streaks. Its record on the phone is as old as
     * the last time it ran, so a streak kept from another phone would read as ended before that.
     * Not final so a test can leave it out.
     */
    static volatile long settleMillis = 45_000L;

    private StreakRestore() {}

    /** Opens the chat on TikTok's own window for bringing its streak back. */
    public static void open(Context context, StreakPeople.Person person) {
        try {
            ProfileTabWatchHistory.openRoute(context, "aweme" + address(person.conversation));
        } catch (ReflectiveOperationException | RuntimeException refused) {
            Logger.printException(() -> "Could not open TikTok's streak window", refused);
            Utils.showToastShort(L10n.t(context, "Couldn't open the chat. Try again."));
        }
    }

    /** The link TikTok's own reminder carries, without the scheme. */
    static String address(String conversation) {
        return "://chat/message?conversation_id=" + Uri.encode(conversation)
                + "&preview=1&open_panel_type=streak_restore&enter_from=inner_push"
                + "&enter_method=inner_streak_restore_reminder";
    }

    /** From the send thread once TikTok is open, which has nothing else to do by then. */
    static void afterOpening(Context context) throws InterruptedException {
        if (!Settings.AUTO_STREAK.get() || !Settings.AUTO_STREAK_RESTORE.get()) return;
        Thread.sleep(settleMillis);
        check(context);
    }

    /** Looks for streaks that ended, once TikTok has had its say about them. */
    static void check(Context context) {
        if (!Settings.AUTO_STREAK.get() || !Settings.AUTO_STREAK_RESTORE.get()) return;
        StreakFriends.forget();
        tell(context, StreakFriends.canComeBack(context, AutoStreak.account(), AutoStreak.now()));
    }

    /** One notification for each streak that ended since the last time, and never two for the same end. */
    static synchronized void tell(Context context, List<StreakFriends.Friend> ended) {
        List<String> told = new ArrayList<>(Arrays.asList(Settings.AUTO_STREAK_RESTORE_TOLD.get().split(",")));
        told.remove("");
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null || (Build.VERSION.SDK_INT >= 24 && !manager.areNotificationsEnabled())) return;
        int count = 0;
        for (StreakFriends.Friend friend : ended) {
            String mark = friend.conversation + "/" + friend.endsAt();
            if (told.contains(mark) || count == AT_ONCE) continue;
            told.add(0, mark);
            manager.notify(NOTIFICATION + count++, notification(context, manager, friend));
        }
        if (count > 0) {
            Settings.AUTO_STREAK_RESTORE_TOLD.save(TextUtils.join(",", told.subList(0, Math.min(told.size(), REMEMBERED))));
        }
    }

    private static Notification notification(Context context, NotificationManager manager, StreakFriends.Friend friend) {
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel(CHANNEL, L10n.t(context, "Streaks"),
                    NotificationManager.IMPORTANCE_DEFAULT));
            builder = new Notification.Builder(context, CHANNEL)
                    .setTimeoutAfter(Math.max(1, friend.backUntil() - AutoStreak.now()));
        } else {
            builder = new Notification.Builder(context);
        }
        Intent open = new Intent(Intent.ACTION_VIEW, Uri.parse("snssdk1233" + address(friend.conversation)))
                .setPackage(context.getPackageName()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        String text = L10n.f(context, "Tap to bring it back. You have until %1$s.",
                AutoStreak.dayAndTime(context, friend.backUntil()));
        // TikTok's own status bar picture, which the icon patch turns into LuxTik's.
        int picture = context.getResources().getIdentifier("status_icon_l", "drawable", context.getPackageName());
        return builder.setSmallIcon(picture != 0 ? picture : context.getApplicationInfo().icon)
                .setContentTitle(L10n.f(context, "Your streak with %1$s ended", friend.name))
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(context, friend.conversation.hashCode(), open,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .build();
    }
}
