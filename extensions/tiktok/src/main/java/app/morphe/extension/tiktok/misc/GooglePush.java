/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.misc;

import app.morphe.extension.shared.Logger;

/**
 * Google push in a TikTok that is signed again and runs under another name.
 *
 * <p>TikTok's servers send every notification through TikTok's own Firebase project, whose key is
 * inside the app. No other key can get those messages. Before Google hands out a push address,
 * Firebase asks for a token with that key and says which app is asking, by package and by the
 * SHA-1 of its certificate. A key can be tied to such a pair, and LuxTik has neither, so the
 * request names the pair the key was made for. The push address itself still belongs to LuxTik:
 * Play services reads the real package when it registers it, and delivers there.
 */
@SuppressWarnings("unused")
public final class GooglePush {
    /** SHA-1 of the certificate the store's TikTok is signed with (CN=musical.ly). */
    static final String STORE_CERTIFICATE = "D79F7CB8509A5E7E71C4F2AFCFB75EA8C87177CA";

    private GooglePush() {
    }

    /** What the request's X-Android-Package says in place of {@code running}. */
    public static String packageName(String running) {
        if (!BesideStoreApp.STORE_PACKAGE.equals(running)) {
            Logger.printInfo(() -> "Google push: asking for " + running + " with TikTok's own key");
        }
        return BesideStoreApp.STORE_PACKAGE;
    }

    /** What the request's X-Android-Cert says in place of {@code running}, which can be null. */
    public static String certificate(String running) {
        return STORE_CERTIFICATE;
    }
}
