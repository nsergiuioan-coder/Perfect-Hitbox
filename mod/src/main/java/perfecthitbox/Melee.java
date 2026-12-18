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
    public record Selection(Entity entity,double distance,boolean reconstructed) {
        public Selection(Entity entity,double distance){this(entity,distance,false);}
    }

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
    private record Timing(double delay,Phase stamp,int[] frames) {
        static final Timing LIVE=new Timing(NO_MATCH,null,null);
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
        if(trail!=null)trail.reset();
    }

    private static Timing clickTiming(ServerPlayer player,Entity requested){
        var server=player.serverLevel().getServer();
        if(!player.connection.getConnection().isMemoryConnection()){
            double delay=RemoteTimingServer.delay(player);
            if(delay==NO_MATCH)delay=FrameSync.measuredDelay(player);
            int[] frames=FrameSync.consume(player,delay);
            // A negotiated, timed stream lost its receipt during a fast
            // crossing. Falling back to live geometry can reverse a miss.
            if(frames==null && delay!=NO_MATCH && VisualSync.ENABLED && requested instanceof Mob mob){
                var trail=trails.get(mob);
                var tracked=clocks.get(player);
                var clock=tracked==null?null:tracked.get(mob);
                if(clock!=null && clock.synced && trail!=null && trail.remote!=null &&
                    trail.remote.rapid(server.getTickCount()))return null;
            }
            return frames==null?Timing.LIVE:new Timing(delay,null,frames);
        }
        if(!server.isSingleplayerOwner(player.getGameProfile()))return Timing.LIVE;
        Phase stamp=LOCAL.getAndSet(null);
        if(stamp==null || stamp.server().get()!=server || !stamp.player().equals(player.getUUID()) ||
           !stamp.target().equals(requested.getUUID()) || System.nanoTime()-stamp.time()>100_000_000L)return Timing.LIVE;
        var trail=trails.get(requested);
        var r=stamp.reference();
        return trail==null || trail.path==null?Timing.LIVE:new Timing(trail.path.align(r.x,r.y,r.z),stamp,null);
    }
    // The detached probe only established persistence in a dry, airborne,
    // standing state. Leaving it ends this observation for every viewer.
    private record InitialPose(PoseProfile profile,float width,float height) {
        boolean matches(Mob mob,PoseProfile current){
            return profile==current && width==mob.getBbWidth() && height==mob.getBbHeight() &&
                !mob.isMultipartEntity() && !mob.isRemoved() && !mob.isInWaterOrBubble() &&
                Transitions.state(mob)==(net.minecraft.world.entity.Pose.STANDING.ordinal()<<8);
        }
    }

    private static final class Trail {
        InitialPose initial;
        TrackedMotion path;
        RemoteMotion remote;
        void reset(){if(path!=null)path.reset();if(remote!=null)remote.reset();}
        int tick,observers,synced;
        float width,height;
        double scale;
    }

    // Let the tracker send its own position packet before the next regular
    // update. Do not write to the mob, interpolation state or packet codec.
    public static boolean catchUp(Mob mob,ServerEntity tracker,int interval){
        if(!VisualSync.ENABLED || interval<=1 || interval>4 || mob.isPassenger() || mob.isMultipartEntity())
            return false;
        var trail=trails.get(mob);
        return trail!=null && trail.remote!=null &&
            RemoteMotion.catchUp(interval,trail.observers,trail.synced,
                mob.trackingPosition().distanceToSqr(tracker.getPositionBase()));
    }

    // sendChanges runs before the entity tick. Its position base is the last
    // destination transmitted by the game, including ticks without a packet.
    public static void sent(Mob mob,ServerEntity tracker){
        Trail trail=trails.get(mob);
        if(trail==null)return;
        if(trail.initial!=null && !trail.initial.matches(mob,PoseSync.get(BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()),mob)))
            trail.initial=null;
        if(trail.path==null && trail.remote==null)return;
        if(mob.isPassenger() || mob.isMultipartEntity() || mob.isRemoved()){
            trail.reset();return;
        }
        int now=mob.getServer().getTickCount();
        double scale=PoseSync.scale(mob);
        if(trail.tick+1!=now || trail.width!=mob.getBbWidth() || trail.height!=mob.getBbHeight() ||
                trail.scale!=scale)
            trail.reset();
        trail.scale=scale;
        trail.tick=now;
        trail.width=mob.getBbWidth();trail.height=mob.getBbHeight();
        Vec3 dest=tracker.getPositionBase();
        if(trail.remote!=null)trail.remote.record(now,mob.getX(),mob.getY(),mob.getZ(),
            dest.x,dest.y,dest.z,tracker.getLastSentYRot(),tracker.getLastSentXRot());
        if(trail.path!=null)trail.path.advance(mob.tickCount+1,mob.getX(),mob.getY(),mob.getZ(),
            dest.x,dest.y,dest.z,tracker.getLastSentYRot(),tracker.getLastSentXRot());
    }

    private static RemoteMotion.Replay estimate(ServerPlayer player,Mob mob,double delay,int[] frames){
        if(delay==NO_MATCH || mob.isPassenger() || mob.isMultipartEntity())return null;
        var tracked=clocks.get(player);
        Clock clock=tracked==null?null:tracked.get(mob);
        if(clock==null || !clock.observing)return null;
        var trail=trails.get(mob);
        if(trail==null || player.getServer().getTickCount()-trail.tick>1 ||
            trail.width!=mob.getBbWidth() || trail.height!=mob.getBbHeight() || trail.scale!=PoseSync.scale(mob))return null;
        if(frames!=null)return trail.remote==null?null:trail.remote.adjudicate(
            player.getServer().getTickCount(),clock.start,frames,mob.getX(),mob.getY(),mob.getZ(),mob.getBbWidth(),delay,FrameSync.receivedAt(player,player.getServer().getTickCount()));
        return trail.path==null?null:new RemoteMotion.Replay(trail.path.estimate(mob.tickCount,delay,clock.tracked,mob.getX(),mob.getY(),mob.getZ()),false);
    }

    private static final class Clock {
        final int tracked;
        InitialPose initial;
        float initialPitch;
        boolean observing,synced;
        int origin,first,start;
        Clock(int tracked){this.tracked=tracked;origin=-1;}
        int elapsed(int age,boolean followsAge){
            // Age-driven animation starts at tick one on the receiving client.
            // A tracked actor is already animating before the first attack.
            // Query frequency is not a render clock. Only unpaired simulations
            // lack the pairing age and must infer a sparse observation cadence.
            if(followsAge || observing)return Math.max(0,age-tracked-1);
            if(origin<0)origin=age;
            int elapsed=Math.max(0,age-origin);
            if(first==0 && elapsed>0)first=elapsed;
            return elapsed;
        }
    }
    static boolean tracking(ServerPlayer p){
        var tracked=clocks.get(p);
        return tracked!=null && !tracked.isEmpty();
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void track(net.neoforged.neoforge.event.entity.player.PlayerEvent.StartTracking event){
        if(event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof Mob mob){
            var clock=new Clock(mob.tickCount);
            clock.observing=true;
            clock.start=player.getServer().getTickCount();
            Clock prev=clocks.computeIfAbsent(player,k->new WeakHashMap<>()).put(mob,clock);
            var trail=trails.computeIfAbsent(mob,k->new Trail());
            if(prev==null || !prev.observing)trail.observers++;
            else if(prev.synced)trail.synced--;
            var id=BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
            var base=PoseSync.get(id);
            if(base!=null && base.retainsInitialAngles()){
                var initial=trail.initial;
                if(initial==null || initial.profile()!=base)
                    initial=new InitialPose(base,mob.getBbWidth(),mob.getBbHeight());
                if(initial.matches(mob,PoseSync.get(id,mob))){
                    trail.initial=clock.initial=initial;
                    // Spawn pitch uses the same byte quantization as the add
                    // entity packet. LivingEntity starts with head == body.
                    clock.initialPitch=(byte)Mth.floor(mob.getXRot()*256f/360f)*(360f/256f);
                }else trail.initial=null;
            }
            if(player.connection.getConnection().isMemoryConnection()){
                if(trail.path==null)trail.path=new TrackedMotion();
            }else if(RemoteTimingServer.eligible(player) && player.connection.hasChannel(FrameSync.Echo.TYPE)){
                if(trail.remote==null)trail.remote=new RemoteMotion();
                if(VisualSync.available(id) && player.connection.hasChannel(VisualSync.Reference.TYPE) &&
                        player.connection.hasChannel(FrameSync.Marker.TYPE)){
                    clock.synced=true;
                    trail.synced++;
                }
                FrameSync.paired(player,clock.start);
            }
        }
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void untrack(net.neoforged.neoforge.event.entity.player.PlayerEvent.StopTracking event){
        if(event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof Mob mob){
            var tracked=clocks.get(player);
            Clock prev=tracked==null?null:tracked.remove(mob);
            Trail trail=trails.get(mob);
            if(prev!=null && prev.observing && trail!=null){
                if(prev.synced)trail.synced--;
                if(--trail.observers==0)trails.remove(mob);
            }
        }
    }
    private static Selection candidate(ServerPlayer player,Entity entity,Vec3 eye,Vec3 direction,Vec3 end,double reach,Vec position,Phase stamp,double remoteDelay,PoseProfile resolved) {
        if(entity instanceof Mob mob) {
            boolean multipart=mob.isMultipartEntity();
            if(multipart && !canTargetBody(mob))return parts(mob,eye,direction,reach);
            if(!mob.isPickable())return null;
            double width=mob.getBbWidth(),height=mob.getBbHeight();
            var id=BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
            // Named variants retain their own geometry. Only the fallback
            // for a mob without such a variant uses the current bundle flag.
            var profile=resolved!=null?resolved:Variants.lookup(mob,PoseSync.get(id,mob));
            if(profile!=null && profile.scaleField()>=0){
                double scale=PoseSync.scale(mob);
                if(!Double.isFinite(scale))profile=null;
                else {width*=scale;height*=scale;}
            }
            if(multipart && profile==null)return parts(mob,eye,direction,reach);
            String name=profile==null?id.toString():null;
            if(profile!=null || PROFILES.contains(name)) {
                Vec3 local=position==null?eye.subtract(mob.position()):eye.subtract(position.x(),position.y(),position.z());
                var ray=new Ray(new Vec(local.x,local.y,local.z),
                    new Vec(direction.x,direction.y,direction.z),reach);
                float body=mob.yBodyRot;
                if(PoseSync.seated(mob) && mob.getVehicle() instanceof net.minecraft.world.entity.LivingEntity mount)
                    body=RiderPose.body(mob.yHeadRot,mount.yBodyRot);
                double head=Mth.wrapDegrees(mob.yHeadRot-body);
                float pitch=mob.getXRot();
                if(profile!=null && profile.retainsInitialAngles()){
                    var tracked=clocks.get(player);
                    Clock clock=tracked==null?null:tracked.get(mob);
                    var trail=trails.get(mob);
                    if(clock!=null && clock.initial!=null && trail!=null && trail.initial==clock.initial &&
                            clock.initial.matches(mob,profile)){
                        head=0;
                        pitch=clock.initialPitch;
                    }
                }
                int elapsed=0,first=1;
                WalkTransition transition=null;
                RemoteMotion.Walk walk=null;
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
                    first=profile.followsAge() || clock.observing?1:clock.first;
                    if(position!=null && remoteDelay!=NO_MATCH && clock.observing && !multipart && !mob.isPassenger()){
                        var phase=RemoteAnimation.phase(clock.tracked,mob.tickCount,remoteDelay);
                        elapsed=FrameSync.phase(player,clock.start,phase.elapsed());
                        first=phase.firstUpdate();
                        profile=Transitions.lookup(mob,profile,elapsed,head);
                        transition=Transitions.walk(profile);
                        if(transition!=null){
                            Trail trail=trails.get(mob);
                            if(trail!=null && trail.remote!=null)
                                walk=trail.remote.walk(player.getServer().getTickCount(),clock.start,
                                    FrameSync.walkFrames(player,clock.start,elapsed),mob.getX(),mob.getY(),mob.getZ(),
                                    mob.getBbWidth(),mob instanceof net.minecraft.world.entity.animal.FlyingAnimal,position,
                                    FrameSync.receivedAt(player,player.getServer().getTickCount()));
                        }
                    }
                }
                double t=walk!=null && walk.speed()>0 ? transition.distance(ray,width,height,mob.yBodyRot,elapsed,walk)
                    : profile!=null ? profile.distance(ray,width,height,body,head,pitch,elapsed,first,mob.getId())
                    : PROFILES.distance(name,ray,width,height,body,head);
                if(!(t<=reach))return null;
                if(multipart){
                    // A real part intersecting this ray owns the interaction.
                    // Keep its ID and distance so wall, range and damage checks
                    // are applied to that part, even if the body is nearer.
                    var target=parts(mob,eye,direction,reach);
                    if(target!=null)return target;
                }
                return new Selection(mob,t,position!=null);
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
        double remoteDelay=timing.stamp()==null?delay:NO_MATCH;
        // A server-issued marker already echoed this tick supersedes the
        // smoothed RTT for animation only. Movement keeps its original delay.
        int[] frames=timing.frames();
        if(remoteDelay!=NO_MATCH && frames!=null && frames.length>0 &&
                frames[frames.length-1]==player.getServer().getTickCount())remoteDelay=0;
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
        var observers=frames==null?null:clocks.get(player);
        Ray sweep=observers==null?null:new Ray(new Vec(eye.x,eye.y,eye.z),
            new Vec(direction.x,direction.y,direction.z),reach);
        for(Entity e:player.serverLevel().getAllEntities()) {
            if(e==player || e instanceof PartEntity<?> || e.isRemoved() || !e.isAlive() || e.isSpectator())continue;
            if(e instanceof Mob m && !m.isMultipartEntity()){
                // Never use visual dimensions as reach or as a movement allowance.
                double scale=PoseSync.scale(m);
                double factor=scale==1 || !Double.isFinite(scale)?(best==null?12:14):Math.max(14,23*scale);
                double extent=factor*Math.max(m.getBbWidth(),m.getBbHeight())+
                        (best==null?reach:best.distance())+(delay==NO_MATCH?0:RemoteMotion.MAX_REPLAY_SHIFT);
                if(eye.distanceToSqr(e.position())>extent*extent)continue;
            }
            if(e.isPassengerOfSameVehicle(player) || e.isInvisibleTo(player))continue;
            // Only remote, already observed blockers. Unobserved animation
            // clocks need their first query, and integrated clicks may use a
            // recorded primitive. Never cull the proposed target here.
            PoseProfile resolved=null;
            if(observers!=null && e!=requested && e instanceof Mob blocker && !blocker.isMultipartEntity()
                    && blocker.isPickable()){
                Clock observed=observers.get(blocker);
                if(observed!=null && observed.observing){
                    var id=BuiltInRegistries.ENTITY_TYPE.getKey(blocker.getType());
                    resolved=Variants.lookup(blocker,PoseSync.get(id,blocker));
                    if(resolved!=null && resolved.scaleField()<0 && !Transitions.mayReplace(blocker,resolved) &&
                            resolved.outsideReplay(sweep,blocker.getX(),blocker.getY(),blocker.getZ(),
                                blocker.getBbWidth(),blocker.getBbHeight()))continue;
                }
            }
            var replay=delay!=NO_MATCH && e instanceof Mob mob ? estimate(player,mob,delay,frames) : null;
            if(e==requested && replay!=null && replay.rejected())return null;
            Vec position=replay==null?null:replay.position();
            Selection s=candidate(player,e,eye,direction,end,reach,position,e==requested?timing.stamp():null,remoteDelay,resolved);
            if(e==requested && s!=null && s.reconstructed() && position!=null && remoteDelay!=NO_MATCH &&
                    e.position().distanceToSqr(position.x(),position.y(),position.z())>0){
                Vec3 original=eye.add(direction.scale(s.distance()));
                Vec3 contact=original.add(e.position()).subtract(position.x(),position.y(),position.z());
                if(eye.distanceToSqr(contact)>reach*reach ||
                    player.serverLevel().clip(new ClipContext(eye,contact,ClipContext.Block.OUTLINE,
                            ClipContext.Fluid.NONE,player)).getType()!=HitResult.Type.MISS)return null;
                if(original.distanceToSqr(contact)>.90*.90){
                    if(player.serverLevel().clip(new ClipContext(original,contact,ClipContext.Block.OUTLINE,
                            ClipContext.Fluid.NONE,player)).getType()!=HitResult.Type.MISS)return null;
                    var box=new net.minecraft.world.phys.AABB(eye,contact).inflate(.001);
                    for(Entity other:player.serverLevel().getEntities(player,box)){
                        if(other!=e && other.isAlive() && other.isPickable() && !other.isSpectator() &&
                            !other.isInvisibleTo(player) && clip(other,eye,contact)<eye.distanceTo(contact))return null;
                    }
                }
            }
            // A present-day blocker must still be respected. The proposed
            // target gets just one position, never a choice between frames.
            if(position!=null && e!=requested){
                Selection live=candidate(player,e,eye,direction,end,reach,null,null,NO_MATCH,resolved);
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
        if(RemoteTimingServer.eligible(player)){
            if(FrameSync.replayed(player,now))return false;
            var tracked=clocks.get(player);
            Clock clock=tracked==null?null:tracked.get(root(requested));
            if(clock==null || !clock.observing)return false;
        }
        Timing timing=clickTiming(player,requested);
        if(timing==null)return false;
        Selection result=nearest(player,timing,requested);
        return result!=null && result.entity()==requested;
    }
}
