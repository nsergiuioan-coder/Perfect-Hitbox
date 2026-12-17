package perfecthitbox;

import java.security.SecureRandom;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.IntSupplier;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Vanilla ping/pong for remote peers that negotiated the combat channel. */
@EventBusSubscriber(modid="perfecthitbox")
public final class RemoteTimingServer {
    private RemoteTimingServer(){}
    private static final IntSupplier IDS=new SecureRandom()::nextInt;
    // A login owns its clock. A new connection with the same UUID must warm up again.
    private static final Map<ServerGamePacketListenerImpl,RemoteTiming> CLOCKS=
        Collections.synchronizedMap(new WeakHashMap<>());

    static boolean eligible(ServerPlayer player){
        var listener=player.connection;
        return !(player instanceof FakePlayer) && listener!=null && listener.isAcceptingMessages()
            && !listener.getConnection().isMemoryConnection()
            && listener.hasChannel(PerfectHitbox.Combat.TYPE);
    }

    /** Runs after entity tracker updates and resumeFlushing, staggered across players. */
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        var server=event.getServer();
        for(var player:server.getPlayerList().getPlayers()){
            if((server.getTickCount()-player.getId())%5!=0 || !eligible(player))continue;
            var listener=player.connection;
            var clock=CLOCKS.computeIfAbsent(listener,k->new RemoteTiming());
            Integer challenge=clock.begin(System.nanoTime(),IDS);
            if(challenge!=null)listener.send(new ClientboundPingPacket(challenge));
        }
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){
        if(event.getEntity() instanceof ServerPlayer player)CLOCKS.remove(player.connection);
    }

    /** Netty thread. Never access a player or the world here. */
    public static void pong(ServerGamePacketListenerImpl listener,int id){
        long now=System.nanoTime();
        RemoteTiming clock=CLOCKS.get(listener);
        if(clock!=null)clock.pong(id,now);
    }

    public static double delay(ServerPlayer player){
        if(!eligible(player) || player.connection.latency()>=200)return TrackedMotion.NO_MATCH;
        var clock=CLOCKS.get(player.connection);
        return clock==null ? TrackedMotion.NO_MATCH : clock.delay(System.nanoTime());
    }

    public static int samples(ServerPlayer player){
        var clock=CLOCKS.get(player.connection);
        return clock==null ? 0 : clock.samples(System.nanoTime());
    }

    public static double rttMillis(ServerPlayer player){
        var clock=CLOCKS.get(player.connection);
        return clock==null ? -1 : clock.rttMillis(System.nanoTime());
    }
}
