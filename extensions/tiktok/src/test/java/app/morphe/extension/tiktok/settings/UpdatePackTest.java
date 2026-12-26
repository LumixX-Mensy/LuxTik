/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** The small update's file, put together the way scripts/luxtik-update.py writes it. */
public class UpdatePackTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    /** Writes an update's steps. */
    static final class Writer {
        private final ByteArrayOutputStream steps = new ByteArrayOutputStream();
        private final DataOutputStream out = new DataOutputStream(steps);
        private int count;

        Writer copy(long from, long length) throws IOException {
            out.writeByte(UpdatePack.COPY);
            out.writeLong(from);
            out.writeLong(length);
            count++;
            return this;
        }

        Writer take(byte[] bytes) throws IOException {
            out.writeByte(UpdatePack.TAKE);
            out.writeLong(bytes.length);
            out.write(bytes);
            count++;
            return this;
        }

        Writer add(long from, byte[] difference) throws IOException {
            out.writeByte(UpdatePack.ADD);
            out.writeLong(from);
            out.writeLong(difference.length);
            out.write(difference);
            count++;
            return this;
        }

        byte[] finish(File old, byte[] wanted) throws IOException {
            ByteArrayOutputStream file = new ByteArrayOutputStream();
            file.write(UpdatePack.MAGIC);
            try (DataOutputStream packed = new DataOutputStream(new DeflaterOutputStream(file))) {
                packed.writeLong(old.length());
                packed.write(UpdatePack.idOf(old));
                packed.writeLong(wanted.length);
                packed.write(UpdatePack.sha256().digest(wanted));
                packed.writeInt(count);
                packed.write(steps.toByteArray());
            }
            return file.toByteArray();
        }
    }

    static File apk(File at, String... contents) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(at))) {
            for (int i = 0; i < contents.length; i++) {
                zip.putNextEntry(new ZipEntry("classes" + i + ".dex"));
                zip.write(contents[i].getBytes("UTF-8"));
                zip.closeEntry();
            }
        }
        return at;
    }

    private static byte[] apply(File old, byte[] update) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        long[] last = new long[1];
        UpdatePack.apply(old, UpdatePack.open(new ByteArrayInputStream(update)), out, (done, all) -> last[0] = done);
        assertEquals(out.size(), last[0]);
        return out.toByteArray();
    }

    @Test public void theNewApkComesOutByteForByte() throws IOException {
        File old = apk(folder.newFile("old.apk"), "one", "two", "three");
        byte[] before = Files.readAllBytes(old.toPath());
        byte[] fresh = new byte[700_000];
        new Random(4).nextBytes(fresh);
        byte[] shifted = new byte[30];
        Arrays.fill(shifted, (byte) -3);
        byte[] wanted = new byte[20 + fresh.length + 30];
        System.arraycopy(before, 5, wanted, 0, 20);
        System.arraycopy(fresh, 0, wanted, 20, fresh.length);
        for (int i = 0; i < 30; i++) wanted[20 + fresh.length + i] = (byte) (before[40 + i] - 3);

        byte[] update = new Writer().copy(5, 20).take(fresh).add(40, shifted).finish(old, wanted);
        assertArrayEquals(wanted, apply(old, update));
    }

    @Test public void anotherApkIsRefusedBeforeAnythingIsWritten() throws IOException {
        File old = apk(folder.newFile("old.apk"), "one", "two");
        File other = apk(folder.newFile("other.apk"), "one", "twO");
        assertEquals("the same size, or this proves less", old.length(), other.length());
        assertNotEquals(UpdatePack.shortId(UpdatePack.idOf(old)), UpdatePack.shortId(UpdatePack.idOf(other)));
        byte[] update = new Writer().copy(0, 10).finish(old, Arrays.copyOf(Files.readAllBytes(old.toPath()), 10));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThrows(UpdatePack.MismatchException.class, () -> UpdatePack.apply(other,
                UpdatePack.open(new ByteArrayInputStream(update)), out, (done, all) -> { }));
        assertEquals(0, out.size());
    }

    @Test public void damagedUpdatesAreRefused() throws IOException {
        File old = apk(folder.newFile("old.apk"), "one", "two");
        byte[] ten = Arrays.copyOf(Files.readAllBytes(old.toPath()), 10);
        assertThrows("not the bytes promised", UpdatePack.MismatchException.class,
                () -> apply(old, new Writer().copy(1, 10).finish(old, ten)));
        assertThrows("too short", UpdatePack.MismatchException.class,
                () -> apply(old, new Writer().copy(0, 9).finish(old, ten)));
        assertThrows("too long", UpdatePack.MismatchException.class,
                () -> apply(old, new Writer().copy(0, 11).finish(old, ten)));
        assertThrows("past the end of the old APK", UpdatePack.MismatchException.class,
                () -> apply(old, new Writer().copy(old.length() - 5, 10).finish(old, ten)));
        assertThrows("from before its start", UpdatePack.MismatchException.class,
                () -> apply(old, new Writer().copy(-1, 10).finish(old, ten)));
        byte[] whole = new Writer().take(ten).finish(old, ten);
        assertThrows("cut short", IOException.class, () -> apply(old, Arrays.copyOf(whole, whole.length - 25)));
        assertThrows("some other file", IOException.class, () -> apply(old, new byte[200]));
    }

    @Test public void aFileThatIsNoApkHasNoId() throws IOException {
        File nothing = folder.newFile("empty");
        assertThrows(IOException.class, () -> UpdatePack.idOf(nothing));
        Files.write(nothing.toPath(), new byte[5000]);
        assertThrows(IOException.class, () -> UpdatePack.idOf(nothing));
    }
}
