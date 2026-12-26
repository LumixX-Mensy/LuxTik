/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.inbox;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.SystemClock;
import android.text.TextUtils;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import app.morphe.extension.shared.Logger;

/**
 * LuxTik: everyone the account has a streak with, read from TikTok's own record of its streaks.
 *
 * <p>TikTok keeps one row per chat in {@code USER_INTERACTION}, in the same plain SQLite file as
 * the message contacts ({@link ImContacts}): the chat's id, what kind of chat and record it is, and
 * the streak as JSON, with its days and the moments it starts and ends. A streak counts here
 * exactly while TikTok itself counts it, which is while the badge shows, faded or not. The record
 * is only read, never written, and only one to one chats are taken from it.
 */
final class StreakFriends {
    /** Starts the key of a chat found here. A handle never holds a colon. */
    static final String CHAT_PREFIX = "chat:";

    /** TikTok's own numbers for a record about a person, and for a record that is a streak. */
    private static final int TARGET_USER = 1;
    private static final int BUSINESS_STREAK = 1;

    /** One send asks for the list many times over, and each read opens a database. */
    private static final long KEEP_MILLIS = 2_000L;
    /** How many people the settings row names. */
    private static final int NAMED = 8;

    private static String readFor;
    private static long readAt;
    private static List<Friend> kept = Collections.emptyList();

    private StreakFriends() {}

    static final class Friend {
        final String conversation;
        /** The @handle, lowercase, or empty when the contacts don't hold the person. */
        final String handle;
        final String name;
        final int days;
        private final long startsAt;
        private final long endsAt;

        Friend(String conversation, String handle, String name, int days, long startsAt, long endsAt) {
            this.conversation = conversation;
            this.handle = handle;
            this.name = name;
            this.days = days;
            this.startsAt = startsAt;
            this.endsAt = endsAt;
        }

        String key() {
            return CHAT_PREFIX + conversation;
        }

        /** TikTok's own test for a streak that is alive, whose times are in seconds. */
        boolean alive(long nowMillis) {
            long now = nowMillis / 1000;
            return days > 0 && startsAt <= now && now < endsAt;
        }
    }

    static boolean isChatKey(String key) {
        return key.startsWith(CHAT_PREFIX);
    }

    static String conversationOf(String key) {
        return key.substring(CHAT_PREFIX.length());
    }

    /** The people {@code account} has a living streak with, the longest first. */
    static List<Friend> alive(Context context, String account, long nowMillis) {
        List<Friend> alive = new ArrayList<>();
        for (Friend friend : all(context, account)) if (friend.alive(nowMillis)) alive.add(friend);
        return alive;
    }

    /**
     * {@code typed} and then everyone with a streak who isn't on it already, whether they were
     * entered by their @handle or by the name the Inbox shows.
     */
    static List<String> join(List<String> typed, List<Friend> friends) {
        Set<String> keys = new LinkedHashSet<>(typed);
        for (Friend friend : friends) {
            if (!friend.handle.isEmpty() && keys.contains(friend.handle)) continue;
            if (keys.contains(StreakMessenger.GROUP_PREFIX + GroupChats.normalize(friend.name))) continue;
            keys.add(friend.key());
        }
        return new ArrayList<>(keys);
    }

    /** The name to call a chat found here by, or a dash when it isn't known any more. */
    static synchronized String nameOf(String key) {
        for (Friend friend : kept) if (friend.key().equals(key)) return friend.name;
        return "—";
    }

    /** "Lina 41, Max 12": the names and days for the settings row, or null for nobody. */
    static String names(List<Friend> friends) {
        if (friends.isEmpty()) return null;
        List<String> names = new ArrayList<>();
        for (Friend friend : friends) {
            if (names.size() == NAMED) {
                names.add("+" + (friends.size() - NAMED));
                break;
            }
            names.add(friend.name + "\u00A0" + friend.days);
        }
        return TextUtils.join(", ", names);
    }

    /** So the next look reads TikTok's record again. */
    static synchronized void forget() {
        readFor = null;
    }

    private static synchronized List<Friend> all(Context context, String account) {
        if (context == null || account == null || !account.matches("[0-9]+")) return Collections.emptyList();
        long now = SystemClock.elapsedRealtime();
        if (account.equals(readFor) && now - readAt < KEEP_MILLIS) return kept;
        kept = read(context, account);
        readFor = account;
        readAt = now;
        return kept;
    }

    private static List<Friend> read(Context context, String account) {
        File file = context.getDatabasePath("db_im_contact-" + account);
        if (!file.isFile()) return Collections.emptyList();
        List<Friend> friends = new ArrayList<>();
        try (SQLiteDatabase db = ImContacts.openReadOnly(file)) {
            Map<String, String> streaks = new HashMap<>();
            try (Cursor rows = db.rawQuery("SELECT ID, DATA FROM USER_INTERACTION WHERE TARGET_TYPE = "
                    + TARGET_USER + " AND BUSINESS_TYPE = " + BUSINESS_STREAK, null)) {
                while (rows.moveToNext()) {
                    String conversation = rows.getString(0);
                    // Leaves out the chat with oneself and anything that isn't a one to one chat.
                    String peer = StreakMessenger.peerOf(account, conversation);
                    if (peer.isEmpty() || peer.equals(account) || rows.isNull(1)) continue;
                    streaks.put(conversation, rows.getString(1));
                }
            }
            for (Map.Entry<String, String> streak : streaks.entrySet()) {
                Friend friend = friend(db, account, streak.getKey(), streak.getValue());
                if (friend != null) friends.add(friend);
            }
        } catch (RuntimeException unreadable) {
            Logger.printInfo(() -> "Auto streak: TikTok's streaks unreadable", unreadable);
            return Collections.emptyList();
        }
        Collections.sort(friends, (a, b) -> {
            int longest = Integer.compare(b.days, a.days);
            return longest != 0 ? longest : a.conversation.compareTo(b.conversation);
        });
        return Collections.unmodifiableList(friends);
    }

    /** For the diagnostics: whether TikTok's record is there and how much is in it. Names nobody. */
    static String record(Context context, String account) {
        if (context == null || account == null || !account.matches("[0-9]+")) return "no account";
        File file = context.getDatabasePath("db_im_contact-" + account);
        if (!file.isFile()) return "none yet";
        try (SQLiteDatabase db = ImContacts.openReadOnly(file);
             Cursor rows = db.rawQuery("SELECT COUNT(*), SUM(BUSINESS_TYPE = " + BUSINESS_STREAK + ") FROM USER_INTERACTION", null)) {
            return rows.moveToFirst() ? rows.getInt(0) + " rows, " + rows.getInt(1) + " about streaks" : "empty";
        } catch (RuntimeException unreadable) {
            return "unreadable, " + unreadable.getClass().getSimpleName();
        }
    }

    private static Friend friend(SQLiteDatabase db, String account, String conversation, String data) {
        JSONObject streak;
        try {
            streak = new JSONObject(data);
        } catch (JSONException unreadable) {
            Logger.printInfo(() -> "Auto streak: one of TikTok's streaks is unreadable");
            return null;
        }
        // TikTok counts a streak without its two people as none.
        if (streak.optJSONArray("users") == null) return null;
        String handle = "";
        String name = "";
        try (Cursor row = db.rawQuery("SELECT NICK_NAME, UNIQUE_ID FROM IM_USER_BASE_INFO WHERE UID = ? LIMIT 1",
                new String[]{StreakMessenger.peerOf(account, conversation)})) {
            if (row.moveToFirst()) {
                if (!row.isNull(0)) name = row.getString(0).trim();
                if (!row.isNull(1)) handle = row.getString(1).toLowerCase(Locale.ROOT);
            }
        }
        if (name.isEmpty()) name = handle.isEmpty() ? "—" : "@" + handle;
        return new Friend(conversation, handle, name, streak.optInt("streak"),
                streak.optLong("active_start"), streak.optLong("end_at"));
    }
}
