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

/** One dispatch of the default, unspawned instance. No visibility culling or custom state. */
@Mod("bench")
public class Inventory {
    private final Map<UUID, Capture.Sample> samples = new HashMap<>();
    private boolean started, done;

    public Inventory() {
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
        int count;
        public VertexConsumer addVertex(float x, float y, float z) { count++; return this; }
        public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        public VertexConsumer setUv(float u, float v) { return this; }
        public VertexConsumer setUv1(int u, int v) { return this; }
        public VertexConsumer setUv2(int u, int v) { return this; }
        public VertexConsumer setNormal(float x, float y, float z) { return this; }
    }

    private Map<String, Object> probe(Minecraft mc, EntityType<?> type) {
        Map<String, Object> meta = new LinkedHashMap<>();
        try {
            var entity = type.create(mc.level);
            if (!(entity instanceof Mob mob)) {
                meta.put("status", entity == null ? "no_factory" : "not_mob");
                return meta;
            }
            mob.moveTo(0, 83, 0, 0, 0);
            meta.put("uuid", mob.getUUID());
            meta.put("multipart", mob.isMultipartEntity());
            var dispatcher = mc.getEntityRenderDispatcher();
            meta.put("renderer", dispatcher.getRenderer(mob).getClass().getName());
            Sink sink = new Sink();
            dispatcher.render(mob, 0, 0, -5, 0, 0, new PoseStack(), ignored -> sink, LightTexture.FULL_BRIGHT);
            meta.put("outgoing", sink.count);
            var s = samples.remove(mob.getUUID());
            if (s == null) {
                meta.put("status", "unavailable");
            } else {
                meta.put("frame", s.frame());
                meta.put("partial", s.partial());
                meta.put("vertices", s.vertices());
                meta.put("faces", s.surface().map(mesh -> mesh.faceCount()).orElse(0));
                meta.put("passes", s.passes());
                meta.put("ambiguous", s.ambiguous());
                meta.put("invalid", s.invalid());
                meta.put("status", s.invalid() ? "unsupported" : s.ambiguous() ? "ambiguous"
                        : s.surface().isEmpty() ? "unavailable" : "unambiguous");
            }
        } catch (RuntimeException error) {
            meta.put("status", "error");
            meta.put("reason", error.toString());
            error.printStackTrace();
        }
        return meta;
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
            if (filter.equals(key.getNamespace()) || filter.equals(key.toString()))
                result.put(key.toString(), probe(mc, type));
        }
        Files.writeString(Path.of("inventory.json"), new Gson().toJson(result));
    }
}
