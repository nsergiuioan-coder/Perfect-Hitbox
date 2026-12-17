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

@Mod("phclient")
public class CalibrateClient {
    private final Path dir=Path.of(System.getProperty("lab.sync"));
    private boolean connected,admin;
    private int stage;
    public CalibrateClient(){NeoForge.EVENT_BUS.register(this);}

    // No training messages here. The mod must observe the player and mob itself.
    @SubscribeEvent public void run(ClientTickEvent.Pre event)throws Exception{
        var mc=Minecraft.getInstance();
        if(Files.exists(dir.resolve("complete")) || Files.exists(dir.resolve("stop"))){mc.stop();return;}
        if(!connected && mc.screen instanceof TitleScreen && mc.getOverlay()==null && Files.exists(dir.resolve("listen"))){
            connected=true;
            String address="127.0.0.1:"+Integer.getInteger("lab.port");
            ConnectScreen.startConnecting(mc.screen,mc,ServerAddress.parseString(address),
                new ServerData("Loopback",address,ServerData.Type.OTHER),false,null);
        }
        if(connected && mc.screen instanceof DisconnectedScreen){
            Files.writeString(dir.resolve("abort"),"disconnected");mc.stop();return;
        }
        if(mc.player==null || mc.level==null || mc.getOverlay()!=null || mc.player.tickCount<10)return;
        if(mc.screen!=null)mc.setScreen(null);
        mc.player.setYRot(0);mc.player.setYHeadRot(0);mc.player.setXRot(0);
        if(!admin){
            if(!mc.player.hasPermissions(4))return;
            System.out.println("CAL_ADMIN received="+mc.player.getPermissionLevel());
            Files.writeString(dir.resolve("admin"),"4");
            admin=true;
        }
        var file=dir.resolve("actor"+stage);
        if(!Files.exists(file))return;
        var mob=mc.level.getEntity(Integer.parseInt(Files.readString(file)));
        if(mob==null)return;
        System.out.println("CAL_SEEN "+stage+" entity="+mob.getId()+" age="+mob.tickCount+
            " reach="+mc.player.entityInteractionRange()+" width="+mob.getBbWidth()+" height="+mob.getBbHeight());
        Files.writeString(dir.resolve("seen"+stage),Integer.toString(mob.tickCount));
        stage++;
    }
}
