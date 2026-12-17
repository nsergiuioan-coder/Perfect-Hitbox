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
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Server-thread state. Operators can supply bounded local-space poses once,
 * never a hit, reach, transform, damage value or path. */
public final class PoseSync {
    private static final org.slf4j.Logger LOG=LogUtils.getLogger();
    private static final Map<ResourceLocation,PoseProfile> poses=new HashMap<>();
    private static final Map<net.minecraft.world.entity.EntityType<?>,Integer> scaled=new IdentityHashMap<>();
    private static final Set<ResourceLocation> legacy=new HashSet<>();
    private static final Map<ServerPlayer,Session> sessions=new WeakHashMap<>();
    private static final List<ResourceLocation> types=new ArrayList<>();
    private static final int MAX_FACES=500000;
    private static int faces,units;
    private static Path directory;
    private static class Session {
        final Set<ResourceLocation> pending=new HashSet<>();
        int next;
    }
    public record Request(ResourceLocation id) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("perfecthitbox","pose_request_v4"));
        public Type<Request> type(){return TYPE;}
    }
    public record Response(ResourceLocation id,byte[] data) implements CustomPacketPayload {
        public static final Type<Response> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("perfecthitbox","pose_reply_v4"));
        public Type<Response> type(){return TYPE;}
    }
    public static void register(PayloadRegistrar reg) {
        Variants.register(reg);
        StreamCodec<RegistryFriendlyByteBuf,Request> request=StreamCodec.composite(
            ResourceLocation.STREAM_CODEC,Request::id,Request::new);
        StreamCodec<RegistryFriendlyByteBuf,Response> response=StreamCodec.composite(
            ResourceLocation.STREAM_CODEC,Response::id,ByteBufCodecs.byteArray(PoseProfile.MAX_BYTES),Response::data,Response::new);
        reg.playToClient(Request.TYPE,request,(msg,ctx)->perfecthitbox.client.AutoPose.request(msg.id()));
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
        directory=FMLPaths.CONFIGDIR.get().resolve("perfecthitbox/poses-v8");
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
            if(!poses.containsKey(id) && (restore(id,prior.resolve(file(id).getFileName())) ||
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
            install(id,in.readNBytes(PoseProfile.MAX_BYTES+1));
            return true;
        }catch(IOException ex){LOG.warn("Ignoring cached pose for {}",id,ex);return false;}
    }
    private static boolean current(ResourceLocation id){return poses.containsKey(id) && !legacy.contains(id);}
    public static int size(){return poses.size();}
    static PoseProfile get(ResourceLocation id){return poses.get(id);}
    static double scale(net.minecraft.world.entity.Mob mob){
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
    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if(!(event.getEntity() instanceof ServerPlayer p) || p.tickCount<30 ||
            !authorized(p) || !p.connection.hasChannel(Request.TYPE) || !p.connection.hasChannel(Response.TYPE))return;
        Session s=sessions.computeIfAbsent(p,key->new Session());
        int quota=3;
        while(s.next<types.size() && quota>0) {
            var id=types.get(s.next++);
            if(current(id))continue;
            s.pending.add(id);
            PacketDistributor.sendToPlayer(p,new Request(id));
            quota--;
        }
    }
    private static void install(ResourceLocation id,byte[] bytes) throws IOException {
        var profile=PoseProfile.read(bytes);
        var old=poses.get(id);
        int nextFaces=faces+profile.faces()-(old==null?0:old.faces());
        int nextUnits=units+profile.cost()-(old==null?0:old.cost());
        if(nextFaces>MAX_FACES || nextUnits>24000000)throw new IOException("Automatic profile budget exhausted");
        poses.put(id,profile);faces=nextFaces;units=nextUnits;
        var type=BuiltInRegistries.ENTITY_TYPE.get(id);
        if(profile.scaleField()>=0)scaled.put(type,profile.scaleField());
        else scaled.remove(type);
        legacy.remove(id);
        Variants.trim();
    }
    private static void accept(ServerPlayer player,Response msg) {
        if(!authorized(player))return;
        Session session=sessions.get(player);
        if(session==null || !session.pending.remove(msg.id()) || current(msg.id()))return;
        try {
            install(msg.id(),msg.data());
            Files.createDirectories(directory);
            Path temp=Files.createTempFile(directory,"pose-",".tmp");
            try {
                Files.write(temp,msg.data());
                Files.move(temp,file(msg.id()),StandardCopyOption.REPLACE_EXISTING);
            } finally {Files.deleteIfExists(temp);}
        }catch(IOException ex){LOG.warn("Could not import or cache pose for {}",msg.id(),ex);}
    }
}
