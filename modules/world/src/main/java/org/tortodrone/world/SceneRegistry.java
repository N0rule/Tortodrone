package org.tortodrone.world;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.core.mission.MissionGates;
import org.tortodrone.core.mission.MissionRun;
import org.tortodrone.core.mission.OpeningGate;
import org.tortodrone.core.mission.TutorialRoute;
import org.tortodrone.core.world.EquipmentCatalog;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.SceneChat;
import org.tortodrone.core.world.WeaponCatalog;
import org.tortodrone.resources.SceneCatalog;

/** Server-assigned scene instances; a client scene version is never an instance selector. */
public final class SceneRegistry implements org.tortodrone.core.world.SceneSource {
    public static final String ZONE_RECEIVER = "2d900cf54355111b4bb4befcdff42b82";

    public static final class Instance implements org.tortodrone.core.world.SceneInstanceView {
        private final int oid, index, partyOwner;
        private final org.tortodrone.core.world.MapScene map;
        private final SceneSimulation simulation;
        private final TutorialRoute tutorial;
        private final MissionRun run;

        public Instance(int oid, int index, org.tortodrone.core.world.MapScene map) {
            this(oid, index, map, 0);
        }

        private Instance(int oid, int index, org.tortodrone.core.world.MapScene map, int partyOwner) {
            this(oid, index, map, partyOwner, null);
        }

        private Instance(
                int oid, int index, org.tortodrone.core.world.MapScene map, int partyOwner, TutorialRoute tutorial) {
            this(oid, index, map, partyOwner, tutorial, null);
        }

        private Instance(
                int oid,
                int index,
                org.tortodrone.core.world.MapScene map,
                int partyOwner,
                TutorialRoute tutorial,
                MissionRun run) {
            this.oid = oid;
            this.index = index;
            this.map = map;
            this.partyOwner = partyOwner;
            this.tutorial = tutorial != null && tutorial.source() == map ? tutorial : null;
            this.run = run;
            simulation = new SceneSimulation(this);
        }

        public TutorialRoute tutorial() {
            return tutorial;
        }

        public MissionRun run() {
            return run;
        }

        public int partyOwner() {
            return partyOwner;
        }

        public int oid() {
            return oid;
        }

        @Override
        public int instanceId() {
            return map.town() ? index + 1 : 0;
        }

        @Override
        public boolean hasTutorial() {
            return tutorial != null;
        }

        @Override
        public boolean hasMission() {
            return run != null;
        }

        @Override
        public boolean missionLobby() {
            return run != null && !run.solo() && run.type().equals("LOBBY");
        }

        @Override
        public boolean missionSolo() {
            return run == null || run.solo();
        }

        @Override
        public int missionGateId() {
            return run == null ? 0 : run.gateId();
        }

        @Override
        public int missionFloor() {
            return run == null ? 0 : run.floor();
        }

        @Override
        public String missionId() {
            return run == null ? null : run.missionId();
        }

        @Override
        public int missionDifficulty() {
            return run == null ? 0 : run.difficultyOrdinal();
        }

        @Override
        public java.util.Set<Integer> visited() {
            return simulation.visited();
        }

        public int index() {
            return index;
        }

        public org.tortodrone.core.world.MapScene map() {
            return map;
        }

        public SceneSimulation simulation() {
            return simulation;
        }
    }

    private final SceneCatalog catalog;
    private final org.tortodrone.core.config.SimulationSettings simulation;
    private final TutorialRoute tutorial;
    private final OpeningGate generator;

    public TutorialRoute tutorial() {
        return tutorial;
    }

    @Override
    public boolean hasTutorial() {
        return tutorial != null;
    }

    @Override
    public int openingGateId(org.tortodrone.core.character.OpeningMission mission) {
        OpeningGate gate = openingGate(mission);
        return gate == null ? 0 : gate.id();
    }

    public OpeningGate openingGate(org.tortodrone.core.character.OpeningMission mission) {
        return mission == org.tortodrone.core.character.OpeningMission.ANCIENT_GENERATOR ? generator : null;
    }

    private MissionGates gates = MissionGates.empty();

    public MissionGates gates() {
        return gates;
    }

    public void gates(MissionGates value) {
        gates = Objects.requireNonNull(value);
    }

    private final PartyRegistry parties;

    public PartyRegistry parties() {
        return parties;
    }

    private org.tortodrone.core.town.TownCatalog town = org.tortodrone.core.town.TownCatalog.empty();

    public org.tortodrone.core.town.TownCatalog town() {
        return town;
    }

    public void town(org.tortodrone.core.town.TownCatalog catalog) {
        town = Objects.requireNonNull(catalog);
        equipment.town(town);
        for (var copies : instances.values())
            for (var instance : copies) instance.simulation().town(town);
    }

    private org.tortodrone.core.mission.MissionCatalog missions = org.tortodrone.core.mission.MissionCatalog.empty();

    public org.tortodrone.core.mission.MissionCatalog missions() {
        return missions;
    }

    public void missions(org.tortodrone.core.mission.MissionCatalog catalog) {
        missions = Objects.requireNonNull(catalog);
    }

    private org.tortodrone.core.mission.MissionComlinks comlinks = org.tortodrone.core.mission.MissionComlinks.empty();

    public org.tortodrone.core.mission.MissionComlinks comlinks() {
        return comlinks;
    }

    public void comlinks(org.tortodrone.core.mission.MissionComlinks catalog) {
        comlinks = Objects.requireNonNull(catalog);
    }

    private org.tortodrone.resources.BoxCatalog boxes = org.tortodrone.resources.BoxCatalog.empty();

    public org.tortodrone.resources.BoxCatalog boxes() {
        return boxes;
    }

    public void boxes(org.tortodrone.resources.BoxCatalog catalog) {
        boxes = Objects.requireNonNull(catalog);
    }

    private org.tortodrone.core.NewsCatalog news = org.tortodrone.core.NewsCatalog.disabled();

    public org.tortodrone.core.NewsCatalog news() {
        return news;
    }

    public void news(org.tortodrone.core.NewsCatalog catalog) {
        news = Objects.requireNonNull(catalog);
    }

    private WeaponCatalog weapons = WeaponCatalog.empty();
    private EquipmentCatalog equipment = EquipmentCatalog.empty();

    public EquipmentCatalog equipment() {
        return equipment;
    }

    public void equipment(EquipmentCatalog catalog) {
        equipment = Objects.requireNonNull(catalog);
        equipment.town(town);
        equipment.stats(this.catalog.entry().content().stats());
    }

    private FireCatalog petFires = FireCatalog.empty();

    public void petFires(FireCatalog catalog) {
        petFires = Objects.requireNonNull(catalog);
        for (var copies : instances.values())
            for (var instance : copies) instance.simulation().petFires(catalog);
    }

    private FireCatalog fires = FireCatalog.empty();

    public FireCatalog fires() {
        return fires;
    }

    public void fires(FireCatalog catalog) {
        fires = Objects.requireNonNull(catalog);
        for (var copies : instances.values())
            for (var instance : copies) instance.simulation().fires(catalog);
    }

    public WeaponCatalog weapons() {
        return weapons;
    }

    public void weapons(WeaponCatalog catalog) {
        weapons = Objects.requireNonNull(catalog);
    }
    /** Written under the registry monitor by ensure(); read lock-free by protocol encoding. */
    private final Map<Integer, List<Instance>> instances = new java.util.concurrent.ConcurrentHashMap<>();
    /** The entry instance is created once at startup; encoding reads it without the monitor. */
    private final Instance entry;

    // Static places end before 138; player/trade objects start at 1000. Keep
    // active solo interior places and their party objects in disjoint ranges.
    /** Template places take the ids below the private-interior range, in allocation order. The
     *  catalogue caps the configured instances at 128, so 7..139 holds every one of them; the
     *  former pin at 10 handed that id to whatever template booted first (the entry town) and
     *  left the number meaningless.
     *
     * <p>The band starts after the framework objects, which own 1..6 (server, configuration,
     * invocation, exchange, mission and love test). A place that took 1 aliased the server
     * object: the client keeps one object per oid, so its place fetch for the entry town was
     * answered from the cache with the ServerObject and the crowd place director aborted with
     * a ClassCastException. */
    private static final int FIRST_INSTANCE_OID = 7, LAST_INSTANCE_OID = 139;

    private int nextOid = FIRST_INSTANCE_OID;

    private record InteriorKey(int scene, int worldId) {}

    private final Map<InteriorKey, Instance> interiors = new HashMap<>();
    private final Map<Instance, Set<Integer>> interiorLeases = new IdentityHashMap<>();
    private final ArrayDeque<Integer> interiorOids = new ArrayDeque<>();

    /** Compose a live registry from a validated content snapshot; content never reaches back into world. */
    public static SceneRegistry create(org.tortodrone.resources.ContentRegistry content) {
        return create(content, org.tortodrone.core.config.SimulationSettings.DEFAULTS);
    }

    public static SceneRegistry create(
            org.tortodrone.resources.ContentRegistry content,
            org.tortodrone.core.config.SimulationSettings simulation) {
        var registry = new SceneRegistry(content.scenes(), simulation);
        registry.boxes(content.boxes());
        registry.town(content.town());
        registry.petFires(content.petFires());
        registry.news(content.news());
        registry.weapons(content.weapons());
        registry.equipment(content.equipment());
        registry.fires(content.fires());
        registry.missions(content.missions());
        registry.comlinks(content.comlinks());
        registry.gates(content.gates());
        return registry;
    }

    private static SceneRegistry system;
    private final Map<Integer, Integer> channelZones = new HashMap<>();
    private final Map<Integer, SceneChat> channels = new HashMap<>();

    public int channelOid(int zone, boolean trade) {
        Integer base = channelZones.get(zone);
        if (base == null) throw new IllegalArgumentException("Unknown chat zone");
        return base + (trade ? 1 : 0);
    }

    public int channelType(int oid) {
        for (int base : channelZones.values()) {
            if (oid == base) return 6;
            if (oid == base + 1) return 7;
        }
        return -1;
    }

    public SceneChat channel(int oid) {
        var channel = channels.get(oid);
        if (channel == null) throw new IllegalArgumentException("Unknown chat channel");
        return channel;
    }

    public SceneRegistry(SceneCatalog catalog) {
        this(catalog, org.tortodrone.core.config.SimulationSettings.DEFAULTS);
    }

    public SceneRegistry(SceneCatalog catalog, org.tortodrone.core.config.SimulationSettings simulation) {
        this.catalog = catalog;
        this.simulation = java.util.Objects.requireNonNull(simulation);
        parties = new PartyRegistry(System::nanoTime, simulation.reconnectGraceMillis() * 1_000_000L);
        tutorial = TutorialRoute.available(catalog);
        generator = OpeningGate.available(catalog, org.tortodrone.core.character.OpeningMission.ANCIENT_GENERATOR);
        int chatOid = 1_500_000_000;
        for (int zone : catalog.zoneIds()) {
            channelZones.put(zone, chatOid);
            channels.put(chatOid, new SceneChat());
            channels.put(chatOid + 1, new SceneChat());
            chatOid += 2;
        }
        for (int id = 140; id < 500; id++) interiorOids.add(id);
        Instance created = null;
        if (!catalog.isEmpty())
            try {
                created = ensure(catalog.entry().id()).getFirst();
            } catch (java.io.IOException failure) {
                throw new IllegalStateException(failure);
            }
        entry = created;
    }
    /** Creates a template's instances on first travel; 500-map catalogs never load every body at boot. */
    private synchronized List<Instance> ensure(int scene) throws IOException {
        var copies = instances.get(scene);
        if (copies != null) return copies;
        var map = catalog.scene(scene);
        var created = new ArrayList<Instance>(map.instances());
        for (int i = 0; i < map.instances(); i++) {
            var instance = monitor(new Instance(allocateOid(), i, map, 0, tutorial));
            instance.simulation().limits(simulation);
            instance.simulation().fires(fires);
            instance.simulation().petFires(petFires);
            instance.simulation().town(town);
            created.add(instance);
        }
        copies = List.copyOf(created);
        instances.put(scene, copies);
        return copies;
    }
    /** The next unused template place id; an exhausted range refuses instead of colliding with
     *  the private-interior or client-object ranges. */
    private int allocateOid() throws IOException {
        if (nextOid > LAST_INSTANCE_OID) throw new IOException("Scene instance identity space is exhausted");
        return nextOid++;
    }
    /** Install the failure owner so a dead lane recycles its private instance and oid. */
    private Instance monitor(Instance instance) {
        instance.simulation().onFailure(this::sceneFailed);
        return instance;
    }

    private void sceneFailed(SceneSimulation simulation) {
        Instance failed = null;
        synchronized (this) {
            for (var copies : instances.values())
                for (var candidate : copies) if (candidate.simulation() == simulation) failed = candidate;
            for (var candidate : interiors.values()) if (candidate.simulation() == simulation) failed = candidate;
            if (failed != null && !failed.map().town()) {
                var target = failed;
                interiors.values().removeIf(value -> value == target);
                interiorLeases.remove(target);
                if (!interiorOids.contains(target.oid())) interiorOids.addLast(target.oid());
            }
        }
        if (failed != null)
            System.getLogger(SceneRegistry.class.getName())
                    .log(
                            System.Logger.Level.WARNING,
                            "Scene instance recycled after tick failure: template="
                                    + failed.map().id() + ", instance=" + failed.oid());
    }

    public SceneCatalog catalog() {
        return catalog;
    }
    /** Inspect only an already allocated instance; release this monitor before entering simulation. */
    public SceneSimulation.Companion companion(int instanceId, int knight) {
        org.tortodrone.core.LockOrder.enter(org.tortodrone.core.LockOrder.REGISTRY);
        try {
            Instance target = null;
            synchronized (this) {
                for (var copies : instances.values())
                    for (var candidate : copies) if (candidate.oid() == instanceId) target = candidate;
                if (target == null)
                    for (var candidate : interiors.values()) if (candidate.oid() == instanceId) target = candidate;
            }
            return target == null ? null : target.simulation().companion(knight);
        } finally {
            org.tortodrone.core.LockOrder.exit();
        }
    }

    public record Status(
            int templateId, int instanceId, String name, int players, String state, MonsterMetrics.Snapshot monsters) {}

    public synchronized List<Status> statuses() {
        org.tortodrone.core.LockOrder.enter(org.tortodrone.core.LockOrder.REGISTRY);
        try {
            var result = new ArrayList<Status>();
            // Interior templates are instantiated per owner; their unused prototype is not active.
            for (var copies : instances.values())
                for (var instance : copies) if (instance.map().town()) result.add(status(instance));
            for (var instance : interiors.values()) result.add(status(instance));
            return result.stream()
                    .sorted(Comparator.comparingInt(Status::templateId).thenComparingInt(Status::instanceId))
                    .toList();
        } finally {
            org.tortodrone.core.LockOrder.exit();
        }
    }

    private static Status status(Instance instance) {
        int players = instance.simulation().playerCount();
        return new Status(
                instance.map().id(),
                instance.oid(),
                instance.map().name(),
                players,
                players == 0 ? "Idle" : "Active",
                instance.simulation().metrics());
    }

    public Instance entry() {
        if (entry == null) throw new IllegalStateException("Scene catalogue is empty");
        return entry;
    }

    /** The live instance of a template that currently holds at least one player, or null.
     *  Fixtures use it to observe a scene without guessing an owner or creating a copy. */
    public synchronized Instance active(int templateId) {
        for (var instance : interiors.values())
            if (instance.map().id() == templateId && instance.simulation().playerCount() > 0) return instance;
        for (var copies : instances.values())
            for (var instance : copies)
                if (instance.map().id() == templateId && instance.simulation().playerCount() > 0) return instance;
        return null;
    }

    public Instance instance(int scene, int index) throws IOException {
        var copies = ensure(scene);
        if (index < 0 || index >= copies.size()) throw new IOException("Scene instance is not available");
        return copies.get(index);
    }

    public synchronized Instance destination(int scene, int worldId) throws IOException {
        return destination(scene, worldId, null);
    }

    public synchronized Instance destination(int scene, int worldId, PartyRegistry.Member member) throws IOException {
        org.tortodrone.core.LockOrder.enter(org.tortodrone.core.LockOrder.REGISTRY);
        try {
            var map = catalog.scene(scene);
            if (!map.town()) {
                if (worldId < 1) throw new IOException("Invalid interior owner");
                if (tutorial != null && tutorial.source() == map && member != null) {
                    if (member.worldId != worldId) throw new IOException("Foreign tutorial owner");
                    if (interiorOids.isEmpty() && !interiors.containsKey(new InteriorKey(scene, worldId)))
                        throw new IOException("Interior capacity is full; try again later");
                    parties.enterTutorial(member);
                }
                boolean assigned = map.training() && member != null && parties.owner(member, worldId) == 0;
                if (map.training() && member != null) parties.enterTraining(member);
                int owner = map.training() && member != null ? parties.owner(member, worldId) : 0;
                var key = new InteriorKey(scene, owner == 0 ? worldId : -owner);
                var existing = interiors.get(key);
                if (existing != null) {
                    interiorLeases.get(existing).add(worldId);
                    return existing;
                }
                var oid = interiorOids.pollFirst();
                if (oid == null) {
                    if (assigned) parties.leaveTraining(member);
                    throw new IOException("Interior capacity is full; try again later");
                }
                var created = monitor(new Instance(oid, 0, map, owner, tutorial));
                created.simulation().limits(simulation);
                created.simulation().fires(fires);
                created.simulation().petFires(petFires);
                created.simulation().town(town);
                interiors.put(key, created);
                interiorLeases.put(created, new HashSet<>(Set.of(worldId)));
                return created;
            }
            return instance(scene, Math.floorMod(worldId, ensure(scene).size()));
        } finally {
            org.tortodrone.core.LockOrder.exit();
        }
    }

    public synchronized void release(Instance scene, int worldId) {
        org.tortodrone.core.LockOrder.enter(org.tortodrone.core.LockOrder.REGISTRY);
        try {
            if (scene == null || scene.map().town()) return;
            var leases = interiorLeases.get(scene);
            if (leases == null) return;
            leases.remove(worldId);
            if (leases.isEmpty() && scene.simulation().playerCount() == 0) {
                interiorLeases.remove(scene);
                interiors.values().removeIf(value -> value == scene);
                interiorOids.addLast(scene.oid());
            }
        } finally {
            org.tortodrone.core.LockOrder.exit();
        }
    }
    /** Allocate the shared mission floor for the authenticated party, or reuse the exact
     *  attempt an earlier member already installed. Histories are keyed by party so every
     *  member of one party travels into the same instance. */
    public synchronized Instance startRun(MissionRun run, int worldId, PartyRegistry.Member member) throws IOException {
        if (run == null
                || run.worldId() != worldId
                || member == null
                || member.worldId != worldId
                || run.source() != catalog.scene(run.source().id())
                || !run.destination().town()) throw new IOException("Invalid mission route owner");
        var view = parties.view(member);
        if (view.oid() != run.partyOid()) throw new IOException("Party membership changed");
        var worlds = view.members().stream().map(p -> p.worldId()).toList();
        return parties.missionGate(member, view.oid(), run.mode(), () -> {
            var key = new InteriorKey(run.source().id(), -run.partyOid());
            var existing = interiors.get(key);
            if (existing != null) {
                if (!sameAttempt(existing.run(), run))
                    throw new IOException("Your party is already in another mission");
                interiorLeases.get(existing).addAll(worlds);
                return existing;
            }
            if (interiorOids.isEmpty()) throw new IOException("Mission instance is unavailable");
            // Construct before changing party state or consuming a reusable place OID.
            var created = monitor(new Instance(interiorOids.getFirst(), 0, run.source(), 0, null, run));
            created.simulation().limits(simulation);
            created.simulation().fires(fires);
            created.simulation().petFires(petFires);
            created.simulation().town(town);
            parties.enterMission(member, run.partyOid(), run.mode());
            interiorOids.removeFirst();
            interiors.put(key, created);
            interiorLeases.put(created, new HashSet<>(worlds));
            return created;
        });
    }
    /** Allocate the next floor of the shared run; an earlier member's allocation is reused. */
    public synchronized Instance advanceRun(MissionRun run, int worldId, PartyRegistry.Member member)
            throws IOException {
        if (run == null || run.lastFloor() || member == null || member.worldId != worldId)
            throw new IOException("Invalid mission route owner");
        // The authored lobby is the only joinable floor; the elevator that leaves it locks the
        // party for the rest of the run, so matchmaking must stop admitting before this floor.
        parties.lockLobby(run.partyOid());
        var next = run.advance();
        if (next.source() != catalog.scene(next.source().id())) throw new IOException("Invalid mission route floor");
        var view = parties.view(member);
        if (view.oid() != run.partyOid()) throw new IOException("Party membership changed");
        var worlds = view.members().stream().map(p -> p.worldId()).toList();
        return parties.missionGate(member, view.oid(), run.mode(), () -> {
            var key = new InteriorKey(next.source().id(), -next.partyOid());
            var existing = interiors.get(key);
            if (existing != null) {
                if (!sameAttempt(existing.run(), next)) throw new IOException("Mission instance is unavailable");
                interiorLeases.get(existing).addAll(worlds);
                return existing;
            }
            if (interiorOids.isEmpty()) throw new IOException("Mission instance is unavailable");
            var created = monitor(new Instance(interiorOids.getFirst(), 0, next.source(), 0, null, next));
            created.simulation().limits(simulation);
            created.simulation().fires(fires);
            created.simulation().petFires(petFires);
            created.simulation().town(town);
            interiorOids.removeFirst();
            interiors.put(key, created);
            interiorLeases.put(created, new HashSet<>(worlds));
            return created;
        });
    }

    /** Add a newly invited or matched member's lease on the mission floor the party occupies. */
    public synchronized void admitRun(Instance scene, int worldId, PartyRegistry.Member member) throws IOException {
        if (scene == null || scene.run() == null || member == null || member.worldId != worldId)
            throw new IOException("Invalid mission member");
        if (!parties.owns(member, scene.run().partyOid())) throw new IOException("Party membership changed");
        var leases = interiorLeases.get(scene);
        if (leases == null) throw new IOException("Mission instance is unavailable");
        leases.add(worldId);
    }

    /** The lobby of an open public party running this mission, once the caller has joined it.
     *  Returns null when no lobby is open, which the board answers as "nothing to join". */
    public synchronized Instance joinOpenLobby(
            String missionId, String difficulty, int worldId, PartyRegistry.Member joiner) throws IOException {
        if (missionId == null || difficulty == null || joiner == null || joiner.worldId != worldId)
            throw new IOException("Invalid matchmaking request");
        for (var instance : List.copyOf(interiors.values())) {
            var run = instance.run();
            if (run == null || !instance.missionLobby()) continue;
            if (!run.missionId().equals(missionId) || !run.difficulty().equals(difficulty)) continue;
            if (!parties.joinOpenLobby(joiner, run.partyOid())) continue;
            interiorLeases.get(instance).add(worldId);
            return instance;
        }
        return null;
    }

    /** The stock party finder's open rows: each live pre-mission lobby the caller may join.
     *  Only the party finder's own fields are exposed; the row is rebuilt from the run and party. */
    public synchronized List<org.tortodrone.core.party.PartyView.Suggestion> lobbySuggestions(int limit)
            throws IOException {
        var rows = new ArrayList<org.tortodrone.core.party.PartyView.Suggestion>();
        for (var instance : List.copyOf(interiors.values())) {
            if (rows.size() >= limit) break;
            var run = instance.run();
            if (run == null || !instance.missionLobby()) continue;
            var lobby = parties.lobby(run.partyOid());
            if (lobby == null) continue;
            rows.add(new org.tortodrone.core.party.PartyView.Suggestion(
                    lobby.partyOid(),
                    run.missionId(),
                    run.difficulty(),
                    run.gateId(),
                    run.floor() + 1,
                    0,
                    lobby.members(),
                    lobby.limit(),
                    lobby.leader(),
                    0,
                    false));
        }
        // The interior map is unordered; the stock feed should not reshuffle rows between calls.
        rows.sort(java.util.Comparator.comparingInt(org.tortodrone.core.party.PartyView.Suggestion::partyOid));
        return List.copyOf(rows);
    }

    /** Join one lobby the party finder listed, by its stable party OID (the suggestion key). */
    public synchronized Instance joinLobby(int partyOid, int worldId, PartyRegistry.Member joiner) throws IOException {
        if (partyOid < 1 || joiner == null || joiner.worldId != worldId)
            throw new IOException("Invalid party finder join");
        for (var instance : List.copyOf(interiors.values())) {
            var run = instance.run();
            if (run == null || run.partyOid() != partyOid || !instance.missionLobby()) continue;
            if (!parties.joinOpenLobby(joiner, partyOid)) return null;
            interiorLeases.get(instance).add(worldId);
            return instance;
        }
        return null;
    }

    /** The live private mission/template interior with this OID, or null when it was released. */
    public synchronized Instance instanceByOid(int oid) {
        for (var instance : interiors.values()) if (instance.oid() == oid) return instance;
        for (var copies : instances.values()) for (var instance : copies) if (instance.oid() == oid) return instance;
        return null;
    }

    private static boolean sameAttempt(MissionRun a, MissionRun b) {
        return a != null
                && b != null
                && a.missionId().equals(b.missionId())
                && a.gateId() == b.gateId()
                && a.floor() == b.floor()
                && a.partyOid() == b.partyOid()
                && a.mode() == b.mode()
                && a.difficulty().equals(b.difficulty())
                && a.source() == b.source();
    }
    /** The imported gate definition for a rank mission, or null when it is not importable. */
    public MissionGates.Gate gate(String missionId) {
        return gates.gate(missionId);
    }
    /** A playable run for the mission, or null when any floor is missing from the bundle.
     *  Gate-conversation missions wait for their lobby conversation semantics. */
    public MissionRun missionRoute(String missionId, int worldId, int partyOid, String difficulty) {
        return missionRoute(missionId, worldId, partyOid, difficulty, MissionRun.Mode.SOLO);
    }

    public MissionRun missionRoute(
            String missionId, int worldId, int partyOid, String difficulty, MissionRun.Mode mode) {
        var entry = missions.mission(missionId);
        if (entry == null || !entry.gate() || !entry.type().equals("rank")) return null;
        var gate = gates.gate(missionId);
        if (gate == null) return null;
        String briefing = entry.requirement().type().equals("gate_conversation")
                        && comlinks().contains(missionId)
                ? missionId
                : "";
        return MissionRun.route(
                gate, catalog, worldId, partyOid, difficulty, catalog.entry(), mode, entry.requirement(), briefing);
    }
    /** Imported shared generic/rotating gate summary by gate id, or null when absent. */
    public MissionGates.Gate sharedGate(int gateId) {
        return gates.sharedGate(gateId);
    }
    /** Every imported mission gate summary except the pinned opening gate, plus every shared
     *  generic/rotating gate summary, sorted by gate id. A route that still lacks bundled floors
     *  is advertised so the client enables its card and Start can answer with an actionable
     *  refusal instead of an absent summary. */
    public List<MissionGates.Gate> availableGates() {
        var result = new ArrayList<MissionGates.Gate>();
        for (var gate : gates.gates()) {
            if (openingGate(org.tortodrone.core.character.OpeningMission.byId(gate.missionId())) != null) continue;
            result.add(gate);
        }
        result.addAll(gates.sharedGates());
        result.sort(java.util.Comparator.comparingInt(MissionGates.Gate::gateId));
        return List.copyOf(result);
    }

    public boolean authorized(Instance scene, int world, PartyRegistry.Member member) {
        if (scene.run() != null) return parties.owns(member, scene.run().partyOid());
        if (scene.partyOwner() == 0) return true;
        try {
            return parties.owner(member, world) == scene.partyOwner();
        } catch (IOException invalid) {
            return false;
        }
    }

    public static synchronized SceneRegistry system() throws IOException {
        if (system == null) {
            try {
                Path source = Path.of(SceneRegistry.class
                        .getProtectionDomain()
                        .getCodeSource()
                        .getLocation()
                        .toURI());
                Path deployment = Files.isDirectory(source) ? source : source.getParent();
                system = create(org.tortodrone.resources.ContentManager.load(deployment));
                org.tortodrone.core.world.SceneSources.install(system);
            } catch (java.net.URISyntaxException e) {
                throw new IOException("Cannot locate content directory", e);
            }
        }
        return system;
    }

    public static synchronized void install(SceneRegistry registry) {
        system = Objects.requireNonNull(registry);
        org.tortodrone.core.world.SceneSources.install(system);
    }

    public static Instance defaultEntry() {
        try {
            return system().entry();
        } catch (IOException e) {
            throw new IllegalStateException("Prepared maps are unavailable", e);
        }
    }
}
