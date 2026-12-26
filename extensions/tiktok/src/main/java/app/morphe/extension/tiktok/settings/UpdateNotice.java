/*
 * Copyright 2026 Hushfeed contributors
 * https://github.com/SysAdminDoc/hushfeed
 */
package app.morphe.extension.tiktok.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.settings.preference.SettingsUi;

/**
 * Tells the reader, in TikTok, when a newer Hushfeed release is out (#377).
 *
 * <p>A patched TikTok gets no update prompt of its own, and Morphe Manager only looks at its
 * sources while it's open, so a release reached nobody who didn't go looking. With
 * {@link Settings#CHECK_FOR_UPDATES} on, an opening of TikTok (see {@link StartupMessage}) asks
 * GitHub for the latest release at most every two hours, on a worker. A newer one shows a card with
 * the start of its notes, as the patches' own update card in YouTube does, and with
 * Update and Dismiss, which keeps that release's card away for good. Back or a tap outside only
 * closes it, so the next check shows it again.
 *
 * <p>A release that has a small update for the installed APK shows no card. {@link UpdateButton}
 * comes up on the feed in its place, and {@link UpdateInstaller} does the rest inside the app.
 *
 * <p>In LuxTik the switch starts on. When the release carries a ready LuxTik APK, Update hands
 * its address to the browser, which downloads it, and Android installs it over this one only if
 * it's signed with the same key. A release with patches alone opens Morphe Manager, or the release
 * page when Manager isn't installed. Pause turns the check off like every other switch. The request is one GET over HTTPS to api.github.com, with no
 * redirect followed, no cookie, short timeouts, a cap on the answer and a User-Agent naming
 * LuxTik and its version. Only the release's tag, notes and file names are read from the answer, and the
 * notes are shown as plain text. The time of each try
 * is kept before the request goes out, so a failed one waits its two hours too.
 *
 * <p>{@link UpdateStatus} keeps what each check found, for the top of LuxTik settings.
 */
public final class UpdateNotice {
    static final String LATEST_RELEASE = "https://api.github.com/repos/LumixX-Mensy/LuxTik/releases/latest";
    /** The release page for a tag. Built from the tag, never taken from the answer. */
    static final String RELEASE_PAGE = "https://github.com/LumixX-Mensy/LuxTik/releases/tag/";
    /** Where a release's files are. The file's address is built from the tag too. */
    static final String DOWNLOADS = "https://github.com/LumixX-Mensy/LuxTik/releases/download/";
    static final String MANAGER = "app.morphe.manager";
    static final long INTERVAL_MS = TimeUnit.HOURS.toMillis(2);
    static final int TIMEOUT_MS = 10_000;
    /** The latest release with its notes and assets is about 60 KB. Nothing past this is read. */
    static final int MAX_BODY_BYTES = 512 * 1024;
    /** How many of the release notes' bullets the card lists, each cut to its first sentence. */
    static final int NOTES_SHOWN = 5;
    static final int NOTE_LENGTH = 140;
    private static final Pattern TAG = Pattern.compile("v?[0-9]+(?:\\.[0-9]+)+(?:-[0-9A-Za-z.]+)?");
    /** A Markdown link, [text](address), which the card shows as its text. */
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]*)\\]\\([^)]*\\)");

    /** The start of a release's notes as plain lines: section names and bullets, in order. */
    static final class Notes {
        final List<String> lines = new ArrayList<>();
        /** The bullets left off the card. */
        int more;
    }

    /** Asks GitHub and answers the body. Tests put a fake in. */
    interface Fetcher {
        String fetch(String userAgent) throws IOException;
    }

    /** GitHub has no released LuxTik at all. */
    static final class NoneOut extends IOException {
        NoneOut() {
            super("No release yet");
        }
    }

    /** Wall time in milliseconds. Its own type, since java.util.function needs Android 7. */
    interface Clock {
        long now();
    }

    /** Which APK is installed, see {@link UpdatePack#shortId}, or null when that can't be told. */
    interface Installed {
        @Nullable
        String id();
    }

    static volatile Fetcher fetcher = UpdateNotice::fetchLatest;
    static volatile Clock clock = System::currentTimeMillis;
    static volatile Installed installed = UpdateNotice::installedId;

    private UpdateNotice() {
    }

    /**
     * Called when TikTok opens, on the main thread. Returns whether a check was started. A switch
     * that's off, Pause, or a check in the last two hours starts none.
     */
    static boolean onOpening(Activity activity) {
        // The patcher writes the bundle's version into this method; an unpatched build says "".
        return onOpening(activity, Utils.getPatchesReleaseVersion());
    }

    static boolean onOpening(Activity activity, @Nullable String current) {
        try {
            if (!Settings.CHECK_FOR_UPDATES.get()) return false;
            showKept(current);
            long now = clock.now();
            long last = Settings.UPDATE_CHECKED_AT.get();
            // A clock set back past the last try doesn't hold the check off for days.
            if (last <= now && now - last < INTERVAL_MS) return false;
            if (current == null || current.trim().isEmpty()) return false;
            Settings.UPDATE_CHECKED_AT.save(now);
            WeakReference<Activity> screen = new WeakReference<>(activity);
            return Utils.runOnBackgroundThread(() -> check(screen, current.trim()));
        } catch (RuntimeException failure) {
            Logger.printException(() -> "Could not start the update check", failure);
            return false;
        }
    }

    /** On the worker: asks, and posts the card when the answer is a newer release not dismissed. */
    static void check(WeakReference<Activity> screen, String current) {
        String newer;
        Notes notes;
        boolean ready;
        try {
            String answer = fetcher.fetch("LuxTik/" + current);
            UpdateStatus.Release release = record(answer, current);
            newer = newerRelease(answer, current, Settings.UPDATE_DISMISSED.get());
            UpdateOffer small = newer == null || release == null ? null : release.small;
            keep(small);
            if (newer == null || small != null) return;
            notes = notesOf(notesText(answer));
            ready = hasReadyApk(answer, newer);
        } catch (IOException | RuntimeException failure) {
            Logger.printInfo(() -> "Update check failed: " + failure.getClass().getSimpleName());
            UpdateStatus.failed();
            return;
        }
        Utils.runOnMainThread(() -> {
            Activity activity = screen.get();
            if (activity != null) show(activity, newer, current, notes, ready);
        });
    }

    /** Tells the settings what {@code answer} holds, a dismissed release too. Null when nothing is newer. */
    @Nullable
    private static UpdateStatus.Release record(String answer, String current) throws IOException {
        if (tagOf(answer) == null) throw new IOException("No release in the answer");
        String tag = newerRelease(answer, current, "");
        UpdateStatus.Release release = tag == null ? null : new UpdateStatus.Release(tag, offerIn(answer, tag),
                notesOf(notesText(answer)), hasReadyApk(answer, tag));
        UpdateStatus.found(release);
        return release;
    }

    /** For the top of the settings: asks and says nothing but what {@link UpdateStatus} then shows. On the worker. */
    static void look(String current) {
        try {
            UpdateStatus.Release release = record(fetcher.fetch("LuxTik/" + current), current);
            Settings.UPDATE_CHECKED_AT.save(clock.now());
            boolean dismissed = release != null && release.tag.equals(Settings.UPDATE_DISMISSED.get());
            keep(release == null || dismissed ? null : release.small);
        } catch (NoneOut none) {
            UpdateStatus.noneOut();
        } catch (IOException | RuntimeException failure) {
            Logger.printInfo(() -> "Update check failed: " + failure.getClass().getSimpleName());
            UpdateStatus.failed();
        }
    }

    /** The small update {@code answer} has for the installed APK, or null. On the worker: it reads the APK. */
    @Nullable
    private static UpdateOffer offerIn(String answer, String tag) {
        return SettingsStatus.updateInsideEnabled ? UpdateOffer.in(answer, tag, installed.id()) : null;
    }

    /** Puts the button up for {@code small} and keeps it for the next opening, or takes both away. */
    private static void keep(@Nullable UpdateOffer small) {
        if (!SettingsStatus.updateInsideEnabled) return;
        String id = small == null ? null : installed.id();
        String kept = id == null ? "" : small.save(id);
        if (!kept.equals(Settings.UPDATE_OFFER.get())) Settings.UPDATE_OFFER.save(kept);
        Utils.runOnMainThread(() -> UpdateButton.offer(small));
    }

    /** The button for the update an earlier check found, without asking GitHub again. */
    private static void showKept(@Nullable String current) {
        String kept = Settings.UPDATE_OFFER.get();
        if (!SettingsStatus.updateInsideEnabled || kept.isEmpty() || current == null) return;
        Utils.runOnBackgroundThread(() -> {
            UpdateOffer small = UpdateOffer.read(kept, installed.id());
            // Once an update is in, what was kept is for the APK before it.
            if (small == null || compareVersions(small.tag, current) <= 0
                    || small.tag.equals(Settings.UPDATE_DISMISSED.get())) {
                Settings.UPDATE_OFFER.save("");
                return;
            }
            Utils.runOnMainThread(() -> UpdateButton.offer(small));
        });
    }

    @Nullable
    private static String installedId() {
        Context context = Utils.getContext();
        File apk = context == null ? null : UpdateInstaller.installed(context);
        if (apk == null) return null;
        try {
            return UpdatePack.shortId(UpdatePack.idOf(apk));
        } catch (IOException failure) {
            Logger.printInfo(() -> "Could not read the installed APK: " + failure);
            return null;
        }
    }

    /**
     * From the settings row: asks right away, whatever was dismissed, and says so when there's
     * nothing newer. {@code false} when a check couldn't start.
     */
    public static boolean checkNow(Activity activity) {
        String current = Utils.getPatchesReleaseVersion().trim();
        WeakReference<Activity> screen = new WeakReference<>(activity);
        return Utils.runOnBackgroundThread(() -> checkNow(screen, current));
    }

    static void checkNow(WeakReference<Activity> screen, String current) {
        UpdateStatus.Release release;
        try {
            release = record(fetcher.fetch("LuxTik/" + current), current);
        } catch (NoneOut none) {
            UpdateStatus.noneOut();
            Utils.showToastShort(L10n.t("No newer version is out yet"));
            return;
        } catch (IOException | RuntimeException failure) {
            Logger.printInfo(() -> "Update check failed: " + failure.getClass().getSimpleName());
            Utils.showToastLong(L10n.t("Couldn't ask GitHub. Check the internet."));
            return;
        }
        Settings.UPDATE_CHECKED_AT.save(clock.now());
        keep(release == null ? null : release.small);
        if (release == null) {
            Utils.showToastShort(L10n.t("You have the latest LuxTik"));
            return;
        }
        Utils.runOnMainThread(() -> {
            Activity activity = screen.get();
            if (activity == null) return;
            if (release.small != null) show(activity, release.small);
            else show(activity, release.tag, current, release.notes, release.ready);
        });
    }

    /** The ready app's file name in a release: LuxTik-1.2.0.apk for v1.2.0. */
    static String apkName(String tag) {
        return "LuxTik-" + tag.replaceFirst("^v", "") + ".apk";
    }

    /** Whether the release has the ready app, fully uploaded. */
    static boolean hasReadyApk(@Nullable String answer, String tag) {
        if (answer == null) return false;
        try {
            JSONArray assets = new JSONObject(answer).optJSONArray("assets");
            for (int i = 0; assets != null && i < assets.length(); i++) {
                JSONObject asset = assets.optJSONObject(i);
                if (asset != null && apkName(tag).equals(asset.optString("name"))
                        && "uploaded".equals(asset.optString("state", "uploaded"))) return true;
            }
        } catch (JSONException failure) {
            return false;
        }
        return false;
    }

    /** The release's notes as written on GitHub, or "" when the answer has none. */
    static String notesText(@Nullable String answer) {
        if (answer == null) return "";
        try {
            return new JSONObject(answer).optString("body", "");
        } catch (JSONException failure) {
            return "";
        }
    }

    /**
     * The first {@link #NOTES_SHOWN} bullets of the notes, each cut to its first sentence, under
     * the section names they sit in ("New in this release", "Bug Fixes"). The paragraphs before
     * them are left out. A section name is a "#" heading, or a short line with no closing period
     * that a bullet follows.
     */
    static Notes notesOf(@Nullable String markdown) {
        Notes notes = new Notes();
        if (markdown == null) return notes;
        String[] lines = markdown.replace("\r", "").split("\n");
        String section = null;
        int shown = 0;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("- ") || line.startsWith("* ")) {
                if (shown == NOTES_SHOWN) {
                    notes.more++;
                    continue;
                }
                if (section != null) {
                    if (!notes.lines.isEmpty()) notes.lines.add("");
                    notes.lines.add(section);
                    section = null;
                }
                notes.lines.add("• " + firstSentence(plain(line.substring(2))));
                shown++;
            } else if (line.startsWith("#") || isSectionName(line, nextLine(lines, i))) {
                section = plain(line.replaceFirst("^#+", ""));
                if (section.isEmpty()) section = null;
            } else {
                section = null;
            }
        }
        return notes;
    }

    private static String nextLine(String[] lines, int index) {
        for (int i = index + 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (!line.isEmpty()) return line;
        }
        return "";
    }

    private static boolean isSectionName(String line, String next) {
        return line.length() <= 40 && !line.endsWith(".")
                && (next.startsWith("- ") || next.startsWith("* "));
    }

    /** Markdown down to the words: links to their text, code and bold marks dropped. */
    static String plain(String text) {
        return LINK.matcher(text).replaceAll("$1")
                .replace("`", "").replace("**", "").replace("__", "")
                .replaceAll("\\s+", " ").trim();
    }

    /** Up to the first full stop that ends a sentence, and never longer than {@link #NOTE_LENGTH}. */
    static String firstSentence(String text) {
        for (int i = 0; i < text.length() - 1; i++) {
            char c = text.charAt(i);
            if ((c == '.' || c == '!' || c == '?') && text.charAt(i + 1) == ' ') {
                text = text.substring(0, i + 1);
                break;
            }
        }
        if (text.length() <= NOTE_LENGTH) return text;
        int cut = text.lastIndexOf(' ', NOTE_LENGTH - 1);
        return text.substring(0, cut > 0 ? cut : NOTE_LENGTH - 1) + "…";
    }

    /**
     * The latest release's tag when it's newer than {@code current} and isn't the one dismissed,
     * or null. An answer that isn't a published release with a version tag is null too.
     */
    @Nullable
    static String newerRelease(@Nullable String body, String current, String dismissed) {
        String tag = tagOf(body);
        if (tag == null || tag.equals(dismissed)) return null;
        return compareVersions(tag, current) > 0 ? tag : null;
    }

    @Nullable
    static String tagOf(@Nullable String body) {
        if (body == null) return null;
        try {
            JSONObject release = new JSONObject(body);
            if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null;
            String tag = release.optString("tag_name", "").trim();
            return TAG.matcher(tag).matches() ? tag : null;
        } catch (JSONException failure) {
            return null;
        }
    }

    /**
     * Compares release numbers part by part as integers, so 0.10.0 is newer than 0.9.0. A leading
     * "v" is ignored and a missing part counts as 0. A release sorts after its own pre-releases
     * ("0.82.0-dev.1" before "0.82.0"), and two pre-releases compare as text.
     */
    static int compareVersions(String a, String b) {
        String[] left = a.trim().replaceFirst("^v", "").split("-", 2);
        String[] right = b.trim().replaceFirst("^v", "").split("-", 2);
        String[] x = left[0].split("\\.");
        String[] y = right[0].split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int diff = Long.compare(part(x, i), part(y, i));
            if (diff != 0) return diff;
        }
        if (left.length != right.length) return left.length > right.length ? -1 : 1;
        return left.length == 1 ? 0 : Integer.signum(left[1].compareTo(right[1]));
    }

    private static long part(String[] parts, int index) {
        if (index >= parts.length) return 0;
        try {
            return Long.parseLong(parts[index]);
        } catch (NumberFormatException notANumber) {
            return 0;
        }
    }

    /** The card's text: the version line, then the start of the release notes. */
    static String message(Activity activity, String current, Notes notes, boolean ready) {
        StringBuilder text = new StringBuilder(ready
                ? L10n.f(activity, "You have %1$s. Update downloads the new LuxTik. When it's done, open the "
                        + "file to install it over this one. Your account and settings stay.", current)
                : L10n.f(activity, "You have %1$s. Update the patches in Morphe Manager, then patch TikTok again.",
                        current));
        return withNotes(activity, text, notes);
    }

    private static String withNotes(Activity activity, StringBuilder text, Notes notes) {
        if (notes.lines.isEmpty()) return text.toString();
        text.append("\n\n").append(TextUtils.join("\n", notes.lines));
        if (notes.more > 0) {
            text.append("\n\n").append(L10n.f(activity, "%1$s more in the release notes", notes.more));
        }
        return text.toString();
    }

    static void show(Activity activity, String tag, String current, Notes notes, boolean ready) {
        try {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            SettingsUi.syncDarkMode(activity);
            AlertDialog dialog = new AlertDialog.Builder(activity)
                    .setTitle(L10n.f(activity, "LuxTik %1$s is out", tag))
                    .setMessage(message(activity, current, notes, ready))
                    .setPositiveButton(L10n.t(activity, "Update"), (ignored, which) -> openUpdate(activity, tag, ready))
                    .setNegativeButton(L10n.t(activity, "Dismiss"), (ignored, which) ->
                            Settings.UPDATE_DISMISSED.save(tag))
                    .create();
            dialog.setOnShowListener(ignored -> SettingsUi.styleStandardAlertDialog(dialog));
            dialog.show();
        } catch (RuntimeException failure) {
            Logger.printException(() -> "Could not show the update card", failure);
        }
    }

    /** The card for a small update, from the settings row or from holding the button. */
    static void show(Activity activity, UpdateOffer small) {
        try {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            SettingsUi.syncDarkMode(activity);
            StringBuilder text = new StringBuilder(L10n.f(activity, "Update downloads only what changed, %1$s MB, "
                    + "and installs it. Your account and settings stay.", small.megabytes()));
            AlertDialog dialog = new AlertDialog.Builder(activity)
                    .setTitle(L10n.f(activity, "LuxTik %1$s is out", small.tag))
                    .setMessage(withNotes(activity, text, notesOf(small.notes)))
                    .setPositiveButton(L10n.t(activity, "Update"), (ignored, which) -> {
                        UpdateButton.offer(small);
                        UpdateInstaller.start(activity, small);
                        Utils.showToastShort(L10n.t(activity, "The button on the feed shows progress"));
                    })
                    .setNegativeButton(L10n.t(activity, "Dismiss"), (ignored, which) -> {
                        Settings.UPDATE_DISMISSED.save(small.tag);
                        keep(null);
                    })
                    .create();
            dialog.setOnShowListener(ignored -> SettingsUi.styleStandardAlertDialog(dialog));
            dialog.show();
        } catch (RuntimeException failure) {
            Logger.printException(() -> "Could not show the update card", failure);
        }
    }

    /**
     * The ready app's download when the release has one. Otherwise
     * Morphe Manager when it's installed, else the release page in the browser. TikTok sees Manager
     * only because the Settings patch names it in a manifest queries element; without that, Android
     * 11 and later hide an installed Manager too.
     *
     * <p>Manager starts by the component its launch intent names, the way a home screen starts it.
     * A start that names only the package is resolved with MATCH_DEFAULT_ONLY, and Manager's
     * launcher aliases carry no DEFAULT category, so on a phone that start found nothing (#377).
     */
    static void openUpdate(Activity activity, String tag, boolean ready) {
        if (ready) {
            openPage(activity, DOWNLOADS + tag + "/" + apkName(tag));
            return;
        }
        try {
            Intent manager = activity.getPackageManager().getLaunchIntentForPackage(MANAGER);
            if (manager != null) {
                activity.startActivity(manager.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            }
        } catch (ActivityNotFoundException | SecurityException notThere) {
            // Manager went away or refused: the release page has the notes and the files.
        }
        openPage(activity, RELEASE_PAGE + tag);
    }

    private static void openPage(Activity activity, String address) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(address))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException | SecurityException failure) {
            Logger.printException(() -> "Could not open the release page", failure);
        }
    }

    static String fetchLatest(String userAgent) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(LATEST_RELEASE).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("User-Agent", userAgent);
            int code = connection.getResponseCode();
            if (code == HttpURLConnection.HTTP_NOT_FOUND) throw new NoneOut();
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("GitHub answered " + code);
            try (InputStream in = connection.getInputStream()) {
                return readCapped(in, MAX_BODY_BYTES);
            }
        } finally {
            connection.disconnect();
        }
    }

    static String readCapped(InputStream in, int cap) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int read; (read = in.read(buffer)) != -1; ) {
            if (out.size() + read > cap) throw new IOException("The answer ran past " + cap + " bytes");
            out.write(buffer, 0, read);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    static void resetForTests() {
        fetcher = UpdateNotice::fetchLatest;
        clock = System::currentTimeMillis;
        installed = UpdateNotice::installedId;
    }
}
