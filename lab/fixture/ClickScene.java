package bench;

import com.google.gson.Gson;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.manasmods.tensura.entity.monster.CharybdisEntity;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import local.midnight.Motion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.phys.BlockHitResult;
import perfecthitbox.*;
import perfecthitbox.client.*;

/** Runs in a disposable client with the real startAttack and a forced vanilla miss. */
final class ClickScene {
    private final Minecraft mc;
    private final CharybdisEntity boss;
    private final Cow cow;
    private final List<Map<String,Object>> rows=new ArrayList<>();
    private int index;
    static boolean cancel;
    private final boolean obstacles=Boolean.getBoolean("obstacles");

    ClickScene(Minecraft mc, CharybdisEntity boss, String[] unused) {
        this.mc=mc;
        this.boss=boss;
        cow=EntityType.COW.create(mc.level);
        cow.setNoAi(true);
        cow.setNoGravity(true);
        mc.level.addEntity(cow);
        if (obstacles) Capture.observe(null);
    }

    void prepare() {
        boss.moveTo(0,83,0,0,0);
        cow.moveTo(0,88.6,20,0,0);
        mc.player.moveTo(0,89.6-mc.player.getEyeHeight(),25,180,0);
        mc.player.yRotO=180;
        mc.player.xRotO=0;
        var range=mc.player.getAttribute(Attributes.ENTITY_INTERACTION_RANGE);
        double reach=12+4*(index%3);
        range.setBaseValue(range.getBaseValue()+reach-mc.player.entityInteractionRange());
    }

    private void click() {
        try {
            var method=Minecraft.class.getDeclaredMethod("startAttack");
            method.setAccessible(true);
            method.invoke(mc);
        } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }

    boolean record(Scene scene) throws IOException {
        var before=ShadowPick.latest().orElseThrow();
        var last=before.candidates().stream().filter(c->c.entity().equals(boss.getUUID())).findFirst().orElseThrow();
        if (last.atEnd().status()!=ShadowPick.Status.READY) throw new AssertionError(last);
        int action=switch ((index/3)%3) { case 1 -> Motion.BITE; case 2 -> Motion.ROLL; default -> 0; };
        int age=action==Motion.BITE ? 3 : 9;
        // Change only after the frame was drawn, so a replay cannot pass by construction.
        boss.tickCount-=age;
        ((Motion)boss).midnight$cue(action);
        boss.tickCount+=age;
        boss.getAttribute(Attributes.SCALE).setBaseValue(CharybdisEntity.MAX_SIZE*(index%5==2?.75:1));
        boss.moveTo(index%6==4 ? 14 : 0,83,0,0,0);
        mc.level.setGameTime(2400+Math.floorMod(17L*index-7L*boss.getId(),120));
        if (index%7==6) cow.moveTo(3,88.6,20,0,0);
        mc.player.setYRot(180+(index%8==7?65:0));
        var eye=mc.player.getEyePosition(1);
        boolean blocked=obstacles && index%6==0;
        var obstacle=BlockPos.containing(eye.add(0,0,-2));
        var originalState=mc.level.getBlockState(obstacle);
        if(blocked) mc.level.setBlock(obstacle,Blocks.STONE.defaultBlockState(),2);
        var original=mc.hitResult;
        var forced=BlockHitResult.miss(eye,Direction.UP,BlockPos.containing(eye));
        mc.hitResult=forced;
        try {
            if (index==0) {
                cancel=true;
                click();
                cancel=false;
                if (AttackPick.latest().isPresent()) throw new AssertionError("cancelled click");
            }
            click();
            if(mc.hitResult!=forced) throw new AssertionError("native result modified");
        } finally {
            mc.hitResult=original;
            if(blocked) mc.level.setBlock(obstacle,originalState,2);
        }
        var result=AttackPick.latest().orElseThrow();
        if(blocked && (!(result.wallDistance()>0) || result.wallDistance()>2.01))
            throw new AssertionError("wall missed "+result.wallDistance());
        if(result.sequence()!=index+1 || result.displayFrame()!=before.request().frame() ||
                result.ray().reach()!=12+4*(index%3) || result.vanillaEntity()!=null)
            throw new AssertionError(result);
        var actual=result.entries().stream().filter(x->x.entity().equals(boss.getUUID())).findFirst().orElseThrow();
        var generic=result.entries().stream().filter(x->x.entity().equals(cow.getUUID())).findFirst().orElseThrow();
        if(actual.source()!=AttackPick.Source.CLICK) throw new AssertionError(actual);
        if(generic.source()!=AttackPick.Source.CLICK)
            throw new AssertionError(generic);
        var delta=boss.position().subtract(eye);
        var dispatcher=mc.getEntityRenderDispatcher();
        scene.samples.remove(boss.getUUID());
        if (obstacles) Capture.observe(sample -> scene.samples.put(sample.id(),sample));
        try {
            dispatcher.render(boss,delta.x,delta.y,delta.z,0,1,new PoseStack(),new Scene.Audit(),LightTexture.FULL_BRIGHT);
            var shift=cow.position().subtract(eye);
            scene.samples.remove(cow.getUUID());
            dispatcher.render(cow,shift.x,shift.y,shift.z,0,1,new PoseStack(),new Scene.Audit(),LightTexture.FULL_BRIGHT);
        } finally { if (obstacles) Capture.observe(null); }
        var surface=scene.samples.get(boss.getUUID()).surface().orElseThrow();
        var dir=mc.player.getViewVector(1).normalize();
        Vec d=new Vec(dir.x,dir.y,dir.z);
        if(!d.equals(result.ray().unitDirection())) throw new AssertionError("stale aim");
        Vec start=new Vec(eye.x-(eye.x+(float)delta.x),eye.y-(eye.y+(float)delta.y),eye.z-(eye.z+(float)delta.z));
        var expected=Direct.first(new Ray(start,d,result.ray().reach()),surface,result.wallDistance()).orElse(null);
        var shift=cow.position().subtract(eye);
        var cowSurface=scene.samples.get(cow.getUUID()).surface().orElseThrow();
        var cowStart=new Vec(eye.x-(eye.x+(float)shift.x),eye.y-(eye.y+(float)shift.y),eye.z-(eye.z+(float)shift.z));
        var cowExpected=Direct.first(new Ray(cowStart,d,result.ray().reach()),cowSurface,result.wallDistance()).orElse(null);
        if(!Objects.equals(cowExpected,generic.hit()))
            throw new AssertionError("cow "+index+" "+generic.hit()+" expected "+cowExpected);
        Hit hit=actual.hit();
        if(!Objects.equals(hit,expected) || (blocked && hit!=null))
            throw new AssertionError(index+" "+hit+" expected "+expected);
        Map<String,Object> row=new LinkedHashMap<>();
        row.put("sequence",result.sequence());row.put("action",action);row.put("reach",result.ray().reach());
        row.put("blocked",blocked);
        row.put("cowMoved",index%7==6);
        row.put("cowExpected",cowExpected);
        row.put("cowHit",generic.hit());
        row.put("ns",result.elapsedNs());row.put("cow",generic.source());row.put("yaw",mc.player.getYRot());
        row.put("previous",last.atEnd().hit());row.put("expected",expected);row.put("hit",hit);
        rows.add(row);
        if(++index<72) return false;
        Files.writeString(Path.of("clicks.json"),new Gson().toJson(rows));
        return true;
    }
}
