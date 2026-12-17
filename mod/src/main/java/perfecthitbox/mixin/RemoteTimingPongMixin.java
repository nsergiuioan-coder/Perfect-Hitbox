package perfecthitbox.mixin;

import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import perfecthitbox.RemoteTimingServer;

@Mixin(ServerCommonPacketListenerImpl.class)
abstract class RemoteTimingPongMixin {
    // Observe only. The vanilla handler and other mods still receive every pong.
    @Inject(method="handlePong",at=@At("HEAD"))
    private void perfecthitbox$echo(ServerboundPongPacket pong,CallbackInfo info){
        if((Object)this instanceof ServerGamePacketListenerImpl listener)
            RemoteTimingServer.pong(listener,pong.getId());
    }
}
