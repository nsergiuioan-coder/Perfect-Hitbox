package phclient;

import java.nio.file.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Test-only sender. A proposal is deliberately sent even on a visual miss. */
@Mod("phclient")
public final class GuardRemoteClient {
    private final Path dir = Path.of(System.getProperty("lab.sync"));
    private int index;
    private boolean connected;

    public GuardRemoteClient() { NeoForge.EVENT_BUS.register(this); }

    // Let FrameReceipt.tick send the ordinary marker first. Do not send an
    // attack on a tick where the mod cannot produce its own ordered receipt.
    private boolean arm() throws Exception {
        try {
            var receipt=Class.forName("perfecthitbox.client.FrameReceipt");
            var ready=receipt.getDeclaredField("ready");
            ready.setAccessible(true);
            if (!ready.getBoolean(null)) return false;
            receipt.getMethod("arm").invoke(null);
            return true;
        } catch (ClassNotFoundException legacy) {
            if (Boolean.getBoolean("lab.holdEcho")) throw legacy;
            return true;
        }
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void onTick(ClientTickEvent.Post event) throws Exception {
        var mc = Minecraft.getInstance();
        if (Files.exists(dir.resolve("stop")) || Files.exists(dir.resolve("complete"))) {
            mc.stop();
            return;
        }
        if (!connected && mc.screen instanceof TitleScreen && mc.getOverlay()==null &&
                Files.exists(dir.resolve("listen"))) {
            connected = true;
            String addr = "127.0.0.1:" + Integer.getInteger("lab.port");
            ConnectScreen.startConnecting(mc.screen, mc, ServerAddress.parseString(addr),
                new ServerData("Loopback", addr, ServerData.Type.OTHER), false, null);
        }
        if (connected && mc.screen instanceof DisconnectedScreen) {
            Files.writeString(dir.resolve("abort"), "disconnected");
            mc.stop();
            return;
        }
        Path request = dir.resolve("request"+index);
        if (mc.level==null || mc.player==null || mc.getConnection()==null ||
                mc.getOverlay()!=null || !Files.isRegularFile(request)) return;
        var parts = Files.readString(request).split(" ");
        var entity = mc.level.getEntity(Integer.parseInt(parts[0]));
        if (entity==null) return;
        if (mc.screen!=null) mc.setScreen(null);
        int count = Integer.parseInt(parts[1]);
        var connection = mc.getConnection().getConnection();
        if (connection.isMemoryConnection() || !connection.channel().remoteAddress().toString().contains("127.0.0.1:"))
            throw new IllegalStateException("Lab expects loopback TCP");
        var packet = ServerboundInteractPacket.createAttackPacket(entity, false);
        if (!arm()) return;
        for (int i=0; i<count; i++) mc.getConnection().send(packet);
        System.out.println("GUARD_TX "+index+" "+parts[2]+" "+entity.getId()+" "+count+" "+entity.position());
        index++;
    }
}
