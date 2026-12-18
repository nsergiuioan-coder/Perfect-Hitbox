package perfecthitbox;

import java.security.SecureRandom;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Optional, ordered receipts. No client time, entity coordinates, aim or reach. */
@EventBusSubscriber(modid="perfecthitbox")
public final class FrameSync {
    private static final SecureRandom RANDOM=new SecureRandom();
    private static final Map<ServerPlayer,FrameSync> SESSIONS=new WeakHashMap<>();
    private final FrameWindow window=new FrameWindow();
    private long acknowledged,receivedNanos,armedNanos,issuedNanos,sameTickNanos=-1;
    private int armedAt,receivedAt;
    private int issuedAt=Integer.MIN_VALUE;
    private boolean armed,ready;
    private boolean replay;
    private long lastUsed;
    private boolean used;
    private FrameSync(){}
    public record Marker(long first,long repeat) implements CustomPacketPayload {
        public static final Type<Marker> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("perfecthitbox","frame1"));
        public Type<Marker> type(){return TYPE;}
    }
    public record Echo(long value,boolean attack) implements CustomPacketPayload {
        public static final Type<Echo> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("perfecthitbox","echo1"));
        public Type<Echo> type(){return TYPE;}
    }
    static void register(PayloadRegistrar reg){
        StreamCodec<RegistryFriendlyByteBuf,Marker> marker=StreamCodec.composite(
            ByteBufCodecs.VAR_LONG,Marker::first,ByteBufCodecs.VAR_LONG,Marker::repeat,Marker::new);
        StreamCodec<RegistryFriendlyByteBuf,Echo> echo=StreamCodec.composite(
            ByteBufCodecs.VAR_LONG,Echo::value,ByteBufCodecs.BOOL,Echo::attack,Echo::new);
        reg.playToClient(Marker.TYPE,marker,(msg,ctx)->perfecthitbox.client.FrameReceipt.receive(msg));
        reg.playToServer(Echo.TYPE,echo,(msg,ctx)->{
            if(ctx.player() instanceof ServerPlayer player){
                FrameSync sync=SESSIONS.get(player);
                if(sync!=null)sync.receive(player.getServer().getTickCount(),msg);
            }
        });
    }
    // A pairing can happen after the level tick. Place the first marker
    // immediately after the spawn bundle, before the next entity update.
    static void paired(ServerPlayer player,int now){
        if(!player.connection.hasChannel(Marker.TYPE) || !player.connection.hasChannel(Echo.TYPE))return;
        if(!SESSIONS.containsKey(player))issue(player,now);
    }
    static int phase(ServerPlayer player,int since,int estimated){
        var sync=SESSIONS.get(player);
        return sync==null?estimated:sync.window.observedPhase(since,estimated);
    }
    static int[] walkFrames(ServerPlayer player,int since,int elapsed){
        var sync=SESSIONS.get(player);
        return sync==null?null:sync.window.walkFrames(since,elapsed);
    }
    // Queue the marker with the level's updates, before Connection.tick flushes them.
    @SubscribeEvent public static void tick(LevelTickEvent.Post event){
        if(!(event.getLevel() instanceof ServerLevel level))return;
        int now=level.getServer().getTickCount();
        for(ServerPlayer p:level.players()){
            if(!RemoteTimingServer.eligible(p) || !p.connection.hasChannel(Marker.TYPE)
                    || !p.connection.hasChannel(Echo.TYPE) || !Melee.tracking(p)){
                SESSIONS.remove(p);
                continue;
            }
            issue(p,now);
        }
    }
    private static void issue(ServerPlayer p,int now){
        FrameSync sync=SESSIONS.computeIfAbsent(p,k->new FrameSync());
        if(sync.issuedAt==now)return;
        sync.issuedAt=now;
        long first=RANDOM.nextLong(),repeat=RANDOM.nextLong();
        sync.issuedNanos=System.nanoTime();
        sync.window.issue(now,first,repeat,sync.issuedNanos);
        PacketDistributor.sendToPlayer(p,new Marker(first,repeat));
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){
        if(event.getEntity() instanceof ServerPlayer player)SESSIONS.remove(player);
    }
    private void receive(int now,Echo msg){
        armed=false;
        replay=false;
        if(msg.attack()){
            armedNanos=System.nanoTime();
            replay=used && msg.value()==lastUsed;
            armed=ready && acknowledged==msg.value() && now-receivedAt<=2 &&
                    armedNanos-receivedNanos<=95_000_000L;
            if(armed){lastUsed=msg.value();used=true;}
            armedAt=now;
            ready=false;
        }else{
            long arrival=System.nanoTime();
            ready=window.acknowledge(now,msg.value(),arrival);
            if(ready){
                acknowledged=msg.value();
                receivedNanos=arrival;
                receivedAt=now;
                // Capture before the following issue replaces the timestamp.
                // FrameWindow independently checks the echoed marker's tick.
                sameTickNanos=issuedAt==now?receivedNanos-issuedNanos:-1;
            }
        }
    }
    static boolean replayed(ServerPlayer p,int tick){
        var sync=SESSIONS.get(p);
        return sync!=null && sync.replay && tick-sync.armedAt>=0 && tick-sync.armedAt<=1;
    }
    // Called on the server thread in the same transaction as consume().
    // No client timestamp or packet field contributes to this value.
    static int receivedAt(ServerPlayer p,int fallback){
        var sync=SESSIONS.get(p);
        return sync==null?fallback:sync.receivedAt;
    }
    static double measuredDelay(ServerPlayer p){
        var sync=SESSIONS.get(p);
        if(sync==null || !sync.armed || !RemoteTimingServer.eligible(p) || p.connection.latency()>=200)
            return TrackedMotion.NO_MATCH;
        return sync.window.measuredDelay(sync.receivedAt);
    }
    static int[] consume(ServerPlayer p,double delay){
        FrameSync sync=SESSIONS.get(p);
        if(sync==null || !sync.armed)return null;
        sync.armed=false;
        int now=p.getServer().getTickCount();
        long received=System.nanoTime();
        if(!FrameWindow.freshAttack(now,sync.armedAt,sync.receivedAt,
                received-sync.receivedNanos,received-sync.armedNanos))return null;
        // Check the RTT at receipt, separately from client input scheduling.
        // Only the most recent receipt can arm one proposal.
        int[] frames=sync.window.history(sync.receivedAt,delay,
            now-sync.receivedAt<=1?sync.sameTickNanos:-1);
        if(frames==null)return null;
        int age=now-frames[frames.length-1];
        return age<=5 && age<=Math.ceil(delay)+2?frames:null;
    }
}
