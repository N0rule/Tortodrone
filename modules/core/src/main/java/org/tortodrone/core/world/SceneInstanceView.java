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

    int missionGateId();

    int missionFloor();

    String missionId();

    int missionDifficulty();
    /** Packed native tile coords the party has explored in this scene. */
    java.util.Set<Integer> visited();
}
