package org.tortodrone.server.network;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.tortodrone.account.Passwords;
import org.tortodrone.character.CharacterStore;
import org.tortodrone.core.character.Knight;
import org.tortodrone.protocol.SessionCodec;
import org.tortodrone.protocol.SessionDecoder;
import org.tortodrone.resources.ContentManager;
import org.tortodrone.storage.Database;
import org.tortodrone.world.SceneRegistry;

/**
 * The Haven training-hall portal must keep its pending destination once the destination
 * assigns the automatic public training group.
 *
 * <p>The assignment changes the party identity during the travel. The party announcement saw
 * that change with a pending portal and treated it as the knight losing the party seat, so the
 * safe party exit replaced the pending training destination with Haven and the client's own
 * scene move was refused with "Finish the current portal journey first" (the portal appeared to
 * teleport the player back to Haven).
 */
public final class TrainingPortalSessionTest {
    private static final Map<String, Short> RECEIVERS = Map.of(SceneRegistry.ZONE_RECEIVER, (short) 0);

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var registry = SceneRegistry.create(content);
        var previous = SceneRegistry.system();
        SceneRegistry.install(registry);
        Path home = Files.createTempDirectory("tortodrone-training-portal-");
        try {
            var db = new Database(home, true);
            int account = db.create("PortalOwner", new Passwords.Protection(new byte[16], new byte[32]), false);
            var characters = new CharacterStore(db, account, "PortalOwner", content.items());
            var knight = characters.create(new Knight(
                    0,
                    "Portal-Knight",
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
                    var world = new WorldSession(
                            socket,
                            characters,
                            output,
                            new SessionCodec(content.items()),
                            1701,
                            1,
                            m -> {},
                            registry)) {
                world.select(knight.name(), RECEIVERS);
                world.subscribe((short) 1);
                world.entered();
                int havenParty = world.announcedPartyOid();
                check(havenParty != 0, "Haven announces the solo party before the portal");
                var portal = registry.entry().map().portals().triggers().stream()
                        .filter(trigger -> trigger.destination() == 294)
                        .findFirst()
                        .orElseThrow();
                synchronized (world) {
                    world.forcePortal(portal);
                }
                // The destination assigns the automatic group and publishes it from the delivery
                // thread; wait for that announcement before the client answers the forceScene.
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (world.partyOid() == havenParty && System.nanoTime() < deadline) Thread.sleep(10);
                check(world.partyOid() != havenParty, "the training portal assigns the automatic group");
                check(
                        world.pendingPortalMap() == 294
                                && world.pendingPortalDestination().map().id() == 294,
                        "the training group assignment keeps the pending training destination");
                socket.clear();
                world.invocation(new SessionDecoder.Invocation(
                        SessionCodec.INVOCATION_OID,
                        SessionCodec.SCENE_SERVICE,
                        1,
                        List.of(
                                294,
                                0,
                                new SessionDecoder.Listener(
                                        "com.threerings.whirled.data.SceneMarshaller$SceneMoveMarshaller",
                                        (short) 7))));
                socket.awaitText("InvocationResponseEvent");
                check(
                        !socket.text().contains("Finish the current portal journey first"),
                        "the client's training scene move is not refused while the portal is pending");
                check(
                        world.currentScene().map().id() == 294 && !world.sceneTravelPending(),
                        "the training-hall portal installs scene 294 instead of returning to Haven");
            }
        } finally {
            SceneRegistry.install(previous);
            try (var files = Files.walk(home)) {
                for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
        System.out.println(
                "PASS: the Haven training-hall portal keeps its destination through the training group assignment");
    }

    private static final class RecordingSocket extends Socket {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        @Override
        public OutputStream getOutputStream() {
            return bytes;
        }

        synchronized String text() {
            return bytes.toString(StandardCharsets.ISO_8859_1);
        }

        boolean awaitText(String text) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!this.text().contains(text) && System.nanoTime() < deadline) Thread.sleep(10);
            return this.text().contains(text);
        }

        synchronized void clear() {
            bytes.reset();
        }
    }
}
