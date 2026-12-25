package org.tortodrone.core.world;

import java.util.random.RandomGenerator;

/** Native Wander with uniform-circle turns, inclusive millisecond intervals and rotation pauses. */
public record SceneWander(
        float radius, Interval evaluation, Interval preRotationPause, Interval postRotationPause, float turnRate) {
    public SceneWander {
        if (!Float.isFinite(radius) || radius <= 0 || radius > 4096 || !Float.isFinite(turnRate) || turnRate <= 0)
            throw new IllegalArgumentException("Invalid native wander policy");
    }

    /** Inclusive millisecond range; a constant is a range with equal bounds. */
    public record Interval(int minimum, int maximum) {
        public Interval {
            if (minimum < 0 || maximum < minimum || maximum > 3_600_000)
                throw new IllegalArgumentException("Invalid native wander interval");
        }

        public int next(RandomGenerator random) {
            return minimum == maximum ? minimum : minimum + random.nextInt(maximum - minimum + 1);
        }
    }

    public static SceneWander read(SceneContent.Spec spec) {
        if (!spec.fields().containsKey("wander.kind")) return null;
        if (!spec.text("wander.kind", "").equals("uniform-circle"))
            throw new IllegalArgumentException("Unsupported native wander policy");
        return new SceneWander(
                spec.number("wander.radius", -1),
                interval(spec, "wander.evaluation", 2000),
                interval(spec, "wander.pre-rotation-pause", 0),
                interval(spec, "wander.post-rotation-pause", 0),
                spec.number("turn-rate", -1));
    }

    private static Interval interval(SceneContent.Spec spec, String key, int fallback) {
        boolean minimum = spec.fields().containsKey(key + "-min"),
                maximum = spec.fields().containsKey(key + "-max");
        if (minimum != maximum) throw new IllegalArgumentException("Native wander interval needs both bounds: " + key);
        return minimum
                ? new Interval(spec.integer(key + "-min", -1), spec.integer(key + "-max", -1))
                : new Interval(spec.integer(key, fallback), spec.integer(key, fallback));
    }
}
