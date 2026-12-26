/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.zip.InflaterInputStream;

/**
 * A small update: what has changed between one LuxTik APK and a newer one.
 *
 * <p>The new APK is put together from the one that's installed and this file, front to back, so
 * nothing the size of an APK is downloaded or kept beside it. {@code scripts/luxtik-update.py}
 * writes the file. After the {@link #MAGIC} everything is one zlib stream, numbers big-endian:
 *
 * <pre>
 *   u64 size of the old APK    32 bytes its id, see {@link #idOf}
 *   u64 size of the new APK    32 bytes SHA-256 of all of it
 *   u32 number of steps, then each step:
 *     u8 1  u64 from  u64 length            copy this much of the old APK
 *     u8 2  u64 length  then the bytes      take these bytes
 *     u8 3  u64 from  u64 length  then the bytes
 *                                           add each byte to the old APK's byte
 * </pre>
 *
 * <p>The third kind is for the APK's list of files: an entry that moved differs from the old one
 * by the same few bytes as every entry after it, which packs down to almost nothing.
 *
 * <p>Only plain Java, so the same code can be run on a computer against real APKs.
 */
public final class UpdatePack {
    static final byte[] MAGIC = {'L', 'U', 'X', 'T', 'I', 'K', '-', 'U', 'P', 'D', 'A', 'T', 'E', '-', '1', '\n'};
    static final int COPY = 1;
    static final int TAKE = 2;
    static final int ADD = 3;
    /** How much of a file is read at once. */
    private static final int PIECE = 256 * 1024;
    /** The end-of-list record without its comment, and the longest comment it can carry. */
    private static final int END_RECORD = 22;
    private static final int LONGEST_COMMENT = 0xFFFF;
    private static final int STEPS_AT_MOST = 1_000_000;
    private static final byte[] SIGNING_BLOCK_MAGIC = {'A', 'P', 'K', ' ', 'S', 'i', 'g', ' ',
            'B', 'l', 'o', 'c', 'k', ' ', '4', '2'};

    /** Hears how much of the new APK is written. */
    public interface Progress {
        void written(long done, long all) throws IOException;
    }

    /** The APK this file is for isn't the one given, or what came out isn't the new APK. */
    public static final class MismatchException extends IOException {
        MismatchException(String message) {
            super(message);
        }
    }

    /** What's in the file before its steps. */
    public static final class Header {
        public final long oldSize;
        public final byte[] oldId;
        public final long newSize;
        public final byte[] newHash;
        final int steps;

        Header(long oldSize, byte[] oldId, long newSize, byte[] newHash, int steps) {
            this.oldSize = oldSize;
            this.oldId = oldId;
            this.newSize = newSize;
            this.newHash = newHash;
            this.steps = steps;
        }
    }

    /** The file opened up to its first step. */
    public static final class Opened {
        public final Header header;
        final DataInputStream in;

        Opened(Header header, DataInputStream in) {
            this.header = header;
            this.in = in;
        }
    }

    private UpdatePack() {
    }

    /**
     * What tells one APK from every other: SHA-256 of its signing block and its list of files,
     * which hold a checksum of everything else. That's 3 MB to read in place of 500.
     */
    public static byte[] idOf(File apk) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(apk, "r")) {
            MessageDigest digest = sha256();
            byte[] buffer = new byte[PIECE];
            file.seek(signatureStart(file));
            for (int read; (read = file.read(buffer)) > 0; ) digest.update(buffer, 0, read);
            return digest.digest();
        }
    }

    /** The first 16 characters of an id in hexadecimal, the way a release names its files. */
    public static String shortId(byte[] id) {
        StringBuilder text = new StringBuilder(16);
        for (int i = 0; i < 8; i++) {
            text.append(Character.forDigit((id[i] >> 4) & 15, 16)).append(Character.forDigit(id[i] & 15, 16));
        }
        return text.toString();
    }

    /** Where the signing block starts, or the list of files in an APK without one. */
    private static long signatureStart(RandomAccessFile file) throws IOException {
        long length = file.length();
        int tail = (int) Math.min(length, END_RECORD + LONGEST_COMMENT);
        if (tail < END_RECORD) throw new MismatchException("Not an APK");
        byte[] end = new byte[tail];
        file.seek(length - tail);
        file.readFully(end);
        long list = -1;
        for (int at = tail - END_RECORD; at >= 0; at--) {
            if (end[at] == 'P' && end[at + 1] == 'K' && end[at + 2] == 5 && end[at + 3] == 6
                    && at + END_RECORD + (end[at + 20] & 255) + ((end[at + 21] & 255) << 8) == tail) {
                list = little(end, at + 16, 4);
                break;
            }
        }
        if (list < 0 || list > length) throw new MismatchException("Not an APK");
        if (list < 32) return list;
        byte[] before = new byte[24];
        file.seek(list - 24);
        file.readFully(before);
        if (!Arrays.equals(Arrays.copyOfRange(before, 8, 24), SIGNING_BLOCK_MAGIC)) return list;
        long size = little(before, 0, 8) + 8;
        return size >= 32 && size <= list ? list - size : list;
    }

    private static long little(byte[] bytes, int at, int count) {
        long value = 0;
        for (int i = count - 1; i >= 0; i--) value = value << 8 | bytes[at + i] & 255;
        return value;
    }

    public static Opened open(InputStream raw) throws IOException {
        byte[] magic = new byte[MAGIC.length];
        new DataInputStream(raw).readFully(magic);
        if (!Arrays.equals(magic, MAGIC)) throw new MismatchException("Not a LuxTik update");
        DataInputStream in = new DataInputStream(new InflaterInputStream(raw, new java.util.zip.Inflater(), PIECE));
        long oldSize = in.readLong();
        byte[] oldId = new byte[32];
        in.readFully(oldId);
        long newSize = in.readLong();
        byte[] newHash = new byte[32];
        in.readFully(newHash);
        int steps = in.readInt();
        if (oldSize <= 0 || newSize <= 0 || steps <= 0 || steps > STEPS_AT_MOST) {
            throw new MismatchException("Damaged update");
        }
        return new Opened(new Header(oldSize, oldId, newSize, newHash, steps), in);
    }

    /**
     * Writes the new APK to {@code out}. Whatever was written is worthless when this throws, and
     * it does unless the very last byte and the SHA-256 of all of them are right.
     */
    public static void apply(File oldApk, Opened update, OutputStream out, Progress progress) throws IOException {
        Header header = update.header;
        DataInputStream in = update.in;
        if (oldApk.length() != header.oldSize || !Arrays.equals(idOf(oldApk), header.oldId)) {
            throw new MismatchException("The update is for another LuxTik");
        }
        MessageDigest digest = sha256();
        byte[] piece = new byte[PIECE];
        byte[] extra = new byte[PIECE];
        long written = 0;
        try (RandomAccessFile old = new RandomAccessFile(oldApk, "r")) {
            for (int step = 0; step < header.steps; step++) {
                int kind = in.readUnsignedByte();
                if (kind != COPY && kind != TAKE && kind != ADD) throw new MismatchException("Damaged update");
                long from = kind == TAKE ? 0 : in.readLong();
                long left = in.readLong();
                if (left < 0 || left > header.newSize - written
                        || kind != TAKE && (from < 0 || from > header.oldSize - left)) {
                    throw new MismatchException("Damaged update");
                }
                if (kind != TAKE) old.seek(from);
                while (left > 0) {
                    int now = (int) Math.min(left, piece.length);
                    if (kind == TAKE) in.readFully(piece, 0, now);
                    else old.readFully(piece, 0, now);
                    if (kind == ADD) {
                        in.readFully(extra, 0, now);
                        for (int i = 0; i < now; i++) piece[i] += extra[i];
                    }
                    digest.update(piece, 0, now);
                    out.write(piece, 0, now);
                    left -= now;
                    written += now;
                    progress.written(written, header.newSize);
                }
            }
        } catch (EOFException cut) {
            throw new MismatchException("The update is cut short");
        }
        if (written != header.newSize || !Arrays.equals(digest.digest(), header.newHash)) {
            throw new MismatchException("What came out isn't the new LuxTik");
        }
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
