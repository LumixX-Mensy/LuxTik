/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.inbox;

import android.content.Context;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;


import app.morphe.extension.tiktok.settings.L10n;
import app.morphe.extension.tiktok.settings.Settings;

/**
 * LuxTik: the people on the streak page: everyone TikTok counts a streak with, everyone entered by
 * hand, and those whose streak ended and can still be taken back. A switch by each says whether
 * they get a message.
 */
public final class StreakPeople {
    private StreakPeople() {}

    public static final class Person {
        public final String name;
        /** The address of their profile picture, or null. */
        public final String photo;
        /** How long the streak is, or 0 without one. */
        public final int days;
        /** Whether they get a message. */
        public final boolean on;
        /** How it stands, in the reader's language. */
        public final String line;
        /** Whether {@link #line} is about a streak that is running out. */
        public final boolean urgent;
        /** A streak that ended and TikTok still takes back. */
        public final boolean ended;
        /** TikTok's id for the chat of somebody with a streak, or empty. */
        final String conversation;
        /** What they are entered by, or what {@link AutoStreak} calls them. */
        final String key;
        private final String entry;
        /** The level of their streak pet, or 0. */
        public int petLevel;

        private Person(String name, String photo, int days, boolean on, String line, boolean urgent, boolean ended,
                       String conversation, String key, String entry) {
            this.name = name;
            this.photo = photo;
            this.days = days;
            this.on = on;
            this.line = line;
            this.urgent = urgent;
            this.ended = ended;
            this.conversation = conversation;
            this.key = key;
            this.entry = entry;
        }

        private Person pet(int level) {
            petLevel = level;
            return this;
        }

        /** Everything the page draws, so it can tell whether there is anything new to draw. */
        @Override public String toString() {
            return name + '\t' + photo + '\t' + days + '\t' + on + '\t' + line + '\t' + urgent + '\t' + ended + '\t' + key + '\t' + petLevel;
        }
    }

    /** The chats switched off on the page. */
    static Set<String> skipped() {
        Set<String> skipped = new LinkedHashSet<>(Arrays.asList(Settings.AUTO_STREAK_SKIP.get().split(",")));
        skipped.remove("");
        return skipped;
    }

    /** Reads TikTok's record and contacts, so not on the main thread. The ended ones come first. */
    public static List<Person> load(Context context) {
        String account = AutoStreak.account();
        long now = AutoStreak.now();
        boolean everyone = Settings.AUTO_STREAK_EVERYONE.get();
        Set<String> skipped = skipped();
        List<String> typed = StreakMessenger.handlesOf(Settings.AUTO_STREAK_RECIPIENT.get());
        Set<String> listed = new HashSet<>();
        List<Person> people = new ArrayList<>();
        for (StreakFriends.Friend friend : StreakFriends.canComeBack(context, account, now)) {
            people.add(new Person(friend.name, friend.photo, friend.days, false,
                    L10n.f(context, "You can bring it back until %1$s", AutoStreak.dayAndTime(context, friend.backUntil())),
                    true, true, friend.conversation, friend.key(), "").pet(friend.petLevel));
        }
        for (StreakFriends.Friend friend : StreakFriends.alive(context, account, now)) {
            String entered = typed.contains(friend.handle) ? friend.handle : StreakMessenger.keyOf(friend.name);
            boolean byHand = !entered.isEmpty() && typed.contains(entered);
            if (byHand) listed.add(entered);
            String key = byHand ? entered : friend.key();
            boolean on = byHand || (everyone && !skipped.contains(friend.conversation));
            boolean fading = friend.fading(now);
            people.add(new Person(friend.name, friend.photo, friend.days, on,
                    fading ? L10n.f(context, "Ends on %1$s if you don't both write", AutoStreak.dayAndTime(context, friend.endsAt()))
                            : line(context, key, on),
                    fading, false, friend.conversation, key, friend.handle.isEmpty() ? friend.name : "@" + friend.handle)
                    .pet(friend.petLevel));
        }
        List<StreakContacts.Friend> contacts = listed.size() == typed.size()
                ? new ArrayList<>() : StreakContacts.friends(context, account);
        for (String key : typed) {
            if (listed.contains(key)) continue;
            String name = StreakMessenger.labelOf(key);
            String photo = null;
            for (StreakContacts.Friend contact : contacts) {
                if (!contact.handle.equals(key) && !StreakMessenger.keyOf(contact.name).equals(key)) continue;
                name = contact.name;
                photo = contact.photo;
                break;
            }
            people.add(new Person(name, photo, 0, true, line(context, key, true), false, false, "", key, entered(key)));
        }
        return people;
    }

    /** How their messages go, or nothing while none go out at all: the card over them says so. */
    private static String line(Context context, String key, boolean on) {
        if (!Settings.AUTO_STREAK.get()) return "";
        return on ? AutoStreak.personLine(context, key) : L10n.t(context, "Gets no messages");
    }

    /** What the reader typed for the chat {@code key}, so a second tap puts it back as it was. */
    private static String entered(String key) {
        for (String entry : Settings.AUTO_STREAK_RECIPIENT.get().split("[,\\r\\n]+")) {
            if (StreakMessenger.keyOf(entry).equals(key)) return entry.trim();
        }
        return key;
    }

    /** Switches one person on or off and puts the alarm right. False when it could not be saved. */
    public static boolean set(Context context, Person person, boolean on) {
        String before = Settings.AUTO_STREAK_RECIPIENT.get();
        Set<String> skipped = skipped();
        List<String> entries = new ArrayList<>();
        for (String entry : before.split("[,\\r\\n]+")) {
            if (!entry.trim().isEmpty() && !StreakMessenger.keyOf(entry).equals(person.key)) entries.add(entry.trim());
        }
        if (on) {
            skipped.remove(person.conversation);
            if (!Settings.AUTO_STREAK_EVERYONE.get() || person.conversation.isEmpty()) entries.add(person.entry);
        } else if (!person.conversation.isEmpty()) {
            skipped.add(person.conversation);
        }
        if (!Settings.AUTO_STREAK_SKIP.save(TextUtils.join(",", skipped))
                || !Settings.AUTO_STREAK_RECIPIENT.save(TextUtils.join(", ", entries))) return false;
        AutoStreak.recipientChanged(context, before);
        return true;
    }
}
