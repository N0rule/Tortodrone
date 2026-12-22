import com.threerings.presents.dobj.*;
import com.threerings.presents.net.*;
import com.threerings.projectx.data.*;
import com.threerings.projectx.social.data.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.protocol.*;
import org.tortodrone.resources.SceneCatalog;
import org.tortodrone.world.*;

/** Read-only stock marshaller and friend-presence oracle; no sockets or preferences. */
public final class SocialCompatibility {
    private static final class Dispatch extends com.threerings.presents.client.x {
        InvocationRequestEvent request;

        @Override
        public void a(int oid, int code, int method, Object[] args, Transport transport) {
            request = new InvocationRequestEvent(oid, code, method, args);
        }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("com.threerings.io.enumPolicy", "ORDINAL");
        var dispatch = new Dispatch();
        var service = new SocialMarshaller();
        service.a(3, 12, dispatch);
        service.q(new com.threerings.util.Name("Bob"), (com.threerings.presents.client.A.a) null);
        Harness.check(method(dispatch) == 3, "native join is method 3");
        service.p(new com.threerings.util.Name("Bob"), (com.threerings.presents.client.A.a) null);
        Harness.check(method(dispatch) == 8, "native removal is method 8");
        var scenes = new SceneRegistry(SceneCatalog.load(Path.of("content/maps")));
        var scene = scenes.entry();
        var codec = new SessionCodec();
        var bytes = new ByteArrayOutputStream();
        Harness.append(bytes, HandshakeCodec.response((short) 1, "0123456789abcdef0123456789abcdef"));
        Harness.append(bytes, HandshakeCodec.authenticationResponse((short) 2, true, "synthetic", "Alice"));
        Harness.append(bytes, codec.sceneLocation(1002, scene));
        Harness.append(
                bytes,
                codec.friends(
                        1002,
                        List.of(),
                        List.of(new SessionCodec.FriendView(
                                2, "Bob", 257, "~Haven", 0, scene.map().zone(), scene.oid() + 1))));
        var in = new com.threerings.io.v(new ByteArrayInputStream(bytes.toByteArray()));
        in.qt();
        in.qt();
        var player = new PlayerObject();
        player.friends = new DSet<>();
        apply(in, player);
        apply(in, player);
        if (player.instanceId != scene.instanceId()
                || player.zoneId != scene.map().zone()) throw new AssertionError("native current Town instance/zone");
        var friend = player.friends.iterator().next();
        var where = (Whereabouts.Online) friend.whereabouts;
        if (where.instanceId != scene.oid() + 1
                || where.zoneId != scene.map().zone()
                || !where.a(player, new ServerObject(), System.currentTimeMillis(), false))
            throw new AssertionError("native friend Join UI is enabled");
        if (in.available() != 0) throw new AssertionError("trailing fields");
        System.out.println("PASS: stock Social join/remove IDs, friend whereabouts and native joinability predicate");
    }

    private static int method(Dispatch dispatch) throws Exception {
        var bytes = new ByteArrayOutputStream();
        var writer = new com.threerings.io.w(bytes);
        writer.bi(new ForwardEventRequest(dispatch.request));
        writer.flush();
        var decoded = (SessionDecoder.Invocation)
                new HandshakeCodec().sessionRequest(bytes.toByteArray()).event();
        if (decoded.service() != 12 || !decoded.arguments().getFirst().equals("Bob"))
            throw new AssertionError("native social arguments");
        return decoded.method();
    }

    private static void apply(com.threerings.io.v in, DObject player) throws Exception {
        var event = (CompoundEvent) ((EventNotification) in.qt()).yB();
        for (var child : event.xW()) child.b(player);
    }
}
