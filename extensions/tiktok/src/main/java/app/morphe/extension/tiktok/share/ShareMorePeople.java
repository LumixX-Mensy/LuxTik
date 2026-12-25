/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.share;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.diagnostics.HookStatus;
import app.morphe.extension.tiktok.settings.Settings;

/**
 * Raises how many people a post can go to in one share. TikTok stops at 10 unless its server says
 * otherwise, and counts them only in the app. It reads the number as it starts, so the switch asks
 * for a restart. A limit that is already higher stays.
 */
@SuppressWarnings("unused")
public final class ShareMorePeople {
    private static final String HOOK_FAMILY = "share with more people";

    /** High enough for a circle of friends, and no more: TikTok can hold back accounts that send in bulk. */
    static final int LIFTED_LIMIT = 50;

    private ShareMorePeople() {
    }

    public static int limit(int limit) {
        if (limit >= LIFTED_LIMIT) return limit;
        try {
            if (Utils.getContext() == null || !Settings.SHARE_MORE_PEOPLE.get()) return limit;
            HookStatus.bound(HOOK_FAMILY, "raised the limit from " + limit);
            return LIFTED_LIMIT;
        } catch (Exception ex) {
            Logger.printDebug(() -> "[ShareMorePeople] left the limit at " + limit, ex);
            return limit;
        }
    }
}
