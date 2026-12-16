package bench;

import com.google.gson.Gson;
import io.github.manasmods.tensura.entity.monster.CharybdisEntity;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import local.midnight.Motion;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.ai.attributes.Attributes;
import perfecthitbox.client.ShadowPick;

/** Controlled inputs, ordinary world renderer and ordinary native pick. Throwaway world only. */
final class MotionScene {
    private final Minecraft mc;
    private final CharybdisEntity first, second;
    private final String[] cases;
    private int index;
    private boolean target;
    private long epoch;

    MotionScene(Minecraft mc, CharybdisEntity first, String[] cases) {
        this.mc = mc;
        this.first = first;
        this.cases = cases;
        second = (CharybdisEntity) first.getType().create(mc.level);
        second.moveTo(12, 83, 0);
        second.setNoAi(true);
        second.setNoGravity(true);
        mc.level.addEntity(second);
    }

    private static void pose(CharybdisEntity e, int action, int age, double scale, int x) {
        e.moveTo(x, 83, 0, 0, 0);
        e.getAttribute(Attributes.SCALE).setBaseValue(CharybdisEntity.MAX_SIZE * scale);
        // Cue locally with a controlled start tick, leaving the actual tick count intact.
        e.tickCount -= age;
        ((Motion)e).midnight$cue(action);
        e.tickCount += age;
    }

    void prepare() {
        String mode = cases[index];
        int action = switch (mode) {
            case "bite" -> Motion.BITE;
            case "roll" -> Motion.ROLL;
            default -> 0;
        };
        int age = !target ? 0 : action == Motion.BITE ? 3 : 9;
        pose(first, action, age, target && mode.equals("scale") ? 0.75 : 1,
            target && mode.equals("teleport") ? -14 : 0);
        pose(second, Motion.BITE, 2, 0.5, 12);
        // Real partial ticks, forced swim phase. The first target crosses the reach boundary.
        int phase = mode.equals("wing") && !target ? 32 : 61;
        mc.level.setGameTime(2400 + Math.floorMod(phase - 7L * first.getId(), 120));
        var player = mc.player;
        player.moveTo(0, 89.6 - player.getEyeHeight(), 25, 180, 0);
        player.yRotO = 180;
        player.xRotO = 0;
    }

    boolean record(Scene scene) throws IOException {
        var frame = ShadowPick.latest().orElse(null);
        if (frame == null) return false;
        String mode = cases[index];
        var firstRow = frame.candidates().stream().filter(c -> c.entity().equals(first.getUUID())).findFirst().orElseThrow();
        long resource = firstRow.atEnd().key().resourceEpoch();
        if (mode.equals("reload") && target && resource == epoch) return false;
        String label = mode + (target ? "-after" : "-before");
        scene.save(label + "-0", first, null, null);
        scene.save(label + "-1", second, null, null);
        var req = frame.request();
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("frame", req.frame());
        meta.put("ray", req.ray());
        meta.put("wall", Double.isFinite(req.wallDistance()) ? req.wallDistance() : null);
        meta.put("requestedNs", req.requestedNs());
        meta.put("completedNs", frame.completedNs());
        meta.put("pickWorkNs", frame.pickWorkNs());
        meta.put("endWorkNs", frame.endWorkNs());
        meta.put("overflow", frame.overflow());
        meta.put("candidates", frame.candidates());
        meta.put("native", mc.hitResult.getType());
        Files.writeString(Path.of(label + ".json"), new Gson().toJson(meta));
        if (mode.equals("reload") && !target) {
            epoch = resource;
            mc.reloadResourcePacks();
        }
        if (target) index++;
        target = !target;
        return index == cases.length;
    }
}
