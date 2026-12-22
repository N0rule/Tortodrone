import com.threerings.presents.dobj.*;
import com.threerings.presents.net.*;
import com.threerings.projectx.config.*;
import com.threerings.projectx.data.*;
import java.io.*;
import java.util.*;
import org.tortodrone.core.character.KnightObjective;
import org.tortodrone.protocol.*;

/** Stock Objective/ObjectiveConfig/Persistence reader, repeated mappings and native set application. */
public final class ObjectiveCompatibility {
    public static void main(String[] args) throws Exception {
        System.setProperty("com.threerings.io.enumPolicy", "ORDINAL");
        var bytes = new ByteArrayOutputStream();
        var codec = new SessionCodec();
        Harness.append(bytes, HandshakeCodec.response((short) 1, "0123456789abcdef0123456789abcdef"));
        Harness.append(bytes, HandshakeCodec.authenticationResponse((short) 2, true, "synthetic-session", "StoryUser"));
        Harness.append(bytes, codec.player((short) 3, 1001, 1, "StoryUser"));
        Harness.append(
                bytes,
                codec.knightObjectives(
                        1001, Map.of("findRhendon", new KnightObjective.State(0, "findRhendon", "m.find_rhendon"))));
        Harness.append(
                bytes,
                codec.knightObjectives(
                        1001, Map.of("findRhendon", new KnightObjective.State(0, "findRhendon", "m.find_rhendon"))));
        Harness.append(bytes, codec.knightObjectives(1001, Map.of()));
        var in = new com.threerings.io.v(new ByteArrayInputStream(bytes.toByteArray()));
        in.qt();
        in.qt();
        var player = (PlayerObject) ((ObjectResponse) in.qt()).yC();
        for (int i = 0; i < 2; i++) {
            var event = ((EventNotification) in.qt()).yB();
            event.b(player);
            if (player.objectives.size() != 1) throw new AssertionError("Native objective was not applied");
            var objective = player.objectives.iterator().next();
            var config = (ObjectiveConfig.Simple) objective.config;
            if (objective.jH() != Integer.valueOf(0)
                    || objective.persistence != Persistence.KNIGHT
                    || !config.text.equals("m.find_rhendon")
                    || config.childX != .5f
                    || config.childY != .5f
                    || config.parentX != .5f
                    || config.parentY != .5f
                    || config.userInterface != null) throw new AssertionError("Native objective fields differ");
            var name = Objective.class.getDeclaredField("_name");
            name.setAccessible(true);
            if (!name.get(objective).equals("findRhendon")) throw new AssertionError("Objective identity lost");
        }
        ((EventNotification) in.qt()).yB().b(player);
        if (!player.objectives.isEmpty() || in.available() != 0)
            throw new AssertionError("Objective clear/trailing bytes");
        System.out.println(
                "PASS: stock Objective/Simple config/Persistence, exact message/layout defaults, stable index, repeated mappings and set clearing");
    }
}
