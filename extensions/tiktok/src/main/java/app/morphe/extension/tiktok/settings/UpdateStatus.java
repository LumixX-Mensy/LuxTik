/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings;

import android.app.Activity;
import android.content.Context;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.concurrent.TimeUnit;

import app.morphe.extension.shared.Utils;

/**
 * Which LuxTik is the newest, for the top of LuxTik settings: whoever opens them sees at once
 * whether theirs is, and updates or asks again with one tap. It always names the newest release,
 * so an update from the first version goes straight to the fifth.
 *
 * <p>Opening the settings asks GitHub when nothing has in the last ten minutes. The request is
 * {@link UpdateNotice}'s, and stays off with Check for LuxTik updates until Check is tapped.
 */
public final class UpdateStatus {
    enum State { UNKNOWN, CHECKING, NEWEST, NEWER, FAILED, NONE_OUT }

    static final long FRESH_MS = TimeUnit.MINUTES.toMillis(10);

    private static volatile State state = State.UNKNOWN;
    @Nullable
    private static volatile Release newer;
    private static volatile long foundAt;
    private static WeakReference<Runnable> watcher = new WeakReference<>(null);
    /** So a test can stand in for the version the patch writes in. */
    @Nullable
    static volatile String currentForTests;

    /** A release newer than this LuxTik, with what its card needs. */
    static final class Release {
        final String tag;
        /** The few megabytes that turn this LuxTik into it, or null when the release has none for it. */
        @Nullable
        final UpdateOffer small;
        final UpdateNotice.Notes notes;
        final boolean ready;

        Release(String tag, @Nullable UpdateOffer small, UpdateNotice.Notes notes, boolean ready) {
            this.tag = tag;
            this.small = small;
            this.notes = notes;
            this.ready = ready;
        }

        String version() {
            return tag.replaceFirst("^v", "");
        }
    }

    private UpdateStatus() {
    }

    static State state() {
        return state;
    }

    /** This LuxTik's version, or "" in a build without one: nothing can be newer than that. */
    public static String current() {
        String forTests = currentForTests;
        return forTests != null ? forTests : Utils.getPatchesReleaseVersion().trim();
    }

    /** GitHub answered: {@code release} is newer than this LuxTik, or null when none is. */
    static void found(@Nullable Release release) {
        newer = release;
        foundAt = UpdateNotice.clock.now();
        move(release == null ? State.NEWEST : State.NEWER);
    }

    /** GitHub answered that no LuxTik is out there yet, which is no reason to look at the internet. */
    static void noneOut() {
        newer = null;
        move(State.NONE_OUT);
    }

    /** GitHub didn't answer. What an earlier check found still stands. */
    static void failed() {
        if (state == State.CHECKING) move(newer != null ? State.NEWER : State.FAILED);
    }

    private static void move(State to) {
        state = to;
        changed();
    }

    /** Has the header read all this again. From any thread. */
    static void changed() {
        Utils.runOnMainThread(() -> {
            Runnable waiting = watcher.get();
            if (waiting != null) waiting.run();
        });
    }

    /** Runs {@code again} after every change, for as long as the caller holds on to it. */
    public static void watch(Runnable again) {
        watcher = new WeakReference<>(again);
    }

    /** The settings are open: asks GitHub unless it was asked a moment ago or shouldn't be. */
    public static void onSettingsShown() {
        if (!Settings.CHECK_FOR_UPDATES.get() || state == State.CHECKING) return;
        long age = UpdateNotice.clock.now() - foundAt;
        if (foundAt != 0 && age >= 0 && age < FRESH_MS) return;
        look();
    }

    private static void look() {
        String current = current();
        if (current.isEmpty() || state == State.CHECKING) return;
        // A failed try waits its ten minutes too, unless Check is tapped.
        foundAt = UpdateNotice.clock.now();
        move(State.CHECKING);
        if (!Utils.runOnBackgroundThread(() -> UpdateNotice.look(current))) failed();
    }

    /** Update when there's something newer, Check otherwise. */
    public static void tap(Activity activity) {
        Release release = newer;
        if (state == State.CHECKING) return;
        if (release == null) {
            look();
        } else if (release.small != null) {
            UpdateButton.offer(release.small);
            UpdateInstaller.start(activity, release.small);
        } else {
            UpdateNotice.show(activity, release.tag, current(), release.notes, release.ready);
        }
    }

    /** The line under the version, or "" before the first check. */
    public static String line(Context context) {
        Release release = newer;
        switch (state) {
            case CHECKING:
                return L10n.t(context, "Looking for a newer version…");
            case NEWEST:
                return L10n.t(context, "This is the newest version");
            case NONE_OUT:
                return L10n.t(context, "No newer version is out yet");
            case FAILED:
                return L10n.t(context, "Couldn't ask GitHub. Check the internet.");
            case NEWER:
                return release == null ? "" : L10n.f(context, "Newest version: %1$s", L10n.isolate(release.version()));
            default:
                return "";
        }
    }

    /** What the button says, or null while there's nothing to tap. */
    @Nullable
    public static String button(Context context) {
        if (state == State.CHECKING) return null;
        Release release = newer;
        if (release == null) return L10n.t(context, "Check");
        return release.small == null ? L10n.t(context, "Update") : UpdateButton.words(context, release.small);
    }

    /** Whether the button stands out, because a newer LuxTik waits. */
    public static boolean waits() {
        return newer != null;
    }

    static void resetForTests() {
        state = State.UNKNOWN;
        newer = null;
        foundAt = 0;
        watcher = new WeakReference<>(null);
        currentForTests = null;
    }

    /** So a test can stand for what GitHub answered. */
    public static void showForTests(String current, @Nullable String newest) {
        currentForTests = current;
        found(newest == null ? null
                : new Release(newest, null, UpdateNotice.notesOf(""), false));
    }

    public static void forgetForTests() {
        resetForTests();
    }
}
