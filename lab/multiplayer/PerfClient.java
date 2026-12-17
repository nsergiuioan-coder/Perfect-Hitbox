package phclient;

import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;

@Mod("phclient")
public class PerfClient {
    private final Path dir=Path.of(System.getProperty("lab.sync"));
    private final boolean enabled=Boolean.getBoolean("lab.product");
    private final String[] scenes=System.getProperty("lab.scenes").split(",");
    private final int reach=Integer.getInteger("lab.reach");
    private final long warm=Long.getLong("lab.warm")*1_000_000_000L;
    private final long duration=Long.getLong("lab.seconds")*1_000_000_000L;
    private final long[] frames=new long[60000],clicks=new long[5000];
    private int[] ids;
    private double[] x;
    private boolean[] moved;
    private boolean connecting;
    private int stage,state,n,attempts,sent,wrong,clientTicks;
    private long stable,start,last;
    public PerfClient(){NeoForge.EVENT_BUS.register(this);}
    private static class PH {
        static HitResult pick(Minecraft mc){return perfecthitbox.client.AttackPick.select(mc.hitResult);}
        static boolean busy(){return perfecthitbox.client.AutoPose.busy();}
    }
    private void signal(String name,String value)throws Exception{
        Files.writeString(dir.resolve(name+".tmp"),value);
        Files.move(dir.resolve(name+".tmp"),dir.resolve(name));
    }
    private boolean loaded(Minecraft mc){
        for(int id:ids)if(mc.level.getEntity(id)==null){
            if(mc.player.tickCount%60==0)System.out.println("Waiting for entity "+id+" of "+ids.length);
            return false;
        }
        return Math.abs(mc.player.entityInteractionRange()-reach)<.001;
    }
    private void click(Minecraft mc,boolean measure){
        long before=System.nanoTime();
        mc.gameRenderer.pick(1);
        HitResult hit=enabled?PH.pick(mc):mc.hitResult;
        if(!measure)return;
        if(hit instanceof EntityHitResult e){
            if(e.getEntity().getId()==ids[0]){
                mc.gameMode.attack(mc.player,e.getEntity());sent++;
            }else wrong++;
        }
        clicks[attempts++]=System.nanoTime()-before;
    }

    @SubscribeEvent public void run(ClientTickEvent.Pre e)throws Exception{
        var mc=Minecraft.getInstance();
        if(state!=3 && (Files.exists(dir.resolve("stop"))||Files.exists(dir.resolve("complete")))){
            mc.stop();return;
        }
        if(!connecting && mc.screen instanceof TitleScreen && mc.getOverlay()==null && Files.exists(dir.resolve("listen"))){
            connecting=true;
            String address="127.0.0.1:"+Integer.getInteger("lab.port");
            ConnectScreen.startConnecting(mc.screen,mc,ServerAddress.parseString(address),
                new ServerData("Loopback",address,ServerData.Type.OTHER),false,null);
        }
        if(connecting && mc.screen instanceof DisconnectedScreen){
            signal("abort","disconnected");mc.stop();return;
        }
        if(mc.player==null || mc.level==null || mc.getOverlay()!=null || stage==scenes.length)return;
        if(state==0){
            var path=dir.resolve("actors"+stage);
            if(!Files.exists(path))return;
            ids=Files.readAllLines(path).stream().mapToInt(Integer::parseInt).toArray();
            int expect=scenes[stage].equals("boss")?1:Integer.parseInt(scenes[stage]);
            if(ids.length!=expect)throw new AssertionError("scene size");
            stable=0;state=1;
        }
        if(mc.screen!=null && state<3)mc.setScreen(null);
        mc.options.hideGui=true;
        float yaw=scenes[stage].equals("boss")?180:0;
        mc.player.setYRot(yaw);mc.player.setYHeadRot(yaw);mc.player.setXRot(0);
        if(state==1){
            if(!loaded(mc) || (enabled&&PH.busy())){stable=0;return;}
            if(stable==0)stable=System.nanoTime();
            if(mc.player.tickCount%5==0)click(mc,false);
            if(System.nanoTime()-stable>=warm){
                System.out.println("PERF_READY "+scenes[stage]+" "+mc.player.position()+" reach="+mc.player.entityInteractionRange()
                    +" gpu="+org.lwjgl.opengl.GL11.glGetString(7937));
                signal("ready"+stage,"ready");state=2;
            }
        }else if(state==2 && Files.exists(dir.resolve("go"+stage))){
            if(!loaded(mc))throw new AssertionError("actors not loaded");
            x=new double[ids.length];moved=new boolean[ids.length];
            for(int i=0;i<ids.length;i++)x[i]=mc.level.getEntity(ids[i]).getX();
            n=attempts=sent=wrong=clientTicks=0;start=0;state=3;
        }else if(state==3 && start!=0){
            if(clientTicks%5==0)click(mc,true);
            if(++clientTicks%10==0){
                if(!loaded(mc) || (enabled&&PH.busy()))throw new AssertionError("scene changed");
                for(int i=0;i<ids.length;i++)
                    if(Math.abs(x[i]-mc.level.getEntity(ids[i]).getX())>.005)moved[i]=true;
            }
        }
    }

    @SubscribeEvent(priority=EventPriority.LOWEST) public void frame(RenderFrameEvent.Post event)throws Exception{
        if(state!=3)return;
        long now=System.nanoTime();
        var mc=Minecraft.getInstance();
        if(mc.screen!=null||mc.getOverlay()!=null||mc.player==null||mc.getCameraEntity()!=mc.player
            ||mc.getEntityRenderDispatcher().shouldRenderHitBoxes()||mc.options.enableVsync().get()
            ||mc.options.framerateLimit().get()!=260||mc.getWindow().getWidth()!=1280||mc.getWindow().getHeight()!=720)
            throw new AssertionError("unstable rendering settings");
        if(start==0){start=last=now;return;}
        frames[n++]=now-last;last=now;
        if(now-start<duration)return;
        if(enabled && Boolean.getBoolean("lab.guardians") && Boolean.getBoolean("perfecthitbox.visualSync")){
            try{
                var cls=Class.forName("perfecthitbox.client.VisualSession");
                var field=cls.getDeclaredField("sessions");
                var alignment=cls.getDeclaredField("alignment");
                field.setAccessible(true);
                alignment.setAccessible(true);
                var sessions=(java.util.Map<?,?>)field.get(null);
                var pulse=cls.getDeclaredField("pulse");
                pulse.setAccessible(true);
                int active=0,running=0;
                for(int id:ids){
                    Object session=sessions.get(mc.level.getEntity(id));
                    if(session==null)continue;
                    boolean dynamic=(boolean)pulse.getType().getMethod("active").invoke(pulse.get(session));
                    if(dynamic)running++;
                    if(dynamic || alignment.get(session)!=null)active++;
                }
                var batch=Class.forName("perfecthitbox.client.AlignedCubes");
                var counters=new java.util.ArrayList<String>();
                for(String name:new String[]{"directAttempts","directHits","directMismatches"}){
                    var count=batch.getDeclaredField(name);
                    count.setAccessible(true);
                    counters.add(Long.toString(count.getLong(null)));
                }
                signal("direct"+stage,String.join(",",counters));
                try{
                    var type=Class.forName("perfecthitbox.client.DirectPulse");
                    var cached=type.getDeclaredField("reusedLeaves");
                    var eligible=type.getDeclaredField("eligibleLeaves");
                    cached.setAccessible(true);eligible.setAccessible(true);
                    signal("rotations"+stage,cached.getLong(null)+","+eligible.getLong(null));
                    var scratch=new java.util.ArrayList<String>();
                    for(String key:new String[]{"reusedPushes","refreshes","basisChanges","refreshRejects","motionRejects"}){
                        var metric=type.getDeclaredField(key);
                        metric.setAccessible(true);
                        scratch.add(Long.toString(metric.getLong(null)));
                    }
                    signal("scratch"+stage,String.join(",",scratch));
                }catch(NoSuchFieldException previous){/* Pre-cache build. */}
                signal("dynamic"+stage,Integer.toString(running));
                signal("aligned"+stage,Integer.toString(active));
            }catch(ReflectiveOperationException ex){throw new AssertionError(ex);}
        }
        int moving=0;
        for(boolean m:moved)if(m)moving++;
        if(!loaded(mc))throw new AssertionError("scene unloaded");
        var data=new StringBuilder("frame_ns\n");
        for(int i=0;i<n;i++)data.append(frames[i]).append('\n');
        signal("frames"+stage+".csv",data.toString());
        var times=new StringBuilder("click_ns\n");
        for(int i=0;i<attempts;i++)times.append(clicks[i]).append('\n');
        signal("clicks"+stage+".csv",times.toString());
        signal("done"+stage,attempts+","+sent+","+wrong+","+moving+","+ids.length+","+clientTicks);
        System.out.println("PERF_CLIENT "+scenes[stage]+" frames="+n+" attempts="+attempts+" sent="+sent+" moving="+moving);
        stage++;state=0;
    }
}
