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
    private static final Map<Mob,VisualSession> sessions=new WeakHashMap<>();
    private static int received,units;
    private final WeakReference<Mob> owner;
    private final PoseProfile profile;
    private final float width,height;
    private boolean tried;
    private VisualAlignment alignment;

    private VisualSession(Mob mob,PoseProfile profile){
        owner=new WeakReference<>(mob);
        this.profile=profile;
        width=mob.getBbWidth();
        height=mob.getBbHeight();
    }

    static void clear(){profiles.clear();sessions.clear();received=units=0;}
    public static void reload(){sessions.clear();profiles.clear();}
    public static void receive(VisualSync.Reference msg,Player player){
        Minecraft mc=Minecraft.getInstance();
        var conn=mc.getConnection();
        if(!VisualSync.ENABLED || player!=mc.player || conn==null || conn.getConnection().isMemoryConnection()
                || !conn.hasChannel(VisualSync.Reference.TYPE) || !conn.hasChannel(PerfectHitbox.Combat.TYPE)
                || received>=VisualSync.LIMIT)return;
        received++;
        var type=BuiltInRegistries.ENTITY_TYPE.getOptional(msg.id()).orElse(null);
        if(type==null || profiles.containsKey(type))return;
        try{
            var profile=PoseProfile.read(msg.data());
            if(!profile.visualCandidate() || profile.cost()>2000000-units)return;
            profiles.put(type,profile);
            units+=profile.cost();
        }catch(IOException | RuntimeException invalid){/* Leave the original model intact. */}
    }
    public static VisualSession forMob(Entity entity){
        if(!VisualSync.ENABLED || profiles.isEmpty() || !(entity instanceof Mob mob))return null;
        var profile=profiles.get(mob.getType());
        if(profile==null || mob.isRemoved() || !mob.isAddedToLevel() || mob.isPassenger() || mob.isBaby()
                || mob.level()!=Minecraft.getInstance().level || mob.level().getEntity(mob.getId())!=mob)return null;
        var session=sessions.computeIfAbsent(mob,key->new VisualSession(key,profile));
        return (session.tried && session.alignment==null) || session.width!=mob.getBbWidth()
                || session.height!=mob.getBbHeight()?null:session;
    }
    VisualAlignment.Frame frame(Surface local,double yaw,float partial){
        var mob=owner.get();
        if(mob==null)return null;
        if(!tried){
            tried=true;
            double head=Mth.wrapDegrees(Mth.rotLerp(partial,mob.yHeadRotO,mob.yHeadRot)-yaw);
            alignment=profile.align(local,width,height,head,Mth.lerp(partial,mob.xRotO,mob.getXRot()),Math.max(0,mob.tickCount-1));
        }
        return alignment==null?null:alignment.frame(local);
    }
}
