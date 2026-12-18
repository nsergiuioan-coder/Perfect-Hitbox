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
    private static final Map<ResourceLocation,Reference> references=new HashMap<>();
    private static final Map<ServerGamePacketListenerImpl,Set<Key>> sent=new WeakHashMap<>();
    private record Key(ResourceLocation id,int state){}
    public record Reference(ResourceLocation id,int state,byte[] data) implements CustomPacketPayload {
        public static final Type<Reference> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("perfecthitbox","visual4"));
        public Type<Reference> type(){return TYPE;}
    }
    static void register(PayloadRegistrar reg){
        if(!ENABLED)return;
        StreamCodec<RegistryFriendlyByteBuf,Reference> codec=StreamCodec.composite(
            ResourceLocation.STREAM_CODEC,Reference::id,ByteBufCodecs.VAR_INT,Reference::state,
            ByteBufCodecs.byteArray(PoseProfile.MAX_BYTES),Reference::data,Reference::new);
        reg.playToClient(Reference.TYPE,codec,(msg,ctx)->perfecthitbox.client.VisualSession.receive(msg,ctx.player()));
    }
    static void clear(){references.clear();sent.clear();}
    static boolean available(ResourceLocation id){return ENABLED && references.containsKey(id);}
    static void installed(ResourceLocation id,PoseBundle bundle,byte[] data){
        if(!ENABLED)return;
        references.remove(id);
        if(references.size()>=LIMIT)return;
        byte[] base=bundle.visualBase(data);
        // Negative states reserve -1 for unconditional base references and
        // -2 through -256 for a base suspended by a boolean selector.
        if(base!=null)references.put(id,new Reference(id,-2-bundle.selector(),base));
    }
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOW) public static void track(PlayerEvent.StartTracking event){
        if(!(event.getEntity() instanceof ServerPlayer player) || !(event.getTarget() instanceof Mob mob)
                || references.isEmpty())return;
        var id=BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        var data=references.get(id);
        var conn=player.connection;
        if(data==null || conn.getConnection().isMemoryConnection() || !conn.hasChannel(Reference.TYPE)
                || !conn.hasChannel(PerfectHitbox.Combat.TYPE))return;
        var ids=sent.computeIfAbsent(conn,k->new HashSet<>());
        if(ids.size()<LIMIT && ids.add(new Key(id,-1)))
            PacketDistributor.sendToPlayer(player,data);
        int state=Transitions.state(mob);
        var key=new Key(id,state);
        if(ids.size()>=LIMIT || ids.contains(key))return;
        byte[] transition=Transitions.visual(mob);
        if(transition!=null){
            ids.add(key);
            PacketDistributor.sendToPlayer(player,new Reference(id,state,transition));
        }
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){
        if(event.getEntity() instanceof ServerPlayer player)sent.remove(player.connection);
    }
}
