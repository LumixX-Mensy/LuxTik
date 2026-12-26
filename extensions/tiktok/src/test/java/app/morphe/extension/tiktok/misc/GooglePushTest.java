/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The pair TikTok's Firebase key was made for, whatever LuxTik is called and signed with. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class GooglePushTest {
    @Test public void theTokenRequestNamesTheStoreApp() {
        assertEquals("com.zhiliaoapp.musically", GooglePush.packageName("com.zhiliaoapp.musically.luxtik"));
        assertEquals("com.zhiliaoapp.musically", GooglePush.packageName("com.zhiliaoapp.musically"));
        assertEquals(GooglePush.STORE_CERTIFICATE, GooglePush.certificate("ABCD"));
        assertEquals(GooglePush.STORE_CERTIFICATE, GooglePush.certificate(null));
        // Firebase writes it as 20 bytes in capital hexadecimal letters.
        assertTrue(GooglePush.STORE_CERTIFICATE.matches("[0-9A-F]{40}"));
    }
}
