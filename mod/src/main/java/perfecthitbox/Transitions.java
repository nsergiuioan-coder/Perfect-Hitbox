package perfecthitbox;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Optional observations of a real, newly tracked mob. Separate from the
 * prototype cache. A reply is never applicable to a pending attack. */
public final class Transitions {
    private Transitions(){}
    private static final org.slf4j.Logger LOG=LogUtils.getLogger();
    private static final int LIMIT=256;
    private static final Map<UUID,WalkTransition> cache=new HashMap<>();
    private static final Map<UUID,byte[]> references=new HashMap<>();
    private static final Set<UUID> legacy=new HashSet<>();
    private static final Map<PoseProfile,WalkTransition> walks=new IdentityHashMap<>();
    private static final Map<ServerPlayer,Pending> pending=new WeakHashMap<>();
    private static final Set<String> files=new HashSet<>(),oldFiles=new HashSet<>();
    private static final String PREFIX="v2-";
    private static final Map<Mob,Observation> tracked=new WeakHashMap<>();
    private static int faces,units;
    private static Path directory;
    private record Observation(UUID key,int state,String variant){}
    private record Pending(UUID key,int entity,UUID uuid,int tick,PoseProfile base){}
    public record Request(int entity,UUID uuid,int state) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("perfecthitbox","observe3"));
        public Type<Request> type(){return TYPE;}
    }
    public record Reply(int entity,UUID uuid,byte[] data) implements CustomPacketPayload {
        public static final Type<Reply> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("perfecthitbox","observed3"));
        public Type<Reply> type(){return TYPE;}
    }
    static void register(PayloadRegistrar reg){
        var uuid=net.minecraft.core.UUIDUtil.STREAM_CODEC;
        StreamCodec<RegistryFriendlyByteBuf,Request> request=StreamCodec.composite(
            ByteBufCodecs.VAR_INT,Request::entity,uuid,Request::uuid,ByteBufCodecs.VAR_INT,Request::state,Request::new);
        StreamCodec<RegistryFriendlyByteBuf,Reply> reply=StreamCodec.composite(
            ByteBufCodecs.VAR_INT,Reply::entity,uuid,Reply::uuid,ByteBufCodecs.byteArray(PoseProfile.MAX_BYTES),Reply::data,Reply::new);
        reg.playToClient(Request.TYPE,request,(msg,ctx)->perfecthitbox.client.TransitionCapture.request(msg));
        reg.playToServer(Reply.TYPE,reply,(msg,ctx)->{
            if(ctx.player() instanceof ServerPlayer player)accept(player,msg);
        });
    }

    public static int state(Mob m){
        return (m.getPose().ordinal()<<8) | (m.isBaby()?1:0) | (m.isInWater()?2:0) |
            (m.onGround()?4:0) | (m.isSwimming()?8:0) | (m.isAggressive()?16:0) |
            (m.isSprinting()?32:0) | (m.isInLava()?64:0) | (m.isPassenger()?128:0);
    }
    static void start(Path path){
        directory=path;
        if(!Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS))return;
        try(var list=Files.list(path)){
            list.map(p->p.getFileName().toString()).filter(n->n.endsWith(".ph")).limit(2L*LIMIT).forEach(name->{
                var target=name.startsWith(PREFIX)?files:oldFiles;
                if(target.size()<LIMIT)target.add(name);
            });
        }catch(IOException ex){LOG.warn("Cannot scan transition profiles",ex);}
    }
    static void clear(){
        cache.clear();walks.clear();pending.clear();tracked.clear();files.clear();directory=null;faces=units=0;
        legacy.clear();oldFiles.clear();references.clear();
    }

    private static Observation identify(Mob m,int state){
        String variant=Variants.identity(m);
        var id=BuiltInRegistries.ENTITY_TYPE.getKey(m.getType());
        String key=PoseSync.file(id).getFileName()+"|"+state+"|"+variant;
        return new Observation(UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)),state,variant);
    }
    private static WalkTransition decode(UUID key,byte[] data)throws IOException{
        var transition=WalkTransition.read(data);
        var profile=transition.rest();
        var old=cache.get(key);
        int oldFaces=old==null?0:old.rest().faces(),oldUnits=old==null?0:old.cost();
        if(profile.scaleField()>=0 || profile.idMotion()!=null || !profile.followsAge() ||
           (old==null && cache.size()>=LIMIT) ||
           faces-oldFaces+profile.faces()>64000 || units-oldUnits+transition.cost()>4000000)
            throw new IOException("Invalid or over-budget transition profile");
        return transition;
    }
    static byte[] visual(Mob mob){
        var obs=tracked.get(mob);
        return obs==null || obs.variant()!=null || state(mob)!=obs.state()?null:references.get(obs.key());
    }
    private static void install(UUID key,WalkTransition transition,byte[] encoded){
        references.remove(key);
        if(VisualSync.ENABLED && !transition.walking())references.put(key,encoded.clone());
        var pose=transition.rest();
        var old=cache.put(key,transition);
        if(old!=null){
            walks.remove(old.rest());
            faces-=old.rest().faces();
            units-=old.cost();
        }
        legacy.remove(key);
        if(transition.walking())walks.put(pose,transition);
        faces+=pose.faces();units+=transition.cost();
    }
    // A cached transition can replace the observed mesh. The broad phase
    // must not use a smaller base envelope in that case.
    static boolean mayReplace(Mob mob,PoseProfile profile){
        return !cache.isEmpty() && (tracked.containsKey(mob) || walks.containsKey(profile));
    }
    static WalkTransition walk(PoseProfile pose){return walks.get(pose);}

    private static boolean current(UUID key){
        return cache.containsKey(key) && !legacy.contains(key);
    }

    private static boolean restore(UUID key,String name,Set<String> source){
        if(!source.contains(name))return false;
        Path path=directory.resolve(name);
        if(Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))try(var in=Files.newInputStream(path)){
            var encoded=in.readNBytes(PoseProfile.MAX_BYTES+1);
            install(key,decode(key,encoded),encoded);
            return true;
        }catch(IOException ex){LOG.warn("Invalid transition profile {}",name,ex);}
        source.remove(name);
        return false;
    }

    // The transition cache key does not encode arbitrary synchronized flags.
    // Only the base pose may record or reuse a transition.
    private static PoseProfile transitionBase(Mob mob){
        var id=BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        var base=PoseSync.get(id);
        return base!=null && PoseSync.get(id,mob)==base?base:null;
    }

    @SubscribeEvent public static void track(PlayerEvent.StartTracking event){
        if(directory==null || !(event.getEntity() instanceof ServerPlayer p) ||
           !(event.getTarget() instanceof Mob mob) || !RemoteTimingServer.eligible(p) ||
           mob.isPassenger() || mob.isMultipartEntity())return;
        var base=transitionBase(mob);
        if(base==null || !base.moving() || base.scaleField()>=0 || base.idMotion()!=null)return;
        var obs=identify(mob,state(mob));
        tracked.put(mob,obs);
        String file=obs.key()+".ph";
        if(current(obs.key()))return;
        if(!cache.containsKey(obs.key())){
            if(restore(obs.key(),PREFIX+file,files))return;
            // Older caches remain usable while awaiting an observation from
            // a compatible operator. Their files are never overwritten.
            if(restore(obs.key(),file,oldFiles))legacy.add(obs.key());
        }
        if(!PoseSync.authorized(p) || files.size()>=LIMIT || !p.connection.hasChannel(Request.TYPE)
                || !p.connection.hasChannel(Reply.TYPE))return;
        int now=p.getServer().getTickCount();
        Pending old=pending.get(p);
        if(old!=null && now-old.tick()<=100)return;
        pending.put(p,new Pending(obs.key(),mob.getId(),mob.getUUID(),now,base));
        PacketDistributor.sendToPlayer(p,new Request(mob.getId(),mob.getUUID(),obs.state()));
    }
    // A mob can switch to the alternate and back before the reply arrives.
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        if(pending.isEmpty())return;
        int now=event.getServer().getTickCount();
        pending.entrySet().removeIf(entry->{
            var p=entry.getKey();
            var job=entry.getValue();
            return p==null || now-job.tick()>100 || !(p.serverLevel().getEntity(job.entity()) instanceof Mob mob) ||
                !job.uuid().equals(mob.getUUID()) || transitionBase(mob)!=job.base();
        });
    }
    @SubscribeEvent public static void stop(PlayerEvent.StopTracking event){
        if(event.getEntity() instanceof ServerPlayer p){
            var job=pending.get(p);
            if(job!=null && job.uuid().equals(event.getTarget().getUUID()))pending.remove(p);
        }
    }
    private static void accept(ServerPlayer p,Reply msg){
        if(directory==null || !PoseSync.authorized(p))return;
        var job=pending.get(p);
        if(job==null || job.entity()!=msg.entity() || !job.uuid().equals(msg.uuid()))return;
        pending.remove(p);
        int age=p.getServer().getTickCount()-job.tick();
        if(age<MotionCurves.TICKS-3 || age>100 || msg.data().length==0 || files.size()>=LIMIT ||
           current(job.key()) || !(p.serverLevel().getEntity(job.entity()) instanceof Mob mob) ||
           !mob.getUUID().equals(job.uuid()) || !mob.isAlive() || transitionBase(mob)!=job.base() ||
           !identify(mob,state(mob)).key().equals(job.key()))return;
        try{
            var pose=decode(job.key(),msg.data());
            Files.createDirectories(directory);
            String file=PREFIX+job.key()+".ph";
            var tmp=Files.createTempFile(directory,"capture-",".tmp");
            try{
                Files.write(tmp,msg.data());
                Files.move(tmp,directory.resolve(file),StandardCopyOption.REPLACE_EXISTING);
            }finally{Files.deleteIfExists(tmp);}
            files.add(file);
            install(job.key(),pose,msg.data());
            LOG.info("Recorded automatic transition for {} state {}",BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()),state(mob));
        }catch(IOException ex){LOG.warn("Cannot store transition profile",ex);}
    }
    static PoseProfile lookup(Mob mob,PoseProfile base,int elapsed,double head){
        if(cache.isEmpty() || base.scaleField()>=0 || base.idMotion()!=null || elapsed<0 || elapsed>=MotionCurves.TICKS ||
           Math.abs(head)>2 || Math.abs(mob.getXRot())>2)return base;
        var obs=tracked.get(mob);
        if(obs==null || state(mob)!=obs.state() || !cache.containsKey(obs.key()) ||
            base!=transitionBase(mob) || !Objects.equals(Variants.identity(mob),obs.variant()))return base;
        return cache.get(obs.key()).rest();
    }
}
