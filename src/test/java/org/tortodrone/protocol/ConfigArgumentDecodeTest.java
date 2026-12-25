package org.tortodrone.protocol;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.util.*;

/**
 * F3 config editor arguments can carry renderer colors, colorizations, HSV triplets, tag lists
 * and their enum arrays. Every one must be consumed exactly, or the connection's intern tables
 * shift and every later frame fails.
 */
public final class ConfigArgumentDecodeTest {
    private static final String NET = "com.threerings.presents.net.";
    private static final String DOB = "com.threerings.presents.dobj.";
    private static final String COLORIZATION = "com.threerings.opengl.renderer.config.ColorizationConfig$";

    public static void main(String[] args) throws Exception {
        var requests = new SessionDecoder(reader()).decode(frame());
        check(requests.size() == 2, "both requests decode");
        check(requests.get(1).type().equals("PingRequest"), "the following request stays aligned");
        var invocation = (SessionDecoder.Invocation) requests.getFirst().event();
        var reference = (org.tortodrone.core.wire.ConfigReference)
                invocation.arguments().getFirst();
        check(reference.name().equals("Derived, Tinted"), "the reference keeps its name");
        var arguments = reference.arguments();
        check(
                arguments.get("Color") instanceof SessionDecoder.Color4fValue color
                        && color.r() == 0.25f
                        && color.a() == 1f,
                "a renderer color decodes");
        check(
                arguments.get("Offset") instanceof SessionDecoder.TripletValue offset
                        && offset.hue() == 0.1f
                        && offset.value() == 0.3f,
                "an HSV triplet decodes");
        check(
                arguments.get("Tags") instanceof SessionDecoder.TagValue tags
                        && Arrays.equals(tags.tags(), new String[] {"alpha", null})
                        && tags.derived() == null,
                "a tag list decodes its null bitmap and parent");
        check(
                arguments.get("Tint") instanceof SessionDecoder.ColorizationValue tint
                        && tint.kind().equals("LumaTint")
                        && tint.fields().get(2) instanceof SessionDecoder.Color4fValue,
                "a colorization variant decodes in declaration order");
        check(
                arguments.get("Masks") instanceof List<?> masks
                        && masks.size() == 1
                        && masks.getFirst() instanceof SessionDecoder.ColorizationValue,
                "a non-final component array decodes each element class");
        check(
                arguments.get("Locations") instanceof org.tortodrone.core.wire.EnumValue[] locations
                        && locations[0] == null
                        && locations[1].ordinal() == 4,
                "a final enum array decodes its null bitmap");
        check(
                arguments.get("Damage") instanceof org.tortodrone.core.wire.EnumValue damage && damage.ordinal() == 2,
                "a bare enum value decodes");
        refusalNamesTheType();
        System.out.println("PASS: config argument value types decode without desync");
    }

    private static byte[] frame() throws IOException {
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        var wire = new Wire(out);
        wire.type(NET + "CompoundUpstreamMessage");
        out.writeShort(1);
        out.writeBoolean(true);
        out.writeInt(2);
        wire.type(NET + "ForwardEventRequest");
        out.writeShort(2);
        wire.type(DOB + "InvocationRequestEvent");
        out.writeInt(1002);
        out.writeInt(26);
        out.writeByte(7);
        out.writeBoolean(true);
        out.writeInt(1);
        wire.type("com.threerings.config.ConfigReference");
        wire.intern("Derived, Tinted");
        wire.type("com.threerings.config.ArgumentMap");
        out.writeInt(7);

        wire.intern("Color");
        wire.type("com.threerings.opengl.renderer.Color4f");
        out.writeFloat(0.25f);
        out.writeFloat(0.5f);
        out.writeFloat(0.75f);
        out.writeFloat(1f);

        wire.intern("Offset");
        wire.type(COLORIZATION + "Triplet");
        out.writeFloat(0.1f);
        out.writeFloat(0.2f);
        out.writeFloat(0.3f);

        wire.intern("Tags");
        wire.type("com.threerings.tudey.config.TagConfig");
        wire.type("[Ljava.lang.String;");
        out.writeInt(2);
        out.writeShort(1);
        out.writeByte(1); // only item 0 is present
        out.writeUTF("alpha");
        wire.type(null); // derived

        wire.intern("Tint");
        wire.type(COLORIZATION + "LumaTint");
        out.writeInt(3);
        out.writeInt(4);
        wire.type("com.threerings.opengl.renderer.Color4f");
        out.writeFloat(0f);
        out.writeFloat(0f);
        out.writeFloat(0f);
        out.writeFloat(1f);
        wire.type("com.threerings.opengl.renderer.Color4f");
        out.writeFloat(1f);
        out.writeFloat(1f);
        out.writeFloat(1f);
        out.writeFloat(1f);

        wire.intern("Masks");
        wire.type("[Lcom.threerings.opengl.renderer.config.ColorizationConfig;");
        out.writeInt(1);
        wire.type(COLORIZATION + "Normal");
        out.writeInt(17);

        wire.intern("Locations");
        wire.type("[Lcom.threerings.projectx.item.data.ItemCodes$AccessoryLocation;");
        out.writeInt(3);
        out.writeShort(1);
        out.writeByte(2); // only item 1 is present
        out.writeByte(4);

        wire.intern("Damage");
        wire.type("com.threerings.projectx.dungeon.util.DamageSummary$DamageType");
        out.writeByte(2);

        wire.type(NET + "PingRequest");
        out.writeShort(3);
        return bytes.toByteArray();
    }

    private static void refusalNamesTheType() throws Exception {
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        var wire = new Wire(out);
        wire.type(NET + "CompoundUpstreamMessage");
        out.writeShort(1);
        out.writeBoolean(true);
        out.writeInt(2);
        wire.type(NET + "ForwardEventRequest");
        out.writeShort(2);
        wire.type(DOB + "InvocationRequestEvent");
        out.writeInt(1002);
        out.writeInt(26);
        out.writeByte(7);
        out.writeBoolean(true);
        out.writeInt(1);
        wire.type("com.threerings.config.ConfigReference");
        wire.intern("Derived");
        wire.type("com.threerings.config.ArgumentMap");
        out.writeInt(1);
        wire.intern("Unknown");
        wire.type("com.example.Unknown");
        wire.type(NET + "PingRequest");
        out.writeShort(3);
        try {
            new SessionDecoder(reader()).decode(bytes.toByteArray());
        } catch (SessionDecoder.Rejected refused) {
            check(refused.getMessage().contains("com.example.Unknown"), "the reason names the type");
            check(refused.remaining() > 0, "the unread byte count is measured");
            return;
        }
        throw new AssertionError("An unsupported argument value must be rejected");
    }

    private static SessionDecoder.Types reader() {
        Map<Integer, String> table = new HashMap<>();
        return in -> {
            short code = in.readShort();
            if (code == 0) return null;
            if (code < 0) {
                check(-code == table.size() + 1, "Sequential class mapping " + code);
                String name = in.readUTF();
                table.put((int) -code, name);
                return name;
            }
            String name = table.get((int) code);
            check(name != null, "Known class mapping " + code);
            return name;
        };
    }

    private static final class Wire {
        private final DataOutputStream out;
        private final Map<String, Integer> types = new LinkedHashMap<>();
        private int nextType = 1;

        Wire(DataOutputStream out) {
            this.out = out;
        }

        void type(String name) throws IOException {
            if (name == null) {
                out.writeShort(0);
                return;
            }
            Integer code = types.get(name);
            if (code == null) {
                int definition = -nextType++;
                types.put(name, -definition);
                out.writeShort(definition);
                out.writeUTF(name);
            } else {
                out.writeShort(code);
            }
        }

        void intern(String value) throws IOException {
            out.writeShort(-nextIntern++);
            out.writeUTF(value);
        }

        private int nextIntern = 1;
    }
}
