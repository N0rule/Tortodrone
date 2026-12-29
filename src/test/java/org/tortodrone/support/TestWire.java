package org.tortodrone.support;

import java.io.*;
import java.util.*;
import org.tortodrone.protocol.HandshakeCodec;

/** Independent reader for the current client schema, also usable against the packaged server. */
public final class TestWire {
    public static final String NET = "com.threerings.presents.net.";
    public static final String DOB = "com.threerings.presents.dobj.";
    public static final String INV = "com.threerings.presents.data.InvocationMarshaller$";
    private static final String PLAYER = """
        _oid:i username:o receivers:o location:o status:b awayMessage:s pawnId:i
        playerId:i machineIdent:s region:s tokens:o siteId:i playerCreated:l sessions:i
        achievements:o gifts:o survey:o queuePosition:i availableKnights:o knightId:i
        knight:o color:i eye:o height:o guild:o guildId:i guildOid:i officerOid:i
        friends:o newMailInfo:o notifications:o bagId:i items:o sprites:o harnesses:o recipes:o
        equipment:c quickbar:c equippedSprite:i loadouts:o weaponSlots:i trinketSlots:i
        heatBonus:b pvpTokenBonus:i crowns:i showEnergy:b energy:i flags:i homeTown:o
        lastTownSceneId:i zoneId:i instanceId:i zoneGeneralOid:i zoneTradeOid:i partyOid:i
        sceneDialog:o sceneDialogCreated:l newSceneDialog:o uniqueDialog:o reconnectZoneId:i
        reconnectSceneId:i pvpSignup:o pvpGame:o equipPolicy:o outbid:b progressFlags:i
        promotionFlags:c objectives:o memories:o stats:o watchQuests:o watchWeek:o personalIcons:o
        steamVoiceChatEnabled:b externalSecret:l rewardIds:c whereabouts:o completedMissions:o
        missionTests:c rank:o prestige:i lfg:b savedColors:c savedEyes:o savedHeights:o
        itemAcquireDelay:i lootReportLevel:o prefs:o
        """;
    private static final String SERVER = """
        _oid:i nodeName:s coinExchangeFee:b guildFormationCrowns:i guildFormationEnergy:i
        dungeonSparkOfLifeCost:i pvpSparkOfLifeCost:i towns:o gates:o mailFee:i mailAttachFee:i
        auctionWonFeePercent:f rebootTime:l rebootMessage:s disabledAchievements:c
        endSurveyProbability:f disabledMissionPrefixes:c scopeVariables:c loveEnabled:b
        loveUploadsEnabled:b events:c spamwords:o avoidSupportSite:b watchEvent:o havenSafety:i
        safetyHeatMultiplier:f commendationStars:i crucibleProvisionalCount:i
        crucibleApprovalRating:f crucibleApprovalCount:i cruciblePolishRating:f
        cruciblePolishCount:i cruciblePolishPlayCount:i
        """;
    private final Map<Integer, String> classes = new HashMap<>();
    private final Map<Integer, String> interns = new HashMap<>();

    public TestWire() {
        String[] names = {
            NET + "SecureResponse",
            NET + "AuthResponseData",
            NET + "AuthResponse",
            "com.threerings.projectx.data.ProjectXAuthResponseData",
            "com.threerings.util.Name"
        };
        for (int i = 0; i < names.length; i++) classes.put(i + 1, names[i]);
    }

    public DataInputStream frame(InputStream source) throws IOException {
        return new DataInputStream(new ByteArrayInputStream(Objects.requireNonNull(HandshakeCodec.readFrame(source))));
    }

    public DataInputStream frame(byte[] frame) throws IOException {
        return frame(new ByteArrayInputStream(frame));
    }

    public String type(DataInputStream in) throws IOException {
        int code = in.readShort();
        if (code == 0) return null;
        if (code < 0) {
            check(-code == classes.size() + 1, "sequential downstream class mapping");
            String name = in.readUTF();
            classes.put(-code, name);
            return name;
        }
        String name = classes.get(code);
        check(name != null, "known downstream class mapping");
        return name;
    }

    public int bootstrap(DataInputStream in, int port) throws IOException {
        return bootstrap(in, port, null);
    }

    public int bootstrap(DataInputStream in, int port, String expectedHost) throws IOException {
        return bootstrap(in, port, expectedHost, new int[0]);
    }

    /** Also asserts the exact datagram endpoints advertised in the bootstrap. */
    public int bootstrap(DataInputStream in, int port, String expectedHost, int[] expectedDatagramPorts)
            throws IOException {
        check(type(in).equals(NET + "BootstrapNotification") && in.readShort() == -1, "bootstrap notification");
        check(type(in).equals("com.threerings.projectx.data.ProjectXBootstrapData"), "current bootstrap type");
        check(in.readInt() > 0, "connection identity");
        int oid = in.readInt();
        check(oid > 3, "client identity reserved range");
        check(in.readBoolean(), "bootstrap ready");
        int count = in.readInt();
        check(count >= 16 && count <= 24, "login service count");
        Set<String> services = new HashSet<>();
        for (int i = 0; i < count; i++) {
            String name = type(in);
            check(name.endsWith("Marshaller"), "service handle type");
            services.add(name);
            check(in.readInt() == 3 && in.readInt() == i + 1, "service routing");
        }
        check(
                services.size() == count
                        && services.contains("com.threerings.projectx.data.KnightMarshaller")
                        && services.contains("com.threerings.projectx.social.data.SocialMarshaller")
                        && services.contains("com.threerings.projectx.admin.data.ProjectXAdminMarshaller")
                        && services.contains("com.threerings.projectx.sprites.data.BattleSpriteMarshaller")
                        && services.contains("com.threerings.projectx.auction.data.AuctionMarshaller")
                        && services.contains("com.threerings.projectx.mission.data.MissionMarshaller"),
                "distinct login, trade, admin and other response services");
        check(in.readInt() == 2, "configuration identity");
        check(in.readBoolean(), "bootstrap host present");
        String host = in.readUTF();
        check(
                !host.isEmpty() && !host.equals("0.0.0.0") && !host.equals("::"),
                "bootstrap uses a concrete server address");
        if (expectedHost != null) check(host.equals(expectedHost), "bootstrap host matches connected server interface");
        check(in.readBoolean() && in.readInt() == 1 && in.readInt() == port, "advertised TCP port");
        check(in.readBoolean() && in.readInt() == expectedDatagramPorts.length, "advertised datagram endpoint count");
        for (int datagramPort : expectedDatagramPorts) check(in.readInt() == datagramPort, "advertised datagram port");
        check(in.readInt() == 1, "server object identity");
        check(in.readInt() == 4, "Energy Exchange object identity");
        check(in.readInt() == 0 && in.readInt() == 0, "unavailable PvP objects");
        check(in.readInt() == org.tortodrone.protocol.SessionCodec.LOVE_TEST_OID, "love test object identity");
        check(in.readInt() == org.tortodrone.protocol.SessionCodec.MISSION_OID, "mission object identity");
        check(in.readInt() == org.tortodrone.protocol.SessionCodec.OPEN_HALL_OID, "open hall object identity");
        for (int i = 0; i < 4; i++) check(in.readInt() == 0, "unavailable optional object");
        end(in);
        return oid;
    }

    public Object object(DataInputStream in) throws IOException {
        String name = type(in);
        if (name == null) return null;
        return switch (name) {
            case "java.lang.String" -> in.readUTF();
            case "java.lang.Integer" -> in.readInt();
            case "java.lang.Boolean" -> in.readBoolean();
            case "com.threerings.opengl.renderer.config.ColorizationConfig$Normal" ->
                Map.of("colorization", in.readInt());
            case "com.threerings.opengl.renderer.config.ColorizationConfig$CustomOffsets" -> {
                int clazz = in.readInt();
                check(
                        type(in).equals("com.threerings.opengl.renderer.config.ColorizationConfig$Triplet"),
                        "custom colorization offsets triplet");
                yield Map.of(
                        "clazz", clazz,
                        "hue", in.readFloat(),
                        "saturation", in.readFloat(),
                        "value", in.readFloat());
            }
            case "com.threerings.util.Name" -> string(in);
            case "com.threerings.presents.client.InvocationReceiver$Registration" ->
                Map.of("code", string(in), "id", in.readShort());
            case "com.threerings.presents.dobj.DSet" -> {
                int count = in.readInt();
                check(count >= 0 && count <= 512, "snapshot DSet count");
                List<Object> entries = new ArrayList<>();
                for (int i = 0; i < count; i++) entries.add(object(in));
                yield entries;
            }
            case "com.threerings.projectx.data.ProjectXTokenRing" -> in.readInt();
            case "com.threerings.projectx.data.PlayerObject" -> fields(in, PLAYER);
            case "com.threerings.projectx.data.ServerObject" -> fields(in, SERVER);
            case "com.threerings.projectx.town.data.TownSummary" ->
                fields(in, "name:s icon:s colorizations:o description:s flags:i defaultSceneId:i _townId:i");
            case "com.threerings.projectx.dungeon.data.GateSummary" ->
                typed(
                        name,
                        fields(
                                in,
                                "_gateId:I _name:s _icon:s _colorizations:o _description:s _sourceId:i _destId:i _priority:i _tokens:i _ownerKnightId:i _flags:i _wheels:o"));
            case "com.threerings.projectx.dungeon.data.MissionGateSummary" ->
                typed(
                        name,
                        fields(
                                in,
                                "_gateId:I _name:s _icon:s _colorizations:o _description:s _sourceId:i _destId:i _priority:i _tokens:i _ownerKnightId:i _flags:i _wheels:o _prestigeId:s"));
            case "com.threerings.projectx.dungeon.data.RotatingGateSummary" ->
                typed(
                        name,
                        fields(
                                in,
                                "_gateId:I _name:s _icon:s _colorizations:o _description:s _sourceId:i _destId:i _priority:i _tokens:i _ownerKnightId:i _flags:i _wheels:o themes:o"));
            case "com.threerings.projectx.dungeon.data.GateSummary$Constant" -> {
                int skip = in.readUnsignedByte();
                Object wedges = object(in);
                float velocity = in.readFloat();
                check(in.readBoolean(), "gate wheel lengths present");
                int lengthCount = in.readInt();
                check(lengthCount >= 0 && lengthCount <= 64, "bounded gate lengths");
                List<Float> lengths = new ArrayList<>();
                for (int i = 0; i < lengthCount; i++) lengths.add(in.readFloat());
                long start = in.readLong();
                Map<String, Object> wheel = new HashMap<>();
                wheel.put("kind", "CONSTANT");
                wheel.put("skip", skip);
                wheel.put("velocity", velocity);
                wheel.put("lengths", lengths);
                wheel.put("start", start);
                wheel.put("wedges", wedges);
                yield wheel;
            }
            case "com.threerings.projectx.dungeon.data.GateSummary$Random" -> {
                int skip = in.readUnsignedByte();
                Object wedges = object(in);
                Map<String, Object> wheel = new HashMap<>();
                wheel.put("kind", "RANDOM");
                wheel.put("skip", skip);
                wheel.put("wedges", wedges);
                yield wheel;
            }
            case "com.threerings.projectx.dungeon.data.GateSummary$Level" -> {
                Map<String, Object> wedge = new HashMap<>();
                wedge.put("type", "LEVEL");
                wedge.put("name", string(in));
                wedge.put("icon", string(in));
                wedge.put("colors", object(in));
                wedge.put("description", string(in));
                wedge.put("levelType", object(in));
                wedge.put("restricted", in.readBoolean());
                yield wedge;
            }
            case "com.threerings.projectx.dungeon.data.GateSummary$Test" -> Map.of("type", "TEST");
            case "com.threerings.projectx.dungeon.data.DungeonCodes$LevelType" -> in.readUnsignedByte();
            case "[Lcom.threerings.projectx.dungeon.data.Theme;" -> {
                int count = in.readInt();
                check(count >= 0 && count <= 64, "bounded gate themes");
                int bytes = in.readUnsignedShort();
                check(bytes == (count + 7) / 8, "gate theme null bitmap length");
                int[] bitmap = new int[bytes];
                for (int i = 0; i < bytes; i++) bitmap[i] = in.readUnsignedByte();
                List<String> themes = new ArrayList<>();
                for (int i = 0; i < count; i++) {
                    if ((bitmap[i / 8] & (1 << (i % 8))) == 0) {
                        themes.add(null);
                        continue;
                    }
                    int ordinal = in.readUnsignedByte();
                    check(
                            ordinal < org.tortodrone.core.mission.MissionGates.THEME_ORDER.size(),
                            "known gate theme ordinal");
                    themes.add(org.tortodrone.core.mission.MissionGates.THEME_ORDER.get(ordinal));
                }
                yield themes;
            }
            case "[Lcom.threerings.opengl.renderer.config.ColorizationConfig;" ->
                array(in, 32, "bounded colorizations");
            case "[Lcom.threerings.projectx.operation.data.WatchQuestProgress;" -> {
                check(in.readInt() == 0, "empty non-final object array");
                yield List.of();
            }
            case "[Lcom.threerings.projectx.dungeon.data.GateSummary$Wheel;" -> {
                int count = in.readInt();
                check(count >= 0 && count <= 64, "bounded gate wheels");
                List<Object> wheels = new ArrayList<>();
                for (int i = 0; i < count; i++) wheels.add(object(in));
                yield wheels;
            }
            case "[Lcom.threerings.projectx.dungeon.data.GateSummary$Wedge;" -> wedgeArray(in);
            case "com.threerings.config.dist.data.DConfigObject" ->
                fields(in, "_oid:i dconfigService:o added:o updated:o removed:o");
            case "com.threerings.projectx.data.LootReportLevel" -> in.readUnsignedByte();
            case "[Lcom.threerings.projectx.data.AvailableKnight;" -> {
                int count = in.readInt();
                check(count >= 0 && count <= 3, "bounded knight roster");
                List<Object> entries = new ArrayList<>();
                for (int i = 0; i < count; i++) entries.add(object(in));
                yield entries;
            }
            case "com.threerings.projectx.data.AvailableKnight" ->
                fields(in, "id:i name:o rank:i guild:s sessionSeconds:i model:o senders:c");
            case "com.threerings.config.ConfigReference" -> fields(in, "_name:n _arguments:o");
            case "com.threerings.config.ArgumentMap" -> {
                int count = in.readInt();
                check(count >= 0 && count <= 128, "bounded preview arguments");
                Map<String, Object> arguments = new HashMap<>();
                for (int i = 0; i < count; i++) arguments.put(intern(in), object(in));
                yield arguments;
            }
            case "[Ljava.lang.String;",
                    "[Lcom.threerings.projectx.data.ProjectXCodes$EyeType;",
                    "[Lcom.threerings.projectx.data.ProjectXCodes$KnightHeight;" -> {
                check(in.readInt() == 0 && in.readUnsignedShort() == 0, "empty final-component array null mask");
                yield List.of();
            }
            default -> throw new AssertionError("Unexpected snapshot class: " + name);
        };
    }

    private List<Object> array(DataInputStream in, int max, String bound) throws IOException {
        int count = in.readInt();
        check(count >= 0 && count <= max, bound);
        List<Object> values = new ArrayList<>();
        for (int i = 0; i < count; i++) values.add(object(in));
        return values;
    }

    private List<Object> wedgeArray(DataInputStream in) throws IOException {
        int count = in.readInt();
        check(count >= 0 && count <= 64, "bounded gate wedges");
        List<Object> wedges = new ArrayList<>();
        for (int i = 0; i < count; i++) wedges.add(object(in));
        return wedges;
    }

    private Map<String, Object> typed(String name, Map<String, Object> fields) {
        fields.put("@", name);
        return fields;
    }

    private Map<String, Object> fields(DataInputStream in, String schema) throws IOException {
        Map<String, Object> fields = new HashMap<>();
        for (String field : schema.trim().split("\\s+")) {
            String[] parts = field.split(":");
            Object value = switch (parts[1]) {
                case "i" -> in.readInt();
                case "l" -> in.readLong();
                case "b" -> in.readByte();
                case "I" -> in.readBoolean() ? in.readInt() : null;
                case "f" -> in.readFloat();
                case "s" -> string(in);
                case "o" -> object(in);
                case "n" -> intern(in);
                case "c" -> {
                    check(in.readBoolean() && in.readInt() == 0, "empty typed collection");
                    yield List.of();
                }
                default -> throw new AssertionError("Unknown schema kind");
            };
            fields.put(parts[0], value);
        }
        return fields;
    }

    private String intern(DataInputStream in) throws IOException {
        int code = in.readShort();
        if (code == 0) return null;
        if (code < 0) {
            check(-code == interns.size() + 1, "sequential string intern mapping");
            String value = in.readUTF();
            interns.put(-code, value);
            return value;
        }
        check(interns.containsKey(code), "known string intern mapping");
        return interns.get(code);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> snapshot(DataInputStream in, short id, int oid) throws IOException {
        check(type(in).equals(NET + "ObjectResponse") && in.readShort() == id, "object response correlation");
        Map<String, Object> fields = (Map<String, Object>) object(in);
        check(fields.get("_oid").equals(oid), "object response identity");
        end(in);
        return fields;
    }

    public static String string(DataInputStream in) throws IOException {
        return in.readBoolean() ? in.readUTF() : null;
    }

    public static void end(DataInputStream in) throws IOException {
        check(in.available() == 0, "complete current schema boundary");
    }

    public static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    /** Synthetic client encoder, independent from the server decoder. */
    public static final class Writer {
        private final Map<String, Integer> classes = new HashMap<>();

        public Writer(String... initial) {
            for (String name : initial) classes.put(name, classes.size() + 1);
        }

        public void type(DataOutputStream out, String name) throws IOException {
            Integer code = classes.get(name);
            if (code == null) {
                code = classes.size() + 1;
                classes.put(name, code);
                out.writeShort(-code);
                out.writeUTF(name);
            } else out.writeShort(code);
        }

        public byte[] body(Encoder encoder) throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            encoder.write(new DataOutputStream(bytes));
            return bytes.toByteArray();
        }

        public void send(OutputStream output, Encoder encoder) throws IOException {
            byte[] body = body(encoder);
            new DataOutputStream(output).writeInt(body.length + 4);
            output.write(body);
            output.flush();
        }

        public void message(DataOutputStream out, String name, int id) throws IOException {
            type(out, NET + name);
            out.writeShort(id);
        }
    }

    @FunctionalInterface
    public interface Encoder {
        void write(DataOutputStream out) throws IOException;
    }
}
