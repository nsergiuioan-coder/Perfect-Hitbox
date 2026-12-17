package phlab;

import com.google.gson.*;
import java.util.*;
import java.nio.file.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import perfecthitbox.Direct;
import perfecthitbox.Ray;
import perfecthitbox.Vec;
import perfecthitbox.Surface;
import perfecthitbox.client.ClickGeometry;

@Mod("phclient")
public class SyncedClient extends SyncGrid {
    private int stage;
    private Mob actor;
    private boolean connected;
    private Map<String,Object> row;
    private final java.lang.reflect.Method capture,place,turn;

    public SyncedClient()throws Exception{
        capture=ClickGeometry.class.getDeclaredMethod("captureProfile",Minecraft.class,Mob.class);
        place=Camera.class.getDeclaredMethod("setPosition",Vec3.class);
        turn=Camera.class.getDeclaredMethod("setRotation",float.class,float.class);
        capture.setAccessible(true);place.setAccessible(true);turn.setAccessible(true);
        NeoForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent public void hold(EntityTickEvent.Pre e){
        if(actor!=null && e.getEntity()==actor && actor.tickCount>=settle)e.setCanceled(true);
    }

    private void render(Minecraft mc,JsonArray input)throws Exception{
        if(actor.isRemoved() || mc.level.getEntity(actor.getId())!=actor)throw new IllegalStateException("lost actor");
        var viewer=mc.player;
        var camera=mc.gameRenderer.getMainCamera();
        var home=viewer.position();
        var eyeHome=camera.getPosition();
        float yaw=camera.getYRot(),pitch=camera.getXRot();
        int age=actor.tickCount;
        var initial=actor.position();
        float y0=actor.getYRot(),p0=actor.getXRot(),body=actor.yBodyRot,head=actor.yHeadRot;
        var poses=new ArrayList<Map<String,Object>>();
        row.put("poses",poses);
        row.put("renderer",mc.getEntityRenderDispatcher().getRenderer(actor).getClass().getName());
        row.put("beforeRender",snapshot(actor));
        var intermediates=continuous?new ArrayList<Integer>(36):null;
        var invalid=continuous?new ArrayList<Integer>():null;
        if(continuous){
            row.put("intermediateTicks",intermediates);
            row.put("invalidIntermediateTicks",invalid);
        }
        try{
            turn.invoke(camera,180f,0f);
            for(int i=0;i<6;i++){
                var record=new LinkedHashMap<String,Object>();
                poses.add(record);
                var frame=input.get(i).getAsJsonObject();
                var ref=frame.getAsJsonObject("before");
                if(!actor.getUUID().toString().equals(ref.get("uuid").getAsString()))throw new AssertionError("UUID changed");
                double x=ref.get("x").getAsDouble(),y=ref.get("y").getAsDouble(),z=ref.get("z").getAsDouble();
                // Use the server's normalized grid for both rays, without replacing
                // the observed client's synchronized dimensions or its variant.
                double w=(double)ref.get("width").getAsFloat(),h=(double)ref.get("height").getAsFloat();
                double reach=frame.get("reach").getAsDouble();
                if(continuous){
                    // Same frozen TCP actor and angles throughout each seven-tick
                    // block. Advance only the renderer, never the entity or AI.
                    place.invoke(camera,eye(viewer,x,y,z,w,h,60));
                    for(int t=i*7+1;t<(i+1)*7;t++){
                        poseAt(actor,x,y,z,i,t);
                        try{
                            capture.invoke(null,mc,actor);
                        }catch(java.lang.reflect.InvocationTargetException failure){
                            // A transient non-finite warm-up mesh is not a ray
                            // result. Record it. All measured passes remain strict.
                            if(!(failure.getCause() instanceof IllegalArgumentException cause)
                                    || !cause.getClass().getName().equals(ClickGeometry.class.getName()+"$InvalidMesh"))
                                throw failure;
                            invalid.add(t);
                        }
                        intermediates.add(t);
                    }
                }
                pose(actor,x,y,z,i);
                record.put("before",snapshot(actor));record.put("pose",i);record.put("reach",reach);
                StringBuilder mask=new StringBuilder();
                int min=Integer.MAX_VALUE,max=0;
                for(int j=0;j<121;j++){
                    var eye=eye(viewer,x,y,z,w,h,j);
                    place.invoke(camera,eye);
                    if(j==0 || j==120)record.put("eye"+j,List.of(eye.x,eye.y,eye.z));
                    Surface mesh=(Surface)capture.invoke(null,mc,actor);
                    if(mesh.faceCount()==0)throw new IllegalStateException("empty surface");
                    if(j==0 && Boolean.getBoolean("lab.mesh")){
                        try(var sink=new java.io.DataOutputStream(new java.io.BufferedOutputStream(
                                Files.newOutputStream(dir.resolve("mesh"+stage+"_"+i+".bin"))))){
                            for(int p:mesh.indices())for(int k=0;k<3;k++)sink.writeFloat((float)mesh.xyz()[3*p+k]);
                        }
                    }
                    min=Math.min(min,mesh.faceCount());max=Math.max(max,mesh.faceCount());
                    Vec3 offset=eye.subtract(actor.position());
                    var ray=new Ray(new Vec(offset.x,offset.y,offset.z),new Vec(direction.x,direction.y,direction.z),reach);
                    mask.append(Direct.first(ray,mesh,Double.POSITIVE_INFINITY).isPresent()?'1':'0');
                    if(j==0)record.put("afterFirst",snapshot(actor));
                }
                record.put("mask",mask.toString());record.put("minFaces",min);record.put("maxFaces",max);
                record.put("after",snapshot(actor));
            }
        }finally{
            viewer.moveTo(home.x,home.y,home.z,waitingYaw,0);
            turn.invoke(camera,yaw,pitch);place.invoke(camera,eyeHome);
            row.put("afterRender",snapshot(actor));
            actor.moveTo(initial.x,initial.y,initial.z,y0,p0);
            actor.tickCount=age;actor.yBodyRotO=actor.yBodyRot=body;actor.yHeadRotO=actor.yHeadRot=head;
        }
    }

    @SubscribeEvent public void tick(ClientTickEvent.Pre event)throws Exception{
        var mc=Minecraft.getInstance();
        if(Files.exists(dir.resolve("stop"))||Files.exists(dir.resolve("complete"))){mc.stop();return;}
        if(!connected && mc.screen instanceof TitleScreen && mc.getOverlay()==null && Files.exists(dir.resolve("listen"))){
            connected=true;
            String address="127.0.0.1:"+Integer.getInteger("lab.port");
            ConnectScreen.startConnecting(mc.screen,mc,ServerAddress.parseString(address),
                new ServerData("Loopback",address,ServerData.Type.OTHER),false,null);
        }
        if(connected && mc.screen instanceof DisconnectedScreen){
            Files.writeString(dir.resolve("abort"),"disconnected");mc.stop();return;
        }
        if(mc.player==null || mc.level==null || mc.getOverlay()!=null || mc.player.tickCount<15)return;
        if(mc.screen!=null)mc.setScreen(null);
        mc.player.setYRot(waitingYaw);mc.player.setYHeadRot(waitingYaw);mc.player.setXRot(0);
        if(continuous)mc.player.yRotO=mc.player.yHeadRotO=waitingYaw;
        if(Files.exists(dir.resolve("server"+stage+".json"))){stage++;actor=null;return;}
        if(actor==null){
            Path signal=dir.resolve("actor"+stage);
            if(!Files.exists(signal))return;
            JsonObject remote=JsonParser.parseString(Files.readString(signal)).getAsJsonObject();
            if(!(mc.level.getEntity(remote.get("entity").getAsInt()) instanceof Mob mob))return;
            if(!mob.getUUID().toString().equals(remote.get("uuid").getAsString()) ||
                !id(mob).equals(remote.get("id").getAsString()))throw new AssertionError("TCP spawn identity mismatch");
            actor=mob;row=new LinkedHashMap<>();
            row.put("index",stage);row.put("id",id(actor));row.put("received",snapshot(actor));
        }
        if(!row.containsKey("settled")){
            if(actor.tickCount<settle && !actor.isRemoved())return;
            row.put("settled",snapshot(actor));
            send("seen"+stage,row.get("settled"));
            return;
        }
        Path input=dir.resolve("grid"+stage);
        if(!Files.exists(input))return;
        try{render(mc,JsonParser.parseString(Files.readString(input)).getAsJsonArray());}
        catch(Exception|AssertionError|LinkageError|StackOverflowError e){row.put("error",problem(e));e.printStackTrace();}
        System.out.println("SYNC_VIEW "+stage+" "+id(actor)+" "+row.getOrDefault("error","ok"));
        send("client"+stage+".json",row);
        actor=null;stage++;
    }
}
