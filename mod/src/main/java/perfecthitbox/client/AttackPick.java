package perfecthitbox.client;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import perfecthitbox.*;

/** Diagnostic of an accepted click. All state belongs to the client thread. */
public final class AttackPick {
    public enum Source { CLICK, DISPLAYED, UNAVAILABLE, INVALID }
    public record Entry(UUID entity, Source source, Hit hit) {}
    public record Result(long sequence, long displayFrame, Ray ray, double wallDistance,
                         UUID vanillaEntity, List<Entry> entries, long elapsedNs) {
        public Result { entries=List.copyOf(entries); }
    }

    private static Result latest;
    private static long sequence;
    private AttackPick() {}
    public static Optional<Result> latest() { return Optional.ofNullable(latest); }
    static void reset() { latest=null; }

    static Entry fresh(UUID id,Preload.Placed placed,Ray ray,double wall) {
        Hit hit=placed.pose().first(placed.origin(),ray,wall).orElse(null);
        if (hit!=null) {
            double t=hit.distance();
            if (hit.face()<0 || !Double.isFinite(t) || t<0) return new Entry(id,Source.INVALID,null);
            if (t>ray.reach() || t>=Direct.exclusiveWallLimit(wall)) hit=null;
        }
        return new Entry(id,Source.CLICK,hit);
    }

    private static Entry sample(Minecraft mc,Entity entity,Ray ray,double wall) {
        try {
            if (Preload.hasAdapters()) {
                var renderer=mc.getEntityRenderDispatcher().getRenderer(entity);
                var placed=Preload.atClick(renderer,entity,ray.origin());
                if (placed!=null) return fresh(entity.getUUID(),placed,ray,wall);
            }
            return ShadowPick.displayed(entity,ray,wall);
        } catch (RuntimeException | LinkageError error) {
            return new Entry(entity.getUUID(),Source.INVALID,null);
        }
    }

    public static void capture() {
        latest=null;
        long start=System.nanoTime();
        try {
            var mc=Minecraft.getInstance();
            Entity camera=mc.getCameraEntity();
            if (camera==null || mc.level==null || mc.player==null || camera.level()!=mc.level) return;
            double reach=mc.player.entityInteractionRange();
            if (!(reach>0 && Double.isFinite(reach))) return;
            // Tick input uses partial=1. The preceding render may have used a
            // different camera, reach, interpolation, terrain or animation.
            var eye=camera.getEyePosition(1);
            var view=camera.getViewVector(1).normalize();
            var ray=new Ray(new Vec(eye.x,eye.y,eye.z),new Vec(view.x,view.y,view.z),reach);
            var terrain=camera.pick(Math.max(mc.player.blockInteractionRange(),reach),1,false);
            double wall=terrain.getType()==HitResult.Type.MISS ? Double.POSITIVE_INFINITY
                    : eye.distanceTo(terrain.getLocation());
            UUID vanilla=mc.hitResult instanceof EntityHitResult e ? e.getEntity().getUUID() : null;
            var entries=new ArrayList<Entry>();
            // Inspect loaded pickable entities only on a click. Vanilla bounds
            // cannot rule out overhanging geometry such as a wing or tail.
            for (Entity entity:mc.level.entitiesForRendering()) {
                if (entity==camera || entity==mc.player || entity.isRemoved() || entity.isSpectator()
                        || !entity.isPickable() || entity.isInvisibleTo(mc.player)) continue;
                entries.add(sample(mc,entity,ray,wall));
            }
            latest=new Result(++sequence,Capture.frame(),ray,wall,vanilla,entries,System.nanoTime()-start);
        } catch (RuntimeException | LinkageError error) {
            LogUtils.getLogger().warn("Discarding failed diagnostic click",error);
        }
    }
}
