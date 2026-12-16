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
    public static void request(ResourceLocation id) {
        if(BuiltInRegistries.ENTITY_TYPE.containsKey(id) && seen.add(id))queue.add(id);
    }
    private static PoseRecorder recorder;
    private static ResourceLocation current;
    private static java.util.concurrent.CompletableFuture<byte[]> packed;
    private static long workNs,lastFrameNs,credit;
    public static boolean busy(){return !queue.isEmpty() || current!=null;}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event){
        seen.clear();queue.clear();current=null;recorder=null;packed=null;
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
            if(packed!=null){
                if(!packed.isDone())return;
                PacketDistributor.sendToServer(new PoseSync.Response(current,packed.join()));
                current=null;packed=null;
            }
            if(current==null){
                if(queue.isEmpty())return;
                var key=queue.remove();
                var type=BuiltInRegistries.ENTITY_TYPE.get(key);
                if(!(type.create(mc.level) instanceof Mob mob) || mob.isMultipartEntity())return;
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
            }while(System.nanoTime()-start<budget);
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
        while(!job.advance(mc)){}
        return job.encode();
    }
}
