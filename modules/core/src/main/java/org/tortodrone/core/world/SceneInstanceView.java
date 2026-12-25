package org.tortodrone.core.world;

/** The narrow scene-instance shape the wire codec needs; the live simulation stays in world. */
public interface SceneInstanceView {
    int oid();

    MapScene map();

    /** The instance number the wire carries: a town reports its shard, every other place 0.
     *  It is not the place object id, which is a framework-unique allocation. */
    int instanceId();

    boolean hasTutorial();

    boolean hasMission();

    /** True on a shared pre-mission lobby: the stock client keeps the party open there and locks
     *  it on the authored elevator that descends into the run. A solo attempt is never open. */
    boolean missionLobby();

    /** True when this scene's mission attempt admitted one knight only (solo and opening gates). */
    boolean missionSolo();

    int missionGateId();

    int missionFloor();

    String missionId();

    int missionDifficulty();
    /** Packed native tile coords the party has explored in this scene. */
    java.util.Set<Integer> visited();
}
