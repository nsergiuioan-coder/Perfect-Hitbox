package perfecthitbox;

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
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Optional one-way reference. No client can register or alter server geometry here. */
public final class VisualSync {
    public static final boolean ENABLED=Boolean.getBoolean("perfecthitbox.visualSync");
    public static final int LIMIT=32;
    private static final Map<ResourceLocation,byte[]> references=new HashMap<>();
    private static final Map<ServerGamePacketListenerImpl,Set<ResourceLocation>> sent=new WeakHashMap<>();
    public record Reference(ResourceLocation id,byte[] data) implements CustomPacketPayload {
        public static final Type<Reference> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("perfecthitbox","visual1"));
        public Type<Reference> type(){return TYPE;}
    }
    static void register(PayloadRegistrar reg){
        if(!ENABLED)return;
        StreamCodec<RegistryFriendlyByteBuf,Reference> codec=StreamCodec.composite(
            ResourceLocation.STREAM_CODEC,Reference::id,ByteBufCodecs.byteArray(PoseProfile.MAX_BYTES),Reference::data,Reference::new);
        reg.playToClient(Reference.TYPE,codec,(msg,ctx)->perfecthitbox.client.VisualSession.receive(msg,ctx.player()));
    }
    static void clear(){references.clear();sent.clear();}
    static void installed(ResourceLocation id,PoseBundle bundle,byte[] data){
        if(!ENABLED)return;
        references.remove(id);
        if(bundle.choices().isEmpty() && bundle.base().visualCandidate() && data.length<=PoseProfile.MAX_BYTES
                && references.size()<LIMIT)references.put(id,data.clone());
    }
    @SubscribeEvent public static void track(PlayerEvent.StartTracking event){
        if(!(event.getEntity() instanceof ServerPlayer player) || !(event.getTarget() instanceof Mob mob)
                || references.isEmpty())return;
        var id=BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        byte[] data=references.get(id);
        var conn=player.connection;
        if(data==null || conn.getConnection().isMemoryConnection() || !conn.hasChannel(Reference.TYPE)
                || !conn.hasChannel(PerfectHitbox.Combat.TYPE))return;
        var ids=sent.computeIfAbsent(conn,k->new HashSet<>());
        if(ids.size()<LIMIT && ids.add(id))PacketDistributor.sendToPlayer(player,new Reference(id,data));
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){
        if(event.getEntity() instanceof ServerPlayer player)sent.remove(player.connection);
    }
}
