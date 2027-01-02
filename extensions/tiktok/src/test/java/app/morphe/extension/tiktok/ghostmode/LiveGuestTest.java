/*
 * Copyright 2026 LuxTik contributors
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.ghostmode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.os.Looper;

import app.morphe.extension.shared.diagnostics.HookStatus;
import app.morphe.extension.shared.settings.PausedProcess;
import app.morphe.extension.tiktok.SettingsContextRule;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.settings.SettingsStatus;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

/**
 * A hidden LIVE opens whole and nobody is on its viewer list: TikTok's question about the room
 * takes the place of its enter, the room's chat has no account on it, and no enter ever goes out.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class LiveGuestTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();
    private boolean installed;

    private static final String ROOM = "7571234567890123456";
    private static final String HOST = "https://webcast.tiktokv.com";

    /** TikTok's header: two fields with no telling names, and "name: value" for text. */
    public static final class Header {
        final String a;
        final String b;

        public Header(String a, String b) {
            this.a = a;
            this.b = b;
        }

        @Override public String toString() {
            return a + ": " + b;
        }
    }

    /** TikTok's request, which can only be changed through its builder. */
    public static final class Request {
        final String url;
        final List<Header> headers;
        final String method;
        final Object body;

        Request(String url, Header... headers) {
            this(url, "POST", new FormUrlEncodedTypedOutput(), Arrays.asList(headers));
        }

        Request(String url, String method, Object body, List<Header> headers) {
            this.url = url;
            this.method = method;
            this.body = body;
            this.headers = Collections.unmodifiableList(new ArrayList<>(headers));
        }

        public String getPath() {
            String noQuery = url.contains("?") ? url.substring(0, url.indexOf('?')) : url;
            return noQuery.substring(noQuery.indexOf('/', "https://".length()));
        }

        public String getUrl() {
            return url;
        }

        public Builder newBuilder() {
            return new Builder(this);
        }
    }

    /** TikTok's form and what its builder takes for one. */
    public static class TypedOutput {
    }

    public static final class FormUrlEncodedTypedOutput extends TypedOutput {
    }

    /** Its builder, whose one list is the headers and whose one build takes nothing. */
    public static final class Builder {
        private String x;
        private String method;
        private Object body;
        public List<Header> y;

        Builder(Request from) {
            x = from.url;
            method = from.method;
            body = from.body;
            y = new LinkedList<>(from.headers);
        }

        public Request z() {
            return new Request(x, method, body, y);
        }

        public void address(String url) {
            x = url;
        }

        public void how(TypedOutput body, String method) {
            this.body = body;
            this.method = method;
        }
    }

    public static final class Interceptor {
        final Request mOriginalRequest;

        Interceptor(Request request) {
            mOriginalRequest = request;
        }
    }

    /** TikTok's LIVE chat client, by the one name it keeps. */
    public static final class Chat {
        final long room;

        Chat(long room) {
            this.room = room;
        }

        public long getRoomId() {
            return room;
        }
    }

    @Before public void setUp() {
        installed = SettingsStatus.ghostModeEnabled;
        SettingsStatus.ghostModeEnabled = true;
        Settings.GHOST_MODE.save(true);
        Settings.GHOST_HIDE_LIVE_VIEWS.save(true);
        LiveUnseen.resetForTests();
        HookStatus.clear();
    }

    @After public void tearDown() {
        PausedProcess.set(false);
        SettingsStatus.ghostModeEnabled = installed;
        Settings.GHOST_MODE.save(false);
        Settings.GHOST_HIDE_LIVE_VIEWS.save(false);
        LiveUnseen.resetForTests();
        HookStatus.clear();
    }

    private static Request signedIn(String path) {
        return signedIn(path, ROOM);
    }

    private static Request signedIn(String path, String room) {
        return new Request(HOST + path + "?room_id=" + room + "&aid=1233",
                new Header("Cookie", "sessionid=secret"), new Header("X-SS-Cookie", "sessionid=secret"),
                new Header("x-tt-token", "secret"), new Header("X-Tt-Multi-Sids", "1:secret"),
                new Header("tt-ticket-guard-client-data", "secret"), new Header("x-tt-passport-csrf-token", "secret"),
                new Header("x-tt-store-sec-uid", "secret"), new Header("User-Agent", "TikTok: 48.3.3"),
                new Header("x-tt-trace-id", "00-1"),
                new Header("response-format", "protobuf"));
    }

    private static List<String> text(Object request) {
        List<String> lines = new ArrayList<>();
        for (Header header : ((Request) request).headers) lines.add(header.toString());
        return lines;
    }

    @Test public void aHiddenRoomIsAskedAboutInsteadOfEntered() {
        for (String path : new String[] {"/webcast/room/enter/", "/webcast/room/enter/pre_cache/",
                "/webcast/room/enter/2/", "/webcast/room/enter/v2/"}) {
            Request enter = signedIn(path);
            Request sent = (Request) LiveGuest.request(enter);
            assertEquals(HOST + "/webcast/room/info/?room_id=" + ROOM + "&aid=1233&is_anchor=false&pack_level=4", sent.url);
            assertEquals("GET", sent.method);
            assertSame("nothing of the enter's form goes along", null, sent.body);
            List<String> asked = text(enter);
            asked.remove("response-format: protobuf");
            assertEquals("asked as you, in the form that has the extra part too", asked, text(sent));
            assertEquals("TikTok's own request isn't touched", HOST + path + "?room_id=" + ROOM + "&aid=1233", enter.url);
            assertEquals(10, enter.headers.size());
        }
        // TikTok puts the room in the enter's form, not in its address; then the question names it.
        assertEquals(HOST + "/webcast/room/info/?aid=1233&is_anchor=false&pack_level=4&room_id=" + ROOM,
                LiveGuest.infoUrl(new Request(HOST + "/webcast/room/enter/?aid=1233"), ROOM));
        assertEquals(HOST + "/webcast/room/info/?is_anchor=false&pack_level=4&room_id=" + ROOM,
                LiveGuest.infoUrl(new Request(HOST + "/webcast/room/enter/"), ROOM));
    }

    @Test public void anEnterThatComesInPiecesIsStillTurnedDown() {
        Request chunk = signedIn("/webcast/room/enter/chunk/");
        assertSame("its answer has another shape", chunk, LiveGuest.request(chunk));
        assertThrows(IOException.class, () -> LiveUnseen.holdEnter(new Interceptor(chunk), "call"));
        assertThrows(IllegalStateException.class, () -> LiveGuest.infoUrl(signedIn("/webcast/room/enter/"), "1&user_id=2"));
    }

    @Test public void aHiddenRoomsChatAndLeaveHaveNoAccountOnThem() {
        for (String path : new String[] {"/webcast/room/leave/", "/webcast/im/fetch/",
                "/webcast/im/fetch/history/", "/webcast/im/pre_fetch/"}) {
            Request request = signedIn(path);
            Request sent = (Request) LiveGuest.request(request);
            assertNotSame(path, request, sent);
            assertEquals(path, Arrays.asList("User-Agent: TikTok: 48.3.3", "x-tt-trace-id: 00-1",
                    "response-format: protobuf", "x-ttnet-bypass-cookie: 0"), text(sent));
            assertEquals("the address and the form stay", request.url, sent.url);
            assertSame(request.body, sent.body);
            assertEquals("POST", sent.method);
        }
    }

    @Test public void whatYouDoYourselfAndEverythingElseKeepsTheAccount() {
        for (String path : new String[] {"/webcast/room/chat/", "/webcast/gift/send/", "/webcast/room/like/", "/webcast/ranklist/online_audience/",
                "/webcast/room/info/",
                "/webcast/feed/", "/aweme/v1/feed/", "/passport/account/info/v2/"}) {
            Request request = signedIn(path);
            assertSame(path, request, LiveGuest.request(request));
        }
        assertSame(null, LiveGuest.request(null));
        Object unreadable = new Object();
        assertSame(unreadable, LiveGuest.request(unreadable));
    }

    @Test public void withTheSwitchOffOrPausedNothingChanges() {
        Request request = signedIn("/webcast/room/enter/");
        Settings.GHOST_HIDE_LIVE_VIEWS.save(false);
        assertSame(request, LiveGuest.request(request));
        assertFalse(LiveGuest.chatByRequests(new Chat(Long.parseLong(ROOM))));
        Settings.GHOST_HIDE_LIVE_VIEWS.save(true);
        PausedProcess.set(true);
        assertSame(request, LiveGuest.request(request));
    }

    @Test public void aGuestsEnterGoesOutAndTheRoomIsBuiltAndStillHidden() throws IOException {
        enterAsGuest();
        assertFalse("the chat and the host bar are TikTok's own", LiveUnseen.unbuilt(ROOM));
        assertFalse("the eye is still closed", LiveUnseen.revealed(ROOM));
        assertTrue(LiveUnseen.hiding(ROOM));
    }

    @Test public void anEnterThatWasntReplacedIsTurnedDown() {
        // Made into a call some other way than through the hook that replaces it.
        assertThrows(IOException.class, () -> LiveUnseen.holdEnter(new Interceptor(signedIn("/webcast/room/enter/")), "call"));
        // An enter whose headers can't be read isn't replaced, and doesn't go out either.
        Request odd = new Request(HOST + "/webcast/room/enter/?room_id=" + ROOM, new Header("", "no name"));
        assertSame(odd, LiveGuest.request(odd));
        assertThrows(IOException.class, () -> LiveUnseen.holdEnter(new Interceptor(odd), "call"));
        assertTrue(LiveUnseen.unbuilt(ROOM));
        // And one replaced enter vouches for itself only.
        Request guest = signedIn("/webcast/room/enter/");
        LiveGuest.request(guest);
        assertThrows(IOException.class, () -> LiveUnseen.holdEnter(new Interceptor(signedIn("/webcast/room/enter/")), "call"));
    }

    @Test public void aHiddenRoomsChatComesByRequestsAndOthersByTheConnection() throws Exception {
        Chat chat = new Chat(Long.parseLong(ROOM));
        assertTrue(LiveGuest.chatByRequests(chat));
        assertFalse(LiveGuest.chatByRequests(new Chat(0)));
        assertFalse(LiveGuest.chatByRequests(null));
        assertFalse(LiveGuest.chatByRequests(new Object()));

        enterAsGuest();
        reveal();
        assertFalse("the host sees you, so the chat is as always", LiveGuest.chatByRequests(chat));
    }

    @Test public void theEyeEntersWithTheAccountAndThatVisitLeavesWithItToo() throws Exception {
        enterAsGuest();
        assertEquals(LiveUnseen.Reveal.SENT, reveal());
        Request enter = signedIn("/webcast/room/enter/");
        assertSame(enter, LiveGuest.request(enter));
        LiveUnseen.holdEnter(new Interceptor(enter), "call");

        // The eye is closed again inside: the host still has you on the list until you leave.
        assertTrue(LiveUnseen.hideAgain(ROOM));
        Request leave = signedIn("/webcast/room/leave/");
        assertSame("the leave takes the account off the list", leave, LiveGuest.request(leave));
        // The next visit is a guest's from its first request to its last.
        enterAsGuest();
        Request next = signedIn("/webcast/room/leave/");
        assertNotSame(next, LiveGuest.request(next));
    }

    @Test public void anEnterTikTokRefusesToAGuestKeepsTheVideoOpen() throws IOException {
        enterAsGuest();
        assertTrue(LiveUnseen.keepRoom(new LiveUnseenTest.Page(ROOM), LiveUnseenTest.Leave.ENTER_FAILED));
        assertTrue("so the close button and the host's pill are drawn", LiveUnseen.unbuilt(ROOM));
    }

    @Test public void aPageThatCantEnterAgainSaysSoInsteadOfSendingTheGuestsEnterTwice() throws Exception {
        enterAsGuest();
        LiveUnseen.reentry = (page, room) -> false;
        assertEquals(LiveUnseen.Reveal.FAILED, tapEye());
    }

    private static void enterAsGuest() throws IOException {
        Request enter = signedIn("/webcast/room/enter/");
        assertNotSame(enter, LiveGuest.request(enter));
        LiveUnseen.holdEnter(new Interceptor(enter), "call");
    }

    private static LiveUnseen.Reveal reveal() throws InterruptedException {
        LiveUnseen.reentry = (page, room) -> true;
        return tapEye();
    }

    private static LiveUnseen.Reveal tapEye() throws InterruptedException {
        AtomicReference<LiveUnseen.Reveal> outcome = new AtomicReference<>();
        LiveUnseen.reveal(new LiveUnseenTest.Page(ROOM), ROOM, outcome::set);
        for (int i = 0; i < 200 && outcome.get() == null; i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (outcome.get() == null) Thread.sleep(10);
        }
        return outcome.get();
    }
}
