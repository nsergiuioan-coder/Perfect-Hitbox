package bench;

import com.google.gson.Gson;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import perfecthitbox.client.Capture;
import perfecthitbox.client.AttackPick;
import perfecthitbox.*;
import net.minecraft.client.renderer.RenderType;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;

/** Compare fresh queries against independently packed outgoing vertices in a lab client. */
@Mod("bench")
public class Universal {
    private static final Volumes profiles=loadProfiles();
    private static Volumes loadProfiles() {
        try { return Volumes.load(Volumes.class.getResourceAsStream("/perfecthitbox-volumes.bin.gz")); }
        catch(IOException e) { throw new UncheckedIOException(e); }
    }
    private final Map<UUID, Capture.Sample> samples = new HashMap<>();
    private boolean started, done;

    public Universal() {
        NeoForge.EVENT_BUS.register(this);
        Capture.observe(sample -> samples.put(sample.id(), sample));
    }

    @SubscribeEvent public void client(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!started && mc.screen instanceof TitleScreen title && mc.getOverlay() == null) {
            started = true;
            String name = "PH" + System.currentTimeMillis();
            var settings = new LevelSettings(name, GameType.CREATIVE, false, Difficulty.NORMAL, true,
                new GameRules(), WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel(name, settings, new WorldOptions(424242L, false, false),
                regs -> regs.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT)
                    .createWorldDimensions(), title);
        }
        if (done) mc.stop();
    }

    static class Sink implements VertexConsumer {
        final List<float[]> xyz=new ArrayList<>();
        final RenderType type;
        Sink(RenderType type) {this.type=type;}
        public VertexConsumer addVertex(float x, float y, float z) { xyz.add(new float[]{x,y,z}); return this; }
        public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        public VertexConsumer setUv(float u, float v) { return this; }
        public VertexConsumer setUv1(int u, int v) { return this; }
        public VertexConsumer setUv2(int u, int v) { return this; }
        public VertexConsumer setNormal(float x, float y, float z) { return this; }
    }

    private Map<String,Object> probe(Minecraft mc,EntityType<?> type) {
        Map<String,Object> result=new LinkedHashMap<>();
        try {
            var entity=type.create(mc.level);
            if (!(entity instanceof Mob mob)) return null;
            mob.moveTo(0,83,0,0,0);
            var dispatcher=mc.getEntityRenderDispatcher();
            result.put("renderer",dispatcher.getRenderer(mob).getClass().getName());
            result.put("pickable",mob.isPickable());
            result.put("multipart",mob.isMultipartEntity());
            var eligible=AttackPick.class.getDeclaredMethod("eligible",Entity.class,Entity.class,net.minecraft.world.entity.player.Player.class);
            eligible.setAccessible(true);
            result.put("eligible",eligible.invoke(null,mob,mc.getCameraEntity(),mc.player));
            var sample=AttackPick.class.getDeclaredMethod("sample",Minecraft.class,Entity.class,Ray.class,double.class);
            sample.setAccessible(true);
            List<Object> traces=new ArrayList<>();
            for (int i=0;i<3;i++) {
                mob.moveTo(i*2,83,0,i*35,i*5);
                mob.yBodyRot=i*35;
                mob.yHeadRot=i*52;
                mob.tickCount+=7;
                double height=mob.getBbHeight();
                Vec eye=new Vec(mob.getX()+(i==2?mob.getBbWidth()*.7:0),83+height*(.35+.15*i),5);
                Ray ray=new Ray(eye,new Vec(0,0,-1),12+4*i);
                var actual=(AttackPick.Entry)sample.invoke(null,mc,mob,ray,Double.POSITIVE_INFINITY);
                var row=new LinkedHashMap<String,Object>();
                traces.add(row);
                row.put("source",actual.source());
                row.put("hit",actual.hit());
                List<Sink> sinks=new ArrayList<>();
                var delta=mob.position().subtract(eye.x(),eye.y(),eye.z());
                var offset=dispatcher.getRenderer(mob).getRenderOffset(mob,1);
                var pos=delta.add(offset);
                float dx=(float)pos.x,dy=(float)pos.y,dz=(float)pos.z;
                samples.remove(mob.getUUID());
                dispatcher.render(mob,delta.x,delta.y,delta.z,mob.getYRot(),1,new PoseStack(),
                    typeOfPass->{var sink=new Sink(typeOfPass);sinks.add(sink);return sink;},
                    dispatcher.getPackedLightCoords(mob,1));
                var recorded=samples.get(mob.getUUID());
                var names=recorded.passes();
                row.put("passes",names);
                // Independent packed reference from the actual forwarded vertex stream.
                var batch=new Assembler.Batch(null);
                for(int p=0;p<names.size();p++) {
                    var sink=sinks.get(p);
                    var rt=sink.type;
                    if(names.get(p).endsWith("/SKIP") || RenderPass.classify(rt.name,RenderPass.BODY)==RenderPass.SKIP)continue;
                    var mode=switch(rt.mode()){
                        case QUADS -> Assembler.Mode.QUADS;
                        case TRIANGLES -> Assembler.Mode.TRIANGLES;
                        default -> null;
                    };
                    if(mode==null || rt.format()!=DefaultVertexFormat.NEW_ENTITY)continue;
                    var stream=batch.open(mode);
                    for(float[] v:sink.xyz)stream.accept(v[0]-dx,v[1]-dy,v[2]-dz);
                }
                var surface=batch.finish();
                var start=new Vec(eye.x()-(eye.x()+dx),eye.y()-(eye.y()+dy),eye.z()-(eye.z()+dz));
                Hit expected=Direct.first(new Ray(start,ray.unitDirection(),ray.reach()),surface,Double.POSITIVE_INFINITY).orElse(null);
                row.put("faces",surface.faceCount());row.put("expected",expected);
                row.put("exact",Objects.equals(expected,actual.hit()));
                String key=BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();
                if(!profiles.contains(key))throw new AssertionError("Missing server profile "+key);
                var serverEye=new Vec(eye.x()-mob.getX(),eye.y()-mob.getY(),eye.z()-mob.getZ());
                double candidate=profiles.distance(key,new Ray(serverEye,ray.unitDirection(),ray.reach()),
                    mob.getBbWidth(),mob.getBbHeight(),mob.yBodyRot,net.minecraft.util.Mth.wrapDegrees(mob.yHeadRot-mob.yBodyRot));
                row.put("profileHit",Double.isFinite(candidate));
                if(Double.isFinite(candidate))row.put("profileDistance",candidate);
                if (i==0 && surface.faceCount()>0) {
                    // Aim through the centre of a real face to exercise thin or
                    // off-centre models even if all axial probes miss.
                    Vec direction=target(surface,start);
                    Ray aimed=new Ray(eye,direction,128);
                    var probe=(AttackPick.Entry)sample.invoke(null,mc,mob,aimed,Double.POSITIVE_INFINITY);
                    var reference=Direct.first(new Ray(start,direction,128),surface,Double.POSITIVE_INFINITY).orElse(null);
                    result.put("target",probe.hit());
                    result.put("targetReference",reference);
                    result.put("targetSource",probe.source());
                }
            }
            result.put("traces",traces);
        } catch (Exception | LinkageError error) {
            result.put("error",error.toString());
            error.printStackTrace();
        }
        return result;
    }

    private static Vec target(Surface mesh,Vec origin) {
        double[] p=mesh.xyz();
        int[] ids=mesh.indices();
        Vec first=null;
        for(int i=0;i<ids.length;i+=3) {
            int a=3*ids[i],b=3*ids[i+1],c=3*ids[i+2];
            double x=(p[a]+p[b]+p[c])/3-origin.x();
            double y=(p[a+1]+p[b+1]+p[c+1])/3-origin.y();
            double z=(p[a+2]+p[b+2]+p[c+2])/3-origin.z();
            double len=Math.sqrt(x*x+y*y+z*z);
            if (len<=1e-6) continue;
            Vec d=new Vec(x/len,y/len,z/len);
            if (first==null) first=d;
            if (Direct.first(new Ray(origin,d,128),mesh,Double.POSITIVE_INFINITY).isPresent()) return d;
            if(i>=30) break;
        }
        return first;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST) public void frame(RenderFrameEvent.Post event) throws IOException {
        var mc = Minecraft.getInstance();
        if (done || mc.level == null || mc.player == null || mc.player.tickCount < 60 || mc.getOverlay() != null) return;
        done = true;
        Map<String, Object> result = new TreeMap<>();
        String filter = System.getProperty("inventory");
        if (filter.equals("minecraft")) {
            Map<String, Integer> cubes = new TreeMap<>();
            mc.getEntityModels().bakeLayer(ModelLayers.COW).visit(new PoseStack(),
                (pose, part, i, cube) -> cubes.merge(part, 1, Integer::sum));
            Files.writeString(Path.of("baked-cow.json"), new Gson().toJson(cubes));
        }
        for (var type : BuiltInRegistries.ENTITY_TYPE) {
            var key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            if (filter.equals(key.getNamespace()) || filter.equals("all"))
                result.put(key.toString(), probe(mc, type));
        }
        Files.writeString(Path.of("universal.json"), new Gson().toJson(result));
    }
}
