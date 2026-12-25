package org.tortodrone.protocol;

import java.io.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.tortodrone.core.WireTypes;
import org.tortodrone.core.wire.AuctionSearch;
import org.tortodrone.core.wire.EnumValue;
import org.tortodrone.core.wire.Multiset;
import org.tortodrone.core.wire.SentMail;
import org.tortodrone.core.wire.SteamFriend;

/** A bounded, explicit Presents subset. Never loads classes named by the peer. */
public final class SessionDecoder {
    /** Fixed parser diagnostics, containing at most a sanitized class name, never values. */
    public static final class Rejected extends IOException {
        private final int remaining;

        public Rejected(String reason) {
            this(reason, -1);
        }

        Rejected(String reason, int remaining) {
            super(reason);
            this.remaining = remaining;
        }

        /** Bytes left unread in the rejected frame, or -1 when the source did not measure them. */
        public int remaining() {
            return remaining;
        }
    }

    private static final String NET = WireTypes.NET_PREFIX;
    private static final String DOB = WireTypes.DOBJ_PREFIX;
    private static final String INV = WireTypes.LISTENER_PREFIX;
    private final Types types;
    private final Interns interns;
    private final Map<Integer, String> mapped = new LinkedHashMap<>();
    private int nodes;

    /** Single-table decoder for isolated fixtures; the connection mapping belongs to the caller. */
    SessionDecoder(Types types) {
        this.types = types;
        interns = null;
    }

    public sealed interface Event permits Compound, Mutation, Invocation, Input {
        int oid();
    }

    public record Compound(int oid, List<Event> events) implements Event {}

    public record Mutation(int oid, String operation, String field, Object value) implements Event {}

    public record Invocation(int oid, int service, int method, List<Object> arguments) implements Event {}

    public record Input(int oid, int acknowledge, int smoothedTime, List<InputFrame> frames) implements Event {}

    public record InputFrame(int timestamp, float rotation, float direction, int flags, int actionChanged) {
        public InputFrame(int timestamp, float rotation, float direction, int flags) {
            this(timestamp, rotation, direction, flags, timestamp);
        }
    }

    public record Registration(String code, short id) {}

    /** The stock party finder's stable party address: node name (one server) plus party OID. */
    public record PartyKey(String node, int partyOid) {}

    public record Listener(String type, short requestId) {}

    /** A decoded renderer color; the argument map values are otherwise unused. */
    public record Color4fValue(float r, float g, float b, float a) {}

    /** A decoded HSV offset triplet. */
    public record TripletValue(float hue, float saturation, float value) {}

    /** A decoded tag list and its optional parent. */
    public record TagValue(String[] tags, Object derived) {}

    /** A decoded colorization variant, named by its nested class kind. */
    public record ColorizationValue(String kind, List<Object> fields) {}

    @FunctionalInterface
    interface Types {
        String read(DataInputStream in) throws IOException;
    }

    @FunctionalInterface
    interface Interns {
        String read(DataInputStream in) throws IOException;
    }

    SessionDecoder(Types types, Interns interns) {
        this.types = types;
        this.interns = interns;
    }

    /**
     * Independent mapping tables for the unreliable datagram stream. The stock client keeps
     * separate class and string tables for TCP and datagrams, so each datagram decoder gets its
     * own. Unlike the reliable stream, a mapping may first appear at a code above one that a lost
     * datagram introduced; the client re-sends unacknowledged names, so gaps are valid here.
     */
    public static SessionDecoder datagram() {
        var classes = new java.util.HashMap<Integer, String>();
        var interns = new java.util.HashMap<Integer, String>();
        return new SessionDecoder(
                in -> datagramMapping(in, classes, "class"), in -> datagramMapping(in, interns, "string"));
    }

    private static String datagramMapping(DataInputStream in, java.util.Map<Integer, String> table, String kind)
            throws IOException {
        int code = in.readShort();
        if (code == 0) return null;
        if (code > 0) {
            String value = table.get(code);
            check(value != null, "Unknown datagram " + kind + " mapping");
            return value;
        }
        int index = -code;
        check(index <= 1024 && table.size() < 1024, "Too many datagram " + kind + " mappings");
        String value = in.readUTF();
        check(!value.isEmpty() && value.length() <= 256, "Invalid datagram " + kind + " mapping");
        String existing = table.putIfAbsent(index, value);
        check(existing == null || existing.equals(value), "Conflicting datagram " + kind + " mapping");
        return value;
    }

    /** Decode the single message carried by one datagram. */
    public List<HandshakeCodec.SessionRequest> decodeDatagram(byte[] body) throws IOException {
        // The element budget is per message; symbol tables persist, but this counter must not.
        nodes = 0;
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
        List<HandshakeCodec.SessionRequest> requests = new ArrayList<>();
        request(in, requests, 0);
        check(in.available() == 0, "Unexpected datagram fields");
        return List.copyOf(requests);
    }

    List<HandshakeCodec.SessionRequest> decode(byte[] body) throws IOException {
        nodes = 0;
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
        try {
            List<HandshakeCodec.SessionRequest> requests = new ArrayList<>();
            request(in, requests, 0);
            check(in.available() == 0, "Unexpected session fields");
            return List.copyOf(requests);
        } catch (Rejected rejected) {
            throw new Rejected(rejected.getMessage(), in.available());
        }
    }

    private void request(DataInputStream in, List<HandshakeCodec.SessionRequest> requests, int depth)
            throws IOException {
        limit(depth);
        String type = types.read(in);
        check(type != null && type.startsWith(NET), "Expected upstream message: " + describe(type));
        String name = type.substring(NET.length());
        short id = in.readShort();
        int oid = 0;
        Event event = null;
        switch (name) {
            case "CompoundUpstreamMessage" -> {
                check(present(in), "Missing upstream message list");
                int count = count(in);
                check(count > 0, "Empty upstream message list");
                for (int i = 0; i < count; i++) request(in, requests, depth + 1);
                return;
            }
            case "SubscribeRequest", "UnsubscribeRequest" -> {
                oid = in.readInt();
                check(oid > 0, "Invalid object ID");
            }
            case "ForwardEventRequest" -> event = event(in, depth + 1);
            // Stock Client.cC sends the no-argument ACK constructor, whose int is zero.
            case "ThrottleUpdatedMessage" -> check(in.readInt() == 0, "Invalid throttle acknowledgement");
            // The datagram probe succeeded on the client and the UDP writer is starting.
            case "TransmitDatagramsRequest" -> {}
            case "PingRequest", "LogoffRequest" -> {}
            default -> throw new Rejected("Unsupported upstream message: " + describe(name));
        }
        requests.add(new HandshakeCodec.SessionRequest(name, id, oid, event));
    }

    private Event event(DataInputStream in, int depth) throws IOException {
        limit(depth);
        String type = types.read(in);
        if ("com.threerings.tudey.data.InputEnqueueEvent".equals(type)) {
            int oid = in.readInt(), ack = in.readInt(), time = in.readInt();
            check(oid > 0, "Invalid input target");
            check("[Lcom.threerings.tudey.data.InputFrame;".equals(types.read(in)), "Expected input frames");
            int length = count(in);
            check(length <= 32, "Invalid input frame count");
            List<InputFrame> frames = new ArrayList<>();
            for (int i = 0; i < length; i++) {
                String frameType = types.read(in);
                // DungeonInputFrame inherits the same five fields; its extra controls
                // are packed into flags and remain outside peaceful scene movement.
                boolean extended = "com.threerings.projectx.data.ProjectXInputFrame".equals(frameType)
                        || "com.threerings.projectx.dungeon.data.DungeonInputFrame".equals(frameType);
                check(extended || "com.threerings.tudey.data.InputFrame".equals(frameType), "Expected input frame");
                int stamp = in.readInt();
                float rotation = in.readFloat(), direction = in.readFloat();
                int flags = in.readInt();
                int actionChanged = extended ? in.readInt() : stamp;
                check(Float.isFinite(rotation) && Float.isFinite(direction), "Invalid input angles");
                frames.add(new InputFrame(stamp, rotation, direction, flags, actionChanged));
            }
            return new Input(oid, ack, time, List.copyOf(frames));
        }
        check(type != null && type.startsWith(DOB), "Expected distributed event");
        String name = type.substring(DOB.length());
        int oid = in.readInt();
        check(oid > 0, "Invalid event target");
        if (name.equals("CompoundEvent")) {
            check(WireTypes.ARRAY_LIST.equals(types.read(in)), "Expected event list");
            int size = count(in);
            List<Event> events = new ArrayList<>();
            for (int i = 0; i < size; i++) events.add(event(in, depth + 1));
            return new Compound(oid, List.copyOf(events));
        }
        if (name.equals("InvocationRequestEvent")) {
            int service = in.readInt();
            int method = in.readUnsignedByte();
            check(service > 0, "Invalid service code");
            return new Invocation(oid, service, method, arguments(in, depth + 1));
        }
        check(
                name.equals("AttributeChangedEvent")
                        || name.equals("EntryAddedEvent")
                        || name.equals("EntryUpdatedEvent")
                        || name.equals("EntryRemovedEvent"),
                "Unsupported distributed event: " + describe(name));
        String field = string(in);
        return new Mutation(oid, name, field, value(in, depth + 1));
    }

    private List<Object> arguments(DataInputStream in, int depth) throws IOException {
        if (!present(in)) return List.of();
        return values(in, depth);
    }

    private List<Object> values(DataInputStream in, int depth) throws IOException {
        int size = count(in);
        List<Object> values = new ArrayList<>();
        for (int i = 0; i < size; i++) values.add(value(in, depth + 1));
        return Collections.unmodifiableList(values); // null is a valid invocation argument.
    }

    private Object value(DataInputStream in, int depth) throws IOException {
        limit(depth);
        String type = types.read(in);
        if (type == null) return null;
        return switch (type) {
            case "com.google.common.collect.Multiset",
                    "com.google.common.collect.HashMultiset",
                    "com.google.common.collect.LinkedHashMultiset" -> {
                int size = count(in);
                var entries = new LinkedHashMap<Object, Integer>();
                for (int i = 0; i < size; i++) {
                    Object entry = value(in, depth + 1);
                    int number = in.readInt();
                    check(
                            (entry instanceof Long || entry instanceof Integer)
                                    && number > 0
                                    && number <= 9999
                                    && entries.put(entry, number) == null,
                            "Invalid Town multiset");
                }
                yield new Multiset(entries);
            }
            case "[J" -> {
                int size = count(in);
                long[] values = new long[size];
                for (int i = 0; i < size; i++) values[i] = in.readLong();
                yield values;
            }
            // Stock party suggestions replaced the streamed ArrayList with a Name[] whose
            // elements, like list elements, each carry their own class record.
            case WireTypes.NAME_ARRAY -> values(in, depth);
            case "java.lang.String" -> in.readUTF();
            case "java.lang.Boolean" -> present(in);
            case "java.lang.Integer" -> in.readInt();
            case "java.lang.Byte" -> in.readByte();
            case "java.lang.Long" -> in.readLong();
            case "java.lang.Float" -> in.readFloat();
            case WireTypes.NAME -> string(in);
            case "com.threerings.projectx.item.data.ItemCodes$Group" -> enumeration(in, type, 29);
            case "com.threerings.projectx.item.data.ItemCodes$AccessoryLocation" -> enumeration(in, type, 11);
            case WireTypes.SPRITE_PERK -> enumeration(in, type, 72);
            case WireTypes.SPRITE_ULTIMATE -> enumeration(in, type, 3);
            case "com.threerings.projectx.auction.data.Duration" -> enumeration(in, type, 10);
            case "com.threerings.projectx.auction.data.Search$Sort" -> enumeration(in, type, 6);
            case "com.threerings.projectx.guild.data.HallExpansion" -> enumeration(in, type, 12);
            case "com.threerings.projectx.guild.data.HallGlobalType" -> enumeration(in, type, 2);
            case "com.threerings.projectx.guild.data.GuildLogEntry$Category" -> enumeration(in, type, 6);
            case "com.threerings.projectx.guild.data.GuildBagType" -> enumeration(in, type, 4);
            case "com.threerings.projectx.client.EventLogService$EventHubEntry" -> enumeration(in, type, 5);
            case "com.threerings.projectx.data.Achievement$Type" -> enumeration(in, type, 66);
            case "com.threerings.projectx.dungeon.util.DamageSummary$DamageType" -> enumeration(in, type, 5);
            case "com.threerings.projectx.auction.data.Search" -> auctionSearch(in, depth);
            case "com.threerings.projectx.uplink.data.SentMail" -> sentMail(in, depth);
            // Party finder join: the suggestion's own key, streamed as declared fields (a
            // nullable node Name then the party OID).
            case "com.threerings.projectx.dungeon.data.PartyKey" -> new PartyKey(string(in), in.readInt());
            // The native create-knight call streams the player's Steam friend hints as
            // List<Tuple<Long,String>>. A StreamableTuple field carries its own class record.
            case WireTypes.STREAMABLE_TUPLE -> {
                Object id = value(in, depth + 1), name = value(in, depth + 1);
                check(id == null || id instanceof Long, "Invalid Steam friend id");
                check(name == null || name instanceof String, "Invalid Steam friend name");
                yield new SteamFriend((Long) id, (String) name);
            }
            case WireTypes.CONFIG_REFERENCE -> configReference(in, depth);
            case "com.threerings.config.ArgumentMap" -> argumentEntries(in, depth);
            // Config editor arguments carry renderer colors, colorizations, HSV triplets, tag
            // lists and their enum arrays. None of the values are applied, but each must be
            // consumed exactly or the connection's intern tables desynchronize.
            case "com.threerings.opengl.renderer.Color4f" -> color4f(in);
            case "com.threerings.opengl.renderer.config.ColorizationConfig$Triplet" -> triplet(in);
            case "com.threerings.tudey.config.TagConfig" -> tagConfig(in, depth);
            case "com.threerings.opengl.renderer.config.ColorizationConfig$Normal",
                    "com.threerings.opengl.renderer.config.ColorizationConfig$TransNormal",
                    "com.threerings.opengl.renderer.config.ColorizationConfig$CustomOffsets",
                    "com.threerings.opengl.renderer.config.ColorizationConfig$LumaTint",
                    "com.threerings.opengl.renderer.config.ColorizationConfig$FullyCustom",
                    "com.threerings.opengl.renderer.config.ColorizationConfig$MultiplyX2",
                    "com.threerings.opengl.renderer.config.ColorizationConfig$Translated" ->
                colorization(in, type, depth);
            case "[Lcom.threerings.opengl.renderer.config.ColorizationConfig;" -> valueArray(in, depth);
            case "[Lcom.threerings.projectx.item.data.ItemCodes$AccessoryLocation;" -> enumArray(in, type, 11);
            case "[Ljava.lang.String;" -> stringArray(in);
            case WireTypes.DSET,
                    WireTypes.ARRAY_LIST,
                    "java.util.List",
                    "java.util.Set",
                    "java.util.ArrayList",
                    "java.util.HashSet",
                    "java.util.LinkedHashSet" -> values(in, depth);
            case WireTypes.KNIGHT_HEIGHT -> enumeration(in, type, 5);
            case WireTypes.EYE_TYPE -> enumeration(in, type, 48);
            case WireTypes.ITEM_LOCATION -> enumeration(in, type, 4);
            case "com.threerings.projectx.data.Pref" -> enumeration(in, type, 3);
            // Stock Knight/Social options requests carry these ordinals even when
            // the operation is unsupported. Decode so its listener can be refused.
            case "com.threerings.projectx.data.LootReportLevel", WireTypes.DIFFICULTY -> enumeration(in, type, 3);
            case "com.threerings.presents.client.InvocationReceiver$Registration" ->
                new Registration(string(in), in.readShort());
            case INV + "ListenerMarshaller",
                    INV + "ConfirmMarshaller",
                    INV + "ResultMarshaller",
                    "com.threerings.crowd.chat.data.ChatMarshaller$TellMarshaller",
                    "com.threerings.crowd.data.LocationMarshaller$MoveMarshaller",
                    "com.threerings.whirled.data.SceneMarshaller$SceneMoveMarshaller",
                    "com.threerings.whirled.zone.data.ZoneMarshaller$ZoneMoveMarshaller" ->
                new Listener(type, in.readShort());
            case "[I" -> {
                int size = in.readInt();
                check(size >= 0 && size <= 1024, "Invalid int array length");
                int[] values = new int[size];
                for (int i = 0; i < size; i++) values[i] = in.readInt();
                yield values;
            }
            default -> throw new Rejected("Unsupported event value: " + describe(type));
        };
    }

    private static Object color4f(DataInputStream in) throws IOException {
        return new Color4fValue(in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat());
    }

    private static Object triplet(DataInputStream in) throws IOException {
        return new TripletValue(in.readFloat(), in.readFloat(), in.readFloat());
    }

    /** Tag lists carry a null-bitmapped string array and an optional parent tag list. */
    private Object tagConfig(DataInputStream in, int depth) throws IOException {
        Object tags = value(in, depth + 1);
        check(tags == null || tags instanceof String[], "Invalid tag list");
        Object derived = value(in, depth + 1);
        check(derived == null || derived instanceof TagValue, "Invalid derived tags");
        return new TagValue((String[]) tags, derived);
    }

    /** Colorization variants stream their declared fields in declaration order. */
    private Object colorization(DataInputStream in, String type, int depth) throws IOException {
        List<Object> fields = new ArrayList<>();
        switch (type) {
            case "com.threerings.opengl.renderer.config.ColorizationConfig$Normal" -> fields.add(in.readInt());
            case "com.threerings.opengl.renderer.config.ColorizationConfig$TransNormal" -> {
                fields.add(in.readInt());
                fields.add(in.readInt());
            }
            case "com.threerings.opengl.renderer.config.ColorizationConfig$CustomOffsets" -> {
                fields.add(in.readInt());
                fields.add(value(in, depth + 1)); // Triplet offsets
            }
            case "com.threerings.opengl.renderer.config.ColorizationConfig$LumaTint" -> {
                fields.add(in.readInt());
                fields.add(in.readInt());
                fields.add(value(in, depth + 1)); // Color4f shadowTint
                fields.add(value(in, depth + 1)); // Color4f highlightTint
            }
            case "com.threerings.opengl.renderer.config.ColorizationConfig$FullyCustom" -> {
                fields.add(value(in, depth + 1)); // Color4f source
                fields.add(value(in, depth + 1)); // Triplet range
                fields.add(value(in, depth + 1)); // Triplet offsets
            }
            case "com.threerings.opengl.renderer.config.ColorizationConfig$MultiplyX2" ->
                fields.add(value(in, depth + 1)); // ColorizationConfig source
            case "com.threerings.opengl.renderer.config.ColorizationConfig$Translated" -> {
                fields.add(in.readInt());
                fields.add(value(in, depth + 1)); // ColorizationConfig source
            }
            default -> throw new Rejected("Unsupported event value: " + describe(type));
        }
        String kind = type.substring(type.lastIndexOf('$') + 1);
        return new ColorizationValue(kind, Collections.unmodifiableList(fields));
    }

    /** Arrays of non-final streamables record each element's class separately. */
    private List<Object> valueArray(DataInputStream in, int depth) throws IOException {
        int size = count(in);
        List<Object> values = new ArrayList<>();
        for (int i = 0; i < size; i++) values.add(value(in, depth + 1));
        return Collections.unmodifiableList(values);
    }

    /** Arrays of final enums use a null bitmap and one ordinal byte per present element. */
    private static EnumValue[] enumArray(DataInputStream in, String type, int count) throws IOException {
        int size = count(in);
        boolean[] set = nullBitmap(in, size);
        EnumValue[] values = new EnumValue[size];
        for (int i = 0; i < size; i++) {
            if (set[i]) values[i] = enumeration(in, type, count);
        }
        return values;
    }

    /** String arrays use a null bitmap and one interned string stream per present element. */
    private static String[] stringArray(DataInputStream in) throws IOException {
        int size = count(in);
        boolean[] set = nullBitmap(in, size);
        String[] values = new String[size];
        for (int i = 0; i < size; i++) {
            if (set[i]) values[i] = in.readUTF();
        }
        return values;
    }

    /** The native ArrayMask: one byte per eight elements, preceded by its byte count. */
    private static boolean[] nullBitmap(DataInputStream in, int size) throws IOException {
        int bytes = in.readUnsignedShort();
        check(bytes == (size + 7) / 8, "Invalid null bitmap length");
        byte[] bitmap = new byte[bytes];
        in.readFully(bitmap);
        boolean[] set = new boolean[size];
        for (int i = 0; i < size; i++) set[i] = (bitmap[i / 8] & (1 << (i % 8))) != 0;
        return set;
    }

    private AuctionSearch auctionSearch(DataInputStream in, int depth) throws IOException {
        boolean featured = present(in);
        Object group = value(in, depth + 1);
        java.util.Set<Integer> configs = null;
        if (present(in)) {
            int size = count(in);
            configs = new java.util.HashSet<>();
            for (int i = 0; i < size; i++) {
                Object v = value(in, depth + 1);
                check(v instanceof Integer, "Invalid auction config");
                configs.add((Integer) v);
            }
        }
        Object sort = value(in, depth + 1);
        check(
                group == null
                        || group instanceof EnumValue
                                && ((EnumValue) group)
                                        .type()
                                        .equals("com.threerings.projectx.item.data.ItemCodes$Group"),
                "Invalid auction group");
        check(
                sort == null
                        || sort instanceof EnumValue
                                && ((EnumValue) sort).type().equals("com.threerings.projectx.auction.data.Search$Sort"),
                "Invalid auction sort");
        return new AuctionSearch(
                featured,
                (EnumValue) group,
                configs == null ? null : java.util.Set.copyOf(configs),
                sort == null ? 0 : ((EnumValue) sort).ordinal(),
                present(in),
                present(in));
    }
    /** Name, subject, body, Multiset&lt;Long&gt; item ids, crowns, energy, in that streamed order. */
    private SentMail sentMail(DataInputStream in, int depth) throws IOException {
        Object recipient = value(in, depth + 1);
        check(recipient == null || recipient instanceof String, "Invalid mail recipient");
        String subject = string(in), body = string(in);
        var items = new LinkedHashMap<Long, Integer>();
        if (present(in)) {
            int size = count(in);
            for (int i = 0; i < size; i++) {
                Object entry = value(in, depth + 1);
                int number = in.readInt();
                check(
                        entry instanceof Long
                                && number > 0
                                && number <= 9999
                                && items.put((Long) entry, number) == null,
                        "Invalid mail items");
            }
        }
        return new SentMail((String) recipient, subject, body, items, in.readInt(), in.readInt());
    }

    private org.tortodrone.core.wire.ConfigReference configReference(DataInputStream in, int depth) throws IOException {
        String name = intern(in);
        return new org.tortodrone.core.wire.ConfigReference(name, argumentMap(in, depth));
    }

    private Map<String, Object> argumentMap(DataInputStream in, int depth) throws IOException {
        limit(depth);
        String type = types.read(in);
        check("com.threerings.config.ArgumentMap".equals(type), "Expected argument map: " + describe(type));
        return argumentEntries(in, depth);
    }

    private Map<String, Object> argumentEntries(DataInputStream in, int depth) throws IOException {
        int size = count(in);
        var arguments = new LinkedHashMap<String, Object>();
        for (int index = 0; index < size; index++) {
            String key = intern(in);
            check(key != null, "Missing argument map key");
            arguments.put(key, value(in, depth + 1));
        }
        return Collections.unmodifiableMap(arguments);
    }
    /** Narya string interning: a positive code repeats, a negative code introduces a new string.
     * The mapping belongs to the connection like the class codes, not to a single frame. */
    private String intern(DataInputStream in) throws IOException {
        if (interns != null) return interns.read(in);
        int code = in.readShort();
        if (code < 0) {
            check(-code == mapped.size() + 1, "Sequential string intern mapping");
            String value = in.readUTF();
            mapped.put(-code, value);
            return value;
        }
        String value = mapped.get(code);
        check(value != null, "Known string intern mapping");
        return value;
    }

    private void limit(int depth) throws IOException {
        // 250 native Steam friend hints expand to three values each inside the create call.
        check(depth <= 8 && ++nodes <= 1024, "Session nesting or element limit exceeded");
    }

    private static EnumValue enumeration(DataInputStream in, String type, int count) throws IOException {
        int ordinal = in.readUnsignedByte();
        check(ordinal < count, "Invalid enum ordinal");
        return new EnumValue(type, ordinal);
    }

    private static int count(DataInputStream in) throws IOException {
        // The native create-knight call allows up to 250 Steam friend hints.
        int size = in.readInt();
        check(size >= 0 && size <= 256, "Invalid collection length");
        return size;
    }

    private static String string(DataInputStream in) throws IOException {
        return present(in) ? in.readUTF() : null;
    }

    private static boolean present(DataInputStream in) throws IOException {
        int flag = in.readUnsignedByte();
        check(flag <= 1, "Invalid presence flag");
        return flag == 1;
    }

    private static void check(boolean condition, String reason) throws IOException {
        if (!condition) throw new Rejected(reason);
    }

    /** Sanitize a peer class name for a fixed diagnostic: safe characters only, capped length. */
    private static String describe(String type) {
        if (type == null) return "null";
        StringBuilder safe = new StringBuilder();
        for (int i = 0; i < type.length() && safe.length() < 96; i++) {
            char c = type.charAt(i);
            if (c >= 'a' && c <= 'z'
                    || c >= 'A' && c <= 'Z'
                    || c >= '0' && c <= '9'
                    || c == '.'
                    || c == '_'
                    || c == '$'
                    || c == '['
                    || c == ']'
                    || c == ';') safe.append(c);
        }
        return safe.length() == 0 ? "?" : safe.toString();
    }
}
