/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.io.File;

import app.morphe.extension.shared.Logger;

/**
 * Says the new LuxTik is in. Android closes the app to put it in and opens nothing afterwards, so
 * the notification is the way back. The manifest has this switched off, and only
 * {@link UpdateInstaller} switches it on, right before an update.
 */
public final class UpdateReceiver extends BroadcastReceiver {
    static final String CHANNEL = "luxtik_updates";
    static final int NOTIFICATION = 0x4C55_5455;
    private static final long GONE_AFTER_MS = 30 * 60 * 1000L;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) return;
        try {
            new File(context.getCacheDir(), UpdateInstaller.CACHED).delete();
            tell(context);
        } catch (RuntimeException failure) {
            Logger.printInfo(() -> "Could not say the update is in: " + failure);
        } finally {
            UpdateInstaller.announceAfterwards(context, false);
        }
    }

    private static void tell(Context context) {
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        Intent open = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (manager == null || open == null) return;
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                    L10n.t(context, "LuxTik updates"), NotificationManager.IMPORTANCE_DEFAULT));
            builder = new Notification.Builder(context, CHANNEL).setTimeoutAfter(GONE_AFTER_MS);
        } else {
            builder = new Notification.Builder(context);
        }
        // TikTok's own status bar picture, which the icon patch turns into LuxTik's.
        int picture = context.getResources().getIdentifier("status_icon_l", "drawable", context.getPackageName());
        builder.setSmallIcon(picture != 0 ? picture : context.getApplicationInfo().icon)
                .setContentTitle(L10n.t(context, "LuxTik is updated"))
                .setContentText(L10n.t(context, "Tap to open it"))
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(context, NOTIFICATION,
                        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        manager.notify(NOTIFICATION, builder.build());
    }
}
