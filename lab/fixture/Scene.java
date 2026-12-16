package bench;

import com.google.gson.Gson;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.manasmods.tensura.entity.magic.misc.PrimedCharybdisCoreEntity;
import io.github.manasmods.tensura.entity.monster.CharybdisEntity;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import local.midnight.Swim;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.CowRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.model.CowModel;
import net.minecraft.client.model.SkeletonModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import perfecthitbox.client.Capture;

/** Lab only. Adapted from the measurement archive's Bench.java. */
@Mod("bench")
public class Scene {
    private final Map<UUID, Capture.Sample> samples = new HashMap<>();
    private boolean started, done;
    private volatile int ticks;
    private MotionScene motion;

    public Scene() {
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
        if (mc.player != null && ticks > 40 && !done) {
            mc.options.hideGui = true;
            if (mc.screen != null) mc.setScreen(null);
        }
        if (done) mc.stop();
    }

    @SubscribeEvent public void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (server.getPlayerList().getPlayers().isEmpty()) return;
        var player = server.getPlayerList().getPlayers().getFirst();
        var level = server.overworld();
        ticks++;
        if (ticks == 1) {
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
            level.setDayTime(6000);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            player.teleportTo(-43, 103, 34);
        }
        if (ticks == 6) {
            var core = new PrimedCharybdisCoreEntity(level, 0, 82, 0);
            core.setFuse(3);
            level.addFreshEntity(core);
        }
        for (Entity entity : level.getAllEntities()) if (entity instanceof CharybdisEntity boss) {
            boss.setPos(0, 83, 0);
            boss.setNoAi(true);
            boss.setNoGravity(true);
            boss.setYRot(0);
            boss.yBodyRot = 0;
            boss.setYHeadRot(0);
            boss.setDeltaMovement(Vec3.ZERO);
            if (ticks < 100) player.lookAt(EntityAnchorArgument.Anchor.EYES, boss.position().add(0, 6, 0));
        }
    }

    // Hash the original vs. forwarded stream independently of the geometry observer.
    static final class Audit implements MultiBufferSource, VertexConsumer {
        int count;
        long hash = 0xcbf29ce484222325L;
        void add(int v) { hash = (hash ^ v) * 0x100000001b3L; }
        void add(float v) { add(Float.floatToRawIntBits(v)); }
        public VertexConsumer getBuffer(RenderType type) { add(type.toString().hashCode()); return this; }
        public VertexConsumer addVertex(float x, float y, float z) { count++; add(x); add(y); add(z); return this; }
        public VertexConsumer setColor(int r, int g, int b, int a) { add(r); add(g); add(b); add(a); return this; }
        public VertexConsumer setUv(float u, float v) { add(u); add(v); return this; }
        public VertexConsumer setUv1(int u, int v) { add(u); add(v); return this; }
        public VertexConsumer setUv2(int u, int v) { add(u); add(v); return this; }
        public VertexConsumer setNormal(float x, float y, float z) { add(x); add(y); add(z); return this; }
    }

    void save(String label, Entity entity, Audit original, Audit forwarded) throws IOException {
        var sample = Objects.requireNonNull(samples.get(entity.getUUID()), label);
        var mesh = sample.surface().orElseThrow(() -> new IllegalStateException(label + " " + sample));
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("frame", sample.frame());
        meta.put("partial", sample.partial());
        meta.put("uuid", sample.id());
        meta.put("vertices", sample.vertices());
        meta.put("faces", mesh.faceCount());
        meta.put("passes", sample.passes());
        meta.put("ambiguous", sample.ambiguous());
        meta.put("invalid", sample.invalid());
        if (label.equals("cow") || label.equals("skeleton"))
            meta.put("boxes", controlBoxes(entity));
        if (original != null) {
            meta.put("original", original.count);
            meta.put("forwarded", forwarded.count);
            meta.put("baseline", Long.toHexString(original.hash));
            meta.put("hash", Long.toHexString(forwarded.hash));
        }
        if (entity instanceof CharybdisEntity boss) {
            Swim p = new Swim(boss, sample.partial());
            meta.put("a", p.a);
            meta.put("b", p.b);
            meta.put("blend", p.blend);
            meta.put("scale", p.scale);
            meta.put("yaw", p.yaw);
            meta.put("roll", p.roll);
            meta.put("jaw", p.jaw);
            meta.put("stretch", p.stretch);
            meta.put("parent_pickable", boss.isPickable());
            meta.put("parts", boss.getParts().length);
        }
        try (var out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(Path.of(label + ".tri"))))) {
            for (int i : mesh.indices()) for (int j = 0; j < 3; j++) out.writeDouble(mesh.xyz()[3*i+j]);
        }
        Files.writeString(Path.of(label + ".json"), new Gson().toJson(meta));
        System.out.println("PHLAB " + label + " " + meta);
    }

    // Independent reference for default adult controls only. Evaluate fresh model
    // parts at rest and export oriented boxes, never the product's vertices.
    private List<Map<String, Object>> controlBoxes(Entity entity) {
        var models = Minecraft.getInstance().getEntityModels();
        var root = models.bakeLayer(entity instanceof Cow ? ModelLayers.COW : ModelLayers.SKELETON);
        if (entity instanceof Cow cow) {
            var model = new CowModel<Cow>(root);
            model.prepareMobModel(cow, 0, 0, 0);
            model.setupAnim(cow, 0, 0, 0, 0, 0);
        } else {
            var skeleton = (Skeleton) entity;
            var model = new SkeletonModel<Skeleton>(root);
            model.prepareMobModel(skeleton, 0, 0, 0);
            model.setupAnim(skeleton, 0, 0, 0, 0, 0);
        }
        var stack = new PoseStack();
        // LivingEntityRenderer at zero yaw, unit scale and no extra rotations.
        stack.scale(1, -1, -1);
        stack.translate(0, -1.501F, 0);
        List<Map<String, Object>> boxes = new ArrayList<>();
        root.visit(stack, (pose, part, index, cube) -> {
            float expand = part.equals("/hat") ? 0.5F : 0;
            boxes.add(Map.of("part", part, "transform", pose.pose().get(new float[16]),
                "min", new float[]{cube.minX-expand, cube.minY-expand, cube.minZ-expand},
                "max", new float[]{cube.maxX+expand, cube.maxY+expand, cube.maxZ+expand}));
        });
        return boxes;
    }

    private void probe(String label, Entity entity) throws IOException {
        var dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        Audit original = new Audit(), forwarded = new Audit();
        var stack = new PoseStack();
        stack.translate(43, -21.62, -34);
        dispatcher.getRenderer(entity).render(entity, 0, 0, stack, original, LightTexture.FULL_BRIGHT);
        samples.remove(entity.getUUID());
        dispatcher.render(entity, 43, -21.62, -34, 0, 0, new PoseStack(), forwarded, LightTexture.FULL_BRIGHT);
        save(label, entity, original, forwarded);
    }

    private void vanilla(String name, Mob entity) throws IOException {
        entity.moveTo(0, 83, 0);
        probe(name, entity);
        entity.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STICK));
        probe(name + "-held", entity);
    }

    // A modded layer can request exactly the same cutout type as the known body.
    // Probe it last, after all ordinary controls, inside the throwaway client.
    private void unknownLayer(Cow cow) throws IOException {
        cow.moveTo(0, 83, 0);
        var renderer = (CowRenderer) Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(cow);
        renderer.addLayer(new RenderLayer<Cow, CowModel<Cow>>(renderer) {
            @Override public void render(PoseStack stack, MultiBufferSource buffers, int light,
                    Cow entity, float swing, float speed, float dt, float age, float yaw, float pitch) {
                if (entity.getMainHandItem().isEmpty()) return;
                var out = buffers.getBuffer(RenderType.entityCutoutNoCull(renderer.getTextureLocation(entity)));
                for (int i = 0; i < 4; i++) {
                    out.addVertex(stack.last(), i == 1 || i == 2 ? 1 : 0, i < 2 ? 0 : 1, 0)
                        .setColor(-1).setUv(0, 0).setOverlay(0).setLight(light).setNormal(0, 0, 1);
                }
            }
        });
        probe("layer-idle", cow);
        cow.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STICK));
        probe("layer-cutout", cow);
    }

    @SubscribeEvent public void prepare(RenderFrameEvent.Pre event) {
        if (motion != null && !done) motion.prepare();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST) public void frame(RenderFrameEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (motion != null && !done) {
            try {
                done = motion.record(this);
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
            return;
        }
        if (ticks < 120 || mc.level == null || done || mc.player == null || mc.getOverlay() != null) return;
        for (var entity : mc.level.entitiesForRendering()) if (entity instanceof CharybdisEntity boss) {
            Capture.Sample passive = samples.get(boss.getUUID());
            if (passive == null || passive.frame() != Capture.frame()) continue;
            if (System.getProperty("motion") != null) {
                motion = new MotionScene(mc, boss, System.getProperty("motion").split(","));
                return;
            }
            done = true;
            long time = mc.level.getGameTime();
            try {
                if (!boss.isPickable() || boss.isMultipartEntity() || boss.getParts().length != 0)
                    throw new IllegalStateException("Unsafe control");
                save("passive", boss, null, null);
                if (!boss.getBeamTarget().equals(BlockPos.ZERO)) throw new IllegalStateException("Active beam");
                for (String id : System.getProperty("poses").split(",")) {
                    long target = Integer.parseInt(id) * 120L / Swim.FRAMES;
                    mc.level.setGameTime(time + Math.floorMod(target - time - 7L * boss.getId(), 120));
                    probe("pose-" + id, boss);
                }
                boss.setBeamTarget(new BlockPos(15, 85, 50));
                probe("beam", boss);
                vanilla("cow", EntityType.COW.create(mc.level));
                vanilla("skeleton", EntityType.SKELETON.create(mc.level));
                unknownLayer(EntityType.COW.create(mc.level));
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            } finally {
                mc.level.setGameTime(time);
                boss.setBeamTarget(BlockPos.ZERO);
            }
        }
    }
}
