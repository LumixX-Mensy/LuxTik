/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings.preference.categories;

import android.content.Context;
import android.preference.Preference;
import android.preference.PreferenceScreen;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.inbox.AutoStreak;
import app.morphe.extension.tiktok.inbox.StreakPicker;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.settings.SettingsStatus;
import app.morphe.extension.tiktok.settings.preference.ClockTimePreference;
import app.morphe.extension.tiktok.settings.preference.InputTextPreference;
import app.morphe.extension.tiktok.settings.preference.MissedStreakPreference;
import app.morphe.extension.tiktok.settings.preference.MoreRowsPreference;
import app.morphe.extension.tiktok.settings.preference.NumberInputPreference;
import app.morphe.extension.tiktok.settings.preference.SectionHeadingPreference;
import app.morphe.extension.tiktok.settings.preference.StreakEmojiPreference;
import app.morphe.extension.tiktok.settings.preference.StreakPeoplePreference;
import app.morphe.extension.tiktok.settings.preference.StreakSwitchPreference;
import app.morphe.extension.tiktok.settings.preference.StreakTasksPreference;
import app.morphe.extension.tiktok.settings.preference.TikTokPreferenceFragment;
import app.morphe.extension.tiktok.settings.preference.TogglePreference;

/**
 * LuxTik: the streak page. The switch and the people come first, then what goes out and how often,
 * and everything seldom touched waits under More settings.
 */
@SuppressWarnings("deprecation")
public final class StreakPreferenceCategory extends ConditionalPreferenceCategory {
    private StreakSwitchPreference keep;
    private StreakPeoplePreference people;

    public StreakPreferenceCategory(Context context, PreferenceScreen screen) {
        super(context, screen);
        setTitle("Streaks");
    }

    /** Whether this page has anything on it. The row into it asks the same question. */
    public static boolean isAvailable() {
        return SettingsStatus.autoStreakEnabled;
    }

    @Override public boolean getSettingsStatus() {
        return isAvailable();
    }

    /** The card and the people again, after a change was saved. */
    private void refresh() {
        keep.refresh();
        people.reload();
    }

    /** Runs {@code work} once the change is saved: a listener runs before that. */
    private Preference.OnPreferenceChangeListener saved(Runnable work) {
        return (preference, value) -> {
            Utils.runOnMainThread(() -> {
                work.run();
                refresh();
            });
            return true;
        };
    }

    @Override public void addPreferences(Context context) {
        keep = new StreakSwitchPreference(context, () -> people.reload());
        keep.setOnPreferenceChangeListener((preference, value) -> {
            boolean on = Boolean.TRUE.equals(value);
            Utils.runOnMainThread(() -> {
                AutoStreak.settingsChanged(context, on);
                refresh();
            });
            return true;
        });
        addPreference(keep);

        InputTextPreference who = new InputTextPreference(
                context,
                "Who to message",
                "Usernames or group chat names, separated by commas or new lines. Each chat must already exist. A group is found by the name your Inbox shows for it.",
                Settings.AUTO_STREAK_RECIPIENT
        ).withFreeTextKeyboard().withNote(value -> AutoStreak.recipientNote(context, value));
        who.setOnPreferenceChangeListener((preference, value) -> {
            String before = Settings.AUTO_STREAK_RECIPIENT.get();
            Utils.runOnMainThread(() -> {
                AutoStreak.recipientChanged(context, before);
                refresh();
            });
            return true;
        });
        StreakPicker picker = new StreakPicker(context, who, this::refresh);

        addPreference(new SectionHeadingPreference(context, "Your streaks"));
        people = new StreakPeoplePreference(context, picker::open, () -> {
            who.setText(Settings.AUTO_STREAK_RECIPIENT.get());
            refresh();
        });
        addPreference(people);
        addPreference(new StreakTasksPreference(context, this::refresh));
        addPreference(new TogglePreference(
                context,
                "Say when a streak can be brought back",
                "If a streak ends anyway, a notification says so and opens TikTok's own window where you bring it back. TikTok allows a few of those a month.",
                Settings.AUTO_STREAK_RESTORE
        ));
        addPreference(new TogglePreference(
                context,
                "Bring it back automatically",
                "Brings an ended streak back by itself for the people on this page, without a tap, while TikTok still takes it back and a restore is left. Off: you only get the notification above.",
                Settings.AUTO_STREAK_RESTORE_AUTO
        ));

        addPreference(new SectionHeadingPreference(context, "What goes out"));
        addPreference(new TogglePreference(
                context,
                "Send a random GIF",
                "Each message is a GIF or sticker picked at random from the ones you sent lately and the ones you saved. If you have none, your emoji or message goes instead.",
                Settings.AUTO_STREAK_RANDOM_STICKER
        ));
        addPreference(new TogglePreference(
                context,
                "Send a random emoji",
                "Each message is one of your emojis, picked at random. Turn it off to send the text in Message.",
                Settings.AUTO_STREAK_RANDOM_EMOJI
        ));
        addPreference(new StreakEmojiPreference(context));

        addPreference(new SectionHeadingPreference(context, "When"));
        // A moved time makes one already past today wait for tomorrow.
        Preference.OnPreferenceChangeListener timeMoved = saved(() -> AutoStreak.settingsChanged(context, true));
        NumberInputPreference interval = new NumberInputPreference(
                context,
                "Hours between messages",
                "How often a message goes out. At 0 it goes once a day, at a set time.",
                Settings.AUTO_STREAK_INTERVAL,
                "%1$s hour",
                "%1$s hours"
        ).zeroMeans("Once a day").withSlider();
        interval.setOnPreferenceChangeListener(timeMoved);
        addPreference(interval);

        MoreRowsPreference more = new MoreRowsPreference(context, "action_more_streak",
                "An exact time, chosen people, your own text, sparks and missed messages.",
                TikTokPreferenceFragment::refreshOpenRows);
        addPreference(more);
        addMoreRows(context, more, who, picker, timeMoved);
    }

    private void addMoreRows(Context context, MoreRowsPreference more, InputTextPreference who, StreakPicker picker,
                             Preference.OnPreferenceChangeListener timeMoved) {
        TogglePreference everyone = new TogglePreference(
                context,
                "Everyone you have a streak with",
                "Finds everyone TikTok shows a streak for in your private chats and messages them. New streaks join on their own.",
                Settings.AUTO_STREAK_EVERYONE
        );
        everyone.setOnPreferenceChangeListener(saved(() ->
                AutoStreak.recipientChanged(context, Settings.AUTO_STREAK_RECIPIENT.get())));
        addPreference(more.under(everyone));
        addPreference(more.under(picker));
        // The people list with its switches already shows and edits who gets messages, so the raw
        // "Who to message" text field is not on the page: it only duplicated that list of names.

        ClockTimePreference when = new ClockTimePreference(
                context,
                "When to send",
                "The time of day the message goes out.",
                Settings.AUTO_STREAK_MINUTE
        );
        when.setOnPreferenceChangeListener(timeMoved);
        addPreference(more.under(when));
        TogglePreference random = new TogglePreference(
                context,
                "Random time each day",
                "Sends at a different time each day, somewhere between When to send and Latest time.",
                Settings.AUTO_STREAK_RANDOM
        );
        random.setOnPreferenceChangeListener(timeMoved);
        addPreference(more.under(random));
        ClockTimePreference latest = new ClockTimePreference(
                context,
                "Latest time",
                "The end of the random window. If it's earlier than When to send, the window runs past midnight.",
                Settings.AUTO_STREAK_LATEST_MINUTE
        );
        latest.setOnPreferenceChangeListener(timeMoved);
        addPreference(more.under(latest));
        TogglePreference eachTime = new TogglePreference(
                context,
                "A different time for each chat",
                "Each chat gets a random time of its own in the window, so the messages don't all go out at once.",
                Settings.AUTO_STREAK_RANDOM_EACH
        );
        eachTime.setOnPreferenceChangeListener(timeMoved);
        addPreference(more.under(eachTime));

        addPreference(more.under(new InputTextPreference(
                context,
                "Message",
                "What gets sent each day.",
                Settings.AUTO_STREAK_MESSAGE
        )));
        addPreference(more.under(new TogglePreference(
                context,
                "A different message for each chat",
                "Picks one message a day for each chat from the lines in Message. Put each message on a line of its own.",
                Settings.AUTO_STREAK_MIX
        )));
        addPreference(more.under(new TogglePreference(
                context,
                "Add built-in messages",
                "Adds a few short emoji messages that come with LuxTik to the ones it picks from.",
                Settings.AUTO_STREAK_BUILT_IN
        )));
        TogglePreference spark = new TogglePreference(
                context,
                "Send a spark instead",
                "Sends TikTok's own spark, the one the streak button in a chat sends, in place of the message.",
                Settings.AUTO_STREAK_SPARK
        );
        addPreference(more.under(spark));
        addPreference(more.under(new StreakPicker(context, spark)));
        addPreference(more.under(new MissedStreakPreference(context)));
    }
}
