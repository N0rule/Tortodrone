package org.tortodrone.server.network;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.account.Passwords;
import org.tortodrone.character.CharacterStore;
import org.tortodrone.core.character.Knight;
import org.tortodrone.protocol.SessionCodec;
import org.tortodrone.protocol.SessionDecoder;
import org.tortodrone.resources.ContentManager;
import org.tortodrone.storage.Database;
import org.tortodrone.world.SceneRegistry;

/**
 * The native "For You Today:" list answers with one GO_TO_TOWN row, encoded in
 * {@code LoginFocusRow}'s declared field order. Layout verified against the stock client's own
 * serializer: text (boolean + UTF), icon (boolean), iconColors (short), kind (class code + byte
 * ordinal), argument (boolean), join (short).
 */
public final class LoginFocusRowSessionTest {
    private static final Map<String, Short> RECEIVERS = Map.of(SceneRegistry.ZONE_RECEIVER, (short) 0);

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var registry = SceneRegistry.create(content);
        var previous = SceneRegistry.system();
        SceneRegistry.install(registry);
        Path home = Files.createTempDirectory("tortodrone-login-focus-");
        try {
            var db = new Database(home, true);
            int account = db.create("FocusOwner", new Passwords.Protection(new byte[16], new byte[32]), false);
            var characters = new CharacterStore(db, account, "FocusOwner", content.items());
            var knight = characters.create(new Knight(
                    0,
                    "Focus-Knight",
                    "Gear/Helm/Spiral Sallet (Blue)",
                    "Gear/Armor/Spiral Culet (Blue)",
                    null,
                    null,
                    "Blue",
                    1,
                    2,
                    0,
                    0));
            var socket = new RecordingSocket();
            try (var output = new SessionOutput(socket);
                    var session = new WorldSession(
                            socket,
                            characters,
                            output,
                            new SessionCodec(content.items()),
                            1501,
                            1,
                            message -> {},
                            registry)) {
                session.select(knight.name(), RECEIVERS);
                enter(session, registry, 1);
                check(
                        indexOf(socket.bytes(), ascii("LoginFocusRow")) < 0,
                        "login publishes no focus row before the Uplink asks for one");
                session.townInvocation(focusRequest(7, 3));
                // The output writer is its own thread, so the answer has to be awaited.
                byte[] bytes = await(socket, ascii("[Lcom.threerings.projectx.mission.data.LoginFocusRow;"));
                check(
                        contains(bytes, ascii("[Lcom.threerings.projectx.mission.data.LoginFocusRow;")),
                        "method 7 answers a streamed LoginFocusRow array");
                int rowName = indexOf(bytes, ascii("com.threerings.projectx.mission.data.LoginFocusRow"));
                // The first hit is inside the array's own "[L...;" name; the element writes it again.
                int rowAt = indexOf(bytes, ascii("com.threerings.projectx.mission.data.LoginFocusRow"), rowName + 1);
                check(rowAt > rowName, "the array carries one decoded row class");
                int afterRow = rowAt + "com.threerings.projectx.mission.data.LoginFocusRow".length();
                check(
                        contains(
                                bytes,
                                afterRow,
                                concat(
                                        new byte[] {1, 0, 15},
                                        ascii("m.login_welcome"),
                                        // the stock guide's own icon for this row, then no colorizations
                                        new byte[] {1, 0, 30},
                                        ascii("ui/minimap/newconversation.png"))),
                        "the row carries the stock GO_TO_TOWN text key and its stock icon");
                int kindAt = indexOf(bytes, ascii("com.threerings.projectx.mission.data.LoginFocusRow$Kind"));
                int afterKind = kindAt + "com.threerings.projectx.mission.data.LoginFocusRow$Kind".length();
                check(kindAt > afterRow, "the row's kind follows the text and icon fields");
                check(
                        contains(bytes, afterKind, new byte[] {2, 0, 0, 0}),
                        "kind is GO_TO_TOWN's ordinal, then a null argument and join");
                session.townInvocation(focusRequest(8, 4));
                byte[] operations = await(socket, ascii("[Lcom.threerings.projectx.operation.data.OperationInfo;"));
                check(
                        contains(operations, ascii("[Lcom.threerings.projectx.operation.data.OperationInfo;")),
                        "method 8 still answers its own empty operation list");
            }
        } finally {
            SceneRegistry.install(previous);
            try (var files = Files.walk(home)) {
                for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
        System.out.println("PASS: the mission service's login focus list carries one natively encoded GO_TO_TOWN row");
    }

    private static SessionDecoder.Invocation focusRequest(int method, int request) {
        return new SessionDecoder.Invocation(
                SessionCodec.INVOCATION_OID,
                SessionCodec.MISSION_SERVICE,
                method,
                List.of(new SessionDecoder.Listener(
                        "com.threerings.presents.data.InvocationMarshaller$ResultMarshaller", (short) request)));
    }

    private static void enter(WorldSession world, SceneRegistry registry, int sceneId) throws Exception {
        var map = registry.catalog().scene(sceneId);
        world.invocation(new SessionDecoder.Invocation(
                3,
                5,
                1,
                List.of(
                        map.zone(),
                        map.id(),
                        map.version(),
                        new SessionDecoder.Listener(
                                "com.threerings.whirled.zone.data.ZoneMarshaller$ZoneMoveMarshaller", (short) 1))));
        world.subscribe((short) 2);
        world.entered();
    }

    /** The output queue drains on its own thread; wait for the frame instead of assuming order. */
    private static byte[] await(RecordingSocket socket, byte[] needle) throws InterruptedException {
        long deadline = System.nanoTime() + 2_000_000_000L;
        while (indexOf(socket.bytes(), needle) < 0 && System.nanoTime() < deadline) Thread.sleep(5);
        return socket.bytes();
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] concat(byte[]... parts) {
        var out = new ByteArrayOutputStream();
        for (var part : parts) out.writeBytes(part);
        return out.toByteArray();
    }

    private static int indexOf(byte[] bytes, byte[] needle) {
        return indexOf(bytes, needle, 0);
    }

    private static int indexOf(byte[] bytes, byte[] needle, int from) {
        outer:
        for (int i = Math.max(from, 0); i <= bytes.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) if (bytes[i + j] != needle[j]) continue outer;
            return i;
        }
        return -1;
    }

    private static boolean contains(byte[] bytes, byte[] needle) {
        return indexOf(bytes, needle) >= 0;
    }

    private static boolean contains(byte[] bytes, int from, byte[] needle) {
        return indexOf(bytes, needle, from) >= 0;
    }

    private static final class RecordingSocket extends Socket {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        @Override
        public OutputStream getOutputStream() {
            return bytes;
        }

        byte[] bytes() {
            return bytes.toByteArray();
        }
    }
}
