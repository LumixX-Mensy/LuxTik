/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.Nullable;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Locale;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

/**
 * Downloads a small update and gives Android the new LuxTik.
 *
 * <p>The new APK is never a file of its own here: {@link UpdatePack} writes it straight into
 * Android's installer from the installed APK and the few megabytes that were downloaded. Android
 * then checks that it's signed with the key of the installed one. It asks before the first update.
 * From Android 12 on the later ones go in without a question.
 *
 * <p>The download stays in the cache until the update is in, so saying no and tapping Update again
 * downloads nothing twice.
 */
final class UpdateInstaller {
    enum Stage { READY, DOWNLOADING, INSTALLING }

    /** Where bytes come from. Tests put a fake in. */
    interface Source {
        InputStream open(String address) throws IOException;
    }

    private static final String ACTION = "app.morphe.extension.tiktok.settings.UPDATE_ANSWER";
    static final String CACHED = "luxtik.update";
    private static final String TOKEN = "token";
    /**
     * Known to this process and Android's installer alone. Before Android 13 any app can send a
     * broadcast to a receiver like this one, and an answer carries a screen LuxTik then opens.
     */
    static final String token = java.util.UUID.randomUUID().toString();
    private static final int TIMEOUT_MS = 20_000;
    private static final int REDIRECTS = 5;

    static volatile Source source = UpdateInstaller::openHttps;

    private static volatile Stage stage = Stage.READY;
    private static volatile int percent;
    private static volatile int session = -1;
    /** Android's question, when it came while no LuxTik screen was in front to show it from. */
    @Nullable
    private static Intent question;
    private static BroadcastReceiver receiver;

    private UpdateInstaller() {
    }

    static Stage stage() {
        return stage;
    }

    static int percent() {
        return percent;
    }

    /** The button or the card was tapped. Main thread. */
    static void start(Activity activity, UpdateOffer offer) {
        if (stage != Stage.READY) {
            showQuestion(activity);
            return;
        }
        Context context = activity.getApplicationContext();
        move(Stage.DOWNLOADING, 0);
        if (!Utils.runOnBackgroundThread(() -> run(context, offer))) move(Stage.READY, 0);
    }

    private static void run(Context context, UpdateOffer offer) {
        File file = new File(context.getCacheDir(), CACHED);
        try {
            download(offer, file);
        } catch (IOException | RuntimeException failure) {
            Logger.printInfo(() -> "Update download failed: " + failure);
            stop(context, "Couldn't download it. Check the internet.");
            return;
        }
        move(Stage.INSTALLING, 0);
        try {
            install(context, file);
        } catch (UpdatePack.MismatchException wrong) {
            Logger.printInfo(() -> "Update refused: " + wrong.getMessage());
            file.delete();
            stop(context, "Couldn't use it. Get LuxTik from its page.");
        } catch (IOException | RuntimeException failure) {
            Logger.printException(() -> "Could not install the update", failure);
            stop(context, "Couldn't install it. Free up some space.");
        }
    }

    private static void stop(Context context, String words) {
        move(Stage.READY, 0);
        Utils.showToastLong(L10n.t(context, words));
    }

    private static void move(Stage to, int done) {
        stage = to;
        percent = done;
        UpdateButton.refresh();
    }

    /** Leaves the whole file at {@code file}, or throws. One that's already there and right is kept. */
    static void download(UpdateOffer offer, File file) throws IOException {
        if (file.length() == offer.size && (offer.sha256.isEmpty() || offer.sha256.equals(hash(file)))) return;
        MessageDigest digest = UpdatePack.sha256();
        long done = 0;
        try (InputStream in = source.open(UpdateNotice.DOWNLOADS + offer.tag + "/" + offer.file);
             OutputStream out = new FileOutputStream(file)) {
            byte[] piece = new byte[64 * 1024];
            for (int read; (read = in.read(piece)) != -1; ) {
                done += read;
                if (done > offer.size) throw new IOException("Longer than GitHub said");
                out.write(piece, 0, read);
                digest.update(piece, 0, read);
                int now = (int) (done * 100 / offer.size);
                if (now != percent) move(Stage.DOWNLOADING, now);
            }
        }
        if (done != offer.size || !offer.sha256.isEmpty() && !offer.sha256.equals(hex(digest.digest()))) {
            file.delete();
            throw new IOException("Got " + done + " of " + offer.size + " bytes, or not the right ones");
        }
    }

    private static String hash(File file) throws IOException {
        MessageDigest digest = UpdatePack.sha256();
        try (InputStream in = new FileInputStream(file)) {
            byte[] piece = new byte[64 * 1024];
            for (int read; (read = in.read(piece)) != -1; ) digest.update(piece, 0, read);
        }
        return hex(digest.digest());
    }

    static String hex(byte[] bytes) {
        StringBuilder text = new StringBuilder(bytes.length * 2);
        for (byte one : bytes) {
            text.append(Character.forDigit((one >> 4) & 15, 16)).append(Character.forDigit(one & 15, 16));
        }
        return text.toString();
    }

    /** The installed APK, or null when Android keeps this app in several files. */
    @Nullable
    static File installed(Context context) {
        ApplicationInfo info = context.getApplicationInfo();
        if (info == null || info.sourceDir == null) return null;
        if (info.splitSourceDirs != null && info.splitSourceDirs.length > 0) return null;
        return new File(info.sourceDir);
    }

    private static void install(Context context, File file) throws IOException {
        File old = installed(context);
        if (old == null) throw new UpdatePack.MismatchException("LuxTik is in several files");
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        String name = context.getPackageName();
        // What an earlier try left behind takes up the size of a whole LuxTik.
        for (PackageInstaller.SessionInfo left : installer.getMySessions()) {
            if (name.equals(left.getAppPackageName())) abandon(installer, left.getSessionId());
        }
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            UpdatePack.Opened update = UpdatePack.open(in);
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(name);
            params.setSize(update.header.newSize);
            if (Build.VERSION.SDK_INT >= 26) params.setInstallReason(PackageManager.INSTALL_REASON_USER);
            if (Build.VERSION.SDK_INT >= 31) {
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
            }
            int id = installer.createSession(params);
            try (PackageInstaller.Session open = installer.openSession(id)) {
                try (OutputStream out = open.openWrite("base.apk", 0, update.header.newSize)) {
                    UpdatePack.apply(old, update, out, (done, all) -> {
                        int now = (int) (done * 100 / all);
                        if (now != percent) move(Stage.INSTALLING, now);
                    });
                    open.fsync(out);
                }
                listen(context);
                session = id;
                announceAfterwards(context, true);
                Intent answer = new Intent(ACTION).setPackage(name).putExtra(TOKEN, token);
                open.commit(PendingIntent.getBroadcast(context, id, answer, PendingIntent.FLAG_UPDATE_CURRENT
                        | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0)).getIntentSender());
            } catch (IOException | RuntimeException failure) {
                abandon(installer, id);
                announceAfterwards(context, false);
                throw failure;
            }
        }
    }

    private static void abandon(PackageInstaller installer, int id) {
        try {
            installer.abandonSession(id);
        } catch (RuntimeException gone) {
            Logger.printInfo(() -> "An installer session was already gone");
        }
    }

    /** {@link UpdateReceiver} runs only for LuxTik's own update, so it starts nothing otherwise. */
    static void announceAfterwards(Context context, boolean on) {
        try {
            context.getPackageManager().setComponentEnabledSetting(new ComponentName(context, UpdateReceiver.class),
                    on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                    PackageManager.DONT_KILL_APP);
        } catch (RuntimeException failure) {
            Logger.printInfo(() -> "Nothing will say the update is in: " + failure);
        }
    }

    private static synchronized void listen(Context context) {
        if (receiver != null) return;
        receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context from, Intent answer) {
                onAnswer(from, answer);
            }
        };
        IntentFilter filter = new IntentFilter(ACTION);
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else context.registerReceiver(receiver, filter);
    }

    /** What Android says about the session. Main thread. */
    @SuppressWarnings("deprecation")
    static void onAnswer(Context context, Intent answer) {
        if (!token.equals(answer.getStringExtra(TOKEN))) return;
        if (answer.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != session) return;
        int status = answer.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        switch (status) {
            case PackageInstaller.STATUS_PENDING_USER_ACTION:
                question = answer.getParcelableExtra(Intent.EXTRA_INTENT);
                showQuestion(Utils.getVisibleActivity());
                return;
            case PackageInstaller.STATUS_SUCCESS:
                question = null;
                move(Stage.READY, 0);
                return;
            case PackageInstaller.STATUS_FAILURE_ABORTED:
                // The user said no. The button stays, and the download with it.
                question = null;
                announceAfterwards(context, false);
                move(Stage.READY, 0);
                return;
            default:
                question = null;
                announceAfterwards(context, false);
                Logger.printInfo(() -> "Android refused the update: " + status + " "
                        + answer.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
                stop(context, status == PackageInstaller.STATUS_FAILURE_STORAGE
                        ? "Couldn't install it. Free up some space."
                        : "Couldn't use it. Get LuxTik from its page.");
        }
    }

    /** Shows Android's question if one is waiting. From the background it would be dropped unseen. */
    static void showQuestion(@Nullable Activity activity) {
        Intent waiting = question;
        if (waiting == null || activity == null || activity.isFinishing() || !activity.hasWindowFocus()) return;
        question = null;
        try {
            activity.startActivity(waiting);
        } catch (RuntimeException failure) {
            Logger.printException(() -> "Could not show Android's install question", failure);
            stop(activity, "Couldn't use it. Get LuxTik from its page.");
        }
    }

    /**
     * GitHub sends a release's file from another of its hosts, so redirects are followed here one
     * at a time: only over HTTPS and only to GitHub's own names.
     */
    private static InputStream openHttps(String address) throws IOException {
        URL url = new URL(address);
        for (int hop = 0; hop <= REDIRECTS; hop++) {
            if (!isGitHub(url)) throw new IOException("Sent somewhere else");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestProperty("User-Agent", "LuxTik");
            connection.setRequestProperty("Accept-Encoding", "identity");
            int code = connection.getResponseCode();
            if (code == HttpURLConnection.HTTP_OK) return connection.getInputStream();
            String next = connection.getHeaderField("Location");
            connection.disconnect();
            if (code < 300 || code >= 400 || next == null) throw new IOException("GitHub answered " + code);
            url = new URL(url, next);
        }
        throw new IOException("Too many redirects");
    }

    static boolean isGitHub(URL url) {
        String host = url.getHost().toLowerCase(Locale.ROOT);
        return "https".equals(url.getProtocol())
                && (Arrays.asList("github.com", "githubusercontent.com").contains(host)
                || host.endsWith(".githubusercontent.com"));
    }

    static void resetForTests() {
        source = UpdateInstaller::openHttps;
        stage = Stage.READY;
        percent = 0;
        session = -1;
        question = null;
        receiver = null;
    }
}
