package perfecthitbox.client;

import com.mojang.logging.LogUtils;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Matrix4f;
import perfecthitbox.*;

/** Diagnostic only. No writes to the native result. All state belongs to the client thread. */
@EventBusSubscriber(modid = "perfecthitbox", value = Dist.CLIENT)
public final class ShadowPick {
    public enum Status { READY, MISSING, INVALID, AMBIGUOUS, EMPTY, BUDGET, MOVED, RESIZED, REMOVED, TELEPORT }
    public record Request(Ray ray, long frame, double wallDistance, long requestedNs) {}
    /** Hit is null on a geometric miss. A non-READY reading means there was no usable query. */
    public record Reading(Status status, PoseKey key, Vec origin, long startedNs, long finishedNs, Hit hit) {}
    public record Candidate(UUID entity, Reading atPick, Reading prediction, Reading atEnd) {}
    public record Frame(Request request, List<Candidate> candidates, int overflow,
                        long pickWorkNs, long endWorkNs, long completedNs, long updateNs) {}

    private static float scale(Entity entity) {
        return entity instanceof LivingEntity living ? living.getScale() : 1;
    }

    record Placement(PoseKey key, Entity entity, Vec origin, Vec3 position, float width, float height, float size) {
        Status state() {
            if (entity.isRemoved()) return Status.REMOVED;
            if (!entity.position().equals(position)) return Status.MOVED;
            if (entity.getBbWidth() != width || entity.getBbHeight() != height || scale(entity) != size)
                return Status.RESIZED;
            return Status.READY;
        }
    }
    private record Pose(Placement placement, Status status, long startedNs, long finishedNs,
                        SurfaceIndex.Target target, Preload.Frame prepared) {}
    private record Before(Reading exact, Reading prediction) {}

    private static final int LIMIT = 512;
    private static final PoseStore store = new PoseStore();
    private static final Map<UUID, Before> before = new LinkedHashMap<>();
    private static final List<UUID> pickIds = new ArrayList<>();
    private static final Map<UUID, Status> discarded = new HashMap<>();
    private static Map<UUID, Pose> current = new LinkedHashMap<>(), previous = new LinkedHashMap<>();
    private static long worldEpoch, resourceEpoch, pickWorkNs, updateNs;
    private static ClientLevel world;
    private static Entity rendering;
    private static double cameraX, cameraY, cameraZ;
    private static boolean active;
    private static int overflow;
    private static Request request;
    private static Frame latest;

    private ShadowPick() {}

    public static Optional<Frame> latest() { return Optional.ofNullable(latest); }

    private static void reset() {
        AttackPick.reset();
        store.clear();
        Preload.clearBuffers();
        Capture.resetSizes();
        current.clear();
        previous.clear();
        before.clear();
        pickIds.clear();
        discarded.clear();
        latest = null;
        request = null;
        leave();
    }

    public static void reload() {
        Preload.reload();
        resourceEpoch++;
        reset();
    }

    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide() && (event.getLevel() == world || !Capture.tracking())) {
            reset();
            world = null;
        }
    }

    @SubscribeEvent public static void remove(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getLevel() == world)
            discard(event.getEntity().getUUID(), Status.REMOVED);
    }

    public static void teleport(int id) {
        if (world != null && world.getEntity(id) instanceof Entity entity)
            discard(entity.getUUID(), Status.TELEPORT);
    }

    private static void discard(UUID id, Status reason) {
        current.remove(id);
        previous.remove(id);
        before.remove(id);
        store.remove(id);
        Capture.forget(id);
        if (discarded.size() < LIMIT) discarded.put(id, reason);
    }

    static void start(long frame) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != world) {
            reset();
            worldEpoch++;
            world = level;
        }
        active = level != null;
        request = null;
        latest = null;
        overflow = 0;
        updateNs = 0;
        before.clear();
        store.advance(frame);
        var spare = previous;
        previous = current;
        current = spare;
        // A public Reading carries only immutable values. The retired geometry
        // is now two frames old, so neither the pick nor prediction can use it.
        for (Pose pose:current.values()) if (pose.prepared!=null) pose.prepared.close();
        current.clear();
    }

    public static void enter(Entity entity, double x, double y, double z) {
        DebugMesh.enter(entity);
        if(!Capture.tracking())return;
        rendering = entity;
        cameraX=x;
        cameraY=y;
        cameraZ=z;
    }

    public static void leave() { rendering = null; DebugMesh.leave(); }

    private static PoseKey key(UUID id, long frame) {
        return new PoseKey(worldEpoch, id, frame, resourceEpoch);
    }

    private static boolean matches(PoseKey key, UUID id, long frame) {
        return key.worldEpoch()==worldEpoch && key.resourceEpoch()==resourceEpoch &&
            key.frame()==frame && key.entity().equals(id);
    }

    static Placement placement(UUID id, Matrix4f matrix) {
        // Only LevelRenderer dispatches count, never GUI previews or nested entities.
        Entity e = rendering;
        if (!active || e == null || !id.equals(e.getUUID()) || e.level() != world) return null;
        // The stack is translated relative to the render camera, which can differ from
        // the eye. Retain the dispatcher's actual render offset without calling it twice.
        Vec origin = new Vec(cameraX+matrix.m30(), cameraY+matrix.m31(), cameraZ+matrix.m32());
        return new Placement(key(id, Capture.frame()), e, origin, e.position(), e.getBbWidth(), e.getBbHeight(), scale(e));
    }

    static void aim(Placement placement, Preload.Frame prepared) {
        if (request!=null && request.frame==placement.key.frame())
            prepared.aim(placement.origin,request.ray);
    }

    static void publish(Placement placement, Capture.Sample sample, Preload.Frame prepared, boolean raw) {
        UUID id = sample.id();
        if (!matches(placement.key,id,Capture.frame()) || placement.entity.isRemoved()) return;
        if (!current.containsKey(id) && current.size() >= LIMIT) {
            overflow++;
            return;
        }
        long start = System.nanoTime();
        Status status;
        SurfaceIndex.Target target = null;
        if (sample.invalid()) status = Status.INVALID;
        else if (sample.ambiguous()) status = Status.AMBIGUOUS;
        else if (prepared!=null && !raw) {
            if (prepared.empty()) status=Status.EMPTY;
            else status=store.reserve(placement.key,prepared.bytes()) ? Status.READY : Status.BUDGET;
        }
        else if (sample.surface().isEmpty()) status = Status.EMPTY;
        else {
            store.put(placement.key, sample.surface().get());
            status = store.current(placement.key).isPresent() ? Status.READY : Status.BUDGET;
            if (status == Status.READY)
                target = new SurfaceIndex.Target(placement.origin, sample.surface().get());
        }
        if (raw && prepared!=null) {
            // The target already owns all retained vertices. Only its prefix
            // length and separation bound can still be needed for prediction.
            prepared.close();
            if (!prepared.trimmed()) prepared=null;
        }
        current.put(id, new Pose(placement, status, sample.startedNs(), sample.finishedNs(), target, status==Status.READY ? prepared : null));
        updateNs += System.nanoTime() - start;
    }

    public static void trace(Entity cameraEntity, float partial, double reach, HitResult terrain) {
        // Minecraft.tick also picks outside of rendering. It has no matching render frame.
        if (!active || request != null) return;
        try {
            Vec3 eye = cameraEntity.getEyePosition(partial);
            Vec3 d = cameraEntity.getViewVector(partial).normalize();
            double wall = terrain.getType() == HitResult.Type.MISS
                ? Double.POSITIVE_INFINITY : eye.distanceTo(terrain.getLocation());
            observe(new Ray(new Vec(eye.x, eye.y, eye.z), new Vec(d.x, d.y, d.z), reach), Capture.frame(), wall);
        } catch (RuntimeException error) {
            request = null;
            LogUtils.getLogger().warn("Discarding failed shadow pick", error);
        }
    }

    private static final Reading[] MISSING = Arrays.stream(Status.values())
        .map(s -> new Reading(s,null,null,0,0,null)).toArray(Reading[]::new);
    private static Reading missing(Status reason) { return MISSING[reason.ordinal()]; }

    // The last completed display snapshot is never a prediction of the new tick.
    static AttackPick.Entry displayed(Entity entity, Ray ray, double wall) {
        UUID id=entity.getUUID();
        Pose pose=current.get(id);
        if (latest==null || active || entity.level()!=world || pose==null ||
                pose.placement.entity!=entity || pose.status!=Status.READY ||
                !matches(pose.placement.key,id,Capture.frame()) ||
                pose.placement.state()!=Status.READY || !store.contains(pose.placement.key) ||
                (pose.prepared!=null && !pose.prepared.covers(pose.placement.origin,ray)))
            return new AttackPick.Entry(id,AttackPick.Source.UNAVAILABLE,null);
        return new AttackPick.Entry(id,AttackPick.Source.DISPLAYED,intersect(pose,ray,wall));
    }

    private static Hit intersect(Pose pose,Ray ray,double wall) {
        if (pose.target==null)
            return pose.prepared.first(pose.placement.origin,ray,wall).orElse(null);
        Hit hit=pose.target.first(ray,wall).orElse(null);
        return pose.prepared==null ? hit : pose.prepared.restore(hit);
    }

    private static Reading read(UUID id, Pose pose, long frame) {
        if (pose == null) return missing(discarded.getOrDefault(id, Status.MISSING));
        Placement p = pose.placement;
        if (!matches(p.key,id,frame)) return missing(Status.MISSING);
        Status state = p.state();
        if (state != Status.READY) return missing(state);
        Hit hit = null;
        if (pose.status == Status.READY) {
            if (!store.contains(p.key)) return missing(Status.MISSING);
            try {
                if (pose.prepared!=null && request.frame!=frame && !pose.prepared.covers(p.origin,request.ray))
                    return missing(Status.MISSING);
                hit=intersect(pose,request.ray,request.wallDistance);
            } catch (RuntimeException | LinkageError failure) {
                return missing(Status.INVALID);
            }
        }
        return new Reading(pose.status, p.key, p.origin, pose.startedNs, pose.finishedNs, hit);
    }

    public static void observe(Ray ray, long frame, double wallDistance) {
        if (!active || frame != Capture.frame() || request != null) return;
        request = new Request(ray, frame, wallDistance, System.nanoTime());
        // Snapshot before iterating because discard can remove a previous entry.
        pickIds.clear();
        for (UUID id:previous.keySet()) pickIds.add(id);
        for (UUID id:current.keySet()) if (!previous.containsKey(id)) pickIds.add(id);
        for (UUID id : pickIds) {
            Pose old = previous.get(id);
            if (old != null && !current.containsKey(id)) {
                Status state = old.placement.state();
                if (state != Status.READY) discard(id, state);
            }
            before.put(id, new Before(read(id, current.get(id), frame), read(id, previous.get(id), frame - 1)));
        }
        pickWorkNs = System.nanoTime() - request.requestedNs;
    }

    static void finish() {
        active = false;
        leave();
        if (request == null) return;
        long start = System.nanoTime();
        try {
            List<Candidate> results = new ArrayList<>(Math.max(current.size(),before.size()));
            for (var entry : current.entrySet()) {
                UUID id=entry.getKey();
                Before prior = before.get(id);
                Reading absent = missing(discarded.getOrDefault(id, Status.MISSING));
                results.add(new Candidate(id, prior == null ? absent : prior.exact,
                    prior == null ? absent : prior.prediction, read(id, entry.getValue(), request.frame)));
            }
            for (var entry : before.entrySet()) {
                UUID id=entry.getKey();
                if (!current.containsKey(id)) {
                    Before prior=entry.getValue();
                    results.add(new Candidate(id,prior.exact,prior.prediction,
                        missing(discarded.getOrDefault(id,Status.MISSING))));
                }
            }
            long end = System.nanoTime();
            latest = new Frame(request, List.copyOf(results), overflow, pickWorkNs, end-start, end, updateNs);
        } catch (RuntimeException error) {
            LogUtils.getLogger().warn("Discarding failed frame observation", error);
        } finally {
            discarded.clear();
        }
    }
}
