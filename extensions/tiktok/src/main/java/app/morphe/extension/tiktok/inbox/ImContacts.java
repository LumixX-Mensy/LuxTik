/*
 * Copyright 2026 Hushfeed contributors
 * https://github.com/SysAdminDoc/hushfeed
 */
package app.morphe.extension.tiktok.inbox;

import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;

import app.morphe.extension.shared.Logger;

/**
 * TikTok's message contacts file, {@code db_im_contact-<uid>}: one plain SQLite file per account,
 * holding everyone the account has a chat with. Hushfeed only ever reads it.
 */
public final class ImContacts {
    /**
     * Leaves the file alone when SQLite calls it corrupt. Android's default handler deletes a
     * database it can't read, and this one is TikTok's: a read that ran into a half-written page
     * or a file TikTok changed the format of would have wiped the account's contacts.
     */
    private static final DatabaseErrorHandler KEEP_FILE = database -> { };

    private ImContacts() {
    }

    /** Opens {@code file} read only. Throws a RuntimeException when it can't be read. */
    public static SQLiteDatabase openReadOnly(File file) {
        return SQLiteDatabase.openDatabase(file.getPath(), null,
                SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS, KEEP_FILE);
    }

    /** What {@code account}'s chats call the person with this id, or null when that isn't known. */
    static String nameOf(Context context, String account, String uid) {
        if (account == null || !account.matches("[0-9]+")) return null;
        File file = context.getDatabasePath("db_im_contact-" + account);
        if (!file.isFile()) return null;
        try (SQLiteDatabase db = openReadOnly(file);
             Cursor row = db.rawQuery("SELECT NICK_NAME, UNIQUE_ID FROM IM_USER_BASE_INFO WHERE UID = ? LIMIT 1",
                     new String[]{uid})) {
            if (!row.moveToFirst()) return null;
            String name = row.isNull(0) ? "" : row.getString(0).trim();
            if (!name.isEmpty()) return name;
            String handle = row.isNull(1) ? "" : row.getString(1).trim();
            return handle.isEmpty() ? null : "@" + handle;
        } catch (RuntimeException unreadable) {
            Logger.printInfo(() -> "TikTok's contacts are unreadable", unreadable);
            return null;
        }
    }
}
