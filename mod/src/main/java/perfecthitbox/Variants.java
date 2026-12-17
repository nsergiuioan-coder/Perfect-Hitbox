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
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Optional model variants. The server derives all keys and validates the
 * tracked instance again on receipt. Clients cannot nominate a variant. */
public final class Variants {
    private static final org.slf4j.Logger LOG=LogUtils.getLogger();
    private static final int LIMIT=2048;
    private static final LinkedHashMap<UUID,PoseProfile> cache=new LinkedHashMap<>(64,.75f,true);
    private static final Map<Mob,State> observed=new WeakHashMap<>();
    private static final Map<ServerPlayer,Session> sessions=new WeakHashMap<>();
    private static final Set<String> files=new HashSet<>();
    private static int faces,units;
    private static Path directory;
    private record State(String identity,UUID key,int tick) {}
    private record Pending(UUID key,UUID entity,int expiry) {}
    private static final class Session {
        final Map<Integer,Pending> waiting=new HashMap<>();
        final LinkedHashMap<Integer,UUID> queue=new LinkedHashMap<>();
    }
    public record Request(int entity,String identity) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("perfecthitbox","variant_request_v1"));
        public Type<Request> type(){return TYPE;}
    }
    public record Reply(int entity,byte[] data) implements CustomPacketPayload {
        public static final Type<Reply> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("perfecthitbox","variant_reply_v1"));
        public Type<Reply> type(){return TYPE;}
    }
    static void register(PayloadRegistrar reg){
        StreamCodec<RegistryFriendlyByteBuf,Request> request=StreamCodec.composite(
            ByteBufCodecs.VAR_INT,Request::entity,ByteBufCodecs.stringUtf8(512),Request::identity,Request::new);
        StreamCodec<RegistryFriendlyByteBuf,Reply> reply=StreamCodec.composite(
            ByteBufCodecs.VAR_INT,Reply::entity,ByteBufCodecs.byteArray(PoseProfile.MAX_BYTES),Reply::data,Reply::new);
        reg.playToClient(Request.TYPE,request,(msg,ctx)->perfecthitbox.client.AutoPose.variant(msg));
        reg.playToServer(Reply.TYPE,reply,(msg,ctx)->{
            if(ctx.player() instanceof ServerPlayer player)accept(player,msg);
        });
    }
    // Only canonical resource IDs from synchronized entity data. Never use
    // names, health, arbitrary strings, world position, scale or entity UUID.
    public static String identity(Mob mob){
        try {
            var values=mob.getEntityData().getNonDefaultValues();
            if(values==null)return null;
            var type=BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
            StringBuilder result=null;
            for(var entry:values){
                Object value=entry.value();
                if(!(value instanceof String || value instanceof ResourceLocation))continue;
                String name=value.toString();
                if(name.length()>160 || name.indexOf(':')<=0)continue;
                var id=ResourceLocation.tryParse(name);
                if(id==null || !id.getNamespace().equals(type.getNamespace()) || id.getPath().isEmpty())continue;
                if(result==null)result=new StringBuilder(type.toString());
                result.append('|').append(entry.id()).append('=').append(id);
                if(result.length()>512)return null;
            }
            return result==null?null:result.toString();
        }catch(RuntimeException | LinkageError unavailable){return null;}
    }
    static void start(Path path){
        directory=path;
        if(!Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS))return;
        try(var list=Files.list(path)){
            list.map(p->p.getFileName().toString()).filter(n->n.endsWith(".ph")).limit(LIMIT).forEach(files::add);
        }catch(IOException ex){LOG.warn("Cannot enumerate variant cache",ex);}
    }
    static void clear(){
        cache.clear();observed.clear();sessions.clear();files.clear();directory=null;faces=units=0;
    }
    static void trim(){
        while(!cache.isEmpty() && (faces>PoseSync.availableFaces() || units>PoseSync.availableUnits() || cache.size()>LIMIT)){
            var removed=cache.pollFirstEntry().getValue();
            faces-=removed.faces();units-=removed.cost();
        }
    }
    private static void install(UUID key,byte[] bytes)throws IOException{
        var profile=PoseProfile.read(bytes);
        if(profile.scaleField()>=0 || profile.moving() || profile.faces()>PoseSync.availableFaces() || profile.cost()>PoseSync.availableUnits())
            throw new IOException("Variant outside budget");
        if(cache.containsKey(key))return;
        cache.put(key,profile);faces+=profile.faces();units+=profile.cost();trim();
    }
    private static State state(Mob mob,String name){
        var type=BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        var key=UUID.nameUUIDFromBytes((PoseSync.file(type).getFileName()+"|"+name).getBytes(StandardCharsets.UTF_8));
        var s=new State(name,key,mob.tickCount);
        observed.put(mob,s);
        return s;
    }
    private static State observe(Mob mob){
        if(directory==null)return null;
        String name=identity(mob);
        if(name==null){observed.remove(mob);return null;}
        var s=state(mob,name);
        String file=s.key()+".ph";
        if(!cache.containsKey(s.key()) && files.contains(file)){
            var path=directory.resolve(file);
            if(Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))try(var in=Files.newInputStream(path)){
                install(s.key(),in.readNBytes(PoseProfile.MAX_BYTES+1));
            }catch(IOException ex){LOG.warn("Ignoring invalid variant {}",s.key(),ex);}
        }
        return s;
    }
    static PoseProfile lookup(Mob mob,PoseProfile fallback){
        if(observed.isEmpty())return fallback;
        var s=observed.get(mob);
        if(s==null)return fallback;
        if(s.tick()!=mob.tickCount){
            var name=identity(mob);
            if(name==null){observed.remove(mob);return fallback;}
            if(!name.equals(s.identity()))s=state(mob,name);
            else observed.put(mob,new State(name,s.key(),mob.tickCount));
        }
        // Never substitute a different variant of the same type.
        return cache.get(s.key());
    }
    @SubscribeEvent public static void join(EntityJoinLevelEvent event){
        if(!event.getLevel().isClientSide() && event.getEntity() instanceof Mob mob)observe(mob);
    }
    @SubscribeEvent public static void track(PlayerEvent.StartTracking event){
        if(!(event.getEntity() instanceof ServerPlayer p) || !(event.getTarget() instanceof Mob mob))return;
        var s=observe(mob);
        if(s==null || cache.containsKey(s.key()) || !PoseSync.authorized(p))return;
        var session=sessions.computeIfAbsent(p,k->new Session());
        if(session.queue.size()<256)session.queue.put(mob.getId(),mob.getUUID());
    }
    @SubscribeEvent public static void stopTracking(PlayerEvent.StopTracking event){
        if(!(event.getEntity() instanceof ServerPlayer p))return;
        var session=sessions.get(p);
        if(session==null)return;
        int id=event.getTarget().getId();
        session.queue.remove(id);session.waiting.remove(id);
    }
    @SubscribeEvent public static void tick(PlayerTickEvent.Post event){
        if(!(event.getEntity() instanceof ServerPlayer p))return;
        var session=sessions.get(p);
        if(session==null || p.tickCount<30)return;
        if(!PoseSync.authorized(p) || !p.connection.hasChannel(Request.TYPE) || !p.connection.hasChannel(Reply.TYPE)){
            sessions.remove(p);return;
        }
        session.waiting.values().removeIf(x->x.expiry()<p.tickCount);
        int budget=3;
        while(!session.queue.isEmpty() && session.waiting.size()<24 && budget-->0){
            var next=session.queue.pollFirstEntry();
            if(!(p.serverLevel().getEntity(next.getKey()) instanceof Mob mob) || !next.getValue().equals(mob.getUUID()))continue;
            var s=observe(mob);
            if(s==null || cache.containsKey(s.key()) || session.waiting.values().stream().anyMatch(x->s.key().equals(x.key())))continue;
            session.waiting.put(mob.getId(),new Pending(s.key(),mob.getUUID(),p.tickCount+200));
            PacketDistributor.sendToPlayer(p,new Request(mob.getId(),s.identity()));
        }
    }
    private static void accept(ServerPlayer p,Reply msg){
        if(!PoseSync.authorized(p) || directory==null)return;
        var session=sessions.get(p);
        if(session==null)return;
        var pending=session.waiting.remove(msg.entity());
        if(pending==null || pending.expiry()<p.tickCount || cache.containsKey(pending.key()))return;
        if(!(p.serverLevel().getEntity(msg.entity()) instanceof Mob mob) || !mob.isAlive() || !pending.entity().equals(mob.getUUID()))return;
        var s=observe(mob);
        if(s==null || !s.key().equals(pending.key()) || cache.containsKey(s.key()))return;
        try {
            install(s.key(),msg.data());
            String name=s.key()+".ph";
            if(files.size()>=LIMIT && !files.contains(name))return;
            Files.createDirectories(directory);
            var temp=Files.createTempFile(directory,"variant-",".tmp");
            try {
                Files.write(temp,msg.data());
                Files.move(temp,directory.resolve(name),StandardCopyOption.REPLACE_EXISTING);
                files.add(name);
            }finally{Files.deleteIfExists(temp);}
        }catch(IOException ex){LOG.warn("Could not import variant {}",s.key(),ex);}
    }
}
