package bench;

import com.google.gson.Gson;
import io.github.manasmods.tensura.entity.magic.misc.PrimedCharybdisCoreEntity;
import io.github.manasmods.tensura.entity.monster.CharybdisEntity;
import java.io.*;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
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
import perfecthitbox.client.ShadowPick;

/** Matched harness based on measurement-source/Bench.java. No manual queries. */
@Mod("bench")
public class Timing {
    private static final String SCENE = System.getProperty("scene");
    private static final boolean BOSS = SCENE.equals("boss");
    private static final int COUNT = BOSS ? 1 : Integer.parseInt(SCENE);
    private static final int WIDTH = COUNT==32 ? 8 : COUNT==100 ? 10 : 20;
    private static final long WARM = Long.getLong("warm")*1_000_000_000L;
    private static final long DURATION = Long.getLong("seconds")*1_000_000_000L;
    private static final Vec3 CAMERA = BOSS ? new Vec3(-43,103,34) : new Vec3(.5,-55,-5);
    private static final Vec3 AIM = BOSS ? new Vec3(0,89,0) : new Vec3(.5,-59.2,17);
    private static final Vec3 BOSS_POS = new Vec3(0,83,0);

    private final com.sun.management.ThreadMXBean threads =
            (com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
    private final com.sun.management.OperatingSystemMXBean os =
            (com.sun.management.OperatingSystemMXBean)ManagementFactory.getOperatingSystemMXBean();
    private final Map<UUID,Vec3> expected = new HashMap<>();
    private final Map<String,Object> info = new LinkedHashMap<>();
    // Pre-allocated traces keep CSV generation entirely outside the measurement.
    private final long[][] rows = new long[13][160000];
    private final long[] tickEnd = new long[4096], tickTime = new long[4096];
    private volatile long origin;
    private volatile int ticks, measuredTicks;
    private long pre, last, warmStart, bytes, processCPU, threadCPU;
    private Vec3 direction;
    private int frames;
    private boolean started, done;
    private final boolean observe = Boolean.getBoolean("observe");

    public Timing() { NeoForge.EVENT_BUS.register(this); }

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
        if (mc.player != null && ticks > 40 && ticks < 130) {
            mc.options.hideGui = true;
            if (mc.screen != null) mc.setScreen(null);
        }
        if (done) mc.stop();
    }

    private static Vec3 place(int i) {
        if (BOSS) return BOSS_POS;
        // Put one of the cows directly in the ordinary 5-block ray.
        if (i==0) return new Vec3(.5,-55,-1);
        double spacing = COUNT==32 ? 2 : 1.5;
        return new Vec3(.5 + (i%WIDTH-(WIDTH-1)*.5)*spacing, -60, 10 + spacing*(i/WIDTH));
    }

    private static EntityType<? extends Mob> kind(int i) {
        return switch (i%4) {
            case 0 -> EntityType.COW;
            case 1 -> EntityType.PIG;
            case 2 -> EntityType.SHEEP;
            default -> EntityType.CHICKEN;
        };
    }

    @SubscribeEvent public void start(ServerTickEvent.Pre e) { pre=System.nanoTime(); }

    @SubscribeEvent public void tick(ServerTickEvent.Post e) {
        var server = e.getServer();
        if (server.getPlayerList().getPlayers().isEmpty()) return;
        var player = server.getPlayerList().getPlayers().getFirst();
        var level = server.overworld();
        ticks++;
        if (ticks == 1) {
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
            level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
            level.setDayTime(6000);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            player.teleportTo(CAMERA.x,CAMERA.y,CAMERA.z);
        }
        if (BOSS && ticks==6) {
            var core = new PrimedCharybdisCoreEntity(level, 0, 82, 0);
            core.setFuse(3);
            level.addFreshEntity(core);
        }
        if (!BOSS && ticks==12) for (int i=0; i<COUNT; i++) {
            var animal = kind(i).create(level);
            animal.setNoAi(true);
            animal.setNoGravity(true);
            animal.setPersistenceRequired();
            Vec3 p=place(i);
            animal.moveTo(p.x,p.y,p.z,180,0);
            level.addFreshEntity(animal);
        }
        if (BOSS) for (Entity entity : level.getAllEntities()) if (entity instanceof CharybdisEntity boss) {
            boss.setPos(BOSS_POS);
            boss.setNoAi(true);
            boss.setNoGravity(true);
            boss.setYRot(0);
            boss.yBodyRot = 0;
            boss.setYHeadRot(0);
            boss.setDeltaMovement(Vec3.ZERO);
        }
        if (ticks<100) player.lookAt(EntityAnchorArgument.Anchor.EYES, AIM);
        long zero=origin, now=System.nanoTime();
        if (zero!=0 && now-zero<=DURATION) {
            tickEnd[measuredTicks]=now-zero;
            tickTime[measuredTicks]=now-pre;
            measuredTicks++;
        }
    }

    private void check(Minecraft mc) {
        if (mc.level==null || mc.player==null || mc.screen!=null || mc.getOverlay()!=null ||
            !mc.options.hideGui || !mc.player.position().equals(CAMERA) ||
            !direction.equals(mc.player.getLookAngle()) || mc.getCameraEntity()!=mc.player ||
            mc.getWindow().getWidth()!=1280 || mc.getWindow().getHeight()!=720 ||
            mc.options.enableVsync().get() || mc.options.framerateLimit().get()!=260)
            throw new IllegalStateException("Camera, settings or overlay changed");
        int seen=0;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity==mc.player) continue;
            if (!entity.position().equals(expected.get(entity.getUUID())) ||
                entity instanceof CharybdisEntity b && (!b.isPickable() || b.isMultipartEntity() ||
                    b.getParts().length!=0 || b.getScale()!=1))
                throw new IllegalStateException("Changed scene: "+entity);
            seen++;
        }
        if (seen!=COUNT) throw new IllegalStateException("Expected "+COUNT+", saw "+seen);
    }

    private void stabilize(Minecraft mc) {
        direction=mc.player.getLookAngle();
        if (direction.dot(AIM.subtract(mc.player.getEyePosition()).normalize())<0.99999)
            throw new IllegalStateException("Unexpected aim "+direction);
        Map<Vec3,Integer> layout = new HashMap<>();
        for (int i=0; i<COUNT; i++) layout.put(place(i),i);
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity==mc.player) continue;
            Integer i=layout.remove(entity.position());
            if (i==null || (BOSS ? !(entity instanceof CharybdisEntity) : entity.getType()!=kind(i)))
                throw new IllegalStateException("Unexpected entity "+entity);
            expected.put(entity.getUUID(),entity.position());
        }
        check(mc);
        info.put("scene",SCENE);
        info.put("count",COUNT);
        info.put("product",observe);
        info.put("camera",CAMERA.toString());
        info.put("target",place(0).toString());
        info.put("aim",direction.toString());
        info.put("eye",mc.player.getEyePosition().toString());
        info.put("gpu",org.lwjgl.opengl.GL11.glGetString(7937));
        info.put("driver",org.lwjgl.opengl.GL11.glGetString(7938));
        info.put("java",System.getProperty("java.runtime.version"));
        info.put("cpu",System.getenv("PROCESSOR_IDENTIFIER"));
        info.put("ram",os.getTotalMemorySize());
        info.put("entity_distance",mc.options.entityDistanceScaling().get());
        info.put("render_distance",mc.options.renderDistance().get());
        info.put("simulation_distance",mc.options.simulationDistance().get());
        info.put("graphics",mc.options.graphicsMode().get().toString());
        info.put("fov",mc.options.fov().get());
        System.out.println("TIMING "+info);
        Screenshot.grab(mc.gameDirectory,"scene.png",mc.getMainRenderTarget(),msg -> {});
        warmStart=System.nanoTime();
    }

    /** Resolves product types only when running the candidate. */
    private static class Observer {
        static void record(Timing timing, long[][] row, int i) {
            var frame = ShadowPick.latest().orElseThrow();
            long id = Capture.frame();
            if (frame.request().frame()!=id || frame.overflow()!=0 || frame.candidates().size()!=COUNT ||
                frame.request().ray().reach()!=5)
                throw new IllegalStateException("Unexpected frame "+id+" candidates="+frame.candidates().size());
            row[3][i]=frame.pickWorkNs();
            row[4][i]=frame.endWorkNs();
            row[5][i]=frame.updateNs();
            row[6][i]=id;
            for (var c : frame.candidates()) {
                if (!timing.expected.containsKey(c.entity())) throw new IllegalStateException("Unexpected target");
                var end=c.atEnd();
                if (end.startedNs()>0) row[7][i]+=end.finishedNs()-end.startedNs();
                if (end.status()==ShadowPick.Status.READY) row[8][i]++;
                if (c.atPick().status()==ShadowPick.Status.READY) row[9][i]++;
                if (c.prediction().status()==ShadowPick.Status.READY) row[10][i]++;
                if (end.hit()!=null) row[11][i]++;
                if (end.status()!=ShadowPick.Status.READY)
                    timing.info.putIfAbsent("first_fallback", end.status().name());
            }
            if (i==0) {
                timing.info.put("reach",frame.request().ray().reach());
                timing.info.put("ray",frame.request().ray());
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST) public void frame(RenderFrameEvent.Post event) {
        if (ticks<150 || done) return;
        long now=System.nanoTime();
        var mc=Minecraft.getInstance();
        if (warmStart==0) { stabilize(mc); return; }
        check(mc);
        if (now-warmStart<WARM) return;
        if (origin==0) {
            info.put("warmup_ns",now-warmStart);
            bytes=threads.getCurrentThreadAllocatedBytes();
            threadCPU=threads.getCurrentThreadCpuTime();
            processCPU=os.getProcessCpuTime();
            last=origin=now;
            return;
        }
        rows[0][frames]=now-origin;
        rows[1][frames]=now-last;
        rows[2][frames]=Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory();
        rows[12][frames]=ticks;
        if (observe) Observer.record(this,rows,frames);
        frames++;
        last=now;
        if (now-origin>=DURATION) {
            done=true;
            info.put("render_alloc_bytes",threads.getCurrentThreadAllocatedBytes()-bytes);
            info.put("thread_cpu_ns",threads.getCurrentThreadCpuTime()-threadCPU);
            info.put("process_cpu_ns",os.getProcessCpuTime()-processCPU);
            info.put("frames",frames);
            info.put("ticks",measuredTicks);
            try { save(); } catch(IOException ex) { throw new UncheckedIOException(ex); }
        }
    }

    private void save() throws IOException {
        try (var out = Files.newBufferedWriter(Path.of("frames.csv"))) {
            out.write("elapsed_ns,frame_ns,heap_bytes,pick_ns,end_ns,update_ns,frame_id,render_capture_ns,"+
                      "ready_end,ready_pick,ready_previous,hits_end,tick\n");
            for (int i=0; i<frames; i++) {
                for (int j=0; j<rows.length; j++) {
                    if (j>0) out.write(",");
                    if (observe || j<3 || j==12) out.write(Long.toString(rows[j][i]));
                }
                out.newLine();
            }
        }
        try (var out = Files.newBufferedWriter(Path.of("ticks.csv"))) {
            out.write("elapsed_ns,tick_ns\n");
            for (int i=0; i<measuredTicks; i++) out.write(tickEnd[i]+","+tickTime[i]+"\n");
        }
        Files.writeString(Path.of("run.json"),new Gson().toJson(info));
        System.out.println("TIMING FINISHED "+info);
    }
}
