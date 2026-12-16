package perfecthitbox;

import java.io.IOException;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.ClipContext;
import net.neoforged.neoforge.entity.PartEntity;

/** A vanilla entity attack packet is only a target proposal. All spatial
 * checks here use the receiving world's state and its own collision data. */
public final class Melee {
    private static final Volumes PROFILES=profiles();
    private static final Map<ServerPlayer,Integer> LAST=new WeakHashMap<>();
    private Melee() {}
    private static Volumes profiles() {
        try {
            var stream=Melee.class.getResourceAsStream("/perfecthitbox-volumes.bin.gz");
            if(stream==null)throw new IOException("Missing collision profiles");
            var base=Volumes.load(stream);
            var extra=net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("perfecthitbox-extra.bin.gz");
            if(java.nio.file.Files.isRegularFile(extra,java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                var log=com.mojang.logging.LogUtils.getLogger();
                int before=base.size();
                try(var input=java.nio.file.Files.newInputStream(extra)) {
                    base.includeMissing(Volumes.load(input));
                    log.info("Perfect Hitbox loaded {} extra profiles ({} total)",base.size()-before,base.size());
                } catch(IOException ex) {
                    log.warn("Ignoring malformed Perfect Hitbox profile file {}",extra,ex);
                }
            }
            return base;
        } catch(IOException ex) { throw new ExceptionInInitializerError(ex); }
    }
    public static int profileCount(){return PROFILES.size();}
    public static Mob root(Entity target) {
        if(target instanceof PartEntity<?> part)target=part.getParent();
        return target instanceof Mob mob ? mob : null;
    }
    public record Selection(Entity entity,double distance) {}

    private static double clip(Entity entity,Vec3 eye,Vec3 end) {
        var box=entity.getBoundingBox();
        if(box.contains(eye))return 0;
        var point=box.clip(eye,end);
        return point.isPresent()?eye.distanceTo(point.get()):Double.POSITIVE_INFINITY;
    }

    /** Respect the actual server part ID and any overridden AABB.clip implementation. */
    public static Selection parts(Mob mob,Vec3 eye,Vec3 direction,double reach) {
        var parts=mob.getParts();
        if(parts==null)return null;
        Vec3 end=eye.add(direction.scale(reach+1e-6));
        Selection nearest=null;
        for(var part:parts) {
            if(part==null || part.isRemoved() || !part.isPickable() || part.getParent()!=mob)continue;
            double distance=clip(part,eye,end);
            if(distance<=reach && (nearest==null || distance<nearest.distance()))
                nearest=new Selection(part,distance);
        }
        return nearest;
    }

    private static Selection candidate(Entity entity,Vec3 eye,Vec3 direction,Vec3 end,double reach) {
        if(entity instanceof Mob mob) {
            if(mob.isMultipartEntity())return parts(mob,eye,direction,reach);
            if(!mob.isPickable())return null;
            // Each normalized cell is constrained to +/-8 on each local axis.
            double width=mob.getBbWidth(),height=mob.getBbHeight();
            double extent=12*Math.max(width,height)+reach;
            if(eye.distanceToSqr(mob.position())>extent*extent)return null;
            String name=BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
            if(PROFILES.contains(name)) {
                Vec3 local=eye.subtract(mob.position());
                var ray=new Ray(new Vec(local.x,local.y,local.z),
                    new Vec(direction.x,direction.y,direction.z),reach);
                double t=PROFILES.distance(name,ray,width,height,mob.yBodyRot,Mth.wrapDegrees(mob.yHeadRot-mob.yBodyRot));
                return t<=reach ? new Selection(mob,t) : null;
            }
        }
        if(!entity.isPickable())return null;
        double t=clip(entity,eye,end);
        return t<=reach ? new Selection(entity,t) : null;
    }

    public static Selection nearest(ServerPlayer player) {
        double reach=player.entityInteractionRange();
        if(!Double.isFinite(reach) || reach<=0 || !player.isAlive() || player.isSpectator()
                || player.isRemoved() || player.isUsingItem())return null;
        // ServerPlayer inherits LivingEntity's interpolated head yaw, which can
        // lag the rotation already accepted by the movement packet handler.
        Vec3 eye=player.getEyePosition(1),direction=Vec3.directionFromRotation(player.getXRot(),player.getYRot()).normalize();
        if(!(direction.lengthSqr()>.99))return null;
        Vec3 end=eye.add(direction.scale(reach+1e-6));
        var terrain=player.serverLevel().clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
        double wall=terrain.getType()==HitResult.Type.MISS?Double.POSITIVE_INFINITY:
            Direct.exclusiveWallLimit(eye.distanceTo(terrain.getLocation()));
        Selection best=null;
        for(Entity e:player.serverLevel().getAllEntities()) {
            if(e==player || e instanceof PartEntity<?> || e.isRemoved() || !e.isAlive() || e.isSpectator()
                    || e.isPassengerOfSameVehicle(player) || e.isInvisibleTo(player)) continue;
            Selection s=candidate(e,eye,direction,end,reach);
            if(s==null || !(s.distance()<wall))continue;
            if(best==null || s.distance()<best.distance() ||
                (s.distance()==best.distance() && s.entity().getId()<best.entity().getId()))best=s;
        }
        return best;
    }

    public static boolean allow(ServerPlayer player,Entity requested) {
        if(!player.serverLevel().getServer().isSameThread() || requested.level()!=player.level()
                || requested.isRemoved() || !requested.isAlive() || !requested.isPickable()
                || !requested.isAttackable() || !player.serverLevel().getWorldBorder().isWithinBounds(requested.blockPosition()))
            return false;
        int now=player.serverLevel().getServer().getTickCount();
        Integer last=LAST.put(player,now);
        if(last!=null && last==now)return false;
        Selection result=nearest(player);
        return result!=null && result.entity()==requested;
    }
}
