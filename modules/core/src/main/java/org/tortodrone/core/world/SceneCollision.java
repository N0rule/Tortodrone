package org.tortodrone.core.world;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/** Immutable native static-collision metadata for projectile profiles. */
public final class SceneCollision {
    private static final SceneCollision EMPTY = new SceneCollision(Map.of(), Map.of(), List.of(), false);
    private final Map<Long, Integer> tiles;
    /** Native floor cells by coordinate, valued with the tile's elevation in scene units. */
    private final Map<Long, Integer> floorCells;

    private final List<Obstacle> floorShapes;
    private final List<Obstacle> obstacles;
    private final Grid grid;
    private final boolean present;

    private SceneCollision(
            Map<Long, Integer> tiles, Map<Long, Integer> floorCells, List<Obstacle> obstacles, boolean present) {
        this(tiles, floorCells, List.of(), obstacles, present);
    }

    SceneCollision(
            Map<Long, Integer> tiles,
            Map<Long, Integer> floorCells,
            List<Obstacle> floorShapes,
            List<Obstacle> obstacles,
            boolean present) {
        // Long.hashCode collapses every cell on the x==y diagonal to one bucket. ImmutableCollections
        // resolves that bucket by linear probing, so a legitimate tile/floor query there cost tens
        // of microseconds; a monster path search performs thousands of them and stalled the scene
        // tick for seconds. HashMap/HashSet treeify the long probe chain instead of scanning it.
        this.tiles = Collections.unmodifiableMap(new HashMap<>(tiles));
        this.floorCells = Collections.unmodifiableMap(new HashMap<>(floorCells));
        this.floorShapes = List.copyOf(floorShapes);
        this.obstacles = List.copyOf(obstacles);
        this.grid = new Grid(this.obstacles);
        this.present = present;
    }

    public static SceneCollision empty() {
        return EMPTY;
    }
    /** Minimum separating translation for the circular stock pawn; compounds use the deepest contact. */
    public record Penetration(float x, float y) {
        public static final Penetration NONE = new Penetration(0, 0);

        public boolean present() {
            return x != 0 || y != 0;
        }

        public Penetration deepest(Penetration other) {
            return other.x * other.x + other.y * other.y > x * x + y * y ? other : this;
        }
    }
    /** Immutable compiled shape; scene entities retain a posed copy until their pose changes. */
    public static final class PawnShape {
        private final List<Obstacle> parts;

        private PawnShape(List<Geom> geometry) {
            parts = geometry.stream().map(g -> new Obstacle(0, g)).toList();
        }

        public PawnShape at(float x, float y, float rotation) {
            float c = (float) Math.cos(rotation), s = (float) Math.sin(rotation);
            return new PawnShape(parts.stream()
                    .map(part -> transform(part.geometry, x, y, c, s, 1))
                    .toList());
        }
        /** Rotation-invariant bounding radius for broadphase indexing: the farthest part corner. */
        public float extent() {
            float extent = 0;
            for (var part : parts) {
                var bounds = part.bounds;
                extent = Math.max(extent, (float) Math.hypot(
                        Math.max(Math.abs(bounds.minX), Math.abs(bounds.maxX)),
                        Math.max(Math.abs(bounds.minY), Math.abs(bounds.maxY))));
            }
            return extent;
        }

        public Penetration penetration(float x, float y, float radius) {
            var center = new Point(x, y);
            var result = Penetration.NONE;
            for (var part : parts)
                if (part.bounds.near(x, y, radius))
                    result = result.deepest(SceneCollision.penetration(part.geometry, center, radius));
            return result;
        }
        /** Distance from an agent's center to the nearest point of the victim body. */
        public float distance(float x, float y) {
            var point = new Point(x, y);
            double best = Double.POSITIVE_INFINITY;
            for (var part : parts) {
                var g = part.geometry;
                double distance;
                if (g instanceof Circle c) distance = Math.max(0, Math.sqrt(distance2(point, c.center)) - c.radius);
                else if (g instanceof Capsule c)
                    distance = Math.max(0, Math.sqrt(pointSegment2(point, c.a, c.b)) - c.radius);
                else if (g instanceof Rail r) distance = Math.sqrt(pointSegment2(point, r.a, r.b));
                else {
                    var polygon = (Polygon) g;
                    if (inside(point, polygon)) return 0;
                    distance = Double.POSITIVE_INFINITY;
                    for (int i = 0; i < polygon.points.size(); i++)
                        distance = Math.min(
                                distance,
                                Math.sqrt(pointSegment2(
                                        point,
                                        polygon.points.get(i),
                                        polygon.points.get((i + 1) % polygon.points.size()))));
                }
                best = Math.min(best, distance);
            }
            return (float) best;
        }
    }

    public static PawnShape pawnShape(Object shape) {
        return new PawnShape(fromData(shape, 0));
    }

    public static PawnShape pawnShape(SceneContent.Spec spec, Object shape) {
        if (shape != null) return pawnShape(shape);
        if (spec.fields().containsKey("radius"))
            return new PawnShape(List.of(new Circle(new Point(0, 0), spec.number("radius", 0))));
        return new PawnShape(List.of(rectangle(
                spec.number("bounds-min-x", -spec.number("width", 0) / 2),
                spec.number("bounds-min-y", -spec.number("height", 0) / 2),
                spec.number("bounds-max-x", spec.number("width", 0) / 2),
                spec.number("bounds-max-y", spec.number("height", 0) / 2))));
    }

    public static Penetration penetration(
            Object shape, float shapeX, float shapeY, float rotation, float x, float y, float radius) {
        return pawnShape(shape).at(shapeX, shapeY, rotation).penetration(x, y, radius);
    }

    public Penetration penetration(int mask, float x, float y, float radius) {
        return penetration(mask, x, y, radius, java.util.Set.of());
    }

    public Penetration penetration(int mask, float x, float y, float radius, java.util.Set<Integer> disabled) {
        if (mask == 0 || isEmpty()) return Penetration.NONE;
        var center = new Point(x, y);
        var result = Penetration.NONE;
        for (int cy = floor(y - radius); cy <= floor(y + radius); cy++)
            for (int cx = floor(x - radius); cx <= floor(x + radius); cx++) {
                Integer flags = tiles.get(key(cx, cy));
                if (flags != null && (flags & mask) != 0)
                    result = result.deepest(penetration(rectangle(cx, cy, cx + 1, cy + 1), center, radius));
            }
        for (var obstacle : grid.query(new Bounds(x - radius, y - radius, x + radius, y + radius)))
            if ((obstacle.mask & mask) != 0
                    && !disabled.contains(obstacle.source)
                    && obstacle.bounds.near(x, y, radius))
                result = result.deepest(penetration(obstacle.geometry, center, radius));
        return result;
    }

    private static Penetration penetration(Geom obstacle, Point center, float radius) {
        if (obstacle instanceof Rail rail) {
            if (!railIntersects(rail, new Circle(center, radius))) return Penetration.NONE;
            return polygonContact(new Polygon(List.of(rail.a, rail.b)), center, radius);
        }
        if (obstacle instanceof Circle circle) return radial(center, circle.center, radius + circle.radius);
        if (obstacle instanceof Capsule capsule)
            return radial(center, nearest(center, capsule.a, capsule.b), radius + capsule.radius);
        var polygon = (Polygon) obstacle;
        if (!circlePolygon(new Circle(center, radius), polygon)) return Penetration.NONE;
        return polygonContact(polygon, center, radius);
    }

    private static Penetration polygonContact(Polygon polygon, Point center, float radius) {
        // Convex native polygons classify contacts using adjacent edge planes. A nearest-point
        // approximation loses the separating normal at an exactly coincident, rotated edge.
        float minimum = Float.MAX_VALUE;
        int closest = 0, n = polygon.points.size();
        for (int i = 0; i < n; i++) {
            var a = polygon.points.get(i);
            var b = polygon.points.get((i + 1) % n);
            float dx = b.x - a.x, dy = b.y - a.y, length = polygon.edgeLengths[i];
            if (length == 0) continue;
            float signed = plane(a, b, center) * polygon.winding;
            if (signed >= 0) {
                float distance = signed / length;
                if (distance < minimum) {
                    minimum = distance;
                    closest = i;
                }
                continue;
            }
            var next = polygon.points.get((i + 2) % n);
            if (plane(b, next, center) * polygon.winding <= 0 && distance2(center, b) > 0)
                return radial(center, b, radius);
            var previous = polygon.points.get((i + n - 1) % n);
            if (plane(previous, a, center) * polygon.winding >= 0) {
                float scale = polygon.winding * Math.max(0, radius / length + signed / (dx * dx + dy * dy));
                return new Penetration(dy * scale, -dx * scale);
            }
        }
        var a = polygon.points.get(closest);
        var b = polygon.points.get((closest + 1) % n);
        float length = polygon.edgeLengths[closest];
        if (length == 0 || minimum == Float.MAX_VALUE) return Penetration.NONE;
        float normalize = polygon.winding / length;
        return new Penetration(
                (b.y - a.y) * normalize * (radius + minimum), (a.x - b.x) * normalize * (radius + minimum));
    }

    private static float plane(Point a, Point b, Point point) {
        float nx = a.y - b.y, ny = b.x - a.x;
        return nx * point.x + ny * point.y - nx * a.x - ny * a.y;
    }

    private static Penetration radial(Point center, Point closest, float radius) {
        float dx = center.x - closest.x, dy = center.y - closest.y, distance = (float) Math.hypot(dx, dy);
        if (distance == 0 || distance >= radius) return Penetration.NONE;
        float scale = radius / distance - 1;
        return new Penetration(dx * scale, dy * scale);
    }

    private static Point nearest(Point p, Point a, Point b) {
        float dx = b.x - a.x, dy = b.y - a.y, length = dx * dx + dy * dy;
        float t = length == 0 ? 0 : Math.clamp(((p.x - a.x) * dx + (p.y - a.y) * dy) / length, 0, 1);
        return new Point(a.x + t * dx, a.y + t * dy);
    }
    /** Native actor shapes at two world poses, with a rounded damage-region expansion. */
    public static boolean overlaps(
            Object first,
            float x,
            float y,
            float rotation,
            Object second,
            float otherX,
            float otherY,
            float otherRotation,
            float expansion) {
        float c = (float) Math.cos(rotation),
                s = (float) Math.sin(rotation),
                oc = (float) Math.cos(otherRotation),
                os = (float) Math.sin(otherRotation);
        var localA = fromData(first, 0);
        if (localA.isEmpty()) return false;
        var localB = fromData(second, 0);
        if (localB.isEmpty()) return false;
        // Each compound part has one world pose for this query, independent of its counterpart.
        var posedB = new Geom[localB.size()];
        for (int i = 0; i < posedB.length; i++) posedB[i] = transform(localB.get(i), otherX, otherY, oc, os, 1);
        for (var a : localA) {
            var worldA = transform(a, x, y, c, s, 1);
            for (var worldB : posedB) {
                if (intersects(worldA, worldB)) return true;
                if (expansion <= 0) continue;
                if (worldA instanceof Circle circle) {
                    if (intersects(new Circle(circle.center, circle.radius + expansion), worldB)) return true;
                } else if (worldA instanceof Capsule capsule) {
                    if (intersects(new Capsule(capsule.a, capsule.b, capsule.radius + expansion), worldB)) return true;
                } else if (worldA instanceof Polygon polygon)
                    for (int i = 0; i < polygon.points.size(); i++)
                        if (intersects(
                                new Capsule(
                                        polygon.points.get(i),
                                        polygon.points.get((i + 1) % polygon.points.size()),
                                        expansion),
                                worldB)) return true;
            }
        }
        return false;
    }
    /** True only when this scene pack has no collision metadata (legacy fallback case). */
    public boolean isEmpty() {
        return !present;
    }
    /** Native floor tiles and floorTile placeables; absence never becomes invented ground. */
    public boolean floorSupported(float x, float y) {
        if (!present || !Float.isFinite(x) || !Float.isFinite(y)) return false;
        try {
            if (floorCells.containsKey(key(floor(x), floor(y)))) return true;
            var point = new Circle(new Point(x, y), 0);
            return floorShapes.stream()
                    .anyMatch(shape -> shape.bounds.near(x, y, 0) && intersects(shape.geometry, point));
        } catch (IllegalArgumentException outOfRange) {
            return false;
        }
    }

    /** Native elevation units of the floor tile under the point, or zero when it has no tile. */
    public int floorElevation(int x, int y) {
        Integer elevation = floorCells.get(key(x, y));
        return elevation == null ? 0 : elevation;
    }

    /** Native elevation units of the floor tile under a world point. */
    public int floorElevationAt(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return 0;
        return floorElevation(floor(x), floor(y));
    }

    /** Builds the projectile/entity view from the single compiled collision artifact. */
    public static SceneCollision fromMapCollision(MapCollision source) {
        var tiles = new HashMap<Long, Integer>(Math.max(16, source.tileCount() * 4 / 3));
        var keys = source.tileKeys();
        var masks = source.tileMasks();
        for (int i = 0; i < keys.length; i++) tiles.put(keys[i], masks[i]);
        var floorKeys = source.floorKeys();
        var floorElevations = source.floorElevations();
        var floors = new HashMap<Long, Integer>(Math.max(16, floorKeys.length * 4 / 3));
        for (int i = 0; i < floorKeys.length; i++) floors.put(floorKeys[i], floorElevations[i]);
        var floorShapes = new ArrayList<Obstacle>();
        var obstacles = new ArrayList<Obstacle>();
        for (var shape : source.shapes()) {
            var geometry = convert(shape.geometry());
            var obstacle = new Obstacle(shape.mask(), shape.source(), geometry, bounds(geometry));
            if (shape.mask() == 0) floorShapes.add(obstacle);
            else obstacles.add(obstacle);
        }
        return new SceneCollision(tiles, floors, floorShapes, obstacles, true);
    }

    private static Geom convert(MapCollision.Geom geometry) {
        if (geometry instanceof MapCollision.Circle c)
            return new Circle(new Point(c.center().x(), c.center().y()), c.radius());
        if (geometry instanceof MapCollision.Capsule c)
            return new Capsule(new Point(c.a().x(), c.a().y()), new Point(c.b().x(), c.b().y()), c.radius());
        if (geometry instanceof MapCollision.Polygon p)
            return new Polygon(p.points().stream()
                    .map(point -> new Point(point.x(), point.y()))
                    .toList());
        var rail = (MapCollision.Rail) geometry;
        return new Rail(
                new Point(rail.a().x(), rail.a().y()),
                new Point(rail.b().x(), rail.b().y()),
                new Bounds(
                        rail.gate().minX(),
                        rail.gate().minY(),
                        rail.gate().maxX(),
                        rail.gate().maxY()));
    }

    /** Loads an optional prepared collision file and verifies it belongs to this scene layout. */
    public static SceneCollision load(Path folder, String layoutHash) throws IOException {
        return SceneCollisionCodec.load(folder, layoutHash);
    }

    /** Returns true when this actor-local shape clears native static geometry at the pose. */
    public boolean clear(int mask, Object localShape, float x, float y, float rotation) {
        return clear(mask, localShape, x, y, rotation, java.util.Set.of());
    }

    public boolean clear(
            int mask, Object localShape, float x, float y, float rotation, java.util.Set<Integer> disabled) {
        if (mask == 0 || isEmpty()) return true;
        List<Geom> local;
        try {
            local = fromData(localShape, 0);
        } catch (RuntimeException invalid) {
            return false;
        }
        return clearAt(mask, local, x, y, rotation, disabled);
    }

    /** Samples a translated shape at 0.1-unit intervals to prevent projectile tunnelling. */
    public boolean clearSegment(
            int mask, Object localShape, float fromX, float fromY, float toX, float toY, float rotation) {
        return clearSegment(mask, localShape, fromX, fromY, toX, toY, rotation, java.util.Set.of());
    }

    public boolean clearSegment(
            int mask,
            Object localShape,
            float fromX,
            float fromY,
            float toX,
            float toY,
            float rotation,
            java.util.Set<Integer> disabled) {
        return clearSegment(mask, localShape, fromX, fromY, toX, toY, rotation, disabled, .1f);
    }
    /** Path planning may sample coarser than actual movement. A sample step no wider
     *  than the moving shape's footprint keeps consecutive samples overlapping, so an
     *  obstacle cannot be skipped between them. */
    public boolean clearSegment(
            int mask,
            Object localShape,
            float fromX,
            float fromY,
            float toX,
            float toY,
            float rotation,
            java.util.Set<Integer> disabled,
            float sampleStep) {
        if (mask == 0 || isEmpty()) return true;
        double distance = Math.hypot(toX - fromX, toY - fromY);
        if (!Double.isFinite(distance) || distance > 10_000) return false;
        if (!Float.isFinite(sampleStep) || sampleStep <= 0 || sampleStep > 1) return false;
        List<Geom> local;
        try {
            local = fromData(localShape, 0);
        } catch (RuntimeException invalid) {
            return false;
        }
        int steps = Math.max(1, (int) Math.ceil(distance / sampleStep));
        for (int i = 0; i <= steps; i++) {
            float t = (float) i / steps;
            if (!clearAt(mask, local, fromX + (toX - fromX) * t, fromY + (toY - fromY) * t, rotation, disabled))
                return false;
        }
        return true;
    }

    private boolean clearAt(
            int mask, List<Geom> local, float x, float y, float rotation, java.util.Set<Integer> disabled) {
        if (local.isEmpty() || !Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(rotation)) return false;
        float c = (float) Math.cos(rotation), s = (float) Math.sin(rotation);
        try {
            for (Geom geom : local) if (collides(mask, transform(geom, x, y, c, s, 1), disabled)) return false;
        } catch (RuntimeException invalid) {
            return false;
        }
        return true;
    }

    private boolean collides(int mask, Geom moving, java.util.Set<Integer> disabled) {
        Bounds b = bounds(moving);
        if (Math.abs((double) b.minX) > 1_000_000
                || Math.abs((double) b.minY) > 1_000_000
                || Math.abs((double) b.maxX) > 1_000_000
                || Math.abs((double) b.maxY) > 1_000_000) return true;
        int minX = floor(b.minX), maxX = floor(b.maxX), minY = floor(b.minY), maxY = floor(b.maxY);
        if ((long) (maxX - minX + 1) * (maxY - minY + 1) > 1_000_000) return true;
        for (int cy = minY; cy <= maxY; cy++)
            for (int cx = minX; cx <= maxX; cx++) {
                Integer flags = tiles.get(key(cx, cy));
                if (flags != null && (flags & mask) != 0 && intersects(moving, rectangle(cx, cy, cx + 1, cy + 1)))
                    return true;
            }
        for (Obstacle obstacle : grid.query(b))
            if ((obstacle.mask & mask) != 0
                    && !disabled.contains(obstacle.source)
                    && intersects(moving, obstacle.geometry)) return true;
        return false;
    }

    private static List<Geom> fromData(Object value, int depth) {
        if (depth > 32 || !(value instanceof FireCatalog.DataValue data))
            throw new IllegalArgumentException("Unknown actor collision shape");
        String type = data.type();
        if (type.endsWith("$TransformedShape") || type.endsWith("$Transformed")) {
            Object transform = SceneDamage.field(data, "transform"),
                    translation = SceneDamage.field(transform, "_translation");
            float tx = SceneDamage.number(translation, "x", 0),
                    ty = SceneDamage.number(translation, "y", 0),
                    r = SceneDamage.number(transform, "_rotation", 0),
                    scale = SceneDamage.number(transform, "_scale", 1);
            List<Geom> child = fromData(SceneDamage.field(data, "shape"), depth + 1);
            float c = (float) Math.cos(r), s = (float) Math.sin(r);
            return child.stream().map(g -> transform(g, tx, ty, c, s, scale)).toList();
        }
        if (type.endsWith("$Compound")) {
            Object raw = SceneDamage.field(data, "shapes");
            if (!(raw instanceof FireCatalog.ListValue list))
                throw new IllegalArgumentException("Invalid compound shape");
            var out = new ArrayList<Geom>();
            for (Object child : list.values()) out.addAll(fromData(child, depth + 1));
            return out;
        }
        if (type.endsWith("$Circle")) return List.of(new Circle(new Point(0, 0), positive(number(data, "radius"))));
        if (type.endsWith("$Point")) return List.of(new Circle(new Point(0, 0), 0));
        if (type.endsWith("$Rectangle")) {
            float w = positive(number(data, "width")), h = positive(number(data, "height"));
            return List.of(rectangle(-w / 2, -h / 2, w / 2, h / 2));
        }
        if (type.endsWith("$Capsule")) {
            float r = positive(number(data, "radius")), half = positive(number(data, "length")) / 2;
            return List.of(new Capsule(new Point(-half, 0), new Point(half, 0), r));
        }
        if (type.endsWith("$Segment")) {
            float half = positive(number(data, "length")) / 2;
            return List.of(new Capsule(new Point(-half, 0), new Point(half, 0), 0));
        }
        if (type.endsWith("$Polygon")) {
            Object raw = SceneDamage.field(data, "vertices");
            if (!(raw instanceof FireCatalog.ListValue list)
                    || list.values().size() < 3
                    || list.values().size() > 4096) throw new IllegalArgumentException("Invalid polygon");
            var points = new ArrayList<Point>();
            for (Object vertex : list.values()) points.add(new Point(number(vertex, "x"), number(vertex, "y")));
            return List.of(new Polygon(points));
        }
        throw new IllegalArgumentException("Unsupported actor collision shape: " + type);
    }

    private static float number(Object value, String field) {
        Object raw = SceneDamage.field(value, field);
        if (!(raw instanceof Number n) || !Float.isFinite(n.floatValue()))
            throw new IllegalArgumentException("Invalid shape number " + field);
        return n.floatValue();
    }

    static float positive(float value) {
        if (value < 0) throw new IllegalArgumentException("Negative shape dimension");
        return value;
    }

    private static Geom transform(Geom g, float x, float y, float c, float s, float scale) {
        if (!Float.isFinite(scale)) throw new IllegalArgumentException("Invalid shape scale");
        if (g instanceof Circle circle)
            return new Circle(point(circle.center, x, y, c, s, scale), circle.radius * Math.abs(scale));
        if (g instanceof Capsule capsule)
            return new Capsule(
                    point(capsule.a, x, y, c, s, scale),
                    point(capsule.b, x, y, c, s, scale),
                    capsule.radius * Math.abs(scale));
        Polygon polygon = (Polygon) g;
        return new Polygon(
                polygon.points.stream().map(p -> point(p, x, y, c, s, scale)).toList());
    }

    private static Point point(Point p, float x, float y, float c, float s, float scale) {
        float px = p.x * scale, py = p.y * scale;
        return new Point(x + px * c - py * s, y + px * s + py * c);
    }

    private static int floor(float value) {
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE)
            throw new IllegalArgumentException("Collision coordinates out of range");
        return (int) Math.floor(value);
    }

    static long key(int x, int y) {
        return ((long) x << 32) ^ (y & 0xffffffffL);
    }

    static Bounds bounds(Geom g) {
        if (g instanceof Rail r) return r.gate;
        if (g instanceof Circle c)
            return new Bounds(
                    c.center.x - c.radius, c.center.y - c.radius, c.center.x + c.radius, c.center.y + c.radius);
        if (g instanceof Capsule c)
            return new Bounds(
                    Math.min(c.a.x, c.b.x) - c.radius,
                    Math.min(c.a.y, c.b.y) - c.radius,
                    Math.max(c.a.x, c.b.x) + c.radius,
                    Math.max(c.a.y, c.b.y) + c.radius);
        Polygon p = (Polygon) g;
        float minX = Float.POSITIVE_INFINITY, minY = minX, maxX = Float.NEGATIVE_INFINITY, maxY = maxX;
        for (Point v : p.points) {
            minX = Math.min(minX, v.x);
            minY = Math.min(minY, v.y);
            maxX = Math.max(maxX, v.x);
            maxY = Math.max(maxY, v.y);
        }
        return new Bounds(minX, minY, maxX, maxY);
    }

    private static Polygon rectangle(float x0, float y0, float x1, float y1) {
        return new Polygon(List.of(new Point(x0, y0), new Point(x1, y0), new Point(x1, y1), new Point(x0, y1)));
    }

    private static boolean intersects(Geom a, Geom b) {
        if (a instanceof Rail rail) return railIntersects(rail, b);
        if (b instanceof Rail rail) return railIntersects(rail, a);
        if (a instanceof Circle x && b instanceof Circle y)
            return distance2(x.center, y.center) <= sq(x.radius + y.radius);
        if (a instanceof Circle x && b instanceof Polygon y) return circlePolygon(x, y);
        if (a instanceof Polygon x && b instanceof Circle y) return circlePolygon(y, x);
        if (a instanceof Capsule x && b instanceof Circle y)
            return pointSegment2(y.center, x.a, x.b) <= sq(x.radius + y.radius);
        if (a instanceof Circle x && b instanceof Capsule y)
            return pointSegment2(x.center, y.a, y.b) <= sq(x.radius + y.radius);
        if (a instanceof Capsule x && b instanceof Capsule y)
            return segmentDistance2(x.a, x.b, y.a, y.b) <= sq(x.radius + y.radius);
        if (a instanceof Capsule x && b instanceof Polygon y) return capsulePolygon(x, y);
        if (a instanceof Polygon x && b instanceof Capsule y) return capsulePolygon(y, x);
        return polygonsIntersect((Polygon) a, (Polygon) b);
    }
    /** Native two-vertex polygon: circle planes extend to the containing compound's bounds. */
    private static boolean railIntersects(Rail rail, Geom moving) {
        if (!rail.gate.intersects(bounds(moving))) return false;
        if (moving instanceof Circle circle) {
            double dx = rail.b.x - rail.a.x, dy = rail.b.y - rail.a.y;
            double cross = dx * (circle.center.y - rail.a.y) - dy * (circle.center.x - rail.a.x);
            return cross * cross <= sq(circle.radius) * (dx * dx + dy * dy);
        }
        if (moving instanceof Capsule capsule) {
            float signed = (rail.a.y - rail.b.y) * capsule.a.x
                    + (rail.b.x - rail.a.x) * capsule.a.y
                    - (rail.a.y - rail.b.y) * rail.a.x
                    - (rail.b.x - rail.a.x) * rail.a.y;
            return signed == 0 || segmentDistance2(rail.a, rail.b, capsule.a, capsule.b) <= sq(capsule.radius);
        }
        if (moving instanceof Polygon polygon) {
            if (inside(rail.a, polygon) || inside(rail.b, polygon)) return true;
            for (int i = 0; i < polygon.points.size(); i++)
                if (segmentsIntersect(
                        rail.a, rail.b, polygon.points.get(i), polygon.points.get((i + 1) % polygon.points.size())))
                    return true;
            return false;
        }
        var other = (Rail) moving;
        return segmentsIntersect(rail.a, rail.b, other.a, other.b);
    }

    private static boolean circlePolygon(Circle circle, Polygon poly) {
        if (inside(circle.center, poly)) return true;
        for (int i = 0; i < poly.points.size(); i++)
            if (pointSegment2(circle.center, poly.points.get(i), poly.points.get((i + 1) % poly.points.size()))
                    <= sq(circle.radius)) return true;
        return false;
    }

    private static boolean capsulePolygon(Capsule cap, Polygon poly) {
        if (inside(cap.a, poly) || inside(cap.b, poly)) return true;
        for (int i = 0; i < poly.points.size(); i++)
            if (segmentDistance2(cap.a, cap.b, poly.points.get(i), poly.points.get((i + 1) % poly.points.size()))
                    <= sq(cap.radius)) return true;
        return false;
    }

    private static boolean polygonsIntersect(Polygon a, Polygon b) {
        for (int i = 0; i < a.points.size(); i++)
            for (int j = 0; j < b.points.size(); j++)
                if (segmentsIntersect(
                        a.points.get(i),
                        a.points.get((i + 1) % a.points.size()),
                        b.points.get(j),
                        b.points.get((j + 1) % b.points.size()))) return true;
        return inside(a.points.getFirst(), b) || inside(b.points.getFirst(), a);
    }

    private static boolean inside(Point p, Polygon poly) {
        boolean in = false;
        for (int i = 0, j = poly.points.size() - 1; i < poly.points.size(); j = i++) {
            Point a = poly.points.get(j), b = poly.points.get(i);
            if (pointSegment2(p, a, b) < 1e-12) return true;
            if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) in = !in;
        }
        return in;
    }

    private static boolean segmentsIntersect(Point a, Point b, Point c, Point d) {
        double o1 = orient(a, b, c), o2 = orient(a, b, d), o3 = orient(c, d, a), o4 = orient(c, d, b);
        if ((o1 == 0 && pointSegment2(c, a, b) < 1e-12)
                || (o2 == 0 && pointSegment2(d, a, b) < 1e-12)
                || (o3 == 0 && pointSegment2(a, c, d) < 1e-12)
                || (o4 == 0 && pointSegment2(b, c, d) < 1e-12)) return true;
        return (o1 > 0) != (o2 > 0) && (o3 > 0) != (o4 > 0);
    }

    private static double orient(Point a, Point b, Point c) {
        return (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x);
    }

    private static double pointSegment2(Point p, Point a, Point b) {
        double dx = b.x - a.x,
                dy = b.y - a.y,
                len = dx * dx + dy * dy,
                t = len == 0 ? 0 : Math.max(0, Math.min(1, ((p.x - a.x) * dx + (p.y - a.y) * dy) / len));
        return sq(p.x - a.x - t * dx) + sq(p.y - a.y - t * dy);
    }

    private static double segmentDistance2(Point a, Point b, Point c, Point d) {
        if (segmentsIntersect(a, b, c, d)) return 0;
        return Math.min(
                Math.min(pointSegment2(a, c, d), pointSegment2(b, c, d)),
                Math.min(pointSegment2(c, a, b), pointSegment2(d, a, b)));
    }

    private static double distance2(Point a, Point b) {
        return sq(a.x - b.x) + sq(a.y - b.y);
    }

    private static double sq(double x) {
        return x * x;
    }

    interface Geom {}

    record Point(float x, float y) {
        Point {
            if (!Float.isFinite(x) || !Float.isFinite(y)) throw new IllegalArgumentException("Non-finite point");
        }
    }

    record Rail(Point a, Point b, Bounds gate) implements Geom {
        Rail {
            if (a.x == b.x && a.y == b.y
                    || gate.minX > gate.maxX
                    || gate.minY > gate.maxY
                    || a.x < gate.minX
                    || a.x > gate.maxX
                    || a.y < gate.minY
                    || a.y > gate.maxY
                    || b.x < gate.minX
                    || b.x > gate.maxX
                    || b.y < gate.minY
                    || b.y > gate.maxY) throw new IllegalArgumentException("Invalid native rail polygon");
        }
    }

    record Circle(Point center, float radius) implements Geom {
        Circle {
            if (!Float.isFinite(radius) || radius < 0) throw new IllegalArgumentException("Invalid circle");
        }
    }

    record Capsule(Point a, Point b, float radius) implements Geom {
        Capsule {
            if (!Float.isFinite(radius) || radius < 0) throw new IllegalArgumentException("Invalid capsule");
        }
    }

    static final class Polygon implements Geom {
        final List<Point> points;
        final float winding;
        final float[] edgeLengths;

        Polygon(List<Point> points) {
            this.points = List.copyOf(points);
            if (points.size() < 2 || points.size() > 4096) throw new IllegalArgumentException("Invalid polygon");
            edgeLengths = new float[points.size()];
            double area = 0;
            for (int i = 0; i < points.size(); i++) {
                var a = points.get(i);
                var b = points.get((i + 1) % points.size());
                area += (double) a.x * b.y - (double) b.x * a.y;
                float nx = a.y - b.y, ny = b.x - a.x;
                edgeLengths[i] = (float) Math.sqrt(nx * nx + ny * ny);
            }
            winding = area >= 0 ? 1 : -1;
        }
    }

    record Bounds(float minX, float minY, float maxX, float maxY) {
        boolean intersects(Bounds other) {
            return maxX >= other.minX && minX <= other.maxX && maxY >= other.minY && minY <= other.maxY;
        }

        boolean near(float x, float y, float radius) {
            return x + radius >= minX && x - radius <= maxX && y + radius >= minY && y - radius <= maxY;
        }
    }

    record Obstacle(int mask, int source, Geom geometry, Bounds bounds) {
        Obstacle(int mask, Geom geometry) {
            this(mask, 0, geometry, SceneCollision.bounds(geometry));
        }
    }
    /** Uniform 4-unit broadphase; a scene query touches only nearby placeables. */
    private static final class Grid {
        private static final float CELL = 4f;
        private final float originX, originY;
        private final int width, height;
        private final List<List<Obstacle>> buckets;

        Grid(List<Obstacle> obstacles) {
            float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
            for (Obstacle obstacle : obstacles) {
                minX = Math.min(minX, obstacle.bounds.minX);
                minY = Math.min(minY, obstacle.bounds.minY);
            }
            if (!Float.isFinite(minX)) {
                originX = originY = 0;
                width = height = 1;
                buckets = List.of(List.of());
                return;
            }
            originX = minX - CELL;
            originY = minY - CELL;
            float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
            for (Obstacle obstacle : obstacles) {
                maxX = Math.max(maxX, obstacle.bounds.maxX);
                maxY = Math.max(maxY, obstacle.bounds.maxY);
            }
            width = Math.max(1, (int) Math.ceil((maxX - minX) / CELL) + 2);
            height = Math.max(1, (int) Math.ceil((maxY - minY) / CELL) + 2);
            if ((long) width * height > 4_000_000) throw new IllegalArgumentException("Collision bounds are too large");
            buckets = new ArrayList<>(width * height);
            for (int i = 0; i < width * height; i++) buckets.add(new ArrayList<>());
            for (Obstacle obstacle : obstacles) {
                int x0 = Math.max(0, (int) Math.floor((obstacle.bounds.minX - originX) / CELL));
                int x1 = Math.min(width - 1, (int) Math.floor((obstacle.bounds.maxX - originX) / CELL));
                int y0 = Math.max(0, (int) Math.floor((obstacle.bounds.minY - originY) / CELL));
                int y1 = Math.min(height - 1, (int) Math.floor((obstacle.bounds.maxY - originY) / CELL));
                for (int y = y0; y <= y1; y++)
                    for (int x = x0; x <= x1; x++) buckets.get(y * width + x).add(obstacle);
            }
        }

        List<Obstacle> query(Bounds bounds) {
            int x0 = Math.max(0, (int) Math.floor((bounds.minX - originX) / CELL));
            int x1 = Math.min(width - 1, (int) Math.floor((bounds.maxX - originX) / CELL));
            int y0 = Math.max(0, (int) Math.floor((bounds.minY - originY) / CELL));
            int y1 = Math.min(height - 1, (int) Math.floor((bounds.maxY - originY) / CELL));
            if (x1 < x0 || y1 < y0) return List.of();
            if (x0 == x1 && y0 == y1) return buckets.get(y0 * width + x0);
            var result = new ArrayList<Obstacle>();
            for (int y = y0; y <= y1; y++)
                for (int x = x0; x <= x1; x++)
                    for (Obstacle obstacle : buckets.get(y * width + x))
                        if (obstacle.bounds.intersects(bounds) && !result.contains(obstacle)) result.add(obstacle);
            return result;
        }
    }
}
