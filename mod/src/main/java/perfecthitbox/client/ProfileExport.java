package perfecthitbox.client;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import perfecthitbox.CollisionBake;
import perfecthitbox.Volumes;

/** Optional one-shot admin operation in a private local world. Never uploads files. */
@EventBusSubscriber(modid="perfecthitbox",value=Dist.CLIENT)
public final class ProfileExport {
    private static boolean enabled=Boolean.getBoolean("perfecthitbox.exportProfiles");
    private static ProfileExport job;
    private final Map<String,float[][]> profiles=new TreeMap<>();
    private final Iterator<EntityType<?>> pending=BuiltInRegistries.ENTITY_TYPE.iterator();
    private final Volumes defaults;
    private final Object level;
    private int errors;

    private ProfileExport(Minecraft mc) throws IOException {
        level=mc.level;
        defaults=Volumes.load(Volumes.class.getResourceAsStream("/perfecthitbox-volumes.bin.gz"));
    }
    @SubscribeEvent
    public static void frame(RenderFrameEvent.Post event) {
        if(!enabled)return;
        var mc=Minecraft.getInstance();
        var server=mc.getSingleplayerServer();
        if(server==null || server.isPublished() || mc.level==null || mc.player==null ||
           mc.player.tickCount<40 || mc.getOverlay()!=null)return;
        try {
            if(job==null || job.level!=mc.level)job=new ProfileExport(mc);
            for(int i=0;i<4 && job.pending.hasNext();i++)job.collect(mc,job.pending.next());
            if(job.pending.hasNext())return;
            if(!job.profiles.isEmpty())job.save();
            String message="Perfect Hitbox: "+job.profiles.size()+" extra profiles, "+job.errors+" skipped."
                +(job.profiles.isEmpty()?" No file written.":" Saved perfecthitbox-export.bin.gz");
            LogUtils.getLogger().info(message);
            mc.player.displayClientMessage(Component.literal(message),false);
        } catch(IOException | RuntimeException error) {
            LogUtils.getLogger().error("Profile export failed",error);
            mc.player.displayClientMessage(Component.literal("Perfect Hitbox export failed. Check latest.log"),false);
        }
        enabled=false;
        job=null;
    }
    private void collect(Minecraft mc,EntityType<?> type) {
        String key=BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();
        if(defaults.contains(key))return;
        try {
            if(!(type.create(mc.level) instanceof Mob mob) || mob.isMultipartEntity())return;
            float[][] poses=new float[3][];
            for(int i=0;i<3;i++){
                mob.moveTo(0,83,0,0,0);
                mob.yBodyRot=0;
                mob.yHeadRot=i==0?0:i==1?50:-50;
                mob.tickCount+=7;
                poses[i]=CollisionBake.cells(ClickGeometry.captureProfile(mc,mob),mob.getBbWidth(),mob.getBbHeight());
            }
            profiles.put(key,poses);
        } catch(RuntimeException | LinkageError error) {
            errors++;
            LogUtils.getLogger().warn("Skipping profile {}",key,error);
        }
    }
    private void save() throws IOException {
        Path dir=FMLPaths.GAMEDIR.get();
        Path temp=Files.createTempFile(dir,"ph-export-",".tmp");
        try {
            Volumes.write(Files.newOutputStream(temp),profiles);
            try(var in=Files.newInputStream(temp)){Volumes.load(in);}
            Files.move(temp,dir.resolve("perfecthitbox-export.bin.gz"),StandardCopyOption.REPLACE_EXISTING);
        } finally {Files.deleteIfExists(temp);}
    }
}
