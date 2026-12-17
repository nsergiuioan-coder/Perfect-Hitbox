package perfecthitbox.client;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Mob;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.network.PacketDistributor;
import perfecthitbox.*;

@EventBusSubscriber(modid="perfecthitbox",value=Dist.CLIENT)
public final class AutoPose {
    private static final Queue<PoseSync.Request> queue=new ArrayDeque<>();
    private static final Set<ResourceLocation> seen=new HashSet<>();
    private static final Queue<Variants.Request> variants=new ArrayDeque<>();
    private static CompletableFuture<Variants.Reply> variantJob;
    private static ClientPacketListener session;

    private static boolean connected(){
        var connection=Minecraft.getInstance().getConnection();
        if(session!=null && session!=connection)reset();
        session=connection;
        return connection!=null && connection.isAcceptingMessages();
    }

    public static void variant(Variants.Request request){
        if(connected() && variants.size()<32)variants.add(request);
    }
    private static void captureVariant(Minecraft mc) {
        var request=variants.peek();
        if(request==null)return;
        if(!(mc.level.getEntity(request.entity()) instanceof Mob mob)){variants.remove();return;}
        if(mob.tickCount<1)return;
        variants.remove();
        if(!request.identity().equals(Variants.identity(mob)))return;
        double width=mob.getBbWidth(),height=mob.getBbHeight(),yaw=mob.yBodyRot;
        Surface mesh=ClickGeometry.captureProfile(mc,mob);
        variantJob=CompletableFuture.supplyAsync(()->{
            try{
                return new Variants.Reply(request.entity(),VariantGeometry.encode(mesh,width,height,yaw));
            }catch(java.io.IOException | RuntimeException ex){
                com.mojang.logging.LogUtils.getLogger().warn("Cannot encode automatic variant: {}",ex.toString());
                return null;
            }
        });
    }
    public static void request(PoseSync.Request request) {
        var id=request.id();
        if(request.ticket()>0 && request.ticket()<=PoseSegments.MAX_TICKET && connected() &&
                BuiltInRegistries.ENTITY_TYPE.containsKey(id) && seen.add(id))queue.add(request);
    }

    // At most one encoding and one recording. The latter can finish while
    // the former runs, but cannot be submitted until its predecessor is sent.
    private record Encoding(PoseSync.Request request, CompletableFuture<byte[]> data) {}
    private static StateRecorder recorder;
    private static PoseSync.Request current;
    private static Encoding packed;
    private static boolean recorded,variantTurn=true;
    private static long workNs,lastFrameNs,credit;
    public static boolean busy(){
        return !queue.isEmpty() || current!=null || packed!=null || variantJob!=null || !variants.isEmpty();
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event){
        VisualSession.clear();
        reset();
    }
    private static void clearRecording(){
        current=null;recorder=null;recorded=false;
    }
    private static void reset(){
        if(packed!=null)packed.data().cancel(false);
        if(variantJob!=null)variantJob.cancel(false);
        clearRecording();
        seen.clear();queue.clear();packed=null;
        variants.clear();variantJob=null;variantTurn=true;session=null;
        workNs=lastFrameNs=credit=0;
    }

    private static void sendProfile(){
        var ready=packed;
        packed=null;
        try{
            for(var part:PoseSync.Response.parts(ready.request(),ready.data().join()))
                PacketDistributor.sendToServer(part);
        }catch(RuntimeException | LinkageError ex){
            com.mojang.logging.LogUtils.getLogger().warn("No automatic collision profile for {}: {}",ready.request().id(),ex.toString());
        }
    }
    private static void sendVariant(){
        var ready=variantJob;
        variantJob=null;
        try{
            var reply=ready.join();
            if(reply!=null)PacketDistributor.sendToServer(reply);
        }catch(RuntimeException | LinkageError ex){
            com.mojang.logging.LogUtils.getLogger().warn("No automatic variant: {}",ex.toString());
        }
    }
    private static boolean canRecord(){
        if(recorded)return packed==null;
        return recorder==null?!queue.isEmpty():!recorder.waiting();
    }
    private static void record(Minecraft mc,long start,long budget) throws java.io.IOException {
        if(current==null){
            var key=queue.remove();
            var type=BuiltInRegistries.ENTITY_TYPE.get(key.id());
            if(!(type.create(mc.level) instanceof Mob mob) || (mob.isMultipartEntity() && !Melee.canTargetBody(mob)))return;
            current=key;
            recorder=new StateRecorder(mob);
        }
        while(!recorded && !recorder.waiting() && System.nanoTime()-start<budget)
            recorded=recorder.advance(mc);
        if(recorded && packed==null){
            var job=recorder;
            packed=new Encoding(current,CompletableFuture.supplyAsync(()->{
                try{return job.encode();}
                catch(java.io.IOException ex){throw new java.io.UncheckedIOException(ex);}
            }));
            clearRecording();
        }
    }
    @SubscribeEvent public static void render(RenderFrameEvent.Post event){
        if(!busy())return;
        var mc=Minecraft.getInstance();
        if(session==null || mc.getConnection()!=session || !session.isAcceptingMessages()){reset();return;}
        if(mc.level==null || mc.player==null || mc.player.tickCount<30 || mc.getOverlay()!=null)return;
        long start=System.nanoTime();
        // Charge actual render-thread work, including any overshoot. A heavy
        // renderer must yield future frames instead of eating the same time
        // again each frame. Never accumulate a burst while the game is paused.
        credit=Math.min(240000L,credit+Math.clamp(start-lastFrameNs,0L,50000000L)/85);
        lastFrameNs=start;
        if(credit<85000L)return;
        boolean sendBase=packed!=null && packed.data().isDone();
        boolean sendExtra=variantJob!=null && variantJob.isDone();
        if(!sendBase && !sendExtra && !canRecord() && (variantJob!=null || variants.isEmpty()))return;
        long budget=credit;
        try {
            if(sendBase)sendProfile();
            if(System.nanoTime()-start>=budget)return;
            if(sendExtra)sendVariant();
            if(System.nanoTime()-start>=budget)return;
            // A pending variant or face ranking must not stall unrelated work.
            if(variantJob==null && !variants.isEmpty() && (variantTurn || !canRecord())){
                variantTurn=false;
                try{captureVariant(mc);}
                catch(RuntimeException | LinkageError ex){
                    com.mojang.logging.LogUtils.getLogger().warn("No variant capture: {}",ex.toString());
                }
            }
            if(canRecord() && System.nanoTime()-start<budget){
                variantTurn=true;
                record(mc,start,budget);
            }
        }catch(Exception | LinkageError ex) {
            com.mojang.logging.LogUtils.getLogger().warn("No automatic collision profile for {}: {}",current,ex.toString());
            clearRecording();
        }finally{
            long cost=System.nanoTime()-start;
            workNs+=cost;
            credit=Math.max(-5000000L,credit-cost);
        }
    }
    public static long workNs(){return workNs;}
    public static byte[] build(Minecraft mc,Mob mob) throws java.io.IOException {
        var job=new StateRecorder(mob);
        while(!job.advance(mc)){
            if(job.waiting())java.util.concurrent.locks.LockSupport.parkNanos(100000L);
        }
        return job.encode();
    }
}
