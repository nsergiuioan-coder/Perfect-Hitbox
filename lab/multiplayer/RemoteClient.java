package phclient;
import java.nio.file.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.minecraft.world.phys.EntityHitResult;
@Mod("phclient")
public class RemoteClient {
    final Path dir=Path.of(System.getProperty("lab.sync"));
    boolean connected;
    int stage,wait,sent,probes;
    public RemoteClient(){NeoForge.EVENT_BUS.register(this);}
    static class Pick {
        static net.minecraft.world.phys.HitResult hit(Minecraft mc){return perfecthitbox.client.AttackPick.select(mc.hitResult);}
    }
    @SubscribeEvent public void run(ClientTickEvent.Pre event) throws Exception {
        var mc=Minecraft.getInstance();
        if(Files.exists(dir.resolve("results.txt")) || Files.exists(dir.resolve("stop"))){mc.stop();return;}
        if(!connected && mc.screen instanceof TitleScreen && mc.getOverlay()==null && Files.exists(dir.resolve("listen"))){
            boolean loaded=net.neoforged.fml.ModList.get().isLoaded("perfecthitbox");
            if(loaded!=Boolean.getBoolean("lab.product"))throw new AssertionError("Unexpected client mod state");
            System.out.println("CAL_CLIENT product="+loaded);
            connected=true;
            String address="127.0.0.1:"+Integer.getInteger("lab.port");
            ConnectScreen.startConnecting(mc.screen,mc,ServerAddress.parseString(address),
                new ServerData("Loopback",address,ServerData.Type.OTHER),false,null);
        }
        if(connected && mc.screen instanceof DisconnectedScreen){
            Files.writeString(dir.resolve("abort"),"disconnected");mc.stop();return;
        }
        Path input=dir.resolve("case"+stage);
        if(mc.player==null || mc.level==null || !Files.exists(input) || mc.getOverlay()!=null)return;
        String[] parts=Files.readString(input).trim().split(" ");
        if(parts.length!=3 || mc.player.entityInteractionRange()!=Integer.parseInt(parts[1]))return;
        var mob=mc.level.getEntity(Integer.parseInt(parts[0]));
        if(mob==null)return;
        if(mc.screen!=null)mc.setScreen(null);
        mc.player.setYRot(0);mc.player.setXRot(0);mc.player.setYHeadRot(0);
        if(++wait<6)return;
        if(wait%2==0){
            mc.gameRenderer.pick(1);
            var pick=Boolean.getBoolean("lab.product")?Pick.hit(mc):mc.hitResult;
            probes++;
            if(Boolean.getBoolean("perfecthitbox.visualSync") && Boolean.getBoolean("lab.product") && Boolean.getBoolean("lab.auditVisual")){
                var cls=Class.forName("perfecthitbox.client.VisualSession");
                var f=cls.getDeclaredField("sessions");
                f.setAccessible(true);
                var session=((java.util.Map<?,?>)f.get(null)).get(mob);
                if(session!=null){
                    var pulse=cls.getDeclaredField("pulse");
                    pulse.setAccessible(true);
                    var live=cls.getDeclaredField("liveAge");
                    live.setAccessible(true);
                    boolean dynamic=(boolean)pulse.getType().getMethod("active").invoke(pulse.get(session));
                    System.out.println("VISUAL "+stage+" "+mob.tickCount+" "+dynamic+" "+live.getInt(session));
                }
            }
            boolean positive=pick instanceof EntityHitResult hit && hit.getEntity()==mob;
            if(positive!=parts[2].equals("gap")){
                if(!positive && Boolean.getBoolean("lab.product")){
                    try{Class.forName("perfecthitbox.client.FrameReceipt").getMethod("arm").invoke(null);}
                    catch(ClassNotFoundException oldVersion){}
                }
                sent++;mc.gameMode.attack(mc.player,mob);
                if(mob instanceof net.minecraft.world.entity.Mob m)System.out.println("GEOM "+stage+" "+mob.position()+" "+mob.getBbWidth()+" "+mob.getBbHeight()+" "+m.yBodyRot+" "+m.yHeadRot+" "+m.getXRot()+" "+mc.player.getEyePosition());
                System.out.println("CLICK "+stage+" "+wait+" "+mob.tickCount+" "+mob.getX()+" "+mob.getZ()+" "+pick.getLocation().distanceTo(mc.player.getEyePosition()));
            }
        }
        if(wait>=(parts[2].equals("static")?12:36)){
            Files.writeString(dir.resolve("done"+stage),sent+","+probes);
            stage++;wait=sent=probes=0;
        }
    }
}
