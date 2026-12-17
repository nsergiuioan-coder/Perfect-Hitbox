package perfecthitbox.client;

import java.util.*;
import net.minecraft.client.Minecraft;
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
    private static final Queue<ResourceLocation> queue=new ArrayDeque<>();
    private static final Set<ResourceLocation> seen=new HashSet<>();
    private static final Queue<Variants.Request> variants=new ArrayDeque<>();
    private static java.util.concurrent.CompletableFuture<Variants.Reply> variantJob;
    public static void variant(Variants.Request request){
        if(variants.size()<32)variants.add(request);
    }
    private static void captureVariant(Minecraft mc) {
        if(variantJob!=null){
            if(!variantJob.isDone())return;
            var ready=variantJob;
            variantJob=null;
            var reply=ready.join();
            if(reply!=null)PacketDistributor.sendToServer(reply);
        }
        var request=variants.peek();
        if(request==null)return;
        if(!(mc.level.getEntity(request.entity()) instanceof Mob mob)){variants.remove();return;}
        if(mob.tickCount<1)return;
        variants.remove();
        if(!request.identity().equals(Variants.identity(mob)))return;
        double width=mob.getBbWidth(),height=mob.getBbHeight(),yaw=mob.yBodyRot;
        Surface mesh=ClickGeometry.captureProfile(mc,mob);
        variantJob=java.util.concurrent.CompletableFuture.supplyAsync(()->{
            try{
                return new Variants.Reply(request.entity(),VariantGeometry.encode(mesh,width,height,yaw));
            }catch(java.io.IOException | RuntimeException ex){
                com.mojang.logging.LogUtils.getLogger().warn("Cannot encode automatic variant: {}",ex.toString());
                return null;
            }
        });
    }
    public static void request(ResourceLocation id) {
        if(BuiltInRegistries.ENTITY_TYPE.containsKey(id) && seen.add(id))queue.add(id);
    }
    private static PoseRecorder recorder;
    private static ResourceLocation current;
    private static java.util.concurrent.CompletableFuture<byte[]> packed;
    private static long workNs,lastFrameNs,credit;
    public static boolean busy(){return !queue.isEmpty() || current!=null || variantJob!=null || !variants.isEmpty();}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event){
        seen.clear();queue.clear();current=null;recorder=null;packed=null;
        variants.clear();variantJob=null;
        workNs=lastFrameNs=credit=0;
    }
    @SubscribeEvent public static void render(RenderFrameEvent.Post event){
        if(!busy())return;
        var mc=Minecraft.getInstance();
        if(mc.level==null || mc.player==null || mc.player.tickCount<30 || mc.getOverlay()!=null || mc.getConnection()==null)return;
        long start=System.nanoTime();
        // Charge actual render-thread work, including any overshoot. A heavy
        // renderer must yield future frames instead of eating the same time
        // again each frame. Never accumulate a burst while the game is paused.
        credit=Math.min(240000L,credit+Math.clamp(start-lastFrameNs,0L,50000000L)/85);
        lastFrameNs=start;
        if(credit<85000L)return;
        long budget=credit;
        try {
            if(variantJob!=null || !variants.isEmpty()){
                try{captureVariant(mc);}
                catch(RuntimeException | LinkageError ex){
                    com.mojang.logging.LogUtils.getLogger().warn("No variant capture: {}",ex.toString());
                }
                return;
            }
            if(packed!=null){
                if(!packed.isDone())return;
                PacketDistributor.sendToServer(new PoseSync.Response(current,packed.join()));
                current=null;packed=null;
            }
            if(current==null){
                if(queue.isEmpty())return;
                var key=queue.remove();
                var type=BuiltInRegistries.ENTITY_TYPE.get(key);
                if(!(type.create(mc.level) instanceof Mob mob) || (mob.isMultipartEntity() && !Melee.canTargetBody(mob)))return;
                current=key;
                recorder=new PoseRecorder(mob);
            }
            do {
                if(recorder.advance(mc)){
                    var job=recorder;
                    recorder=null;
                    packed=java.util.concurrent.CompletableFuture.supplyAsync(()->{
                        try{return job.encode();}
                        catch(java.io.IOException ex){throw new java.io.UncheckedIOException(ex);}
                    });
                    return;
                }
            }while(!recorder.waiting() && System.nanoTime()-start<budget);
        }catch(Exception | LinkageError ex) {
            com.mojang.logging.LogUtils.getLogger().warn("No automatic collision profile for {}: {}",current,ex.toString());
            recorder=null;packed=null;current=null;
        }finally{
            long cost=System.nanoTime()-start;
            workNs+=cost;
            credit=Math.max(-5000000L,credit-cost);
        }
    }
    public static long workNs(){return workNs;}
    public static byte[] build(Minecraft mc,Mob mob) throws java.io.IOException {
        var job=new PoseRecorder(mob);
        while(!job.advance(mc)){
            if(job.waiting())java.util.concurrent.locks.LockSupport.parkNanos(100000L);
        }
        return job.encode();
    }
}
