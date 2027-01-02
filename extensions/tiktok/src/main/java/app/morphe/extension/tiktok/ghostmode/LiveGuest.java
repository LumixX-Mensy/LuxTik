/*
 * Copyright 2026 LuxTik contributors
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.ghostmode;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.diagnostics.DiagnosticCategory;
import app.morphe.extension.shared.diagnostics.HookStatus;
import app.morphe.extension.tiktok.blockauthor.Reflect;
import app.morphe.extension.tiktok.follow.FollowDiagnostics;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Watches a hidden LIVE without entering it. TikTok's room enter is what puts you on the host's viewer
 * list, and its answer is what builds the chat, the host bar and the viewer count. TikTok lets
 * nobody enter without an account ("User doesn't login"). So while a room is hidden no enter goes
 * out at all: TikTok's question about the room takes its place ({@link #ROOM_INFO}), which answers
 * with the same room and enters nobody. It is asked as you, since TikTok hides a LIVE with an age
 * limit from a guest and can't tell a guest whether you follow the host. On a phone, LIVEs opened
 * this way with two to eight people in them never had the account on their list of viewers.
 *
 * <p>The chat is asked for over and over while you watch, so it, and the leave of a room nobody
 * entered, have no account on them: no cookies and no sign-in token. The chat's constant connection signs in by itself, below the
 * app's requests, so a hidden room's chat comes by ordinary requests instead
 * ({@link #chatByRequests}), which TikTok does too where that connection is blocked.
 *
 * <p>What you do yourself, a comment or a gift, keeps your account, or it couldn't be sent. So
 * does the list of viewers, which TikTok shows to nobody without one: reading it enters nobody.
 *
 * <p>Fails closed: an enter that couldn't be replaced isn't let through as it was.
 * {@link LiveUnseen#holdEnter} turns it down, and the room shows only the video.
 */
public final class LiveGuest {
    /** The hook that keeps the account out of a room, by its name in the diagnostics. */
    static final String AS_GUEST = "live room as a guest";
    /** TikTok's own way to send a request with no cookies, read by its network library. */
    static final String NO_COOKIES = "x-ttnet-bypass-cookie";
    /** TikTok's own question about a room, which its feed and its host's page ask too. */
    static final String ROOM_INFO = "/webcast/room/info/";
    /** The enters whose answer is one whole room; the one that comes in pieces stays held. */
    private static final Pattern WHOLE_ENTER =
            Pattern.compile("/webcast/room/enter/(?:pre_cache/|v?\\d+/)?(?=$|\\?)");
    /** Asks for the answer in protobuf. Without it TikTok answers in JSON, with an extra part the page reads. */
    private static final String ANSWER_FORMAT = "response-format";
    /** How many rooms and enters are remembered; the oldest goes first. */
    private static final int LIMIT = 32;

    /** What TikTok sends about a room by itself when you open it, watch it and go. */
    private static final String[] WATCHING = {
            LiveUnseen.ENTER_PATH,
            "/webcast/room/leave/",
            "/webcast/im/fetch/",
            "/webcast/im/pre_fetch/",
    };

    /** The headers that say who is asking, in lower case. */
    private static final String[] ACCOUNT_HEADERS = {
            "cookie", "x-ss-cookie", "x-tt-token", "x-tt-multi-sids", "x-tt-dm-status",
            "x-tt-store-sec-uid", "tt-ticket-guard-", "x-tt-passport-", "passport-sdk-", "authorization",
            NO_COOKIES,
    };

    /** Enters with a question going out in their place, by the request TikTok made, until it's sent. */
    private static final Map<Object, Boolean> GUESTS = Collections.synchronizedMap(new Recent<>());
    /** Rooms the account itself entered last, whose leave has to be the account's too. */
    private static final Map<String, Boolean> ACCOUNT_IN = Collections.synchronizedMap(new Recent<>());
    private static volatile boolean logged;

    private static final class Recent<K> extends LinkedHashMap<K, Boolean> {
        @Override
        protected boolean removeEldestEntry(Map.Entry<K, Boolean> eldest) {
            return size() > LIMIT;
        }
    }

    private LiveGuest() {
    }

    /**
     * Called by TikTok's network interceptor with each request it is about to turn into a call.
     * Returns the question about the room for the enter of a hidden one, a copy with no account on it
     * for that room's chat and leave, and the request as it is for everything else.
     */
    public static Object request(Object request) {
        if (request == null || !LiveUnseen.enabled()) return request;
        try {
            Object path = Reflect.required(request, "getPath", LiveUnseen.HOOK_FAMILY);
            if (!(path instanceof String) || !watching((String) path)) return request;
            String room = FollowDiagnostics.liveRoomIdOf(request);
            if (room == null || LiveUnseen.revealed(room) || LiveUnseen.excluded(request, room)) return request;
            boolean enter = LiveUnseen.isEnter((String) path);
            if (!enter && ACCOUNT_IN.containsKey(room)) {
                // The eye was closed after the host saw you: that visit is still the account's.
                if (isLeave((String) path)) ACCOUNT_IN.remove(room);
                return request;
            }
            Object guest = enter ? question(request, infoUrl(request, room)) : withoutAccount(request);
            if (enter) GUESTS.put(request, Boolean.TRUE);
            HookStatus.bound(LiveUnseen.HOOK_FAMILY, AS_GUEST);
            if (!logged) {
                logged = true;
                Logger.diagnosticInfo(DiagnosticCategory.OTHER, "GhostMode",
                        () -> "Ghost mode asks about a hidden LIVE instead of entering it");
            }
            return guest;
        } catch (Throwable unreadable) {
            HookStatus.threw(LiveUnseen.HOOK_FAMILY, AS_GUEST, unreadable);
            return request;
        }
    }

    /** The address of TikTok's question about {@code room}, made from an enter's own. */
    static String infoUrl(Object request, String room) {
        String url = (String) Reflect.required(request, "getUrl", LiveUnseen.HOOK_FAMILY);
        Matcher enter = WHOLE_ENTER.matcher(url);
        if (!enter.find()) throw new IllegalStateException("an enter of another shape");
        if (!room.matches("\\d+")) throw new IllegalStateException("not a room id");
        StringBuilder info = new StringBuilder(enter.replaceFirst(ROOM_INFO));
        info.append(info.indexOf("?") < 0 ? '?' : '&').append("is_anchor=false&pack_level=4");
        if (!url.contains("?room_id=") && !url.contains("&room_id=")) info.append("&room_id=").append(room);
        return info.toString();
    }

    /** Whether this enter was replaced with a question. Asked once, right before it is sent. */
    static boolean entersAsGuest(Object request) {
        return request != null && GUESTS.remove(request) != null;
    }

    /** Records whose visit {@code room} is, from the enter that just went out for it. */
    static void entered(String room, boolean account) {
        if (room == null) return;
        if (account) ACCOUNT_IN.put(room, Boolean.TRUE);
        else ACCOUNT_IN.remove(room);
    }

    /**
     * Called by TikTok's LIVE chat client before it opens its constant connection, with itself.
     * True for a hidden room, whose chat then comes by ordinary requests, which go out as a guest.
     */
    public static boolean chatByRequests(Object client) {
        if (client == null || !LiveUnseen.enabled()) return false;
        try {
            Object id = Reflect.required(client, "getRoomId", LiveUnseen.HOOK_FAMILY);
            if (!(id instanceof Long) || (Long) id == 0) return false;
            String room = String.valueOf(id);
            return !LiveUnseen.revealed(room) && !ACCOUNT_IN.containsKey(room)
                    && !LiveUnseen.hostExcluded(room);
        } catch (Throwable unreadable) {
            HookStatus.threw(LiveUnseen.HOOK_FAMILY, AS_GUEST, unreadable);
            return false;
        }
    }

    static boolean watching(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        for (String watched : WATCHING) {
            if (lower.contains(watched)) return true;
        }
        return false;
    }

    private static boolean isLeave(String path) {
        return path.toLowerCase(Locale.ROOT).contains("/webcast/room/leave/");
    }

    static boolean namesAccount(String header) {
        String lower = header.trim().toLowerCase(Locale.ROOT);
        for (String known : ACCOUNT_HEADERS) {
            if (known.endsWith("-") ? lower.startsWith(known) : lower.equals(known)) return true;
        }
        return false;
    }

    /**
     * A copy of {@code request} with the account's headers gone and TikTok's own "no cookies" one
     * added. Throws when any of it can't be done, so nothing goes out half signed in.
     */
    static Object withoutAccount(Object request) throws Exception {
        Object builder = Reflect.required(request, "newBuilder", LiveUnseen.HOOK_FAMILY);
        List<Object> headers = headersOf(builder);
        Class<?> type = null;
        for (Iterator<Object> each = headers.iterator(); each.hasNext(); ) {
            Object header = each.next();
            if (header == null) continue;
            type = header.getClass();
            if (namesAccount(nameOf(header))) each.remove();
        }
        if (type == null) throw new IllegalStateException("no headers to go by");
        Constructor<?> make = type.getDeclaredConstructor(String.class, String.class);
        make.setAccessible(true);
        headers.add(make.newInstance(NO_COOKIES, "0"));
        return build(builder, request);
    }

    /**
     * A plain question to {@code url} made from an enter: nothing of the enter's form goes along.
     * Throws when it can't be made, so the enter is turned down instead.
     */
    static Object question(Object enter, String url) throws Exception {
        Object builder = Reflect.required(enter, "newBuilder", LiveUnseen.HOOK_FAMILY);
        for (Iterator<Object> each = headersOf(builder).iterator(); each.hasNext(); ) {
            Object header = each.next();
            if (header != null && ANSWER_FORMAT.equalsIgnoreCase(nameOf(header))) each.remove();
        }
        ask(builder, url);
        Object question = build(builder, enter);
        if (!url.equals(Reflect.required(question, "getUrl", LiveUnseen.HOOK_FAMILY))) {
            throw new IllegalStateException("the request kept its address");
        }
        return question;
    }

    /** The builder's one list, which is its headers. */
    @SuppressWarnings("unchecked")
    private static List<Object> headersOf(Object builder) throws Exception {
        if (builder == null) throw new IllegalStateException("no request builder");
        List<Object> headers = null;
        for (Field field : builder.getClass().getDeclaredFields()) {
            if (!List.class.isAssignableFrom(field.getType())) continue;
            if (headers != null) throw new IllegalStateException("more than one list in the request builder");
            field.setAccessible(true);
            headers = (List<Object>) field.get(builder);
            if (headers == null) break;
        }
        if (headers == null) throw new IllegalStateException("no headers in the request builder");
        return headers;
    }

    /** A header writes itself as "name: value"; its fields have no names to go by. */
    private static String nameOf(Object header) {
        String line = header.toString();
        int colon = line.indexOf(':');
        if (colon <= 0) throw new IllegalStateException("unreadable header");
        return line.substring(0, colon).trim();
    }

    private static Object build(Object builder, Object like) throws Exception {
        for (Method build : builder.getClass().getDeclaredMethods()) {
            if (build.getParameterTypes().length != 0 || build.getReturnType() != like.getClass()) continue;
            build.setAccessible(true);
            Object built = build.invoke(builder);
            if (built != null) return built;
        }
        throw new IllegalStateException("the request builder builds nothing");
    }

    /** Turns the builder's request into a plain question to {@code url}, with no form to send. */
    private static void ask(Object builder, String url) throws Exception {
        Method address = null;
        Method body = null;
        for (Method setter : builder.getClass().getDeclaredMethods()) {
            Class<?>[] takes = setter.getParameterTypes();
            if (setter.getReturnType() != void.class || takes.length == 0 || takes[takes.length - 1] != String.class) continue;
            if (takes.length == 1) {
                if (address != null) throw new IllegalStateException("more than one address setter");
                address = setter;
            } else if (takes.length == 2 && takes[0].getSimpleName().equals("TypedOutput")) {
                body = setter;
            }
        }
        if (address == null || body == null) throw new IllegalStateException("the request builder moved");
        address.setAccessible(true);
        body.setAccessible(true);
        body.invoke(builder, null, "GET");
        address.invoke(builder, url);
    }

    static void resetForTests() {
        GUESTS.clear();
        ACCOUNT_IN.clear();
        logged = false;
    }
}
