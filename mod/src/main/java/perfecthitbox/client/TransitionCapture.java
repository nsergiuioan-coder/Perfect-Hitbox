package perfecthitbox.client;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import perfecthitbox.MotionCurves;
import perfecthitbox.TransitionGeometry;
import perfecthitbox.Transitions;
import perfecthitbox.Variants;

/** Observe one newly tracked mob at a time, without ticking or posing it. */
@EventBusSubscriber(modid="perfecthitbox",value=Dist.CLIENT)
public final class TransitionCapture {
    private static final long SAMPLE_NS=8_000_000L, TOTAL_NS=24_000_000L;
    private static final byte[] SKIP=new byte[0];
    private static TransitionCapture active;

    private final Transitions.Request request;
    private final ClientPacketListener connection;
    private final Mob mob;
    private final TransitionGeometry geometry=new TransitionGeometry();
    private CompletableFuture<byte[]> packed;
    private String variant;
    private float scale;
    private long cost;
    private int nextTick=1;

    private TransitionCapture(Transitions.Request request,ClientPacketListener connection,Mob mob){
        this.request=request;
        this.connection=connection;
        this.mob=mob;
    }

    public static void request(Transitions.Request request){
        var mc=Minecraft.getInstance();
        var connection=mc.getConnection();
        if(connection==null || !connection.isAcceptingMessages() || mc.player==null ||
                !mc.player.hasPermissions(4) || mc.hasSingleplayerServer())return;
        if(active!=null && (active.connection!=connection || active.mob.isRemoved()))active=null;
        if(active!=null || mc.level==null || !(mc.level.getEntity(request.entity()) instanceof Mob mob)
                || !mob.getUUID().equals(request.uuid()) || mob.tickCount>1){
            reply(connection,request,SKIP);
            return;
        }
        active=new TransitionCapture(request,connection,mob);
    }

    private static void reply(ClientPacketListener connection,Transitions.Request request,byte[] data){
        if(Minecraft.getInstance().getConnection()==connection && connection.isAcceptingMessages()
                && connection.hasChannel(Transitions.Reply.TYPE))
            PacketDistributor.sendToServer(new Transitions.Reply(request.entity(),request.uuid(),data));
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event){
        active=null;
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        var job=active;
        if(job==null)return;
        byte[] result;
        try{
            result=job.advance(Minecraft.getInstance());
        }catch(IOException | RuntimeException | LinkageError error){
            result=SKIP;
        }
        if(result==null)return;
        active=null;
        reply(job.connection,job.request,result);
    }

    /** Null means still collecting or encoding. An empty reply releases the
     * server's pending request so it can observe a different spawn. */
    private byte[] advance(Minecraft mc) throws IOException {
        long start=System.nanoTime();
        if(mc.getConnection()!=connection || !connection.isAcceptingMessages() || mc.level!=mob.level()
                || mc.player==null || !mc.player.hasPermissions(4)
                || mc.level.getEntity(request.entity())!=mob || !mob.getUUID().equals(request.uuid())
                || !mob.isAlive() || mob.isRemoved() || Transitions.state(mob)!=request.state()
                || !(Math.abs(Mth.wrapDegrees(mob.yHeadRot-mob.yBodyRot))<=2 && Math.abs(mob.getXRot())<=2))
            return SKIP;
        if(nextTick==1){
            variant=Variants.identity(mob);
            scale=mob.getScale();
        }else if(scale!=mob.getScale() || !Objects.equals(variant,Variants.identity(mob)))return SKIP;
        if(packed!=null)return packed.isDone()?packed.join():null;
        if(mob.tickCount!=nextTick)return SKIP;
        var mesh=ClickGeometry.captureProfile(mc,mob);
        geometry.add(nextTick,mesh,mob.getBbWidth(),mob.getBbHeight(),mob.yBodyRot);
        long sample=System.nanoTime()-start;
        cost+=sample;
        if(sample>SAMPLE_NS || cost>TOTAL_NS)return SKIP;
        if(nextTick++==MotionCurves.TICKS){
            // Capture only the detached recording in the worker closure.
            TransitionGeometry recording=geometry;
            packed=CompletableFuture.supplyAsync(()->{
                try{return recording.encode();}
                catch(IOException | RuntimeException ex){return SKIP;}
            });
        }
        return null;
    }
}
