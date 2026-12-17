package perfecthitbox;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Server-thread state. Operators can supply bounded local-space poses once,
 * never a hit, reach, transform, damage value or path. */
public final class PoseSync {
    private static final org.slf4j.Logger LOG=LogUtils.getLogger();
    private static final Map<ResourceLocation,PoseBundle> poses=new HashMap<>();
    private static final Map<net.minecraft.world.entity.EntityType<?>,Integer> scaled=new IdentityHashMap<>();
    private static final Set<ResourceLocation> legacy=new HashSet<>();
    // Respawn replaces the player entity but keeps its connection and queue.
    private static final Map<ServerGamePacketListenerImpl,Session> sessions=new WeakHashMap<>();
    private static final List<ResourceLocation> types=new ArrayList<>();
    private static final int MAX_FACES=500000;
    private static int faces,units;
    private static Path directory;
    // Both chunks fit within 30,008 bytes including their four-byte header.
    // The ticket identifies exactly one request. Only the server maps tickets
    // to entity types, and only on the connection that received that request.
    private static final int CHUNK=PoseBundle.MAX_BYTES/2;
    private static final int SINGLE=0,FIRST=1,LAST=2;
    private static int nextTicket;
    private record Prefix(int ticket,int tick,byte[] data){}
    private static class Session {
        final Map<Integer,ResourceLocation> pending=new HashMap<>();
        Prefix prefix;
        int next;
    }
    public record Request(ResourceLocation id,int ticket) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("perfecthitbox","pose_request_v5"));
        public Type<Request> type(){return TYPE;}
    }
    public record Response(int header,byte[] data) implements CustomPacketPayload {
        public static final Type<Response> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("perfecthitbox","pose_reply_v5"));
        public Type<Response> type(){return TYPE;}
        public static List<Response> parts(Request request,byte[] bytes){
            if(bytes.length==0 || bytes.length>PoseBundle.MAX_BYTES)throw new IllegalArgumentException("Invalid pose size");
            int header=request.ticket()<<2;
            if(bytes.length<=CHUNK)return List.of(new Response(header|SINGLE,bytes));
            return List.of(new Response(header|FIRST,Arrays.copyOf(bytes,CHUNK)),
                    new Response(header|LAST,Arrays.copyOfRange(bytes,CHUNK,bytes.length)));
        }
    }
    public static void register(PayloadRegistrar reg) {
        Variants.register(reg);
        StreamCodec<RegistryFriendlyByteBuf,Request> request=StreamCodec.composite(
            ResourceLocation.STREAM_CODEC,Request::id,ByteBufCodecs.VAR_INT,Request::ticket,Request::new);
        StreamCodec<RegistryFriendlyByteBuf,Response> response=StreamCodec.of((buf,msg)->{
            if(msg.data().length==0 || msg.data().length>CHUNK)throw new IllegalArgumentException("Invalid pose segment");
            buf.writeInt(msg.header());
            buf.writeBytes(msg.data());
        },buf->{
            int length=buf.readableBytes()-Integer.BYTES;
            if(length<1 || length>CHUNK)throw new IllegalArgumentException("Invalid pose segment");
            int header=buf.readInt();
            byte[] data=new byte[length];
            buf.readBytes(data);
            return new Response(header,data);
        });
        reg.playToClient(Request.TYPE,request,(msg,ctx)->perfecthitbox.client.AutoPose.request(msg));
        reg.playToServer(Response.TYPE,response,(msg,ctx)->{
            if(ctx.player() instanceof ServerPlayer p)accept(p,msg);
        });
    }
    static Path file(ResourceLocation id) {
        String version=ModList.get().getModContainerById(id.getNamespace())
            .map(c->c.getModInfo().getVersion().toString()).orElse("unknown");
        String key=id+"@"+version;
        return directory.resolve(UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8))+".ph");
    }
    private static void clear(){
        sessions.clear();types.clear();poses.clear();legacy.clear();faces=units=0;Variants.clear();
        Transitions.clear();scaled.clear();
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent event){clear();}
    @SubscribeEvent public static void start(ServerStartedEvent event){
        clear();
        directory=FMLPaths.CONFIGDIR.get().resolve("perfecthitbox/poses-v10");
        Path last=directory.resolveSibling("poses-v9");
        Path recent=directory.resolveSibling("poses-v8");
        Path prior=directory.resolveSibling("poses-v7");
        Path previous=directory.resolveSibling("poses-v6");
        Path older=directory.resolveSibling("poses-v5");
        Variants.start(older.resolve("variants-v1"));
        Transitions.start(directory.resolveSibling("transitions-v1"));
        for(var type:BuiltInRegistries.ENTITY_TYPE) {
            if(!DefaultAttributes.hasSupplier(type))continue;
            var id=BuiltInRegistries.ENTITY_TYPE.getKey(type);
            types.add(id);
            restore(id,file(id));
        }
        // Keep a valid older pose available until the first authorized
        // refresh. Give the current generation priority in the memory budget.
        for(var id:types){
            if(!poses.containsKey(id) && (restore(id,last.resolve(file(id).getFileName())) ||
                    restore(id,recent.resolve(file(id).getFileName())) ||
                    restore(id,prior.resolve(file(id).getFileName())) ||
                    restore(id,previous.resolve(file(id).getFileName())) ||
                    restore(id,older.resolve(file(id).getFileName()))))
                legacy.add(id);
        }
        // Prioritize types without any collision fallback beyond the native box.
        types.sort(Comparator.comparing(id->Melee.bundled(id.toString())));
        LOG.info("Perfect Hitbox restored {} automatic profiles",poses.size());
    }
    private static boolean restore(ResourceLocation id,Path path){
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))return false;
        try(var in=Files.newInputStream(path)){
            install(id,in.readNBytes(PoseBundle.MAX_BYTES+1));
            return true;
        }catch(IOException ex){LOG.warn("Ignoring cached pose for {}",id,ex);return false;}
    }
    private static boolean current(ResourceLocation id){return poses.containsKey(id) && !legacy.contains(id);}
    public static int size(){return poses.size();}
    static PoseProfile get(ResourceLocation id){
        var bundle=poses.get(id);
        return bundle==null?null:bundle.base();
    }
    static PoseProfile get(ResourceLocation id,Mob mob){
        var bundle=poses.get(id);
        if(bundle==null)return null;
        if(bundle.selector()==PoseBundle.EQUIPMENT){
            try{return bundle.select(EquipmentKey.of(mob)==bundle.equipment());}
            catch(RuntimeException | LinkageError unavailable){return bundle.base();}
        }
        return bundle.select(bundle.alternate()!=null && ModelScale.flag(mob,bundle.selector()));
    }
    static double scale(Mob mob){
        if(scaled.isEmpty())return 1;
        var index=scaled.get(mob.getType());
        if(index==null)return 1;
        double vanilla=mob.getScale();
        return UniformScale.residual(ModelScale.value(mob,index),mob.getBbWidth(),mob.getBbHeight(),
                mob.getType().getWidth()*vanilla,mob.getType().getHeight()*vanilla);
    }
    static int availableFaces(){return MAX_FACES-faces;}
    static int availableUnits(){return 24000000-units;}
    static boolean authorized(ServerPlayer player) {
        var server=player.serverLevel().getServer();
        return server.isSingleplayerOwner(player.getGameProfile()) || player.hasPermissions(4);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){
        if(event.getEntity() instanceof ServerPlayer p)sessions.remove(p.connection);
    }
    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if(!(event.getEntity() instanceof ServerPlayer p) || p.tickCount<30)return;
        if(!authorized(p) || !p.connection.hasChannel(Request.TYPE) || !p.connection.hasChannel(Response.TYPE)){
            sessions.remove(p.connection);
            return;
        }
        Session s=sessions.computeIfAbsent(p.connection,key->new Session());
        if(s.prefix!=null && p.serverLevel().getServer().getTickCount()-s.prefix.tick()>100){
            s.pending.remove(s.prefix.ticket());
            s.prefix=null;
        }
        int quota=3;
        while(s.next<types.size() && quota>0 && nextTicket<0x3fffffff) {
            var id=types.get(s.next++);
            if(current(id))continue;
            int ticket=++nextTicket;
            s.pending.put(ticket,id);
            PacketDistributor.sendToPlayer(p,new Request(id,ticket));
            quota--;
        }
    }
    private static void install(ResourceLocation id,byte[] bytes) throws IOException {
        var profile=PoseBundle.read(bytes);
        var old=poses.get(id);
        int nextFaces=faces+profile.faces()-(old==null?0:old.faces());
        int nextUnits=units+profile.cost()-(old==null?0:old.cost());
        if(nextFaces>MAX_FACES || nextUnits>24000000)throw new IOException("Automatic profile budget exhausted");
        poses.put(id,profile);faces=nextFaces;units=nextUnits;
        var type=BuiltInRegistries.ENTITY_TYPE.get(id);
        if(profile.base().scaleField()>=0)scaled.put(type,profile.base().scaleField());
        else scaled.remove(type);
        legacy.remove(id);
        Variants.trim();
    }
    private static void accept(ServerPlayer player,Response msg) {
        if(!authorized(player)){sessions.remove(player.connection);return;}
        Session session=sessions.get(player.connection);
        if(session==null)return;
        int ticket=msg.header()>>>2,part=msg.header()&3;
        var id=session.pending.get(ticket);
        if(id==null)return;
        byte[] bytes=msg.data();
        Prefix prefix=session.prefix;
        if(prefix!=null && prefix.ticket()!=ticket)return;
        int now=player.serverLevel().getServer().getTickCount();
        if(part==FIRST && prefix==null && bytes.length==CHUNK && !current(id)){
            session.prefix=new Prefix(ticket,now,bytes);
            return;
        }
        session.pending.remove(ticket);
        session.prefix=null;
        if(current(id) || bytes.length==0 || bytes.length>CHUNK)return;
        if(part==LAST && prefix!=null && now-prefix.tick()<=100){
            byte[] joined=Arrays.copyOf(prefix.data(),CHUNK+bytes.length);
            System.arraycopy(bytes,0,joined,CHUNK,bytes.length);
            bytes=joined;
        }else if(part!=SINGLE || prefix!=null)return;
        try {
            install(id,bytes);
            Files.createDirectories(directory);
            Path temp=Files.createTempFile(directory,"pose-",".tmp");
            try {
                Files.write(temp,bytes);
                Files.move(temp,file(id),StandardCopyOption.REPLACE_EXISTING);
            } finally {Files.deleteIfExists(temp);}
        }catch(IOException ex){LOG.warn("Could not import or cache pose for {}",id,ex);}
    }
}
