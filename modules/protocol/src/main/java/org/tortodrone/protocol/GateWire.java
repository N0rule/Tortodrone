package org.tortodrone.protocol;

import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;
import org.tortodrone.core.WireTypes;
import org.tortodrone.core.character.ItemCatalog;
import org.tortodrone.core.mission.MissionGates;

/** Bootstrap gate-summary records. The fixed tutorial and opening gates are hand-authored
 *  capture data; mission and shared generic/rotating summaries follow the prepared catalogue.
 *  Only the bootstrap frame emits them, so they stay out of the shared {@link WireWriter} base. */
final class GateWire extends WireWriter {
    private static final long GATE_WHEEL_START = 1798416000000L;

    GateWire(WireContext context, ItemCatalog catalog) {
        super(context, catalog);
    }

    /** The empty gate a peaceful town party points at. Stock {@code ElevatorProp} dereferences
     *  the party's gate even in a SUBTOWN, and the social panel builds every member row icon
     *  through {@code LevelPartyObject.b}, which reads {@code wheels[actualFloor].wedges[0]};
     *  an empty wheel array is an ArrayIndexOutOfBoundsException in the client. */
    void transportGate(DataOutputStream out, int zone) throws IOException {
        type(out, "com.threerings.projectx.dungeon.data.GateSummary");
        out.writeBoolean(true);
        out.writeInt(0);
        string(out, "");
        string(out, "pawn");
        emptyObjectArray(out, WireTypes.COLORIZATION, false);
        string(out, "");
        out.writeInt(zone);
        for (int i = 0; i < 5; i++) out.writeInt(0); // dest/priority/tokens/owner/flags
        type(out, "[Lcom.threerings.projectx.dungeon.data.GateSummary$Wheel;");
        out.writeInt(1);
        type(out, "com.threerings.projectx.dungeon.data.GateSummary$Constant");
        out.writeByte(0);
        type(out, "[Lcom.threerings.projectx.dungeon.data.GateSummary$Wedge;");
        out.writeInt(1);
        type(out, "com.threerings.projectx.dungeon.data.GateSummary$Level");
        string(out, "~"); // no level name; the party row never shows one
        string(out, "town"); // ui/icon/map/town.png, the peaceful-scene map icon
        emptyObjectArray(out, WireTypes.COLORIZATION, false);
        string(out, "~");
        type(out, "com.threerings.projectx.dungeon.data.DungeonCodes$LevelType");
        out.writeByte(3); // SUBTOWN, the level type the town party object streams
        out.writeBoolean(false);
        out.writeFloat(0);
        out.writeBoolean(true);
        out.writeInt(1);
        out.writeFloat((float) (2 * Math.PI));
        out.writeLong(0);
    }

    void tutorialGate(DataOutputStream out) throws IOException {
        type(out, "com.threerings.projectx.dungeon.data.GateSummary");
        out.writeBoolean(true);
        out.writeInt(org.tortodrone.core.mission.TutorialRoute.GATE);
        string(out, "m.tutorial_b");
        string(out, "queen");
        type(out, "[Lcom.threerings.opengl.renderer.config.ColorizationConfig;");
        out.writeInt(2);
        for (int color : new int[] {544, 799}) {
            type(out, "com.threerings.opengl.renderer.config.ColorizationConfig$Normal");
            out.writeInt(color);
        }
        string(out, "~");
        out.writeInt(0);
        out.writeInt(0);
        out.writeInt(0);
        out.writeInt(9);
        out.writeInt(0);
        out.writeInt(3);
        type(out, "[Lcom.threerings.projectx.dungeon.data.GateSummary$Wheel;");
        out.writeInt(1);
        type(out, "com.threerings.projectx.dungeon.data.GateSummary$Constant");
        out.writeByte(0);
        type(out, "[Lcom.threerings.projectx.dungeon.data.GateSummary$Wedge;");
        out.writeInt(1);
        type(out, "com.threerings.projectx.dungeon.data.GateSummary$Level");
        string(out, "m.tutorial_b");
        string(out, "clockwork");
        emptyObjectArray(out, WireTypes.COLORIZATION, false);
        string(out, "~");
        type(out, "com.threerings.projectx.dungeon.data.DungeonCodes$LevelType");
        out.writeByte(0);
        out.writeBoolean(false);
        out.writeFloat(0);
        out.writeBoolean(true);
        out.writeInt(1);
        out.writeFloat((float) (2 * Math.PI));
        out.writeLong(GATE_WHEEL_START);
    }

    void openingGate(DataOutputStream out, int gateId) throws IOException {
        type(out, "com.threerings.projectx.dungeon.data.MissionGateSummary");
        out.writeBoolean(true);
        out.writeInt(gateId);
        string(out, "%mission:m.ancient_generator");
        string(out, "pawn");
        colorizations(
                out, List.of(new MissionGates.Colorization.Normal(532), new MissionGates.Colorization.Normal(787)));
        string(out, "m.training_1_desc");
        for (int i = 0; i < 5; i++) out.writeInt(0);
        out.writeInt(8); // source/dest/priority/tokens/owner/flags
        type(out, "[Lcom.threerings.projectx.dungeon.data.GateSummary$Wheel;");
        out.writeInt(2);
        for (int floor = 0; floor < 2; floor++) {
            type(out, "com.threerings.projectx.dungeon.data.GateSummary$Constant");
            out.writeByte(0);
            type(out, "[Lcom.threerings.projectx.dungeon.data.GateSummary$Wedge;");
            out.writeInt(1);
            type(out, "com.threerings.projectx.dungeon.data.GateSummary$Level");
            string(
                    out,
                    "m.mission|%mission:m.ancient_generator|"
                            + (floor == 0 ? "m.mission_lobby" : "m.training_grounds_generator"));
            string(out, floor == 0 ? "lobby" : "clockwork");
            colorizations(
                    out,
                    floor == 0
                            ? List.of(
                                    new MissionGates.Colorization.Normal(533),
                                    new MissionGates.Colorization.Normal(795))
                            : List.of(
                                    new MissionGates.Colorization.Normal(524),
                                    new MissionGates.Colorization.Normal(779)));
            string(out, floor == 0 ? "m.lobby_desc" : "~");
            type(out, "com.threerings.projectx.dungeon.data.DungeonCodes$LevelType");
            out.writeByte(floor == 0 ? 2 : 0);
            out.writeBoolean(floor != 0);
            out.writeFloat(0);
            out.writeBoolean(true);
            out.writeInt(1);
            out.writeFloat((float) (2 * Math.PI));
            out.writeLong(GATE_WHEEL_START);
        }
        string(out, null); // no prestige access requirement
    }

    void gate(DataOutputStream out, MissionGates.Gate gate) throws IOException {
        switch (gate.kind()) {
            case MISSION -> missionGate(out, gate);
            case GENERIC -> genericGate(out, gate);
            case ROTATING -> rotatingGate(out, gate);
        }
    }

    void missionGate(DataOutputStream out, MissionGates.Gate gate) throws IOException {
        type(out, "com.threerings.projectx.dungeon.data.MissionGateSummary");
        gateFields(out, gate);
        string(out, gate.prestigeId());
    }

    private void genericGate(DataOutputStream out, MissionGates.Gate gate) throws IOException {
        type(out, "com.threerings.projectx.dungeon.data.GateSummary");
        gateFields(out, gate);
    }

    private void rotatingGate(DataOutputStream out, MissionGates.Gate gate) throws IOException {
        type(out, "com.threerings.projectx.dungeon.data.RotatingGateSummary");
        gateFields(out, gate);
        type(out, "[Lcom.threerings.projectx.dungeon.data.Theme;");
        out.writeInt(gate.themes().size());
        out.writeShort((gate.themes().size() + 7) / 8);
        for (int i = 0; i < gate.themes().size(); i += 8)
            out.writeByte((1 << Math.min(8, gate.themes().size() - i)) - 1);
        for (String theme : gate.themes()) {
            int ordinal = MissionGates.THEME_ORDER.indexOf(theme);
            if (ordinal < 0) throw new IOException("Unsupported gate theme " + theme);
            out.writeByte(ordinal);
        }
    }

    private void gateFields(DataOutputStream out, MissionGates.Gate gate) throws IOException {
        out.writeBoolean(true);
        out.writeInt(gate.gateId());
        string(out, gate.name());
        string(out, gate.icon());
        colorizations(out, gate.colors());
        string(out, gate.description());
        out.writeInt(gate.sourceId());
        out.writeInt(gate.destinationId());
        out.writeInt(gate.priority());
        out.writeInt(gate.tokens());
        out.writeInt(gate.ownerKnightId());
        out.writeInt(gate.flags());
        type(out, "[Lcom.threerings.projectx.dungeon.data.GateSummary$Wheel;");
        out.writeInt(gate.wheels().size());
        for (var wheel : gate.wheels()) {
            if (wheel.kind() == MissionGates.WheelKind.RANDOM) {
                type(out, "com.threerings.projectx.dungeon.data.GateSummary$Random");
                out.writeByte(wheel.skip());
                wedges(out, wheel.wedges());
                continue;
            }
            type(out, "com.threerings.projectx.dungeon.data.GateSummary$Constant");
            out.writeByte(wheel.skip());
            wedges(out, wheel.wedges());
            out.writeFloat(wheel.velocity());
            out.writeBoolean(true);
            out.writeInt(wheel.lengths().size());
            for (float length : wheel.lengths()) out.writeFloat(length);
            out.writeLong(wheel.start());
        }
    }

    private void wedges(DataOutputStream out, List<MissionGates.Wedge> wedges) throws IOException {
        type(out, "[Lcom.threerings.projectx.dungeon.data.GateSummary$Wedge;");
        out.writeInt(wedges.size());
        for (var wedge : wedges) {
            if (wedge instanceof MissionGates.Wedge.Test) {
                type(out, "com.threerings.projectx.dungeon.data.GateSummary$Test");
                continue;
            }
            var level = (MissionGates.Wedge.Level) wedge;
            type(out, "com.threerings.projectx.dungeon.data.GateSummary$Level");
            string(out, level.name());
            string(out, level.icon());
            colorizations(out, level.colorizations());
            string(out, level.description());
            type(out, "com.threerings.projectx.dungeon.data.DungeonCodes$LevelType");
            out.writeByte(levelType(level.type()));
            out.writeBoolean(level.restricted());
        }
    }

    private void colorizations(DataOutputStream out, List<MissionGates.Colorization> colors) throws IOException {
        type(out, "[L" + WireTypes.COLORIZATION + ";");
        out.writeInt(colors.size());
        for (var color : colors) {
            if (color instanceof MissionGates.Colorization.Normal normal) {
                type(out, "com.threerings.opengl.renderer.config.ColorizationConfig$Normal");
                out.writeInt(normal.colorization());
            } else {
                var custom = (MissionGates.Colorization.CustomOffsets) color;
                type(out, "com.threerings.opengl.renderer.config.ColorizationConfig$CustomOffsets");
                out.writeInt(custom.clazz());
                type(out, "com.threerings.opengl.renderer.config.ColorizationConfig$Triplet");
                out.writeFloat(custom.hue());
                out.writeFloat(custom.saturation());
                out.writeFloat(custom.value());
            }
        }
    }

    private static int levelType(String type) {
        return switch (type) {
            case "LEVEL" -> 0;
            case "TERMINAL" -> 1;
            case "LOBBY" -> 2;
            case "SUBTOWN" -> 3;
            case "CORE" -> 4;
            default -> 5;
        };
    }
}
