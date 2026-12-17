package phlab.probe;

import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import phlab.GuardRemoteServer;

/** Lab jar only. The original TCP packet and the vanilla handler run unchanged.
 * The HEAD call on Netty is ignored. All observations run on the game thread. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class GuardRemoteProbe {
    @Inject(method="handleInteract",at=@At("HEAD"))
    private void guardRemote$before(ServerboundInteractPacket packet, CallbackInfo ci) {
        GuardRemoteServer.livePacket(packet,true);
    }

    @Inject(method="handleInteract",at=@At("RETURN"))
    private void guardRemote$after(ServerboundInteractPacket packet, CallbackInfo ci) {
        GuardRemoteServer.livePacket(packet,false);
    }
}
