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
    // At most four chunks, 30,008 bytes each including the header.
    // The ticket identifies exactly one request. Only the server maps tickets
    // to entity types, and only on the connection that received that request.
    private static final int CHUNK=PoseSegments.CHUNK;
    private static int nextTicket;
    private static class Session {
        final Map<Integer,ResourceLocation> pending=new HashMap<>();
        PoseSegments prefix;
        int next;
    }
    public record Request(ResourceLocation id,int ticket) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("perfecthitbox","pose_request_v10"));
        public Type<Request> type(){return TYPE;}
    }
    public record Response(int header,byte[] data) implements CustomPacketPayload {
        public static final Type<Response> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("perfecthitbox","pose_reply_v10"));
        public Type<Response> type(){return TYPE;}
        public static List<Response> parts(Request request,byte[] bytes){
            if(bytes.length==0 || bytes.length>PoseBundle.MAX_BYTES)throw new IllegalArgumentException("Invalid pose size");
            var parts=new ArrayList<Response>(PoseSegments.PARTS);
            for(int offset=0;offset<bytes.length;offset+=CHUNK){
                int end=Math.min(offset+CHUNK,bytes.length);
                int header=PoseSegments.header(request.ticket(),offset/CHUNK,end<bytes.length);
                parts.add(new Response(header,bytes.length<=CHUNK?bytes:Arrays.copyOfRange(bytes,offset,end)));
            }
            return parts;
        }
    }
    public static void register(PayloadRegistrar reg) {
        Variants.register(reg);
        VisualSync.register(reg);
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
        Transitions.clear();scaled.clear();VisualSync.clear();
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent event){clear();}
    @SubscribeEvent public static void start(ServerStartedEvent event){
        clear();
        directory=FMLPaths.CONFIGDIR.get().resolve("perfecthitbox/poses-v15");
        Path priorStates=directory.resolveSibling("poses-v14");
        Path activeBundle=directory.resolveSibling("poses-v13");
        Path lastBundle=directory.resolveSibling("poses-v12");
        Path priorBundle=directory.resolveSibling("poses-v11");
        Path previousGeneration=directory.resolveSibling("poses-v10");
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
            if(!poses.containsKey(id) && (restore(id,priorStates.resolve(file(id).getFileName())) ||
                    restore(id,activeBundle.resolve(file(id).getFileName())) ||
                    restore(id,lastBundle.resolve(file(id).getFileName())) ||
                    restore(id,priorBundle.resolve(file(id).getFileName())) ||
                    restore(id,previousGeneration.resolve(file(id).getFileName())) ||
                    restore(id,last.resolve(file(id).getFileName())) ||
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
        // Combined state wins over either single state, regardless of recording order.
        PoseProfile fallback=bundle.base();
        PoseProfile held=null;
        boolean matched=false,shifted=false;
        for(int i=0;i<bundle.choices().size();i++){
            var choice=bundle.choices().get(i);
            int selector=choice.selector();
            try{
                if(selector==PoseBundle.SEATED){
                    if(!mob.isBaby() && seated(mob))return choice.profile();
                    continue;
                }
                if(selector==PoseBundle.SHIFT || selector>=PoseBundle.SHIFT_TEXT){
                    if(ModelScale.matchShift(mob,selector,choice.key())){
                        if(selector>=PoseBundle.SHIFT_TEXT)return choice.profile();
                        fallback=choice.profile();
                        shifted=true;
                    }
                    continue;
                }
                if(matched || shifted)continue;
                boolean matches=selector==PoseBundle.EQUIPMENT?EquipmentKey.of(mob)==choice.key():
                    selector==PoseBundle.BABY_NO_AI || selector==PoseBundle.NO_AI?ModelScale.flag(mob,selector):
                    selector==PoseBundle.DIMENSIONS?VariantSize.key(mob)==choice.key():
                    selector>=PoseBundle.TEXT?ModelScale.nameKey(mob,selector-PoseBundle.TEXT)==choice.key():
                    ModelScale.flag(mob,selector);
                if(matches){fallback=choice.profile();matched=true;}
                else if(selector==PoseBundle.EQUIPMENT && EquipmentKey.hands(mob)==choice.key())
                    held=choice.profile();
            }catch(RuntimeException | LinkageError unavailable){return bundle.base();}
        }
        return !matched && !shifted && held!=null?held:fallback;
    }
    static boolean seated(Mob mob){
        return mob.isPassenger() && mob.getVehicle()!=null && mob.getVehicle().shouldRiderSit();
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
        if(s.prefix!=null && s.prefix.expired(p.serverLevel().getServer().getTickCount())){
            s.pending.remove(s.prefix.ticket());
            s.prefix=null;
        }
        int quota=3;
        while(s.next<types.size() && quota>0 && nextTicket<PoseSegments.MAX_TICKET) {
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
        VisualSync.installed(id,profile,bytes);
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
        int ticket=PoseSegments.ticket(msg.header());
        var id=session.pending.get(ticket);
        if(id==null)return;
        byte[] bytes;
        var prefix=session.prefix;
        if(prefix!=null && prefix.ticket()!=ticket)return;
        int now=player.serverLevel().getServer().getTickCount();
        if(prefix==null)prefix=new PoseSegments(ticket,now);
        try{
            if(current(id))bytes=null;
            else{
                bytes=prefix.accept(msg.header(),now,msg.data());
                if(bytes==null){session.prefix=prefix;return;}
            }
        }catch(IOException invalid){bytes=null;}
        session.pending.remove(ticket);
        session.prefix=null;
        if(bytes==null)return;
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
