package perfecthitbox;

import java.util.*;

/** One snapshot of the scene. The caller supplies only valid poses in a common coordinate system. */
public final class SurfaceIndex {
    public record TargetHit(UUID entity, Hit hit) {}

    /** Direct scan guarded by the bounds of the entire emitted model, including extensions. */
    public static final class Target {
        private final Surface surface;
        private final Vec origin;
        private final boolean accelerated;
        private final Bounds bounds = new Bounds();

        public Target(Vec origin, Surface surface) {
            this.surface = surface;
            this.origin = origin;
            var xyz = surface.xyz();
            accelerated = surface.faceCount() >= NativeGeometry.MIN_FACES && NativeGeometry.bounds(surface, bounds);
            if (!accelerated) {
                for (int i=0; i<xyz.length; i+=3) bounds.include(xyz, i);
            }
        }

        public Optional<Hit> first(Ray ray, double wallDistance) {
            Vec o = ray.origin();
            var local = new Ray(new Vec(o.x()-origin.x(), o.y()-origin.y(), o.z()-origin.z()),
                    ray.unitDirection(), ray.reach());
            if (!Double.isFinite(bounds.near(local, wallDistance))) return Optional.empty();
            return accelerated ? NativeGeometry.first(local, surface, wallDistance)
                    : Direct.first(local, surface, wallDistance);
        }
    }

    private final Map<UUID, Target> targets = new LinkedHashMap<>();

    public void put(UUID entity, Vec origin, Surface surface) {
        targets.put(entity, new Target(origin, surface));
    }

    public Optional<TargetHit> first(Ray ray, double wallDistance) {
        TargetHit best = null;
        for (var entry : targets.entrySet()) {
            var hit = entry.getValue().first(ray, wallDistance).orElse(null);
            if (hit != null && (best == null || hit.distance() < best.hit.distance()))
                best = new TargetHit(entry.getKey(), hit);
        }
        return Optional.ofNullable(best);
    }
}
