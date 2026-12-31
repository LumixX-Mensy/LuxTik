/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.inbox;

import java.lang.reflect.Field;

import app.morphe.extension.shared.Logger;

/**
 * LuxTik: brings an ended streak back by calling TikTok's own "compensation" API, the very call
 * TikTok itself makes when you open the chat of a streak that has just ended
 * ({@code StreakSingleCompensationTrigger}). So no window and no tap: the streak comes back on its
 * own, and TikTok still counts it against the few restores it gives a month.
 *
 * <p>The call, as TikTok makes it:
 * <pre>X.071B.LJIIIIZZ().LJ(StreakCompensationApi.class, "/tiktok/v1/im/streaks/compensation")
 *         .streakCompensation(0, conversationId).execute()</pre>
 * and the response carries a {@code status_code}, 0 when the streak is back.
 */
public final class StreakCompensation {
    /** The whole call, swapped out in tests. */
    public interface Api {
        boolean restore(String conversationId) throws ReflectiveOperationException;
    }

    private static final String API = "com.ss.android.ugc.aweme.im.streak.impl.api.StreakCompensationApi";
    private static final String PATH = "/tiktok/v1/im/streaks/compensation";

    /** TikTok's retrofit provider and its factory, and the response types, by their obfuscated names. */
    private static final String PROVIDER = "X.071B";
    private static final String FACTORY = "X.09dj";
    private static final String CALL = "X.05Gf";

    static volatile Api api = StreakCompensation::call;

    private StreakCompensation() {}

    /** True once TikTok says the streak is back. Runs a network call, so never on the main thread. */
    public static boolean restore(String conversationId) {
        if (conversationId == null || conversationId.isEmpty()) return false;
        try {
            return api.restore(conversationId);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            Logger.printException(() -> "Auto streak: could not bring a streak back", failure);
            return false;
        }
    }

    private static boolean call(String conversationId) throws ReflectiveOperationException {
        Class<?> apiClass = Class.forName(API);
        Object factory = Class.forName(PROVIDER).getMethod("LJIIIIZZ").invoke(null);
        if (factory == null) return false;
        Object service = Class.forName(FACTORY).getMethod("LJ", Class.class, String.class)
                .invoke(factory, apiClass, PATH);
        Object request = apiClass.getMethod("streakCompensation", int.class, String.class).invoke(service, 0, conversationId);
        Object response = Class.forName(CALL).getMethod("execute").invoke(request);
        Object body = response == null ? null : field(response, "LIZIZ");
        Integer status = body == null ? null : (Integer) field(body, "statusCode");
        Logger.printInfo(() -> "Auto streak: compensation status " + status + " for a streak");
        return status != null && status == 0;
    }

    /** A field by name, whether TikTok left it public or not. */
    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Field field;
        try {
            field = owner.getClass().getField(name);
        } catch (NoSuchFieldException notPublic) {
            field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
        }
        return field.get(owner);
    }
}
