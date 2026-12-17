package perfecthitbox.client;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import perfecthitbox.*;

/** Fresh click samples. The server independently decides whether to accept the proposal. */
public final class AttackPick {
    public enum Source { CLICK, CLICK_VISUAL, DISPLAYED, UNAVAILABLE, INVALID }
    private static final boolean RESAMPLE=Boolean.parseBoolean(System.getProperty("perfecthitbox.resample","true"));
    public record Entry(UUID entity, Source source, Hit hit,LocalFace face) {
        public Entry(UUID entity, Source source, Hit hit){this(entity,source,hit,null);}
    }
    public record Result(long sequence, long displayFrame, Ray ray, double wallDistance,
                         UUID vanillaEntity, List<Entry> entries, long elapsedNs) {
        public Result { entries=List.copyOf(entries); }
    }

    private static Result latest;
    private static long sequence;
    private AttackPick() {}
    public static Optional<Result> latest() { return Optional.ofNullable(latest); }
    public static HitResult select(HitResult vanilla) {
        var mc=Minecraft.getInstance();
        if (ClickGeometry.sampling() || mc.player==null || mc.level==null || mc.player.isSpectator()
                || mc.getCameraEntity()!=mc.player || mc.getConnection()==null
                || !(mc.hasSingleplayerServer() || mc.getConnection().hasChannel(PerfectHitbox.Combat.TYPE)))
            return vanilla;
        if(vanilla instanceof EntityHitResult nativeHit && Melee.root(nativeHit.getEntity())==null)return vanilla;
        capture();
        if(latest==null)return vanilla;
        var eye=mc.player.getEyePosition(1);
        var look=mc.player.getViewVector(1).normalize();
        Entity selected=null;
        LocalFace face=null;
        double best=Double.POSITIVE_INFINITY;
        boolean measuredVanilla=false;
        var nativeMob=vanilla instanceof EntityHitResult e?Melee.root(e.getEntity()):null;
        for(Entry entry:latest.entries()) {
            if(entry.source()!=Source.CLICK && entry.source()!=Source.CLICK_VISUAL)continue;
            if(nativeMob!=null && nativeMob.getUUID().equals(entry.entity()))measuredVanilla=true;
            if(entry.hit()==null || entry.hit().distance()>=best)continue;
            Entity entity=null;
            for(Entity loaded:mc.level.entitiesForRendering())
                if(loaded.getUUID().equals(entry.entity())){entity=loaded;break;}
            if(!(entity instanceof Mob mob))continue;
            if(mob.isMultipartEntity()){
                var part=Melee.parts(mob,eye,look,latest.ray().reach());
                if(part!=null)entity=part.entity();
                else if(!Melee.canTargetBody(mob))continue;
            }
            best=entry.hit().distance();
            selected=entity;
            face=entry.face();
        }
        if(selected!=null){
            if(mc.getSingleplayerServer()!=null && selected instanceof Mob mob){
                Melee.localClick(mc.getSingleplayerServer(),mc.player.getUUID(),mob,face);
            }else if(mc.getSingleplayerServer()==null)FrameReceipt.arm();
            return new EntityHitResult(selected,eye.add(look.scale(best)));
        }
        if(!measuredVanilla)return vanilla;
        var end=eye.add(look.scale(latest.ray().reach()));
        return net.minecraft.world.phys.BlockHitResult.miss(end,net.minecraft.core.Direction.getNearest(look.x,look.y,look.z),
                net.minecraft.core.BlockPos.containing(end));
    }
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
            if (RESAMPLE && entity instanceof Mob mob)
                return ClickGeometry.sample(mc,mob,ray,wall);
            return ShadowPick.displayed(entity,ray,wall);
        } catch (RuntimeException | LinkageError error) {
            return new Entry(entity.getUUID(),Source.INVALID,null);
        }
    }

    static boolean eligible(Entity entity,Entity camera,net.minecraft.world.entity.player.Player player) {
        // A multipart model can expose selection on its children only. Its
        // renderer, however, emits the geometry on the parent.
        return entity!=camera && entity!=player && !entity.isRemoved() && !entity.isSpectator()
            && (entity.isPickable() || entity instanceof Mob && entity.isMultipartEntity())
            && !entity.isInvisibleTo(player);
    }

    public static void capture() {
        if (ClickGeometry.sampling()) return;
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
                if (!eligible(entity,camera,mc.player)) continue;
                entries.add(sample(mc,entity,ray,wall));
            }
            latest=new Result(++sequence,Capture.frame(),ray,wall,vanilla,entries,System.nanoTime()-start);
        } catch (RuntimeException | LinkageError error) {
            LogUtils.getLogger().warn("Discarding failed diagnostic click",error);
        }
    }
}
