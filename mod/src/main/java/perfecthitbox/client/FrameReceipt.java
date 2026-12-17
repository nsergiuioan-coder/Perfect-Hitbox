package perfecthitbox.client;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import perfecthitbox.FrameSync;

@EventBusSubscriber(modid="perfecthitbox",value=Dist.CLIENT)
public final class FrameReceipt {
    private FrameReceipt(){}
    private static FrameSync.Marker next;
    private static long last;
    private static boolean repeat,ready;

    public static void receive(FrameSync.Marker marker){next=marker;repeat=false;}
    @SubscribeEvent public static void clear(ClientPlayerNetworkEvent.LoggingOut event){
        next=null;ready=false;
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        ready=false;
        if(next==null)return;
        var mc=Minecraft.getInstance();
        if(mc.level==null || mc.player==null || mc.getConnection()==null)return;
        last=repeat?next.repeat():next.first();
        if(repeat)next=null;
        repeat=ready=true;
        PacketDistributor.sendToServer(new FrameSync.Echo(last,false));
    }
    public static void arm(){
        if(!ready)return;
        ready=false;
        PacketDistributor.sendToServer(new FrameSync.Echo(last,true));
    }
}
