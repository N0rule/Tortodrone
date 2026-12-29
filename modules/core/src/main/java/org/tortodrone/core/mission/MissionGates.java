package org.tortodrone.core.mission;

import java.util.*;

/** Imported stock gate summary data: floor order and the display values the 2026 client reads
 * from the gate DSet. A gate definition is not a playable route until every floor scene, exit
 * and entrance is present in the bundled content. */
public final class MissionGates {
    public static final Set<String> LEVEL_TYPES = Set.of("LEVEL", "TERMINAL", "LOBBY", "SUBTOWN", "CORE", "SPECIAL");
    public static final List<String> THEME_ORDER = List.of(
            "SLIME",
            "BEAST",
            "UNDEAD",
            "FIEND",
            "GREMLIN",
            "CONSTRUCT",
            "FIRE",
            "FREEZE",
            "SHOCK",
            "POISON",
            "SLEEP",
            "CURSE",
            "STUN",
            "VANILLA",
            "RANDOM_GOOD",
            "RANDOM_BAD");
    public static final Set<String> THEMES = Set.copyOf(THEME_ORDER);
    public static final int MAX_FLOORS = 64;

    public enum Kind {
        GENERIC,
        MISSION,
        ROTATING
    }

    public enum WheelKind {
        CONSTANT,
        RANDOM
    }

    /** One stock colorization at gate or wedge level. {@code Normal} is an integer palette
     *  reference; {@code CustomOffsets} carries its class id and HSV offsets. */
    public sealed interface Colorization permits Colorization.Normal, Colorization.CustomOffsets {
        record Normal(int colorization) implements Colorization {}

        record CustomOffsets(int clazz, float hue, float saturation, float value) implements Colorization {
            public CustomOffsets {
                if (!Float.isFinite(hue) || !Float.isFinite(saturation) || !Float.isFinite(value))
                    throw new IllegalArgumentException("Invalid gate colorization offset");
            }
        }
    }

    /** One wedge on a gate wheel. A single-wedge wheel names one floor; a rotating multi-wedge
     *  wheel names alternate wedges for the same floor. The stock {@code Test} wedge has no
     *  fields and is kept only for wire fidelity. */
    public sealed interface Wedge permits Wedge.Level, Wedge.Test {
        int scene();

        String level();

        String name();

        String icon();

        List<Colorization> colorizations();

        String description();

        String type();

        boolean restricted();

        record Level(
                int scene,
                String level,
                String name,
                String icon,
                List<Colorization> colorizations,
                String description,
                String type,
                boolean restricted)
                implements Wedge {
            public Level {
                if (scene < 0) throw new IllegalArgumentException("Invalid mission gate scene");
                text(level, "mission gate level");
                text(name, "mission gate wedge name");
                text(icon, "mission gate wedge icon");
                colorizations = copyColors(colorizations);
                text(description, "mission gate wedge description");
                if (!LEVEL_TYPES.contains(type)) throw new IllegalArgumentException("Invalid mission gate level type");
            }
        }

        record Test() implements Wedge {
            @Override
            public int scene() {
                return 0;
            }

            @Override
            public String level() {
                return "";
            }

            @Override
            public String name() {
                return "";
            }

            @Override
            public String icon() {
                return "";
            }

            @Override
            public List<Colorization> colorizations() {
                return List.of();
            }

            @Override
            public String description() {
                return "";
            }

            @Override
            public String type() {
                return "TEST";
            }

            @Override
            public boolean restricted() {
                return false;
            }
        }
    }

    /** One stock {@code GateSummary$Wheel}. {@code Constant} wheels carry rotation values,
     *  wedge lengths and ordered wedges; {@code Random} wheels carry only skip and wedges. */
    public record Wheel(WheelKind kind, int skip, float velocity, long start, List<Float> lengths, List<Wedge> wedges) {
        public Wheel {
            Objects.requireNonNull(kind);
            if (skip < 0 || skip > 255) throw new IllegalArgumentException("Invalid mission gate skip");
            if (!Float.isFinite(velocity)) throw new IllegalArgumentException("Invalid mission gate velocity");
            lengths = lengths == null ? List.of() : List.copyOf(lengths);
            wedges = List.copyOf(wedges);
            if (wedges.isEmpty() || wedges.size() > MAX_FLOORS)
                throw new IllegalArgumentException("Invalid mission gate wheel wedges");
            for (var wedge : wedges) Objects.requireNonNull(wedge);
            if (kind == WheelKind.CONSTANT) {
                if (lengths.size() != wedges.size())
                    throw new IllegalArgumentException("Mission gate wheel lengths must match its wedges");
                for (float length : lengths)
                    if (!Float.isFinite(length) || length <= 0)
                        throw new IllegalArgumentException("Invalid mission gate length");
            } else if (!lengths.isEmpty()) {
                throw new IllegalArgumentException("Random gate wheels have no lengths");
            }
        }

        public Wheel(int skip, float velocity, long start, List<Float> lengths, List<Wedge> wedges) {
            this(WheelKind.CONSTANT, skip, velocity, start, lengths, wedges);
        }

        public static Wheel random(int skip, List<Wedge> wedges) {
            return new Wheel(WheelKind.RANDOM, skip, 0f, 0L, List.of(), wedges);
        }

        public int wedgeCount() {
            return wedges.size();
        }
    }

    public record Gate(
            Kind kind,
            String key,
            String missionId,
            int gateId,
            String name,
            String icon,
            List<Colorization> colors,
            String description,
            int sourceId,
            int destinationId,
            int priority,
            int tokens,
            int ownerKnightId,
            int flags,
            List<Wheel> wheels,
            String prestigeId,
            List<String> themes) {
        public Gate {
            Objects.requireNonNull(kind);
            text(key, "mission gate key");
            missionId = missionId == null ? "" : missionId;
            text(name, "mission gate name");
            if (gateId < 0) throw new IllegalArgumentException("Invalid mission gate identity");
            if (kind == Kind.MISSION) {
                if (!missionId.matches("[a-z][a-z0-9_]{0,127}") || !missionId.equals(key))
                    throw new IllegalArgumentException("Invalid mission gate identity");
                if (!name.equals("%mission:m." + missionId))
                    throw new IllegalArgumentException("Invalid mission gate name");
                if (prestigeId != null) {
                    text(prestigeId, "mission gate prestige id");
                    if (prestigeId.length() > 128)
                        throw new IllegalArgumentException("Invalid mission gate prestige id");
                }
            } else {
                if (!missionId.isEmpty()) throw new IllegalArgumentException("Shared gate has no mission id");
                if (prestigeId != null) throw new IllegalArgumentException("Shared gate has no prestige id");
            }
            text(icon, "mission gate icon");
            colorizations(colors, "mission gate colors");
            colors = List.copyOf(colors);
            text(description, "mission gate description");
            wheels = List.copyOf(wheels);
            if (wheels.isEmpty() || wheels.size() > MAX_FLOORS)
                throw new IllegalArgumentException("Invalid mission gate floors");
            int wedgeCount = 0;
            for (var wheel : wheels) {
                Objects.requireNonNull(wheel);
                wedgeCount += wheel.wedgeCount();
                if (wedgeCount > MAX_FLOORS) throw new IllegalArgumentException("Too many mission gate wedges");
            }
            themes = themes == null ? List.of() : List.copyOf(themes);
            if (kind != Kind.ROTATING && !themes.isEmpty())
                throw new IllegalArgumentException("Only rotating gates carry themes");
            if (themes.size() > MAX_FLOORS) throw new IllegalArgumentException("Too many rotating gate themes");
            for (String theme : themes)
                if (theme == null || !THEMES.contains(theme))
                    throw new IllegalArgumentException("Invalid rotating gate theme");
        }

        public static Gate mission(
                String missionId,
                int gateId,
                String icon,
                List<Colorization> colors,
                String description,
                int sourceId,
                int destinationId,
                int priority,
                int tokens,
                int ownerKnightId,
                int flags,
                List<Wheel> wheels,
                String prestigeId) {
            return new Gate(
                    Kind.MISSION,
                    missionId,
                    missionId,
                    gateId,
                    "%mission:m." + missionId,
                    icon,
                    colors,
                    description,
                    sourceId,
                    destinationId,
                    priority,
                    tokens,
                    ownerKnightId,
                    flags,
                    wheels,
                    prestigeId,
                    List.of());
        }
    }

    private static final MissionGates EMPTY = new MissionGates(Map.of(), Map.of());
    private final Map<String, Gate> gates;
    private final Map<Integer, Gate> sharedGates;

    private MissionGates(Map<String, Gate> gates, Map<Integer, Gate> sharedGates) {
        this.gates = Collections.unmodifiableMap(new LinkedHashMap<>(gates));
        this.sharedGates = Collections.unmodifiableMap(new TreeMap<>(sharedGates));
    }

    public static MissionGates empty() {
        return EMPTY;
    }

    public static MissionGates of(Map<String, Gate> gates) {
        return of(gates, Map.of());
    }

    public static MissionGates of(Map<String, Gate> gates, Map<Integer, Gate> sharedGates) {
        var mission = new LinkedHashMap<String, Gate>();
        var gateIds = new HashSet<Integer>();
        for (var entry : gates.entrySet()) {
            var gate = Objects.requireNonNull(entry.getValue());
            if (gate.kind() != Kind.MISSION)
                throw new IllegalArgumentException("Mission route gate has the wrong kind: " + entry.getKey());
            if (!gate.missionId().equals(entry.getKey()))
                throw new IllegalArgumentException("Mission gate key does not match its mission");
            if (mission.putIfAbsent(entry.getKey(), gate) != null)
                throw new IllegalArgumentException("Duplicate mission gate " + entry.getKey());
            if (!gateIds.add(gate.gateId())) throw new IllegalArgumentException("Duplicate gate id " + gate.gateId());
        }
        var shared = new TreeMap<Integer, Gate>();
        for (var entry : sharedGates.entrySet()) {
            var gate = Objects.requireNonNull(entry.getValue());
            if (gate.kind() == Kind.MISSION) throw new IllegalArgumentException("Shared gate has mission kind");
            if (!entry.getKey().equals(gate.gateId()))
                throw new IllegalArgumentException("Shared gate key does not match its gate id");
            if (gate.gateId() <= 0) throw new IllegalArgumentException("Invalid shared gate id");
            if (!gateIds.add(gate.gateId())) throw new IllegalArgumentException("Duplicate gate id " + gate.gateId());
            if (shared.putIfAbsent(entry.getKey(), gate) != null)
                throw new IllegalArgumentException("Duplicate shared gate " + entry.getKey());
        }
        return mission.isEmpty() && shared.isEmpty() ? EMPTY : new MissionGates(mission, shared);
    }

    public Gate gate(String missionId) {
        return gates.get(missionId);
    }

    public Collection<Gate> gates() {
        return gates.values();
    }

    public Gate sharedGate(int gateId) {
        return sharedGates.get(gateId);
    }

    public Collection<Gate> sharedGates() {
        return sharedGates.values();
    }

    private static List<Colorization> copyColors(List<Colorization> colors) {
        colorizations(colors, "mission gate colors");
        return List.copyOf(colors);
    }

    private static void colorizations(List<Colorization> colors, String what) {
        if (colors == null || colors.size() > 8) throw new IllegalArgumentException("Invalid " + what);
        for (var color : colors) Objects.requireNonNull(color);
    }

    private static void text(String value, String what) {
        if (value == null
                || value.isBlank()
                || value.length() > 512
                || value.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid " + what);
    }
}
