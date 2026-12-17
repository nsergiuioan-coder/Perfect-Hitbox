package perfecthitbox;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.server.MinecraftServer;
import static perfecthitbox.TrackedMotion.NO_MATCH;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerEntity;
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
    static boolean bundled(String id){return PROFILES.contains(id);}
    public static Mob root(Entity target) {
        if(target instanceof PartEntity<?> part)target=part.getParent();
        return target instanceof Mob mob ? mob : null;
    }
    public record Selection(Entity entity,double distance) {}

    /** A part-only parent must never become an independent attack target. */
    public static boolean canTargetBody(Mob mob) {
        return mob.isPickable() && mob.isAttackable();
    }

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

    private static final Map<ServerPlayer,Map<Mob,Clock>> clocks=new WeakHashMap<>();
    private static final Map<Mob,Trail> trails=new WeakHashMap<>();
    private record Pose(LocalFace face,float width,float height,float body,float head,float pitch) {
        boolean matches(Mob mob){
            return face!=null && width==mob.getBbWidth() && height==mob.getBbHeight() &&
                Math.abs(Mth.wrapDegrees(body-mob.yBodyRot))<=2 &&
                Math.abs(Mth.wrapDegrees(head-mob.yHeadRot))<=2 &&
                Math.abs(pitch-mob.getXRot())<=2 && face.withinBounds(width,height);
        }
    }
    private record Phase(WeakReference<MinecraftServer> server,UUID player,UUID target,Vec3 reference,int age,Pose pose,long time) {}
    private record Timing(double delay,Phase stamp) {
        static final Timing LIVE=new Timing(NO_MATCH,null);
    }
    private static final AtomicReference<Phase> LOCAL=new AtomicReference<>();

    // In-process only. Never accept position, reach, phase or time from a packet.
    public static void localClick(MinecraftServer server,UUID player,UUID target,Vec3 reference){
        LOCAL.set(new Phase(new WeakReference<>(server),player,target,reference,0,null,System.nanoTime()));
    }
    public static void localClick(MinecraftServer server,UUID player,Mob mob,LocalFace face){
        if(!mob.level().isClientSide)return;
        var pose=new Pose(face,mob.getBbWidth(),mob.getBbHeight(),mob.yBodyRot,mob.yHeadRot,mob.getXRot());
        LOCAL.set(new Phase(new WeakReference<>(server),player,mob.getUUID(),mob.position(),mob.tickCount,pose,System.nanoTime()));
    }

    public static void resetTrail(Mob mob){
        var trail=trails.get(mob);
        if(trail!=null)trail.path.reset();
    }

    private static Timing clickTiming(ServerPlayer player,Entity requested){
        var server=player.serverLevel().getServer();
        if(!server.isSingleplayerOwner(player.getGameProfile()) || !player.connection.getConnection().isMemoryConnection())return Timing.LIVE;
        Phase stamp=LOCAL.getAndSet(null);
        if(stamp==null || stamp.server().get()!=server || !stamp.player().equals(player.getUUID()) ||
           !stamp.target().equals(requested.getUUID()) || System.nanoTime()-stamp.time()>100_000_000L)return Timing.LIVE;
        var trail=trails.get(requested);
        var r=stamp.reference();
        return trail==null?Timing.LIVE:new Timing(trail.path.align(r.x,r.y,r.z),stamp);
    }
    private static final class Trail {
        final TrackedMotion path=new TrackedMotion();
        int tick;
        float width,height;
    }

    // sendChanges runs before the entity tick. Its position base is the last
    // destination transmitted by the game, including ticks without a packet.
    public static void sent(Mob mob,ServerEntity tracker){
        Trail trail=trails.get(mob);
        if(trail==null)return;
        if(mob.isPassenger() || mob.isMultipartEntity() || mob.isRemoved()){
            trail.path.reset();return;
        }
        int now=mob.getServer().getTickCount();
        if(trail.tick+1!=now || trail.width!=mob.getBbWidth() || trail.height!=mob.getBbHeight())
            trail.path.reset();
        trail.tick=now;
        trail.width=mob.getBbWidth();trail.height=mob.getBbHeight();
        Vec3 dest=tracker.getPositionBase();
        trail.path.advance(mob.tickCount+1,mob.getX(),mob.getY(),mob.getZ(),
            dest.x,dest.y,dest.z,tracker.getLastSentYRot(),tracker.getLastSentXRot());
    }

    private static Vec estimate(ServerPlayer player,Mob mob,double delay){
        if(delay==NO_MATCH || mob.isPassenger() || mob.isMultipartEntity())return null;
        var tracked=clocks.get(player);
        Clock clock=tracked==null?null:tracked.get(mob);
        if(clock==null || !clock.observing)return null;
        var trail=trails.get(mob);
        if(trail==null || player.getServer().getTickCount()-trail.tick>1 ||
            trail.width!=mob.getBbWidth() || trail.height!=mob.getBbHeight())return null;
        return trail.path.estimate(mob.tickCount,delay,clock.tracked,mob.getX(),mob.getY(),mob.getZ());
    }

    private static final class Clock {
        final int tracked;
        boolean observing;
        int origin,first;
        Clock(int tracked){this.tracked=tracked;origin=-1;}
        int elapsed(int age,boolean followsAge){
            // Age-driven animation starts at tick one on the receiving client.
            if(followsAge)return Math.max(0,age-tracked-1);
            if(origin<0)origin=age;
            int elapsed=Math.max(0,age-origin);
            if(first==0 && elapsed>0)first=elapsed;
            return elapsed;
        }
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void track(net.neoforged.neoforge.event.entity.player.PlayerEvent.StartTracking event){
        if(event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof Mob mob){
            var clock=new Clock(mob.tickCount);
            clock.observing=true;
            clocks.computeIfAbsent(player,k->new WeakHashMap<>()).put(mob,clock);
            if(player.connection.getConnection().isMemoryConnection())trails.put(mob,new Trail());
        }
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void untrack(net.neoforged.neoforge.event.entity.player.PlayerEvent.StopTracking event){
        if(event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof Mob mob){
            var tracked=clocks.get(player);
            if(tracked!=null)tracked.remove(mob);
            if(player.connection.getConnection().isMemoryConnection())trails.remove(mob);
        }
    }
    private static Selection candidate(ServerPlayer player,Entity entity,Vec3 eye,Vec3 direction,Vec3 end,double reach,Vec position,Phase stamp) {
        if(entity instanceof Mob mob) {
            boolean multipart=mob.isMultipartEntity();
            if(multipart && !canTargetBody(mob))return parts(mob,eye,direction,reach);
            if(!mob.isPickable())return null;
            // Each normalized cell is constrained to +/-8 on each local axis.
            double width=mob.getBbWidth(),height=mob.getBbHeight();
            double extent=12*Math.max(width,height)+reach;
            if(eye.distanceToSqr(mob.position())>extent*extent)return null;
            var id=BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
            String name=id.toString();
            var profile=Variants.lookup(mob,PoseSync.get(id));
            if(multipart && profile==null)return parts(mob,eye,direction,reach);
            if(profile!=null || PROFILES.contains(name)) {
                Vec3 local=position==null?eye.subtract(mob.position()):eye.subtract(position.x(),position.y(),position.z());
                var ray=new Ray(new Vec(local.x,local.y,local.z),
                    new Vec(direction.x,direction.y,direction.z),reach);
                double head=Mth.wrapDegrees(mob.yHeadRot-mob.yBodyRot);
                int elapsed=0,first=1;
                if(profile!=null && profile.moving()){
                    Clock clock=clocks.computeIfAbsent(player,k->new WeakHashMap<>()).computeIfAbsent(mob,k->new Clock(0));
                    elapsed=clock.elapsed(mob.tickCount,profile.followsAge());
                    // The renderer advances even when no position packet arrives.
                    // PoseRecorder recorded index zero at client entity tick one.
                    if(stamp!=null && clock.observing && stamp.age()>0 && !multipart && !mob.isPassenger() &&
                            Math.abs((long)stamp.age()-(mob.tickCount-clock.tracked))<=3){
                        if(profile.followsAge())elapsed=stamp.age()-1;
                        var ref=stamp.reference();
                        double drift=position==null?ref.distanceToSqr(mob.position()):
                            ref.distanceToSqr(position.x(),position.y(),position.z());
                        // Relative render clocks and physical states may be absent from
                        // the recorded poses. Re-test a single current primitive using
                        // the authoritative ray. Never choose between two hit results.
                        if(drift<=1e-6 && stamp.pose()!=null && stamp.pose().matches(mob)){
                            double exact=stamp.pose().face().distance(ray);
                            return exact<=reach?new Selection(mob,exact):null;
                        }
                    }
                    first=profile.followsAge()?1:clock.first;
                }
                double t=profile!=null ? profile.distance(ray,width,height,mob.yBodyRot,head,mob.getXRot(),elapsed,first)
                    : PROFILES.distance(name,ray,width,height,mob.yBodyRot,head);
                if(!(t<=reach))return null;
                if(multipart){
                    // A real part intersecting this ray owns the interaction.
                    // Keep its ID and distance so wall, range and damage checks
                    // are applied to that part, even if the body is nearer.
                    var target=parts(mob,eye,direction,reach);
                    if(target!=null)return target;
                }
                return new Selection(mob,t);
            }
        }
        if(!entity.isPickable())return null;
        double t=clip(entity,eye,end);
        return t<=reach ? new Selection(entity,t) : null;
    }

    public static Selection nearest(ServerPlayer player) {
        return nearest(player,Timing.LIVE,null);
    }
    private static Selection nearest(ServerPlayer player,Timing timing,Entity requested) {
        double delay=timing.delay();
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
            Vec position=delay!=NO_MATCH && e instanceof Mob mob ? estimate(player,mob,delay) : null;
            Selection s=candidate(player,e,eye,direction,end,reach,position,e==requested?timing.stamp():null);
            // A present-day blocker must still be respected. The proposed
            // target gets just one position, never a choice between frames.
            if(position!=null && e!=requested){
                Selection live=candidate(player,e,eye,direction,end,reach,null,null);
                if(live!=null && (s==null || live.distance()<s.distance()))s=live;
            }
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
        Selection result=nearest(player,clickTiming(player,requested),requested);
        return result!=null && result.entity()==requested;
    }
}
