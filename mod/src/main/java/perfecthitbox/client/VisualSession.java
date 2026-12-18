package perfecthitbox.client;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import perfecthitbox.*;

/** Render-thread only. References expire with the connection. Calibration is
 * per instance and never uses geometry from a prior resource generation. */
public final class VisualSession {
    private static final Map<EntityType<?>,PoseProfile> profiles=new IdentityHashMap<>();
    private static final Map<EntityType<?>,Integer> selectors=new IdentityHashMap<>();
    private static final Map<Mob,VisualSession> sessions=new WeakHashMap<>();
    private record Key(EntityType<?> type,int state){}
    private static final Map<Key,PoseProfile> transitions=new HashMap<>();
    private final int state;
    private static int received,units;
    private final WeakReference<Mob> owner;
    private final PoseProfile profile;
    private final float width,height;
    private boolean tried;
    private final VisualPulse pulse=new VisualPulse();
    private int cachedAge=-1,cachedPhase=-1;
    private double cachedHead,cachedPitch;
    private Surface target,liveTarget;
    private PoseProfile observed;
    private int liveAge=-1;
    private VisualAlignment alignment;

    private AlignedCubes cubes;
    AlignedCubes cubes(){
        if(cubes==null)cubes=new AlignedCubes();
        return cubes;
    }
    boolean dynamic(){return profile.dynamics()!=null;}
    boolean segmented(){return dynamic() && profile.followsAge();}
    boolean repeatedBody(){return profile.repeatedBody();}
    boolean accepts(int corners){return dynamic()?profile.dynamics().accepts(corners):profile.visualCopies(corners)>0;}
    boolean translationOnly(){return pulse.active();}
    VisualPulse.Bounds bounds(){return pulse.bounds();}
    Surface quickTarget(double yaw,float partial){
        if(!pulse.active())return null;
        var mob=owner.get();
        if(mob==null)return null;
        return reference(mob,Mth.wrapDegrees(Mth.rotLerp(partial,mob.yHeadRotO,mob.yHeadRot)-yaw),
            Mth.lerp(partial,mob.xRotO,mob.getXRot()),Math.max(0,mob.tickCount-1));
    }
    private Surface reference(Mob mob,double head,double pitch,int elapsed){
        if(cachedAge!=elapsed || cachedHead!=head || cachedPitch!=pitch){
            int phase=profile.referencePhase(elapsed);
            if(phase!=cachedPhase || cachedHead!=head || cachedPitch!=pitch){
                target=profile.reference(width,height,head,pitch,elapsed);
                cachedPhase=phase;
            }
            cachedAge=elapsed;cachedHead=head;cachedPitch=pitch;
        }
        // A pulse must train against the same geometry that it will follow
        // on its first active frame. Other alignment paths use the base pose.
        if(profile.dynamics()!=null)return target;
        if(cachedAge<MotionCurves.TICKS && Math.abs(cachedHead)<=2 && Math.abs(cachedPitch)<=2 &&
            !transitions.isEmpty() && Transitions.state(mob)==state){
            if(liveAge!=cachedAge){
                liveAge=cachedAge;
                observed=Variants.identity(mob)==null?transitions.get(new Key(mob.getType(),state)):null;
                liveTarget=observed==null?null:observed.reference(width,height,0,0,cachedAge);
            }
            if(liveTarget!=null)return liveTarget;
        }
        return target;
    }
    boolean[] requiredCorners(){
        // Pulse detection needs the whole unmodified body until it either
        // enrolls its own parts or permanently leaves alignment to the fit.
        if(profile.dynamics()!=null || profile.moving() && !pulse.done())return null;
        return pulse.active()?pulse.requiredCorners():alignment.requiredCorners();
    }

    private VisualSession(Mob mob,PoseProfile profile){
        owner=new WeakReference<>(mob);
        this.profile=profile;
        this.state=Transitions.state(mob);
        width=mob.getBbWidth();
        height=mob.getBbHeight();
    }

    static void clear(){profiles.clear();selectors.clear();transitions.clear();sessions.clear();received=units=0;}
    public static void reload(){sessions.clear();profiles.clear();selectors.clear();transitions.clear();}
    public static void receive(VisualSync.Reference msg,Player player){
        Minecraft mc=Minecraft.getInstance();
        var conn=mc.getConnection();
        if(!VisualSync.ENABLED || player!=mc.player || conn==null || conn.getConnection().isMemoryConnection()
                || !conn.hasChannel(VisualSync.Reference.TYPE) || !conn.hasChannel(PerfectHitbox.Combat.TYPE)
                || received>=VisualSync.LIMIT)return;
        received++;
        var type=BuiltInRegistries.ENTITY_TYPE.getOptional(msg.id()).orElse(null);
        if(type==null || msg.state() < -256 || msg.state()>65535)return;
        try{
            PoseProfile profile;
            if(msg.state()<0){
                if(profiles.containsKey(type))return;
                profile=PoseProfile.read(msg.data());
                if(!profile.visualCandidate() || profile.cost()>2000000-units)return;
                if(msg.state() < -1){
                    if(profile.dynamics()==null)return;
                    selectors.put(type,-2-msg.state());
                }
                profiles.put(type,profile);
            }else{
                var base=profiles.get(type);
                var key=new Key(type,msg.state());
                if(base==null || transitions.containsKey(key))return;
                var recording=WalkTransition.read(msg.data());
                profile=recording.rest();
                if(recording.walking() || !profile.followsAge() || profile.faces()!=base.faces()
                        || profile.cost()>2000000-units)return;
                transitions.put(key,profile);
            }
            units+=profile.cost();
        }catch(IOException | RuntimeException invalid){/* Leave the original model intact. */}
    }
    public static VisualSession forMob(Entity entity){
        if(!VisualSync.ENABLED || profiles.isEmpty() || !(entity instanceof Mob mob))return null;
        var profile=profiles.get(mob.getType());
        if(profile==null || mob.isRemoved() || !mob.isAddedToLevel() || mob.isPassenger() || mob.isBaby()
                || mob.level()!=Minecraft.getInstance().level || mob.level().getEntity(mob.getId())!=mob)return null;
        Integer selector=selectors.get(mob.getType());
        if(selector!=null && ModelScale.flag(mob,selector))return null;
        var session=sessions.get(mob);
        // Entity.equals compares only the numeric id. Replace the weak key
        // too when an id is recycled, so calibration follows this instance.
        if(session==null || session.owner.get()!=mob){
            if(session!=null)sessions.remove(mob);
            session=new VisualSession(mob,profile);
            sessions.put(mob,session);
        }
        return (session.tried && session.alignment==null && (!profile.moving() || !session.pulse.active() && !session.pulse.needsSample(Math.max(0,mob.tickCount-1)))) || session.width!=mob.getBbWidth()
                || session.height!=mob.getBbHeight()?null:session;
    }
    VisualAlignment.Frame frame(Surface local,double yaw,float partial){
        var mob=owner.get();
        if(mob==null)return null;
        double head=Mth.wrapDegrees(Mth.rotLerp(partial,mob.yHeadRotO,mob.yHeadRot)-yaw);
        double pitch=Mth.lerp(partial,mob.xRotO,mob.getXRot());
        int elapsed=Math.max(0,mob.tickCount-1);
        if(profile.dynamics()!=null){
            var d=profile.dynamics();
            if(local==null || !d.accepts(local.indices().length))return null;
            return d.frame(local,reference(mob,head,pitch,elapsed));
        }
        if(!tried){
            tried=true;
            alignment=profile.align(local,width,height,head,pitch,elapsed);
        }
        if(profile.moving() && (pulse.needsSample(elapsed) || pulse.active())){
            Surface expected=reference(mob,head,pitch,elapsed);
            if(!pulse.active())pulse.observe(local,expected,elapsed,expected!=null && expected==liveTarget);
            if(pulse.active())return pulse.frame(local,expected);
            if(pulse.done())target=null;
        }
        return alignment==null?null:alignment.frame(local);
    }
}
